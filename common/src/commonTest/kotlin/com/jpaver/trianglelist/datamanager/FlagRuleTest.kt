package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.*

/**
 * 旗揚げの規則 (docs/dxf-auto-layout-handoff.md「旗揚げの規則」) を規則ごとに確かめる。
 * 1 向きの10通りと横線の向き / 2 群の作り方と選ぶ順番 / 3 群の中の並び順で交わらない / 4 横線の高さ。
 */
class FlagRuleTest {
    private val h = 0.6
    private val clear = 0.3
    private val step = h * 1.6
    private fun limits(
        seams: List<Pair<PointXY, PointXY>> = emptyList(),
        left: Double = -1000.0, right: Double = 1000.0,
    ) = FlagRule.Limits(seams, left, right, h)

    // ---- 1. 向きは決まった10通り、横線の向きは引出線の傾きで決まる ----

    @Test fun tenDirectionsInFixedOrder() {
        val up = FlagRule.directions(preferUp = true)
        assertEquals(10, up.size)
        assertEquals(10, up.toSet().size)
        assertEquals(setOf(0, 30, -30, 60, -60), up.map { it.degrees }.toSet())
        // 垂直 → 30° → 60° の順。同じ角度の中では近い側 (preferUp) が先、右が先
        assertEquals(listOf(0, 0, 30, -30, 30, -30, 60, -60, 60, -60), up.map { it.degrees })
        assertEquals(listOf(true, false, true, true, false, false, true, true, false, false), up.map { it.up })
        val down = FlagRule.directions(preferUp = false)
        assertEquals(listOf(false, true, false, false, true, true, false, false, true, true), down.map { it.up })
    }

    @Test fun lineFollowsTheLeaderTilt() {
        for (d in FlagRule.directions(true)) {
            assertEquals(d.degrees >= 0, d.right, "$d")
            val f = FlagRule.Flag(0, PointXY(0.0, 0.0), d.knee(PointXY(0.0, 0.0), if (d.up) 2.0 else -2.0), d.right, 3.0)
            // 引出線の向き: 上下と傾き
            assertEquals(if (d.up) 2.0 else -2.0, f.knee.y, 1e-9)
            when {
                d.degrees > 0 -> assertTrue(f.knee.x > 0)
                d.degrees < 0 -> assertTrue(f.knee.x < 0)
                else -> assertEquals(0.0, f.knee.x, 1e-9)
            }
            // 引出線と垂直のなす角
            val angle = Math.toDegrees(kotlin.math.atan2(abs(f.knee.x), abs(f.knee.y)))
            assertEquals(abs(d.degrees).toDouble(), angle, 1e-6)
            // 右へ傾けば右へ (左起点)、左へ傾けば左へ (右起点)、垂直は右へ
            if (d.right) assertEquals(f.knee, f.lineStart) else assertEquals(f.knee, f.lineEnd)
        }
    }

    @Test fun lineStartsAtKneeOnTheChosenSide() {
        val r = FlagRule.Flag(0, PointXY(0.0, 0.0), PointXY(2.0, 2.0), right = true, width = 3.0)
        assertEquals(PointXY(2.0, 2.0), r.lineStart); assertEquals(PointXY(5.0, 2.0), r.lineEnd)
        val l = FlagRule.Flag(0, PointXY(0.0, 0.0), PointXY(-2.0, 2.0), right = false, width = 3.0)
        assertEquals(PointXY(-5.0, 2.0), l.lineStart); assertEquals(PointXY(-2.0, 2.0), l.lineEnd)
    }

    // ---- 2. 近い旗は群にする ----

    @Test fun flagsCloserThanTheLineLengthShareAGroup() {
        val points = listOf(PointXY(0.0, 0.0), PointXY(2.0, 0.0), PointXY(3.9, 0.0), PointXY(10.0, 0.0), PointXY(20.0, 0.0))
        val widths = listOf(3.0, 1.0, 1.0, 3.0, 3.0)
        // 0-1 は 2 < max(3,1)。1-2 は 1.9 > max(1,1)。0-2 は 3.9 > 3。
        assertEquals(listOf(listOf(0, 1), listOf(2), listOf(3), listOf(4)), FlagRule.groups(points, widths))
        // つながりは推移的: a-b, b-c が近ければ a と c も同じ群
        val chain = listOf(PointXY(0.0, 0.0), PointXY(2.5, 0.0), PointXY(5.0, 0.0))
        assertEquals(listOf(listOf(0, 1, 2)), FlagRule.groups(chain, listOf(3.0, 3.0, 3.0)))
    }

