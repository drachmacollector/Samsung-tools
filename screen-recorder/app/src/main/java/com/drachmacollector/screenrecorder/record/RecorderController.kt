package com.drachmacollector.screenrecorder.record

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import com.drachmacollector.screenrecorder.settings.RecordingOptions
import java.util.concurrent.CopyOnWriteArraySet

/** The one place that knows what the recorder is doing. Everything else asks it or listens to it. */
object RecorderController {
    enum class State { IDLE, STARTING, RECORDING, PAUSED, SAVING }

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    @Volatile
    var state = State.IDLE
        internal set(value) {
            field = value
            changed()
        }

    /** True for a few seconds after the first tap on delete. A second tap then really deletes. */
    @Volatile
    var deleteArmed = false
        internal set(value) {
            field = value
            changed()
        }

    @Volatile
    internal var clock: RecordingClock? = null

    /** True from the countdown until the recording is stopped. */
    val isActive get() = state == State.STARTING || state == State.RECORDING || state == State.PAUSED

    /** Length of the current recording, without pauses. */
    val elapsedMillis get() = clock?.elapsedMillis() ?: 0

    /** When the quick settings panel was last opened. Used to cut it off the end of the video. */
    @Volatile
    var panelOpenedNanos = 0L

    fun addListener(listener: () -> Unit) = listeners.add(listener)

    fun removeListener(listener: () -> Unit) = listeners.remove(listener)

    private fun changed() {
        main.post { listeners.forEach { it() } }
    }

    /** [resultCode] and [permission] come from Android's own permission box. */
    fun start(context: Context, resultCode: Int, permission: Intent, options: RecordingOptions) {
        context.startForegroundService(options.putInto(RecorderService.startIntent(context, resultCode, permission)))
    }

    /** [fromPanel] means the notification panel was open, so the end of the video needs tidying. */
    fun stop(context: Context, fromPanel: Boolean = false) =
        send(context, if (fromPanel) RecorderService.STOP_FROM_PANEL else RecorderService.STOP)

    fun pause(context: Context) = send(context, RecorderService.PAUSE)

    fun resume(context: Context) = send(context, RecorderService.RESUME)

    /** Throws the recording away. Has to be called twice, so that one stray tap loses nothing. */
    fun delete(context: Context) = send(context, RecorderService.DELETE)

    private fun send(context: Context, action: String) {
        if (isActive) context.startService(RecorderService.intent(context, action))
    }
}
