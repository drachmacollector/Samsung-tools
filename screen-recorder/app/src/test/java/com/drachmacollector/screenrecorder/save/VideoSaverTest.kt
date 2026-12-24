package com.drachmacollector.screenrecorder.save

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class VideoSaverTest {
    @Test fun nameShowsDateAndTime() =
        assertEquals("Recording_2026-12-23_21-05-10.mp4", VideoSaver.fileName(LocalDateTime.of(2026, 12, 23, 21, 5, 10)))

    @Test fun editedVideosAreMarkedOnce() {
        assertEquals("Recording_1_edited.mp4", VideoSaver.editedName("Recording_1.mp4"))
        assertEquals("Recording_1_edited.mp4", VideoSaver.editedName("Recording_1_edited.mp4"))
    }
}
