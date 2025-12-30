package com.yourname.playbackrecorder

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Parcelable
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.util.LinkedList

class RecordingService : Service() {

    // Unique ID for the foreground service notification.
    private val NOTIFICATION_ID = 1

    private lateinit var mediaProjectionManager: MediaProjectionManager
    private lateinit var mediaProjection: MediaProjection
    private lateinit var mediaRecorder: MediaRecorder
    private lateinit var virtualDisplay: VirtualDisplay
    private var isRecording = false

    private var screenDensity = 0
    private var screenWidth = 0
    private var screenHeight = 0

    // Circular buffer management
    private val recordingHandler: Handler by lazy {
        Handler(recordingThread.looper!!)
    }
    private val recordingThread: HandlerThread = HandlerThread("RecordingThread")
    private val clipDurationMillis = 5000L // Duration of each temporary clip (5 seconds)
    private val maxClips = 120 // 10 minutes (600s) / 5s = 120 clips
    private val tempClipFiles = LinkedList<File>()
    private var currentClipIndex = 0

    companion object {
        const val ACTION_START_RECORDING = "com.yourname.playbackrecorder.START_RECORDING"
        const val ACTION_STOP_RECORDING = "com.yourname.playbackrecorder.STOP_RECORDING"
        const val ACTION_SAVE_CLIP = "com.yourname.playbackrecorder.SAVE_CLIP"
    }

    override fun onCreate() {
        super.onCreate()
        Log.d("RecordingService", "Service created")

        recordingThread.start()
        mediaProjectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager

        val metrics = resources.displayMetrics
        screenDensity = metrics.densityDpi
        screenWidth = metrics.widthPixels
        screenHeight = metrics.heightPixels
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d("RecordingService", "Service started")

        startForeground(NOTIFICATION_ID, createNotification())

        when (intent?.action) {
            ACTION_START_RECORDING -> {
                val resultCode = intent.getIntExtra("resultCode", Activity.RESULT_CANCELED)
                val data: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra("data", Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra("data")
                }

                if (resultCode == Activity.RESULT_OK && data != null) {
                    mediaProjection = mediaProjectionManager.getMediaProjection(resultCode, data) as MediaProjection
                    startRecording()
                } else {
                    stopSelf()
                }
            }
            ACTION_STOP_RECORDING -> stopRecording()
            ACTION_SAVE_CLIP -> {
                val duration = intent.getIntExtra("duration", 30)
                Log.d("RecordingService", "Saving last $duration seconds...")
                saveLastClip(duration)
            }
        }

        return START_STICKY
    }

    private fun startRecording() {
        if (isRecording) return

        try {
            setupMediaRecorder()
            virtualDisplay = createVirtualDisplay() as VirtualDisplay
            mediaRecorder.start()
            isRecording = true
            recordingHandler.postDelayed(periodicRecording, clipDurationMillis)
            Log.d("RecordingService", "Recording started")
        } catch (e: IOException) {
            e.printStackTrace()
            Log.e("RecordingService", "Failed to start recording", e)
            stopSelf()
        }
    }

    private val periodicRecording: Runnable = object : Runnable {
        override fun run() {
            if (isRecording) {
                // Stop the current recording
                mediaRecorder.stop()
                mediaRecorder.release()
                virtualDisplay.release()

                // Manage the circular buffer
                if (tempClipFiles.size >= maxClips) {
                    val oldestFile = tempClipFiles.removeAt(0)
                    oldestFile.delete()
                    Log.d("RecordingService", "Deleted oldest clip: ${oldestFile.name}")
                }

                // Start a new recording
                try {
                    setupMediaRecorder()
                    virtualDisplay = createVirtualDisplay() as VirtualDisplay
                    mediaRecorder.start()
                    val newFile = File(cacheDir, "clip_${currentClipIndex++}.mp4")
                    tempClipFiles.add(newFile)
                    Log.d("RecordingService", "Started new clip: ${tempClipFiles.last().name}")
                    if (currentClipIndex > maxClips) currentClipIndex = 0
                    recordingHandler.postDelayed(this, clipDurationMillis)
                } catch (e: Exception) {
                    Log.e("RecordingService", "Error during periodic recording cycle", e)
                    stopRecording()
                }
            }
        }
    }

