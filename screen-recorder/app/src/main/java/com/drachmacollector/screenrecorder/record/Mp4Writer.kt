package com.drachmacollector.screenrecorder.record

import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

/**
 * Puts picture and sound into one MP4 file. Android needs to know about both before the first write,
 * so anything that arrives early is held back until then. Safe to call from any thread.
 */
class Mp4Writer(file: File, withSound: Boolean) {
    enum class Track { VIDEO, SOUND }

    private class Held(val track: Track, val data: ByteBuffer, val info: MediaCodec.BufferInfo)

    private val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private val expected = if (withSound) mutableSetOf(Track.VIDEO, Track.SOUND) else mutableSetOf(Track.VIDEO)
    private val formats = mutableMapOf<Track, MediaFormat>()
    private val ids = mutableMapOf<Track, Int>()
    private val lastTime = mutableMapOf<Track, Long>()
    private val held = ArrayList<Held>()
    private var started = false
    private var closed = false

    @Synchronized
    fun setFormat(track: Track, format: MediaFormat) {
        if (started || closed) return
        formats[track] = format
        startIfReady()
    }

    /** Carries on with picture only if sound turns out not to work. */
    @Synchronized
    fun soundFailed() {
        if (started || closed) return
        expected.remove(Track.SOUND)
        formats.remove(Track.SOUND)
        held.removeAll { it.track == Track.SOUND }
        startIfReady()
    }

    @Synchronized
    fun write(track: Track, data: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (closed || info.size == 0 || track !in expected) return
        if (started) {
            writeNow(track, data, info)
            return
        }
        val copy = ByteBuffer.allocateDirect(info.size)
        data.position(info.offset).limit(info.offset + info.size)
        copy.put(data).flip()
        held += Held(track, copy, MediaCodec.BufferInfo().apply { set(0, info.size, info.presentationTimeUs, info.flags) })
    }

    /** Finishes the file. Returns false if no picture was ever recorded. */
    @Synchronized
    fun finish(): Boolean {
        if (closed) return false
        if (!started && Track.VIDEO in formats) {
            expected.retainAll(formats.keys)
            startIfReady()
        }
        closed = true
        val hasVideo = Track.VIDEO in lastTime
        try {
            if (started) muxer.stop()
        } finally {
            muxer.release()
        }
        return hasVideo
    }

    private fun startIfReady() {
        if (!formats.keys.containsAll(expected)) return
        for (track in expected) ids[track] = muxer.addTrack(formats.getValue(track))
        muxer.start()
        started = true
        held.sortBy { it.info.presentationTimeUs }
        for (item in held) if (item.track in expected) writeNow(item.track, item.data, item.info)
        held.clear()
    }

    private fun writeNow(track: Track, data: ByteBuffer, info: MediaCodec.BufferInfo) {
        // Times must always go forwards, or the whole file is rejected.
        val last = lastTime[track]
        if (last != null && info.presentationTimeUs <= last) info.presentationTimeUs = last + 1
        lastTime[track] = info.presentationTimeUs
        muxer.writeSampleData(ids.getValue(track), data, info)
    }
}
