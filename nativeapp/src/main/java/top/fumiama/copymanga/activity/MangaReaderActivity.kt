package top.fumiama.copymanga.activity

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import android.graphics.BitmapFactory
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import top.fumiama.copymanga.R
import top.fumiama.copymanga.databinding.ActivityMangaReaderBinding
import top.fumiama.copymanga.manga.MangaApiClient
import top.fumiama.copymanga.manga.MangaChapter
import top.fumiama.copymanga.tool.MangaReadingRecord
import top.fumiama.copymanga.tool.MangaReadingStore
import top.fumiama.copymanga.tool.PropertiesTools
import top.fumiama.copymanga.tool.Resolution
import top.fumiama.copymanga.view.ScaleImageView
import java.io.File

class MangaReaderActivity : Activity() {
    private lateinit var binding: ActivityMangaReaderBinding
    private val api by lazy { MangaApiClient(this) }
    private val store by lazy { MangaReadingStore(this) }
    private val pathWord by lazy { intent.getStringExtra(EXTRA_PATH_WORD).orEmpty() }
    private val comicName by lazy { intent.getStringExtra(EXTRA_COMIC_NAME).orEmpty() }
    private val cover by lazy { intent.getStringExtra(EXTRA_COVER).orEmpty() }
    private val comicUpdatedAt by lazy { intent.getStringExtra(EXTRA_COMIC_UPDATED).orEmpty() }
    private lateinit var properties: PropertiesTools
    private val resolution = Resolution(Regex("c\\d+x\\."))

    private var r2l = false
    private var vertical = false
    private var volTurn = false
    private var quality = 1500
    private var preload = 3
    private var retryCount = 1
    private var useCache = true

    private var pages: List<String> = emptyList()
    private var currentPage = 0
    private var chapter: MangaChapter? = null
    private var requestedUuid = ""
    private var loadToken = 0
    private var barsVisible = false
    private var localZip: java.util.zip.ZipFile? = null
    private var localEntries: List<String> = emptyList()
    private var localChapterName = ""

    private fun pageCount(): Int = if (localZip != null) localEntries.size else pages.size

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMangaReaderBinding.inflate(layoutInflater)
        setContentView(binding.root)
        properties = PropertiesTools(File("$filesDir/settings.properties"))
        if (properties["mangaAvoidBars"] == "false") {
            binding.root.setPadding(0, 0, 0, 0)
            window.decorView.systemUiVisibility = top.fumiama.copymanga.tool.InsetsTools.immersiveSystemUiFlags()
        } else {
            top.fumiama.copymanga.tool.InsetsTools.applySystemBars(binding.root)
        }
        r2l = properties["r2l"] != "false"
        vertical = properties["vertical"] == "true"
        volTurn = properties["volturn"] == "true"
        quality = properties["quality"].toIntOrNull() ?: 1500
        preload = (properties["preload"].toIntOrNull() ?: 3).coerceIn(1, 5)
        retryCount = (properties["retry"].toIntOrNull() ?: 1).coerceIn(0, 3)
        useCache = properties["cache"] != "false"

