package com.drachmacollector.screenrecorder.record

/**
 * Keeps sound in step with the picture. For each piece of sound it says how much to skip, or how much
 * silence to add first, so that the sound written so far always matches the time that has passed.
 */
class SoundTimeline(private val sampleRate: Int) {
    /** Moments of sound written so far, where one second is [sampleRate] of them. */
    var written = 0L
        private set

    data class Step(val silence: Int, val skip: Int, val keep: Int)

    /** [startNanos] is when this piece of sound began, counted from the start of the video. */
    fun place(startNanos: Long, frames: Int): Step {
        val offset = framesAt(startNanos) - written
        val allowed = if (written == 0L) 0 else framesAt(TOLERANCE_NANOS)
        val silence = if (offset > allowed) offset.toInt() else 0
        val skip = if (offset < -allowed) minOf(-offset, frames.toLong()).toInt() else 0
        written += silence + frames - skip
        return Step(silence, skip, frames - skip)
    }

    /** How much silence to add when no sound has arrived for a while. */
    fun fillTo(nanos: Long): Int {
        val missing = (framesAt(nanos) - written).coerceIn(0, sampleRate.toLong()).toInt()
        written += missing
        return missing
    }

    private fun framesAt(nanos: Long) = nanos / 1000 * sampleRate / 1_000_000

    private companion object {
        /** Small timing wobbles are normal. Correcting them would cause clicks. */
        const val TOLERANCE_NANOS = 60_000_000L
    }
}
