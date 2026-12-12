package com.jpaver.trianglelist.label

/**
 * テキスト実寸の供給元 (rev3/rev4)。判定 (DxfOverlapAnalyzer) の箱を「実際に描かれる
 * グリフのインク範囲」に一致させるための境界。実装は platform 側に置き、desktop は
 * 描画コードと同じ計測 (同じ TextStyle・同じ整列式) を写す ── 描画が真実、箱はその鏡。
 *
 * heightMm は DXF TEXT height (group code 40)。このアプリの意味論では em サイズ
 * (Android 本体の paint.textSize 系と一貫)。
 */
interface LabelMetrics {

    /**
     * アンカー基準・無回転テキストローカル座標 (DXF Y-up、model mm) のインク矩形。
     * leftMm/rightMm は X、bottomMm/topMm は Y (top > bottom)。
     * 回転は呼び出し側 (DxfOverlapAnalyzer) がアンカー回りに適用する。
     */
    data class InkBox(val leftMm: Double, val rightMm: Double, val bottomMm: Double, val topMm: Double)

    fun inkBoxLocal(text: String, heightMm: Double, alignH: Int, alignV: Int): InkBox

    /**
     * MS Gothic 等幅係数の fallback (platform 非依存)。テストと未較正環境用。
     * この DXF は STYLE で MS Gothic を指定しており (TablesBuilder.kt:194-270)、
     * MS Gothic は完全等幅 (半角 = 0.5em / 全角 = 1.0em) なので係数近似でもかなり正確。
     *
     * heightMm はキャップハイト (DXF group code 40)。em = heightMm × EM_PER_CAP で
     * 幅 = Σ(全角 1.0 / 半角 0.5) × em、高さ = 数字インク実高 (heightMm × DIGIT_INK_PER_CAP)。
     * 半角判定は印刷可能 ASCII (0x20..0x7E) + 半角カナ (0xFF61..0xFF9F)。
     */
    object Approximate : LabelMetrics {
        /**
         * em / 較正基準高。較正基準は QCAD 互換の「'A' インク実高」(RTextRenderer.cpp の
         * アルゴリズム参照 ── テーブル値でなく 'A' の bbox 実測で正規化)。
         * fontTools 実測 (C:/Windows/Fonts/msgothic.ttc): 'A'/'5' インク実高 0.770em → 1/0.770 = 1.299。
         */
        val EM_PER_CAP: Double get() = TextFootprint.EM_PER_CAP // 旧 1.299 (MS Gothic 実測)。ADR 0012 で TextFootprint に統一

        /**
         * 数字インク実高 / 較正基準高。
         *
         * 2026-08-27 較正: 実際に図面へ描かれる MS Gothic のインク実測と突き合わせたところ、
         * 数字の見え高は DXF height の **1.0146 倍**だった (desktop の MeasuredLabelMetrics と
         * 比較、LabelMetricsDivergenceTest)。1.0 のままだと近似の箱が実物より低く、
         * **縦方向の当たりを見逃す**危険側にずれる。実測に合わせて安全側へ寄せる。
         *
         * 幅は逆に近似の方が広め (実測/近似 = 0.95、文字送り基準 vs インク基準の差) で
         * 安全側なので、そのままにしてある。
         */
        val DIGIT_INK_PER_CAP: Double get() = TextFootprint.INK_PER_CAP

        // 外形は TextFootprint だけが決める (ADR 0012)。上の係数は経緯の記録として残す
        override fun inkBoxLocal(text: String, heightMm: Double, alignH: Int, alignV: Int): InkBox =
            TextFootprint.local(text, heightMm, alignH, alignV)

        private fun isHalfWidth(ch: Char): Boolean {
            val code = ch.code
            return code in 0x20..0x7E || code in 0xFF61..0xFF9F
        }
    }
}
