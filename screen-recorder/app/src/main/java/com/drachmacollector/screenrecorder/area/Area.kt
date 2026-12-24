package com.drachmacollector.screenrecorder.area

import kotlin.math.roundToInt

/** Part of the screen, in real screen pixels counted from the top left corner. */
data class Area(val left: Int, val top: Int, val width: Int, val height: Int) {
    val right get() = left + width
    val bottom get() = top + height

    /** Moves the area without letting it leave the screen. */
    fun moved(dx: Int, dy: Int, screenWidth: Int, screenHeight: Int) = copy(
        left = (left + dx).coerceIn(0, maxOf(0, screenWidth - width)),
        top = (top + dy).coerceIn(0, maxOf(0, screenHeight - height)),
    )

    /** Drags one side or corner. The opposite side stays where it is. */
    fun resized(edges: Edges, dx: Int, dy: Int, screenWidth: Int, screenHeight: Int, smallest: Int): Area {
        var l = left
        var t = top
        var r = right
        var b = bottom
        if (edges.left) l = (l + dx).coerceIn(0, r - smallest)
        if (edges.right) r = (r + dx).coerceIn(l + smallest, screenWidth)
        if (edges.top) t = (t + dy).coerceIn(0, b - smallest)
        if (edges.bottom) b = (b + dy).coerceIn(t + smallest, screenHeight)
        return Area(l, t, r - l, b - t)
    }

    /** Makes sure the area fits the screen and has even sides, which video needs. */
    fun fitted(screenWidth: Int, screenHeight: Int, smallest: Int): Area {
        val w = width.coerceIn(minOf(smallest, screenWidth), screenWidth) / 2 * 2
        val h = height.coerceIn(minOf(smallest, screenHeight), screenHeight) / 2 * 2
        return Area(left.coerceIn(0, screenWidth - w), top.coerceIn(0, screenHeight - h), w, h)
    }

    /**
     * Where this area sits in the captured picture, as the four corners OpenGL expects: bottom left,
     * bottom right, top left, top right. OpenGL counts height from the bottom.
     */
    fun textureCorners(screenWidth: Int, screenHeight: Int): FloatArray {
        val l = left.toFloat() / screenWidth
        val r = right.toFloat() / screenWidth
        val b = 1f - bottom.toFloat() / screenHeight
        val t = 1f - top.toFloat() / screenHeight
        return floatArrayOf(l, b, r, b, l, t, r, t)
    }

    fun toArray() = intArrayOf(left, top, width, height)

    data class Edges(val left: Boolean = false, val top: Boolean = false, val right: Boolean = false, val bottom: Boolean = false) {
        val any get() = left || top || right || bottom
    }

    companion object {
        const val SMALLEST = 240

        fun fromArray(values: IntArray) = Area(values[0], values[1], values[2], values[3])

        /** A sensible first box: most of the width, in the middle of the screen. */
        fun suggested(screenWidth: Int, screenHeight: Int): Area {
            val w = (screenWidth * 0.85).roundToInt()
            val h = (screenHeight * 0.5).roundToInt()
            return Area((screenWidth - w) / 2, (screenHeight - h) * 2 / 5, w, h).fitted(screenWidth, screenHeight, SMALLEST)
        }
    }
}
