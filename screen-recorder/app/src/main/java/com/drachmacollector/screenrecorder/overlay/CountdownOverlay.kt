package com.drachmacollector.screenrecorder.overlay

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import com.drachmacollector.screenrecorder.R
import com.drachmacollector.screenrecorder.area.Area
import com.drachmacollector.screenrecorder.overlay.OverlayWindow.removeSafely

/** Counts down in the middle of the recorded area. Taps go straight through it. */
class CountdownOverlay(private val context: Context, private val windows: WindowManager) {
    private val main = Handler(Looper.getMainLooper())
    private var number: TextView? = null

    fun show(seconds: Int, area: Area, done: () -> Unit) {
        val size = (SIZE_DP * context.resources.displayMetrics.density).toInt()
        val view = TextView(context).apply {
            gravity = Gravity.CENTER
            textSize = 56f
            setTextColor(context.getColor(R.color.white))
            setBackgroundResource(R.drawable.countdown)
        }
        number = view
        val x = area.left + (area.width - size) / 2
        val y = area.top + (area.height - size) / 2
        windows.addView(view, OverlayWindow.params(size, size, x, y, touchable = false))
        count(seconds, done)
    }

    private fun count(left: Int, done: () -> Unit) {
        val view = number ?: return
        if (left == 0) {
            hide()
            done()
            return
        }
        view.text = left.toString()
        main.postDelayed({ count(left - 1, done) }, 1_000)
    }

    fun hide() {
        main.removeCallbacksAndMessages(null)
        windows.removeSafely(number)
        number = null
    }

    private companion object {
        const val SIZE_DP = 112
    }
}
