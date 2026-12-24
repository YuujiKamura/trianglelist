package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import com.jpaver.trianglelist.editmodel.CycleShape
import com.jpaver.trianglelist.editmodel.DeductionList
import com.jpaver.trianglelist.editmodel.DimAligns
import com.jpaver.trianglelist.editmodel.EditList
import com.jpaver.trianglelist.editmodel.Rectangle
import com.jpaver.trianglelist.editmodel.Triangle
import com.jpaver.trianglelist.editmodel.TriangleList
import com.jpaver.trianglelist.label.LabelArrangeReset

/**
 * 1 つの三角形の寸法・番号丸の配置。番号丸の位置は三角形の 3 頂点に対する重心座標で持つので、
 * 書き出しで図形を動かしても図面の三角形へそのまま写せる。
 */
data class LabelPlacement(
    val horizontal: DimAligns,
    val vertical: DimAligns,
    val lift: DimAligns,
    val slide: DimAligns,
    val autoFlipped: List<Boolean>,
    val number: List<Double>,
    val numberEscaped: Boolean,
    val numberAutoAligned: Boolean,
    val leaderTip: List<Double>?,
) {
    fun applyTo(t: Triangle) {
        t.dimHorizontal = horizontal.copy()
        t.dimVertical = vertical.copy()
        t.dimLift = lift.copy()
        t.dimSlide = slide.copy()
        autoFlipped.forEachIndexed { side, f -> t.dim.flag.getOrNull(side)?.isAutoFlipped = f }
        if (!t.pointNumber.flag.isMovedByUser) {
            val (a, b, c) = corners(t)
            t.pointnumber = PointXY(
                number[0] * a.x + number[1] * b.x + number[2] * c.x,
                number[0] * a.y + number[1] * b.y + number[2] * c.y,
            )
            t.pointNumber.flag.isEscaped = numberEscaped
            t.pointNumber.flag.isAutoAligned = numberAutoAligned
            t.pointNumberLeaderTip = leaderTip?.toDoubleArray()
        }
    }

    companion object {
        private fun corners(t: Triangle) = Triple(t.point[0], t.pointAB, t.pointBC)

        fun of(t: Triangle): LabelPlacement {
            val (a, b, c) = corners(t)
            val p = t.pointnumber
            val det = (b.y - c.y) * (a.x - c.x) + (c.x - b.x) * (a.y - c.y)
            val u = ((b.y - c.y) * (p.x - c.x) + (c.x - b.x) * (p.y - c.y)) / det
            val v = ((c.y - a.y) * (p.x - c.x) + (a.x - c.x) * (p.y - c.y)) / det
            fun r(x: Double) = kotlin.math.round(x * 1e9) / 1e9
            return LabelPlacement(
                t.dimHorizontal.copy(), t.dimVertical.copy(), t.dimLift.copy(), t.dimSlide.copy(),
                (0..2).map { t.dim.flag.getOrNull(it)?.isAutoFlipped == true },
                listOf(r(u), r(v), r(1 - u - v)),
                t.pointNumber.flag.isEscaped, t.pointNumber.flag.isAutoAligned,
                t.pointNumberLeaderTip?.toList(),
            )
        }
    }
}

/** 紙面に書く文字のうち配置にも割り付けにも効かないもの (図面名と開始番号)。変えても書き出しをやり直すだけで済む。 */
data class PaperTitles(
    val project: String,
    val route: String,
    val contractor: String,
    val number: String,
    /** 番号丸の開始番号。番号丸に書く数字だけが変わり、配置と割り付けは変わらない。 */
    val startNumber: Int = 1,
)

/**
 * 紙面のレイアウト: 縮尺・紙面の文字サイズ・割り付け・各ページ・配置を 1 回の書き出しで求めて保持する
 * (2026-12-18 ユーザー「dxfプレビューの度にレイアウト生成が走っているが、内部保持されるべき」)。
 * [key] は結果を左右する入力 ([keyOf]) で、同じ鍵なら同じ結果になる。
 */
