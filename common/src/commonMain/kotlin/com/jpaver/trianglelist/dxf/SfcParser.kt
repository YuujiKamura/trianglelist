package com.jpaver.trianglelist.dxf

import com.jpaver.trianglelist.datamanager.sjisByteLength
import kotlin.math.abs

/**
 * SFC (ISO-10303-21) ファイル解析クラス
 * SfcSheetWriter の出力に対応した読み込み機能を提供し、DxfParseResult に変換する。
 * 部分図 (sfig) は縮尺が違っても紙面の位置関係がそろうように、最も縮小された部分図の座標 (実寸 mm) に合わせる。
 */
class SfcParser {
    fun parse(sfcText: String): DxfParseResult {
        val lines = mutableListOf<DxfLine>()
        val circles = mutableListOf<DxfCircle>()
        val arcs = mutableListOf<DxfArc>()
        val lwPolylines = mutableListOf<DxfLwPolyline>()
        val texts = mutableListOf<DxfText>()
        val hatches = mutableListOf<DxfHatch>()

        var drawingScaleDenominator: Float? = null
        var pendingPolyline: List<Pair<Double, Double>>? = null
        val curves = mutableListOf<List<Pair<Double, Double>>>()
        val userColours = mutableListOf<Int>()
        val parts = locatedParts(sfcText)
        val smallest = parts.values.minOfOrNull { it.scale } ?: 1.0
        val marks = IntArray(4)

        // コマンドは #番号 = コマンド名(引数リスト) の形式
        val commandRegex = Regex("""#\d+\s*=\s*(\w+)\((.*)\)""")

        sfcText.lines().forEach { line ->
            val trimmed = line.trim()
            val match = commandRegex.find(trimmed) ?: return@forEach
            val featureName = match.groupValues[1]
            val argsStr = match.groupValues[2]

            // 引数を分割（シングルクォートで囲まれた値や、単なる数値などを抽出する）
            val args = parseArgs(argsStr)
            if (args.isEmpty()) return@forEach

            when (featureName) {
                "line_feature" -> {
                    // 'layer','color','linetype','linewidth','x1','y1','x2','y2'
                    if (args.size >= 8) {
                        val layer = args[0]
                        val sfcColor = args[1].toIntOrNull() ?: 1
                        val x1 = args[4].toDoubleOrNull() ?: 0.0
                        val y1 = args[5].toDoubleOrNull() ?: 0.0
                        val x2 = args[6].toDoubleOrNull() ?: 0.0
                        val y2 = args[7].toDoubleOrNull() ?: 0.0
                        lines.add(DxfLine(x1, y1, x2, y2, color = sfcColorToAci(sfcColor), layer = layer))
                    }
                }
                "circle_feature" -> {
                    // 'layer','color','linetype','linewidth','x','y','r'
                    if (args.size >= 7) {
                        val layer = args[0]
                        val sfcColor = args[1].toIntOrNull() ?: 1
                        val cx = args[4].toDoubleOrNull() ?: 0.0
                        val cy = args[5].toDoubleOrNull() ?: 0.0
                        val r = args[6].toDoubleOrNull() ?: 0.0
                        circles.add(DxfCircle(cx, cy, r, color = sfcColorToAci(sfcColor), layer = layer))
                    }
                }
                "text_string_feature" -> {
                    // 'layer','color','font','text','x','y','height','width','slant','angle','spacing','align','dir'
                    if (args.size >= 13) {
                        val layer = args[0]
                        val sfcColor = args[1].toIntOrNull() ?: 1
                        val text = args[3]
                        val x = args[4].toDoubleOrNull() ?: 0.0
                        val y = args[5].toDoubleOrNull() ?: 0.0
                        val height = args[6].toDoubleOrNull() ?: 1.0
                        val width = args[7].toDoubleOrNull()
                        val rotation = args[9].toDoubleOrNull() ?: 0.0
                        val alignTenkey = args[11].toIntOrNull() ?: 2
                        
                        val (alignH, alignV) = tenkeyToAlign(alignTenkey)
                        val widthFactor = computeWidthFactor(text, height, width)

                        texts.add(DxfText(
                            x = x, y = y, text = text, height = height, rotation = rotation,
                            color = sfcColorToAci(sfcColor), alignH = alignH, alignV = alignV, layer = layer,
                            widthFactor = widthFactor
                        ))

                        extractDrawingScale(text)?.let {
                            drawingScaleDenominator = it
                        }
                    }
                }
                "user_defined_colour_feature" -> {
                    val rgb = args.map { it.toIntOrNull() ?: 0 }
                    if (rgb.size >= 3) userColours.add((rgb[0] shl 16) or (rgb[1] shl 8) or rgb[2])
                }
                "polyline_feature" -> if (args.size >= 7) {
                    fun list(s: String) = s.trim('(', ')').split(',').mapNotNull { it.trim().toDoubleOrNull() }
                    pendingPolyline = list(args[5]).zip(list(args[6]))
                }
                "composite_curve_org_feature" -> {
                    curves.add(pendingPolyline.orEmpty())
                    pendingPolyline = null
                }
                "fill_area_style_colour_feature" -> if (args.size >= 3) {
                    // 'layer','color','境界の複合曲線の通し番号',…
                    val points = curves.getOrNull((args[2].toIntOrNull() ?: 0) - 1).orEmpty()
                    val open = if (points.size > 1 && points.first() == points.last()) points.dropLast(1) else points
                    val colour = args[1].toIntOrNull() ?: 8
                    if (open.size >= 3) hatches.add(DxfHatch(open, sfcColorToAci(colour), args[0], userColours.getOrNull(colour - 17)))
                }
                "sfig_org_feature" -> {
                    parts[args[0]]?.let { part ->
                        val k = part.scale / smallest
                        val dx = part.x / smallest
                        val dy = part.y / smallest
                        if (k != 1.0 || dx != 0.0 || dy != 0.0) {
                            fun x(v: Double) = v * k + dx
                            fun y(v: Double) = v * k + dy
                            for (i in marks[0] until lines.size) lines[i] = lines[i].let { it.copy(x1 = x(it.x1), y1 = y(it.y1), x2 = x(it.x2), y2 = y(it.y2)) }
                            for (i in marks[1] until circles.size) circles[i] = circles[i].let { it.copy(centerX = x(it.centerX), centerY = y(it.centerY), radius = it.radius * k) }
                            for (i in marks[2] until texts.size) texts[i] = texts[i].let { it.copy(x = x(it.x), y = y(it.y), height = it.height * k) }
                            for (i in marks[3] until hatches.size) hatches[i] = hatches[i].let { h -> h.copy(vertices = h.vertices.map { x(it.first) to y(it.second) }) }
                        }
                    }
                    marks[0] = lines.size; marks[1] = circles.size; marks[2] = texts.size; marks[3] = hatches.size
                }
                "face_fill_feature" -> {
                    // 'layer','color','filltype','hatchtype','hatchangle','hatchspacing','points_count',x1,y1,x2,y2,...
                    if (args.size >= 7) {
                        val layer = args[0]
                        val sfcColor = args[1].toIntOrNull() ?: 6
                        val pointsCount = args[6].toIntOrNull() ?: 0
                        val vertices = mutableListOf<Pair<Double, Double>>()
                        if (args.size >= 7 + pointsCount * 2) {
                            for (i in 0 until pointsCount) {
                                val vx = args[7 + i * 2].toDoubleOrNull() ?: 0.0
                                val vy = args[7 + i * 2 + 1].toDoubleOrNull() ?: 0.0
                                vertices.add(Pair(vx, vy))
                            }
                        }

                        val trueColor = sfcColorToTrueColor(sfcColor)

                        if (vertices.isNotEmpty()) {
                            val uniqueVertices = if (vertices.size > 1 &&
                                kotlin.math.abs(vertices.first().first - vertices.last().first) < 1e-3 &&
                                kotlin.math.abs(vertices.first().second - vertices.last().second) < 1e-3) {
                                vertices.dropLast(1)
                            } else {
                                vertices
                            }

                            hatches.add(DxfHatch(
                                vertices = uniqueVertices,
                                color = sfcColorToAci(sfcColor),
                                layer = layer,
                                trueColor = trueColor
                            ))
                        }
                    }
                }
            }
        }

        return DxfParseResult(
            lines = lines,
            circles = circles,
            arcs = arcs,
            lwPolylines = lwPolylines,
            texts = texts,
            hatches = hatches,
            drawingScaleDenominator = drawingScaleDenominator
        )
    }

