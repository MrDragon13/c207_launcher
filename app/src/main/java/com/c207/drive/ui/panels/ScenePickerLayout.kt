package com.c207.drive.ui.panels

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.LinearLayout

/** Modern uses two columns with the existing scene buttons and their listeners. */
class ScenePickerLayout(context: Context, attrs: AttributeSet?) : LinearLayout(context, attrs) {
    var useGrid = false
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    private val buttons by lazy { (1..6).map(::getChildAt) }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        if (!useGrid) return
        val available = (measuredWidth - paddingLeft - paddingRight).coerceAtLeast(0)
        val column = ((available - GAP) / 2).coerceAtLeast(0)
        val shown = buttons.filter { it.visibility != View.GONE }
        shown.forEach {
            it.measure(MeasureSpec.makeMeasureSpec(if (shown.size % 2 == 1 && it === shown.last()) available else column, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(ROW, MeasureSpec.EXACTLY))
        }
        val rows = (shown.size + 1) / 2
        val height = paddingTop + sectionHeight(getChildAt(0)) + rows * (ROW + GAP) +
            sectionHeight(getChildAt(7)) + sectionHeight(getChildAt(8)) + paddingBottom
        setMeasuredDimension(measuredWidth, resolveSize(height, heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        if (!useGrid) {
            super.onLayout(changed, left, top, right, bottom)
            return
        }
        var y = placeSection(getChildAt(0), paddingTop)
        val shown = buttons.filter { it.visibility != View.GONE }
        shown.forEachIndexed { index, child ->
            val x = paddingLeft + (index % 2) * (child.measuredWidth + GAP)
            val rowTop = y + GAP + (index / 2) * (ROW + GAP)
            child.layout(x, rowTop, x + child.measuredWidth, rowTop + ROW)
        }
        y += ((shown.size + 1) / 2) * (ROW + GAP)
        y = placeSection(getChildAt(7), y)
        placeSection(getChildAt(8), y)
    }

    private fun sectionHeight(view: View): Int = if (view.visibility == View.GONE) 0
        else view.measuredHeight + (view.layoutParams as LayoutParams).topMargin

    private fun placeSection(view: View, y: Int): Int {
        if (view.visibility == View.GONE) return y
        val top = y + (view.layoutParams as LayoutParams).topMargin
        view.layout(paddingLeft, top, paddingLeft + view.measuredWidth, top + view.measuredHeight)
        return top + view.measuredHeight
    }

    private companion object {
        const val ROW = 108
        const val GAP = 12
    }
}
