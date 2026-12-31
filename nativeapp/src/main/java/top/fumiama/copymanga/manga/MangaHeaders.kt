package top.fumiama.copymanga.manga

import android.content.Context
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random

enum class MangaNetworkMode { SPOOF, TRADITIONAL }

data class MangaIdentity(
    val device: String,
    val deviceInfo: String,
    val pseudoid: String
)

class MangaIdentityStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("manga_identity", Context.MODE_PRIVATE)

    fun spoofIdentity(): MangaIdentity {
        val device = prefs.getString("device", null)?.takeIf { it.isNotBlank() } ?: generateDevice().also {
            prefs.edit().putString("device", it).apply()
        }
        val deviceInfo = prefs.getString("device_info", null)?.takeIf { it.isNotBlank() } ?: "Android-generic".also {
            prefs.edit().putString("device_info", it).apply()
        }
        val pseudoid = prefs.getString("pseudoid", null)?.takeIf { it.isNotBlank() } ?: generatePseudoId().also {
            prefs.edit().putString("pseudoid", it).apply()
        }
        return MangaIdentity(device, deviceInfo, pseudoid)
    }

    fun traditionalIdentity(): MangaIdentity = MangaIdentity(
        device = generateDevice(),
        deviceInfo = generateDeviceInfo(),
        pseudoid = generatePseudoId()
    )

    companion object {
        private const val ALPHANUM = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"

        fun generateDevice(): String = randomString(16)
        fun generatePseudoId(): String = randomString(16)
        fun generateDeviceInfo(): String =
            "${Random.nextInt(1000000, 10000000)}V-${Random.nextInt(1000, 10000)}"

        private fun randomString(length: Int): String =
            (0 until length).map { ALPHANUM[Random.nextInt(ALPHANUM.length)] }.joinToString("")
    }
}

object MangaHeaders {
    const val AUTH_KEY = "3af08590311032efe0660550a0563a53"
    private val VERSION_CODES = mapOf("3.1.2" to "86", "3.1.1" to "85", "3.0.9" to "83")

    fun umString(key: String = AUTH_KEY): String =
        MessageDigest.getInstance("MD5").digest(key.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    fun sign(timestamp: String, key: String = AUTH_KEY): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(timestamp.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    fun versionCode(version: String): String? = VERSION_CODES[version.trim()]

    fun buildHeaders(
        version: String,
        identity: MangaIdentity,
        token: String? = null,
        nowMillis: Long = System.currentTimeMillis(),
        versionCodeOverride: String? = null,
        includeSignature: Boolean = true
    ): Map<String, String> {
        val timestamp = (nowMillis / 1000).toString()
        val headers = linkedMapOf(
            "Accept" to "application/json",
            "Content-Type" to "application/x-www-form-urlencoded",
            "accept-language" to "",
            "User-Agent" to "COPY/$version",
            "source" to "copyApp",
            "version" to version,
            "platform" to "3",
            "region" to "0",
            "webp" to "1",
            "dt" to utc8Date(nowMillis),
            "referer" to "com.copymanga.app-$version",
            "device" to identity.device,
            "deviceinfo" to identity.deviceInfo,
            "pseudoid" to identity.pseudoid,
            "umstring" to umString(),
            "authorization" to (token?.takeIf { it.isNotBlank() }?.let { "Token $it" } ?: "Token")
        )
        val versionCode = versionCodeOverride ?: versionCode(version)
        if (!versionCode.isNullOrBlank()) headers["versioncode"] = versionCode
        if (includeSignature) {
            headers["X-Auth-Timestamp"] = timestamp
            headers["X-Auth-Signature"] = sign(timestamp)
        }
        return headers
    }

    fun utc8Date(nowMillis: Long): String = SimpleDateFormat("yyyy.MM.dd", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("GMT+8")
    }.format(Date(nowMillis))
}
