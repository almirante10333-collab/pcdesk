package com.iuu.pcdesk

import android.content.Context
import android.graphics.*
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@Suppress("DEPRECATION")
class DesktopView(private val act: MainActivity) : View(act) {
    private val d = resources.displayMetrics.density
    private val prefs = act.getSharedPreferences("pc", Context.MODE_PRIVATE)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ip = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val tbH = 40 * d
    private val titleH = 30 * d
    private val slop = 8 * d
    private val rowH = 30 * d
    private val barH = 34 * d
    private val sep = "\u0001"
    private val rootPath = "/storage/emulated/0"
    private val downloads: String get() = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath
    private val locale = Locale("pt", "BR")

    class Win(val type: String, val title: String, var x: Float, var y: Float, var w: Float, var h: Float) {
        var min = false
        var max = false
        var rx = x; var ry = y; var rw = w; var rh = h
        var calc = "0"; var acc = 0.0; var op: String? = null; var fresh = true
        var msg = ""
        var path = ""; var files: Array<File> = emptyArray(); var sel = -1; var scroll = 0f; var lastT = 0L
        var bmp: Bitmap? = null
        var file: File? = null; var av: Antivirus.Result? = null; var auto = false
        var page = "home"
        var text = ""
        var input = ""
        val lines = ArrayList<String>()
        var color = Color.BLACK; var brush = 6f
        var cb: ((String) -> Unit)? = null
        var pass = false
    }
    class Btn(val r: RectF, val label: String, val run: () -> Unit) { var style = 0; var data = 0 }
    class Icon(val name: String, val type: String, val path: String = "", val raw: String = "", val kind: String = "")
    class Menu(val x: Float, val y: Float, val items: List<Pair<String, () -> Unit>>)
    private class Row(val kind: String, val label: String, val value: String = "", val a: (() -> Unit)? = null, val b: (() -> Unit)? = null)

    private fun item(s: String, f: () -> Unit): Pair<String, () -> Unit> = Pair(s, f)

    // ---------- estado ----------
    private val wins = ArrayList<Win>()
    private var cx = 200f
    private var cy = 200f
    private var panel = 0 // 0 nada, 1 iniciar, 2 calendario, 3 central de acoes, 4 visao de tarefas, 5 pesquisa
    private var menu: Menu? = null
    private var lastBr = ""
    private var sens = prefs.getFloat("sens", 1.6f)
    private var wall = prefs.getInt("wall", 0)
    private var accent = prefs.getInt("accent", Color.parseColor("#0078D7"))
    private var use24 = prefs.getBoolean("h24", true)
    private val cache = HashMap<String, Bitmap?>()
    private val clearP = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
    private var engineOk = false
    private var installing = false
    private var engineBytes = -1L
    private var webDrag = false
    private var webDown = 0L
    private var wifiLines: List<String> = emptyList()

    // login
    private var screen = 1 // 0 desktop, 1 bloqueio, 2 entrar, 3 criar conta, 4 bem-vindo
    private var userName = prefs.getString("user", "") ?: ""
    private var userPass = prefs.getString("pass", "") ?: ""
    private var fieldA = ""
    private var fieldB = ""
    private var focusF = 0
    private var loginErr = ""
    private var kbOpen = false
    private var welcomeT = 0L

    // paineis
    private var startScroll = 0f
    private var searchText = ""
    private var calOff = 0
    private var dragIcon: Icon? = null
    private val iconPos = HashMap<String, FloatArray>()
    private var paintDrag = false
    private var paintLastX = 0f
    private var paintLastY = 0f

    private val walls = arrayOf(
        intArrayOf(Color.parseColor("#0A2A6B"), Color.parseColor("#1E90FF")),
        intArrayOf(Color.parseColor("#0078D7"), Color.parseColor("#00B7C3")),
        intArrayOf(Color.parseColor("#1B1B3A"), Color.parseColor("#693668")),
        intArrayOf(Color.parseColor("#134E5E"), Color.parseColor("#71B280")),
        intArrayOf(Color.parseColor("#232526"), Color.parseColor("#616161"))
    )
    private val accents = intArrayOf(
        Color.parseColor("#0078D7"), Color.parseColor("#744DA9"), Color.parseColor("#B146C2"), Color.parseColor("#E81123"),
        Color.parseColor("#F7630C"), Color.parseColor("#FFB900"), Color.parseColor("#107C10"), Color.parseColor("#00B7C3")
    )
    private val apps = listOf(
        Icon("Antivírus", "av"), Icon("Arquivos", "explorer"), Icon("Bloco de Notas", "notepad"),
        Icon("Calculadora", "calc"), Icon("Configurações", "settings"), Icon("Gerenciador de Tarefas", "taskmgr"),
        Icon("Navegador", "browser"), Icon("Paint", "paint"), Icon("Prompt de Comando", "cmd")
    )

    // mouse
    private var lastX = 0f
    private var lastY = 0f
    private var downTime = 0L
    private var twoTime = 0L
    private var twoX = 0f
    private var twoY = 0f
    private var twoMoved = 0f
    private var moved = 0f
    private var dragging = false
    private var multi = false
    private var consumed = false
    private var dragWin: Win? = null
    private var dox = 0f
    private var doy = 0f
    private val longPress = Runnable {
        if (moved < slop && !multi && screen == 0) {
            val hit = winAt(cx, cy)
            if (hit != null && hit.type == "files") {
                val i = rowAt(hit, cx, cy)
                if (i >= 0) { hit.sel = i; fileMenu(hit, hit.files[i]); consumed = true; invalidate(); return@Runnable }
            }
            dragging = true
            mouseDown()
            invalidate()
        }
    }
    private val tick = object : Runnable {
        override fun run() { invalidate(); postDelayed(this, 20000) }
    }

