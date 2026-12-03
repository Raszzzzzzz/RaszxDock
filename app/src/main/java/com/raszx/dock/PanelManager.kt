package com.raszx.dock

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.annotation.SuppressLint
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** Jendela panel melayang: halaman alat lokal (dengan jembatan `Native`) dan situs web (tanpa jembatan). */
class PanelManager(private val svc: DockService) {

    companion object {
        private const val TAG = "PanelManager"
        private const val MAX = 5
        private const val MOBILE_UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
        private const val DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
        private const val BG = 0xFF0B1020.toInt()
        private const val BAR = 0xFF141B34.toInt()
        private const val INK = 0xFFF1F5F9.toInt()
    }

    private class Panel(val key: String, val root: FrameLayout, val web: WebView, val params: WindowManager.LayoutParams) {
        var collapsed = false
        var fullH = 0
        var focusable = false
        var handle: View? = null
    }

    private val panels = LinkedHashMap<String, Panel>()
    private val wm = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private fun dp(v: Int) = Util.dp(svc, v)

    fun any() = panels.isNotEmpty()

    fun openTool(t: Tools.Tool) = open("tool:${t.id}", "${t.emoji} ${t.name}", "file:///android_asset/www/tools/${t.id}.html", true, t.w, t.h, false, false)
    fun openLocal(page: String, title: String, w: Int, h: Int) = open("local:$page", title, "file:///android_asset/www/tools/$page.html", true, w, h, false, false)
    fun openSite(url: String, name: String, desktop: Boolean) = open("site:$url", name, url, false, 360, 520, desktop, false)
    fun openVideo(src: String) = open(
        "tool:video", "🎬 Pemutar video",
        "file:///android_asset/www/tools/video.html" + if (src.isNotEmpty()) "?src=" + Uri.encode(src) else "",
        true, 340, 420, false, true
    )

    fun close(key: String) {
        val p = panels[key] ?: return
        closePanel(p)
        svc.maybeStop()
    }

    fun closeAll() { for (p in ArrayList(panels.values)) closePanel(p) }

    fun setVisible(v: Boolean) { for (p in panels.values) p.root.visibility = if (v) View.VISIBLE else View.INVISIBLE }

    fun releaseFocus() { for (p in panels.values) setPanelFocus(p, false) }

    fun broadcastJs(js: String) { svc.main.post { for (p in panels.values) try { p.web.evaluateJavascript(js, null) } catch (_: Exception) {} } }

    fun evalJs(key: String, js: String) { svc.main.post { try { panels[key]?.web?.evaluateJavascript(js, null) } catch (_: Exception) {} } }

    // ---------------------------------------------------------------- internal

    private fun geomKey(key: String) = "geom_" + key.replace(Regex("[^A-Za-z0-9]"), "_").take(70)

    private fun save(p: Panel) {
        val h = if (p.collapsed) p.fullH else p.params.height
        Prefs.sp(svc).edit().putString(geomKey(p.key), "${p.params.x},${p.params.y},${p.params.width},$h").apply()
    }

    private fun closePanel(p: Panel) {
        try { save(p) } catch (_: Exception) {}
        try { wm.removeView(p.root) } catch (_: Exception) {}
        try {
            p.web.stopLoading(); p.web.loadUrl("about:blank"); p.web.onPause()
            (p.web.parent as? ViewGroup)?.removeView(p.web)
            p.web.removeAllViews(); p.web.destroy()
        } catch (_: Exception) {}
        panels.remove(p.key)
    }

