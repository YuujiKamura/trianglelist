package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import com.jpaver.trianglelist.editmodel.Rectangle
import com.jpaver.trianglelist.editmodel.Triangle
import com.jpaver.trianglelist.editmodel.TriangleList
import com.jpaver.trianglelist.viewmodel.InputParameter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 2026-12-10 発見 (歩道①.csv 〜 歩道⑮.csv の 63〜875 行膨張) の再現・回帰テスト。
 *
 * 1. TriangleSetters.reset(InputParameter) が独立三角形 (parentnumber < 1 / nodeA == null) に
 *    connectionSide = prm.pl (1 等) を書き込まないこと (子三角形・二重断面・フロートへの副作用なし)。
 * 2. CsvCodec.bake / build / buildMixed が独立三角形判定で `conn < 1 || parent < 1` を使い、
 *    parent=0, conn=1 の行を Rectangle 子三角形と誤認して重複追記・読み込み欠落しないこと。
 * 3. Rectangle 混在・追加/編集/削除の連続保存・重複済み CSV からの回復・新規作成リセットの全パターン。
 */
class CsvCodecDuplicateAppendReproductionTest {

    @Test
    fun resetFromParam_on_root_triangle_then_repeated_bake_does_not_accumulate_duplicate_rows() {
        val trilist = TriangleList(Triangle(5f, 5f, 5f, PointXY(0f, 0f), 0f))
        var currentDoc = CsvCodec.CsvDoc(emptyList(), null, emptyList())

        // 1 番目の三角形を編集 (歩道①.csv 先頭行: 1,1.2,1.5,1.0,0,1 相当の操作)
        trilist.resetFromParam(
            InputParameter(number = 1, a = 1.2f, b = 1.5f, c = 1.0f, pn = 0, pl = 1)
        )
        assertEquals(0, trilist.getBy(1).connectionSide, "独立三角形の connectionSide は 0 に保たれること")
        assertEquals(0, trilist.getBy(1).cParam_.side, "独立三角形の cParam_.side は 0 に保たれること")

        currentDoc = CsvCodec.bake(trilist, currentDoc)
        assertEquals(1, currentDoc.figureRows.size)

        // 2 番目を追加 → autosave
        trilist.add(1, 1, 2.07f, 1.7f)
        currentDoc = CsvCodec.bake(trilist, currentDoc)
        assertEquals(2, currentDoc.figureRows.size)

        // 3 番目を追加 → autosave
        trilist.add(2, 2, 1.17f, 1.0f)
        currentDoc = CsvCodec.bake(trilist, currentDoc)
        assertEquals(3, currentDoc.figureRows.size)

        // 番号が重複なく 1, 2, 3 であること
        assertEquals(listOf(1, 2, 3), currentDoc.figureRows.map { it.number })
    }

