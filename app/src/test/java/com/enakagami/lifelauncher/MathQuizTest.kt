package com.enakagami.lifelauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class MathQuizTest {
    @Test
    fun twoDigitTimesTwoDigit_withoutTeensOrRoundNumbers() {
        val rnd = Random(42)
        repeat(5000) {
            val p = MathQuiz.make(rnd)
            val (a, b) = p.text.split(" × ").map { it.toInt() }
            for (n in listOf(a, b)) {
                assertTrue("2桁: $n", n in 21..99)
                assertTrue("1の位が0でない: $n", n % 10 != 0)
            }
            assertTrue("同じ数どうしにしない", a != b)
            assertEquals(a * b, p.answer)
            assertTrue("4桁まで（入力欄は4文字）", p.answer in 1..9999)
        }
    }
}
