package com.jpaver.trianglelist.datamanager

/** 紙面出力の関門で決める設定。形式 (DXF / SFC / PDF) を変えてもこの設定で書き出す。 */
data class PaperGateParams(
    val startNumber: Int,
    val reverse: Boolean,
    val textSizeMm: Float?,
    /** 無料版は 1 枚に 1 区間、パス版は複数区間を詰める。 */
    val singleBandPerSheet: Boolean,
    val autoDetailText: Boolean = textSizeMm == null,
    val scaleMinDen: Double? = null,
    val scaleMaxDen: Double? = null,
    val areaTable: Boolean = true,
) {
    /** 開始番号のほかは同じ = 同じ紙面 (開始番号は番号丸の数字だけを変える)。 */
    fun sameLayout(other: PaperGateParams): Boolean = copy(startNumber = other.startNumber) == other
}

/**
 * 紙面出力の関門。通った時の設定と図面の鍵を覚える。
 * 図面が変わる (鍵が変わる) と通っていない扱いになり、もう一度関門を通す。
 */
class PaperGate {
    private var params: PaperGateParams? = null
    private var key: String? = null

    fun pass(params: PaperGateParams, key: String) {
        this.params = params
        this.key = key
    }

    /** 今の図面で関門を通っていればその設定。[keyOf] は設定から今の図面の鍵を作る。 */
    fun current(keyOf: (PaperGateParams) -> String): PaperGateParams? {
        val p = params ?: return null
        return p.takeIf { keyOf(it) == key }
    }

    /**
     * 前に関門で決めた紙面の文字 mm。図面を直して鍵が変わっても残し、通り直す時に使う
     * (関門のあと画面の文字を紙面に合わせるので、画面から求め直すと縮尺の違う路線で変わる)。
     * 文字サイズを選び直す時は [close] で捨てる。
     */
    val decidedTextSizeMm: Float? get() = params?.textSizeMm

    /** 開始番号だけを変える。関門は通ったまま (紙面の鍵に開始番号は入らない)。通っていなければ何もしない。 */
    fun renumber(startNumber: Int) {
        params = params?.copy(startNumber = startNumber)
    }

    fun close() {
        params = null
        key = null
    }
}
