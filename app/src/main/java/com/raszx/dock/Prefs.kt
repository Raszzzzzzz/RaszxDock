package com.raszx.dock

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import org.json.JSONArray
import org.json.JSONObject

/** Semua pengaturan dan data kecil disimpan di SharedPreferences. */
object Prefs {
    private const val NAME = "dock_prefs"
    val INT_KEYS = setOf("iconDp", "opacity", "hideDelay", "dockY")
    val BOOL_KEYS = setOf("autoHide", "recMic", "dockEnabled")

    fun sp(c: Context): SharedPreferences = c.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun dockEnabled(c: Context) = sp(c).getBoolean("dockEnabled", false)
    fun side(c: Context) = sp(c).getString("side", "right") ?: "right"
    fun iconDp(c: Context) = sp(c).getInt("iconDp", 44).coerceIn(32, 64)
    fun opacity(c: Context) = sp(c).getInt("opacity", 90).coerceIn(30, 100)
    fun autoHide(c: Context) = sp(c).getBoolean("autoHide", true)
    fun hideDelay(c: Context) = sp(c).getInt("hideDelay", 4000).coerceIn(1500, 15000)
    fun accent(c: Context): Int = try {
        Color.parseColor(sp(c).getString("accent", "#5EEAD4"))
    } catch (e: Exception) { 0xFF5EEAD4.toInt() }

    /** Pengaturan untuk UI. */
    fun toJson(c: Context): String = JSONObject()
        .put("side", side(c)).put("iconDp", iconDp(c)).put("opacity", opacity(c))
        .put("autoHide", autoHide(c)).put("hideDelay", hideDelay(c))
        .put("accent", sp(c).getString("accent", "#5EEAD4"))
        .put("recMic", sp(c).getBoolean("recMic", false))
        .toString()

    fun pinned(c: Context): List<String> {
        val s = sp(c).getString("pinned", null)
        if (s == null) return Tools.all.filter { it.pinned }.map { it.id }
        return try {
            val a = JSONArray(s)
            (0 until a.length()).map { a.getString(it) }.filter { Tools.byId(it) != null }
        } catch (e: Exception) { emptyList() }
    }

    fun setPinned(c: Context, list: List<String>) {
        sp(c).edit().putString("pinned", JSONArray(list).toString()).apply()
    }

    // ---------------------------------------------------------------- riwayat clipboard
    fun clips(c: Context): String = sp(c).getString("clips", "[]") ?: "[]"
    fun setClips(c: Context, json: String) { sp(c).edit().putString("clips", json).apply() }

    /** Tambah teks ke riwayat (paling atas); duplikat digabung; maksimal 100, yang disematkan tidak dibuang. */
    fun addClip(c: Context, text: String) {
        if (text.isBlank()) return
        try {
            val old = JSONArray(clips(c))
            var pin = false
            val list = ArrayList<JSONObject>()
            for (i in 0 until old.length()) {
                val o = old.getJSONObject(i)
                if (o.optString("text") == text) { pin = o.optBoolean("pin"); continue }
                list.add(o)
            }
            list.add(0, JSONObject().put("t", System.currentTimeMillis()).put("text", text).put("pin", pin))
            while (list.size > 100) {
                val idx = list.indexOfLast { !it.optBoolean("pin") }
                if (idx < 0) break
                list.removeAt(idx)
            }
            val out = JSONArray()
            list.forEach { out.put(it) }
            setClips(c, out.toString())
        } catch (_: Exception) {}
    }
}
