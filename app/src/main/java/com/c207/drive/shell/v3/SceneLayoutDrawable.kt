package com.c207.drive.shell.v3

import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable

internal class SceneLayoutDrawable(
    private val fractions: List<Int>,
    color: Int
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private var tintList: ColorStateList? = null

    override fun getIntrinsicWidth(): Int = 46
    override fun getIntrinsicHeight(): Int = 27

    override fun draw(canvas: Canvas) {
        val left = bounds.left + 1f
        val right = bounds.right - 1f
        val top = bounds.top + 1f
        val bottom = bounds.bottom - 1f
        canvas.drawRoundRect(left, top, right, bottom, 3f, 3f, paint)
        var divided = 0
        for (fraction in fractions.dropLast(1)) {
            divided += fraction
            val x = left + (right - left) * divided / 100
            canvas.drawLine(x, top, x, bottom, paint)
        }
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    override fun setTint(tintColor: Int) {
        tintList = ColorStateList.valueOf(tintColor)
        paint.color = tintColor
        invalidateSelf()
    }

    override fun setTintList(tint: ColorStateList?) {
        tintList = tint
        if (tint != null) {
            paint.color = tint.getColorForState(state, tint.defaultColor)
        }
        invalidateSelf()
    }

    override fun isStateful(): Boolean = tintList?.isStateful == true || super.isStateful()

    override fun onStateChange(state: IntArray): Boolean {
        val tint = tintList ?: return false
        val newColor = tint.getColorForState(state, tint.defaultColor)
        if (newColor != paint.color) {
            paint.color = newColor
            invalidateSelf()
            return true
        }
        return false
    }

    @Deprecated("Deprecated in Android Drawable")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun getConstantState(): Drawable.ConstantState =
        LayoutState(fractions.toList(), paint.color, tintList)

    private class LayoutState(
        private val fractions: List<Int>,
        private val color: Int,
        private val tint: ColorStateList?
    ) : Drawable.ConstantState() {
        override fun newDrawable(): Drawable =
            SceneLayoutDrawable(fractions, color).apply {
                if (tint != null) setTintList(tint)
            }

        override fun getChangingConfigurations(): Int = 0
    }
}
