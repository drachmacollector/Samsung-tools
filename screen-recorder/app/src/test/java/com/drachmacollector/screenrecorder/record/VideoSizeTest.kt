package com.drachmacollector.screenrecorder.record

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VideoSizeTest {
    @Test fun keepsFullPhoneScreen() =
        assertEquals(VideoSize(1080, 2340), VideoSize.choose(1080, 2340, 1080) { _, _ -> true })

    @Test fun phoneScreenUsesEightMegabits() = assertEquals(8_000_000, VideoSize(1080, 2340).bitrate)

    @Test fun tinyVideoKeepsMinimumBitrate() = assertEquals(2_000_000, VideoSize(160, 160).bitrate)

    @Test fun stepsDownWhenTooBig() =
        assertEquals(VideoSize(720, 1560), VideoSize.choose(1080, 2340, 1080) { w, _ -> w <= 720 })

    @Test fun neverMakesPictureBigger() =
        assertEquals(VideoSize(320, 640), VideoSize.choose(320, 640, 1080) { _, _ -> true })

    @Test fun oddSizesBecomeEven() {
        val size = VideoSize.choose(301, 555, 1080) { _, _ -> true }
        assertEquals(0, size.width % 2 + size.height % 2)
    }

    @Test fun followsEncoderAlignment() {
        val size = VideoSize.choose(1080, 2340, 1080, 16, 16) { _, _ -> true }
        assertEquals(0, size.width % 16 + size.height % 16)
    }

    @Test fun failsWhenNothingWorks() {
        assertThrows(IllegalStateException::class.java) { VideoSize.choose(1080, 2340, 1080) { _, _ -> false } }
    }
}
