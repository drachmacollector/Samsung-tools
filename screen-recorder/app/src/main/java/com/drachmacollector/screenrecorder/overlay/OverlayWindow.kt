package com.drachmacollector.screenrecorder.overlay

import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowManager
import android.view.WindowManager.LayoutParams

/** Settings for a window that floats above other apps, placed in real screen pixels. */
object OverlayWindow {
    /**
     * Android 12 blocks taps that pass through a window more than 80 percent solid. Staying below that
     * is what keeps the app underneath usable.
     */
    private const val SEE_THROUGH = 0.75f

    fun params(width: Int, height: Int, x: Int, y: Int, touchable: Boolean) = LayoutParams(
        width, height, LayoutParams.TYPE_APPLICATION_OVERLAY,
        LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            (if (touchable) LayoutParams.FLAG_NOT_TOUCH_MODAL else LayoutParams.FLAG_NOT_TOUCHABLE),
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        this.x = x
        this.y = y
        layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        fitInsetsTypes = 0
        windowAnimations = 0
        if (!touchable) alpha = SEE_THROUGH
    }

    fun WindowManager.removeSafely(view: android.view.View?) {
        if (view?.isAttachedToWindow == true) removeViewImmediate(view)
    }
}
