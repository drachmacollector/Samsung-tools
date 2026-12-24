package com.drachmacollector.screenrecorder.record

import kotlin.math.min
import kotlin.math.roundToInt

data class VideoSize(val width: Int, val height: Int) {

    /** Bits per second. About 8 Mbps for a full 1080 x 2340 screen, and never below 2 Mbps. */
    val bitrate: Int
        get() = (width.toLong() * height * 8_000_000L / (1080L * 2340L)).toInt().coerceIn(2_000_000, 12_000_000)

    companion object {
        /**
         * Picks the largest size the phone's video encoder accepts, trying [shortSide] first and then
         * smaller ones. The shape of the picture is kept and it is never made bigger than the source.
         */
        fun choose(
            sourceWidth: Int,
            sourceHeight: Int,
            shortSide: Int,
            alignX: Int = 2,
            alignY: Int = 2,
            isSupported: (Int, Int) -> Boolean,
        ): VideoSize {
            val sourceShort = min(sourceWidth, sourceHeight)
            val candidates = (listOf(shortSide) + listOf(1080, 720, 540, 360).filter { it < shortSide })
                .map { min(it, sourceShort) }.distinct()
            for (short in candidates) {
                val scale = short.toDouble() / sourceShort
                val width = align(sourceWidth * scale, alignX)
                val height = align(sourceHeight * scale, alignY)
                if (isSupported(width, height)) return VideoSize(width, height)
            }
            throw IllegalStateException("No video size works for ${sourceWidth}x$sourceHeight")
        }

        private fun align(value: Double, step: Int): Int {
            val even = maxOf(step, 2)
            return maxOf(even, (value / even).roundToInt() * even)
        }
    }
}
