package com.raszx.dock

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/** Opsional: aksi sistem (Home/Back/dll) dan membaca teks layar untuk Scan. Sengaja dibuat seminimal mungkin. */
class A11yService : AccessibilityService() {

    companion object { @Volatile var instance: A11yService? = null }

    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: Intent?): Boolean { instance = null; return super.onUnbind(intent) }
    override fun onDestroy() { instance = null; super.onDestroy() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    /** Teks dari jendela aktif yang berada di dalam area [l,t,r,b]. */
    fun scanText(l: Int, t: Int, r: Int, b: Int): String {
        val root = rootInActiveWindow ?: return ""
        val out = LinkedHashSet<String>()
        collect(root, Rect(l, t, r, b), out)
        return out.joinToString("\n").trim()
    }

    private fun collect(n: AccessibilityNodeInfo?, area: Rect, out: MutableSet<String>) {
        if (n == null) return
        val bounds = Rect()
        n.getBoundsInScreen(bounds)
        if (Rect.intersects(bounds, area)) {
            n.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
            n.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
        }
        for (i in 0 until n.childCount) collect(n.getChild(i), area, out)
    }
}
