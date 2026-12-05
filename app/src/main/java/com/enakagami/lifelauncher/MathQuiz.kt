package com.enakagami.lifelauncher

import kotlin.random.Random

/**
 * ロック解除のときに出す算数の問題（2026-12-05 に復活）。
 * 2桁 × 2桁 の掛け算を1問。ユーザーの依頼で、キリの悪い数だけを使う：
 * - 10〜19 は使わない（簡単になりすぎるため）
 * - 1の位が 0 の数（20, 30, …）は使わない
 * つまり 21〜99 のうち 1の位が 1〜9 の数（72通り）から2つ選ぶ。答えは 441〜9801。
 */
data class MathProblem(val text: String, val answer: Int)

object MathQuiz {
    /** 使う数：21〜99 で 1の位が 0 でないもの */
    val NUMBERS: List<Int> = (21..99).filter { it % 10 != 0 }

    fun make(rnd: Random = Random.Default): MathProblem {
        val a = NUMBERS[rnd.nextInt(NUMBERS.size)]
        var b = NUMBERS[rnd.nextInt(NUMBERS.size)]
        // 同じ数どうし（二乗）は覚えている人もいるので避ける
        while (b == a) b = NUMBERS[rnd.nextInt(NUMBERS.size)]
        return MathProblem("$a × $b", a * b)
    }
}
