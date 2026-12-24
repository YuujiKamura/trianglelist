package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import com.jpaver.trianglelist.editmodel.CycleShape
import com.jpaver.trianglelist.editmodel.Rectangle
import com.jpaver.trianglelist.editmodel.Triangle
import com.jpaver.trianglelist.editmodel.TriangleList

/**
 * 三角形の一覧 (TriangleList) に入らない図形。延長と幅員の区間を表す台形と、台形から先につながる三角形。
 * 正本は CSV の行 ([CsvCodec.CsvDoc.figureRows])。形は接続先に従うので、一覧が変わったら作り直す。
 * 番号は一覧の三角形に続けて、台形と三角形を分けずに行の順で振る (図面・面積表も同じ)。
 */
class MixedShapes(val rectangles: List<Rectangle>, val triangles: List<Triangle>) {
    val all: List<CycleShape> get() = rectangles + triangles
    val isEmpty: Boolean get() = rectangles.isEmpty() && triangles.isEmpty()
    val size: Int get() = rectangles.size + triangles.size

    /** 面積の合計。 */
    fun area(): Float = (rectangles.sumOf { it.getArea().toDouble() } + triangles.sumOf { it.getArea().toDouble() }).toFloat()

    fun vertices(): List<PointXY> = all.flatMap { it.vertices() }

    /** 番号 [number] の図形。 */
    fun numbered(number: Int): CycleShape? = all.firstOrNull { it.mynumber == number }

    /** 点 [p] (実寸) を含む図形。 */
    fun at(p: PointXY): CycleShape? = all.firstOrNull { shape ->
        val v = shape.vertices()
        var inside = false
        for (i in v.indices) {
            val a = v[i]
            val b = v[(i + 1) % v.size]
            if ((a.y > p.y) != (b.y > p.y) && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x) inside = !inside
        }
        inside
    }

    /** [parent] に直接つながっている図形があるか。 */
    fun isAttachedTo(parent: CycleShape): Boolean =
        all.any { it.node.a === parent }

    companion object {
        val EMPTY = MixedShapes(emptyList(), emptyList())

        /**
         * [doc] の行から組む。[trilist] は回転の復元まで済んだ今の一覧で、台形の接続先になる。
         * [doc] は [trilist] を焼いた後のもの (行と一覧の並びが合っていること)。
         * 必ず実寸で組む (拡大して組むと辺の長さと面積まで拡大した値になる)。拡大は描く側で掛ける。
         */
        fun of(doc: CsvCodec.CsvDoc, trilist: TriangleList): MixedShapes {
            val mixed = CsvCodec.buildMixed(doc.copy(listAngle = trilist.angle), trilist, 1f)
            val shapes = (1..mixed.size()).map { mixed.get(it) }
            val listed = (1..trilist.size()).map { trilist.getBy(it) }.toSet()
            val rectangles = shapes.filterIsInstance<Rectangle>()
            val triangles = shapes.filterIsInstance<Triangle>().filter { it !in listed }
            shapes.filter { it !in listed }.forEachIndexed { i, s -> s.mynumber = trilist.size() + i + 1 }
            triangles.forEach { if (!it.pointNumber.flag.isMovedByUser) it.pointnumber = it.pointcenter }
            return MixedShapes(rectangles, triangles).also { it.keepParentLengthsInside(trilist) }
        }
    }

    /**
     * 長さの違う辺に付く図形は自分の A 辺の寸法も書く。親の寸法と重ならないよう、親の側は内へ寄せる。
     * [listed] は一覧の三角形 (画面では置き直す前の写し)。保存する値は変えず、自動配置への印だけを付ける。
     */
    fun keepParentLengthsInside(listed: TriangleList) {
        for (i in 1..listed.size()) listed.getBy(i).dim.sharedSides = emptySet()
        for (shape in all) {
            val (parent, side) = when (shape) {
                is Rectangle -> shape.nodeA to shape.side
                is Triangle -> shape.nodeA to shape.cParam_.side
                else -> continue
            }
            val type = if (shape is Rectangle) shape.cParam_.type else (shape as Triangle).cParam_.type
            val turned = shape is Rectangle && shape.ownSide != 0 // 親の辺のそばに延長の寸法がある
            if ((type == 0 && !turned) || parent !is Triangle || side !in 1..2) continue
            val own = triangles.any { it === parent }
            val dim = (if (own) parent else listed.getBy(parent.mynumber)).dim
            dim.sharedSides += side
            if (!own || dim.flag[side].isMovedByUser) continue
            if (side == 1) dim.vertical.b = dim.INNER else dim.vertical.c = dim.INNER
        }
    }
}
