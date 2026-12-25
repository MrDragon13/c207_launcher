package com.c207.drive.ui.shell

import android.view.KeyEvent
import android.view.MotionEvent
import com.c207.drive.vehicle.KnobAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CockpitInputRouterTest {

    @Test
    fun hardwareKeysAndKnobActionsRouteProperly() {
        val events = mutableListOf<String>()
        val router = CockpitInputRouter(object : CockpitInputRouter.Callbacks {
            override fun onTwoFingerSwipe(direction: Int) { events += "swipe2:$direction" }
            override fun onThreeFingerSwipeDown() { events += "swipe3_down" }
            override fun onShadeSwipeDown() { events += "shade" }
            override fun onBackKey(): Boolean { events += "back"; return true }
            override fun onMediaNext() { events += "next" }
            override fun onMediaPrev() { events += "prev" }
            override fun onMediaPlayPause() { events += "play" }
            override fun onFocusMove(forward: Boolean) { events += if (forward) "focus_next" else "focus_prev" }
        })

        assertTrue(router.onKeyDown(KeyEvent.KEYCODE_BACK))
        assertTrue(router.onKeyDown(KeyEvent.KEYCODE_MEDIA_NEXT))
        assertTrue(router.onKeyDown(KeyEvent.KEYCODE_MEDIA_PREVIOUS))
        assertTrue(router.onKeyDown(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        assertTrue(router.onKeyDown(KeyEvent.KEYCODE_MEDIA_PLAY))
        assertTrue(router.onKeyDown(KeyEvent.KEYCODE_MEDIA_PAUSE))
        assertTrue(router.onKeyDown(KeyEvent.KEYCODE_MEDIA_NEXT, repeatCount = 2))
        assertTrue(router.onKeyDown(KeyEvent.KEYCODE_TAB))
        assertTrue(router.onKeyDown(KeyEvent.KEYCODE_DPAD_LEFT))

        router.onKnobAction(KnobAction.ROTATE_RIGHT)
        router.onKnobAction(KnobAction.ROTATE_LEFT)
        router.onKnobAction(KnobAction.ENTER)

        assertEquals(
            listOf("back", "next", "prev", "play", "play", "play", "focus_next", "focus_prev", "next", "prev", "play"),
            events
        )
    }

    @Test
    fun knobRoutesMediaInMainViewWorkspaceFocusOnTiltAndRotateInOverlay() {
        val events = mutableListOf<String>()
        var inMain = true
        var dockActive = false
        val router = CockpitInputRouter(object : CockpitInputRouter.Callbacks {
            override fun onTwoFingerSwipe(direction: Int) = Unit
            override fun onThreeFingerSwipeDown() = Unit
            override fun onShadeSwipeDown() = Unit
            override fun onBackKey(): Boolean = false
            override fun onMediaNext() { events += "media_next" }
            override fun onMediaPrev() { events += "media_prev" }
            override fun onMediaPlayPause() { events += "play" }
            override fun isMainView(): Boolean = inMain
            override fun isDockKeysActive(): Boolean = dockActive
            override fun moveWorkspaceFocus(action: KnobAction, fromDock: Boolean) {
                events += "ws:$action:$fromDock"
            }
            override fun rotateFocus(action: KnobAction): Boolean {
                events += "rot:$action"
                return true
            }
        })

        // Main view: rotate skips tracks; tilt moves workspace focus; ENTER goes to rotateFocus
        router.onKnobAction(KnobAction.ROTATE_RIGHT)
        router.onKnobAction(KnobAction.ROTATE_LEFT)
        router.onKnobAction(KnobAction.RIGHT)
        router.onKnobAction(KnobAction.ENTER)
        // Dock active: tilt goes to rotateFocus
        dockActive = true
        router.onKnobAction(KnobAction.LEFT)
        // Overlay open: rotate goes to rotateFocus (not media skip)
        inMain = false
        router.onKnobAction(KnobAction.ROTATE_RIGHT)

        assertEquals(
            listOf("media_next", "media_prev", "ws:RIGHT:false", "rot:ENTER", "rot:LEFT", "rot:ROTATE_RIGHT"),
            events
        )
    }

    @Test
    fun topBarSwipeDownTriggersSystemShade() {
        val events = mutableListOf<String>()
        val router = CockpitInputRouter(object : CockpitInputRouter.Callbacks {
            override fun onTwoFingerSwipe(direction: Int) = Unit
            override fun onThreeFingerSwipeDown() = Unit
            override fun onShadeSwipeDown() { events += "shade" }
            override fun onBackKey(): Boolean = false
            override fun onMediaNext() = Unit
            override fun onMediaPrev() = Unit
            override fun onMediaPlayPause() = Unit
        })

        val down = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 500f, 40f, 0)
        val move = MotionEvent.obtain(0L, 16L, MotionEvent.ACTION_MOVE, 500f, 110f, 0)
        val up = MotionEvent.obtain(0L, 32L, MotionEvent.ACTION_UP, 500f, 110f, 0)
        try {
            router.onTouchEvent(down, topBarHeightPx = 112)
            assertTrue(router.onTouchEvent(move, topBarHeightPx = 112))
            router.onTouchEvent(up, topBarHeightPx = 112)
        } finally {
            down.recycle(); move.recycle(); up.recycle()
        }
        assertEquals(listOf("shade"), events)
    }

    @Test
    fun threeFingerSwipeDownTargetsOnlySingleVisibleZoneAndIgnoresMixedZones() {
        val closedZones = mutableListOf<String>()
        val router = CockpitInputRouter(object : CockpitInputRouter.Callbacks {
            override fun onTwoFingerSwipe(direction: Int) = Unit
            override fun onThreeFingerSwipeDown() { closedZones += "fallback" }
            override fun onThreeFingerSwipeZone(zoneId: String) { closedZones += zoneId }
            override fun zoneAtPoint(windowX: Float, windowY: Float): String? =
                when {
                    windowX < 1000f -> "nav"
                    windowX < 1800f -> "media"
                    else -> null
                }
            override fun onShadeSwipeDown() = Unit
            override fun onBackKey(): Boolean = false
            override fun onMediaNext() = Unit
            override fun onMediaPrev() = Unit
            override fun onMediaPlayPause() = Unit
        })

        fun send3(xs: FloatArray, startY: Float, endY: Float) {
            val props = Array(3) { i -> MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER } }
            val downCoords = Array(3) { i -> MotionEvent.PointerCoords().apply { x = xs[i]; y = startY; pressure = 1f; size = 1f } }
            val moveCoords = Array(3) { i -> MotionEvent.PointerCoords().apply { x = xs[i]; y = endY; pressure = 1f; size = 1f } }
            val d0 = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 1, arrayOf(props[0]), arrayOf(downCoords[0]), 0, 0, 1f, 1f, 0, 0, 0, 0)
            val d1 = MotionEvent.obtain(0L, 5L, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, arrayOf(props[0], props[1]), arrayOf(downCoords[0], downCoords[1]), 0, 0, 1f, 1f, 0, 0, 0, 0)
            val d2 = MotionEvent.obtain(0L, 10L, MotionEvent.ACTION_POINTER_DOWN or (2 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 3, props, downCoords, 0, 0, 1f, 1f, 0, 0, 0, 0)
            val mv = MotionEvent.obtain(0L, 30L, MotionEvent.ACTION_MOVE, 3, props, moveCoords, 0, 0, 1f, 1f, 0, 0, 0, 0)
            val up = MotionEvent.obtain(0L, 50L, MotionEvent.ACTION_UP, 1, arrayOf(props[0]), arrayOf(moveCoords[0]), 0, 0, 1f, 1f, 0, 0, 0, 0)
            try {
                router.onTouchEvent(d0)
                router.onTouchEvent(d1)
                router.onTouchEvent(d2)
                router.onTouchEvent(mv)
                router.onTouchEvent(up)
            } finally {
                d0.recycle(); d1.recycle(); d2.recycle(); mv.recycle(); up.recycle()
            }
        }

        // All 3 over media -> closes "media"
        send3(floatArrayOf(1200f, 1300f, 1400f), 300f, 520f)
        // Mixed nav + media -> ignored
        send3(floatArrayOf(500f, 1300f, 1400f), 300f, 520f)
        // All 3 over nav -> closes "nav"
        send3(floatArrayOf(300f, 400f, 500f), 300f, 520f)
        assertEquals(listOf("media", "nav"), closedZones)
    }

    @Test
    fun twoFingerSwipeRespectsOverlayBlockAndTopBarBoundary() {
        val dirs = mutableListOf<Int>()
        var blocked = false
        val router = CockpitInputRouter(object : CockpitInputRouter.Callbacks {
            override fun onTwoFingerSwipe(direction: Int) { dirs += direction }
            override fun onThreeFingerSwipeDown() = Unit
            override fun isOverlayBlocked(): Boolean = blocked
            override fun onShadeSwipeDown() = Unit
            override fun onBackKey(): Boolean = false
            override fun onMediaNext() = Unit
            override fun onMediaPrev() = Unit
            override fun onMediaPlayPause() = Unit
        })

        fun send2(startX: Float, endX: Float, yPos: Float) {
            val props = Array(2) { i -> MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER } }
            val downCoords = Array(2) { i -> MotionEvent.PointerCoords().apply { x = startX + i * 80f; y = yPos; pressure = 1f; size = 1f } }
            val moveCoords = Array(2) { i -> MotionEvent.PointerCoords().apply { x = endX + i * 80f; y = yPos; pressure = 1f; size = 1f } }
            val d0 = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 1, arrayOf(props[0]), arrayOf(downCoords[0]), 0, 0, 1f, 1f, 0, 0, 0, 0)
            val d1 = MotionEvent.obtain(0L, 5L, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, props, downCoords, 0, 0, 1f, 1f, 0, 0, 0, 0)
            val mv = MotionEvent.obtain(0L, 30L, MotionEvent.ACTION_MOVE, 2, props, moveCoords, 0, 0, 1f, 1f, 0, 0, 0, 0)
            val up = MotionEvent.obtain(0L, 50L, MotionEvent.ACTION_UP, 1, arrayOf(props[0]), arrayOf(moveCoords[0]), 0, 0, 1f, 1f, 0, 0, 0, 0)
            try {
                router.onTouchEvent(d0, topBarHeightPx = 112)
                router.onTouchEvent(d1, topBarHeightPx = 112)
                router.onTouchEvent(mv, topBarHeightPx = 112)
                router.onTouchEvent(up, topBarHeightPx = 112)
            } finally {
                d0.recycle(); d1.recycle(); mv.recycle(); up.recycle()
            }
        }

        // Above top bar -> ignored
        send2(400f, 700f, 50f)
        // Overlay open -> ignored
        blocked = true
        send2(400f, 700f, 400f)
        // Normal workspace right swipe -> +1 (maximize map), left swipe -> -1 (restore)
        blocked = false
        send2(400f, 700f, 400f)
        send2(700f, 400f, 400f)
        assertEquals(listOf(1, -1), dirs)
    }
}
