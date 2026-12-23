package com.c207.drive.shell.v3

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.drawable.Drawable
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MotionChoreographerCloneTest {
    private class NoStateDrawable : Drawable() {
        override fun draw(canvas: Canvas) = Unit
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Android Drawable")
        override fun getOpacity(): Int = 0
        // Intentionally do not override getConstantState(): returns null.
    }

    @Test fun cloneDrawableClonesSceneLayoutAndRejectsStateless() {
        val scene = SceneLayoutDrawable(listOf(50, 50), 0xFF000000.toInt())
        val clone = cloneDrawable(scene)
        assertNotNull(clone)
        assertNotSame(scene, clone)
        assertNull(cloneDrawable(NoStateDrawable()))
    }
}
