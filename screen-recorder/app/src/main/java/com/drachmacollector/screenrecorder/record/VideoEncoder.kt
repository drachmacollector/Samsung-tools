package com.drachmacollector.screenrecorder.record

import android.media.MediaCodec
import android.media.MediaCodecInfo.CodecCapabilities
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaCodecInfo.EncoderCapabilities
import android.media.MediaFormat
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Turns the frames drawn on [surface] into H.264 video. */
class VideoEncoder(
    sourceWidth: Int,
    sourceHeight: Int,
    shortSide: Int,
    private val writer: Mp4Writer,
    private val onError: (Exception) -> Unit,
) {
    private val codec = MediaCodec.createEncoderByType(MIME)
    private val thread = HandlerThread("video-encoder").apply { start() }
    private val finished = CountDownLatch(1)

    val size: VideoSize
    val surface: Surface

    init {
        try {
            val caps = codec.codecInfo.getCapabilitiesForType(MIME)
            val video = checkNotNull(caps.videoCapabilities)
            size = VideoSize.choose(
                sourceWidth, sourceHeight, shortSide, video.widthAlignment, video.heightAlignment,
            ) { w, h -> video.isSizeSupported(w, h) }
            configure(caps)
            surface = codec.createInputSurface()
            codec.start()
        } catch (e: Exception) {
            codec.release()
            thread.quitSafely()
            throw e
        }
    }

    private fun configure(caps: CodecCapabilities) {
        val callback = object : MediaCodec.Callback() {
            override fun onInputBufferAvailable(codec: MediaCodec, index: Int) = Unit

            override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
                try {
                    val last = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        codec.getOutputBuffer(index)?.let { writer.write(Mp4Writer.Track.VIDEO, it, info) }
                    }
                    codec.releaseOutputBuffer(index, false)
                    if (last) finished.countDown()
                } catch (e: Exception) {
                    finished.countDown()
                    onError(e)
                }
            }

            override fun onError(codec: MediaCodec, e: MediaCodec.CodecException) {
                finished.countDown()
                this@VideoEncoder.onError(e)
            }

            override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) {
                try {
                    writer.setFormat(Mp4Writer.Track.VIDEO, format)
                } catch (e: Exception) {
                    onError(e)
                }
            }
        }
        // High profile looks better at the same file size. Fall back to the phone's default if refused.
        for (highProfile in listOf(true, false)) {
            try {
                codec.setCallback(callback, Handler(thread.looper))
                codec.configure(format(caps, highProfile), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                return
            } catch (e: Exception) {
                if (!highProfile) throw e
                Log.w(TAG, "High profile refused, using the default", e)
                codec.reset()
            }
        }
    }

    private fun format(caps: CodecCapabilities, highProfile: Boolean) =
        MediaFormat.createVideoFormat(MIME, size.width, size.height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, size.bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, FRAME_RATE)
            // A complete picture twice a second lets the editor cut close to where it is asked to.
            setFloat(MediaFormat.KEY_I_FRAME_INTERVAL, 0.5f)
            setInteger(MediaFormat.KEY_PRIORITY, 0)
            setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
            setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
            setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            if (checkNotNull(caps.encoderCapabilities).isBitrateModeSupported(EncoderCapabilities.BITRATE_MODE_VBR)) {
                setInteger(MediaFormat.KEY_BITRATE_MODE, EncoderCapabilities.BITRATE_MODE_VBR)
            }
            if (highProfile) {
                setInteger(MediaFormat.KEY_PROFILE, CodecProfileLevel.AVCProfileHigh)
                setInteger(MediaFormat.KEY_LEVEL, CodecProfileLevel.AVCLevel5)
            }
        }

    /** Call after the last frame has been drawn. Waits for the remaining video to be written. */
    fun finish() {
        try {
            codec.signalEndOfInputStream()
            if (!finished.await(5, TimeUnit.SECONDS)) Log.w(TAG, "The encoder did not finish in time")
            codec.stop()
        } catch (e: Exception) {
            Log.w(TAG, "The encoder did not close cleanly", e)
        } finally {
            codec.release()
            surface.release()
            thread.quitSafely()
        }
    }

    companion object {
        const val FRAME_RATE = 30
        private const val MIME = MediaFormat.MIMETYPE_VIDEO_AVC
        private const val TAG = "VideoEncoder"
    }
}
