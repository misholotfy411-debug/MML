package com.mml.downloader

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.FileProvider
import com.yausername.youtubedl_android.YoutubeDL
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * تحديث التطبيق نفسه: بيبص على GitHub Releases (android.json) أول ما التطبيق يفتح.
 * لو فيه نسخة أحدث: بينزّل الـAPK، يتأكد من بصمته، يطلّع إشعار، ويظهر زرار «ثبّت التحديث».
 * التحديث الإجباري: نافذة مش بتتقفل غير بالتثبيت.
 */
object Updater {
    @Volatile var state = "idle"        // idle / checking / downloading / ready / uptodate / error / off
    @Volatile var latestName = ""
    @Volatile var notes = ""
    @Volatile var mandatory = false
    @Volatile var error = ""
    private var apk: File? = null

    private fun base(): String? {
        val repo = BuildConfig.UPDATE_REPO
        return if (repo.isBlank()) null else "https://github.com/$repo/releases/latest/download"
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000; readTimeout = 60000; instanceFollowRedirects = true
            setRequestProperty("User-Agent", "MML-Downloader-Android")
        }

    fun check(ctx: Context) {
        val b = base() ?: run { state = "off"; return }
        if (state == "checking" || state == "downloading" || state == "ready") return
        state = "checking"; error = ""
        Thread {
            try {
                val j = JSONObject(open("$b/android.json").inputStream.bufferedReader().use { it.readText() })
                val code = j.getInt("versionCode")
                latestName = j.optString("versionName")
                notes = j.optString("notes")
                mandatory = j.optBoolean("mandatory", false)
                if (code <= BuildConfig.VERSION_CODE) { state = "uptodate"; return@Thread }

                state = "downloading"
                val f = File(ctx.cacheDir, "update.apk")
                val md = MessageDigest.getInstance("SHA-256")
                open(j.optString("apk", "$b/MML_Downloader.apk")).inputStream.use { inp ->
                    f.outputStream().use { out ->
                        val buf = ByteArray(1 shl 16)
                        while (true) {
                            val n = inp.read(buf)
                            if (n < 0) break
                            md.update(buf, 0, n); out.write(buf, 0, n)
                        }
                    }
                }
                val sha = md.digest().joinToString("") { "%02x".format(it) }
                val want = j.optString("sha256").lowercase()
                if (want.isNotBlank() && want != sha) throw IllegalStateException("بصمة ملف التحديث مش مطابقة")
                apk = f
                state = "ready"
                notifyReady(ctx)
            } catch (e: Exception) {
                state = "error"; error = e.message ?: "error"
            }
        }.start()
    }

    private fun notifyReady(ctx: Context) {
        val pi = PendingIntent.getActivity(
            ctx, 1, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = NotificationCompat.Builder(ctx, App.CH_UPDATES)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("MML Downloader — تحديث جديد v$latestName")
            .setContentText(if (mandatory) "تحديث إجباري — افتح التطبيق وثبّته" else (notes.ifBlank { "افتح التطبيق واضغط ثبّت التحديث" }))
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        try { NotificationManagerCompat.from(ctx).notify(2002, n) } catch (_: SecurityException) {}
    }

    /** يفتح شاشة تثبيت الـAPK (أول مرة أندرويد بيطلب السماح بتثبيت التطبيقات من MML Downloader) */
    fun install(act: Activity) {
        val f = apk ?: return
        if (!act.packageManager.canRequestPackageInstalls()) {
            act.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + act.packageName))
            )
            return
        }
        val uri = FileProvider.getUriForFile(act, act.packageName + ".files", f)
        act.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /** تحديث محرك yt-dlp (المنصات بتغيّر كتير — ده اللي بيصلّح أخطاء زي 403) */
    fun updateEngine(ctx: Context) {
        try {
            YoutubeDL.getInstance().updateYoutubeDL(ctx, YoutubeDL.UpdateChannel.STABLE)
        } catch (_: Exception) {
        }
    }
}