    @Test
    fun resetFromParam_preserves_connectionSide_for_child_double_and_float_triangles() {
        val trilist = TriangleList(Triangle(5f, 5f, 5f, PointXY(0f, 0f), 0f))
        assertTrue(trilist.add(1, 1, 4f, 4f))

        // 通常接続 (B=1, C=2)、二重断面 (3..8)、フロート (9..10) のすべてで副作用がないこと
        for (pl in listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10)) {
            trilist.resetFromParam(
                InputParameter(number = 2, a = 4f, b = 3.5f, c = 3.5f, pn = 1, pl = pl)
            )
            assertEquals(pl, trilist.getBy(2).connectionSide, "子三角形の connectionSide=$pl が維持されること")
            assertEquals(1, trilist.getBy(2).parentnumber, "子三角形の parentnumber が維持されること")
        }
    }

    @Test
    fun bake_with_parent0_conn1_root_row_replaces_instead_of_appending() {
        val original = CsvCodec.parse(
            "1,1.2,1.5,1.0,0,1\n" +
                "2,1.5,2.07,1.7,1,1\n"
        )
        val trilist = TriangleList(Triangle(1.2f, 1.5f, 1.0f, PointXY(0f, 0f), 0f))
        trilist.getBy(1).parentnumber = 0
        trilist.getBy(1).connectionSide = 1
        trilist.add(1, 1, 2.07f, 1.7f)

        val baked = CsvCodec.bake(trilist, original)

        assertEquals(2, baked.figureRows.size)
        assertEquals(listOf(1, 2), baked.figureRows.map { it.number })
    }

    @Test
    fun build_loads_triangles_when_root_row_has_parent0_and_conn1() {
        val csv = "koujiname, \n" +
            "rosenname, 新規路線\n" +
            "gyousyaname, \n" +
            "zumennum, 1/1\n" +
            "1,1.2,1.5,1.0,0,1,,-0.439,0.314,false,4,0,0,0,1,1,1,1,0,2,false,false,-177.66,0.0,0.0,-177.66,0,false\n" +
            "2,1.5,2.07,1.7,1,1,,-0.935,0.981,false,4,0,0,0,3,1,1,1,0,2,false,false,-136.01,-0.119,0.992,0.0,0,false\n" +
            "ListAngle, -177.66\n" +
            "ListScale, 1.0\n" +
            "TextSize, 35.0\n"

        val trilist = CsvCodec.build(CsvCodec.parse(csv))

        assertEquals(2, trilist.size())
        assertEquals(0, trilist.getBy(1).connectionSide, "復元時に独立三角形の connectionSide は 0 に正規化されること")
        assertEquals(1, trilist.getBy(2).connectionSide)
    }

    @Test
    fun root_parent_and_conn_matrix_roundtrips_cleanly() {
        val cases = listOf(
            -1 to -1,
            0 to 0,
            0 to 1,
            0 to 2,
            -1 to 1,
        )
        for ((parent, conn) in cases) {
            val csv = "1,3.0,4.0,5.0,$parent,$conn\n" +
                "2,4.0,3.0,3.5,1,1\n"
            val doc = CsvCodec.parse(csv)
            val trilist = CsvCodec.build(doc)
            assertEquals(2, trilist.size(), "build failed for parent=$parent, conn=$conn")

            val baked = CsvCodec.bake(trilist, doc)
            assertEquals(2, baked.figureRows.size, "bake count failed for parent=$parent, conn=$conn")

            val reloaded = CsvCodec.build(CsvCodec.parse(CsvCodec.serialize(baked)))
            assertEquals(2, reloaded.size(), "roundtrip failed for parent=$parent, conn=$conn")
        }
    }

    @Test
    fun edit_add_remove_shrink_sequence_never_duplicates_or_leaves_stale_rows() {
        val trilist = TriangleList(Triangle(4f, 4f, 4f, PointXY(0f, 0f), 0f))
        var currentDoc = CsvCodec.CsvDoc(emptyList(), 0f, emptyList(), textSize = 35f)

        // 1個目を編集 (pl=2 で試す)
        trilist.resetFromParam(InputParameter(number = 1, a = 3f, b = 4f, c = 5f, pn = 0, pl = 2))
        currentDoc = CsvCodec.bake(trilist, currentDoc)
        assertEquals(1, currentDoc.figureRows.size)

        // 2個目・3個目を追加
        assertTrue(trilist.add(1, 1, 3f, 3f))
        currentDoc = CsvCodec.bake(trilist, currentDoc)
        assertEquals(2, currentDoc.figureRows.size)

        assertTrue(trilist.add(2, 2, 2.5f, 2.5f))
        currentDoc = CsvCodec.bake(trilist, currentDoc)
        assertEquals(3, currentDoc.figureRows.size)

        // 3個目を削除して縮小
        trilist.remove(3)
        currentDoc = CsvCodec.bake(trilist, currentDoc)
        assertEquals(2, currentDoc.figureRows.size)
        assertEquals(listOf(1, 2), currentDoc.figureRows.map { it.number })

        // 再追加
        assertTrue(trilist.add(2, 1, 2.8f, 2.8f))
        currentDoc = CsvCodec.bake(trilist, currentDoc)
        assertEquals(3, currentDoc.figureRows.size)
        assertEquals(listOf(1, 2, 3), currentDoc.figureRows.map { it.number })
    }

    @Test
    fun bake_shrinks_already_duplicated_legacy_doc_back_to_trilist_size() {
        // 既に重複蓄積してしまった歩道①.csv 相当の original を受け取っても、
        // bake で trilist.size() 行に収束すること
        val duplicated = CsvCodec.parse(
            "1,1.2,1.5,1.0,0,1\n" +
                "1,1.2,1.5,1.0,0,1\n" +
                "2,1.5,2.07,1.7,1,1\n" +
                "1,1.2,1.5,1.0,0,1\n" +
                "2,1.5,2.07,1.7,1,1\n" +
                "3,1.7,1.17,1.0,2,2\n"
        )
        val trilist = TriangleList(Triangle(1.2f, 1.5f, 1.0f, PointXY(0f, 0f), 0f))
        assertTrue(trilist.add(1, 1, 2.07f, 1.7f))
        assertTrue(trilist.add(2, 2, 1.17f, 1.0f))

        val baked = CsvCodec.bake(trilist, duplicated)

        assertEquals(3, baked.figureRows.size)
        assertEquals(listOf(1, 2, 3), baked.figureRows.map { it.number })
    }

    @Test
    fun rectangle_and_rectangle_child_triangle_are_preserved_without_side_effects() {
        // Rectangle (1) + Rectangle子三角形 (2, parent=1) + 独立三角形 (3, parent=0, conn=1)
        val csv = "koujiname, 混在テスト\n" +
            "Rectangle,1,2.00,4.00,3.00,-1,0,0,0,0,\n" +
            "2,4.0,3.0,3.0,1,1\n" +
            "3,3.0,4.0,5.0,0,1\n"
        val doc = CsvCodec.parse(csv)

        // build() は通常三角形 (3番目) のみを取り込み、Rectangle子三角形 (2番目) はスキップする
        val trilist = CsvCodec.build(doc)
        assertEquals(1, trilist.size())
        assertEquals(3.0f, trilist.getBy(1).lengthA_)

        // buildMixed() は Rectangle + 子三角形 + 通常三角形の全 3 図形を構築する
        val mixed = CsvCodec.buildMixed(doc, trilist)
        assertEquals(3, mixed.size())
        assertTrue(mixed.get(1) is Rectangle)
        assertTrue(mixed.get(2) is Triangle)
        assertTrue(mixed.get(3) is Triangle)

        // bake() は Rectangle 行と Rectangle子三角形行を素通ししつつ、通常三角形だけを更新する
        val baked = CsvCodec.bake(trilist, doc)
        assertEquals(3, baked.figureRows.size)
        assertEquals("Rectangle", baked.figureRows[0].chunks[0])
        assertEquals("2", baked.figureRows[1].chunks[0])
        assertEquals("1", baked.figureRows[1].chunks[4]) // Rectangle子三角形の parent=1 が温存
    }

    @Test
    fun fresh_doc_reset_like_createNew_drops_previous_file_rows_and_keeps_textSize() {
        val trilist = TriangleList(Triangle(5f, 5f, 5f, PointXY(0f, 0f), 0f))
        val freshDoc = CsvCodec.CsvDoc(
            preLines = emptyList(),
            listAngle = 0f,
            postLines = emptyList(),
            textSize = 35f,
        )

        val baked = CsvCodec.bake(
            trilist = trilist,
            dedlist = com.jpaver.trianglelist.editmodel.DeductionList(),
            header = HeaderValues("", "新規路線", "", "1/1"),
            original = freshDoc,
            viewscale = 1f,
        )

        assertEquals(1, baked.figureRows.size)
        assertEquals(35f, baked.textSize)
        val text = CsvCodec.serialize(baked)
        assertTrue(text.contains("TextSize, 35.0"))
        assertTrue(text.contains("rosenname, 新規路線"))
    }
}
