package com.jpaver.trianglelist.editmodel

import com.example.trilib.PointXY
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * 複製した一覧の親子の参照は、複製した側の図形を指す。複製前の図形を指したままだと、
 * 複製を動かしたあと (書き出しで用紙の中央へ寄せる等) に親子をたどる処理が動かす前の位置を見る。
 * 軸: 複製のしかた {clone, numbered(1), numbered(5), clone().numbered(1)} x 接続 {B, C の交互, C だけ}。
 */
class TriangleListCloneNodesTest {
    private fun build(alternate: Boolean): TriangleList {
        val list = TriangleList()
        list.add(Triangle(4f, 10f, 10f, PointXY(0f, 0f), 0f), true)
        for (i in 1 until 6) {
            val prev = list.getBy(list.size())
            val side = if (alternate) (if (i % 2 == 1) 2 else 1) else 2
            list.add(Triangle(prev, side, 10f, 10f), true)
        }
        return list
    }

    @Test
    fun `複製の親子は複製の中を指す`() {
        val failures = mutableListOf<String>()
        val ways: List<Pair<String, (TriangleList) -> TriangleList>> = listOf(
            "clone" to { l -> l.clone() },
            "numbered1" to { l -> l.numbered(1) },
            "numbered5" to { l -> l.numbered(5) },
            "clone.numbered1" to { l -> l.clone().numbered(1) },
        )
        for (alternate in listOf(true, false)) for ((name, copy) in ways) {
            val orig = build(alternate)
            val copied = copy(orig)
            val members = copied.trilist.toList()
            for (t in members) {
                for (n in listOfNotNull(t.node.a, t.node.b, t.node.c, t.node.d))
                    if (members.none { it === n }) failures += "$name alt=$alternate #${t.mynumber} が複製の外を指す"
            }
        }
        assertTrue(failures.isEmpty(), "${failures.size} 件 ${failures.take(8)}")
    }
}
