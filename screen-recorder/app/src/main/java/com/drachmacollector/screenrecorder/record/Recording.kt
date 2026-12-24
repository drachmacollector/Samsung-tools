package com.drachmacollector.screenrecorder.record

import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import java.io.File

/** One recording, from the first frame to the finished file. */
class Recording(
    context: Context,
    projection: MediaProjection,
    file: File,
    withSound: Boolean,
    onError: (Exception) -> Unit,
) {
    private val clock = RecordingClock()
    private val writer = Mp4Writer(file, withSound)
    private var encoder: VideoEncoder? = null
    private var renderer: GlRenderer? = null
    private var screen: VirtualDisplay? = null
    private var sound: SoundRecorder? = null

    val heardSound: Boolean get() = sound?.heardSound == true

    init {
        try {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION") // Gives the full screen in real pixels, including the bars.
            context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(metrics)
            val width = metrics.widthPixels
            val height = metrics.heightPixels

            val encoder = VideoEncoder(width, height, 1080, writer, onError).also { encoder = it }
            val renderer = GlRenderer(encoder.surface, encoder.size, width, height, clock, onError).also { renderer = it }
            screen = projection.createVirtualDisplay(
                "Screen recorder", width, height, metrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, renderer.input, null, null,
            )
            if (withSound) startSound(projection)
            renderer.start()
        } catch (e: Exception) {
            finish()
            throw e
        }
    }

    private fun startSound(projection: MediaProjection) {
        try {
            sound = SoundRecorder(projection, writer, clock).also { it.start() }
        } catch (e: Exception) {
            Log.w("Recording", "Recording without sound", e)
            writer.soundFailed()
        }
    }

    /** Ends the recording. Returns true if there is a video worth keeping. Takes a moment. */
    fun finish(): Boolean {
        renderer?.stop()
        screen?.release()
        sound?.finish()
        encoder?.finish()
        return try {
            writer.finish()
        } catch (e: Exception) {
            Log.e("Recording", "The video file could not be finished", e)
            false
        }
    }
}
