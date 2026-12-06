package com.mml.downloader

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** حالات التحميل */
object St {
    const val QUEUED = "queued"
    const val FETCHING = "fetching"
    const val DOWNLOADING = "downloading"
    const val PROCESSING = "processing"
    const val PAUSED = "paused"
    const val DONE = "completed"
    const val FAILED = "failed"
    val ACTIVE = setOf(QUEUED, FETCHING, DOWNLOADING, PROCESSING)
}

/** تحميل واحد */
class Job(
    val id: String,
    val url: String,
    val platform: String,
    val quality: String,
    val created: Long,
    var status: String = St.QUEUED,
    var title: String = url,
    var uploader: String = "",
    var duration: Int = 0,
    var progress: Float = 0f,
    var eta: Long = -1,
    var error: String = "",
    var fileUri: String = "",
    var fileName: String = "",
    var sha256: String = "",
    var size: Long = 0
) {
    val isActive: Boolean get() = status in St.ACTIVE

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("url", url); put("platform", platform); put("quality", quality)
        put("created", created); put("status", status); put("title", title); put("uploader", uploader)
        put("duration", duration); put("progress", progress.toDouble()); put("error", error)
        put("fileUri", fileUri); put("fileName", fileName); put("sha256", sha256); put("size", size)
    }

    companion object {
        fun fromJson(o: JSONObject) = Job(
            id = o.getString("id"), url = o.getString("url"), platform = o.optString("platform", "Other"),
            quality = o.optString("quality", "best"), created = o.optLong("created"),
            status = o.optString("status", St.FAILED), title = o.optString("title"),
            uploader = o.optString("uploader"), duration = o.optInt("duration"),
            progress = o.optDouble("progress", 0.0).toFloat(), error = o.optString("error"),
            fileUri = o.optString("fileUri"), fileName = o.optString("fileName"),
            sha256 = o.optString("sha256"), size = o.optLong("size")
        )
    }
}

/** طلبات الإيقاف/المسح للتحميل الشغال */
object Flags {
    private val map = ConcurrentHashMap<String, String>()
    fun set(id: String, v: String) { map[id] = v }
    fun take(id: String): String? = map.remove(id)
    fun peek(id: String): String? = map[id]
}

/** كل التحميلات + حفظها في ملف */
object JobStore {
    private val jobs = mutableListOf<Job>()
    private var file: File? = null
    private val lock = Any()

    fun load(ctx: Context) {
        val f = File(ctx.filesDir, "jobs.json")
        file = f
        synchronized(lock) {
            jobs.clear()
            try {
                val a = JSONArray(f.readText())
                for (i in 0 until a.length()) {
                    val j = Job.fromJson(a.getJSONObject(i))
                    if (j.isActive) j.status = St.PAUSED   // اللي كان شغال لما التطبيق اتقفل → Paused
                    jobs.add(j)
                }
            } catch (_: Exception) {
            }
        }
    }

    fun save() {
        val f = file ?: return
        synchronized(lock) {
            val a = JSONArray()
            jobs.sortedBy { it.created }.takeLast(300).forEach { a.put(it.toJson()) }
            try { f.writeText(a.toString()) } catch (_: Exception) {}
        }
    }

    fun all(): List<Job> = synchronized(lock) { jobs.sortedByDescending { it.created } }

    fun get(id: String): Job? = synchronized(lock) { jobs.firstOrNull { it.id == id } }

    /** بيضيف لينك (لو نفس اللينك شغال بالفعل مش بيكرره) */
    fun add(url: String, quality: String): Job? {
        val j = Job(
            id = System.currentTimeMillis().toString() + (100..999).random(),
            url = url, platform = detectPlatform(url) ?: "Other", quality = quality,
            created = System.currentTimeMillis()
        )
        synchronized(lock) {
            if (jobs.any { it.url == url && it.isActive }) return null
            jobs.add(j)
        }
        save()
        return j
    }

    fun remove(id: String) { synchronized(lock) { jobs.removeAll { it.id == id } }; save() }

    fun clearFinished() {
        synchronized(lock) { jobs.removeAll { it.status == St.DONE || it.status == St.FAILED } }
        save()
    }

    fun nextQueued(): Job? = synchronized(lock) {
        jobs.filter { it.status == St.QUEUED }.minByOrNull { it.created }
    }

    fun hasQueued(): Boolean = synchronized(lock) { jobs.any { it.status == St.QUEUED } }
}

private val PLATFORMS = listOf(
    "YouTube" to Regex("(youtube\\.com|youtu\\.be)", RegexOption.IGNORE_CASE),
    "Facebook" to Regex("(facebook\\.com|fb\\.watch|fb\\.com)", RegexOption.IGNORE_CASE),
    "TikTok" to Regex("(tiktok\\.com)", RegexOption.IGNORE_CASE),
    "Instagram" to Regex("(instagram\\.com)", RegexOption.IGNORE_CASE),
    "X" to Regex("(twitter\\.com|x\\.com)", RegexOption.IGNORE_CASE),
    "Vimeo" to Regex("(vimeo\\.com)", RegexOption.IGNORE_CASE),
    "Twitch" to Regex("(twitch\\.tv)", RegexOption.IGNORE_CASE),
    "Dailymotion" to Regex("(dailymotion\\.com|dai\\.ly)", RegexOption.IGNORE_CASE),
)
private val URL_RE = Regex("https?://[^\\s<>\"']+", RegexOption.IGNORE_CASE)

fun detectPlatform(url: String): String? = PLATFORMS.firstOrNull { it.second.containsMatchIn(url) }?.first

/** بيطلع كل اللينكات من أي نص (زي اللي بيجي من Share في تيك توك: "شوف الفيديو ده https://...") */
fun extractUrls(text: String?): List<String> =
    URL_RE.findAll(text ?: "").map { it.value.trimEnd(')', '.', ',', ';', ']') }.distinct().toList()

/** رسالة خطأ مفهومة */
fun friendlyError(msg: String?): String {
    val m = (msg ?: "").lowercase()
    return when {
        listOf("login", "log in", "cookies", "sign in", "registered users").any { it in m } ->
            "الفيديو محتاج تسجيل دخول — حمّله من برنامج الكمبيوتر بالكوكيز"
        "private" in m -> "الفيديو خاص (Private)"
        listOf("unavailable", "removed", "not available", "deleted").any { it in m } -> "الفيديو مش متاح أو اتمسح"
        "unsupported url" in m -> "اللينك مش لينك فيديو — افتح الفيديو نفسه واعمل Share"
        "403" in m || "forbidden" in m -> "المنصة رفضت (403) — التطبيق بيحدّث محرك التحميل لوحده، جرّب Retry بعد شوية"
        "429" in m || "too many" in m -> "المنصة حاجبة مؤقتاً — جرّب بعد شوية"
        "unable to resolve host" in m || "network" in m -> "مفيش نت"
        else -> (msg ?: "خطأ غير معروف").trim().lines().lastOrNull { it.isNotBlank() }?.take(180) ?: "خطأ غير معروف"
    }
}
