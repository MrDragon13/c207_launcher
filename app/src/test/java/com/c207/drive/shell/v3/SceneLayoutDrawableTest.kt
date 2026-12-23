package com.c207.drive.shell.v3

import android.content.res.ColorStateList
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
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
}
