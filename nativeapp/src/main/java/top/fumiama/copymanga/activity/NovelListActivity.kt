package top.fumiama.copymanga.activity

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.TextUtils
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.bumptech.glide.Glide
import top.fumiama.copymanga.R
import top.fumiama.copymanga.databinding.ActivityItemListBinding
import top.fumiama.copymanga.manga.MangaApiClient
import top.fumiama.copymanga.manga.NovelDiscoveryBook
import top.fumiama.copymanga.tool.InsetsTools

class NovelListActivity : Activity() {
    private lateinit var binding: ActivityItemListBinding
    private val api by lazy { MangaApiClient(this) }
    private val ordering by lazy { intent.getStringExtra(EXTRA_ORDERING).orEmpty().ifBlank { "-popular" } }
    private var offset = 0
    private var total = 0
    private var loading = false
    private var loaded = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityItemListBinding.inflate(layoutInflater)
        setContentView(binding.root)
        InsetsTools.applySystemBars(binding.root)
        binding.listTitle.text = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "更多輕小說" }
        binding.listBack.setOnClickListener { finish() }
        binding.listMore.setOnClickListener { if (!loading) loadPage() }
        loadPage()
    }

    private fun loadPage() {
        loading = true
        binding.listMore.isEnabled = false
        binding.listMore.text = "載入中…"
        if (loaded == 0) binding.listStatus.text = "載入中…"
        val requestOffset = offset
        Thread {
            val result = runCatching { api.novelBooksPage(ordering, PAGE_SIZE, requestOffset) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                loading = false
                binding.listMore.isEnabled = true
                binding.listMore.text = "載入更多"
                result.onSuccess { (books, count) ->
                    total = count
                    offset += books.size
                    loaded += books.size
                    if (books.isNotEmpty()) {
                        if (requestOffset == 0) binding.listContent.removeAllViews()
                        binding.listContent.addView(buildGrid(books))
                    }
                    binding.listStatus.text = if (total > 0) "共 $total 本，已載入 $loaded 本" else "沒有資料"
                    binding.listMore.visibility = if (books.isNotEmpty() && loaded < total) android.view.View.VISIBLE else android.view.View.GONE
                }.onFailure {
                    binding.listStatus.text = "載入失敗：${it.message ?: "未知錯誤"}"
                    binding.listMore.visibility = android.view.View.VISIBLE
                    binding.listMore.text = "重試"
                }
            }
        }.start()
    }

    private fun buildGrid(books: List<NovelDiscoveryBook>): LinearLayout {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val columns = (resources.displayMetrics.widthPixels / dp(122)).coerceAtLeast(2)
        books.chunked(columns).forEach { rowItems ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(12) }
            }
            rowItems.forEach { book ->
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = dp(10)
                    }
                    isClickable = true
                    setOnClickListener {
                        startActivity(
                            Intent(this@NovelListActivity, NovelDetailActivity::class.java)
                                .putExtra(NovelDetailActivity.EXTRA_SLUG, book.pathWord)
                        )
                    }
                }
                val cover = ImageView(this).apply {
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(150))
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setBackgroundResource(R.drawable.bg_cover)
                    clipToOutline = true
                    contentDescription = "〈${book.name}〉封面"
                }
                if (book.cover.isNotBlank()) Glide.with(this).load(book.cover).into(cover)
                card.addView(cover)
                card.addView(TextView(this).apply {
                    text = book.name
                    textSize = 14f
                    setTextColor(getColor(R.color.text))
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, dp(6), 0, 0)
                })
                card.addView(TextView(this).apply {
                    text = book.author
                    textSize = 12f
                    setTextColor(getColor(R.color.muted))
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, dp(2), 0, 0)
                })
                row.addView(card)
            }
            for (i in rowItems.size until columns) {
                row.addView(android.widget.Space(this), LinearLayout.LayoutParams(0, 1, 1f).apply { marginEnd = dp(10) })
            }
            root.addView(row)
        }
        return root
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        const val EXTRA_TITLE = "title"
        const val EXTRA_ORDERING = "ordering"
        private const val PAGE_SIZE = 20
    }
}
