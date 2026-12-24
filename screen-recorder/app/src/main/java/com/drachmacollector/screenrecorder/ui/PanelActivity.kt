package com.drachmacollector.screenrecorder.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import com.drachmacollector.screenrecorder.record.RecorderController
import com.drachmacollector.screenrecorder.settings.Quality
import com.drachmacollector.screenrecorder.settings.RecordingOptions

/** A see-through screen over the current app that asks Android for permission to record. */
class PanelActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (RecorderController.state != RecorderController.State.IDLE) {
            finish()
            return
        }
        if (savedInstanceState != null) return
        val missing = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) askToRecord() else requestPermissions(missing.toTypedArray(), ASK_FIRST_TIME)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, results)
        // If sound was refused, the video is simply recorded without it.
        askToRecord()
    }

    @Suppress("DEPRECATION") // The newer way needs an extra library.
    private fun askToRecord() {
        val manager = getSystemService(MediaProjectionManager::class.java)
        val request = if (Build.VERSION.SDK_INT >= 34) {
            manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else {
            manager.createScreenCaptureIntent()
        }
        startActivityForResult(request, ASK_RECORD)
    }

    @Deprecated("The newer way needs an extra library.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == ASK_RECORD && resultCode == RESULT_OK && data != null) {
            RecorderController.start(this, resultCode, data, RecordingOptions(null, 0, Quality.HIGH))
        }
        finish()
    }

    private companion object {
        const val ASK_FIRST_TIME = 1
        const val ASK_RECORD = 2
    }
}
