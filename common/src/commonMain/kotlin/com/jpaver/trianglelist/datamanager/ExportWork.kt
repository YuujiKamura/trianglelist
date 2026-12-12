package com.jpaver.trianglelist.datamanager

import kotlin.time.TimeSource

/**
 * DXF 書き出し 1 回の仕事量の数え口 (ExportBudgetTest)。
 *
 * 合否は回数で決める。区間ごとの時間 (phaseNanos) は「縮尺:」の行より前に何が時間を食うかを
 * 記録するためだけに持つ。区間は入れ子になる: UNTIL_SCALE ⊃ ROUTE ⊃ ARRANGE・SCENE・SIGNS、SCENE ⊃ FLAGS。
 */
data class ExportWork(
    /** 帯の配置 (scene) を組み立てた回数。 */
    var sceneBuilds: Int = 0,
    /** 三角形の図形 (buildTrianglePrims ほか) を作った回数 (shapeAt のキャッシュ外れ)。 */
    var shapeBuilds: Int = 0,
    /** 寸法・番号丸の配置 (LabelArrange.run) を回した回数。 */
    var labelArrangeRuns: Int = 0,
    /** 配置に渡した図形の数の合計。 */
    var labelArrangeShapes: Int = 0,
    /** 控除の旗を置いた回数。 */
    var flagPlacements: Int = 0,
    /** 境目・端のサインを置いた回数 (測るときと書くとき)。 */
    var signCalls: Int = 0,
    /** はみ出して半分に切り直した帯の数と、その切り直しの回数 (SIMPLE)。 */
    var resplits: Int = 0,
    var resplitRounds: Int = 0,
    /** LabelPlacer に渡した文字の数・候補の数・近所の数の合計と、全体を見直した回数・相手との費用を数えた回数。 */
    var placerItems: Int = 0,
    var placerCandidates: Int = 0,
    var placerNeighbors: Long = 0,
    var placerPasses: Int = 0,
    var pairCosts: Long = 0,
    /** 番号丸の退避が、候補 1 つを確かめるたびに全図形・全文字・全丸・全引出線を見た数の合計。 */
    var numberEscapeScans: Long = 0,
    val phaseNanos: MutableMap<String, Long> = linkedMapOf(),
    /** 区間ごとに割り当てたバイト数。allocatedBytes を渡したときだけ数える (JVM のテスト)。 */
    val phaseBytes: MutableMap<String, Long> = linkedMapOf(),
) {
    val total: Long get() = sceneBuilds.toLong() + shapeBuilds + labelArrangeShapes + flagPlacements + signCalls +
        placerCandidates + placerNeighbors + pairCosts + numberEscapeScans

    class Mark(val time: TimeSource.Monotonic.ValueTimeMark, val bytes: Long)

    fun mark() = Mark(TimeSource.Monotonic.markNow(), allocatedBytes?.invoke() ?: 0L)

    fun add(phase: String, since: Mark) {
        phaseNanos[phase] = (phaseNanos[phase] ?: 0L) + since.time.elapsedNow().inWholeNanoseconds
        allocatedBytes?.let { phaseBytes[phase] = (phaseBytes[phase] ?: 0L) + it() - since.bytes }
    }

    inline fun <T> time(phase: String, block: () -> T): T {
        val since = mark()
        try {
            return block()
        } finally {
            add(phase, since)
        }
    }

    companion object {
        /** このスレッドが割り当てたバイト数 (JVM のテストが ThreadMXBean で渡す)。null なら数えない。 */
        var allocatedBytes: (() -> Long)? = null

        /** 書き出し中の数え口。DxfFileWriter.save() の間だけ入る。配置 (label パッケージ) はここへ数える。 */
        var active: ExportWork? = null

        inline fun <T> timeActive(phase: String, block: () -> T): T = active?.time(phase, block) ?: block()

        const val UNTIL_SCALE = "縮尺: まで"
        const val COPY = "複製・移動・番号"
        const val AREA = "面積の表"
        const val TITLE = "上部タイトル"
        const val IS_ROUTE = "路線の判定"
        const val ROUTE = "割り付け (下の 4 つを含む)"
        const val ARRANGE = "寸法・番号丸の配置"
        const val SCENE = "帯の scene (旗を含む)"
        const val FLAGS = "控除の旗"
        const val SIGNS = "境目・端のサイン"
        const val NUMBER_ESCAPE = "  番号丸の退避 (NumberCircleEscape)"
        const val DIM_CANDIDATES = "  寸法の候補づくり"
        const val PLACER_SETUP = "  LabelPlacer の準備 (近所)"
        const val PLACER_SWEEP = "  LabelPlacer の 1 つずつ"
        const val PLACER_IMPROVE = "  LabelPlacer の組・連鎖・厳密"
        const val WRITE = "縮尺: のあと (書き込み)"
    }
}
