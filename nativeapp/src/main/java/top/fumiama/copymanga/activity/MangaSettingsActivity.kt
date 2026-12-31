package top.fumiama.copymanga.activity

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Toast
import top.fumiama.copymanga.databinding.ActivityMangaSettingsBinding
import top.fumiama.copymanga.tool.PropertiesTools
import java.io.File

class MangaSettingsActivity : Activity() {
    private lateinit var binding: ActivityMangaSettingsBinding
    private lateinit var properties: PropertiesTools
    private val modeValues = arrayOf("spoof", "traditional")
    private val versionValues = arrayOf("3.1.2", "3.0.6")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMangaSettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        top.fumiama.copymanga.tool.InsetsTools.applySystemBars(binding.root)
        properties = PropertiesTools(File("$filesDir/settings.properties"))
        binding.settingsBack.setOnClickListener { finish() }
        binding.settingsMode.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_item,
            arrayOf("偽裝（官方 App 3.1.2）", "傳統（風控輪換）")
        ).apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        binding.settingsVersion.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_item, versionValues.toList()
        ).apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        val mode = properties["mangaNetworkMode"].takeIf { it != "null" } ?: "spoof"
        binding.settingsMode.setSelection(modeValues.indexOf(mode).coerceAtLeast(0))
        val version = properties["mangaSpoofVersion"].takeIf { it != "null" } ?: "3.1.2"
        binding.settingsVersion.setSelection(versionValues.indexOf(version).coerceAtLeast(0))
        binding.settingsSave.setOnClickListener {
            properties["mangaNetworkMode"] = modeValues[binding.settingsMode.selectedItemPosition]
            properties["mangaSpoofVersion"] = versionValues[binding.settingsVersion.selectedItemPosition]
            Toast.makeText(this, "設定已儲存", Toast.LENGTH_SHORT).show()
            finish()
        }
        binding.settingsApiTest.setOnClickListener {
            startActivity(Intent(this, MangaApiTestActivity::class.java))
        }
    }
}
