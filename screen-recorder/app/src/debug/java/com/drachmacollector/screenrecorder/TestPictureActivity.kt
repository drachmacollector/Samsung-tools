package com.drachmacollector.screenrecorder

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import kotlin.math.PI
import kotlin.math.sin

/** Shows four coloured corners and plays a steady tone, so a test can check what was recorded. */
@SuppressLint("ClickableViewAccessibility")
class TestPictureActivity : Activity() {
    private var tone: AudioTrack? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
        window.decorView.windowInsetsController?.hide(android.view.WindowInsets.Type.systemBars())
        setContentView(object : View(this) {
            private val paint = Paint()
            override fun onDraw(canvas: Canvas) {
                val x = width / 2f
                val y = height / 2f
                fill(canvas, Color.RED, 0f, 0f, x, y)
                fill(canvas, Color.GREEN, x, 0f, width.toFloat(), y)
                fill(canvas, Color.BLUE, 0f, y, x, height.toFloat())
                fill(canvas, Color.WHITE, x, y, width.toFloat(), height.toFloat())
            }

            override fun onTouchEvent(event: MotionEvent): Boolean {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) taps++
                return true
            }

            private fun fill(canvas: Canvas, color: Int, l: Float, t: Float, r: Float, b: Float) {
                paint.color = color
                canvas.drawRect(l, t, r, b, paint)
            }
        })
        val rate = 48_000
        val samples = ShortArray(rate) { (sin(2 * PI * 440 * it / rate) * 12_000).toInt().toShort() }
        tone = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            .setAudioFormat(
                AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size * 2)
            .build().apply {
                write(samples, 0, samples.size)
                setLoopPoints(0, samples.size, -1)
                play()
            }
    }

    override fun onDestroy() {
        tone?.release()
        super.onDestroy()
    }

    companion object {
        @Volatile
        var taps = 0
    }
}
