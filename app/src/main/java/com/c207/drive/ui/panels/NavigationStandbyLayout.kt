package com.c207.drive.ui.panels

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.LinearLayout

/** Keeps the same controls and focus order while giving the Modern artwork its own layer. */
class NavigationStandbyLayout(context: Context, attrs: AttributeSet?) : LinearLayout(context, attrs) {
    var layeredArtwork = false
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        if (!layeredArtwork) return

        val title = getChildAt(0)
        val artwork = getChildAt(1)
        val controls = getChildAt(2)
        val width = (measuredWidth - paddingLeft - paddingRight).coerceAtLeast(0)
        val height = (measuredHeight - paddingTop - paddingBottom - title.measuredHeight).coerceAtLeast(0)
        artwork.measure(exact(width), exact(height))
        controls.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST)
        )
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        if (!layeredArtwork) {
            super.onLayout(changed, left, top, right, bottom)
            return
        }

        val title = getChildAt(0)
        val artwork = getChildAt(1)
        val controls = getChildAt(2)
        place(title, paddingLeft, paddingTop)
        place(artwork, paddingLeft, paddingTop + title.measuredHeight)
        val contentWidth = width - paddingLeft - paddingRight
        // Only offset controls to the right on full-width Focus 100%; center cleanly in 70/30 & 50/25/25.
        val controlsLeft = if (contentWidth >= 1800) width - paddingRight - controls.measuredWidth
            else paddingLeft + (contentWidth - controls.measuredWidth) / 2
        place(controls, controlsLeft, height - paddingBottom - controls.measuredHeight)
    }

    private fun place(view: View, left: Int, top: Int) {
        view.layout(left, top, left + view.measuredWidth, top + view.measuredHeight)
    }

    private fun exact(size: Int) = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY)
}
