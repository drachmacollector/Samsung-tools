package com.drachmacollector.screenrecorder.settings

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import com.drachmacollector.screenrecorder.area.Area

enum class Quality(val scale: Double) { HIGH(1.0), SMALL(2.0 / 3) }

/** What to record. A null [area] means the full screen. */
data class RecordingOptions(val area: Area?, val countdownSeconds: Int, val quality: Quality) {

    fun putInto(intent: Intent): Intent = intent
        .putExtra("area", area?.toArray())
        .putExtra("countdown", countdownSeconds)
        .putExtra("quality", quality.name)

    companion object {
        fun from(intent: Intent) = RecordingOptions(
            intent.getIntArrayExtra("area")?.let(Area::fromArray),
            intent.getIntExtra("countdown", 0),
            Quality.valueOf(intent.getStringExtra("quality") ?: Quality.HIGH.name),
        )
    }
}

/** Remembers the last choices. */
class RecorderSettings(context: Context) {
    private val saved = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private fun change(block: SharedPreferences.Editor.() -> Unit) = saved.edit().apply(block).apply()

    var useArea: Boolean
        get() = saved.getBoolean("useArea", true)
        set(value) = change { putBoolean("useArea", value) }

    var area: Area?
        get() = saved.getString("area", null)?.split(",")?.mapNotNull { it.toIntOrNull() }
            ?.takeIf { it.size == 4 }?.let { Area.fromArray(it.toIntArray()) }
        set(value) = change { putString("area", value?.toArray()?.joinToString(",")) }

    var countdownSeconds: Int
        get() = saved.getInt("countdown", 3)
        set(value) = change { putInt("countdown", value) }

    var quality: Quality
        get() = Quality.entries.find { it.name == saved.getString("quality", null) } ?: Quality.HIGH
        set(value) = change { putString("quality", value.name) }

    /** The floating controls are explained and asked for once. After that the user decides. */
    var askedForFloating: Boolean
        get() = saved.getBoolean("askedForFloating", false)
        set(value) = change { putBoolean("askedForFloating", value) }
}
