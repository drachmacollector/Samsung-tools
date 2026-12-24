package com.drachmacollector.screenrecorder.save

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import com.drachmacollector.screenrecorder.R
import com.drachmacollector.screenrecorder.record.RecorderController
import com.drachmacollector.screenrecorder.record.RecorderController.State
import com.drachmacollector.screenrecorder.record.RecorderService

class RecordingNotifications(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    init {
        manager.deleteNotificationChannel("recording") // Used by the first version, and too small.
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(RECORDING, context.getString(R.string.channel_recording), NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { setSound(null, null); enableVibration(false); setShowBadge(false) },
                NotificationChannel(SAVED, context.getString(R.string.channel_saved), NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { setSound(null, null) },
            ),
        )
    }

    /** The notification with the controls, matching what the recorder is doing right now. */
    fun current(): Notification = Notification.Builder(context, RECORDING)
        .setSmallIcon(R.drawable.ic_record)
        .setColor(context.getColor(R.color.accent))
        .setStyle(Notification.DecoratedCustomViewStyle())
        .setCustomContentView(controls(R.layout.notification_small))
        .setCustomBigContentView(controls(R.layout.notification_big))
        .setCategory(Notification.CATEGORY_SERVICE)
        .setVisibility(Notification.VISIBILITY_PUBLIC)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setForegroundServiceBehavior()
        .build()

    private fun controls(layout: Int) = RemoteViews(context.packageName, layout).apply {
        val state = RecorderController.state
        val paused = state == State.PAUSED
        val running = state == State.RECORDING || paused
        val armed = RecorderController.deleteArmed

        val title = when {
            armed -> R.string.delete_again
            state == State.STARTING -> R.string.starting
            paused -> R.string.paused
            running -> R.string.recording
            else -> R.string.saving
        }
        setTextViewText(R.id.title, context.getString(title))
        setChronometer(R.id.time, SystemClock.elapsedRealtime() - RecorderController.elapsedMillis, null, state == State.RECORDING)
        setViewVisibility(R.id.time, if (running) View.VISIBLE else View.GONE)

        setViewVisibility(R.id.pause, if (running) View.VISIBLE else View.GONE)
        setViewVisibility(R.id.stop, if (running) View.VISIBLE else View.GONE)
        setViewVisibility(R.id.delete, if (RecorderController.isActive) View.VISIBLE else View.GONE)
        setImageViewResource(R.id.pause_icon, if (paused) R.drawable.ic_record else R.drawable.ic_pause)
        setInt(R.id.delete, "setBackgroundResource", if (armed) R.drawable.button_red else R.drawable.button_grey)
        if (layout == R.layout.notification_big) {
            setTextViewText(R.id.pause_label, context.getString(if (paused) R.string.resume else R.string.pause))
            setTextViewText(R.id.delete_label, context.getString(if (state == State.STARTING) R.string.cancel else R.string.delete))
        }
        setContentDescription(R.id.pause, context.getString(if (paused) R.string.resume else R.string.pause))

        setOnClickPendingIntent(R.id.pause, action(if (paused) RecorderService.RESUME else RecorderService.PAUSE))
        setOnClickPendingIntent(R.id.stop, action(RecorderService.STOP_FROM_PANEL))
        setOnClickPendingIntent(R.id.delete, action(RecorderService.DELETE))
    }

    private fun action(name: String) =
        PendingIntent.getService(context, 0, RecorderService.intent(context, name), PendingIntent.FLAG_IMMUTABLE)

    fun showSaved(video: Uri, silent: Boolean) {
        val open = Intent(Intent.ACTION_VIEW).setDataAndType(video, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val tap = PendingIntent.getActivity(context, 1, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        show(R.string.saved, if (silent) R.string.saved_silent else R.string.saved_where, tap)
    }

    fun showFailed(message: Int) = show(R.string.failed, message, null)

    private fun show(title: Int, text: Int, tap: PendingIntent?) {
        val message = context.getString(text)
        manager.notify(
            SAVED_ID,
            Notification.Builder(context, SAVED)
                .setSmallIcon(R.drawable.ic_record)
                .setColor(context.getColor(R.color.accent))
                .setContentTitle(context.getString(title))
                .setContentText(message)
                .setStyle(Notification.BigTextStyle().bigText(message))
                .setContentIntent(tap)
                .setAutoCancel(true)
                .build(),
        )
    }

    private fun Notification.Builder.setForegroundServiceBehavior() = apply {
        if (android.os.Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
    }

    companion object {
        const val RECORDING_ID = 1
        private const val SAVED_ID = 2
        private const val RECORDING = "controls"
        private const val SAVED = "saved"
    }
}
