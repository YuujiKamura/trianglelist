package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToLong

/**
 * 割り付け済みの紙面を SXF (.sfc) に書く。SXF は 1 ファイルに用紙 1 枚でレイアウトを持てないので、
 * 複数枚の図面は大きな用紙 1 枚に、下段へ図面枠を左から順に、上段へ切り分けない全体図を並べる
 * (2026-12-24 ユーザー「一つの図面ファイル内に図面枠を並べるっていう手もあるだろ」「切り分けないモデルと一緒に」)。
 *
 * 区間は縮尺ごとの部分図に実寸 mm で入れ、枠・表題欄・位置図は縮尺 1 の部分図に入れる
 * (DXF のビューポートと同じ形。CAD で測ると現場の長さになる)。
 * 要素の順と書き方は提出済みの SFC 78 本 (CADWe'll・A-NOTE・BV が書いたもの) に合わせている:
 * 色・線種・線幅・フォントの宣言、塗りの境界、部分図の中身と定義、配置、用紙、レイヤの順。
 */
class SfcSheetWriter(
    private val title: String,
    private val fileName: String,
    /** 作成日時 (yyyy-MM-ddTHH:mm:ss)。 */
    private val created: String,
) {
    private class Group(
        val name: String, val scale: Double, val parts: List<PaperPart>, val x: Double = 0.0, val y: Double = 0.0,
    ) {
        /** 部分図の座標 mm = 図形の座標 × この値。 */
        fun unit(part: PaperPart) = if (part.isRealSize) 1000.0 else part.mmPerUnit
    }

    /** [model] は紙面に切り分けない全体図 (複数枚の時だけ)。 */
    fun write(sheets: List<PaperSheet>, model: PaperPart? = null): String {
        val whole = model?.takeIf { it.prims.isNotEmpty() }?.let { wholeGroup(it, sheets.first().paper.height + SHEET_GAP) }
        val framed = groupsOf(sheets) + listOfNotNull(whole)
        val groups = if (sheets.size == 1) framed else framed.map { if (it.name == CALCULATION_PART) besideAll(it, framed) else it }
        val prims = groups.flatMap { it.parts }.flatMap { p -> p.prims.map { p.kind to it } }
        val layers = LAYERS.filter { name -> prims.any { (kind, prim) -> layerOf(kind, prim) == name } }
        val fillColours = prims.mapNotNull { (it.second as? DrawPrim.Hatch)?.color }.distinct()
        val colours = (prims.mapNotNull { colourOf(it.second) } + WHITE).distinct().sorted()

        val out = StringBuilder()
        var id = 10
        fun line(text: String) { out.append(text).append("\r\n") }
        fun feature(text: String) {
            line("/*SXF")
            line("#$id = $text")
            line("SXF*/")
            id += 10
        }
        fun layer(kind: PaperPart.Kind, prim: DrawPrim) = layers.indexOf(layerOf(kind, prim)) + 1
        fun fillColour(prim: DrawPrim.Hatch) = FIRST_USER_COLOUR + fillColours.indexOf(prim.color)

        line("ISO-10303-21;")
        line("HEADER;")
        line("FILE_DESCRIPTION(('SCADEC level2 feature_mode'),")
        line("'2;1');")
        line("FILE_NAME('${headerText(fileName)}',")
        line("'$created',")
        line("(''),")
        line("(''),")
        line("'SCADEC_API_Ver3.30$$2.0',")
        line("'TriangleList',")
        line("'');")
        line("FILE_SCHEMA(('ASSOCIATIVE_DRAUGHTING'));")
        line("ENDSEC;")
        line("DATA;")
        for (c in colours) feature("pre_defined_colour_feature(${quoted(COLOUR_NAMES[c - 1])})")
        for (c in fillColours) feature("user_defined_colour_feature('${c shr 16 and 255}','${c shr 8 and 255}','${c and 255}')")
        feature("pre_defined_font_feature(${quoted("continuous")})")
        for (w in WIDTHS_MM) feature("width_feature('$w')")
        feature("text_font_feature(${quoted("ＭＳ ゴシック")})")

        for (group in groups) for (part in group.parts) for (prim in part.prims) if (prim is DrawPrim.Hatch) {
            val k = group.unit(part)
            val points = if (prim.points.first() == prim.points.last()) prim.points else prim.points + prim.points.first()
            val c = fillColour(prim)
            feature("polyline_feature('${layer(part.kind, prim)}','$c','1','$THIN','${points.size}'," +
                "'(${points.joinToString(",") { number(it.x * k) }})','(${points.joinToString(",") { number(it.y * k) }})')")
            feature("composite_curve_org_feature('$c','1','$THIN','0')")
        }

        var curve = 0
        for (group in groups) {
            // 塗りは線と文字の下になるように先に書く
            for (part in group.parts) for (prim in part.prims) if (prim is DrawPrim.Hatch) {
                feature("fill_area_style_colour_feature('${layer(part.kind, prim)}','${fillColour(prim)}','${++curve}','0','()')")
            }
            for (part in group.parts) {
                val k = group.unit(part)
                for (prim in part.prims) body(prim, layer(part.kind, prim), k)?.let(::feature)
            }
            feature("sfig_org_feature(${quoted(group.name)},'2')")
        }
        for (group in groups) {
            val scale = fixed(group.scale, 14)
            feature("sfig_locate_feature('0',${quoted(group.name)},'${number(group.x)}','${number(group.y)}','0.00000000000000','$scale','$scale')")
        }
        val paper = if (sheets.size == 1 && whole == null) sheets.single().paper else {
            val ends = groups.map { ends(it) }
            val width = maxOf(ends.maxOf { it.x }, sheets.sumOf { it.paper.width + SHEET_GAP } - SHEET_GAP)
            Paper(
                ceil(width + MARGIN).toFloat(),
                ceil(maxOf(ends.maxOf { it.y }, sheets.maxOf { it.paper.height.toDouble() }) + MARGIN).toFloat(),
                "",
            )
        }
        val size = PAPER_NAMES.indexOf(paper.name).takeIf { it >= 0 } ?: FREE_SIZE
        val landscape = if (paper.width >= paper.height) 1 else 0
        feature("drawing_sheet_feature(${quoted(title)},'$size','$landscape','${paper.width.roundToLong()}','${paper.height.roundToLong()}')")
        for (name in layers) feature("layer_feature(${quoted(name)},'1')")
        line("ENDSEC;")
        line("END-ISO-10303-21;")
        return out.toString()
    }

    private fun groupsOf(sheets: List<PaperSheet>): List<Group> {
        var x = 0.0
        var band = 0
        return sheets.flatMap { sheet ->
            val left = x
            x += sheet.paper.width + SHEET_GAP
            val used = sheet.parts.filter { it.prims.isNotEmpty() }
            val name = if (sheets.size > 1) "$PAPER_PART(${sheet.number})" else PAPER_PART
            used.filter { it.kind == PaperPart.Kind.BAND }
                .map { Group("1/${denominator(it)}(${++band})", it.mmPerUnit / 1000, listOf(it), left) } +
                listOf(Group(name, 1.0, used.filterNot { it.isRealSize }, left)).filter { it.parts.isNotEmpty() } +
                used.filter { it.kind == PaperPart.Kind.CALCULATION }
                    .map { Group(CALCULATION_PART, it.mmPerUnit / 1000, listOf(it), left) }
        }
    }

    /** 全体図を左端・下端が ([MARGIN], [bottom]) に来るように置き、上に縮尺を書く。 */
    private fun wholeGroup(model: PaperPart, bottom: Double): Group {
        val mm = model.mmPerUnit
        val points = model.prims.flatMap(::corners)
        val left = points.minOf { it.x }
        val caption = DrawPrim.Text("$MODEL_PART　S=1:${denominator(model)}", PointXY(left, points.maxOf { it.y } + CAPTION_MM / mm),
            7, (CAPTION_MM / mm).toFloat(), 0, 0, 0.0)
        return Group(MODEL_PART, mm / 1000, listOf(model.copy(prims = model.prims + caption)),
            MARGIN - left * mm, bottom - points.minOf { it.y } * mm)
    }

    /** 計算表は行が多いと図面枠より高くなるので、全体図とも重ならない右端に、下の端を用紙に収めて置く。 */
    private fun besideAll(table: Group, all: List<Group>): Group {
        val points = table.parts.flatMap { part -> part.prims.flatMap(::corners).map { PointXY(it.x * part.mmPerUnit, it.y * part.mmPerUnit) } }
        val left = all.filter { it !== table }.maxOf { ends(it).x } + SHEET_GAP
        return Group(table.name, table.scale, table.parts,
            maxOf(table.x, left - points.minOf { it.x }), maxOf(table.y, MARGIN - points.minOf { it.y }))
    }

    /** 用紙の上での右上の端 (mm)。 */
    private fun ends(group: Group): PointXY {
        val points = group.parts.flatMap { part -> part.prims.flatMap(::corners).map { PointXY(it.x * part.mmPerUnit, it.y * part.mmPerUnit) } }
        return PointXY(points.maxOf { it.x } + group.x, points.maxOf { it.y } + group.y)
    }

    /** 図形を囲む点。文字は基準点と向きによらず収まるように、長さの分だけ四方へ広げる。 */
    private fun corners(prim: DrawPrim): List<PointXY> {
        fun around(p: PointXY, r: Double) = listOf(PointXY(p.x - r, p.y - r), PointXY(p.x + r, p.y + r))
        return when (prim) {
            is DrawPrim.Line -> listOf(prim.p1, prim.p2)
            is DrawPrim.Circle -> around(prim.center, prim.size.toDouble())
            is DrawPrim.Text -> around(prim.pos, prim.size * maxOf(1.0, sjisByteLength(prim.text) * 0.5))
            is DrawPrim.Hatch -> prim.points
            is DrawPrim.Rect -> error("紙面の図形は線にしてから渡す")
        }
    }

    private fun denominator(part: PaperPart): String {
        val den = 1000 / part.mmPerUnit
        val whole = den.roundToLong()
        return if (abs(den - whole) < 0.005) "$whole" else fixed(den, 2)
    }

    private fun body(prim: DrawPrim, layer: Int, k: Double): String? = when (prim) {
        is DrawPrim.Line -> "line_feature('$layer','${colourOf(prim)}','1','$NORMAL'," +
            "${point(prim.p1, k)},${point(prim.p2, k)})"
        is DrawPrim.Circle -> "circle_feature('$layer','${colourOf(prim)}','1','$THIN'," +
            "${point(prim.center, k)},'${number(prim.size * k)}')"
        is DrawPrim.Text -> if (prim.text.isBlank()) null else {
            val height = prim.size * k
            val angle = (prim.angle % 360 + 360) % 360
            "text_string_feature('$layer','${colourOf(prim)}','1',${quoted(prim.text)},${point(prim.pos, k)}," +
                "'${number(height)}','${number(sjisByteLength(prim.text) * height * 0.5)}','0.00'," +
                "'${number(angle)}','0.00','${corner(prim)}','1')"
        }
        is DrawPrim.Hatch -> null
        is DrawPrim.Rect -> error("紙面の図形は線にしてから渡す")
    }

    private fun point(p: PointXY, k: Double) = "'${number(p.x * k)}','${number(p.y * k)}'"

    /** 文字の基準点: 1 左下 2 中下 3 右下 / 4 左中 … / 7 左上 …。DXF の基準線 (0) は下とみなす。 */
    private fun corner(text: DrawPrim.Text): Int {
        val row = when (text.alignV) { 2 -> 1; 3 -> 2; else -> 0 }
        return 1 + text.alignH.coerceIn(0, 2) + row * 3
    }

    private fun layerOf(kind: PaperPart.Kind, prim: DrawPrim) = when (kind) {
        PaperPart.Kind.FRAME -> "C-TTL"
        PaperPart.Kind.TITLE -> "C-TTL-FRAM"
        else -> if (colourOf(prim) == RED) "C-STR" else "C-BGD"
    }

    /** DXF の色番号 → SXF の既定色。塗りは RGB で別に持つので null。 */
    private fun colourOf(prim: DrawPrim): Int? = when (prim) {
        is DrawPrim.Line -> prim.color
        is DrawPrim.Circle -> prim.color
        is DrawPrim.Text -> prim.color
        is DrawPrim.Rect -> prim.color
        is DrawPrim.Hatch -> null
    }?.let { aci ->
        when (aci) { 1 -> RED; 2 -> 5; 3 -> 3; 4 -> 7; 5 -> 4; 6 -> 6; 8 -> 16; 9 -> 15; else -> WHITE }
    }

    companion object {
        /** 枠・表題欄・位置図の部分図の名前。 */
        const val PAPER_PART = "図枠"

        /** 切り分けない全体図の部分図の名前。 */
        const val MODEL_PART = "全体図"

        /** 並べた図面枠・全体図の間 (mm)。DXF をモデル空間へ並べる時と同じ。 */
        const val SHEET_GAP = 20.0
        private const val MARGIN = 10.0
        private const val CAPTION_MM = 5.0

        /** 面積計算表の部分図の名前。 */
        const val CALCULATION_PART = "面積計算表"

        // 提出図面と同じレイヤ名: 輪郭・タイトル、表題欄、赤い図形、それ以外
        private val LAYERS = listOf("C-TTL", "C-TTL-FRAM", "C-BGD", "C-STR")
        private val COLOUR_NAMES = listOf("black", "red", "green", "blue", "yellow", "magenta", "cyan", "white",
            "deeppink", "brown", "orange", "lightgreen", "lightblue", "lavender", "lightgray", "darkgray")
        private const val RED = 2
        private const val WHITE = 8

        /** user_defined_colour_feature は宣言順に 17 番から。 */
        private const val FIRST_USER_COLOUR = 17

        // DXF と同じ線の太さ: 円は 0.13 mm、線は既定の 0.25 mm。
        // 色と同じく線幅も固定番号 (1=0.13 2=0.18 3=0.25 …) で、宣言の順番ではない
        private val WIDTHS_MM = listOf("0.130000", "0.250000")
        private const val THIN = 1
        private const val NORMAL = 3
        private val PAPER_NAMES = listOf("A0", "A1", "A2", "A3", "A4")
        private const val FREE_SIZE = 9

        private fun number(x: Double) = fixed(x, 6)

        /** 小数点以下 [digits] 桁の 10 進表記 (指数表記にしない)。 */
        internal fun fixed(x: Double, digits: Int): String {
            var one = 1L
            repeat(digits) { one *= 10 }
            val whole = abs(x).toLong()
            var fraction = ((abs(x) - whole) * one).roundToLong()
            val carry = if (fraction >= one) { fraction -= one; 1 } else 0
            val sign = if (x < 0 && (whole + carry > 0 || fraction > 0)) "-" else ""
            return sign + (whole + carry) + "." + fraction.toString().padStart(digits, '0')
        }

        // ' と \ は SXF の文字列の区切りに使われるので全角に替える
        private fun quoted(text: String) = "\\'" + text.replace('\'', '’').replace('\\', '￥') + "\\'"

        /** ISO 10303-21 のヘッダの文字列。英数字以外は \X2\ (UTF-16) で書く。 */
        internal fun headerText(text: String): String {
            val out = StringBuilder()
            var wide = false
            for (c in text) {
                val plain = c in ' '..'~' && c != '\'' && c != '\\'
                if (plain && wide) out.append("\\X0\\")
                if (!plain && !wide) out.append("\\X2\\")
                wide = !plain
                if (plain) out.append(c) else out.append(c.code.toString(16).uppercase().padStart(4, '0'))
            }
            if (wide) out.append("\\X0\\")
            return out.toString()
        }
    }
}

/**
 * SJIS (CP932) エンコード時のバイト幅。ASCII と半角カナ = 1 byte、他 = 2 byte。
 * 旧実装 text.toByteArray(SJIS).size の pure 置換 (golden が同値性を証明)。
 * sumOf を使わないのは整数リテラルの overload 解決曖昧さ (KT-46360) 回避。
 */
fun sjisByteLength(text: String): Int {
    var bytes = 0
    for (c in text) bytes += if (c.code <= 0x7F || c.code in 0xFF61..0xFF9F) 1 else 2
    return bytes
}
