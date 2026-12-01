package com.enakagami.lifelauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** 単語帳：答えの判定と、問題の選び方 */
class VocabTest {
    @Test fun sameAnswerIsCorrect() {
        assertTrue(Vocab.isCorrect("apple", "apple"))
        assertTrue(Vocab.isCorrect(" Apple ", "apple"))
        assertTrue(Vocab.isCorrect("ＡＰＰＬＥ", "apple"))          // 全角でもよい
        assertTrue(Vocab.isCorrect("1192", "１１９２"))
        assertTrue(Vocab.isCorrect("鎌倉幕府", "鎌倉 幕府"))         // 空白の違いは気にしない
        assertTrue(Vocab.isCorrect("りんご", "りんご。"))
    }

    @Test fun anyOfSeveralAnswers() {
        assertTrue(Vocab.isCorrect("りんご", "りんご/林檎"))
        assertTrue(Vocab.isCorrect("林檎", "りんご／林檎"))
        assertTrue(Vocab.isCorrect("ringo", "りんご、ringo"))
    }

    @Test fun wrongAnswer() {
        assertFalse(Vocab.isCorrect("", "apple"))
        assertFalse(Vocab.isCorrect("appl", "apple"))
        assertFalse(Vocab.isCorrect("banana", "apple/りんご"))
    }

    @Test fun pickAvoidsLastAndPrefersMissed() {
        assertNull(Vocab.pick(emptyList(), null))
        val one = listOf(VocabCard(1, "a", "b"))
        assertEquals(1L, Vocab.pick(one, 1L)!!.id)                    // 1つしかなければ同じ問題でよい
        val cards = listOf(VocabCard(1, "a", "b", 0), VocabCard(2, "c", "d", 5), VocabCard(3, "e", "f", 0))
        val rnd = Random(42)
        val counts = mutableMapOf<Long, Int>()
        repeat(3000) {
            val c = Vocab.pick(cards, 3L, rnd)!!
            assertNotEquals(3L, c.id)                                  // さっきの問題は出さない
            counts[c.id] = (counts[c.id] ?: 0) + 1
        }
        assertTrue("忘れた問題ほど出やすい $counts", (counts[2] ?: 0) > (counts[1] ?: 0) * 5)
    }
}
