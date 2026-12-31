package top.fumiama.copymanga.activity

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.bumptech.glide.Glide
import top.fumiama.copymanga.R
import top.fumiama.copymanga.databinding.ActivityMangaDetailBinding
import top.fumiama.copymanga.manga.MangaApiClient
import top.fumiama.copymanga.manga.MangaChapter
import top.fumiama.copymanga.manga.MangaComicDetail
import top.fumiama.copymanga.manga.MangaGroup

class MangaDetailActivity : Activity() {
    private lateinit var binding: ActivityMangaDetailBinding
    private val api by lazy { MangaApiClient(this) }
    private val pathWord by lazy { intent.getStringExtra(EXTRA_PATH_WORD).orEmpty() }
    private var detail: MangaComicDetail? = null
    private var selectedGroup = "default"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMangaDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.detailBack.setOnClickListener { finish() }
        binding.detailRetry.setOnClickListener { loadDetail() }
        if (pathWord.isBlank()) {
            showError("缺少漫畫代號")
            return
        }
        loadDetail()
    }

    private fun loadDetail() {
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

    private fun renderChapters(chapters: List<MangaChapter>) {
        binding.detailChapters.removeAllViews()
        binding.detailChapterStatus.visibility = if (chapters.isEmpty()) View.VISIBLE else View.GONE
        if (chapters.isEmpty()) {
            binding.detailChapterStatus.text = "此分組沒有章節"
            return
        }
        chapters.forEach { chapter ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                minimumHeight = dp(48)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, dp(8))
                isClickable = true
                setOnClickListener {
                    AlertDialog.Builder(this@MangaDetailActivity)
                        .setTitle(chapter.name)
                        .setMessage("原生閱讀器將於下一階段提供。")
                        .setPositiveButton("好", null)
                        .show()
                }
            }
            row.addView(TextView(this).apply {
                text = chapter.name
                textSize = 14f
                setTextColor(getColor(R.color.text))
            })
            if (chapter.datetimeCreated.isNotBlank()) {
                row.addView(TextView(this).apply {
                    text = chapter.datetimeCreated
                    textSize = 12f
                    setTextColor(getColor(R.color.muted))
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
