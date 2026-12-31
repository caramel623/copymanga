package top.fumiama.copymangaweb.tool

import android.content.Context
import android.net.Uri
import java.io.File

object SiteConfig {
    const val DEFAULT_URL = "https://www.mangacopy.com/"

    fun get(context: Context): String {
        val saved = PropertiesTools(File("${context.filesDir}/settings.properties"))["siteUrl"]
        return normalize(saved.takeUnless { it == "null" } ?: DEFAULT_URL) ?: DEFAULT_URL
    }

    fun normalize(value: String): String? {
        val input = value.trim().let { if (it.contains("://")) it else "https://$it" }
        val uri = Uri.parse(input)
        if (uri.scheme !in listOf("http", "https") || uri.host.isNullOrBlank()) return null
        return "${uri.scheme}://${uri.host}${if (uri.port != -1) ":${uri.port}" else ""}/"
    }

    fun isAllowed(context: Context, url: String): Boolean {
        val expected = Uri.parse(get(context))
        val target = Uri.parse(url)
        val expectedHost = expected.host?.removePrefix("www.") ?: return false
        val targetHost = target.host?.removePrefix("www.") ?: return false
        if (expectedHost != targetHost) return false
        if (expected.scheme != target.scheme) return false
        val expectedPort = expected.port.takeIf { it != -1 }
            ?: if (expected.scheme == "https") 443 else 80
        val targetPort = target.port.takeIf { it != -1 }
            ?: if (target.scheme == "https") 443 else 80
        return expectedPort == targetPort
    }
}
