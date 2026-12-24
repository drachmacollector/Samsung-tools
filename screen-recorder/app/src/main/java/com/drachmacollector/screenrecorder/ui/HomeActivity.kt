package com.drachmacollector.screenrecorder.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import com.drachmacollector.screenrecorder.R

/** What opens from the app list: how to add the button, and a way to try recording. */
class HomeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.home)
        findViewById<Button>(R.id.start).setOnClickListener { startActivity(Intent(this, PanelActivity::class.java)) }
    }
}
