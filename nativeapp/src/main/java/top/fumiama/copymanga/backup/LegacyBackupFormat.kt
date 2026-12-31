package top.fumiama.copymanga.backup

import org.json.JSONObject
import java.util.Properties

object LegacyBackupFormat {
    const val FORMAT = "copymanga-backup"
    const val VERSION = 1
    private const val NON_PORTABLE_SETTINGS = "downloadTreeUri"

    fun parseData(json: String): JSONObject {
        val root = JSONObject(json)
        require(root.optString("format") == FORMAT) { "不是 Copy漫畫備份檔" }
        require(root.optInt("version") == VERSION) { "不支援此備份檔版本" }
        return root.getJSONObject("data")
    }

    fun importableSettings(data: JSONObject): Properties = Properties().apply {
        val settings = data.optJSONObject("settings") ?: return@apply
        settings.keys().forEach { key ->
            if (key != NON_PORTABLE_SETTINGS) setProperty(key, settings.optString(key))
        }
    }
}
