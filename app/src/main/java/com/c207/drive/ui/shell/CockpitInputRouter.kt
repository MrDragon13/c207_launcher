package com.c207.drive.ui.shell

import android.view.KeyEvent
import android.view.MotionEvent
import com.c207.drive.ui.ThreeFingerSwipeDownDetector
import com.c207.drive.ui.TwoFingerSwipeDetector

/**
 * Centralizes cockpit gesture and rotary-knob / hardware key routing:
 * - 2-finger swipe (180 px)
 * - 3-finger swipe down (140 px) to close single zone
 * - hardware `KEYCODE_BACK`, `MEDIA_NEXT`, `MEDIA_PREVIOUS`, `MEDIA_PLAY_PAUSE`
 */
class CockpitInputRouter(
    private val callbacks: Callbacks,
) {
    interface Callbacks {
        fun onTwoFingerSwipe(direction: Int)
        fun onThreeFingerSwipeDown()
        fun onBackKey(): Boolean
        fun onMediaNext()
        fun onMediaPrev()
        fun onMediaPlayPause()
    }

    private val twoFingerSwipe = TwoFingerSwipeDetector(180f)
    private val threeFingerSwipeDown = ThreeFingerSwipeDownDetector(140f)

    fun onTouchEvent(event: MotionEvent): Boolean {
        val findPos: (Int) -> Pair<Float, Float>? = { id ->
            val idx = event.findPointerIndex(id)
            if (idx >= 0) event.getX(idx) to event.getY(idx) else null
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount == 2) {
                    twoFingerSwipe.onPointerDown2(
                        event.getPointerId(0), event.getX(0), event.getY(0),
                        event.getPointerId(1), event.getX(1), event.getY(1)
                    )
                } else if (event.pointerCount == 3) {
                    twoFingerSwipe.onPointerUpOrExtraFinger()
                    threeFingerSwipeDown.onPointerDown3(
                        event.getPointerId(0), event.getX(0), event.getY(0),
                        event.getPointerId(1), event.getX(1), event.getY(1),
                        event.getPointerId(2), event.getX(2), event.getY(2)
                    )
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (threeFingerSwipeDown.onMove(event.pointerCount, findPos)) {
                    threeFingerSwipeDown.lockUntilAllUp()
                    callbacks.onThreeFingerSwipeDown()
                    return true
                }
                val dir = twoFingerSwipe.onMove(event.pointerCount, findPos)
                if (dir != null) {
                    twoFingerSwipe.onGestureEnd()
                    callbacks.onTwoFingerSwipe(if (dir == TwoFingerSwipeDetector.SwipeDirection.LEFT) -1 else 1)
                    return true
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                twoFingerSwipe.onPointerUpOrExtraFinger()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                twoFingerSwipe.reset()
                threeFingerSwipeDown.reset()
            }
        }
        return false
    }

    fun onKeyDown(keyCode: Int): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_BACK -> callbacks.onBackKey()
            KeyEvent.KEYCODE_MEDIA_NEXT -> { callbacks.onMediaNext(); true }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { callbacks.onMediaPrev(); true }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { callbacks.onMediaPlayPause(); true }
            else -> false
        }
    }
}
