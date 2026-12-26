package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import com.jpaver.trianglelist.dxf.DxfConstants
import com.jpaver.trianglelist.editmodel.CycleShape
import com.jpaver.trianglelist.editmodel.EditList
import com.jpaver.trianglelist.label.LabelArrange
import com.jpaver.trianglelist.label.PlacementSolver
import com.jpaver.trianglelist.label.CollisionField
import com.jpaver.trianglelist.label.LabelBox
import com.jpaver.trianglelist.label.ObstacleKind
import com.jpaver.trianglelist.editmodel.Deduction
import com.jpaver.trianglelist.editmodel.DeductionList
import com.jpaver.trianglelist.editmodel.Triangle
import com.jpaver.trianglelist.editmodel.Rectangle
import com.jpaver.trianglelist.editmodel.TriangleList
import com.jpaver.trianglelist.editmodel.ZumenInfo
import com.jpaver.trianglelist.viewmodel.TitleParamStr
import com.jpaver.trianglelist.viewmodel.formattedString


class DxfFileWriter(override var trilist_: TriangleList = TriangleList(),
                    override var dedlist_: DeductionList = DeductionList(),
                    override var zumeninfo: ZumenInfo = ZumenInfo(),
                    override var titleTri_: TitleParamStr = TitleParamStr(),
                    override var titleDed_: TitleParamStr = TitleParamStr(),
                    val conventions: DrawingConventions = DrawingConventions.STANDARD
): DrawingFileWriter() {
    //region parameters
    lateinit var writer: Appendable
    var dimensionTextPaperMm: Float? = null
    lateinit var drawingLength: com.example.trilib.PointXY // = drawingLength

    // isDebug は基底 DrawingFileWriter に移動 (段2、writeTriangle と同居)

    // Shared handle generator for the whole DXF
    private val handleGen = HandleGen(100)  // Same starting point as legacy version
    
    // Entity handle management - use HandleGen for consistency
    // private var entityHandle = 100

    // Minimal TABLES / OBJECTS builders
    private val tablesBuilder = TablesBuilder()
    private val objectsBuilder = ObjectsBuilder(handleGen)
    val dxfheader = DxfHeader(handleGen)
    
    // Entity writer
    private lateinit var dxfEntity: DxfEntity

    private var modelTextSize: Float? = null
    override var textscale_: Float
        get() = modelTextSize ?: trilist_.getPrintTextScale(1f, "dxf")
        set(value) { modelTextSize = value }

    internal var arrangeLabels: Boolean = true
    internal var placementSolver: PlacementSolver? = null
    override var printscale_ = trilist_.getPrintScale(1f)
    // 注意: printscale_は縮尺分母の逆数 (0.5 = 1/50, 0.04 = 1/25など)
    // DXF はモデル空間 mm 単位なので cm→出力は ×1000 (基底/PDF/SFC の ×10 とは違う)。
    // paperWcm は save() で paper フィールドから設定 (A3: 42 → sizeX_=42000*ps と同値)
    override val sizeX_ get() = paperWcm * 1000f * printscale_
    override val sizeY_ get() = paperHcm * 1000f * printscale_

    override var WHITE = DxfConstants.Colors.WHITE
    override var BLUE = DxfConstants.Colors.BLUE
    override var RED = DxfConstants.Colors.RED

    var activeLayer = "0"

    // 用紙サイズは基底の paper フィールドを使う (唯一の出所)。縮尺の上書き設定:
    var customPrintScale: PrintScale? = null

    /**
     * true の場合、枠・既存6行タイトル枠をペーパー空間に配置し、
     * 細長い路線は PaperLayoutPlanner で自動的に多段／複数レイアウト (Layout1, Layout2, ...)
     * に分割する。false の場合は従来のモデル空間枠出力を維持する。
     */
    var paperSpaceAutoLayout: Boolean = true

    /** 面積計算表を図面の最後のページとして付ける ([paperSpaceAutoLayout] の時)。false なら表はどこにも出さない。 */
    var areaTablePages: Boolean = true

    /** 面積計算表のページ数と置き場所。行数で決まるので、図面名や開始番号を変えても変わらない。 */
    private var areaTablePageCount = 0
    private var areaTableGrid: AreaTable.Grid? = null

    /**
     * true の場合、各シートの図枠・表題欄・回転済み帯図形をペーパー空間の VIEWPORT ではなく
     * モデル空間へ実寸×縮尺で並べて出力する (Jw_cad / A-NOTE / デキスパート互換)。
     */
    var modelSpaceSheets: Boolean = false

    /** モデル空間のみ表示する閲覧アプリ用。保存用 DXF と別に用紙 mm の各ページを返す。 */
    var previewSheet: ((Int, String) -> Unit)? = null

    /** 割り付け済みの紙面を 1 枚ずつ返す。previewSheet と SFC はこれから書く。 */
    var paperSheet: ((PaperSheet) -> Unit)? = null

    /** 複数枚の紙面に切り分けた路線の、切り分けない全体図の受け取り口 ([paperSheet] と一緒に使う)。 */
    var paperModel: ((PaperPart) -> Unit)? = null
    var routeLayoutMode = conventions.layoutMode

    // save() で確定した縮尺。writeEntities のペーパー空間 VIEWPORT が同じ値を使う
    private var currentPrintScale: PrintScale = PrintScale(1f, 50f)

    // save() で構築した最新レイアウト計画 (テスト・呼び出し側からの参照用)
    var lastLayoutPlan: PaperLayoutPlanner.PaperLayoutPlan? = null
        private set

    /** save() で配置を確定した三角形 (番号順、図面の番号 1.. と同じ並び)。PaperLayout が配置を写すのに使う。 */
    var lastArrangedTriangles: List<com.jpaver.trianglelist.editmodel.Triangle> = emptyList()
        private set

    /** 路線の書き出しで帯の配置 (scene) を作った回数。帯の切り直しや末尾の結合試行も含む。 */
    internal var editorPaperPrimitives: List<DrawPrim> = emptyList()
        private set

    internal var routeSceneBuilds = 0
        private set
    internal var routeTailMergeTrials = 0
    internal var routeSingleSheetTrials = 0
    internal var routeTwoBandTrials = 0
        private set
    /** SIMPLE で配置のあとに用紙からはみ出して半分に切り直した回数。 */
    internal var routeResplits = 0
        private set
    /** 最後に書き出した路線の帯 (検査用)。 */
    internal var lastRoute: RouteOutput? = null
        private set
    /** SIMPLE の帯ごとの、頂点の外形と配置後の外形 (境目サインを除く) の紙面 mm。inkMarginMm を決める実測に使う。 */
    internal var lastRouteMeasures: List<RouteBandMeasure> = emptyList()
        private set
    /** 最後に書き出した路線の三角形の頂点 (モデルの m、番号順)。 */
    internal var lastRouteVertices: List<List<PointXY>> = emptyList()
        private set
    /** 最後に書き出した路線の帯ごとの三角形の範囲と、帯を置ける用紙の空き (mm)。 */
    internal var lastRoutePlacements: List<IntRange> = emptyList()
        private set
    internal var lastRouteUsable: PaperLayoutPlanner.PaperRect? = null
        private set

    /** 最後の save() の仕事量 (ExportBudgetTest)。save() のたびに作り直す。 */
    var exportWork = ExportWork()
        private set

    internal data class RouteBandMeasure(
        val indices: IntRange,
        val vertexBoxMm: RouteSimpleLayout.PaperBox,
        val sceneBoxMm: RouteSimpleLayout.PaperBox,
    ) {
        /** 配置が頂点の外形からはみ出した量の最大 (四方のうち一番大きいもの)。 */
        val excessMm get() = maxOf(vertexBoxMm.left - sceneBoxMm.left, sceneBoxMm.right - vertexBoxMm.right,
            vertexBoxMm.bottom - sceneBoxMm.bottom, sceneBoxMm.top - vertexBoxMm.top, 0.0)
    }

    //endregion parameters

    override fun save() {
        // Initialize entity writer
        dxfEntity = DxfEntity(handleGen, unitscale_, activeLayer, preciseModelTextHeight = paperSpaceAutoLayout || dimensionTextPaperMm != null)
        exportWork = ExportWork()
        ExportWork.active = exportWork
        try {
            saveRecorded(exportWork)
        } finally {
            ExportWork.active = null
        }
    }

    private fun saveRecorded(work: ExportWork) {
        editorPaperPrimitives = emptyList()

        if (!paperSpaceAutoLayout) {
            saveLegacyModelSpaceFrame()
            return
        }

        // 1. モデル空間の図形配置を確定 (従来と同じセンタリング・番号付け)
        val untilScale = work.mark()
        val copied = work.mark()
        val myDXFTriList = trilist_.clone()
        val myDXFDedList = dedlist_.clone()
        myDXFDedList.scale(com.example.trilib.PointXY(0f, 0f), 1 / viewscale_, -1 / viewscale_)

        val center = com.example.trilib.PointXY(
            paperWcm / 2f * printscale_,
            paperHcm / 2f * printscale_
        )
        // 台形は一覧の三角形の辺から位置が決まるので、一覧だけを動かすと離れる。割り付けは図形の場所によらないので動かさない。
        val hasMixed = traps_.isNotEmpty() || trapTris_.isNotEmpty()
        val shift = if (hasMixed) PointXY(0.0, 0.0) else myDXFTriList.center.let { com.example.trilib.PointXY(center.x - it.x, center.y - it.y) }
        myDXFDedList.move(shift)
        myDXFTriList.move(shift)

        // 配置と割り付けは並び順の番号 (1..n) で行う。開始番号・逆順は番号丸に書く数字だけを変えるので、
        // 書き出し (emit) で振る (2026-12-18 ユーザー「開始番号の変更も差分で速くできないか」)。
        // 親の番号は並び順のままなので、振り直した番号で割り付けると親子を取り違える (PaperLayoutNumberTest)。
        val trilistNumbered = myDXFTriList.numbered(1)
        if (isReverse_) myDXFDedList.reverse()
        lastArrangedTriangles = trilistNumbered.trilist.toList()
        work.add(ExportWork.COPY, copied)

        val shapes = trilist_.trilist + traps_ + trapTris_
        work.time(ExportWork.AREA) { calculateAndSetZumenAreaText(shapes, dedlist_, viewscale_) }

        val children = trapTris_.mapIndexed { i, t -> t.clone().also { it.mynumber = trilistNumbered.size() + traps_.size + i + 1 } }
        mixedChildren = children
        val triangles = trilistNumbered.trilist + children
        val shapesForLayout = triangles + traps_
        val modelPointsMm = shapesForLayout.flatMap { it.vertices() }.map { it.scale(1000.0, 1000.0) }
        val upperTitlePoints = work.time(ExportWork.TITLE) { reservedTopTitlePointsMm() }
        val upperTitle = PaperLayoutPlanner.PaperRect(
            upperTitlePoints.minOf { it.x } - 2, upperTitlePoints.maxOf { it.x } + 2,
            upperTitlePoints.minOf { it.y } - 2, upperTitlePoints.maxOf { it.y } + 2,
        )
        val requestedDen = customPrintScale?.let { (it.paper / it.model).toDouble() }
        val prepareLabels: (Double) -> Unit = { denominator ->
            textscale_ = dimensionTextModelSize(denominator)
            if (arrangeLabels) work.time(ExportWork.ARRANGE) {
                val labels = EditList<CycleShape>()
                shapesForLayout.forEach { labels.add(it) }
                work.labelArrangeRuns++
                work.labelArrangeShapes += labels.size()
                LabelArrange.run(labels, textscale_, enabled = true, viewRight = { mixedTwist?.let(::rightOf) }, solver = placementSolver)
            }
            triangles.forEach { it.applyDimTextSize(textscale_) }
            traps_.forEach { it.applyDimTextSize(textscale_) }
            rectangleDims = emptyMap()
            mixedTwist?.takeIf { arrangeLabels }?.let { arrangeRectangleDims(triangles, traps_, mixedFlags(myDXFDedList, it), it) }
        }
        // 割り付けが決まった後、継ぎ目でもう一度書く A 辺も入れ、各区間を置いた用紙の文字の向き (ADR 0011) で
        // 寸法を置き直す (ADR 0012)。向きを変えずに判定すると、回した区間で文字が重なる
        val arrangeSeams: (Set<Int>, Map<Int, PointXY>, Map<Int, CollisionField>, Set<Int>?, Boolean) -> Unit = { seamNumbers, rights, fixed, movable, extraClearance ->
            if (arrangeLabels) work.time(ExportWork.ARRANGE) {
                val labels = EditList<CycleShape>()
                shapesForLayout.forEach { labels.add(it) }
                work.labelArrangeRuns++
                work.labelArrangeShapes += labels.size()
                LabelArrange.run(labels, textscale_, enabled = true, seamSideA = seamNumbers, fixedFlags = fixed,
                    viewRight = { rights[it] }, solver = placementSolver, movable = movable, allowExtraClearance = extraClearance)
                triangles.forEach { it.applyDimTextSize(textscale_) }
            }
        }
        val margin = outerMarginCm * 10.0
        val tableGrid = AreaTable.grid(
            PaperLayoutPlanner.PaperRect(margin, paper.width - margin, margin + CREDIT_LINE_MM, upperTitle.bottom),
            PaperLayoutPlanner.PaperRect(paper.width * 0.75, paper.width - margin, margin, margin + TITLE_BLOCK_MM),
        )
        areaTableGrid = tableGrid
        areaTablePageCount = if (areaTablePages) areaTables(trilistNumbered, myDXFDedList).size else 0
        // Keep route order when reverse numbering changes only the displayed labels.
        val routeTriangles = trilistNumbered.trilist
        val isRoute = work.time(ExportWork.IS_ROUTE) {
            val vertices = routeTriangles.flatMap { it.vertices() }
            RouteLayoutPlanner.isRoute(vertices, conventions) &&
                (!hasMixed || span(shapesForLayout.flatMap { it.vertices() }) <= span(vertices) * MIXED_ROUTE_REACH)
        }
        val routed = work.mark()
        val route = if (isRoute) try {
            planRoute(RouteFigures.of(routeTriangles), children, traps_, myDXFDedList, shift, upperTitle.bottom, requestedDen, !hasMixed, arrangeSeams)
        } catch (e: DxfLayoutException) {
            // 帯は三角形で切るので、付いた台形の分だけ用紙を越えることがある。その時は 1 枚に収める。
            if (hasMixed) null else throw e
        } else if (hasMixed) try {
            mixedRouteFigures(trilistNumbered, children, upperTitle.bottom)
                ?.let { planRoute(it, emptyList(), emptyList(), myDXFDedList, shift, upperTitle.bottom, requestedDen, false, arrangeSeams) }
        } catch (_: DxfLayoutException) {
            null // 1 つで用紙を越える区間がある。1 枚に縮めれば収まる
        } else null
        work.add(ExportWork.ROUTE, routed)
        lastRoute = route
        // 帯に切らなかった台形の細長い図は、起点を左にして横に寝かせ、1 枚に収める
        val twist = if (!hasMixed || route != null) null else {
            val figures = shapesForLayout.sortedBy { it.mynumber }.map { it.vertices() }
            if (RouteLayoutPlanner.isRoute(figures.flatten(), conventions)) RouteSimpleLayout.bandAngle(figures, figures.indices) else 0.0
        }
        mixedTwist = twist
        val origin = PointXY(0.0, 0.0)
        fun turned(point: PointXY) = if (twist == null) point else point.rotate(origin, twist)
        val drawn = route?.plan ?: PaperLayoutPlanner.plan(
            modelPointsMm = modelPointsMm.map(::turned),
            paper = paper,
            requestedScaleDen = requestedDen,
            outerMarginMm = outerMarginCm * 10.0,
            upperTitle = upperTitle,
            splitLongRoutes = false,
            conventions = conventions,
        ) { denominator ->
            prepareLabels(denominator)
            PaperLayoutPlanner.Content(
                geometryOutlinesMm = shapesForLayout.flatMap { shape ->
                    val vertices = shape.vertices()
                    vertices.indices.map { i ->
                        listOf(vertices[i].scale(1000.0), vertices[(i + 1) % vertices.size].scale(1000.0))
                    }
                },
                labelOutlinesMm = if (twist != null) mixedInk(triangles, myDXFDedList, twist) { trilistNumbered.size() + it + 1 }.mapNotNull {
                    if (it is DrawPrim.Line) listOf(it.p1.scale(1000.0), it.p2.scale(1000.0)) else labelOutlineMm(it)
                } else buildList {
                    myDXFDedList.dedlist_.forEach { addAll(deductionOutlinesMm(it)) }
                    triangles.forEach { addAll(buildTrianglePrims(it).mapNotNull(::labelOutlineMm)) }
                },
                stationsMm = triangles.filter { it.name.isNotBlank() }
                    .map { PointXY((it.pointAB.x + it.point[0].x) / 2, (it.pointAB.y + it.point[0].y) / 2).scale(1000.0, 1000.0) },
            ).let { c ->
                if (twist == null) c
                else PaperLayoutPlanner.Content(geometryOutlinesMm = c.geometryOutlinesMm.map { it.map(::turned) },
                    labelOutlinesMm = c.labelOutlinesMm.map { it.map(::turned) }, stationsMm = c.stationsMm.map(::turned))
            }
        }.let { plan ->
            if (twist == null) plan else plan.copy(sheets = plan.sheets.map { sheet ->
                sheet.copy(bands = sheet.bands.map { band ->
                    val center = PointXY(band.viewCenterX, band.viewCenterY).rotate(origin, -twist)
                    band.copy(viewCenterX = center.x, viewCenterY = center.y, twistAngleDeg = twist)
                })
            })
        }
        val total = drawn.sheets.size + areaTablePageCount
        val plan = drawn.copy(sheets = drawn.sheets.map { it.copy(totalSheets = total) } +
            (drawn.sheets.size + 1..total).map { PaperLayoutPlanner.SheetPlan("Layout$it", it, total, emptyList()) })
        lastLayoutPlan = plan

        val printScale = PrintScale(1f, plan.scaleDen.toFloat())
        currentPrintScale = printScale

        println("=== DXF生成設定 (Paper Space Auto-Layout) ===")
        println("用紙: ${paper.name} (${paper.width}×${paper.height}mm)")
        work.add(ExportWork.UNTIL_SCALE, untilScale)
        println("縮尺: 1/${plan.scaleDen.toInt()} (sheets=${plan.sheets.size}, bands=${plan.sheets.sumOf { it.bands.size }})")
        prepared = Prepared(
            plan = plan, printScale = printScale, route = route, triangles = triangles,
            trilistNumbered = trilistNumbered, myDXFDedList = myDXFDedList,
            handle = handleGen.mark(), unitscale = unitscale_, activeLayer = activeLayer, printscale = printscale_,
        )
        emit(work, prepared!!)
    }

    /** 配置と割り付けまでの結果。図面名 (表題欄) を変えた時は、これを使って書き出しだけをやり直す ([rewrite])。 */
    private class Prepared(
        val plan: PaperLayoutPlanner.PaperLayoutPlan,
        val printScale: PrintScale,
        val route: RouteOutput?,
        val triangles: List<com.jpaver.trianglelist.editmodel.Triangle>,
        val trilistNumbered: com.jpaver.trianglelist.editmodel.TriangleList,
        val myDXFDedList: com.jpaver.trianglelist.editmodel.DeductionList,
        val handle: Int,
        val unitscale: Float,
        val activeLayer: String,
        val printscale: Float,
    )

    private var prepared: Prepared? = null

    /** 台形から先の三角形の写し。 */
    private var mixedChildren: List<Triangle> = emptyList()

    /** 帯に切らない台形の図を紙面で回す角度 (度)。台形が無いか、三角形の路線として切る時は null。 */
    private var mixedTwist: Double? = null

    /** [twist] だけ回して置く図の、用紙の右 (モデルでの向き、ADR 0011)。 */
    private fun rightOf(twist: Double): PointXY {
        val r = -twist * kotlin.math.PI / 180.0
        return PointXY(kotlin.math.cos(r), kotlin.math.sin(r))
    }

    /**
     * 帯に切る路線の図形を、切る順に並べたもの。
     * [positions] は配置 (LabelArrange) に渡す並びでの番号、[slots] は番号丸に書く番号、[parents] は親の並び順。
     */
    private class RouteFigures(val shapes: List<CycleShape>, val positions: List<Int>, val slots: List<Int>, val parents: List<Int?>) {
        companion object {
            fun of(triangles: List<Triangle>): RouteFigures {
                val indexByNumber = triangles.withIndex().associate { (index, triangle) -> triangle.mynumber to index }
                return RouteFigures(triangles, triangles.indices.map { it + 1 }, triangles.map { it.mynumber },
                    triangles.map { indexByNumber[it.parentnumber] })
            }
        }
    }

    /**
     * 枝を親のすぐ後に、いちばん長く続く先 (本線) を最後に並べる。枝だけが別の用紙に離れず、終点が本線の端になる。
     * [numbered] は番号順 (親は子より前)、[parentOf] は親 (無ければ負)、[length] は図形の長さ。
     */
    private fun trunkOrder(numbered: List<Int>, parentOf: List<Int>, length: (Int) -> Double): List<Int> {
        val children = numbered.groupBy { parentOf[it] }
        val reach = DoubleArray(numbered.size)
        for (i in numbered.asReversed()) reach[i] = length(i) + (children[i]?.maxOf { reach[it] } ?: 0.0)
        val waiting = ArrayDeque(numbered.filter { parentOf[it] < 0 })
        return buildList {
            while (waiting.isNotEmpty()) {
                val next = waiting.removeFirst()
                add(next)
                waiting.addAll(0, children[next].orEmpty().sortedBy { reach[it] })
            }
        }
    }

    /**
     * 台形が主の細長い図を、三角形の路線と同じように帯へ切る時の並び (番号の順)。
     * 路線の縮尺の上限で 1 枚に収まる図は切らないので null。
     */
    private fun mixedRouteFigures(listed: TriangleList, children: List<Triangle>, upperTitleBottom: Double): RouteFigures? {
        val mixed = traps_ + trapTris_
        val given = trilist_.trilist + mixed
        val numbered = given.indices.sortedBy { if (it < listed.size()) it else listed.size() + mixed[it - listed.size()].mynumber }
        // 書き出すのは写し。台形だけは元の図形をそのまま使う
        val drawn = listed.trilist + traps_ + children
        val parentOf = given.indices.map { i ->
            when (val shape = given[i]) {
                is Rectangle -> given.indexOfFirst { it === shape.nodeA }
                is Triangle -> if (i < listed.size()) shape.parentnumber - 1 else given.indexOfFirst { it === shape.node.a }
                else -> -1
            }
        }
        val order = trunkOrder(numbered, parentOf) { span(drawn[it].vertices()) }
        val shapes = order.map { drawn[it] }
        val vertices = shapes.map { it.vertices() }
        val points = vertices.flatten()
        if (!RouteLayoutPlanner.isRoute(points, conventions)) return null
        val box = RouteSimpleLayout.rotateBounds(points, RouteSimpleLayout.bandAngle(vertices, vertices.indices))
        val area = RouteLayoutPlanner.usableArea(paper, outerMarginCm * 10.0, upperTitleBottom, conventions)
        if (PaperLayoutPlanner.minimumDen(box.width * 1000, box.height * 1000, area.right - area.left, area.top - area.bottom) <=
            conventions.routeScaleLimit) return null
        val parents = order.map { i -> order.indexOf(parentOf[i]).takeIf { it >= 0 } }
        val rectangles = listed.size() until listed.size() + traps_.size
        // LabelArrange には 三角形 (一覧 + 台形の先) → 台形 の順で渡している
        val positions = order.map { if (it < rectangles.first) it + 1 else if (it in rectangles) it + children.size + 1 else it - traps_.size + 1 }
        return RouteFigures(shapes, positions, order.map { it + 1 }, parents)
    }

    /**
     * 帯に切らない台形の図の中身 (モデルの座標)。紙面では [twist] だけ回るので、番号丸と控除の文字は
     * 回した後に正立するように書く。
     */
    private fun mixedInk(triangles: List<Triangle>, deductions: DeductionList, twist: Double, number: (Int) -> Int): List<DrawPrim> {
        val origin = PointXY(0.0, 0.0)
        val previous = viewRight
        viewRight = rightOf(twist)
        try {
            val figures = triangles.flatMap { buildTriangleHatchPrims(it) } + traps_.flatMap { buildRectangleHatchPrims(it) } +
                triangles.flatMap { buildTrianglePrims(it) } +
                traps_.flatMapIndexed { i, rect -> buildRectanglePrims(rect, number(i)) }
            return figures.map { it.place(twist, origin).fromPaperAlignment(twist) } +
                mixedFlags(deductions, twist) +
                buildGroupTitlePrims(triangles + traps_, twist)
        } finally {
            viewRight = previous
        }
    }

    private fun mixedFlags(deductions: DeductionList, twist: Double): List<DrawPrim> {
        val origin = PointXY(0.0, 0.0)
        return recorded {
            for (source in deductions.dedlist_) writeDeduction(source.clone().also {
                it.point = source.point.rotate(origin, twist)
                it.pointFlag = source.pointFlag.rotate(origin, twist)
                it.shapeAngle = source.shapeAngle - twist
            })
        }.map { it.fromPaperAlignment(twist) }
    }

    /**
     * 台形の寸法を、三角形の寸法・番号丸・測点名・辺に重ならない所へ 1 つずつ置く。
     * 三角形の自動配置 (LabelArrange) は台形の寸法を動かさないので、その後に行う。
     * [flags] は控除 (モデルの座標)、[seams] は親が別の帯にあり、起点側の幅をもう一度書く台形。
     */
    private fun arrangeRectangleDims(triangles: List<Triangle>, rectangles: List<Rectangle>, flags: List<DrawPrim>, twist: Double, seams: Set<Rectangle> = emptySet()) {
        val field = CollisionField()
        fun boxOf(text: DrawPrim.Text): LabelBox? {
            val c = routeOutline(text)
            if (c.size < 4) return null
            return LabelBox(c[0].calcMidPoint(c[2]), c[0].lengthTo(c[1]), c[1].lengthTo(c[2]), text.angle)
        }
        /** [text] を置いた時の重なり。隣の文字とくっついて別の数字に読めないよう、すき間の分だけ広げて調べる。 */
        fun crowding(text: DrawPrim.Text): Double {
            val box = boxOf(text) ?: return 0.0
            val roomy = LabelBox(box.center, box.widthMm + textscale_ * 0.8, box.heightMm + textscale_ * 0.2, box.rotationDeg)
            // すき間が要るのは文字と番号丸に対して。線にまで求めると、半幅ぴったりに入る幅の数字が中心線をまたぐ所へ逃げる
            return (field.query(box).filter { it.kind == ObstacleKind.EDGE }.sumOf { it.depthMm } +
                field.query(roomy).filter { it.kind != ObstacleKind.EDGE }.sumOf { it.depthMm * 4 }) / textscale_
        }
        fun block(prims: List<DrawPrim>) {
            for (p in prims) when (p) {
                is DrawPrim.Line -> field.addEdge("line", p.p1, p.p2)
                is DrawPrim.Circle -> field.addCircle("circle", p.center, p.size.toDouble())
                is DrawPrim.Text -> boxOf(p)?.let { field.addBox("text", it) }
                else -> Unit
            }
        }
        val previous = viewRight
        viewRight = rightOf(twist)
        try {
            fun sideA(t: Triangle) = t.dimensionPlacement(0, viewRight).let { DrawPrim.Text(t.strLengthA, it.dimpoint, WHITE, textscale_, 1, it.verticalDxf, it.angle, 1f) }
            // 段差で付いた三角形の A 辺は、親の幅と同じ線の両側に並ぶので、親の幅のあとに置く
            val steps = triangles.filter { t -> mixedChildren.any { it === t } && t.cParam_.type != 0 && t.dim.horizontal.a <= 2 }
            triangles.forEach { t ->
                val prims = buildTrianglePrims(t)
                block(if (steps.any { it === t }) prims - sideA(t) else prims)
            }
            block(flags)
            for (rect in rectangles) block(buildRectanglePrims(rect, 0).filterNot { it is DrawPrim.Text && it.color == WHITE })
            rectangleDims = rectangleDims + rectangles.associateWith { rect ->
                // 延長は置ける所が中心線の両脇だけなので先に決め、幅の方がよける
                (rectangleDimSides(rect) + if (rect in seams) listOf(0) else emptyList()).distinct().sortedByDescending { it == 1 }.associateWith { side ->
                    val given = RectangleDim.of(rect, side)
                    val length = if (side == 1) rect.height else if (side == 0) rect.widthA else rect.widthB
                    val slides = listOf(0.0) + (1..10).flatMap { listOf(it * 0.05 * length, -it * 0.05 * length) }
                    // 幅は段差の両側で値が違うので、自分の図形の側から出さない。延長は垂線のどちら側でもよい
                    val sides = if (side == 1) listOf(given.vertical, if (given.vertical == 1) 3 else 1) else listOf(given.vertical)
                    // 数字が辺の端からはみ出す所へは動かさない (幅が図形の外に出ると、どの幅か読めない)
                    val room = (length - length.toFloat().formattedString(2).trim().length * 0.5 * textscale_) / 2
                    val options = sides.flatMap { v ->
                        slides.map { given.copy(vertical = v, slide = given.slide + it) }
                    }.filter { it.slide == given.slide || kotlin.math.abs(it.slide) <= room }
                    val best = if (given.horizontal != 0) given else options.minBy { option ->
                        crowding(rectangleDimPrims(rect, side, option).firstNotNullOf { it as? DrawPrim.Text }) +
                            // 同じなら元の置き方に近いもの
                            kotlin.math.abs(option.slide - given.slide) / length * 0.1 + if (option.vertical == given.vertical) 0.0 else 0.02
                    }
                    block(rectangleDimPrims(rect, side, best))
                    best
                }
            }
            for (t in steps) {
                val a = t.vertices()[0]
                val along = t.vertices()[1].minus(a)
                fun isInside(p: PointXY) = along.outerProduct(p.minus(a)) * along.outerProduct(t.vertices()[2].minus(a)) > 0
                fun place(v: Int, slide: Int) {
                    t.dimVertical = t.dimVertical.copy(a = v)
                    t.dimSlide = t.dimSlide.copy(a = slide)
                }
                val best = listOf(1, 3).flatMap { v -> (-8..8).map { v to it } }.minBy { (v, slide) ->
                    place(v, slide)
                    val text = sideA(t)
                    val c = routeOutline(text)
                    crowding(text) + kotlin.math.abs(slide) * 0.01 + if (c.size < 4 || isInside(c[0].calcMidPoint(c[2]))) 0.0 else 1.0
                }
                place(best.first, best.second)
                block(listOf(sideA(t)))
            }
        } finally {
            viewRight = previous
        }
    }

    private fun span(points: List<PointXY>) = kotlin.math.hypot(
        points.maxOf { it.x } - points.minOf { it.x }, points.maxOf { it.y } - points.minOf { it.y })

    /**
     * 配置と割り付けはそのままに、書き出しだけをやり直す (2026-12-18 ユーザー「表題部の変更は切り離して、
     * 全体を再構成しなくて済むようにすれば早くなる」)。図面名 (setNames) を変えたあとに呼ぶ。
     * 図面名は配置にも割り付けにも効かないので、最初からその名前で save() したのと同じ DXF になる。
     * 紙面の自動割り付け (paperSpaceAutoLayout) の save() のあとだけ使える。
     */
    fun rewrite() {
        val p = checkNotNull(prepared) { "rewrite() は紙面の自動割り付けの save() のあとに呼ぶ" }
        handleGen.reset(p.handle)
        unitscale_ = p.unitscale
        activeLayer = p.activeLayer
        printscale_ = p.printscale
        dxfEntity = DxfEntity(handleGen, unitscale_, activeLayer, preciseModelTextHeight = paperSpaceAutoLayout || dimensionTextPaperMm != null)
        exportWork = ExportWork()
        ExportWork.active = exportWork
        try {
            emit(exportWork, p)
        } finally {
            ExportWork.active = null
        }
    }

    /**
     * 番号丸の数字を開始番号・逆順で振ってから書き出す。配置と割り付けは並び順の番号のまま ([Prepared])。
     * 逆順は従来どおり 個数..1 (開始番号は使わない)。
     */
    private fun emit(work: ExportWork, p: Prepared) {
        val list = p.trilistNumbered.trilist
        val mixed = traps_ + trapTris_
        val given = mixed.map { it.mynumber }
        val count = list.size + mixed.size
        // 台形と、その先の三角形は種類ごとに並んでいる。数字は渡された番号 (行の順) に従って振る
        val rank = IntArray(mixed.size)
        mixed.indices.sortedBy { given[it] }.forEachIndexed { r, i -> rank[i] = r }
        val number: (Int) -> Int = { slot ->
            val k = if (slot <= list.size) slot else list.size + rank[slot - list.size - 1] + 1
            if (isReverse_) count - k + 1 else startTriNumber_ + k - 1
        }
        list.forEachIndexed { i, t -> t.mynumber = number(i + 1) }
        mixed.forEachIndexed { i, s -> s.mynumber = number(list.size + i + 1) }
        mixedChildren.forEachIndexed { i, t -> t.mynumber = number(list.size + traps_.size + i + 1) }
        try {
            emitNumbered(work, Prepared(
                plan = p.plan, printScale = p.printScale, route = p.route?.renumbered(number),
                triangles = p.triangles, trilistNumbered = p.trilistNumbered, myDXFDedList = p.myDXFDedList,
                handle = p.handle, unitscale = p.unitscale, activeLayer = p.activeLayer, printscale = p.printscale,
            ))
        } finally {
            list.forEachIndexed { i, t -> t.mynumber = i + 1 }
            mixed.forEachIndexed { i, s -> s.mynumber = given[i] }
            mixedChildren.forEachIndexed { i, t -> t.mynumber = list.size + traps_.size + i + 1 }
        }
    }

    private fun emitNumbered(work: ExportWork, p: Prepared) {
        val written = work.mark()
        val plan = p.plan
        val printScale = p.printScale
        val route = p.route
        val triangles = p.triangles
        val trilistNumbered = p.trilistNumbered
        val myDXFDedList = p.myDXFDedList

        // 3. 各レイアウトシートのペーパー空間エンティティを事前生成
        val mainWriter = writer
        val savedZumennum = zumennum_
        val savedPrintScale = printscale_
        printscale_ = (plan.scaleDen / 100.0).toFloat()

        var layout1Entities = ""
        var layout1ExtDictHandle: String? = null
        val extraLayoutBlocks = mutableListOf<TablesBuilder.ExtraLayoutBlock>()
        val extraLayoutSpecs = mutableListOf<ObjectsBuilder.ExtraPaperLayoutSpec>()
        val titleGroups = mutableListOf<ObjectsBuilder.TitleGroupSpec>()
        val sortTables = mutableListOf<ObjectsBuilder.SortentsSpec>()

        val txMin = (paperWcm * 0.75f * 10f).toDouble()
        val txMax = ((paperWcm - outerMarginCm) * 10f).toDouble()
        val tyMin = (outerMarginCm * 10f).toDouble()
        val tyMax = ((outerMarginCm + 6f) * 10f).toDouble()
        val creditTextSize = TextSizePolicy.resolve(TextRole.BottomCredit)
        val tables = if (areaTablePageCount == 0) emptyList()
            else areaTables(trilistNumbered, myDXFDedList)
        fun tableOf(sheetIndex: Int): List<DrawPrim> = tables.getOrNull(sheetIndex - (plan.sheets.size - tables.size)).orEmpty()

        if (modelSpaceSheets) {
            writeModelSpaceSheets(
                work = work,
                written = written,
                plan = plan,
                printScale = printScale,
                route = route,
                triangles = triangles,
                trilistNumbered = trilistNumbered,
                myDXFDedList = myDXFDedList,
                savedZumennum = savedZumennum,
                savedPrintScale = savedPrintScale,
                creditTextSize = creditTextSize.value,
                tableOf = ::tableOf,
            )
            return
        }

        val sharedTitleOffsetCm = -100000f
        val sharedTitleOffsetMm = sharedTitleOffsetCm * 10.0
        val titleCenterX = ((txMin + txMax) * 0.5).toFloat()
        val titleCenterY = ((tyMin + tyMax) * 0.5).toFloat()
        val titleW = (txMax - txMin + 1.0).toFloat()
        val titleH = (tyMax - tyMin + 1.0).toFloat()

        val clips = route?.clips.orEmpty().iterator()
        var clipsWritten = false
        val paperSigns = route?.runs?.iterator()
        val frozen = route?.frozenLayers.orEmpty().iterator()
        val previewRuns = route?.runs.orEmpty().iterator()
        for ((sheetIndex, sheet) in plan.sheets.withIndex()) {
            val blockRecordHandle = if (sheetIndex == 0) "32" else handleGen.new()
            val layoutHandle = if (sheetIndex == 0) "35" else handleGen.new()
            val extDictHandle = handleGen.new()
            val titleGroupHandle = handleGen.new()
            val sheetBuf = StringBuilder()
            val allSheetHandles = mutableListOf<String>()
            val titleHandles = mutableListOf<String>()

            writer = sheetBuf
            zumennum_ = if (sheet.totalSheets > 1) "${sheet.sheetNumber}/${sheet.totalSheets}" else savedZumennum

            // Draw order 1: VIEWPORTs (必須メイン id=1 + 各帯 id=2, 3, ...)
            allSheetHandles.add(
                writeViewportEntity(
                    centerX = paper.width * 25f, centerY = paper.height * 25f,
                    paperW = paper.width * 55f, paperH = paper.height * 55f,
                    viewCenterX = paper.width * 25f, viewCenterY = paper.height * 25f,
                    viewHeight = paper.height * 55f,
                    status = 1, id = 1, flags = 557088,
                    ownerHandle = blockRecordHandle,
                    twistAngleDeg = 0.0,
                )
            )
            for ((bIdx, band) in sheet.bands.withIndex()) {
                val clipPoints = if (clips.hasNext()) clips.next()
                    else titleNotchClip(band, txMin, tyMax)
                val clipHandle = clipPoints?.let {
                    clipsWritten = true
                    writeViewportClip(it, blockRecordHandle).also { h -> allSheetHandles.add(h) }
                }
                allSheetHandles.add(
                    writeViewportEntity(
                        centerX = band.paperCenterX.toFloat(),
                        centerY = band.paperCenterY.toFloat(),
                        paperW = band.paperWidth.toFloat(),
                        paperH = band.paperHeight.toFloat(),
                        viewCenterX = band.viewCenterX.toFloat(),
                        viewCenterY = band.viewCenterY.toFloat(),
                        viewHeight = band.viewHeight.toFloat(),
                        status = bIdx + 2,
                        id = bIdx + 2,
                        flags = 0,
                        ownerHandle = blockRecordHandle,
                        twistAngleDeg = band.twistAngleDeg,
                        clipHandle = clipHandle,
                        frozenLayers = if (frozen.hasNext()) frozen.next() else emptyList(),
                    )
                )
            }
            // モデル空間に 1 つだけ置いた共通タイトルフレームを 1:1 で参照するビューポート
            allSheetHandles.add(
                writeViewportEntity(
                    centerX = titleCenterX,
                    centerY = titleCenterY,
                    paperW = titleW,
                    paperH = titleH,
                    viewCenterX = titleCenterX,
                    viewCenterY = (titleCenterY + sharedTitleOffsetMm).toFloat(),
                    viewHeight = titleH,
                    status = sheet.bands.size + 2,
                    id = sheet.bands.size + 2,
                    flags = 0,
                    ownerHandle = blockRecordHandle,
                    twistAngleDeg = 0.0,
                )
            )

            val overview = route?.overview?.takeIf { sheetIndex == 0 }
            if (paperSigns != null) {
                unitscale_ = 1f
                dxfEntity.setUnitScale(1f)
                dxfEntity.setActiveLayer("0")
                dxfEntity.setPaperSpaceContext(blockRecordHandle, paperSpace = true, sink = allSheetHandles)
                if (overview != null) drawScene(overview.ink)
                drawScene(route?.pageLocators?.get(sheet.sheetNumber).orEmpty())
                repeat(sheet.bands.size) { drawScene(paperSigns.next().paperSigns) }
            }

            val table = tableOf(sheetIndex)
            if (table.isNotEmpty()) {
                unitscale_ = 1f
                dxfEntity.setUnitScale(1f)
                dxfEntity.setActiveLayer("0")
                dxfEntity.setPaperSpaceContext(blockRecordHandle, paperSpace = true, sink = allSheetHandles)
                drawScene(table)
            }

            val bandDens = sheet.bands.mapNotNull { b ->
                if (b.paperHeight > 0.0) kotlin.math.round(b.viewHeight / b.paperHeight).toInt() else null
            }
            val mixedScales = bandDens.distinct().size > 1
            val scaleLabel = if (table.isNotEmpty()) NO_SCALE else if (mixedScales) "図示" else null
            if (mixedScales && paperSigns != null) {
                unitscale_ = 1f
                dxfEntity.setUnitScale(1f)
                dxfEntity.setActiveLayer("0")
                dxfEntity.setPaperSpaceContext(blockRecordHandle, paperSpace = true, sink = allSheetHandles)
                drawScene(bandScaleLabels(sheet.bands))
            }

            // Draw order 2: 外枠 + 上部タイトル + クレジット (C-TTL-OUTR, cm -> mm = ×10)
            unitscale_ = 10f
            dxfEntity.setUnitScale(10f)
            activeLayer = "C-TTL-OUTR"
            dxfEntity.setActiveLayer(activeLayer)
            dxfEntity.setPaperSpaceContext(blockRecordHandle, paperSpace = true, sink = allSheetHandles)
            writeOuterFrame(1f)
            writeTopTitle(scale = 1f, textsize = textscale_)
            writeTextHV(
                zumeninfo.tCredit_,
                com.example.trilib.PointXY(outerMarginCm + 0.2f, outerMarginCm + 0.15f, 1f),
                WHITE,
                creditTextSize.value,
                0,
                1,
                0.0,
                1f,
            )

            // 表題欄の背面マスクは置かない: CADWe'll は白の塗り (ACI 7/255、トゥルーカラー無視) を黒で描く。
            // 表題欄にかかるビューポートは titleNotchClip で切り欠く。
            // Draw order 3: シート固有の縮尺・図面番号のみペーパー空間に書く (共通タイトル枠はモデル空間参照)
            activeLayer = "C-TTL-FRAM"
            dxfEntity.setActiveLayer(activeLayer)
            dxfEntity.setPaperSpaceContext(blockRecordHandle, paperSpace = true, sink = titleHandles, reactor = titleGroupHandle)
            writeTitleBlockOnly(
                scale = 1f,
                includeCredit = false,
                scaleDen = if (sheetIndex == 0) overview?.denominator else bandDens.distinct().singleOrNull(),
                scaleLabel = scaleLabel,
                includeShared = false,
                includeSheetSpecific = true,
            )
            allSheetHandles.addAll(titleHandles)

            if (previewSheet != null || paperSheet != null) {
                val composed = composeSheet(
                    sheet, plan.sheets.size, overview?.ink.orEmpty(), route, previewRuns, triangles, trilistNumbered, myDXFDedList,
                    scaleDen = if (sheetIndex == 0) overview?.denominator else bandDens.distinct().singleOrNull(),
                    mixedScales = mixedScales,
                    scaleLabel = scaleLabel,
                    table = table,
                )
                paperSheet?.invoke(composed)
                previewSheet?.invoke(sheet.sheetNumber, previewDxf(composed))
            }

            titleGroups.add(
                ObjectsBuilder.TitleGroupSpec(
                    name = "TITLE_BLOCK_${sheet.layoutName}",
                    description = "Original 6-row title block (${sheet.layoutName})",
                    entityHandles = titleHandles,
                    handle = titleGroupHandle,
                )
            )
            sortTables.add(
                ObjectsBuilder.SortentsSpec(
                    extDictHandle = extDictHandle,
                    blockRecordHandle = blockRecordHandle,
                    orderedEntityHandles = allSheetHandles,
                )
            )

            if (sheetIndex == 0) {
                layout1Entities = sheetBuf.toString()
                layout1ExtDictHandle = extDictHandle
            } else {
                extraLayoutBlocks.add(
                    TablesBuilder.ExtraLayoutBlock(
                        blockName = "*Paper_Space${sheetIndex - 1}",
                        blockRecordHandle = blockRecordHandle,
                        layoutHandle = layoutHandle,
                        blockBeginHandle = handleGen.new(),
                        blockEndHandle = handleGen.new(),
                        entitiesContent = sheetBuf.toString(),
                        sortentsExtDictHandle = extDictHandle,
                    )
                )
                extraLayoutSpecs.add(
                    ObjectsBuilder.ExtraPaperLayoutSpec(
                        name = sheet.layoutName,
                        layoutHandle = layoutHandle,
                        blockRecordHandle = blockRecordHandle,
                        tabOrder = sheetIndex + 1,
                    )
                )
            }
        }

        if (route?.overview != null) paperModel?.invoke(
            PaperPart(PaperPart.Kind.MODEL, 1000.0 / plan.scaleDen, recorded {
                for (run in route.runs) drawScene(run.geometry + run.annotations)
            }),
        )

        // 状態復元してモデル空間エンティティを書き出す
        // $HANDSEED は全ハンドル採番後の値にする必要があるため、本体を先にバッファへ書く
        val bodyBuf = StringBuilder()
        writer = bodyBuf
        zumennum_ = savedZumennum
        printscale_ = savedPrintScale
        unitscale_ = 1000f
        dxfEntity.setUnitScale(1000f)
        dxfEntity.setPaperSpaceContext("36", paperSpace = false, sink = null)

        tablesBuilder.writeMinimalTables(
            w = writer,
            layers = listOf("0", "C-COL-COL1", "C-TTL-FRAM", "VIEWPORTS", "C-TTL-OUTR", "C-COL-HATCH") +
                if (clipsWritten) listOf("C-VPRT-CLIP") else emptyList(),
            primaryPaperExtDictHandle = layout1ExtDictHandle,
            extraLayouts = extraLayoutBlocks,
            additionalLayers = route?.layerHandles.orEmpty(),
        )

        writer.append("0\nSECTION\n2\nENTITIES\n")

        // モデル空間: 図形本体 (HATCH -> 線・寸法・番号)
        activeLayer = "C-COL-HATCH"
        dxfEntity.setActiveLayer(activeLayer)
        val mixedInk = mixedTwist?.let { twist -> mixedInk(triangles, myDXFDedList, twist) { traps_[it].mynumber } }
        if (mixedInk != null) drawScene(mixedInk.filterIsInstance<DrawPrim.Hatch>())
        else if (route == null) drawAllHatches(trilistNumbered, traps_, trapTris_)
        else for ((index, run) in route.runs.withIndex()) {
            activeLayer = routeHatchLayer(index).takeIf { it in route.layerHandles } ?: "C-COL-HATCH"
            dxfEntity.setActiveLayer(activeLayer)
            drawScene(run.geometry.filterIsInstance<DrawPrim.Hatch>())
        }

        activeLayer = "0"
        dxfEntity.setActiveLayer(activeLayer)
        if (mixedInk != null) drawScene(mixedInk.filterNot { it is DrawPrim.Hatch })
        else if (route == null) drawAllMainEntities(trilistNumbered, traps_, triangles.drop(trilistNumbered.size()), myDXFDedList)
        else {
            for ((index, run) in route.runs.withIndex()) {
                dxfEntity.setActiveLayer(routeGeometryLayer(index).takeIf { it in route.layerHandles } ?: "0")
                drawScene(run.geometry.filterNot { it is DrawPrim.Hatch })
                dxfEntity.setActiveLayer(routeLayer(index).takeIf { it in route.layerHandles } ?: "0")
                drawScene(run.annotations)
            }
            dxfEntity.setActiveLayer("0")
        }

        // モデル空間に共通タイトルフレームを 1 か所だけ配置 (各レイアウトから 1:1 ビューポートで参照)
        activeLayer = "C-TTL-FRAM"
        dxfEntity.setActiveLayer(activeLayer)
        dxfEntity.setUnitScale(10f)
        writeTitleBlockOnly(
            scale = 1f,
            includeCredit = false,
            yOffsetCm = sharedTitleOffsetCm,
            includeShared = true,
            includeSheetSpecific = false,
        )
        dxfEntity.setUnitScale(1000f)
        dxfEntity.setActiveLayer("0")

        // Layout1 ペーパー空間エンティティ
        writer.append(layout1Entities)

        writer.append("0\nENDSEC\n")

        objectsBuilder.writeCompleteObjects(
            w = writer,
            paper = paper,
            printScale = printScale,
            blkPaper = "32",
            extraLayouts = extraLayoutSpecs,
            groups = titleGroups,
            sortTables = sortTables,
        )
        writer = mainWriter
        DxfHeader(handleGen).header(writer, paper, printScale)
        writer.append(bodyBuf)
        work.add(ExportWork.WRITE, written)
    }

    /** 紙面 1 枚の中身を書式によらない形で集める。位置・大きさ・文字は書き出す DXF と同じ値を使う。 */
    private fun composeSheet(
        sheet: PaperLayoutPlanner.SheetPlan,
        sheetCount: Int,
        overview: List<DrawPrim>,
        route: RouteOutput?,
        runs: Iterator<RouteRun>,
        triangles: List<Triangle>,
        trilistNumbered: TriangleList,
        deductions: DeductionList,
        scaleDen: Int?,
        mixedScales: Boolean,
        scaleLabel: String?,
        table: List<DrawPrim>,
    ): PaperSheet {
        fun part(kind: PaperPart.Kind, mmPerUnit: Double, draw: () -> Unit) = PaperPart(kind, mmPerUnit, recorded(draw))
        val parts = buildList {
            add(part(PaperPart.Kind.SIGN, 1.0) {
                drawScene(overview)
                drawScene(route?.pageLocators?.get(sheet.sheetNumber).orEmpty())
                drawScene(table)
            })
            for (band in sheet.bands) {
                val run = if (route != null) runs.next() else null
                val offset = band.paperOffset()
                add(part(PaperPart.Kind.BAND, band.mmPerUnit) {
                    if (run != null) drawScene((run.geometry + run.annotations).map { it.place(band.twistAngleDeg, offset) })
                    else if (mixedTwist != null) drawScene(mixedInk(triangles, deductions, band.twistAngleDeg) { traps_[it].mynumber }
                        .map { it.place(band.twistAngleDeg, offset) })
                    else {
                        // 単一図の寸法は保存時に確定した配置をそのまま転写する。
                        val ink = triangles.flatMap { buildTriangleHatchPrims(it) } +
                            triangles.flatMap { buildTrianglePrims(it) } +
                            buildGroupTitlePrims(triangles, band.twistAngleDeg)
                        drawScene(ink.map { it.place(band.twistAngleDeg, offset) })
                        val moved = deductions.clone()
                        moved.move(offset)
                        for (i in 1..moved.size()) writeDeduction(moved.get(i))
                    }
                })
                if (run != null) add(part(PaperPart.Kind.SIGN, 1.0) { drawScene(run.paperSigns) })
            }
            if (mixedScales) add(part(PaperPart.Kind.SIGN, 1.0) { drawScene(bandScaleLabels(sheet.bands)) })
            add(part(PaperPart.Kind.FRAME, 10.0) {
                writeOuterFrame(1f)
                writeTopTitle(scale = 1f, textsize = textscale_)
            })
            add(part(PaperPart.Kind.TITLE, 10.0) {
                writeTitleBlockOnly(
                    scale = 1f,
                    includeCredit = true,
                    scaleDen = scaleDen,
                    scaleLabel = scaleLabel,
                )
            })
        }
        return PaperSheet(sheet.sheetNumber, sheetCount, paper, parts)
    }

    /** 紙面を用紙 mm の DXF にする (プレビューと PDF はこれを描く)。 */
    private fun previewDxf(sheet: PaperSheet): String {
        val sheetWriter = writer
        val sheetEntity = dxfEntity
        val handles = HandleGen(100)
        val preview = StringBuilder()
        val unit = PrintScale(1f, 1f)
        DxfHeader(handles).header(preview, sheet.paper, unit)
        TablesBuilder().writeMinimalTables(preview, listOf("0", "C-COL-COL1", "C-TTL-FRAM"))
        preview.append("0\nSECTION\n2\nENTITIES\n")
        writer = preview
        dxfEntity = DxfEntity(handles, 1f, preciseModelTextHeight = true)
        try {
            for (part in sheet.parts) {
                val onFrame = part.kind == PaperPart.Kind.FRAME || part.kind == PaperPart.Kind.TITLE
                dxfEntity.setActiveLayer(if (onFrame) "C-TTL-FRAM" else "0")
                dxfEntity.setUnitScale(part.mmPerUnit.toFloat())
                drawScene(part.prims)
            }
            preview.append("0\nENDSEC\n")
            ObjectsBuilder(handles).writeCompleteObjects(preview, sheet.paper, unit, useLegacyLayoutHandles = true)
        } finally {
            writer = sheetWriter
            dxfEntity = sheetEntity
        }
        return preview.toString()
    }

    /**
     * 面積計算表の各ページ (紙面 mm)。番号の順に、図にある番号と辺のまま書く
     * (逆順で TriangleList.reverse() を使うと親子をつなぎ替えて辺の長さまで変わる)。
     */
    private fun areaTables(triangles: TriangleList, deductions: DeductionList): List<List<DrawPrim>> {
        val grid = areaTableGrid ?: return emptyList()
        fun number(value: Float) = value.formattedString(2)
        fun shape(shape: CycleShape): List<String> {
            val p = shape.getParams()
            return listOf(p.number.toString(), number(p.a), number(p.b), number(p.c), number(shape.getArea()))
        }
        fun title(t: TitleParamStr, last: String) =
            listOf(t.n.ifBlank { "番号" }, t.a.ifBlank { "辺A" } + "(m)", t.b.ifBlank { "辺B" } + "(m)", last + "(m)", t.type.ifBlank { "面積" } + "(m2)")
        class Part(val header: List<String>, val rows: List<List<String>>, val area: Float, val color: Int)
        val parts = listOf(
            Part(title(titleTri_, titleTri_.c.ifBlank { "辺C" }), triangles.trilist.sortedBy { it.mynumber }.map(::shape), triangles.getArea(), WHITE),
            Part(listOf("番号", "下底(m)", "上底(m)", "高さ(m)", "面積(m2)"), traps_.sortedBy { it.mynumber }.map(::shape),
                traps_.sumOf { it.getArea().toDouble() }.toFloat(), WHITE),
            Part(title(titleTri_, titleTri_.c.ifBlank { "辺C" }), trapTris_.sortedBy { it.mynumber }.map(::shape),
                trapTris_.sumOf { it.getArea().toDouble() }.toFloat(), WHITE),
            Part(
                listOf(titleDed_.name.ifBlank { "名称" }, titleDed_.a.ifBlank { "辺A" } + "(m)", titleDed_.b.ifBlank { "辺B" } + "(m)",
                    titleDed_.pl.ifBlank { "形" }, titleDed_.type.ifBlank { "面積" } + "(m2)"),
                (1..deductions.size()).map { i ->
                    val d = deductions.get(i)
                    val p = d.getParams()
                    listOf(p.name, number(p.a), if (p.type == "Box") number(p.b) else "", p.type, number(d.getArea()))
                },
                deductions.getArea(), RED,
            ),
        ).filter { it.rows.isNotEmpty() }
        if (parts.isEmpty()) return emptyList()
        val total = trilist_.getArea() + traps_.sumOf { it.getArea().toDouble() } +
            trapTris_.sumOf { it.getArea().toDouble() } - dedlist_.getArea()
        fun sum(label: String, area: Float) = listOf(label, "", "", "", number(area))
        val sections = parts.mapIndexed { i, part ->
            val subtotal = sum("${zumeninfo.mSyoukei_.trim().ifEmpty { "小計" }}(${i + 1})", part.area)
            val grand = sum(zumeninfo.mGoukei_.trim().ifEmpty { "合計" }, total.toFloat())
            AreaTable.Section(part.header, part.rows, subtotal, part.color, grand.takeIf { i == parts.lastIndex })
        }
        return AreaTable.paginate(sections, grid.columns.map { it.capacity }).map { AreaTable.prims(it, grid) }
    }

    private var recording: MutableList<DrawPrim>? = null

    /** [draw] が描く線・円・文字・塗りを、書かずに集める。 */
    private fun recorded(draw: () -> Unit): List<DrawPrim> {
        val prims = mutableListOf<DrawPrim>()
        val outer = recording
        recording = prims
        try {
            draw()
        } finally {
            recording = outer
        }
        return prims
    }

    private fun writeModelSpaceSheets(
        work: ExportWork,
        written: ExportWork.Mark,
        plan: PaperLayoutPlanner.PaperLayoutPlan,
        printScale: PrintScale,
        route: RouteOutput?,
        triangles: List<Triangle>,
        trilistNumbered: TriangleList,
        myDXFDedList: DeductionList,
        savedZumennum: String,
        savedPrintScale: Float,
        creditTextSize: Float,
        tableOf: (Int) -> List<DrawPrim>,
    ) {
        val scaleDen = plan.scaleDen
        val sheetStepMm = (paper.width + 20.0) * scaleDen
        val overview = route?.overview
        val runIter = route?.runs.orEmpty().iterator()

        val mainWriter = writer
        val bodyBuf = StringBuilder()
        writer = bodyBuf
        tablesBuilder.writeMinimalTables(
            w = writer,
            layers = listOf("0", "C-COL-COL1", "C-TTL-FRAM", "C-TTL-OUTR", "C-COL-HATCH"),
            additionalLayers = route?.layerHandles.orEmpty(),
        )
        writer.append("0\nSECTION\n2\nENTITIES\n")
        dxfEntity.setPaperSpaceContext("36", paperSpace = false, sink = null)

        for ((sheetIndex, sheet) in plan.sheets.withIndex()) {
            dxfEntity.setModelOffsetMm(sheetIndex * sheetStepMm, 0.0)
            zumennum_ = if (sheet.totalSheets > 1) "${sheet.sheetNumber}/${sheet.totalSheets}" else savedZumennum
            printscale_ = (scaleDen / 100.0).toFloat()

            val location = route?.pageLocators?.get(sheet.sheetNumber)
            val table = tableOf(sheetIndex)
            val sheetOverview = if (sheetIndex == 0) overview?.ink else location ?: table.ifEmpty { null }
            if (sheetOverview != null) {
                unitscale_ = scaleDen.toFloat()
                dxfEntity.setUnitScale(scaleDen.toFloat())
                activeLayer = "0"
                dxfEntity.setActiveLayer(activeLayer)
                drawScene(sheetOverview)
            }

            for (band in sheet.bands) {
                val run = if (route != null && runIter.hasNext()) runIter.next() else null
                val factorModel = band.mmPerUnit * scaleDen
                val offset = band.paperOffset()
                unitscale_ = factorModel.toFloat()
                dxfEntity.setUnitScale(factorModel.toFloat())
                if (run != null) {
                    activeLayer = "C-COL-HATCH"
                    dxfEntity.setActiveLayer(activeLayer)
                    drawScene(run.geometry.filterIsInstance<DrawPrim.Hatch>().map { it.place(band.twistAngleDeg, offset) })
                    activeLayer = "0"
                    dxfEntity.setActiveLayer(activeLayer)
                    drawScene(run.geometry.filterNot { it is DrawPrim.Hatch }.map { it.place(band.twistAngleDeg, offset) })
                    drawScene(run.annotations.map { it.place(band.twistAngleDeg, offset) })
                    unitscale_ = scaleDen.toFloat()
                    dxfEntity.setUnitScale(scaleDen.toFloat())
                    drawScene(run.paperSigns)
                } else if (mixedTwist != null) {
                    val (hatches, ink) = mixedInk(triangles, myDXFDedList, band.twistAngleDeg) { traps_[it].mynumber }
                        .map { it.place(band.twistAngleDeg, offset) }.partition { it is DrawPrim.Hatch }
                    activeLayer = "C-COL-HATCH"
                    dxfEntity.setActiveLayer(activeLayer)
                    drawScene(hatches)
                    activeLayer = "0"
                    dxfEntity.setActiveLayer(activeLayer)
                    drawScene(ink)
                } else {
                    val hatchPrims = triangles.flatMap { buildTriangleHatchPrims(it) }
                    activeLayer = "C-COL-HATCH"
                    dxfEntity.setActiveLayer(activeLayer)
                    drawScene(hatchPrims.map { it.place(band.twistAngleDeg, offset) })

                    val ink = triangles.flatMap { buildTrianglePrims(it) }
                    activeLayer = "0"
                    dxfEntity.setActiveLayer(activeLayer)
                    drawScene(ink.map { it.place(band.twistAngleDeg, offset) })
                    val deductions = myDXFDedList.clone()
                    deductions.move(offset)
                    for (i in 1..deductions.size()) writeDeduction(deductions.get(i))
                }
            }

            val bandDens = sheet.bands.mapNotNull { b ->
                if (b.paperHeight > 0.0) kotlin.math.round(b.viewHeight / b.paperHeight).toInt() else null
            }
            val mixedScales = bandDens.distinct().size > 1
            if (mixedScales) {
                unitscale_ = scaleDen.toFloat()
                dxfEntity.setUnitScale(scaleDen.toFloat())
                activeLayer = "0"
                dxfEntity.setActiveLayer(activeLayer)
                drawScene(bandScaleLabels(sheet.bands))
            }

            // 外枠 + 上部タイトル + クレジット + 表題欄をモデル空間へ実寸×縮尺で配置
            val cmToModelMm = (10.0 * scaleDen).toFloat()
            unitscale_ = cmToModelMm
            dxfEntity.setUnitScale(cmToModelMm)
            activeLayer = "C-TTL-OUTR"
            dxfEntity.setActiveLayer(activeLayer)
            writeOuterFrame(1f)
            writeTopTitle(scale = 1f, textsize = textscale_)
            writeTextHV(
                zumeninfo.tCredit_,
                com.example.trilib.PointXY(outerMarginCm + 0.2f, outerMarginCm + 0.15f, 1f),
                WHITE,
                creditTextSize,
                0,
                1,
                0.0,
                1f,
            )
            activeLayer = "C-TTL-FRAM"
            dxfEntity.setActiveLayer(activeLayer)
            writeTitleBlockOnly(
                scale = 1f,
                includeCredit = false,
                scaleDen = if (sheetIndex == 0 && overview != null) overview.denominator else bandDens.distinct().singleOrNull(),
                scaleLabel = if (table.isNotEmpty()) NO_SCALE else if (mixedScales) "図示" else null,
            )
        }

        dxfEntity.setModelOffsetMm(0.0, 0.0)
        zumennum_ = savedZumennum
        printscale_ = (scaleDen / 100.0).toFloat()
        unitscale_ = 1000f
        dxfEntity.setUnitScale(1000f)
        activeLayer = "0"
        dxfEntity.setActiveLayer(activeLayer)

        printscale_ = savedPrintScale

        writer.append("0\nENDSEC\n")
        objectsBuilder.writeCompleteObjects(writer, paper, printScale, "32", useLegacyLayoutHandles = true)
        writer = mainWriter
        DxfHeader(handleGen).header(writer, paper, printScale)
        writer.append(bodyBuf)
        work.add(ExportWork.WRITE, written)
    }

    internal data class RouteRun(val geometry: List<DrawPrim>, val annotations: List<DrawPrim>, val paperSigns: List<DrawPrim>) {
        fun map(transform: (DrawPrim) -> DrawPrim) = copy(geometry = geometry.map(transform), annotations = annotations.map(transform))
    }

    internal data class Overview(val denominator: Int, val ink: List<DrawPrim>)

    internal data class RouteOutput(
        val plan: PaperLayoutPlanner.PaperLayoutPlan,
        val runs: List<RouteRun>,
        val clips: List<List<PointXY>>,
        val layerHandles: Map<String, String>,
        val frozenLayers: List<List<String>>,
        val overview: Overview?,
        /** 番号丸の数字 (並び順の三角形ごと) から割付図を描き直す。割付図が無ければ null。 */
        val overviewFor: ((List<Int>) -> Overview)? = null,
        val pageLocators: Map<Int, List<DrawPrim>> = emptyMap(),
        /** 割付図に渡す番号の並び (切る順の図形ごとの、並び順の番号)。 */
        val slots: List<Int>,
    ) {
        /** 番号丸の数字を [number] (並び順 → 書く数字) で振り直した書き出し内容。配置と割り付けはそのまま。 */
        fun renumbered(number: (Int) -> Int): RouteOutput {
            fun text(prim: DrawPrim) =
                if (prim is DrawPrim.Text && prim.triangle > 0) prim.copy(text = number(prim.triangle).toString()) else prim
            return copy(
                runs = runs.map { it.map(::text) },
                overview = overviewFor?.invoke(slots.map(number)) ?: overview,
            )
        }
    }

    private fun routeLayer(run: Int) = "C-ROUTE-ANNOT-${run + 1}"
    private fun routeGeometryLayer(run: Int) = "C-ROUTE-GEOM-${run + 1}"
    private fun routeHatchLayer(run: Int) = "C-ROUTE-HATCH-${run + 1}"
    private fun routeLayers(run: Int) = listOf(routeLayer(run), routeGeometryLayer(run), routeHatchLayer(run))

    private fun isRouteAnnotation(primitive: DrawPrim): Boolean =
        primitive is DrawPrim.Text || primitive is DrawPrim.Circle ||
            primitive is DrawPrim.Line && primitive.annotation

    private fun routeOutline(prim: DrawPrim): List<PointXY> = when (prim) {
        is DrawPrim.Line -> listOf(prim.p1, prim.p2)
        is DrawPrim.Hatch -> prim.points
        else -> labelOutlineMm(prim).orEmpty().map { it.scale(0.001) }
    }

    private fun planRoute(
        figures: RouteFigures,
        children: List<Triangle>,
        attached: List<Rectangle>,
        deductions: DeductionList,
        triangleShift: PointXY,
        upperTitleBottom: Double,
        requestedDen: Double?,
        /** 1 つで用紙を越える図形の帯だけ縮尺を下げる。false なら [DxfLayoutException] を投げる。 */
        shrinkLongFigures: Boolean,
        arrangeSeams: (Set<Int>, Map<Int, PointXY>, Map<Int, CollisionField>, Set<Int>?, Boolean) -> Unit,
    ): RouteOutput {
        val triangles = figures.shapes
        val positions = figures.positions
        fun center(shape: CycleShape): PointXY {
            val vertices = shape.vertices()
            return PointXY(vertices.map { it.x }.average(), vertices.map { it.y }.average())
        }
        val centers = triangles.map(::center)
        fun owner(point: PointXY): Int = triangles.indexOfFirst { it.containsPoint(point) }
            .takeIf { it >= 0 } ?: centers.indices.minBy { centers[it].lengthTo(point) }

        val rectangleOwners = attached.map { owner(center(it).plus(triangleShift)) }
        val childOwners = children.map { child ->
            val parent = attached.indexOfFirst { it === child.node.a }
            if (parent >= 0) rectangleOwners[parent] else owner(center(child).plus(triangleShift))
        }
        val deductionOwners = deductions.dedlist_.map { owner(it.point) }
        // 文字の向きはビューの右を基準に配置を作るときに決まる (ADR 0011)。区間は角度 angle だけ回して
        // 置くので、そのビューの右はモデルでは +x を -angle 回した向き。角度ごとに作り直して覚えておく。
        // 単独の三角形の向きも候補になるので、角度ごとに全路線を作るとメモリが二乗で増える。
        val rectanglesByOwner = rectangleOwners.indices.groupBy { rectangleOwners[it] }
        val childrenByOwner = childOwners.indices.groupBy { childOwners[it] }
        data class RouteShape(val body: List<DrawPrim>, val sideA: List<DrawPrim>)
        val shapeCache = LinkedHashMap<Pair<Double, Int>, RouteShape>()
        fun shapeAt(angle: Double, index: Int) = shapeCache.getOrPut(angle to index) {
            exportWork.shapeBuilds++
            val r = -angle * kotlin.math.PI / 180.0
            if (shapeCache.size >= 1024) shapeCache.remove(shapeCache.keys.first())
            val previous = viewRight
            viewRight = PointXY(kotlin.math.cos(r), kotlin.math.sin(r))
            try {
                val triangle = triangles[index]
                val body = buildList {
                    if (triangle is Rectangle) {
                        addAll(buildRectangleHatchPrims(triangle))
                        addAll(buildRectanglePrims(triangle, figures.slots[index]))
                    } else if (triangle is Triangle) {
                        addAll(buildTriangleHatchPrims(triangle))
                        addAll(buildTrianglePrims(triangle))
                    }
                    for (i in rectanglesByOwner[index].orEmpty()) {
                        val rectangle = attached[i]
                        val parts = buildRectangleHatchPrims(rectangle) +
                            buildRectanglePrims(rectangle, triangles.size + i + 1)
                        parts.mapTo(this) { it.place(0.0, triangleShift) }
                    }
                    for (i in childrenByOwner[index].orEmpty()) {
                        val child = children[i]
                        val parts = buildTriangleHatchPrims(child) + buildTrianglePrims(child)
                        parts.mapTo(this) { it.place(0.0, triangleShift) }
                    }
                }
                RouteShape(body, when {
                    triangle is Triangle -> buildSuppressedSideAPrims(triangle)
                    triangle is Rectangle && !triangle.showsWidthA ->
                        rectangleDimPrims(triangle, 0, rectangleDims[triangle]?.get(0) ?: RectangleDim.of(triangle, 0))
                    else -> emptyList()
                })
            } finally {
                viewRight = previous
            }
        }
        val parentIndex = figures.parents
        /** 図形の辺のうち親につながるもの。 */
        fun ownSide(shape: CycleShape) = if (shape is Rectangle) shape.ownSide else 0
        val vertices = triangles.map { it.vertices() }
        data class Seam(val child: Int, val parent: Int, val edge: Pair<PointXY, PointXY>)
        val incident = List(triangles.size) { mutableListOf<Seam>() }
        for ((child, parent) in parentIndex.withIndex()) {
            if (parent == null || child == parent) continue
            val edge = sharedEdge(vertices[child], vertices[parent]) ?: vertices[child].let { v ->
                val side = ownSide(triangles[child])
                v[side] to v[(side + 1) % v.size]
            }
            val seam = Seam(child, parent, edge)
            incident[child] += seam
            incident[parent] += seam
        }
        data class TerminalSign(val edges: List<Pair<PointXY, PointXY>>, val outward: PointXY, val text: String)
        fun terminalSign(index: Int, towardInterior: IntProgression, start: Boolean): TerminalSign {
            val triangle = vertices[index]
            val center = centers[index]
            val adjacent = towardInterior.firstOrNull { centers[it].lengthTo(center) >= 1e-9 }
            val outward = if (adjacent != null) center.minus(centers[adjacent]) else {
                val sideA = triangle[0].plus(triangle[1]).scale(0.5)
                sideA.minus(triangle[2]).scale(if (start) 1.0 else -1.0)
            }
            val connectedSides = towardInterior.mapNotNull { sharedEdge(triangle, vertices[it]) }
            val edges = routeTerminalEdges(triangle, outward, connectedSides)
            return TerminalSign(edges, outward, if (start) conventions.routeStartText else conventions.routeEndText)
        }
        val start = terminalSign(0, 1..vertices.lastIndex, start = true)
        val end = terminalSign(vertices.lastIndex, vertices.lastIndex - 1 downTo 0, start = false)
        val origin = PointXY(0.0, 0.0)
        val outerMarginMm = outerMarginCm * 10.0
        val usable = RouteLayoutPlanner.usableArea(paper, outerMarginMm, upperTitleBottom, conventions)
        lateinit var seamSigns: RouteSeamSigns
        var paperUnits = 1.0

        data class BandScene(val ink: List<DrawPrim>, val marks: List<DrawPrim>)
        fun buildBase(indices: IntRange, angle: Double): List<DrawPrim> =
            exportWork.time(ExportWork.SCENE) { buildList {
            routeSceneBuilds++
            exportWork.sceneBuilds++
            // 二重断面で同じ引出線の両側に寸法が載るとき、線は帯ごとに一度だけ出す。
            val leaders = mutableSetOf<List<Double>>()
            for (index in indices) {
                val shape = shapeAt(angle, index)
                for (prim in shape.body) {
                    if (prim is DrawPrim.Line && prim.annotation && prim.color == WHITE &&
                        !leaders.add(listOf(prim.p1.x, prim.p1.y, prim.p2.x, prim.p2.y))) continue
                    add(prim.place(angle, origin))
                }
                // The parent sits in another band: write the shared side here too.
                if (conventions.repeatSeamDimension && parentIndex[index]?.let { it !in indices } == true) {
                    shape.sideA.mapTo(this) { it.place(angle, origin) }
                }
            }
        } }
        fun deductionGeometry(indices: IntRange, angle: Double, flags: MutableList<Deduction>) = buildList {
            deductions.dedlist_.forEachIndexed { index, source ->
                if (deductionOwners[index] !in indices) return@forEachIndexed
                val deduction = source.clone()
                deduction.point = source.point.rotate(origin, angle)
                // The DXF box writer reverses the stored angle.
                deduction.shapeAngle = -(source.shapeAngle) + angle
                exportWork.flagPlacements++
                flags.add(deduction)
                when (deduction.type) {
                    "Circle" -> add(DrawPrim.Circle(deduction.point, deduction.lengthX / 2, RED))
                    "Box" -> {
                        deduction.setBox(1.0)
                        val corners = listOf(deduction.pLTop, deduction.pRTop, deduction.pRBtm, deduction.pLBtm)
                        corners.indices.forEach { add(DrawPrim.Line(corners[it], corners[(it + 1) % 4], RED)) }
                    }
                }
            }
        }
        fun crossedSeams(indices: IntRange) = indices.asSequence().flatMap { incident[it].asSequence() }
            .filter { (it.child in indices) != (it.parent in indices) }

        fun placeSigns(
            indices: IntRange,
            angle: Double,
            base: List<DrawPrim>,
            text: (Seam) -> String,
            planning: Boolean,
        ): List<DrawPrim> {
            val seams = crossedSeams(indices).toList()
            val hasStart = indices.first == 0
            val hasEnd = indices.last == vertices.lastIndex
            if (seams.isEmpty() && !hasStart && !hasEnd) return emptyList()
            val geometry = CollisionField()
            val labels = CollisionField()
            val points = base.flatMap(::routeOutline)
            val left = points.minOf { it.x }
            val right = points.maxOf { it.x }
            val bottom = points.minOf { it.y }
            val top = points.maxOf { it.y }
            fun overflow(box: LabelBox): Double {
                val x = box.center.x
                val y = box.center.y
                val halfWidth = box.widthMm / 2
                val halfHeight = box.heightMm / 2
                return (left - x + halfWidth).coerceAtLeast(0.0) + (x + halfWidth - right).coerceAtLeast(0.0) +
                    (bottom - y + halfHeight).coerceAtLeast(0.0) + (y + halfHeight - top).coerceAtLeast(0.0)
            }
            for (primitive in base) {
                when (primitive) {
                    is DrawPrim.Line -> (if (isRouteAnnotation(primitive)) labels else geometry)
                        .addEdge("line", primitive.p1, primitive.p2)
                    is DrawPrim.Text -> {
                        val corners = routeOutline(primitive)
                        val center = corners[0].plus(corners[2]).scale(0.5)
                        labels.addBox("text", LabelBox(center, corners[0].lengthTo(corners[1]),
                            corners[1].lengthTo(corners[2]), primitive.angle))
                    }
                    is DrawPrim.Circle -> labels.addCircle("circle", primitive.center, primitive.size.toDouble())
                    else -> Unit
                }
            }
            val first = centers[indices.first].rotate(origin, angle)
            val last = centers[indices.last].rotate(origin, angle)
            val center = first.plus(last).scale(0.5)
            fun placeSign(edge: Pair<PointXY, PointXY>, label: String, terminal: RouteSeamSigns.Terminal? = null): RouteSeamSigns.Placement {
                val aligned = edge.first.rotate(origin, angle) to edge.second.rotate(origin, angle)
                return seamSigns.place(aligned, label, center, geometry, labels, ::overflow, planning, terminal)
            }
            val endpoints = listOfNotNull(start.takeIf { hasStart }, end.takeIf { hasEnd })
            fun fitFrames(frames: List<PointXY>): Boolean {
                val width = maxOf(right, frames.maxOf { it.x }) - minOf(left, frames.minOf { it.x })
                val height = maxOf(top, frames.maxOf { it.y }) - minOf(bottom, frames.minOf { it.y })
                return width * paperUnits + RouteLayoutPlanner.bandPaddingMm <= usable.right - usable.left &&
                    height * paperUnits + RouteLayoutPlanner.bandPaddingMm <= usable.top - usable.bottom
            }
            fun placeEndpoint(
                endpoint: TerminalSign,
                edge: Pair<PointXY, PointXY>,
                earlier: List<RouteSeamSigns.Placement>,
            ): RouteSeamSigns.Placement {
                val boxes = earlier.mapNotNull { it.clearanceBox }
                val terminal = RouteSeamSigns.Terminal(endpoint.outward.rotate(origin, angle),
                    points + boxes.flatMap { it.corners() }, boxes)
                return placeSign(edge, endpoint.text, terminal)
            }
            fun fitEndpoints(index: Int, earlier: List<RouteSeamSigns.Placement>): List<RouteSeamSigns.Placement>? {
                if (index == endpoints.size) return earlier
                val endpoint = endpoints[index]
                for (edge in endpoint.edges) {
                    val place = placeEndpoint(endpoint, edge, earlier)
                    if (place.frame.isEmpty()) continue
                    val selected = earlier + place
                    if (fitFrames(selected.flatMap { it.frame })) fitEndpoints(index + 1, selected)?.let { return it }
                }
                return null
            }
            // Try the preferred side first, and keep alternate exposed sides available at tight scales.
            val terminalMarks = fitEndpoints(0, emptyList()) ?: buildList {
                for (endpoint in endpoints) endpoint.edges.firstOrNull()?.let { add(placeEndpoint(endpoint, it, this)) }
            }
            return buildList {
                fun addSign(mark: RouteSeamSigns.Placement) {
                    addAll(mark.primitives)
                    mark.clearanceBox?.let { labels.addBox("route-sign", it) }
                }
                terminalMarks.forEach(::addSign)
                for (seam in seams) addSign(placeSign(seam.edge, text(seam)))
            }
        }
        fun signs(
            indices: IntRange,
            angle: Double,
            base: List<DrawPrim>,
            text: (Seam) -> String,
            planning: Boolean = false,
        ): List<DrawPrim> = exportWork.time(ExportWork.SIGNS) {
            exportWork.signCalls++
            placeSigns(indices, angle, base, text, planning)
        }
        // 帯と縮尺が同じなら寸法や番号丸の再配置で旗を動かさない。
        val fixedInk = mutableMapOf<RouteSimpleLayout.Band, List<DrawPrim>>()
        fun deductionInk(indices: IntRange, angle: Double): List<DrawPrim> {
            val flags = mutableListOf<Deduction>()
            val geometry = deductionGeometry(indices, angle, flags)
            if (flags.isEmpty()) return emptyList()
            return geometry + exportWork.time(ExportWork.FLAGS) {
                fun aligned(p: PointXY) = p.rotate(origin, angle)
                val road = indices.flatMap { vertices[it] }.map(::aligned)
                val occupied = buildList {
                    geometry.mapTo(this, ::routeOutline)
                    for (index in indices) {
                        for (i in rectanglesByOwner[index].orEmpty()) add(attached[i].vertices().map { aligned(it.plus(triangleShift)) })
                        for (i in childrenByOwner[index].orEmpty()) add(children[i].vertices().map { aligned(it.plus(triangleShift)) })
                    }
                }
                val width = (usable.right - usable.left - RouteLayoutPlanner.bandPaddingMm) / paperUnits
                val seams = crossedSeams(indices).map { aligned(it.edge.first) to aligned(it.edge.second) }.toList()
                val exposed = buildList {
                    for (index in indices) {
                        val t = triangles[index]
                        val v = vertices[index]
                        val joined = if (t is Triangle) listOf(t.node.a, t.node.b, t.node.c).map { it != null } else v.indices.map { side ->
                            parentIndex[index] != null && ownSide(t) == side || parentIndex.withIndex().any { (child, parent) ->
                                parent == index && triangles[child].let { if (it is Rectangle) it.side else (it as Triangle).cParam_.side } == side
                            }
                        }
                        for ((side, isJoined) in joined.withIndex()) {
                            if (!isJoined) add(aligned(v[side]) to aligned(v[(side + 1) % v.size]))
                        }
                    }
                }
                val stationLabels = buildList {
                    for (index in indices) {
                        triangles[index].let { if (it is Rectangle) sokutenPrims(it) else sokutenPrims(it as Triangle, textscale_, BLUE, 1, 1) }
                            .mapTo(this) { routeOutline(it.place(angle, origin)) }
                        for (i in childrenByOwner[index].orEmpty()) {
                            sokutenPrims(children[i], textscale_, BLUE, 1, 1).mapTo(this) {
                                routeOutline(it.place(0.0, triangleShift).place(angle, origin))
                            }
                        }
                    }
                }
                RouteDeductionFlags.place(flags, road, occupied, width, textscale_, RED, seams,
                    labels = stationLabels, exposed = exposed)
            }
        }
        fun buildScene(indices: IntRange, angle: Double): BandScene {
            val fixed = fixedInk[RouteSimpleLayout.Band(indices, angle)] ?: deductionInk(indices, angle)
            val ink = buildBase(indices, angle) + fixed
            return BandScene(ink, signs(indices, angle, ink, { "" }, planning = true))
        }
        // 割り付けは同じ帯・同じ角度の scene を何度も求める。図形 (shapeCache) を作り直すときは一緒に捨てる
        val sceneCache = LinkedHashMap<Triple<Int, Int, Double>, BandScene>()
        fun scene(indices: IntRange, angle: Double): BandScene =
            sceneCache.getOrPut(Triple(indices.first, indices.last, angle)) {
                // The planner retains the measured bounds. Only nearby retries need the full drawing.
                if (sceneCache.size >= 16) sceneCache.remove(sceneCache.keys.first())
                buildScene(indices, angle)
            }
        routeSceneBuilds = 0
        routeTailMergeTrials = 0
        routeSingleSheetTrials = 0
        routeTwoBandTrials = 0
        routeResplits = 0
        lastRouteVertices = vertices
        lastRouteMeasures = emptyList()
        fun prepareScale(den: Double, modelTextSize: Float = dimensionTextModelSize(den)) {
            fixedInk.clear()
            textscale_ = modelTextSize
            triangles.forEach { it.applyDimTextSize(textscale_) }
            seamSigns = RouteSeamSigns(conventions, den, WHITE)
            paperUnits = 1000 / den
            shapeCache.clear()
            sceneCache.clear()
        }
        // 帯が決まったら、継ぎ目でもう一度書く A 辺と、各区間を置いた用紙の右で寸法を置き直す (ADR 0011, 0012)
        fun arrangeFor(bands: List<RouteSimpleLayout.Band>, trialBand: RouteSimpleLayout.Band? = null, extraClearance: Boolean = false) {
            val runOfIndex = IntArray(triangles.size)
            bands.forEachIndexed { run, band -> band.indices.forEach { runOfIndex[it] = run } }
            val seamNumbers = if (!conventions.repeatSeamDimension) emptySet() else parentIndex.withIndex()
                .filter { (child, parent) -> parent != null && runOfIndex[parent] != runOfIndex[child] }
                .map { positions[it.index] }.toSet()
            // 区間を置いた用紙の右 (モデルでの向き)。shapeAt と同じ式
            val rights = HashMap<Int, PointXY>()
            bands.forEach { band ->
                val r = -band.angle * kotlin.math.PI / 180.0
                band.indices.forEach { rights[positions[it]] = PointXY(kotlin.math.cos(r), kotlin.math.sin(r)) }
            }
            val fixed = mutableMapOf<Int, CollisionField>()
            for (band in trialBand?.let(::listOf) ?: bands) {
                val ink = fixedInk.getOrPut(band) { deductionInk(band.indices, band.angle) }
                if (ink.isEmpty()) continue
                val field = CollisionField()
                // 判定はモデル座標。別の用紙の旗は障害物に含めない。
                fun model(p: PointXY) = p.rotate(origin, -band.angle)
                for (mark in ink) when (mark) {
                    is DrawPrim.Line -> field.addEdge("flag", model(mark.p1), model(mark.p2))
                    is DrawPrim.Circle -> field.addCircle("deduction", model(mark.center), mark.size.toDouble())
                    is DrawPrim.Text -> {
                        val c = routeOutline(mark)
                        field.addBox("flag", LabelBox(model(c[0].calcMidPoint(c[2])),
                            c[0].lengthTo(c[1]), c[1].lengthTo(c[2]), mark.angle - band.angle))
                    }
                    else -> error("Unsupported deduction primitive: $mark")
                }
                for (index in band.indices) {
                    fixed[positions[index]] = field
                    for (i in childrenByOwner[index].orEmpty()) fixed[triangles.size + i + 1] = field
                }
            }
            val movable = trialBand?.let { band ->
                buildSet {
                    for (index in band.indices) {
                        add(positions[index])
                        for (child in childrenByOwner[index].orEmpty()) add(triangles.size + child + 1)
                    }
                }
            }
            arrangeSeams(seamNumbers, rights, fixed, movable, extraClearance)
            if (arrangeLabels) for (band in trialBand?.let(::listOf) ?: bands) {
                val shapes = band.indices.map { triangles[it] }
                val rectangles = shapes.filterIsInstance<Rectangle>()
                if (rectangles.isEmpty()) continue
                val seams = band.indices.filter { i -> parentIndex[i]?.let { it !in band.indices } == true }
                    .mapNotNull { triangles[it] as? Rectangle }.toSet()
                arrangeRectangleDims(shapes.filterIsInstance<Triangle>(), rectangles,
                    fixedInk[band].orEmpty().map { it.fromPaperAlignment(band.angle) }, band.angle, seams)
            }
            shapeCache.clear()
            sceneCache.clear()
        }
        fun packedRoute() = RouteLayoutPlanner.plan(
            vertices, triangles.indices.filter { triangles[it].name.isNotBlank() }.toSet(),
            paper, outerMarginMm, upperTitleBottom, requestedDen,
            conventions = conventions,
            prepare = { prepareScale(it) },
            cleanCut = { indices, angle ->
                if (routeLayoutMode == RouteLayoutMode.FILLET) true else {
                    val next = indices.last + 1
                    val base = scene(indices, angle)
                    val own = base.ink + base.marks
                    val other = scene(next..next, angle).ink.filter(::isRouteAnnotation)
                    fun outlines(items: List<DrawPrim>) = items.map(::routeOutline).filter { it.isNotEmpty() }
                        .map { points -> points.map { it.scale(paperUnits) } }
                    val intersections = RouteClipIntersections(routeClipPolygon(outlines(own)))
                    outlines(other).none(intersections::intersects)
                }
            },
            seamOutline = { indices, angle ->
                val base = scene(indices, angle)
                base.marks.flatMap(::routeOutline)
            },
            outline = { indices, angle -> scene(indices, angle).ink.flatMap(::routeOutline) },
        )
        // SIMPLEでは縮尺ごとに注記を配置し、採用した各帯の描画を出力でも使う。
        val prebuilt = HashMap<RouteSimpleLayout.Band, BandScene>()
        fun simpleRoute(): RouteLayoutPlanner.Result {
            val textMm = (dimensionTextPaperMm ?: conventions.dimensionTextMm)
                .coerceAtLeast(conventions.minimumDimensionTextMm).toDouble()
            val margin = conventions.routeInkMarginMm(textMm)
            val half = RouteLayoutPlanner.bandPaddingMm / 2
            val area = PaperLayoutPlanner.PaperRect(usable.left + half, usable.right - half,
                usable.bottom + half, usable.top - half)
            val limits = conventions.routeScaleLimits(vertices, textMm)
            val wholeLimit = limits.min()
            val den = RouteSimpleLayout.routeScale(vertices, area, conventions, margin, requestedDen, wholeLimit)
            fun box(points: List<PointXY>) = RouteSimpleLayout.PaperBox(
                points.minOf { it.x }, points.maxOf { it.x }, points.minOf { it.y }, points.maxOf { it.y })
            fun mm(b: RouteSimpleLayout.PaperBox) =
                RouteSimpleLayout.PaperBox(b.left * paperUnits, b.right * paperUnits, b.bottom * paperUnits, b.top * paperUnits)
            fun measure(band: RouteSimpleLayout.Band): RouteSimpleLayout.Measured {
                val base = buildScene(band.indices, band.angle)
                prebuilt[band] = base
                val core = box(base.ink.flatMap(::routeOutline))
                val signOutline = base.marks.flatMap(::routeOutline)
                val ink = if (signOutline.isEmpty()) core else RouteSimpleLayout.grow(core, box(signOutline))
                lastRouteMeasures = lastRouteMeasures + RouteBandMeasure(band.indices,
                    mm(RouteSimpleLayout.rotateBounds(band.indices.flatMap { vertices[it] }, band.angle)), mm(core))
                return RouteSimpleLayout.Measured(band, core, ink)
            }
            fun RouteSimpleLayout.Measured.fits() = RouteSimpleLayout.fits(mm(ink), area)
            // 再配置が必要な候補を調べる回数は、切り直しを除いて最大5回。
            fun canTryArrangements(count: Int = 1) =
                exportWork.labelArrangeRuns + count <= 5 + exportWork.resplitRounds
            fun interference(scene: BandScene): IntArray {
                val field = CollisionField()
                val labels = mutableMapOf<Int, Pair<DrawPrim.Text, LabelBox>>()
                val circles = mutableMapOf<Int, DrawPrim.Circle>()
                (scene.ink + scene.marks).forEachIndexed { index, item ->
                    when (item) {
                        is DrawPrim.Line -> field.addEdge(index.toString(), item.p1, item.p2)
                        is DrawPrim.Circle -> {
                            field.addCircle(index.toString(), item.center, item.size.toDouble())
                            circles[index] = item
                        }
                        is DrawPrim.Text -> {
                            val points = routeOutline(item)
                            if (points.size >= 4) {
                                val box = LabelBox(points[0].calcMidPoint(points[2]),
                                    points[0].lengthTo(points[1]), points[1].lengthTo(points[2]), item.angle)
                                field.addBox(index.toString(), box)
                                labels[index] = item to box
                            }
                        }
                        else -> Unit
                    }
                }
                val counts = IntArray(4)
                val minimumDepth = 0.05 / paperUnits
                for ((index, label) in labels) {
                    for (hit in field.query(label.second, index.toString())) {
                        val circle = circles[hit.id.toInt()]
                        if (label.first.triangle > 0 && circle?.triangle == label.first.triangle) continue
                        if (hit.depthMm > minimumDepth) counts[hit.kind.ordinal]++
                    }
                }
                for ((index, circle) in circles) {
                    counts[3] += field.queryCircle(circle.center, circle.size.toDouble(), index.toString()).count { hit ->
                        hit.depthMm > minimumDepth && labels[hit.id.toInt()]?.first
                            ?.let { it.triangle > 0 && it.triangle == circle.triangle } != true
                    }
                }
                return counts
            }
            fun planWithDetailText(baseDen: Double, original: List<RouteSimpleLayout.Measured>): RouteLayoutPlanner.Result {
                fun plan(items: List<RouteSimpleLayout.Measured>) =
                    RouteSimpleLayout.routePlan(baseDen, paper, usable, conventions, items)
                var baseline = plan(original)
                val bands = original.map { it.band }
                val accepted = original.toMutableList()
                if (requestedDen == null && !conventions.singleBandPerSheet &&
                    original.size == 3 && baseline.plan.sheets.size <= 2
                ) {
                    val scales = PaperLayoutPlanner.STANDARD_SCALES.filter {
                        it in maxOf(100.0, conventions.effectiveScaleMinDen())..minOf(150.0, conventions.denseRouteScaleLimit, conventions.effectiveScaleMaxDen())
                    }
                    val candidates = RouteSimpleLayout.twoBandCandidates(vertices, usable, conventions.bandGapMm, scales)
                    if (candidates.isNotEmpty()) {
                        val savedScenes = prebuilt.toMap()
                        val savedMeasures = lastRouteMeasures
                        val baselineHits = IntArray(4)
                        for (item in original) {
                            paperUnits = 1000.0 / (item.scaleDen ?: baseDen)
                            interference(savedScenes.getValue(item.band)).forEachIndexed { kind, count ->
                                baselineHits[kind] += count
                            }
                        }
                        for (candidate in candidates) {
                            if (!canTryArrangements(candidate.size)) break
                            val trialBands = candidate.map { it.first }
                            val measured = mutableListOf<RouteSimpleLayout.Measured>()
                            val trialHits = IntArray(baselineHits.size)
                            for ((band, scale) in candidate) {
                                routeTwoBandTrials++
                                prepareScale(scale)
                                arrangeFor(trialBands, band, extraClearance = true)
                                val item = measure(band).copy(scaleDen = scale)
                                if (!item.fits()) break
                                interference(prebuilt.getValue(band)).forEachIndexed { kind, count ->
                                    trialHits[kind] += count
                                }
                                measured += item
                            }
                            if (measured.size == 2 && trialHits.indices.all { trialHits[it] <= baselineHits[it] }) {
                                val chosenDen = candidate.minOf { it.second }
                                val result = RouteSimpleLayout.routePlan(chosenDen, paper, usable, conventions, measured)
                                if (result.plan.sheets.size == 1) {
                                    prepareScale(chosenDen)
                                    return result
                                }
                            }
                            prebuilt.clear()
                            prebuilt.putAll(savedScenes)
                            lastRouteMeasures = savedMeasures
                        }
                        prepareScale(baseDen)
                    }
                }
                if (requestedDen == null && !conventions.singleBandPerSheet &&
                    baseline.plan.sheets.size == 2 && original.size <= 3 &&
                    100.0 in conventions.effectiveScaleMinDen()..conventions.effectiveScaleMaxDen()
                ) {
                    // 1枚になる場合に限り、1/50などの詳細帯を1/100で置き直す。
                    val trials = original.indices.filter { index ->
                        val item = original[index]
                        // 短辺・高さは初期割付の目安。外へ配置した注記も含めた実測で判定する。
                        (item.scaleDen ?: baseDen) < 100.0
                    }
                    if (trials.isNotEmpty() && canTryArrangements(trials.size)) {
                        val scenes = trials.associateWith { prebuilt.getValue(original[it].band) }
                        val measurements = lastRouteMeasures
                        for (index in trials) {
                            routeSingleSheetTrials++
                            val item = original[index]
                            val previousMeasures = lastRouteMeasures
                            paperUnits = 1000.0 / (item.scaleDen ?: baseDen)
                            val before = interference(scenes.getValue(index))
                            prepareScale(100.0)
                            arrangeFor(bands, item.band)
                            val candidate = measure(item.band).copy(scaleDen = 100.0)
                            val after = interference(prebuilt.getValue(item.band))
                            val originalHeight = RouteSimpleLayout.bandPaperSize(item.ink, item.scaleDen ?: baseDen).second
                            val candidateHeight = RouteSimpleLayout.bandPaperSize(candidate.ink, 100.0).second
                            if (candidateHeight < originalHeight && candidate.fits() &&
                                after.indices.all { after[it] <= before[it] }
                            ) {
                                accepted[index] = candidate
                            } else {
                                prebuilt[item.band] = scenes.getValue(index)
                                lastRouteMeasures = previousMeasures
                            }
                        }
                        val candidate = plan(accepted)
                        if (candidate.plan.sheets.size == 1) {
                            baseline = candidate
                        } else {
                            for ((index, scene) in scenes) prebuilt[original[index].band] = scene
                            lastRouteMeasures = measurements
                            original.forEachIndexed { index, item -> accepted[index] = item }
                        }
                        prepareScale(baseDen)
                    }
                }
                if (requestedDen != null) return baseline
                val heights = conventions.detailBandTextSizesMm(textMm.toFloat()).ifEmpty { return baseline }
                val rows = baseline.plan.sheets.map { it.bands.size }
                var result = baseline
                var first = 0
                var tried = false
                for (rowCount in rows) {
                    val indices = first until first + rowCount
                    first += rowCount
                    if (rowCount < 2) continue
                    for (index in indices) {
                        val item = accepted[index]
                        val scale = item.scaleDen ?: baseDen
                        if (scale > 100.0) continue
                        val originalScene = prebuilt.getValue(item.band)
                        val measurements = lastRouteMeasures
                        tried = true
                        paperUnits = 1000.0 / scale
                        val before = interference(originalScene)
                        for (height in heights) {
                            if (!canTryArrangements()) break
                            prepareScale(scale, (height * scale / 1000.0).toFloat())
                            arrangeFor(bands, item.band)
                            val candidate = measure(item.band).copy(scaleDen = scale)
                            accepted[index] = candidate
                            val candidatePlan = if (candidate.fits()) plan(accepted) else null
                            val after = interference(prebuilt.getValue(item.band))
                            if (candidatePlan != null && candidatePlan.plan.sheets.map { it.bands.size } == rows &&
                                after.indices.all { after[it] <= before[it] }
                            ) {
                                result = candidatePlan
                                break
                            }
                            prebuilt[item.band] = originalScene
                            lastRouteMeasures = measurements
                            accepted[index] = item
                        }
                    }
                }
                if (tried) prepareScale(baseDen)
                return result
            }
            // 縮尺が混在しても、全帯の境界を使って継ぎ目の寸法を配置する。
            tailrec fun settle(
                groups: List<Pair<RouteSimpleLayout.Band, Double>>,
                done: Map<RouteSimpleLayout.Band, RouteSimpleLayout.Measured>,
            ): List<RouteSimpleLayout.Measured> {
                val bands = groups.map { it.first }
                val measured = done.toMutableMap()
                val over = mutableSetOf<RouteSimpleLayout.Band>()
                val coarser = mutableMapOf<RouteSimpleLayout.Band, Double>()
                for ((scale, subset) in groups.filter { it.first !in done }.groupBy { it.second }) {
                    prepareScale(scale)
                    arrangeFor(bands)
                    for ((band, _) in subset) {
                        val m = measure(band).copy(scaleDen = scale)
                        measured[band] = m
                        if (m.fits()) continue
                        if (band.indices.first == band.indices.last) {
                            // 読みやすさの上限で用紙を越える長い図形は、その帯だけ小さく描く。台形入りの図は呼び出し側が 1 枚に収める。
                            val outline = RouteSimpleLayout.rotateBounds(vertices[band.indices.first], band.angle)
                            val geometryDen = PaperLayoutPlanner.minimumDen(outline.width * 1000, outline.height * 1000,
                                area.right - area.left, area.top - area.bottom)
                            coarser[band] = PaperLayoutPlanner.coarserScales(scale, geometryDen).firstOrNull()?.takeIf { shrinkLongFigures }
                                ?: throw DxfLayoutException("Figure ${band.indices.first + 1} exceeds the sheet at 1/$scale")
                        } else over += band
                    }
                }
                if (over.isEmpty() && coarser.isEmpty()) return bands.map(measured::getValue)
                routeResplits += over.size
                exportWork.resplits += over.size
                exportWork.resplitRounds++
                return settle(groups.flatMap { pair ->
                    if (pair.first !in over) listOf(pair.first to (coarser[pair.first] ?: pair.second))
                    else RouteSimpleLayout.split(vertices, pair.first).map { it to pair.second }
                }, measured - over - coarser.keys)
            }
            val cuts = RouteSimpleLayout.routeCuts(vertices, den, area, margin)
            if (requestedDen == null) {
                val limit = minOf(den, wholeLimit)
                for ((candidate, band) in RouteSimpleLayout.singleBandCandidates(vertices, area, limit, conventions.effectiveScaleMinDen())) {
                    if (!canTryArrangements(2)) break
                    if (candidate == den && cuts.size == 1) break
                    val prevMeasures = lastRouteMeasures
                    prepareScale(candidate)
                    arrangeFor(listOf(band))
                    val measured = measure(band)
                    if (measured.fits()) {
                        return RouteSimpleLayout.routePlan(candidate, paper, usable, conventions, listOf(measured))
                    }
                    prebuilt.remove(band)
                    lastRouteMeasures = prevMeasures
                }
            }
            val mixed = requestedDen == null && (cuts.size > 1 || den > wholeLimit) && limits.any { it != wholeLimit }
            val groups = if (mixed) RouteSimpleLayout.groupedCuts(vertices, limits, area, margin, conventions)
                else cuts.map { it to den }
            val settled = settle(groups, emptyMap())
            // 帯ごとに縮尺を下げた時は、いちばん大きく描いた帯の縮尺を図面の縮尺にする。下げなければ groups の最小と同じ。
            val base = settled.minOf { it.scaleDen ?: den }
            val packingScales = RouteSimpleLayout.packingScales(wholeLimit, den, conventions)
            fun tryFitLastSpilledBand(items: List<RouteSimpleLayout.Measured>): List<RouteSimpleLayout.Measured>? {
                if (conventions.singleBandPerSheet || items.size < 2) return null
                val availW = usable.right - usable.left
                val availH = usable.top - usable.bottom
                val gap = conventions.bandGapMm
                fun height(item: RouteSimpleLayout.Measured) =
                    RouteSimpleLayout.bandPaperSize(item.ink, item.scaleDen ?: den).second
                val pages = RouteSimpleLayout.routeSheets(items, availH, gap, ::height)
                if (pages.size < 2 || pages.last().size != 1) return null
                val prevSheet = pages[pages.lastIndex - 1]
                val prev = prevSheet.last()
                val spill = pages.last().single()
                val range = prev.band.indices.first..spill.band.indices.last
                val prefix = items.dropLast(2)
                val others = prevSheet.dropLast(1)
                val availableHeight = availH - others.sumOf(::height) - gap * others.size
                val scales = if (mixed) listOf(prev.scaleDen ?: den) else packingScales
                scaleLoop@ for (candidateScale in scales) {
                    if (mixed && candidateScale > spill.band.indices.minOf { limits[it] }) continue
                    val candidates = when {
                        !mixed -> listOf(RouteSimpleLayout.Band(range, RouteSimpleLayout.bandAngle(vertices, range)))
                        candidateScale > range.minOf { limits[it] } -> emptyList()
                        else -> RouteSimpleLayout.tailMergeCandidates(
                            vertices, range, candidateScale, PaperLayoutPlanner.PaperRect(0.0, availW, 0.0, availableHeight),
                        ).toList()
                    }
                    val spillHeight = availableHeight - height(prev) - gap
                    val resizeSpill = mixed && candidateScale > (spill.scaleDen ?: den) && spillHeight > 0
                    if (candidates.isEmpty() && !resizeSpill) continue
                    val previousMeasures = lastRouteMeasures
                    prepareScale(candidateScale)
                    fun tryBand(
                        band: RouteSimpleLayout.Band,
                        unchanged: List<RouteSimpleLayout.Measured>,
                        roomHeight: Double,
                    ): List<RouteSimpleLayout.Measured>? {
                        val originalScene = prebuilt[band]
                        val trialShapes = if (mixed) band.indices.flatMap { index ->
                            listOf(triangles[index]) + childrenByOwner[index].orEmpty().map { children[it] }
                        } else emptyList()
                        val labelled = trialShapes.filterIsInstance<Triangle>()
                        val original = labelled.map(LabelPlacement::of)
                        val originalDims = rectangleDims
                        arrangeFor(unchanged.map { it.band } + band, band.takeIf { mixed })
                        if (mixed) routeTailMergeTrials++
                        val measured = measure(band).copy(scaleDen = candidateScale)
                        val (width, height) = RouteSimpleLayout.bandPaperSize(measured.ink, candidateScale)
                        if (width <= availW && height <= roomHeight) {
                            if (!mixed) prepareScale(den)
                            return unchanged + measured
                        }
                        if (mixed) {
                            labelled.zip(original).forEach { (shape, placement) -> placement.applyTo(shape) }
                            rectangleDims = originalDims
                            if (originalScene == null) prebuilt.remove(band) else prebuilt[band] = originalScene
                            lastRouteMeasures = previousMeasures
                        }
                        return null
                    }
                    for (band in candidates) {
                        if (!canTryArrangements(2)) break@scaleLoop
                        tryBand(band, prefix, availableHeight)?.let { return it }
                    }
                    if (resizeSpill && canTryArrangements(2)) {
                        tryBand(spill.band, items.dropLast(1), spillHeight)?.let { return it }
                    }
                }
                if (!mixed && scales.isNotEmpty()) prepareScale(den)
                return null
            }
            val merged = if (requestedDen == null) tryFitLastSpilledBand(settled) else null
            if (mixed) {
                prepareScale(base)
                return planWithDetailText(base, merged ?: settled)
            }
            val fitted = when {
                merged != null -> merged
                requestedDen == null -> RouteSimpleLayout.fitBandsToSheets(settled, den, usable, conventions, packingScales)
                else -> settled
            }
            // 縮尺が変わった帯だけ配置・サインをその帯の縮尺で作り直す (継ぎ目判定のため全帯を渡す)
            val allBands = fitted.map { it.band }
            val changedDens = if (merged != null) emptyList() else {
                fitted.indices.filter { fitted[it].scaleDen != settled[it].scaleDen }.mapNotNull { fitted[it].scaleDen }.distinct()
            }
            val remeasured = mutableMapOf<RouteSimpleLayout.Band, RouteSimpleLayout.Measured>()
            for (bandDen in changedDens) {
                prepareScale(bandDen)
                arrangeFor(allBands)
                for ((i, m) in fitted.withIndex()) {
                    if (m.scaleDen == bandDen && settled[i].scaleDen != bandDen) {
                        remeasured[m.band] = measure(m.band).copy(scaleDen = bandDen)
                    }
                }
            }
            if (changedDens.isNotEmpty() || settled.any { it.scaleDen != den }) prepareScale(base)
            val adjusted = fitted.map { remeasured[it.band] ?: it }
            return planWithDetailText(base, adjusted)
        }
        val route = if (conventions.routePacking == RoutePacking.PACKED) {
            packedRoute().also { result ->
                arrangeFor(result.placements.map { RouteSimpleLayout.Band(it.indices, it.angle) })
            }
        } else simpleRoute()
        lastRoutePlacements = route.placements.map { it.indices }
        lastRouteUsable = usable
        val clips = mutableListOf<List<PointXY>>()
        val runs = mutableListOf<RouteRun>()
        // 割付図は用紙空間だけで描き、詳細のビューポート番号と画層の対応を保つ。
        val overview = if (route.plan.sheets.size > 1) {
            routeOverview(vertices, figures.slots, route, usable)
        } else null
        val overviewFor = if (overview == null) null else { numbers: List<Int> -> routeOverview(vertices, numbers, route, usable) }
        val sheets = if (overview == null) route.plan.sheets else {
            val total = route.plan.sheets.size + 1
            listOf(PaperLayoutPlanner.SheetPlan("Layout1", 1, total, emptyList())) +
                route.plan.sheets.mapIndexed { i, page -> page.copy(layoutName = "Layout${i + 2}", sheetNumber = i + 2, totalSheets = total) }
        }
        val runSheets = sheets.flatMap { sheet -> sheet.bands.map { sheet.sheetNumber } }
        val locators = if (overview == null) emptyMap() else routePageLocators(vertices, route, runSheets, usable)
        val runOf = IntArray(triangles.size).also { owner ->
            route.placements.forEachIndexed { run, placement -> placement.indices.forEach { owner[it] = run } }
        }
        val editorInk = mutableListOf<DrawPrim>()
        var nextRun = 0
        var activeSignDen = route.plan.scaleDen
        seamSigns = RouteSeamSigns(conventions, activeSignDen, WHITE)
        paperUnits = 1000.0 / activeSignDen
        val plan = route.plan.copy(sheets = sheets.map { sheet ->
            sheet.copy(bands = sheet.bands.map { band ->
                val run = nextRun++
                val placement = route.placements[run]
                val drawing = prebuilt[RouteSimpleLayout.Band(placement.indices, placement.angle)]
                    ?: scene(placement.indices, placement.angle)
                drawing.ink.mapTo(editorInk) {
                    it.fromPaperAlignment(placement.angle).place(0.0, triangleShift.scale(-1.0))
                }
                val (annotations, geometry) = drawing.ink.partition(::isRouteAnnotation)
                val scale = if (band.viewHeight > 0.0) 1000.0 * band.paperHeight / band.viewHeight else 1000.0 / route.plan.scaleDen
                val bandDen = 1000.0 / scale
                if (kotlin.math.abs(bandDen - activeSignDen) > 1e-6) {
                    activeSignDen = bandDen
                    seamSigns = RouteSeamSigns(conventions, bandDen, WHITE)
                    paperUnits = scale
                }
                val seamPrimitives = signs(placement.indices, placement.angle, drawing.ink, { seam ->
                    val target = if (runOf[seam.child] == run) runOf[seam.parent] else runOf[seam.child]
                    seamSigns.text(target > run, sheet.sheetNumber, runSheets[target], runSheets.last() + areaTablePageCount)
                })
                // Signs are already aligned with the band, including for twisted viewports.
                val centered = PointXY(band.viewCenterX / 1000, band.viewCenterY / 1000)
                    .minus(placement.offset)
                fun toPaper(point: PointXY) = PointXY(
                    band.paperCenterX + (point.x - centered.x) * scale,
                    band.paperCenterY + (point.y - centered.y) * scale,
                )
                val paperSigns = seamPrimitives.map { mark ->
                    when (mark) {
                        is DrawPrim.Line -> mark.copy(p1 = toPaper(mark.p1), p2 = toPaper(mark.p2))
                        is DrawPrim.Text -> mark.copy(pos = toPaper(mark.pos), size = (mark.size * scale).toFloat())
                        else -> error("Unsupported route sign primitive: $mark")
                    }
                }
                val aligned = RouteRun(geometry, annotations, paperSigns)
                if (routeLayoutMode == RouteLayoutMode.FILLET) {
                    runs += aligned.map { it.place(0.0, placement.offset) }
                    band
                } else {
                    runs += aligned.map { it.fromPaperAlignment(placement.angle) }
                    val center = centered.rotate(origin, -placement.angle).scale(1000.0)
                    val outlines = (drawing.ink + seamPrimitives).map(::routeOutline).filter { it.isNotEmpty() }
                        .map { it.map(::toPaper) }
                    clips += routeClipPolygon(outlines)
                    band.copy(viewCenterX = center.x, viewCenterY = center.y, twistAngleDeg = placement.angle)
                }
            })
        })
        editorPaperPrimitives = editorInk
        if (clips.isEmpty()) return RouteOutput(plan, runs, clips, emptyMap(), emptyList(), overview, overviewFor, locators, figures.slots)
        val handles = runs.indices.flatMap(::routeLayers).associateWith { handleGen.new() }
        val frozenLayers = runs.indices.map { own ->
            val visible = routeLayers(own).toSet()
            handles.filterKeys { it !in visible }.values.toList()
        }
        return RouteOutput(plan, runs, clips, handles, frozenLayers, overview, overviewFor, locators, figures.slots)
    }

    private fun bandScaleLabels(bands: List<PaperLayoutPlanner.ViewportBand>): List<DrawPrim> =
        bands.mapNotNull { band ->
            if (band.paperHeight <= 0.0) return@mapNotNull null
            val bandDen = kotlin.math.round(band.viewHeight / band.paperHeight).toInt()
            val x = outerMarginCm * 10.0 + 3.0
            val y = band.paperCenterY + band.paperHeight / 2.0 - 2.0
            DrawPrim.Text("S=1:$bandDen", PointXY(x, y), WHITE, 3.5f, 0, 2)
        }

    /** 用紙の下部予約領域に、全体とこの詳細ページの区間を同じ向きで描く。 */
    private fun routePageLocators(
        vertices: List<List<PointXY>>,
        route: RouteLayoutPlanner.Result,
        runSheets: List<Int>,
        area: PaperLayoutPlanner.PaperRect,
    ): Map<Int, List<DrawPrim>> {
        val origin = PointXY(0.0, 0.0)
        val angle = RouteSimpleLayout.bandAngle(vertices, vertices.indices)
        val bounds = RouteSimpleLayout.rotateBounds(vertices.flatten(), angle)
        val left = area.left + 2.0
        val bottom = outerMarginCm * 10.0 + 9.0 // 用紙下端のクレジットより上
        val captionY = minOf(area.bottom - 5.0, bottom + 43.0)
        val mapHeight = captionY - bottom - 6.0
        val mapWidth = minOf(100.0, (area.right - area.left) * 0.4)
        val scale = 1.0 / maxOf(bounds.width / mapWidth, bounds.height / mapHeight)
        val outlines = vertices.map { corners -> corners.map { point ->
            val p = point.rotate(origin, angle)
            PointXY(left + (p.x - bounds.left) * scale,
                bottom + (mapHeight - bounds.height * scale) / 2 + (p.y - bounds.bottom) * scale)
        } }
        val pageByTriangle = IntArray(vertices.size)
        route.placements.forEachIndexed { index, placement ->
            placement.indices.forEach { pageByTriangle[it] = runSheets[index] }
        }
        fun edges(corners: List<PointXY>, color: Int) = corners.indices.map { i ->
            DrawPrim.Line(corners[i], corners[(i + 1) % corners.size], color)
        }

        return runSheets.distinct().associateWith { page ->
            buildList {
                add(DrawPrim.Text("位置図", PointXY(left, captionY), WHITE, 3f, 0, 0))
                outlines.forEachIndexed { i, corners ->
                    if (pageByTriangle[i] != page) addAll(edges(corners, DxfConstants.Colors.GRAY))
                }
                outlines.forEachIndexed { i, corners ->
                    if (pageByTriangle[i] == page) addAll(edges(corners, BLUE))
                }
            }
        }
    }

    /** 割付図に書く番号の範囲。続いていれば「1～12」、枝で飛んでいれば「1～8、15」。逆順の図は大きい方から書く。 */
    private fun numberRanges(numbers: List<Int>): String {
        val step = if (numbers.first() <= numbers.last()) 1 else -1
        val runs = mutableListOf<IntArray>()
        for (n in numbers.sortedBy { it * step }) {
            val run = runs.lastOrNull()
            if (run != null && run[1] + step == n) run[1] = n else runs += intArrayOf(n, n)
        }
        return runs.joinToString("、") { (a, b) -> if (a == b && runs.size > 1) "$a" else "$a～$b" }
    }

    private fun routeOverview(
        vertices: List<List<PointXY>>, numbers: List<Int>, route: RouteLayoutPlanner.Result,
        area: PaperLayoutPlanner.PaperRect,
    ): Overview {
        val pages = route.plan.sheets
        val angle = RouteSimpleLayout.bandAngle(vertices, vertices.indices)
        val bounds = RouteSimpleLayout.rotateBounds(vertices.flatten(), angle)
        val width = area.right - area.left - 8
        val compact = pages.size * 48 > width
        val columns = minOf(pages.size, (width / (if (compact) 36 else 48)).toInt().coerceAtLeast(1))
        val rows = (pages.size + columns - 1) / columns
        val top = area.top - 15
        val rowHeight = if (rows == 1) 13.0 else 9.0
        val base = area.bottom + rows * rowHeight + 5
        require(top > base) { "Route overview has no space for ${pages.size} pages" }
        val required = maxOf(bounds.width / width, bounds.height / (top - base)) * 1000
        val den = maxOf(1, kotlin.math.ceil(required / 10).toInt()) * 10
        val origin = PointXY(0.0, 0.0)
        fun paperPoint(point: PointXY): PointXY {
            val p = point.rotate(origin, angle)
            return PointXY((area.left + area.right) / 2 + (p.x - (bounds.left + bounds.right) / 2) * 1000 / den,
                (top + base) / 2 + (p.y - (bounds.top + bounds.bottom) / 2) * 1000 / den)
        }
        val ink = buildList {
            add(DrawPrim.Text("割付図", PointXY((area.left + area.right) / 2, area.top - 6), WHITE, 5f, 1, 2))
            var run = 0
            for ((page, sheet) in pages.withIndex()) {
                val first = route.placements[run].indices.first
                run += sheet.bands.size
                val last = route.placements[run - 1].indices.last
                val color = if (page % 2 == 0) BLUE else RED
                for (i in first..last) {
                    val corners = vertices[i].map(::paperPoint)
                    for (j in corners.indices) add(DrawPrim.Line(corners[j], corners[(j + 1) % corners.size], color))
                }
                val mid = vertices[(first + last) / 2].map(::paperPoint)
                val anchor = PointXY(mid.map { it.x }.average(), mid.map { it.y }.average())
                val x = area.left + 4 + width * ((page % columns) + 0.5) / columns
                val y = area.bottom + rowHeight * (rows - 1 - page / columns)
                if (rows > 1) {
                    add(DrawPrim.Text("Page ${page + 2}   ${numberRanges(numbers.subList(first, last + 1))}", PointXY(x, y + 4), color, 3f, 1, 2))
                    continue
                }
                add(DrawPrim.Line(anchor, PointXY(x, y + 13), color))
                add(DrawPrim.Text("Page ${page + 2}", PointXY(x, y + 9), color, 4f, 1, 2))
                val prefix = if (compact) "" else if (vertices.any { it.size > 3 }) "図形 " else "三角形 "
                add(DrawPrim.Text("$prefix${numberRanges(numbers.subList(first, last + 1))}", PointXY(x, y + 3), WHITE, 3f, 1, 2))
            }
        }
        return Overview(den, ink)
    }

    private fun DrawPrim.fromPaperAlignment(twist: Double): DrawPrim {
        val origin = PointXY(0.0, 0.0)
        if (this !is DrawPrim.Text) return place(-twist, origin)

        // Undo the view twist without applying the upright-text rule a second time.
        val anchor = if (alignV == 3 && angle < 0) pos.plus(-0.05, -0.05) else pos
        val modelAngle = ((angle - twist) % 360 + 360) % 360 // 通常の書き出しと同じ 0..360
        val modelAnchor = anchor.rotate(origin, -twist)
        val position = if (alignV == 3 && modelAngle < 0) modelAnchor.plus(0.05, 0.05) else modelAnchor
        return copy(pos = position, angle = modelAngle)
    }

    private fun DrawPrim.place(angle: Double, offset: PointXY): DrawPrim {
        fun place(point: PointXY) = point.rotate(PointXY(0.0, 0.0), angle).plus(offset)
        return when (this) {
            is DrawPrim.Line -> copy(p1 = place(p1), p2 = place(p2))
            is DrawPrim.Hatch -> copy(points = points.map(::place))
            is DrawPrim.Circle -> copy(center = place(center))
            is DrawPrim.Text -> {
                // 文字の向きは寸法の配置 (DimensionLayout.reversed、ADR 0011) で決まっている。
                // 区間は進む向きを左から右へ置くので、ここでは回すだけで向きを決め直さない。
                // 番号丸の番号だけは図形の向きによらず正立させる。
                if (color == BLUE && alignH == 1 && alignV == 2) copy(pos = place(pos), angle = 0.0)
                else copy(pos = place(pos), angle = ((this.angle + angle) % 360 + 360) % 360)
            }
            is DrawPrim.Rect -> error("Unexpected route rectangle primitive")
        }
    }

    private fun saveLegacyModelSpaceFrame() {
        val actualScale = printscale_ * 100f
        val printScale = customPrintScale ?: PrintScale(1f, actualScale)
        currentPrintScale = printScale
        if (dimensionTextPaperMm != null) {
            textscale_ = dimensionTextModelSize(printScale.paper.toDouble() / printScale.model)
        }

        println("=== DXF生成設定 ===")
        println("用紙: ${paper.name} (${paper.width}×${paper.height}mm)")
        println("縮尺: 1/${printScale.paper.toInt()} (model=${printScale.model}, paper=${printScale.paper})")
        println("printscale_: $printscale_")
        println("customPrintScale: $customPrintScale")
        println("unitscale_: $unitscale_")
        println("textscale_: $textscale_")
        println("sizeX_: $sizeX_")
        println("sizeY_: $sizeY_")

        DxfHeader(handleGen).header(writer, paper, printScale)
        tablesBuilder.writeMinimalTables(writer, listOf("0", "C-COL-COL1", "C-TTL-FRAM"))
        writeEntities()
        objectsBuilder.writeCompleteObjects(writer, paper, printScale, "32", useLegacyLayoutHandles = true)
    }

    /**
     * 上部タイトル (図面名称・路線名・面積) が用紙の上に取る範囲 (mm の点)。割り付けの空きはこの下から始まる。
     * 路線名は長いと縮めて収めるので行が上がるだけ。路線名が空の時と短い時の両方を合わせた範囲を取り、
     * 図面名を変えても割り付けが変わらないようにする (図面名だけの変更は書き出しのやり直しで済ませる、[rewrite])。
     */
    private fun reservedTopTitlePointsMm(): List<PointXY> {
        val actual = rosenname_
        try {
            return listOf("", "　").flatMap { name ->
                rosenname_ = name
                buildTopTitlePrims().flatMap { prim ->
                    when (prim) {
                        is DrawPrim.Text -> textOutlineMm(prim, 10.0)
                        is DrawPrim.Line -> listOf(prim.p1.scale(10.0), prim.p2.scale(10.0))
                        else -> emptyList()
                    }
                }
            }
        } finally {
            rosenname_ = actual
        }
    }

    /**
     * 配置の集計 (PlacementStatsRouteTest) 用: save() と同じ入力で、割り付け SIMPLE の縮尺 (RouteSimpleLayout.routeScale)
     * とその縮尺のモデルの寸法文字高だけを出す。書き出しも配置もしない。路線でなければ null。
     * 縮尺は外形の大きさだけで決まるので、save() の中心合わせ (平行移動) は省く。
     */
    internal fun simpleRouteScale(): Pair<Double, Float>? {
        val triangles = trilist_.clone().numbered(startTriNumber_).trilist
        val vertices = triangles.map { it.vertices() }
        if (!RouteLayoutPlanner.isRoute(vertices.flatten(), conventions)) return null
        val upperTitleBottom = reservedTopTitlePointsMm().minOf { it.y } - 2
        val textMm = (dimensionTextPaperMm ?: conventions.dimensionTextMm)
            .coerceAtLeast(conventions.minimumDimensionTextMm).toDouble()
        val usable = RouteLayoutPlanner.usableArea(paper, outerMarginCm * 10.0, upperTitleBottom, conventions)
        val half = RouteLayoutPlanner.bandPaddingMm / 2
        val area = PaperLayoutPlanner.PaperRect(usable.left + half, usable.right - half, usable.bottom + half, usable.top - half)
        val requestedDen = customPrintScale?.let { (it.paper / it.model).toDouble() }
        val den = RouteSimpleLayout.routeScale(vertices, area, conventions, conventions.routeInkMarginMm(textMm),
            requestedDen, conventions.routeScaleLimits(vertices, textMm).min())
        return den to dimensionTextModelSize(den)
    }

    private fun dimensionTextModelSize(denominator: Double): Float {
        val paperMm = dimensionTextPaperMm ?: conventions.dimensionTextMm
        require(paperMm.isFinite()) { "DXF dimension text height must be finite" }
        return (paperMm.coerceAtLeast(conventions.minimumDimensionTextMm) * denominator / 1000.0).toFloat()
    }

    private fun deductionOutlinesMm(deduction: Deduction): List<List<PointXY>> = buildList {
        val (start, end) = deductionLabelLine(deduction)
        add(listOf(deduction.point, deduction.pointFlag).map { it.scale(1000.0) })
        add(listOf(start.scale(1000.0), end.scale(1000.0)))
        val textAnchor = start.plus(textscale_.toDouble(), textscale_.toDouble() * 0.2)
        add(textOutlineMm(DrawPrim.Text(deduction.infoStr, textAnchor, RED, textscale_, 0, 1)))
        when (deduction.type) {
            "Circle" -> add(circleOutlineMm(deduction.point, deduction.lengthX / 2))
            "Box" -> {
                val box = deduction.clone()
                box.shapeAngle = -box.shapeAngle
                box.setBox(1.0)
                add(listOf(box.pLTop, box.pRTop, box.pRBtm, box.pLBtm).map { it.scale(1000.0) })
            }
        }
    }

    private fun circleOutlineMm(center: PointXY, size: Float): List<PointXY> {
        val r = size.toDouble()
        return listOf(PointXY(center.x - r, center.y - r), PointXY(center.x + r, center.y - r),
            PointXY(center.x + r, center.y + r), PointXY(center.x - r, center.y + r)).map { it.scale(1000.0) }
    }

    private fun labelOutlineMm(prim: DrawPrim): List<PointXY>? = when (prim) {
        is DrawPrim.Circle -> circleOutlineMm(prim.center, prim.size)
        is DrawPrim.Text -> textOutlineMm(prim)
        else -> null
    }

    private fun textOutlineMm(text: DrawPrim.Text, units: Double = 1000.0): List<PointXY> {
        val adjusted = if (text.alignV == 3 && text.angle < 0) {
            PointXY(text.pos.x - 50 / units, text.pos.y - 50 / units)
        } else text.pos
        // 外形は TextFootprint だけが決める (ADR 0012)
        return com.jpaver.trianglelist.label.TextFootprint
            .box(text.text, text.size.toDouble(), text.alignH, text.alignV, text.angle, adjusted)
            .corners().map { it.scale(units, units) }
    }

    fun verticalFromBaseline(vertical: Int, p1: com.example.trilib.PointXY, p2: com.example.trilib.PointXY): Int{
        // 垂直方向の文字位置合わせタイプ(省略可能、既定 = 0): 整数コード(ビットコードではありません):
        // 0 = 基準線、1 = 下、2 = 中央、3 = 上
        // ベクトルの方向でB,Cを表現するなら
        // x軸の方向で正負を表す。正の時は下1が内、負の時は上3が内。

        // 挟角の 外:3 内:1　in Triangle
        // 基準線の　下:3 上:1
        val LOWER = 3
        val UPPER = 1
        val OUTER = 1

        //基準線の方向が右向きか左向きかで上下を反転する

        // 外側
        if (vertical == OUTER) {
            // 基準線が右向き の場合
            return if ( p1.isVectorToRight(p2) ) UPPER else LOWER
        }

        // 内側
        return if ( p1.isVectorToRight(p2) ) LOWER else UPPER

    }

    override fun writeTextHV(
        text: String,
        point: com.example.trilib.PointXY,
        color: Int,
        textsize: Float,
        alignH: Int,
        alignV: Int,
        angle: Double,
        scale: Float
    ){
        recording?.let { it += DrawPrim.Text(text, point, color, textsize, alignH, alignV, angle); return }
        dxfEntity.writeTextHV(writer, text, point, color, textsize, alignH, alignV, angle)
    }

    override fun writeLine(p1: com.example.trilib.PointXY, p2: com.example.trilib.PointXY, color: Int, scale: Float ) {
        recording?.let { it += DrawPrim.Line(p1, p2, color); return }
        dxfEntity.writeLine(writer, p1, p2, color)
    }

    override fun writeCircle(point: com.example.trilib.PointXY, size: Float, color: Int, scale: Float){
        recording?.let { it += DrawPrim.Circle(point, size, color); return }
        dxfEntity.writeCircle(writer, point, size, color)
    }

    override fun writeTextAndLine(
        st: String,
        p1: com.example.trilib.PointXY,
        p2: com.example.trilib.PointXY,
        textsize: Float,
        scale: Float
    ){
        // DxfEntity.writeTextAndLine と同じ文字と線
        recording?.let {
            it += DrawPrim.Text(st, p1.plus(textsize.toDouble(), textsize.toDouble() * 0.2), 1, textsize, 0, 1)
            it += DrawPrim.Line(p1, p2, 1)
            return
        }
        dxfEntity.writeTextAndLine(writer, st, p1, p2, textsize)
    }

    // writeDeduction / writeDedRect は基底 DrawingFileWriter に集約 (段4、DXF を正として移動)。
    // DXF は基底版をそのまま継承 (出力不変)。

    override fun writeEntities(){

        // 最初に書く
        writer.append("""
            0
            SECTION
            2
            ENTITIES
        """.trimIndent())
        writer.append('\n')

        val myDXFTriList = trilist_.clone()
        val myDXFDedList = dedlist_.clone()

        // Ｙ軸方向反転、かつビュースケールで割り戻して大きさをtriListと揃える。
        myDXFDedList.scale(com.example.trilib.PointXY(0f, 0f),1/ viewscale_,-1/ viewscale_)

        val center = com.example.trilib.PointXY(
            paperWcm / 2f * printscale_,
            paperHcm / 2f * printscale_
        )
        val tricenter = myDXFTriList.center
        myDXFDedList.move(
            com.example.trilib.PointXY(
                center.x - tricenter.x,
                center.y - tricenter.y
            )
        )
        myDXFTriList.move(
            com.example.trilib.PointXY(
                center.x - tricenter.x,
                center.y - tricenter.y
            )
        )

        var trilistNumbered = myDXFTriList.numbered( startTriNumber_ )
        if(isReverse_) {
            trilistNumbered = trilistNumbered.resetNumReverse()
            myDXFDedList.reverse()
        }

        // 1. 各図形（三角形、台形、子三角形）の個別塗りつぶし（HATCH）を先行して描画する
        activeLayer = "C-COL-HATCH"
        dxfEntity.setActiveLayer(activeLayer)
        drawAllHatches(trilistNumbered, traps_, trapTris_)

        // 2. 本体の描画（線・テキスト等）。レイヤーを "0" に設定
        activeLayer = "0"
        dxfEntity.setActiveLayer(activeLayer)
        drawAllMainEntities(trilistNumbered, traps_, trapTris_, myDXFDedList)

        unitscale_ *= printscale_
        activeLayer = "C-TTL-FRAM"
        dxfEntity.setUnitScale(unitscale_)
        dxfEntity.setActiveLayer(activeLayer)

        val shapes = trilist_.trilist + traps_ + trapTris_
        calculateAndSetZumenAreaText(shapes, dedlist_, viewscale_)

        writeDrawingFrame(textsize = textscale_)
        writeTopTitle(textsize = textscale_)
        unitscale_ = 1000f
        dxfEntity.setUnitScale(unitscale_)

        if(isReverse_) {
            trilistNumbered = trilistNumbered.reverse()
        }
        // calcSheet
        writeCalcSheet(1f, textscale_, trilistNumbered, myDXFDedList )

        // ペーパー空間 VIEWPORT: レイアウト側で図面枠が縮尺どおり (例 1/50) に見えるようにする。
        // これが無いと PLOTSETTINGS の縮尺だけでは CAD はレイアウト表示倍率を決められない
        writePaperSpaceViewport()

        //一番最後に書く
        writer.append("""
            0
            ENDSEC
        """.trimIndent())
        writer.append('\n')

    }

    /**
     * Layout1 (ペーパー空間) に VIEWPORT を 2 枚書く。
     * AutoCAD R2000 (AC1015) のレイアウトは「メインビューポート (id=1, status=1)」が
     * 必須で、これが無いと CADWe'll 土木等は尺度付きビューポートシートを構築しない
     * (検証 2026-06-12: ezdxf 1.4.1 生成ファイルは id=1 と id=2 の 2 枚を持ち
     *  CADWe'll で "Layout1 1/50" シートが生成される。id=1 を欠いた当初版は
     *  「モデル/ベース」しか出ず尺度が伝わらなかった)。
     * 1 枚目: 紙面全体を映すメインビューポート (ezdxf の既定値に倣う)。
     * 2 枚目: 図面を縮尺どおり映す内容ビューポート。倍率は 41 (紙上の高さ mm)
     *  / 45 (モデル空間の表示高さ mm) = 1/分母 で表現される。モデル空間の図面枠は
     *  原点起点・紙寸×分母 (A3 1/50 なら 21000×14850mm) なので、ビュー中心は枠中央、
     *  表示高さは紙高×分母にする。
     */
    private fun writePaperSpaceViewport() {
        val den = currentPrintScale.paper / currentPrintScale.model

        // メインビューポート (id=1): 紙面全体。ezdxf の page_setup 既定 (中心=紙×25,
        // 大きさ=紙×55, status flags=557088) をそのまま借用する
        writeViewportEntity(
            centerX = paper.width * 25f, centerY = paper.height * 25f,
            paperW = paper.width * 55f, paperH = paper.height * 55f,
            viewCenterX = paper.width * 25f, viewCenterY = paper.height * 25f,
            viewHeight = paper.height * 55f,
            status = 1, id = 1, flags = 557088
        )

        // 内容ビューポート (id=2): 図面枠を縮尺どおり (1/den) に映す
        writeViewportEntity(
            centerX = paper.width / 2f, centerY = paper.height / 2f,
            paperW = paper.width, paperH = paper.height,
            viewCenterX = paper.width * den / 2f, viewCenterY = paper.height * den / 2f,
            viewHeight = paper.height * den,
            status = 2, id = 2, flags = 0
        )
    }

    /**
     * 帯のビューポート矩形が右下の表題欄にかかる時、表題欄の分を切り欠いた L 字の切り抜き (紙面 mm)。
     * かからなければ null (矩形のまま)。
     */
    internal fun titleNotchClip(band: PaperLayoutPlanner.ViewportBand, titleLeft: Double, titleTop: Double): List<PointXY>? {
        val left = band.paperCenterX - band.paperWidth / 2
        val right = band.paperCenterX + band.paperWidth / 2
        val bottom = band.paperCenterY - band.paperHeight / 2
        val top = band.paperCenterY + band.paperHeight / 2
        if (right <= titleLeft || bottom >= titleTop) return null
        if (left >= titleLeft || top <= titleTop) return null
        return listOf(
            PointXY(left, bottom), PointXY(titleLeft, bottom), PointXY(titleLeft, titleTop),
            PointXY(right, titleTop), PointXY(right, top), PointXY(left, top),
        )
    }

    private fun writeViewportClip(points: List<PointXY>, ownerHandle: String): String {
        val handle = handleGen.new()
        writer.append("0\nLWPOLYLINE\n5\n$handle\n330\n$ownerHandle\n100\nAcDbEntity\n67\n1\n8\nC-VPRT-CLIP\n")
        writer.append("100\nAcDbPolyline\n90\n${points.size}\n70\n1\n")
        points.forEach { writer.append("10\n${it.x}\n20\n${it.y}\n") }
        return handle
    }

    private fun writeViewportEntity(
        centerX: Float, centerY: Float,
        paperW: Float, paperH: Float,
        viewCenterX: Float, viewCenterY: Float,
        viewHeight: Float,
        status: Int, id: Int, flags: Int,
        ownerHandle: String = "32",
        twistAngleDeg: Double = 0.0,
        clipHandle: String? = null,
        frozenLayers: List<String> = emptyList(),
    ): String {
        fun p(gc: Int, v: Any) { writer.append("${gc.toString().padStart(3)}\n$v\n") }

        val handle = handleGen.new()
        p(0, "VIEWPORT"); p(5, handle)
        p(330, ownerHandle)          // owner: *Paper_Space / *Paper_Space0 BLOCK_RECORD
        p(100, "AcDbEntity")
        p(67, 1)                     // paper space entity
        p(8, "VIEWPORTS")
        p(100, "AcDbViewport")
        p(10, centerX); p(20, centerY); p(30, 0.0)   // 紙上の中心
        p(40, paperW); p(41, paperH)                 // 紙上の大きさ
        p(68, status); p(69, id)                     // status / viewport id
        // DXF VIEWPORT の 12/22 は DCS (twist 回転後の表示座標)。
        // viewTarget (17,27)=(0,0) 固定で、WCS のモデル中心を +twistAngleDeg 回転して 12/22 へ入れる。
        val twistRad = twistAngleDeg * kotlin.math.PI / 180.0
        val ct = kotlin.math.cos(twistRad)
        val st = kotlin.math.sin(twistRad)
        val dcsX = if (id == 1) viewCenterX.toDouble() else viewCenterX * ct - viewCenterY * st
        val dcsY = if (id == 1) viewCenterY.toDouble() else viewCenterX * st + viewCenterY * ct
        p(12, dcsX); p(22, dcsY)
        p(13, 0.0); p(23, 0.0)       // snap base
        p(14, 10.0); p(24, 10.0)     // snap spacing
        p(15, 10.0); p(25, 10.0)     // grid spacing
        p(16, 0.0); p(26, 0.0); p(36, 1.0)   // view direction
        p(17, 0.0); p(27, 0.0); p(37, 0.0)   // view target
        p(42, 50.0)                  // lens length
        p(43, 0.0); p(44, 0.0)       // clip planes
        p(45, viewHeight)            // モデル空間の表示高さ → 倍率 = 41/45
        p(50, 0.0); p(51, twistAngleDeg)       // snap angle / view twist
        p(72, 100)                   // circle zoom percent
        frozenLayers.forEach { p(331, it) }
        p(90, if (clipHandle == null) flags else flags or 0x10000)
        clipHandle?.let { p(340, it) }
        p(1, "")                     // plot style sheet
        p(281, 0); p(71, 0); p(74, 0)
        p(110, 0.0); p(120, 0.0); p(130, 0.0)   // UCS origin
        p(111, 1.0); p(121, 0.0); p(131, 0.0)   // UCS X axis
        p(112, 0.0); p(122, 1.0); p(132, 0.0)   // UCS Y axis
        p(79, 0); p(146, 0.0)
        return handle
    }

    override fun writeHatch(points: List<com.example.trilib.PointXY>, color: Int, colorIdx: Int, scale: Float) {
        recording?.let { it += DrawPrim.Hatch(points.toList(), color, colorIdx); return }
        val sixtytwo = arrayOf(254, 254, 51, 254, 254) // CADWe'll は 420 を無視し 62 で塗る: 7 だと黒になる
        val cIdx = colorIdx.coerceIn(0, 4)
        val pointsList = ArrayList(points)
        val layer = activeLayer.takeIf { it.startsWith("C-ROUTE-HATCH-") } ?: "C-COL-COL1"
        dxfEntity.writeDXFTriHatch(writer, pointsList, color, sixtytwo[cIdx], layer)
    }

    override fun getHatchColor(colorIdx: Int): Int {
        val RED = 16769517
        val ORANGE = 16770756
        val YELLOW = 16777180
        val GREEN = 14482130
        val BLUE = 14939391
        val color = arrayOf( RED, ORANGE, YELLOW, GREEN, BLUE )
        return color[colorIdx.coerceIn(0, 4)]
    }

    fun writeSpritTrilist(myDXFTriList: TriangleList, trilistNumbered: TriangleList, color: Array<Int>, sixtytwo:Array<Int> ){
        val spritByColors = myDXFTriList.spritByColors()
        for( index in 0 until spritByColors.size ){

            val outlineLists = spritByColors[index].outlineList_ //myDXFTriList.outlineList() //ArrayList<PointXY>()

            if (outlineLists != null) {
                for( index2 in 0 until outlineLists.size){

                    if( outlineLists[index2].size > 0 ){
                        dxfEntity.writeDXFTriHatch(writer, outlineLists[index2], color[index], sixtytwo[index] )
                        //writeDXFTriOutlines( writer, outlineLists[index2] )
                    }
                }
            }
        }

        for (index in 1 .. myDXFTriList.size()) {
            writeTriangle(trilistNumbered.get(index))
        }

        for( index in 0 until spritByColors.size ){

            val outlineLists = spritByColors[index].outlineList_ //myDXFTriList.outlineList() //ArrayList<PointXY>()

            if (outlineLists != null) {
                for( index2 in 0 until outlineLists.size){

                    if( outlineLists[index2].size > 0 ){
                        dxfEntity.writeDXFTriOutlines( writer, outlineLists[index2] )
                    }
                }
            }
        }
    }



    override fun writeHeader(){
        val printScale = customPrintScale ?: PrintScale(1f, printscale_)
        dxfheader.header(writer, paper, printScale)
    }

    override fun writeFooter(){
        // Always use the original DxfObject that works with CAD software
        DxfObject().dxfobject(writer)
    }

    override fun PolymorphFunctionB(): String {
        return "IAMOVERRIDED."
    }

    private companion object {
        /** 表題欄の高さと、その下端のクレジットの行 (紙面 mm)。 */
        const val TITLE_BLOCK_MM = 60.0
        const val CREDIT_LINE_MM = 9.0

        /** 縮尺の無いページ (面積計算表) の縮尺欄。 */
        const val NO_SCALE = "－"

        /** 台形まで入れた図の差し渡しが一覧の三角形のこの倍までなら、三角形の路線として帯に切る。 */
        const val MIXED_ROUTE_REACH = 1.25
    }
}
