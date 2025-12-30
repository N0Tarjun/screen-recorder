package com.yourname.playbackrecorder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

class SaveClipActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        if (intent?.action == RecordingService.ACTION_SAVE_CLIP) {
            Log.d("ActionReceiver", "Received 'Save Clip' action from notification.")
            val saveClipIntent = Intent(context, SaveClipActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            }
            context?.startActivity(saveClipIntent)
        }
    }
}
