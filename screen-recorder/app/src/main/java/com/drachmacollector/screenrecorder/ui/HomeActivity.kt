package com.drachmacollector.screenrecorder.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.database.ContentObserver
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.format.DateUtils
import android.text.format.Formatter
import android.util.LruCache
import android.util.Size
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.ListView
import android.widget.PopupMenu
import android.widget.TextView
import com.drachmacollector.screenrecorder.R
import com.drachmacollector.screenrecorder.save.SavedVideo
import com.drachmacollector.screenrecorder.save.SavedVideos
import java.util.concurrent.Executors

/** What opens from the app list: every saved recording, newest first. */
class HomeActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val pictures = LruCache<Uri, Bitmap>(60)
    private val list = VideoList()
    private var videos = emptyList<SavedVideo>()

    private val changes = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) = load()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.home)
        findViewById<View>(R.id.record).setOnClickListener { startActivity(Intent(this, PanelActivity::class.java)) }
        findViewById<View>(R.id.help).setOnClickListener {
            AlertDialog.Builder(this).setTitle(R.string.help).setMessage(R.string.home_guide).setPositiveButton(R.string.ok, null).show()
        }
        findViewById<View>(R.id.floating).setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        findViewById<ListView>(R.id.videos).apply {
            adapter = list
            emptyView = this@HomeActivity.findViewById(R.id.empty)
            setOnItemClickListener { _, _, position, _ -> open(videos[position]) }
        }
    }

    override fun onStart() {
        super.onStart()
        contentResolver.registerContentObserver(SavedVideos.LIST, true, changes)
        findViewById<View>(R.id.floating).visibility = if (Settings.canDrawOverlays(this)) View.GONE else View.VISIBLE
        load()
    }

    override fun onStop() {
        contentResolver.unregisterContentObserver(changes)
        super.onStop()
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }

    private fun load() {
        if (worker.isShutdown) return
        worker.execute {
            val found = SavedVideos(this).newestFirst()
            main.post {
                videos = found
                list.notifyDataSetChanged()
            }
        }
    }

    private fun open(video: SavedVideo) = startActivity(EditorActivity.intent(this, video.uri))

    private fun showMenu(button: View, video: SavedVideo) {
        PopupMenu(this, button).apply {
            menu.add(R.string.edit).setOnMenuItemClickListener { open(video); true }
            menu.add(R.string.share).setOnMenuItemClickListener {
                startActivity(VideoActions.shareIntent(this@HomeActivity, video.uri)); true
            }
            menu.add(R.string.delete).setOnMenuItemClickListener {
                VideoActions.askToDelete(this@HomeActivity, video.uri, ::load); true
            }
        }.show()
    }

    private fun loadPicture(video: SavedVideo, into: ImageView) {
        into.tag = video.uri
        val ready = pictures[video.uri]
        into.setImageBitmap(ready)
        if (ready != null || worker.isShutdown) return
        worker.execute {
            val picture = try {
                contentResolver.loadThumbnail(video.uri, Size(320, 320), null)
            } catch (e: Exception) {
                return@execute // The row simply stays without a picture.
            }
            main.post {
                pictures.put(video.uri, picture)
                if (into.tag == video.uri) into.setImageBitmap(picture)
            }
        }
    }

    private inner class VideoList : BaseAdapter() {
        override fun getCount() = videos.size
        override fun getItem(position: Int) = videos[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, old: View?, parent: ViewGroup): View {
            val row = old ?: layoutInflater.inflate(R.layout.home_row, parent, false).apply {
                findViewById<View>(R.id.picture).clipToOutline = true
            }
            val video = videos[position]
            val context = this@HomeActivity
            val date = DateUtils.formatDateTime(
                context, video.addedMillis, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
            )
            row.findViewById<TextView>(R.id.name).text = date
            row.findViewById<TextView>(R.id.details).text = listOfNotNull(
                VideoActions.clock(video.lengthMillis).takeIf { video.lengthMillis > 0 },
                Formatter.formatShortFileSize(context, video.bytes),
                getString(R.string.edited).takeIf { "_edited" in video.name },
            ).joinToString("  ·  ")
            row.findViewById<View>(R.id.more).setOnClickListener { showMenu(it, video) }
            loadPicture(video, row.findViewById(R.id.picture))
            return row
        }
    }
}
