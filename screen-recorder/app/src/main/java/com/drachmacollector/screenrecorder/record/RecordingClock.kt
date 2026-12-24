package com.drachmacollector.screenrecorder.record

/** Shared time for picture and sound. It starts at zero when the first frame is drawn. */
class RecordingClock(private val now: () -> Long = System::nanoTime) {
    @Volatile
    private var start = NOT_STARTED

    /** When the first frame was drawn, or null if that has not happened yet. */
    val startNanos: Long? get() = start.takeIf { it != NOT_STARTED }

    /** Starts the clock on the first call. Only the renderer may call this. */
    fun startOrElapsedNanos(): Long {
        val time = now()
        if (start == NOT_STARTED) start = time
        return time - start
    }

    private companion object {
        const val NOT_STARTED = Long.MIN_VALUE
    }
}
