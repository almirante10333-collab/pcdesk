package com.iuu.pcdesk

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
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
import kotlin.math.abs

/** Botões de jogo na tela: tudo fica dentro da janela do jogo (Winlator XServerDisplayActivity). */
object GameControls {
    @JvmStatic
    fun attach(act: XServerDisplayActivity, root: FrameLayout, icv: InputControlsView, mgr: InputControlsManager) {
        GameControlsUi(act, root, icv, mgr)
    }
}

private class PadButton(ctx: Context, private val d: Float) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        p.style = Paint.Style.FILL; p.color = 0x99000000.toInt()
        c.drawRoundRect(0f, 0f, w, h, 10 * d, 10 * d, p)
        p.color = Color.WHITE
        c.drawRoundRect(w * 0.16f, h * 0.32f, w * 0.84f, h * 0.68f, h * 0.18f, h * 0.18f, p)
        p.color = 0xFF202020.toInt()
        c.drawRect(w * 0.26f, h * 0.46f, w * 0.42f, h * 0.52f, p)
        c.drawRect(w * 0.31f, h * 0.40f, w * 0.37f, h * 0.58f, p)
        c.drawCircle(w * 0.62f, h * 0.52f, h * 0.045f, p)
        c.drawCircle(w * 0.72f, h * 0.46f, h * 0.045f, p)
    }
}

