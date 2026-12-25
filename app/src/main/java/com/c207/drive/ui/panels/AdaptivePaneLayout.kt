package com.c207.drive.ui.panels

import android.content.Context
import android.util.AttributeSet
import android.view.ViewGroup
import android.widget.LinearLayout

/** The same two sections stack in Classic and sit side by side in Modern. */
class AdaptivePaneLayout(context: Context, attrs: AttributeSet?) : LinearLayout(context, attrs) {
    private val classic by lazy { (0 until childCount).map { LayoutParams(getChildAt(it).layoutParams as LayoutParams) } }

    fun update(modern: Boolean, wideFirst: Boolean) {
        val original = classic
        orientation = if (modern) HORIZONTAL else VERTICAL
        original.forEachIndexed { index, params ->
            getChildAt(index).layoutParams = LayoutParams(params).apply {
                if (modern) {
                    width = 0
                    weight = if (wideFirst && index == 0) 1.35f else 1f
                    if (wideFirst) height = ViewGroup.LayoutParams.MATCH_PARENT
                    if (index > 0) marginStart = 16
                    if (!wideFirst) topMargin = original.maxOf { it.topMargin }
                }
            }
        }
    }
}
