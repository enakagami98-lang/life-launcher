package com.enakagami.lifelauncher

import org.junit.Assert.assertEquals
import org.junit.Test

/** 今日の言葉の改行：18文字ごと（全角1・半角0.5）、自分で入れた改行はそのまま、英単語の途中では切らない */
class QuoteWrapTest {
    @Test fun japaneseEvery18() {
        val s = "あ".repeat(40)
        assertEquals(listOf("あ".repeat(18), "あ".repeat(18), "あ".repeat(4)), QuoteWrap.wrap(s).split("\n"))
    }

    @Test fun shortStaysOneLine() {
        assertEquals("一日一歩", QuoteWrap.wrap("一日一歩"))
        assertEquals("あ".repeat(18), QuoteWrap.wrap("あ".repeat(18)))
    }

    @Test fun ownNewlineResetsCount() {
        val s = "あ".repeat(10) + "\n" + "い".repeat(20)
        assertEquals(listOf("あ".repeat(10), "い".repeat(18), "いい"), QuoteWrap.wrap(s).split("\n"))
    }

    @Test fun halfWidthCountsHalf() {
        // 半角36文字で1行
        assertEquals("a".repeat(36), QuoteWrap.wrap("a".repeat(36)))
        assertEquals(2, QuoteWrap.wrap("a".repeat(37)).split("\n").size)
    }

    @Test fun englishBreaksAtSpace() {
        val s = "Stay hungry, stay foolish and keep going"
        val lines = QuoteWrap.wrap(s).split("\n")
        assertEquals(s, lines.joinToString(""))
        lines.dropLast(1).forEach { assert(it.endsWith(" ")) { "単語の途中で切れている: $lines" } }
    }
}
