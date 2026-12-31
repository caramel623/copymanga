package top.fumiama.copymanga.activity

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.bumptech.glide.Glide
import top.fumiama.copymanga.R
import top.fumiama.copymanga.databinding.ActivityMangaLibraryBinding
import top.fumiama.copymanga.manga.MangaApiClient
import top.fumiama.copymanga.manga.MangaComic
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
    private var onlineLoaded = false
    private var onlineComics: List<MangaComic> = emptyList()
    private var sortByUpdated = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMangaLibraryBinding.inflate(layoutInflater)
        setContentView(binding.root)
        InsetsTools.applySystemBars(binding.root)
        properties = PropertiesTools(File("$filesDir/settings.properties"))
        sortByUpdated = properties["mangaShelfSort"] == "updated"
        binding.libraryBack.setOnClickListener { finish() }
        binding.librarySortRead.setOnClickListener { setSort(false) }
        binding.librarySortUpdated.setOnClickListener { setSort(true) }
        styleSort()
        loadHistory()
        loadOnline(force = false)
    }

    override fun onResume() {
        super.onResume()
        loadHistory()
    }

    private fun setSort(updated: Boolean) {
        if (sortByUpdated == updated) return
        sortByUpdated = updated
        properties["mangaShelfSort"] = if (updated) "updated" else "read"
        styleSort()
        loadHistory()
        renderOnline()
    }

    private fun styleSort() {
        fun style(view: TextView, selected: Boolean) {
            view.setBackgroundResource(if (selected) R.drawable.bg_accent else R.drawable.bg_surface)
            view.setTextColor(getColor(if (selected) android.R.color.white else R.color.text))
        }
        style(binding.librarySortRead, !sortByUpdated)
        style(binding.librarySortUpdated, sortByUpdated)
    }

    private fun loadHistory() {
        val records = readingStore.list().let { list ->
            if (sortByUpdated) list.sortedWith(compareByDescending<MangaReadingRecord> { it.comicUpdatedAt }.thenByDescending { it.updatedAt })
            else list.sortedByDescending { it.updatedAt }
        }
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

    private fun loadOnline(force: Boolean) {
        if (!api.isLoggedIn()) {
            onlineLoaded = false
            onlineComics = emptyList()
            renderOnline()
            return
        }
        if (onlineLoaded && !force) {
            renderOnline()
            return
        }
        binding.libraryOnlineStatus.text = "載入線上書架中…"
        Thread {
            val result = runCatching { api.bookshelf() }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess {
                    onlineLoaded = true
                    onlineComics = it
                    renderOnline()
                }.onFailure {
                    binding.libraryOnlineStatus.text = "線上書架載入失敗：${it.message ?: "未知錯誤"}"
                }
            }
        }.start()
    }

    private fun renderOnline() {
        binding.libraryOnline.removeAllViews()
        if (!api.isLoggedIn()) {
            binding.libraryOnlineStatus.text = "登入後顯示線上收藏"
            return
        }
        if (onlineComics.isEmpty()) {
            if (onlineLoaded) binding.libraryOnlineStatus.text = "線上書架是空的"
            return
        }
        val comics = if (sortByUpdated) {
            onlineComics.sortedByDescending { it.datetimeUpdated }
        } else {
            onlineComics.sortedByDescending { readingStore.find(it.pathWord)?.updatedAt ?: 0L }
        }
        binding.libraryOnlineStatus.text = "共 ${comics.size} 本"
        binding.libraryOnline.addView(buildGrid(comics) { comic -> onlineCard(comic) })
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

    private fun <T> buildGrid(records: List<T>, card: (T) -> LinearLayout): LinearLayout {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val columns = (resources.displayMetrics.widthPixels / dp(122)).coerceAtLeast(2)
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
}
