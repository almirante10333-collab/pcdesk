package com.iuu.pcdesk

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.winlator.XServerDisplayActivity
import com.winlator.inputcontrols.Binding
import com.winlator.inputcontrols.ControlElement
import com.winlator.inputcontrols.ControlsProfile
import com.winlator.inputcontrols.InputControlsManager
import com.winlator.widget.InputControlsView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs

/** Janela do jogo (barra com o nome) + botões de jogo dentro da própria tela do jogo. */
object GameControls {
    @JvmStatic
    fun attach(act: XServerDisplayActivity, root: FrameLayout, icv: InputControlsView, mgr: InputControlsManager, xv: View, tp: View) {
        val r = layoutGame(act, root, xv, tp, icv)
        GameControlsUi(act, root, icv, mgr, r)
    }
}

private class WinRect(val left: Int, val bar: Int, val top: Int, val w: Int, val h: Int)

/** Põe o jogo numa janela fixa 16:9 (com barra em cima) sobre o papel de parede, em vez de tela cheia. */
private fun layoutGame(act: XServerDisplayActivity, root: FrameLayout, xv: View, tp: View, icv: View): WinRect {
    val d = act.resources.displayMetrics.density
    val dm = act.resources.displayMetrics
    val sw = dm.widthPixels; val sh = dm.heightPixels
    val barH = (28 * d).toInt(); val m = (6 * d).toInt()
    var w = sw - 2 * m
    var h = w * 9 / 16
    if (h + barH > sh - 2 * m) { h = sh - 2 * m - barH; w = h * 16 / 9 }
    val left = (sw - w) / 2
    val bar = (sh - (h + barH)) / 2
    val top = bar + barH
    for (v in listOf(xv, tp, icv)) {
        val lp = FrameLayout.LayoutParams(w, h, Gravity.TOP or Gravity.START)
        lp.leftMargin = left; lp.topMargin = top
        v.layoutParams = lp
    }
    root.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF0A2A6B.toInt(), 0xFF1E90FF.toInt()))
    return WinRect(left, bar, top, w, h)
}

private class PadButton(ctx: Context, private val d: Float) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        p.style = Paint.Style.FILL; p.color = 0xFFE1E1E1.toInt()
        c.drawRect(0f, 0f, w, h, p)
        p.color = 0xFF202020.toInt()
        c.drawRoundRect(w * 0.20f, h * 0.28f, w * 0.80f, h * 0.72f, h * 0.2f, h * 0.2f, p)
        p.color = Color.WHITE
        c.drawRect(w * 0.29f, h * 0.47f, w * 0.43f, h * 0.53f, p)
        c.drawRect(w * 0.34f, h * 0.41f, w * 0.38f, h * 0.59f, p)
        c.drawCircle(w * 0.62f, h * 0.53f, h * 0.05f, p)
        c.drawCircle(w * 0.71f, h * 0.46f, h * 0.05f, p)
    }
}

private class Spec(val type: ControlElement.Type, val text: String, val b: List<Binding>, val fx: Float, val fy: Float)

