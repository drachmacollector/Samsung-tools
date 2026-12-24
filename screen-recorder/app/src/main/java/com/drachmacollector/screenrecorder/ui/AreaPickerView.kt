package com.drachmacollector.screenrecorder.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.drachmacollector.screenrecorder.R
import com.drachmacollector.screenrecorder.area.Area
import com.drachmacollector.screenrecorder.area.Area.Edges
import com.drachmacollector.screenrecorder.area.Screen

/** Darkens the screen except for a box. Drag its sides or corners to resize it, or the inside to move it. */
class AreaPickerView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val density = resources.displayMetrics.density
    private val reach = 28 * density
    private val origin = IntArray(2)
    private val shade = Paint().apply { color = 0xA6000000.toInt() }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2 * density
        color = context.getColor(R.color.white)
    }
    private val grip = Paint(line).apply {
        strokeWidth = 5 * density
        strokeCap = Paint.Cap.ROUND
    }

    private lateinit var screen: Screen
    lateinit var area: Area
        private set

    /** Called whenever the box changes. The flag is true while a finger is still dragging. */
    var onChanged: (dragging: Boolean) -> Unit = {}

    private var edges = Edges()
    private var dragging = false
    private var startX = 0f
    private var startY = 0f
    private var from: Area? = null

    fun set(screen: Screen, area: Area) {
        this.screen = screen
        this.area = area.fitted(screen.width, screen.height, Area.SMALLEST)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (!::area.isInitialized) return
        getLocationOnScreen(origin)
        val l = (area.left - origin[0]).toFloat()
        val t = (area.top - origin[1]).toFloat()
        val r = l + area.width
        val b = t + area.height
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawRect(0f, 0f, w, t, shade)
        canvas.drawRect(0f, b, w, h, shade)
        canvas.drawRect(0f, t, l, b, shade)
        canvas.drawRect(r, t, w, b, shade)
        canvas.drawRect(l, t, r, b, line)

        val arm = 22 * density
        val inset = 2.5f * density // Keeps the grips visible when the box touches the edge of the screen.
        val x1 = l + inset
        val y1 = t + inset
        val x2 = r - inset
        val y2 = b - inset
        for ((x, sx) in listOf(x1 to 1, x2 to -1)) for ((y, sy) in listOf(y1 to 1, y2 to -1)) {
            canvas.drawLine(x, y, x + sx * arm, y, grip)
            canvas.drawLine(x, y, x, y + sy * arm, grip)
        }
        val cx = (l + r) / 2
        val cy = (t + b) / 2
        for (y in listOf(y1, y2)) canvas.drawLine(cx - arm / 2, y, cx + arm / 2, y, grip)
        for (x in listOf(x1, x2)) canvas.drawLine(x, cy - arm / 2, x, cy + arm / 2, grip)
    }

    @SuppressLint("ClickableViewAccessibility") // Dragging has no single tap equivalent.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.rawX
        val y = event.rawY
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (x < area.left - reach || x > area.right + reach || y < area.top - reach || y > area.bottom + reach) return true
                // On a small box the nearest side wins, so both sides can still be reached.
                val nearLeft = x - area.left < area.right - x
                val nearTop = y - area.top < area.bottom - y
                val sideways = minOf(reach, area.width / 4f)
                val upwards = minOf(reach, area.height / 4f)
                edges = Edges(
                    left = nearLeft && x < area.left + sideways,
                    top = nearTop && y < area.top + upwards,
                    right = !nearLeft && x > area.right - sideways,
                    bottom = !nearTop && y > area.bottom - upwards,
                )
                dragging = true
                startX = x
                startY = y
                from = area
            }
            MotionEvent.ACTION_MOVE -> if (dragging) {
                val start = from ?: return true
                val dx = (x - startX).toInt()
                val dy = (y - startY).toInt()
                area = if (edges.any) {
                    start.resized(edges, dx, dy, screen.width, screen.height, Area.SMALLEST)
                } else {
                    start.moved(dx, dy, screen.width, screen.height)
                }
                invalidate()
                onChanged(true)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                dragging = false
                area = area.fitted(screen.width, screen.height, Area.SMALLEST)
                invalidate()
                onChanged(false)
            }
        }
        return true
    }
}