    private class Part(val x: Double, val y: Double, val scale: Double)

    /** 用紙に直接置かれた部分図の位置と縮尺。回転と縦横比の違う部分図は扱わない。 */
    private fun locatedParts(sfcText: String): Map<String, Part> =
        Regex("""sfig_locate_feature\((.*)\)""").findAll(sfcText).mapNotNull { m ->
            val a = parseArgs(m.groupValues[1])
            val scale = a.getOrNull(5)?.toDoubleOrNull() ?: return@mapNotNull null
            if (scale <= 0.0) return@mapNotNull null
            a[1] to Part(a[2].toDoubleOrNull() ?: 0.0, a[3].toDoubleOrNull() ?: 0.0, scale)
        }.toMap()

    private fun parseArgs(argsStr: String): List<String> {
        val list = mutableListOf<String>()
        val regex = Regex("""\\?'(.*?)\\?'|([^,'\s]+)""")
        regex.findAll(argsStr).forEach {
            val quoted = it.groups[1]?.value
            val unquoted = it.groups[2]?.value
            // 文字列は \'…\' で囲まれる (古い書き出しは '…')
            list.add(quoted ?: unquoted ?: "")
        }
        return list
    }

    private fun sfcColorToAci(sfcColor: Int): Int {
        return when (sfcColor) {
            2 -> 1  // 赤 (SFC 2 -> ACI 1)
            3 -> 3  // 緑 (SFC 3 -> ACI 3)
            4 -> 5  // 青 (SFC 4 -> ACI 5)
            5 -> 2  // 黄 (SFC 5 -> ACI 2)
            6 -> 6  // ピンク (SFC 6 -> ACI 6)
            7 -> 4  // 水色 (SFC 7 -> ACI 4)
            8 -> 7  // 白 (SFC 8 -> ACI 7)
            else -> 7
        }
    }

