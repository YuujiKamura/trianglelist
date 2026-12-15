package com.jpaver.trianglelist.label

import com.example.trilib.PointXY
import com.jpaver.trianglelist.web.WebDrawingExport
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ExternalProcessSolverTest {

    private fun repoRoot(): File {
        var dir = File(System.getProperty("user.dir")).absoluteFile
        while (!File(dir, "scripts/sample_cartridge_solver.py").isFile && dir.parentFile != null) {
            dir = dir.parentFile
        }
        return dir
    }

    @Test
    fun pythonExternalCartridgeSolvesSceneAndBuildsDxf() {
        val root = repoRoot()
        val script = File(root, "scripts/sample_cartridge_solver.py")
        assertTrue(script.isFile, "Missing sample_cartridge_solver.py at ${script.absolutePath}")

        val solver = ExternalProcessSolver("python \"${script.absolutePath}\"")
        val overlapBox = LabelBox(PointXY(0.0, 0.0), 20.0, 10.0, 0.0)
        val clearBox = LabelBox(PointXY(50.0, 0.0), 20.0, 10.0, 0.0)
        val item = LabelPlacer.Item(
            id = "dim:1:0",
            candidates = listOf(
                LabelPlacer.Candidate(overlapBox, emptyList(), 0.0),
                LabelPlacer.Candidate(clearBox, emptyList(), 1.0),
            ),
            initial = 0,
        )
        val scene = PlacementScene(
            textHeightMm = 10.0,
            weights = LabelPlacer.Weights(),
            obstacles = LabelPlacer.Obstacles(boxes = listOf(overlapBox)),
            items = listOf(item),
        )

        val result = solver.solve(scene)
        assertEquals("python:greedy-sample-v1", result.cartridgeId)
        assertEquals(listOf(1), result.resolveChosenIndices(scene.items))

        val csv = """
            No,Name,A,B,C,Area,Flag,Parent,Side
            1,T1,3.0,4.0,5.0,6.0,0,0,0
        """.trimIndent()
        val dxf = WebDrawingExport.buildDxfText(
            csv = csv,
            overridesJson = "",
            numReverse = false,
            dimTextPaperMm = 3.5f,
            escapeNumbers = true,
            paperSpaceAutoLayout = false,
            placementSolver = solver,
        )
        assertTrue(dxf.contains("ENTITIES"))
    }

    @Test
    fun externalSolverFailsFastOnNonZeroExit() {
        val solver = ExternalProcessSolver("python -c \"import sys; sys.exit(2)\"")
        val scene = PlacementScene(
            textHeightMm = 10.0,
            weights = LabelPlacer.Weights(),
            obstacles = LabelPlacer.Obstacles(),
            items = emptyList(),
        )
        assertFailsWith<IllegalStateException> {
            solver.solve(scene)
        }
    }
}
