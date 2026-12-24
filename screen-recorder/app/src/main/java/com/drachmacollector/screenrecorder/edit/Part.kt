package com.drachmacollector.screenrecorder.edit

/** A piece of a video that is kept. */
data class Part(val startMillis: Long, val endMillis: Long)

enum class EditMode { KEEP, REMOVE }

object Edits {
    /** Which pieces are left after keeping or removing the chosen stretch of the video. */
    fun parts(mode: EditMode, start: Long, end: Long, length: Long): List<Part> = when (mode) {
        EditMode.KEEP -> listOf(Part(start, end))
        EditMode.REMOVE -> listOf(Part(0, start), Part(end, length))
    }.filter { it.endMillis > it.startMillis }

    /**
     * Where to end a recording that was stopped from the notification panel, so the panel is not in it.
     * [panelOpened] is when the panel was opened, if known. Null means leave the video as it is.
     */
    fun tidyEnd(stopped: Long, panelOpened: Long?): Long? {
        val opened = panelOpened?.takeIf { it in (stopped - RECENT)..stopped } ?: (stopped - USUAL_STOP_TIME)
        return (opened - MARGIN).takeIf { it >= SHORTEST }
    }

    private const val RECENT = 15_000L
    private const val USUAL_STOP_TIME = 1_200L
    private const val MARGIN = 300L
    private const val SHORTEST = 1_000L
}
