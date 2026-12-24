package com.jpaver.trianglelist.label

import com.example.trilib.PointXY
import com.jpaver.trianglelist.editmodel.Triangle
import com.jpaver.trianglelist.editmodel.TriangleList
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * 文字の向きはビューの右向きだけで決まる (ADR 0011)。ビューの右から見て [-60, 120) 度に置き、
 * 紙の下辺か右辺から読める (縦は下から上)。A 辺と測点名だけは図形の進む向きに頭を向ける。決めるのは寸法の配置
 * (DimensionLayout) の 1 か所で、書き出しはその結果 (place.angle / verticalDxf) をそのまま使う。
 * 画面と普通の書き出しのビューの右はモデルの +x、自動割り付けは区間の 1 番 -> 最後。
 */
class RouteReadingDirectionTest {

    private fun dirOf(deg: Double) = PointXY(cos(deg * PI / 180), sin(deg * PI / 180))
    private fun norm(a: Double) = ((a % 360.0) + 540.0) % 360.0 - 180.0

    /** 文字角 angle がビューの右 fDeg から見て読める範囲 [-60, 120) にあるか */
    private fun violates(angle: Double, fDeg: Double, @Suppress("UNUSED_PARAMETER") edgeDeg: Double): String? {
        val t = norm(angle - fDeg)
        return if (t > -60.0 - 1e-6 && t <= 120.0 + 1e-6) null else "読めない向き (ビューから見て ${"%.1f".format(t)} 度)"
    }

    /** 文字の頭 (文字角の左法線) が点 p の側を向くか */
    private fun headToward(angle: Double, from: PointXY, p: PointXY): Boolean {
        val t = angle * PI / 180
        return -sin(t) * (p.x - from.x) + cos(t) * (p.y - from.y) > 0
    }

    // 軸: 進む向き 0..357 (3 度刻み) x 辺の向きのずれ (45 度の境目の両側と 90 度の両側を含む) x vertical {1,3} x horizontal 0..4
    private val rels = (-180 until 180 step 10).map { it.toDouble() } + listOf(-61.0, -59.0, 119.0, 121.0, 89.0, 91.0, -89.0, -91.0)

    @Test
    fun `寸法の文字はビューの右向きだけで決まる`() {
        val failures = mutableListOf<String>()
        for (f in 0 until 360 step 3) for (rel in rels) for (v in listOf(1, 3)) for (h in 0..4) {
            if (abs(norm(rel - 120.0)) < 1e-9 || abs(norm(rel + 60.0)) < 1e-9) continue // 読める範囲のちょうど境目
            val edge = f + rel
            val left = PointXY(0.0, 0.0)
            val right = PointXY(10 * cos(edge * PI / 180), 10 * sin(edge * PI / 180))
            val place = DimensionLayout.layout(left, right, v, h, 1.0, 0.25, 0.0, viewRight = dirOf(f.toDouble()))
            val path = atan2(place.pointB.y - place.pointA.y, place.pointB.x - place.pointA.x) * 180 / PI
            if (abs(norm(place.angle - path)) > 1e-6) failures += "f=$f rel=$rel h=$h angle=${place.angle} 道筋=$path"
            violates(place.angle, f.toDouble(), edge)?.let { failures += "f=$f rel=$rel v=$v h=$h $it (angle=${place.angle})" }
            // 置く側は辺 left->right の右 (v=1 外) / 左 (v=3 内) で、文字を裏返しても変わらない
            if (h != DimensionLayout.OUTERRIGHT) {
                val t = place.angle * PI / 180
                val up = PointXY(-sin(t), cos(t))
                val rn = PointXY(sin(edge * PI / 180), -cos(edge * PI / 180))
                val side = (if (place.verticalDxf == DimensionLayout.LOWER) 1.0 else -1.0) * (up.x * rn.x + up.y * rn.y)
                if ((v == 1 && side <= 0) || (v == 3 && side >= 0)) failures += "f=$f rel=$rel v=$v h=$h 置く側が裏返る (verticalDxf=${place.verticalDxf})"
            }
        }
        assertTrue(failures.isEmpty(), "${failures.size} 件 ${failures.take(8)}")
    }

