package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import kotlin.math.PI
import kotlin.math.atan2

/**
 * 路線の割り付け「簡易」(DrawingConventions.routePacking = SIMPLE)。
 *
 * 最短辺と高さから各三角形の分母上限を決め、帯内で最も厳しい上限で収まる限り隣を加える。
 * 上限が混在する場合、区間をまたぐ末尾統合やページ詰めのための再縮尺を行わない。
 * 配置の張り出しは、頂点の外形に足す余白 inkMarginMm で見込む。
 */
internal object RouteSimpleLayout {
    private val origin = PointXY(0.0, 0.0)

    /** 回した座標系での外形。単位は渡した点の単位 (triangleBox では紙面 mm)。 */
    data class PaperBox(val left: Double, val right: Double, val bottom: Double, val top: Double) {
        val width get() = right - left
        val height get() = top - bottom
    }

    /** 番号順の区間と、その区間を用紙に置くときに回す角度 (度)。 */
    data class Band(val indices: IntRange, val angle: Double)

    fun rotateBounds(points: List<PointXY>, angle: Double): PaperBox {
        val turned = points.map { it.rotate(origin, angle) }
        return PaperBox(turned.minOf { it.x }, turned.maxOf { it.x }, turned.minOf { it.y }, turned.maxOf { it.y })
    }

    /** 1 つの三角形を angle だけ回して 1/den で紙面に置いたときの外形 (mm) に、四方 marginMm を足したもの。 */
    fun triangleBox(vertices: List<PointXY>, angle: Double, marginMm: Double, den: Double): PaperBox {
        val b = rotateBounds(vertices, angle)
        val k = 1000 / den
        return PaperBox(b.left * k - marginMm, b.right * k + marginMm, b.bottom * k - marginMm, b.top * k + marginMm)
    }

    fun fits(box: PaperBox, area: PaperLayoutPlanner.PaperRect): Boolean =
        box.width <= area.right - area.left && box.height <= area.top - area.bottom

    fun grow(a: PaperBox, b: PaperBox) = PaperBox(
        minOf(a.left, b.left), maxOf(a.right, b.right), minOf(a.bottom, b.bottom), maxOf(a.top, b.top),
    )

    /** 点の並びの主軸を水平にする角度 (RouteLayoutPlanner の alignment と同じ式)。 */
    fun principalAngle(points: List<PointXY>): Double {
        val x = points.sumOf { it.x } / points.size
        val y = points.sumOf { it.y } / points.size
        val xx = points.sumOf { (it.x - x) * (it.x - x) }
        val yy = points.sumOf { (it.y - y) * (it.y - y) }
        val xy = points.sumOf { (it.x - x) * (it.y - y) }
        return -0.5 * atan2(2 * xy, xx - yy) * 180 / PI
    }

    /** 区間の主軸の角度を、先頭の三角形が左、末尾が右に来る向きにそろえたもの。 */
    fun bandAngle(vertices: List<List<PointXY>>, range: IntRange): Double =
        forward(vertices, range, principalAngle(range.flatMap { vertices[it] }))

    private fun forward(vertices: List<List<PointXY>>, range: IntRange, angle: Double): Double {
        fun centerX(index: Int) = vertices[index].sumOf { it.rotate(origin, angle).x }
        return if (centerX(range.first) <= centerX(range.last)) angle else angle + 180
    }

    private fun bandBox(vertices: List<List<PointXY>>, range: IntRange, angle: Double, marginMm: Double, den: Double) =
        range.map { triangleBox(vertices[it], angle, marginMm, den) }.reduce(::grow)

    /**
     * 頂点と余白から路線全体または連続区間の初期縮尺を見積もる。
     * 通常上限の区間だけは、大きな単体が収まるまで分母を増やす。
     */
    fun routeScale(
        vertices: List<List<PointXY>>,
        area: PaperLayoutPlanner.PaperRect,
        conventions: DrawingConventions,
        inkMarginMm: Double,
        requestedDen: Double? = null,
        limit: Double = conventions.effectiveRouteScaleLimit(vertices),
    ): Double {
        val minDen = conventions.effectiveScaleMinDen()
        val clampedLimit = limit.coerceAtLeast(minDen)
        val whole = vertices.indices
        val wholeAngle = bandAngle(vertices, whole)
        val start = requestedDen?.coerceAtMost(clampedLimit)
            ?: PaperLayoutPlanner.STANDARD_SCALES.filter { it >= minDen && it < clampedLimit }
                .firstOrNull { fits(bandBox(vertices, whole, wholeAngle, inkMarginMm, it), area) }
            ?: clampedLimit
        fun eachFits(den: Double) = vertices.all { fits(triangleBox(it, principalAngle(it), inkMarginMm, den), area) }
        fun coarser(den: Double) = PaperLayoutPlanner.STANDARD_SCALES.firstOrNull { it > den } ?: (den * 2)
        // 短辺・高さに由来する上限は余白見積もりで緩めない。実測しても単体で
        // 収まらない場合は出力側で明示的に失敗させる。
        if (clampedLimit < conventions.effectiveScaleMaxDen()) {
            return (listOf(start) + PaperLayoutPlanner.singleSheetScales(start, clampedLimit))
                .firstOrNull(::eachFits) ?: clampedLimit
        }
        if (conventions.scaleMaxDen != null) {
            return (listOf(start) + PaperLayoutPlanner.singleSheetScales(start, conventions.effectiveScaleMaxDen()))
                .firstOrNull(::eachFits) ?: conventions.effectiveScaleMaxDen()
        }
        return generateSequence(start, ::coarser).first(::eachFits)
    }

