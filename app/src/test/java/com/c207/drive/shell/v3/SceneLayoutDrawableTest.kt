package com.c207.drive.shell.v3

import android.content.res.ColorStateList
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SceneLayoutDrawableTest {
    @Test fun constantStateCreatesIndependentCopy() {
        val original = SceneLayoutDrawable(listOf(70, 30), Color.BLACK)
        val state = original.constantState
        assertNotNull(state)
        val clone = state!!.newDrawable()
        assertNotSame(original, clone)
        assertEquals(original.intrinsicWidth, clone.intrinsicWidth)
        assertEquals(original.intrinsicHeight, clone.intrinsicHeight)
        clone.setTintList(ColorStateList.valueOf(Color.RED))
        // Mutating the clone must not replace the original instance (independence of state).
        clone.setAlpha(42)
        assertNotSame(original, clone)
    }

    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    @Test fun `mutating the clone does not change the original rendering`() {
        fun render(d: android.graphics.drawable.Drawable): IntArray {
            val bmp = android.graphics.Bitmap.createBitmap(46, 27, android.graphics.Bitmap.Config.ARGB_8888)
            d.setBounds(0, 0, 46, 27)
            d.draw(android.graphics.Canvas(bmp))
            val px = IntArray(46 * 27)
            bmp.getPixels(px, 0, 46, 0, 0, 46, 27)
            return px
        }
        val original = SceneLayoutDrawable(listOf(70, 30), Color.BLACK)
        val before = render(original)
        val clone = original.constantState.newDrawable()
        clone.setTintList(ColorStateList.valueOf(Color.RED))
        clone.alpha = 42
        assertTrue(before.contentEquals(render(original)))
    }
}
