package top.fumiama.copymangaweb.backup

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Properties
import java.util.TimeZone

object LegacyBackupFormat {
    const val FORMAT = "copymanga-backup"
    const val VERSION = 1
    private val NON_PORTABLE_SETTINGS = setOf("downloadTreeUri")

    fun build(data: JSONObject, exportedAt: Long, appVersion: String): String = JSONObject().apply {
        put("format", FORMAT)
        put("version", VERSION)
        put("exportedAt", isoTime(exportedAt))
        put("appVersion", appVersion)
        put("data", data)
    }.toString(2)

    fun parseData(json: String): JSONObject {
        val root = JSONObject(json)
        require(root.optString("format") == FORMAT) { "不是 Copy漫畫備份檔" }
        require(root.optInt("version") == VERSION) { "不支援此備份檔版本" }
        return root.getJSONObject("data")
    }

    fun suggestedFileName(now: Long = System.currentTimeMillis()): String =
        "copymanga_backup_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(now))}.cmbackup"

    fun portableSettings(properties: Properties): JSONObject = JSONObject().apply {
        properties.stringPropertyNames().sorted().forEach { key ->
            if (key !in NON_PORTABLE_SETTINGS) put(key, properties.getProperty(key))
        }
    }

    private fun isoTime(time: Long): String = SimpleDateFormat(
        "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US
    ).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }.format(Date(time))
}