class PaperLayout(
    val key: String,
    val scaleDen: Double?,
    val textSize: Float,
    val plan: PaperLayoutPlanner.PaperLayoutPlan?,
    val dxf: String,
    val sheets: Map<Int, String>,
    val placements: Map<Int, LabelPlacement>,
    /**
     * 関門のあと編集画面に使う文字の大きさ (モデル単位)。区間ごとに縮尺が違う路線では
     * モデル上の文字の大きさも区間ごとに違うので、最も多くの三角形が載っている区間の縮尺での大きさにする。
     */
    val screenTextSize: Float = textSize,
    /** 書き出した図面名。 */
    val titles: PaperTitles = PaperTitles("", "", "", ""),
    /** 書き出した writer (配置と割り付けを持つ)。図面名を変えた時に書き出しだけをやり直すのに使う。 */
    private val writer: DxfFileWriter? = null,
    /** この紙面を書き出した時の仕事量 (図面名だけの変更で配置を回していないことの確認用)。 */
    val lastWork: ExportWork = ExportWork(),
    val editorPaperPrimitives: List<DrawPrim> = emptyList(),
    /** 割り付け済みの紙面 (1 枚目から順)。[sheets] と SFC の元。 */
    val paperSheets: List<PaperSheet> = emptyList(),
    /** 複数枚に切り分けた路線の、切り分けない全体図。 */
    val paperModel: PaperPart? = null,
) {
    /**
     * 図面名だけを変えた紙面。配置と割り付けはそのまま、書き出しだけをやり直す
     * (2026-12-18 ユーザー「表題部の変更は切り離して、全体を再構成しなくて済むようにすれば早くなる」)。
     */
    fun withTitles(next: PaperTitles): PaperLayout {
        if (next == titles) return this
        val w = checkNotNull(writer) { "書き出した writer を持たない紙面は図面名を変えられない" }
        w.setNames(next.project, next.route, next.contractor, next.number)
        w.startTriNumber_ = next.startNumber
        return collect(key, w) { w.rewrite() }
    }

    /**
     * SFC (CP932 で書く)。複数枚の図面も 1 ファイルに全体図と図面枠を並べる。
     * [created] は作成日時 (yyyy-MM-ddTHH:mm:ss)。
     */
    fun sfc(fileName: String, created: String): String =
        SfcSheetWriter(titles.route.ifBlank { fileName.removeSuffix(".sfc") }, fileName, created).write(paperSheets, paperModel)

    /** 配置を図面へ写す (手で動かした番号丸はそのまま)。画面を紙面に合わせるのに使う。 */
    fun applyPlacements(list: TriangleList) {
        for ((num, p) in placements) if (num in 1..list.size()) p.applyTo(list.getBy(num))
    }

    companion object {
        /** [writer] で 1 回だけ書き出し、ページと配置を受け取って保持する。 */
        fun compute(key: String, writer: DxfFileWriter): PaperLayout = collect(key, writer) { writer.save() }

        private fun collect(key: String, writer: DxfFileWriter, write: () -> Unit): PaperLayout {
            val sheets = mutableMapOf<Int, String>()
            val paperSheets = mutableListOf<PaperSheet>()
            val chained = writer.previewSheet
            var paperModel: PaperPart? = null
            val chainedPaper = writer.paperSheet
            val chainedModel = writer.paperModel
            writer.paperModel = { model -> paperModel = model; chainedModel?.invoke(model) }
            writer.paperSheet = { sheet -> paperSheets += sheet; chainedPaper?.invoke(sheet) }
            writer.previewSheet = { n, content -> sheets[n] = content; chained?.invoke(n, content) }
            val out = StringBuilder()
            writer.writer = out
            try {
                write()
            } finally {
                writer.previewSheet = chained
                writer.paperSheet = chainedPaper
                writer.paperModel = chainedModel
            }
            return PaperLayout(
                key = key,
                scaleDen = writer.lastLayoutPlan?.scaleDen,
                textSize = writer.textscale_,
                plan = writer.lastLayoutPlan,
                dxf = out.toString(),
                sheets = sheets.entries.sortedBy { it.key }.associate { it.key to it.value },
                placements = writer.lastArrangedTriangles.withIndex().associate { (i, t) -> i + 1 to LabelPlacement.of(t) },
                screenTextSize = screenTextSize(writer),
                titles = PaperTitles(writer.koujiname_, writer.rosenname_, writer.gyousyaname_, writer.zumennum_, writer.startTriNumber_),
                writer = writer,
                lastWork = writer.exportWork.copy(),
                editorPaperPrimitives = writer.editorPaperPrimitives,
                paperSheets = paperSheets,
                // 区間ごとに縮尺が違うので、全体図は最も多くの三角形が載っている縮尺で置く (文字の大きさがそこで揃う)
                paperModel = paperModel?.let { m -> mainScaleDen(writer)?.let { m.copy(mmPerUnit = 1000 / it) } ?: m },
            )
        }

        private fun screenTextSize(writer: DxfFileWriter): Float {
            val base = writer.textscale_
            val den = mainScaleDen(writer) ?: return base
            return (base * den / writer.lastLayoutPlan!!.scaleDen).toFloat()
        }

        /** 最も多くの三角形が載っている区間の縮尺の分母。区間が無ければ null。 */
        private fun mainScaleDen(writer: DxfFileWriter): Double? {
            val plan = writer.lastLayoutPlan ?: return null
            val bands = plan.sheets.flatMap { it.bands }
            val ranges = writer.lastRoutePlacements
            if (bands.isEmpty() || bands.size != ranges.size || plan.scaleDen <= 0.0) return null
            val counts = mutableMapOf<Long, Int>()
            bands.zip(ranges).forEach { (b, r) ->
                if (b.paperHeight > 0.0) {
                    val den = kotlin.math.round(b.viewHeight / b.paperHeight).toLong()
                    counts[den] = (counts[den] ?: 0) + (r.last - r.first + 1)
                }
            }
            return counts.maxByOrNull { it.value }?.key?.toDouble()
        }

        private fun mixedKey(mixed: MixedShapes): String {
            val shapes = EditList<CycleShape>()
            mixed.rectangles.forEach { shapes.add(it) }
            mixed.triangles.forEach { shapes.add(it.clone()) }
            LabelArrangeReset.reset(shapes)
            return (1..shapes.size()).joinToString("") { i ->
                val s = shapes.get(i)
                val own = when (s) {
                    is Rectangle -> listOf("Rectangle", s.height, s.widthA, s.widthB, s.alignment, s.cParam_.side, s.cParam_.type, s.cParam_.lcr, s.ownSide)
                    is Triangle -> listOf("Triangle", s.lengthA, s.lengthB, s.lengthC, s.connectionSide, s.cParam_.type,
                        s.pointnumber.takeIf { _ -> s.pointNumber.flag.isMovedByUser }?.let { p -> "${p.x},${p.y}" })
                    else -> emptyList()
                }
                val place = s.vertices().joinToString(" ") { "${it.x},${it.y}" }
                (own + listOf(s.name, s.mycolor, s.dimHorizontal, s.dimVertical, place)).joinToString("|", postfix = "\n")
            }
        }

        /**
         * 結果を左右する入力の鍵。図形・控除・手で動かした配置と [params] (名前・文字サイズ・割り付けの条件など) を含み、
         * 自動の配置は含めない (自動の配置は書き出しで巻き戻して置き直すので結果に効かない)。
         * [mixed] は台形と、台形から先の三角形。無ければ鍵は三角形だけの時と同じ。
         */
        fun keyOf(list: TriangleList, deductions: DeductionList, params: String, mixed: MixedShapes = MixedShapes.EMPTY): String {
            val normalized = list.clone().also { LabelArrangeReset.reset(it) }
            val doc = CsvCodec.bakeDeductions(deductions, CsvCodec.bake(normalized, CsvCodec.parse("")), 1f)
            return params + "\n" + CsvCodec.serialize(doc) + mixedKey(mixed)
        }
    }
}

