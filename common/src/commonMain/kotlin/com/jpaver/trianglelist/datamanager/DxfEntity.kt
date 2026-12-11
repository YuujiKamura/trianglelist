package com.jpaver.trianglelist.datamanager

import com.example.trilib.PointXY
import com.jpaver.trianglelist.viewmodel.formattedString

class DxfEntity(
    private val handleGen: HandleGen,
    private var unitscale_: Float,
    private var activeLayer: String = "0",
    private val preciseModelTextHeight: Boolean = false,
) {
    private var ownerHandle: String = "36"
    private var isPaperSpace: Boolean = false
    private var handleSink: MutableList<String>? = null

    private fun paperSpacePrefix(): String = if (isPaperSpace) "67\n1\n" else ""

    fun writeTextHV(
        writer: Appendable,
        text: String,
        point: PointXY,
        color: Int,
        textsize: Float,
        alignH: Int,
        alignV: Int,
        angle: Double
    ) {
        var x = point.x * unitscale_
        var y = point.y * unitscale_
        val ts = textsize * unitscale_

        // Offset adjustment for vertical alignment
        if (alignV == 3) {
            if (angle < 0) {
                x -= 50f
                y -= 50f
            }
        }

        val handle = handleGen.new()
        handleSink?.add(handle)
        val heightStr = if (isPaperSpace || preciseModelTextHeight) ts.formattedString(2) else ts.formattedString(0)

        val styleName = if (isPaperSpace) "Standard" else "DimStandard"
        writer.append("0\nTEXT\n5\n$handle\n330\n$ownerHandle\n100\nAcDbEntity\n")
        if (isPaperSpace) writer.append("67\n1\n")
        writer.append("8\n$activeLayer\n62\n$color\n100\nAcDbText\n10\n$x\n20\n$y\n30\n0.0\n40\n$heightStr\n1\n$text\n41\n1.00\n7\n$styleName\n72\n$alignH\n11\n$x\n21\n$y\n31\n0.0\n50\n$angle\n51\n0.0\n100\nAcDbText\n73\n$alignV\n")
    }

    fun writeLine(
        writer: Appendable,
        p1: PointXY,
        p2: PointXY,
        color: Int
    ) {
        val ax = p1.x * unitscale_
        val ay = p1.y * unitscale_
        val bx = p2.x * unitscale_
        val by = p2.y * unitscale_

        val handle = handleGen.new()
        handleSink?.add(handle)

        writer.append("0\nLINE\n5\n$handle\n330\n$ownerHandle\n100\nAcDbEntity\n")
        if (isPaperSpace) writer.append("67\n1\n")
        writer.append("8\n$activeLayer\n100\nAcDbLine\n370\n-3\n10\n$ax\n20\n$ay\n30\n0.0\n11\n$bx\n21\n$by\n31\n0.0\n62\n$color\n")
    }

    fun writeCircle(
        writer: Appendable,
        point: PointXY,
        size: Float,
        color: Int
    ) {
        val x = point.x * unitscale_
        val y = point.y * unitscale_
        val s = size * unitscale_

        val handle = handleGen.new()
        handleSink?.add(handle)

        writer.append("0\nCIRCLE\n5\n$handle\n330\n$ownerHandle\n100\nAcDbEntity\n")
        if (isPaperSpace) writer.append("67\n1\n")
        writer.append("8\n$activeLayer\n62\n$color\n370\n13\n100\nAcDbCircle\n10\n$x\n20\n$y\n30\n0.0\n40\n$s\n")
    }

    fun writeTextAndLine(
        writer: Appendable,
        st: String,
        p1: PointXY,
        p2: PointXY,
        textsize: Float
    ) {
        writeTextHV(writer, st, p1.plus(textsize.toDouble(), textsize.toDouble() * 0.2), 1, textsize, 0, 1, 0.0)
        writeLine(writer, p1, p2, 1)
    }

    fun writeDXFTriHatch(
        writer: Appendable,
        array: ArrayList<PointXY>,
        color: Int,
        sixtytwo: Int
    ) {
        val handle = handleGen.new()

        writer.append("""
            0
            HATCH
            5
            $handle
            100
            AcDbEntity
            8
            C-COL-COL1
            62
            $sixtytwo
            420
            $color
            370
            -3
            100
            AcDbHatch
            10
            0.0
            20
            0.0
            30
            0.0
            2
            SOLID
            70
            1
            71
            0
            91
            1
            92
            1
            93
            ${array.size}
            
        """.trimIndent())

        for (index in 0 until array.size) {
            if (index + 1 < array.size) {
                writer.append("""
                72
                1
                10
                ${array[index].x * unitscale_}
                20
                ${(array[index].y * unitscale_)}                
                11
                ${(array[index + 1].x * unitscale_)}
                21
                ${(array[index + 1].y * unitscale_)}                
            """.trimIndent())
                writer.append('\n')
            }
        }

        writer.append("""
            97
            0
            75
            0
            76
            1
            98
            1
            10
            0.0
            20
            0.0
            
        """.trimIndent())
    }

    fun writeDXFTriOutlines(
        writer: Appendable,
        array: ArrayList<PointXY>
    ) {
        val handle = handleGen.new()

        writer.append("""
            0
            LWPOLYLINE
            5
            $handle
            100
            AcDbEntity
            8
            C-COL-COL1
            100
            AcDbPolyline
            370
            13
            90
            ${array.size}
            70
            1
            43
            0.0
        """.trimIndent())
        writer.append('\n')

        for (index in 0 until array.size) {
            writer.append("""
                10
                ${(array[index].x * unitscale_)}
                20
                ${(array[index].y * unitscale_)}                
            """.trimIndent())
            writer.append('\n')
        }
    }

    /**
     * ペーパー空間の矩形ベタ塗り HATCH (タイトル枠背面マスク C-TTL-MASK 等)。
     * R2000 (AC1015) で true_color(420) に頼らず純白を出すため ACI 255 を使用する。
     */
    fun writePaperSolidRectHatch(
        writer: Appendable,
        x1: Double,
        y1: Double,
        x2: Double,
        y2: Double,
        color: Int = 255
    ): String {
        val handle = handleGen.new()
        handleSink?.add(handle)
        writer.append("0\nHATCH\n5\n$handle\n330\n$ownerHandle\n100\nAcDbEntity\n")
        if (isPaperSpace) writer.append("67\n1\n")
        // ACI 255 is white in AutoCAD but black in CADWe'll; true color (420) pins it white everywhere.
        val trueColor = if (color == 255) "420\n16777215\n" else ""
        writer.append("8\n$activeLayer\n62\n$color\n$trueColor" + "100\nAcDbHatch\n10\n0.0\n20\n0.0\n30\n0.0\n210\n0.0\n220\n0.0\n230\n1.0\n2\nSOLID\n70\n1\n71\n0\n91\n1\n92\n2\n72\n0\n73\n1\n93\n4\n10\n$x1\n20\n$y1\n10\n$x2\n20\n$y1\n10\n$x2\n20\n$y2\n10\n$x1\n20\n$y2\n97\n0\n75\n0\n76\n1\n98\n0\n")
        return handle
    }

    // Setter methods for updating values
    fun setUnitScale(unitscale: Float) {
        this.unitscale_ = unitscale
    }

    fun setActiveLayer(layer: String) {
        this.activeLayer = layer
    }

    fun setPaperSpaceContext(owner: String, paperSpace: Boolean, sink: MutableList<String>? = null) {
        this.ownerHandle = owner
        this.isPaperSpace = paperSpace
        this.handleSink = sink
    }
}
