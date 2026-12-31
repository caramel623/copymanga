package top.fumiama.copymanga.activity

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import top.fumiama.copymanga.R
import top.fumiama.copymanga.databinding.ActivityMangaDownloadBinding
import top.fumiama.copymanga.manga.MangaApiClient
import top.fumiama.copymanga.manga.MangaChapter
import top.fumiama.copymanga.service.DownloadService
import top.fumiama.copymanga.tool.DlRecordStore
import top.fumiama.copymanga.tool.DownloadCheckpointStore
import top.fumiama.copymanga.tool.DownloadTools
import top.fumiama.copymanga.tool.InsetsTools
import top.fumiama.copymanga.tool.PropertiesTools
import top.fumiama.copymanga.tool.Resolution
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class MangaDownloadActivity : Activity() {
    private lateinit var binding: ActivityMangaDownloadBinding
    private val api by lazy { MangaApiClient(this) }
    private val pathWord by lazy { intent.getStringExtra(EXTRA_PATH_WORD).orEmpty() }
    private val comicName by lazy { intent.getStringExtra(EXTRA_COMIC_NAME).orEmpty() }
    private val groupPath by lazy { intent.getStringExtra(EXTRA_GROUP)?.takeIf { it.isNotBlank() } ?: "default" }
    private val groupName by lazy { intent.getStringExtra(EXTRA_GROUP_NAME).orEmpty().ifBlank { groupPath } }
    private val checkpointStore by lazy { DownloadCheckpointStore(File(filesDir, "download-checkpoints")) }
    private val recordStore by lazy { DlRecordStore(filesDir) }
    private val resolution = Resolution(Regex("c\\d+x\\."))

    private var chapters: List<MangaChapter> = emptyList()
    private val selected = linkedSetOf<String>()
    private val downloaded = mutableSetOf<String>()
    private val chapterViews = mutableMapOf<String, TextView>()
    @Volatile private var running = false
    @Volatile private var exit = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMangaDownloadBinding.inflate(layoutInflater)
        setContentView(binding.root)
        InsetsTools.applySystemBars(binding.root)
        binding.downloadBack.setOnClickListener { finish() }
        binding.downloadSelectAll.setOnClickListener { toggleSelectAll() }
        binding.downloadStart.setOnClickListener { if (running) pauseDownload() else startDownload() }
        binding.downloadMeta.text = "$comicName ・ $groupName"
        loadChapters()
    }

    private fun loadChapters() {
        binding.downloadStatus.text = "載入章節中…"
        binding.downloadChapters.removeAllViews()
        Thread {
            runCatching { checkpointStore.sweepInvalid() }
            val result = runCatching { api.chapterListAll(pathWord, groupPath) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess { list ->
                    chapters = list
                    selected.clear()
                    downloaded.clear()
                    chapterViews.clear()
                    val pending = runCatching { checkpointStore.pendingForComic(comicName) }.getOrDefault(emptyList())
                        .filter { it.hash in list.map(MangaChapter::uuid).toSet() }
                    list.forEach { chapter ->
                        if (recordStore.contains(comicName, chapter.name)) downloaded += chapter.uuid
                    }
                    pending.forEach { selected += it.hash }
                    renderChapters()
                    binding.downloadStatus.text = when {
                        list.isEmpty() -> "此分組沒有章節"
                        pending.isNotEmpty() -> "發現 ${pending.size} 個未完成下載，已自動選取"
                        else -> "共 ${list.size} 章；點擊選取，長按已下載可開啟閱讀"
                    }
                    updateProgressText()
                }.onFailure {
                    binding.downloadStatus.text = "章節載入失敗：${it.message ?: "未知錯誤"}"
                }
            }
        }.start()
    }

    private fun renderChapters() {
        binding.downloadChapters.removeAllViews()
        val perRow = 3
        var row: LinearLayout? = null
        chapters.forEachIndexed { index, chapter ->
            if (index % perRow == 0) {
                row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(8) }
                }
                binding.downloadChapters.addView(row)
            }
            val button = TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                    marginEnd = if (index % perRow == perRow - 1) 0 else dp(8)
                }
                gravity = Gravity.CENTER
                textSize = 13f
                maxLines = 2
                isClickable = true
                setOnClickListener { toggleChapter(chapter.uuid) }
                setOnLongClickListener {
                    val zip = localZip(chapter.name)
                    if (zip.isFile) {
                        startActivity(
                            Intent(this@MangaDownloadActivity, MangaReaderActivity::class.java)
                                .putExtra(MangaReaderActivity.EXTRA_ZIP_PATH, zip.absolutePath)
                                .putExtra(MangaReaderActivity.EXTRA_COMIC_NAME, comicName)
                                .putExtra(MangaReaderActivity.EXTRA_CHAPTER_NAME, chapter.name)
                        )
                    } else {
                        Toast.makeText(this@MangaDownloadActivity, "尚未下載此章節", Toast.LENGTH_SHORT).show()
                    }
                    true
                }
            }
            chapterViews[chapter.uuid] = button
            styleChapter(chapter)
            row?.addView(button)
        }
    }

    private fun styleChapter(chapter: MangaChapter) {
        val button = chapterViews[chapter.uuid] ?: return
        val isSelected = chapter.uuid in selected
        val isDownloaded = chapter.uuid in downloaded
        button.text = buildString {
            if (isDownloaded) append("✓ ")
            append(chapter.name)
        }
        when {
            isSelected -> {
                button.setBackgroundResource(R.drawable.bg_accent)
                button.setTextColor(getColor(android.R.color.white))
            }
            isDownloaded -> {
                button.setBackgroundResource(R.drawable.bg_surface)
                button.setTextColor(getColor(R.color.muted))
            }
            else -> {
                button.setBackgroundResource(R.drawable.bg_surface)
                button.setTextColor(getColor(R.color.text))
            }
        }
    }

    private fun toggleChapter(uuid: String) {
        if (running) return
        if (!selected.add(uuid)) selected.remove(uuid)
        chapters.firstOrNull { it.uuid == uuid }?.let(::styleChapter)
        updateProgressText()
    }

    private fun toggleSelectAll() {
        if (running) return
        if (selected.size >= chapters.size) selected.clear() else selected.addAll(chapters.map { it.uuid })
        chapters.forEach(::styleChapter)
        updateProgressText()
    }

    private fun updateProgressText() {
        binding.downloadSelectAll.text = if (chapters.isNotEmpty() && selected.size >= chapters.size) "清除全選" else "全選"
        binding.downloadStart.text = if (running) "暫停下載" else "開始下載"
        val pending = selected.size
        val downloadedCount = downloaded.size
        binding.downloadProgress.text = "已選 $pending 章・已下載 $downloadedCount/${chapters.size}"
    }

    private fun startDownload() {
        if (selected.isEmpty()) {
            Toast.makeText(this, "請先選擇章節", Toast.LENGTH_SHORT).show()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATION)
        }
        running = true
        exit = false
        updateProgressText()
        DownloadService.timeoutListener = {
            exit = true
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                running = false
                updateProgressText()
                binding.downloadStatus.text = "前景服務已達時限，下載已暫停，進度已保留"
                Toast.makeText(this, "下載已暫停，進度已保留", Toast.LENGTH_LONG).show()
            }
        }
        DownloadService.start(this, "正在下載：$comicName", "準備下載…")
        val target = chapters.filter { it.uuid in selected }
        Thread {
            var allOk = true
            try {
                target.forEachIndexed { index, chapter ->
                    if (exit) return@forEachIndexed
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        binding.downloadStatus.text = "第 ${index + 1}/${target.size} 章：${chapter.name}"
                    }
                    if (!downloadChapter(chapter, index, target.size)) {
                        allOk = false
                        if (exit) return@forEachIndexed
                    }
                }
            } finally {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        val paused = exit
                        running = false
                        updateProgressText()
                        binding.downloadStatus.text = when {
                            paused -> "已暫停下載，進度已保留"
                            allOk -> "下載完成"
                            else -> "下載中斷，已保留進度，可再按開始下載續傳"
                        }
                        Toast.makeText(
                            this,
                            if (allOk && !paused) "下載完成" else if (paused) "已暫停下載" else "部分章節下載失敗",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    DownloadService.timeoutListener = null
                    DownloadService.stop(this)
                }
            }
        }.start()
    }

    private fun pauseDownload() {
        exit = true
        binding.downloadStatus.text = "正在暫停…"
        binding.downloadStart.text = "開始下載"
        DownloadService.stop(this)
    }

    private fun downloadChapter(chapter: MangaChapter, chapterIndex: Int, totalChapters: Int): Boolean {
        val detail = runCatching { api.chapter(pathWord, chapter.uuid) }.getOrElse { error ->
            uiStatus("章節 ${chapter.name} 讀取失敗：${error.message ?: "未知錯誤"}")
            return false
        }
        val urls = detail.contents
        if (urls.isEmpty()) {
            uiStatus("章節 ${chapter.name} 沒有可下載的圖片")
            return false
        }
        val hash = chapter.uuid
        val outputName = safeName("$comicName-${chapter.name}")
        val compressZip = settings().let { it["compressZip"] != "false" }
        val checkpoint = checkpointStore.prepareDownload(hash, comicName, outputName, urls.toTypedArray(), compressZip)
        val quality = settings()["quality"].toIntOrNull() ?: 1500
        val rootDir = File(getExternalFilesDir(""), safeName(comicName))
        val downloader = DownloadTools()
        for (i in urls.indices) {
            if (exit) return false
            val staged = checkpointStore.stageImage(hash, i)
            val alreadyDone = checkpoint.completed.getOrNull(i) == true && staged.isFile && staged.length() > 0
            if (!alreadyDone) {
                var ok = false
                var attempts = 0
                while (!ok && attempts < 3 && !exit) {
                    attempts++
                    val candidates = linkedSetOf(urls[i], resolution.wrap(urls[i], quality))
                    ok = candidates.any { candidate ->
                        if (exit) return@any false
                        val bytes = runCatching {
                            downloader.getHttpContent(candidate, REFERER, UA, null)
                        }.getOrNull() ?: return@any false
                        if (bytes.isEmpty()) return@any false
                        val part = File(staged.parentFile, "${staged.name}.part")
                        part.writeBytes(bytes)
                        if (staged.exists()) staged.delete()
                        part.renameTo(staged) || run {
                            part.copyTo(staged, overwrite = true)
                            part.delete()
                            staged.isFile && staged.length() == bytes.size.toLong()
                        }
                    }
                    if (!ok && !exit) Thread.sleep(2000)
                }
                if (!ok) {
                    uiStatus("章節 ${chapter.name} 第 ${i + 1} 張圖片下載失敗")
                    return false
                }
                checkpointStore.markCompleted(checkpoint, i)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                binding.downloadProgress.text = "第 ${chapterIndex + 1}/${totalChapters} 章 ${chapter.name}・圖片 ${i + 1}/${urls.size}"
                DownloadService.update(
                    this,
                    "正在下載：$comicName",
                    "${chapter.name} 第 ${i + 1}/${urls.size} 張",
                    i + 1,
                    urls.size
                )
            }
        }
        if (exit) return false
        val staged = (0 until urls.size).map { checkpointStore.stageImage(hash, it) }
        val completed = if (compressZip) {
            finalizeZip(File(rootDir, "$outputName.zip"), staged)
        } else {
            finalizeFolder(File(rootDir, outputName), staged)
        }
        if (!completed) {
            uiStatus("章節 ${chapter.name} 封裝失敗")
            return false
        }
        recordStore.add(comicName, chapter.name)
        checkpointStore.clear(hash)
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            downloaded += chapter.uuid
            selected -= chapter.uuid
            styleChapter(chapter)
            updateProgressText()
        }
        return true
    }

    private fun finalizeZip(target: File, images: List<File>): Boolean = runCatching {
        if (images.any { !it.isFile || it.length() <= 0 }) return false
        target.parentFile?.mkdirs()
        val part = File(target.parentFile, "${target.name}.part")
        if (part.exists()) part.delete()
        ZipOutputStream(part.outputStream().buffered()).use { zip ->
            images.forEachIndexed { index, image ->
                zip.putNextEntry(ZipEntry("%03d.JPG".format(index + 1)))
                image.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        if (target.exists()) target.delete()
        part.renameTo(target)
    }.getOrDefault(false)

    private fun finalizeFolder(target: File, images: List<File>): Boolean = runCatching {
        if (images.any { !it.isFile || it.length() <= 0 }) return false
        target.mkdirs()
        images.forEachIndexed { index, image ->
            val final = File(target, "%03d.JPG".format(index + 1))
            val part = File(target, "${final.name}.part")
            image.copyTo(part, overwrite = true)
            if (final.exists()) final.delete()
            if (!part.renameTo(final)) return false
        }
        true
    }.getOrDefault(false)

    private fun localZip(chapterName: String): File {
        val outputName = safeName("$comicName-$chapterName")
        return File(File(getExternalFilesDir(""), safeName(comicName)), "$outputName.zip")
    }

    private fun settings() = PropertiesTools(File("$filesDir/settings.properties"))

    private fun safeName(value: String): String =
        value.replace(Regex("[\\\\/:*?\"<>|]"), "_").trimStart('.').ifBlank { "_" }

    private fun uiStatus(message: String) {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) binding.downloadStatus.text = message
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    override fun onDestroy() {
        DownloadService.timeoutListener = null
        if (running) {
            exit = true
            DownloadService.stop(this)
        }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_PATH_WORD = "path_word"
        const val EXTRA_COMIC_NAME = "comic_name"
        const val EXTRA_GROUP = "group"
        const val EXTRA_GROUP_NAME = "group_name"
        private const val REQUEST_NOTIFICATION = 101
        private const val REFERER = "https://www.mangacopy.com/"
        private const val UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/86.0.4240.75 Safari/537.36 Edg/86.0.622.38"
    }
}
