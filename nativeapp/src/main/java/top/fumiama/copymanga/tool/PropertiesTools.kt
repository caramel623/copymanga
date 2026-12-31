package top.fumiama.copymanga.tool

import java.io.File
import java.io.InputStream
import java.util.Properties

class PropertiesTools(private val f: File) : Properties() {
    init {
        if (!f.exists()) {
            f.parentFile?.mkdirs()
            createNew(f)
        }
        if (f.isFile) runCatching { f.inputStream().use { loadFromXML(it) } }
    }

    operator fun get(key: String): String = getProperty(key) ?: "null"

    operator fun set(key: String, value: String) {
        setProperty(key, value)
        store()
    }

    fun store() {
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, "${f.name}.tmp")
        tmp.outputStream().use { storeToXML(it, "store") }
        if (!tmp.renameTo(f)) {
            f.writeBytes(tmp.readBytes())
            tmp.delete()
        }
    }

    private fun createNew(file: File) {
        file.createNewFile()
        file.outputStream().use { storeToXML(it, "store") }
    }
}

class LegacyAppSettings(context: android.content.Context) {
    private val file = File(context.filesDir, "settings.properties")
    private val properties = Properties().apply {
        if (file.isFile) runCatching { file.inputStream().use { loadFromXML(it) } }
    }

    fun mergeFrom(imported: Properties) {
        imported.stringPropertyNames().forEach { key ->
            properties.setProperty(key, imported.getProperty(key))
        }
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.outputStream().use { properties.storeToXML(it, "store") }
        if (!tmp.renameTo(file)) {
            file.writeBytes(tmp.readBytes())
            tmp.delete()
        }
    }
}
