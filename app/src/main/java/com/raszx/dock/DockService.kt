package com.raszx.dock

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Toast

/**
 * Pusat aplikasi: foreground service yang menampung dock, panel alat, dan overlay (filter gelap, layar tetap nyala).
 * Hanya butuh izin "Tampil di atas aplikasi lain"; aksesibilitas bersifat opsional.
 */
class DockService : Service() {

    companion object {
        const val TAG = "DockService"
        const val ACTION_START = "com.raszx.dock.START"
        const val ACTION_STOP = "com.raszx.dock.STOP"
        const val ACTION_RELOAD = "com.raszx.dock.RELOAD"
        const val ACTION_TOOL = "com.raszx.dock.TOOL"
        const val EXTRA_TOOL = "tool"
        private const val CHANNEL = "dock_service"
        private const val NOTIF_ID = 1001

        @Volatile var instance: DockService? = null
        @Volatile var lastScan: String = ""

        fun intent(c: Context, action: String): Intent = Intent(c, DockService::class.java).setAction(action)

        fun start(c: Context) {
            try { c.startForegroundService(intent(c, ACTION_START)) } catch (e: Exception) { Log.e(TAG, "start", e) }
        }
    }

    val main = Handler(Looper.getMainLooper())
    var dock: Dock? = null
    lateinit var panels: PanelManager

