package com.jpaver.trianglelist

import androidx.preference.PreferenceManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.trilib.PointXY
import com.jpaver.trianglelist.Paid798Screen.fromView
import com.jpaver.trianglelist.Paid798Screen.launched

import com.jpaver.trianglelist.Paid798Screen.start
import com.jpaver.trianglelist.Paid798Screen.touch
import com.jpaver.trianglelist.Paid798Screen.type
import com.jpaver.trianglelist.Paid798Screen.typeTriangle
import com.jpaver.trianglelist.Paid798Screen.viewscale
import com.jpaver.trianglelist.datamanager.DrawPrim
import com.jpaver.trianglelist.datamanager.DxfFileWriter
import com.jpaver.trianglelist.datamanager.PaperLayout
import com.jpaver.trianglelist.editmodel.CycleShape
import com.jpaver.trianglelist.editmodel.Deduction
import com.jpaver.trianglelist.editmodel.DeductionList
import com.jpaver.trianglelist.editmodel.flagOn
import com.jpaver.trianglelist.viewmodel.InputParameter
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.BufferedReader
import kotlin.math.abs

/** つながった図形を直す・離した図形を回す・選んだ控除を消す。画面の操作の後、図・控除・面積が開き直しても同じ。 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-450dpi")
class Paid798ConnectedEditTest {
    // 同期の編集処理だけを実行し、クリックごとの再描画待ちを避ける。
    private fun MainActivity.press(id: Int) { findViewById<android.view.View>(id).performClick() }

    private fun MainActivity.inDeductionMode(block: () -> Unit) {
        press(R.id.fab_deduction)
        block()
        press(R.id.fab_deduction)
    }

    /** 控除の画面で名前と大きさを打ち、図面を触って追加する。b = 0 は円。 */
    private fun MainActivity.addDeduction(name: String, a: Number, b: Number, at: PointXY) = inDeductionMode {
        val before = myDeductionList.size()
        type(R.id.editName1, name); type(R.id.editLengthA1, "$a"); type(R.id.editLengthB1, if (b == 0) "" else "$b")
        touch(at)
        press(R.id.fab_replace)
        assertEquals("控除が足せない (前提)", before + 1, myDeductionList.size())
    }

    private fun pairs(values: List<Any>) = values.indices.flatMap { i ->
        (0 until i).map { j -> (j to values[j]) to (i to values[i]) }
    }

    /** 有効な全行から未確認の2軸の組を最も多く含む行を順に選ぶ。 */
    private fun pairwise(rows: List<List<Any>>): Set<Int> {
        val remaining = rows.indices.associateWith { pairs(rows[it]) }.toMutableMap()
        val missing = remaining.values.flatten().toMutableSet()
        val chosen = mutableSetOf<Int>()
        while (missing.isNotEmpty()) {
            val best = remaining.maxBy { entry -> entry.value.count { it in missing } }
            chosen.add(best.key)
            missing.removeAll(remaining.remove(best.key)!!.toSet())
        }
        check(rows.flatMap(::pairs).toSet() == chosen.flatMap { pairs(rows[it]) }.toSet())
        return chosen
    }

    /** 辺 A を x 軸に取った座標。控除はこの中の場所で図形に付いて動く。 */
    private data class Shape(val number: Int, val corners: List<PointXY>, val area: Double) {
        private val along = (corners[1] - corners[0]).let { it.scale(1 / it.lengthTo(PointXY(0f, 0f)).toDouble()) }
        fun local(p: PointXY) = (p - corners[0]).let { PointXY(it.x * along.x + it.y * along.y, it.y * along.x - it.x * along.y) }
        fun drawing(p: PointXY) = PointXY(corners[0].x + p.x * along.x - p.y * along.y, corners[0].y + p.x * along.y + p.y * along.x)
        val angle get() = Math.toDegrees(kotlin.math.atan2(along.y, along.x))
    }
    private data class Hole(val label: String, val at: PointXY, val flag: PointXY, val turn: Double)
    private data class Picture(val shapes: List<Shape>, val holes: List<Hole>)

    private fun PointXY.scale(k: Double) = PointXY(x * k, y * k)
    private fun figures(act: MainActivity): List<CycleShape> = act.trianglelist.trilist + act.mixedShapes().all.sortedBy { it.mynumber }
    private fun shape(s: CycleShape, k: Double = 1.0) = Shape(s.mynumber, s.vertices().map { it.scale(1 / k) }, s.getArea().toDouble())
    private fun holes(list: DeductionList, k: Float) = list.dedlist_.map { Hole(it.infoStr, it.point.fromView(k), it.pointFlag.fromView(k), it.shapeAngle) }
    private fun picture(act: MainActivity) = Picture(figures(act).map { shape(it) }, holes(act.myDeductionList, act.viewscale))
    private fun onScreen(act: MainActivity): Picture = act.findViewById<MyView>(R.id.my_view).let { v ->
        val k = act.viewscale
        Picture(v.trianglelist.trilist.map { shape(it, k.toDouble()) } + v.mixedShapes.all.sortedBy { it.mynumber }.map { shape(it) }, holes(v.myDeductionList, k))
    }

    private fun near(p: PointXY, q: PointXY) = abs(p.x - q.x) < 0.02 && abs(p.y - q.y) < 0.02
    private fun sameAngle(a: Double, b: Double) = abs(((a - b) % 360 + 540) % 360 - 180) < 0.2

    /** 違いを 1 つ言う。無ければ null。 */
    private fun difference(want: Picture, got: Picture, areas: Boolean = true): String? {
        if (want.shapes.size != got.shapes.size) return "図形が ${got.shapes.size} 個 (正しくは ${want.shapes.size})"
        for ((w, g) in want.shapes.zip(got.shapes)) {
            if (w.corners.size != g.corners.size || !w.corners.zip(g.corners).all { (p, q) -> near(p, q) }) return "${w.number} 番の図形が ${g.corners} (正しくは ${w.corners})"
            if (areas && abs(w.area - g.area) > 0.02) return "${w.number} 番の面積が ${g.area} (正しくは ${w.area})"
        }
        return differentHole(want.holes, got.holes)
    }
    private fun differentHole(want: List<Hole>, got: List<Hole>): String? {
        if (want.size != got.size) return "控除が ${got.size} 個 (正しくは ${want.size})"
        for ((w, g) in want.zip(got))
            if (w.label != g.label || !near(w.at, g.at) || !near(w.flag, g.flag) || !sameAngle(w.turn, g.turn)) return "控除が $g (正しくは $w)"
        return null
    }

    private fun MainActivity.open(csv: String) {
        val parse = MainActivity::class.java.getDeclaredMethod("parseCSV", BufferedReader::class.java, Boolean::class.javaPrimitiveType).apply { isAccessible = true }
        check(parse.invoke(this, csv.reader().buffered(), false) == true) { "開けない\n$csv" }
        setTitles()
    }

    /** 画面・保存して開き直した図・題名の面積が、今の図面と同じか。 */
    private fun settled(act: MainActivity): String? {
        val now = picture(act)
        difference(now, onScreen(act), areas = false)?.let { return "画面: $it" }
        fun title() = Regex("([0-9.]+) m").findAll(act.title).map { it.value }.toList()
        val area = title()
        check(act.flushAutosave())
        act.open(Paid798Screen.autosave.readText(Paid798Screen.sjis))
        difference(now, picture(act))?.let { return "開き直すと: $it" }
        return if (title() == area) null else "開き直すと面積が ${title()} (前は $area)"
    }

    /** 上下ボタンで選ぶ。隣まで進めておいて最後の 1 回だけ押す (1 回ごとに図を置き直すので遅い)。 */
    private fun MainActivity.select(number: Int) {
        fun shown() = findViewById<android.widget.EditText>(R.id.editNumber2).text.toString().toInt()
        if (number <= trianglelist.size() && figures(this).size > 1) {
            trianglelist.changeSelectedNumber(if (number == 1) 2 else number - 1)
            press(if (number == 1) R.id.fab_up else R.id.fab_down)
        }
        check(shown() == number) { "$number 番を選べない (${shown()})" }
    }

    /** 図形ごとに 1 つ、真ん中に置く (四角と円を交互に)。 */
    private fun holesOnAll(act: MainActivity) {
        val k = act.viewscale
        figures(act).forEachIndexed { i, s ->
            val at = s.centroid().let { PointXY(it.x * k, -it.y * k) }
            val box = i % 2 == 0
            act.myDeductionList.add(Deduction(InputParameter("桝${i + 1}", if (box) "Box" else "Circle", i + 1, 0.5f, if (box) 0.3f else 0f, 0f, s.mynumber, 0, at))
                .also { it.flagOn(s, k) })
        }
        act.setDeductionlist()
    }

    private fun report(failures: List<String>, cases: Int) = assertEquals("${failures.size}/$cases 件\n" + failures.take(25).joinToString("\n") + "\n", 0, failures.size)

    /** 行を順に書く。親は行の名前で指す。 */
    private class Rows {
        private val names = mutableListOf<String>()
        val all: List<String> get() = names
        private val body = StringBuilder()
        fun number(name: String) = names.indexOf(name) + 1
        fun triangle(name: String, a: Number, b: Number, c: Number, parent: String?, code: Int) = apply {
            names += name
            body.append("${names.size}, $a, $b, $c, ${parent?.let(::number) ?: -1}, ${if (parent == null) -1 else code}\n")
        }
        /** 延長 4 の台形。 */
        fun trapezoid(name: String, width: Number, parent: String, side: Int, type: Int) = apply {
            names += name
            body.append("Rectangle, ${names.size}, 4.0, $width, 5.0, ${number(parent)}, $side, 1, 0, $type\n")
        }
        val csv get() = Paid798Screen.HEADER + body
    }

    /** 1 番の一方の辺の図形を直す・足すと、1 番のもう一方の辺の図形とその先と控除が付いて動く。 */
    @Test fun changingAChildMovesWhateverIsOnTheOtherSideOfItsParent() {
        val failures = mutableListOf<String>()
        var cases = 0
        start("1, 8.0, 9.0, 10.0, -1, -1\n")
        launched { act ->
            val rowsToRun = pairwise(buildList {
                for (side in 1..2) for (other in listOf("そのまま", "右", "左", "中央", "離す", "離して回す", "台形", "台形の段差"))
                for (operation in listOf("A を長く", "A を短く", "B を直す", "足す")) for (editedFirst in if (operation == "足す") listOf(false) else listOf(true, false))
                for (child in if (operation == "足す") listOf(false) else listOf(false, true)) for (alone in listOf(false, true))
                for (turned in listOf(false, true)) for (holes in listOf(false, true)) {
                add(listOf(side, other, operation, editedFirst, child, alone, turned, holes))
                }
            })
            var index = 0
            for (side in 1..2) for (other in listOf("そのまま", "右", "左", "中央", "離す", "離して回す", "台形", "台形の段差"))
                for (operation in listOf("A を長く", "A を短く", "B を直す", "足す")) for (editedFirst in if (operation == "足す") listOf(false) else listOf(true, false))
                for (child in if (operation == "足す") listOf(false) else listOf(false, true)) for (alone in listOf(false, true))
                for (turned in listOf(false, true)) for (holes in listOf(false, true)) {
                    val case = "${if (side == 1) "B" else "C"} 辺の図形: $operation / もう一方は $other / ${if (editedFirst) "直す方が先" else "直す方が後"}${if (child) " / 先がある" else ""}${if (alone) " / つなぎの無い図形がある" else ""}${if (turned) " / 図面を回した" else ""}${if (holes) " / 控除" else ""}"
                    if (index++ !in rowsToRun) continue
                cases++
                    val length = if (side == 1) 9.0 else 10.0
                    val rows = Rows().triangle("親", 8.0, 9.0, 10.0, null, 0)
                    fun edited() { if (operation != "足す") rows.triangle("直す", length, 7.0, 8.0, "親", side); if (child) rows.triangle("先", 7.0, 6.0, 5.0, "直す", 1) }
                    if (editedFirst) edited()
                    if (alone) rows.triangle("独立", 3.0, 4.0, 5.0, null, 0)
                    val o = 3 - side
                    val edge = if (o == 1) 9.0 else 10.0
                    when (other) {
                        "台形" -> rows.trapezoid("他", edge, "親", o, 0)
                        "台形の段差" -> rows.trapezoid("他", 6.0, "親", o, 1)
                        else -> rows.triangle("他", if (other == "そのまま") edge else 6.0, 7.0, 8.0, "親", when (other) {
                            "そのまま" -> o; "右" -> 1 + 2 * o; "左" -> 2 + 2 * o; "中央" -> 6 + o; else -> 8 + o
                        })
                    }
                    if (other.startsWith("台形")) rows.triangle("他の先", 5.0, 6.0, 6.0, "他", 2) else rows.triangle("他の先", 7.0, 6.0, 5.0, "他", 1)
                    if (!editedFirst) edited()
                    val said = runCatching {
                        act.open(rows.csv)
                        if (turned) { act.select(1); repeat(3) { act.press(R.id.fab_rot_l) } }
                        if (other == "離して回す") { act.select(rows.number("他")); repeat(2) { act.press(R.id.fab_rot_r) } }
                        if (holes) holesOnAll(act)
                        val before = picture(act)
                        if (operation == "足す") {
                            act.typeTriangle(length + 0.4, 7, 8, 1, side)
                        } else {
                            // 台形は一覧の外なので、行の番号とは違う
                            act.select(act.trianglelist.trilist.first { it.parentnumber == 1 && it.connectionSide == side }.mynumber)
                            act.type(R.id.editLengthB1, "")
                            when (operation) {
                                "A を長く" -> act.type(R.id.editLengthA2, "${length + 0.4}")
                                "A を短く" -> act.type(R.id.editLengthA2, "${length - 0.4}")
                                else -> act.type(R.id.editLengthB2, "7.5")
                            }
                        }
                        act.press(R.id.fab_replace)
                        val after = picture(act)
                        val sides = act.trianglelist.getBy(1).let { if (side == 1) it.lengthB_ else it.lengthC_ }
                        val wantSide = when (operation) { "A を短く" -> length - 0.4; "B を直す" -> length; else -> length + 0.4 }
                        check(abs(sides - wantSide) < 0.001) { "親の辺が $sides にならない (前提)" }
                        val slid = if (operation == "足す" && after.shapes.size > act.trianglelist.size()) act.trianglelist.size() else 0
                        val want = if (!holes) emptyList() else before.holes.mapIndexed { i, h ->
                            val was = before.shapes[i]
                            val now = after.shapes[if (slid in 1..was.number) i + 1 else i]
                            h.copy(at = now.drawing(was.local(h.at)), flag = now.drawing(was.local(h.flag)), turn = if (i % 2 == 0) h.turn - (now.angle - was.angle) else h.turn)
                        }
                        differentHole(want, after.holes)?.let { "図形と $it" } ?: settled(act)
                    }.getOrElse { "${it::class.simpleName} ${it.message}" }
                    if (said != null) failures += "$case: $said"
                }
        }
        report(failures, cases)
    }

    /** 直した後の「戻す」で、図形も控除も直す前に戻る。 */
    @Test fun undoBringsBackTheOtherSide() {
        val failures = mutableListOf<String>()
        var cases = 0
        start("1, 8.0, 9.0, 10.0, -1, -1\n")
        launched { act ->
            val rowsToRun = pairwise(buildList {
                for (side in 1..2) for (trapezoid in listOf(false, true)) for (add in listOf(false, true)) {
                add(listOf(side, trapezoid, add))
                }
            })
            var index = 0
            for (side in 1..2) for (trapezoid in listOf(false, true)) for (add in listOf(false, true)) {
                if (index++ !in rowsToRun) continue
                cases++
                val o = 3 - side
                val length = if (side == 1) 9.0 else 10.0
                val rows = Rows().triangle("親", 8.0, 9.0, 10.0, null, 0)
                if (trapezoid) rows.trapezoid("他", 19.0 - length, "親", o, 0) else rows.triangle("他", 19.0 - length, 7.0, 8.0, "親", o)
                if (!add) rows.triangle("直す", length, 7.0, 8.0, "親", side)
                act.open(rows.csv)
                holesOnAll(act)
                val before = picture(act)
                if (add) act.typeTriangle(length + 0.4, 7, 8, 1, side) else {
                    act.select(act.trianglelist.size()); act.type(R.id.editLengthB1, ""); act.type(R.id.editLengthA2, "${length + 0.4}")
                }
                act.press(R.id.fab_replace)
                val case = "${if (side == 1) "B" else "C"} 辺${if (trapezoid) " / もう一方は台形" else ""}${if (add) " / 足す" else ""}"
                if (difference(before, picture(act)) == null) failures += "$case: 直らない (前提)"
                act.press(R.id.fab_undo)
                (difference(before, picture(act)) ?: settled(act))?.let { failures += "$case: 戻すと $it" }
            }
        }
        report(failures, cases)
    }

    /** 離した図形だけを回すと、その図形と先と、乗った控除だけが回る。 */
    @Test fun turningASeparateFigureLeavesWhateverIsNotOnIt() {
        val failures = mutableListOf<String>()
        var cases = 0
        start("1, 8.0, 9.0, 10.0, -1, -1\n")
        launched { act ->
            val rowsToRun = pairwise(buildList {
                for (side in 1..2) for (next in listOf("なし", "そのまま", "段差", "離す", "台形")) for (other in listOf("なし", "そのまま", "段差", "離す", "台形"))
                for (otherFirst in listOf(false, true)) for (alone in listOf(false, true)) for (turned in listOf(false, true)) for (holes in listOf(false, true)) {
                    if (other == "なし" && otherFirst) continue
                    add(listOf(side, next, other, otherFirst, alone, turned, holes))
                }
            })
            var index = 0
            for (side in 1..2) for (next in listOf("なし", "そのまま", "段差", "離す", "台形")) for (other in listOf("なし", "そのまま", "段差", "離す", "台形"))
                for (otherFirst in listOf(false, true)) for (alone in listOf(false, true)) for (turned in listOf(false, true)) for (holes in listOf(false, true)) {
                    if (other == "なし" && otherFirst) continue
                    if (index++ !in rowsToRun) continue
                cases++
                    val case = "${if (side == 1) "B" else "C"} 辺に離した図形 / 先は $next / ほかは $other${if (otherFirst) " (先の番号)" else ""}${if (alone) " / つなぎの無い図形がある" else ""}${if (turned) " / 図面を回した" else ""}${if (holes) " / 控除" else ""}"
                    val rows = Rows().triangle("親", 8.0, 9.0, 10.0, null, 0)
                    val moving = mutableSetOf("離した")
                    fun put(name: String, parent: String, kind: String, s: Int, edge: Double) {
                        when (kind) {
                            "なし" -> return
                            "台形" -> rows.trapezoid(name, edge, parent, s, 0).triangle("$name の先", 5.0, 6.0, 6.0, name, 2)
                            else -> rows.triangle(name, if (kind == "そのまま") edge else 6.0, 7.0, 8.0, parent, when (kind) { "そのまま" -> s; "段差" -> 2 + 2 * s; else -> 8 + s })
                                .triangle("$name の先", 7.0, 6.0, 5.0, name, 1)
                        }
                        if (parent == "離した") moving += listOf(name, "$name の先")
                    }
                    val o = 3 - side
                    fun putOther() = put("ほか", "親", other, o, if (o == 1) 9.0 else 10.0)
                    if (otherFirst) putOther()
                    rows.triangle("離した", 6.0, 7.0, 8.0, "親", 8 + side)
                    if (alone) rows.triangle("独立", 3.0, 4.0, 5.0, null, 0)
                    if (!otherFirst) putOther()
                    put("つぎ", "離した", next, 1, 7.0)
                    val said = runCatching {
                        act.open(rows.csv)
                        if (turned) { act.select(1); repeat(3) { act.press(R.id.fab_rot_l) } }
                        if (holes) holesOnAll(act)
                        // 名前を直して「戻す」先を作る
                        act.select(1); act.type(R.id.editLengthB1, ""); act.type(R.id.editName2, "親"); act.press(R.id.fab_replace)
                        val before = picture(act)
                        // 一覧の三角形の後に、台形とその先が行の順で続く
                        val listed = act.trianglelist.size()
                        val outside = setOf(if (other == "台形") "ほか" else "", if (next == "台形") "つぎ" else "")
                        val order = rows.all.filter { it.removeSuffix(" の先") !in outside } + rows.all.filter { it.removeSuffix(" の先") in outside }
                        check(order.size == before.shapes.size && order.indexOf("離した") < listed) { "$order ${before.shapes.size}" }
                        act.select(order.indexOf("離した") + 1)
                        repeat(2) { act.press(R.id.fab_rot_l) }
                        val origin = PointXY(0f, 0f)
                        val want = Picture(before.shapes.mapIndexed { i, s -> if (order[i] in moving) s.copy(corners = s.corners.map { it.rotate(origin, 10.0) }) else s },
                            before.holes.mapIndexed { i, h -> if (order[i] in moving) h.copy(at = h.at.rotate(origin, 10.0), flag = h.flag.rotate(origin, 10.0), turn = if (i % 2 == 0) h.turn - 10 else h.turn) else h })
                        difference(want, picture(act)) ?: run {
                            act.press(R.id.fab_undo)
                            difference(before, picture(act))?.let { "戻すと $it" }
                        } ?: run {
                            act.select(order.indexOf("離した") + 1)
                            act.press(R.id.fab_rot_l)
                            settled(act)
                        }
                    }.getOrElse { "${it::class.simpleName} ${it.message}" }
                    if (said != null) failures += "$case: $said"
                }
        }
        report(failures, cases)
    }

    /** 選んだ控除が消え、残りは番号だけが詰まる。選んでいなければ最後が消える。「戻す」で全部戻る。 */
    @Test fun deletingADeductionRemovesTheSelectedOne() {
        val failures = mutableListOf<String>()
        var cases = 0
        start("1, 12.0, 12.0, 12.0, -1, -1\n2, 12.0, 9.0, 9.0, 1, 1\n")
        launched { act ->
            val plain = Paid798Screen.autosave.readText(Paid798Screen.sjis)
            val c = act.trianglelist.getBy(1).centroid()
            val rowsToRun = pairwise(buildList {
                for (count in 1..4) for (box in listOf(false, true)) for (sameName in listOf(false, true)) for (way in listOf("本体を触る", "旗を触る", "上下ボタン", "選ばない"))
                for (chosen in if (way == "選ばない") listOf(count) else (1..count).toList()) {
                add(listOf(count, box, sameName, way, chosen))
                }
            })
            var index = 0
            for (count in 1..4) for (box in listOf(false, true)) for (sameName in listOf(false, true)) for (way in listOf("本体を触る", "旗を触る", "上下ボタン", "選ばない"))
                for (chosen in if (way == "選ばない") listOf(count) else (1..count).toList()) {
                    if (index++ !in rowsToRun) continue
                cases++
                    val case = "$count 個のうち $chosen 番${if (box) " (四角)" else ""}${if (sameName) " (同じ名前)" else ""}、$way"
                    val said = runCatching {
                        act.open(plain)
                        for (n in 1..count) act.addDeduction(if (sameName) "桝" else "桝$n", 0.5, if (box) 0.3 else 0, PointXY(c.x + (n - 2.5) * 1.2, c.y))
                        // 旗どうしを離して、触った物が決まるようにする
                        act.myDeductionList.dedlist_.forEach { it.pointFlag = PointXY(it.point.x, it.point.y - 2 * act.viewscale) }
                        act.setDeductionlist()
                        val before = picture(act)
                        val kept = act.myDeductionList.clone().dedlist_.filterIndexed { i, _ -> i != chosen - 1 }
                        fun shown() = act.findViewById<android.widget.EditText>(R.id.editNumber2).text.toString()
                        var result: String? = null
                        act.inDeductionMode {
                            when (way) {
                                "本体を触る", "旗を触る" -> {
                                    act.touch(before.holes[chosen - 1].let { if (way == "旗を触る") it.flag else it.at })
                                    act.setTargetEditText(act.findViewById<MyView>(R.id.my_view).zoomSize)
                                }
                                "上下ボタン" -> repeat(count - chosen) { act.press(R.id.fab_up) }
                            }
                            check(shown() == "$chosen") { "表が ${shown()} 番 (前提)" }
                            repeat(2) { act.press(R.id.fab_minus) }
                            val want = DeductionList().also { list -> kept.forEach { list.add(it.clone().also { d -> d.num = list.size() + 1 }) } }
                            val left = picture(act)
                            result = differentHole(holes(want, act.viewscale), left.holes)
                                ?: differentHole(left.holes, onScreen(act).holes)?.let { "画面: $it" }
                                ?: if (count > 1 && shown() != "${act.myDeductionList.current}") "表が ${shown()} 番、選択は ${act.myDeductionList.current} 番" else null
                            if (result == null && count > 1) {
                                // 消した後に回しても、表に出ていない控除は回らない
                                act.press(R.id.fab_rot_l)
                                picture(act).holes.forEachIndexed { i, h -> if (i + 1 != act.myDeductionList.current && h != left.holes[i]) result = "回すと ${i + 1} 番が回る" }
                            }
                            act.press(R.id.fab_undo)
                            if (result == null) result = differentHole(before.holes, picture(act).holes)?.let { "戻すと $it" }
                            repeat(count - act.myDeductionList.current) { act.press(R.id.fab_down) }
                            repeat(act.myDeductionList.current - chosen) { act.press(R.id.fab_up) }
                            repeat(2) { act.press(R.id.fab_minus) }
                        }
                        result ?: settled(act)
                    }.getOrElse { act.deductionMode = false; "${it::class.simpleName} ${it.message}" }
                    if (said != null) failures += "$case: $said"
                }
        }
        report(failures, cases)
    }

    /** 図形の外に置いた・移した控除は、旗がそばに出る。画面・保存・DXF のどれでも。 */
    @Test fun aDeductionOutsideTheFiguresKeepsItsFlagBesideIt() {
        val failures = mutableListOf<String>()
        var cases = 0
        PreferenceManager.getDefaultSharedPreferences(Paid798Screen.context).edit().putBoolean("experimental_features", true).commit()
        start("1, 8.0, 9.0, 10.0, -1, -1\n")
        launched { act ->
            val rowsToRun = pairwise(buildList {
                for (trapezoid in listOf(false, true)) for (box in listOf(false, true)) for (way in listOf("外に足す", "外へ移す", "移して名前を直す"))
                for (at in listOf(-15.0, 0.4, 15.0).let { all -> all.flatMap { x -> all.map { PointXY(x, it) } } }) {
                add(listOf(trapezoid, box, way, at.x, at.y))
                }
            })
            var index = 0
            for (trapezoid in listOf(false, true)) for (box in listOf(false, true)) for (way in listOf("外に足す", "外へ移す", "移して名前を直す"))
                for (at in listOf(-15.0, 0.4, 15.0).let { all -> all.flatMap { x -> all.map { PointXY(x, it) } } }) {
                    if (index++ !in rowsToRun) continue
                cases++
                    val case = "${if (trapezoid) "台形もある" else "三角形だけ"} / ${if (box) "四角" else "円"} / $way / $at"
                    val said = runCatching {
                        act.open(Rows().triangle("親", 8.0, 9.0, 10.0, null, 0).also { if (trapezoid) it.trapezoid("他", 9.0, "親", 1, 0) }.csv)
                        if (figures(act).any { it.containsPoint(at) }) return@runCatching null
                        val height = if (box) 0.5 else 0
                        if (way == "外に足す") act.addDeduction("桝", 0.6, height, at) else {
                            act.addDeduction("桝", 0.6, height, figures(act).last().centroid())
                            act.inDeductionMode {
                                act.touch(at); act.type(R.id.editLengthA1, ""); act.press(R.id.fab_replace)
                                if (way == "移して名前を直す") { act.findViewById<MyView>(R.id.my_view).resetPointToZero(); act.type(R.id.editName2, "直した桝"); act.press(R.id.fab_replace) }
                            }
                        }
                        val hole = picture(act).holes.single()
                        val reach = hole.flag.lengthTo(hole.at).toDouble()
                        // DXF・PDF の引き出し線。円の半径に対する長さで比べる
                        val mixed = act.mixedShapes()
                        val prims = PaperLayout.compute("k", DxfFileWriter(act.trianglelist.clone()).apply {
                            traps_ = mixed.rectangles; trapTris_ = mixed.triangles; dedlist_ = act.myDeductionList.clone(); viewscale_ = act.viewscale
                            setNames("工事", "路線", "業者", "1")
                        }).paperSheets.flatMap { it.parts }.flatMap { it.prims }
                        val drawn = prims.filterIsInstance<DrawPrim.Circle>().filter { it.color == 1 }.flatMap { c ->
                            prims.filterIsInstance<DrawPrim.Line>().filter { it.color == 1 && it.p1.lengthTo(c.center) < 1e-3 * c.size }.map { it.p1.lengthTo(it.p2) / c.size * 0.3 }
                        }
                        when {
                            !near(hole.at, at) -> "控除が ${hole.at}"
                            reach < 0.3 || reach > 2 -> "旗が控除から ${"%.2f".format(reach)} m (${hole.flag})"
                            !box && drawn.none { abs(it - reach) < 0.05 } -> "図面の引き出し線が $drawn m (正しくは $reach)"
                            else -> settled(act)
                        }
                    }.getOrElse { act.deductionMode = false; "${it::class.simpleName} ${it.message}" }
                    if (said != null) failures += "$case: $said"
                }
        }
        report(failures, cases)
    }
}
