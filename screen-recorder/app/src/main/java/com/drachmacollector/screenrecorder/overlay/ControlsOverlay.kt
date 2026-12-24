package com.drachmacollector.screenrecorder.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Chronometer
import android.widget.ImageView
import android.widget.LinearLayout
import com.drachmacollector.screenrecorder.R
import com.drachmacollector.screenrecorder.area.Area
import com.drachmacollector.screenrecorder.area.BarPlace
import com.drachmacollector.screenrecorder.area.Screen
import com.drachmacollector.screenrecorder.overlay.OverlayWindow.removeSafely
import com.drachmacollector.screenrecorder.record.RecorderController
import com.drachmacollector.screenrecorder.record.RecorderController.State

/**
 * A thin outline around the recorded area, and a small bar of controls next to it. Both stay outside the
 * area, so neither ends up in the video.
 */
class ControlsOverlay(
    private val context: Context,
    private val windows: WindowManager,
    private var area: Area,
    private val screen: Screen,
    private val onMoved: (Area) -> Unit,
) {
    private val density = context.resources.displayMetrics.density
    private val length = dp(LENGTH_DP)
    private val thickness = dp(THICKNESS_DP)
    private val outline = Outline(context)
    private val refresh: () -> Unit = ::showState

    private var bar: LinearLayout? = null
    private var upright = false
    private lateinit var time: Chronometer
    private lateinit var pause: ImageView
    private lateinit var delete: ImageView

    fun show() {
        windows.addView(outline, OverlayWindow.params(screen.width, screen.height, 0, 0, touchable = false))
        placeBar()
        RecorderController.addListener(refresh)
    }

    fun hide() {
        RecorderController.removeListener(refresh)
        windows.removeSafely(bar)
        windows.removeSafely(outline)
        bar = null
    }

    private fun findPlace(area: Area) = placeFor(area, screen, density)

    private fun placeBar() {
        val place = findPlace(area) ?: return
        val width = if (place.upright) thickness else length
        val height = if (place.upright) length else thickness
        val params = OverlayWindow.params(width, height, place.left, place.top, touchable = true)
        val old = bar
        if (old != null && upright == place.upright) {
            windows.updateViewLayout(old, params)
        } else {
            windows.removeSafely(old)
            upright = place.upright
            bar = buildBar(place.upright).also { windows.addView(it, params) }
        }
        showState()
    }

    private fun buildBar(upright: Boolean) = LinearLayout(context).apply {
        orientation = if (upright) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        setBackgroundResource(R.drawable.panel_dark)
        addView(button(R.drawable.ic_move, R.string.move_area).also(::makeMovable))
        time = Chronometer(context).apply {
            gravity = Gravity.CENTER
            textSize = 13f
            setTextColor(context.getColor(R.color.white))
        }
        addView(time, LinearLayout.LayoutParams(dp(TIME_DP), dp(28)))
        pause = button(R.drawable.ic_pause, R.string.pause) {
            if (RecorderController.state == State.PAUSED) RecorderController.resume(context) else RecorderController.pause(context)
        }
        addView(pause)
        addView(button(R.drawable.ic_stop, R.string.stop) { RecorderController.stop(context) })
        delete = button(R.drawable.ic_delete, R.string.delete) { RecorderController.delete(context) }
        addView(delete)
    }

    private fun button(icon: Int, label: Int, tap: (() -> Unit)? = null) = ImageView(context).apply {
        setImageResource(icon)
        contentDescription = context.getString(label)
        scaleType = ImageView.ScaleType.CENTER
        layoutParams = LinearLayout.LayoutParams(dp(BUTTON_DP), dp(BUTTON_DP))
        if (tap != null) setOnClickListener { tap() }
    }

    private fun showState() {
        if (bar == null) return
        val state = RecorderController.state
        val paused = state == State.PAUSED
        time.base = SystemClock.elapsedRealtime() - RecorderController.elapsedMillis
        if (state == State.RECORDING) time.start() else time.stop()
        pause.setImageResource(if (paused) R.drawable.ic_record else R.drawable.ic_pause)
        pause.contentDescription = context.getString(if (paused) R.string.resume else R.string.pause)
        // A red background means: tap once more to really delete.
        if (RecorderController.deleteArmed) delete.setBackgroundResource(R.drawable.button_red) else delete.background = null
        delete.contentDescription = context.getString(if (RecorderController.deleteArmed) R.string.delete_again else R.string.delete)
        outline.colour(context.getColor(if (paused) R.color.white else R.color.accent))
    }

    /**
     * Dragging the arrows moves the recorded area. Recording pauses while the area is on the move, so the
     * outline and the bar never slide through the video.
     */
    @SuppressLint("ClickableViewAccessibility") // Dragging has no single tap equivalent.
    private fun makeMovable(handle: View) {
        var startX = 0f
        var startY = 0f
        var from = area
        var wasRecording = false
        handle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX
                    startY = event.rawY
                    from = area
                    wasRecording = RecorderController.state == State.RECORDING
                    if (wasRecording) RecorderController.pause(context)
                }
                MotionEvent.ACTION_MOVE -> {
                    area = from.moved((event.rawX - startX).toInt(), (event.rawY - startY).toInt(), screen.width, screen.height)
                    outline.invalidate()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    // Go back if the bar would not fit anywhere outside the new place.
                    if (findPlace(area) == null) area = from
                    outline.invalidate()
                    onMoved(area)
                    placeBar()
                    if (wasRecording) outline.postDelayed({ RecorderController.resume(context) }, SETTLE_MILLIS)
                }
            }
            true
        }
    }

    private fun dp(value: Int) = (value * density).toInt()

    @SuppressLint("ViewConstructor")
    private inner class Outline(context: Context) : View(context) {
        private val origin = IntArray(2)
        private val line = density * 2
        private val paint = Paint().apply {
            style = Paint.Style.STROKE
            strokeWidth = line
            color = context.getColor(R.color.accent)
        }

        fun colour(value: Int) {
            paint.color = value
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            getLocationOnScreen(origin)
            // Two spare pixels between the outline and the area, so smoothing never bleeds into the video.
            val out = line / 2 + 2
            canvas.translate(-origin[0].toFloat(), -origin[1].toFloat())
            canvas.drawRect(area.left - out, area.top - out, area.right + out, area.bottom + out, paint)
        }
    }

    companion object {
        private const val BUTTON_DP = 42
        private const val TIME_DP = 52
        private const val LENGTH_DP = 232
        private const val THICKNESS_DP = 52
        private const val GAP_DP = 10
        private const val SETTLE_MILLIS = 300L

        /** Where the bar goes for this area, or null if it does not fit outside it. */
        fun placeFor(area: Area, screen: Screen, density: Float) = BarPlace.find(
            area, screen.width, screen.height, screen.topBar, screen.bottomBar,
            (LENGTH_DP * density).toInt(), (THICKNESS_DP * density).toInt(), (GAP_DP * density).toInt(),
        )
    }
}