    @Test
    fun `画面の寸法は図形をどちらへ向けてもビューの右で決まり書き出しと同じ角を使う`() {
        val failures = mutableListOf<String>()
        for (deg in 0 until 360 step 1) {
            val list = TriangleList()
            list.add(Triangle(4f, 10f, kotlin.math.hypot(10.0, 4.0).toFloat(), PointXY(0f, 0f), deg.toFloat()), true)
            for (i in 1 until 8) {
                val prev = list.getBy(list.size())
                val w = 4f + 0.6f * (((i * 7) % 5) - 2) / 2f
                if (i % 2 == 1) list.add(Triangle(prev, 2, w, 10f), true)
                else list.add(Triangle(prev, 1, 10f, kotlin.math.hypot(10.0, w.toDouble()).toFloat()), true)
            }
            for (n in 1..list.size()) for (spec in list.getBy(n).emitDimensionSpecs(1f, 1)) {
                if (spec.side > 2) continue
                val tri = list.getBy(n)
                val ln = tri.getLine(spec.side)
                val steep = abs(sin(atan2(ln.right.y - ln.left.y, ln.right.x - ln.left.x))) > sin(PI / 4) + 1e-9
                // 子の A 辺でもある B/C 辺 (親側で書く共有辺) も A 辺と同じく、頭を子の側へ向ける
                val child = when (spec.side) { 1 -> tri.node.b; 2 -> tri.node.c; else -> null }?.takeIf { it.node.a === tri }
                // 子のいない三角形 (路線の終点) の B/C 辺は、終点の先 = 自分の外側へ頭を向ける
                val tip = tri.node.b == null && tri.node.c == null
                val own = tri.vertices().let { vs -> PointXY(vs.sumOf { it.x } / 3, vs.sumOf { it.y } / 3) }
                val outside = PointXY(2 * (ln.left.x + ln.right.x) / 2 - own.x, 2 * (ln.left.y + ln.right.y) / 2 - own.y)
                val inside = if (spec.side == 0) tri.pointBC
                    else child?.vertices()?.let { vs -> PointXY(vs.sumOf { it.x } / vs.size, vs.sumOf { it.y } / vs.size) }
                        ?: if (tip) outside else null
                if (inside != null && steep) {
                    if (!headToward(spec.angle, spec.place.pointA, inside)) failures += "deg=$deg #$n side=${spec.side} 縦の A 辺の頭が子 (終点) の側を向かない"
                    continue
                }
                if (abs(norm(spec.angle - spec.place.angle)) > 1e-9) failures += "deg=$deg #$n side=${spec.side} 書き出しの角 ${spec.angle} != 配置 ${spec.place.angle}"
                val line = list.getBy(n).getLine(spec.side)
                val edgeDeg = atan2(line.right.y - line.left.y, line.right.x - line.left.x) * 180 / PI
                violates(spec.angle, 0.0, edgeDeg)?.let { failures += "deg=$deg #$n side=${spec.side} $it" }
            }
        }
        assertTrue(failures.isEmpty(), "${failures.size} 件 ${failures.take(8)}")
    }

    /** A 辺: ビューの上で縦に近いときは文字の頭が forward (図形の内側) を向き、横に近いときは読める向き。置く側は変わらない */
    @Test
    fun `縦のA辺は進む向きに頭を向け横のA辺は読める向き`() {
        val failures = mutableListOf<String>()
        for (edge in 0 until 360 step 3) for (inside in listOf(1.0, -1.0)) for (view in 0 until 360 step 30) for (v in listOf(1, 3)) for (h in 0..4) {
            val e = edge * PI / 180
            val left = PointXY(0.0, 0.0)
            val right = PointXY(10 * cos(e), 10 * sin(e))
            val fwd = PointXY(5 * cos(e) - inside * 4 * sin(e), 5 * sin(e) + inside * 4 * cos(e))
            val place = DimensionLayout.layout(left, right, v, h, 1.0, 0.25, 0.0, forward = fwd, viewRight = dirOf(view.toDouble()))
            val rel = abs(abs(norm((edge - view).toDouble())) - 90.0)
            if (rel == 45.0) continue
            if (rel < 45.0) {
                if (place.pointA.lengthTo(place.pointB) > 1e-9 && !headToward(place.angle, place.pointA, fwd))
                    failures += "edge=$edge inside=$inside view=$view v=$v h=$h 縦の A 辺の頭が内側を向かない"
            } else violates(place.angle, view.toDouble(), 0.0)?.let { failures += "edge=$edge view=$view v=$v h=$h 横の A 辺が $it" }
            // 置く側は辺 left->right の右 (v=1) / 左 (v=3) で変わらない
            if (h != DimensionLayout.OUTERRIGHT) {
                val t = place.angle * PI / 180
                val side = (if (place.verticalDxf == DimensionLayout.LOWER) 1.0 else -1.0) * (-sin(t) * sin(e) + cos(t) * -cos(e))
                if ((v == 1 && side <= 0) || (v == 3 && side >= 0)) failures += "edge=$edge view=$view v=$v h=$h 置く側が裏返る"
            }
        }
        assertTrue(failures.isEmpty(), "${failures.size} 件 ${failures.take(8)}")
    }

    /** 台形の幅は始まり (A 辺) も終わり (C 辺) も、ビューの上で縦に近いときは頭を進む向きへ向ける。軸: 台形の角度 0..355 (5 度刻み) */
    @Test
    fun `台形の幅は縦に近いとき始まりも終わりも頭を進む向きへ向ける`() {
        val failures = mutableListOf<String>()
        for (deg in 0 until 360 step 5) {
            val r = com.jpaver.trianglelist.editmodel.Rectangle(height = 3.0, widthA = 10.0, widthB = 7.0, angle = deg.toDouble(), basepoint = PointXY(0f, 0f))
            val inside = r.vertices().let { vs -> PointXY(vs.sumOf { it.x } / vs.size, vs.sumOf { it.y } / vs.size) }
            for (spec in r.emitDimensionSpecs(1f, 1)) {
                if (spec.side > 3) continue
                if (abs(norm(spec.angle - spec.place.angle)) > 1e-9) failures += "deg=$deg side=${spec.side} 角が配置と違う"
                val p = spec.place
                val edgeDeg = atan2(p.pointB.y - p.pointA.y, p.pointB.x - p.pointA.x) * 180 / PI
                val steep = abs(abs(norm(edgeDeg)) - 90.0) < 45.0
                if ((spec.side == 0 || spec.side == 2) && steep) {
                    // 始まりの幅から見て図形の内側 = 終わりの幅から見て外側
                    if (headToward(spec.angle, p.pointA, inside) != (spec.side == 0)) failures += "deg=$deg side=${spec.side} 縦の幅の頭が進む向きを向かない"
                } else violates(spec.angle, 0.0, edgeDeg)?.let { failures += "deg=$deg side=${spec.side} $it" }
            }
        }
        assertTrue(failures.isEmpty(), "${failures.size} 件 ${failures.take(8)}")
    }
}