        binding.readerPager.orientation = if (vertical) ViewPager2.ORIENTATION_VERTICAL else ViewPager2.ORIENTATION_HORIZONTAL
        binding.readerPager.offscreenPageLimit = preload
        binding.readerPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                if (vertical) return
                val source = sourceIndexForDisplay(position)
                if (source != currentPage) {
                    currentPage = source
                    updateChrome()
                    saveProgress()
                }
            }
        })
        binding.readerContinuous.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState != RecyclerView.SCROLL_STATE_IDLE || !vertical) return
                val position = (recyclerView.layoutManager as? LinearLayoutManager)
                    ?.findFirstVisibleItemPosition() ?: return
                if (position in 0 until pageCount() && position != currentPage) {
                    currentPage = position
                    updateChrome()
                    saveProgress()
                }
            }
        })
        binding.readerBack.setOnClickListener { finish() }
        binding.readerRetry.setOnClickListener { if (requestedUuid.isNotBlank()) loadChapter(requestedUuid) }
        binding.readerPrevChapter.setOnClickListener { openAdjacent(chapter?.prev, true) }
        binding.readerNextChapter.setOnClickListener { openAdjacent(chapter?.next, false) }

        val zipPath = intent.getStringExtra(EXTRA_ZIP_PATH).orEmpty()
        if (zipPath.isNotBlank()) {
            openLocalZip(zipPath)
            return
        }
        requestedUuid = normalizeUuid(intent.getStringExtra(EXTRA_CHAPTER_UUID))
        if (pathWord.isBlank() || requestedUuid.isBlank()) {
            showError("缺少章節資訊")
            return
        }
        loadChapter(requestedUuid, intent.getIntExtra(EXTRA_START_PAGE, 0))
    }

    private fun openLocalZip(zipPath: String) {
        val file = File(zipPath)
        if (!file.isFile) {
            showError("找不到本地下載檔案")
            return
        }
        runCatching {
            localZip?.close()
            localZip = java.util.zip.ZipFile(file)
            localEntries = localZip!!.entries().asSequence()
                .filter { !it.isDirectory }
                .map { it.name }
                .sorted()
                .toList()
        }.onFailure {
            showError("讀取 ZIP 失敗：${it.message ?: "格式錯誤"}")
            return
        }
        if (localEntries.isEmpty()) {
            showError("ZIP 內沒有圖片")
            return
        }
        localChapterName = intent.getStringExtra(EXTRA_CHAPTER_NAME).orEmpty()
        bindPages(intent.getIntExtra(EXTRA_START_PAGE, 0))
        binding.readerLoadingBox.visibility = View.GONE
    }

    private fun loadChapter(uuid: String, targetPage: Int = 0) {
        if (pathWord.isBlank() || uuid.isBlank()) return
        requestedUuid = uuid
        val token = ++loadToken
        showLoading("載入章節中…")
        Thread {
            val result = runCatching { api.chapter(pathWord, uuid) }
            runOnUiThread {
                if (isFinishing || isDestroyed || token != loadToken) return@runOnUiThread
                result.onSuccess { detail ->
                    chapter = detail.chapter
                    pages = detail.contents
                    if (pages.isEmpty()) {
                        showError("此章節沒有可顯示的圖片（可能需要登入或權限）")
                        return@onSuccess
                    }
                    currentPage = if (targetPage < 0) pages.lastIndex else targetPage.coerceIn(0, pages.lastIndex)
                    bindPages(currentPage)
                    binding.readerLoadingBox.visibility = View.GONE
                    saveProgress()
                }.onFailure { showError(it.message ?: "章節載入失敗") }
            }
        }.start()
    }

    private fun showLoading(message: String) {
        binding.readerLoadingBox.visibility = View.VISIBLE
        binding.readerProgress.visibility = View.VISIBLE
        binding.readerRetry.visibility = View.GONE
        binding.readerStatus.text = message
        binding.readerPager.visibility = View.INVISIBLE
        binding.readerContinuous.visibility = View.GONE
    }

    private fun showError(message: String) {
        binding.readerLoadingBox.visibility = View.VISIBLE
        binding.readerProgress.visibility = View.GONE
        binding.readerStatus.text = message
        binding.readerRetry.visibility = View.VISIBLE
        binding.readerPager.visibility = View.INVISIBLE
        binding.readerContinuous.visibility = View.GONE
    }

    private fun bindPages(targetPage: Int) {
        val count = pageCount()
        if (count == 0) return
        if (vertical) {
            binding.readerPager.visibility = View.GONE
            binding.readerContinuous.visibility = View.VISIBLE
            val manager = LinearLayoutManager(this)
            binding.readerContinuous.layoutManager = manager
            binding.readerContinuous.adapter = ContinuousAdapter()
            currentPage = targetPage.coerceIn(0, count - 1)
            manager.scrollToPositionWithOffset(currentPage, 0)
            updateChrome()
        } else {
            binding.readerContinuous.visibility = View.GONE
            binding.readerPager.visibility = View.VISIBLE
            binding.readerPager.adapter = PageAdapter()
            setPage(targetPage, save = false)
        }
    }

    private fun setPage(sourcePage: Int, save: Boolean = true) {
        val count = pageCount()
        if (count <= 0) return
        currentPage = sourcePage.coerceIn(0, count - 1)
        if (vertical) {
            (binding.readerContinuous.layoutManager as? LinearLayoutManager)
                ?.scrollToPositionWithOffset(currentPage, 0)
        } else {
            binding.readerPager.setCurrentItem(displayIndexForSource(currentPage), false)
        }
        updateChrome()
        if (save) saveProgress()
    }

    private fun sourceIndexForDisplay(displayPosition: Int): Int {
        val count = pageCount()
        return if (r2l && !vertical) count - 1 - displayPosition else displayPosition
    }

    private fun displayIndexForSource(sourcePage: Int): Int {
        val count = pageCount()
        return if (r2l && !vertical) count - 1 - sourcePage else sourcePage
    }

    private fun updateChrome() {
        val name = chapter?.name ?: localChapterName
        binding.readerTitle.text = listOf(comicName, name).filter { it.isNotBlank() }.joinToString(" - ").ifBlank { "閱讀器" }
        binding.readerChapterName.text = name
        binding.readerPageInfo.text = if (pageCount() == 0) "" else "${currentPage + 1}/${pageCount()}"
        styleChapterButton(binding.readerPrevChapter, localZip == null && chapter?.prev != null)
        styleChapterButton(binding.readerNextChapter, localZip == null && chapter?.next != null)
    }

    private fun styleChapterButton(view: View, enabled: Boolean) {
        view.alpha = if (enabled) 1f else 0.35f
    }

    private fun toggleBars() {
        barsVisible = !barsVisible
        val visibility = if (barsVisible) View.VISIBLE else View.GONE
        binding.readerTopBar.visibility = visibility
        binding.readerBottomBar.visibility = visibility
    }

    private fun movePage(forward: Boolean) {
        val count = pageCount()
        if (count == 0) return
        if (forward) {
            if (currentPage < count - 1) setPage(currentPage + 1)
            else if (localZip != null) Toast.makeText(this, "已經到頭了~", Toast.LENGTH_SHORT).show()
            else openAdjacent(chapter?.next, false)
        } else {
            if (currentPage > 0) setPage(currentPage - 1)
            else if (localZip != null) Toast.makeText(this, "已經到頭了~", Toast.LENGTH_SHORT).show()
            else openAdjacent(chapter?.prev, true)
        }
    }

    private fun openAdjacent(raw: String?, isPrevious: Boolean) {
        if (localZip != null) {
            Toast.makeText(this, "已到章節結尾", Toast.LENGTH_SHORT).show()
            return
        }
        val uuid = normalizeUuid(raw)
        if (uuid.isBlank()) {
            Toast.makeText(this, "已經到頭了~", Toast.LENGTH_SHORT).show()
            return
        }
        loadChapter(uuid, if (isPrevious) -1 else 0)
    }

    private fun normalizeUuid(raw: String?): String {
        val value = raw?.trim().orEmpty()
        if (value.isBlank() || value == "null") return ""
        return value.substringAfterLast('/').substringBefore('?')
    }

    private fun onReaderTap(region: Int) {
        if (region == 1) {
            toggleBars()
            return
        }
        val forward = if (vertical) region == 2 else if (r2l) region == 0 else region == 2
        movePage(forward)
    }

    private fun saveProgress() {
        if (localZip != null) return
        val current = chapter ?: return
        if (pathWord.isBlank() || pages.isEmpty()) return
        runCatching {
            store.save(
                MangaReadingRecord(
                    pathWord = pathWord,
                    comicName = comicName,
                    cover = cover,
                    chapterUuid = current.uuid.ifBlank { requestedUuid },
                    chapterName = current.name,
                    page = currentPage,
                    totalPages = pages.size,
                    updatedAt = System.currentTimeMillis(),
                    comicUpdatedAt = comicUpdatedAt
                )
            )
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (volTurn) {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    movePage(false)
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    movePage(true)
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onPause() {
        super.onPause()
        saveProgress()
    }

    override fun onDestroy() {
        localZip?.let { runCatching { it.close() } }
        localZip = null
        super.onDestroy()
    }

    private inner class PageHolder(val image: ScaleImageView) : RecyclerView.ViewHolder(image)

    private inner class PageAdapter : RecyclerView.Adapter<PageHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder {
            val image = ScaleImageView(this@MangaReaderActivity).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                )
                setBackgroundColor(Color.WHITE)
                contentDescription = "漫畫頁面"
            }
            return PageHolder(image)
        }

        override fun onBindViewHolder(holder: PageHolder, position: Int) {
            val source = sourceIndexForDisplay(position)
            holder.image.onTapRegion = { region -> onReaderTap(region) }
            holder.image.onImageError = {
                Toast.makeText(
                    this@MangaReaderActivity,
                    "圖片載入錯誤，請嘗試重新載入或降低畫質",
                    Toast.LENGTH_SHORT
                ).show()
            }
            if (localZip != null) {
                val entryName = localEntries.getOrNull(source)
                val bitmap = runCatching {
                    val zip = localZip ?: return@runCatching null
                    val entry = zip.getEntry(entryName) ?: return@runCatching null
                    zip.getInputStream(entry).use { android.graphics.BitmapFactory.decodeStream(it) }
                }.getOrNull()
                if (bitmap != null) {
                    holder.image.setImageBitmap(bitmap)
                } else {
                    holder.image.setImageDrawable(null)
                }
                return
            }
            val url = pages.getOrNull(source).orEmpty()
            if (url.isNotBlank()) {
                val imageUrl = resolution.wrap(url, quality)
                val manager = Glide.with(this@MangaReaderActivity)
                var request = manager.load(imageUrl)
                    .diskCacheStrategy(if (useCache) DiskCacheStrategy.AUTOMATIC else DiskCacheStrategy.NONE)
                    .skipMemoryCache(!useCache)
                repeat(retryCount) {
                    request = request.error(
                        manager.load(imageUrl)
                            .diskCacheStrategy(if (useCache) DiskCacheStrategy.AUTOMATIC else DiskCacheStrategy.NONE)
                            .skipMemoryCache(!useCache)
                    )
                }
                request.into(holder.image)
            }
        }

        override fun getItemCount(): Int = pageCount()
    }

    private inner class ContinuousHolder(val image: ScaleImageView) : RecyclerView.ViewHolder(image)

    private inner class ContinuousAdapter : RecyclerView.Adapter<ContinuousHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ContinuousHolder {
            val image = ScaleImageView(this@MangaReaderActivity).apply {
                layoutParams = RecyclerView.LayoutParams(
                    RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT
                )
                adjustViewBounds = true
                setBackgroundColor(Color.WHITE)
                contentDescription = "漫畫頁面"
            }
            return ContinuousHolder(image)
        }

        override fun onBindViewHolder(holder: ContinuousHolder, position: Int) {
            holder.image.onTapRegion = { region -> onReaderTap(region) }
            holder.image.onImageError = {
                Toast.makeText(
                    this@MangaReaderActivity,
                    "圖片載入錯誤，請嘗試重新載入或降低畫質",
                    Toast.LENGTH_SHORT
                ).show()
            }
            if (localZip != null) {
                val entryName = localEntries.getOrNull(position)
                val bitmap = runCatching {
                    val zip = localZip ?: return@runCatching null
                    val entry = zip.getEntry(entryName) ?: return@runCatching null
                    zip.getInputStream(entry).use { BitmapFactory.decodeStream(it) }
                }.getOrNull()
                holder.image.setImageBitmap(bitmap)
                return
            }
            val url = pages.getOrNull(position).orEmpty()
            if (url.isBlank()) return
            val imageUrl = resolution.wrap(url, quality)
            val manager = Glide.with(this@MangaReaderActivity)
            var request = manager.load(imageUrl)
                .diskCacheStrategy(if (useCache) DiskCacheStrategy.AUTOMATIC else DiskCacheStrategy.NONE)
                .skipMemoryCache(!useCache)
            repeat(retryCount) {
                request = request.error(
                    manager.load(imageUrl)
                        .diskCacheStrategy(if (useCache) DiskCacheStrategy.AUTOMATIC else DiskCacheStrategy.NONE)
                        .skipMemoryCache(!useCache)
                )
            }
            request.into(holder.image)
        }

        override fun getItemCount(): Int = pageCount()
    }

    companion object {
        const val EXTRA_PATH_WORD = "path_word"
        const val EXTRA_CHAPTER_UUID = "chapter_uuid"
        const val EXTRA_COMIC_NAME = "comic_name"
        const val EXTRA_COVER = "cover"
        const val EXTRA_START_PAGE = "start_page"
        const val EXTRA_ZIP_PATH = "zip_path"
        const val EXTRA_CHAPTER_NAME = "chapter_name"
        const val EXTRA_COMIC_UPDATED = "comic_updated_at"
    }
}
