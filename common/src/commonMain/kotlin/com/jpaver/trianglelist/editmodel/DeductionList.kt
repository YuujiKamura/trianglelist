package com.jpaver.trianglelist.editmodel

import com.jpaver.trianglelist.viewmodel.InputParameter

class DeductionList : EditList<Deduction>() {
    var dedlist_ = ArrayList<Deduction>()
    var current = 0
    var lastTapIndex_ = -1
    var myAngle = 0f
    fun scale(basepoint: com.example.trilib.PointXY?, sx: Float, sy: Float) {
        for (i in dedlist_.indices) {
            dedlist_[i].scale(basepoint!!, sx.toDouble(), sy.toDouble())
        }
    }

    fun setScale(s: Float) {
        for (i in dedlist_.indices) {
            dedlist_[i].myscale = s.toDouble()
        }
    }

    // 汎用的な処理を行う高階関数
    fun <T> doSomething(list: List<T>, action: (T) -> Unit) {
        list.forEach(action)
    }

    // scale関数はdoSomethingを使って定義
    fun scale(basepoint: com.example.trilib.PointXY, s: Float) {
        doSomething(dedlist_) { it.scale(basepoint, s.toDouble(), s.toDouble()) }
    }

    fun move(to: com.example.trilib.PointXY?) {
        for (i in dedlist_.indices) {
            dedlist_[i].move(to!!)
        }
    }

    companion object {
        const val INVALID_INDEX = -11
    }

    fun getTapIndex(tapP: com.example.trilib.PointXY?): Int {
        tapP ?: return INVALID_INDEX.also { lastTapIndex_ = it }

        dedlist_.forEachIndexed { index, deduction ->
            if (deduction.getTap(tapP)) return index.also { lastTapIndex_ = it }
        }

        return INVALID_INDEX.also { lastTapIndex_ = it }
    }


    override fun clone(): DeductionList {
        val b = DeductionList()
        for (i in dedlist_.indices) {
            b.add(dedlist_[i].clone())
        }
        b.lastTapIndex_ = lastTapIndex_
        return b
    }

    fun rotate(bp: com.example.trilib.PointXY?, angle: Float) {
        myAngle += angle
        for (i in dedlist_.indices) {
            dedlist_[i].rotate(bp!!, angle.toDouble())
        }
    }

    /** 引く面積。表に載る控除は全部引く (図形の外に置いたものも。計算書・題名・図面で同じ)。 */
    override fun getArea(): Float = dedlist_.sumOf { it.getArea().toDouble() }.toFloat()

    override fun addCurrent(num: Int): Int {
        current = current + num
        return current
    }

    override fun retrieveCurrent(): Int {
        return current
    }

    fun clear() {
        dedlist_.clear()
    }

    fun add(deduction: Deduction) {
        deduction.setInfo( searchSameDed(deduction) )

        dedlist_.add(deduction)
        current = dedlist_.size
    }


    fun add(dp: InputParameter) {
        val deduction = Deduction(dp)
        add(deduction)

    }

    fun searchSameDed(deduction: Deduction): Int {
        return dedlist_.count { it.verify(deduction) }
    }


    override operator fun get(num: Int): Deduction {
        return if (num < 1 || num > dedlist_.size) Deduction() else getDeduction(num)!!
    }

    override fun getParams(num: Int): InputParameter {
        return dedlist_[num - 1].getParams()
    }

    fun getDeduction(num: Int): Deduction? {
        return if (num < 1 || num > dedlist_.size) null else dedlist_[num - 1]
    }

    override fun size(): Int {
        return dedlist_.size
    }

    override fun remove(num: Int) {
        if (num < 1) return
        dedlist_.removeAt(num - 1)
        // 番号と、同じ控除の何個目か (「桝(2)」) を振り直す
        for (i in num - 1 until dedlist_.size) {
            val deduction = dedlist_[i]
            deduction.num = i + 1
            deduction.setInfo(dedlist_.take(i).count { it.verify(deduction) })
        }
        current = dedlist_.size
    }

    fun replace(parameter: InputParameter) {
        dedlist_[parameter.number-1].set(parameter)
    }

    fun replace(number: Int, ded: Deduction?) {
        if (ded == null) return

        if (number in 1..dedlist_.size) {
            dedlist_[number - 1] = ded
        } else {
            // インデックスが範囲外の場合の処理
            TriLog.e("DeductionList", "Index out of bounds: index=$number, size=${dedlist_.size}")
        }
    }

    override fun reverse(): DeductionList {
        val rev = DeductionList()
        var iBackward = dedlist_.size - 1
        for (i in dedlist_.indices) {
            rev.add(dedlist_[iBackward])
            rev.dedlist_[i].setNumAndInfo(i + 1)
            iBackward--
        }
        dedlist_ = rev.dedlist_
        return rev
    }
}
