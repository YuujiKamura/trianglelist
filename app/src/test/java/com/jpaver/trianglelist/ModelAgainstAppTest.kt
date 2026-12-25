package com.jpaver.trianglelist

import android.widget.Spinner
import android.widget.TextView
import androidx.preference.PreferenceManager
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.trilib.PointXY
import com.jpaver.trianglelist.Paid798Screen.inDeductionMode
import com.jpaver.trianglelist.Paid798Screen.press
import com.jpaver.trianglelist.Paid798Screen.see
import com.jpaver.trianglelist.Paid798Screen.start
import com.jpaver.trianglelist.Paid798Screen.touch
import com.jpaver.trianglelist.Paid798Screen.type
import com.jpaver.trianglelist.datamanager.CsvCodec
import com.jpaver.trianglelist.datamanager.MixedEdit
import com.jpaver.trianglelist.datamanager.MixedShapes
import com.jpaver.trianglelist.datamanager.XlsxWriter
import com.jpaver.trianglelist.drawing.Drawing
import com.jpaver.trianglelist.drawing.DrawingFile
import com.jpaver.trianglelist.drawing.Edit
import com.jpaver.trianglelist.drawing.EditResult
import com.jpaver.trianglelist.drawing.Hole
import com.jpaver.trianglelist.drawing.ItemId
import com.jpaver.trianglelist.drawing.Joint
import com.jpaver.trianglelist.drawing.Point
import com.jpaver.trianglelist.drawing.Shape
import com.jpaver.trianglelist.drawing.edit
import com.jpaver.trianglelist.drawing.solve
import com.jpaver.trianglelist.editmodel.ConnCode
import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs
import kotlin.random.Random

/** 図形 3 つと、その 1 つずつに控除。2 番のつなぎ方が [code]。 */
private fun base(code: Int, trapezoid: Boolean): String {
    val a = if (code == 1 || code == 2) 5f else 4f
    val figures = "1,6.0,5.0,5.0,-1,-1,A\n" + if (trapezoid) "Rectangle,2,6.0,5.0,4.0,1,$code,1,0,0,B\n3,4.0,5.0,4.5,2,2,C\n" else "2,$a,6.0,5.0,1,$code,B\n3,6.0,5.0,5.5,2,1,C\n"
    val doc = CsvCodec.parse(figures)
    val shapes = CsvCodec.buildMixed(doc, CsvCodec.build(doc)).let { m -> (1..m.size()).map { m.get(it) } }
    return figures + shapes.mapIndexed { i, s ->
        val c = s.centroid()
        if (i == 0) "Deduction,1,人孔,0.6,0.0,1,Circle,0.0,${c.x},${c.y},${c.x + 3},${c.y + 1},0.0\n"
        else "Deduction,${i + 1},桝,0.8,0.5,${i + 1},Box,0.0,${c.x},${c.y},${c.x + 3},${c.y + 1},20.0\n"
    }.joinToString("")
}

