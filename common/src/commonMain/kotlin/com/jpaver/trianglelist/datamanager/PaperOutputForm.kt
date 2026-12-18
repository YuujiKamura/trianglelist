package com.jpaver.trianglelist.datamanager

import com.jpaver.trianglelist.scale.TextSizePolicy

/**
 * 図面出力ダイアログの入力を 1 枚にまとめた値: 開始番号・逆順・図面名 (工事名・路線名・業者名・図面番号)・寸法文字
 * (2026-12-18 ユーザー「図面出力時のインプットフォーム群も、一覧にまとめたい」)。
 * 開始番号は入力中の文字のまま持ち、正しい数になった時だけ紙面の設定 [params] を作る。
 * 図面名は空なら使わない (表題欄が空欄になる)。
 */
data class PaperOutputForm(
    val startNumber: String,
    val reverse: Boolean,
    val project: String,
    val route: String,
    val contractor: String,
    val number: String,
    /** 紙面の寸法文字 mm。null は自動 (前に決めた値、なければ画面の文字から求める)。 */
    val textSizeMm: Float?,
) {
    /** 1 以上の整数なら開始番号、それ以外 (空・0・負・小数・文字) は null。 */
    fun startNumberOrNull(): Int? = startNumber.trim().toIntOrNull()?.takeIf { it >= 1 }

    /** 紙面の設定。開始番号が正しくない間は作らない (書き出せない)。 */
    fun params(singleBandPerSheet: Boolean): PaperGateParams? =
        startNumberOrNull()?.let { PaperGateParams(it, reverse, textSizeMm, singleBandPerSheet) }

    companion object {
        /** 寸法文字の選択肢: 自動 (null)、書き出しの下限から用紙向けの段。 */
        val textSizeChoices: List<Float?> =
            listOf<Float?>(null) + (listOf(DrawingConventions().minimumDimensionTextMm) + TextSizePolicy.PAPER_MM_LADDER)
                .distinct().sorted()

        /** [current] が段に無い値 (CSV で指定した 3.0 mm など) なら、それも選べるように加える。 */
        fun textSizeChoicesWith(current: Float?): List<Float?> {
            if (current == null || current in textSizeChoices) return textSizeChoices
            return listOf<Float?>(null) + (textSizeChoices.filterNotNull() + current).distinct().sorted()
        }
    }
}
