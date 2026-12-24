package com.drachmacollector.screenrecorder.tile

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.drachmacollector.screenrecorder.R
import com.drachmacollector.screenrecorder.record.RecorderController
import com.drachmacollector.screenrecorder.record.RecorderController.State
import com.drachmacollector.screenrecorder.ui.PanelActivity

/** The button in the quick settings panel. */
class RecordTileService : TileService() {
    private val refresh: () -> Unit = ::showState

    override fun onStartListening() {
        RecorderController.panelOpenedNanos = System.nanoTime()
        RecorderController.addListener(refresh)
        showState()
    }

    override fun onStopListening() {
        RecorderController.removeListener(refresh)
    }

    override fun onClick() {
        when (RecorderController.state) {
            State.IDLE -> if (isLocked) unlockAndRun(::openPanel) else openPanel()
            State.STARTING, State.RECORDING, State.PAUSED -> RecorderController.stop(this, fromPanel = true)
            State.SAVING -> Unit
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated") // The newer version does not exist on Android 12.
    private fun openPanel() {
        val panel = Intent(this, PanelActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, panel, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(panel)
        }
    }

    private fun showState() {
        val tile = qsTile ?: return
        val busy = RecorderController.state != State.IDLE
        tile.state = if (busy) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(if (busy) R.string.tile_stop else R.string.app_name)
        tile.icon = Icon.createWithResource(this, if (busy) R.drawable.ic_stop else R.drawable.ic_record)
        tile.updateTile()
    }
}