/**
 * 同じ手順を、今の画面 (打つ・押す・触る) と新しい入口 (edit) の両方へ流し、できた CSV の図形・面積・控除が同じかを見る (ADR 0013 の移し方 2)。
 * わざと変えた所は [loosened] に書く。
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-450dpi")
class ModelAgainstAppTest {
    /** 画面の番号で書いた 1 手。[code] は表の接続の選択 (1..10 と D)。 */
    private sealed interface Move {
        data class Triangle(val a: Float, val b: Float, val c: Float, val parent: Int, val code: Int, val name: String = "") : Move
        data class Trapezoid(val near: Float, val length: Float, val far: Float, val parent: Int, val code: Int, val name: String = "") : Move
        /** 選んだ図形の表の 3 つの長さ (台形は 幅・延長・終点側の幅)。親とつなぎ方も変えられる。 */
        data class Change(val number: Int, val a: Float, val b: Float, val c: Float, val name: String, val parent: Int? = null, val code: Int? = null) : Move
        data class Remove(val number: Int) : Move
        data class Swap(val number: Int) : Move
        data class NextPlace(val number: Int) : Move
        data class TurnAll(val steps: Int) : Move
        data class TurnPart(val number: Int, val steps: Int) : Move
        data class Hole(val name: String, val a: Float, val b: Float, val on: Int) : Move
        data class ChangeHole(val number: Int, val name: String, val a: Float, val b: Float) : Move
        data class RemoveHole(val number: Int) : Move
        data class Flag(val number: Int, val dx: Double, val dy: Double) : Move
        data class Undo(val steps: Int = 1) : Move
        data class Reopen(val dummy: Int = 0) : Move
    }

    // ---- 新しい入口 ----

    private fun Drawing.numbered(n: Int): ItemId? = solve(this).let { s -> figures.firstOrNull { s.numberOf(it.id) == n }?.id }
    private fun Drawing.edgeLength(id: ItemId, side: Int) = solve(this).shapes.getValue(id).getLine(side).length.toFloat()
    private fun Drawing.listed(id: ItemId): Boolean {
        var f = figures.firstOrNull { it.id == id }
        while (f != null) { if (f.isTrapezoid) return false; val up = f.joint?.parent; f = figures.firstOrNull { it.id == up } }
        return true
    }

    private fun Drawing.joint(parent: Int, code: Int, a: Float): Joint? {
        if (code == 0 || parent < 1) return null
        val id = numbered(parent) ?: return Joint(ItemId(9999), 1)
        val side = MixedEdit.sideOf(code)
        if (code in 3..10) return ConnCode.toConnParam(code, a)!!.let {
            // 台形の先の三角形は旧アプリの寄せ 0/2 が逆。新モデルの契約 (0 左 2 右) に合わせて読み替える
            val place = if (listed(id)) it.lcr else { if (it.lcr != 1) flippedPlace++; 2 - it.lcr }
            Joint(id, it.side, Joint.Fit.values()[it.type], place)
        }
        // 台形が絡む時、画面は長さが違えば段差にして真ん中でそろえる
        val shapes = solve(this).shapes
        if (side in 1 until shapes.getValue(id).sideCount && abs(edgeLength(id, side) - a) >= 0.006f) return Joint(id, side, Joint.Fit.Stepped, 1)
        return Joint(id, side)
    }

    private fun Drawing.point(on: Int): Point = solve(this).shapes.getValue(numbered(on)!!).centroid().let { Point(it.x, it.y) }

    private fun toEdit(d: Drawing, m: Move): Edit = when (m) {
        is Move.Triangle -> Edit.AddFigure(Shape.Triangle(m.a, m.b, m.c), m.name, d.joint(m.parent, m.code, m.a))
        is Move.Trapezoid -> {
            val parent = d.numbered(m.parent)?.let { id -> d.shapeOf(id) }
            Edit.AddFigure(Shape.Trapezoid(m.near, m.far, m.length, (parent as? Shape.Trapezoid)?.align ?: 1), m.name, d.joint(m.parent, m.code, m.near))
        }
        is Move.Change -> {
            val f = d.figures.first { it.id == d.numbered(m.number) }
            val shape = when (val s = d.shapeOf(f.id)!!) { is Shape.Triangle -> Shape.Triangle(m.a, m.b, m.c); is Shape.Trapezoid -> s.copy(near = m.a, length = m.b, far = m.c) }
            Edit.ChangeFigure(f.id, shape, m.name, if (m.code == null) f.joint else d.joint(m.parent!!, m.code, m.a))
        }
        is Move.Remove -> Edit.RemoveFigure(d.numbered(m.number)!!)
        is Move.Swap -> Edit.SwapWidthAndLength(d.numbered(m.number)!!)
        is Move.NextPlace -> Edit.NextPlace(d.numbered(m.number)!!)
        is Move.TurnAll -> Edit.TurnAll(5f * m.steps)
        is Move.TurnPart -> Edit.TurnPart(d.numbered(m.number)!!, 5f * m.steps)
        is Move.Hole -> Edit.AddDeduction(m.name, hole(m.a, m.b), d.point(m.on))
        is Move.ChangeHole -> Edit.ChangeDeduction(d.deductions[m.number - 1].id, m.name, hole(m.a, m.b))
        is Move.RemoveHole -> Edit.RemoveDeduction(d.deductions[m.number - 1].id)
        is Move.Flag -> Edit.MoveFlag(d.deductions[m.number - 1].id, solve(d).deductions.get(m.number).pointFlag.let { Point(it.x + m.dx, -it.y + m.dy) })
        is Move.Undo, is Move.Reopen -> error("$m")
    }

    private fun hole(a: Float, b: Float) = if (b == 0f) Hole.Circle(a) else Hole.Box(a, b)

    // ---- 今の画面 ----

    private fun MainActivity.shown(id: Int) = findViewById<TextView>(id).text.toString()

    /** 上下ボタンで、表の 2 行目を [number] 番にする。 */
    private fun MainActivity.select(number: Int) {
        repeat(60) {
            val now = shown(R.id.editNumber2).toIntOrNull() ?: 0
            if (now == number) return
            press(if (now > number) R.id.fab_up else R.id.fab_down)
        }
        error("$number 番を選べない (${shown(R.id.editNumber2)})")
    }

    private fun text(v: Float) = if (v == 0f) "" else "$v"

    private fun MainActivity.clearTop() { for (id in listOf(R.id.editName1, R.id.editLengthA1, R.id.editLengthB1, R.id.editLengthC1)) type(id, "") }

    private fun MainActivity.addRow(name: String, a: Float, b: Float, c: Float, parent: Int, code: Int, trapezoid: Boolean) {
        if (trapezoid || !mixedShapes().isEmpty) select(parent)
        val isTrapezoid = shown(R.id.TV_NUM) == getString(R.string.editor_trapezoid)
        if (isTrapezoid != trapezoid) press(R.id.TV_B)
        type(R.id.editName1, name); type(R.id.editLengthA1, text(a)); type(R.id.editLengthB1, text(b)); type(R.id.editLengthC1, text(c))
        type(R.id.editParentNumber1, "$parent")
        findViewById<Spinner>(R.id.editParentConnect1).setSelection(code)
        press(R.id.fab_replace)
    }

    private fun MainActivity.play(m: Move) {
        when (m) {
            is Move.Triangle -> addRow(m.name, m.a, m.b, m.c, m.parent, m.code, trapezoid = false)
            is Move.Trapezoid -> addRow(m.name, m.near, m.length, m.far, m.parent, m.code, trapezoid = true)
            is Move.Change -> {
                select(m.number); clearTop()
                type(R.id.editName2, m.name); type(R.id.editLengthA2, text(m.a)); type(R.id.editLengthB2, text(m.b)); type(R.id.editLengthC2, text(m.c))
                if (m.code != null) { type(R.id.editParentNumber2, "${m.parent}"); findViewById<Spinner>(R.id.editParentConnect2).setSelection(m.code) }
                press(R.id.fab_replace)
            }
            is Move.Remove -> { select(m.number); if (m.number <= trianglelist.size()) trianglelist.lastTapNumber = m.number; repeat(2) { press(R.id.fab_minus) } }
            is Move.Swap -> { select(m.number); press(R.id.TV_A) }
            is Move.NextPlace -> { select(m.number); trianglelist.lastTapNumber = m.number; press(R.id.fab_nijyuualign) }
            is Move.TurnAll -> { trianglelist.lastTapNumber = 1; repeat(abs(m.steps)) { press(if (m.steps > 0) R.id.fab_rot_l else R.id.fab_rot_r) } }
            is Move.TurnPart -> { trianglelist.lastTapNumber = m.number; repeat(abs(m.steps)) { press(if (m.steps > 0) R.id.fab_rot_l else R.id.fab_rot_r) } }
            is Move.Hole -> inDeductionMode {
                val shape = (trianglelist.trilist + mixedShapes().all).first { it.mynumber == m.on }
                type(R.id.editName1, m.name); type(R.id.editLengthA1, text(m.a)); type(R.id.editLengthB1, text(m.b)); touch(shape.centroid()); press(R.id.fab_replace)
            }
            is Move.ChangeHole -> inDeductionMode {
                select(m.number)
                touch(myDeductionList.get(m.number).point.let { PointXY(it.x / k, -it.y / k) })
                type(R.id.editLengthA1, ""); type(R.id.editName2, m.name); type(R.id.editLengthA2, text(m.a)); type(R.id.editLengthB2, text(m.b)); press(R.id.fab_replace)
            }
            is Move.RemoveHole -> inDeductionMode { select(m.number); repeat(2) { press(R.id.fab_minus) } }
            is Move.Flag -> inDeductionMode {
                select(m.number)
                touch(myDeductionList.get(m.number).pointFlag.let { PointXY(it.x / k + m.dx, -it.y / k + m.dy) }); press(R.id.fab_flag)
            }
            is Move.Undo -> repeat(m.steps) { press(R.id.fab_undo) }
            is Move.Reopen -> error("$m")
        }
    }

    private val MainActivity.k: Float get() = with(Paid798Screen) { viewscale }

    // ---- 比べる ----

    /** CSV を今の読み方で開いた姿。 */
    private class Seen(csv: String) {
        private val doc = CsvCodec.parse(csv)
        private val list = CsvCodec.build(doc)
        private val all = CsvCodec.buildMixed(doc, list).let { m -> (1..m.size()).map { m.get(it) } }
        val names = all.map { it.name }
        val corners = all.map { s -> s.vertices().map { it.x to it.y } }
        val figureArea = list.getArea().toDouble() + MixedShapes.of(doc, list).area()
        val holes = CsvCodec.buildDeductions(doc).dedlist_.toList()
        val holeArea = holes.sumOf { it.getArea().toDouble() }
        /** 控除の位置と旗を、置いた図形の角からの距離で。 */
        val rows get() = doc.figureRows.map { it.chunks.take(20) }
    }

    private fun moved(a: List<Pair<Double, Double>>, b: List<Pair<Double, Double>>) =
        if (a.size != b.size) Double.MAX_VALUE else a.zip(b).maxOfOrNull { (p, q) -> maxOf(abs(p.first - q.first), abs(p.second - q.second)) } ?: 0.0

    /** [loose] は、位置・旗・向きが違ってよい控除の番号。 */
    private fun differences(app: String, model: String, loose: Set<Int>): List<String> = buildList {
        val (a, m) = Seen(app) to Seen(model)
        if (a.corners.size != m.corners.size) add("図形の数 今 ${a.corners.size} 新 ${m.corners.size}")
        else for (i in a.corners.indices) moved(a.corners[i], m.corners[i]).let { if (it > 0.02) add("${i + 1} つ目の図形が ${"%.2f".format(it)} m 違う 今 ${a.rows[i]} 新 ${m.rows[i]}") }
        if (a.names != m.names) add("名前 今 ${a.names} 新 ${m.names}")
        if (abs(a.figureArea - m.figureArea) > 0.011) add("図形の面積 今 ${a.figureArea} 新 ${m.figureArea}")
        if (a.holes.size != m.holes.size) add("控除の数 今 ${a.holes.size} 新 ${m.holes.size}")
        else for ((x, y) in a.holes.zip(m.holes)) {
            if (x.name != y.name || x.type != y.type || x.lengthX != y.lengthX || x.lengthY != y.lengthY) add("控除 今 $x 新 $y")
            if (x.num in loose) continue
            if (x.point.lengthTo(y.point) > 0.02) add("控除 ${x.num} の位置が ${"%.2f".format(x.point.lengthTo(y.point))} m 違う 今 ${x.point} 新 ${y.point}")
            if (x.pointFlag.lengthTo(y.pointFlag) > 0.02) add("控除 ${x.num} の旗が ${"%.2f".format(x.pointFlag.lengthTo(y.pointFlag))} m 違う 今 ${x.pointFlag} 新 ${y.pointFlag}")
            if (x.type == "Box" && abs(((x.shapeAngle - y.shapeAngle) % 180 + 270) % 180 - 90) > 0.1) add("控除 ${x.num} の向き 今 ${x.shapeAngle} 新 ${y.shapeAngle}")
        }
        if (abs(a.holeArea - m.holeArea) > 0.011) add("控除の面積 今 ${a.holeArea} 新 ${m.holeArea}")
    }

    private fun saved() = Paid798Screen.autosave.readText(Paid798Screen.sjis)
    private fun written(d: Drawing) = CsvCodec.serialize(DrawingFile.write(d))

    /** 1 つの手順を両方へ流す。違いが出たら、そこで止めて返す。 */
    private fun run(body: String, moves: List<Move>): Pair<Int, List<String>>? {
        start(body)
        PreferenceManager.getDefaultSharedPreferences(Paid798Screen.context).edit().putBoolean("experimental_features", true).commit()
        var d = DrawingFile.read(CsvCodec.parse(Paid798Screen.HEADER + body))
        val past = ArrayDeque<Drawing>()
        val loose = mutableSetOf<Int>()
        var s = ActivityScenario.launch(MainActivity::class.java)
        try {
            for ((i, m) in moves.withIndex()) {
                var refused: String? = null
                when (m) {
                    is Move.Reopen -> { s.see { check(it.flushAutosave()) }; s.close(); s = ActivityScenario.launch(MainActivity::class.java); d = DrawingFile.read(CsvCodec.parse(written(d))) }
                    is Move.Undo -> { s.see { it.play(m) }; repeat(m.steps) { past.removeLastOrNull()?.let { p -> d = p } } }
                    else -> {
                        val e = toEdit(d, m)
                        s.see { it.play(m) }
                        when (val r = edit(d, e)) { is EditResult.Done -> { past += d; loose += loosened(m, d, r.drawing); d = r.drawing }; is EditResult.Refused -> refused = "${r.reason}" }
                    }
                }
                s.see { it.flushAutosave() }
                val wrong = differences(saved(), written(d), loose).filterNot { m is Move.RemoveHole && m.number <= d.deductions.size && it.startsWith("控除") && !it.startsWith("控除の数") }
                moved += loose.size
                if (wrong.isNotEmpty()) return i to (listOfNotNull(refused?.let { "新は断った ($it)" }) + wrong)
            }
        } finally { s.close() }
        return null
    }

    private fun movesFor(code: Int, trapezoid: Boolean): Map<String, List<Move>> {
        val a = if (code == 1 || code == 2) 5f else 4f
        val second = if (trapezoid) Move.Change(2, 5f, 6f, 4f, "B") else Move.Change(2, a, 6f, 5f, "B")
        val all = linkedMapOf<String, List<Move>>(
            "三角形を足す" to listOf(Move.Triangle(5f, 4f, 4f, 3, 1, "D")),
            "二重断面の三角形を足す" to listOf(Move.Triangle(3f, 4f, 4f, 3, 7, "D")),
            "離した三角形を足す" to listOf(Move.Triangle(3f, 4f, 4f, 3, 9, "D")),
            "台形を足す" to listOf(Move.Trapezoid(5f, 7f, 4f, 3, 1, "D")),
            "段差の台形を足す" to listOf(Move.Trapezoid(3f, 7f, 4f, 3, 1, "D")),
            "2 番の名前だけ直す" to listOf(second.copy(name = "直した")),
            "1 番の B を直す" to listOf(Move.Change(1, 6f, 5.5f, 5f, "A")),
            "1 番の C を直す" to listOf(Move.Change(1, 6f, 5f, 5.5f, "A")),
            "1 番の A を直す" to listOf(Move.Change(1, 6.5f, 5f, 5f, "A")),
            "2 番の C を直す" to listOf(second.copy(c = second.c + 0.5f)),
            "2 番の B を直す" to listOf(second.copy(b = second.b + 0.5f)),
            "3 番を消す" to listOf(Move.Remove(3)),
            "2 番を消す" to listOf(Move.Remove(2)),
            "3 番を消して戻す" to listOf(Move.Remove(3), Move.Undo()),
            "全体を回す" to listOf(Move.TurnAll(4)),
            "全体を回して開き直す" to listOf(Move.TurnAll(-5), Move.Reopen()),
            "全体を回して三角形を足す" to listOf(Move.TurnAll(7), Move.Triangle(5f, 4f, 4f, 3, 1)),
            "全体を回して 1 番を直す" to listOf(Move.TurnAll(7), Move.Change(1, 6f, 5f, 5.5f, "A")),
            "円を足す" to listOf(Move.Hole("人孔", 0.7f, 0f, 3)),
            "四角を足す" to listOf(Move.Hole("枡", 0.7f, 0.4f, 2)),
            "全体を回して四角を足す" to listOf(Move.TurnAll(3), Move.Hole("枡", 0.7f, 0.4f, 1)),
            "控除を直す" to listOf(Move.ChangeHole(1, "直した", 0.9f, 0f)),
            "四角の控除を直す" to listOf(Move.ChangeHole(2, "直した", 0.9f, 0.6f)),
            "最後の控除を消す" to listOf(Move.RemoveHole(3)),
            "最初の控除を消す" to listOf(Move.RemoveHole(1)),
            "控除を消して戻す" to listOf(Move.RemoveHole(3), Move.Undo()),
            "旗を動かす" to listOf(Move.Flag(2, 1.0, -0.5)),
            "旗を動かして開き直す" to listOf(Move.Flag(1, 1.0, -0.5), Move.Reopen()),
            "開き直す" to listOf(Move.Reopen()),
        )
        if (trapezoid) all["幅と延長を入れ替える"] = listOf(second.copy(c = 5f).let { Move.Change(2, 5f, 6f, 5f, "B") }, Move.Swap(2))
        else {
            all["つなぐ辺を変える"] = listOf(second.copy(a = 5f, parent = 1, code = if (code == 1) 2 else 1))
            all["二重断面に変える"] = listOf(second.copy(a = 4f, parent = 1, code = 4))
            if (code in 3..8) all["寄せを送る"] = listOf(Move.NextPlace(2))
            if (code >= 9) { all["離した図形を回す"] = listOf(Move.TurnPart(2, 3)); all["離した図形を回して開き直す"] = listOf(Move.TurnPart(2, 3), Move.Reopen()); all["離した図形を回して戻す"] = listOf(Move.Change(2, a, 6f, 5.2f, "B"), Move.TurnPart(2, 3), Move.TurnPart(2, -3)) }
        }
        return all
    }

    /** わざと違えた控除に当たった数。0 なら、緩めた所が空振りしている。 */
    private var moved = 0
    private var flippedPlace = 0
    private var autoFlagMoved = 0

    /**
     * わざと変えた所。今の画面と違って正しい (ADR 0013)。返すのは、この手の後から位置・旗・向きを比べない控除の番号。
     * - 図形を直す・つなぎ替える・寄せを送ると、付いた控除も一緒に動く。今の画面では、図面の元の場所に残る。
     * - 控除を直しても、手で動かした旗と四角の向きは残る。今の画面では、自動の場所と辺の向きに戻る。
     * - 自動の旗の控除がある三角形に子図形を足す・消すと、空いた辺の変化に合わせて自動の旗も動く。今の画面では元の座標のまま。
     * ほかに、選んだ控除を消せる (今の画面は、どれを選んでも最後の控除を消す)。[run] で、数だけを比べる。
     */
    private fun loosened(m: Move, was: Drawing, now: Drawing): Set<Int> = when (m) {
        is Move.Change, is Move.NextPlace -> {
            val (a, b) = solve(was).deductions to solve(now).deductions
            (1..a.size()).filter { a.get(it).point.lengthTo(b.get(it).point) > 0.001 || a.get(it).pointFlag.lengthTo(b.get(it).pointFlag) > 0.001 }.toSet()
        }
        is Move.Triangle, is Move.Trapezoid, is Move.Remove -> {
            val (a, b) = solve(was).deductions to solve(now).deductions
            (1..a.size()).filter { was.deductions[it - 1].seat.flag == null && a.get(it).pointFlag.lengthTo(b.get(it).pointFlag) > 0.001 }.toSet().also { autoFlagMoved += it.size }
        }
        is Move.ChangeHole -> setOf(m.number)
        else -> emptySet()
    }

    private fun report(file: String, rows: List<String>) = File("build/reports/$file").apply { parentFile?.mkdirs() }.writeText(rows.joinToString("\n"))

    @Test
    fun everyOperationOnTheScreenMatchesTheModel() {
        val rows = mutableListOf<String>()
        var cases = 0
        val failures = linkedMapOf<String, MutableList<String>>()
        for ((code, trapezoid) in (1..10).map { it to false } + (1..2).map { it to true }) for ((name, moves) in movesFor(code, trapezoid)) {
            cases++
            val wrong = try { run(base(code, trapezoid), moves)?.let { (i, w) -> "${i + 1} 手目 ${moves[i]}: ${w.joinToString(" / ")}" } } catch (e: Throwable) { "例外 $e ${e.stackTrace.take(2)}" }
            rows += "$name\t${if (trapezoid) "台形" else "三角形"} $code\t${wrong ?: "同じ"}"
            if (wrong != null) failures.getOrPut(name) { mutableListOf() } += "${if (trapezoid) "台形" else "三角形"} $code: $wrong"
        }
        report("model-against-app.tsv", rows)
        println("$cases 通り、控除がわざと違う所 $moved、台形先 place 反転 $flippedPlace、自動旗追従 $autoFlagMoved")
        assertEquals("$cases 通り中\n" + failures.entries.joinToString("\n") { (n, w) -> "【$n ${w.size} 件】 ${w.first().take(700)}" } + "\n", 0, failures.size)
    }

    /** 比べる前提: 画面の操作が本当に効いている (押し損ねると、何もしない同士で一致してしまう)。 */
    @Test
    fun everyMoveChangesTheDrawingOnTheScreen() {
        val silent = mutableListOf<String>()
        for ((code, trapezoid) in listOf(1 to false, 3 to false, 9 to false, 1 to true)) for ((name, moves) in movesFor(code, trapezoid)) {
            start(base(code, trapezoid))
            PreferenceManager.getDefaultSharedPreferences(Paid798Screen.context).edit().putBoolean("experimental_features", true).commit()
            ActivityScenario.launch(MainActivity::class.java).use { s ->
                var before = s.see { it.flushAutosave(); saved() }
                for ((i, m) in moves.withIndex()) if (m !is Move.Reopen) {
                    val after = try { s.see { it.play(m); it.flushAutosave(); saved() } } catch (e: Throwable) { silent += "$name $code $trapezoid ${i + 1} 手目 $m: $e"; break }
                    if (after == before) silent += "$name $code $trapezoid ${i + 1} 手目 $m"
                    before = after
                }
            }
        }
        // 今の画面では、途中の図形は消せない (新しい入口では消せる)
        assertEquals("", silent.filter { !it.startsWith("2 番を消す") }.joinToString("\n"))
    }

    /** 乱数の手順。足す・直す・消す・回す・控除を続けても同じ。 */
    @Test
    fun longRunsOnTheScreenMatchTheModel() {
        val failures = mutableListOf<String>()
        val runs = 40
        for (seed in 1..runs) {
            val body = base(1 + seed % 2, trapezoid = seed % 3 == 0)
            val moves = randomMoves(body, Random(seed), 12)
            fun wrong(m: List<Move>) = try { run(body, m)?.let { (i, w) -> i to w.joinToString(" / ") } } catch (e: Throwable) { m.size - 1 to "例外 $e ${e.stackTrace.take(2)}" }
            wrong(moves)?.let { (i, w) -> failures += "種 $seed ${i + 1} 手目まで\n    ${moves.take(i + 1).joinToString("\n    ")}\n  → ${w.take(700)}" }
        }
        report("model-against-app-long.txt", failures)
        println("$runs 本、控除がわざと違う所 $moved、台形先 place 反転 $flippedPlace、自動旗追従 $autoFlagMoved")
        assertEquals("$runs 本中 ${failures.size}\n" + failures.sortedBy { it.length }.take(8).joinToString("\n") + "\n", 0, failures.size)
    }

    /** 新しい入口で先に流して、番号と空いている辺を見ながら作る。 */
    private fun randomMoves(body: String, r: Random, length: Int): List<Move> {
        var d = DrawingFile.read(CsvCodec.parse(Paid798Screen.HEADER + body))
        val moves = mutableListOf<Move>()
        while (moves.size < length) {
            val solved = solve(d)
            fun len() = 4f + r.nextInt(0, 30) / 10f
            fun number(id: ItemId) = solved.numberOf(id)!!
            val used = d.figures.mapNotNull { f -> f.joint?.let { it.parent to it.side } }.toSet()
            val free = d.figures.filter { d.shapeOf(it.id) is Shape.Triangle && number(it.id) <= solved.triangles.size() }.flatMap { p -> listOf(1, 2).map { p.id to it } }.filter { it !in used }
            val leaf = d.figures.last { f -> d.figures.none { it.joint?.parent == f.id } }
            val m: Move = when (r.nextInt(12)) {
                0, 1, 2 -> {
                    val (id, side) = free.randomOrNull(r) ?: continue
                    val code = (if (side == 1) listOf(1, 1, 3, 4, 7, 9) else listOf(2, 2, 5, 6, 8, 10)).random(r)
                    Move.Triangle(if (code <= 2) d.edgeLength(id, side) else len(), len(), len(), number(id), code)
                }
                3 -> (free.randomOrNull(r) ?: continue).let { (id, side) -> Move.Trapezoid(d.edgeLength(id, side), 7f, len(), number(id), side) }
                4, 5 -> (d.figures.filter { d.shapeOf(it.id) is Shape.Triangle && number(it.id) <= solved.triangles.size() }.randomOrNull(r) ?: continue).let { f ->
                    val s = d.shapeOf(f.id) as Shape.Triangle
                    Move.Change(number(f.id), s.a, len(), len(), f.name)
                }
                6 -> if (d.figures.size < 3 || leaf != d.figures.last()) continue else Move.Remove(number(leaf.id))
                7 -> Move.TurnAll(listOf(1, 3, -4).random(r))
                8, 9 -> Move.Hole("桝", 0.5f, listOf(0f, 0.4f).random(r), number(d.figures.random(r).id))
                10 -> if (d.deductions.isEmpty()) continue else r.nextInt(1, d.deductions.size + 1).let { n -> Move.ChangeHole(n, "直$n", 0.3f, if (d.deductions[n - 1].hole is Hole.Box) 0.6f else 0f) }
                else -> Move.Reopen()
            }
            if (m is Move.Reopen) { moves += m; continue }
            val next = (edit(d, toEdit(d, m)) as? EditResult.Done)?.drawing ?: continue // 閉じない三角形など
            d = next; moves += m
        }
        return moves
    }
}

