package com.drachmacollector.screenrecorder.record

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.util.Log
import java.nio.ByteOrder
import kotlin.math.abs

/** Records the sound other apps are playing, without using the microphone. */
@SuppressLint("MissingPermission") // The service only creates this after checking the permission.
class SoundRecorder(projection: MediaProjection, private val writer: Mp4Writer, private val clock: RecordingClock) {
    private val record: AudioRecord
    private val codec: MediaCodec
    private val timeline = SoundTimeline(SAMPLE_RATE)
    private val timestamp = AudioTimestamp()
    private val info = MediaCodec.BufferInfo()
    private val silence = ShortArray(SAMPLE_RATE / 10 * CHANNELS)
    private var framesRead = 0L
    private var framesEncoded = 0L

    @Volatile
    private var running = true

    /** False if nothing but silence was heard, which can mean the app blocks sound recording. */
    @Volatile
    var heardSound = false
        private set

    init {
        val capture = AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .build()
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
            .build()
        val smallest = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        record = AudioRecord.Builder()
            .setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(smallest * 4, SAMPLE_RATE * CHANNELS))
            .setAudioPlaybackCaptureConfig(capture)
            .build()
        codec = try {
            createEncoder()
        } catch (e: Exception) {
            record.release()
            throw e
        }
    }

    private fun createEncoder(): MediaCodec {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, CHANNELS).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
        }
        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        try {
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()
        } catch (e: Exception) {
            encoder.release()
            throw e
        }
        return encoder
    }

    private val thread = Thread(::run, "sound-recorder").apply { priority = Thread.MAX_PRIORITY }

    fun start() = thread.start()

    /** Stops listening and waits for the remaining sound to be written. */
    fun finish() {
        running = false
        thread.join(5_000)
    }

    private fun run() {
        try {
            record.startRecording()
            check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Android refused to record sound" }
            val buffer = ShortArray(CHUNK_FRAMES * CHANNELS)
            while (running) {
                val count = record.read(buffer, 0, buffer.size, AudioRecord.READ_NON_BLOCKING)
                check(count >= 0) { "Sound could not be read: $count" }
                if (count > 0) {
                    val frames = count / CHANNELS
                    framesRead += frames
                    // Sound from before the video or from a pause is dropped.
                    clock.videoTime(startOf(frames))?.let { add(buffer, frames, it) }
                } else {
                    // Nothing arrived. Add silence if that goes on for too long.
                    val now = clock.videoTime(System.nanoTime())
                    if (now != null) {
                        if (now - timeline.written * 1_000_000_000 / SAMPLE_RATE > LATE_NANOS) {
                            encodeSilence(timeline.fillTo(now - LATE_NANOS / 2))
                        }
                    }
                    Thread.sleep(5)
                }
                drain(untilEnd = false)
            }
            sendEnd()
            drain(untilEnd = true)
        } catch (e: Exception) {
            Log.w(TAG, "Sound recording stopped", e)
            writer.soundFailed()
        } finally {
            record.release()
            codec.release()
        }
    }

    private fun add(samples: ShortArray, frames: Int, startNanos: Long) {
        if (!heardSound) heardSound = (0 until frames * CHANNELS).any { abs(samples[it].toInt()) > QUIET }
        val step = timeline.place(startNanos, frames)
        encodeSilence(step.silence)
        encode(samples, step.skip, step.keep)
    }

    /** When the last [frames] that were read began, on the same clock as the picture. */
    private fun startOf(frames: Int): Long {
        val first = framesRead - frames
        val estimate = System.nanoTime() - frames * 1_000_000_000L / SAMPLE_RATE
        if (record.getTimestamp(timestamp, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS) {
            val exact = timestamp.nanoTime + (first - timestamp.framePosition) * 1_000_000_000L / SAMPLE_RATE
            if (abs(exact - estimate) < 1_000_000_000L) return exact
        }
        return estimate
    }

    private fun encodeSilence(frames: Int) {
        var left = frames
        while (left > 0) {
            val part = minOf(left, silence.size / CHANNELS)
            encode(silence, 0, part)
            left -= part
        }
    }

    private fun encode(samples: ShortArray, from: Int, frames: Int) {
        var done = 0
        while (done < frames) {
            val index = codec.dequeueInputBuffer(10_000)
            if (index < 0) {
                drain(untilEnd = false)
                continue
            }
            val buffer = codec.getInputBuffer(index)!!.order(ByteOrder.nativeOrder())
            val part = minOf(frames - done, buffer.capacity() / FRAME_BYTES)
            buffer.asShortBuffer().put(samples, (from + done) * CHANNELS, part * CHANNELS)
            codec.queueInputBuffer(index, 0, part * FRAME_BYTES, encodedTime(), 0)
            framesEncoded += part
            done += part
        }
    }

    private fun sendEnd() {
        repeat(100) {
            val index = codec.dequeueInputBuffer(10_000)
            if (index >= 0) {
                codec.queueInputBuffer(index, 0, 0, encodedTime(), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                return
            }
            drain(untilEnd = false)
        }
        error("The sound encoder is stuck")
    }

    private fun encodedTime() = framesEncoded * 1_000_000 / SAMPLE_RATE

    private fun drain(untilEnd: Boolean) {
        val giveUp = System.nanoTime() + 3_000_000_000L
        while (true) {
            val index = codec.dequeueOutputBuffer(info, if (untilEnd) 10_000 else 0)
            when {
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> writer.setFormat(Mp4Writer.Track.SOUND, codec.outputFormat)
                index >= 0 -> {
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        writer.write(Mp4Writer.Track.SOUND, codec.getOutputBuffer(index)!!, info)
                    }
                    codec.releaseOutputBuffer(index, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!untilEnd || System.nanoTime() > giveUp) return
            }
        }
    }

    private companion object {
        const val TAG = "SoundRecorder"
        const val SAMPLE_RATE = 48_000
        const val CHANNELS = 2
        const val FRAME_BYTES = CHANNELS * 2
        const val CHUNK_FRAMES = 480
        const val QUIET = 8
        const val LATE_NANOS = 300_000_000L
    }
}
