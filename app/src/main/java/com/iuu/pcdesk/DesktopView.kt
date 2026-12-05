package com.iuu.pcdesk

import android.content.Context
import android.graphics.*
import android.net.Uri
import android.view.MotionEvent
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

class DesktopView(private val act: MainActivity) : View(act) {
    private val d = resources.displayMetrics.density
    private val prefs = act.getSharedPreferences("pc", Context.MODE_PRIVATE)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tbH = 44 * d
    private val titleH = 32 * d
    private val slop = 8 * d
    private val sep = "\u0001"

    class Win(val type: String, val title: String, var x: Float, var y: Float, var w: Float, var h: Float) {
        var min = false
        var max = false
        var rx = x; var ry = y; var rw = w; var rh = h
        var calc = "0"; var acc = 0.0; var op: String? = null; var fresh = true
        var msg = ""
    }
    class Btn(val r: RectF, val label: String, val run: () -> Unit)
    class Icon(val name: String, val type: String, val uri: String = "")

    private val wins = ArrayList<Win>()
    private var cx = 200f
    private var cy = 200f
    private var startOpen = false
    private var ctx: Pair<Float, Float>? = null
    private var sens = prefs.getFloat("sens", 1.6f)
    private var wall = prefs.getInt("wall", 0)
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
    private var moved = 0f
    private var dragging = false
    private var multi = false
    private var dragWin: Win? = null
    private var dox = 0f
    private var doy = 0f
    private val longPress = Runnable {
        if (moved < slop && !multi) {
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

    // ---------- programas ----------
    fun addExe(name: String, uri: String) {
        val set = HashSet(prefs.getStringSet("exes", emptySet()) ?: emptySet())
        set.add(name + sep + uri)
        prefs.edit().putStringSet("exes", set).apply()
        invalidate()
    }

    private fun icons(): List<Icon> {
        val l = arrayListOf(Icon("Calculadora", "calc"), Icon("Arquivos", "files"), Icon("Configurações", "settings"))
        for (s in (prefs.getStringSet("exes", emptySet()) ?: emptySet()).sorted()) {
            val i = s.indexOf(sep)
            if (i > 0) l.add(Icon(s.substring(0, i), "exe", s.substring(i + 1)))
        }
        return l
    }

    private fun iconRect(i: Int): RectF {
        val rows = maxOf(1, ((height - tbH - 16 * d) / (88 * d)).toInt())
        val x = 16 * d + (i / rows) * 88 * d
        val y = 16 * d + (i % rows) * 88 * d
        return RectF(x, y, x + 72 * d, y + 80 * d)
    }

    private fun launchIcon(ic: Icon) {
        when (ic.type) {
            "calc" -> openOnce("calc", "Calculadora", 260f, 300f)
            "files" -> openOnce("files", "Arquivos", 320f, 260f)
            "settings" -> openOnce("settings", "Configurações", 300f, 200f)
            "exe" -> {
                val w = open("msg", ic.name, 320f, 160f)
                w.msg = ExeRunner.run(act, ic.name, Uri.parse(ic.uri))
            }
        }
    }

    private fun open(type: String, title: String, w: Float, h: Float): Win {
        val n = wins.size
        val win = Win(type, title, 40 * d + n * 24 * d, 20 * d + n * 24 * d, w * d, h * d)
        win.y = minOf(win.y, (height - tbH - win.h).coerceAtLeast(0f))
        wins.add(win)
        return win
    }

    private fun openOnce(type: String, title: String, w: Float, h: Float) {
        val e = wins.firstOrNull { it.type == type }
        if (e != null) { e.min = false; front(e) } else open(type, title, w, h)
    }

    private fun front(w: Win) { wins.remove(w); wins.add(w) }

    private fun toggleMax(w: Win) {
        if (!w.max) {
            w.rx = w.x; w.ry = w.y; w.rw = w.w; w.rh = w.h
            w.x = 0f; w.y = 0f; w.w = width.toFloat(); w.h = height - tbH; w.max = true
        } else {
            w.x = w.rx; w.y = w.ry; w.w = w.rw; w.h = w.rh; w.max = false
        }
    }

    private fun nextWall() { wall = (wall + 1) % walls.size; prefs.edit().putInt("wall", wall).apply() }
    private fun setSens(v: Float) { sens = v.coerceIn(0.6f, 4f); prefs.edit().putFloat("sens", sens).apply() }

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
                l.add(Btn(RectF(x0 + 8 * d, y0 + 8 * d, x0 + cw - 8 * d, y0 + 44 * d), "Abrir .exe do celular...") { act.pickExe() })
                icons().filter { it.type == "exe" }.forEachIndexed { i, ic ->
                    val t = y0 + 54 * d + i * 34 * d
                    l.add(Btn(RectF(x0 + 8 * d, t, x0 + cw - 8 * d, t + 30 * d), "> " + ic.name) { launchIcon(ic) })
                }
            }
            "settings" -> {
                l.add(Btn(RectF(x0 + 8 * d, y0 + 8 * d, x0 + cw - 8 * d, y0 + 44 * d), "Trocar papel de parede") { nextWall() })
                l.add(Btn(RectF(x0 + 8 * d, y0 + 52 * d, x0 + cw - 8 * d, y0 + 88 * d), "Mouse mais rápido") { setSens(sens + 0.2f) })
                l.add(Btn(RectF(x0 + 8 * d, y0 + 96 * d, x0 + cw - 8 * d, y0 + 132 * d), "Mouse mais lento") { setSens(sens - 0.2f) })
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
        val c = ctx
        if (c != null) {
            ctx = null
            val items = ctxItems(c)
            items.firstOrNull { it.r.contains(x, y) }?.run?.invoke()
            invalidate(); return
        }
        if (startOpen) {
            val ic = icons()
            val n = minOf(ic.size, ((H - tbH - 8 * d) / (40 * d)).toInt())
            val top = H - tbH - (n * 40 * d + 8 * d)
            if (x < 240 * d && y >= top && y < H - tbH) {
                val i = ((y - top - 4 * d) / (40 * d)).toInt()
                if (i in 0 until n) launchIcon(ic[i])
                startOpen = false; invalidate(); return
            }
            if (!(y >= H - tbH && x < 48 * d)) startOpen = false
        }
        if (y >= H - tbH) { taskbarClick(x); invalidate(); return }
        for (w in wins.asReversed()) {
            if (w.min) continue
            if (x >= w.x && x <= w.x + w.w && y >= w.y && y <= w.y + w.h) {
                front(w)
                if (y < w.y + titleH) {
                    val rel = x - (w.x + w.w)
                    when {
                        rel >= -40 * d -> wins.remove(w)
                        rel >= -80 * d -> toggleMax(w)
                        rel >= -120 * d -> w.min = true
                    }
                } else {
                    btns(w).firstOrNull { it.r.contains(x, y) }?.run?.invoke()
                }
                invalidate(); return
            }
        }
        val ic = icons()
        for (i in ic.indices) {
            if (iconRect(i).contains(x, y)) { launchIcon(ic[i]); invalidate(); return }
        }
        invalidate()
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

    private fun rightClick() { ctx = Pair(cx, cy); startOpen = false; invalidate() }

    private fun ctxItems(c: Pair<Float, Float>): List<Btn> {
        val w = 210 * d; val h = 34 * d
        val x = c.first.coerceAtMost(width - w)
        val y = c.second.coerceAtMost(height - tbH - 2 * h)
        return listOf(
            Btn(RectF(x, y, x + w, y + h), "Trocar papel de parede") { nextWall() },
            Btn(RectF(x, y + h, x + w, y + 2 * h), "Abrir .exe...") { act.pickExe() }
        )
    }

    private fun mouseDown() {
        val x = cx; val y = cy
        if (y >= height - tbH) return
        for (w in wins.asReversed()) {
            if (w.min) continue
            if (x >= w.x && x <= w.x + w.w && y >= w.y && y <= w.y + w.h) {
                front(w)
                if (y < w.y + titleH && x < w.x + w.w - 120 * d && !w.max) {
                    dragWin = w; dox = x - w.x; doy = y - w.y
                }
                return
            }
        }
    }

    private fun mouseMove() {
        val w = dragWin ?: return
        w.x = cx - dox
        w.y = (cy - doy).coerceIn(0f, (height - tbH - titleH).coerceAtLeast(0f))
    }

    private fun mouseUp() { dragWin = null }

    // ---------- toque = mouse relativo (touchpad) ----------
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = e.x; lastY = e.y; moved = 0f
                dragging = false; multi = false; downTime = e.eventTime
                postDelayed(longPress, 400)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                multi = true; twoTime = e.eventTime
                removeCallbacks(longPress)
            }
            MotionEvent.ACTION_MOVE -> {
                if (e.pointerCount == 1 && !multi) {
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
                if (e.pointerCount == 2 && e.eventTime - twoTime < 300) rightClick()
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                if (dragging) { mouseUp(); dragging = false }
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

    private fun drawBtn(c: Canvas, b: Btn, size: Float) {
        p.style = Paint.Style.FILL; p.color = 0xFFD9D9D9.toInt()
        c.drawRoundRect(b.r, 6 * d, 6 * d, p)
        txt(c, b.label.take(30), b.r.centerX(), b.r.centerY() + size * d / 3, size, Color.BLACK, Paint.Align.CENTER)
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
        ctx?.let { for (b in ctxItems(it)) drawBtn(c, b, 13f) }
        drawCursor(c)
    }

    private fun drawIcon(c: Canvas, ic: Icon, r: RectF) {
        val col = when (ic.type) {
            "calc" -> 0xFF2D7D46.toInt(); "files" -> 0xFFE8A317.toInt()
            "settings" -> 0xFF5A5A5A.toInt(); else -> 0xFF8E44AD.toInt()
        }
        val sq = RectF(r.centerX() - 22 * d, r.top + 4 * d, r.centerX() + 22 * d, r.top + 48 * d)
        p.style = Paint.Style.FILL; p.color = col
        c.drawRoundRect(sq, 8 * d, 8 * d, p)
        txt(c, ic.name.take(1).uppercase(), sq.centerX(), sq.centerY() + 9 * d, 26f, Color.WHITE, Paint.Align.CENTER)
        txt(c, ic.name.take(12), r.centerX(), r.top + 66 * d, 11f, Color.WHITE, Paint.Align.CENTER)
    }

    private fun drawWin(c: Canvas, w: Win, top: Boolean) {
        p.style = Paint.Style.FILL; p.color = 0x55000000
        c.drawRect(w.x + 4 * d, w.y + 4 * d, w.x + w.w + 4 * d, w.y + w.h + 4 * d, p)
        p.color = 0xFFF0F0F0.toInt()
        c.drawRect(w.x, w.y, w.x + w.w, w.y + w.h, p)
        p.color = if (top) 0xFF0078D7.toInt() else 0xFF8A8A8A.toInt()
        c.drawRect(w.x, w.y, w.x + w.w, w.y + titleH, p)
        txt(c, w.title, w.x + 10 * d, w.y + 21 * d, 13f, Color.WHITE)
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
            "files" -> {
                for (b in btns(w)) drawBtn(c, b, 13f)
                if (icons().none { it.type == "exe" })
                    txt(c, "Nenhum programa ainda.", w.x + 12 * d, w.y + titleH + 70 * d, 12f, Color.DKGRAY)
            }
            "settings" -> {
                for (b in btns(w)) drawBtn(c, b, 13f)
                txt(c, "Velocidade do mouse: " + String.format(Locale.US, "%.1f", sens) + "x", w.x + 12 * d, w.y + titleH + 156 * d, 12f, Color.DKGRAY)
            }
            "msg" -> {
                var y = w.y + titleH + 24 * d
                for (line in w.msg.split("\n")) { txt(c, line, w.x + 12 * d, y, 12f, Color.BLACK); y += 20 * d }
            }
        }
        c.restore()
    }

    private fun drawTaskbar(c: Canvas, W: Float, H: Float) {
        p.style = Paint.Style.FILL; p.color = 0xEE1F1F1F.toInt()
        c.drawRect(0f, H - tbH, W, H, p)
        p.color = if (startOpen) 0xFF3A3A3A.toInt() else 0x00000000
        c.drawRect(0f, H - tbH, 48 * d, H, p)
        p.color = 0xFF00A4EF.toInt()
        val s = 8 * d; val ox = 14 * d; val oy = H - tbH + 14 * d
        c.drawRect(ox, oy, ox + s, oy + s, p); c.drawRect(ox + s + 2 * d, oy, ox + 2 * s + 2 * d, oy + s, p)
        c.drawRect(ox, oy + s + 2 * d, ox + s, oy + 2 * s + 2 * d, p); c.drawRect(ox + s + 2 * d, oy + s + 2 * d, ox + 2 * s + 2 * d, oy + 2 * s + 2 * d, p)
        val top = wins.lastOrNull { !it.min }
        wins.forEachIndexed { i, w ->
            val x = 56 * d + i * 124 * d
            p.style = Paint.Style.FILL
            p.color = if (w === top) 0xFF4A4A4A.toInt() else 0xFF2E2E2E.toInt()
            c.drawRect(x, H - tbH + 4 * d, x + 120 * d, H - 4 * d, p)
            txt(c, w.title.take(14), x + 8 * d, H - tbH + 26 * d, 12f, Color.WHITE)
        }
        txt(c, SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date()), W - 12 * d, H - tbH + 27 * d, 14f, Color.WHITE, Paint.Align.RIGHT)
    }

    private fun drawStart(c: Canvas, H: Float) {
        val ic = icons()
        val n = minOf(ic.size, ((H - tbH - 8 * d) / (40 * d)).toInt())
        val top = H - tbH - (n * 40 * d + 8 * d)
        p.style = Paint.Style.FILL; p.color = 0xF0202020.toInt()
        c.drawRect(0f, top, 240 * d, H - tbH, p)
        for (i in 0 until n) txt(c, ic[i].name.take(24), 16 * d, top + 4 * d + i * 40 * d + 26 * d, 14f, Color.WHITE)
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
