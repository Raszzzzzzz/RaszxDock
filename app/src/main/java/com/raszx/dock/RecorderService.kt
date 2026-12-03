package com.raszx.dock

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Log
import android.widget.Toast
import java.io.File

/** Perekam layar (MediaProjection + MediaRecorder). Hasil disimpan di Movies/RaszxDock. */
class RecorderService : Service() {

    companion object {
        const val ACTION_START = "com.raszx.dock.REC_START"
        const val ACTION_STOP = "com.raszx.dock.REC_STOP"
        private const val CHANNEL = "recorder"
        private const val NOTIF = 2002
        @Volatile var recording = false
    }

    private var projection: MediaProjection? = null
    private var recorder: MediaRecorder? = null
    private var vd: VirtualDisplay? = null
    private var pfd: ParcelFileDescriptor? = null
    private var uri: Uri? = null
    private var file: File? = null
    private val main = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopRecording(); return START_NOT_STICKY }
        startFg()
        if (!startRecording(intent)) { cleanup(); notifyDock(); stopSelf() }
        return START_NOT_STICKY
    }

    private fun startFg() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Perekam layar", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 2, Intent(this, RecorderService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_stat_dock)
            .setContentTitle("Merekam layar").setContentText("Ketuk Berhenti untuk menyimpan")
            .setOngoing(true)
            .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_stat_dock), "Berhenti", stop).build())
            .build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(NOTIF, n)
    }

    private fun startRecording(intent: Intent?): Boolean {
        if (intent == null) return false
        return try {
            val code = intent.getIntExtra("code", Activity.RESULT_CANCELED)
            val data: Intent? = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra("data", Intent::class.java)
            else @Suppress("DEPRECATION") intent.getParcelableExtra("data")
            if (data == null) return false

            val mpm = getSystemService(MediaProjectionManager::class.java)
            val proj = mpm.getMediaProjection(code, data)
            projection = proj
            proj.registerCallback(object : MediaProjection.Callback() { override fun onStop() { stopRecording() } }, main)

            val rs = Util.realSize(this)
            val scale = minOf(1f, 1920f / maxOf(rs[0], rs[1]))
            val w = ((rs[0] * scale).toInt() / 2) * 2
            val h = ((rs[1] * scale).toInt() / 2) * 2
            val dpi = resources.displayMetrics.densityDpi
            val name = "RaszxDock_" + System.currentTimeMillis() + ".mp4"

            val rec = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else @Suppress("DEPRECATION") MediaRecorder()
            val mic = Prefs.sp(this).getBoolean("recMic", false) &&
                checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (mic) rec.setAudioSource(MediaRecorder.AudioSource.MIC)
            rec.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            if (Build.VERSION.SDK_INT >= 29) {
                val cv = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, name)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/RaszxDock")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val u = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv) ?: return false
                uri = u
                pfd = contentResolver.openFileDescriptor(u, "w")
                rec.setOutputFile(pfd!!.fileDescriptor)
            } else {
                val dir = getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: filesDir
                dir.mkdirs()
                file = File(dir, name)
                rec.setOutputFile(file!!.absolutePath)
            }
            rec.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            if (mic) { rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC); rec.setAudioEncodingBitRate(128000); rec.setAudioSamplingRate(44100) }
            rec.setVideoSize(w, h)
            rec.setVideoFrameRate(30)
            rec.setVideoEncodingBitRate(8_000_000)
            rec.prepare()
            recorder = rec
            vd = proj.createVirtualDisplay("raszx", w, h, dpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, rec.surface, null, null)
            rec.start()
            recording = true
            notifyDock()
            true
        } catch (e: Exception) {
            Log.e("Recorder", "start", e)
            main.post { Toast.makeText(applicationContext, "Gagal merekam: ${e.message}", Toast.LENGTH_LONG).show() }
            false
        }
    }

    private fun stopRecording() {
        val wasRecording = recording
        recording = false
        try { recorder?.stop() } catch (_: Exception) {}
        cleanup()
        val u = uri
        if (u != null) {
            try {
                contentResolver.update(u, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            } catch (_: Exception) {}
        }
        if (wasRecording) main.post { Toast.makeText(applicationContext, "Rekaman disimpan di Movies/RaszxDock", Toast.LENGTH_LONG).show() }
        notifyDock()
        @Suppress("DEPRECATION") stopForeground(true)
        stopSelf()
    }

    private fun cleanup() {
        try { vd?.release() } catch (_: Exception) {}
        try { recorder?.release() } catch (_: Exception) {}
        try { projection?.stop() } catch (_: Exception) {}
        try { pfd?.close() } catch (_: Exception) {}
        vd = null; recorder = null; projection = null; pfd = null
    }

    private fun notifyDock() { main.post { DockService.instance?.dock?.refreshStates() } }

    override fun onDestroy() { recording = false; cleanup(); super.onDestroy() }
}
