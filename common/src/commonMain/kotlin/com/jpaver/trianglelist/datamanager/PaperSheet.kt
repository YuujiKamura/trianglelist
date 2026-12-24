package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY

/**
 * 割り付け済みの紙面 1 枚。何をどこへ描くかを書式によらない形で持つ (ADR 0010 の DrawPrim を紙面まで広げたもの)。
 * 画面のプレビューと PDF (紙面 mm の DXF を経由) と SFC は、これから書くので中身が食い違わない
 * (2026-12-24 ユーザー「SFCもDXFと中間形式を通して同品質になるように設計し直してほしい」)。
 */
data class PaperSheet(
    val number: Int,
    val total: Int,
    val paper: Paper,
    val parts: List<PaperPart>,
)

/**
 * 紙面の一部。[prims] は用紙の左下を原点とする座標で、[mmPerUnit] を掛けると紙面の mm になる。
 * 色は DXF の色番号 (塗りは RGB)。線・円・文字・塗りだけを含む。
 */
data class PaperPart(val kind: Kind, val mmPerUnit: Double, val prims: List<DrawPrim>) {
    enum class Kind {
        /** 縮尺を持つ区間 (図形・寸法・番号・控除)。単位は現場の m。 */
        BAND,

        /** 紙面に直接書く位置図・割付図・記号・縮尺の表示。 */
        SIGN,

        /** 外枠と上のタイトル。 */
        FRAME,

        /** 表題欄。 */
        TITLE,

        /** 枠の右外に置く面積計算表。単位は現場の m。DXF ではモデル空間にあり、プレビューと PDF には出さない。 */
        CALCULATION,

        /** 紙面に切り分けない路線全体 (DXF のモデル空間の図形)。単位は現場の m。[PaperSheet] には入れない。 */
        MODEL,
    }

    /** 紙面でなく現場の長さで持つ部分か。 */
    val isRealSize get() = kind == Kind.BAND || kind == Kind.CALCULATION || kind == Kind.MODEL
}

/** 区間を紙面へ置く時の平行移動 (m)。回した図形に足して [mmPerUnit] を掛けると紙面の位置になる。 */
internal fun PaperLayoutPlanner.ViewportBand.paperOffset(): PointXY {
    val center = PointXY(viewCenterX / 1000, viewCenterY / 1000).rotate(PointXY(0.0, 0.0), twistAngleDeg)
    return PointXY(paperCenterX / mmPerUnit - center.x, paperCenterY / mmPerUnit - center.y)
}

internal val PaperLayoutPlanner.ViewportBand.mmPerUnit get() = 1000.0 * paperHeight / viewHeight
