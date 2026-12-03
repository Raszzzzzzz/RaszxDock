package com.raszx.dock

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.util.Log
import android.webkit.JavascriptInterface
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

/**
 * Objek JS `Native`. Dipakai oleh halaman pengaturan (MainActivity) dan semua panel alat lokal.
 * Tidak pernah diberikan ke situs web luar.
 */
class Bridge(private val ctx: Context, private val panelKey: String?) {

    private val main = Handler(Looper.getMainLooper())
    private val app: Context get() = ctx.applicationContext
    private val svc: DockService? get() = DockService.instance

    private fun run(r: () -> Unit) { main.post { try { r() } catch (e: Exception) { Log.e("Bridge", "run", e) } } }
    private fun err(m: String) = "error: $m"
    private fun go(i: Intent) { run { app.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }

    // ------------------------------------------------------------------ umum
    @JavascriptInterface fun toast(m: String) { run { Toast.makeText(app, m, Toast.LENGTH_SHORT).show() } }

    @JavascriptInterface
    fun vibrate(ms: Int) {
        try {
            val v = app.getSystemService(Vibrator::class.java)
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(ms.toLong(), VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (_: Exception) {}
    }

    @JavascriptInterface
    fun copy(text: String) {
        run {
            app.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("raszx", text))
            Prefs.addClip(app, text)
            svc?.panels?.broadcastJs("window.__clipChanged&&window.__clipChanged()")
        }
    }

    @JavascriptInterface fun close() { val k = panelKey ?: return; run { svc?.panels?.close(k) } }

    @JavascriptInterface
    fun info(): String {
        val v = try { app.packageManager.getPackageInfo(app.packageName, 0).versionName } catch (_: Exception) { "1.0" }
        return JSONObject().put("name", "Raszx Dock").put("version", v).put("author", "RASZXCODING")
            .put("sdk", Build.VERSION.SDK_INT).toString()
    }

    // ------------------------------------------------------------ alat & dock
    @JavascriptInterface fun getTools(): String = Tools.toJson(app)
    @JavascriptInterface fun getPinned(): String = JSONArray(Prefs.pinned(app)).toString()

    @JavascriptInterface
    fun setPinned(json: String): String = try {
        val a = JSONArray(json)
        Prefs.setPinned(app, (0 until a.length()).map { a.getString(it) })
        reloadDock(); "ok"
    } catch (e: Exception) { err(e.message ?: "json") }

    @JavascriptInterface
    fun openTool(id: String) {
        run { app.startForegroundService(DockService.intent(app, DockService.ACTION_TOOL).putExtra(DockService.EXTRA_TOOL, id)) }
    }

    @JavascriptInterface
    fun openSite(url: String, name: String, desktop: Boolean) {
        run { svc?.panels?.openSite(url, name, desktop) ?: Toast.makeText(app, "Dock belum berjalan", Toast.LENGTH_SHORT).show() }
    }

    @JavascriptInterface fun openVideo(src: String) { run { svc?.panels?.openVideo(src) } }

    // -------------------------------------------------------------- pengaturan
    @JavascriptInterface
    fun getState(): String {
        val pm = app.getSystemService(PowerManager::class.java)
        val notif = Build.VERSION.SDK_INT < 33 || app.checkSelfPermission("android.permission.POST_NOTIFICATIONS") == android.content.pm.PackageManager.PERMISSION_GRANTED
        return JSONObject()
            .put("overlay", Util.canDraw(app)).put("notif", notif).put("a11y", A11yService.instance != null)
            .put("write", Settings.System.canWrite(app))
            .put("battery", try { pm.isIgnoringBatteryOptimizations(app.packageName) } catch (_: Exception) { false })
            .put("running", svc != null && Prefs.dockEnabled(app))
            .put("prefs", JSONObject(Prefs.toJson(app)))
            .toString()
    }

    @JavascriptInterface
    fun setPref(key: String, value: String) {
        val e = Prefs.sp(app).edit()
        try {
            when {
                key in Prefs.INT_KEYS -> e.putInt(key, value.toInt())
                key in Prefs.BOOL_KEYS -> e.putBoolean(key, value == "true")
                else -> e.putString(key, value)
            }
            e.apply()
        } catch (_: Exception) {}
        if (key != "recMic" && key != "dockEnabled") reloadDock()
    }

    private fun reloadDock() { if (svc != null) run { app.startService(DockService.intent(app, DockService.ACTION_RELOAD)) } }

    @JavascriptInterface
    fun startDock(): String {
        if (!Util.canDraw(app)) return err("Beri izin \"Tampil di atas aplikasi lain\" dulu")
        Prefs.sp(app).edit().putBoolean("dockEnabled", true).apply()
        run { DockService.start(app) }
        return "ok"
    }

    @JavascriptInterface
    fun stopDock() {
        Prefs.sp(app).edit().putBoolean("dockEnabled", false).apply()
        run { app.startService(DockService.intent(app, DockService.ACTION_STOP)) }
    }

    @JavascriptInterface fun requestOverlay() { go(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${app.packageName}"))) }
    @JavascriptInterface fun requestWrite() { go(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${app.packageName}"))) }
    @JavascriptInterface fun openA11y() { go(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
    @JavascriptInterface fun requestBattery() { go(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
    @JavascriptInterface fun openAppInfo() { go(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${app.packageName}"))) }
    @JavascriptInterface
    fun requestNotif() {
        val a = ctx as? MainActivity
        if (a != null) a.askNotif()
        else go(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, app.packageName))
    }

    // ----------------------------------------------------------- kontrol HP
    @JavascriptInterface
    fun global(action: String): String {
        val a = A11yService.instance ?: return err("Aktifkan layanan aksesibilitas dulu")
        val code = when (action) {
            "home" -> 2; "back" -> 1; "recents" -> 3; "notifications" -> 4; "quick" -> 5; "power" -> 6
            "lock" -> if (Build.VERSION.SDK_INT >= 28) 8 else return err("Butuh Android 9+")
            else -> return err("aksi tidak dikenal")
        }
        run { a.performGlobalAction(code) }
        return "ok"
    }

    @JavascriptInterface fun screenshot(): String {
        if (A11yService.instance == null) return err("Aktifkan layanan aksesibilitas dulu")
        run { svc?.screenshot() }; return "ok"
    }

    private fun stream(n: String) = when (n) {
        "ring" -> AudioManager.STREAM_RING; "alarm" -> AudioManager.STREAM_ALARM
        "notif" -> AudioManager.STREAM_NOTIFICATION; else -> AudioManager.STREAM_MUSIC
    }

    @JavascriptInterface
    fun getVolume(s: String): Int {
        val am = app.getSystemService(AudioManager::class.java)
        val max = am.getStreamMaxVolume(stream(s)).coerceAtLeast(1)
        return am.getStreamVolume(stream(s)) * 100 / max
    }

    @JavascriptInterface
    fun setVolume(s: String, pct: Int): String = try {
        val am = app.getSystemService(AudioManager::class.java)
        val max = am.getStreamMaxVolume(stream(s))
        am.setStreamVolume(stream(s), Math.round(pct.coerceIn(0, 100) / 100f * max), 0); "ok"
    } catch (e: Exception) { err("Tidak diizinkan (mode Jangan Ganggu?)") }

    @JavascriptInterface fun canWrite(): Boolean = Settings.System.canWrite(app)

    @JavascriptInterface
    fun getBrightness(): Int = try { Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS) * 100 / 255 } catch (_: Exception) { 50 }

    @JavascriptInterface
    fun setBrightness(pct: Int): String {
        if (!Settings.System.canWrite(app)) return err("Beri izin \"Ubah setelan sistem\" dulu")
        return try {
            Settings.System.putInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS, (pct.coerceIn(1, 100) * 255 / 100)); "ok"
        } catch (e: Exception) { err(e.message ?: "gagal") }
    }

    @JavascriptInterface fun getDim(): Int = svc?.dimPercent ?: 0
    @JavascriptInterface fun setDim(p: Int) { run { svc?.setDim(p) } }
    @JavascriptInterface fun torch(on: Boolean) { run { svc?.setTorch(on); svc?.dock?.refreshStates() } }
    @JavascriptInterface fun isTorch(): Boolean = svc?.torchOn ?: false
    @JavascriptInterface fun setAwake(on: Boolean) { run { svc?.setAwake(on); svc?.dock?.refreshStates() } }
    @JavascriptInterface fun isAwake(): Boolean = svc?.isAwake ?: false
    @JavascriptInterface fun toggleRecord() { run { svc?.toggleRecord() } }
    @JavascriptInterface fun isRecording(): Boolean = RecorderService.recording

    // ------------------------------------------------------- alarm & suara
    private fun alarmIntent(id: Int, title: String, text: String): PendingIntent = PendingIntent.getBroadcast(
        app, id, Intent(app, AlarmReceiver::class.java).putExtra("id", id).putExtra("title", title).putExtra("text", text),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    @JavascriptInterface
    fun notifyAt(id: Int, atMs: Long, title: String, text: String) {
        try { app.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, alarmIntent(id, title, text)) } catch (_: Exception) {}
    }

    @JavascriptInterface
    fun cancelNotify(id: Int) {
        try { app.getSystemService(AlarmManager::class.java).cancel(alarmIntent(id, "", "")) } catch (_: Exception) {}
    }

    @JavascriptInterface
    fun beep() {
        run { RingtoneManager.getRingtone(app, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))?.play() }
    }

    // --------------------------------------------------------------- aplikasi
    @JavascriptInterface
    fun getApps(): String = try {
        val pm = app.packageManager
        val seen = HashSet<String>()
        val list = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .filter { it.first != app.packageName && seen.add(it.first) }
            .sortedBy { it.second.lowercase() }
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("pkg", it.first).put("name", it.second)) }
        arr.toString()
    } catch (_: Exception) { "[]" }

    @JavascriptInterface
    fun launchApp(pkg: String): String {
        val i = app.packageManager.getLaunchIntentForPackage(pkg) ?: return err("tidak ditemukan")
        go(i); return "ok"
    }

    // ----------------------------------------------------- clipboard & file
    @JavascriptInterface fun getClips(): String = Prefs.clips(app)
    @JavascriptInterface fun setClips(json: String) { Prefs.setClips(app, json) }
    @JavascriptInterface fun captureClip() { go(Intent(app, ClipCaptureActivity::class.java)) }

    @JavascriptInterface
    fun pickFile(mime: String) {
        val key = panelKey
        PickerActivity.callback = { uri ->
            if (key != null) svc?.panels?.evalJs(key, "window.__picked&&window.__picked(" + JSONObject.quote(uri ?: "") + ")")
        }
        go(Intent(app, PickerActivity::class.java).putExtra("mime", mime))
    }

    @JavascriptInterface fun getScanText(): String = DockService.lastScan
}