    @Test fun groupMembersShareOneDirection() {
        val points = listOf(PointXY(0.0, 0.0), PointXY(1.0, 0.5), PointXY(2.0, -0.3))
        val flags = FlagRule.layout(points, List(3) { 3.0 }, emptyList(), emptyList(), limits(), clear, step) { true }
        val slopes = flags.map { (it.knee.x - it.point.x) / (it.knee.y - it.point.y) }
        slopes.forEach { assertEquals(slopes[0], it, 1e-9) }
        assertTrue(flags.all { it.right == flags[0].right })
    }

    // ---- 2. 選ぶ順番: 禁止 (境目・紙・引出線の重なり) を満たす最初の向き。サインはペーパー空間に後から置くので見ない、複数あれば寸法・丸を横切る少ない方 ----

    @Test fun verticalWinsWhenNothingForbids() {
        val f = FlagRule.choose(listOf(PointXY(0.0, 0.0)), listOf(3.0), emptyList(), emptyList(), limits(), clear, step, true).single()
        assertEquals(0.0, f.knee.x, 1e-9)
        assertTrue(f.knee.y > 0 && f.right)
    }

    @Test fun nearSideComesFirst() {
        val f = FlagRule.choose(listOf(PointXY(0.0, 0.0)), listOf(3.0), emptyList(), emptyList(), limits(), clear, step, false).single()
        assertTrue(f.knee.y < 0)
    }

    @Test fun seamForbidsAndTheNextDirectionIsTaken() {
        // 右の境目が縦線 x=1。真上で右へ伸ばすと越える → 真下も越える → 右30°も越える → 左30°上
        val seam = PointXY(1.0, -50.0) to PointXY(1.0, 50.0)
        val f = FlagRule.choose(listOf(PointXY(0.0, 0.0)), listOf(3.0), emptyList(), emptyList(), limits(seams = listOf(seam)),
            clear, step, true).single()
        assertFalse(f.right)
        assertTrue(f.knee.x < 0 && f.knee.y > 0)
        assertFalse(FlagRule.crossesSeam(f, listOf(seam), h))
    }

    @Test fun paperForbids() {
        // 用紙の右端 2。右へ伸ばす向きはすべてはみ出すので、左30°上
        val f = FlagRule.choose(listOf(PointXY(0.0, 0.0)), listOf(3.0), emptyList(), emptyList(), limits(right = 2.0),
            clear, step, true).single()
        assertFalse(f.right)
        assertTrue(f.lineEnd.x <= 2.0 && f.knee.y > 0)
    }

    @Test fun fewerLabelCrossingsWinAmongAllowed() {
        // 真上に寸法、真下には何もない → 真下 (どちらも禁止は満たす)
        val dim = listOf(PointXY(-0.5, 0.1), PointXY(0.5, 0.1), PointXY(0.5, 0.2), PointXY(-0.5, 0.2))
        val f = FlagRule.choose(listOf(PointXY(0.0, 0.0)), listOf(3.0), emptyList(), listOf(dim), limits(), clear, step, true).single()
        assertTrue(f.knee.y < 0)
        // 上下とも寸法があれば同数なので順番どおり真上
        val below = dim.map { PointXY(it.x, -it.y) }
        val g = FlagRule.choose(listOf(PointXY(0.0, 0.0)), listOf(3.0), emptyList(), listOf(dim, below), limits(), clear, step, true).single()
        assertTrue(g.knee.y > 0 && g.knee.x == 0.0)
    }

    @Test fun choiceLooksAtMostTenDirections() {
        var calls = 0
        val seam = PointXY(-50.0, 0.1) to PointXY(50.0, 0.1) // どの向きも越える
        FlagRule.choose(listOf(PointXY(0.0, 0.0)), listOf(3.0), emptyList(), emptyList(), limits(seams = listOf(seam)),
            clear, step, true) { calls++ }
        assertEquals(10, calls)
    }

    // ---- 3. 群の中の並び順で交わらない ----

    @Test fun stackOrderIsByDistanceTowardTheLineSide() {
        // 垂直・右へ: 右の旗ほど内側
        val points = listOf(PointXY(0.0, 0.0), PointXY(2.0, 0.0), PointXY(1.0, 0.0))
        assertEquals(listOf(1, 2, 0), FlagRule.stackOrder(points, FlagRule.Direction(true, 0)))
        // 左へ傾ける: 左の旗ほど内側
        assertEquals(listOf(0, 2, 1), FlagRule.stackOrder(points, FlagRule.Direction(true, -30)))
        // 右へ 60°: 引出線に直角な方向 (右下) で測る。高い旗は右に居ても外側
        val tilted = listOf(PointXY(0.0, 0.0), PointXY(1.0, 2.0))
        assertEquals(listOf(0, 1), FlagRule.stackOrder(tilted, FlagRule.Direction(true, 60)))
    }

