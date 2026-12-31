package top.fumiama.copymanga.activity

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.bumptech.glide.Glide
import top.fumiama.copymanga.R
import top.fumiama.copymanga.databinding.ActivityMangaSearchBinding
import top.fumiama.copymanga.manga.MangaApiClient
import top.fumiama.copymanga.manga.MangaComic

class MangaSearchActivity : Activity() {
    private lateinit var binding: ActivityMangaSearchBinding
    private val api by lazy { MangaApiClient(this) }
    private var searching = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMangaSearchBinding.inflate(layoutInflater)
        setContentView(binding.root)
        top.fumiama.copymanga.tool.InsetsTools.applySystemBars(binding.root)
        binding.searchBack.setOnClickListener { finish() }
        binding.searchButton.setOnClickListener { search() }
        binding.searchInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                search()
                true
            } else false
        }
    }

    private fun search() {
        val query = binding.searchInput.text?.toString()?.trim().orEmpty()
        if (query.isBlank() || searching) return
        searching = true
        binding.searchResults.removeAllViews()
        binding.searchStatus.text = "搜尋中…"
        Thread {
            val result = runCatching { api.search(query) }
            runOnUiThread {
                searching = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess { comics ->
                    binding.searchStatus.text = if (comics.isEmpty()) "找不到相關漫畫" else "共 ${comics.size} 筆結果"
                    comics.forEach { binding.searchResults.addView(buildRow(it)) }
                }.onFailure {
                    binding.searchStatus.text = "搜尋失敗：${it.message ?: "未知錯誤"}"
                }
            }
        }.start()
    }

    private fun buildRow(comic: MangaComic): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
            isClickable = true
            setOnClickListener {
                startActivity(Intent(this@MangaSearchActivity, MangaDetailActivity::class.java)
                    .putExtra(MangaDetailActivity.EXTRA_PATH_WORD, comic.pathWord))
            }
        }
        val cover = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(72), dp(96))
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundResource(R.drawable.bg_cover)
            clipToOutline = true
            contentDescription = "〈${comic.name}〉封面"
        }
        if (comic.cover.isNotBlank()) Glide.with(this).load(comic.cover).into(cover)
        row.addView(cover)
        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(12)
            }
        }
        info.addView(TextView(this).apply {
            text = comic.name
            textSize = 15f
            setTextColor(getColor(R.color.text))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        })
        info.addView(TextView(this).apply {
            text = comic.author
            textSize = 13f
            setTextColor(getColor(R.color.muted))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(4), 0, 0)
        })
        row.addView(info)
        return row
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()
}
