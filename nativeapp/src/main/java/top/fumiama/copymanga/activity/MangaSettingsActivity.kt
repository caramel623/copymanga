package top.fumiama.copymanga.activity

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.widget.Toast
import top.fumiama.copymanga.BuildConfig
import top.fumiama.copymanga.backup.LegacyBackupImporter
import top.fumiama.copymanga.databinding.ActivityMangaSettingsBinding
import top.fumiama.copymanga.manga.MangaApiClient
import top.fumiama.copymanga.tool.InsetsTools
import top.fumiama.copymanga.tool.LocalCredentialStore
import top.fumiama.copymanga.tool.MangaSessionStore
import top.fumiama.copymanga.tool.NovelDataExporter
import top.fumiama.copymanga.tool.NovelReadingStore
import top.fumiama.copymanga.tool.NovelShelfStore
import top.fumiama.copymanga.tool.PropertiesTools
import java.io.File

class MangaSettingsActivity : Activity() {
    private lateinit var binding: ActivityMangaSettingsBinding
    private lateinit var properties: PropertiesTools
    private val modeValues = arrayOf("spoof", "traditional")
    private val versionValues = arrayOf("3.1.2", "3.0.6")
    private val cellularRetryValues = arrayOf("true", "false")
    private val compressValues = arrayOf("true", "false")
    private val fields = mutableListOf<Triple<String, Spinner, Array<String>>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMangaSettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        InsetsTools.applySystemBars(binding.root)
        properties = PropertiesTools(File("$filesDir/settings.properties"))
        binding.settingsBack.setOnClickListener { finish() }
        binding.settingsVersionInfo.text = "Copy漫畫 ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"