    private fun setPanelFocus(p: Panel, on: Boolean) {
        if (p.focusable == on) return
        p.focusable = on
        p.params.flags = if (on) p.params.flags and 8.inv() else p.params.flags or 8
        try { wm.updateViewLayout(p.root, p.params) } catch (_: Exception) {}
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility", "AddJavascriptInterface")
    private fun open(key: String, title: String, url: String, local: Boolean, defW: Int, defH: Int, desktop: Boolean, reload: Boolean) {
        panels[key]?.let { p ->
            try { wm.removeView(p.root); wm.addView(p.root, p.params) } catch (_: Exception) {}
            if (reload) p.web.loadUrl(url)
            return
        }
        if (!Util.canDraw(svc)) { svc.toast("Beri izin \"Tampil di atas aplikasi lain\" dulu"); return }
        if (panels.size >= MAX) { svc.toast("Maksimal $MAX jendela. Tutup salah satu dulu."); return }
        try {
            val rs = Util.realSize(svc)
            val w0 = minOf(dp(defW), (rs[0] * 0.96).toInt())
            val h0 = minOf(dp(defH), (rs[1] * 0.85).toInt())
            val cascade = dp(22) * panels.size
            val saved = Prefs.sp(svc).getString(geomKey(key), null)?.split(",")?.mapNotNull { it.toIntOrNull() }
            val g = if (saved != null && saved.size == 4 && saved[2] >= dp(200) && saved[3] >= dp(150)) saved
            else listOf((rs[0] - w0) / 2 + cascade, dp(60) + cascade, w0, h0)

            val p = WindowManager.LayoutParams()
            p.type = Util.OVERLAY_TYPE
            p.format = -3
            p.flags = Util.BASE_FLAGS or 0x40000 // + WATCH_OUTSIDE_TOUCH
            p.width = g[2].coerceAtMost(rs[0]); p.height = g[3].coerceAtMost(rs[1])
            p.gravity = Gravity.TOP or Gravity.START
            p.x = g[0].coerceIn(0, maxOf(0, rs[0] - p.width)); p.y = g[1].coerceIn(0, maxOf(0, rs[1] - p.height))
            p.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN

            var ref: Panel? = null
            val root = object : FrameLayout(svc) {
                override fun dispatchTouchEvent(e: MotionEvent): Boolean {
                    val pn = ref
                    if (pn != null) {
                        if (e.actionMasked == MotionEvent.ACTION_DOWN) setPanelFocus(pn, true)
                        else if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) setPanelFocus(pn, false)
                    }
                    return super.dispatchTouchEvent(e)
                }
            }
            root.background = Util.rounded(BG, dp(14).toFloat(), 0x665EEAD4, dp(1))
            root.clipToOutline = true

            val col = LinearLayout(svc).apply { orientation = LinearLayout.VERTICAL }
            val barH = dp(38)
            val bar = LinearLayout(svc).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setBackgroundColor(BAR) }
            val ttl = TextView(svc).apply {
                text = title; setTextColor(INK); textSize = 13f; typeface = Typeface.DEFAULT_BOLD
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(dp(12), 0, dp(4), 0)
            }
            fun btn(t: String) = TextView(svc).apply { text = t; setTextColor(INK); textSize = 16f; gravity = Gravity.CENTER }
            val bReload = btn("↻"); val bMin = btn("–"); val bClose = btn("✕")
            bar.addView(ttl, LinearLayout.LayoutParams(0, -1, 1f))
            for (b in listOf(bReload, bMin, bClose)) bar.addView(b, LinearLayout.LayoutParams(dp(38), -1))
            col.addView(bar, LinearLayout.LayoutParams(-1, barH))

            val web = WebView(svc)
            web.setBackgroundColor(BG)
            web.settings.apply {
                javaScriptEnabled = true; domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
                if (local) {
                    allowFileAccess = true; allowContentAccess = true
                    @Suppress("DEPRECATION") run { allowUniversalAccessFromFileURLs = true; allowFileAccessFromFileURLs = true }
                } else {
                    allowFileAccess = false
                    setSupportZoom(true); builtInZoomControls = true; displayZoomControls = false
                    userAgentString = if (desktop) DESKTOP_UA else MOBILE_UA
                    useWideViewPort = desktop; loadWithOverviewMode = desktop
                    mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                }
            }
            if (!local) CookieManager.getInstance().apply { setAcceptCookie(true); setAcceptThirdPartyCookies(web, true) }
            // Jembatan hanya untuk halaman lokal (jangan pernah dibuka ke situs luar).
            if (local) web.addJavascriptInterface(Bridge(svc, key), "Native")
            web.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val u = request.url.toString()
                    if (local && (u.startsWith("file:///android_asset/") || u.startsWith("about:"))) return false
                    if (!local && (u.startsWith("http://") || u.startsWith("https://") || u.startsWith("about:") || u.startsWith("blob:") || u.startsWith("data:"))) return false
                    if (u.startsWith("http://") || u.startsWith("https://")) { svc.panels.openSite(u, "Web", false); return true }
                    if (!u.startsWith("intent://")) {
                        try { svc.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
                    }
                    return true
                }
            }
            web.loadUrl(url)
            col.addView(web, LinearLayout.LayoutParams(-1, 0, 1f))
            root.addView(col, FrameLayout.LayoutParams(-1, -1))