private class GameControlsUi(
    private val act: XServerDisplayActivity,
    private val root: FrameLayout,
    private val icv: InputControlsView,
    private val mgr: InputControlsManager
) {
    private val d = act.resources.displayMetrics.density
    private val prefs = act.getSharedPreferences("pc_controls", Context.MODE_PRIVATE)
    private val name = "PC Desk"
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

    init {
        val main = PadButton(act, d)
        main.setOnClickListener { mainTap() }
        root.addView(main, FrameLayout.LayoutParams((44 * d).toInt(), (44 * d).toInt(), Gravity.TOP or Gravity.END).also {
            it.topMargin = (8 * d).toInt(); it.rightMargin = (8 * d).toInt()
        })

        styleChip(editBtn, "Editar", 0x99000000.toInt())
        editBtn.setOnClickListener { openEditor() }
        root.addView(editBtn, FrameLayout.LayoutParams(-2, (44 * d).toInt(), Gravity.TOP or Gravity.END).also {
            it.topMargin = (8 * d).toInt(); it.rightMargin = (60 * d).toInt()
        })

        hint.text = "Arraste = mover   •   2 toques = remover"
        hint.setTextColor(Color.WHITE); hint.textSize = 12f
        hint.setPadding((10 * d).toInt(), (6 * d).toInt(), (10 * d).toInt(), (6 * d).toInt())
        hint.setBackgroundColor(0x99000000.toInt())
        hint.visibility = View.GONE
        root.addView(hint, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).also {
            it.topMargin = (8 * d).toInt(); it.leftMargin = (8 * d).toInt()
        })

        buildPanel()
        root.addView(panel, FrameLayout.LayoutParams(-1, (56 * d).toInt(), Gravity.BOTTOM))

        icv.setOnTouchListener { _, ev -> onIcvTouch(ev) }
    }

    private fun styleChip(t: TextView, text: String, color: Int) {
        t.text = text
        t.setTextColor(Color.WHITE); t.textSize = 13f; t.gravity = Gravity.CENTER
        t.setPadding((14 * d).toInt(), 0, (14 * d).toInt(), 0)
        val g = GradientDrawable(); g.setColor(color); g.cornerRadius = 10 * d
        t.background = g
    }

    private fun chip(text: String, color: Int, onClick: () -> Unit): TextView {
        val t = TextView(act)
        styleChip(t, text, color)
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
        val blue = 0xFF3A3A3A.toInt()
        bar.addView(chip("Joystick", blue) { place(ControlElement.Type.STICK, "", listOf(Binding.GAMEPAD_LEFT_THUMB_UP, Binding.GAMEPAD_LEFT_THUMB_RIGHT, Binding.GAMEPAD_LEFT_THUMB_DOWN, Binding.GAMEPAD_LEFT_THUMB_LEFT)) })
        bar.addView(chip("Setas", blue) { place(ControlElement.Type.D_PAD, "", listOf(Binding.KEY_UP, Binding.KEY_RIGHT, Binding.KEY_DOWN, Binding.KEY_LEFT)) })
        bar.addView(chip("WASD", blue) { place(ControlElement.Type.D_PAD, "", listOf(Binding.KEY_W, Binding.KEY_D, Binding.KEY_S, Binding.KEY_A)) })
        val pads = listOf(
            "A" to Binding.GAMEPAD_BUTTON_A, "B" to Binding.GAMEPAD_BUTTON_B, "X" to Binding.GAMEPAD_BUTTON_X, "Y" to Binding.GAMEPAD_BUTTON_Y,
            "L1" to Binding.GAMEPAD_BUTTON_L1, "R1" to Binding.GAMEPAD_BUTTON_R1, "L2" to Binding.GAMEPAD_BUTTON_L2, "R2" to Binding.GAMEPAD_BUTTON_R2,
            "Start" to Binding.GAMEPAD_BUTTON_START, "Select" to Binding.GAMEPAD_BUTTON_SELECT
        )
        for ((t, b) in pads) bar.addView(chip(t, blue) { place(ControlElement.Type.BUTTON, t, listOf(b)) })
        val keys = listOf(
            "Espaço" to Binding.KEY_SPACE, "Enter" to Binding.KEY_ENTER, "Esc" to Binding.KEY_ESC,
            "Shift" to Binding.KEY_SHIFT_L, "Ctrl" to Binding.KEY_CTRL_L, "Z" to Binding.KEY_Z, "X" to Binding.KEY_X,
            "C" to Binding.KEY_C, "E" to Binding.KEY_E, "F" to Binding.KEY_F
        )
        for ((t, b) in keys) bar.addView(chip(t, blue) { place(ControlElement.Type.BUTTON, t, listOf(b)) })

        val scroll = HorizontalScrollView(act)
        scroll.isHorizontalScrollBarEnabled = false
        scroll.addView(bar)
        panel.addView(scroll, LinearLayout.LayoutParams(0, -1, 1f))
        panel.addView(chip("Restaurar", 0xFF8A5A00.toInt()) { restoreAll() })
        panel.addView(chip("Salvar", 0xFF2E9E4F.toInt()) { saveAndPlay() })
    }

    // ---------- perfil ----------
    private fun ensureProfile(): ControlsProfile {
        val cur = profile
        if (cur != null) return cur
        val found = mgr.getProfiles().firstOrNull { it.getName() == name }
        val p = found ?: mgr.createProfile(name)
        profile = p
        return p
    }

    private fun hasSaved(p: ControlsProfile): Boolean {
        val f = ControlsProfile.getProfileFile(act, p.id)
        if (!f.isFile) return false
        return try { JSONObject(f.readText()).getJSONArray("elements").length() > 0 } catch (e: Exception) { false }
    }

    // ---------- botão do canto ----------
    private fun mainTap() {
        if (mode != 0) { hideControls(); return }
        val p = ensureProfile()
        if (hasSaved(p)) {
            act.showInputControls(p)
            mode = 2
            icv.invalidate()
        } else openEditor()
    }

    private fun openEditor() {
        val p = ensureProfile()
        mode = 1
        act.showInputControls(p)
        icv.setShowTouchscreenControls(true)
        icv.setEditMode(true)
        panel.visibility = View.VISIBLE
        hint.visibility = View.VISIBLE
        editBtn.visibility = View.GONE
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
        editBtn.visibility = View.VISIBLE
        icv.invalidate()
    }

    private fun hideControls() {
        icv.setEditMode(false)
        act.hideInputControls()
        mode = 0
        panel.visibility = View.GONE
        hint.visibility = View.GONE
        editBtn.visibility = View.VISIBLE
    }

    // ---------- editar ----------
    private fun place(type: ControlElement.Type, text: String, bindings: List<Binding>) {
        val p = profile ?: return
        val e = ControlElement(icv)
        e.setType(type)
        for ((i, b) in bindings.withIndex()) e.setBindingAt(i, b)
        if (text.isNotEmpty()) e.setText(text)
        val s = maxOf(1, icv.getSnappingSize())
        val col = addCount % 6
        val row = (addCount / 6) % 4
        e.setX(((icv.width / 3) / s) * s + col * s * 6)
        e.setY(((icv.height / 4) / s) * s + row * s * 6)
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
        val arr = JSONArray(prefs.getString("stash", "[]"))
        arr.put(js)
        prefs.edit().putString("stash", arr.toString()).apply()
        p.removeElement(el)
        p.save()
        icv.invalidate()
    }

    private fun restoreAll() {
        val p = profile ?: return
        val arr = JSONArray(prefs.getString("stash", "[]"))
        if (arr.length() == 0) { Toast.makeText(act, "Nenhum botão removido", Toast.LENGTH_SHORT).show(); return }
        for (i in 0 until arr.length()) {
            try { p.addElement(fromJson(arr.getJSONObject(i))) } catch (e: Exception) { }
        }
        prefs.edit().remove("stash").apply()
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
