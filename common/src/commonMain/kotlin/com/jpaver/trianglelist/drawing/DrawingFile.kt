package com.jpaver.trianglelist.drawing

import com.jpaver.trianglelist.datamanager.CsvCodec

/** [Drawing] と CSV の行き来。ファイルの形は変えない。文字にするのは [CsvCodec]。 */
object DrawingFile {
    /** 読む。印は図形、控除の順に 1 から振る。控除と番号丸は、乗っている図形の中の位置に直す。 */
    fun read(doc: CsvCodec.CsvDoc): Drawing = TODO("solve 担当")

    /** 書く。前の版でも開けるよう、控除と番号丸は図面の座標に戻し、三角形の計算済みの列も埋める。 */
    fun write(drawing: Drawing): CsvCodec.CsvDoc = TODO("solve 担当")
}
