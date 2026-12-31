package top.fumiama.copymanga.activity

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import top.fumiama.copymanga.backup.LegacyBackupImporter
import top.fumiama.copymanga.databinding.ActivityMangaHomeBinding

class MangaHomeActivity : Activity() {
    private lateinit var binding: ActivityMangaHomeBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMangaHomeBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.status.text = "原生漫畫介面建置中"
        binding.importBackup.setOnClickListener {
            startActivityForResult(
                Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                },
                IMPORT_BACKUP_REQUEST
            )
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != IMPORT_BACKUP_REQUEST || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        importBackup(uri)
    }

    private fun importBackup(uri: Uri) {
        binding.status.text = "正在匯入舊版資料…"
        Thread {
            val result = runCatching {
                val json = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: error("無法讀取備份檔")
                LegacyBackupImporter.importJson(applicationContext, json)
            }
            runOnUiThread {
                result.onSuccess { summary ->
                    binding.status.text = "匯入完成：帳號 ${if (summary.account) "有" else "無"}、Token ${if (summary.token) "有" else "無"}、" +
                        "小說收藏 ${summary.novelShelf}、閱讀 ${summary.novelReading}、書籤 ${summary.novelBookmarks}、設定 ${summary.settings} 項"
                    Toast.makeText(this, "舊版資料已匯入", Toast.LENGTH_LONG).show()
                }.onFailure {
                    binding.status.text = "匯入失敗：${it.message ?: "格式錯誤"}"
                    Toast.makeText(this, binding.status.text, Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    companion object {
        private const val IMPORT_BACKUP_REQUEST = 51
    }
}
