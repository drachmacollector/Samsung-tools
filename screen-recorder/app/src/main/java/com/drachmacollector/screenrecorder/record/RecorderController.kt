package com.drachmacollector.screenrecorder.record

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import com.drachmacollector.screenrecorder.settings.RecordingOptions
import java.util.concurrent.CopyOnWriteArraySet

/** The one place that knows what the recorder is doing. Everything else asks it or listens to it. */
object RecorderController {
    enum class State { IDLE, STARTING, RECORDING, SAVING }

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    @Volatile
    var state = State.IDLE
        internal set(value) {
            field = value
            main.post { listeners.forEach { it() } }
        }

    fun addListener(listener: () -> Unit) = listeners.add(listener)

    fun removeListener(listener: () -> Unit) = listeners.remove(listener)

    /** [resultCode] and [permission] come from Android's own permission box. */
    fun start(context: Context, resultCode: Int, permission: Intent, options: RecordingOptions) {
        context.startForegroundService(options.putInto(RecorderService.startIntent(context, resultCode, permission)))
    }

    fun stop(context: Context) {
        if (state == State.STARTING || state == State.RECORDING) context.startService(RecorderService.stopIntent(context))
    }
}
