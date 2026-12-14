package com.jpaver.trianglelist.editmodel

// java.lang.Cloneable マーカーは JVM 専用かつ clone() override も無く実質無意味だったため、
// wasmJs 追加に伴い外した (挙動不変)
class OutlineList(var trianglelist: TriangleList) {

    val trilist = trianglelist.trilist
    var outlineStr_ = ArrayList<String>()
    val pointlist = ArrayList<com.example.trilib.PointXY>()
    var outlineIndex = ArrayList<Int>()

    init{
    }

    fun compare(_target1: com.example.trilib.PointXY, _target2: com.example.trilib.PointXY): com.example.trilib.PointXY {
        if (trilist.isEmpty()) {
            println("outlinelist.compare: trilist is empty, returning _target1")
            return _target1
        }

        if (pointlist.isEmpty()) traceForward(0, 0, trilist[0])

        val targetOne = find(_target1)
        val targetTwo = find(_target2)

        if (targetOne == null || targetTwo == null) {
            println("outlinelist.compare: one or both targets not found, returning _target1")
            return _target1
        }

        val angle1 = calcAngle(targetOne)
        val angle2 = calcAngle(targetTwo)
        return if (angle1 <= angle2) targetTwo else targetOne
    }

    fun calcAngle(target: com.example.trilib.PointXY): Double {
        val result = find(target) ?: return 0.0
        val index = pointlist.indexOf(result)

        if (index == -1 || pointlist.size < 3) return 0.0 // リストに十分な要素がない、または見つからない場合

        // リストが閉じていると仮定して、前後のポイントのインデックスを計算
        val prevIndex = if (index > 0) index - 1 else pointlist.size - 1
        val nextIndex = if (index < pointlist.size - 1) index + 1 else 0

        val prevPoint = pointlist[prevIndex]
        val nextPoint = pointlist[nextIndex]

        // prevPoint、result（現在のポイント）、nextPointを使って角度を計算
        // 360単位の角度を得る
        return prevPoint.calcAngle360( result, nextPoint)
    }

    fun find(target: com.example.trilib.PointXY): com.example.trilib.PointXY? {
        return pointlist.firstOrNull { pointXY ->
            target.nearBy( pointXY, 0.05)
        }
    }

    fun traceForward(startindex: Int, origin: Int, triangle: Triangle): ArrayList<com.example.trilib.PointXY>?
    {
        if (startindex < 0 || startindex >= trilist.size) return null
        // AB点を取る。
        // B辺接続があれば、そっち方向に自身を呼び出す
        addPoint(triangle.pointAB, "ab,", pointlist, triangle)
        traceOrNot(triangle.nodeB, origin)
        // BC点を取る。
        // C辺接続があれば、そっち方向に自身を呼び出す
        addPoint(triangle.pointBC, "bc,", pointlist, triangle)
        traceOrNot(triangle.nodeC, origin)
        // どっちもなければ折り返し
        traceBackward(origin, pointlist, triangle)
        return pointlist
    }

    fun addPoint(pt: com.example.trilib.PointXY, strSide: String, pointlist: ArrayList<com.example.trilib.PointXY>, triangle: Triangle?) {
        if (triangle != null && notHave(pt, pointlist)) {
            pointlist.add(pt)
            outlineStr_.add(triangle.mynumber.toString() + strSide)
            outlineIndex.add(triangle.mynumber)
        }
    }

    // 同じポイントは二ついらない
    private fun notHave(target: com.example.trilib.PointXY, pointarray: ArrayList<com.example.trilib.PointXY>): Boolean {
        for (i in pointarray.indices){
            if( target.nearBy(pointarray[i], 0.005) ) return false
        }
        return true
    }

    fun traceOrNot(triangle: Triangle?, origin: Int) {
        if (triangle != null && !triangle.getIsFloating && !triangle.getIsColored)
            traceForward(triangle.mynumber - 1, origin, triangle )
    }


    fun traceBackward(origin: Int, pointlist: ArrayList<com.example.trilib.PointXY>, triangle: Triangle)
    {
        // 派生（ふたつとも接続）していたらそっちに伸びる、フロート接続だったり、すでに持っている点を見つけたらスルー
        branchOrNot(triangle, origin, pointlist)
        //BC点を取る。すでにあったらキャンセル
        addPoint(triangle.pointBC, "bc,", pointlist, triangle)
        //CA点を取る。すでにあったらキャンセル
        addPoint(triangle.point[0], "ca,", pointlist, triangle)
        //AB点を取る。すでにあったらキャンセル
        addPoint(triangle.pointAB, "ab,", pointlist, triangle)
        // 0まで戻る。同じ色でない時はリターン
        if (triangle.mynumber <= triangle.parentnumber) return
        if (triangle.nodeA != null && !triangle.getIsColored && !triangle.getIsFloating)
            traceBackward(origin, pointlist, triangle.nodeA!!)
    }

    fun branchOrNot(triangle: Triangle, origin: Int, olp: ArrayList<com.example.trilib.PointXY>) {
        if (triangle.nodeB != null && triangle.nodeC != null)
            if (notHave(triangle.nodeC!!.point[0], olp)
                && !triangle.nodeC!!.getIsFloating
                && !triangle.nodeC!!.getIsColored //??? trueになってたりするのでコメントアウト。->getterを別名にしたら良くなった
                )
                traceForward(triangle.nodeC!!.mynumber - 1, origin, triangle.nodeC!!)
    }

}