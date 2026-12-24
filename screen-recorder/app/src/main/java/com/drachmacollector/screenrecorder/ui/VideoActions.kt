package com.drachmacollector.screenrecorder.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import android.widget.Toast
import com.drachmacollector.screenrecorder.R
import com.drachmacollector.screenrecorder.save.RecordingNotifications
import com.drachmacollector.screenrecorder.save.SavedVideos

/** Sharing and deleting, used by the list, the editor and the notification. */
object VideoActions {
    fun shareIntent(context: Context, video: Uri): Intent {
        val send = Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, video)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(null, video)
        return Intent.createChooser(send, context.getString(R.string.share))
    }

    fun askToDelete(activity: Activity, video: Uri, deleted: () -> Unit) {
        AlertDialog.Builder(activity)
            .setTitle(R.string.delete_title)
            .setMessage(R.string.delete_text)
            .setPositiveButton(R.string.delete) { _, _ ->
                if (SavedVideos(activity).delete(video)) {
                    RecordingNotifications.hideSaved(activity)
                    deleted()
                } else Toast.makeText(activity, R.string.delete_failed, Toast.LENGTH_LONG).show()
            }
            .setNegativeButton(R.string.keep, null)
            .show()
    }

    fun clock(millis: Long): String = DateUtils.formatElapsedTime(millis / 1000)
}
