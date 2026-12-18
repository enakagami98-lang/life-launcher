package com.enakagami.lifelauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 言葉の発言者・分野の色分けと検索 */
class QuoteTagsTest {
    private val qs = listOf(
        Quote(1, "一日一歩", by = "チーター", cat = "努力"),
        Quote(2, "Stay hungry, stay foolish", by = "Steve Jobs", source = "スピーチ", cat = "仕事"),
        Quote(3, "継続は力なり", by = "チーター", cat = "努力", note = "毎日の習慣"),
        Quote(4, "名前なし", by = "", cat = ""),
    )

    @Test fun colorsArePastelAndDistinct() {
        val sp = QuoteTags.speakerColors(qs)
        assertEquals(setOf("チーター", "Steve Jobs"), sp.keys)
        assertNotEquals(sp["チーター"], sp["Steve Jobs"])
        // どの色も白に近い（RGB それぞれ 0xC0 以上）
        QuoteTags.PASTELS.forEach { c ->
            listOf(c shr 16 and 0xFF, c shr 8 and 0xFF, c and 0xFF).forEach { assertTrue(it >= 0xC0) }
        }
    }

    @Test fun colorStaysWhenAddingQuotes() {
        val before = QuoteTags.categoryColors(qs)
        val after = QuoteTags.categoryColors(qs + Quote(5, "新しい", cat = "家族"))
        assertEquals(before["努力"], after["努力"])
        assertEquals(before["仕事"], after["仕事"])
    }

    @Test fun searchByWord() {
        assertEquals(listOf(3L), QuoteTags.filter(qs, QuoteTags.Field.WORDS, "継続").map { it.id })
        // 全角・大文字でも見つかる
        assertEquals(listOf(2L), QuoteTags.filter(qs, QuoteTags.Field.WORDS, "ＨＵＮＧＲＹ").map { it.id })
        // メモも言葉として探す
        assertEquals(listOf(3L), QuoteTags.filter(qs, QuoteTags.Field.WORDS, "習慣").map { it.id })
        // 言葉の検索では発言者は見ない
        assertEquals(emptyList<Long>(), QuoteTags.filter(qs, QuoteTags.Field.WORDS, "チーター").map { it.id })
    }

    @Test fun searchBySpeakerAndCategory() {
        assertEquals(listOf(1L, 3L), QuoteTags.filter(qs, QuoteTags.Field.SPEAKER, "チー").map { it.id })
        assertEquals(listOf(2L), QuoteTags.filter(qs, QuoteTags.Field.CATEGORY, "", pick = "仕事").map { it.id })
        assertEquals(listOf(3L), QuoteTags.filter(qs, QuoteTags.Field.SPEAKER, "", pick = "チーター").filter { it.note.isNotEmpty() }.map { it.id })
        assertEquals(listOf(1L, 3L), QuoteTags.filter(qs, QuoteTags.Field.ALL, "努力").map { it.id })
        assertEquals(4, QuoteTags.filter(qs, QuoteTags.Field.ALL, "").size)
    }
}
