package com.jpaver.trianglelist.label

import com.example.trilib.PointXY
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PlacementCartridgeTest {

    private fun sampleScene(): PlacementScene {
        val box0 = LabelBox(PointXY(0.0, 0.0), 20.0, 10.0, 0.0)
        val box1 = LabelBox(PointXY(30.0, 0.0), 20.0, 10.0, 0.0)
        val item = LabelPlacer.Item(
            id = "dim:1:0",
            candidates = listOf(
                LabelPlacer.Candidate(box0, emptyList(), 0.0),
                LabelPlacer.Candidate(box1, emptyList(), 1.0),
            ),
            initial = 0,
        )
        val obstacles = LabelPlacer.Obstacles(boxes = listOf(box0))
        return PlacementScene(
            textHeightMm = 10.0,
            weights = LabelPlacer.Weights(),
            obstacles = obstacles,
            items = listOf(item),
        )
    }

    @Test
    fun sceneSerializesAndBuiltinSolverMatchesLabelPlacer() {
        val scene = sampleScene()
        val json = scene.toJson()
        assertTrue(json.contains("\"schemaVersion\":1"))
        assertTrue(json.contains("\"id\":\"dim:1:0\""))

        val builtin = assertNotNull(CartridgeRegistry.findBuiltin("builtin"))
        val result = builtin.solve(scene)
        assertEquals(1, result.choices["dim:1:0"])
        assertEquals(listOf(1), result.resolveChosenIndices(scene.items))
    }

    @Test
    fun resultFromJsonRejectsOutOfBoundsIndex() {
        val scene = sampleScene()
        val parsed = PlacementResult.fromJson("""{"cartridgeId":"ext","elapsedMs":5,"choices":{"dim:1:0":99}}""")
        assertEquals("ext", parsed.cartridgeId)
        assertEquals(5L, parsed.elapsedMs)
        assertFailsWith<IllegalArgumentException> {
            parsed.resolveChosenIndices(scene.items)
        }
    }

    @Test
    fun resultFromJsonRejectsNonIntegerChoice() {
        assertFailsWith<IllegalArgumentException> {
            PlacementResult.fromJson("""{"cartridgeId":"ext","choices":{"dim:1:0":1.5}}""")
        }
    }
}
