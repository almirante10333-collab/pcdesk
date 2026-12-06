package com.iuu.pcdesk

import android.content.Context
import android.os.SystemClock
import android.graphics.*
import android.os.Environment
import android.view.MotionEvent
import android.view.View
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

@Suppress("DEPRECATION")
class DesktopView(private val act: MainActivity) : View(act) {
    private val d = resources.displayMetrics.density
    private val prefs = act.getSharedPreferences("pc", Context.MODE_PRIVATE)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ip = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val tbH = 44 * d
    private val titleH = 32 * d
    private val slop = 8 * d
    private val rowH = 34 * d
    private val barH = 38 * d
    private val sep = "\u0001"
    private val rootPath = "/storage/emulated/0"
    private val downloads: String get() = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath

    class Win(val type: String, val title: String, var x: Float, var y: Float, var w: Float, var h: Float) {
        var min = false
        var max = false
        var rx = x; var ry = y; var rw = w; var rh = h
        var calc = "0"; var acc = 0.0; var op: String? = null; var fresh = true
        var msg = ""
        var path = ""; var files: Array<File> = emptyArray(); var sel = -1; var scroll = 0f; var lastT = 0L
        var bmp: Bitmap? = null
        var file: File? = null; var av: Antivirus.Result? = null; var auto = false
    }
    class Btn(val r: RectF, val label: String, val run: () -> Unit)
    class Icon(val name: String, val type: String, val path: String = "", val raw: String = "", val kind: String = "")
    class Menu(val x: Float, val y: Float, val items: List<Pair<String, () -> Unit>>)

    private fun item(s: String, f: () -> Unit): Pair<String, () -> Unit> = Pair(s, f)

    private val wins = ArrayList<Win>()
    private var cx = 200f
    private var cy = 200f
    private var startOpen = false
    private var menu: Menu? = null
    private var lastBr = ""
    private var sens = prefs.getFloat("sens", 1.6f)
    private var wall = prefs.getInt("wall", 0)
    private val cache = HashMap<String, Bitmap?>()
    private val clearP = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
    private var engineOk = false
    private var installing = false
    private var webDrag = false
    private var webDown = 0L

    init {
        setLayerType(LAYER_TYPE_HARDWARE, null)
        refreshEngine()
    }

    private fun refreshEngine() {
        Thread { engineOk = EngineInstaller.isInstalled(act); postInvalidate() }.start()
    }

