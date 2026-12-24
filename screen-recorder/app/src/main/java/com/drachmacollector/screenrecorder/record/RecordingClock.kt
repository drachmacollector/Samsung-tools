package com.drachmacollector.screenrecorder.record

/**
 * Shared time for picture and sound. It starts at zero when the first frame is drawn, and time spent
 * paused is left out, so the video carries on exactly where it stopped.
 */
class RecordingClock(private val now: () -> Long = System::nanoTime) {
    private class Pause(val from: Long, val to: Long)

    private val pauses = ArrayList<Pause>()
    private var start: Long? = null
    private var pausedAt: Long? = null

    /** Time for the next frame, or null while paused. Starts the clock on the first call. Only for the renderer. */
    @Synchronized
    fun nextFrame(): Long? {
        if (pausedAt != null) return null
        val time = now()
        if (start == null) start = time
        return videoTime(time)
    }

    @Synchronized
    fun pause() {
        if (pausedAt == null) pausedAt = now()
    }

    @Synchronized
    fun resume() {
        val from = pausedAt ?: return
        pausedAt = null
        if (start != null) pauses += Pause(from, now())
    }

    /**
     * Turns a moment in real time into a moment in the video. Null if the video has not started or was
     * paused then. Below zero means just before the first frame.
     */
    @Synchronized
    fun videoTime(moment: Long): Long? {
        val begin = start ?: return null
        var skipped = 0L
        for (pause in pauses) {
            if (moment >= pause.to) skipped += pause.to - pause.from else if (moment >= pause.from) return null
        }
        val stopped = pausedAt
        if (stopped != null && moment >= stopped) return null
        return moment - begin - skipped
    }

    /** Length of the video so far. */
    @Synchronized
    fun elapsedMillis(): Long {
        val begin = start ?: return 0
        return ((pausedAt ?: now()) - begin - pauses.sumOf { it.to - it.from }).coerceAtLeast(0) / 1_000_000
    }
}
