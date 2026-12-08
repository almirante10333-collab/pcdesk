package com.iuu.pcdesk

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Bundle
import android.provider.Settings
import android.os.SystemClock
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import java.io.File

class MainActivity : Activity() {
    private lateinit var desk: DesktopView
    private lateinit var pane: LinearLayout
    private lateinit var web: WebView
    private lateinit var addr: EditText
    private lateinit var kbd: EditText
    private var kbWatcher: TextWatcher? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= 28)
            window.attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        val root = FrameLayout(this)
        desk = DesktopView(this)
        addr = EditText(this).apply {
            setSingleLine(); hint = "Digite o endereço ou pesquise"; textSize = 14f
            setTextColor(Color.BLACK); setHintTextColor(Color.GRAY); setBackgroundColor(Color.WHITE)
            setPadding(24, 12, 24, 12); imeOptions = EditorInfo.IME_ACTION_GO
            setOnEditorActionListener { _, _, _ -> go(text.toString()); true }
        }
        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    if (url != null && url != "about:blank" && !url.startsWith("data:")) addr.setText(url)
                }
                override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                    if (request != null && request.isForMainFrame) {
                        view?.loadDataWithBaseURL(null, "<html><body style='font-family:sans-serif;padding:24px'><h3>Não foi possível abrir a página</h3><p>Confira a internet (Wi-Fi) e o endereço.</p></body></html>", "text/html", "utf-8", null)
                    }
                }
            }
        }
        pane = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; visibility = View.GONE
            addView(addr, LinearLayout.LayoutParams(-1, -2))
            addView(web, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        root.addView(pane, FrameLayout.LayoutParams(100, 100))
        root.addView(desk, FrameLayout.LayoutParams(-1, -1))
        kbd = EditText(this).apply {
            alpha = 0.01f; setBackgroundColor(Color.TRANSPARENT); setTextColor(Color.TRANSPARENT)
            isCursorVisible = false
        }
        root.addView(kbd, FrameLayout.LayoutParams(8, 8, Gravity.TOP or Gravity.START))
        setContentView(root)
        hideBars()
        val need = arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.ACCESS_FINE_LOCATION)
            .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (need.isNotEmpty()) requestPermissions(need.toTypedArray(), 7)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        desk.refreshAll()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideBars()
    }

    @Suppress("DEPRECATION")
    private fun hideBars() {
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (pane.visibility == View.VISIBLE && web.canGoBack()) web.goBack()
    }

    private fun go(s: String) {
        val t = s.trim()
        if (t.isEmpty()) return
        val u = if (t.startsWith("http")) t
        else if (t.contains(".") && !t.contains(" ")) "https://$t"
        else "https://www.google.com/search?q=" + Uri.encode(t)
        web.loadUrl(u)
    }

    fun setBrowser(l: Int, t: Int, w: Int, h: Int, vis: Boolean) {
        val lp = pane.layoutParams as FrameLayout.LayoutParams
        lp.leftMargin = l; lp.topMargin = t; lp.width = w; lp.height = h
        lp.gravity = Gravity.TOP or Gravity.START
        pane.layoutParams = lp
        pane.visibility = if (vis) View.VISIBLE else View.GONE
        if (vis && web.url == null) web.loadUrl("https://www.google.com")
    }

    fun webTouch(action: Int, x: Float, y: Float, down: Long) {
        if (pane.visibility != View.VISIBLE) return
        val lp = pane.layoutParams as FrameLayout.LayoutParams
        val e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x - lp.leftMargin, y - lp.topMargin, 0)
        e.source = InputDevice.SOURCE_TOUCHSCREEN
        pane.dispatchTouchEvent(e)
        e.recycle()
    }

    fun webScroll(dx: Float, dy: Float) { web.scrollBy((-dx).toInt(), (-dy).toInt()) }

    fun loadInBrowser(u: String) { web.loadUrl(u) }

    /** Abre o teclado do Android e manda o texto digitado para o PC Desk. */
    fun openKeyboard(text: String, password: Boolean, multiline: Boolean, onChange: (String) -> Unit, onEnter: () -> Unit) {
        kbWatcher?.let { kbd.removeTextChangedListener(it) }
        kbd.inputType = if (password) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        else if (multiline) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        kbd.imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        kbd.setText(text)
        kbd.setSelection(kbd.text.length)
        val w = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { onChange(s?.toString() ?: "") }
        }
        kbWatcher = w
        kbd.addTextChangedListener(w)
        kbd.setOnEditorActionListener { _, _, _ -> onEnter(); true }
        kbd.setOnKeyListener { _, code, ev ->
            if (code == KeyEvent.KEYCODE_ENTER && ev.action == KeyEvent.ACTION_DOWN && !multiline) { onEnter(); true } else false
        }
        kbd.requestFocus()
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(kbd, InputMethodManager.SHOW_FORCED)
    }

    fun closeKeyboard() {
        kbd.clearFocus()
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(kbd.windowToken, 0)
    }

    fun ramFree(): Long {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        return mi.availMem
    }

    fun toast(s: String) { runOnUiThread { Toast.makeText(this, s, Toast.LENGTH_LONG).show() } }

    fun askShortcut(f: File, cb: (String, String) -> Unit) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 20, 40, 0) }
        val n = EditText(this).apply { setText(f.nameWithoutExtension); hint = "Nome" }
        val e = EditText(this).apply { setText(if (f.isDirectory) "" else f.extension); hint = "Formato (exe, png, zip...)" }
        box.addView(n); box.addView(e)
        AlertDialog.Builder(this)
            .setTitle("Adicionar à tela inicial")
            .setView(box)
            .setPositiveButton("Adicionar") { _, _ ->
                val nm = n.text.toString().trim().ifEmpty { f.nameWithoutExtension }
                cb(nm, e.text.toString().trim().removePrefix("."))
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    @Suppress("DEPRECATION")
    fun wifiInfo(): List<String> {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        val out = ArrayList<String>()
        if (caps == null) { out.add("Sem conexão com a internet."); return out }
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val i = wm.connectionInfo
            val ssid = i?.ssid?.trim('"') ?: "<unknown ssid>"
            out.add("Wi-Fi: " + if (ssid.contains("unknown")) "conectado (nome oculto: permita a localização)" else ssid)
            if (i != null) {
                out.add("Sinal: " + WifiManager.calculateSignalLevel(i.rssi, 5) + "/4")
                val ip = i.ipAddress
                out.add("IP: " + (ip and 255) + "." + (ip shr 8 and 255) + "." + (ip shr 16 and 255) + "." + (ip shr 24 and 255))
            }
        } else out.add("Conectado por dados móveis.")
        out.add("O navegador usa essa conexão automaticamente.")
        return out
    }

    fun ramTotal(): Long {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        return mi.totalMem
    }

    fun storageFree(): Long = android.os.StatFs(filesDir.absolutePath).availableBytes

    fun openWifiSettings() { startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }
}