    /** 区間を前から伸ばしている途中の値。 */
    private data class Cutting(val bands: List<Band>, val current: Band)

    /**
     * 段2: 番号順に前から三角形を足し、区間の向きで回した外形 (頂点 + inkMarginMm) が用紙に収まらなくなった所で切る。
     * 1 つ足すごとの手間はその区間の三角形の数で、区間の長さは用紙で上限があるので、全体は三角形の数に比例する。
     */
    fun routeCuts(
        vertices: List<List<PointXY>>,
        den: Double,
        area: PaperLayoutPlanner.PaperRect,
        inkMarginMm: Double,
    ): List<Band> {
        if (vertices.isEmpty()) return emptyList()
        fun bandOf(range: IntRange) = Band(range, bandAngle(vertices, range))
        fun fitting(band: Band) = fits(bandBox(vertices, band.indices, band.angle, inkMarginMm, den), area)
        val wholeRoute = bandOf(vertices.indices)
        if (fitting(wholeRoute)) return listOf(wholeRoute)
        val last = (1..vertices.lastIndex).fold(Cutting(emptyList(), bandOf(0..0))) { cutting, index ->
            val longer = bandOf(cutting.current.indices.first..index)
            if (fitting(longer)) cutting.copy(current = longer)
            else Cutting(cutting.bands + cutting.current, bandOf(index..index))
        }
        return last.bands + last.current
    }

    /** 分類は縮尺の制約。区分が変わっても、同じ帯で読める限り番号順に伸ばす。 */
    fun groupedCuts(
        vertices: List<List<PointXY>>, limits: List<Double>, area: PaperLayoutPlanner.PaperRect,
        margin: Double, conventions: DrawingConventions,
    ): List<Pair<Band, Double>> = buildList {
        fun fitsRange(range: IntRange, limit: Double): Boolean {
            val angle = bandAngle(vertices, range)
            return fits(bandBox(vertices, range, angle, margin, limit), area)
        }
        var first = 0
        while (first < vertices.size) {
            var limit = limits[first]
            var end = first + 1
            while (end < vertices.size) {
                val nextLimit = minOf(limit, limits[end])
                if (!fitsRange(first..end, nextLimit)) break
                limit = nextLimit
                end++
            }
            // 最後に1個だけ残るなら、直前の三角形と組にできるか調べる。
            if (end == vertices.lastIndex && end - first >= 3 &&
                fitsRange(end - 1..end, minOf(limits[end - 1], limits[end]))) {
                end--
                limit = (first until end).minOf { limits[it] }
            }
            val group = vertices.subList(first, end)
            val den = routeScale(group, area, conventions, margin, limit = limit)
            val indices = first until end
            add(Band(indices, bandAngle(vertices, indices)) to den)
            first = end
        }
    }

    /** 配置のあとで用紙からはみ出した帯を、番号の真ん中で 2 つに切り直す。向きは段2 と同じ規則で求め直す。 */
    fun split(vertices: List<List<PointXY>>, band: Band): List<Band> {
        val range = band.indices
        if (range.first == range.last) return listOf(band)
        val middle = range.first + (range.count() + 1) / 2
        return listOf(range.first until middle, middle..range.last).map { Band(it, bandAngle(vertices, it)) }
    }

    /** 注記と余白込みの高さで、連続する帯を上から順に詰める。 */
    fun <T> routeSheets(bands: List<T>, available: Double, gap: Double, height: (T) -> Double): List<List<T>> {
        val sheets = mutableListOf<MutableList<T>>()
        var used = 0.0
        for (band in bands) {
            val h = height(band)
            if (sheets.isEmpty() || used + gap + h > available) {
                sheets.add(mutableListOf(band))
                used = h
            } else {
                sheets.last().add(band)
                used += gap + h
            }
        }
        return sheets
    }