            val handle = TextView(svc).apply {
                text = "◢"; textSize = 15f; setTextColor(0xCC5EEAD4.toInt()); gravity = Gravity.END or Gravity.BOTTOM
                setPadding(0, 0, dp(5), dp(2))
            }
            root.addView(handle, FrameLayout.LayoutParams(dp(34), dp(34), Gravity.BOTTOM or Gravity.END))

            val pn = Panel(key, root, web, p)
            pn.handle = handle
            ref = pn

            ttl.setOnTouchListener(object : View.OnTouchListener {
                var sx = 0f; var sy = 0f; var px = 0; var py = 0
                override fun onTouch(v: View, e: MotionEvent): Boolean {
                    when (e.action) {
                        MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; px = p.x; py = p.y; return true }
                        MotionEvent.ACTION_MOVE -> {
                            val s = Util.realSize(svc)
                            p.x = (px + (e.rawX - sx).toInt()).coerceIn(-p.width + dp(60), s[0] - dp(60))
                            p.y = (py + (e.rawY - sy).toInt()).coerceIn(0, s[1] - barH)
                            try { wm.updateViewLayout(root, p) } catch (_: Exception) {}
                            return true
                        }
                        MotionEvent.ACTION_UP -> { save(pn); return true }
                    }
                    return false
                }
            })
            handle.setOnTouchListener(object : View.OnTouchListener {
                var sx = 0f; var sy = 0f; var sw = 0; var sh = 0
                override fun onTouch(v: View, e: MotionEvent): Boolean {
                    when (e.action) {
                        MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; sw = p.width; sh = p.height; return true }
                        MotionEvent.ACTION_MOVE -> {
                            val s = Util.realSize(svc)
                            p.width = (sw + (e.rawX - sx).toInt()).coerceIn(dp(200), maxOf(dp(200), s[0] - maxOf(0, p.x)))
                            p.height = (sh + (e.rawY - sy).toInt()).coerceIn(dp(150), maxOf(dp(150), s[1] - p.y))
                            try { wm.updateViewLayout(root, p) } catch (_: Exception) {}
                            return true
                        }
                        MotionEvent.ACTION_UP -> { save(pn); return true }
                    }
                    return false
                }
            })
            bReload.setOnClickListener { web.reload() }
            bClose.setOnClickListener { close(key) }
            bMin.setOnClickListener {
                if (!pn.collapsed) {
                    pn.fullH = p.height; pn.collapsed = true
                    web.visibility = View.GONE; handle.visibility = View.GONE
                    p.height = barH + dp(2); bMin.text = "▢"
                } else {
                    pn.collapsed = false
                    web.visibility = View.VISIBLE; handle.visibility = View.VISIBLE
                    p.height = pn.fullH; bMin.text = "–"
                }
                try { wm.updateViewLayout(root, p) } catch (_: Exception) {}
            }

            panels[key] = pn
            wm.addView(root, p)
            root.visibility = if (svc.uiVisible) View.VISIBLE else View.INVISIBLE
        } catch (e: Exception) {
            Log.e(TAG, "open", e)
            svc.toast("Gagal membuka jendela: ${e.message}")
        }
    }
}
