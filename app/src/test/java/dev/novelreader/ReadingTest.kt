package dev.novelreader

import org.junit.Assert.*
import org.junit.Test

class ReadingTest {
    @Test fun mergesWrapsAndPreservesBlankLines() {
        assertEquals("We crossed the bridge.\n\nIt was late.",
            mergeLines("We crossed\r\nthe bridge.\r\n  \r\nIt was\nlate."))
    }

    @Test fun rejoinsHyphenatedWordsWithoutRemovingInlineHyphens() {
        assertEquals("A well-lit библиотека", mergeLines("A well-lit библио-\nтека"))
    }

    @Test fun sortsRowsThenColumnsAndUsesParagraphGaps() {
        assertEquals("A long sentence.\n\nAnother.", paragraphs(listOf(
            Fragment(Block(0, 60, 30, 70), "Another."),
            Fragment(Block(50, 0, 80, 10), "long"),
            Fragment(Block(0, 0, 40, 10), "A"),
            Fragment(Block(0, 12, 100, 22), "sentence.")
        )))
    }

    @Test fun followsConnectedNeighboursAndExcludesSeparateColumns() {
        assertEquals(Block(0, 0, 80, 40), largestCluster(listOf(
            Block(0, 0, 35, 10), Block(90, 0, 120, 25),
            Block(50, 30, 80, 40), Block(30, 15, 60, 25)
        )))
        assertNull(largestCluster(emptyList()))
    }

    private fun threeLines(sp: Float) = (1..3).map { Line((it * sp).toInt(), it * 20) }

    @Test fun shrinksOnlyAsFarAsNecessaryBeforeGrowing() {
        val fit = fitText(20f, 12f, 48, 80, measure = ::threeLines)
        assertEquals(Fit(16f, 48, listOf(0..2)), fit)
    }

    @Test fun growsAtMinimumSize() {
        assertEquals(Fit(12f, 36, listOf(0..2)),
            fitText(20f, 12f, 18, 60, measure = ::threeLines))
    }

    @Test fun pagesKeepEveryLineOnceWithinScreenHeight() {
        val lines = listOf(Line(13, 9), Line(29, 13), Line(42, 17), Line(56, 20))
        val fit = fitText(14f, 12f, 18, 28) { lines }
        assertEquals(28, fit.height)
        assertEquals(listOf(0..0, 1..1, 2..3), fit.pages)
        assertEquals(lines.indices.toList(), fit.pages.flatMap { it.toList() })
    }

    @Test fun optionalShortPagesRespectLineEnds() {
        assertEquals(listOf(0..1, 2..2), fitText(15f, 10f, 100, 100, 40, ::threeLines).pages)
    }
}
