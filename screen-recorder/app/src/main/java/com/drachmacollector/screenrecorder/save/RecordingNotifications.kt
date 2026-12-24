package com.drachmacollector.screenrecorder.save

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import com.drachmacollector.screenrecorder.R
import com.drachmacollector.screenrecorder.record.RecorderService

class RecordingNotifications(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    init {
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(RECORDING, context.getString(R.string.channel_recording), NotificationManager.IMPORTANCE_LOW),
                NotificationChannel(SAVED, context.getString(R.string.channel_saved), NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { setSound(null, null) },
            ),
        )
    }

    fun recording(): Notification {
        val stop = PendingIntent.getService(
            context, 0, RecorderService.stopIntent(context), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(context, RECORDING)
            .setSmallIcon(R.drawable.ic_record)
            .setColor(context.getColor(R.color.accent))
            .setContentTitle(context.getString(R.string.recording))
            .setOngoing(true)
            .setUsesChronometer(true)
            .setForegroundServiceBehavior()
            .addAction(Notification.Action.Builder(Icon.createWithResource(context, R.drawable.ic_stop), context.getString(R.string.stop), stop).build())
            .build()
    }

    fun saving(): Notification = Notification.Builder(context, RECORDING)
        .setSmallIcon(R.drawable.ic_record)
        .setColor(context.getColor(R.color.accent))
        .setContentTitle(context.getString(R.string.saving))
        .setProgress(0, 0, true)
        .setOngoing(true)
        .build()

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
        private const val RECORDING = "recording"
        private const val SAVED = "saved"
    }
}