    /** 軸: 向き10 × 旗の数 2..6 × 並び (横一列・縦一列・ばらばら3種) × 横線の長さ (そろい・ばらばら) の全組合せ。 */
    @Test fun stackedFlagsNeverTouchOtherLeadersOrLines() {
        val arrangements = listOf("row", "column", "random1", "random2", "random3")
        var cases = 0
        var collinear = 0
        for (d in FlagRule.directions(true)) for (n in 2..6) for (arr in arrangements) for (even in listOf(true, false)) {
            val random = kotlin.random.Random(arr.hashCode() * 31 + n)
            val points = List(n) { i ->
                when (arr) {
                    "row" -> PointXY(i * 0.8, 0.0)
                    "column" -> PointXY(0.0, i * 0.8 * (if (d.up) -1 else 1))
                    else -> PointXY(random.nextDouble(0.0, 3.0), random.nextDouble(-1.0, 1.0))
                }
            }
            val widths = List(n) { if (even) 3.0 else random.nextDouble(1.0, 4.0) }
            cases++
            // 引出線が同じ直線に乗る並び (縦一列 × 垂直) は、規則 3 の前提 (平行で別の線) を満たさない。choose が禁止にする
            if (FlagRule.overlapping(points, d, 1e-9)) {
                assertTrue(arr == "column" && d.degrees == 0, "$d $arr")
                collinear++
                continue
            }
            val flags = FlagRule.stack(points, widths, emptyList(), d, clear, step)
            assertEquals(n, flags.size)
            for (a in flags) for (b in flags) if (a !== b) {
                val label = "$d $n $arr $even a=$a b=$b"
                assertFalse(touches(a.point, a.knee, b.point, b.knee), "leader×leader $label")
                assertFalse(touches(a.point, a.knee, b.lineStart, b.lineEnd), "leader×line $label")
            }
        }
        assertEquals(10 * 5 * 5 * 2, cases)
        assertEquals(2 * 5 * 2, collinear)
    }

    @Test fun leadersOnOneLineAreForbidden() {
        // 同じ列なら出口に近い方を垂直に残し、他方の折れ点だけずらす。
        val points = listOf(PointXY(0.0, 0.0), PointXY(0.0, 0.8))
        val flags = FlagRule.choose(points, listOf(3.0, 3.0), emptyList(), emptyList(), limits(), clear, step, true)
        assertEquals(points[1].x, flags[1].knee.x)
        assertTrue(flags[0].knee.x < flags[1].knee.x)
        assertTrue(flags[0].knee.y > flags[1].knee.y)
        assertFalse(FlagRule.overlapping(points, FlagRule.Direction(true, 30), 1e-9))
    }

    // ---- 4. 横線の高さ ----

    @Test fun innermostLineClearsOnlyTheOutlineAboveItself() {
        val outline = listOf(listOf(PointXY(-5.0, 3.0), PointXY(5.0, 3.0)), listOf(PointXY(40.0, 20.0)))
        val f = FlagRule.stack(listOf(PointXY(0.0, 1.0)), listOf(2.0), outline, FlagRule.Direction(true, 0), clear, step).single()
        assertEquals(3.0 + clear, f.knee.y, 1e-9)
    }

    @Test fun lineClearsOutlineUnderTheWholeLine() {
        val outline = listOf(listOf(PointXY(0.0, 3.0)), listOf(PointXY(4.0, 6.0)))
        val f = FlagRule.stack(listOf(PointXY(0.0, 1.0)), listOf(5.0), outline, FlagRule.Direction(true, 0), clear, step).single()
        assertEquals(6.0 + clear, f.knee.y, 1e-9)
    }

    @Test fun tiltedLeaderClearsOutlineAboveItsOwnSpan() {
        // 右60°: 引出線と横線が x 0..1.52 を通る。その上の外形 (x=1, y=4) の外へ。上げても引出線の下に残る
        val outline = listOf(listOf(PointXY(1.0, 4.0)))
        val f = FlagRule.stack(listOf(PointXY(0.0, 0.0)), listOf(1.0), outline, FlagRule.Direction(true, 60), clear, step).single()
        assertTrue(f.knee.y >= 4.0 + clear - 1e-9, "$f")
    }

