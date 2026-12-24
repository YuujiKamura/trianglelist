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
    /** 縮尺の最小分母 (最大縮尺、例 100.0 = 1:100)。null は自動。 */
    val scaleMinDen: Double? = null,
    /** 縮尺の最大分母 (最小縮尺、例 250.0 = 1:250)。null は自動。 */
    val scaleMaxDen: Double? = null,
    /** 面積計算表のページを図面に付ける。 */
    val areaTable: Boolean = true,
) {
    /** 1 以上の整数なら開始番号、それ以外 (空・0・負・小数・文字) は null。 */
    fun startNumberOrNull(): Int? = startNumber.trim().toIntOrNull()?.takeIf { it >= 1 }

    /** 紙面の設定。開始番号が正しくない間は作らない (書き出せない)。 */
    fun params(singleBandPerSheet: Boolean): PaperGateParams? =
        startNumberOrNull()?.let {
            PaperGateParams(
                startNumber = it,
                reverse = reverse,
                textSizeMm = textSizeMm,
                singleBandPerSheet = singleBandPerSheet,
                scaleMinDen = scaleMinDen,
                scaleMaxDen = scaleMaxDen,
                areaTable = areaTable,
            )
        }

    companion object {
        /** CAD 製図基準 (国土交通省 令和7年12月) 1-5-11 の文字の高さ (紙面 mm)。 */
        val standardTextSizes: List<Float> =
            listOf(DrawingConventions().minimumDimensionTextMm) + TextSizePolicy.PAPER_MM_LADDER

        /** 寸法文字の選択肢: 自動 (null)、書き出しの下限から用紙向けの段。 */
        val textSizeChoices: List<Float?> =
            listOf<Float?>(null) + standardTextSizes
                .distinct().sorted()

        /**
         * A+/A- で [currentMm] から 1 段動かした寸法文字の大きさ。それ以上動かせなければ null。
         * 段は CAD 製図基準 (国土交通省 令和7年12月) 1-5-11 の 1.8〜20 mm。段に無い値からは隣の段へ寄せる。
         */
        fun stepTextSizeMm(currentMm: Float, increase: Boolean): Float? {
            val sizes = standardTextSizes
            return if (increase) sizes.firstOrNull { it > currentMm + 0.001f }
            else sizes.lastOrNull { it < currentMm - 0.001f }
        }

        /** [mm] 以上でいちばん小さい段。最大の段を超えるなら最大の段。自動の寸法文字の大きさに使う。 */
        fun roundUpTextSizeMm(mm: Float): Float =
            standardTextSizes.firstOrNull { it >= mm - 0.01f } ?: standardTextSizes.last()

        /** 縮尺の選択肢: 自動 (null) + 標準縮尺分母。 */
        val scaleChoices: List<Double?> = listOf<Double?>(null) + PaperLayoutPlanner.STANDARD_SCALES

        /** [current] が段に無い値 (CSV で指定した 3.0 mm など) なら、それも選べるように加える。 */
        fun textSizeChoicesWith(current: Float?): List<Float?> {
            if (current == null || current in textSizeChoices) return textSizeChoices
            return listOf<Float?>(null) + (textSizeChoices.filterNotNull() + current).distinct().sorted()
        }

        /** [current] が標準縮尺に無い場合も選べるように加える。 */
        fun scaleChoicesWith(current: Double?): List<Double?> {
            if (current == null || current in scaleChoices) return scaleChoices
            return listOf<Double?>(null) + (scaleChoices.filterNotNull() + current).distinct().sorted()
        }
    }
}
