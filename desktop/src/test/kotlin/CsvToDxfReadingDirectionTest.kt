import com.example.trilib.PointXY
import com.jpaver.trianglelist.label.DimensionLayout
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertTrue

/** CSV->DXF 変換ツールの寸法の向きは、アプリの配置 (DimensionLayout) と同じ規則 (ADR 0011)。軸: 辺の向き 0..359 度 (0.5 度刻み) */
class CsvToDxfReadingDirectionTest {
    @Test
    fun sameDirectionAsTheApp() {
        val failures = mutableListOf<String>()
        for (i in 0 until 720) {
            val deg = i * 0.5
            val from = Vertex(0.0, 0.0)
            val to = Vertex(10 * cos(deg * PI / 180), 10 * sin(deg * PI / 180))
            val tool = calcDimAngle(from, to)
            val app = DimensionLayout.layout(PointXY(from.x, from.y), PointXY(to.x, to.y), 1, 0, 1.0, 0.25, 0.0).angle
            val d = ((tool - app) % 360 + 540) % 360 - 180
            if (abs(d) > 1e-6) failures += "deg=$deg tool=$tool app=$app"
        }
        assertTrue(failures.isEmpty(), "${failures.size} ${failures.take(6)}")
    }
}