    @Test fun downSideGoesBelow() {
        val outline = listOf(listOf(PointXY(-5.0, -3.0), PointXY(5.0, -3.0)))
        val f = FlagRule.stack(listOf(PointXY(0.0, -1.0)), listOf(2.0), outline, FlagRule.Direction(false, 0), 1.5, step).single()
        assertEquals(-4.5, f.knee.y, 1e-9)
    }

    @Test fun othersGoOneStepOutward() {
        val points = listOf(PointXY(0.0, 0.0), PointXY(1.0, 0.0), PointXY(2.0, 0.0))
        for (up in listOf(true, false)) {
            val s = if (up) 1.0 else -1.0
            val flags = FlagRule.stack(points, List(3) { 3.0 }, emptyList(), FlagRule.Direction(up, 0), clear, step)
            assertEquals(s * clear, flags[2].knee.y, 1e-9)
            assertEquals(s * (clear + step), flags[1].knee.y, 1e-9)
            assertEquals(s * (clear + 2 * step), flags[0].knee.y, 1e-9)
        }
    }

    // 境目の判定: 折れ点・横線の両端・文字の上端が、控除と同じ側にあること
    @Test fun flagMustStayOnItsSideOfSeams() {
        val seam = PointXY(0.0, 0.0) to PointXY(2.0, 10.0)
        val ok = FlagRule.Flag(0, PointXY(1.0, 1.0), PointXY(1.0, -2.0), right = true, width = 3.0)
        assertFalse(FlagRule.crossesSeam(ok, listOf(seam), 1.0))
        val up = FlagRule.Flag(0, PointXY(1.0, 1.0), PointXY(1.0, 12.0), right = true, width = 3.0)
        assertTrue(FlagRule.crossesSeam(up, listOf(seam), 1.0))
        val leftward = FlagRule.Flag(0, PointXY(1.0, 1.0), PointXY(1.0, -2.0), right = false, width = 3.0)
        assertTrue(FlagRule.crossesSeam(leftward, listOf(seam), 1.0))
    }

    @Test fun footprintHitsBoxes() {
        val f = FlagRule.Flag(0, PointXY(0.0, 0.0), PointXY(0.0, 2.0), right = true, width = 3.0)
        val onLeader = listOf(PointXY(-0.2, 1.0), PointXY(0.2, 1.2))
        val onText = listOf(PointXY(2.0, 2.3), PointXY(2.5, 2.4))
        val away = listOf(PointXY(-3.0, 1.0), PointXY(-2.0, 1.2))
        assertEquals(2, FlagRule.hits(f, listOf(onLeader, onText, away), h))
    }

    // 2 点の外形 (引出線など) は線分として見る。外接矩形だけが掛かる斜めの線は横切らない
    @Test fun twoPointOutlinesAreSegments() {
        val f = FlagRule.Flag(0, PointXY(0.0, 0.0), PointXY(0.0, 2.0), right = true, width = 3.0)
        val diagonalAside = listOf(PointXY(-3.0, -1.0), PointXY(0.5, 5.0)) // 外接矩形は引出線を含むが、線は x=0 で y=4.1
        val diagonalAcross = listOf(PointXY(-1.0, 0.5), PointXY(1.0, 1.5))
        assertEquals(1, FlagRule.hits(f, listOf(diagonalAside, diagonalAcross), h))
    }

    private fun touches(p1: PointXY, p2: PointXY, q1: PointXY, q2: PointXY): Boolean {
        fun side(a: PointXY, b: PointXY, c: PointXY) = (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)
        val d1 = side(q1, q2, p1); val d2 = side(q1, q2, p2)
        val d3 = side(p1, p2, q1); val d4 = side(p1, p2, q2)
        if (d1 * d2 < 0 && d3 * d4 < 0) return true
        fun near(p: PointXY, a: PointXY, b: PointXY): Boolean {
            val dx = b.x - a.x; val dy = b.y - a.y; val l = dx * dx + dy * dy
            val t = if (l == 0.0) 0.0 else (((p.x - a.x) * dx + (p.y - a.y) * dy) / l).coerceIn(0.0, 1.0)
            val ex = a.x + t * dx - p.x; val ey = a.y + t * dy - p.y
            return sqrt(ex * ex + ey * ey) < 1e-9
        }
        return near(p1, q1, q2) || near(p2, q1, q2) || near(q1, p1, p2) || near(q2, p1, p2)
    }
}
