package com.jpaver.trianglelist.datamanager

import com.jpaver.trianglelist.editmodel.DeductionList
import com.jpaver.trianglelist.editmodel.EditList
import com.jpaver.trianglelist.editmodel.Rectangle
import com.jpaver.trianglelist.editmodel.Triangle
import com.jpaver.trianglelist.editmodel.TriangleList
import org.apache.poi.common.usermodel.HyperlinkType
import org.apache.poi.openxml4j.exceptions.OpenXML4JRuntimeException
import org.apache.poi.ss.usermodel.*
import org.apache.poi.xssf.usermodel.XSSFHyperlink
import org.apache.poi.xssf.usermodel.XSSFRow
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream


class XlsxWriter() {
    val wb = XSSFWorkbook()
    val sheet = wb.createSheet()
    val rowStart = 2
    val rowsizer = 1.25f
    val format1 = wb.createDataFormat()
    val styleC = wb.createCellStyle()
    val styleTitle = wb.createCellStyle()
    val styleDigit = wb.createCellStyle()
    val styleCRed = wb.createCellStyle()
    val styleDigitRed = wb.createCellStyle()


    //val rowTitle = sheet.createRow( rowStart - 1 )
    //val rowRosenmei = sheet.createRow( rowStart )
    val rowHeader = sheet.createRow( rowStart + 1 )
    val fontRed = wb.createFont()
    val fontAuto = wb.createFont()

    init {
        val border = BorderStyle.THIN
        val borderless = BorderStyle.NONE
        val alignC = HorizontalAlignment.CENTER

        styleDigit.setDataFormat(format1.getFormat("0.00"))
        setStyle( styleDigit, alignC, border )
        setStyle( styleC, alignC, border )
        setStyle( styleTitle, alignC, borderless )

        fontRed.color = IndexedColors.RED.index
        fontAuto.color = IndexedColors.BLACK.index

        styleDigitRed.setDataFormat(format1.getFormat("0.00"))
        setStyle( styleDigitRed, alignC, border )
        setStyle( styleCRed, alignC, border )
        styleCRed.setFont(fontRed)
        styleDigitRed.setFont(fontRed)

        // 複数の列の幅を設定する関数を呼び出す
        setColumnWidths(sheet, intArrayOf(0, 1, 2, 3, 4, 5), intArrayOf( 2, 12, 8, 8, 8, 12 ))

    }

    // 複数の列の幅を設定する関数
    fun setColumnWidths(sheet: Sheet, columnIndexes: IntArray, columnWidths: IntArray) {
        for (i in columnIndexes.indices) {
            sheet.setColumnWidth(columnIndexes[i], 256 * columnWidths[i])
        }
    }

    private fun displayWidth(text: String): Int =
        text.sumOf { if (it.code <= 0x7F) 1 else 2 }

    private fun fitColumn1Width() {
        val needed = (0..sheet.lastRowNum).maxOfOrNull { r ->
            val cell = sheet.getRow(r)?.getCell(1)
            if (cell != null && cell.cellType == CellType.STRING) displayWidth(cell.stringCellValue) + 4 else 0
        } ?: 12
        if (needed > 12) sheet.setColumnWidth(1, 256 * needed)
    }

    fun setStyle( style: CellStyle, align: HorizontalAlignment, border: BorderStyle ){
        style.alignment = align
        style.borderBottom = border
    }

    fun writeRow(rownum: Int, string: String, style: CellStyle, link: XSSFHyperlink? = null ){
        val row = sheet.createRow( rownum )
        row.heightInPoints  = rowHeader.heightInPoints * rowsizer

        val Cell = row.createCell(3)
        Cell.setCellValue( string )

        Cell.setCellStyle(style)

        if(link != null ) Cell.hyperlink = link

    }

    fun writeRow(  rownum: Int, style: CellStyle, vararg strings: String ){

        val row = sheet.createRow( rownum )
        row.heightInPoints  = rowHeader.heightInPoints * rowsizer

        strings.forEachIndexed() { index, _ ->
            val cells = row.createCell( index + 1 )
            cells.setCellValue(strings[index])

            cells.setCellStyle(style)
        }

    }

    fun writeBody(rownum: Int, list: TriangleList) = writeBody( rownum, (1..list.size()).map { list.get(it) } )

