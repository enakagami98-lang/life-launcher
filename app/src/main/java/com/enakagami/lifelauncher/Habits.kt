package com.enakagami.lifelauncher

import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/*
 * 習慣の曜日と継続日数（2026-12-14）。
 * ユーザーの考え：「継続は毎日やることと同義じゃない」。
 * 月水金の習慣なら、やる日（月・水・金）だけを数える → 全部できれば1週目で3日、2週目で6日続いたことになる。
 * - days は 1＝月 … 7＝日。null は毎日
 * - やらない日は数えもしないし、途切れもしない（やらない日にチェックしても数えない）
 * - 今日がやる日で、まだチェックしていなくても、今日のうちは途切れない
 */

/** その日がやる日か */
fun habitScheduled(days: Set<Int>?, date: LocalDate): Boolean = days == null || date.dayOfWeek.value in days

/** 何回続けてできているか（done はできた日の "yyyy-MM-dd"） */
fun habitStreakOf(done: Set<String>, days: Set<Int>?, today: LocalDate): Int {
    if (days != null && days.isEmpty()) return 0
    var d = today
    // 今日がやる日でまだなら、昨日から数える（今日のうちは途切れない）
    if (habitScheduled(days, today) && today.toString() !in done) d = today.minusDays(1)
    var n = 0
    // チェックの記録は400日分だけ残しているので、それより前は見ない
    val limit = today.minusDays(401)
    while (d.isAfter(limit)) {
        if (habitScheduled(days, d)) {
            if (d.toString() in done) n++ else break
        }
        d = d.minusDays(1)
    }
    return n
}

/** 「月水金」のような短い曜日の並び（毎日なら null） */
fun habitDaysText(days: Set<Int>?, locale: Locale = Locale.getDefault()): String? {
    if (days == null || days.size >= 7) return null
    val sep = if (locale.language in setOf("ja", "zh", "ko")) "" else " "
    return days.sorted().joinToString(sep) { java.time.DayOfWeek.of(it).getDisplayName(TextStyle.SHORT, locale) }
}
