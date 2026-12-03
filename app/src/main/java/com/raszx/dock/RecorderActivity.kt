package com.raszx.dock

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Bundle

/** Activity transparan untuk meminta izin rekam layar (dan mikrofon bila diaktifkan), lalu memulai RecorderService. */
class RecorderActivity : Activity() {
    private val reqProj = 41
    private val reqAudio = 42

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mic = Prefs.sp(this).getBoolean("recMic", false)
        if (mic && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), reqAudio)
        } else askProjection()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        askProjection() // jika mikrofon ditolak, rekam tanpa suara
    }

    private fun askProjection() {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        startActivityForResult(mpm.createScreenCaptureIntent(), reqProj)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == reqProj && resultCode == RESULT_OK && data != null) {
            val i = Intent(this, RecorderService::class.java).setAction(RecorderService.ACTION_START)
                .putExtra("code", resultCode).putExtra("data", data)
            try { startForegroundService(i) } catch (_: Exception) {}
        }
        finish()
    }
}
