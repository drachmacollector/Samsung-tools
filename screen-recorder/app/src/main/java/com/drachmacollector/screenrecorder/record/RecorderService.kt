package com.drachmacollector.screenrecorder.record

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import com.drachmacollector.screenrecorder.R
import com.drachmacollector.screenrecorder.record.RecorderController.State
import com.drachmacollector.screenrecorder.save.RecordingNotifications
import com.drachmacollector.screenrecorder.save.VideoSaver
import com.drachmacollector.screenrecorder.settings.Quality
import com.drachmacollector.screenrecorder.settings.RecordingOptions
import java.io.File
import java.time.LocalDateTime
import java.util.concurrent.Executors

/** Keeps the recording going while other apps are being used. */
class RecorderService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var notifications: RecordingNotifications

    private var projection: MediaProjection? = null
    private var recording: Recording? = null
    private var file: File? = null
    private var startedAt = LocalDateTime.now()
    private var withSound = false
    private var options = RecordingOptions(null, 0, Quality.HIGH)

    private val projectionEnded = object : MediaProjection.Callback() {
        override fun onStop() = stopAndSave()
    }

    override fun onCreate() {
        super.onCreate()
        notifications = RecordingNotifications(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            START -> if (RecorderController.state == State.IDLE) prepare(intent)
            STOP -> if (RecorderController.state == State.IDLE) stopSelf() else stopAndSave()
        }
        return START_NOT_STICKY
    }

    private fun prepare(intent: Intent) {
        RecorderController.state = State.STARTING
        options = RecordingOptions.from(intent)
        try {
            startForeground(
                RecordingNotifications.RECORDING_ID, notifications.recording(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
            )
            @Suppress("DEPRECATION") // The replacement does not exist on Android 12.
            val permission = intent.getParcelableExtra<Intent>(PERMISSION) ?: error("No permission to record")
            val manager = getSystemService(MediaProjectionManager::class.java)
            val granted = manager.getMediaProjection(intent.getIntExtra(RESULT_CODE, Activity.RESULT_CANCELED), permission)
                ?: error("Android refused the permission to record")
            granted.registerCallback(projectionEnded, main)
            projection = granted
            // Gives Android's permission box time to slide away, so it is not in the video.
            main.postDelayed(::begin, SETTLE_MILLIS)
        } catch (e: Exception) {
            fail(e)
        }
    }

    private fun begin() {
        val projection = projection
        if (RecorderController.state != State.STARTING || projection == null) return
        try {
            startedAt = LocalDateTime.now()
            withSound = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            val target = File(filesDir, "unfinished.mp4").also { file = it }
            recording = Recording(this, projection, target, withSound, options) { problem ->
                Log.e(TAG, "Recording was interrupted", problem)
                main.post(::stopAndSave)
            }
            RecorderController.state = State.RECORDING
        } catch (e: Exception) {
            fail(e)
        }
    }

    private fun stopAndSave() {
        when (RecorderController.state) {
            State.STARTING -> close()
            State.RECORDING -> {
                RecorderController.state = State.SAVING
                getSystemService(NotificationManager::class.java)
                    .notify(RecordingNotifications.RECORDING_ID, notifications.saving())
                val recording = recording ?: return close()
                val file = file ?: return close()
                worker.execute { finish(recording, file) }
            }
            State.IDLE, State.SAVING -> Unit
        }
    }

    private fun finish(recording: Recording, file: File) {
        try {
            if (recording.finish()) {
                val video = VideoSaver(this).save(file, startedAt)
                notifications.showSaved(video, silent = withSound && !recording.heardSound)
            } else {
                notifications.showFailed(R.string.failed_empty)
            }
        } catch (e: Exception) {
            Log.e(TAG, "The video could not be saved", e)
            notifications.showFailed(R.string.failed_save)
        } finally {
            main.post(::close)
        }
    }

    private fun fail(problem: Exception) {
        Log.e(TAG, "Recording could not start", problem)
        notifications.showFailed(R.string.failed_start)
        close()
    }

    private fun close() {
        main.removeCallbacksAndMessages(null)
        projection?.unregisterCallback(projectionEnded)
        projection?.stop()
        projection = null
        recording = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        RecorderController.state = State.IDLE
        stopSelf()
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "RecorderService"
        private const val START = "start"
        private const val STOP = "stop"
        private const val RESULT_CODE = "resultCode"
        private const val PERMISSION = "permission"
        private const val SETTLE_MILLIS = 700L

        fun startIntent(context: Context, resultCode: Int, permission: Intent): Intent =
            Intent(context, RecorderService::class.java).setAction(START)
                .putExtra(RESULT_CODE, resultCode).putExtra(PERMISSION, permission)

        fun stopIntent(context: Context): Intent = Intent(context, RecorderService::class.java).setAction(STOP)
    }
}
