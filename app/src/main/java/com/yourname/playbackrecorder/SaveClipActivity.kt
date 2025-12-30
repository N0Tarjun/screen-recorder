package com.yourname.playbackrecorder

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import androidx.appcompat.app.AppCompatActivity

class SaveClipActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_save_clip)

        // Set the window to be transparent so it looks like a floating dialog
        window.setBackgroundDrawableResource(android.R.color.transparent)

        findViewById<Button>(R.id.button_30s).setOnClickListener {
            sendDurationToService(30)
        }
        findViewById<Button>(R.id.button_1min).setOnClickListener {
            sendDurationToService(60)
        }
        findViewById<Button>(R.id.button_5min).setOnClickListener {
            sendDurationToService(5 * 60)
        }
        findViewById<Button>(R.id.button_10min).setOnClickListener {
            sendDurationToService(10 * 60)
        }
    }

    private fun sendDurationToService(durationInSeconds: Int) {
        // Create an intent to send the duration back to the service
        val intent = Intent(this, RecordingService::class.java).apply {
            action = "com.yourname.playbackrecorder.SAVE_DURATION"
            putExtra("duration", durationInSeconds)
        }
        startService(intent)

        // Finish this activity after the user makes a choice
        finish()
    }
}