/**
 * 最近の紙面レイアウトを [capacity] 件まで持つ (課金の比較では無料版とパス版の 2 つを同時に使う)。
 * 鍵が同じなら計算し直さない。
 */
class PaperLayoutStore(
    /** 保持する件数。0 なら保持せず毎回計算する (保持なしの重い書き出しを確かめるテスト用)。 */
    var capacity: Int = 2,
) {
    private val recent = ArrayDeque<PaperLayout>()

    /** 計算した回数 (保持が効いているかの確認用)。 */
    var computed = 0
        private set

    /**
     * [key] (図面名を除いた鍵) の紙面を [titles] の図面名で返す。図面名だけが違う時は作り直さず、
     * 書き出しだけをやり直す ([PaperLayout.withTitles])。
     */
    fun get(key: String, titles: PaperTitles, compute: () -> PaperLayout): PaperLayout {
        val base = recent.firstOrNull { it.key == key }?.also { recent.remove(it) }
            ?: run { computed++; compute() }
        return base.withTitles(titles).also {
            recent.addFirst(it)
            while (recent.size > capacity) recent.removeLast()
        }
    }

    fun get(key: String, compute: () -> PaperLayout): PaperLayout {
        recent.firstOrNull { it.key == key }?.let { hit ->
            recent.remove(hit)
            recent.addFirst(hit)
            return hit
        }
        computed++
        return compute().also {
            recent.addFirst(it)
            while (recent.size > capacity) recent.removeLast()
        }
    }

    fun invalidate() {
        recent.clear()
    }
}
