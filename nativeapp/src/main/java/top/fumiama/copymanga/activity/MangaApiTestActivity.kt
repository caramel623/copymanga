package top.fumiama.copymanga.activity

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import org.json.JSONObject
import top.fumiama.copymanga.databinding.ActivityMangaApiTestBinding
import top.fumiama.copymanga.manga.MangaApiClient
import top.fumiama.copymanga.manga.MangaApiException
import top.fumiama.copymanga.manga.MangaIdentity
import top.fumiama.copymanga.manga.MangaIdentityStore
import top.fumiama.copymanga.manga.MangaModels
import top.fumiama.copymanga.manga.MangaRiskStore
import java.net.URLEncoder
import java.security.MessageDigest

class MangaApiTestActivity : Activity() {
    private lateinit var binding: ActivityMangaApiTestBinding
    private val api by lazy { MangaApiClient(this) }
    private var running = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMangaApiTestBinding.inflate(layoutInflater)
        setContentView(binding.root)
        top.fumiama.copymanga.tool.InsetsTools.applySystemBars(binding.root)
        binding.apiTestBack.setOnClickListener { finish() }
        binding.apiTestRun.setOnClickListener { runTests() }
    }

    private fun runTests() {
        if (running) return
        val path = binding.apiTestPath.text?.toString()?.trim().orEmpty()
        if (path.isBlank()) {
            Toast.makeText(this, "請輸入 path_word", Toast.LENGTH_SHORT).show()
            return
        }
        running = true
        binding.apiTestResult.text = "測試中…"
        val encoded = URLEncoder.encode(path, "UTF-8")
        val identityStore = MangaIdentityStore(this)
        val spoof = identityStore.spoofIdentity()
        val cases = listOf(
            Case("偽裝 3.1.2 固定特徵", "3.1.2", spoof, true),
            Case("偽裝 3.0.6 固定特徵", "3.0.6", spoof, true),
            Case("傳統 3.1.2 隨機特徵", "3.1.2", identityStore.traditionalIdentity(), true),
            Case("偽裝 3.1.2 無簽章", "3.1.2", spoof, false),
            Case("空白特徵 3.1.2", "3.1.2", MangaIdentity("", "", ""), true)
        )
        Thread {
            val lines = mutableListOf<String>()
            val state = MangaRiskStore(this).networkState()
            lines += "傳輸：${state.transport}｜行動網路可用：${state.cellularAvailable}\n" +
                "目前偽裝指紋：${spoof.deviceInfo} / ${spoof.device} / ${spoof.pseudoid}"
            cases.forEach { case ->
                val label = "${case.label} [v=${case.version}, sig=${case.includeSignature}]"
                try {
                    val results = api.getResults(
                        "/api/v3/comic2/$encoded",
                        params = mapOf("in_mainland" to "true", "request_id" to "", "platform" to "3"),
                        cacheTtlMs = 0,
                        forceRefresh = true,
                        versionOverride = case.version,
                        identityOverride = case.identity,
                        includeSignature = case.includeSignature
                    )
                    val body = results.toString()
                    val comic = MangaModels.parseComicDetail(results).comic
                    val sha = MessageDigest.getInstance("SHA-256")
                        .digest(body.toByteArray(Charsets.UTF_8))
                        .joinToString("") { "%02x".format(it) }.take(12)
                    lines += "✔ $label\n   code=200 len=${body.length} sha=$sha\n   name=${comic.name} groups=${results.optJSONObject("groups")?.length() ?: 0}"
                } catch (error: MangaApiException) {
                    lines += "✘ $label\n   code=${error.code ?: "-"} wait=${error.waitSeconds ?: "-"} risk=${error.riskControlled}\n   ${error.message.take(120)}"
                } catch (error: Exception) {
                    lines += "✘ $label\n   ${error.message ?: error.javaClass.simpleName}"
                }
            }
            runOnUiThread {
                running = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                binding.apiTestResult.text = lines.joinToString("\n\n")
            }
        }.start()
    }

    private data class Case(
        val label: String,
        val version: String,
        val identity: MangaIdentity,
        val includeSignature: Boolean
    )
}
