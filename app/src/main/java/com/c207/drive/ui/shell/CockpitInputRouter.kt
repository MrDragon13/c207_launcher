package com.c207.drive.ui.shell

import android.view.KeyEvent
import android.view.MotionEvent
import com.c207.drive.ui.ThreeFingerSwipeDownDetector
import com.c207.drive.ui.TwoFingerSwipeDetector
import com.c207.drive.vehicle.KnobAction
import kotlin.math.abs

/**
 * Centralizes cockpit gesture and rotary-knob / hardware key routing matching `main` (`8b17617`):
 * - 2-finger horizontal swipe in workspace (RIGHT -> maximize map, LEFT -> restore previous scene)
 * - 3-finger swipe down over a SINGLE visible VD zone (`zoneAtPoint`) to animate-close that exact zone
 * - `gestureConsumed` cancels remaining child touches after a 2/3-finger gesture fires
 * - Top command bar swipe down (>30 px, vertical angle > 1.15x horizontal) for Android shade
 * - Hardware `KEYCODE_BACK`, `MEDIA_NEXT`, `MEDIA_PREVIOUS`, `MEDIA_PLAY_PAUSE`, `TAB`, `DPAD_*`
 * - OEM `KnobAction` rotary mapping
 */
class CockpitInputRouter(
    private val callbacks: Callbacks,
) {
    interface Callbacks {
        fun onTwoFingerSwipe(direction: Int)
        fun onThreeFingerSwipeDown()
        fun onThreeFingerSwipeZone(zoneId: String) = onThreeFingerSwipeDown()
        fun zoneAtPoint(windowX: Float, windowY: Float): String? = null
        fun isOverlayBlocked(): Boolean = false
        fun onShadeSwipeDown()
        fun onBackKey(): Boolean
        fun onMediaNext()
        fun onMediaPrev()
        fun onMediaPlayPause()
        fun onMediaPlay() = onMediaPlayPause()
        fun onMediaPause() = onMediaPlayPause()
        fun onFocusMove(forward: Boolean) = Unit
        fun isMainView(): Boolean = !isOverlayBlocked()
        fun isDockKeysActive(): Boolean = false
        fun claimDockKeyboard(fromTouch: Boolean = false): Boolean = true
        fun moveWorkspaceFocus(action: KnobAction, fromDock: Boolean) {
            onFocusMove(forward = action == KnobAction.ROTATE_RIGHT || action == KnobAction.RIGHT || action == KnobAction.DOWN)
        }
        fun rotateFocus(action: KnobAction): Boolean {
            when (action) {
                KnobAction.ROTATE_RIGHT, KnobAction.RIGHT, KnobAction.DOWN -> onFocusMove(forward = true)
                KnobAction.ROTATE_LEFT, KnobAction.LEFT, KnobAction.UP -> onFocusMove(forward = false)
                KnobAction.ENTER -> onMediaPlayPause()
            }
            return true
        }
        fun onKnobMediaKey(keyCode: Int) {
            when (keyCode) {
                KeyEvent.KEYCODE_MEDIA_NEXT -> onMediaNext()
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> onMediaPrev()
            }
        }
    }

    private val twoFingerSwipe = TwoFingerSwipeDetector(180f)
    private val threeFingerSwipeDown = ThreeFingerSwipeDownDetector(140f)
    private var topBarDownX: Float? = null
    private var topBarDownY: Float? = null
    private var gestureConsumed: Boolean = false

    fun onTouchEvent(event: MotionEvent, topBarHeightPx: Int = 112): Boolean {
        if (gestureConsumed) {
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                gestureConsumed = false
                twoFingerSwipe.onGestureEnd()
                threeFingerSwipeDown.reset()
            }
            return true
        }
        val findPos: (Int) -> Pair<Float, Float>? = { id ->
            val idx = event.findPointerIndex(id)
            if (idx >= 0) event.getX(idx) to event.getY(idx) else null
        }
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            if (event.y <= topBarHeightPx) {
                topBarDownX = event.x
                topBarDownY = event.y
            } else {
                topBarDownX = null
                topBarDownY = null
            }
        }
        if (event.actionMasked == MotionEvent.ACTION_MOVE && event.pointerCount == 1) {
            val startY = topBarDownY
            val startX = topBarDownX
            if (startY != null && startX != null) {
                val dy = event.y - startY
                val dx = event.x - startX
                if (dy > 30f && abs(dy) > abs(dx) * 1.15f) {
                    topBarDownX = null
                    topBarDownY = null
                    callbacks.onShadeSwipeDown()
                    return true
                }
            }
        }
        if (callbacks.isOverlayBlocked()) {
            twoFingerSwipe.onGestureEnd()
            threeFingerSwipeDown.reset()
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                topBarDownX = null
                topBarDownY = null
            }
            return false
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> {
                topBarDownX = null
                topBarDownY = null
                when (event.pointerCount) {
                    2 -> {
                        val inWorkspace = (0 until event.pointerCount).all { event.getY(it) >= topBarHeightPx }
                        if (inWorkspace) {
                            twoFingerSwipe.onPointerDown2(
                                event.getPointerId(0), event.getX(0), event.getY(0),
                                event.getPointerId(1), event.getX(1), event.getY(1)
                            )
                        } else {
                            twoFingerSwipe.onPointerUpOrExtraFinger()
                        }
                    }
                    3 -> {
                        twoFingerSwipe.onPointerUpOrExtraFinger()
                        val touchedZones = (0 until event.pointerCount).map {
                            callbacks.zoneAtPoint(event.getX(it), event.getY(it))
                        }
                        if (touchedZones.firstOrNull() == null || touchedZones.distinct().size != 1) {
                            threeFingerSwipeDown.lockUntilAllUp()
                        } else {
                            threeFingerSwipeDown.onPointerDown3(
                                event.getPointerId(0), event.getX(0), event.getY(0),
                                event.getPointerId(1), event.getX(1), event.getY(1),
                                event.getPointerId(2), event.getX(2), event.getY(2)
                            )
                        }
                    }
                    else -> {
                        twoFingerSwipe.onPointerUpOrExtraFinger()
                        threeFingerSwipeDown.lockUntilAllUp()
                    }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount == 3 && threeFingerSwipeDown.onMove(3, findPos)) {
                    val targetZone = callbacks.zoneAtPoint(threeFingerSwipeDown.anchorX, threeFingerSwipeDown.anchorY)
                    if (targetZone != null) {
                        gestureConsumed = true
                        threeFingerSwipeDown.lockUntilAllUp()
                        callbacks.onThreeFingerSwipeZone(targetZone)
                        return true
                    }
                }
                val dir = twoFingerSwipe.onMove(event.pointerCount, findPos)
                if (dir != null) {
                    gestureConsumed = true
                    twoFingerSwipe.onGestureEnd()
                    callbacks.onTwoFingerSwipe(if (dir == TwoFingerSwipeDetector.SwipeDirection.LEFT) -1 else 1)
                    return true
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                twoFingerSwipe.onPointerUpOrExtraFinger()
                threeFingerSwipeDown.lockUntilAllUp()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                topBarDownX = null
                topBarDownY = null
                twoFingerSwipe.onGestureEnd()
                threeFingerSwipeDown.reset()
            }
        }
        return false
    }

    fun onKeyDown(keyCode: Int, repeatCount: Int = 0): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_BACK -> callbacks.onBackKey()
            KeyEvent.KEYCODE_MEDIA_NEXT -> { if (repeatCount == 0) callbacks.onMediaNext(); true }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { if (repeatCount == 0) callbacks.onMediaPrev(); true }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { if (repeatCount == 0) callbacks.onMediaPlayPause(); true }
            KeyEvent.KEYCODE_MEDIA_PLAY -> { if (repeatCount == 0) callbacks.onMediaPlay(); true }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> { if (repeatCount == 0) callbacks.onMediaPause(); true }
            KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN -> {
                callbacks.onFocusMove(forward = true)
                true
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP -> {
                callbacks.onFocusMove(forward = false)
                true
            }
            else -> false
        }
    }

    fun onKnobAction(action: KnobAction) {
        val main = callbacks.isMainView()
        if (main && (action == KnobAction.ROTATE_RIGHT || action == KnobAction.ROTATE_LEFT)) {
            val key = if (action == KnobAction.ROTATE_RIGHT) KeyEvent.KEYCODE_MEDIA_NEXT else KeyEvent.KEYCODE_MEDIA_PREVIOUS
            callbacks.onKnobMediaKey(key)
        } else if (main && !callbacks.isDockKeysActive() && action != KnobAction.ENTER) {
            callbacks.moveWorkspaceFocus(action, fromDock = false)
        } else {
            callbacks.rotateFocus(action)
        }
    }
}
