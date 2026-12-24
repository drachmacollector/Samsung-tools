package com.drachmacollector.screenrecorder.save

import android.content.ContentValues
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Environment
import android.os.FileUtils
import android.provider.MediaStore
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Moves a finished recording into Movies/Screen Recorder, where Gallery and other apps can see it. */
class VideoSaver(private val context: Context) {

    fun save(file: File, startedAt: LocalDateTime): Uri {
        val resolver = context.contentResolver
        val details = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName(startedAt))
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Screen Recorder")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val folder = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(folder, details) ?: throw IOException("The phone refused a new video")
        try {
            val copied = resolver.openOutputStream(uri).use { out ->
                FileInputStream(file).use { FileUtils.copy(it, out ?: throw IOException("The new video cannot be written")) }
            }
            if (copied != file.length()) throw IOException("Only part of the video was copied")
            checkItOpens(uri)
            resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        // Only now is it safe to remove the private copy.
        file.delete()
        return uri
    }

    private fun checkItOpens(uri: Uri) {
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(context, uri)
            val length = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            if (length == null) throw IOException("The saved video does not open")
        } finally {
            reader.release()
        }
    }

    companion object {
        private val NAME = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss", Locale.ROOT)

        fun fileName(startedAt: LocalDateTime) = "Recording_${startedAt.format(NAME)}.mp4"
    }
}
