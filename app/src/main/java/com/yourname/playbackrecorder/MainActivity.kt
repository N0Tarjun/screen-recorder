package com.yourname.playbackrecorder

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import androidx.appcompat.app.AppCompatActivity
import android.os.Bundle
import android.util.Log
import android.widget.Button
import androidx.activity.result.contract.ActivityResultContracts

class MainActivity : AppCompatActivity() {

    private lateinit var startCaptureButton: Button
    private lateinit var mediaProjectionManager: MediaProjectionManager

    // This launcher handles the result of the system's permission dialog.
    private val captureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            Log.d("MainActivity", "Screen capture permission granted!")

            // This is the crucial part that starts our RecordingService.
            val serviceIntent = Intent(this, RecordingService::class.java).apply {
                putExtra("resultCode", result.resultCode)
                putExtra("data", result.data)
            }
            startForegroundService(serviceIntent)
        } else {
            // Permission denied.
            Log.d("MainActivity", "Screen capture permission denied.")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // Find the button from the layout file using its ID.
        startCaptureButton = findViewById(R.id.start_capture_button)

        // Get the system service that manages screen projection.
        mediaProjectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager

        // Set up the click listener for the button.
        startCaptureButton.setOnClickListener {
            // Launch the system's screen capture permission dialog.
            val captureIntent = mediaProjectionManager.createScreenCaptureIntent()
            captureLauncher.launch(captureIntent)
        }
    }
}
