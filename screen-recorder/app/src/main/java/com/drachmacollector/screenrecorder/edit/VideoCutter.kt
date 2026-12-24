package com.drachmacollector.screenrecorder.edit

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.FileDescriptor
import java.io.IOException
import java.nio.ByteBuffer

/**
 * Makes a new MP4 from parts of another. The picture and sound are copied as they are, so it is quick and
 * loses no quality. A part can only begin on a complete picture, which our recordings have twice a second.
 */
class VideoCutter(private val open: (MediaExtractor) -> Unit) {

    fun cut(parts: List<Part>, output: FileDescriptor) {
        val source = MediaExtractor()
        try {
            open(source)
            val muxer = MediaMuxer(output, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            try {
                copy(source, parts, muxer)
            } finally {
                muxer.release()
            }
        } finally {
            source.release()
        }
    }

    private fun copy(source: MediaExtractor, parts: List<Part>, muxer: MediaMuxer) {
        val targets = HashMap<Int, Int>()
        var video = -1
        var largest = 1 shl 20
        for (track in 0 until source.trackCount) {
            val format = source.getTrackFormat(track)
            val type = format.getString(MediaFormat.KEY_MIME) ?: continue
            if (!type.startsWith("video/") && !type.startsWith("audio/")) continue
            if (type.startsWith("video/")) video = track
            if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) largest = maxOf(largest, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
            targets[track] = muxer.addTrack(format)
        }
        if (video < 0) throw IOException("There is no picture in this video")
        muxer.start()

        val buffer = ByteBuffer.allocateDirect(largest)
        val info = MediaCodec.BufferInfo()
        var written = 0L
        var pictures = 0
        for (part in parts) {
            val from = keyFrame(source, video, part.startMillis * 1_000)
            val to = part.endMillis * 1_000
            if (to <= from) continue
            targets.keys.forEach(source::selectTrack)
            source.seekTo(from, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val finished = HashSet<Int>()
            while (finished.size < targets.size) {
                val track = source.sampleTrackIndex
                if (track < 0) break
                val time = source.sampleTime
                if (time >= to) {
                    finished += track
                } else if (time >= from) {
                    val size = source.readSampleData(buffer, 0)
                    val key = source.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                    info.set(0, size, written + time - from, if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                    muxer.writeSampleData(targets.getValue(track), buffer, info)
                    if (track == video) pictures++
                }
                source.advance()
            }
            targets.keys.forEach(source::unselectTrack)
            written += to - from
        }
        if (pictures == 0) throw IOException("Nothing was left after cutting")
        muxer.stop()
    }

    companion object {
        /** The complete picture nearest to [time]. Both are in millionths of a second. */
        fun keyFrame(source: MediaExtractor, video: Int, time: Long): Long {
            for (track in 0 until source.trackCount) source.unselectTrack(track)
            source.selectTrack(video)
            source.seekTo(time, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            val found = source.sampleTime
            source.unselectTrack(video)
            return maxOf(found, 0)
        }
    }
}
