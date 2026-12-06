package com.mml.downloader

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL

class App : Application() {

    override fun onCreate() {
        super.onCreate()
        instance = this

        // قنوات الإشعارات
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_DOWNLOADS, "التحميلات", NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_UPDATES, "التحديثات", NotificationManager.IMPORTANCE_DEFAULT)
        )

        JobStore.load(this)

        // محرك التحميل (yt-dlp + Python + FFmpeg) — أول مرة بياخد ثواني
        Thread {
            try {
                YoutubeDL.getInstance().init(this)
                FFmpeg.getInstance().init(this)
                engineReady = true
                Updater.updateEngine(this)        // تحديث yt-dlp (مهم لتيك توك وفيسبوك)
            } catch (e: Exception) {
                engineError = e.message ?: "init failed"
            }
        }.start()
    }

    companion object {
        lateinit var instance: App
        @Volatile var engineReady = false
        @Volatile var engineError: String? = null
        const val CH_DOWNLOADS = "downloads"
        const val CH_UPDATES = "updates"
    }
}