    /** 帯を配置まで済ませて測った外形 (モデルの m、帯の向きで回した座標)。bounds は図形と注記、ink は境目サインも含む。 */
    data class Measured(val band: Band, val bounds: PaperBox, val ink: PaperBox, val scaleDen: Double? = null)

    /** 主軸を優先し、同じ縮尺で原方向も試す。いずれも始点から終点へ読む向きを保つ。 */
    fun singleBandCandidates(
        vertices: List<List<PointXY>>, area: PaperLayoutPlanner.PaperRect, maxDen: Double,
        minDen: Double = PaperLayoutPlanner.STANDARD_SCALES.first(),
    ): List<Pair<Double, Band>> {
        val range = vertices.indices
        val points = vertices.flatten()
        val angles = listOf(bandAngle(vertices, range), forward(vertices, range, 0.0)).distinct()
        val minimum = angles.associateWith { angle ->
            val box = rotateBounds(points, angle)
            PaperLayoutPlanner.minimumDen(box.width * 1000, box.height * 1000,
                area.right - area.left, area.top - area.bottom)
        }
        return PaperLayoutPlanner.singleSheetScales(maxOf(minimum.values.min(), minDen), maxDen).flatMap { den ->
            angles.filter { minimum.getValue(it) <= den }.map { den to Band(range, it) }
        }
    }

    fun bandPaperSize(ink: PaperBox, den: Double): Pair<Double, Double> {
        val pad = RouteLayoutPlanner.bandPaddingMm
        return (ink.width * 1000 / den + pad) to (ink.height * 1000 / den + pad)
    }

    /** 頂点だけで成立する切れ目から、縮尺の組み合わせごとに幅の揃う二帯を優先する。 */
    fun twoBandCandidates(
        vertices: List<List<PointXY>>,
        area: PaperLayoutPlanner.PaperRect,
        gapMm: Double,
        scales: List<Double>,
    ): List<List<Pair<Band, Double>>> {
        // 帯の両端の距離が、いちばん小さい縮尺でも用紙の対角線を超える切れ目は、どの向きでも収まらない。
        // 全頂点を回す前に除く (残すと三角形の数の二乗で伸びる)。
        val reach = kotlin.math.hypot(area.right - area.left, area.top - area.bottom) * (scales.maxOrNull() ?: return emptyList()) / 1000
        fun tooLong(range: IntRange) = vertices[range.first][0].lengthTo(vertices[range.last][0]) > reach
        val cuts = (1 until vertices.size).filterNot {
            tooLong(0 until it) || tooLong(it until vertices.size)
        }.map { split ->
            listOf(0 until split, split until vertices.size).map { range ->
                val band = Band(range, bandAngle(vertices, range))
                band to rotateBounds(range.flatMap { vertices[it] }, band.angle)
            }
        }
        return scales.flatMap { upper ->
            scales.mapNotNull { lower ->
                val denominators = listOf(upper, lower)
                cuts.mapNotNull { cut ->
                    val sizes = cut.zip(denominators).map { (entry, den) -> bandPaperSize(entry.second, den) }
                    if (sizes.any { it.first > area.right - area.left } ||
                        sizes.sumOf { it.second } + gapMm > area.top - area.bottom
                    ) return@mapNotNull null
                    val score = kotlin.math.abs(sizes[0].first - sizes[1].first)
                    score to cut.zip(denominators).map { (entry, den) -> entry.first to den }
                }.minByOrNull { it.first }?.second
            }
        }
    }

    /** 注記を置き直す前に、頂点だけでも空きに収まらない角度を除外する。 */
    fun tailMergeCandidates(
        vertices: List<List<PointXY>>,
        range: IntRange,
        den: Double,
        room: PaperLayoutPlanner.PaperRect,
    ): Sequence<Band> {
        val points = range.flatMap { vertices[it] }
        val axis = bandAngle(vertices, range)
        return sequenceOf(0.0, -5.0, 5.0, -15.0, 15.0, -30.0, 30.0, -45.0, 45.0)
            .map { axis + it }
            .filter { angle ->
                val (width, height) = bandPaperSize(rotateBounds(points, angle), den)
                width <= room.right - room.left && height <= room.top - room.bottom
            }
            .map { Band(range, it) }
    }

