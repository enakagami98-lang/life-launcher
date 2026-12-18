package com.enakagami.lifelauncher

import java.text.Normalizer

/**
 * 今日の言葉の「発言者」と「分野」の色分けと検索（2026-12-19 ユーザーの依頼）。
 * - 色はどれも白を混ぜたような薄い色（PASTELS）。文字は背景の明るさに関係なく濃い紺（TagInk）
 * - 色は「その名前が最初に出てきた順」（古い言葉から）で決める → 名前ごとに別の色になり、言葉を足しても変わらない
 * - 検索は「すべて／言葉／発言者／分野」で調べる場所を分ける。大文字小文字・全角半角は区別しない
 */
object QuoteTags {
    /** 白を混ぜた薄い色（0xAARRGGBB）。ピンク→桃→クリーム→黄緑→ミント→水色→空色→藤→薄紫→ローズ→ベージュ→灰青 */
    val PASTELS = listOf(
        0xFFF9D5D3, 0xFFFBE2CC, 0xFFFAF0C4, 0xFFE3F1CD, 0xFFCDEDDD, 0xFFCDEBEF,
        0xFFD4E3F7, 0xFFDCD9F5, 0xFFEBD6F2, 0xFFF6D6E5, 0xFFEDE4D3, 0xFFDCE3EA,
    ).map { it.toInt() }
    val TAG_INK = 0xFF16213E.toInt()

    /** 発言者の名前 → 色。空の名前は入れない */
    fun speakerColors(quotes: List<Quote>): Map<String, Int> = colorsOf(quotes) { it.by }
    /** 分野の名前 → 色。発言者と同じ色が並ばないよう、6つずらした所から使う */
    fun categoryColors(quotes: List<Quote>): Map<String, Int> = colorsOf(quotes, offset = 6) { it.cat }

    private fun colorsOf(quotes: List<Quote>, offset: Int = 0, key: (Quote) -> String): Map<String, Int> =
        names(quotes, key).withIndex().associate { (i, n) -> n to PASTELS[(i + offset) % PASTELS.size] }

    /** 名前の一覧（最初に出てきた順。同じ名前は1つ） */
    fun names(quotes: List<Quote>, key: (Quote) -> String): List<String> =
        quotes.sortedBy { it.id }.map { key(it).trim() }.filter { it.isNotEmpty() }.distinctBy { norm(it) }

    /** 比べるための形：全角半角をそろえ（NFKC）、小文字にする */
    fun norm(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFKC).lowercase().trim()

    enum class Field { ALL, WORDS, SPEAKER, CATEGORY }

    /**
     * 検索。query は部分一致、pick（発言者・分野の名前のボタン）はその名前と同じものだけ。
     * WORDS は言葉の本文・出どころ・メモ、ALL はそれに発言者と分野も足す
     */
    fun filter(quotes: List<Quote>, field: Field, query: String, pick: String? = null): List<Quote> {
        val q = norm(query)
        val p = pick?.let { norm(it) }
        return quotes.filter { item ->
            val pickOk = when {
                p == null -> true
                field == Field.SPEAKER -> norm(item.by) == p
                field == Field.CATEGORY -> norm(item.cat) == p
                else -> true
            }
            val where = when (field) {
                Field.ALL -> listOf(item.text, item.source, item.note, item.by, item.cat)
                Field.WORDS -> listOf(item.text, item.source, item.note)
                Field.SPEAKER -> listOf(item.by)
                Field.CATEGORY -> listOf(item.cat)
            }
            pickOk && (q.isEmpty() || where.any { norm(it).contains(q) })
        }
    }
}
