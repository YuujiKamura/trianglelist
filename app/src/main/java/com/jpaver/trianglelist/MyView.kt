
package com.jpaver.trianglelist

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.util.Log
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.MotionEvent.ACTION_UP
import android.view.ScaleGestureDetector
import android.view.View
import com.example.trilib.PointXY
import com.jpaver.trianglelist.viewmodel.MyScaleGestureListener
import com.jpaver.trianglelist.viewmodel.RotateGestureDetector
import com.jpaver.trianglelist.viewmodel.ScaleGestureCallback
import com.jpaver.trianglelist.viewmodel.ViewTranslateManager
import com.jpaver.trianglelist.datamanager.PdfWriter
import com.jpaver.trianglelist.datamanager.DrawPrim
import com.jpaver.trianglelist.datamanager.MixedShapeInk
import com.jpaver.trianglelist.datamanager.MixedShapes
import com.jpaver.trianglelist.editmodel.Deduction
import com.jpaver.trianglelist.editmodel.DeductionList
import com.jpaver.trianglelist.editmodel.EditList
import com.jpaver.trianglelist.editmodel.Triangle
import com.jpaver.trianglelist.editmodel.TriangleList
import com.jpaver.trianglelist.editmodel.isCollide
import com.jpaver.trianglelist.label.DimensionPlacement
import com.jpaver.trianglelist.editmodel.print_trilist
import com.jpaver.trianglelist.editmodel.setScale
import com.jpaver.trianglelist.viewmodel.formattedString

import java.util.*
import kotlin.math.roundToInt


