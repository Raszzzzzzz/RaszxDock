package com.raszx.dock

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.WindowManager

/** Utilitas kecil yang dipakai banyak kelas. */
object Util {
    /** TYPE_APPLICATION_OVERLAY (butuh izin "Tampil di atas aplikasi lain"). */
    const val OVERLAY_TYPE = 2038

    /** NOT_FOCUSABLE | NOT_TOUCH_MODAL | LAYOUT_NO_LIMITS | HARDWARE_ACCELERATED */
    const val BASE_FLAGS = 0x8 or 0x20 or 0x100 or 0x1000000

    fun dp(c: Context, v: Int): Int = (v * c.resources.displayMetrics.density).toInt()

    /** Ukuran layar sebenarnya (termasuk area status & navigasi). */
    fun realSize(c: Context): IntArray {
        val wm = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.maximumWindowMetrics.bounds
            return intArrayOf(b.width(), b.height())
        }
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(dm)
        return intArrayOf(dm.widthPixels, dm.heightPixels)
    }

    fun canDraw(c: Context): Boolean = Settings.canDrawOverlays(c)

    fun rounded(color: Int, radius: Float, stroke: Int = 0, strokeW: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius
            if (strokeW > 0) setStroke(strokeW, stroke)
        }
}
