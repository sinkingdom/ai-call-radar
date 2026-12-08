package com.aicallradar.app

import android.app.Application
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 좁은 화면에서 필터 칩이 오른쪽으로 잘리지 않고 다음 줄로 감싸지는지 확인한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FlowLayoutTest {

    private val app: Application get() = RuntimeEnvironment.getApplication()

    private fun chip(widthPx: Int): TextView = TextView(app).apply {
        text = "칩"
        setPadding(24, 14, 24, 14)
        layoutParams = ViewGroup.MarginLayoutParams(widthPx, 40).apply { marginEnd = 6 }
    }

    private fun layout(widthPx: Int, heightsPx: Int, children: List<View>): FlowLayout {
        val flow = FlowLayout(app)
        flow.rowGap = 6
        children.forEach { flow.addView(it, it.layoutParams) }
        flow.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightsPx, View.MeasureSpec.AT_MOST)
        )
        flow.layout(0, 0, flow.measuredWidth, flow.measuredHeight)
        return flow
    }

    @Test
    fun chipsWrapInsteadOfBeingClipped() {
        val flow = layout(300, 400, listOf(chip(120), chip(120), chip(120)))

        val first = flow.getChildAt(0)
        val third = flow.getChildAt(2)
        // 두 칩(120+6)이 한 줄을 넘으므로 세 번째 칩은 아랫줄로 간다.
        assertTrue("세 번째 칩이 다음 줄에 있어야 한다", third.top >= first.bottom)
        assertEquals(0, first.top)
        // 모든 칩이 레이아웃 폭 안에 들어온다(오른쪽 잘림 없음).
        for (i in 0 until flow.childCount) {
            val c = flow.getChildAt(i)
            assertTrue("칩 $i 의 오른쪽 끝 ${c.right} 이 폭 ${flow.width} 을 넘음", c.right <= flow.width)
        }
        assertEquals(2, rowCount(flow))
    }

    @Test
    fun sixKakaoTypeChipsFitInTwoRowsOnNarrowPhone() {
        // 360dp 폰 - 화면 여백 16dp*2 - 카드 여백 16dp*2 ≈ 296dp. 칩 폭은 대략 이 값들.
        val widths = listOf(96, 104, 56, 72, 78, 84).map { it * 3 } // 360dp 기준 px(density 3)
        val flow = layout(296 * 3, 600, widths.map { chip(it) })

        for (i in 0 until flow.childCount) {
            val c = flow.getChildAt(i)
            assertTrue("칩 $i 오른쪽 ${c.right} 이 폭 ${flow.width} 을 넘음", c.right <= flow.width)
        }
        assertTrue("여섯 개 칩은 두 줄 안에 들어와야 한다 (실제 ${rowCount(flow)}줄)", rowCount(flow) == 2)
    }

    private fun rowCount(flow: FlowLayout): Int =
        (0 until flow.childCount).map { flow.getChildAt(it).top }.distinct().size
}
