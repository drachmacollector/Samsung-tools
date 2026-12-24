package com.drachmacollector.screenrecorder.save

import android.content.ContentValues
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Log
import com.drachmacollector.screenrecorder.edit.Part
import com.drachmacollector.screenrecorder.edit.VideoCutter
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Puts videos into Movies/Screen Recorder, where Gallery and other apps can see them. */
class VideoSaver(private val context: Context) {

    /** Saves a finished recording. If [endMillis] is given, everything after it is cut off. */
    fun save(file: File, startedAt: LocalDateTime, endMillis: Long? = null): Uri {
        val video = create(fileName(startedAt)) { target ->
            if (endMillis == null || !cutEnd(file, endMillis, target)) copy(file, target)
        }
        // Only now is it safe to remove the private copy.
        file.delete()
        return video
    }

    /** Saves the chosen parts of a video as a new one. The original is not touched. */
    fun saveParts(original: Uri, name: String, parts: List<Part>): Uri = create(name) { target ->
        VideoCutter { it.setDataSource(context, original, null) }.cut(parts, target.fileDescriptor)
    }

    /** Tidying the end must never cost the user a recording, so any problem falls back to the whole video. */
    private fun cutEnd(file: File, endMillis: Long, target: ParcelFileDescriptor): Boolean = try {
        VideoCutter { it.setDataSource(file.path) }.cut(listOf(Part(0, endMillis)), target.fileDescriptor)
        true
    } catch (e: Exception) {
        Log.w("VideoSaver", "The end could not be tidied, keeping the whole video", e)
        false
    }

    private fun copy(file: File, target: ParcelFileDescriptor) {
        FileInputStream(file).channel.use { from ->
            val to = FileOutputStream(target.fileDescriptor).channel
            to.truncate(0)
            to.position(0)
            var done = 0L
            while (done < from.size()) done += from.transferTo(done, from.size() - done, to)
        }
    }

    private fun create(name: String, write: (ParcelFileDescriptor) -> Unit): Uri {
        val resolver = context.contentResolver
        val details = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, FOLDER)
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val videos = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(videos, details) ?: throw IOException("The phone refused a new video")
        try {
            (resolver.openFileDescriptor(uri, "rw") ?: throw IOException("The new video cannot be written")).use(write)
            checkItOpens(uri)
            resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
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
        val FOLDER = "${Environment.DIRECTORY_MOVIES}/Screen Recorder"
        private val NAME = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss", Locale.ROOT)

        fun fileName(startedAt: LocalDateTime) = "Recording_${startedAt.format(NAME)}.mp4"

        /** Android adds a number by itself if a video with this name already exists. */
        fun editedName(original: String) = original.removeSuffix(".mp4").removeSuffix("_edited") + "_edited.mp4"
    }
}
