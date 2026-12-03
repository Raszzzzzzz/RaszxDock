package com.raszx.dock

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Daftar semua alat. "web" = halaman di assets/www/tools/<id>.html, "action" = ditangani langsung oleh DockService. */
object Tools {
    class Tool(
        val id: String,
        val emoji: String,
        val name: String,
        val desc: String,
        val cat: String,
        val kind: String = "web",
        val w: Int = 320,
        val h: Int = 440,
        val needA11y: Boolean = false,
        val pinned: Boolean = false
    )

    const val PRODUKTIVITAS = "Produktivitas"
    const val KONTROL = "Kontrol HP"
    const val MEDIA = "Jendela & media"
    const val AI = "AI & scan"
    const val GAME = "Game"

    val all: List<Tool> = listOf(
        Tool("notes", "📝", "Catatan", "Catatan cepat dengan pencarian", PRODUKTIVITAS, w = 330, h = 470, pinned = true),
        Tool("todo", "✅", "To-do", "Daftar tugas dengan centang", PRODUKTIVITAS, w = 320, h = 450, pinned = true),
        Tool("timer", "⏱", "Timer & Stopwatch", "Timer, stopwatch, dan Pomodoro", PRODUKTIVITAS, w = 320, h = 430, pinned = true),
        Tool("clip", "📋", "Riwayat clipboard", "Simpan salinan teks, sematkan yang penting", PRODUKTIVITAS, w = 330, h = 470, pinned = true),
        Tool("calc", "🧮", "Kalkulator", "Kalkulator dengan riwayat", PRODUKTIVITAS, w = 300, h = 440),
        Tool("convert", "🔁", "Konverter satuan", "Panjang, berat, suhu, volume, dll", PRODUKTIVITAS, w = 320, h = 400),

        Tool("quick", "⚡", "Aksi cepat", "Home, Kembali, Recent, Kunci, Screenshot", KONTROL, w = 320, h = 360, pinned = true),
        Tool("sound", "🔊", "Volume", "Atur volume media, dering, alarm", KONTROL, w = 320, h = 300),
        Tool("bright", "☀️", "Kecerahan", "Atur kecerahan layar", KONTROL, w = 320, h = 260),
        Tool("dim", "🌙", "Filter gelap", "Gelapkan layar melebihi batas sistem", KONTROL, w = 320, h = 240),
        Tool("torch", "🔦", "Senter", "Nyalakan atau matikan senter", KONTROL, kind = "action", pinned = true),
        Tool("awake", "☕", "Layar tetap nyala", "Cegah layar mati sendiri", KONTROL, kind = "action"),
        Tool("screenshot", "📸", "Screenshot", "Ambil tangkapan layar", KONTROL, kind = "action", needA11y = true, pinned = true),
        Tool("record", "⏺", "Perekam layar", "Rekam layar ke video", KONTROL, kind = "action", pinned = true),
        Tool("apps", "🚀", "Aplikasi", "Pintasan untuk membuka aplikasi", KONTROL, w = 320, h = 460),

        Tool("web", "🌐", "Jendela web", "Situs apa pun di jendela melayang", MEDIA, w = 340, h = 480, pinned = true),
        Tool("video", "🎬", "Pemutar video", "Putar video lokal atau dari URL", MEDIA, w = 340, h = 420),

        Tool("scan", "🔍", "Scan teks", "Pilih area layar, ambil teksnya", AI, kind = "action", needA11y = true, pinned = true),
        Tool("translate", "🈂", "Terjemah", "Terjemahkan teks lewat Google Translate", AI, w = 320, h = 420),
        Tool("ai", "🤖", "Tanya AI", "Google AI, Gemini, ChatGPT, Claude, dll", AI, w = 320, h = 440),

        Tool("snake", "🐍", "Snake", "Game ular klasik", GAME, w = 320, h = 460),
        Tool("g2048", "🔢", "2048", "Gabungkan angka sampai 2048", GAME, w = 320, h = 470),
        Tool("memory", "🧠", "Memory", "Cocokkan pasangan kartu", GAME, w = 320, h = 460),
        Tool("ttt", "⭕", "XO", "Tic-tac-toe lawan komputer", GAME, w = 320, h = 430),
        Tool("mines", "💣", "Minesweeper", "Hindari ranjau", GAME, w = 320, h = 480),
        Tool("dice", "🎲", "Dadu & koin", "Dadu, koin, dan angka acak", GAME, w = 320, h = 430)
    )

    fun byId(id: String): Tool? = all.firstOrNull { it.id == id }

    /** Katalog untuk UI: urutan semua alat + status disematkan di dock. */
    fun toJson(c: Context): String {
        val pinned = Prefs.pinned(c)
        val arr = JSONArray()
        for (t in all) {
            arr.put(
                JSONObject().put("id", t.id).put("emoji", t.emoji).put("name", t.name).put("desc", t.desc)
                    .put("cat", t.cat).put("kind", t.kind).put("needA11y", t.needA11y).put("pinned", pinned.contains(t.id))
            )
        }
        return arr.toString()
    }
}
