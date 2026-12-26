package top.fumiama.copymangaweb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import top.fumiama.copymangaweb.tool.NovelVerticalPager

class NovelVerticalPagerTest {
    @Test
    fun paragraphsTrimAndSplitLineBreaks() {
        val result = NovelVerticalPager.paragraphs("　第一段\r\n\r\n 第二段 \n\n　\n第三段")

        assertEquals(listOf("第一段", "第二段", "第三段"), result)
    }

    @Test
    fun paginateStartsNewColumnPerParagraphAndGroupsPages() {
        val pages = NovelVerticalPager.paginate(listOf("甲乙丙丁戊己庚辛", "壬癸"), rows = 4, columns = 2)

        assertEquals(2, pages.size)
        assertEquals(listOf(0, 6), pages.map { it.start })
        assertEquals(
            listOf("　　甲乙", "丙丁戊己", "庚辛", "　　壬癸"),
            pages.flatMap { it.columns }.map { it.text }
        )
        assertEquals(listOf(0, 2, 6, 9), pages.flatMap { it.columns }.map { it.start })
    }

    @Test
    fun paginateAvoidsClosingAtColumnStartAndOpeningAtColumnEnd() {
        val closing = NovelVerticalPager.paginate(listOf("甲乙丙。丁戊己庚辛"), rows = 5, columns = 10)
        val closingCols = closing[0].columns.map { it.text.removePrefix(NovelVerticalPager.INDENT) }
        assertFalse(closingCols.any { it.startsWith("。") })
        assertEquals("甲乙丙。丁戊己庚辛", closingCols.joinToString(""))

        val opening = NovelVerticalPager.paginate(listOf("甲乙（丙丁戊己庚"), rows = 5, columns = 10)
        val openingCols = opening[0].columns.map { it.text.removePrefix(NovelVerticalPager.INDENT) }
        assertFalse(openingCols.any { it.endsWith("（") })
        assertEquals("甲乙（丙丁戊己庚", openingCols.joinToString(""))
    }

    @Test
    fun paginateWithThreeRowsKeepsEveryColumnWithinLimit() {
        val cols = NovelVerticalPager.paginate(listOf("甲乙丙丁戊"), rows = 3, columns = 10)
            .flatMap { it.columns }.map { it.text }

        assertEquals(listOf("　　甲", "乙丙丁", "戊"), cols)
    }

    @Test
    fun paginateNeverSplitsSurrogatePairs() {
        val cols = NovelVerticalPager.paginate(listOf("甲𠮷乙丙"), rows = 4, columns = 10)
            .flatMap { it.columns }.map { it.text }

        assertEquals(listOf("　　甲𠮷", "乙丙"), cols)
    }

    @Test
    fun pageForOffsetClampsToContainingPage() {
        val pages = NovelVerticalPager.paginate(listOf("甲乙丙丁戊己庚辛", "壬癸"), rows = 4, columns = 2)

        assertEquals(0, NovelVerticalPager.pageForOffset(pages, 0))
        assertEquals(0, NovelVerticalPager.pageForOffset(pages, 5))
        assertEquals(1, NovelVerticalPager.pageForOffset(pages, 6))
        assertEquals(1, NovelVerticalPager.pageForOffset(pages, 9999))
        assertEquals(0, NovelVerticalPager.pageForOffset(emptyList(), 10))
    }
}