    private fun setupMediaRecorder() {
        if (this::mediaRecorder.isInitialized) mediaRecorder.reset()
        else {
            mediaRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(this)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
        }

        mediaRecorder.setVideoSource(MediaRecorder.VideoSource.SURFACE)
        mediaRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)

        val newFile = File(cacheDir, "clip_${currentClipIndex}.mp4")
        mediaRecorder.setOutputFile(newFile.absolutePath)

        mediaRecorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
        mediaRecorder.setVideoSize(screenWidth, screenHeight)
        mediaRecorder.setVideoFrameRate(30)
        mediaRecorder.setVideoEncodingBitRate(5000000)

        try {
            mediaRecorder.prepare()
        } catch (e: IOException) {
            Log.e("RecordingService", "MediaRecorder preparation failed", e)
            stopRecording()
        }
    }

    private fun createVirtualDisplay(): VirtualDisplay? {
        return mediaProjection.createVirtualDisplay(
            "ScreenRecording",
            screenWidth,
            screenHeight,
            screenDensity,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            mediaRecorder.surface,
            null,
            null
        )
    }

    private fun saveLastClip(durationInSeconds: Int) {
        stopRecording()

        val filesToMerge = getFilesToMerge(durationInSeconds)
        if (filesToMerge.isNotEmpty()) {
            val outputDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
            if (!outputDir.exists()) outputDir.mkdirs()
            val outputFile = File(outputDir, "PlaybackClip_${System.currentTimeMillis()}.mp4")

            try {
                val outputChannel = FileOutputStream(outputFile).channel
                for (file in filesToMerge) {
                    val inputChannel = FileChannel.open(file.toPath())
                    outputChannel.transferFrom(inputChannel, outputChannel.size(), inputChannel.size())
                    inputChannel.close()
                }
                outputChannel.close()
                Log.d("RecordingService", "Successfully saved clip to ${outputFile.absolutePath}")

                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, outputFile.name)
                    put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/")
                }
                contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)

            } catch (e: Exception) {
                Log.e("RecordingService", "Error merging video files", e)
            } finally {
                tempClipFiles.forEach { it.delete() }
                tempClipFiles.clear()
            }
        }

        try {
            setupMediaRecorder()
            virtualDisplay = createVirtualDisplay() as VirtualDisplay
            mediaRecorder.start()
            isRecording = true
            recordingHandler.postDelayed(periodicRecording, clipDurationMillis)
        } catch (e: Exception) {
            Log.e("RecordingService", "Error restarting recording after save", e)
            stopSelf()
        }
    }

    private fun getFilesToMerge(durationInSeconds: Int): List<File> {
        val numClipsToSave = (durationInSeconds.toDouble() / (clipDurationMillis / 1000).toDouble()).toInt()
        val sortedFiles = tempClipFiles.sortedBy { it.name }

        return if (sortedFiles.size > numClipsToSave) {
            sortedFiles.takeLast(numClipsToSave)
        } else {
            sortedFiles
        }
    }

    private fun stopRecording() {
        recordingHandler.removeCallbacks(periodicRecording)
        if (isRecording) {
            try {
                mediaRecorder.stop()
                mediaRecorder.release()
            } catch (e: Exception) {
                Log.e("RecordingService", "Error stopping MediaRecorder", e)
            }
            if (this::virtualDisplay.isInitialized) virtualDisplay.release()
            isRecording = false
            Log.d("RecordingService", "Recording stopped")
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        stopRecording()
        if (this::mediaProjection.isInitialized) {
            mediaProjection.stop()
        }
        recordingThread.quitSafely()
        tempClipFiles.forEach { it.delete() }
    }

    private fun createNotification(): Notification {
        val channelId = "screen_recording_channel"
        val channelName = "Screen Recording Service"
        val channel = NotificationChannel(
            channelId,
            channelName,
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Notification for the background screen recording service."
        }
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(channel)

        val saveClipIntent = Intent(this, SaveClipActionReceiver::class.java).apply {
            action = RecordingService.ACTION_SAVE_CLIP
        }
        val saveClipPendingIntent = PendingIntent.getBroadcast(
            this,
            0,
            saveClipIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = Notification.Builder(this, channelId)
            .setContentTitle("Playback Recorder")
            .setContentText("Recording in the background...")
            .setSmallIcon(android.R.drawable.ic_menu_rotate)
            .setOngoing(true)
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_menu_save,
                    "Save Clip",
                    saveClipPendingIntent
                ).build()
            )
            .build()

        return notification
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }
}