    init {
        setLayerType(LAYER_TYPE_HARDWARE, null)
        refreshEngine()
        screen = if (userName.isEmpty()) 3 else 1
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); post(tick) }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); removeCallbacks(tick) }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (ow == 0) { cx = w / 2f; cy = h / 2f }
    }

    private fun refreshEngine() {
        Thread { engineOk = EngineInstaller.isInstalled(act); postInvalidate() }.start()
    }

    private fun refreshWifi() { wifiLines = try { act.wifiInfo() } catch (e: Exception) { listOf("Sem informações de rede") } }

    // ---------- tempo ----------
    private fun hhmm() = SimpleDateFormat(if (use24) "HH:mm" else "h:mm a", locale).format(Date())
    private fun dateShort() = SimpleDateFormat("dd/MM/yyyy", locale).format(Date())
    private fun dateLong() = SimpleDateFormat("EEEE, d 'de' MMMM 'de' yyyy", locale).format(Date())

    // ---------- ícones ----------
    private fun ico(n: String): Bitmap? = cache.getOrPut(n) {
        try { act.assets.open("icons/$n.png").use { BitmapFactory.decodeStream(it) } } catch (e: Exception) { null }
    }

    private fun icon(c: Canvas, n: String, r: RectF) { ico(n)?.let { c.drawBitmap(it, null, r, ip) } }

    private fun kindOf(ext: String, dir: Boolean): String {
        if (dir) return "folder"
        return when (ext.lowercase()) {
            "exe", "msi", "bat", "cmd" -> "exe"
            "png", "jpg", "jpeg", "gif", "bmp", "webp" -> "img"
            "zip" -> "zip"
            "html", "htm" -> "web"
            "mp3", "mp4", "wav", "ogg", "mkv", "avi", "3gp" -> "media"
            "txt", "pdf", "doc", "docx", "xls", "xlsx", "json", "md", "log" -> "doc"
            else -> "unk"
        }
    }

    private fun kindIcon(k: String) = when (k) {
        "folder" -> "folder"; "exe" -> "exe"; "img" -> "image"; "zip" -> "zip"
        "media" -> "media"; "doc" -> "doc"; "web" -> "edge"; else -> "unknown"
    }

    private fun typeIcon(t: String) = when (t) {
        "explorer", "files", "pc" -> "explorer"; "browser" -> "edge"; "wifi" -> "wifi"; "av" -> "shield"
        "calc" -> "calc"; "settings", "res" -> "settings"; "img" -> "image"; "inst" -> "settings"
        "notepad" -> "doc"; "paint" -> "image"; "cmd" -> "exe"; "taskmgr" -> "info"; "prompt" -> "doc"; else -> "info"
    }

    private fun desktopIcons(): List<Icon> {
        val l = arrayListOf(Icon("Este Computador", "pc"), Icon("Navegador", "browser"), Icon("Configurações", "settings"), Icon("Calculadora", "calc"))
        l.addAll(shortcuts())
        return l
    }

    private fun shortcuts(): List<Icon> {
        val l = ArrayList<Icon>()
        for (s in (prefs.getStringSet("sc", emptySet()) ?: emptySet()).sorted()) {
            val pt = s.split(sep)
            if (pt.size < 3) continue
            val label = if (pt[1].isEmpty()) pt[0] else pt[0] + "." + pt[1]
            l.add(Icon(label, "file", pt[2], s, kindOf(pt[1], File(pt[2]).isDirectory)))
        }
        return l
    }

    private fun allApps(): List<Icon> = (apps + shortcuts()).sortedBy { it.name.lowercase() }

    private fun iconImg(ic: Icon) = if (ic.type == "file") kindIcon(ic.kind) else typeIcon(ic.type)

    private fun iconRect(ic: Icon, i: Int): RectF {
        var pos = iconPos[ic.name]
        if (pos == null) {
            val q = prefs.getString("ip_" + ic.name, null)?.split(",")
            if (q != null && q.size == 2) {
                pos = floatArrayOf((q[0].toFloatOrNull() ?: 0f) * d, (q[1].toFloatOrNull() ?: 0f) * d)
                iconPos[ic.name] = pos
            }
        }
        if (pos != null) return RectF(pos[0], pos[1], pos[0] + 72 * d, pos[1] + 80 * d)
        val rows = maxOf(1, ((height - tbH - 10 * d) / (84 * d)).toInt())
        val x = 8 * d + (i / rows) * 80 * d
        val y = 6 * d + (i % rows) * 84 * d
        return RectF(x, y, x + 72 * d, y + 80 * d)
    }

    private fun addShortcut(n: String, fm: String, path: String) {
        val set = HashSet(prefs.getStringSet("sc", emptySet()) ?: emptySet())
        set.add(n + sep + fm + sep + path)
        prefs.edit().putStringSet("sc", set).apply()
        invalidate()
    }

    private fun removeShortcut(raw: String) {
        val set = HashSet(prefs.getStringSet("sc", emptySet()) ?: emptySet())
        set.remove(raw)
        prefs.edit().putStringSet("sc", set).apply()
        invalidate()
    }

    // ---------- janelas ----------
    private fun open(type: String, title: String, w: Float, h: Float): Win {
        val n = wins.size
        val ww = minOf(w * d, width - 8 * d)
        val hh = minOf(h * d, height - tbH - 6 * d)
        val win = Win(type, title, 30 * d + n * 22 * d, 8 * d + n * 20 * d, ww, hh)
        win.x = minOf(win.x, width - win.w).coerceAtLeast(0f)
        win.y = minOf(win.y, height - tbH - win.h).coerceAtLeast(0f)
        wins.add(win)
        return win
    }

    private fun openOnce(type: String, title: String, w: Float, h: Float): Win {
        val e = wins.firstOrNull { it.type == type }
        if (e != null) { e.min = false; front(e); return e }
        return open(type, title, w, h)
    }

    private fun msgWin(title: String, text: String) { open("msg", title, 320f, 150f).msg = text }

    private fun front(w: Win) { wins.remove(w); wins.add(w) }

    private fun closeWin(w: Win) {
        wins.remove(w)
        act.closeKeyboard()
    }

    private fun winAt(x: Float, y: Float): Win? =
        wins.asReversed().firstOrNull { !it.min && x >= it.x && x <= it.x + it.w && y >= it.y && y <= it.y + it.h }

    private fun toggleMax(w: Win) {
        if (!w.max) {
            w.rx = w.x; w.ry = w.y; w.rw = w.w; w.rh = w.h
            w.x = 0f; w.y = 0f; w.w = width.toFloat(); w.h = height - tbH; w.max = true
        } else {
            w.x = w.rx; w.y = w.ry; w.w = w.rw; w.h = w.rh; w.max = false
        }
    }

    private fun launchIcon(ic: Icon) {
        setPanel(0)
        when (ic.type) {
            "explorer" -> openExplorer(null)
            "pc" -> openExplorer(rootPath)
            "browser" -> openOnce("browser", "Navegador", 520f, 230f)
            "settings" -> openSettings("home")
            "av" -> openOnce("av", "Segurança do Windows", 340f, 230f)
            "calc" -> openOnce("calc", "Calculadora", 250f, 215f)
            "notepad" -> openNotepad()
            "cmd" -> openCmd()
            "taskmgr" -> openOnce("taskmgr", "Gerenciador de Tarefas", 380f, 215f)
            "paint" -> openPaint()
            "file" -> {
                val f = File(ic.path)
                if (f.exists()) openFile(f, null) else msgWin("Atalho", "Arquivo não encontrado:\n" + ic.path)
            }
        }
    }

    private fun openSettings(page: String) {
        val w = openOnce("settings", "Configurações", 560f, 222f)
        w.page = page; w.scroll = 0f
        if (page == "net") refreshWifi()
        if (page == "res") calcEngineSize()
    }

    private fun openNotepad() {
        val w = open("notepad", "Sem título - Bloco de Notas", 420f, 200f)
        w.text = ""
    }

    private fun openCmd() {
        val w = open("cmd", "Prompt de Comando", 440f, 200f)
        w.path = downloads
        w.lines.add("Microsoft Windows [versão 10.0.19045]")
        w.lines.add("(c) PC Desk. Todos os direitos reservados.")
        w.lines.add("")
    }

    private fun openPaint() {
        val w = open("paint", "Sem título - Paint", 400f, 215f)
        val bw = maxOf(50, (w.w - 8 * d).toInt())
        val bh = maxOf(50, (w.h - titleH - 40 * d).toInt())
        val b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        Canvas(b).drawColor(Color.WHITE)
        w.bmp = b
    }

    /** Janelinha para digitar um texto (nome, senha...). */
    private fun askText(title: String, label: String, initial: String, password: Boolean, onOk: (String) -> Unit) {
        val w = open("prompt", title, 340f, 140f)
        w.msg = label; w.text = initial; w.cb = onOk; w.pass = password
        act.openKeyboard(initial, password, false, { t -> w.text = t; invalidate() }, { promptOk(w) })
    }

    private fun promptOk(w: Win) {
        val cb = w.cb
        val t = w.text
        closeWin(w)
        if (cb != null) cb(t)
        invalidate()
    }

    private fun nextWall() { wall = (wall + 1) % walls.size; prefs.edit().putInt("wall", wall).apply() }
    private fun setSens(v: Float) { sens = v.coerceIn(0.6f, 4f); prefs.edit().putFloat("sens", sens).apply() }

    private fun setPanel(n: Int) {
        if (panel == 5 && n != 5) act.closeKeyboard()
        panel = n
        startScroll = 0f
        if (n == 2) calOff = 0
        if (n == 5) {
            searchText = ""
            act.openKeyboard("", false, false, { t -> searchText = t; invalidate() }, { searchEnter() })
        }
        invalidate()
    }

    // ---------- sessão ----------
    private fun lockPc() {
        setPanel(0)
        menu = null
        act.closeKeyboard()
        kbOpen = false
        fieldA = ""; loginErr = ""
        screen = 1
        invalidate()
    }

    private fun signOut() {
        for (w in ArrayList(wins)) wins.remove(w)
        lockPc()
    }

    private fun powerMenu(x: Float, y: Float) {
        menu = Menu(x, y, listOf(
            item("Suspender") { lockPc() },
            item("Desligar") { act.finishAffinity() },
            item("Reiniciar") { signOut() }
        ))
    }

    private fun submitLogin() {
        if (fieldA == userPass) {
            act.closeKeyboard(); kbOpen = false
            fieldA = ""; loginErr = ""
            screen = 4; welcomeT = SystemClock.uptimeMillis()
        } else {
            loginErr = "A senha está incorreta. Tente novamente."
            fieldA = ""
            act.openKeyboard("", true, false, { t -> fieldA = t; invalidate() }, { submitLogin() })
        }
        invalidate()
    }

    private fun submitSetup() {
        val n = fieldA.trim()
        if (n.isEmpty()) { loginErr = "Digite um nome de usuário."; invalidate(); return }
        userName = n; userPass = fieldB
        prefs.edit().putString("user", userName).putString("pass", userPass).apply()
        act.closeKeyboard(); kbOpen = false
        fieldA = ""; fieldB = ""; loginErr = ""
        screen = 4; welcomeT = SystemClock.uptimeMillis()
        invalidate()
    }

    // ---------- arquivos ----------
    private fun refresh(w: Win) {
        val l = File(w.path).listFiles() ?: emptyArray()
        w.files = l.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })).toTypedArray()
        w.sel = -1; w.scroll = 0f
    }

    fun refreshAll() { wins.filter { it.type == "files" }.forEach { refresh(it) }; invalidate() }

    private fun openExplorer(path: String?): Win {
        val w = openOnce("files", "Arquivos", 440f, 222f)
        if (w.path.isEmpty()) { w.path = downloads; refresh(w) }
        if (path != null) { w.path = path; refresh(w) }
        return w
    }

    private fun rowAt(w: Win, x: Float, y: Float): Int {
        val top = w.y + titleH + barH
        if (y < top || y > w.y + w.h || x < w.x || x > w.x + w.w) return -1
        val i = ((y - top + w.scroll) / rowH).toInt()
        return if (i in w.files.indices) i else -1
    }

    private fun openFile(f: File, w: Win?) {
        if (f.isDirectory) {
            val e = w ?: openExplorer(null)
            e.path = f.absolutePath; refresh(e)
            return
        }
        when (kindOf(f.extension, false)) {
            "exe" -> scanFile(f, true)
            "img" -> openImage(f)
            "zip" -> extractZip(f)
            "web" -> { openOnce("browser", "Navegador", 520f, 230f); act.loadInBrowser("file://" + f.absolutePath) }
            "doc" -> if (f.extension.lowercase() == "txt") {
                val n = open("notepad", f.name + " - Bloco de Notas", 420f, 200f)
                n.text = try { f.readText().take(20000) } catch (e: Exception) { "" }
            } else msgWin("Abrir arquivo", "Ainda não há programa para abrir arquivos .${f.extension}\n${f.name}")
            else -> msgWin("Abrir arquivo", "Ainda não há programa para abrir arquivos .${f.extension}\n${f.name}")
        }
    }

    private fun openImage(f: File) {
        val o = BitmapFactory.Options()
        o.inJustDecodeBounds = true
        BitmapFactory.decodeFile(f.absolutePath, o)
        var s = 1
        while (maxOf(o.outWidth, o.outHeight) / s > 1600) s *= 2
        val o2 = BitmapFactory.Options()
        o2.inSampleSize = s
        val b = BitmapFactory.decodeFile(f.absolutePath, o2)
        if (b == null) { msgWin("Imagem", "Não foi possível abrir\n" + f.name); return }
        open("img", f.name, 420f, 220f).bmp = b
    }

    private fun runExe(f: File) {
        val cores = Runtime.getRuntime().availableProcessors()
        val m = ExeRunner.run(act, f, maxOf(1, cores * pct(1) / 100), cores)
        if (m.isNotEmpty()) msgWin(f.name, m)
    }

    private fun scanFile(f: File, auto: Boolean) {
        val win = open("av", "Segurança do Windows", 340f, 230f)
        win.file = f; win.auto = auto
        Thread {
            val r = try { Antivirus.scan(f) } catch (e: Exception) { Antivirus.Result(1, listOf("Não foi possível ler o arquivo"), "") }
            post {
                if (wins.contains(win)) {
                    win.av = r
                    if (auto && r.level == 0) { wins.remove(win); runExe(f) }
                }
                invalidate()
            }
        }.start()
    }

    private fun extractZip(f: File) {
        act.toast("Extraindo " + f.name + "...")
        Thread {
            try {
                val out = File(f.parentFile, f.nameWithoutExtension)
                out.mkdirs()
                java.util.zip.ZipInputStream(f.inputStream().buffered()).use { zin ->
                    var e = zin.nextEntry
                    while (e != null) {
                        val t = File(out, e.name)
                        if (t.canonicalPath.startsWith(out.canonicalPath + File.separator)) {
                            if (e.isDirectory) t.mkdirs()
                            else { t.parentFile?.mkdirs(); t.outputStream().use { o -> zin.copyTo(o) } }
                        }
                        e = zin.nextEntry
                    }
                }
                act.toast("Extraído em " + out.name)
                post { refreshAll() }
            } catch (ex: Exception) { act.toast("Erro ao extrair: " + ex.message) }
        }.start()
    }

    private fun fileMenu(w: Win, f: File) {
        val l = ArrayList<Pair<String, () -> Unit>>()
        l.add(item("Abrir") { openFile(f, w) })
        if (!f.isDirectory) l.add(item("Verificar com o Windows Defender") { scanFile(f, false) })
        if (f.extension.lowercase() == "zip") l.add(item("Extrair aqui") { extractZip(f) })
        l.add(item("Fixar na tela inicial") { act.askShortcut(f) { n, fm -> addShortcut(n, fm, f.absolutePath) } })
        menu = Menu(cx, cy, l)
    }

    private fun menuBtns(m: Menu): List<Btn> {
        val w = 230 * d
        val h = 30 * d
        val x = m.x.coerceAtMost(width - w).coerceAtLeast(0f)
        val y = m.y.coerceAtMost(height - tbH - m.items.size * h).coerceAtLeast(0f)
        return m.items.mapIndexed { i, it -> Btn(RectF(x, y + i * h, x + w, y + (i + 1) * h), it.first, it.second) }
    }

    private fun human(n: Long): String =
        if (n < 1024) "$n B" else if (n < 1048576) (n / 1024).toString() + " KB"
        else if (n < 1073741824L) String.format(Locale.US, "%.0f MB", n / 1048576.0)
        else String.format(Locale.US, "%.1f GB", n / 1073741824.0)

    // limites de consumo: 0 = RAM, 1 = processador, 2 = armazenamento
    private val limKeys = arrayOf("lim_ram", "lim_cpu", "lim_sto")
    private val limDef = intArrayOf(50, 50, 20)
    private fun pct(k: Int) = prefs.getInt(limKeys[k], limDef[k])
    private fun setPct(k: Int, v: Int) { prefs.edit().putInt(limKeys[k], v.coerceIn(5, 100)).apply() }
    private fun calcEngineSize() { Thread { engineBytes = dirSize(act.filesDir); postInvalidate() }.start() }
    private fun dirSize(f: File): Long = if (f.isFile) f.length() else (f.listFiles()?.sumOf { dirSize(it) } ?: 0L)

    private fun installEngine() {
        if (installing) return
        installing = true
        act.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val w = open("inst", "Motor Wine", 340f, 190f)
        w.msg = "Preparando..."; w.scroll = 0f
        EngineInstaller.install(act,
            { pr, t -> w.sel = pr; w.msg = t; invalidate() },
            { ok, m ->
                installing = false
                act.window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                if (ok) { w.sel = 100; w.msg = "Pronto! O motor Wine está instalado. Já dá para abrir programas .exe." }
                else w.msg = m
                refreshEngine()
                invalidate()
            })
    }

    // ---------- calculadora ----------
    private fun calcPress(w: Win, k: String) {
        when {
            k == "C" -> { w.calc = "0"; w.acc = 0.0; w.op = null; w.fresh = true }
            k == "CE" -> { w.calc = "0"; w.fresh = true }
            k == "±" -> { if (w.calc != "0" && w.calc != "Erro") w.calc = if (w.calc.startsWith("-")) w.calc.drop(1) else "-" + w.calc }
            k == "<" -> { if (!w.fresh && w.calc.length > 1) w.calc = w.calc.dropLast(1) else { w.calc = "0"; w.fresh = true } }
            k == "." -> { if (w.fresh) { w.calc = "0."; w.fresh = false } else if (!w.calc.contains('.')) w.calc += "." }
            k[0].isDigit() -> { if (w.fresh || w.calc == "0") w.calc = k else w.calc += k; w.fresh = false }
            k == "=" -> { calcApply(w); w.op = null; w.fresh = true }
            else -> { if (w.op != null && !w.fresh) calcApply(w); w.acc = w.calc.toDoubleOrNull() ?: 0.0; w.op = k; w.fresh = true }
        }
    }

    private fun calcApply(w: Win) {
        val b = w.calc.toDoubleOrNull() ?: 0.0
        val a = w.acc
        val r = when (w.op) {
            "+" -> a + b
            "-" -> a - b
            "*" -> a * b
            "/" -> if (b == 0.0) Double.NaN else a / b
            else -> b
        }
        w.calc = if (r.isNaN() || r.isInfinite()) "Erro"
        else if (r == Math.floor(r) && abs(r) < 1e12) r.toLong().toString() else r.toString()
        w.acc = if (r.isNaN() || r.isInfinite()) 0.0 else r
    }

    // ---------- prompt de comando ----------
    private fun displayPath(p0: String): String {
        val rel = p0.removePrefix(rootPath).replace("/", "\\")
        return "C:" + (if (rel.isEmpty()) "\\" else rel)
    }

    private fun cmdRun(w: Win, line: String) {
        val cur = if (w.path.isEmpty()) downloads else w.path
        w.lines.add(displayPath(cur) + ">" + line)
        val t = line.trim()
        val parts = t.split(" ", limit = 2)
        val cmd = parts[0].lowercase()
        val arg = if (parts.size > 1) parts[1].trim() else ""
        when (cmd) {
            "" -> {}
            "help", "ajuda" -> {
                w.lines.add("Comandos: help, cls, echo, date, time, ver, whoami, hostname,")
                w.lines.add("dir, cd, type, start, ipconfig, systeminfo, exit")
            }
            "cls" -> w.lines.clear()
            "echo" -> w.lines.add(arg)
            "date" -> w.lines.add("A data atual é: " + dateShort())
            "time" -> w.lines.add("A hora atual é: " + hhmm())
            "ver" -> w.lines.add("Microsoft Windows [versão 10.0.19045.PCDesk]")
            "whoami" -> w.lines.add("pc-desk\\" + userName.lowercase())
            "hostname" -> w.lines.add("PC-DESK")
            "dir" -> {
                val list = (File(cur).listFiles() ?: emptyArray()).sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
                w.lines.add(" Pasta de " + displayPath(cur))
                for (f in list.take(80)) {
                    w.lines.add(String.format(Locale.US, "%-7s %9s  %s", if (f.isDirectory) "<DIR>" else "", if (f.isDirectory) "" else human(f.length()), f.name))
                }
                w.lines.add("   " + list.size + " item(ns)")
            }
            "cd" -> {
                val target = when (arg) {
                    "", "." -> File(cur)
                    "..", "../" -> File(cur).parentFile ?: File(cur)
                    "\\", "/" -> File(rootPath)
                    else -> File(cur, arg.replace("\\", "/"))
                }
                if (target.isDirectory && target.absolutePath.startsWith("/storage")) w.path = target.canonicalPath
                else w.lines.add("O sistema não pode encontrar o caminho especificado.")
            }
            "type" -> {
                val f = File(cur, arg)
                if (f.isFile) { try { f.readLines().take(60).forEach { w.lines.add(it) } } catch (e: Exception) { w.lines.add("Erro ao ler o arquivo.") } }
                else w.lines.add("O sistema não pode encontrar o arquivo especificado.")
            }
            "ipconfig" -> { refreshWifi(); w.lines.addAll(wifiLines) }
            "systeminfo" -> {
                w.lines.add("Nome do host:      PC-DESK")
                w.lines.add("Modelo do sistema: " + Build.MODEL)
                w.lines.add("Processadores:     " + Runtime.getRuntime().availableProcessors())
                w.lines.add("Memória total:     " + human(act.ramTotal()))
                w.lines.add("Memória livre:     " + human(act.ramFree()))
            }
            "start" -> {
                val f = File(cur, arg)
                if (f.exists()) openFile(f, null) else w.lines.add("O sistema não pode encontrar o arquivo " + arg)
            }
            "exit" -> { closeWin(w); return }
            else -> w.lines.add("'" + cmd + "' não é reconhecido como um comando interno ou externo.")
        }
        w.lines.add("")
        while (w.lines.size > 300) w.lines.removeAt(0)
    }

    private fun focusCmd(w: Win) {
        act.openKeyboard(w.input, false, false, { t -> w.input = t; invalidate() }, {
            val l = w.input
            w.input = ""
            cmdRun(w, l)
            if (wins.contains(w)) focusCmd(w)
            invalidate()
        })
    }

    private fun focusNotepad(w: Win) {
        act.openKeyboard(w.text, false, true, { t -> w.text = t; invalidate() }, {})
    }

    private fun saveNote(w: Win) {
        try {
            val f = File(downloads, "Documento_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".txt")
            f.writeText(w.text)
            act.toast("Salvo em Download/" + f.name)
            refreshAll()
        } catch (e: Exception) { act.toast("Não foi possível salvar") }
    }

    // ---------- configurações (estilo Windows 10) ----------
    private val tiles = arrayOf(
        arrayOf("system", "Sistema", "Tela, memória e consumo", "settings"),
        arrayOf("devices", "Dispositivos", "Mouse e toque", "media"),
        arrayOf("net", "Rede e Internet", "Wi-Fi", "wifi"),
        arrayOf("personal", "Personalização", "Plano de fundo e cores", "image"),
        arrayOf("apps", "Aplicativos", "Motor Wine e atalhos", "exe"),
        arrayOf("accounts", "Contas", "Nome e senha", "info"),
        arrayOf("time", "Hora e idioma", "Relógio e data", "doc"),
        arrayOf("gaming", "Jogos", "Botões na tela", "exe"),
        arrayOf("update", "Atualização e Segurança", "Antivírus", "shield")
    )

    private fun tileRect(w: Win, i: Int): RectF {
        val x0 = w.x + 12 * d
        val cw = w.w - 24 * d
        val gap = 6 * d
        val tw = (cw - 2 * gap) / 3
        val th = 46 * d
        val col = i % 3
        val row = i / 3
        val top = w.y + titleH + 46 * d
        val l = x0 + col * (tw + gap)
        val t = top + row * (th + gap)
        return RectF(l, t, l + tw, t + th)
    }

    private fun settingsRows(w: Win): List<Row> {
        val cores = Runtime.getRuntime().availableProcessors()
        val ram = act.ramTotal()
        val free = act.storageFree()
        return when (w.page) {
            "system" -> listOf(
                Row("info", "Dispositivo", Build.MODEL),
                Row("info", "Versão do Android", Build.VERSION.RELEASE),
                Row("info", "Processador", "$cores núcleos"),
                Row("info", "Memória instalada (RAM)", human(ram)),
                Row("info", "Armazenamento livre", human(free)),
                Row("btn", "Consumo de recursos", "", { w.page = "res"; w.scroll = 0f; calcEngineSize() })
            )
            "res" -> listOf(
                Row("step", "Memória (RAM)", pct(0).toString() + "% (" + human(ram * pct(0) / 100) + ")", { setPct(0, pct(0) - 5) }, { setPct(0, pct(0) + 5) }),
                Row("step", "Processador", pct(1).toString() + "% (" + maxOf(1, cores * pct(1) / 100) + " de " + cores + ")", { setPct(1, pct(1) - 5) }, { setPct(1, pct(1) + 5) }),
                Row("step", "Armazenamento do app", pct(2).toString() + "% (" + human(free * pct(2) / 100) + ")", { setPct(2, pct(2) - 5) }, { setPct(2, pct(2) + 5) }),
                Row("info", "Motor Wine instalado", if (engineBytes < 0) "calculando..." else human(engineBytes))
            )
            "devices" -> listOf(
                Row("step", "Velocidade do mouse", String.format(Locale.US, "%.1fx", sens), { setSens(sens - 0.2f) }, { setSens(sens + 0.2f) }),
                Row("info", "Um dedo", "move o cursor"),
                Row("info", "Dois dedos (toque)", "clique direito"),
                Row("info", "Segurar e arrastar", "move janelas e ícones")
            )
            "net" -> wifiLines.map { Row("info", it) } + listOf(
                Row("btn", "Atualizar", "", { refreshWifi() }),
                Row("btn", "Trocar rede (Wi-Fi do Android)", "", { act.openWifiSettings() }),
                Row("btn", "Abrir navegador", "", { launchIcon(Icon("Navegador", "browser")) })
            )
            "personal" -> listOf(Row("wall", "Plano de fundo"), Row("color", "Cor de destaque"))
            "apps" -> listOf(
                Row("info", "Motor Wine (Wine + Box64)", if (engineOk) "Instalado" else "Não instalado"),
                Row("btn", if (engineOk) "Reinstalar motor Wine" else "Instalar motor Wine", "", { installEngine() }),
                Row("info", "Atalhos na tela inicial", shortcuts().size.toString())
            )
            "accounts" -> listOf(
                Row("info", "Nome", userName),
                Row("info", "Senha", if (userPass.isEmpty()) "Sem senha" else "Definida"),
                Row("btn", "Alterar nome", "", {
                    askText("Alterar nome", "Novo nome de usuário", userName, false) { n ->
                        if (n.trim().isNotEmpty()) { userName = n.trim(); prefs.edit().putString("user", userName).apply() }
                    }
                }),
                Row("btn", "Alterar senha", "", {
                    askText("Alterar senha", "Nova senha (vazio = sem senha)", "", true) { s ->
                        userPass = s; prefs.edit().putString("pass", s).apply()
                    }
                }),
                Row("btn", "Bloquear agora", "", { lockPc() })
            )
            "time" -> listOf(
                Row("info", "Hora", hhmm()),
                Row("info", "Data", dateLong()),
                Row("toggle", "Relógio de 24 horas", if (use24) "1" else "0", { use24 = !use24; prefs.edit().putBoolean("h24", use24).apply() })
            )
            "gaming" -> listOf(
                Row("info", "Botões de jogo", "ícone de controle no canto"),
                Row("info", "Editar", "abre a janela de botões"),
                Row("info", "Remover um botão", "dois toques nele"),
                Row("info", "Restaurar", "traz os removidos de volta")
            )
            "update" -> listOf(
                Row("info", "Segurança do Windows", "Antivírus ativo"),
                Row("btn", "Abrir Segurança do Windows", "", { launchIcon(Icon("Antivírus", "av")) }),
                Row("info", "Versão do PC Desk", "7.0")
            )
            else -> emptyList()
        }
    }

    private fun rowHeight(k: String) = when (k) { "info" -> 30 * d; "wall" -> 66 * d; "color" -> 48 * d; else -> 38 * d }

    private fun layoutRows(w: Win): List<Pair<Row, Float>> {
        val out = ArrayList<Pair<Row, Float>>()
        var y = w.y + titleH + 46 * d - w.scroll
        for (r in settingsRows(w)) { out.add(Pair(r, y)); y += rowHeight(r.kind) }
        return out
    }

    private fun settingsMaxScroll(w: Win): Float {
        var h = 0f
        for (r in settingsRows(w)) h += rowHeight(r.kind)
        return (h - (w.h - titleH - 52 * d)).coerceAtLeast(0f)
    }

    private fun settingsBtns(w: Win): List<Btn> {
        val l = ArrayList<Btn>()
        val x0 = w.x; val y0 = w.y + titleH
        if (w.page == "home") {
            tiles.forEachIndexed { i, t ->
                val b = Btn(tileRect(w, i), t[1]) { openSettings(t[0]) }
                b.style = 1
                l.add(b)
            }
            return l
        }
        val back = Btn(RectF(x0 + 8 * d, y0 + 6 * d, x0 + 40 * d, y0 + 38 * d), "<") { w.page = if (w.page == "res") "system" else "home"; w.scroll = 0f }
        back.style = 1
        l.add(back)
        val rx = x0 + 16 * d
        val rr = x0 + w.w - 16 * d
        for ((row, top) in layoutRows(w)) {
            when (row.kind) {
                "btn" -> l.add(Btn(RectF(rx, top + 3 * d, rr, top + 35 * d), row.label) { row.a?.invoke() })
                "step" -> {
                    l.add(Btn(RectF(rr - 140 * d, top + 4 * d, rr - 108 * d, top + 34 * d), "-") { row.a?.invoke() }.also { it.style = 5 })
                    l.add(Btn(RectF(rr - 32 * d, top + 4 * d, rr, top + 34 * d), "+") { row.b?.invoke() }.also { it.style = 5 })
                }
                "toggle" -> l.add(Btn(RectF(rr - 46 * d, top + 9 * d, rr, top + 29 * d), "") { row.a?.invoke() }.also { it.style = 4; it.data = if (row.value == "1") 1 else 0 })
                "wall" -> for (i in walls.indices) {
                    l.add(Btn(RectF(rx + i * 78 * d, top + 6 * d, rx + i * 78 * d + 70 * d, top + 54 * d), "") { wall = i; prefs.edit().putInt("wall", i).apply() }.also { it.style = 3; it.data = i })
                }
                "color" -> for (i in accents.indices) {
                    l.add(Btn(RectF(rx + i * 32 * d, top + 10 * d, rx + i * 32 * d + 24 * d, top + 34 * d), "") { accent = accents[i]; prefs.edit().putInt("accent", accent).apply() }.also { it.style = 2; it.data = accents[i] })
                }
            }
        }
        return l
    }

    // ---------- botões de cada janela ----------
    private fun btns(w: Win): List<Btn> {
        val l = ArrayList<Btn>()
        val x0 = w.x; val y0 = w.y + titleH; val cw = w.w; val ch = w.h - titleH
        when (w.type) {
            "calc" -> {
                val keys = arrayOf("CE", "C", "<", "/", "7", "8", "9", "*", "4", "5", "6", "-", "1", "2", "3", "+", "±", "0", ".", "=")
                val top = y0 + 50 * d
                val bw = cw / 4
                val bh = (ch - 50 * d) / 5
                keys.forEachIndexed { i, k ->
                    val col = i % 4; val row = i / 4
                    val b = Btn(RectF(x0 + col * bw + 1 * d, top + row * bh + 1 * d, x0 + (col + 1) * bw - 1 * d, top + (row + 1) * bh - 1 * d), k) { calcPress(w, k) }
                    b.style = if (k == "=") 8 else if (k[0].isDigit() || k == "." || k == "±") 6 else 7
                    l.add(b)
                }
            }
            "files" -> {
                l.add(Btn(RectF(x0 + 4 * d, y0 + 4 * d, x0 + 34 * d, y0 + 30 * d), "<") {
                    val par = File(w.path).parentFile
                    if (par != null && w.path != rootPath && par.absolutePath.startsWith("/storage")) { w.path = par.absolutePath; refresh(w) }
                })
                l.add(Btn(RectF(x0 + 38 * d, y0 + 4 * d, x0 + 112 * d, y0 + 30 * d), "Downloads") { w.path = downloads; refresh(w) })
                l.add(Btn(RectF(x0 + 116 * d, y0 + 4 * d, x0 + 170 * d, y0 + 30 * d), "Início") { w.path = rootPath; refresh(w) })
            }
            "settings" -> return settingsBtns(w)
            "inst" -> {
                if (!installing) l.add(Btn(RectF(x0 + 8 * d, w.y + w.h - 38 * d, x0 + cw - 8 * d, w.y + w.h - 8 * d), "OK") { closeWin(w) })
            }
            "prompt" -> {
                val hw = (cw - 24 * d) / 2
                l.add(Btn(RectF(x0 + 8 * d, w.y + w.h - 36 * d, x0 + 8 * d + hw, w.y + w.h - 8 * d), "OK") { promptOk(w) })
                l.add(Btn(RectF(x0 + 16 * d + hw, w.y + w.h - 36 * d, x0 + cw - 8 * d, w.y + w.h - 8 * d), "Cancelar") { closeWin(w) })
            }
            "notepad" -> {
                l.add(Btn(RectF(x0 + 4 * d, y0 + 1 * d, x0 + 64 * d, y0 + 21 * d), "Arquivo") {
                    menu = Menu(x0 + 4 * d, y0 + 21 * d, listOf(
                        item("Novo") { w.text = ""; focusNotepad(w) },
                        item("Salvar") { saveNote(w) },
                        item("Sair") { closeWin(w) }
                    ))
                }.also { it.style = 9 })
            }
            "taskmgr" -> {
                var i = 0
                for (t in wins) {
                    if (t === w) continue
                    val y = y0 + 64 * d + i * 30 * d
                    l.add(Btn(RectF(x0 + cw - 124 * d, y + 3 * d, x0 + cw - 8 * d, y + 27 * d), "Finalizar tarefa") { closeWin(t) })
                    i++
                }
            }
            "paint" -> {
                val cols = intArrayOf(Color.BLACK, Color.RED, Color.parseColor("#F7630C"), Color.parseColor("#FFB900"), Color.parseColor("#107C10"), Color.parseColor("#0078D7"), Color.parseColor("#744DA9"), Color.WHITE)
                for (i in cols.indices) {
                    l.add(Btn(RectF(x0 + 8 * d + i * 26 * d, y0 + 7 * d, x0 + 8 * d + i * 26 * d + 22 * d, y0 + 29 * d), "") { w.color = cols[i] }.also { it.style = 2; it.data = cols[i] })
                }
                l.add(Btn(RectF(x0 + 222 * d, y0 + 6 * d, x0 + 248 * d, y0 + 30 * d), "-") { w.brush = (w.brush - 2f).coerceAtLeast(2f) }.also { it.style = 5 })
                l.add(Btn(RectF(x0 + 280 * d, y0 + 6 * d, x0 + 306 * d, y0 + 30 * d), "+") { w.brush = (w.brush + 2f).coerceAtMost(40f) }.also { it.style = 5 })
                l.add(Btn(RectF(x0 + cw - 70 * d, y0 + 6 * d, x0 + cw - 8 * d, y0 + 30 * d), "Limpar") { w.bmp?.let { Canvas(it).drawColor(Color.WHITE) } })
            }
            "av" -> {
                val r = w.av
                if (r != null) {
                    val by = w.y + w.h - 40 * d
                    if (w.auto && r.level > 0) {
                        val hw = (cw - 24 * d) / 2
                        l.add(Btn(RectF(x0 + 8 * d, by, x0 + 8 * d + hw, by + 32 * d), "Ficar seguro") { closeWin(w) })
                        l.add(Btn(RectF(x0 + 16 * d + hw, by, x0 + cw - 8 * d, by + 32 * d), "Executar mesmo assim") { closeWin(w); w.file?.let { runExe(it) } })
                    } else {
                        l.add(Btn(RectF(x0 + 8 * d, by, x0 + cw - 8 * d, by + 32 * d), "OK") { closeWin(w) })
                    }
                }
            }
        }
        return l
    }

    // ---------- barra de tarefas ----------
    private fun sw() = (width * 0.22f).coerceIn(110 * d, 170 * d)

    private fun tbRect(k: Int): RectF {
        val h = height.toFloat(); val w = width.toFloat(); val t = h - tbH
        return when (k) {
            0 -> RectF(0f, t, 40 * d, h)
            1 -> RectF(40 * d, t, 40 * d + sw(), h)
            2 -> RectF(40 * d + sw(), t, 80 * d + sw(), h)
            3 -> RectF(80 * d + sw(), t, 120 * d + sw(), h)
            4 -> RectF(w - 6 * d, t, w, h)
            5 -> RectF(w - 42 * d, t, w - 6 * d, h)
            6 -> RectF(w - 114 * d, t, w - 42 * d, h)
            7 -> RectF(w - 142 * d, t, w - 114 * d, h)
            8 -> RectF(w - 170 * d, t, w - 142 * d, h)
            else -> RectF(w - 192 * d, t, w - 170 * d, h)
        }
    }

    private fun appX(i: Int) = 124 * d + sw() + i * 40 * d

    private fun taskbarClick(x: Float, y: Float) {
        menu = null
        when {
            tbRect(0).contains(x, y) -> setPanel(if (panel == 1) 0 else 1)
            tbRect(1).contains(x, y) || tbRect(2).contains(x, y) -> setPanel(if (panel == 5) 0 else 5)
            tbRect(3).contains(x, y) -> setPanel(if (panel == 4) 0 else 4)
            tbRect(4).contains(x, y) -> { setPanel(0); val any = wins.any { !it.min }; for (w in wins) w.min = any }
            tbRect(5).contains(x, y) -> setPanel(if (panel == 3) 0 else 3)
            tbRect(6).contains(x, y) -> setPanel(if (panel == 2) 0 else 2)
            tbRect(8).contains(x, y) -> { setPanel(0); openSettings("net") }
            tbRect(7).contains(x, y) || tbRect(9).contains(x, y) -> {}
            else -> {
                val i = ((x - appX(0)) / (40 * d)).toInt()
                if (x >= appX(0) && i in wins.indices) {
                    setPanel(0)
                    val w = wins[i]
                    val top = wins.lastOrNull { !it.min }
                    if (w.min) { w.min = false; front(w) } else if (w === top) w.min = true else front(w)
                }
            }
        }
    }

    // ---------- menu iniciar ----------
    private fun startRect(): RectF {
        val w = minOf(width.toFloat(), 360 * d)
        val h = minOf(height - tbH, 300 * d)
        return RectF(0f, height - tbH - h, w, height - tbH)
    }

    private fun railRect(k: Int): RectF {
        val s = startRect()
        val rs = 36 * d
        if (k == 0) return RectF(s.left, s.top, s.left + 40 * d, s.top + rs)
        val fb = 6 - k
        return RectF(s.left, s.bottom - fb * rs, s.left + 40 * d, s.bottom - (fb - 1) * rs)
    }

    private fun startRows(): List<Triple<String, String, Icon?>> {
        val out = ArrayList<Triple<String, String, Icon?>>()
        var last = ""
        for (ic in allApps()) {
            val letter = ic.name.take(1).uppercase()
            if (letter != last) { out.add(Triple("h", letter, null)); last = letter }
            out.add(Triple("i", ic.name, ic))
        }
        return out
    }

    private fun startRowH(k: String) = if (k == "h") 22 * d else 30 * d

    private fun startMaxScroll(): Float {
        var h = 0f
        for (r in startRows()) h += startRowH(r.first)
        return (h - (startRect().height() - 12 * d)).coerceAtLeast(0f)
    }

    private fun tileList() = listOf(
        Icon("Arquivos", "explorer"), Icon("Navegador", "browser"), Icon("Configurações", "settings"),
        Icon("Calculadora", "calc"), Icon("Paint", "paint"), Icon("Antivírus", "av")
    )

    private fun startTileRect(s: RectF, i: Int): RectF {
        val l = s.left + 200 * d + (i % 2) * 66 * d
        val t = s.top + 30 * d + (i / 2) * 66 * d
        return RectF(l, t, l + 62 * d, t + 62 * d)
    }

    private fun railAction(k: Int) {
        when (k) {
            1 -> {
                val r = railRect(1)
                menu = Menu(r.right, r.top, listOf(
                    item("Alterar configurações da conta") { setPanel(0); openSettings("accounts") },
                    item("Bloquear") { lockPc() },
                    item("Sair") { signOut() }
                ))
            }
            2 -> { setPanel(0); val f = File(rootPath, "Documents"); openExplorer(if (f.isDirectory) f.absolutePath else downloads) }
            3 -> { setPanel(0); val f = File(rootPath, "Pictures"); openExplorer(if (f.isDirectory) f.absolutePath else downloads) }
            4 -> { setPanel(0); openSettings("home") }
            5 -> { val r = railRect(5); powerMenu(r.right, r.top - 60 * d) }
        }
    }

    private fun startClick(x: Float, y: Float): Boolean {
        val s = startRect()
        if (!s.contains(x, y)) { setPanel(0); return false }
        for (k in 0..5) if (railRect(k).contains(x, y)) { railAction(k); return true }
        if (x >= s.left + 40 * d && x < s.left + 190 * d) {
            var yy = s.top + 6 * d - startScroll
            for (r in startRows()) {
                val h = startRowH(r.first)
                if (y >= yy && y < yy + h && r.first == "i") { r.third?.let { launchIcon(it) }; return true }
                yy += h
            }
            return true
        }
        val tl = tileList()
        for (i in tl.indices) if (startTileRect(s, i).contains(x, y)) { launchIcon(tl[i]); return true }
        return true
    }

    // ---------- pesquisa ----------
    private fun searchResults(): List<Icon> {
        val q = searchText.trim().lowercase()
        val out = ArrayList<Icon>()
        for (ic in allApps()) if (q.isEmpty() || ic.name.lowercase().contains(q)) out.add(ic)
        if (q.isNotEmpty()) {
            val fs = File(downloads).listFiles() ?: emptyArray()
            for (f in fs) if (f.name.lowercase().contains(q)) out.add(Icon(f.name, "file", f.absolutePath, "", kindOf(f.extension, f.isDirectory)))
        }
        return out.take(4)
    }

    private fun searchEnter() { searchResults().firstOrNull()?.let { launchIcon(it) } }

    private fun searchClick(x: Float, y: Float): Boolean {
        val s = startRect()
        if (!s.contains(x, y)) { setPanel(0); return false }
        var yy = s.top + 82 * d
        for (ic in searchResults()) {
            if (y >= yy && y < yy + 30 * d) { launchIcon(ic); return true }
            yy += 30 * d
        }
        return true
    }

    // ---------- calendario e central de ações ----------
    private fun calRect(): RectF {
        val w = 236 * d
        val h = minOf(height - tbH, 236 * d)
        return RectF(width - w - 2 * d, height - tbH - h, width - 2 * d, height - tbH)
    }

    private fun calClick(x: Float, y: Float): Boolean {
        val r = calRect()
        if (!r.contains(x, y)) { setPanel(0); return false }
        if (RectF(r.right - 66 * d, r.top + 66 * d, r.right - 36 * d, r.top + 94 * d).contains(x, y)) calOff--
        if (RectF(r.right - 34 * d, r.top + 66 * d, r.right - 4 * d, r.top + 94 * d).contains(x, y)) calOff++
        return true
    }

    private fun actRect(): RectF {
        val w = 240 * d
        val h = minOf(height - tbH, 236 * d)
        return RectF(width - w - 2 * d, height - tbH - h, width - 2 * d, height - tbH)
    }

    private val quick = arrayOf("Rede", "Configurações", "Bloquear", "Navegador", "Arquivos", "Antivírus", "Paint", "Prompt")

    private fun quickRect(i: Int): RectF {
        val r = actRect()
        val tw = (r.width() - 5 * 6 * d) / 4
        val th = 42 * d
        val col = i % 4
        val row = i / 4
        val l = r.left + 6 * d + col * (tw + 6 * d)
        val t = r.bottom - 6 * d - 2 * th - 6 * d + row * (th + 6 * d)
        return RectF(l, t, l + tw, t + th)
    }

    private fun quickRun(i: Int) {
        setPanel(0)
        when (i) {
            0 -> openSettings("net")
            1 -> openSettings("home")
            2 -> lockPc()
            3 -> launchIcon(Icon("Navegador", "browser"))
            4 -> launchIcon(Icon("Arquivos", "explorer"))
            5 -> launchIcon(Icon("Antivírus", "av"))
            6 -> launchIcon(Icon("Paint", "paint"))
            7 -> launchIcon(Icon("Prompt de Comando", "cmd"))
        }
    }

    private fun actionClick(x: Float, y: Float): Boolean {
        val r = actRect()
        if (!r.contains(x, y)) { setPanel(0); return false }
        for (i in quick.indices) if (quickRect(i).contains(x, y)) { quickRun(i); return true }
        return true
    }

    // ---------- visão de tarefas ----------
    private fun tvRect(i: Int, n: Int): RectF {
        val cols = minOf(3, maxOf(1, n))
        val cw = 130 * d; val ch = 86 * d; val gap = 12 * d
        val rows = (n + cols - 1) / cols
        val totalW = cols * cw + (cols - 1) * gap
        val totalH = rows * ch + (rows - 1) * gap
        val x0 = (width - totalW) / 2
        val y0 = (height - tbH - totalH) / 2
        val l = x0 + (i % cols) * (cw + gap)
        val t = y0 + (i / cols) * (ch + gap)
        return RectF(l, t, l + cw, t + ch)
    }

    private fun tvClick(x: Float, y: Float): Boolean {
        val n = minOf(wins.size, 6)
        for (i in 0 until n) if (tvRect(i, n).contains(x, y)) {
            val w = wins[i]
            w.min = false; front(w); setPanel(0)
            return true
        }
        setPanel(0)
        return true
    }

    private fun panelClick(x: Float, y: Float): Boolean = when (panel) {
        1 -> startClick(x, y)
        5 -> searchClick(x, y)
        2 -> calClick(x, y)
        3 -> actionClick(x, y)
        4 -> tvClick(x, y)
        else -> false
    }

    // ---------- login ----------
    private fun avatarC(): FloatArray = if (kbOpen) floatArrayOf(width / 2f, 32 * d) else floatArrayOf(width / 2f, height * 0.28f)
    private fun avatarR() = if (kbOpen) 22 * d else 34 * d

    private fun passBox(): RectF {
        val a = avatarC()
        val top = a[1] + avatarR() + (if (kbOpen) 34 * d else 44 * d)
        return RectF(width / 2f - 110 * d, top, width / 2f + 110 * d, top + 32 * d)
    }

    private fun goBtn(): RectF { val b = passBox(); return RectF(b.right - 32 * d, b.top, b.right, b.bottom) }
    private fun powerBtn() = RectF(width - 46 * d, height - 46 * d, width - 10 * d, height - 10 * d)

    private fun setupBox(i: Int): RectF {
        val y0 = if (kbOpen) 10 * d else height * 0.34f
        val l = width / 2f - 130 * d
        return RectF(l, y0 + i * 44 * d, l + 260 * d, y0 + i * 44 * d + 34 * d)
    }

    private fun setupBtn(): RectF { val b = setupBox(2); return RectF(width / 2f + 30 * d, b.top, width / 2f + 130 * d, b.top + 34 * d) }

    private fun focusLogin() {
        kbOpen = true
        act.openKeyboard(fieldA, true, false, { t -> fieldA = t; invalidate() }, { submitLogin() })
    }

    private fun focusSetup(i: Int) {
        focusF = i
        kbOpen = true
        if (i == 0) act.openKeyboard(fieldA, false, false, { t -> fieldA = t; invalidate() }, { focusSetup(1) })
        else act.openKeyboard(fieldB, true, false, { t -> fieldB = t; invalidate() }, { submitSetup() })
    }

    private fun screenClick(x: Float, y: Float) {
        val m = menu
        if (m != null) { menu = null; menuBtns(m).firstOrNull { it.r.contains(x, y) }?.run?.invoke(); return }
        when (screen) {
            1 -> { screen = 2; loginErr = ""; fieldA = ""; kbOpen = false }
            2 -> {
                if (powerBtn().contains(x, y)) { val r = powerBtn(); powerMenu(r.left - 150 * d, r.top - 70 * d); return }
                if (userPass.isEmpty()) {
                    val b = passBox()
                    if (b.contains(x, y)) submitLogin()
                    return
                }
                if (goBtn().contains(x, y)) { submitLogin(); return }
                if (passBox().contains(x, y)) { focusLogin(); return }
                if (kbOpen) { act.closeKeyboard(); kbOpen = false }
            }
            3 -> {
                if (setupBox(0).contains(x, y)) { focusSetup(0); return }
                if (setupBox(1).contains(x, y)) { focusSetup(1); return }
                if (setupBtn().contains(x, y)) { submitSetup(); return }
                if (kbOpen) { act.closeKeyboard(); kbOpen = false }
            }
        }
    }

    // ---------- ações do mouse ----------
    private fun browserHit(x: Float, y: Float): Win? {
        if (screen != 0) return null
        val w = winAt(x, y) ?: return null
        val top = wins.lastOrNull { !it.min }
        return if (w.type == "browser" && w === top && y >= w.y + titleH) w else null
    }

    private fun click() {
        if (screen != 0) { screenClick(cx, cy); invalidate(); return }
        val x = cx; val y = cy; val h = height.toFloat()
        val m = menu
        if (m != null) {
            menu = null
            menuBtns(m).firstOrNull { it.r.contains(x, y) }?.run?.invoke()
            invalidate(); return
        }
        if (y >= h - tbH) { taskbarClick(x, y); invalidate(); return }
        if (panel != 0 && panelClick(x, y)) { invalidate(); return }
        val w = winAt(x, y)
        if (w != null) {
            front(w)
            if (browserHit(x, y) != null) {
                val t = SystemClock.uptimeMillis()
                act.webTouch(MotionEvent.ACTION_DOWN, x, y, t)
                postDelayed({ act.webTouch(MotionEvent.ACTION_UP, x, y, t) }, 60)
            } else if (y < w.y + titleH) {
                val rel = x - (w.x + w.w)
                when {
                    rel >= -40 * d -> closeWin(w)
                    rel >= -80 * d -> toggleMax(w)
                    rel >= -120 * d -> w.min = true
                }
            } else {
                val b = btns(w).firstOrNull { it.r.contains(x, y) }
                if (b != null) b.run() else contentClick(w, x, y)
            }
            invalidate(); return
        }
        val ic = desktopIcons()
        for (i in ic.indices) {
            if (iconRect(ic[i], i).contains(x, y)) { launchIcon(ic[i]); invalidate(); return }
        }
        invalidate()
    }

    private fun contentClick(w: Win, x: Float, y: Float) {
        when (w.type) {
            "files" -> rowClick(w, x, y)
            "notepad" -> if (y > w.y + titleH + 22 * d) focusNotepad(w)
            "cmd" -> focusCmd(w)
            "prompt" -> act.openKeyboard(w.text, w.pass, false, { t -> w.text = t; invalidate() }, { promptOk(w) })
            "paint" -> paintDot(w, x, y)
        }
    }

    private fun paintRect(w: Win) = RectF(w.x + 4 * d, w.y + titleH + 38 * d, w.x + w.w - 4 * d, w.y + w.h - 4 * d)

    private fun paintStroke(w: Win, x1: Float, y1: Float, x2: Float, y2: Float) {
        val b = w.bmp ?: return
        val r = paintRect(w)
        if (!r.contains(x1, y1) && !r.contains(x2, y2)) return
        val sx = b.width / r.width(); val sy = b.height / r.height()
        val pp = Paint(Paint.ANTI_ALIAS_FLAG)
        pp.color = w.color; pp.strokeWidth = w.brush * sx; pp.strokeCap = Paint.Cap.ROUND; pp.style = Paint.Style.STROKE
        Canvas(b).drawLine((x1 - r.left) * sx, (y1 - r.top) * sy, (x2 - r.left) * sx, (y2 - r.top) * sy, pp)
    }

    private fun paintDot(w: Win, x: Float, y: Float) { paintStroke(w, x, y, x + 0.01f, y) }

    private fun rowClick(w: Win, x: Float, y: Float) {
        val i = rowAt(w, x, y)
        if (i < 0) return
        val now = System.currentTimeMillis()
        if (i == w.sel && now - w.lastT < 450) { w.lastT = 0; openFile(w.files[i], w); return }
        w.sel = i; w.lastT = now
    }

    private fun rightClick() {
        if (screen != 0) return
        setPanel(0); menu = null
        if (cy >= height - tbH) {
            menu = Menu(cx, cy, listOf(
                item("Gerenciador de Tarefas") { launchIcon(Icon("Gerenciador de Tarefas", "taskmgr")) },
                item("Mostrar a área de trabalho") { for (w in wins) w.min = true },
                item("Configurações") { openSettings("home") }
            ))
            invalidate(); return
        }
        val w = winAt(cx, cy)
        if (w != null) {
            if (w.type == "files") { val i = rowAt(w, cx, cy); if (i >= 0) { w.sel = i; fileMenu(w, w.files[i]) } }
            invalidate(); return
        }
        val ic = desktopIcons()
        for (i in ic.indices) {
            if (iconRect(ic[i], i).contains(cx, cy)) {
                val me = ic[i]
                menu = if (me.type == "file") Menu(cx, cy, listOf(item("Abrir") { launchIcon(me) }, item("Remover da tela inicial") { removeShortcut(me.raw) }))
                else Menu(cx, cy, listOf(item("Abrir") { launchIcon(me) }))
                invalidate(); return
            }
        }
        menu = Menu(cx, cy, listOf(
            item("Atualizar") { refreshAll() },
            item("Personalizar") { openSettings("personal") },
            item("Configurações de exibição") { openSettings("system") },
            item("Abrir Arquivos") { openExplorer(null) },
            item("Trocar plano de fundo") { nextWall() }
        ))
        invalidate()
    }

    private fun mouseDown() {
        val x = cx; val y = cy
        if (screen != 0 || y >= height - tbH || menu != null) return
        if (browserHit(x, y) != null) { webDrag = true; webDown = SystemClock.uptimeMillis(); act.webTouch(MotionEvent.ACTION_DOWN, x, y, webDown); return }
        val w = winAt(x, y)
        if (w != null) {
            front(w)
            if (w.type == "paint" && paintRect(w).contains(x, y)) { paintDrag = true; paintLastX = x; paintLastY = y; return }
            if (!w.max) { dragWin = w; dox = x - w.x; doy = y - w.y }
            return
        }
        if (panel != 0) return
        val ic = desktopIcons()
        for (i in ic.indices) {
            val r = iconRect(ic[i], i)
            if (r.contains(x, y)) {
                dragIcon = ic[i]; dox = x - r.left; doy = y - r.top
                iconPos[ic[i].name] = floatArrayOf(r.left, r.top)
                return
            }
        }
    }

    private fun mouseMove() {
        if (webDrag) { act.webTouch(MotionEvent.ACTION_MOVE, cx, cy, webDown); return }
        if (paintDrag) {
            val w = wins.lastOrNull { it.type == "paint" && !it.min }
            if (w != null) paintStroke(w, paintLastX, paintLastY, cx, cy)
            paintLastX = cx; paintLastY = cy
            return
        }
        val di = dragIcon
        if (di != null) {
            iconPos[di.name] = floatArrayOf((cx - dox).coerceIn(0f, width - 72 * d), (cy - doy).coerceIn(0f, height - tbH - 80 * d))
            return
        }
        val w = dragWin ?: return
        w.x = cx - dox
        w.y = (cy - doy).coerceIn(0f, (height - tbH - titleH).coerceAtLeast(0f))
    }

    private fun mouseUp() {
        if (webDrag) { act.webTouch(MotionEvent.ACTION_UP, cx, cy, webDown); webDrag = false }
        paintDrag = false
        val di = dragIcon
        if (di != null) {
            val pos = iconPos[di.name]
            if (pos != null) prefs.edit().putString("ip_" + di.name, (pos[0] / d).toString() + "," + (pos[1] / d).toString()).apply()
        }
        dragIcon = null
        dragWin = null
    }

    // ---------- toque = mouse relativo (touchpad) ----------
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = e.x; lastY = e.y; moved = 0f
                dragging = false; multi = false; consumed = false; downTime = e.eventTime
                postDelayed(longPress, 400)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                multi = true; twoTime = e.eventTime; twoMoved = 0f
                removeCallbacks(longPress)
                if (e.pointerCount >= 2) { twoX = (e.getX(0) + e.getX(1)) / 2; twoY = (e.getY(0) + e.getY(1)) / 2 }
            }
            MotionEvent.ACTION_MOVE -> {
                if (e.pointerCount >= 2) {
                    val ax = (e.getX(0) + e.getX(1)) / 2; val ay = (e.getY(0) + e.getY(1)) / 2
                    val dx = ax - twoX
                    val dy = ay - twoY
                    twoMoved += abs(dx) + abs(dy)
                    twoX = ax; twoY = ay
                    if (browserHit(cx, cy) != null) act.webScroll(dx, dy)
                    val w = if (screen == 0) winAt(cx, cy) else null
                    if (w != null && w.type == "files") {
                        val maxS = (w.files.size * rowH - (w.h - titleH - barH)).coerceAtLeast(0f)
                        w.scroll = (w.scroll - dy).coerceIn(0f, maxS)
                    } else if (w != null && w.type == "settings") {
                        w.scroll = (w.scroll - dy).coerceIn(0f, settingsMaxScroll(w))
                    } else if (screen == 0 && panel == 1 && startRect().contains(cx, cy)) {
                        startScroll = (startScroll - dy).coerceIn(0f, startMaxScroll())
                    }
                    invalidate()
                } else if (!multi) {
                    val dx = e.x - lastX; val dy = e.y - lastY
                    lastX = e.x; lastY = e.y
                    moved += abs(dx) + abs(dy)
                    if (dragging || moved > slop) {
                        removeCallbacks(longPress)
                        cx = (cx + dx * sens).coerceIn(0f, width.toFloat())
                        cy = (cy + dy * sens).coerceIn(0f, height.toFloat())
                        if (dragging) mouseMove()
                        invalidate()
                    }
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (e.pointerCount == 2 && e.eventTime - twoTime < 300 && twoMoved < slop * 1.5f) rightClick()
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                if (consumed) { }
                else if (dragging) { mouseUp(); dragging = false }
                else if (!multi && moved < slop && e.eventTime - downTime < 300) click()
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { removeCallbacks(longPress); mouseUp(); dragging = false }
        }
        return true
    }

    // ---------- desenho: base ----------
    private val cBar = 0xF2101010.toInt()
    private val cStart = 0xF21F1F1F.toInt()

    private fun fl(color: Int) { p.style = Paint.Style.FILL; p.color = color }
    private fun st(color: Int, w: Float) { p.style = Paint.Style.STROKE; p.color = color; p.strokeWidth = w * d; p.strokeCap = Paint.Cap.ROUND }

    private fun txt(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, al: Paint.Align = Paint.Align.LEFT, bold: Boolean = false) {
        p.style = Paint.Style.FILL; p.color = color; p.textSize = size * d; p.textAlign = al
        p.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        c.drawText(s, x, y, p)
    }

    private fun mono(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int) {
        p.style = Paint.Style.FILL; p.color = color; p.textSize = size * d; p.textAlign = Paint.Align.LEFT
        p.typeface = Typeface.MONOSPACE
        c.drawText(s, x, y, p)
        p.typeface = Typeface.DEFAULT
    }

    private fun fit(s: String, maxW: Float, size: Float): String {
        p.textSize = size * d
        if (p.measureText(s) <= maxW) return s
        var n = s.length
        while (n > 1 && p.measureText(s.take(n) + "…") > maxW) n--
        return s.take(n) + "…"
    }

    private fun wrap(s: String, maxW: Float, size: Float): List<String> {
        p.textSize = size * d
        val out = ArrayList<String>()
        for (line in s.split("\n")) {
            var rest = line
            if (rest.isEmpty()) { out.add(""); continue }
            while (rest.isNotEmpty()) {
                val n = maxOf(1, p.breakText(rest, true, maxW, null))
                out.add(rest.take(n)); rest = rest.drop(n)
            }
        }
        return out
    }

    private fun icon(c: Canvas, n: String, r: RectF, tint: Int) {
        val b = ico(n) ?: return
        ip.colorFilter = PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_IN)
        c.drawBitmap(b, null, r, ip)
        ip.colorFilter = null
    }

    private fun pane(c: Canvas, a: Int, vararg pts: Float) {
        val path = Path()
        path.moveTo(pts[0], pts[1])
        var i = 2
        while (i < pts.size) { path.lineTo(pts[i], pts[i + 1]); i += 2 }
        path.close()
        fl(Color.argb(a, 255, 255, 255)); c.drawPath(path, p)
    }

    private fun drawWallpaper(c: Canvas, W: Float, H: Float) {
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(0f, 0f, W, H, walls[wall][0], walls[wall][1], Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W, H, p)
        p.shader = null
        if (wall == 0) {
            val x = W * 0.60f; val y = H * 0.46f; val s = H * 0.55f
            p.shader = RadialGradient(x, y, H * 0.9f, 0x6642A5F5, 0x00000000, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, W, H, p)
            p.shader = null
            pane(c, 70, x - s * 0.95f, y - s * 0.55f, x - s * 0.05f, y - s * 0.70f, x - s * 0.05f, y - s * 0.04f, x - s * 0.95f, y - s * 0.04f)
            pane(c, 90, x + s * 0.05f, y - s * 0.72f, x + s * 0.95f, y - s * 0.88f, x + s * 0.95f, y - s * 0.04f, x + s * 0.05f, y - s * 0.04f)
            pane(c, 55, x - s * 0.95f, y + s * 0.04f, x - s * 0.05f, y + s * 0.04f, x - s * 0.05f, y + s * 0.70f, x - s * 0.95f, y + s * 0.55f)
            pane(c, 75, x + s * 0.05f, y + s * 0.04f, x + s * 0.95f, y + s * 0.04f, x + s * 0.95f, y + s * 0.88f, x + s * 0.05f, y + s * 0.72f)
        }
    }

    private fun drawWallThumb(c: Canvas, r: RectF, i: Int) {
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(r.left, r.top, r.right, r.bottom, walls[i][0], walls[i][1], Shader.TileMode.CLAMP)
        c.drawRect(r, p)
        p.shader = null
        if (i == 0) {
            val w2 = r.width() * 0.16f
            for (k in 0..1) for (j in 0..1) {
                fl(0x55FFFFFF)
                c.drawRect(r.centerX() + (k - 1) * (w2 + 2 * d) + 1 * d, r.centerY() + (j - 1) * (w2 + 2 * d) + 1 * d, r.centerX() + (k - 1) * (w2 + 2 * d) + w2, r.centerY() + (j - 1) * (w2 + 2 * d) + w2, p)
            }
        }
    }

    private fun drawBtn(c: Canvas, b: Btn, size: Float) {
        val r = b.r
        when (b.style) {
            1 -> {}
            2 -> {
                fl(b.data); c.drawCircle(r.centerX(), r.centerY(), r.width() / 2, p)
                st(0xFF888888.toInt(), 1f); c.drawCircle(r.centerX(), r.centerY(), r.width() / 2, p)
                if (accent == b.data) { st(Color.BLACK, 2f); c.drawCircle(r.centerX(), r.centerY(), r.width() / 2 + 3 * d, p) }
                p.style = Paint.Style.FILL
            }
            3 -> {
                drawWallThumb(c, r, b.data)
                if (wall == b.data) st(accent, 3f) else st(0xFFAAAAAA.toInt(), 1f)
                c.drawRect(r, p)
                p.style = Paint.Style.FILL
            }
            4 -> {
                val on = b.data == 1
                fl(if (on) accent else 0xFF777777.toInt())
                c.drawRoundRect(r, r.height() / 2, r.height() / 2, p)
                fl(Color.WHITE)
                c.drawCircle(if (on) r.right - r.height() / 2 else r.left + r.height() / 2, r.centerY(), r.height() / 2 - 3 * d, p)
            }
            9 -> txt(c, b.label, r.centerX(), r.centerY() + size * d / 3, size, Color.BLACK, Paint.Align.CENTER)
            else -> {
                val fill = when (b.style) {
                    6 -> 0xFFFAFAFA.toInt(); 7 -> 0xFFEDEDED.toInt(); 8 -> accent; else -> 0xFFE1E1E1.toInt()
                }
                fl(fill); c.drawRect(r, p)
                if (b.style != 8) { st(if (b.style == 0 || b.style == 5) 0xFFADADAD.toInt() else 0xFFDADADA.toInt(), 1f); c.drawRect(r, p); p.style = Paint.Style.FILL }
                val big = if (b.style >= 5) maxOf(size, 14f) else size
                txt(c, fit(b.label, r.width() - 8 * d, big), r.centerX(), r.centerY() + big * d / 3, big, if (b.style == 8) Color.WHITE else Color.BLACK, Paint.Align.CENTER)
            }
        }
    }

    private fun drawPerson(c: Canvas, x: Float, y: Float, r: Float, bg: Int, fg: Int) {
        fl(bg); c.drawCircle(x, y, r, p)
        c.save()
        val cp = Path(); cp.addCircle(x, y, r, Path.Direction.CW); c.clipPath(cp)
        fl(fg)
        c.drawCircle(x, y - r * 0.18f, r * 0.30f, p)
        c.drawOval(RectF(x - r * 0.62f, y + r * 0.22f, x + r * 0.62f, y + r * 1.25f), p)
        c.restore()
    }

    private fun drawWifiIcon(c: Canvas, x: Float, y: Float, col: Int) {
        st(col, 1.6f)
        for (i in 1..3) { val rr = i * 4 * d; c.drawArc(RectF(x - rr, y + 6 * d - rr, x + rr, y + 6 * d + rr), 225f, 90f, false, p) }
        fl(col); c.drawCircle(x, y + 6 * d, 1.5f * d, p)
    }

    private fun drawPowerIcon(c: Canvas, x: Float, y: Float, col: Int) {
        st(col, 1.8f)
        c.drawArc(RectF(x - 7 * d, y - 6 * d, x + 7 * d, y + 8 * d), -60f, 300f, false, p)
        c.drawLine(x, y - 9 * d, x, y, p)
        p.style = Paint.Style.FILL
    }

    private fun drawMenuPopup(c: Canvas, m: Menu) {
        val bs = menuBtns(m)
        if (bs.isEmpty()) return
        val top = bs.first().r.top; val bottom = bs.last().r.bottom
        val l = bs.first().r.left; val rr = bs.first().r.right
        fl(0xFFF2F2F2.toInt()); c.drawRect(l, top, rr, bottom, p)
        for (b in bs) txt(c, fit(b.label, b.r.width() - 24 * d, 12f), b.r.left + 14 * d, b.r.centerY() + 4 * d, 12f, Color.BLACK)
        st(0xFFBBBBBB.toInt(), 1f); c.drawRect(l, top, rr, bottom, p)
        p.style = Paint.Style.FILL
    }

    private fun drawCursor(c: Canvas) {
        val path = Path()
        path.moveTo(cx, cy); path.lineTo(cx, cy + 17 * d); path.lineTo(cx + 4.5f * d, cy + 13 * d)
        path.lineTo(cx + 8 * d, cy + 20 * d); path.lineTo(cx + 10.5f * d, cy + 19 * d)
        path.lineTo(cx + 7 * d, cy + 12 * d); path.lineTo(cx + 12.5f * d, cy + 12 * d); path.close()
        fl(Color.WHITE); c.drawPath(path, p)
        st(Color.BLACK, 1.2f); c.drawPath(path, p)
        p.style = Paint.Style.FILL
    }

    // ---------- desenho: telas de login ----------
    override fun onDraw(c: Canvas) {
        val W = width.toFloat(); val H = height.toFloat()
        when (screen) {
            1 -> drawLock(c, W, H)
            2 -> drawLogin(c, W, H)
            3 -> drawSetup(c, W, H)
            4 -> drawWelcome(c, W, H)
            else -> drawSession(c, W, H)
        }
        menu?.let { drawMenuPopup(c, it) }
        drawCursor(c)
        val bw = if (screen == 0) wins.lastOrNull { it.type == "browser" && !it.min } else null
        val top = wins.lastOrNull { !it.min }
        val vis = bw != null && bw === top
        val key = if (bw == null) "none" else "$vis ${bw.x} ${bw.y} ${bw.w} ${bw.h}"
        if (key != lastBr) {
            lastBr = key
            post {
                if (bw == null) act.setBrowser(0, 0, 1, 1, false)
                else act.setBrowser(bw.x.toInt(), (bw.y + titleH).toInt(), bw.w.toInt(), (bw.h - titleH).toInt(), vis)
            }
        }
    }

    private fun drawLock(c: Canvas, W: Float, H: Float) {
        drawWallpaper(c, W, H)
        fl(0x33000000); c.drawRect(0f, 0f, W, H, p)
        txt(c, hhmm(), 28 * d, H - 62 * d, 52f, Color.WHITE)
        txt(c, dateLong().replaceFirstChar { it.uppercase() }, 30 * d, H - 34 * d, 17f, Color.WHITE)
        drawWifiIcon(c, W - 70 * d, H - 36 * d, Color.WHITE)
        drawPowerIcon(c, W - 28 * d, H - 28 * d, Color.WHITE)
    }

    private fun drawLogin(c: Canvas, W: Float, H: Float) {
        drawWallpaper(c, W, H)
        fl(0xAA000000.toInt()); c.drawRect(0f, 0f, W, H, p)
        val a = avatarC(); val r = avatarR()
        drawPerson(c, a[0], a[1], r, 0xFFB4B4B4.toInt(), Color.WHITE)
        txt(c, userName, W / 2, a[1] + r + (if (kbOpen) 18 * d else 30 * d), if (kbOpen) 14f else 20f, Color.WHITE, Paint.Align.CENTER)
        val b = passBox()
        if (userPass.isNotEmpty()) {
            fl(Color.WHITE); c.drawRect(b, p)
            val dots = "•".repeat(minOf(fieldA.length, 24))
            if (fieldA.isEmpty()) txt(c, "Senha", b.left + 10 * d, b.centerY() + 5 * d, 14f, 0xFF777777.toInt())
            else txt(c, dots, b.left + 10 * d, b.centerY() + 6 * d, 16f, Color.BLACK)
            val g = goBtn()
            fl(0xFF2B2B2B.toInt()); c.drawRect(g, p)
            st(Color.WHITE, 1.6f)
            c.drawLine(g.centerX() - 6 * d, g.centerY(), g.centerX() + 6 * d, g.centerY(), p)
            c.drawLine(g.centerX() + 1 * d, g.centerY() - 5 * d, g.centerX() + 6 * d, g.centerY(), p)
            c.drawLine(g.centerX() + 1 * d, g.centerY() + 5 * d, g.centerX() + 6 * d, g.centerY(), p)
            p.style = Paint.Style.FILL
        } else {
            fl(accent); c.drawRect(b, p)
            txt(c, "Entrar", b.centerX(), b.centerY() + 5 * d, 14f, Color.WHITE, Paint.Align.CENTER)
        }
        if (loginErr.isNotEmpty()) txt(c, loginErr, W / 2, b.bottom + 22 * d, 12f, Color.WHITE, Paint.Align.CENTER)
        val pb = powerBtn()
        drawWifiIcon(c, pb.left - 20 * d, pb.centerY() - 6 * d, Color.WHITE)
        drawPowerIcon(c, pb.centerX(), pb.centerY(), Color.WHITE)
    }

    private fun drawSetup(c: Canvas, W: Float, H: Float) {
        drawWallpaper(c, W, H)
        fl(0x99000000.toInt()); c.drawRect(0f, 0f, W, H, p)
        if (!kbOpen) {
            txt(c, "Vamos criar sua conta", W / 2, H * 0.18f, 24f, Color.WHITE, Paint.Align.CENTER)
            txt(c, "Quem vai usar este PC?", W / 2, H * 0.18f + 24 * d, 13f, 0xFFDDDDDD.toInt(), Paint.Align.CENTER)
        }
        for (i in 0..1) {
            val b = setupBox(i)
            fl(Color.WHITE); c.drawRect(b, p)
            if (focusF == i && kbOpen) { st(accent, 2f); c.drawRect(b, p); p.style = Paint.Style.FILL }
            val shown = if (i == 0) fieldA else "•".repeat(minOf(fieldB.length, 24))
            val hint = if (i == 0) "Nome de usuário" else "Senha (opcional)"
            if (shown.isEmpty()) txt(c, hint, b.left + 10 * d, b.centerY() + 5 * d, 14f, 0xFF777777.toInt())
            else txt(c, fit(shown, b.width() - 20 * d, 15f), b.left + 10 * d, b.centerY() + 5 * d, 15f, Color.BLACK)
        }
        val bt = setupBtn()
        fl(accent); c.drawRect(bt, p)
        txt(c, "Avançar", bt.centerX(), bt.centerY() + 5 * d, 14f, Color.WHITE, Paint.Align.CENTER)
        if (loginErr.isNotEmpty()) txt(c, loginErr, setupBox(0).left, setupBox(2).top + 22 * d, 12f, Color.WHITE)
    }

    private fun drawWelcome(c: Canvas, W: Float, H: Float) {
        drawWallpaper(c, W, H)
        fl(0x77000000); c.drawRect(0f, 0f, W, H, p)
        val el = SystemClock.uptimeMillis() - welcomeT
        txt(c, "Olá", W / 2, H * 0.40f, 30f, Color.WHITE, Paint.Align.CENTER)
        txt(c, userName, W / 2, H * 0.40f + 30 * d, 18f, Color.WHITE, Paint.Align.CENTER)
        for (i in 0 until 6) {
            val ang = Math.toRadians(((i * 60) + (el / 5) % 360).toDouble())
            val al = 80 + (i * 35)
            fl(Color.argb(minOf(255, al), 255, 255, 255))
            c.drawCircle(W / 2 + (16 * d * cos(ang)).toFloat(), H * 0.72f + (16 * d * sin(ang)).toFloat(), 2.4f * d, p)
        }
        if (el > 1800) { screen = 0; setPanel(0) } else postInvalidateOnAnimation()
    }

    // ---------- desenho: área de trabalho ----------
    private fun drawSession(c: Canvas, W: Float, H: Float) {
        drawWallpaper(c, W, H)
        val ics = desktopIcons()
        ics.forEachIndexed { i, ic -> drawIcon(c, ic, iconRect(ic, i)) }
        val top = wins.lastOrNull { !it.min }
        for (w in wins) if (!w.min) drawWin(c, w, w === top)
        if (panel == 4) drawTaskView(c, W, H)
        drawTaskbar(c, W, H)
        when (panel) {
            1 -> drawStart(c)
            5 -> drawSearch(c)
            2 -> drawCalendar(c)
            3 -> drawAction(c)
        }
    }

    private fun drawIcon(c: Canvas, ic: Icon, r: RectF) {
        icon(c, iconImg(ic), RectF(r.centerX() - 20 * d, r.top + 4 * d, r.centerX() + 20 * d, r.top + 44 * d))
        val l = fit(ic.name, r.width() + 6 * d, 11f)
        txt(c, l, r.centerX() + 1 * d, r.top + 60 * d + 1 * d, 11f, 0xAA000000.toInt(), Paint.Align.CENTER)
        txt(c, l, r.centerX(), r.top + 60 * d, 11f, Color.WHITE, Paint.Align.CENTER)
    }


    private fun drawWinButtons(c: Canvas, w: Win, active: Boolean) {
        val col = if (active) Color.BLACK else 0xFF8A8A8A.toInt()
        val bw = 40 * d
        val cyy = w.y + titleH / 2
        val xr = w.x + w.w
        st(col, 1f)
        val mx = xr - 3 * bw + bw / 2
        c.drawLine(mx - 5 * d, cyy + 2 * d, mx + 5 * d, cyy + 2 * d, p)
        val xx = xr - 2 * bw + bw / 2
        if (w.max) {
            c.drawRect(xx - 5 * d, cyy - 2 * d, xx + 3 * d, cyy + 6 * d, p)
            c.drawLine(xx - 3 * d, cyy - 2 * d, xx - 3 * d, cyy - 5 * d, p)
            c.drawLine(xx - 3 * d, cyy - 5 * d, xx + 5 * d, cyy - 5 * d, p)
            c.drawLine(xx + 5 * d, cyy - 5 * d, xx + 5 * d, cyy + 3 * d, p)
            c.drawLine(xx + 5 * d, cyy + 3 * d, xx + 3 * d, cyy + 3 * d, p)
        } else c.drawRect(xx - 5 * d, cyy - 5 * d, xx + 5 * d, cyy + 5 * d, p)
        val xc = xr - bw + bw / 2
        c.drawLine(xc - 5 * d, cyy - 5 * d, xc + 5 * d, cyy + 5 * d, p)
        c.drawLine(xc - 5 * d, cyy + 5 * d, xc + 5 * d, cyy - 5 * d, p)
        p.style = Paint.Style.FILL
    }

    private fun drawWin(c: Canvas, w: Win, active: Boolean) {
        for (i in 1..5) { fl(Color.argb(10, 0, 0, 0)); c.drawRect(w.x - i * d, w.y - i * d + 3 * d, w.x + w.w + i * d, w.y + w.h + i * d + 3 * d, p) }
        val body = when (w.type) { "calc" -> 0xFFE6E6E6.toInt(); "cmd" -> 0xFF0C0C0C.toInt(); "paint" -> 0xFFF0F0F0.toInt(); else -> Color.WHITE }
        fl(body); c.drawRect(w.x, w.y, w.x + w.w, w.y + w.h, p)
        fl(Color.WHITE); c.drawRect(w.x, w.y, w.x + w.w, w.y + titleH, p)
        icon(c, typeIcon(w.type), RectF(w.x + 8 * d, w.y + 7 * d, w.x + 24 * d, w.y + 23 * d))
        txt(c, fit(w.title, w.w - 190 * d, 12f), w.x + 32 * d, w.y + 20 * d, 12f, if (active) Color.BLACK else 0xFF8A8A8A.toInt())
        drawWinButtons(c, w, active)
        st(if (active) accent else 0xFF9A9A9A.toInt(), 1f); c.drawRect(w.x, w.y, w.x + w.w, w.y + w.h, p)
        p.style = Paint.Style.FILL
        c.save()
        c.clipRect(w.x + 1 * d, w.y + titleH, w.x + w.w - 1 * d, w.y + w.h - 1 * d)
        val x0 = w.x; val y0 = w.y + titleH
        when (w.type) {
            "calc" -> {
                txt(c, w.calc.take(14), x0 + w.w - 12 * d, y0 + 38 * d, 30f, Color.BLACK, Paint.Align.RIGHT)
                for (b in btns(w)) drawBtn(c, b, 15f)
            }
            "files" -> drawFiles(c, w)
            "settings" -> drawSettings(c, w)
            "browser" -> if (active) c.drawRect(w.x, w.y + titleH, w.x + w.w, w.y + w.h, clearP)
            "inst" -> drawInst(c, w)
            "av" -> drawAv(c, w)
            "img" -> {
                val b = w.bmp
                if (b != null) {
                    val aw = w.w - 16 * d; val ah = w.h - titleH - 16 * d
                    val s = minOf(aw / b.width, ah / b.height)
                    val iw = b.width * s; val ih = b.height * s
                    val l = w.x + (w.w - iw) / 2; val t = w.y + titleH + (w.h - titleH - ih) / 2
                    c.drawBitmap(b, null, RectF(l, t, l + iw, t + ih), ip)
                }
            }
            "msg" -> {
                var y = y0 + 26 * d
                for (l in wrap(w.msg, w.w - 24 * d, 12f)) { txt(c, l, x0 + 12 * d, y, 12f, Color.BLACK); y += 18 * d }
            }
            "prompt" -> {
                txt(c, w.msg, x0 + 12 * d, y0 + 24 * d, 13f, Color.BLACK)
                val tb = RectF(x0 + 12 * d, y0 + 34 * d, x0 + w.w - 12 * d, y0 + 64 * d)
                fl(Color.WHITE); c.drawRect(tb, p); st(accent, 1.5f); c.drawRect(tb, p); p.style = Paint.Style.FILL
                val shown = if (w.pass) "•".repeat(w.text.length) else w.text
                txt(c, fit(shown, tb.width() - 16 * d, 14f), tb.left + 8 * d, tb.centerY() + 5 * d, 14f, Color.BLACK)
                for (b in btns(w)) drawBtn(c, b, 13f)
            }
            "notepad" -> drawNotepad(c, w)
            "cmd" -> drawCmd(c, w)
            "taskmgr" -> drawTaskmgr(c, w)
            "paint" -> drawPaint(c, w)
        }
        c.restore()
    }

    private fun drawFiles(c: Canvas, w: Win) {
        val y0 = w.y + titleH
        fl(0xFFF5F6F7.toInt()); c.drawRect(w.x, y0, w.x + w.w, y0 + barH, p)
        for (b in btns(w)) drawBtn(c, b, 12f)
        val ax = w.x + 176 * d
        fl(Color.WHITE); c.drawRect(ax, y0 + 4 * d, w.x + w.w - 6 * d, y0 + barH - 4 * d, p)
        st(0xFFCCCCCC.toInt(), 1f); c.drawRect(ax, y0 + 4 * d, w.x + w.w - 6 * d, y0 + barH - 4 * d, p)
        p.style = Paint.Style.FILL
        val shown = "Este Computador" + w.path.removePrefix(rootPath).replace("/", " > ")
        txt(c, fit(shown, w.w - 196 * d, 11f), ax + 6 * d, y0 + 21 * d, 11f, 0xFF444444.toInt())
        val top = y0 + barH
        c.save()
        c.clipRect(w.x, top, w.x + w.w, w.y + w.h)
        if (w.files.isEmpty()) txt(c, "Esta pasta está vazia (ou falta permissão de arquivos).", w.x + 12 * d, top + 22 * d, 12f, Color.GRAY)
        w.files.forEachIndexed { i, f ->
            val y = top + i * rowH - w.scroll
            if (y + rowH >= top && y <= w.y + w.h) {
                if (i == w.sel) { fl(0xFFCCE8FF.toInt()); c.drawRect(w.x, y, w.x + w.w, y + rowH, p) }
                icon(c, kindIcon(kindOf(f.extension, f.isDirectory)), RectF(w.x + 8 * d, y + 5 * d, w.x + 28 * d, y + 25 * d))
                txt(c, fit(f.name, w.w - 130 * d, 12f), w.x + 36 * d, y + 20 * d, 12f, Color.BLACK)
                if (!f.isDirectory) txt(c, human(f.length()), w.x + w.w - 10 * d, y + 20 * d, 11f, Color.GRAY, Paint.Align.RIGHT)
            }
        }
        c.restore()
    }

    private fun drawSettings(c: Canvas, w: Win) {
        val x0 = w.x; val y0 = w.y + titleH
        if (w.page == "home") {
            txt(c, "Configurações", x0 + 16 * d, y0 + 32 * d, 20f, Color.BLACK)
            tiles.forEachIndexed { i, t ->
                val r = tileRect(w, i)
                fl(0xFFF1F1F1.toInt()); c.drawRect(r, p)
                icon(c, t[3], RectF(r.left + 8 * d, r.top + 9 * d, r.left + 36 * d, r.top + 37 * d))
                txt(c, fit(t[1], r.width() - 48 * d, 12f), r.left + 44 * d, r.top + 21 * d, 12f, Color.BLACK)
                txt(c, fit(t[2], r.width() - 48 * d, 10f), r.left + 44 * d, r.top + 35 * d, 10f, 0xFF666666.toInt())
            }
            return
        }
        val title = tiles.firstOrNull { it[0] == w.page }?.get(1) ?: "Consumo de recursos"
        st(Color.BLACK, 1.6f)
        c.drawLine(x0 + 30 * d, y0 + 22 * d, x0 + 14 * d, y0 + 22 * d, p)
        c.drawLine(x0 + 14 * d, y0 + 22 * d, x0 + 20 * d, y0 + 16 * d, p)
        c.drawLine(x0 + 14 * d, y0 + 22 * d, x0 + 20 * d, y0 + 28 * d, p)
        p.style = Paint.Style.FILL
        txt(c, title, x0 + 44 * d, y0 + 30 * d, 18f, Color.BLACK)
        c.save()
        c.clipRect(x0, y0 + 44 * d, x0 + w.w, w.y + w.h)
        val rx = x0 + 16 * d
        val rr = x0 + w.w - 16 * d
        for ((row, top) in layoutRows(w)) {
            when (row.kind) {
                "info" -> {
                    txt(c, fit(row.label, w.w * 0.55f, 13f), rx, top + 20 * d, 13f, Color.BLACK)
                    if (row.value.isNotEmpty()) txt(c, fit(row.value, w.w * 0.38f, 12f), rr, top + 20 * d, 12f, 0xFF666666.toInt(), Paint.Align.RIGHT)
                    fl(0xFFEAEAEA.toInt()); c.drawRect(rx, top + 29 * d, rr, top + 30 * d, p)
                }
                "step" -> {
                    txt(c, fit(row.label, w.w * 0.4f, 13f), rx, top + 24 * d, 13f, Color.BLACK)
                    txt(c, fit(row.value, 100 * d, 12f), rr - 74 * d, top + 24 * d, 12f, 0xFF444444.toInt(), Paint.Align.CENTER)
                }
                "toggle" -> {
                    txt(c, row.label, rx, top + 24 * d, 13f, Color.BLACK)
                    txt(c, if (row.value == "1") "Ativado" else "Desativado", rr - 54 * d, top + 24 * d, 12f, 0xFF666666.toInt(), Paint.Align.RIGHT)
                }
                "wall" -> txt(c, row.label, rx, top + 62 * d, 11f, 0xFF666666.toInt())
                "color" -> txt(c, row.label, rx, top + 44 * d, 11f, 0xFF666666.toInt())
            }
        }
        for (b in btns(w)) if (b.style != 1 && b.r.bottom > y0 + 44 * d) drawBtn(c, b, 13f)
        c.restore()
    }

    private fun drawInst(c: Canvas, w: Win) {
        var y = w.y + titleH + 24 * d
        for (l in wrap(w.msg, w.w - 24 * d, 13f)) { txt(c, l, w.x + 12 * d, y, 13f, Color.BLACK); y += 19 * d }
        val bx = w.x + 12 * d; val by = w.y + w.h - 86 * d; val bw = w.w - 24 * d
        fl(0xFFD0D0D0.toInt()); c.drawRect(bx, by, bx + bw, by + 14 * d, p)
        fl(accent); c.drawRect(bx, by, bx + bw * w.sel.coerceIn(0, 100) / 100f, by + 14 * d, p)
        txt(c, w.sel.toString() + "%", w.x + w.w / 2, w.y + w.h - 52 * d, 13f, Color.DKGRAY, Paint.Align.CENTER)
        for (b in btns(w)) drawBtn(c, b, 13f)
    }

    private fun drawAv(c: Canvas, w: Win) {
        val f = w.file; val r = w.av
        val x0 = w.x + 12 * d
        var y = w.y + titleH + 24 * d
        if (f == null) {
            for (l in wrap("Segurança do Windows\nAbra o Arquivos, segure um arquivo e escolha Verificar. Programas .exe são verificados antes de abrir.", w.w - 24 * d, 12f)) {
                txt(c, l, x0, y, 12f, Color.BLACK); y += 18 * d
            }
        } else if (r == null) {
            txt(c, "Verificando...", x0, y, 14f, Color.BLACK)
            txt(c, fit(f.name, w.w - 24 * d, 12f), x0, y + 22 * d, 12f, Color.DKGRAY)
        } else {
            val col = when (r.level) { 0 -> 0xFF107C10.toInt(); 1 -> 0xFFF7630C.toInt(); else -> 0xFFE81123.toInt() }
            fl(col); c.drawRect(w.x, w.y + titleH, w.x + w.w, w.y + titleH + 36 * d, p)
            val head = when (r.level) { 0 -> "Nenhuma ameaça encontrada"; 1 -> "Arquivo suspeito"; else -> "Ameaça detectada" }
            icon(c, if (r.level == 0) "info" else "warning", RectF(w.x + 8 * d, w.y + titleH + 5 * d, w.x + 34 * d, w.y + titleH + 31 * d))
            txt(c, head, w.x + 42 * d, w.y + titleH + 24 * d, 15f, Color.WHITE)
            y = w.y + titleH + 58 * d
            txt(c, fit(f.name, w.w - 24 * d, 12f), x0, y, 12f, Color.BLACK); y += 20 * d
            for (m in r.reasons.take(4)) for (l in wrap("- $m", w.w - 24 * d, 11f)) { txt(c, l, x0, y, 11f, Color.DKGRAY); y += 15 * d }
            if (r.sha.isNotEmpty()) txt(c, "SHA-256: " + r.sha.take(16) + "...", x0, w.y + w.h - 50 * d, 10f, Color.GRAY)
        }
        for (b in btns(w)) drawBtn(c, b, 13f)
    }

    private fun drawNotepad(c: Canvas, w: Win) {
        val x0 = w.x; val y0 = w.y + titleH
        fl(Color.WHITE); c.drawRect(x0, y0, x0 + w.w, y0 + 22 * d, p)
        for (b in btns(w)) drawBtn(c, b, 12f)
        val labels = arrayOf("Editar", "Formatar", "Exibir", "Ajuda")
        for (i in labels.indices) txt(c, labels[i], x0 + 70 * d + i * 58 * d, y0 + 15 * d, 12f, 0xFF888888.toInt())
        fl(0xFFE5E5E5.toInt()); c.drawRect(x0, y0 + 22 * d, x0 + w.w, y0 + 23 * d, p)
        val lines = wrap(w.text + "|", w.w - 16 * d, 13f)
        var y = y0 + 40 * d
        val maxLines = ((w.h - titleH - 30 * d) / (17 * d)).toInt()
        val shown = if (lines.size > maxLines) lines.takeLast(maxLines) else lines
        for (l in shown) { mono(c, l, x0 + 8 * d, y, 12f, Color.BLACK); y += 17 * d }
    }

    private fun drawCmd(c: Canvas, w: Win) {
        val x0 = w.x + 8 * d
        val lineH = 15 * d
        val maxLines = ((w.h - titleH - 10 * d) / lineH).toInt()
        val all = ArrayList<String>()
        for (l in w.lines) all.addAll(wrap(l, w.w - 20 * d, 12f))
        all.addAll(wrap(displayPath(if (w.path.isEmpty()) downloads else w.path) + ">" + w.input + "_", w.w - 20 * d, 12f))
        val shown = if (all.size > maxLines) all.takeLast(maxLines) else all
        var y = w.y + titleH + 14 * d
        for (l in shown) { mono(c, l, x0, y, 12f, 0xFFCCCCCC.toInt()); y += lineH }
    }

    private fun drawTaskmgr(c: Canvas, w: Win) {
        val x0 = w.x; val y0 = w.y + titleH
        val ram = act.ramTotal(); val fr = act.ramFree()
        val used = (ram - fr).coerceAtLeast(0L)
        val pc = if (ram > 0) (used * 100 / ram).toInt() else 0
        txt(c, "Desempenho", x0 + 12 * d, y0 + 22 * d, 14f, Color.BLACK, Paint.Align.LEFT, true)
        txt(c, "Memória: " + human(used) + " de " + human(ram) + " (" + pc + "%)", x0 + 12 * d, y0 + 40 * d, 12f, Color.DKGRAY)
        fl(0xFFE0E0E0.toInt()); c.drawRect(x0 + 12 * d, y0 + 46 * d, x0 + w.w - 12 * d, y0 + 56 * d, p)
        fl(accent); c.drawRect(x0 + 12 * d, y0 + 46 * d, x0 + 12 * d + (w.w - 24 * d) * pc / 100f, y0 + 56 * d, p)
        var i = 0
        for (t in wins) {
            if (t === w) continue
            val y = y0 + 64 * d + i * 30 * d
            icon(c, typeIcon(t.type), RectF(x0 + 12 * d, y + 6 * d, x0 + 30 * d, y + 24 * d))
            txt(c, fit(t.title, w.w - 170 * d, 12f), x0 + 38 * d, y + 20 * d, 12f, Color.BLACK)
            i++
        }
        if (i == 0) txt(c, "Nenhum aplicativo aberto.", x0 + 12 * d, y0 + 84 * d, 12f, Color.GRAY)
        for (b in btns(w)) drawBtn(c, b, 11f)
    }

    private fun drawPaint(c: Canvas, w: Win) {
        val x0 = w.x; val y0 = w.y + titleH
        fl(0xFFF5F6F7.toInt()); c.drawRect(x0, y0, x0 + w.w, y0 + 36 * d, p)
        for (b in btns(w)) drawBtn(c, b, 12f)
        txt(c, w.brush.toInt().toString(), x0 + 264 * d, y0 + 23 * d, 12f, Color.BLACK, Paint.Align.CENTER)
        val r = paintRect(w)
        val b = w.bmp
        if (b != null) c.drawBitmap(b, null, r, ip)
        st(0xFFBBBBBB.toInt(), 1f); c.drawRect(r, p); p.style = Paint.Style.FILL
    }

    // ---------- desenho: barra de tarefas e painéis ----------
    private fun drawTaskbar(c: Canvas, W: Float, H: Float) {
        fl(cBar); c.drawRect(0f, H - tbH, W, H, p)
        val r0 = tbRect(0)
        if (panel == 1) { fl(0x33FFFFFF); c.drawRect(r0, p) }
        icon(c, "start", RectF(r0.centerX() - 9 * d, r0.centerY() - 9 * d, r0.centerX() + 9 * d, r0.centerY() + 9 * d), Color.WHITE)
        val r1 = tbRect(1)
        val sb = RectF(r1.left, r1.top + 4 * d, r1.right, r1.bottom - 4 * d)
        fl(if (panel == 5) Color.WHITE else 0xFFE6E6E6.toInt()); c.drawRect(sb, p)
        st(0xFF555555.toInt(), 1.4f)
        c.drawCircle(sb.left + 14 * d, sb.centerY() - 1 * d, 4.5f * d, p)
        c.drawLine(sb.left + 17.5f * d, sb.centerY() + 2.5f * d, sb.left + 21 * d, sb.centerY() + 6 * d, p)
        p.style = Paint.Style.FILL
        txt(c, fit("Digite aqui para pesquisar", sb.width() - 34 * d, 11f), sb.left + 28 * d, sb.centerY() + 4 * d, 11f, 0xFF555555.toInt())
        val r2 = tbRect(2)
        st(0xFF29B6F6.toInt(), 2.2f); c.drawCircle(r2.centerX(), r2.centerY(), 9 * d, p)
        p.style = Paint.Style.FILL
        val r3 = tbRect(3)
        if (panel == 4) { fl(0x33FFFFFF); c.drawRect(r3, p) }
        st(Color.WHITE, 1.2f)
        c.drawRect(r3.centerX() - 8 * d, r3.centerY() - 6 * d, r3.centerX() + 4 * d, r3.centerY() + 4 * d, p)
        c.drawRect(r3.centerX() - 4 * d, r3.centerY() - 3 * d, r3.centerX() + 8 * d, r3.centerY() + 7 * d, p)
        p.style = Paint.Style.FILL
        val top = wins.lastOrNull { !it.min }
        for ((i, w) in wins.withIndex()) {
            val x = appX(i)
            if (x + 40 * d > tbRect(9).left) break
            val act2 = w === top
            fl(if (act2) 0x44FFFFFF else 0x22FFFFFF); c.drawRect(x, H - tbH, x + 40 * d, H, p)
            icon(c, typeIcon(w.type), RectF(x + 9 * d, H - tbH + 9 * d, x + 31 * d, H - tbH + 31 * d))
            fl(if (act2) accent else 0xFFAAAAAA.toInt())
            val lw = if (act2) 24 * d else 12 * d
            c.drawRect(x + 20 * d - lw / 2, H - 3 * d, x + 20 * d + lw / 2, H - 1 * d, p)
        }
        val ch = tbRect(9)
        st(Color.WHITE, 1.2f)
        c.drawLine(ch.centerX() - 4 * d, ch.centerY() + 2 * d, ch.centerX(), ch.centerY() - 2 * d, p)
        c.drawLine(ch.centerX(), ch.centerY() - 2 * d, ch.centerX() + 4 * d, ch.centerY() + 2 * d, p)
        p.style = Paint.Style.FILL
        val wf = tbRect(8); drawWifiIcon(c, wf.centerX(), wf.centerY() - 7 * d, Color.WHITE)
        val vo = tbRect(7)
        fl(Color.WHITE)
        val sp = Path()
        sp.moveTo(vo.centerX() - 7 * d, vo.centerY() - 2 * d); sp.lineTo(vo.centerX() - 3 * d, vo.centerY() - 2 * d)
        sp.lineTo(vo.centerX() + 1 * d, vo.centerY() - 6 * d); sp.lineTo(vo.centerX() + 1 * d, vo.centerY() + 6 * d)
        sp.lineTo(vo.centerX() - 3 * d, vo.centerY() + 2 * d); sp.lineTo(vo.centerX() - 7 * d, vo.centerY() + 2 * d); sp.close()
        c.drawPath(sp, p)
        st(Color.WHITE, 1.3f); c.drawArc(RectF(vo.centerX() - 3 * d, vo.centerY() - 5 * d, vo.centerX() + 7 * d, vo.centerY() + 5 * d), -50f, 100f, false, p)
        p.style = Paint.Style.FILL
        val ck = tbRect(6)
        if (panel == 2) { fl(0x33FFFFFF); c.drawRect(ck, p) }
        txt(c, hhmm(), ck.right - 6 * d, ck.centerY() - 2 * d, 11f, Color.WHITE, Paint.Align.RIGHT)
        txt(c, dateShort(), ck.right - 6 * d, ck.centerY() + 11 * d, 10f, Color.WHITE, Paint.Align.RIGHT)
        val nt = tbRect(5)
        if (panel == 3) { fl(0x33FFFFFF); c.drawRect(nt, p) }
        st(Color.WHITE, 1.3f)
        c.drawRect(nt.centerX() - 8 * d, nt.centerY() - 7 * d, nt.centerX() + 8 * d, nt.centerY() + 4 * d, p)
        c.drawLine(nt.centerX() - 3 * d, nt.centerY() + 4 * d, nt.centerX() - 3 * d, nt.centerY() + 8 * d, p)
        c.drawLine(nt.centerX() - 3 * d, nt.centerY() + 8 * d, nt.centerX() + 2 * d, nt.centerY() + 4 * d, p)
        p.style = Paint.Style.FILL
        fl(0x55FFFFFF); c.drawRect(W - 2 * d, H - tbH, W, H, p)
    }

    private fun drawStart(c: Canvas) {
        val s = startRect()
        fl(cStart); c.drawRect(s, p)
        fl(0xF2101010.toInt()); c.drawRect(s.left, s.top, s.left + 40 * d, s.bottom, p)
        val r0 = railRect(0)
        st(Color.WHITE, 1.6f)
        for (k in -1..1) c.drawLine(r0.centerX() - 7 * d, r0.centerY() + k * 5 * d, r0.centerX() + 7 * d, r0.centerY() + k * 5 * d, p)
        p.style = Paint.Style.FILL
        val ra = railRect(1)
        drawPerson(c, ra.centerX(), ra.centerY(), 10 * d, 0xFF9B9B9B.toInt(), Color.WHITE)
        val rd = railRect(2); icon(c, "doc", RectF(rd.centerX() - 10 * d, rd.centerY() - 10 * d, rd.centerX() + 10 * d, rd.centerY() + 10 * d))
        val rp = railRect(3); icon(c, "image", RectF(rp.centerX() - 10 * d, rp.centerY() - 10 * d, rp.centerX() + 10 * d, rp.centerY() + 10 * d))
        val rs = railRect(4); icon(c, "settings", RectF(rs.centerX() - 10 * d, rs.centerY() - 10 * d, rs.centerX() + 10 * d, rs.centerY() + 10 * d))
        val rw = railRect(5); drawPowerIcon(c, rw.centerX(), rw.centerY(), Color.WHITE)
        c.save()
        c.clipRect(s.left + 40 * d, s.top + 4 * d, s.left + 194 * d, s.bottom - 4 * d)
        var y = s.top + 6 * d - startScroll
        for (r in startRows()) {
            val h = startRowH(r.first)
            if (y + h >= s.top && y <= s.bottom) {
                if (r.first == "h") txt(c, r.second, s.left + 52 * d, y + 16 * d, 12f, 0xFFDDDDDD.toInt(), Paint.Align.LEFT, true)
                else {
                    val ic = r.third
                    if (ic != null) icon(c, iconImg(ic), RectF(s.left + 50 * d, y + 5 * d, s.left + 70 * d, y + 25 * d))
                    txt(c, fit(r.second, 112 * d, 12f), s.left + 78 * d, y + 20 * d, 12f, Color.WHITE)
                }
            }
            y += h
        }
        c.restore()
        txt(c, "Produtividade", s.left + 200 * d, s.top + 20 * d, 12f, 0xFFDDDDDD.toInt())
        val tl = tileList()
        for (i in tl.indices) {
            val r = startTileRect(s, i)
            fl(accent); c.drawRect(r, p)
            icon(c, iconImg(tl[i]), RectF(r.centerX() - 14 * d, r.top + 8 * d, r.centerX() + 14 * d, r.top + 36 * d))
            txt(c, fit(tl[i].name, r.width() - 8 * d, 10f), r.left + 5 * d, r.bottom - 6 * d, 10f, Color.WHITE)
        }
    }

    private fun drawSearch(c: Canvas) {
        val s = startRect()
        fl(cStart); c.drawRect(s, p)
        val fb = RectF(s.left + 10 * d, s.top + 10 * d, s.right - 10 * d, s.top + 42 * d)
        fl(Color.WHITE); c.drawRect(fb, p)
        p.shader = SweepGradient(fb.left + 18 * d, fb.centerY(), intArrayOf(0xFF29B6F6.toInt(), 0xFF7E57C2.toInt(), 0xFF29B6F6.toInt()), null)
        st(Color.WHITE, 2.4f); c.drawCircle(fb.left + 18 * d, fb.centerY(), 8 * d, p)
        p.shader = null
        p.style = Paint.Style.FILL
        if (searchText.isEmpty()) txt(c, "Digite aqui para pesquisar", fb.left + 36 * d, fb.centerY() + 5 * d, 13f, 0xFF777777.toInt())
        else txt(c, fit(searchText, fb.width() - 50 * d, 14f), fb.left + 36 * d, fb.centerY() + 5 * d, 14f, Color.BLACK)
        txt(c, if (searchText.isEmpty()) "Aplicativos sugeridos" else "Melhores correspondências", s.left + 14 * d, s.top + 68 * d, 12f, Color.WHITE, Paint.Align.LEFT, true)
        var y = s.top + 82 * d
        for (ic in searchResults()) {
            icon(c, iconImg(ic), RectF(s.left + 14 * d, y + 4 * d, s.left + 36 * d, y + 26 * d))
            txt(c, fit(ic.name, s.width() - 130 * d, 13f), s.left + 46 * d, y + 20 * d, 13f, Color.WHITE)
            txt(c, if (ic.type == "file") "Arquivo" else "Aplicativo", s.right - 12 * d, y + 20 * d, 11f, 0xFFAAAAAA.toInt(), Paint.Align.RIGHT)
            y += 30 * d
        }
    }

    private fun drawCalendar(c: Canvas) {
        val r = calRect()
        fl(cStart); c.drawRect(r, p)
        txt(c, hhmm(), r.left + 16 * d, r.top + 40 * d, 30f, Color.WHITE)
        txt(c, dateLong().replaceFirstChar { it.uppercase() }, r.left + 16 * d, r.top + 58 * d, 11f, 0xFFDDDDDD.toInt())
        fl(0x33FFFFFF); c.drawRect(r.left + 12 * d, r.top + 64 * d, r.right - 12 * d, r.top + 65 * d, p)
        val cal = Calendar.getInstance()
        val today = cal.get(Calendar.DAY_OF_MONTH)
        cal.set(Calendar.DAY_OF_MONTH, 1)
        cal.add(Calendar.MONTH, calOff)
        val label = SimpleDateFormat("MMMM 'de' yyyy", locale).format(cal.time).replaceFirstChar { it.uppercase() }
        txt(c, label, r.left + 16 * d, r.top + 86 * d, 13f, Color.WHITE, Paint.Align.LEFT, true)
        st(Color.WHITE, 1.4f)
        val ux = r.right - 51 * d; val uy = r.top + 80 * d
        c.drawLine(ux - 4 * d, uy + 2 * d, ux, uy - 2 * d, p); c.drawLine(ux, uy - 2 * d, ux + 4 * d, uy + 2 * d, p)
        val dx = r.right - 19 * d
        c.drawLine(dx - 4 * d, uy - 2 * d, dx, uy + 2 * d, p); c.drawLine(dx, uy + 2 * d, dx + 4 * d, uy - 2 * d, p)
        p.style = Paint.Style.FILL
        val cellW = (r.width() - 24 * d) / 7
        val wd = arrayOf("D", "S", "T", "Q", "Q", "S", "S")
        for (i in 0..6) txt(c, wd[i], r.left + 12 * d + i * cellW + cellW / 2, r.top + 108 * d, 10f, 0xFFAAAAAA.toInt(), Paint.Align.CENTER)
        val first = cal.get(Calendar.DAY_OF_WEEK) - 1
        val days = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        for (dd in 1..days) {
            val idx = first + dd - 1
            val col = idx % 7; val row = idx / 7
            val xx = r.left + 12 * d + col * cellW + cellW / 2
            val yy = r.top + 126 * d + row * 17 * d
            if (calOff == 0 && dd == today) { fl(accent); c.drawCircle(xx, yy - 4 * d, 8 * d, p) }
            txt(c, dd.toString(), xx, yy, 10f, Color.WHITE, Paint.Align.CENTER)
        }
    }

    private fun drawAction(c: Canvas) {
        val r = actRect()
        fl(cStart); c.drawRect(r, p)
        txt(c, "Central de Ações", r.left + 14 * d, r.top + 24 * d, 14f, Color.WHITE, Paint.Align.LEFT, true)
        txt(c, "Nenhuma notificação nova", r.centerX(), r.top + 90 * d, 12f, 0xFFAAAAAA.toInt(), Paint.Align.CENTER)
        val ic = arrayOf("wifi", "settings", "info", "edge", "explorer", "shield", "image", "exe")
        for (i in quick.indices) {
            val q = quickRect(i)
            fl(accent); c.drawRect(q, p)
            icon(c, ic[i], RectF(q.centerX() - 10 * d, q.top + 5 * d, q.centerX() + 10 * d, q.top + 25 * d))
            txt(c, fit(quick[i], q.width() - 4 * d, 9f), q.centerX(), q.bottom - 6 * d, 9f, Color.WHITE, Paint.Align.CENTER)
        }
    }

    private fun drawTaskView(c: Canvas, W: Float, H: Float) {
        fl(0xCC000000.toInt()); c.drawRect(0f, 0f, W, H - tbH, p)
        val n = minOf(wins.size, 6)
        if (n == 0) { txt(c, "Nenhuma janela aberta", W / 2, (H - tbH) / 2, 14f, Color.WHITE, Paint.Align.CENTER); return }
        val top = wins.lastOrNull { !it.min }
        for (i in 0 until n) {
            val r = tvRect(i, n)
            val w = wins[i]
            fl(0xFF2B2B2B.toInt()); c.drawRect(r, p)
            fl(0xFF3C3C3C.toInt()); c.drawRect(r.left + 6 * d, r.top + 26 * d, r.right - 6 * d, r.bottom - 6 * d, p)
            icon(c, typeIcon(w.type), RectF(r.left + 6 * d, r.top + 5 * d, r.left + 22 * d, r.top + 21 * d))
            txt(c, fit(w.title, r.width() - 36 * d, 11f), r.left + 28 * d, r.top + 18 * d, 11f, Color.WHITE)
            if (w === top) { st(accent, 2f); c.drawRect(r, p); p.style = Paint.Style.FILL }
        }
    }
}
