package com.drachmacollector.screenrecorder

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.hardware.display.DisplayManager
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Base64
import android.util.Log
import android.view.Display
import android.view.View
import android.view.WindowManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.drachmacollector.screenrecorder.area.Area
import com.drachmacollector.screenrecorder.area.Screen
import com.drachmacollector.screenrecorder.edit.EditMode
import com.drachmacollector.screenrecorder.edit.Edits
import com.drachmacollector.screenrecorder.record.RecorderController
import com.drachmacollector.screenrecorder.record.RecorderController.State
import com.drachmacollector.screenrecorder.save.SavedVideos
import com.drachmacollector.screenrecorder.save.VideoSaver
import com.drachmacollector.screenrecorder.settings.RecorderSettings
import com.drachmacollector.screenrecorder.ui.EditorActivity
import com.drachmacollector.screenrecorder.ui.HomeActivity
import com.drachmacollector.screenrecorder.ui.PanelActivity
import com.drachmacollector.screenrecorder.ui.TrimBar
import java.io.ByteArrayOutputStream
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
    private val settings = RecorderSettings(app)
    private val display = app.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)

    @Before
    fun prepare() {
        shell("pm grant ${app.packageName} android.permission.RECORD_AUDIO")
        // Skips Android's permission box, which a test cannot rely on tapping.
        shell("appops set ${app.packageName} PROJECT_MEDIA allow")
        shell("appops set ${app.packageName} SYSTEM_ALERT_WINDOW allow")
        shell("settings put secure immersive_mode_confirmations confirmed")
        app.contentResolver.delete(VIDEOS, null, null)
        settings.askedForFloating = true
        settings.countdownSeconds = 0
        settings.useArea = false
        TestPictureActivity.taps = 0
        open(TestPictureActivity::class.java)
        Thread.sleep(1_500)
    }

    @Test
    fun recordsPictureAndSound() {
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
        repeat(2) { record(seconds = 2) }
        assertEquals(2, SavedVideos(app).newestFirst().size)
    }

    @Test
    fun recordsOnlyTheChosenArea() {
        val screen = Screen.of(app.createDisplayContext(display).createWindowContext(OVERLAY, null).getSystemService(WindowManager::class.java))
        // A quarter of the box is left of the middle of the screen, and a third is above it.
        val area = Area(screen.width / 2 - 200, screen.height / 2 - 200, 800.coerceAtMost(screen.width / 2 + 200), 600)
        settings.useArea = true
        settings.area = area
        val video = record(seconds = 4) {
            Thread.sleep(1_000)
            shot("recording-area")
            shell("input tap ${area.left + 60} ${area.top + 60}")
            Thread.sleep(300)
            assertEquals("Taps must reach the app underneath", 1, TestPictureActivity.taps)
        }
        val reader = MediaMetadataRetriever().apply { setDataSource(app, video) }
        val picture = reader.getFrameAtTime(1_500_000, MediaMetadataRetriever.OPTION_CLOSEST)!!
        reader.release()
        println("RESULT screen=$screen area=$area video=${picture.width}x${picture.height}")
        assertEquals(area.width.toFloat() / area.height, picture.width.toFloat() / picture.height, 0.02f)

        val scale = picture.width.toFloat() / area.width
        val across = (0 until picture.width).first { Color.green(picture.getPixel(it, 10)) > 128 } / scale
        val down = (0 until picture.height).first { Color.blue(picture.getPixel(10, it)) > 128 } / scale
        println("RESULT colours change at $across,$down and should at 200,200")
        assertEquals(200f, across, 3f)
        assertEquals(200f, down, 3f)
        // The outline must not show at the edges.
        val right = picture.width - 1
        val bottom = picture.height - 1
        assertColour(picture.getPixel(right, 5), Color.GREEN, "right edge")
        assertColour(picture.getPixel(right - 5, 0), Color.GREEN, "top edge")
        assertColour(picture.getPixel(5, bottom), Color.BLUE, "bottom edge")
        assertColour(picture.getPixel(0, bottom - 5), Color.BLUE, "left edge")
    }

    @Test
    fun pausedTimeIsNotInTheVideo() {
        val video = record(seconds = 2) {
            Thread.sleep(2_000)
            onMain { RecorderController.pause(app) }
            waitFor(State.PAUSED)
            Thread.sleep(4_000)
            onMain { RecorderController.resume(app) }
            waitFor(State.RECORDING)
        }
        val frames = times(video, "video/")
        val sound = times(video, "audio/")
        println("RESULT paused video: picture=${frames.last() / 1000}ms sound=${sound.last() / 1000}ms")
        assertTrue("Picture was ${frames.last()}", frames.last() in 3_500_000..5_500_000)
        assertTrue("Sound was ${sound.last()}", abs(sound.last() - frames.last()) < 500_000)
    }

    @Test
    fun deletingNeedsTwoTapsAndSavesNothing() {
        startRecording()
        onMain { RecorderController.delete(app) }
        Thread.sleep(500)
        assertEquals(State.RECORDING, RecorderController.state)
        onMain { RecorderController.delete(app) }
        waitFor(State.IDLE)
        assertEquals(0, SavedVideos(app).newestFirst().size)
    }

    @Test
    fun cutsOutTheMiddle() {
        val video = record(seconds = 7)
        val before = times(video, "video/").last() / 1000
        val edited = VideoSaver(app).saveParts(video, "test_edited.mp4", Edits.parts(EditMode.REMOVE, 2_000, 5_000, before))
        val frames = times(edited, "video/")
        val sound = times(edited, "audio/")
        println("RESULT cut: before=${before}ms picture=${frames.last() / 1000}ms sound=${sound.last() / 1000}ms")
        assertTrue("Length after cutting: ${frames.last()}", abs(before - 3_000 - frames.last() / 1000) < 700)
        assertTrue("Sound must match", abs(sound.last() - frames.last()) < 500_000)
        assertTrue("Frames must move forwards", frames.zipWithNext().all { (a, b) -> b > a })
        assertTrue("The edited video is silent", loudest(edited) > 1_000)
        val reader = MediaMetadataRetriever().apply { setDataSource(app, edited) }
        assertColour(reader.getFrameAtTime(3_000_000, MediaMetadataRetriever.OPTION_CLOSEST)!!, 0.75f, 0.25f, Color.GREEN)
        reader.release()
    }

    @Test
    fun stoppingFromThePanelTidiesTheEnd() {
        val video = record(seconds = 5, fromPanel = true)
        val length = times(video, "video/").last() / 1000
        println("RESULT tidied length=${length}ms")
        assertTrue("Length was $length", length in 2_500..4_700)
    }

    /** Not a check. Takes pictures of each screen so the design can be looked at. */
    @Test
    fun takePicturesOfTheScreens() {
        settings.useArea = true
        settings.area = null
        val panel = instrumentation.startActivitySync(intent(PanelActivity::class.java))
        Thread.sleep(800)
        shot("choose-area")
        onMain { panel.findViewById<View>(R.id.full).performClick() }
        Thread.sleep(500)
        shot("choose-full")
        onMain { panel.findViewById<View>(R.id.area).performClick(); panel.finish() }
        Thread.sleep(500)

        settings.countdownSeconds = 3
        settings.useArea = false
        val video = record(seconds = 2, during = {
            shell("cmd statusbar expand-notifications")
            Thread.sleep(4_000)
            shot("notification")
            shell("cmd statusbar collapse")
            Thread.sleep(700)
        }, countdown = { Thread.sleep(1_800); shot("countdown") })
        shell("cmd statusbar expand-notifications")
        Thread.sleep(1_500)
        Thread.sleep(1_500)
        shot("saved")
        shell("cmd statusbar collapse")
        val home = instrumentation.startActivitySync(intent(HomeActivity::class.java))
        Thread.sleep(1_500)
        shot("home")
        onMain { home.finish() }
        val editor = instrumentation.startActivitySync(EditorActivity.intent(app, video).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Thread.sleep(3_000)
        onMain { editor.findViewById<TrimBar>(R.id.bar).apply { start = length / 4; end = length * 3 / 4; onDrag(TrimBar.Drag.END, end, true) } }
        Thread.sleep(500)
        shot("editor")
        onMain { editor.finish() }
    }

    private fun startRecording(countdown: () -> Unit = {}) {
        val panel = instrumentation.startActivitySync(intent(PanelActivity::class.java))
        Thread.sleep(500)
        onMain { panel.findViewById<View>(R.id.start).performClick() }
        countdown()
        waitFor(State.RECORDING)
    }

    private fun record(seconds: Int, fromPanel: Boolean = false, countdown: () -> Unit = {}, during: () -> Unit = {}): Uri {
        startRecording(countdown)
        during()
        Thread.sleep(seconds * 1000L)
        onMain { RecorderController.stop(app, fromPanel) }
        waitFor(State.IDLE)
        val videos = SavedVideos(app).newestFirst()
        assertTrue("No video was saved", videos.isNotEmpty())
        return videos.first().uri
    }

    private fun onMain(block: () -> Unit) = instrumentation.runOnMainSync(block)

    /** Sends a small picture of the screen to the log, where the build can pick it up. */
    private fun shot(name: String) {
        val full = instrumentation.uiAutomation.takeScreenshot() ?: return
        val small = Bitmap.createScaledBitmap(full.copy(Bitmap.Config.ARGB_8888, false), 400, 400 * full.height / full.width, true)
        val bytes = ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 70, it) }.toByteArray()
        Base64.encodeToString(bytes, Base64.NO_WRAP).chunked(3_000).forEachIndexed { i, part ->
            Log.i("SHOT", "$name ${i + 100} $part")
            Thread.sleep(5)
        }
    }

    private fun waitFor(state: State) {
        val end = System.currentTimeMillis() + 30_000
        while (RecorderController.state != state) {
            assertTrue("Stuck in ${RecorderController.state}, wanted $state", System.currentTimeMillis() < end)
            Thread.sleep(50)
        }
    }

    private fun intent(screen: Class<*>) = Intent(app, screen).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun open(screen: Class<*>) = app.startActivity(intent(screen))

    private fun shell(command: String) {
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes() }
    }

    private fun assertColour(picture: Bitmap, x: Float, y: Float, wanted: Int) =
        assertColour(picture.getPixel((picture.width * x).toInt(), (picture.height * y).toInt()), wanted, "$x,$y")

    private fun assertColour(seen: Int, wanted: Int, place: String) {
        val close = abs(Color.red(seen) - Color.red(wanted)) < 60 &&
            abs(Color.green(seen) - Color.green(wanted)) < 60 && abs(Color.blue(seen) - Color.blue(wanted)) < 60
        assertTrue("At $place: wanted ${Integer.toHexString(wanted)}, saw ${Integer.toHexString(seen)}", close)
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
        const val OVERLAY = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        val VIDEOS: Uri = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    }
}