    private fun sfcColorToTrueColor(sfcColor: Int): Int? {
        return when (sfcColor) {
            6 -> 16769517 // HATCH_RED
            2 -> 16770756 // HATCH_ORANGE
            5 -> 16777180 // HATCH_YELLOW
            3 -> 14482130 // HATCH_GREEN
            7 -> 14939391 // HATCH_BLUE
            else -> null
        }
    }

    private fun tenkeyToAlign(tenkey: Int): Pair<Int, Int> {
        return when (tenkey) {
            1 -> Pair(0, 1) // 左下
            2 -> Pair(1, 1) // 中下
            3 -> Pair(2, 1) // 右下
            4 -> Pair(0, 2) // 左中
            5 -> Pair(1, 2) // 中中
            6 -> Pair(2, 2) // 右中
            7 -> Pair(0, 3) // 左上
            8 -> Pair(1, 3) // 中上
            9 -> Pair(2, 3) // 右上
            else -> Pair(0, 0)
        }
    }

    /**
     * SFC text_string_feature の width (args[7]) から実効幅係数 (widthFactor) を算出する。
     * SfcSheetWriter の出力式 `width = sjisByteLength(text) * height * 0.5` を基準とし、
     * 1.0 からの微小誤差は 1.0 に丸めて既存 SFC との互換性を保つ。
     */
    private fun computeWidthFactor(text: String, height: Double, width: Double?): Double {
        if (width == null || width <= 0.0 || height <= 0.0) return 1.0
        val nominalWidth = sjisByteLength(text) * height * 0.5
        if (nominalWidth <= 0.0) return 1.0
        val raw = width / nominalWidth
        return if (abs(raw - 1.0) < 1e-4) 1.0 else raw
    }

    private fun extractDrawingScale(text: String): Float? {
        val regex = Regex("^\\s*1/(\\d+(?:\\.\\d+)?)(?:\\s|\\(|$)")
        val m = regex.find(text) ?: return null
        val denom = m.groupValues[1].toFloatOrNull()
        if (denom != null && denom > 0f) return denom
        return null
    }
}
