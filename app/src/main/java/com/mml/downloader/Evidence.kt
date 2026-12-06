package com.mml.downloader

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * حفظ الفيديوهات في Downloads/MML_Evidence/<المنصة>/<التاريخ>/
 * وسجل الأدلة Downloads/MML_Evidence/evidence_log.csv (يفتح في Excel) فيه بصمة SHA-256 لكل ملف.
 */
object Evidence {
    private const val ROOT = "MML_Evidence"

    private fun mimeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "mp4", "m4v" -> "video/mp4"
        "webm" -> "video/webm"
        "mkv" -> "video/x-matroska"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        else -> "application/octet-stream"
    }

    /** بينسخ الملف لـDownloads ويحسب بصمته في نفس الوقت. بيرجّع (رابط الملف، SHA-256) */
    fun saveToDownloads(ctx: Context, src: File, platform: String): Pair<Uri, String> {
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val r = ctx.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, src.name)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeOf(src.name))
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$ROOT/$platform/$date")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("مش قادر يحفظ في Downloads")
        val md = MessageDigest.getInstance("SHA-256")
        val out = r.openOutputStream(uri) ?: throw IOException("مش قادر يكتب الملف")
        out.use { o ->
            src.inputStream().use { inp ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    val n = inp.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                    o.write(buf, 0, n)
                }
            }
        }
        values.clear()
        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
        r.update(uri, values, null, null)
        return uri to md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun csv(v: Any?): String {
        val s = (v ?: "").toString()
        return if (s.any { it == ',' || it == '"' || it == '\n' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
    }

    /** بيضيف سطر للسجل وبيحدّث نسخة Excel اللي في Downloads */
    fun log(ctx: Context, job: Job, status: String) {
        val local = File(ctx.filesDir, "evidence_log.csv")
        if (!local.exists()) {
            local.writeText(
                listOf("وقت التحميل", "المنصة", "اللينك", "الحساب/القناة", "العنوان",
                    "المدة (ثانية)", "اسم الملف", "SHA-256", "الحالة").joinToString(",") { csv(it) } + "\n"
            )
        }
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        local.appendText(
            listOf(now, job.platform, job.url, job.uploader, job.title, job.duration,
                job.fileName, job.sha256, status).joinToString(",") { csv(it) } + "\n"
        )
        try { export(ctx, local.readText()) } catch (_: Exception) {}
    }

    private fun export(ctx: Context, content: String) {
        val r = ctx.contentResolver
        val rel = "${Environment.DIRECTORY_DOWNLOADS}/$ROOT/"
        var uri: Uri? = null
        r.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.MediaColumns._ID),
            "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?",
            arrayOf("evidence_log.csv", rel), null
        )?.use { c ->
            if (c.moveToFirst()) uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0))
        }
        if (uri == null) {
            val v = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "evidence_log.csv")
                put(MediaStore.MediaColumns.MIME_TYPE, "text/csv")
                put(MediaStore.MediaColumns.RELATIVE_PATH, rel)
            }
            uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)
        }
        val target = uri ?: return
        r.openOutputStream(target, "wt")?.use { o ->
            o.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))   // BOM عشان Excel يقرا العربي
            o.write(content.toByteArray(Charsets.UTF_8))
        }
    }
}
