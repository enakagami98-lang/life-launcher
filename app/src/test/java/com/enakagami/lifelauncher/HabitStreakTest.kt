package com.enakagami.lifelauncher

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/** 習慣の継続日数（曜日を決めた習慣は、やる日だけ数える） */
class HabitStreakTest {
    // 2026-12-07 は月曜日
    private val mon = LocalDate.of(2026, 12, 7)
    private val mwf = setOf(1, 3, 5)
    private fun days(vararg d: LocalDate) = d.map { it.toString() }.toSet()

    @Test fun everyDay() {
        val done = days(mon, mon.plusDays(1), mon.plusDays(2))
        assertEquals(3, habitStreakOf(done, null, mon.plusDays(2)))
        // 今日まだでも昨日まで続いていれば途切れない
        assertEquals(3, habitStreakOf(done, null, mon.plusDays(3)))
        // 昨日やっていなければ0
        assertEquals(0, habitStreakOf(done, null, mon.plusDays(4)))
    }

    @Test fun mwfOneWeekIsThree() {
        val done = days(mon, mon.plusDays(2), mon.plusDays(4))
        assertEquals(3, habitStreakOf(done, mwf, mon.plusDays(4)))
        // 土日はやらない日なので途切れない
        assertEquals(3, habitStreakOf(done, mwf, mon.plusDays(6)))
        // 次の月曜、まだチェックしていなくても今日のうちは3のまま
        assertEquals(3, habitStreakOf(done, mwf, mon.plusDays(7)))
    }

    @Test fun mwfTwoWeeksIsSix() {
        val done = days(mon, mon.plusDays(2), mon.plusDays(4), mon.plusDays(7), mon.plusDays(9), mon.plusDays(11))
        assertEquals(6, habitStreakOf(done, mwf, mon.plusDays(11)))
    }

    @Test fun mwfMissedWednesdayBreaks() {
        val done = days(mon, mon.plusDays(4))
        // 水曜をやらなかったので、金曜からの1
        assertEquals(1, habitStreakOf(done, mwf, mon.plusDays(4)))
        // 金曜の次の月曜を逃すと、火曜には0
        assertEquals(0, habitStreakOf(done, mwf, mon.plusDays(8)))
    }

    @Test fun offDayCheckIsNotCounted() {
        val done = days(mon, mon.plusDays(1), mon.plusDays(2))
        assertEquals(2, habitStreakOf(done, mwf, mon.plusDays(2)))
    }
}
