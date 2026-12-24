package com.drachmacollector.screenrecorder.area

/** Where the small control bar goes. It must stay outside the recorded area, or it would be in the video. */
data class BarPlace(val left: Int, val top: Int, val upright: Boolean) {
    companion object {
        /**
         * [length] and [thickness] are the size of the bar. Looks below the area first, then above it, then
         * beside it. Returns null if there is no room anywhere.
         */
        fun find(
            area: Area, screenWidth: Int, screenHeight: Int, topBar: Int, bottomBar: Int, length: Int, thickness: Int, gap: Int,
        ): BarPlace? {
            val lowest = screenHeight - bottomBar
            val x = (area.left + area.width / 2 - length / 2).coerceIn(0, maxOf(0, screenWidth - length))
            val y = (area.top + area.height / 2 - length / 2).coerceIn(topBar, maxOf(topBar, lowest - length))
            return when {
                area.bottom + gap + thickness <= lowest -> BarPlace(x, area.bottom + gap, false)
                area.top - gap - thickness >= topBar -> BarPlace(x, area.top - gap - thickness, false)
                area.right + gap + thickness <= screenWidth -> BarPlace(area.right + gap, y, true)
                area.left - gap - thickness >= 0 -> BarPlace(area.left - gap - thickness, y, true)
                else -> null
            }
        }
    }
}
