package com.jpaver.trianglelist.drawing

/*
 * 図面 1 枚 (ADR 0013)。人が決めた値だけを持ち、書き換えない。
 * 計算で出る物 (座標・面積・合計) は持たず、solve が出す。
 */

/** 点 (実寸、上が正)。[com.example.trilib.PointXY] は中身を書き換えられるので、図面には持たない。 */
data class Point(val x: Double, val y: Double)

/** 図面の中で変わらない印。番号は並びから決まるので、消したり足したりすると変わるが、これは変わらない。 */
data class ItemId(val value: Int)

/**
 * @property figures ファイルの行の並び。親は必ず自分より前にある。
 * @property angle 図面全体の向き (度)。CSV の ListAngle と同じ値。
 * @property nextId 次に足す物の印。使った印は、消した後も使い回さない。
 */
data class Drawing(
    val title: Title = Title(),
    val figures: List<Figure> = emptyList(),
    val deductions: List<Deduction> = emptyList(),
    val angle: Float = 0f,
    val numbering: Numbering = Numbering(),
    val text: TextSize = TextSize(),
    val unread: Unread = Unread(),
    val nextId: Int = 1,
)

data class Title(val project: String = "", val route: String = "", val company: String = "", val sheet: String = "")

/** 図面に出す番号の付け方。ファイルには残らない。 */
data class Numbering(val start: Int = 1, val reversed: Boolean = false)

/** [screen] = CSV の TextSize、[paperMm] = TextSizeMm、[listScale] = ListScale。無い行は null。 */
data class TextSize(val screen: Float? = null, val paperMm: Float? = null, val listScale: Float? = null)

/** アプリが読まない行。そのまま書き戻す。 */
data class Unread(val before: List<String> = emptyList(), val after: List<String> = emptyList())

/**
 * 図形 1 つ。
 * @property shape null は、長さが読めない・閉じないなどで図にならない行 (親がそういう行の時も)。[unread] に元の行を丸ごと持ち、番号には数える。
 * @property joint つなぎ先。null は独立。
 * @property turn 図面全体の向きからの、この図形だけの向きの差 (度)。独立か、離した ([Joint.Fit.Apart]) 図形だけが 0 以外を持つ。
 * @property color null は色を付けていない。
 * @property number 番号丸を動かした先。A 辺の始点を原点、A 辺の向きを x とした、この図形の中の位置 (実寸)。null は自動。
 * @property unread アプリが読まない列 (列の番号 → 値)。
 */
data class Figure(
    val id: ItemId,
    val shape: Shape?,
    val joint: Joint? = null,
    val turn: Float = 0f,
    val name: String = "",
    val color: Int? = null,
    val number: Point? = null,
    val labels: Labels = Labels(),
    val unread: Map<Int, String> = emptyMap(),
)

/** 図形の寸法。長さは打った値そのまま (丸めない)。 */
sealed interface Shape {
    data class Triangle(val a: Float, val b: Float, val c: Float) : Shape

    /**
     * 台形。[near] = 起点側の幅、[far] = 終点側の幅、[length] = 延長。[align] = 上底の寄せ (0 左 1 中央 2 右)。
     * [ownSide] = 親に付く自分の辺 (0 は起点側の底辺、1 と 3 は横腹)。
     */
    data class Trapezoid(val near: Float, val far: Float, val length: Float, val align: Int = 1, val ownSide: Int = 0) : Shape
}

/** 親 [parent] の辺 [side] (1=B 2=C 3=台形の D) へのつなぎ方。[place] は長さが違う時の寄せ (0 左 1 中央 2 右)。 */
data class Joint(val parent: ItemId, val side: Int, val fit: Fit = Fit.Shared, val place: Int = 2) {
    /** Shared = 親の辺をそのまま使う、Stepped = 長さが違う (二重断面)、Apart = 離して置く。CSV の cp.type の 0, 1, 2。 */
    enum class Fit { Shared, Stepped, Apart }
}

/** 寸法の置き方。CSV の列 11-16・20-21・26-27 と同じ意味。null は自動。 */
data class Labels(
    val horizontal: Triple<Int, Int, Int>? = null,
    val vertical: Triple<Int, Int, Int>? = null,
    val movedB: Boolean = false,
    val movedC: Boolean = false,
    val station: Int? = null,
    val movedStation: Boolean = false,
)

/** 控除 1 つ。 */
data class Deduction(
    val id: ItemId,
    val name: String,
    val hole: Hole,
    val seat: Seat,
    val unread: Map<Int, String> = emptyMap(),
)

sealed interface Hole {
    data class Circle(val diameter: Float) : Hole
    data class Box(val width: Float, val height: Float) : Hole
}

/**
 * 控除の置き場所。
 * [on] があれば、その図形の A 辺の始点を原点、A 辺の向きを x とした位置と向き。図形が動けば一緒に動く。
 * [on] が null なら、図面の座標 (実寸・上向き・図面全体の向きを当てる前) での位置と向き。
 * [flag] は旗の先。null は自動。
 *
 * 付く先の決まり (ファイルを読む時も、操作の後も同じ。だから開き直しても変わらない):
 * 1. 付いている図形 (ファイルでは接続先の番号の図形) の中にあれば、それ
 * 2. 無ければ、その場所にある最初の図形
 * 3. どの図形の中にも無ければ、付いている図形のまま。付いている図形が無ければ null
 * ファイルには、付いている図形の画面の番号を書く (無ければ 0)。旗が自動の場所と同じ (0.002 以内) なら、読む時に null にする。
 */
data class Seat(val on: ItemId?, val at: Point, val turn: Double = 0.0, val flag: Point? = null)
