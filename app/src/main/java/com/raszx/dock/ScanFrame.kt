package com.raszx.dock

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** Bingkai bidik untuk memilih area layar yang akan di-scan: geser, tarik sudut, □ = layar penuh, ✓ = ambil, ✕ = batal. */
@SuppressLint("ClickableViewAccessibility")
class ScanFrame(private val svc: DockService) {

    interface Listener {
        fun onConfirm(l: Int, t: Int, r: Int, b: Int)
        fun onCancel()
    }

    private val wm = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var root: FrameLayout? = null
    private var p: WindowManager.LayoutParams? = null
    private var prev: IntArray? = null
    private fun dp(v: Int) = Util.dp(svc, v)

    fun show(l: Listener) {
        val rs = Util.realSize(svc)
        val acc = Prefs.accent(svc)
        val saved = Prefs.sp(svc).getString("scan_geom", null)?.split(",")?.mapNotNull { it.toIntOrNull() }
        val g = if (saved != null && saved.size == 4 && saved[2] >= dp(120) && saved[3] >= dp(100)) saved
        else listOf((rs[0] * 0.1).toInt(), rs[1] / 3, (rs[0] * 0.8).toInt(), dp(200))
        val lp = WindowManager.LayoutParams(g[2].coerceAtMost(rs[0]), g[3].coerceAtMost(rs[1]), Util.OVERLAY_TYPE, Util.BASE_FLAGS, -3)
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = g[0].coerceIn(0, maxOf(0, rs[0] - lp.width)); lp.y = g[1].coerceIn(0, maxOf(0, rs[1] - lp.height))
        p = lp

        val r = FrameLayout(svc)
        r.addView(View(svc).apply { background = Util.rounded(0x14000000, dp(6).toFloat(), acc, dp(2)) }, FrameLayout.LayoutParams(-1, -1))

        val grav = intArrayOf(Gravity.TOP or Gravity.START, Gravity.TOP or Gravity.END, Gravity.BOTTOM or Gravity.START, Gravity.BOTTOM or Gravity.END)
        for (i in 0..3) {
            val h = View(svc)
            h.setOnTouchListener(resizer(i))
            r.addView(h, FrameLayout.LayoutParams(dp(40), dp(40), grav[i]))
        }

        fun btn(t: String, c: Int, f: () -> Unit) = TextView(svc).apply {
            text = t; setTextColor(c); textSize = 18f; gravity = Gravity.CENTER
            setOnClickListener { f() }
        }
        val bar = LinearLayout(svc).apply {
            orientation = LinearLayout.HORIZONTAL
            background = Util.rounded(0xCC0B1020.toInt(), dp(14).toFloat())
            setPadding(dp(4), dp(2), dp(4), dp(2))
        }
        bar.addView(btn("✕", 0xFFFB7185.toInt()) { l.onCancel() }, LinearLayout.LayoutParams(dp(44), dp(40)))
        bar.addView(btn("□", 0xFFFFFFFF.toInt()) { toggleFull() }, LinearLayout.LayoutParams(dp(44), dp(40)))
        bar.addView(btn("✓", 0xFF10B981.toInt()) {
            val loc = IntArray(2); r.getLocationOnScreen(loc)
            save(); l.onConfirm(loc[0], loc[1], loc[0] + r.width, loc[1] + r.height)
        }, LinearLayout.LayoutParams(dp(44), dp(40)))
        r.addView(bar, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).also { it.bottomMargin = dp(8) })

        r.setOnTouchListener(object : View.OnTouchListener {
            var sx = 0f; var sy = 0f; var px = 0; var py = 0
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; px = lp.x; py = lp.y; return true }
                    MotionEvent.ACTION_MOVE -> {
                        val s = Util.realSize(svc)
                        lp.x = (px + (e.rawX - sx).toInt()).coerceIn(0, maxOf(0, s[0] - r.width))
                        lp.y = (py + (e.rawY - sy).toInt()).coerceIn(0, maxOf(0, s[1] - r.height))
                        try { wm.updateViewLayout(r, lp) } catch (_: Exception) {}
                        return true
                    }
                    MotionEvent.ACTION_UP -> { save(); return true }
                }
                return false
            }
        })
        root = r
        wm.addView(r, lp)
    }

    fun hide() {
        save()
        root?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        root = null
    }

    private fun save() {
        val r = root ?: return; val lp = p ?: return
        if (r.width > 0 && r.height > 0) Prefs.sp(svc).edit().putString("scan_geom", "${lp.x},${lp.y},${r.width},${r.height}").apply()
    }

    private fun apply(x: Int, y: Int, w: Int, h: Int) {
        val r = root ?: return; val lp = p ?: return
        lp.x = x; lp.y = y; lp.width = w; lp.height = h
        try { wm.updateViewLayout(r, lp) } catch (_: Exception) {}
    }

    private fun toggleFull() {
        val r = root ?: return; val lp = p ?: return
        val rs = Util.realSize(svc)
        val full = r.width >= rs[0] - 2 && r.height >= rs[1] - 2
        val g = prev
        if (full && g != null) { apply(g[0], g[1], g[2], g[3]); prev = null }
        else { prev = intArrayOf(lp.x, lp.y, r.width, r.height); apply(0, 0, rs[0], rs[1]) }
    }

    /** Sudut: 0=kiri-atas, 1=kanan-atas, 2=kiri-bawah, 3=kanan-bawah. */
    private fun resizer(corner: Int) = object : View.OnTouchListener {
        var sx = 0f; var sy = 0f; var sw = 0; var sh = 0; var px = 0; var py = 0
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            val r = root ?: return false; val lp = p ?: return false
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; sw = r.width; sh = r.height; px = lp.x; py = lp.y; return true }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - sx).toInt(); val dy = (e.rawY - sy).toInt()
                    val rs = Util.realSize(svc)
                    var w = sw; var h = sh; var x = px; var y = py
                    when (corner) {
                        0 -> { w = sw - dx; h = sh - dy; x = px + dx; y = py + dy }
                        1 -> { w = sw + dx; h = sh - dy; y = py + dy }
                        2 -> { w = sw - dx; h = sh + dy; x = px + dx }
                        else -> { w = sw + dx; h = sh + dy }
                    }
                    val minW = dp(120); val minH = dp(100)
                    if (w < minW) { if (corner == 0 || corner == 2) x -= (minW - w); w = minW }
                    if (h < minH) { if (corner == 0 || corner == 1) y -= (minH - h); h = minH }
                    x = x.coerceAtLeast(0); y = y.coerceAtLeast(0)
                    if (x + w > rs[0]) w = rs[0] - x
                    if (y + h > rs[1]) h = rs[1] - y
                    apply(x, y, w, h)
                    return true
                }
                MotionEvent.ACTION_UP -> { save(); return true }
            }
            return false
        }
    }
}