    /** ページ数削減のための再縮尺候補。単体が収まらない場合の初期縮尺の救済とは分ける。 */
    fun packingScales(limit: Double, baseDen: Double, conventions: DrawingConventions): List<Double> {
        if (conventions.singleBandPerSheet) return emptyList()
        val minDen = conventions.effectiveScaleMinDen()
        return PaperLayoutPlanner.STANDARD_SCALES.filter { it > baseDen && it <= limit && it >= minDen }
    }

    /** 前ページに収まる最も大きな縮尺を許容候補から選ぶ。 */
    fun fitBandsToSheets(
        measured: List<Measured>,
        baseDen: Double,
        usable: PaperLayoutPlanner.PaperRect,
        conventions: DrawingConventions,
        packingScales: List<Double>,
    ): List<Measured> {
        if (conventions.singleBandPerSheet || measured.size <= 1) return measured.map { it.copy(scaleDen = it.scaleDen ?: baseDen) }
        val availW = usable.right - usable.left
        val availH = usable.top - usable.bottom
        val gap = conventions.bandGapMm
        val work = measured.map { it.copy(scaleDen = it.scaleDen ?: baseDen) }.toMutableList()

        fun fitsOnSheet(usedH: Double, m: Measured, den: Double): Boolean {
            val (w, h) = bandPaperSize(m.ink, den)
            return w <= availW && (usedH + gap + h) <= availH
        }

        // 先頭からページ詰めし、次ページ先頭に溢れた帯があれば縮尺を上げて前ページに入るか試す
        var sheetUsed = 0.0
        for (i in work.indices) {
            val m = work[i]
            val curDen = m.scaleDen ?: baseDen
            val (_, h) = bandPaperSize(m.ink, curDen)
            if (i == 0) {
                sheetUsed = h
                continue
            }
            if (sheetUsed + gap + h <= availH) {
                sheetUsed += gap + h
                continue
            }
            // 溢れた帯 m を粗い縮尺にして前ページに入るか試す
            val fittedDen = packingScales.firstOrNull { cand -> cand > curDen && fitsOnSheet(sheetUsed, m, cand) }
            if (fittedDen != null) {
                work[i] = m.copy(scaleDen = fittedDen)
                val (_, newH) = bandPaperSize(m.ink, fittedDen)
                sheetUsed += gap + newH
            } else {
                sheetUsed = h
            }
        }
        return work
    }

    fun routePlan(
        den: Double,
        paper: Paper,
        usable: PaperLayoutPlanner.PaperRect,
        conventions: DrawingConventions,
        measured: List<Measured>,
    ): RouteLayoutPlanner.Result {
        val availableWidth = usable.right - usable.left
        data class Placed(val band: PaperLayoutPlanner.ViewportBand, val placement: RouteLayoutPlanner.Placement)
        // 切り身方式のために、モデル空間で帯を左から順に離して置く (RouteLayoutPlanner.plan の place と同じ式)
        var modelLeft = 0.0
        val placed = measured.map { m ->
            val bandDen = m.scaleDen ?: den
            val ink = m.ink
            val (width, height) = bandPaperSize(ink, bandDen)
            val offset = PointXY(modelLeft + 2 * bandDen / 1000 - ink.left, -ink.bottom)
            val shiftX = (ink.left + ink.right - m.bounds.left - m.bounds.right) * 500 / bandDen
            val maxShift = ((availableWidth - width) / 2).coerceAtLeast(0.0)
            val band = PaperLayoutPlanner.ViewportBand(
                paper.width / 2.0 + shiftX.coerceIn(-maxShift, maxShift), (usable.top + usable.bottom) / 2,
                width, height, modelLeft * 1000 + width * bandDen / 2, ink.height * 500, height * bandDen, 0.0,
            )
            modelLeft += (width + conventions.detachedBandGapMm) * bandDen / 1000
            Placed(band, RouteLayoutPlanner.Placement(m.band.indices, m.band.angle, offset))
        }
        val gap = conventions.bandGapMm
        val pages = if (conventions.singleBandPerSheet) {
            placed.map { listOf(it) }
        } else {
            routeSheets(placed, usable.top - usable.bottom, gap) { it.band.paperHeight }
        }
        val sheets = pages.mapIndexed { index, rows ->
            val height = rows.sumOf { it.band.paperHeight } + gap * (rows.size - 1)
            var top = (usable.top + usable.bottom + height) / 2
            val bands = rows.map { row ->
                val center = top - row.band.paperHeight / 2
                top -= row.band.paperHeight + gap
                row.band.copy(paperCenterY = center)
            }
            PaperLayoutPlanner.SheetPlan("Layout${index + 1}", index + 1, pages.size, bands)
        }
        return RouteLayoutPlanner.Result(PaperLayoutPlanner.PaperLayoutPlan(den, sheets), placed.map { it.placement })
    }
}
