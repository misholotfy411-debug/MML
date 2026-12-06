package com.mml.downloader

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File

/**
 * خدمة التحميل في الخلفية (بتكمّل حتى لو قفلت التطبيق) — تحميل واحد في المرة.
 * بتاخد التحميلات اللي في الطابور بالترتيب لحد ما يخلصوا وبعدين بتقفل نفسها.
 */
class DownloadService : Service() {

    @Volatile private var worker: Thread? = null
    private var lastNotify = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startFg(notification("بيجهّز التحميل...", 0, true))
        if (worker?.isAlive != true) {
            worker = Thread { loop() }.also { it.start() }
        }
        return START_NOT_STICKY
    }

    private fun startFg(n: Notification) {
        ServiceCompat.startForeground(this, NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    private fun loop() {
        // استنى محرك التحميل يجهز (أول تشغيل)
        var waited = 0
        while (!App.engineReady && App.engineError == null && waited < 120) {
            Thread.sleep(500); waited++
        }
        while (true) {
            val job = JobStore.nextQueued() ?: break
            process(job)
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun formatOptions(req: YoutubeDLRequest, quality: String) {
        when (quality) {
            "audio" -> { req.addOption("-x"); req.addOption("--audio-format", "mp3") }
            "1080", "720", "480" -> {
                req.addOption("-f", "bv*[height<=$quality]+ba/b[height<=$quality]/b")
                req.addOption("--merge-output-format", "mp4")
            }
            else -> { req.addOption("-f", "bv*+ba/b"); req.addOption("--merge-output-format", "mp4") }
        }
    }

    private fun process(job: Job) {
        job.status = St.FETCHING; job.error = ""; job.eta = -1
        JobStore.save()
        if (!App.engineReady) {
            job.status = St.FAILED
            job.error = "محرك التحميل مجهزش: " + (App.engineError ?: "استنى شوية وجرّب Retry")
            JobStore.save(); return
        }
        val ydl = YoutubeDL.getInstance()
        val work = File(cacheDir, "dl/${job.id}").apply { mkdirs() }
        try {
            // 1) بيانات الفيديو (العنوان والحساب) عشان الكارت والسجل
            try {
                val info = ydl.getInfo(job.url)
                job.title = info.title?.toString() ?: job.url
                job.uploader = info.uploader?.toString() ?: ""
                job.duration = info.duration.toString().toDoubleOrNull()?.toInt() ?: 0
            } catch (e: Exception) {
                if (Flags.peek(job.id) != null) throw e
                // مش مشكلة لو البيانات فشلت — نكمّل التحميل
            }
            notifyProgress(job, true)

            // 2) التحميل (بيكمّل من مكان ما وقف لو كان Paused)
            val req = YoutubeDLRequest(job.url)
            req.addOption("-o", work.absolutePath + "/%(uploader).50B - %(title).80B [%(id)s].%(ext)s")
            req.addOption("--no-playlist")
            req.addOption("--no-mtime")
            formatOptions(req, job.quality)
            job.status = St.DOWNLOADING
            JobStore.save()
            ydl.execute(req, job.id) { progress, etaSec, _ ->
                job.progress = progress.coerceIn(0f, 100f)
                job.eta = etaSec
                notifyProgress(job, false)
            }
            if (Flags.peek(job.id) != null) throw InterruptedException("stopped")

            // 3) نقل الملف لـDownloads + بصمة SHA-256 + السجل
            job.status = St.PROCESSING
            JobStore.save()
            val out = work.listFiles()
                ?.filter { it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") && !it.name.contains(".part-Frag") }
                ?.maxByOrNull { it.length() }
                ?: throw IllegalStateException("الملف مش موجود بعد التحميل")
            val (uri, sha) = Evidence.saveToDownloads(this, out, job.platform)
            job.fileUri = uri.toString()
            job.fileName = out.name
            job.sha256 = sha
            job.size = out.length()
            job.progress = 100f
            job.status = St.DONE
            work.deleteRecursively()
            Evidence.log(this, job, "تم")
        } catch (e: Exception) {
            when (Flags.take(job.id)) {
                "pause" -> job.status = St.PAUSED                       // الأجزاء المتحملة بتفضل عشان Resume
                "remove" -> { work.deleteRecursively(); JobStore.remove(job.id) }
                else -> {
                    job.status = St.FAILED
                    job.error = friendlyError(e.message)
                    Evidence.log(this, job, "فشل: " + job.error)
                }
            }
        }
        JobStore.save()
    }

    private fun notifyProgress(job: Job, force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastNotify < 1000) return
        lastNotify = now
        val text = job.title.take(60)
        try {
            NotificationManagerCompat.from(this)
                .notify(NOTIF_ID, notification(text, job.progress.toInt(), job.progress <= 0f))
        } catch (_: SecurityException) {
            // المستخدم مدّاش صلاحية الإشعارات — التحميل شغال عادي
        }
    }

    private fun notification(text: String, progress: Int, indeterminate: Boolean): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, App.CH_DOWNLOADS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("MML Downloader")
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(100, progress, indeterminate)
            .setContentIntent(open)
            .build()
    }

    companion object {
        private const val NOTIF_ID = 1001

        fun start(ctx: Context) {
            ContextCompat.startForegroundService(ctx, Intent(ctx, DownloadService::class.java))
        }

        /** إيقاف مؤقت / مسح تحميل شغال */
        fun stop(job: Job, mode: String) {
            if (job.status == St.QUEUED) {
                if (mode == "pause") job.status = St.PAUSED else JobStore.remove(job.id)
                JobStore.save(); return
            }
            Flags.set(job.id, mode)
            try { YoutubeDL.getInstance().destroyProcessById(job.id) } catch (_: Exception) {}
        }
    }
}
