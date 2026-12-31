package top.fumiama.copymanga.activity

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.bumptech.glide.Glide
import top.fumiama.copymanga.R
import top.fumiama.copymanga.databinding.ActivityMangaDetailBinding
import top.fumiama.copymanga.manga.MangaApiClient
import top.fumiama.copymanga.manga.MangaChapter
import top.fumiama.copymanga.manga.MangaComicDetail
import top.fumiama.copymanga.manga.MangaGroup
import top.fumiama.copymanga.manga.MangaSorting
import top.fumiama.copymanga.tool.MangaReadingStore

class MangaDetailActivity : Activity() {
    private lateinit var binding: ActivityMangaDetailBinding
    private val api by lazy { MangaApiClient(this) }
    private val pathWord by lazy { intent.getStringExtra(EXTRA_PATH_WORD).orEmpty() }
    private var detail: MangaComicDetail? = null
    private var selectedGroup = "default"
    private var rawChapters: List<MangaChapter> = emptyList()
    private var chapterDescending = true
    private val readingStore by lazy { MangaReadingStore(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMangaDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)
        top.fumiama.copymanga.tool.InsetsTools.applySystemBars(binding.root)
        binding.detailBack.setOnClickListener { finish() }
        binding.detailRetry.setOnClickListener { loadDetail() }
        binding.detailContinue.setOnClickListener { openContinue() }
        binding.detailChapterSortDesc.setOnClickListener { setChapterSort(true) }
        binding.detailChapterSortAsc.setOnClickListener { setChapterSort(false) }
        styleChapterSortButtons()
        binding.detailDownload.setOnClickListener {
            val group = detail?.groups?.firstOrNull { it.pathWord == selectedGroup }
            startActivity(
                Intent(this, MangaDownloadActivity::class.java)
                    .putExtra(MangaDownloadActivity.EXTRA_PATH_WORD, pathWord)
                    .putExtra(MangaDownloadActivity.EXTRA_COMIC_NAME, detail?.comic?.name.orEmpty())
                    .putExtra(MangaDownloadActivity.EXTRA_GROUP, selectedGroup)
                    .putExtra(MangaDownloadActivity.EXTRA_GROUP_NAME, group?.name ?: selectedGroup)
            )
        }
        if (pathWord.isBlank()) {
            showError("缺少漫畫代號")
            return
        }
        loadDetail()
    }

    override fun onResume() {
        super.onResume()
        updateContinueButton()
        if (rawChapters.isNotEmpty()) renderChapterList()
    }

    private fun setChapterSort(descending: Boolean) {
        if (chapterDescending == descending) return
        chapterDescending = descending
        styleChapterSortButtons()
        renderChapterList()
    }

    private fun styleChapterSortButtons() {
        styleChip(binding.detailChapterSortDesc, chapterDescending)
        styleChip(binding.detailChapterSortAsc, !chapterDescending)
    }

    private fun loadDetail() {
        rawChapters = emptyList()
        binding.detailStatus.visibility = View.VISIBLE
        binding.detailStatus.text = "載入中…"
        binding.detailRetry.visibility = View.GONE
        binding.detailBody.visibility = View.GONE
        Thread {
            val result = runCatching {
                val comic = api.comic(pathWord)
                val groups = if (comic.groups.isNotEmpty()) comic.groups else listOf(MangaGroup("預設", "default", 0))
                val group = groups.firstOrNull { it.pathWord == selectedGroup }?.pathWord ?: groups.first().pathWord
                selectedGroup = group
                val chapters = api.chapterListAll(pathWord, group)
                Triple(comic, groups, chapters)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess { (comicDetail, groups, chapters) ->
                    detail = comicDetail
                    binding.detailStatus.visibility = View.GONE
                    binding.detailBody.visibility = View.VISIBLE
                    renderHeader(comicDetail)
                    renderGroups(groups)
                    renderChapters(chapters)
                }.onFailure { showError("載入失敗：${it.message ?: "未知錯誤"}") }
            }
        }.start()
    }

    private fun renderHeader(comicDetail: MangaComicDetail) {
        val comic = comicDetail.comic
        binding.detailTopTitle.text = comic.name.ifBlank { "漫畫詳情" }
        binding.detailTitle.text = comic.name
        binding.detailAuthor.text = if (comic.author.isBlank()) "作者未知" else "作者：${comic.author}"
        val meta = listOfNotNull(
            comic.status.takeIf { it.isNotBlank() && it != "null" },
            comic.themes.takeIf { it.isNotEmpty() }?.joinToString("、"),
            if (comic.popular > 0) "人氣 ${comic.popular}" else null
        ).joinToString(" ・ ")
        binding.detailMeta.text = meta
        binding.detailBrief.text = comic.brief.ifBlank { "尚無簡介" }
        if (comic.cover.isNotBlank()) Glide.with(this).load(comic.cover).into(binding.detailCover)
    }