    private fun writeBody(rownum: Int, list: List<Triangle>){
        for( i in list.indices ){
            val rowBody = sheet.createRow(rownum + i )
            rowBody.heightInPoints  = rowHeader.heightInPoints * rowsizer
            val rn = rownum + 1 + i
            val lsum = "(0.5*(C" + rn + "+D" + rn + "+E" + rn + "))"
            val lenAround = Math.round( list[i].lengthA.toDouble() * 100 ) * 0.01
            val lenBround = Math.round( list[i].lengthB.toDouble() * 100 ) * 0.01
            val lenCround = Math.round( list[i].lengthC.toDouble() * 100 ) * 0.01
            val cells = arrayOf(
                rowBody.createCell(1),
                rowBody.createCell(2),
                rowBody.createCell(3),
                rowBody.createCell(4),
                rowBody.createCell(5)
            )
            cells[0].setCellValue( list[i].mynumber.toDouble() )
            cells[1].setCellValue( lenAround )
            cells[2].setCellValue( lenBround )
            cells[3].setCellValue( lenCround )
            cells[4].setCellFormula( "ROUND((("+ lsum + "*(" + lsum + "-C" + rn + ")*(" + lsum + "-D" + rn + ")*(" + lsum + "-E" + rn + "))^0.5),2)" )

            cells[0].cellType = CellType.NUMERIC
            cells[0].setCellStyle(styleC)
            cells[1].setCellStyle(styleDigit)
            cells[2].setCellStyle(styleDigit)
            cells[3].setCellStyle(styleDigit)
            cells[4].setCellStyle(styleDigit)
        }
    }

    fun writeBody(rownum: Int, list: DeductionList){
        for( i in 0 until list.size() ){
            val rowBody = sheet.createRow(rownum + i )
            rowBody.heightInPoints  = rowHeader.heightInPoints * rowsizer
            val rowcounter = rownum + 1 + i
            val element = list.get(i+1)
            val lenXround = Math.round( element.lengthX.toDouble() * 100 ) * 0.01
            val lenYround = Math.round( element.lengthY.toDouble() * 100 ) * 0.01
            val formula = arrayOf(
                "-C" + rowcounter + "*D" + rowcounter,
                "-(C" + rowcounter + "*0.5)*(C" + rowcounter + "*0.5)*3.14"
            )

            val cells = arrayOf(
                rowBody.createCell(1),
                rowBody.createCell(2),
                rowBody.createCell(3),
                rowBody.createCell(4),
                rowBody.createCell(5)
            )
            cells[0].setCellValue( element.get_number_name_samecount() )
            cells[1].setCellValue( lenXround )
            cells[2].setCellValue( lenYround )
            cells[3].setCellValue( element.typestring )
            cells[4].setCellFormula( "ROUND(" + formula[element.typenum] + ",2)" )


            cells[0].setCellStyle(styleCRed)
            cells[1].setCellStyle(styleDigitRed)
            cells[2].setCellStyle(styleDigitRed)
            cells[3].setCellStyle(styleCRed)
            cells[4].setCellStyle(styleDigitRed)
        }
    }

    /** 台形の行。面積は (下底 + 上底) × 高さ ÷ 2。 */
    private fun writeRectangles(rownum: Int, list: List<Rectangle>){
        list.forEachIndexed { i, rect ->
            val row = sheet.createRow( rownum + i )
            row.heightInPoints = rowHeader.heightInPoints * rowsizer
            val rn = rownum + 1 + i
            row.createCell(1).apply { setCellValue( rect.mynumber.toDouble() ); setCellStyle(styleC) }
            listOf( rect.widthA, rect.widthB, rect.height ).forEachIndexed { c, length ->
                row.createCell(2 + c).apply { setCellValue( Math.round( length * 100 ) * 0.01 ); setCellStyle(styleDigit) }
            }
            row.createCell(5).apply { setCellFormula( "ROUND((C$rn+D$rn)*E$rn/2,2)" ); setCellStyle(styleDigit) }
        }
    }

    private fun writeSum(rownum: Int, title: String, formula: String, style: CellStyle){
        val row = sheet.createRow( rownum )
        row.heightInPoints = rowHeader.heightInPoints * rowsizer
        createCellValues(row, intArrayOf(1,2,3,4), arrayOf(title,"","",""), style)
        row.createCell(5).apply { setCellFormula( formula ); setCellStyle(style) }
    }

