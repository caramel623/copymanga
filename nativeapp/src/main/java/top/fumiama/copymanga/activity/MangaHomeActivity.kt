package top.fumiama.copymanga.activity

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.bumptech.glide.Glide
import top.fumiama.copymanga.BuildConfig
import top.fumiama.copymanga.R
import top.fumiama.copymanga.backup.LegacyBackupImporter
import top.fumiama.copymanga.databinding.ActivityMangaHomeBinding
import top.fumiama.copymanga.manga.MangaApiClient
import top.fumiama.copymanga.manga.MangaComic
import top.fumiama.copymanga.manga.MangaHomeSection

class MangaHomeActivity : Activity() {
    private lateinit var binding: ActivityMangaHomeBinding
    private val api by lazy { MangaApiClient(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMangaHomeBinding.inflate(layoutInflater)
        setContentView(binding.root)
        top.fumiama.copymanga.tool.InsetsTools.applySystemBars(binding.root)
        binding.homeRetry.setOnClickListener { loadHome(force = true) }
        binding.navHome.setOnClickListener { binding.homeScroll.smoothScrollTo(0, 0) }
        binding.navNovel.setOnClickListener { startActivity(Intent(this, NovelHomeActivity::class.java)) }
        binding.navSearch.setOnClickListener { startActivity(Intent(this, MangaSearchActivity::class.java)) }
        binding.navShelf.setOnClickListener {
            startActivity(Intent(this, MangaLibraryActivity::class.java))
        }
        binding.navMe.setOnClickListener { showMe() }
        loadHome(force = false)
    }

    override fun onResume() {
        super.onResume()
        binding.navHome.setTextColor(getColor(R.color.accent))
        binding.navNovel.setTextColor(getColor(R.color.muted))
        binding.navSearch.setTextColor(getColor(R.color.muted))
        binding.navShelf.setTextColor(getColor(R.color.muted))
        binding.navMe.setTextColor(getColor(R.color.muted))
    }

    private fun loadHome(force: Boolean) {
        binding.homeStatusBox.visibility = View.VISIBLE
        binding.homeProgress.visibility = View.VISIBLE
        binding.homeRetry.visibility = View.GONE
        binding.homeStatus.text = "載入中…"
        binding.homeScroll.visibility = View.INVISIBLE
        binding.homeContent.removeAllViews()
        Thread {
            val result = runCatching { api.home(force) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess { home ->
                    binding.homeProgress.visibility = View.GONE
                    binding.homeStatusBox.visibility = View.GONE
                    binding.homeScroll.visibility = View.VISIBLE
                    binding.homeContent.addView(buildNovelSection())
                    home.sections.forEach { binding.homeContent.addView(buildSection(it)) }
                    if (home.sections.isEmpty()) showHomeError("目前沒有可顯示的漫畫")
                }.onFailure { showHomeError(it.message ?: "載入失敗") }
            }
        }.start()
    }

    private fun showHomeError(message: String) {
        binding.homeProgress.visibility = View.GONE
        binding.homeStatusBox.visibility = View.VISIBLE
        binding.homeStatus.text = message
        binding.homeRetry.visibility = View.VISIBLE
        binding.homeScroll.visibility = View.INVISIBLE
    }

    private fun buildNovelSection(): View {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, 0)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), 0, dp(16), dp(8))
        }
        header.addView(TextView(this).apply {
            text = "輕小說"
            textSize = 18f
            setTextColor(getColor(R.color.text))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(TextView(this).apply {
            text = "更多 ›"
            textSize = 13f
            setTextColor(getColor(R.color.accent))
            setPadding(dp(8), dp(6), 0, dp(6))
            setOnClickListener { startActivity(Intent(this@MangaHomeActivity, NovelHomeActivity::class.java)) }
        })
        container.addView(header)
        val shelf = top.fumiama.copymanga.tool.NovelShelfStore(this).list()
        if (shelf.isEmpty()) {
            container.addView(TextView(this).apply {
                text = "尚無本地輕小說，點此開啟小說書架或匯入舊版資料"
                textSize = 13f
                setTextColor(getColor(R.color.muted))
                setPadding(dp(16), dp(4), dp(16), dp(4))
                setOnClickListener { startActivity(Intent(this@MangaHomeActivity, NovelLibraryActivity::class.java)) }
            })
            return container
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16), 0, dp(4), 0)
        }
        shelf.take(8).forEach { novel ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(dp(96), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(12)
                }
                isClickable = true
                setOnClickListener {
                    startActivity(
                        Intent(this@MangaHomeActivity, NovelDetailActivity::class.java)
                            .putExtra(NovelDetailActivity.EXTRA_SLUG, novel.slug)
                    )
                }
            }
            val cover = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(96), dp(128))
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundResource(R.drawable.bg_cover)
                clipToOutline = true
                contentDescription = "〈${novel.name}〉封面"
            }
            if (novel.cover.isNotBlank()) Glide.with(this).load(novel.cover).into(cover)
            card.addView(cover)
            card.addView(TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(6) }
                text = novel.name
                textSize = 13f
                setTextColor(getColor(R.color.text))
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            row.addView(card)
        }
        container.addView(row)
        return container
    }

    private fun buildSection(section: MangaHomeSection): View {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(20), 0, 0)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), 0, dp(16), dp(8))
        }
        header.addView(TextView(this).apply {
            text = section.title
            textSize = 18f
            setTextColor(getColor(R.color.text))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(TextView(this).apply {
            text = "更多 ›"
            textSize = 13f
            setTextColor(getColor(R.color.accent))
            setPadding(dp(8), dp(6), 0, dp(6))
            setOnClickListener {
                startActivity(
                    Intent(this@MangaHomeActivity, MangaListActivity::class.java)
                        .putExtra(MangaListActivity.EXTRA_TITLE, section.title)
                        .putExtra(MangaListActivity.EXTRA_SOURCE, section.source)
                )
            }
        })
        container.addView(header)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16), 0, dp(4), 0)
        }
        section.comics.forEach { comic -> row.addView(buildCard(comic)) }
        container.addView(row)
        return container
    }

    private fun buildCard(comic: MangaComic): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(dp(112), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(12)
            }
            isClickable = true
            setOnClickListener {
                startActivity(Intent(this@MangaHomeActivity, MangaDetailActivity::class.java)
                    .putExtra(MangaDetailActivity.EXTRA_PATH_WORD, comic.pathWord))
            }
        }
        val cover = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(112), dp(150))
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundResource(R.drawable.bg_cover)
            clipToOutline = true
            contentDescription = "〈${comic.name}〉封面"
        }
        if (comic.cover.isNotBlank()) {
            Glide.with(this).load(comic.cover).into(cover)
        }
        card.addView(cover)
        card.addView(TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
            text = comic.name
            textSize = 13f
            setTextColor(getColor(R.color.text))
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        return card
    }

    private fun showMe() {
        val token = top.fumiama.copymanga.tool.MangaSessionStore(this).loadToken()
        val account = top.fumiama.copymanga.tool.LocalCredentialStore(this).load()?.first.orEmpty()
        val status = if (!token.isNullOrBlank()) "已登入${if (account.isNotBlank()) "（$account）" else ""}" else "尚未登入"
        AlertDialog.Builder(this)
            .setTitle("我的・$status")
            .setItems(arrayOf(
                if (!token.isNullOrBlank()) "登出" else "登入",
                "小說書架",
                "設定",
                "匯入舊版資料"
            )) { _, which ->
                when (which) {
                    0 -> if (!token.isNullOrBlank()) {
                        AlertDialog.Builder(this)
                            .setTitle("登出")
                            .setMessage("確定要登出目前帳號嗎？儲存的帳號密碼會保留。")
                            .setPositiveButton("登出") { _, _ ->
                                MangaApiClient(this).logout()
                                Toast.makeText(this, "已登出", Toast.LENGTH_SHORT).show()
                            }
                            .setNegativeButton("取消", null)
                            .show()
                    } else {
                        startActivity(Intent(this, MangaLoginActivity::class.java))
                    }
                    1 -> startActivity(Intent(this, NovelLibraryActivity::class.java))
                    2 -> startActivity(Intent(this, MangaSettingsActivity::class.java))
                    3 -> openImportBackup()
                }
            }
            .setNegativeButton("關閉", null)
            .show()
    }

    private fun openImportBackup() {
        startActivityForResult(
            Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            },
            IMPORT_BACKUP_REQUEST
        )
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != IMPORT_BACKUP_REQUEST || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        importBackup(uri)
    }

    private fun importBackup(uri: Uri) {
        Thread {
            val result = runCatching {
                val json = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: error("無法讀取備份檔")
                LegacyBackupImporter.importJson(applicationContext, json)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess { summary ->
                    AlertDialog.Builder(this)
                        .setTitle("匯入完成")
                        .setMessage(
                            "帳號密碼：${if (summary.account) "已匯入" else "無"}\n" +
                                "網站 Token：${if (summary.token) "已匯入" else "無"}\n" +
                                "可攜設定：${summary.settings} 項\n" +
                                "小說收藏：${summary.novelShelf} 本\n" +
                                "小說閱讀紀錄：${summary.novelReading} 筆\n" +
                                "小說書籤：${summary.novelBookmarks} 本\n" +
                                "下載紀錄：${summary.downloadRecords} 本漫畫\n\n" +
                                "備份檔含明文帳密，建議匯入後刪除。"
                        )
                        .setPositiveButton("好", null)
                        .show()
                }.onFailure {
                    Toast.makeText(this, "匯入失敗：${it.message ?: "格式錯誤"}", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        private const val IMPORT_BACKUP_REQUEST = 51
    }
}