    private var scan: ScanFrame? = null
    private var awakeView: View? = null
    private var dimView: View? = null
    var dimPercent = 0
        private set
    var torchOn = false
        private set
    private var torchId: String? = null
    var uiVisible = true
        private set

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId == torchId) { torchOn = enabled; dock?.refreshStates() }
        }
    }

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        try {
            val cm = getSystemService(ClipboardManager::class.java)
            val t = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()
            if (!t.isNullOrBlank()) {
                Prefs.addClip(this, t)
                panels.broadcastJs("window.__clipChanged&&window.__clipChanged()")
            }
        } catch (_: Exception) { /* Android 10+: tidak boleh baca dari latar belakang */ }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        panels = PanelManager(this)
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Dock aktif", NotificationManager.IMPORTANCE_LOW))
        } catch (_: Exception) {}
        try {
            val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            torchId = findTorchId(cm)
            cm.registerTorchCallback(torchCallback, main)
        } catch (_: Exception) {}
        try { getSystemService(ClipboardManager::class.java).addPrimaryClipChangedListener(clipListener) } catch (_: Exception) {}
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == ACTION_STOP) {
            Prefs.sp(this).edit().putBoolean("dockEnabled", false).apply()
            shutdown()
            return START_NOT_STICKY
        }
        ensureForeground()
        when (action) {
            ACTION_RELOAD -> dock?.rebuild()
            ACTION_TOOL -> {
                if (Prefs.dockEnabled(this)) showDock()
                intent?.getStringExtra(EXTRA_TOOL)?.let { runTool(it) }
            }
            else -> if (Prefs.dockEnabled(this)) showDock()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        try { dock?.hide() } catch (_: Exception) {}
        try { panels.closeAll() } catch (_: Exception) {}
        removeAwake(); removeDim()
        try { (getSystemService(Context.CAMERA_SERVICE) as CameraManager).unregisterTorchCallback(torchCallback) } catch (_: Exception) {}
        try { getSystemService(ClipboardManager::class.java).removePrimaryClipChangedListener(clipListener) } catch (_: Exception) {}
        instance = null
        super.onDestroy()
    }

    // ------------------------------------------------------------ foreground

    private fun ensureForeground() {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(this, 1, intent(this, ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_dock)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("Dock aktif")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_stat_dock), "Berhenti", stop).build())
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(NOTIF_ID, n)
        } catch (e: Exception) { Log.e(TAG, "startForeground", e) }
    }

    private fun showDock() {
        if (!Util.canDraw(this)) { toast("Beri izin \"Tampil di atas aplikasi lain\" dulu"); return }
        if (dock == null) dock = Dock(this)
        dock?.show()
    }

    @Suppress("DEPRECATION")
    fun shutdown() {
        try { dock?.hide() } catch (_: Exception) {}
        dock = null
        try { panels.closeAll() } catch (_: Exception) {}
        removeAwake(); removeDim()
        stopForeground(true)
        stopSelf()
    }

    /** Dipanggil saat panel ditutup: matikan service bila dock nonaktif dan tidak ada yang berjalan. */
    fun maybeStop() {
        if (!Prefs.dockEnabled(this) && !panels.any() && awakeView == null && dimView == null) shutdown()
    }

    fun toast(msg: String) { main.post { Toast.makeText(applicationContext, msg, Toast.LENGTH_LONG).show() } }

    fun openA11ySettings() {
        try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
    }

    fun setUiVisible(v: Boolean) {
        uiVisible = v
        dock?.setVisible(v)
        panels.setVisible(v)
    }

    // ------------------------------------------------------------------ alat

    fun runTool(id: String) {
        val t = Tools.byId(id) ?: return
        if (t.needA11y && A11yService.instance == null) {
            toast("Alat ini butuh layanan aksesibilitas. Aktifkan \"${getString(R.string.app_name)}\" di pengaturan.")
            openA11ySettings()
            return
        }
        when (id) {
            "torch" -> setTorch(!torchOn)
            "awake" -> setAwake(awakeView == null)
            "screenshot" -> screenshot()
            "record" -> toggleRecord()
            "scan" -> startScan()
            else -> if (t.kind == "web") panels.openTool(t)
        }
        dock?.refreshStates()
    }

    private fun findTorchId(cm: CameraManager): String? = try {
        cm.cameraIdList.firstOrNull {
            val ch = cm.getCameraCharacteristics(it)
            ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                ch.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        }
    } catch (_: Exception) { null }

    fun setTorch(on: Boolean) {
        val id = torchId ?: run { toast("HP ini tidak punya senter"); return }
        try {
            (getSystemService(Context.CAMERA_SERVICE) as CameraManager).setTorchMode(id, on)
            torchOn = on
        } catch (e: Exception) { toast("Senter tidak bisa dinyalakan: ${e.message}") }
    }

    val isAwake: Boolean get() = awakeView != null

    fun setAwake(on: Boolean) {
        if (on == (awakeView != null)) return
        if (!on) { removeAwake(); return }
        try {
            val v = View(this)
            val p = WindowManager.LayoutParams(1, 1, Util.OVERLAY_TYPE, 0x80 or 0x8 or 0x10, PixelFormat.TRANSLUCENT)
            p.gravity = Gravity.TOP or Gravity.START
            (getSystemService(Context.WINDOW_SERVICE) as WindowManager).addView(v, p)
            awakeView = v
            toast("Layar tetap menyala")
        } catch (e: Exception) { Log.e(TAG, "awake", e) }
    }

    private fun removeAwake() {
        awakeView?.let { try { (getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(it) } catch (_: Exception) {} }
        awakeView = null
    }

    /** Filter gelap 0..75% (di atas 80% Android memblokir sentuhan melewati overlay). */
    fun setDim(pct: Int) {
        dimPercent = pct.coerceIn(0, 75)
        if (dimPercent == 0) { removeDim(); dock?.refreshStates(); return }
        try {
            val a = (dimPercent * 255 / 100)
            if (dimView == null) {
                val v = View(this)
                val p = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                    Util.OVERLAY_TYPE, 0x8 or 0x10 or 0x100 or 0x1000000, PixelFormat.TRANSLUCENT
                )
                (getSystemService(Context.WINDOW_SERVICE) as WindowManager).addView(v, p)
                dimView = v
            }
            dimView?.setBackgroundColor(Color.argb(a, 0, 0, 0))
        } catch (e: Exception) { Log.e(TAG, "dim", e) }
        dock?.refreshStates()
    }

    private fun removeDim() {
        dimView?.let { try { (getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(it) } catch (_: Exception) {} }
        dimView = null
        dimPercent = 0
    }

    fun screenshot() {
        if (Build.VERSION.SDK_INT < 28) { toast("Screenshot lewat aplikasi butuh Android 9+"); return }
        val a = A11yService.instance ?: run { toast("Aktifkan layanan aksesibilitas dulu"); openA11ySettings(); return }
        setUiVisible(false)
        main.postDelayed({ a.performGlobalAction(9) }, 450) // GLOBAL_ACTION_TAKE_SCREENSHOT
        main.postDelayed({ setUiVisible(true) }, 1700)
    }

    fun toggleRecord() {
        try {
            if (RecorderService.recording) {
                startService(Intent(this, RecorderService::class.java).setAction(RecorderService.ACTION_STOP))
            } else {
                startActivity(Intent(this, RecorderActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        } catch (e: Exception) { toast("Gagal memulai perekam: ${e.message}") }
    }

    fun startScan() {
        if (scan != null) return
        setUiVisible(false)
        panels.releaseFocus()
        val f = ScanFrame(this)
        scan = f
        f.show(object : ScanFrame.Listener {
            override fun onConfirm(l: Int, t: Int, r: Int, b: Int) {
                f.hide(); scan = null
                main.postDelayed({
                    val txt = A11yService.instance?.scanText(l, t, r, b) ?: ""
                    setUiVisible(true)
                    if (txt.isBlank()) toast("Tidak ada teks di area itu. Coba area lain.")
                    else { lastScan = txt; panels.openLocal("scanresult", "🔍 Hasil scan", 340, 430) }
                }, 250)
            }
            override fun onCancel() { f.hide(); scan = null; setUiVisible(true) }
        })
    }
}
