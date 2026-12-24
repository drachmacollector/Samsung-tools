package com.drachmacollector.screenrecorder.edit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EditsTest {
    @Test fun keepsTheChosenPart() =
        assertEquals(listOf(Part(2_000, 5_000)), Edits.parts(EditMode.KEEP, 2_000, 5_000, 9_000))

    @Test fun removingTheMiddleLeavesBothEnds() =
        assertEquals(listOf(Part(0, 2_000), Part(5_000, 9_000)), Edits.parts(EditMode.REMOVE, 2_000, 5_000, 9_000))

    @Test fun removingFromTheStartLeavesOnePart() =
        assertEquals(listOf(Part(5_000, 9_000)), Edits.parts(EditMode.REMOVE, 0, 5_000, 9_000))

    @Test fun removingEverythingLeavesNothing() =
        assertEquals(emptyList<Part>(), Edits.parts(EditMode.REMOVE, 0, 9_000, 9_000))

    @Test fun endsJustBeforeThePanelOpened() = assertEquals(7_700L, Edits.tidyEnd(10_000, 8_000))

    @Test fun guessesWhenThePanelWasNotSeen() {
        assertEquals(8_500L, Edits.tidyEnd(10_000, null))
        assertEquals(58_500L, Edits.tidyEnd(60_000, 8_000))
    }

    @Test fun veryShortVideosAreLeftAlone() = assertNull(Edits.tidyEnd(2_000, 1_000))
}
