package com.drachmacollector.screenrecorder.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import com.drachmacollector.screenrecorder.R
import com.drachmacollector.screenrecorder.edit.EditMode
import com.drachmacollector.screenrecorder.edit.Edits
import com.drachmacollector.screenrecorder.edit.VideoCutter
import com.drachmacollector.screenrecorder.save.SavedVideos
import com.drachmacollector.screenrecorder.save.VideoSaver
import com.drachmacollector.screenrecorder.ui.TrimBar.Drag
import java.util.concurrent.Executors

/** Plays one recording, and trims it or cuts a piece out of it. */
class EditorActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var video: Uri
    private lateinit var player: VideoView
    private lateinit var bar: TrimBar
    private lateinit var play: ImageView
    private lateinit var save: View
    private var media: MediaPlayer? = null
    private var closed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        video = intent.data ?: return finish()
        setContentView(R.layout.editor)
        player = findViewById(R.id.video)
        bar = findViewById(R.id.bar)
        play = findViewById(R.id.play)
        save = findViewById(R.id.save)

        findViewById<View>(R.id.back).setOnClickListener { finish() }
        findViewById<View>(R.id.share).setOnClickListener { startActivity(VideoActions.shareIntent(this, video)) }
        findViewById<View>(R.id.delete).setOnClickListener { askToDelete() }
        findViewById<View>(R.id.keep).setOnClickListener { setMode(EditMode.KEEP) }
        findViewById<View>(R.id.remove).setOnClickListener { setMode(EditMode.REMOVE) }
        play.setOnClickListener { if (player.isPlaying) pause() else play() }
        save.setOnClickListener { askHowToSave() }

        bar.onDrag = { what, moment, done -> dragged(what, moment, done) }
        player.setOnPreparedListener { prepared ->
            media = prepared
            if (bar.length == 0L) {
                bar.length = prepared.duration.toLong()
                loadPictures(bar.length)
            }
            seek(bar.position)
            showState()
        }
        player.setOnCompletionListener { showState() }
        player.setOnErrorListener { _, _, _ ->
            media = null
            Toast.makeText(this, R.string.cannot_open, Toast.LENGTH_LONG).show()
            finish()
            true
        }
        player.setVideoURI(video)
        setMode(EditMode.KEEP)
        if (savedInstanceState == null && intent.getBooleanExtra(DELETE, false)) askToDelete()
    }

    override fun onPause() {
        if (::player.isInitialized) pause()
        super.onPause()
    }

    override fun onStop() {
        media = null // The player lets go of the video when it is hidden, and prepares it again on return.
        super.onStop()
    }

    override fun onDestroy() {
        closed = true
        main.removeCallbacksAndMessages(null)
        worker.shutdown()
        super.onDestroy()
    }

    private fun askToDelete() = VideoActions.askToDelete(this, video, ::finish)

    private fun setMode(mode: EditMode) {
        bar.mode = mode
        findViewById<View>(R.id.keep).isSelected = mode == EditMode.KEEP
        findViewById<View>(R.id.remove).isSelected = mode == EditMode.REMOVE
        findViewById<TextView>(R.id.explain).setText(if (mode == EditMode.KEEP) R.string.keep_explain else R.string.remove_explain)
        showState()
    }

    private fun parts() = Edits.parts(bar.mode, bar.start, bar.end, bar.length)

    private fun showState() {
        val untouched = bar.start == 0L && bar.end == bar.length
        val left = parts().sumOf { it.endMillis - it.startMillis }
        val ready = !untouched && left >= TrimBar.SHORTEST
        save.isEnabled = ready
        save.alpha = if (ready) 1f else 0.4f
        val shown = if (untouched) bar.length else left
        findViewById<TextView>(R.id.time).text =
            getString(R.string.time_of, VideoActions.clock(bar.position), VideoActions.clock(shown))
        play.setImageResource(if (player.isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
        play.contentDescription = getString(if (player.isPlaying) R.string.pause else R.string.play)
    }

    private fun dragged(what: Drag, moment: Long, done: Boolean) {
        if (player.isPlaying) pause()
        // The new video can only pick up on a complete picture, so show the user the exact spot.
        val picksUpHere = (what == Drag.START && bar.mode == EditMode.KEEP) || (what == Drag.END && bar.mode == EditMode.REMOVE)
        if (done && picksUpHere && moment > 0 && moment < bar.length) {
            val snapped = nearestCut(moment)
            if (what == Drag.START) bar.start = snapped else bar.end = snapped
            bar.position = snapped
        }
        seek(bar.position)
        showState()
    }

    private fun nearestCut(moment: Long): Long {
        val source = MediaExtractor()
        return try {
            source.setDataSource(this, video, null)
            val track = (0 until source.trackCount).first {
                source.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            }
            VideoCutter.keyFrame(source, track, moment * 1_000) / 1_000
        } catch (e: Exception) {
            moment
        } finally {
            source.release()
        }
    }

    private fun seek(moment: Long) {
        media?.seekTo(moment, MediaPlayer.SEEK_CLOSEST)
    }

    /** Plays the video the way it would be after saving, jumping over anything that is cut. */
    private fun play() {
        if (media == null) return
        val parts = parts()
        val here = parts.firstOrNull { bar.position >= it.startMillis && bar.position < it.endMillis - 100 }
        if (here == null) {
            val next = parts.firstOrNull { it.startMillis > bar.position } ?: parts.firstOrNull() ?: return
            bar.position = next.startMillis
            seek(bar.position)
        }
        player.start()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        jumpedAt = System.currentTimeMillis()
        main.post(watch)
        showState()
    }

    private var jumpedAt = 0L

    private val watch = object : Runnable {
        override fun run() {
            if (closed || media == null) return
            // Just after a jump the player still reports the old moment for a while.
            val settled = System.currentTimeMillis() - jumpedAt > 250
            if (settled && !bar.isDragging) {
                bar.position = player.currentPosition.toLong()
                val inside = parts().any { bar.position >= it.startMillis - 200 && bar.position < it.endMillis }
                if (player.isPlaying && !inside) {
                    val next = parts().firstOrNull { it.startMillis > bar.position }
                    if (next == null) {
                        pause()
                    } else {
                        bar.position = next.startMillis
                        seek(next.startMillis)
                        jumpedAt = System.currentTimeMillis()
                    }
                }
            }
            showState()
            if (player.isPlaying) main.postDelayed(this, 40)
        }
    }

    private fun pause() {
        main.removeCallbacks(watch)
        if (player.isPlaying) player.pause()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        showState()
    }

    private fun askHowToSave() {
        pause()
        AlertDialog.Builder(this)
            .setTitle(R.string.save_title)
            .setItems(arrayOf(getString(R.string.save_new), getString(R.string.save_replace))) { _, choice -> save(replace = choice == 1) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun save(replace: Boolean) {
        val parts = parts()
        val busy = findViewById<View>(R.id.busy)
        busy.visibility = View.VISIBLE
        val app = applicationContext
        worker.execute {
            val message = try {
                val videos = SavedVideos(app)
                val name = VideoSaver.editedName(videos.nameOf(video) ?: "Recording.mp4")
                VideoSaver(app).saveParts(video, name, parts)
                // The original only goes once the new video is safely saved and has been opened.
                if (replace) videos.delete(video)
                R.string.edit_saved
            } catch (e: Exception) {
                Log.e("EditorActivity", "The edit could not be saved", e)
                R.string.edit_failed
            }
            main.post {
                if (closed) return@post
                busy.visibility = View.GONE
                Toast.makeText(app, message, Toast.LENGTH_LONG).show()
                if (message == R.string.edit_saved) finish()
            }
        }
    }

    private fun loadPictures(length: Long) {
        worker.execute {
            val reader = MediaMetadataRetriever()
            try {
                reader.setDataSource(this, video)
                for (i in 0 until TrimBar.PICTURES) {
                    if (closed) break
                    val moment = length * (2 * i + 1) / (2 * TrimBar.PICTURES) * 1_000
                    val picture = reader.getScaledFrameAtTime(moment, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 160, 160)
                    main.post {
                        bar.pictures[i] = picture
                        bar.invalidate()
                    }
                }
            } catch (e: Exception) {
                Log.w("EditorActivity", "No small pictures for this video", e)
            } finally {
                reader.release()
            }
        }
    }

    companion object {
        private const val DELETE = "delete"

        fun intent(context: Context, video: Uri, delete: Boolean = false): Intent =
            Intent(context, EditorActivity::class.java).setData(video).putExtra(DELETE, delete)
    }
}