    private fun renderGroups(groups: List<MangaGroup>) {
        binding.detailGroups.removeAllViews()
        groups.forEach { group ->
            val chip = TextView(this).apply {
                text = group.name.ifBlank { group.pathWord }
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(6), dp(12), dp(6))
                isClickable = true
                setOnClickListener {
                    if (selectedGroup == group.pathWord) return@setOnClickListener
                    selectedGroup = group.pathWord
                    loadGroup(group.pathWord, groups)
                }
            }
            styleChip(chip, group.pathWord == selectedGroup)
            binding.detailGroups.addView(chip, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(8) })
        }
    }

    private fun styleChip(chip: TextView, selected: Boolean) {
        if (selected) {
            chip.setBackgroundResource(R.drawable.bg_accent)
            chip.setTextColor(getColor(android.R.color.white))
        } else {
            chip.setBackgroundResource(R.drawable.bg_surface)
            chip.setTextColor(getColor(R.color.text))
        }
    }

    private fun loadGroup(group: String, groups: List<MangaGroup>) {
        binding.detailChapterStatus.visibility = View.VISIBLE
        binding.detailChapterStatus.text = "載入章節中…"
        binding.detailChapters.removeAllViews()
        renderGroups(groups)
        Thread {
            val result = runCatching { api.chapterListAll(pathWord, group) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess { renderChapters(it) }.onFailure {
                    binding.detailChapterStatus.text = "章節載入失敗：${it.message ?: "未知錯誤"}"
                }
            }
        }.start()
    }

    private fun renderChapters(items: List<MangaChapter>) {
        rawChapters = items
        updateContinueButton()
        renderChapterList()
    }

    private fun renderChapterList() {
        val items = MangaSorting.sortChapters(rawChapters, chapterDescending)
        binding.detailChapters.removeAllViews()
        binding.detailChapterStatus.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        if (items.isEmpty()) {
            binding.detailChapterStatus.text = "此分組沒有章節"
            return
        }
        val reading = readingStore.find(pathWord)
        items.forEach { chapter ->
            val isCurrent = reading?.chapterUuid == chapter.uuid
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                minimumHeight = dp(56)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(8), dp(12), dp(8))
                isClickable = true
                if (isCurrent) setBackgroundResource(R.drawable.bg_highlight)
                setOnClickListener {
                    openReader(chapter.uuid, if (isCurrent) reading?.page ?: 0 else 0)
                }
            }
            row.addView(TextView(this).apply {
                text = chapter.name
                textSize = 14f
                setTextColor(getColor(if (isCurrent) R.color.accent else R.color.text))
                if (isCurrent) typeface = android.graphics.Typeface.DEFAULT_BOLD
            })
            if (chapter.datetimeCreated.isNotBlank()) {
                row.addView(TextView(this).apply {
                    text = chapter.datetimeCreated
                    textSize = 12f
                    setTextColor(getColor(R.color.muted))
                    setPadding(0, dp(2), 0, 0)
                })
            }
            if (isCurrent && reading != null) {
                val total = reading.totalPages.coerceAtLeast(1)
                val progress = "${reading.page + 1}/$total"
                row.addView(TextView(this).apply {
                    text = "上次閱讀・第 $progress 頁"
                    textSize = 12f
                    setTextColor(getColor(R.color.accent))
                    setPadding(0, dp(2), 0, 0)
                })
            }
            binding.detailChapters.addView(row)
            binding.detailChapters.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
                setBackgroundColor(getColor(R.color.border))
            })
        }
    }

    private fun updateContinueButton() {
        if (!::binding.isInitialized) return
        val reading = readingStore.find(pathWord)
        binding.detailContinue.text = when {
            reading != null -> "續看 ${reading.chapterName}"
            rawChapters.isNotEmpty() -> "開始閱讀"
            else -> "開始閱讀"
        }
    }

    private fun openContinue() {
        val reading = readingStore.find(pathWord)
        if (reading != null) {
            openReader(reading.chapterUuid, reading.page)
        } else {
            val first = MangaSorting.sortChapters(rawChapters, descending = false).firstOrNull() ?: return
            openReader(first.uuid, 0)
        }
    }

    private fun openReader(chapterUuid: String, startPage: Int) {
        val comic = detail?.comic ?: return
        startActivity(
            Intent(this, MangaReaderActivity::class.java)
                .putExtra(MangaReaderActivity.EXTRA_PATH_WORD, pathWord)
                .putExtra(MangaReaderActivity.EXTRA_CHAPTER_UUID, chapterUuid)
                .putExtra(MangaReaderActivity.EXTRA_COMIC_NAME, comic.name)
                .putExtra(MangaReaderActivity.EXTRA_COVER, comic.cover)
                .putExtra(MangaReaderActivity.EXTRA_COMIC_UPDATED, comic.datetimeUpdated)
                .putExtra(MangaReaderActivity.EXTRA_START_PAGE, startPage)
        )
    }

    private fun showError(message: String) {
        binding.detailBody.visibility = View.GONE
        binding.detailStatus.visibility = View.VISIBLE
        binding.detailStatus.text = message
        binding.detailRetry.visibility = View.VISIBLE
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        const val EXTRA_PATH_WORD = "path_word"
    }
}
