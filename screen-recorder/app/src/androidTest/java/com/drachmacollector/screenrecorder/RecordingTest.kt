package com.drachmacollector.screenrecorder

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.drachmacollector.screenrecorder.record.RecorderController
import com.drachmacollector.screenrecorder.record.RecorderController.State
import com.drachmacollector.screenrecorder.ui.PanelActivity
import java.nio.ByteOrder
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Makes real recordings on an emulator and checks the saved videos. */
@RunWith(AndroidJUnit4::class)
class RecordingTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app: Context = instrumentation.targetContext

    @Before
    fun prepare() {
        shell("pm grant ${app.packageName} android.permission.RECORD_AUDIO")
        // Skips Android's permission box, which a test cannot rely on tapping.
        shell("appops set ${app.packageName} PROJECT_MEDIA allow")
        app.contentResolver.delete(VIDEOS, null, null)
    }

    @Test
    fun recordsPictureAndSound() {
        open(TestPictureActivity::class.java)
        Thread.sleep(1_500)
        val video = record(seconds = 6)

        val reader = MediaMetadataRetriever().apply { setDataSource(app, video) }
        val length = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
        assertTrue("Length was $length ms", length in 5_000..8_500)

        val picture = reader.getFrameAtTime(3_000_000, MediaMetadataRetriever.OPTION_CLOSEST)!!
        assertColour(picture, 0.25f, 0.25f, Color.RED)
        assertColour(picture, 0.75f, 0.25f, Color.GREEN)
        assertColour(picture, 0.25f, 0.75f, Color.BLUE)
        assertColour(picture, 0.75f, 0.75f, Color.WHITE)
        reader.release()

        val frames = times(video, "video/")
        val perSecond = (frames.size - 1) * 1_000_000.0 / (frames.last() - frames.first())
        println("RESULT size=${picture.width}x${picture.height} length=${length}ms fps=$perSecond frames=${frames.size}")
        assertTrue("Frames must move forwards", frames.zipWithNext().all { (a, b) -> b > a })
        assertTrue("Only $perSecond frames per second", perSecond > 10)

        val sound = times(video, "audio/")
        val difference = abs(sound.last() - frames.last()) / 1000
        println("RESULT sound and picture end $difference ms apart")
        assertTrue("Sound and picture end $difference ms apart", difference < 500)

        val loudness = loudest(video)
        println("RESULT loudest sound=$loudness")
        assertTrue("The video is silent", loudness > 1_000)
    }

    @Test
    fun canRecordTwiceInARow() {
        open(TestPictureActivity::class.java)
        repeat(2) { record(seconds = 2) }
        app.contentResolver.query(VIDEOS, null, null, null, null)!!.use { assertEquals(2, it.count) }
    }

    private fun record(seconds: Int): Uri {
        open(PanelActivity::class.java)
        waitFor(State.RECORDING)
        Thread.sleep(seconds * 1000L)
        instrumentation.runOnMainSync { RecorderController.stop(app) }
        waitFor(State.IDLE)
        val order = "${MediaStore.Video.Media._ID} DESC"
        return app.contentResolver.query(VIDEOS, arrayOf(MediaStore.Video.Media._ID), null, null, order)!!.use {
            assertTrue("No video was saved", it.moveToFirst())
            Uri.withAppendedPath(VIDEOS, it.getString(0))
        }
    }

    private fun waitFor(state: State) {
        val end = System.currentTimeMillis() + 30_000
        while (RecorderController.state != state) {
            assertTrue("Stuck in ${RecorderController.state}, wanted $state", System.currentTimeMillis() < end)
            Thread.sleep(50)
        }
    }

    private fun open(screen: Class<*>) = app.startActivity(Intent(app, screen).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    private fun shell(command: String) {
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes() }
    }

    private fun assertColour(picture: Bitmap, x: Float, y: Float, wanted: Int) {
        val seen = picture.getPixel((picture.width * x).toInt(), (picture.height * y).toInt())
        val close = abs(Color.red(seen) - Color.red(wanted)) < 60 &&
            abs(Color.green(seen) - Color.green(wanted)) < 60 && abs(Color.blue(seen) - Color.blue(wanted)) < 60
        assertTrue("At $x,$y: wanted ${Integer.toHexString(wanted)}, saw ${Integer.toHexString(seen)}", close)
    }

    private fun select(video: Uri, type: String) = MediaExtractor().apply {
        setDataSource(app, video, null)
        val track = (0 until trackCount).first { getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith(type) }
        selectTrack(track)
    }

    private fun times(video: Uri, type: String): List<Long> {
        val source = select(video, type)
        val times = generateSequence { source.sampleTime.takeIf { it >= 0 }?.also { source.advance() } }.toList()
        source.release()
        return times.sorted()
    }

    private fun loudest(video: Uri): Int {
        val source = select(video, "audio/")
        val format = source.getTrackFormat(source.sampleTrackIndex)
        val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        decoder.configure(format, null, null, 0)
        decoder.start()
        val info = MediaCodec.BufferInfo()
        var loudest = 0
        var sent = false
        while (true) {
            val input = if (sent) -1 else decoder.dequeueInputBuffer(10_000)
            if (input >= 0) {
                val size = source.readSampleData(decoder.getInputBuffer(input)!!, 0)
                sent = size < 0
                val flags = if (sent) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0
                decoder.queueInputBuffer(input, 0, maxOf(size, 0), maxOf(source.sampleTime, 0), flags)
                source.advance()
            }
            val output = decoder.dequeueOutputBuffer(info, 10_000)
            if (output >= 0) {
                val samples = decoder.getOutputBuffer(output)!!.order(ByteOrder.nativeOrder()).asShortBuffer()
                while (samples.hasRemaining()) loudest = maxOf(loudest, abs(samples.get().toInt()))
                decoder.releaseOutputBuffer(output, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        }
        decoder.release()
        source.release()
        return loudest
    }

    private companion object {
        val VIDEOS: Uri = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    }
}
