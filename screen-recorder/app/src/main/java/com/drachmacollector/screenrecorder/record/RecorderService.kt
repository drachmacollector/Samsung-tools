package com.drachmacollector.screenrecorder.record

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Display
import android.view.WindowManager
import com.drachmacollector.screenrecorder.R
import com.drachmacollector.screenrecorder.area.Area
import com.drachmacollector.screenrecorder.area.Screen
import com.drachmacollector.screenrecorder.edit.Edits
import com.drachmacollector.screenrecorder.overlay.ControlsOverlay
import com.drachmacollector.screenrecorder.overlay.CountdownOverlay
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
    private var countdown: CountdownOverlay? = null
    private var controls: ControlsOverlay? = null
    private var file: File? = null
    private var startedAt = LocalDateTime.now()
    private var withSound = false
    private var options = RecordingOptions(null, 0, Quality.HIGH)

    private val disarm = Runnable { RecorderController.deleteArmed = false }
    private val showState: () -> Unit = ::updateNotification

    private val projectionEnded = object : MediaProjection.Callback() {
        override fun onStop() = stopAndSave()
    }

    override fun onCreate() {
        super.onCreate()
        notifications = RecordingNotifications(this)
        RecorderController.addListener(showState)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        when {
            action == START && RecorderController.state == State.IDLE -> prepare(intent)
            RecorderController.state == State.IDLE -> stopSelf()
            action == STOP -> stopAndSave()
            action == STOP_FROM_PANEL -> stopAndSave(fromPanel = true)
            action == PAUSE -> pause()
            action == RESUME -> resume()
            action == DELETE -> delete()
        }
        return START_NOT_STICKY
    }

    private fun prepare(intent: Intent) {
        RecorderController.state = State.STARTING
        options = RecordingOptions.from(intent)
        RecordingNotifications.hideSaved(this)
        try {
            startForeground(
                RecordingNotifications.RECORDING_ID, notifications.current(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
            )
            @Suppress("DEPRECATION") // The replacement does not exist on Android 12.
            val permission = intent.getParcelableExtra<Intent>(PERMISSION) ?: error("No permission to record")
            val manager = getSystemService(MediaProjectionManager::class.java)
            val granted = manager.getMediaProjection(intent.getIntExtra(RESULT_CODE, Activity.RESULT_CANCELED), permission)
                ?: error("Android refused the permission to record")
            granted.registerCallback(projectionEnded, main)
            projection = granted
            // Gives Android's permission box time to slide away, so it is not in the video.
            main.postDelayed(::countDown, SETTLE_MILLIS)
        } catch (e: Exception) {
            fail(e)
        }
    }

    private fun countDown() {
        if (RecorderController.state != State.STARTING) return
        if (!Settings.canDrawOverlays(this)) {
            begin()
            return
        }
        try {
            // Floating windows need a context of their own to know the real size of the screen.
            val display = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
            val floating = createDisplayContext(display)
                .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
            val windows = floating.getSystemService(WindowManager::class.java)
            val screen = Screen.of(windows)
            val chosen = options.area?.fitted(screen.width, screen.height, Area.SMALLEST)
            if (chosen != null) {
                controls = ControlsOverlay(floating, windows, chosen, screen) { recording?.moveTo(it) }
            }
            if (options.countdownSeconds == 0) {
                begin()
                return
            }
            countdown = CountdownOverlay(floating, windows).also {
                it.show(options.countdownSeconds, chosen ?: Area(0, 0, screen.width, screen.height)) {
                    // A short wait, so the last number is gone before the first frame.
                    main.postDelayed(::begin, COUNTDOWN_GONE_MILLIS)
                }
            }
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
                main.post { stopAndSave() }
            }
            RecorderController.clock = recording?.clock
            RecorderController.state = State.RECORDING
            controls?.show()
        } catch (e: Exception) {
            fail(e)
        }
    }

    private fun pause() {
        if (RecorderController.state != State.RECORDING) return
        recording?.clock?.pause()
        RecorderController.state = State.PAUSED
    }

    private fun resume() {
        if (RecorderController.state != State.PAUSED) return
        recording?.clock?.resume()
        RecorderController.state = State.RECORDING
    }

    private fun delete() {
        when {
            RecorderController.state == State.STARTING -> close()
            !RecorderController.deleteArmed -> {
                RecorderController.deleteArmed = true
                main.postDelayed(disarm, DELETE_AGAIN_MILLIS)
            }
            else -> end { recording, file ->
                recording.finish()
                file.delete()
            }
        }
    }

    private fun stopAndSave(fromPanel: Boolean = false) {
        if (RecorderController.state == State.STARTING) return close()
        val ending = recording?.clock?.takeIf { fromPanel }?.let { clock ->
            val opened = clock.videoTime(RecorderController.panelOpenedNanos)?.let { it / 1_000_000 }
            Edits.tidyEnd(clock.elapsedMillis(), opened)
        }
        end { recording, file -> save(recording, file, ending) }
    }

    /** Stops recording and hands the file to [then], away from the main thread. */
    private fun end(then: (Recording, File) -> Unit) {
        if (RecorderController.state != State.RECORDING && RecorderController.state != State.PAUSED) return
        val recording = recording ?: return close()
        val file = file ?: return close()
        recording.clock.pause()
        hideFloating()
        RecorderController.state = State.SAVING
        worker.execute {
            try {
                then(recording, file)
            } finally {
                main.post(::close)
            }
        }
    }

    private fun save(recording: Recording, file: File, ending: Long?) {
        try {
            if (recording.finish()) {
                val video = VideoSaver(this).save(file, startedAt, ending)
                notifications.showSaved(video, silent = withSound && !recording.heardSound)
            } else {
                notifications.showFailed(R.string.failed_empty)
            }
        } catch (e: Exception) {
            Log.e(TAG, "The video could not be saved", e)
            notifications.showFailed(R.string.failed_save)
        }
    }

    private fun hideFloating() {
        countdown?.hide()
        countdown = null
        controls?.hide()
        controls = null
    }

    private fun fail(problem: Exception) {
        Log.e(TAG, "Recording could not start", problem)
        notifications.showFailed(R.string.failed_start)
        close()
    }

    private fun close() {
        main.removeCallbacksAndMessages(null)
        hideFloating()
        projection?.unregisterCallback(projectionEnded)
        projection?.stop()
        projection = null
        recording = null
        RecorderController.clock = null
        RecorderController.deleteArmed = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        RecorderController.state = State.IDLE
        stopSelf()
    }

    private fun updateNotification() {
        if (RecorderController.state == State.IDLE) return
        getSystemService(NotificationManager::class.java).notify(RecordingNotifications.RECORDING_ID, notifications.current())
    }

    override fun onDestroy() {
        RecorderController.removeListener(showState)
        worker.shutdown()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "RecorderService"
        private const val START = "start"
        const val STOP = "stop"
        const val STOP_FROM_PANEL = "stopFromPanel"
        const val PAUSE = "pause"
        const val RESUME = "resume"
        const val DELETE = "delete"
        private const val DELETE_AGAIN_MILLIS = 3_000L
        private const val RESULT_CODE = "resultCode"
        private const val PERMISSION = "permission"
        private const val SETTLE_MILLIS = 700L
        private const val COUNTDOWN_GONE_MILLIS = 200L

        fun startIntent(context: Context, resultCode: Int, permission: Intent): Intent =
            Intent(context, RecorderService::class.java).setAction(START)
                .putExtra(RESULT_CODE, resultCode).putExtra(PERMISSION, permission)

        fun intent(context: Context, action: String): Intent = Intent(context, RecorderService::class.java).setAction(action)
    }
}
