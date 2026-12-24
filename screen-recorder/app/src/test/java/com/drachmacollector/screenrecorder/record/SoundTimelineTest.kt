package com.drachmacollector.screenrecorder.record

import com.drachmacollector.screenrecorder.record.SoundTimeline.Step
import org.junit.Assert.assertEquals
import org.junit.Test

class SoundTimelineTest {
    private val ms = 1_000_000L
    private val timeline = SoundTimeline(48_000)

    @Test fun steadySoundIsUntouched() {
        repeat(100) { assertEquals(Step(0, 0, 480), timeline.place(it * 10 * ms, 480)) }
        assertEquals(48_000, timeline.written)
    }

    @Test fun soundFromBeforeTheVideoIsSkipped() {
        assertEquals(Step(0, 480, 0), timeline.place(-50 * ms, 480))
        assertEquals(Step(0, 240, 240), timeline.place(-5 * ms, 480))
        assertEquals(Step(0, 0, 480), timeline.place(5 * ms, 480))
    }

    @Test fun lateFirstSoundGetsSilenceBeforeIt() =
        assertEquals(Step(960, 0, 480), timeline.place(20 * ms, 480))

    @Test fun smallWobblesAreIgnored() {
        timeline.place(0, 480)
        assertEquals(Step(0, 0, 480), timeline.place(40 * ms, 480))
        assertEquals(Step(0, 0, 480), timeline.place(1 * ms, 480))
    }

    @Test fun bigGapsAreFilled() {
        timeline.place(0, 480)
        assertEquals(Step(9_120, 0, 480), timeline.place(200 * ms, 480))
    }

    @Test fun silenceIsAddedWhenNothingArrives() {
        assertEquals(4_800, timeline.fillTo(100 * ms))
        assertEquals(0, timeline.fillTo(100 * ms))
    }

    @Test fun oldSoundIsSkippedAfterFilling() {
        timeline.fillTo(500 * ms)
        assertEquals(Step(0, 480, 0), timeline.place(100 * ms, 480))
    }
}