/** Robolectric の中では XLSX を書けない (古い commons-compress が先に読まれる) ので、画面を使わないこれだけ分ける。 */
class ModelWorkbookTest {
    /** 計算書 (XLSX) の合計が solve の合計と同じ。 */
    @Test
    fun theWorkbookTotalIsTheSolvedTotal() {
        val failures = mutableListOf<String>()
        for ((code, trapezoid) in (1..10).map { it to false } + (1..2).map { it to true }) {
            val solved = solve(DrawingFile.read(CsvCodec.parse(Paid798Screen.HEADER + base(code, trapezoid))))
            val out = ByteArrayOutputStream()
            XlsxWriter().write(out, solved.triangles, solved.deductions, "中央橋", solved.mixed)
            val total = XSSFWorkbook(out.toByteArray().inputStream()).use { wb ->
                wb.creationHelper.createFormulaEvaluator().evaluateAll()
                wb.getSheetAt(0).map { row -> row.map { c -> if (c.cellType == CellType.STRING) c.stringCellValue else c.numericCellValue } }.last { "${it.first()}".startsWith("合計") }.last() as Double
            }
            if (abs(total - solved.area) > 0.0051) failures += "$code $trapezoid 計算書 $total solve ${solved.area}"
        }
        assertEquals(failures.joinToString("\n"), 0, failures.size)
    }
}
