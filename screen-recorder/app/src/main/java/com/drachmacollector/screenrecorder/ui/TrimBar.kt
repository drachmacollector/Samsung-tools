package com.drachmacollector.screenrecorder.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.drachmacollector.screenrecorder.R
import com.drachmacollector.screenrecorder.edit.EditMode
import kotlin.math.abs

/** A strip of small pictures from the video, with two handles to choose a part and a line for the current moment. */
class TrimBar @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    enum class Drag { NONE, START, END, POSITION }

    private val density = resources.displayMetrics.density
    private val side = 16 * density
    private val shade = Paint().apply { color = 0xB3000000.toInt() }
    private val accent = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.accent) }
    private val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.white) }
    private val empty = Paint().apply { color = 0xFF3A3D42.toInt() }
    private val box = RectF()

    var length = 0L
        set(value) {
            field = value
            start = 0
            end = value
            invalidate()
        }
    var start = 0L
        set(value) { field = value.coerceIn(0, maxOf(0, end - SHORTEST)); invalidate() }
    var end = 0L
        set(value) { field = value.coerceIn(minOf(length, start + SHORTEST), length); invalidate() }
    var position = 0L
        set(value) { field = value.coerceIn(0, length); invalidate() }
    var mode = EditMode.KEEP
        set(value) { field = value; invalidate() }
    var pictures = arrayOfNulls<Bitmap>(PICTURES)

    val isDragging get() = drag != Drag.NONE

    /** Called while dragging, with the moment under the finger. The flag is true once the finger lifts. */
    var onDrag: (what: Drag, moment: Long, done: Boolean) -> Unit = { _, _, _ -> }
    private var drag = Drag.NONE

    private fun x(moment: Long) = side + (width - 2 * side) * (if (length == 0L) 0f else moment.toFloat() / length)
    private fun moment(x: Float) = ((x - side) / (width - 2 * side) * length).toLong().coerceIn(0, length)

    override fun onDraw(canvas: Canvas) {
        val top = 4 * density
        val bottom = height - 4 * density
        val step = (width - 2 * side) / PICTURES
        for (i in 0 until PICTURES) {
            box.set(side + i * step, top, side + (i + 1) * step, bottom)
            val picture = pictures[i]
            if (picture == null) {
                canvas.drawRect(box, empty)
            } else {
                canvas.save()
                canvas.clipRect(box)
                val scale = maxOf(box.width() / picture.width, box.height() / picture.height)
                val w = picture.width * scale
                val h = picture.height * scale
                box.set(box.centerX() - w / 2, box.centerY() - h / 2, box.centerX() + w / 2, box.centerY() + h / 2)
                canvas.drawBitmap(picture, null, box, null)
                canvas.restore()
            }
        }
        val a = x(start)
        val b = x(end)
        // Whatever is dark will not be in the new video.
        if (mode == EditMode.KEEP) {
            canvas.drawRect(side, top, a, bottom, shade)
            canvas.drawRect(b, top, width - side, bottom, shade)
        } else {
            canvas.drawRect(a, top, b, bottom, shade)
        }
        val edge = 3 * density
        canvas.drawRect(a, top, b, top + edge, accent)
        canvas.drawRect(a, bottom - edge, b, bottom, accent)
        handle(canvas, a - HANDLE_DP * density, a, top, bottom)
        handle(canvas, b, b + HANDLE_DP * density, top, bottom)
        val now = x(position)
        canvas.drawRect(now - density, 0f, now + density, height.toFloat(), white)
    }

    private fun handle(canvas: Canvas, left: Float, right: Float, top: Float, bottom: Float) {
        box.set(left, top, right, bottom)
        canvas.drawRoundRect(box, 4 * density, 4 * density, accent)
        val middle = (left + right) / 2
        canvas.drawRect(middle - density, height / 2 - 8 * density, middle + density, height / 2 + 8 * density, white)
    }

    @SuppressLint("ClickableViewAccessibility") // Dragging has no single tap equivalent.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (length == 0L) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                val toStart = abs(event.x - (x(start) - HANDLE_DP * density / 2))
                val toEnd = abs(event.x - (x(end) + HANDLE_DP * density / 2))
                val reach = 26 * density
                drag = when {
                    toStart <= reach && toStart <= toEnd -> Drag.START
                    toEnd <= reach -> Drag.END
                    else -> Drag.POSITION
                }
                if (drag == Drag.POSITION) follow(event.x, false)
            }
            MotionEvent.ACTION_MOVE -> follow(event.x, false)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                follow(event.x, true)
                drag = Drag.NONE
            }
        }
        return true
    }

    private fun follow(x: Float, done: Boolean) {
        val moment = moment(x)
        val shown = when (drag) {
            Drag.NONE -> return
            Drag.START -> { start = moment; start }
            Drag.END -> { end = moment; end }
            Drag.POSITION -> moment
        }
        position = shown
        onDrag(drag, shown, done)
    }

    companion object {
        const val PICTURES = 8
        const val SHORTEST = 500L
        private const val HANDLE_DP = 12
    }
}
