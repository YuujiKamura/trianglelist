package com.jpaver.trianglelist.drawing

/*
 * 路線を「測点ごとの延長と左右の幅員」で持ち、図面 ([Drawing]) に展開する。
 */

/**
 * 測点から次の測点までの 1 区間。
 * @property name 起点の測点名。
 * @property leftStart 起点側の幅員。左右に分けない区間では、これが全幅。
 * @property rightStart 右の幅員。0 (終点側も 0) なら左右に分けない。
 * @property align 左右に分けない区間の寄せ (0 左 1 中央 2 右)。左右に分ける区間では、中心線が直角になる寄せに決まるので使わない。
 */
data class StationSpan(
    val name: String,
    val length: Float,
    val leftStart: Float,
    val leftEnd: Float,
    val rightStart: Float = 0f,
    val rightEnd: Float = 0f,
    val align: Int = 1,
) {
    val hasRight: Boolean get() = rightStart > 0f

    init {
        require(length > 0f) { "延長は正の値: $length" }
        require(leftStart > 0f && leftEnd > 0f) { "左の幅員は正の値: $leftStart, $leftEnd" }
        require(rightStart > 0f && rightEnd > 0f || rightStart == 0f && rightEnd == 0f) { "右の幅員は両端とも正の値か、両端とも 0: $rightStart, $rightEnd" }
        require(align in 0..2) { "寄せは 0, 1, 2: $align" }
    }
}

/** 起点から順に並べた区間。左の台形が前の区間の左の台形の先に続き、右の台形は左の台形の横腹に付く。 */
data class StationRoad(val spans: List<StationSpan>) {
    fun toDrawing(): Drawing {
        val figures = mutableListOf<Figure>()
        fun add(shape: Shape.Trapezoid, joint: Joint?, name: String = ""): ItemId {
            val id = ItemId(figures.size + 1)
            figures += Figure(id, formOf(shape, joint), name = name)
            return id
        }
        var previous: Pair<ItemId, Float>? = null // 前の区間の左の台形と、その終点側の幅
        for (span in spans) {
            val align = if (span.hasRight) LEFT_ALIGN else span.align
            val joint = previous?.let { (parent, width) ->
                // 幅が違う (段差) 時は、中心線の側をそろえる
                Joint(parent, FAR_SIDE, if (width == span.leftStart) Joint.Fit.Shared else Joint.Fit.Stepped, align)
            }
            val left = add(Shape.Trapezoid(span.leftStart, span.leftEnd, span.length, align), joint, span.name)
            if (span.hasRight) add(
                Shape.Trapezoid(span.rightStart, span.rightEnd, span.length, RIGHT_ALIGN, RIGHT_OWN_SIDE),
                Joint(left, LEFT_CENTER_SIDE),
            )
            previous = left to span.leftEnd
        }
        return Drawing(figures = figures, nextId = figures.size + 1)
    }

    private companion object {
        const val FAR_SIDE = 2

        // 左の台形は右の横腹 (辺 3) が直角、右の台形は左の横腹 (辺 1) が直角。この 2 辺が中心線になる
        const val LEFT_ALIGN = 2
        const val LEFT_CENTER_SIDE = 3
        const val RIGHT_ALIGN = 0
        const val RIGHT_OWN_SIDE = 1
    }
}
