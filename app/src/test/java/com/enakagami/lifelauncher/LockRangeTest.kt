package com.enakagami.lifelauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

/**
 * おやすみ時間の回の計算（2026-12-16）。
 * 今夜だけ遅らせる（sessionStart・nextStart）と、使えるアプリを朝に外す（endAfter）で使う
 */
class LockRangeTest {
    // 2026-12-14 は月曜日。夜 23:00〜6:00、毎日
    private val night = LockRange(true, 23 * 60, 6 * 60, (1..7).toSet())
    private fun at(d: Int, h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, d, h, m)

    @Test fun 夜の回の始まり() {
        assertEquals(at(14, 23), night.sessionStart(at(14, 23, 30)))
        // 日付をまたいだ朝の部分は、前の日の 23:00 が始まり
        assertEquals(at(14, 23), night.sessionStart(at(15, 2)))
        assertNull(night.sessionStart(at(15, 12)))
    }

    @Test fun 次の回の始まり() {
        assertEquals(at(14, 23), night.nextStart(at(14, 20)))
        // 始まった後は次の日の回
        assertEquals(at(15, 23), night.nextStart(at(14, 23, 10)))
        assertEquals(at(15, 23), night.nextStart(at(15, 7)))
    }

    @Test fun 回の終わり() {
        // 昼に足したら今夜の終わり（翌朝6時）まで、夜中に足したらその夜の終わりまで
        assertEquals(at(15, 6), night.endAfter(at(14, 12)))
        assertEquals(at(15, 6), night.endAfter(at(14, 23, 30)))
        assertEquals(at(15, 6), night.endAfter(at(15, 3)))
        assertEquals(at(16, 6), night.endAfter(at(15, 6)))
    }

    @Test fun 曜日を決めた夜() {
        // 金・土（5, 6）だけ。月曜の昼に足したら金曜の夜の終わり（土曜の朝）まで
        val weekend = night.copy(days = setOf(5, 6))
        assertEquals(at(18, 23), weekend.nextStart(at(14, 12)))
        assertEquals(at(19, 6), weekend.endAfter(at(14, 12)))
        // 土曜の夜中（日曜の朝）は土曜の回
        assertEquals(at(19, 23), weekend.sessionStart(at(20, 1)))
    }

    @Test fun 日付をまたがない夜() {
        // 0:30〜6:00。夜22時に決めると、次の回は翌日の 0:30
        val late = LockRange(true, 30, 6 * 60, (1..7).toSet())
        assertEquals(at(15, 0, 30), late.nextStart(at(14, 22)))
        assertEquals(at(14, 0, 30), late.sessionStart(at(14, 3)))
        assertEquals(at(14, 6), late.endAfter(at(14, 3)))
    }

    @Test fun オフなら何もない() {
        val off = night.copy(enabled = false)
        assertNull(off.nextStart(at(14, 12)))
        assertNull(off.endAfter(at(14, 12)))
    }
}
