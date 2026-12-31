package top.fumiama.copymanga.activity

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.bumptech.glide.Glide
import top.fumiama.copymanga.R
import top.fumiama.copymanga.databinding.ActivityNovelHomeBinding
import top.fumiama.copymanga.manga.MangaApiClient
import top.fumiama.copymanga.manga.NovelDiscoveryBook
import top.fumiama.copymanga.tool.InsetsTools
import top.fumiama.copymanga.tool.NovelShelfStore

class NovelHomeActivity : Activity() {
    private lateinit var binding: ActivityNovelHomeBinding
    private val api by lazy { MangaApiClient(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityNovelHomeBinding.inflate(layoutInflater)
        setContentView(binding.root)
        InsetsTools.applySystemBars(binding.root)
        binding.homeRetry.setOnClickListener { loadHome(force = true) }
        binding.navHome.setOnClickListener {
            startActivity(Intent(this, MangaHomeActivity::class.java))
            finish()
        }
        binding.navNovel.setOnClickListener { binding.homeScroll.smoothScrollTo(0, 0) }
        binding.navShelf.setOnClickListener { startActivity(Intent(this, MangaLibraryActivity::class.java)) }
        binding.navSearch.setOnClickListener { startActivity(Intent(this, MangaSearchActivity::class.java)) }
        binding.navMe.setOnClickListener {
            startActivity(Intent(this, MangaHomeActivity::class.java))
            finish()
        }
        loadHome(force = false)
    }

    override fun onResume() {
        super.onResume()
        binding.navHome.setTextColor(getColor(R.color.muted))
        binding.navNovel.setTextColor(getColor(R.color.accent))
        binding.navShelf.setTextColor(getColor(R.color.muted))
        binding.navSearch.setTextColor(getColor(R.color.muted))
        binding.navMe.setTextColor(getColor(R.color.muted))
        binding.navNovel.typeface = android.graphics.Typeface.DEFAULT_BOLD
    }

    private fun loadHome(force: Boolean) {
        binding.homeStatusBox.visibility = View.VISIBLE
        binding.homeProgress.visibility = View.VISIBLE
        binding.homeRetry.visibility = View.GONE
        binding.homeStatus.text = "載入中…"
        binding.homeScroll.visibility = View.INVISIBLE
        binding.homeContent.removeAllViews()
        Thread {
            val result = runCatching {
                val popular = api.novelBooks("-popular", 20)
                val latest = api.novelBooks("-datetime_updated", 20)
                popular to latest
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess { (popular, latest) ->
                    binding.homeProgress.visibility = View.GONE
                    binding.homeStatusBox.visibility = View.GONE
                    binding.homeScroll.visibility = View.VISIBLE
                    binding.homeContent.addView(buildLocalShelf())
                    if (popular.isNotEmpty()) binding.homeContent.addView(buildSection("熱門", popular, "-popular"))
                    if (latest.isNotEmpty()) binding.homeContent.addView(buildSection("最新更新", latest, "-datetime_updated"))
                }.onFailure {
                    binding.homeProgress.visibility = View.GONE
                    binding.homeStatus.text = it.message ?: "載入失敗"
                    binding.homeRetry.visibility = View.VISIBLE
                }
            }
        }.start()
    }

    private fun buildLocalShelf(): View {
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        container.addView(sectionHeader("本地書架", "查看全部 ›") {
            startActivity(Intent(this, NovelLibraryActivity::class.java))
        })
        val shelf = NovelShelfStore(this).list()
        if (shelf.isEmpty()) {
            container.addView(TextView(this).apply {
                text = "尚無本地輕小說，點此開啟書架或從「我的 → 匯入舊版資料」匯入"
                textSize = 13f
                setTextColor(getColor(R.color.muted))
                setPadding(dp(16), dp(4), dp(16), dp(4))
                setOnClickListener { startActivity(Intent(this@NovelHomeActivity, NovelLibraryActivity::class.java)) }
            })
            return container
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16), 0, dp(4), 0)
        }
        shelf.take(10).forEach { book ->
            row.addView(card(book.cover, book.name) {
                startActivity(Intent(this@NovelHomeActivity, NovelDetailActivity::class.java)
                    .putExtra(NovelDetailActivity.EXTRA_SLUG, book.slug))
            })
        }
        container.addView(row)
        return container
    }

    private fun buildSection(title: String, books: List<NovelDiscoveryBook>, ordering: String): View {
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        container.addView(sectionHeader(title, "更多 ›") {
            startActivity(
                Intent(this@NovelHomeActivity, NovelListActivity::class.java)
                    .putExtra(NovelListActivity.EXTRA_TITLE, title)
                    .putExtra(NovelListActivity.EXTRA_ORDERING, ordering)
            )
        })
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16), 0, dp(4), 0)
        }
        books.forEach { book ->
            row.addView(card(book.cover, book.name) {
                startActivity(Intent(this@NovelHomeActivity, NovelDetailActivity::class.java)
                    .putExtra(NovelDetailActivity.EXTRA_SLUG, book.pathWord))
            })
        }
        container.addView(row)
        return container
    }

    private fun sectionHeader(title: String, action: String?, onAction: (() -> Unit)?): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(20), dp(16), dp(8))
        }
        row.addView(TextView(this).apply {
            text = title
            textSize = 18f
            setTextColor(getColor(R.color.text))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (!action.isNullOrBlank() && onAction != null) {
            row.addView(TextView(this).apply {
                text = action
                textSize = 13f
                setTextColor(getColor(R.color.accent))
                setPadding(dp(8), dp(6), 0, dp(6))
                setOnClickListener { onAction() }
            })
        }
        return row
    }

    private fun card(coverUrl: String, title: String, onClick: () -> Unit): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(dp(96), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(12)
            }
            isClickable = true
            setOnClickListener { onClick() }
        }
        val cover = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(96), dp(128))
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundResource(R.drawable.bg_cover)
            clipToOutline = true
            contentDescription = "〈$title〉封面"
        }
        if (coverUrl.isNotBlank()) Glide.with(this).load(coverUrl).into(cover)
        card.addView(cover)
        card.addView(TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
            text = title
            textSize = 13f
            setTextColor(getColor(R.color.text))
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        return card
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()
}