        add(
            binding.settingsMode, "mangaNetworkMode", modeValues,
            arrayOf("偽裝（官方 App 3.1.2）", "傳統（風控輪換）"), "spoof"
        )
        binding.settingsVersion.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_item, versionValues.toList()
        ).apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        val version = properties["mangaSpoofVersion"].takeIf { it != "null" } ?: "3.1.2"
        binding.settingsVersion.setSelection(versionValues.indexOf(version).coerceAtLeast(0))
        fields += Triple("mangaSpoofVersion", binding.settingsVersion, versionValues)
        add(
            binding.settingsCellularRetry, "mangaCellularRetry", cellularRetryValues,
            arrayOf("開啟：210 時以行動網路重試 API", "關閉：只用目前網路"), "true"
        )
        add(
            binding.settingsCompressZip, "compressZip", compressValues,
            arrayOf("每個章節壓縮成單一 ZIP", "儲存為未壓縮資料夾"), "true"
        )

        binding.settingsResetIdentity.setOnClickListener {
            MangaApiClient(this).resetNetworkState()
            Toast.makeText(this, "已重置網路指紋、冷卻與主機快取", Toast.LENGTH_SHORT).show()
        }
        binding.settingsApiTest.setOnClickListener {
            startActivity(Intent(this, MangaApiTestActivity::class.java))
        }
        binding.settingsReaderSettings.setOnClickListener {
            startActivity(Intent(this, ReaderSettingsActivity::class.java))
        }
        binding.settingsNovelLibrary.setOnClickListener {
            startActivity(Intent(this, NovelLibraryActivity::class.java))
        }
        binding.settingsExportNovel.setOnClickListener { exportNovelPicker() }
        binding.settingsImportNovel.setOnClickListener { importNovelPicker() }
        binding.settingsImportLegacy.setOnClickListener { importLegacyPicker() }
        binding.settingsLoginLogout.setOnClickListener { toggleLogin() }

        binding.settingsSave.setOnClickListener {
            fields.forEach { (key, spinner, values) -> properties[key] = values[spinner.selectedItemPosition] }
            Toast.makeText(this, "設定已儲存", Toast.LENGTH_SHORT).show()
            finish()
        }
        binding.settingsGithub.setOnClickListener {
            runCatching {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(GITHUB_RELEASES_URL)))
            }.onFailure {
                Toast.makeText(this, "無法開啟 GitHub 連結", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!::binding.isInitialized) return
        val token = MangaSessionStore(this).loadToken()
        val account = LocalCredentialStore(this).load()?.first.orEmpty()
        val loggedIn = !token.isNullOrBlank()
        binding.settingsAccountStatus.text = if (loggedIn) {
            "已登入${if (account.isNotBlank()) "（$account）" else ""}"
        } else "尚未登入"
        binding.settingsLoginLogout.text = if (loggedIn) "登出" else "登入"
    }

    private fun add(spinner: Spinner, key: String, values: Array<String>, labels: Array<String>, default: String) {
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, labels).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        val current = properties[key].takeUnless { it == "null" } ?: default
        spinner.setSelection(values.indexOf(current).coerceAtLeast(0))
        fields += Triple(key, spinner, values)
    }

    private fun reloadSettingsFromDisk() {
        properties = PropertiesTools(File("$filesDir/settings.properties"))
        fields.forEach { (key, spinner, values) ->
            val current = properties[key].takeUnless { it == "null" }
            if (current != null) spinner.setSelection(values.indexOf(current).coerceAtLeast(0))
        }
    }

    private fun toggleLogin() {
        if (MangaSessionStore(this).loadToken().isNullOrBlank()) {
            startActivity(Intent(this, MangaLoginActivity::class.java))
            return
        }
        AlertDialog.Builder(this)
            .setTitle("登出")
            .setMessage("確定要登出目前帳號嗎？儲存的帳號密碼會保留。")
            .setPositiveButton("登出") { _, _ ->
                MangaApiClient(this).logout()
                Toast.makeText(this, "已登出", Toast.LENGTH_SHORT).show()
                onResume()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun exportNovelPicker() {
        startActivityForResult(
            Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/json"
                putExtra(Intent.EXTRA_TITLE, NovelDataExporter.suggestedFileName())
            },
            EXPORT_NOVEL_DATA_REQUEST
        )
    }

    private fun importNovelPicker() {
        startActivityForResult(
            Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/json"
            },
            IMPORT_NOVEL_DATA_REQUEST
        )
    }

    private fun importLegacyPicker() {
        startActivityForResult(
            Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            },
            IMPORT_LEGACY_DATA_REQUEST
        )
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            EXPORT_NOVEL_DATA_REQUEST -> exportNovelData(uri)
            IMPORT_NOVEL_DATA_REQUEST -> importNovelData(uri)
            IMPORT_LEGACY_DATA_REQUEST -> importLegacyData(uri)
        }
    }

    private fun exportNovelData(uri: Uri) {
        val json = NovelDataExporter.buildJson(NovelShelfStore(this).list(), NovelReadingStore(this).list())
        runCatching {
            contentResolver.openOutputStream(uri, "wt")?.bufferedWriter(Charsets.UTF_8)?.use { it.write(json) }
                ?: error("無法開啟輸出檔案")
        }.onSuccess {
            Toast.makeText(this, "小說清單與閱讀歷史已匯出", Toast.LENGTH_LONG).show()
        }.onFailure {
            Toast.makeText(this, "匯出失敗：${it.message ?: "無法寫入檔案"}", Toast.LENGTH_LONG).show()
        }
    }

    private fun importNovelData(uri: Uri) {
        runCatching {
            val json = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: error("無法開啟匯入檔案")
            NovelDataExporter.parseJson(json)
        }.onSuccess { imported ->
            val shelfStore = NovelShelfStore(this)
            val readingStore = NovelReadingStore(this)
            imported.shelf.asReversed().forEach(shelfStore::add)
            imported.readingHistory.asReversed().forEach(readingStore::save)
            Toast.makeText(
                this,
                "已匯入 ${imported.shelf.size} 本小說、${imported.readingHistory.size} 筆閱讀歷史",
                Toast.LENGTH_LONG
            ).show()
        }.onFailure {
            Toast.makeText(this, "匯入失敗：${it.message ?: "檔案格式錯誤"}", Toast.LENGTH_LONG).show()
        }
    }

    private fun importLegacyData(uri: Uri) {
        Thread {
            val result = runCatching {
                val json = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: error("無法讀取備份檔")
                LegacyBackupImporter.importJson(applicationContext, json)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess { summary ->
                    reloadSettingsFromDisk()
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
                    onResume()
                }.onFailure {
                    Toast.makeText(this, "匯入失敗：${it.message ?: "格式錯誤"}", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    companion object {
        private const val EXPORT_NOVEL_DATA_REQUEST = 61
        private const val IMPORT_NOVEL_DATA_REQUEST = 62
        private const val IMPORT_LEGACY_DATA_REQUEST = 63
        private const val GITHUB_RELEASES_URL = "https://github.com/caramel623/copymanga/releases"
    }
}
