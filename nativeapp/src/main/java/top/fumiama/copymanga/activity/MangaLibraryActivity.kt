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

class MangaLibraryActivity : Activity() {
    private lateinit var binding: ActivityMangaLibraryBinding
    private val api by lazy { MangaApiClient(this) }
    private val readingStore by lazy { MangaReadingStore(this) }
    private var onlineLoaded = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMangaLibraryBinding.inflate(layoutInflater)
        setContentView(binding.root)
        InsetsTools.applySystemBars(binding.root)
        binding.libraryBack.setOnClickListener { finish() }
        loadHistory()
        loadOnline(force = false)
    }

    override fun onResume() {
        super.onResume()
        loadHistory()
    }

    private fun loadHistory() {
        val records = readingStore.list()
        binding.libraryHistory.removeAllViews()
        binding.libraryHistoryStatus.text = if (records.isEmpty()) "尚無閱讀紀錄" else "共 ${records.size} 本"
        records.forEach { record -> binding.libraryHistory.addView(historyRow(record)) }
    }

    private fun loadOnline(force: Boolean) {
        binding.libraryOnline.removeAllViews()
        if (!api.isLoggedIn()) {
            binding.libraryOnlineStatus.text = "登入後顯示線上收藏"
            return
        }
        if (onlineLoaded && !force) return
        binding.libraryOnlineStatus.text = "載入線上書架中…"
        Thread {
            val result = runCatching { api.bookshelf() }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess { comics ->
                    onlineLoaded = true
                    binding.libraryOnlineStatus.text = if (comics.isEmpty()) "線上書架是空的" else "共 ${comics.size} 本"
                    comics.forEach { binding.libraryOnline.addView(onlineRow(it)) }
                }.onFailure {
                    binding.libraryOnlineStatus.text = "線上書架載入失敗：${it.message ?: "未知錯誤"}"
                }
            }
        }.start()
    }

    private fun historyRow(record: MangaReadingRecord): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
            isClickable = true
            setOnClickListener {
                startActivity(
                    Intent(this@MangaLibraryActivity, MangaReaderActivity::class.java)
                        .putExtra(MangaReaderActivity.EXTRA_PATH_WORD, record.pathWord)
                        .putExtra(MangaReaderActivity.EXTRA_CHAPTER_UUID, record.chapterUuid)
                        .putExtra(MangaReaderActivity.EXTRA_COMIC_NAME, record.comicName)
                        .putExtra(MangaReaderActivity.EXTRA_COVER, record.cover)
                        .putExtra(MangaReaderActivity.EXTRA_START_PAGE, record.page)
                )
            }
        }
        row.addView(coverView(record.cover, "〈${record.comicName}〉封面"))
        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(12)
            }
        }
        info.addView(titleView(record.comicName))
        info.addView(subView("${record.chapterName}・第 ${record.page + 1}/${record.totalPages.coerceAtLeast(1)} 頁"))
        row.addView(info)
        return row
    }

    private fun onlineRow(comic: MangaComic): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
            isClickable = true
            setOnClickListener {
                startActivity(
                    Intent(this@MangaLibraryActivity, MangaDetailActivity::class.java)
                        .putExtra(MangaDetailActivity.EXTRA_PATH_WORD, comic.pathWord)
                )
            }
        }
        row.addView(coverView(comic.cover, "〈${comic.name}〉封面"))
        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(12)
            }
        }
        info.addView(titleView(comic.name))
        info.addView(subView(comic.author))
        row.addView(info)
        return row
    }

    private fun coverView(url: String, description: String): ImageView = ImageView(this).apply {
        layoutParams = LinearLayout.LayoutParams(dp(60), dp(80))
        scaleType = ImageView.ScaleType.CENTER_CROP
        setBackgroundResource(R.drawable.bg_cover)
        clipToOutline = true
        contentDescription = description
        if (url.isNotBlank()) Glide.with(this@MangaLibraryActivity).load(url).into(this)
    }

    private fun titleView(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 15f
        setTextColor(getColor(R.color.text))
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun subView(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 13f
        setTextColor(getColor(R.color.muted))
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setPadding(0, dp(4), 0, 0)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()
}
