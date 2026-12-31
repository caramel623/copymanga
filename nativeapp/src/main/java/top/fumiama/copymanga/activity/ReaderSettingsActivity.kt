package top.fumiama.copymanga.activity

import android.app.Activity
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.widget.Toast
import top.fumiama.copymanga.databinding.ActivityReaderSettingsBinding
import top.fumiama.copymanga.tool.InsetsTools
import top.fumiama.copymanga.tool.PropertiesTools
import java.io.File

internal fun migrateLegacyReaderDefaults(properties: PropertiesTools) {
    if (properties["readerDefaultsVersion"] == "1") return
    if (properties["vertical"] == "true" && properties["noAnimation"] == "false") {
        properties["noAnimation"] = "true"
    }
    properties["readerDefaultsVersion"] = "1"
}

class ReaderSettingsActivity : Activity() {
    private lateinit var binding: ActivityReaderSettingsBinding
    private lateinit var properties: PropertiesTools
    private val fields = mutableListOf<Triple<String, Spinner, Array<String>>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityReaderSettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        InsetsTools.applySystemBars(binding.root)
        properties = PropertiesTools(File("$filesDir/settings.properties"))
        migrateLegacyReaderDefaults(properties)
        binding.readerSettingsBack.setOnClickListener { finish() }

        add(binding.quality, "quality", arrayOf("原圖", "高 1500px", "中 1000px", "省流 750px"), arrayOf("0", "1500", "1000", "750"), "1500")
        add(binding.preload, "preload", arrayOf("1 張", "3 張", "5 張", "8 張"), arrayOf("1", "3", "5", "8"), "3")
        add(binding.retry, "retry", arrayOf("不重試", "1 次", "2 次", "3 次"), arrayOf("0", "1", "2", "3"), "1")
        add(binding.cache, "cache", arrayOf("開啟", "關閉"), arrayOf("true", "false"), "true")
        add(binding.direction, "r2l", arrayOf("由右至左", "由左至右"), arrayOf("true", "false"), "true")
        add(binding.pageOrientation, "vertical", arrayOf("左右翻頁", "上下連續閱讀"), arrayOf("false", "true"), "false")
        add(binding.mangaVolTurn, "volturn", arrayOf("關閉", "開啟"), arrayOf("false", "true"), "false")
        add(binding.mangaAvoidBars, "mangaAvoidBars", arrayOf("關閉：全螢幕沉浸", "開啟：縮小不擋狀態/底部列"), arrayOf("false", "true"), "true")
        add(binding.novelTheme, "novelTheme", arrayOf("淺色：米白底深色字", "深色：深灰底淺色字", "黑色：純黑底灰白字"), arrayOf("light", "dark", "black"), "light")
        add(binding.ranobeTraditional, "ranobeTraditional", arrayOf("開啟：簡體轉繁體", "關閉：保留原文"), arrayOf("true", "false"), "true")
        add(binding.novelVolTurn, "novelVolTurn", arrayOf("開啟：音量鍵翻頁", "關閉：音量鍵調整音量"), arrayOf("true", "false"), "true")
        add(binding.novelVertical, "novelVertical", arrayOf("關閉：橫式（由左至右）", "開啟：直式（由右至左）"), arrayOf("false", "true"), "false")
        add(binding.novelAvoidBars, "novelAvoidBars", arrayOf("開啟：縮小不擋狀態/底部列", "關閉：全螢幕沉浸"), arrayOf("true", "false"), "true")

        binding.save.setOnClickListener {
            fields.forEach { (key, spinner, values) -> properties[key] = values[spinner.selectedItemPosition] }
            Toast.makeText(this, "設定已儲存", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    private fun add(spinner: Spinner, key: String, labels: Array<String>, values: Array<String>, default: String) {
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, labels).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        val current = properties[key].takeUnless { it == "null" } ?: default
        spinner.setSelection(values.indexOf(current).coerceAtLeast(0))
        fields += Triple(key, spinner, values)
    }
}