class MyView(context: Context, attrs: AttributeSet?) :
    View(context, attrs),
    GestureDetector.OnGestureListener,
    ScaleGestureCallback {

// region parameters

    lateinit var rotateGestureDetector: RotateGestureDetector
    lateinit var scaleGestureDetector: ScaleGestureDetector
    lateinit var mDetector: GestureDetector

    private var screen_width = 0
    private var screen_height = 0

    //画面の対角線の長さ
    private var screen_diagonal = 0

    var textSpacer_ = 5f

    var paintTri: Paint = Paint()
    var paintTexL: Paint = Paint()
    var paintTexM: Paint = Paint()
    var paintTexS: Paint = Paint()
    var paintTexDbg: Paint = Paint()

    var paintYellow: Paint = Paint()
    var paintRed: Paint = Paint()
    var paintBlue: Paint = Paint()
    var paintGray: Paint = Paint()

    // 初回アフォーダンス用パルス点滅
    private var pulseAnimator: ValueAnimator? = null
    var edgePulseAlpha: Float = 0f
        private set
    var isEdgePulseActive: Boolean = false
        private set
    val paintPulse: Paint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    fun startEdgePulse() {
        if (isEdgePulseActive) return
        isEdgePulseActive = true
        post {
            if (!isEdgePulseActive) return@post
            try {
                pulseAnimator?.cancel()
                val animator = ValueAnimator.ofFloat(0.25f, 1.0f).apply {
                    duration = 850L
                    repeatMode = ValueAnimator.REVERSE
                    repeatCount = ValueAnimator.INFINITE
                    addUpdateListener { va ->
                        edgePulseAlpha = va.animatedValue as? Float ?: 0.5f
                        invalidate()
                    }
                }
                pulseAnimator = animator
                animator.start()
            } catch (e: Exception) {
                edgePulseAlpha = 0.8f
                invalidate()
            }
        }
    }

    fun stopEdgePulse() {
        if (!isEdgePulseActive && pulseAnimator == null) return
        isEdgePulseActive = false
        try {
            pulseAnimator?.cancel()
        } catch (e: Exception) {
            // ignore
        }
        pulseAnimator = null
        edgePulseAlpha = 0f
        invalidate()
    }

    var paintFill: Paint = Paint()
    val DarkPink_ = Color.argb(255, 128, 40, 75)
    val DarkOrange_ = Color.argb(255, 128, 75, 40)
    val DarkYellow_ = Color.argb(255, 128, 128, 0)
    val DarkGreen_ = Color.argb(255, 75, 128, 40)
    val DarkBlue_ = Color.argb(255, 40, 75, 128)
    val LightPink_ = Color.argb(255, 255, 180, 200)
    val LightOrange_ = Color.argb(255, 255, 220, 170)
    val LightYellow_ = Color.argb(255, 255, 255, 100)
    val LightGreen_ = Color.argb(255, 225, 255, 155)
    val LightBlue_ = Color.argb(255, 220, 240, 255)
    val White_ = Color.argb(255, 255, 255, 255)
    val Gray_ = Color.argb(255, 50, 50, 50)

    val darkColors_ = arrayOf(DarkPink_, DarkOrange_, DarkYellow_, DarkGreen_, DarkBlue_)
    val lightColors_ = arrayOf(LightPink_, LightOrange_, LightYellow_, LightGreen_, LightBlue_)
    var colorindex_ = 4

    var myScale = 1f
    internal var previewActive = false
    internal var previewChanges = emptyMap<Int, Set<Int>>()
    private val previewGreen = Color.rgb(112, 245, 190)
    var trianglelist: TriangleList = TriangleList()

    /** 一覧に入らない図形 (台形と、その先の三角形) の出どころ。一覧を渡されるたびに聞き直す。 */
    internal var mixedSource: () -> MixedShapes = { MixedShapes.EMPTY }
    internal var mixedShapes: MixedShapes = MixedShapes.EMPTY
        private set
    /** 選んでいる図形の番号 (0 = なし)。縁を強調する。 */
    internal var mixedSelected = 0
        set(value) { field = value; invalidate() }
    private var mixedInk: List<DrawPrim> = emptyList()
    private var mixedInkTextSize = 0f

    private fun currentMixedInk(): List<DrawPrim> {
        val size = drawingTextScale()
        if (size != mixedInkTextSize) {
            mixedInkTextSize = size
            mixedInk = MixedShapeInk.of(mixedShapes, size)
        }
        return mixedInk
    }
    var myDeductionList: DeductionList = DeductionList()

    var deductionMode = false

    //var drawPoint: PointXY = PointXY(0f, 0f)
    var pressedInView = PointXY(0f, 0f)
    var lastCPoint = PointXY(0f, 0f)
    var moveVector = PointXY(0f, 0f)
    var translatePoint = PointXY(0f, 0f)
    var viewSize = PointXY(0f, 0f)
    var centerInView = PointXY(0f, 0f)
    var centerInModel = PointXY(0f, 0f)
    var baseInView = PointXY(0f, 0f)
    var transOnce: Boolean = true
    var pressedInModel = PointXY(0f, 0f)

    var zoomSize: Float = 1.0f
    var mFocusX = 0f
    var mFocusY = 0f
    var isViewScaling = false
    var isViewScrolling = false
    var touchCounter = 0

    var isDebug_ = false
    var isPrintPDF_ = false
    var isAreaOff_ = true

    var textSize = 30f

    var watchedA1_ = ""
    var watchedB1_ = ""
    var watchedC1_ = ""
    var watchedA2_ = ""
    var watchedB2_ = ""
    var watchedC2_ = ""

    fun setWatchedStrings(sa1:String,sb1:String,sc1:String,sa2:String,sb2:String,sc2:String ){
        watchedA1_ = sa1
        watchedB1_ = sb1
        watchedC1_ = sc1
        watchedA2_ = sa2
        watchedB2_ = sb2
        watchedC2_ = sc2
    }

    var shadowTri_ = Triangle( 0f, 0f, 0f )

    fun setFillColor(colorindex: Int, index: Int){
        trianglelist.get(index).mycolor = colorindex

        paintFill.color = darkColors_.get(colorindex)
        colorindex_ = colorindex
        invalidate()
    }

    private fun initParams(){
        Log.d("MyViewLifeCycle", "initParams")
        val niigogo = 255

        paintFill.strokeWidth = 0.1f
        paintFill.color = darkColors_.get(colorindex_)//Color.argb(255, 128, 50, 75)
//        paintFill.setARGB(255, 255, 200, 230)
        paintFill.style = Paint.Style.FILL

        paintGray.strokeWidth = 0.1f
        paintGray.color = Gray_
        paintGray.style = Paint.Style.FILL
        paintGray.textSize = textSize
        paintGray.textAlign = Paint.Align.CENTER

        paintTri.strokeWidth = 1f
        paintTri.color = Color.argb(255, 255, 255, 255)
        paintTri.style = Paint.Style.STROKE
        paintTri.isAntiAlias = true

        paintTexL.color = Color.argb(255, niigogo, niigogo, niigogo)
        //paintText1.textAlign = Paint.Align.CENTER
        paintTexL.textAlign = Paint.Align.CENTER
        paintTexL.style = Paint.Style.FILL_AND_STROKE
        //paintText1.letterSpacing = 0.2f
        paintTexL.textSize = textSize

        paintTexDbg.color = Color.argb(255, 100, 255, 100)
        paintTexDbg.textAlign = Paint.Align.LEFT
        paintTexDbg.style = Paint.Style.FILL_AND_STROKE
        paintTexDbg.letterSpacing = 0.1f
        paintTexDbg.textSize = textSize

        paintTexM.color = Color.argb(255, niigogo, niigogo, niigogo)
        paintTexM.textAlign = Paint.Align.CENTER
        paintTexM.style = Paint.Style.FILL_AND_STROKE
        //paintTexM.letterSpacing = 0.1f
        paintTexM.textSize = textSize + 1f

        paintTexS.color = Color.argb(255, niigogo, niigogo, niigogo)
        paintTexS.textAlign = Paint.Align.CENTER
        paintTexS.style = Paint.Style.FILL
        //paintText4.letterSpacing = 0.1f
        paintTexS.textSize = textSize
        //paintTexS.set

        paintYellow.strokeWidth = 7f
        paintYellow.color = Color.argb(150, 255, 255, 0)
        paintYellow.textAlign = Paint.Align.CENTER
        paintYellow.textSize = textSize*1.2f

        paintRed.strokeWidth = 2f
        paintRed.color = Color.argb(255, 255, 0, 0)
        paintRed.style = Paint.Style.FILL
        paintRed.textSize = textSize
        paintRed.letterSpacing = 0.1f

        paintBlue.strokeWidth = 2f
        paintBlue.color = Color.argb(255, 100, 150, 255)
        paintBlue.style = Paint.Style.STROKE
        paintBlue.letterSpacing = 0.1f
        paintBlue.textAlign = Paint.Align.CENTER
        paintBlue.textSize = textSize

    }

// endregion

// region lifecycle
    fun setupGestureDetector() {
        scaleGestureDetector = ScaleGestureDetector(context, MyScaleGestureListener(this))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()

        initParams()

        mDetector = GestureDetector(context, this)

        rotateGestureDetector = RotateGestureDetector(object : RotateGestureDetector.SimpleOnRotateGestureDetector() {
            override fun onRotate(degrees: Float, focusX: Float, focusY: Float): Boolean {
                (context as MainActivity).fabRotate(-degrees * 3, false, false, true)

                return true
            }
        })

        setScreenSize()

        setupGestureDetector()

        Log.d("MyViewLifeCycle", "OnAttachedToWindow Process Done.")

    } // end onAttachedToWindow

    override fun onDetachedFromWindow() {
        stopEdgePulse()
        super.onDetachedFromWindow()
    }

    fun setScreenSize() {
        screen_width = this.width
        screen_height = this.height
        //対角線の長さを求める
        screen_diagonal = Math.sqrt(
            (Math.pow(screen_width.toDouble(), 2.0).toInt() + Math.pow(
                screen_height.toDouble(),
                2.0
            ).toInt()).toDouble()
        ).toInt()
        Log.d("MyViewLifeCycle", "SetScreenSize.")
    }

// endregion

// region screen onTouchEvent

    fun adjustZoomSize(zoomStep: Float): Float {
        var newZoomSize = zoomSize + zoomStep
        newZoomSize = newZoomSize.coerceIn(0.1f, 5f) // 0.1f と 5f の間に制限する
        return newZoomSize
    }

    private var isScaleBegin = false

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {

        touchCounter = event.pointerCount
        when( touchCounter ){
            1 -> {
                if(!isViewScaling){
                    if (event.actionMasked == MotionEvent.ACTION_DOWN && BuildConfig.DEBUG) {
                        Log.d("DBG.DOWN",
                            "base=(${baseInView.x},${baseInView.y}) " +
                                    "centerM=(${centerInModel.x},${centerInModel.y})")
                    }
                    isViewScrolling = true
                    mDetector.onTouchEvent(event)
                    setPressEvent(event.x, event.y)
                    invalidate()
                }
            }
            2 -> {
                    this.scaleGestureDetector.onTouchEvent(event)
                    if (!previewActive) this.rotateGestureDetector.onTouchEvent(event)

                    if (!isScaleBegin) {
                        isViewScaling = true
                        isScaleBegin = true  // スケールが開始されたことを示す
                        setPressEvent(mFocusX, mFocusY)
                    }

                    invalidate()
            }

        }

        if( event.action == ACTION_UP ) {
            isScaleBegin = false
            isViewScaling = false
            isViewScrolling = false
            // 指を離した所で保存要求を出す。ピンチ回転/ズーム・タップ選択など
            // setCommonFabListener を通らない操作をここで拾う。実際に書くかは
            // 内容比較が決めるので、view 操作だけで何も変わっていなければ書かれない。
            if (!previewActive) (context as? MainActivity)?.requestAutosave()
        }

        return true

    }

    override fun onZoomChange(zoomStep: Float, focusX: Float, focusY: Float) {
        Log.d("ZoomDebug", "Zoom Step: $zoomStep")
        zoomSize = adjustZoomSize(zoomStep)  // zoomSize を更新

        if(!isScaleBegin){ //focus変更をスケール初回だけに限定する
            mFocusX = focusX
            mFocusY = focusY
        }

        pressedInViewToModel(
            PointXY(
                focusX,
                focusY
            )
        )

    }

    private fun pressedInViewToModel(pressedInView: PointXY){
        viewTranslateManager.setParameters( baseInView, zoomSize, centerInModel, pressedInModel )
        pressedInModel = viewTranslateManager.pressedInViewToModel(pressedInView)
    }

    private fun setPressEvent(x: Float, y: Float){
        pressedInView.set(x.toDouble(), y.toDouble())
        lastCPoint.set(x.toDouble(), y.toDouble())
        pressedInViewToModel(pressedInView)

    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onScroll(
        e1: MotionEvent?,               // ← 名前を分かりやすく変更
        e2: MotionEvent,
        distanceX: Float,
        distanceY: Float
    ): Boolean {

        if (isViewScaling) return false     // ピンチ中はスクロールしない

        /* ── 1. タッチ位置を更新 ───────────────────────── */
        pressedInView.set(e2.x.toDouble(), e2.y.toDouble())

        /* ── 2. 今回の移動量を求める（現在値 − 前回値） ── */
        moveVector = pressedInView.addminus(lastCPoint)

        /* ── 3. ビュー全体の平行移動量を累積 ─────────── */
        baseInView = translatePoint.add(moveVector)
        translatePoint.set(baseInView)      // ★累積値を保存
        lastCPoint.set(pressedInView)       // ★次回の差分計算用

        /* ── 4. モデル座標も最新に更新 ───────────────── */
        pressedInViewToModel(pressedInView) // ★ここを忘れると pIM が (0,0) のまま

        /* ── 5. 再描画 ───────────────────────────── */
        invalidate()
        return true
    }


    override fun onDown(event: MotionEvent): Boolean {

        setPressEvent(event.x, event.y)
        return true
    }

    override fun onSingleTapUp(e: MotionEvent): Boolean {
        if (!previewActive) (context as MainActivity).setTargetEditText(zoomSize*0.5f)
        return true

    }

    override fun onFling(
        p0: MotionEvent?,
        p1: MotionEvent,
        p2: Float,
        p3: Float
    ): Boolean {
        if( !previewActive && ( p3 * p3 ) > 10000000f && !(context as MainActivity).deductionMode ) (context as MainActivity).fabReplace()
        return true
    }

    override fun onShowPress(e: MotionEvent) {

    }

    override fun onLongPress(event: MotionEvent) {
        if ( event.downTime > 80000 && event.pointerCount < 2 ) {
            //setPressEvent( event ) { (context as MainActivity).fabFlag() }
            //setPressEvent( event ) { (context as MainActivity).setTargetEditText() }
        }

    }
// endregion screen onTouchEvent

// region logs
    fun logModelViewPoints(){
        Log.d("ModelView", "  touchCounter: $touchCounter" )
        Log.d("ModelView", "  isViewScroll: $isViewScrolling" )
        Log.d("ModelView", "   isViewScale: $isViewScaling" )
        Log.d("ModelView", "     movePoint:" + translatePoint.x + ", " + translatePoint.y )
        Log.d("ModelView", "    moveVector:" + moveVector.x + ", " + moveVector.y )
        Log.d("ModelView", "    baseInView:" + baseInView.x + ", " + baseInView.y )
        Log.d("ModelView", "  centerInView:" + centerInView.x + ", " + centerInView.y )
        Log.d("ModelView", " centerInModel:" + centerInModel.x + ", " + centerInModel.y )
        Log.d("ModelView", " pressedInView:" + pressedInView.x + ", " + pressedInView.y )
        Log.d("ModelView", "        mFocus:" + mFocusX + ", " + mFocusY  )
        Log.d("ModelView", "pressedInModel:" + pressedInModel.x + ", " + pressedInModel.y )
        Log.d("ModelView", "      zoomSize:" + zoomSize )
    }

//endregion logs

// region setter and getter

    fun getTriangleList() : TriangleList { return trianglelist }

    private var paperInk: List<DrawPrim> = emptyList()
    private var paperHatchPaths: List<Pair<Path, Int>> = emptyList()
    private var paperNumbers = emptyMap<Int, DrawPrim.Circle>()
    private var paperRotation = 0f
    internal val isPaperPlacementVisible get() = paperInk.isNotEmpty()
    internal var paperTextSizeMm: Float? = null
        private set
    private var paperInkTextMm: Float? = null
    private val paperTextRatio get() = paperTextSizeMm?.let { target ->
        paperInkTextMm?.takeIf { it > 0f }?.let { target / it }
    } ?: 1f
    private val paperPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var measurePaperDraw = false
    internal var paperDrawingRevision = 0
        private set

    internal fun showPaperPlacement(ink: List<DrawPrim>, textMm: Float? = null, preserveRotation: Boolean = false) {
        paperInk = ink
        paperInkTextMm = textMm
        paperTextSizeMm = textMm
        val scale = myScale
        paperHatchPaths = ink.filterIsInstance<DrawPrim.Hatch>().mapNotNull { primitive ->
            if (primitive.points.size < 3) return@mapNotNull null
            val path = Path().apply {
                moveTo((primitive.points[0].x * scale).toFloat(), (-primitive.points[0].y * scale).toFloat())
                for (i in 1 until primitive.points.size) {
                    lineTo((primitive.points[i].x * scale).toFloat(), (-primitive.points[i].y * scale).toFloat())
                }
                close()
            }
            path to primitive.colorIdx
        }
        paperNumbers = ink.filterIsInstance<DrawPrim.Circle>().filter { it.triangle > 0 }.associateBy { it.triangle }
        if (!preserveRotation) paperRotation = 0f
        measurePaperDraw = ink.isNotEmpty()
        invalidate()
    }

    internal fun previewPaperTextSize(fromMm: Float, toMm: Float) {
        if (paperInkTextMm == null) paperInkTextMm = fromMm
        paperTextSizeMm = toMm
        invalidate()
    }

    internal fun rotatePaperPlacement(degrees: Float) {
        paperDrawingRevision++
        paperRotation = (paperRotation + degrees) % 360f
    }

    private fun clearPaperPlacement() {
        paperDrawingRevision++
        paperInk = emptyList()
        paperHatchPaths = emptyList()
        paperInkTextMm = null
        paperTextSizeMm = null
        paperNumbers = emptyMap()
        paperRotation = 0f
        measurePaperDraw = false
    }

    private fun paperNumberCenter(circle: DrawPrim.Circle): PointXY =
        circle.center.rotate(PointXY(0.0, 0.0), paperRotation.toDouble()).scale(myScale.toDouble())

    internal fun paperNumberAt(point: PointXY): Int? {
        val tolerance = 10.0 * resources.displayMetrics.density / zoomSize
        return paperNumbers.values.mapNotNull { circle ->
            val distance = paperNumberCenter(circle).lengthTo(point)
            if (distance <= maxOf(circle.size * paperTextRatio * myScale.toDouble(), tolerance)) circle.triangle to distance else null
        }.minByOrNull { it.second }?.first
    }

    private fun drawPaperPlacement(canvas: Canvas) {
        val started = if (measurePaperDraw) System.nanoTime() else 0L
        canvas.save()
        canvas.rotate(-paperRotation)
        paperPaint.style = Paint.Style.FILL
        for ((path, colorIdx) in paperHatchPaths) {
            paperPaint.color = darkColors_[colorIdx.coerceIn(0, darkColors_.lastIndex)]
            canvas.drawPath(path, paperPaint)
        }
        drawPrims(canvas, paperInk.filter { it !is DrawPrim.Hatch }, paperTextRatio, paperRotation)
        canvas.restore()
        if (started != 0L) {
            measurePaperDraw = false
            Log.d("PaperEditor", "draw primitives=${paperInk.size} ms=${(System.nanoTime() - started) / 1e6}")
        }
    }

    /**
     * 実寸で組んだ図形要素を画面の倍率で描く。[rotation] は呼び出し側が掛けた回転 (番号だけ正立に戻す)。
     * [textGap] は寸法文字を線から離す幅。画面の三角形の寸法と同じだけ空ける。
     */
    private fun drawPrims(canvas: Canvas, prims: List<DrawPrim>, textRatio: Float, rotation: Float, textGap: Float = 0f) {
        val scale = myScale
        fun x(p: PointXY) = (p.x * scale).toFloat()
        fun y(p: PointXY) = (-p.y * scale).toFloat()
        val selectedNum = trianglelist.selectedNumber
        for (primitive in prims) {
            if (primitive is DrawPrim.Hatch) {
                if (primitive.points.size < 3) continue
                val path = Path()
                primitive.points.forEachIndexed { i, p -> if (i == 0) path.moveTo(x(p), y(p)) else path.lineTo(x(p), y(p)) }
                path.close()
                paperPaint.style = Paint.Style.FILL
                paperPaint.color = darkColors_[primitive.colorIdx.coerceIn(0, darkColors_.lastIndex)]
                canvas.drawPath(path, paperPaint)
                continue
            }
            val color = when (primitive) {
                is DrawPrim.Line -> primitive.color
                is DrawPrim.Circle -> primitive.color
                is DrawPrim.Rect -> primitive.color
                is DrawPrim.Text -> primitive.color
                is DrawPrim.Hatch -> 0
            }
            val isSelectedCircle = primitive is DrawPrim.Circle && primitive.triangle > 0 && primitive.triangle == selectedNum
            paperPaint.color = when {
                isSelectedCircle -> Color.YELLOW
                color == 1 -> Color.rgb(255, 85, 85)
                color == 5 -> Color.rgb(103, 158, 255)
                else -> Color.WHITE
            }
            paperPaint.style = Paint.Style.STROKE
            paperPaint.strokeWidth = if (isSelectedCircle) 3f else 1f
            when (primitive) {
                is DrawPrim.Line -> canvas.drawLine(x(primitive.p1), y(primitive.p1), x(primitive.p2), y(primitive.p2), paperPaint)
                is DrawPrim.Circle -> canvas.drawCircle(x(primitive.center), y(primitive.center),
                    primitive.size * scale * (if (primitive.triangle > 0) textRatio else 1f), paperPaint)
                is DrawPrim.Rect -> {
                    val hw = primitive.sizeX * scale / 2f
                    val hh = primitive.sizeY * scale / 2f
                    val cx = x(primitive.center)
                    val cy = y(primitive.center)
                    canvas.drawRect(cx - hw, cy - hh, cx + hw, cy + hh, paperPaint)
                }
                is DrawPrim.Text -> {
                    paperPaint.style = Paint.Style.FILL
                    paperPaint.textSize = drawingTextPaintSize(primitive.size * textRatio, scale)
                    paperPaint.textAlign = when (primitive.alignH) {
                        1, 4 -> Paint.Align.CENTER
                        2 -> Paint.Align.RIGHT
                        else -> Paint.Align.LEFT
                    }
                    val fm = paperPaint.fontMetrics
                    val dy = when (primitive.alignV) {
                        3 -> -fm.ascent + textGap
                        2 -> -(fm.ascent + fm.descent) / 2f
                        else -> -textGap
                    }
                    canvas.save()
                    canvas.translate(x(primitive.pos), y(primitive.pos))
                    val textAngle = if (primitive.triangle > 0) -rotation else primitive.angle.toFloat()
                    canvas.rotate(-textAngle)
                    canvas.drawText(primitive.text, 0f, dy, paperPaint)
                    canvas.restore()
                }
                is DrawPrim.Hatch -> Unit
            }
        }
    }

    fun setDeductionList(dedlist: DeductionList, scale: Float, preservePaperPlacement: Boolean = false) {
        if (!preservePaperPlacement) clearPaperPlacement()
        dedlist.lastTapIndex_ = myDeductionList.lastTapIndex_ //逆に状態をコピー?
        myDeductionList = dedlist.clone()
        myDeductionList.setScale( scale )
    }

    //ボタンが押された時の結果としt呼ばれるほかに、回転操作(fabRotate)でも毎秒以下の間隔で呼ばれる
    private val MAX_LIVE_LAYOUT_TRIANGLES = 25

    /** 前回配置したときの三角形の形 (番号順)。変わった三角形だけ置き直すのに使う。 */
    private var arrangedShapes: List<String> = emptyList()
    private var arrangedKey = ""

    private fun shapeSignatures(list: TriangleList): List<String> = buildList {
        list.forEachItemIndexed { _, s ->
            add(s.vertices().joinToString(";") { "%.4f,%.4f".format(it.x, it.y) })
        }
    }

    fun setTriangleList(
        editlist: EditList<*>, setscale: Float, moveCenter: Boolean = true, isArrange: Boolean = true,
        restoreLabels: Boolean = false, preservePaperPlacement: Boolean = false,
    ) {
        //if( myTriangleList.size() > 0 ) trilistStored_ = myTriangleList.clone()
        (editlist as TriangleList)
        myScale = setscale    // 描画倍率は外から指定する
        updateDrawingTextPaints(updateDimensionPaths = false)
        // 形が変わった三角形の周りだけ置き直す (遠くは今の配置のまま)。復元時は保存した配置を使う。
        // 一度に大きく変わった (先頭の辺長の変更で全体が動いた等) 大きな図面は非同期プレビューに任せる。
        val shapes = shapeSignatures(editlist)
        if (!preservePaperPlacement && (shapes != arrangedShapes || !restoreLabels)) clearPaperPlacement()
        // 自動配置の ON/OFF や文字の大きさが変わったら、形は同じでも全部置き直す
        val key = "${com.jpaver.trianglelist.label.LabelArrangePolicy.enabled}/${drawingTextScale()}"
        if (isArrange && !restoreLabels) {
            val changed = if (key != arrangedKey) shapes.indices.map { it + 1 }.toSet()
                else shapes.indices.filter { shapes[it] != arrangedShapes.getOrNull(it) }.map { it + 1 }.toSet()
            if (changed.size == shapes.size && shapes.size <= MAX_LIVE_LAYOUT_TRIANGLES) {
                editlist.arrangeLabelsForDrawing(drawingTextScale())
            } else if (changed.isNotEmpty() && changed.size <= MAX_LIVE_LAYOUT_TRIANGLES) {
                if (com.jpaver.trianglelist.label.LabelArrangePolicy.enabled) {
                    editlist.arrangeLabelsAround(drawingTextScale(), changed)
                } else {
                    editlist.arrangeLabelsForDrawing(drawingTextScale())
                }
            }
        }
        if (isArrange || restoreLabels) { arrangedShapes = shapes; arrangedKey = key }
        trianglelist = editlist.clone()
        mixedShapes = mixedSource()
        mixedInkTextSize = 0f
        mixedShapes.keepParentLengthsInside(trianglelist)
        trianglelist.attachToTheView(
            PointXY(
                0f,
                0f
            ), setscale, paintTexS.textSize, isArrangeDims = true, isArrangePointNumbers = isArrange )

        if( moveCenter ) setCenterInModelToLastTappedTriNumber() //画面を動かしてしまうので注意
        transOnce = true
        print_trilist(trianglelist, "myview.setTriangleList")

        watchedB1_ = ""
        watchedC1_ = ""
     }

    /**
     * `printScale` の値に基づいて適切なテキストスペーサーの値を調整します。
     *
     * - `printScale` が 5.0 を超える場合、テキスト間のスペースは最小限になります (0.2f)。
     * - `printScale` が 3.0 を超えて 5.0 以下の場合、中間のスペースを使用します (0.5f)。
     * - それ以外の場合 (3.0 以下)、最大のスペースを使用します (2f)。
     *
     * @param printScale プリントスケールの現在値。
     * @return 調整されたテキストスペーサーの値。
     */
    fun adjustTextSpacer(printScale: Float): Float = when {
        printScale > 5.0 -> 0.2f  // スケールが大きい場合はスペーサーを小さくする
        printScale > 3.0 -> 0.5f  // 中間のスケールには中間のスペーサーを使用
        else -> 2f  // 小さいスケールには大きなスペーサーを使用
    }
// endregion setter and getter

// region resetview
    fun setCenterInModelToLastTappedTriNumber() {
        // 中心に据える三角形が無ければ現在の中心を保つ
        centerInModel = trianglelist.lastTriangleOrNull()?.pointcenter ?: lastMixedCenter() ?: return
    }

    fun resetView( pt: PointXY){
        centerInModel = pt.clone()
        //drawPoint = pt.clone()
        resetPointToZero()
        viewResetToCenter()
        invalidate()
    }

    fun resetViewToLastTapTriangle(){
        resetView( toLastTapTriangle() )
    }

    val INDEXCENTER = 3
    fun resetViewToMixed(number: Int) {
        mixedShapes.numbered(number)?.let { resetView(it.centroid().scale(PointXY(0f, 0f), myScale.toDouble(), myScale.toDouble())) }
    }

    private fun lastMixedCenter(): PointXY? =
        (mixedShapes.numbered(mixedSelected) ?: mixedShapes.all.maxByOrNull { it.mynumber })?.centroid()?.scale(PointXY(0f, 0f), myScale.toDouble(), myScale.toDouble())

    fun toLastTapTriangle(sideIndex: Int=INDEXCENTER): PointXY {
        // 図形がまだ無い / 番号が陳腐化している間は原点を中心にする (正常系)
        if (mixedShapes.numbered(mixedSelected) != null) lastMixedCenter()?.let { return it } // 選んでいる台形
        val triangle = trianglelist.lastTriangleOrNull() ?: return lastMixedCenter() ?: PointXY(0f, 0f)

        when(sideIndex){
            0 -> return triangle.dimpoint.a
            1 -> return triangle.dimpoint.b
            2 -> return triangle.dimpoint.c
            3 -> return triangle.pointcenter
        }

       return triangle.pointcenter
    }

    fun resetViewToCurrentDeduction(){
        resetView( myDeductionList.get(myDeductionList.current).point.scale(
            PointXY(
                1f,
                -1f
            )
        ) )
    }


    fun resetPointToZero(){
        translatePoint.set(0.0, 0.0)
        moveVector.set(0.0, 0.0)
        pressedInView.set(0.0, 0.0)
        lastCPoint.set(0.0, 0.0)
        pressedInModel = PointXY(0f, 0f) // 控除が同じ点を受け取っていることがあるので、中身を書き換えない
    }

    fun viewResetToCenter() {
        viewSize.set(width.toDouble(), height.toDouble())
        centerInView.set(viewSize.x * 0.5f, viewSize.y * 0.25f)

        baseInView.set(centerInView)        // ★平行移動量を初期化
        translatePoint.set(baseInView)      // ★これを忘れていた
    }

    fun onceTransViewToLastTapTriangle(){
        if(transOnce == true) {
            //setCenterInModelToLastTappedTriNumber() // 同じこと2回やってる
            resetViewToLastTapTriangle()
            transOnce = false
        }
    }

// endregion resetview

// region onDraw
    val viewTranslateManager = ViewTranslateManager()
    val zero = 0
    override fun onDraw(canvas: Canvas) {
        onceTransViewToLastTapTriangle()
        viewTranslateManager.setParameters(baseInView,zoomSize,centerInModel,pressedInModel)
        viewTranslateManager.screenTranslate(canvas)

        // 背景の塗りつぶし
        canvas.drawColor(Color.argb(255, zero, zero, zero))

        if (paperInk.isEmpty()) {
            // 塗りは全部先に。台形の寸法は隣の三角形の中に入ることがある
            drawTriangleFills(canvas, darkColors_, trianglelist)
            drawPrims(canvas, currentMixedInk(), 1f, 0f, textSpacer_)
            drawEntities(canvas, paintTri, paintTexS, paintRed, darkColors_, trianglelist, myDeductionList)
        } else {
            drawPaperPlacement(canvas)
            drawInitialAffordancePulse(canvas, trianglelist)
        }
        drawCrossLines(canvas, pressedInModel, paintRed )
    }
// endregion onDraw

// region drawEntities
    private fun drawTriangleFills(canvas: Canvas, colors: Array<Int>, list: TriangleList) {
        for (i in 1..list.size()) {
            paintFill.color = colors[list.get(i).mycolor]
            canvas.drawPath(makeTriangleFillPath(list.get(i)), paintFill)
        }
    }

    fun drawEntities(canvas: Canvas, paintTri: Paint, paintTex: Paint, paintRed: Paint, colors: Array<Int>, myTriangleList: TriangleList, myDeductionList: DeductionList) {

        // draw the Shadow...
        drawShadowTriangle( canvas, myTriangleList )

        // 三角形の線、寸法、番号の描画
        for( i in 0 until myTriangleList.size() )  {
            val paintLine = paintTri
            //if( i + 1 == myTriangleList.lastTapNumber_ ) paintLine = paintYellow
            drawTriangle(
                canvas,
                myTriangleList.get(i + 1),
                paintLine,
                paintTex,
                paintTex,
                paintBlue,
                myTriangleList
            )
        }

        for( i in 0 until myDeductionList.size() ) drawDeduction(
                canvas,
                myDeductionList.get(i + 1),
                paintRed
        )

        //選択三角形の辺と番号サークルの強調表示
        val mixed = mixedShapes.numbered(mixedSelected)
        if (mixed == null) drawBlinkLine( canvas, myTriangleList ) else if (!isPrintPDF_) {
            val v = mixed.vertices().map { it.scale(PointXY(0f, 0f), myScale.toDouble(), myScale.toDouble()) }
            for (i in v.indices) drawLine(v[i], v[(i + 1) % v.size], paintYellow, canvas)
        }

        // 初回アフォーダンス: B/C辺のパルス点滅
        drawInitialAffordancePulse( canvas, myTriangleList )
    }

    fun drawTriangle(
        canvas: Canvas,
        tri: Triangle,
        paintLine: Paint,
        paintDim: Paint,
        paintSok: Paint,
        paintB: Paint,
        myTriangleList: TriangleList
    ){

        // arrange
        tri.pointCA
        tri.pointAB
        tri.pointBC
        // ADR 0003 Phase 2c: 寸法座標の出所を Triangle のキャッシュ (dimOnPath/pathS) から
        // common の式 DimensionLayout に切替 (gapPaperMm=0 でキャッシュ同値、DimensionLayoutParityTest +
        // MyViewDimensionWiringTest で固定)。isPrintPDF_ 分岐により画面と PDF 印刷の両方をこれで賄う。
        val (placeA, placeB, placeC) = MyViewDimensionSource.triple(tri)
        val placeS = MyViewDimensionSource.sokuten(tri)

        var la = tri.strLengthA //String type
        var lb = tri.strLengthB
        var lc = tri.strLengthC

        val margin = paintDim.textSize*0.52f
        val savedDimColor = paintDim.color

        if( isPrintPDF_ == false ) {
            if (isDebug_ == true) {
                logModelViewPoints()
                //val name = tri.myName_ + " :" + sokt.pointA_.x + " :" + sokt.pointA_.y + " :" + sokt.pointB_.x + " :" + sokt.pointB_.y

                // ADR 0003 Phase 2c: placement に旧 DimOnPath.vertical (init で変異) の同等値が無いため
                // debug 表示は dim.vertical 直読みに切替 (debug 文字列のみ、golden/テスト非対象)
                la += "A${tri.dim.vertical.a}"
                lb += "B${tri.dim.vertical.b}"
                lc += "C${tri.dim.vertical.c}"
            }
            else if( tri.mynumber == myTriangleList.lastTapNumber ){
                la += " A"
                lb += " B"
                lc += " C"
                paintDim.color = LightYellow_
            }
            else if( tri.mynumber < myTriangleList.size() ) paintDim.color = White_
        }

        // 線 (旗揚げ線: 旗揚げ系 horizontal>2 のときのみ。DxfFileWriter.writeDimFlagsFromLayout と同型)
        drawTriLines( canvas, tri, paintLine )
        if(tri.dim.horizontal.a > 2) canvas.drawPath(makePath(placeA), paintLine)
        if(tri.dim.horizontal.b > 2) canvas.drawPath(makePath(placeB), paintLine)
        if(tri.dim.horizontal.c > 2) canvas.drawPath(makePath(placeC), paintLine)

        // 番号
        val changed = if (isPrintPDF_) null else previewChanges[tri.mynumber]
        val normal = paintDim.color
        val numberColor = paintB.color
        if (changed?.contains(-1) == true) {
            paintDim.color = previewGreen
            paintB.color = previewGreen
        }
        drawTriangleNumber(canvas, tri, paintDim, paintB)
        paintB.color = numberColor
        paintDim.color = if (changed?.contains(0) == true) previewGreen else normal

        // 寸法
        if(tri.showsSideA)
            drawDigits( canvas, la, makePath(placeA), placeA.offsetH, placeA.offsetV, paintDim, margin )
        paintDim.color = if (changed?.contains(1) == true) previewGreen else normal
        drawDigits( canvas, lb, makePath(placeB), placeB.offsetH, placeB.offsetV, paintDim, margin )
        paintDim.color = if (changed?.contains(2) == true) previewGreen else normal
        drawDigits( canvas, lc, makePath(placeC), placeC.offsetH, placeC.offsetV, paintDim, margin )
        paintDim.color = savedDimColor

        // 測点
        if(tri.myName_() != ""){
            canvas.drawTextOnPath(tri.myName_(), makePath(placeS), 0f, -5f, paintSok)
            canvas.drawPath(makePath(placeS), paintLine)
        }
        //Log.d( "myView", "drawTriangle: " + tri.myNumber )

    }

    fun drawShadowTriangle(canvas: Canvas, trilist: TriangleList){
        if( trilist.lastTapNumber < 1 || isPrintPDF_ == true || trilist.lastTapSide !in 1..2 || trilist.isDoubleTap == false ) return

        val parent = trilist.get(trilist.lastTapNumber )
        val lastTapSide = trilist.lastTapSide

        //番号選択されてるときは以下略。
        if( lastTapSide != 3) {
            val shadowlength = parent.getForceLength( lastTapSide ) * 0.75f
            // Triangle のコンストラクタは親にも接続を書き込む。候補は実際の隣接関係に含めない。
            shadowTri_ = Triangle(parent.clone(), lastTapSide, shadowlength, shadowlength)

            shadowTri_.setScale( trilist.scale)
            canvas.drawPath( makeTriangleFillPath( shadowTri_ ), paintGray )

            // 寸法値 (ADR 0003 Phase 2c: dimOnPath キャッシュ → common の式。影は B/C 辺のみ描く。
            // calcPoints が常に arrangeDims→setDimPath を呼ぶため shadowTri_ の geometry と式は同値)
            val (placeB, placeC) = MyViewDimensionSource.shadowBC(shadowTri_)
            val strB = "B ${watchedB1_}"
            val strC = "C ${watchedC1_}"
            drawDigit( canvas, strB, placeB, paintYellow )
            drawDigit( canvas, strC, placeC, paintYellow )
        }
    }

    fun drawDigit(canvas: Canvas, str: String, place: DimensionPlacement, paint: Paint ){
        val onecharsize = paint.textSize* 0.5f
        drawDigits( canvas, str, makePath(place), place.offsetH, place.offsetV, paint, onecharsize )
    }

    fun drawDeduction(canvas: Canvas, ded: Deduction, paint: Paint){
        var str = ded.infoStr
        val point = ded.point
        val pointFlag = ded.pointFlag

        if(isAreaOff_ == false ) str += " : -" + ded.getArea().formattedString(2)+"㎡"
        var infoStrLength: Float = str.length * paint.textSize * 0.85f

        // boxの時は短くする
        if(ded.type=="Box") infoStrLength = infoStrLength*0.85f

        if( isDebug_ == true ){
            val strD = ded.point.x.toString() + " " + ded.point.y.toString()
            val strDF = ded.pointFlag.x.toString() + " " + ded.pointFlag.y.toString()
            canvas.drawText(strD, pointFlag.x.toFloat(), (pointFlag.y-50f).toFloat(), paint)
            canvas.drawText(strDF, pointFlag.x.toFloat(), (pointFlag.y-100f).toFloat(), paint)
            canvas.drawCircle(point.x.toFloat(), point.y.toFloat(), (ded.lengthX / 2 * ded.myscale).toFloat(), paintYellow)

            val strA = "angle: ${ded.shapeAngle}"
            canvas.drawText(strA, point.x.toFloat(), (point.y-50f).toFloat(), paint)

        }

        if(point.x <= pointFlag.x) {  //pointFlag is RIGHT from DedCenter
            if(pointFlag.x != 0.0) {
                canvas.drawLine(point.x.toFloat(), point.y.toFloat(), pointFlag.x.toFloat(), pointFlag.y.toFloat(), paint)
                drawDedText(
                    canvas,
                    str,
                    pointFlag,//.plus(3f, 0f),
                    pointFlag.plus(infoStrLength.toDouble(), 0.0),
                    paint
                )
            }
            else                  drawDedText(
                canvas, str, point, point.plus(
                    infoStrLength.toDouble(),
                    0.0
                ), paint
            )
        } else {                     //pointFlag is LEFT from DedCenter
            if(pointFlag.x != 0.0) {
                //中継ぎ線
                canvas.drawLine(point.x.toFloat(), point.y.toFloat(), pointFlag.x.toFloat(), pointFlag.y.toFloat(), paint)
                // フラッグから文字の長さを引いた点が基準
                drawDedText(
                    canvas, str, pointFlag.plus(
                        (-infoStrLength).toDouble(),
                        0.0
                    ), pointFlag, paint
                )
            }
            else                  drawDedText(
                canvas, str, point.plus(
                    (-infoStrLength).toDouble(),
                    0.0
                ), point, paint
            )
        }

        // サークル内を色抜きするために一時書き換えて戻す
        if(ded.type == "Circle"){
            paint.style = Paint.Style.STROKE
            canvas.drawCircle(point.x.toFloat(), point.y.toFloat(), (ded.lengthX / 2 * ded.myscale).toFloat(), paint)
            paint.style = Paint.Style.FILL
        }
        if(ded.type == "Box")    drawDedRect(canvas, ded, paint)


    }

    fun drawCrossLines(canvas: Canvas, point: PointXY, paint: Paint){
        if(point.x != 0.0){
            canvas.drawLine(
                (point.x - 20f).toFloat(), point.y.toFloat(),
                (point.x + 20f).toFloat(), point.y.toFloat(), paint
            )
            canvas.drawLine(
                point.x.toFloat(), (point.y - 20f).toFloat(),
                point.x.toFloat(), (point.y + 20f).toFloat(), paint
            )

        }

    }

    fun drawLine(start: PointXY, end: PointXY, paint:Paint, canvas: Canvas ){
        canvas.drawLine( start.x.toFloat(), (-start.y).toFloat(),end.x.toFloat(), (-end.y).toFloat(), paint )
    }

    fun drawBlinkLine( canvas: Canvas, myTriangleList: TriangleList){
        if( myTriangleList.lastTapNumber < 1 || myTriangleList.lastTapSide < 0 || isPrintPDF_ == true ) return

        val tri = myTriangleList.get( myTriangleList.lastTapNumber )

        var line:Pair<PointXY, PointXY>? = null
        when(myTriangleList.lastTapSide){
            0 -> line = Pair( tri.pointCA,tri.pointAB )
            1 -> line = Pair( tri.pointAB,tri.pointBC )
            2 -> line = Pair( tri.pointBC,tri.pointCA )
            4 -> line = Pair( tri.pathS.pointB,tri.pathS.pointA )
        }
        if( line != null ) drawLine( line.first, line.second, paintYellow, canvas )

        val paperCircle = paperNumbers[tri.mynumber]
        val numberCenter = paperCircle?.let(::paperNumberCenter) ?: tri.pointnumber
        val circleSize = paperCircle?.let { it.size * myScale * paperTextRatio } ?: (paintTexS.textSize * 0.8f)
        paintYellow.style = Paint.Style.STROKE

        if( tri.mynumber == myTriangleList.lastTapNumber && isPrintPDF_ == false ) canvas.drawCircle(
            numberCenter.x.toFloat(),
            (-numberCenter.y).toFloat(),
            circleSize,
            paintYellow
        )
        paintYellow.style = Paint.Style.FILL

    }

    /**
     * 初回起動・三角形1個の新規作成時における視覚的アフォーダンス。
     * 親三角形のB辺・C辺をパルス発光（呼吸明滅）させ、「ここをタップできる」ことを直感させる。
     */
    fun drawInitialAffordancePulse(canvas: Canvas, myTriangleList: TriangleList) {
        if (!isEdgePulseActive || isPrintPDF_ || myTriangleList.size() != 1) return
        if (myTriangleList.lastTapSide > 0) return

        val tri = myTriangleList.get(1) ?: return
        val alphaInt = (edgePulseAlpha * 255).toInt().coerceIn(0, 255)
        if (alphaInt <= 0) return

        paintPulse.color = Color.argb(alphaInt, 0, 229, 255)
        paintPulse.strokeWidth = 4.0f

        // B辺: pointAB -> pointBC
        drawLine(tri.pointAB, tri.pointBC, paintPulse, canvas)
        // C辺: pointBC -> pointCA
        drawLine(tri.pointBC, tri.pointCA, paintPulse, canvas)
    }

    fun drawLine(canvas: Canvas, p1: PointXY, p2: PointXY, sx: Float, sy: Float, paint: Paint){
        canvas.drawLine((p1.x * sx).toFloat(), (p1.y * sy).toFloat(), (p2.x * sx).toFloat(), (p2.y * sy).toFloat(), paint)
    }

    fun drawTriLines(canvas: Canvas, tri: Triangle, paintLine: Paint){
        // arrange
        val pca = tri.pointCA
        val pab = tri.pointAB
        val pbc = tri.pointBC

        // TriLines
        drawLine(canvas, pca, pab, 1f, -1f, paintLine)
        drawLine(canvas, pab, pbc, 1f, -1f, paintLine)
        drawLine(canvas, pbc, pca, 1f, -1f, paintLine)
    }

    fun drawDigits(canvas: Canvas, str: String, path: Path, offsetH: Double, offsetV: Double, paint: Paint, onecharsize: Float ){
        for( index in 0..<str.length){
            canvas.drawTextOnPath(str.get(index).toString(), path, (offsetH+((index-2)*onecharsize)).toFloat(), offsetV.toFloat(), paint )
        }
    }

    fun drawTriangleNumber(
        canvas: Canvas,
        tri: Triangle,
        paint1: Paint,
        paint2: Paint
    ){
        val pnX = tri.pointnumber.x.toFloat()
        val pnY = (-tri.pointnumber.y).toFloat()
        val pnpY = getPaintCenterY(pnY, paint1)
        val areaoffsetY = paint2.textSize *1.3f
        paint2.style = Paint.Style.STROKE

        val str_number: String = tri.mynumber.toString()
        val digitCount = str_number.length // 数字の桁数

        // 基本のテキストサイズ
        val baseCircleSize = paint2.textSize * 0.6f

        // 桁数に応じてサイズを調整
        val circleSize = when (digitCount) {
            1 -> baseCircleSize
            2 -> baseCircleSize * 1.2f // 2桁の場合、基本サイズの1.2倍
            3 -> baseCircleSize * 1.4f // 3桁の場合、基本サイズの1.4倍
            else -> baseCircleSize * 1.6f // 4桁以上の場合、基本サイズの1.6倍
        }

        var area =""
        if(isAreaOff_ == false ) area = tri.getArea().formattedString(1 )+"m^2"+" ${tri.pointNumber.flag.isMovedByUser}"
        //if(isDebug_ == true) area = "cp:"+tri.cParam_.type.toString() + "-"+ tri.cParam_.lcr.toString() +" pbc:"+ tri.parentBC.toString() +" Num:"+ tri.myNumber +"-"+ tri.parentNumber +" lTS"+ tri.lastTapSide_

        canvas.drawCircle(pnX, pnY, circleSize, paint2)
        canvas.drawText(str_number, pnX, pnpY, paint1)
        paint2.style = Paint.Style.FILL
        canvas.drawText(area, pnX, pnpY - areaoffsetY, paint2)

        //引き出し矢印線の描画
        if( tri.isCollide(tri.pointnumber) == false ){
            // 先端は三角形の中、丸の側だけ縮める (書き出しと同じ Triangle.pointNumberLeader)
            val pn = tri.pointnumber
            val (pcOffsetToN, pnOffsetToC) = tri.pointNumberLeader((circleSize * 1.1f).toDouble())
            val arrowTail = pcOffsetToN.offset(pn, pcOffsetToN.lengthTo(pnOffsetToC) * 0.3).rotate(pcOffsetToN, 10.0)
            canvas.drawLine(
                pcOffsetToN.x.toFloat(),
                (-pcOffsetToN.y).toFloat(),
                pnOffsetToC.x.toFloat(),
                (-pnOffsetToC.y).toFloat(),
                paint2
            )

            canvas.drawLine(
                pcOffsetToN.x.toFloat(),
                (-pcOffsetToN.y).toFloat(),
                arrowTail.x.toFloat(),
                (-arrowTail.y).toFloat(),
                paint2
            )
        }
    }

    fun drawDedText(canvas: Canvas, st: String, p1: PointXY, p2: PointXY, paint: Paint){
        val pt = p1.plus((textSpacer_*2).toDouble(), (-textSpacer_).toDouble()) //オフセット
        canvas.drawText(st, pt.x.toFloat(), pt.y.toFloat(), paint)
        canvas.drawLine(p1.x.toFloat(), p1.y.toFloat(), p2.x.toFloat(), p2.y.toFloat(), paint)
    }

    fun drawDedRect(canvas: Canvas, dd: Deduction, paint: Paint){
        dd.setBox( dd.myscale )
        drawLine(canvas, dd.pLTop, dd.pLBtm, 1f, 1f, paint)
        drawLine(canvas, dd.pLTop, dd.pRTop, 1f, 1f, paint)
        drawLine(canvas, dd.pLBtm, dd.pRBtm, 1f, 1f, paint)
        drawLine(canvas, dd.pRTop, dd.pRBtm, 1f, 1f, paint)
    }


    fun makePath(PA: DimensionPlacement): Path {
        val path = Path()
        path.rewind()
        path.moveTo(PA.pointA.x.toFloat(), (-PA.pointA.y).toFloat())
        path.lineTo(PA.pointB.x.toFloat(), (-PA.pointB.y).toFloat())
        return path
    }

    fun makeTriangleFillPath(tri: Triangle): Path {
        val path = Path()
        path.rewind()
        path.moveTo(tri.pointCA.x.toFloat(), (-tri.pointCA.y).toFloat())
        path.lineTo(tri.pointAB.x.toFloat(), (-tri.pointAB.y).toFloat())
        path.lineTo(tri.pointBC.x.toFloat(), (-tri.pointBC.y).toFloat())
        path.lineTo(tri.pointCA.x.toFloat(), (-tri.pointCA.y).toFloat())
        return path
    }

    fun getPaintCenterY(Y: Float, paint: Paint): Float{
        val metrics: Paint.FontMetrics = paint.fontMetrics //FontMetricsを取得
        val myy: Float = Y - ( (metrics.ascent + metrics.descent) / 2 )
        return myy
    }

    /**
     * 図面 (DXF/SFC) に実際に書かれる寸法文字の大きさ (model 単位)。
     * 0.016 = 元 JIS 物理基準 0.014 を目視 +14% 調整した値 (ADR 0001)。
     *
     * 配置の判定も書き出しもこの 1 つの値を使う ── 別々の式を持つと
     * 「入る前提で決めた配置」と「実際に書く文字」がずれる (2026-08-27 実測で 1.37〜1.92 倍)。
     */
    fun drawingTextScale(): Float = textSize * com.jpaver.trianglelist.label.SolverProfilePolicy.active.screenTextScaleRatio.toFloat()

    /** 図面文字サイズ (model 単位) を指定して、画面の文字サイズをその値に合わせる。 */
    fun setDrawingTextScale(modelSize: Float) {
        if (!modelSize.isFinite() || modelSize <= 0f) return
        textSize = modelSize / 0.016f
        updateDrawingTextPaints()
        invalidate()
    }

    fun adjustTextSize(ts: Float): Float = when {
        ts <= 5f -> 8f
        ts >= 80f -> 80f
        else -> ts
    }

    fun setAllTextSize(ts: Float) {
        textSize = adjustTextSize(ts)
        updateDrawingTextPaints()
        invalidate()
    }

    private fun updateDrawingTextPaints(updateDimensionPaths: Boolean = true) {
        // 図形は既に myScale 倍。ジェスチャーのズームは Canvas が両方に適用する。
        val size = drawingTextPaintSize(drawingTextScale(), myScale)
        paintTexS.textSize = size
        paintBlue.textSize = size
        paintBlue.strokeWidth = size * 0.1f
        paintRed.textSize = size
        paintRed.strokeWidth = size * 0.1f
        paintYellow.textSize = size
        paintYellow.strokeWidth = size * 0.2f
        paintTexM.textSize = size
        textSpacer_ = size * 0.2f
        if (updateDimensionPaths) trianglelist.setDimPathTextSize(size)
    }

    //endregion logs

    fun drawPDF(
        writer: PdfWriter,
        canvas: Canvas,
        paintTri: Paint,
        paintTex: Paint,
        paintRed: Paint,
        textscale: Float,
        experience: Float
    ): PointXY { // 追跡されたcanvasの移動ベクトルを返す
        val triangles = trianglelist.clone()
        val printScale = triangles.getPrintScale(myScale)
        val factor = 1.19f * writer.kaizoudo_ * (2f / experience / printScale)
        // 画面の寸法の内外・旗揚げ・番号位置を固定し、印刷用コピーだけを拡縮する。
        triangles.forEach { it.dim.enableAutoHorizontal = false }
        triangles.attachToTheView(PointXY(0f, 0f), factor, paintTex.textSize,
            isArrangeDims = false, isArrangePointNumbers = false)
        val deductions = myDeductionList.clone()
        deductions.scale(PointXY(0f, 0f), factor)
        deductions.setScale(myScale * factor)

        val previousBlue = paintBlue
        val previousSpacer = textSpacer_
        val saved = canvas.save()
        try {
            paintBlue = Paint(previousBlue).apply {
                textSize = textscale
                strokeWidth = 0.05f
            }
            isPrintPDF_ = true
            textSpacer_ = adjustTextSpacer(printScale)
            canvas.translate(-triangles.center.x.toFloat(), triangles.center.y.toFloat())
            drawTriangleFills(canvas, lightColors_, triangles)
            drawEntities(canvas, paintTri, paintTex, paintRed, lightColors_, triangles, deductions)
        } finally {
            canvas.restoreToCount(saved)
            isPrintPDF_ = false
            paintBlue = previousBlue
            textSpacer_ = previousSpacer
        }
        return PointXY(0f, 0f)
    }

    fun drawSeparatedPDF(useit:Boolean = false, printPoint: PointXY, canvas: Canvas, paintTex: Paint ): PointXY {
        if(!useit) return PointXY(0f, 0f)

        //ここから横長図形の分割処理
        val printScale = trianglelist.getPrintScale(myScale)
        val printAreaW = 40f*printScale

        //スケールされてないリストの幅を測って、分割回数を計算する
        val drawingRect = trianglelist.measureLongLineNotScaled()
        val separateCount = ( drawingRect.x / printAreaW ).roundToInt() + 1
        val numberList = trianglelist.getSokutenList( 2, 4 )
        if( separateCount > 1 && numberList.size > 1 && trianglelist.get(0).angle > 45f && trianglelist.get(0).angle < 135f ){

            val printAreaH = 29.7f*printScale
            //キャンバスをどれだけ動かすか決める。幅は固定値、縦はリストのナンバーを検索し、ナンバー上のA辺の長さによって動かす。
            var wTransLen: Double
            // 縦方向の移動量
            val hYohaku = 75f
            val hkaishi = 5f
            var zukeinohaba: Float
            val halfAreaH = printAreaH*0.5f*trianglelist.scale

            //測点を持つ三角形のリスト
            val numleftList = trianglelist.getSokutenList( 0, 4 )
            numleftList.add(0, Triangle(5f, 5f, 5f) )

            if( trianglelist.angle < 0 && numberList.size > 1 ){
                Collections.reverse( numberList )
                Collections.reverse( numleftList )
            }
            var numkyori = 0.0
            var numkyoriC: Double
            var numkyoriL: Double

            for( i in 0 until numberList.size ){

                //測点の座標
                val numcenPCAy = numberList[i].pointCA.y
                val numlefPCAy = numleftList[i].pointCA.y
                if( i > 0 ){
                    //前回の測点の座標と距離
                    val numcenzenPCAy = numberList[i - 1].pointCA.y
                    val numlefzenPCAy = numleftList[i - 1].pointCA.y
                    numkyoriC = numcenPCAy - numcenzenPCAy
                    numkyoriL = numlefPCAy - numlefzenPCAy
                    val katamuki = numkyoriC - numkyoriL
                    numkyori = numkyoriC - ( katamuki * 1f )
                }

                zukeinohaba = numberList.get(i).length[0] * 2
                var hTransLen = (zukeinohaba + hYohaku + hkaishi).toDouble()// 分割数で上下の描画位置を変えたらいけない。

                // mirror -X +Y
                //最初の一回目
                if(i == 0){
                    // 初期位置に動かす。
                    printPoint.add( -numberList[0].pointCA.x,  - halfAreaH + (hTransLen) + numcenPCAy ) //* 0.75f ) )

                    canvas.translate( printPoint.x.toFloat(), printPoint.y.toFloat() )
                }
                else{
                    // 次の中心座標へ動かす
                    val lastPointX = numberList.get( i - 1 ).pointCA.x
                    wTransLen  = numberList.get(i).pointCA.x - lastPointX

                    // 縦にのびていく理由はなんだろう？それは図形の座標差が蓄積されていくからと思われる
                    hTransLen = ( zukeinohaba + hYohaku + numkyori )

                    printPoint.add( -wTransLen, hTransLen )
                    canvas.translate( (-wTransLen).toFloat(), hTransLen.toFloat() )
                }

                //描画
                drawTriangleFills(canvas, lightColors_, trianglelist)
                drawEntities(canvas, paintTri, paintTex, paintRed, lightColors_, trianglelist, myDeductionList )
            }

        }

        return printPoint
    }

//endregion　drawPDF

}

