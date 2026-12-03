package com.raszx.dock

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs

/**
 * Dock di tepi layar: strip ikon alat yang disematkan. Bisa digeser naik-turun lewat pegangan,
 * mengecil otomatis menjadi tab kecil, dan tombol ⋯ membuka daftar semua alat.
 */
class Dock(private val svc: DockService) {

    private val wm = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private var root: LinearLayout? = null
    private var strip: LinearLayout? = null
    private var pill: TextView? = null
    private var params: WindowManager.LayoutParams? = null
    private var expanded = true
    private val tiles = HashMap<String, TextView>()
    private val collapseRun = Runnable { setExpanded(false) }

    private fun dp(v: Int) = Util.dp(svc, v)

    fun show() {
        if (root != null) return
        tiles.clear()
        val side = Prefs.side(svc)
        val accent = Prefs.accent(svc)
        val iconPx = dp(Prefs.iconDp(svc))
        val screen = Util.realSize(svc)
        val pad = dp(5)
        val gap = dp(3)

        val r = LinearLayout(svc).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }

        // ---- strip
        val rad = dp(18).toFloat()
        val radii = if (side == "right") floatArrayOf(rad, rad, 0f, 0f, 0f, 0f, rad, rad)
        else floatArrayOf(0f, 0f, rad, rad, rad, rad, 0f, 0f)
        val s = LinearLayout(svc).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                setColor(0xEB101733.toInt()); cornerRadii = radii
                setStroke(dp(1), (accent and 0xFFFFFF) or 0x44000000)
            }
        }
        // pegangan geser
        val grip = FrameLayout(svc)
        val bar = View(svc).apply { background = Util.rounded(0x88FFFFFF.toInt(), dp(2).toFloat()) }
        grip.addView(bar, FrameLayout.LayoutParams(dp(24), dp(4), Gravity.CENTER))
        grip.setOnTouchListener(dragListener { setExpanded(false) })
        s.addView(grip, LinearLayout.LayoutParams(iconPx, dp(20)))

        // daftar ikon
        val list = LinearLayout(svc).apply { orientation = LinearLayout.VERTICAL }
        val pinned = Prefs.pinned(svc).mapNotNull { Tools.byId(it) }
        for (t in pinned) {
            val tv = tile(t.emoji, iconPx)
            tv.setOnClickListener { scheduleCollapse(); svc.runTool(t.id) }
            tv.setOnLongClickListener { Toast.makeText(svc, t.name, Toast.LENGTH_SHORT).show(); true }
            list.addView(tv, LinearLayout.LayoutParams(iconPx, iconPx).also { it.setMargins(0, gap, 0, gap) })
            tiles[t.id] = tv
        }
        val total = pinned.size * (iconPx + 2 * gap)
        val maxH = (screen[1] * 0.6).toInt()
        val scroll = ScrollView(svc).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(list)
            setOnTouchListener { _, e -> if (e.action == MotionEvent.ACTION_MOVE) scheduleCollapse(); false }
        }
        if (pinned.isNotEmpty()) s.addView(scroll, LinearLayout.LayoutParams(iconPx, minOf(total, maxH)))

        // tombol semua alat
        val more = tile("⋯", iconPx).apply {
            textSize = 20f; typeface = Typeface.DEFAULT_BOLD
            setOnClickListener { scheduleCollapse(); svc.panels.openLocal("all", "⊞ Semua alat", 340, 480) }
            setOnLongClickListener { Toast.makeText(svc, "Semua alat", Toast.LENGTH_SHORT).show(); true }
        }
        s.addView(more, LinearLayout.LayoutParams(iconPx, iconPx).also { it.setMargins(0, gap, 0, 0) })

        // ---- pill (mode kecil)
        val p = TextView(svc).apply {
            text = if (side == "right") "‹" else "›"
            textSize = 20f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
            setTextColor(0xFF0B1020.toInt())
            val pr = dp(10).toFloat()
            background = GradientDrawable().apply {
                setColor((accent and 0xFFFFFF) or 0xDD000000.toInt())
                cornerRadii = if (side == "right") floatArrayOf(pr, pr, 0f, 0f, 0f, 0f, pr, pr) else floatArrayOf(0f, 0f, pr, pr, pr, pr, 0f, 0f)
            }
            setOnTouchListener(dragListener { setExpanded(true) })
            visibility = View.GONE
        }

        r.addView(s)
        r.addView(p, LinearLayout.LayoutParams(dp(20), dp(68)))
        r.alpha = Prefs.opacity(svc) / 100f

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            Util.OVERLAY_TYPE, Util.BASE_FLAGS, -3
        )
        lp.gravity = Gravity.TOP or (if (side == "right") Gravity.END else Gravity.START)
        lp.x = 0
        lp.y = Prefs.sp(svc).getInt("dockY", screen[1] / 4).coerceIn(0, maxOf(0, screen[1] - dp(120)))

        root = r; strip = s; pill = p; params = lp
        expanded = true
        wm.addView(r, lp)
        refreshStates()
        scheduleCollapse()
    }

    fun hide() {
        handler.removeCallbacks(collapseRun)
        root?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        root = null; strip = null; pill = null; params = null
        tiles.clear()
    }

    fun rebuild() {
        val wasVisible = root?.visibility ?: View.VISIBLE
        hide()
        show()
        root?.visibility = wasVisible
    }

    fun setVisible(v: Boolean) { root?.visibility = if (v) View.VISIBLE else View.INVISIBLE }

    private fun tile(label: String, size: Int): TextView = TextView(svc).apply {
        text = label
        textSize = (size / svc.resources.displayMetrics.density * 0.46f).coerceIn(15f, 30f)
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        background = Util.rounded(0x26FFFFFF, dp(14).toFloat())
    }

    /** Warnai ikon yang sedang aktif (senter, layar menyala, rekam, filter gelap). */
    fun refreshStates() {
        val accent = Prefs.accent(svc)
        val on = (accent and 0xFFFFFF) or 0x99000000.toInt()
        fun mark(id: String, active: Boolean) {
            tiles[id]?.background = Util.rounded(if (active) on else 0x26FFFFFF, dp(14).toFloat())
        }
        mark("torch", svc.torchOn)
        mark("awake", svc.isAwake)
        mark("record", RecorderService.recording)
        mark("dim", svc.dimPercent > 0)
    }

    // ------------------------------------------------------------ gerak

    private fun setExpanded(e: Boolean) {
        val r = root ?: return
        expanded = e
        strip?.visibility = if (e) View.VISIBLE else View.GONE
        pill?.visibility = if (e) View.GONE else View.VISIBLE
        r.requestLayout()
        try { wm.updateViewLayout(r, params) } catch (_: Exception) {}
        if (e) scheduleCollapse() else handler.removeCallbacks(collapseRun)
    }

    private fun scheduleCollapse() {
        handler.removeCallbacks(collapseRun)
        if (Prefs.autoHide(svc) && expanded) handler.postDelayed(collapseRun, Prefs.hideDelay(svc).toLong())
    }

    /** Seret = pindahkan naik-turun, ketuk = [onTap]. */
    private fun dragListener(onTap: () -> Unit) = object : View.OnTouchListener {
        var startY = 0f
        var startParamY = 0
        var moved = false
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            val p = params ?: return false
            val r = root ?: return false
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { startY = e.rawY; startParamY = p.y; moved = false; return true }
                MotionEvent.ACTION_MOVE -> {
                    val dy = e.rawY - startY
                    if (abs(dy) > dp(6)) moved = true
                    if (moved) {
                        val h = Util.realSize(svc)[1]
                        p.y = (startParamY + dy.toInt()).coerceIn(0, maxOf(0, h - r.height))
                        try { wm.updateViewLayout(r, p) } catch (_: Exception) {}
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) Prefs.sp(svc).edit().putInt("dockY", p.y).apply() else onTap()
                    return true
                }
            }
            return false
        }
    }
}
