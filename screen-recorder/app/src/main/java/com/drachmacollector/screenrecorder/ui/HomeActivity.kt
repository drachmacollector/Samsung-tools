package com.drachmacollector.screenrecorder.ui

import android.app.Activity
import android.os.Bundle
import android.widget.TextView
import com.drachmacollector.screenrecorder.R

class HomeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(TextView(this).apply {
            setText(R.string.app_name)
            textSize = 24f
            setPadding(64, 200, 64, 64)
        })
    }
}
