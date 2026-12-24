package com.drachmacollector.screenrecorder.ui

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.TextView
import com.drachmacollector.screenrecorder.R
import com.drachmacollector.screenrecorder.area.Area
import com.drachmacollector.screenrecorder.area.Screen
import com.drachmacollector.screenrecorder.overlay.ControlsOverlay
import com.drachmacollector.screenrecorder.record.RecorderController
import com.drachmacollector.screenrecorder.settings.Quality
import com.drachmacollector.screenrecorder.settings.RecorderSettings
import com.drachmacollector.screenrecorder.settings.RecordingOptions

/** A see-through screen over the current app, for choosing what to record. */
class PanelActivity : Activity() {
    private lateinit var settings: RecorderSettings
    private lateinit var screen: Screen
    private lateinit var picker: AreaPickerView
    private lateinit var card: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (RecorderController.state != RecorderController.State.IDLE) {
            finish()
            return
        }
        settings = RecorderSettings(this)
        window.setDecorFitsSystemWindows(false)
        setContentView(R.layout.panel)
        picker = findViewById(R.id.picker)
        card = findViewById(R.id.card)
        picker.onChanged = { dragging ->
            card.visibility = if (dragging) View.INVISIBLE else View.VISIBLE
            if (!dragging) {
                settings.area = picker.area
                showHint()
                placeCard()
            }
        }
        card.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> placeCard() }

        findViewById<View>(R.id.full).setOnClickListener { settings.useArea = false; showChoices() }
        findViewById<View>(R.id.area).setOnClickListener { settings.useArea = true; showChoices() }
        findViewById<View>(R.id.countdown).setOnClickListener {
            settings.countdownSeconds = COUNTDOWNS[(COUNTDOWNS.indexOf(settings.countdownSeconds) + 1) % COUNTDOWNS.size]
            showChoices()
        }
        findViewById<View>(R.id.quality).setOnClickListener {
            settings.quality = if (settings.quality == Quality.HIGH) Quality.SMALL else Quality.HIGH
            showChoices()
        }
        findViewById<View>(R.id.close).setOnClickListener { finish() }
        findViewById<View>(R.id.start).setOnClickListener { checkPermissions() }
        measureScreen()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::picker.isInitialized) measureScreen()
    }

    private fun measureScreen() {
        screen = Screen.of(windowManager)
        picker.set(screen, settings.area ?: Area.suggested(screen.width, screen.height))
        showChoices()
    }

    private fun showChoices() {
        picker.visibility = if (settings.useArea) View.VISIBLE else View.GONE
        findViewById<View>(R.id.full).isSelected = !settings.useArea
        findViewById<View>(R.id.area).isSelected = settings.useArea
        val seconds = settings.countdownSeconds
        findViewById<TextView>(R.id.countdown).text =
            if (seconds == 0) getString(R.string.no_countdown) else getString(R.string.countdown_seconds, seconds)
        findViewById<TextView>(R.id.quality).setText(if (settings.quality == Quality.HIGH) R.string.quality_high else R.string.quality_small)
        showHint()
        placeCard()
    }

    /** Says where the controls will be if they cannot float next to the box. */
    private fun showHint() {
        val noRoom = !settings.useArea || ControlsOverlay.placeFor(picker.area, screen, resources.displayMetrics.density) == null
        findViewById<View>(R.id.hint).visibility = if (noRoom) View.VISIBLE else View.GONE
    }

    /** Puts the card below the box, above it, or inside it, whichever fits. */
    private fun placeCard() {
        val height = card.height
        if (height == 0) return
        val gap = (12 * resources.displayMetrics.density).toInt()
        val lowest = screen.height - screen.bottomBar - gap - height
        card.x = (screen.width - card.width) / 2f
        val area = picker.area
        card.y = when {
            !settings.useArea -> lowest
            area.bottom + gap <= lowest -> area.bottom + gap
            area.top - gap - height >= screen.topBar -> area.top - gap - height
            else -> (area.top + (area.height - height) / 2).coerceIn(screen.topBar, lowest)
        }.toFloat()
    }

    private fun checkPermissions() {
        val missing = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) checkFloating() else requestPermissions(missing.toTypedArray(), ASK_FIRST_TIME)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, results)
        // If sound was refused, the video is simply recorded without it.
        checkFloating()
    }

    private fun checkFloating() {
        if (Settings.canDrawOverlays(this) || settings.askedForFloating) {
            askToRecord()
            return
        }
        settings.askedForFloating = true
        AlertDialog.Builder(this)
            .setTitle(R.string.floating_title)
            .setMessage(R.string.floating_text)
            .setPositiveButton(R.string.floating_allow) { _, _ -> openFloatingSettings() }
            .setNegativeButton(R.string.not_now) { _, _ -> askToRecord() }
            .setCancelable(false)
            .show()
    }

    @Suppress("DEPRECATION") // The newer way needs an extra library.
    private fun openFloatingSettings() =
        startActivityForResult(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")), ASK_FLOATING)

    @Suppress("DEPRECATION") // The newer way needs an extra library.
    private fun askToRecord() {
        findViewById<View>(R.id.root).visibility = View.INVISIBLE
        val manager = getSystemService(MediaProjectionManager::class.java)
        val request = if (Build.VERSION.SDK_INT >= 34) {
            manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else {
            manager.createScreenCaptureIntent()
        }
        startActivityForResult(request, ASK_RECORD)
    }

    @Deprecated("The newer way needs an extra library.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == ASK_FLOATING) {
            askToRecord()
            return
        }
        if (requestCode == ASK_RECORD && resultCode == RESULT_OK && data != null) {
            val area = if (settings.useArea) picker.area else null
            RecorderController.start(this, resultCode, data, RecordingOptions(area, settings.countdownSeconds, settings.quality))
        }
        finish()
    }

    private companion object {
        const val ASK_FIRST_TIME = 1
        const val ASK_RECORD = 2
        const val ASK_FLOATING = 3
        val COUNTDOWNS = listOf(3, 5, 10, 0)
    }
}
