package com.omniclipper.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.util.Log
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL

class OmniClipperApp : Application() {

    companion object {
        const val CHANNEL_PROCESSING = "clip_processing_channel"
        const val CHANNEL_ALERTS = "clip_alerts_channel"
        private const val TAG = "OmniClipperApp"
    }

    @Volatile
    var engineInitialized: Boolean = false
        private set

    @Volatile
    var engineInitError: String? = null
        private set

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        try {
            YoutubeDL.getInstance().init(this)
            FFmpeg.getInstance().init(this)
            engineInitialized = true
        } catch (e: Exception) {
            engineInitError = e.message ?: "Failed to initialize video engine"
            Log.e(TAG, "YoutubeDL/FFmpeg init failed", e)
        }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_PROCESSING,
                    "Clipping & Live Watch",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Shows progress while downloading, analyzing with Gemini, and rendering clips"
                }
            )
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ALERTS,
                    "Clip & Auto-Post Alerts",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Notifies when new clips are ready or posted"
                }
            )
        }
    }
}
