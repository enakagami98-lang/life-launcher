package com.enakagami.lifelauncher

import java.text.Normalizer
import kotlin.random.Random

/** 単語帳の問題1つ。front＝問題（表）、back＝答え（裏）。miss が多いほど出やすい（0〜5） */
data class VocabCard(val id: Long, val front: String, val back: String, val miss: Int = 0)

/**
 * ロック解除のときに出す単語帳（2026-12-01、算数の代わり）。
 * 受験生の英単語・資格の用語・年号など、覚えたいことを自分で問題にしておき、開くたびに1問出す。
 * 答え方は2つ：「めくる」（答えを見て、覚えてた／忘れてたを自分で押す）と「入力」（答えを打って正解するまで）
 */
object Vocab {
    /** 次に出す問題。忘れた問題ほど出やすく、さっき出した問題は（ほかにあれば）続けて出さない */
    fun pick(cards: List<VocabCard>, last: Long?, rnd: Random = Random.Default): VocabCard? {
        if (cards.isEmpty()) return null
        val pool = cards.filter { it.id != last }.ifEmpty { cards }
        val weights = pool.map { 1 + it.miss * 2 }
        var r = rnd.nextInt(weights.sum())
        pool.forEachIndexed { i, c -> r -= weights[i]; if (r < 0) return c }
        return pool.last()
    }

    /**
     * 入力した答えが合っているか。大文字小文字・空白・全角半角・前後の句読点の違いは気にしない。
     * 答えに「/」「、」「,」で区切って複数書いておくと、どれか1つで正解
     */
    fun isCorrect(input: String, back: String): Boolean {
        val a = norm(input)
        if (a.isEmpty()) return false
        return back.split('/', '／', '、', ',', '，').map { norm(it) }.filter { it.isNotEmpty() }.any { it == a } || norm(back) == a
    }

    private fun norm(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFKC).lowercase()
            .filterNot { it.isWhitespace() }
            .trim('.', '。', '!', '！', '?', '？')
}
