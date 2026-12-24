package com.drachmacollector.screenrecorder.area

import android.view.WindowInsets
import android.view.WindowManager

/** The whole screen in real pixels, and how much of it the bars at the top and bottom take up. */
data class Screen(val width: Int, val height: Int, val topBar: Int, val bottomBar: Int) {
    companion object {
        fun of(windows: WindowManager): Screen {
            val metrics = windows.maximumWindowMetrics
            val bars = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
            )
            return Screen(metrics.bounds.width(), metrics.bounds.height(), bars.top, bars.bottom)
        }
    }
}
