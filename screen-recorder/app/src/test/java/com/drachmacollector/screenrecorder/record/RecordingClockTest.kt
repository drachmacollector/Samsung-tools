package com.drachmacollector.screenrecorder.record

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecordingClockTest {
    private var time = 1_000L
    private val clock = RecordingClock { time }

    @Test fun startsAtZeroOnFirstFrame() {
        assertNull(clock.videoTime(900))
        assertEquals(0L, clock.nextFrame())
        time = 1_500
        assertEquals(500L, clock.nextFrame())
        assertEquals(-100L, clock.videoTime(900))
    }

    @Test fun pausedTimeIsLeftOut() {
        clock.nextFrame()
        time = 2_000; clock.pause()
        time = 5_000
        assertNull(clock.nextFrame())
        assertNull(clock.videoTime(3_000))
        assertEquals(900L, clock.videoTime(1_900))
        clock.resume()
        assertEquals(1_000L, clock.nextFrame())
        assertNull(clock.videoTime(3_000))
        time = 5_250
        assertEquals(1_250L, clock.nextFrame())
    }

    @Test fun severalPausesAddUp() {
        clock.nextFrame()
        repeat(3) {
            time += 100; clock.pause()
            time += 700; clock.resume()
        }
        assertEquals(300L, clock.nextFrame())
    }

    @Test fun pausingTwiceIsHarmless() {
        clock.nextFrame()
        time = 1_100; clock.pause()
        time = 1_200; clock.pause()
        time = 1_300; clock.resume(); clock.resume()
        assertEquals(100L, clock.nextFrame())
    }

    @Test fun lengthStopsGrowingWhilePaused() {
        clock.nextFrame()
        time += 5_000_000; clock.pause()
        time += 9_000_000
        assertEquals(5L, clock.elapsedMillis())
    }
}
