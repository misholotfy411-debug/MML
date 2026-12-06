package com.mml.downloader

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast

/**
 * الشاشة الرئيسية — نفس هوية برنامج الكمبيوتر (كحلي + بنفسجي):
 * لصق اللينك / Share من أي تطبيق ← كروت التحميلات بالتقدم والحالة والأزرار.
 */
class MainActivity : Activity() {

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var list: LinearLayout
    private lateinit var input: EditText
    private lateinit var quality: Spinner
    private lateinit var banner: LinearLayout
    private lateinit var bannerText: TextView
    private lateinit var bannerBtn: Button
    private var mandatoryDialog: AlertDialog? = null
    private var lastSnapshot = ""

    private val qualities = listOf("best" to "أفضل جودة", "1080" to "1080p", "720" to "720p", "480" to "480p", "audio" to "صوت MP3")

    // ألوان الهوية
    private val cBg = Color.parseColor("#0A0D1F")
    private val cCard = Color.parseColor("#161D4A")
    private val cLine = Color.parseColor("#2B3474")
    private val cText = Color.parseColor("#E9ECFF")
    private val cMuted = Color.parseColor("#8A93C7")
    private val cPurple = Color.parseColor("#7B4DFF")
    private val cBlue = Color.parseColor("#3D8BFF")
    private val cGreen = Color.parseColor("#22C55E")
    private val cOrange = Color.parseColor("#F59E0B")
    private val cRed = Color.parseColor("#EF4444")

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, stroke: Int = cLine, radius: Int = 14) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat(); setStroke(dp(1), stroke)
    }

    private fun text(s: String, size: Float = 14f, color: Int = cText, bold: Boolean = false) = TextView(this).apply {
        text = s; textSize = size; setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        textDirection = View.TEXT_DIRECTION_FIRST_STRONG
    }

    private fun button(label: String, primary: Boolean = false, onClick: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; textSize = 13f
        setTextColor(Color.WHITE)
        background = if (primary) GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(cPurple, cBlue)).apply { cornerRadius = dp(10).toFloat() }
        else rounded(Color.TRANSPARENT, cLine, 10)
        minHeight = dp(40); minimumHeight = dp(40)
        setPadding(dp(14), 0, dp(14), 0)
        setOnClickListener { onClick() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(cBg)
            setPadding(dp(16), dp(18), dp(16), dp(8))
        }

        // ----- الهيدر
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val logo = text("M", 18f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(cPurple, cBlue)).apply { cornerRadius = dp(10).toFloat() }
        }
        header.addView(logo, LinearLayout.LayoutParams(dp(38), dp(38)))
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(12), 0) }
        titles.addView(text("MML Downloader", 18f, cText, true))
        titles.addView(text("Download. Detect. Protect. · v${BuildConfig.VERSION_NAME}", 11f, cMuted))
        header.addView(titles, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        header.addView(button("مسح المنتهي") { JobStore.clearFinished(); refresh(true) })
        root.addView(header)

        // ----- بانر التحديث
        banner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = rounded(Color.parseColor("#2A1F66"), Color.parseColor("#7B4DFF"), 12)
            setPadding(dp(12), dp(10), dp(12), dp(10)); visibility = View.GONE
        }
        bannerText = text("", 13f)
        banner.addView(bannerText, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        bannerBtn = button("ثبّت التحديث", true) { Updater.install(this) }
        banner.addView(bannerBtn)
        root.addView(banner, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(12) })

        // ----- خانة اللينك
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = rounded(cCard)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        input = EditText(this).apply {
            hint = "الصق لينك الفيديو هنا (أو Share من تيك توك/فيسبوك/يوتيوب)"
            setHintTextColor(cMuted); setTextColor(cText); textSize = 14f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_VARIATION_URI
            minLines = 2; maxLines = 4
            background = rounded(Color.parseColor("#0E1230"), cLine, 10)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            textDirection = View.TEXT_DIRECTION_LTR
        }
        box.addView(input)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(10), 0, 0) }
        quality = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, qualities.map { it.second })
            val saved = getSharedPreferences("mml", android.content.Context.MODE_PRIVATE).getString("quality", "best")
            setSelection(qualities.indexOfFirst { it.first == saved }.coerceAtLeast(0))
        }
        row.addView(quality, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        row.addView(button("لصق") { pasteAndAdd() })
        row.addView(View(this), LinearLayout.LayoutParams(dp(8), 1))
        row.addView(button("⬇ تحميل", true) { addFrom(input.text.toString(), true) })
        box.addView(row)
        root.addView(box, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(12) })

        // ----- قائمة التحميلات
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(4), 0, dp(24)) }
        val scroll = ScrollView(this).apply { addView(list) }
        root.addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = dp(12) })

        setContentView(root)

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        handleShare(intent)
        Updater.check(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    override fun onResume() {
        super.onResume()
        tick.run()
        if (JobStore.hasQueued()) DownloadService.start(this)
    }

    override fun onPause() {
        super.onPause()
        ui.removeCallbacks(tick)
    }

    private val tick = object : Runnable {
        override fun run() {
            refresh(false)
            updateBanner()
            ui.removeCallbacks(this)
            ui.postDelayed(this, 1000)
        }
    }

    /** Share من أي تطبيق → يتحمّل علطول */
    private fun handleShare(i: Intent?) {
        if (i?.action == Intent.ACTION_SEND) {
            val t = i.getStringExtra(Intent.EXTRA_TEXT) ?: return
            addFrom(t, false)
            i.action = null
        }
    }

    private fun selectedQuality(): String {
        val q = qualities[quality.selectedItemPosition.coerceIn(0, qualities.size - 1)].first
        getSharedPreferences("mml", android.content.Context.MODE_PRIVATE).edit().putString("quality", q).apply()
        return q
    }

    private fun addFrom(t: String, clearInput: Boolean) {
        val urls = extractUrls(t)
        if (urls.isEmpty()) { toast("مفيش لينك في النص ده"); return }
        val q = selectedQuality()
        var n = 0
        urls.forEach { if (JobStore.add(it, q) != null) n++ }
        if (n > 0) {
            toast("اتضاف $n للتحميل"); DownloadService.start(this)
            if (clearInput) input.setText("")
        } else toast("اللينك ده بيتحمّل بالفعل")
        refresh(true)
    }

    private fun pasteAndAdd() {
        val cb = getSystemService(ClipboardManager::class.java)
        val t = cb.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString() ?: ""
        addFrom(t, false)
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    // ----- بانر التحديث + التحديث الإجباري
    private fun updateBanner() {
        when (Updater.state) {
            "ready" -> {
                banner.visibility = View.VISIBLE
                bannerBtn.visibility = View.VISIBLE
                bannerText.text = "نسخة جديدة v${Updater.latestName} جاهزة" + (if (Updater.notes.isNotBlank()) " — ${Updater.notes}" else "")
                if (Updater.mandatory && mandatoryDialog == null) {
                    mandatoryDialog = AlertDialog.Builder(this)
                        .setTitle("تحديث إجباري v${Updater.latestName}")
                        .setMessage((Updater.notes.ifBlank { "لازم تثبّت النسخة الجديدة عشان تكمّل." }) + "\n\nاضغط ثبّت.")
                        .setCancelable(false)
                        .setPositiveButton("ثبّت التحديث", null)
                        .create().also { d ->
                            d.setOnShowListener {
                                d.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener { Updater.install(this) }
                            }
                            d.show()
                        }
                }
            }
            "downloading" -> {
                banner.visibility = View.VISIBLE; bannerBtn.visibility = View.GONE
                bannerText.text = "بينزّل تحديث جديد v${Updater.latestName}..."
            }
            else -> banner.visibility = View.GONE
        }
    }

    // ----- الكروت
    private fun refresh(force: Boolean) {
        val jobs = JobStore.all()
        val snap = jobs.joinToString("|") { "${it.id}:${it.status}:${it.progress.toInt()}:${it.title.hashCode()}" } + App.engineReady
        if (!force && snap == lastSnapshot) return
        lastSnapshot = snap
        list.removeAllViews()
        if (!App.engineReady && App.engineError == null) {
            list.addView(text("بيجهّز محرك التحميل (أول مرة بس)...", 13f, cMuted).apply { setPadding(dp(4), dp(8), dp(4), dp(8)) })
        }
        if (jobs.isEmpty()) {
            list.addView(text("مفيش تحميلات لسه.\n\nمن تيك توك أو فيسبوك أو يوتيوب: اضغط Share ← MML Downloader\nأو انسخ اللينك واضغط «لصق».", 14f, cMuted).apply {
                gravity = Gravity.CENTER; setPadding(dp(8), dp(40), dp(8), dp(8))
            })
            return
        }
        jobs.forEach { list.addView(card(it)) }
    }

    private fun statusOf(j: Job): Pair<String, Int> = when (j.status) {
        St.QUEUED -> "في الطابور" to cMuted
        St.FETCHING -> "بيجيب بيانات الفيديو..." to cBlue
        St.DOWNLOADING -> "بيحمّل ${j.progress.toInt()}%" + (if (j.eta > 0) " · باقي ${j.eta} ث" else "") to cBlue
        St.PROCESSING -> "بيجهّز الملف..." to cBlue
        St.PAUSED -> "متوقف مؤقتاً" to cOrange
        St.DONE -> "✔ اتحمّل" to cGreen
        else -> "✖ فشل: ${j.error}" to cRed
    }

    private fun card(j: Job): View {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = rounded(cCard)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        c.layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(10) }
        c.addView(text(j.title, 14f, cText, true).apply { maxLines = 2 })
        c.addView(text(j.platform + (if (j.uploader.isNotBlank()) " · ${j.uploader}" else ""), 12f, cMuted).apply { setPadding(0, dp(3), 0, 0) })

        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = if (j.status == St.DONE) 100 else j.progress.toInt()
            isIndeterminate = j.status == St.FETCHING || j.status == St.PROCESSING || j.status == St.QUEUED
            val col = when (j.status) { St.DONE -> cGreen; St.PAUSED -> cOrange; St.FAILED -> cRed; else -> cPurple }
            progressTintList = android.content.res.ColorStateList.valueOf(col)
            indeterminateTintList = android.content.res.ColorStateList.valueOf(col)
        }
        c.addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, dp(10)).apply { topMargin = dp(8) })
        val (st, col) = statusOf(j)
        c.addView(text(st, 12f, col).apply { setPadding(0, dp(4), 0, dp(6)) })

        val btns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun add(label: String, primary: Boolean = false, f: () -> Unit) {
            btns.addView(button(label, primary, f), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(6) })
        }
        when (j.status) {
            St.QUEUED, St.FETCHING, St.DOWNLOADING, St.PROCESSING -> {
                add("إيقاف") { DownloadService.stop(j, "pause"); refresh(true) }
                add("مسح") { DownloadService.stop(j, "remove"); refresh(true) }
            }
            St.PAUSED -> {
                add("استكمال", true) { j.status = St.QUEUED; JobStore.save(); DownloadService.start(this); refresh(true) }
                add("مسح") { JobStore.remove(j.id); refresh(true) }
            }
            St.FAILED -> {
                add("إعادة", true) { j.status = St.QUEUED; j.error = ""; JobStore.save(); DownloadService.start(this); refresh(true) }
                add("مسح") { JobStore.remove(j.id); refresh(true) }
            }
            St.DONE -> {
                add("تشغيل", true) { openFile(j) }
                add("مشاركة") { shareFile(j) }
                add("مسح") { JobStore.remove(j.id); refresh(true) }
            }
        }
        add("نسخ اللينك") {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("link", j.url))
            toast("اتنسخ")
        }
        val hs = android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(btns) }
        c.addView(hs)
        return c
    }

    private fun openFile(j: Job) {
        if (j.fileUri.isBlank()) return
        try {
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(j.fileUri), if (j.quality == "audio") "audio/*" else "video/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (e: Exception) { toast("مفيش تطبيق يشغّل الملف") }
    }

    /** مشاركة الفيديو (مثلاً عشان ترفعه على Rights Manager من الموبايل) */
    private fun shareFile(j: Job) {
        if (j.fileUri.isBlank()) return
        val i = Intent(Intent.ACTION_SEND).setType(if (j.quality == "audio") "audio/*" else "video/*")
            .putExtra(Intent.EXTRA_STREAM, Uri.parse(j.fileUri))
            .putExtra(Intent.EXTRA_TEXT, "${j.url}\nSHA-256: ${j.sha256}")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(i, "مشاركة الفيديو"))
    }
}
