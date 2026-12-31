package top.fumiama.copymanga.manga

import top.fumiama.copymanga.tool.MangaReadingRecord

object MangaSorting {
    const val SHELF_UPDATED = "-datetime_updated"
    const val SHELF_COLLECTED = "-datetime_modifier"
    const val SHELF_BROWSED = "-datetime_browse"

    fun shelfOrdering(key: String?): String = when (key) {
        "collected" -> SHELF_COLLECTED
        "browsed", "read" -> SHELF_BROWSED
        else -> SHELF_UPDATED
    }

    fun sortChapters(items: List<MangaChapter>, descending: Boolean): List<MangaChapter> {
        val comparator = compareBy<MangaChapter> { it.ordered }
            .thenBy { it.index }
            .thenBy { it.datetimeCreated }
        return if (descending) items.sortedWith(comparator.reversed()) else items.sortedWith(comparator)
    }

    fun sortHistory(records: List<MangaReadingRecord>, byUpdated: Boolean): List<MangaReadingRecord> =
        if (byUpdated) {
            records.sortedWith(
                compareByDescending<MangaReadingRecord> { it.comicUpdatedAt }.thenByDescending { it.updatedAt }
            )
        } else {
            records.sortedByDescending { it.updatedAt }
        }
}
