package com.aicallradar.app

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup

/**
 * 칩처럼 폭이 제각각인 뷰를 한 줄에 채우다가 넘치면 다음 줄로 넘겨 주는 간단한 레이아웃.
 * HorizontalScrollView 안에서 오른쪽이 잘려 보이던 필터 칩을 두 줄로 자연스럽게 감싸기 위해 쓴다.
 */
class FlowLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : ViewGroup(context, attrs) {

    /** 줄과 줄 사이 간격(px). 칩 사이 가로 간격은 각 뷰의 오른쪽 마진을 쓴다. */
    var rowGap: Int = 0

    private val rows = ArrayList<ArrayList<View>>()
    private val rowHeights = ArrayList<Int>()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        rows.clear()
        rowHeights.clear()

        val widthSize = MeasureSpec.getSize(widthMeasureSpec)
        val limit = if (widthSize > 0) widthSize - paddingLeft - paddingRight else Int.MAX_VALUE

        var current = ArrayList<View>()
        var lineWidth = 0
        var lineHeight = 0
        var totalHeight = 0
        var maxLineWidth = 0

        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility == GONE) continue
            measureChildWithMargins(child, widthMeasureSpec, 0, heightMeasureSpec, 0)
            val lp = child.layoutParams as MarginLayoutParams
            val w = child.measuredWidth + lp.leftMargin + lp.rightMargin
            val h = child.measuredHeight + lp.topMargin + lp.bottomMargin
            if (current.isNotEmpty() && lineWidth + w > limit) {
                rows.add(current)
                rowHeights.add(lineHeight)
                maxLineWidth = maxOf(maxLineWidth, lineWidth)
                totalHeight += lineHeight + rowGap
                current = ArrayList()
                lineWidth = 0
                lineHeight = 0
            }
            current.add(child)
            lineWidth += w
            lineHeight = maxOf(lineHeight, h)
        }
        if (current.isNotEmpty()) {
            rows.add(current)
            rowHeights.add(lineHeight)
            maxLineWidth = maxOf(maxLineWidth, lineWidth)
            totalHeight += lineHeight
        }

        setMeasuredDimension(
            resolveSize(maxLineWidth + paddingLeft + paddingRight, widthMeasureSpec),
            resolveSize(totalHeight + paddingTop + paddingBottom, heightMeasureSpec)
        )
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        var y = paddingTop
        for ((index, row) in rows.withIndex()) {
            var x = paddingLeft
            for (child in row) {
                val lp = child.layoutParams as MarginLayoutParams
                val childLeft = x + lp.leftMargin
                val childTop = y + lp.topMargin
                child.layout(
                    childLeft,
                    childTop,
                    childLeft + child.measuredWidth,
                    childTop + child.measuredHeight
                )
                x += child.measuredWidth + lp.leftMargin + lp.rightMargin
            }
            y += rowHeights[index] + rowGap
        }
    }

    override fun generateLayoutParams(attrs: AttributeSet): LayoutParams =
        MarginLayoutParams(context, attrs)

    override fun generateDefaultLayoutParams(): LayoutParams =
        MarginLayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)

    override fun generateLayoutParams(p: LayoutParams): LayoutParams = MarginLayoutParams(p)

    override fun checkLayoutParams(p: LayoutParams): Boolean = p is MarginLayoutParams
}