    /**
     * 台形のある図面の表。三角形・台形・台形から先の三角形・控除の順に、あるものだけを見出しと小計付きで並べ、
     * 最後に小計を足した合計を書く。合計の行番号 (0 から) を返す。
     */
    private fun writeMixed(trilist: TriangleList, mixed: MixedShapes, dedlist: DeductionList): Int {
        val subtotals = mutableListOf<Int>()
        var row = 3
        fun section(size: Int, header: Array<String>, style: CellStyle, body: (Int) -> Unit) {
            if (size == 0) return
            writeRow( row, style, *header )
            body( row + 1 )
            val sum = row + 1 + size
            writeSum( sum, "小計(${subtotals.size + 1})", "SUM(F${row + 2}:F$sum)", if (style === styleCRed) styleDigitRed else styleDigit )
            subtotals += sum
            row = sum + 1
        }
        val sides = arrayOf("番号","辺長A","辺長B","辺長C","面積")
        section( trilist.size(), sides, styleC ) { writeBody( it, trilist ) }
        section( mixed.rectangles.size, arrayOf("番号","下底","上底","高さ","面積"), styleC ) { writeRectangles( it, mixed.rectangles ) }
        section( mixed.triangles.size, sides, styleC ) { writeBody( it, mixed.triangles ) }
        if (dedlist.size() > 0) writeRow( row++, "面積控除", styleCRed )
        section( dedlist.size(), arrayOf("名称","寸法１","寸法２","形状","面積"), styleCRed ) { writeBody( it, dedlist ) }
        writeSum( row, "合計" + subtotals.indices.joinToString("+") { "(${it + 1})" }, subtotals.joinToString("+") { "F${it + 1}" }, styleDigit )
        return row
    }

    fun writeGoukei(rownum: Int, list: EditList<*>, string: String, formulaid: Int, style: CellStyle ){
        val sumstart = rownum + 1
        val sumend = rownum + list.size()
        val beforesyoukei = sumstart-4
        val nextsyoukei = sumend
        val formula = arrayOf(
            "sum(" + "F" + sumstart + ":F" + sumend + ")",
            "F" + beforesyoukei + "+F" + nextsyoukei
        )

        val rowSum = sheet.createRow( sumend )
        rowSum.heightInPoints = rowHeader.heightInPoints * rowsizer

        // 複数のセルを一度に生成する
        createCellValues(rowSum, intArrayOf(1,2,3,4), arrayOf(string,"","",""), style)

        val GCell5 = rowSum.createCell(5)
        GCell5.setCellFormula( formula[formulaid]  )
        GCell5.setCellStyle(style)
    }

    private fun createCellValues(
        rowSum: XSSFRow,
        columnIndexes: IntArray,
        stringArray: Array<String>,
        style: CellStyle
    ) {
        for (i in columnIndexes.indices) {
            val GCell1 = rowSum.createCell(columnIndexes[i])
            GCell1.setCellValue(stringArray[i])
            GCell1.setCellStyle(style)
        }
    }

    fun writeDedList( rowStartD: Int, dedlist: DeductionList){

        writeRow( rowStartD, "面積控除", styleCRed )
        writeRow( rowStartD+1, styleCRed, "名称","寸法１","寸法２","形状","面積" )
        writeBody( rowStartD+2, dedlist )
        writeGoukei( rowStartD+2, dedlist, "小計(2)", 0, styleCRed )
        writeGoukei( rowStartD+3, dedlist, "合計(1)+(2)", 1, styleC )

    }

    @Throws(IOException::class)
    fun write(content: OutputStream, trilist: TriangleList, dedlist: DeductionList, rosenmei: String, mixed: MixedShapes = MixedShapes.EMPTY ){
        wb.use { workbook ->
            content.use { out ->
                writeRow( 1, "面 積 計 算 書", styleTitle )
                writeRow( 2, rosenmei, styleTitle )
                val endrow = if (mixed.isEmpty) {
                    writeRow( 3, styleC, "番号","辺長A","辺長B","辺長C","面積" )

                    writeBody( 4, trilist )
                    writeGoukei( 4, trilist, "小計(1)", 0, styleC )

                    if(dedlist.size()>0) writeDedList(4 + trilist.size() + 1, dedlist )
                    4 + trilist.size() + 1 + dedlist.size() + 4
                } else writeMixed( trilist, mixed, dedlist ) + 1

                val ch = workbook.getCreationHelper()
                val link = ch.createHyperlink(HyperlinkType.URL)
                link.setAddress("http://poi.apache.org")
                writeRow( endrow + 1,"( This .xlsx file was exported by Apache POI )", styleTitle )
                writeRow( endrow + 2,"( http://poi.apache.org )", styleTitle, link )

                fitColumn1Width()

                val buffer = ByteArrayOutputStream()
                try {
                    workbook.write( buffer )
                } catch (e: OpenXML4JRuntimeException) {
                    throw IOException(e.message ?: "Failed to write XLSX", e)
                }
                out.write( buffer.toByteArray() )
                out.flush()
            }
        }
    }

}