private class GameControlsUi(
    private val act: XServerDisplayActivity,
    private val root: FrameLayout,
    private val icv: InputControlsView,
    private val mgr: InputControlsManager,
    private val rect: WinRect
) {
    private val d = act.resources.displayMetrics.density
    private val prefs = act.getSharedPreferences("pc_controls", Context.MODE_PRIVATE)
    private val gamePath: String? = act.intent.getStringExtra("exec_path")
    private val gameName: String = if (gamePath != null) File(gamePath).nameWithoutExtension else "Jogo"
    private val profName = "PC Desk - " + gameName.take(40)
    private val stashKey = "stash_" + profName
    private var mode = 0 // 0 = controles escondidos, 1 = editando, 2 = jogando com os controles
    private var profile: ControlsProfile? = null
    private var addCount = 0
    private val panel = LinearLayout(act)
    private val hint = TextView(act)
    private val editBtn = TextView(act)
    private var lastUpT = 0L
    private var lastUpX = 0f
    private var lastUpY = 0f
    private var downT = 0L
    private var downX = 0f
    private var downY = 0f
    private var swallow = false

    private val arrows = listOf(Binding.KEY_UP, Binding.KEY_RIGHT, Binding.KEY_DOWN, Binding.KEY_LEFT)
    private val wasd = listOf(Binding.KEY_W, Binding.KEY_D, Binding.KEY_S, Binding.KEY_A)
    private val stickL = listOf(Binding.GAMEPAD_LEFT_THUMB_UP, Binding.GAMEPAD_LEFT_THUMB_RIGHT, Binding.GAMEPAD_LEFT_THUMB_DOWN, Binding.GAMEPAD_LEFT_THUMB_LEFT)
    private val stickR = listOf(Binding.GAMEPAD_RIGHT_THUMB_UP, Binding.GAMEPAD_RIGHT_THUMB_RIGHT, Binding.GAMEPAD_RIGHT_THUMB_DOWN, Binding.GAMEPAD_RIGHT_THUMB_LEFT)

    init {
        // barra de título da janela do jogo
        val bar = LinearLayout(act)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setBackgroundColor(0xF2FFFFFF.toInt())
        val title = TextView(act)
        title.text = gameName
        title.setTextColor(Color.BLACK); title.textSize = 12f
        title.maxLines = 1; title.ellipsize = TextUtils.TruncateAt.END
        title.gravity = Gravity.CENTER_VERTICAL
        title.setPadding((10 * d).toInt(), 0, (8 * d).toInt(), 0)
        bar.addView(title, LinearLayout.LayoutParams(0, -1, 1f))
        styleChip(editBtn, "Editar", 0xFFE1E1E1.toInt(), Color.BLACK)
        editBtn.setOnClickListener { openEditor() }
        bar.addView(editBtn, LinearLayout.LayoutParams(-2, -1).also { it.rightMargin = (4 * d).toInt() })
        val main = PadButton(act, d)
        main.setOnClickListener { mainTap() }
        bar.addView(main, LinearLayout.LayoutParams((40 * d).toInt(), -1))
        val close = TextView(act)
        close.text = "X"; close.setTextColor(Color.BLACK); close.textSize = 13f; close.gravity = Gravity.CENTER
        close.setOnClickListener { act.exit() }
        bar.addView(close, LinearLayout.LayoutParams((40 * d).toInt(), -1))
        root.addView(bar, FrameLayout.LayoutParams(rect.w, (28 * d).toInt(), Gravity.TOP or Gravity.START).also {
            it.leftMargin = rect.left; it.topMargin = rect.bar
        })

        hint.text = "Arraste = mover   •   2 toques = remover"
        hint.setTextColor(Color.WHITE); hint.textSize = 12f
        hint.setPadding((10 * d).toInt(), (6 * d).toInt(), (10 * d).toInt(), (6 * d).toInt())
        hint.setBackgroundColor(0x99000000.toInt())
        hint.visibility = View.GONE
        root.addView(hint, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).also {
            it.topMargin = rect.top + (6 * d).toInt(); it.leftMargin = rect.left + (6 * d).toInt()
        })

        buildPanel()
        root.addView(panel, FrameLayout.LayoutParams(rect.w, (56 * d).toInt(), Gravity.BOTTOM or Gravity.START).also {
            it.leftMargin = rect.left
            it.bottomMargin = (act.resources.displayMetrics.heightPixels - rect.top - rect.h).coerceAtLeast(0)
        })
        icv.setOnTouchListener { _, ev -> onIcvTouch(ev) }

        // o jogo abre já com os controles prontos (layout próprio do jogo, ou o automático)
        showControls()
    }

    private fun styleChip(t: TextView, text: String, color: Int, fg: Int) {
        t.text = text
        t.setTextColor(fg); t.textSize = 12f; t.gravity = Gravity.CENTER
        t.setPadding((12 * d).toInt(), 0, (12 * d).toInt(), 0)
        val g = GradientDrawable(); g.setColor(color); g.cornerRadius = 8 * d
        t.background = g
    }

    private fun chip(text: String, color: Int, onClick: () -> Unit): TextView {
        val t = TextView(act)
        styleChip(t, text, color, Color.WHITE)
        t.setOnClickListener { onClick() }
        t.layoutParams = LinearLayout.LayoutParams(-2, (40 * d).toInt()).also { it.setMargins((4 * d).toInt(), 0, (4 * d).toInt(), 0) }
        return t
    }

    private fun buildPanel() {
        panel.orientation = LinearLayout.HORIZONTAL
        panel.gravity = Gravity.CENTER_VERTICAL
        panel.setBackgroundColor(0xE6202020.toInt())
        panel.setPadding((6 * d).toInt(), 0, (6 * d).toInt(), 0)
        panel.visibility = View.GONE

        val bar = LinearLayout(act)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        val gray = 0xFF3A3A3A.toInt()
        val purple = 0xFF5B3FA0.toInt()
        bar.addView(chip("Auto", purple) { applyPreset(detect()) })
        for ((n, k) in listOf("Plataforma" to "plat", "Tiro" to "fps", "Luta" to "luta", "Corrida" to "corrida", "Gamepad" to "pad", "Clique" to "clique")) {
            bar.addView(chip(n, purple) { applyPreset(k) })
        }
        bar.addView(chip("Joystick", gray) { place(ControlElement.Type.STICK, "", stickL, 0.5f, 0.5f) })
        bar.addView(chip("Setas", gray) { place(ControlElement.Type.D_PAD, "", arrows, 0.5f, 0.5f) })
        bar.addView(chip("WASD", gray) { place(ControlElement.Type.D_PAD, "", wasd, 0.5f, 0.5f) })
        val pads = listOf(
            "A" to Binding.GAMEPAD_BUTTON_A, "B" to Binding.GAMEPAD_BUTTON_B, "X" to Binding.GAMEPAD_BUTTON_X, "Y" to Binding.GAMEPAD_BUTTON_Y,
            "L1" to Binding.GAMEPAD_BUTTON_L1, "R1" to Binding.GAMEPAD_BUTTON_R1, "L2" to Binding.GAMEPAD_BUTTON_L2, "R2" to Binding.GAMEPAD_BUTTON_R2,
            "Start" to Binding.GAMEPAD_BUTTON_START, "Select" to Binding.GAMEPAD_BUTTON_SELECT
        )
        for ((t, b) in pads) bar.addView(chip(t, gray) { place(ControlElement.Type.BUTTON, t, listOf(b), 0.5f, 0.5f) })
        val keys = listOf(
            "Espaço" to Binding.KEY_SPACE, "Enter" to Binding.KEY_ENTER, "Esc" to Binding.KEY_ESC, "Tab" to Binding.KEY_TAB,
            "Shift" to Binding.KEY_SHIFT_L, "Ctrl" to Binding.KEY_CTRL_L, "Z" to Binding.KEY_Z, "X" to Binding.KEY_X,
            "C" to Binding.KEY_C, "V" to Binding.KEY_V, "E" to Binding.KEY_E, "F" to Binding.KEY_F, "R" to Binding.KEY_R, "Q" to Binding.KEY_Q,
            "Clique" to Binding.MOUSE_LEFT_BUTTON, "Direito" to Binding.MOUSE_RIGHT_BUTTON
        )
        for ((t, b) in keys) bar.addView(chip(t, gray) { place(ControlElement.Type.BUTTON, t, listOf(b), 0.5f, 0.5f) })

        val scroll = HorizontalScrollView(act)
        scroll.isHorizontalScrollBarEnabled = false
        scroll.addView(bar)
        panel.addView(scroll, LinearLayout.LayoutParams(0, -1, 1f))
        panel.addView(chip("Restaurar", 0xFF8A5A00.toInt()) { restoreAll() })
        panel.addView(chip("Salvar", 0xFF2E9E4F.toInt()) { saveAndPlay() })
    }

    // ---------- perfil (um por jogo) ----------
    private fun ensureProfile(): ControlsProfile {
        val cur = profile
        if (cur != null) return cur
        val found = mgr.getProfiles().firstOrNull { it.getName() == profName }
        val p = found ?: mgr.createProfile(profName)
        profile = p
        return p
    }

    private fun hasSaved(p: ControlsProfile): Boolean {
        val f = ControlsProfile.getProfileFile(act, p.id)
        if (!f.isFile) return false
        return try { JSONObject(f.readText()).getJSONArray("elements").length() > 0 } catch (e: Exception) { false }
    }

    private fun whenReady(run: () -> Unit) {
        if (icv.width > 0 && icv.height > 0) { run(); return }
        icv.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
            override fun onLayoutChange(v: View?, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or2: Int, ob: Int) {
                if (r - l > 0 && b - t > 0) { v?.removeOnLayoutChangeListener(this); run() }
            }
        })
    }

    // ---------- controles automáticos por jogo ----------
    private fun detect(): String {
        val n = gameName.lowercase()
        fun has(vararg k: String): Boolean { for (s in k) if (n.contains(s)) return true; return false }
        return when {
            has("fnaf", "five night", "freddy", "point", "click") -> "clique"
            has("counter", "cs", "doom", "quake", "half-life", "halflife", "minecraft", "gta", "fps", "shooter", "roblox", "terraria", "among") -> "fps"
            has("mortal", "street fighter", "tekken", "injustice", "fight", "luta", "kof") -> "luta"
            has("need for speed", "nfs", "forza", "race", "racing", "corrida", "asphalt", "carro", "car") -> "corrida"
            has("mario", "sonic", "cuphead", "celeste", "hollow", "mega", "rayman", "platform", "sans", "undertale", "geometry") -> "plat"
            else -> "pad"
        }
    }

    private fun specs(kind: String): List<Spec> {
        val dp = ControlElement.Type.D_PAD
        val st = ControlElement.Type.STICK
        val bt = ControlElement.Type.BUTTON
        fun k(t: String, b: Binding, x: Float, y: Float) = Spec(bt, t, listOf(b), x, y)
        return when (kind) {
            "plat" -> listOf(
                Spec(dp, "", arrows, 0.11f, 0.68f),
                k("Z", Binding.KEY_Z, 0.86f, 0.76f), k("X", Binding.KEY_X, 0.78f, 0.62f), k("C", Binding.KEY_C, 0.92f, 0.60f),
                k("Shift", Binding.KEY_SHIFT_L, 0.68f, 0.80f), k("Espaço", Binding.KEY_SPACE, 0.58f, 0.88f),
                k("Enter", Binding.KEY_ENTER, 0.50f, 0.12f), k("Esc", Binding.KEY_ESC, 0.94f, 0.12f)
            )
            "fps" -> listOf(
                Spec(dp, "", wasd, 0.11f, 0.66f),
                k("Pular", Binding.KEY_SPACE, 0.91f, 0.76f), k("Atirar", Binding.MOUSE_LEFT_BUTTON, 0.80f, 0.58f),
                k("Mirar", Binding.MOUSE_RIGHT_BUTTON, 0.92f, 0.46f), k("R", Binding.KEY_R, 0.70f, 0.76f), k("E", Binding.KEY_E, 0.68f, 0.58f),
                k("Shift", Binding.KEY_SHIFT_L, 0.30f, 0.88f), k("Ctrl", Binding.KEY_CTRL_L, 0.20f, 0.88f),
                k("Tab", Binding.KEY_TAB, 0.84f, 0.12f), k("Esc", Binding.KEY_ESC, 0.94f, 0.12f)
            )
            "luta" -> listOf(
                Spec(dp, "", arrows, 0.11f, 0.66f),
                k("Z", Binding.KEY_Z, 0.70f, 0.62f), k("X", Binding.KEY_X, 0.80f, 0.62f), k("C", Binding.KEY_C, 0.90f, 0.62f),
                k("A", Binding.KEY_A, 0.70f, 0.82f), k("S", Binding.KEY_S, 0.80f, 0.82f), k("D", Binding.KEY_D, 0.90f, 0.82f),
                k("Enter", Binding.KEY_ENTER, 0.50f, 0.12f), k("Esc", Binding.KEY_ESC, 0.94f, 0.12f)
            )
            "corrida" -> listOf(
                Spec(dp, "", arrows, 0.11f, 0.66f),
                k("Espaço", Binding.KEY_SPACE, 0.88f, 0.76f), k("Nitro", Binding.KEY_SHIFT_L, 0.78f, 0.60f), k("C", Binding.KEY_C, 0.92f, 0.56f),
                k("Enter", Binding.KEY_ENTER, 0.50f, 0.12f), k("Esc", Binding.KEY_ESC, 0.94f, 0.12f)
            )
            "clique" -> listOf(
                k("Clique", Binding.MOUSE_LEFT_BUTTON, 0.88f, 0.78f), k("Direito", Binding.MOUSE_RIGHT_BUTTON, 0.88f, 0.60f),
                k("Espaço", Binding.KEY_SPACE, 0.12f, 0.78f), k("Esc", Binding.KEY_ESC, 0.94f, 0.12f)
            )
            else -> listOf(
                Spec(st, "", stickL, 0.11f, 0.66f), Spec(st, "", stickR, 0.60f, 0.76f),
                k("A", Binding.GAMEPAD_BUTTON_A, 0.88f, 0.80f), k("B", Binding.GAMEPAD_BUTTON_B, 0.95f, 0.66f),
                k("X", Binding.GAMEPAD_BUTTON_X, 0.81f, 0.66f), k("Y", Binding.GAMEPAD_BUTTON_Y, 0.88f, 0.52f),
                k("L1", Binding.GAMEPAD_BUTTON_L1, 0.06f, 0.18f), k("L2", Binding.GAMEPAD_BUTTON_L2, 0.06f, 0.32f),
                k("R1", Binding.GAMEPAD_BUTTON_R1, 0.94f, 0.18f), k("R2", Binding.GAMEPAD_BUTTON_R2, 0.94f, 0.32f),
                k("Start", Binding.GAMEPAD_BUTTON_START, 0.58f, 0.12f), k("Select", Binding.GAMEPAD_BUTTON_SELECT, 0.42f, 0.12f)
            )
        }
    }

    private fun applyPreset(kind: String) {
        val p = ensureProfile()
        whenReady {
            p.loadElements(icv)
            for (e in ArrayList(p.getElements())) p.removeElement(e)
            val s = maxOf(1, icv.getSnappingSize())
            for (sp in specs(kind)) {
                val e = ControlElement(icv)
                e.setType(sp.type)
                for ((i, b) in sp.b.withIndex()) e.setBindingAt(i, b)
                if (sp.text.isNotEmpty()) e.setText(sp.text)
                e.setX(((icv.width * sp.fx).toInt() / s) * s)
                e.setY(((icv.height * sp.fy).toInt() / s) * s)
                p.addElement(e)
            }
            p.save()
            icv.invalidate()
        }
    }

    // ---------- botão de controles ----------
    private fun mainTap() {
        if (mode != 0) hideControls() else showControls()
    }

    private fun showControls() {
        val p = ensureProfile()
        act.showInputControls(p)
        mode = 2
        if (!hasSaved(p)) applyPreset(detect())
        icv.invalidate()
    }

    private fun openEditor() {
        val p = ensureProfile()
        mode = 1
        act.showInputControls(p)
        icv.setShowTouchscreenControls(true)
        icv.setEditMode(true)
        panel.visibility = View.VISIBLE
        hint.visibility = View.VISIBLE
        icv.invalidate()
    }

    private fun saveAndPlay() {
        val p = ensureProfile()
        p.save()
        icv.setEditMode(false)
        mode = 2
        act.showInputControls(p)
        panel.visibility = View.GONE
        hint.visibility = View.GONE
        icv.invalidate()
    }

    private fun hideControls() {
        icv.setEditMode(false)
        act.hideInputControls()
        mode = 0
        panel.visibility = View.GONE
        hint.visibility = View.GONE
    }

    // ---------- editar ----------
    private fun place(type: ControlElement.Type, text: String, bindings: List<Binding>, fx: Float, fy: Float) {
        val p = profile ?: return
        val e = ControlElement(icv)
        e.setType(type)
        for ((i, b) in bindings.withIndex()) e.setBindingAt(i, b)
        if (text.isNotEmpty()) e.setText(text)
        val s = maxOf(1, icv.getSnappingSize())
        val col = addCount % 6
        val row = (addCount / 6) % 4
        e.setX((((icv.width * fx).toInt() / 2) / s) * s + col * s * 4)
        e.setY((((icv.height * fy).toInt() / 2) / s) * s + row * s * 5)
        addCount++
        p.addElement(e)
        p.save()
        icv.invalidate()
    }

    private fun onIcvTouch(ev: MotionEvent): Boolean {
        if (mode != 1) return false
        val p = profile ?: return false
        val a = ev.actionMasked
        if (a == MotionEvent.ACTION_DOWN) {
            swallow = false
            downT = ev.eventTime; downX = ev.x; downY = ev.y
            val dbl = ev.eventTime - lastUpT < 350 && abs(ev.x - lastUpX) < 40 * d && abs(ev.y - lastUpY) < 40 * d
            if (dbl) {
                val el = p.getElements().lastOrNull { it.containsPoint(ev.x, ev.y) }
                if (el != null) { removeToStash(p, el); swallow = true; lastUpT = 0L; return true }
            }
        } else if (a == MotionEvent.ACTION_UP) {
            if (swallow) { swallow = false; return true }
            val tap = ev.eventTime - downT < 300 && abs(ev.x - downX) < 12 * d && abs(ev.y - downY) < 12 * d
            lastUpT = if (tap) ev.eventTime else 0L
            lastUpX = ev.x; lastUpY = ev.y
        }
        return swallow
    }

    private fun removeToStash(p: ControlsProfile, el: ControlElement) {
        val js = el.toJSONObject() ?: return
        val arr = JSONArray(prefs.getString(stashKey, "[]"))
        arr.put(js)
        prefs.edit().putString(stashKey, arr.toString()).apply()
        p.removeElement(el)
        p.save()
        icv.invalidate()
    }

    private fun restoreAll() {
        val p = profile ?: return
        val arr = JSONArray(prefs.getString(stashKey, "[]"))
        if (arr.length() == 0) { Toast.makeText(act, "Nenhum botão removido", Toast.LENGTH_SHORT).show(); return }
        for (i in 0 until arr.length()) {
            try { p.addElement(fromJson(arr.getJSONObject(i))) } catch (e: Exception) { }
        }
        prefs.edit().remove(stashKey).apply()
        p.save()
        icv.invalidate()
        Toast.makeText(act, "Botões restaurados", Toast.LENGTH_SHORT).show()
    }

    private fun fromJson(o: JSONObject): ControlElement {
        val e = ControlElement(icv)
        e.setType(ControlElement.Type.valueOf(o.getString("type")))
        e.setShape(ControlElement.Shape.valueOf(o.getString("shape")))
        e.setToggleSwitch(o.getBoolean("toggleSwitch"))
        e.setX((o.getDouble("x") * icv.getMaxWidth()).toInt())
        e.setY((o.getDouble("y") * icv.getMaxHeight()).toInt())
        e.setScale(o.getDouble("scale").toFloat())
        e.setText(o.getString("text"))
        e.setIconId(o.getInt("iconId"))
        if (o.has("range")) e.setRange(ControlElement.Range.valueOf(o.getString("range")))
        if (o.has("orientation")) e.setOrientation(o.getInt("orientation").toByte())
        if (o.has("mouseMoveMode")) e.setMouseMoveMode(true)
        if (o.has("opacity")) e.setOpacity(o.getDouble("opacity").toFloat())
        val b = o.getJSONArray("bindings")
        for (j in 0 until b.length()) e.setBindingAt(j, Binding.fromString(b.getString(j)))
        return e
    }
}
