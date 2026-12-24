package com.jpaver.trianglelist.editmodel

import com.example.trilib.PointXY
import com.jpaver.trianglelist.datamanager.CsvCodec
import com.jpaver.trianglelist.viewmodel.InputParameter
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals

/** 控除の形は type だけが正。どの操作の後でも、計算書に書く形の名前と式の番号は type と同じ形を指す。 */
class DeductionShapeTest {
    private val shapes = listOf("Box", "Circle")

    private fun input(type: String, number: Int = 1) = InputParameter(
        "桝", type, number, 0.5f, if (type == "Box") 0.8f else 0f, 0f, 1, CsvCodec.typeToInt(type), PointXY(1.0, 1.0), PointXY(1.5, 1.5))
    private fun listOfOne(type: String) = DeductionList().apply { add(input(type)) }
    private fun reloaded(list: DeductionList): DeductionList {
        val empty = CsvCodec.CsvDoc(emptyList(), null, emptyList(), emptyList())
        return CsvCodec.buildDeductions(CsvCodec.bakeDeductions(list, empty, 2f), 2f)
    }

    /** 名前 → (一覧, 直した後の形) を受けて操作後の一覧を返す。形を変えるのは「直す」だけ。 */
    private val steps: Map<String, (DeductionList, String) -> DeductionList> = mapOf(
        "そのまま" to { l, _ -> l },
        "写す" to { l, _ -> l.clone() },
        "値で直す" to { l, to -> l.apply { replace(input(to)) } },
        "差し替える" to { l, to -> l.apply { replace(1, Deduction(input(to))) } },
        "型を直接変える" to { l, to -> l.apply { get(1).apply { type = to; lengthY = if (to == "Box") 0.8f else 0f } } },
        "保存して開く" to { l, _ -> reloaded(l) },
        "並びを逆にする" to { l, _ -> l.reverse() },
        "回す" to { l, _ -> l.apply { rotate(PointXY(0f, 0f), 30f) } },
        "拡大する" to { l, _ -> l.apply { scale(PointXY(0f, 0f), 2f) } },
    )
    private val edits = setOf("値で直す", "差し替える", "型を直接変える")

    @Test
    fun theShapeFollowsTheTypeThroughEveryPairOfOperations() {
        val bad = mutableListOf<String>()
        for (from in shapes) for (to in shapes) for ((n1, first) in steps) for ((n2, second) in steps) {
            val expected = if (n1 in edits || n2 in edits) to else from
            val d = second(first(listOfOne(from), to), to).get(1)
            val wanted = if (expected == "Box") listOf("Box", "長方形", 0, 40) else listOf("Circle", "円", 1, 20)
            val actual = listOf(d.type, d.typestring, d.typenum, (d.getArea() * 100).roundToInt())
            if (actual != wanted) bad += "$from→$to $n1・$n2: $actual"
        }
        assertEquals(emptyList(), bad, "${bad.size} 件")
    }
}
