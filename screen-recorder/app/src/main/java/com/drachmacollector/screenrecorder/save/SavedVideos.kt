package com.drachmacollector.screenrecorder.save

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore

data class SavedVideo(val uri: Uri, val name: String, val addedMillis: Long, val lengthMillis: Long, val bytes: Long)

/** The videos this app has saved, straight from the phone's own list of media. */
class SavedVideos(private val context: Context) {

    fun newestFirst(): List<SavedVideo> {
        val columns = arrayOf(
            MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.DATE_ADDED,
            MediaStore.Video.Media.DURATION, MediaStore.Video.Media.SIZE,
        )
        val order = "${MediaStore.Video.Media.DATE_ADDED} DESC, ${MediaStore.Video.Media._ID} DESC"
        val inFolder = "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ?"
        val videos = ArrayList<SavedVideo>()
        context.contentResolver.query(LIST, columns, inFolder, arrayOf("${VideoSaver.FOLDER}/%"), order)?.use {
            while (it.moveToNext()) {
                videos += SavedVideo(
                    ContentUris.withAppendedId(LIST, it.getLong(0)), it.getString(1) ?: "", it.getLong(2) * 1000, it.getLong(3), it.getLong(4),
                )
            }
        }
        return videos
    }

    fun nameOf(video: Uri): String? =
        context.contentResolver.query(video, arrayOf(MediaStore.Video.Media.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }

    /** Returns false if the video could not be deleted. */
    fun delete(video: Uri): Boolean = try {
        context.contentResolver.delete(video, null, null) > 0
    } catch (e: SecurityException) {
        false
    }

    companion object {
        val LIST: Uri = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    }
}
