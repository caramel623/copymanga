package top.fumiama.copymanga.tool

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.io.File
import java.util.LinkedHashMap
import java.util.LinkedHashSet

class DlRecordStore(baseDir: File) {
    private val gson = Gson()
    private val file = File(baseDir, "dl_record.json")
    private val type = object : TypeToken<LinkedHashMap<String, LinkedHashSet<String>>>() {}.type

    fun contains(comic: String, chapter: String): Boolean = synchronized(lock) {
        load()[comic]?.contains(chapter) ?: false
    }

    fun add(comic: String, chapter: String) = synchronized(lock) {
        val record = load()
        record.getOrPut(comic) { LinkedHashSet() }.add(chapter)
        save(record)
    }

    fun remove(comic: String, chapter: String) = synchronized(lock) {
        val record = load()
        if (record[comic]?.remove(chapter) == true) save(record)
    }

    private fun load(): LinkedHashMap<String, LinkedHashSet<String>> {
        if (!file.isFile) return LinkedHashMap()
        val loaded: Map<String, Set<String>>? = runCatching {
            gson.fromJson<Map<String, Set<String>>>(file.readText(), type)
        }.getOrNull()
        val record = LinkedHashMap<String, LinkedHashSet<String>>()
        loaded?.forEach { (comic, chapters) -> record[comic] = LinkedHashSet(chapters) }
        return record
    }

    private fun save(record: Map<String, Set<String>>) {
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(gson.toJson(record), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    private companion object {
        private val lock = Any()
    }
}
