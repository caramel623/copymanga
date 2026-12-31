package top.fumiama.copymanga.activity

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.TextUtils
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.bumptech.glide.Glide
import top.fumiama.copymanga.R
import top.fumiama.copymanga.databinding.ActivityMangaLibraryBinding
import top.fumiama.copymanga.manga.MangaApiClient
import top.fumiama.copymanga.manga.MangaComic
import top.fumiama.copymanga.manga.MangaSorting
import top.fumiama.copymanga.tool.InsetsTools
import top.fumiama.copymanga.tool.MangaReadingRecord
import top.fumiama.copymanga.tool.MangaReadingStore
import top.fumiama.copymanga.tool.PropertiesTools
import java.io.File

class MangaLibraryActivity : Activity() {
    private lateinit var binding: ActivityMangaLibraryBinding
    private val api by lazy { MangaApiClient(this) }
    private val readingStore by lazy { MangaReadingStore(this) }
    private lateinit var properties: PropertiesTools
    private var historySortUpdated = false
    private var shelfSortKey = "updated"
    private var onlineComics: List<MangaComic> = emptyList()
    private var onlineTotal = 0
    private var onlineHasMore = false
    private var onlineLoaded = false
    private var onlineLoading = false
    private var onlineRequestSeq = 0
    private var onlineRenderedCount = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMangaLibraryBinding.inflate(layoutInflater)
        setContentView(binding.root)
        InsetsTools.applySystemBars(binding.root)
        properties = PropertiesTools(File("$filesDir/settings.properties"))
        historySortUpdated = properties["mangaHistorySort"] == "updated"
        shelfSortKey = normalizeShelfSort(properties["mangaShelfSort"])
        binding.libraryBack.setOnClickListener { finish() }
        binding.libraryHistorySortRead.setOnClickListener { setHistorySort(false) }
        binding.libraryHistorySortUpdated.setOnClickListener { setHistorySort(true) }
        binding.librarySortUpdated.setOnClickListener { setShelfSort("updated") }
        binding.librarySortCollected.setOnClickListener { setShelfSort("collected") }
        binding.librarySortBrowsed.setOnClickListener { setShelfSort("browsed") }
        binding.libraryLoadMore.setOnClickListener { loadOnline(reset = false) }
        binding.libraryScroll.setOnScrollChangeListener { _, _, scrollY, _, _ ->
            val child = binding.libraryScroll.getChildAt(0) ?: return@setOnScrollChangeListener
            if (scrollY + binding.libraryScroll.height >= child.height - dp(240) &&
                onlineHasMore && !onlineLoading) {
                loadOnline(reset = false)
            }
        }
        styleHistorySort()
        styleShelfSort()
        updateHistoryVisibility()
        if (shelfSortKey == "browsed") loadHistory()
        loadOnline(reset = true)
    }

    override fun onResume() {
        super.onResume()
        if (shelfSortKey == "browsed") loadHistory()
    }

    private fun normalizeShelfSort(value: String?): String = when (value) {
        "collected" -> "collected"
        "browsed", "read" -> "browsed"
        else -> "updated"
    }

    private fun setHistorySort(updated: Boolean) {
        if (historySortUpdated == updated) return
        historySortUpdated = updated
        properties["mangaHistorySort"] = if (updated) "updated" else "read"
        styleHistorySort()
        loadHistory()
    }

    private fun setShelfSort(key: String) {
        if (shelfSortKey == key) return
        shelfSortKey = key
        properties["mangaShelfSort"] = key
        styleShelfSort()
        updateHistoryVisibility()
        if (key == "browsed") loadHistory()
        loadOnline(reset = true)
    }

    private fun updateHistoryVisibility() {
        binding.libraryHistorySection.visibility = if (shelfSortKey == "browsed") View.VISIBLE else View.GONE
    }

    private fun styleHistorySort() {
        styleSortButton(binding.libraryHistorySortRead, !historySortUpdated)
        styleSortButton(binding.libraryHistorySortUpdated, historySortUpdated)
    }

    private fun styleShelfSort() {
        styleSortButton(binding.librarySortUpdated, shelfSortKey == "updated")
        styleSortButton(binding.librarySortCollected, shelfSortKey == "collected")
        styleSortButton(binding.librarySortBrowsed, shelfSortKey == "browsed")
    }

    private fun styleSortButton(view: TextView, selected: Boolean) {
        view.setBackgroundResource(if (selected) R.drawable.bg_accent else R.drawable.bg_surface)
        view.setTextColor(getColor(if (selected) android.R.color.white else R.color.text))
    }

    private fun loadHistory() {
        val records = MangaSorting.sortHistory(readingStore.list(), historySortUpdated)
        binding.libraryHistory.removeAllViews()
        binding.libraryHistoryStatus.text = if (records.isEmpty()) "尚無閱讀紀錄" else "共 ${records.size} 本"
        if (records.isNotEmpty()) binding.libraryHistory.addView(buildGrid(records) { record -> historyCard(record) })
    }

    private fun historyCard(record: MangaReadingRecord): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        isClickable = true
        setOnClickListener {
            startActivity(
                Intent(this@MangaLibraryActivity, MangaReaderActivity::class.java)
                    .putExtra(MangaReaderActivity.EXTRA_PATH_WORD, record.pathWord)
                    .putExtra(MangaReaderActivity.EXTRA_CHAPTER_UUID, record.chapterUuid)
                    .putExtra(MangaReaderActivity.EXTRA_COMIC_NAME, record.comicName)
                    .putExtra(MangaReaderActivity.EXTRA_COVER, record.cover)
                    .putExtra(MangaReaderActivity.EXTRA_COMIC_UPDATED, record.comicUpdatedAt)
                    .putExtra(MangaReaderActivity.EXTRA_START_PAGE, record.page)
            )
        }
        addView(coverView(record.cover, "〈${record.comicName}〉封面"))
        addView(titleView(record.comicName))
        addView(subView("${record.chapterName}・${record.page + 1}/${record.totalPages.coerceAtLeast(1)} 頁"))
    }

    private fun loadOnline(reset: Boolean) {
        if (!api.isLoggedIn()) {
            onlineRequestSeq++
            onlineLoading = false
            onlineLoaded = false
            onlineComics = emptyList()
            onlineTotal = 0
            onlineHasMore = false
            renderOnline()
            return
        }
        if (onlineLoading && !reset) return
        onlineRequestSeq++
        val requestedSeq = onlineRequestSeq
        onlineLoading = true
        if (reset) {
            onlineLoaded = false
            onlineComics = emptyList()
            onlineTotal = 0
            onlineHasMore = false
            binding.libraryOnline.removeAllViews()
            binding.libraryLoadMore.visibility = View.GONE
            binding.libraryOnlineStatus.text = "載入線上書架中…"
        } else {
            binding.libraryLoadMore.isEnabled = false
            binding.libraryLoadMore.text = "載入中…"
        }
        val offset = if (reset) 0 else onlineComics.size
        val ordering = MangaSorting.shelfOrdering(shelfSortKey)
        Thread {
            val result = runCatching { api.bookshelf(ordering = ordering, limit = PAGE_SIZE, offset = offset) }
            runOnUiThread {
                if (isFinishing || isDestroyed || requestedSeq != onlineRequestSeq) return@runOnUiThread
                onlineLoading = false
                binding.libraryLoadMore.isEnabled = true
                result.onSuccess { (comics, total) ->
                    val page = MangaSorting.mergeShelfPage(
                        existing = onlineComics,
                        incoming = comics,
                        total = total,
                        pageSize = PAGE_SIZE,
                        reset = reset
                    )
                    onlineComics = page.comics
                    onlineTotal = page.total
                    onlineHasMore = page.hasMore
                    onlineLoaded = true
                    renderOnline(reset = reset)
                }.onFailure {
                    if (reset) {
                        onlineLoaded = false
                        binding.libraryOnlineStatus.text = "線上書架載入失敗：${it.message ?: "未知錯誤"}"
                        binding.libraryLoadMore.visibility = View.GONE
                    } else {
                        binding.libraryLoadMore.text = "載入更多"
                        binding.libraryLoadMore.visibility = if (onlineHasMore) View.VISIBLE else View.GONE
                        binding.libraryOnlineStatus.text =
                            "載入更多失敗：${it.message ?: "未知錯誤"}（已載入 ${onlineComics.size} 本）"
                    }
                }
            }
        }.start()
    }

    private fun renderOnline(reset: Boolean = true) {
        if (!api.isLoggedIn()) {
            binding.libraryOnline.removeAllViews()
            onlineRenderedCount = 0
            binding.libraryOnlineStatus.text = "登入後顯示線上收藏"
            binding.libraryLoadMore.visibility = View.GONE
            return
        }
        if (onlineComics.isEmpty()) {
            binding.libraryOnline.removeAllViews()
            onlineRenderedCount = 0
            if (onlineLoaded) binding.libraryOnlineStatus.text = "線上書架是空的"
            binding.libraryLoadMore.visibility = View.GONE
            return
        }
        binding.libraryOnlineStatus.text = if (onlineTotal > 0) {
            "已載入 ${onlineComics.size} / 共 $onlineTotal 本"
        } else {
            "已載入 ${onlineComics.size} 本"
        }
        if (reset) {
            binding.libraryOnline.removeAllViews()
            onlineRenderedCount = 0
        }
        appendOnlineRows()
        binding.libraryLoadMore.text = "載入更多"
        binding.libraryLoadMore.visibility = if (onlineHasMore) View.VISIBLE else View.GONE
    }

    private fun appendOnlineRows() {
        val columns = gridColumns()
        if (onlineRenderedCount > 0 && onlineRenderedCount % columns != 0 &&
            binding.libraryOnline.childCount > 0) {
            binding.libraryOnline.removeViewAt(binding.libraryOnline.childCount - 1)
        }
        val start = (onlineRenderedCount / columns) * columns
        if (start >= onlineComics.size) {
            onlineRenderedCount = onlineComics.size
            return
        }
        onlineComics.subList(start, onlineComics.size).chunked(columns).forEach { rowItems ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(12) }
            }
            rowItems.forEach { comic ->
                val view = onlineCard(comic)
                view.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(10)
                }
                row.addView(view)
            }
            for (i in rowItems.size until columns) {
                row.addView(android.widget.Space(this), LinearLayout.LayoutParams(0, 1, 1f).apply { marginEnd = dp(10) })
            }
            binding.libraryOnline.addView(row)
        }
        onlineRenderedCount = onlineComics.size
    }

    private fun onlineCard(comic: MangaComic): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        isClickable = true
        setOnClickListener {
            startActivity(
                Intent(this@MangaLibraryActivity, MangaDetailActivity::class.java)
                    .putExtra(MangaDetailActivity.EXTRA_PATH_WORD, comic.pathWord)
            )
        }
        addView(coverView(comic.cover, "〈${comic.name}〉封面"))
        addView(titleView(comic.name))
        addView(subView(comic.author))
    }

    private fun gridColumns(): Int = (resources.displayMetrics.widthPixels / dp(122)).coerceAtLeast(2)

    private fun <T> buildGrid(records: List<T>, card: (T) -> LinearLayout): LinearLayout {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val columns = gridColumns()
        records.chunked(columns).forEach { rowItems ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(12) }
            }
            rowItems.forEach { item ->
                val view = card(item)
                view.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(10)
                }
                row.addView(view)
            }
            for (i in rowItems.size until columns) {
                row.addView(android.widget.Space(this), LinearLayout.LayoutParams(0, 1, 1f).apply { marginEnd = dp(10) })
            }
            root.addView(row)
        }
        return root
    }

    private fun coverView(url: String, description: String): ImageView = ImageView(this).apply {
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(150))
        scaleType = ImageView.ScaleType.CENTER_CROP
        setBackgroundResource(R.drawable.bg_cover)
        clipToOutline = true
        contentDescription = description
        if (url.isNotBlank()) Glide.with(this@MangaLibraryActivity).load(url).into(this)
    }

    private fun titleView(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 14f
        setTextColor(getColor(R.color.text))
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        setPadding(0, dp(6), 0, 0)
    }

    private fun subView(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 12f
        setTextColor(getColor(R.color.muted))
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setPadding(0, dp(2), 0, 0)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        private const val PAGE_SIZE = 30
    }
}