    private fun browserHit(x: Float, y: Float): Win? {
        val w = winAt(x, y) ?: return null
        val top = wins.lastOrNull { !it.min }
        return if (w.type == "browser" && w === top && y >= w.y + titleH) w else null
    }
    private val walls = arrayOf(
        intArrayOf(Color.parseColor("#0078D7"), Color.parseColor("#00B7C3")),
        intArrayOf(Color.parseColor("#1B1B3A"), Color.parseColor("#693668")),
        intArrayOf(Color.parseColor("#134E5E"), Color.parseColor("#71B280")),
        intArrayOf(Color.parseColor("#232526"), Color.parseColor("#616161"))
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
        if (moved < slop && !multi) {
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
        override fun run() { invalidate(); postDelayed(this, 30000) }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); post(tick) }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); removeCallbacks(tick) }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (ow == 0) { cx = w / 2f; cy = h / 2f }
    }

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
        "explorer", "files" -> "explorer"; "browser" -> "edge"; "wifi" -> "wifi"; "av" -> "shield"
        "calc" -> "calc"; "settings", "res" -> "settings"; "img" -> "image"; "inst" -> "settings"; else -> "info"
    }

    private fun icons(): List<Icon> {
        val l = arrayListOf(
            Icon("Arquivos", "explorer"), Icon("Navegador", "browser"), Icon("Wi-Fi", "wifi"),
            Icon("Antivírus", "av"), Icon("Calculadora", "calc"), Icon("Configurações", "settings")
        )
        for (s in (prefs.getStringSet("sc", emptySet()) ?: emptySet()).sorted()) {
            val pt = s.split(sep)
            if (pt.size < 3) continue
            val label = if (pt[1].isEmpty()) pt[0] else pt[0] + "." + pt[1]
            l.add(Icon(label, "file", pt[2], s, kindOf(pt[1], File(pt[2]).isDirectory)))
        }
        return l
    }

    private fun iconImg(ic: Icon) = if (ic.type == "file") kindIcon(ic.kind) else typeIcon(ic.type)

    private fun iconRect(i: Int): RectF {
        val rows = maxOf(1, ((height - tbH - 16 * d) / (88 * d)).toInt())
        val x = 16 * d + (i / rows) * 88 * d
        val y = 16 * d + (i % rows) * 88 * d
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
        val win = Win(type, title, 40 * d + n * 24 * d, 20 * d + n * 24 * d, w * d, h * d)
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

    private fun msgWin(title: String, text: String) { open("msg", title, 320f, 170f).msg = text }

    private fun front(w: Win) { wins.remove(w); wins.add(w) }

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
        when (ic.type) {
            "explorer" -> openExplorer(null)
            "browser" -> openOnce("browser", "Navegador", 520f, 300f)
            "wifi" -> openOnce("wifi", "Wi-Fi", 320f, 260f).msg = act.wifiInfo().joinToString("\n")
            "av" -> openOnce("av", "Antivírus", 340f, 240f)
            "calc" -> openOnce("calc", "Calculadora", 260f, 300f)
            "settings" -> openOnce("settings", "Configurações", 300f, 300f)
            "file" -> {
                val f = File(ic.path)
                if (f.exists()) openFile(f, null) else msgWin("Atalho", "Arquivo não encontrado:\n" + ic.path)
            }
        }
    }

    private fun nextWall() { wall = (wall + 1) % walls.size; prefs.edit().putInt("wall", wall).apply() }
    private fun setSens(v: Float) { sens = v.coerceIn(0.6f, 4f); prefs.edit().putFloat("sens", sens).apply() }

    // ---------- arquivos ----------
    private fun refresh(w: Win) {
        val l = File(w.path).listFiles() ?: emptyArray()
        w.files = l.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })).toTypedArray()
        w.sel = -1; w.scroll = 0f
    }

    fun refreshAll() { wins.filter { it.type == "files" }.forEach { refresh(it) }; invalidate() }

    private fun openExplorer(path: String?): Win {
        val w = openOnce("files", "Arquivos", 440f, 290f)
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
            "web" -> { openOnce("browser", "Navegador", 520f, 300f); act.loadInBrowser("file://" + f.absolutePath) }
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
        open("img", f.name, 420f, 290f).bmp = b
    }

    private fun runExe(f: File) {
        val cores = Runtime.getRuntime().availableProcessors()
        val m = ExeRunner.run(act, f, maxOf(1, cores * pct(1) / 100), cores)
        if (m.isNotEmpty()) msgWin(f.name, m)
    }

    private fun scanFile(f: File, auto: Boolean) {
        val win = open("av", "Antivírus", 340f, 240f)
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
        if (!f.isDirectory) l.add(item("Verificar com antivírus") { scanFile(f, false) })
        if (f.extension.lowercase() == "zip") l.add(item("Extrair aqui") { extractZip(f) })
        l.add(item("Adicionar à tela inicial") { act.askShortcut(f) { n, fm -> addShortcut(n, fm, f.absolutePath) } })
        menu = Menu(cx, cy, l)
    }

    private fun menuBtns(m: Menu): List<Btn> {
        val w = 230 * d
        val h = 34 * d
        val x = m.x.coerceAtMost(width - w).coerceAtLeast(0f)
        val y = m.y.coerceAtMost(height - tbH - m.items.size * h).coerceAtLeast(0f)
        return m.items.mapIndexed { i, it -> Btn(RectF(x, y + i * h, x + w, y + (i + 1) * h), it.first, it.second) }
    }

    private fun human(n: Long): String =
        if (n < 1024) "$n B" else if (n < 1048576) (n / 1024).toString() + " KB"
        else if (n < 1073741824L) String.format(Locale.US, "%.0f MB", n / 1048576.0)
        else String.format(Locale.US, "%.1f GB", n / 1073741824.0)

    // limites de consumo (em % do que o celular tem): 0 = RAM, 1 = processador, 2 = armazenamento do app
    private val limKeys = arrayOf("lim_ram", "lim_cpu", "lim_sto")
    private val limDef = intArrayOf(50, 50, 20)
    private fun pct(k: Int) = prefs.getInt(limKeys[k], limDef[k])
    private fun setPct(k: Int, v: Int) { prefs.edit().putInt(limKeys[k], v.coerceIn(5, 100)).apply() }
    private var engineBytes = -1L
    private fun calcEngineSize() {
        Thread { engineBytes = dirSize(act.filesDir); postInvalidate() }.start()
    }
    private fun dirSize(f: File): Long = if (f.isFile) f.length() else (f.listFiles()?.sumOf { dirSize(it) } ?: 0L)

    // ---------- botões de cada janela ----------
    private fun btns(w: Win): List<Btn> {
        val l = ArrayList<Btn>()
        val x0 = w.x; val y0 = w.y + titleH; val cw = w.w; val ch = w.h - titleH
        when (w.type) {
            "calc" -> {
                val keys = arrayOf("C", "<", "/", "*", "7", "8", "9", "-", "4", "5", "6", "+", "1", "2", "3", "=", "0", ".")
                val top = y0 + 56 * d
                val bw = cw / 4
                val bh = (ch - 56 * d) / 5
                keys.forEachIndexed { i, k ->
                    val col = i % 4; val row = i / 4
                    l.add(Btn(RectF(x0 + col * bw + 2 * d, top + row * bh + 2 * d, x0 + (col + 1) * bw - 2 * d, top + (row + 1) * bh - 2 * d), k) { calcPress(w, k) })
                }
            }
            "files" -> {
                l.add(Btn(RectF(x0 + 4 * d, y0 + 4 * d, x0 + 40 * d, y0 + 34 * d), "<") {
                    val par = File(w.path).parentFile
                    if (par != null && w.path != rootPath && par.absolutePath.startsWith("/storage")) { w.path = par.absolutePath; refresh(w) }
                })
                l.add(Btn(RectF(x0 + 44 * d, y0 + 4 * d, x0 + 124 * d, y0 + 34 * d), "Downloads") { w.path = downloads; refresh(w) })
                l.add(Btn(RectF(x0 + 128 * d, y0 + 4 * d, x0 + 188 * d, y0 + 34 * d), "Início") { w.path = rootPath; refresh(w) })
            }
            "settings" -> {
                l.add(Btn(RectF(x0 + 8 * d, y0 + 8 * d, x0 + cw - 8 * d, y0 + 44 * d), "Trocar papel de parede") { nextWall() })
                l.add(Btn(RectF(x0 + 8 * d, y0 + 52 * d, x0 + cw - 8 * d, y0 + 88 * d), "Mouse mais rápido") { setSens(sens + 0.2f) })
                l.add(Btn(RectF(x0 + 8 * d, y0 + 96 * d, x0 + cw - 8 * d, y0 + 132 * d), "Mouse mais lento") { setSens(sens - 0.2f) })
                l.add(Btn(RectF(x0 + 8 * d, y0 + 140 * d, x0 + cw - 8 * d, y0 + 176 * d), "Consumo de recursos") { openOnce("res", "Recursos", 360f, 290f); calcEngineSize() })
                l.add(Btn(RectF(x0 + 8 * d, y0 + 184 * d, x0 + cw - 8 * d, y0 + 220 * d), if (engineOk) "Motor Wine instalado (reinstalar)" else "Instalar motor Wine") { installEngine() })
            }
            "res" -> {
                for (k in 0..2) {
                    val top = y0 + 8 * d + k * 76 * d
                    l.add(Btn(RectF(x0 + 12 * d, top + 28 * d, x0 + 72 * d, top + 68 * d), "-") { setPct(k, pct(k) - 5) })
                    l.add(Btn(RectF(x0 + cw - 72 * d, top + 28 * d, x0 + cw - 12 * d, top + 68 * d), "+") { setPct(k, pct(k) + 5) })
                }
            }
            "wifi" -> {
                val by = y0 + ch - 104 * d
                l.add(Btn(RectF(x0 + 8 * d, by, x0 + cw - 8 * d, by + 30 * d), "Atualizar") { w.msg = act.wifiInfo().joinToString("\n") })
                l.add(Btn(RectF(x0 + 8 * d, by + 34 * d, x0 + cw - 8 * d, by + 64 * d), "Trocar rede (Wi-Fi do Android)") { act.openWifiSettings() })
                l.add(Btn(RectF(x0 + 8 * d, by + 68 * d, x0 + cw - 8 * d, by + 98 * d), "Abrir navegador") { openOnce("browser", "Navegador", 520f, 300f) })
            }
            "inst" -> {
                if (!installing) l.add(Btn(RectF(x0 + 8 * d, w.y + w.h - 40 * d, x0 + cw - 8 * d, w.y + w.h - 8 * d), "OK") { wins.remove(w) })
            }
            "av" -> {
                val r = w.av
                if (r != null) {
                    val by = w.y + w.h - 40 * d
                    if (w.auto && r.level > 0) {
                        val hw = (cw - 24 * d) / 2
                        l.add(Btn(RectF(x0 + 8 * d, by, x0 + 8 * d + hw, by + 32 * d), "Ficar seguro") { wins.remove(w) })
                        l.add(Btn(RectF(x0 + 16 * d + hw, by, x0 + cw - 8 * d, by + 32 * d), "Executar mesmo assim") { wins.remove(w); w.file?.let { runExe(it) } })
                    } else {
                        l.add(Btn(RectF(x0 + 8 * d, by, x0 + cw - 8 * d, by + 32 * d), "OK") { wins.remove(w) })
                    }
                }
            }
        }
        return l
    }

    private fun calcPress(w: Win, k: String) {
        when {
            k == "C" -> { w.calc = "0"; w.acc = 0.0; w.op = null; w.fresh = true }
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

    // ---------- ações do mouse ----------
    private fun click() {
        val x = cx; val y = cy; val H = height.toFloat()
        val m = menu
        if (m != null) {
            menu = null
            menuBtns(m).firstOrNull { it.r.contains(x, y) }?.run?.invoke()
            invalidate(); return
        }
        if (startOpen) {
            val ic = icons()
            val n = minOf(ic.size, ((H - tbH - 8 * d) / (40 * d)).toInt())
            val top = H - tbH - (n * 40 * d + 8 * d)
            if (x < 240 * d && y >= top && y < H - tbH) {
                val i = ((y - top - 4 * d) / (40 * d)).toInt()
                startOpen = false
                if (i in 0 until n) launchIcon(ic[i])
                invalidate(); return
            }
            if (!(y >= H - tbH && x < 48 * d)) startOpen = false
        }
        if (y >= H - tbH) { taskbarClick(x); invalidate(); return }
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
                    rel >= -40 * d -> wins.remove(w)
                    rel >= -80 * d -> toggleMax(w)
                    rel >= -120 * d -> w.min = true
                }
            } else {
                val b = btns(w).firstOrNull { it.r.contains(x, y) }
                if (b != null) b.run()
                else if (w.type == "files") rowClick(w, x, y)
            }
            invalidate(); return
        }
        val ic = icons()
        for (i in ic.indices) {
            if (iconRect(i).contains(x, y)) { launchIcon(ic[i]); invalidate(); return }
        }
        invalidate()
    }

    private fun rowClick(w: Win, x: Float, y: Float) {
        val i = rowAt(w, x, y)
        if (i < 0) return
        val now = System.currentTimeMillis()
        if (i == w.sel && now - w.lastT < 450) { w.lastT = 0; openFile(w.files[i], w); return }
        w.sel = i; w.lastT = now
    }

    private fun taskbarClick(x: Float) {
        if (x < 48 * d) { startOpen = !startOpen; return }
        startOpen = false
        val i = ((x - 56 * d) / (124 * d)).toInt()
        if (x >= 56 * d && i in wins.indices) {
            val w = wins[i]
            val top = wins.lastOrNull { !it.min }
            if (w.min) { w.min = false; front(w) } else if (w === top) w.min = true else front(w)
        }
    }

    private fun rightClick() {
        startOpen = false; menu = null
        val w = winAt(cx, cy)
        if (w != null) {
            if (w.type == "files") { val i = rowAt(w, cx, cy); if (i >= 0) { w.sel = i; fileMenu(w, w.files[i]) } }
            invalidate(); return
        }
        val ic = icons()
        for (i in ic.indices) {
            if (iconRect(i).contains(cx, cy)) {
                if (ic[i].type == "file") menu = Menu(cx, cy, listOf(item("Remover da tela inicial") { removeShortcut(ic[i].raw) }))
                invalidate(); return
            }
        }
        if (cy < height - tbH) menu = Menu(cx, cy, listOf(item("Trocar papel de parede") { nextWall() }, item("Abrir Arquivos") { openExplorer(null) }))
        invalidate()
    }

    private fun mouseDown() {
        val x = cx; val y = cy
        if (y >= height - tbH) return
        if (browserHit(x, y) != null) { webDrag = true; webDown = SystemClock.uptimeMillis(); act.webTouch(MotionEvent.ACTION_DOWN, x, y, webDown); return }
        val w = winAt(x, y) ?: return
        front(w)
        if (y < w.y + titleH && x < w.x + w.w - 120 * d && !w.max) { dragWin = w; dox = x - w.x; doy = y - w.y }
    }

    private fun mouseMove() {
        if (webDrag) { act.webTouch(MotionEvent.ACTION_MOVE, cx, cy, webDown); return }
        val w = dragWin ?: return
        w.x = cx - dox
        w.y = (cy - doy).coerceIn(0f, (height - tbH - titleH).coerceAtLeast(0f))
    }

    private fun mouseUp() {
        if (webDrag) { act.webTouch(MotionEvent.ACTION_UP, cx, cy, webDown); webDrag = false }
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
                    val w = winAt(cx, cy)
                    if (w != null && w.type == "files") {
                        val maxS = (w.files.size * rowH - (w.h - titleH - barH)).coerceAtLeast(0f)
                        w.scroll = (w.scroll - dy).coerceIn(0f, maxS)
                        invalidate()
                    }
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

    // ---------- desenho ----------
    private fun txt(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, al: Paint.Align = Paint.Align.LEFT) {
        p.style = Paint.Style.FILL; p.color = color; p.textSize = size * d; p.textAlign = al
        c.drawText(s, x, y, p)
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

    private fun drawBtn(c: Canvas, b: Btn, size: Float) {
        p.style = Paint.Style.FILL; p.color = 0xFFD9D9D9.toInt()
        c.drawRoundRect(b.r, 6 * d, 6 * d, p)
        txt(c, fit(b.label, b.r.width() - 8 * d, size), b.r.centerX(), b.r.centerY() + size * d / 3, size, Color.BLACK, Paint.Align.CENTER)
    }

    override fun onDraw(c: Canvas) {
        val W = width.toFloat(); val H = height.toFloat()
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(0f, 0f, W, H, walls[wall][0], walls[wall][1], Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W, H, p)
        p.shader = null
        icons().forEachIndexed { i, ic -> drawIcon(c, ic, iconRect(i)) }
        val top = wins.lastOrNull { !it.min }
        for (w in wins) if (!w.min) drawWin(c, w, w === top)
        drawTaskbar(c, W, H)
        if (startOpen) drawStart(c, H)
        menu?.let { for (b in menuBtns(it)) drawBtn(c, b, 13f) }
        drawCursor(c)
        val bw = wins.lastOrNull { it.type == "browser" && !it.min }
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

    private fun drawIcon(c: Canvas, ic: Icon, r: RectF) {
        icon(c, iconImg(ic), RectF(r.centerX() - 24 * d, r.top + 2 * d, r.centerX() + 24 * d, r.top + 50 * d))
        val l = fit(ic.name, r.width() + 8 * d, 11f)
        txt(c, l, r.centerX(), r.top + 66 * d, 11f, Color.WHITE, Paint.Align.CENTER)
    }

    private fun drawWin(c: Canvas, w: Win, top: Boolean) {
        p.style = Paint.Style.FILL; p.color = 0x55000000
        c.drawRect(w.x + 4 * d, w.y + 4 * d, w.x + w.w + 4 * d, w.y + w.h + 4 * d, p)
        p.color = 0xFFF0F0F0.toInt()
        c.drawRect(w.x, w.y, w.x + w.w, w.y + w.h, p)
        p.color = if (top) 0xFF0078D7.toInt() else 0xFF8A8A8A.toInt()
        c.drawRect(w.x, w.y, w.x + w.w, w.y + titleH, p)
        icon(c, typeIcon(w.type), RectF(w.x + 8 * d, w.y + 6 * d, w.x + 28 * d, w.y + 26 * d))
        txt(c, fit(w.title, w.w - 170 * d, 13f), w.x + 34 * d, w.y + 21 * d, 13f, Color.WHITE)
        val labels = arrayOf("_", "[]", "X")
        for (i in 0..2) {
            val bx = w.x + w.w - (3 - i) * 40 * d
            if (i == 2) { p.style = Paint.Style.FILL; p.color = 0xFFE81123.toInt(); c.drawRect(bx, w.y, bx + 40 * d, w.y + titleH, p) }
            txt(c, labels[i], bx + 20 * d, w.y + 21 * d, 13f, Color.WHITE, Paint.Align.CENTER)
        }
        c.save()
        c.clipRect(w.x, w.y + titleH, w.x + w.w, w.y + w.h)
        when (w.type) {
            "calc" -> {
                p.style = Paint.Style.FILL; p.color = 0xFF202020.toInt()
                c.drawRect(w.x + 8 * d, w.y + titleH + 8 * d, w.x + w.w - 8 * d, w.y + titleH + 52 * d, p)
                txt(c, w.calc.take(14), w.x + w.w - 16 * d, w.y + titleH + 40 * d, 26f, Color.WHITE, Paint.Align.RIGHT)
                for (b in btns(w)) drawBtn(c, b, 18f)
            }
            "files" -> drawFiles(c, w)
            "settings" -> {
                for (b in btns(w)) drawBtn(c, b, 13f)
                txt(c, "Velocidade do mouse: " + String.format(Locale.US, "%.1f", sens) + "x", w.x + 12 * d, w.y + titleH + 240 * d, 12f, Color.DKGRAY)
                txt(c, "Motor Wine: " + (if (engineOk) "instalado" else "não instalado"), w.x + 12 * d, w.y + titleH + 258 * d, 12f, Color.DKGRAY)
            }
            "res" -> drawRes(c, w)
            "browser" -> if (top) c.drawRect(w.x, w.y + titleH, w.x + w.w, w.y + w.h, clearP)
            "inst" -> drawInst(c, w)
            "wifi" -> {
                var y = w.y + titleH + 24 * d
                for (l in wrap(w.msg, w.w - 24 * d, 13f)) { txt(c, l, w.x + 12 * d, y, 13f, Color.BLACK); y += 19 * d }
                for (b in btns(w)) drawBtn(c, b, 13f)
            }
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
                var y = w.y + titleH + 24 * d
                for (l in wrap(w.msg, w.w - 24 * d, 12f)) { txt(c, l, w.x + 12 * d, y, 12f, Color.BLACK); y += 18 * d }
            }
        }
        c.restore()
    }

    private fun drawInst(c: Canvas, w: Win) {
        var y = w.y + titleH + 24 * d
        for (l in wrap(w.msg, w.w - 24 * d, 13f)) { txt(c, l, w.x + 12 * d, y, 13f, Color.BLACK); y += 19 * d }
        val bx = w.x + 12 * d; val by = w.y + w.h - 86 * d; val bw = w.w - 24 * d
        p.style = Paint.Style.FILL; p.color = 0xFFD0D0D0.toInt()
        c.drawRect(bx, by, bx + bw, by + 16 * d, p)
        p.color = 0xFF0078D7.toInt()
        c.drawRect(bx, by, bx + bw * w.sel.coerceIn(0, 100) / 100f, by + 16 * d, p)
        txt(c, w.sel.toString() + "%", w.x + w.w / 2, w.y + w.h - 52 * d, 13f, Color.DKGRAY, Paint.Align.CENTER)
        for (b in btns(w)) drawBtn(c, b, 13f)
    }

    private fun installEngine() {
        if (installing) return
        installing = true
        act.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val w = open("inst", "Motor Wine", 340f, 190f)
        w.msg = "Preparando..."; w.sel = 0
        EngineInstaller.install(act,
            { p, t -> w.sel = p; w.msg = t; invalidate() },
            { ok, m ->
                installing = false
                act.window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                if (ok) { w.sel = 100; w.msg = "Pronto! O motor Wine está instalado. Já dá para abrir programas .exe." }
                else w.msg = m
                refreshEngine()
                invalidate()
            })
    }

    private fun drawRes(c: Canvas, w: Win) {
        val ram = act.ramTotal()
        val cores = Runtime.getRuntime().availableProcessors()
        val free = act.storageFree()
        val lines = arrayOf(
            "Memória (RAM): " + human(ram * pct(0) / 100) + " de " + human(ram),
            "Processador: " + maxOf(1, cores * pct(1) / 100) + " de " + cores + " núcleos",
            "Armazenamento do app: até " + human(free * pct(2) / 100) + " de " + human(free) + " livres"
        )
        for (k in 0..2) {
            val top = w.y + titleH + 8 * d + k * 76 * d
            txt(c, fit(lines[k], w.w - 24 * d, 12f), w.x + 12 * d, top + 16 * d, 12f, Color.BLACK)
            txt(c, pct(k).toString() + "%", w.x + w.w / 2, top + 55 * d, 18f, Color.BLACK, Paint.Align.CENTER)
        }
        txt(c, "Motor Wine instalado: " + (if (engineBytes < 0) "calculando..." else human(engineBytes)), w.x + 12 * d, w.y + w.h - 10 * d, 10f, Color.GRAY)
        for (b in btns(w)) drawBtn(c, b, 18f)
    }

    private fun drawFiles(c: Canvas, w: Win) {
        for (b in btns(w)) drawBtn(c, b, 12f)
        val shown = "Armazenamento" + w.path.removePrefix(rootPath)
        txt(c, fit(shown, w.w - 200 * d, 11f), w.x + 196 * d, w.y + titleH + 24 * d, 11f, Color.DKGRAY)
        val top = w.y + titleH + barH
        c.save()
        c.clipRect(w.x, top, w.x + w.w, w.y + w.h)
        if (w.files.isEmpty()) txt(c, "Pasta vazia (ou sem permissão de arquivos)", w.x + 12 * d, top + 24 * d, 12f, Color.GRAY)
        w.files.forEachIndexed { i, f ->
            val y = top + i * rowH - w.scroll
            if (y + rowH >= top && y <= w.y + w.h) {
                if (i == w.sel) { p.style = Paint.Style.FILL; p.color = 0xFFCCE8FF.toInt(); c.drawRect(w.x, y, w.x + w.w, y + rowH, p) }
                icon(c, kindIcon(kindOf(f.extension, f.isDirectory)), RectF(w.x + 8 * d, y + 5 * d, w.x + 32 * d, y + 29 * d))
                txt(c, fit(f.name, w.w - 130 * d, 13f), w.x + 40 * d, y + 22 * d, 13f, Color.BLACK)
                if (!f.isDirectory) txt(c, human(f.length()), w.x + w.w - 10 * d, y + 22 * d, 11f, Color.GRAY, Paint.Align.RIGHT)
            }
        }
        c.restore()
    }

    private fun drawAv(c: Canvas, w: Win) {
        val f = w.file; val r = w.av
        val x0 = w.x + 12 * d
        var y = w.y + titleH + 24 * d
        if (f == null) {
            for (l in wrap("Antivírus PC Desk\nAbra o Arquivos, segure um arquivo e escolha Verificar com antivírus. Programas .exe são verificados antes de abrir.", w.w - 24 * d, 12f)) {
                txt(c, l, x0, y, 12f, Color.BLACK); y += 18 * d
            }
        } else if (r == null) {
            txt(c, "Verificando...", x0, y, 14f, Color.BLACK)
            txt(c, fit(f.name, w.w - 24 * d, 12f), x0, y + 22 * d, 12f, Color.DKGRAY)
        } else {
            val col = when (r.level) { 0 -> 0xFF2E9E4F.toInt(); 1 -> 0xFFE8A317.toInt(); else -> 0xFFD13438.toInt() }
            p.style = Paint.Style.FILL; p.color = col
            c.drawRect(w.x, w.y + titleH, w.x + w.w, w.y + titleH + 34 * d, p)
            val head = when (r.level) { 0 -> "Nenhuma ameaça encontrada"; 1 -> "Arquivo suspeito"; else -> "Arquivo perigoso" }
            icon(c, if (r.level == 0) "info" else "warning", RectF(w.x + 8 * d, w.y + titleH + 4 * d, w.x + 34 * d, w.y + titleH + 30 * d))
            txt(c, head, w.x + 42 * d, w.y + titleH + 23 * d, 15f, Color.WHITE)
            y = w.y + titleH + 56 * d
            txt(c, fit(f.name, w.w - 24 * d, 12f), x0, y, 12f, Color.BLACK); y += 20 * d
            for (m in r.reasons.take(4)) for (l in wrap("- $m", w.w - 24 * d, 11f)) { txt(c, l, x0, y, 11f, Color.DKGRAY); y += 15 * d }
            if (r.sha.isNotEmpty()) txt(c, "SHA-256: " + r.sha.take(16) + "...", x0, w.y + w.h - 50 * d, 10f, Color.GRAY)
        }
        for (b in btns(w)) drawBtn(c, b, 13f)
    }

    private fun drawTaskbar(c: Canvas, W: Float, H: Float) {
        p.style = Paint.Style.FILL; p.color = 0xEE1F1F1F.toInt()
        c.drawRect(0f, H - tbH, W, H, p)
        if (startOpen) { p.color = 0xFF3A3A3A.toInt(); c.drawRect(0f, H - tbH, 48 * d, H, p) }
        icon(c, "start", RectF(8 * d, H - tbH + 6 * d, 40 * d, H - 6 * d))
        val top = wins.lastOrNull { !it.min }
        wins.forEachIndexed { i, w ->
            val x = 56 * d + i * 124 * d
            p.style = Paint.Style.FILL
            p.color = if (w === top) 0xFF4A4A4A.toInt() else 0xFF2E2E2E.toInt()
            c.drawRect(x, H - tbH + 4 * d, x + 120 * d, H - 4 * d, p)
            icon(c, typeIcon(w.type), RectF(x + 6 * d, H - tbH + 12 * d, x + 26 * d, H - 12 * d))
            txt(c, fit(w.title, 82 * d, 12f), x + 32 * d, H - tbH + 26 * d, 12f, Color.WHITE)
        }
        txt(c, SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date()), W - 12 * d, H - tbH + 27 * d, 14f, Color.WHITE, Paint.Align.RIGHT)
    }

    private fun drawStart(c: Canvas, H: Float) {
        val ic = icons()
        val n = minOf(ic.size, ((H - tbH - 8 * d) / (40 * d)).toInt())
        val top = H - tbH - (n * 40 * d + 8 * d)
        p.style = Paint.Style.FILL; p.color = 0xF0202020.toInt()
        c.drawRect(0f, top, 240 * d, H - tbH, p)
        for (i in 0 until n) {
            val y = top + 4 * d + i * 40 * d
            icon(c, iconImg(ic[i]), RectF(12 * d, y + 6 * d, 40 * d, y + 34 * d))
            txt(c, fit(ic[i].name, 180 * d, 14f), 50 * d, y + 26 * d, 14f, Color.WHITE)
        }
    }

    private fun drawCursor(c: Canvas) {
        val path = Path()
        path.moveTo(cx, cy); path.lineTo(cx, cy + 17 * d); path.lineTo(cx + 4.5f * d, cy + 13 * d)
        path.lineTo(cx + 8 * d, cy + 20 * d); path.lineTo(cx + 10.5f * d, cy + 19 * d)
        path.lineTo(cx + 7 * d, cy + 12 * d); path.lineTo(cx + 12.5f * d, cy + 12 * d); path.close()
        p.style = Paint.Style.FILL; p.color = Color.WHITE; c.drawPath(path, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * d; p.color = Color.BLACK; c.drawPath(path, p)
        p.style = Paint.Style.FILL
    }
}
