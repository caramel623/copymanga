package top.fumiama.copymangaweb.tool

data class VerticalColumn(val text: String, val start: Int)

data class VerticalPage(val columns: List<VerticalColumn>, val start: Int)

object NovelVerticalPager {
    const val INDENT = "\u3000\u3000"
    private const val CLOSING = "，。、；：？！）》」』】〕｝”’…—,.;:?!)]}"
    private const val OPENING = "（《「『【〔｛“‘([{"

    fun paragraphs(text: String): List<String> =
        text.replace("\r\n", "\n").replace('\r', '\n')
            .split('\n')
            .map { it.trim().trim('\u3000', '\u00A0') }
            .filter { it.isNotEmpty() }

    fun paginate(paragraphs: List<String>, rows: Int, columns: Int): List<VerticalPage> {
        val maxRows = rows.coerceAtLeast(3)
        val maxColumns = columns.coerceAtLeast(1)
        val allColumns = ArrayList<VerticalColumn>()
        var offset = 0
        for (paragraph in paragraphs) {
            if (paragraph.isEmpty()) {
                offset++
                continue
            }
            var index = 0
            var first = true
            while (index < paragraph.length) {
                val capacity = if (first) maxRows - INDENT.length else maxRows
                val end = breakColumn(paragraph, index, codePointEnd(paragraph, index, capacity))
                val chunk = paragraph.substring(index, end)
                allColumns += VerticalColumn(if (first) INDENT + chunk else chunk, offset + index)
                index = end
                first = false
            }
            offset += paragraph.length + 1
        }
        if (allColumns.isEmpty()) return listOf(VerticalPage(emptyList(), 0))
        return allColumns.chunked(maxColumns).map { cols -> VerticalPage(cols, cols.first().start) }
    }

    private fun codePointEnd(text: String, start: Int, capacity: Int): Int {
        var end = start
        var count = 0
        while (end < text.length && count < capacity) {
            end += Character.charCount(text.codePointAt(end))
            count++
        }
        return end
    }

    private fun breakColumn(text: String, start: Int, limit: Int): Int {
        var end = limit
        if (end >= text.length) return end
        val minEnd = start + Character.charCount(text.codePointAt(start))
        while (end > minEnd) {
            val lastStart = previousCodePointStart(text, end, start)
            if (text[end] in CLOSING || text[lastStart] in OPENING) end = lastStart else break
        }
        return end
    }

    private fun previousCodePointStart(text: String, end: Int, start: Int): Int =
        if (end - 2 >= start && text[end - 1].isLowSurrogate() && text[end - 2].isHighSurrogate()) end - 2
        else end - 1

    fun pageForOffset(pages: List<VerticalPage>, offset: Int): Int {
        var page = 0
        for (index in pages.indices) {
            if (pages[index].start <= offset) page = index else break
        }
        return page
    }
}
