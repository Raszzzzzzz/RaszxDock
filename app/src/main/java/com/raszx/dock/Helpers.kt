package com.raszx.dock

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle

/** Activity transparan: memilih file (video/dll) dan mengirim URI ke panel. */
class PickerActivity : Activity() {
    companion object { @Volatile var callback: ((String?) -> Unit)? = null }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mime = intent.getStringExtra("mime") ?: "*/*"
        try {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime), 7)
        } catch (_: Exception) { callback?.invoke(null); callback = null; finish() }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = if (resultCode == RESULT_OK) data?.data else null
        if (uri != null) try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
        callback?.invoke(uri?.toString()); callback = null
        finish()
    }
}

/** Activity transparan: saat mendapat fokus, baca clipboard (satu-satunya cara resmi di Android 10+) lalu simpan ke riwayat. */
class ClipCaptureActivity : Activity() {
    private var done = false

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || done) return
        done = true
        try {
            val t = getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()
            if (t.isNullOrBlank()) android.widget.Toast.makeText(this, "Clipboard kosong", android.widget.Toast.LENGTH_SHORT).show()
            else {
                Prefs.addClip(this, t)
                DockService.instance?.panels?.broadcastJs("window.__clipChanged&&window.__clipChanged()")
                android.widget.Toast.makeText(this, "Disimpan ke riwayat", android.widget.Toast.LENGTH_SHORT).show()
            }
        } catch (_: Exception) {}
        finish()
    }
}

/** Notifikasi dari timer/alarm yang dijadwalkan alat Timer. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        try {
            val nm = c.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("alarm", "Timer & alarm", NotificationManager.IMPORTANCE_HIGH))
            val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            val n = Notification.Builder(c, "alarm").setSmallIcon(R.drawable.ic_stat_dock)
                .setContentTitle(i.getStringExtra("title") ?: "Timer").setContentText(i.getStringExtra("text") ?: "Waktu habis")
                .setContentIntent(open).setAutoCancel(true).build()
            nm.notify(i.getIntExtra("id", 0), n)
        } catch (_: Exception) {}
    }
}

/** Jalankan dock lagi setelah HP restart (jika sebelumnya aktif). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action == Intent.ACTION_BOOT_COMPLETED && Prefs.dockEnabled(c) && Util.canDraw(c)) DockService.start(c)
    }
}
