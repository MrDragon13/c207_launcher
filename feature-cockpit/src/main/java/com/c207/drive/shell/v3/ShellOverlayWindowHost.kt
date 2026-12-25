package com.c207.drive.shell.v3

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import com.c207.drive.core.geometry.DisplayLayoutSnapshot
import com.c207.drive.core.geometry.SafeArea

/**
 * Hosts the Top Command Bar above the stock StatusBar and the panels within
 * the same display geometry used by the workspace.
 *
 * Status: HU-pending — retained for live Android 14 C207 Head Unit verification
 * of `TYPE_NAVIGATION_BAR_PANEL` layering above the stock status bar.
 */
class ShellOverlayWindowHost(
    private val context: Context,
    private val onBackPressed: () -> Boolean,
    private val onDockToWorkspace: () -> Unit,
    private val onBackLongPressed: () -> Unit = {},
    private val onMediaKey: (Int) -> Boolean = { false },
    private val onObservedKey: (KeyEvent) -> Unit = {},
    // Factory knob keys (scanCode 0): rotation TAB/DPAD_UP skips tracks,
    // tilt-away/toward MEDIA_NEXT/PREVIOUS navigates as arrows. Real media
    // buttons fall through to the media handling below.
    private val onKnobRotateKey: (KeyEvent) -> Boolean = { false },
    private val onTouchInteraction: () -> Unit = {}
) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var dockView: ViewGroup? = null
    private var dockWindow: View? = null
    private var dockLayout: WindowManager.LayoutParams? = null
    var dockKeysActive: Boolean = false
        private set
    private var dockHadWindowFocus = false
    private val verifyDockFocus = Runnable {
        if (dockKeysActive && dockWindow?.hasWindowFocus() != true) {
            android.util.Log.d("C207Knob", "dock window never gained focus, releasing claim")
            setDockKeyFocus(false)
        }
    }
    private var scrimView: View? = null
    private var dockAttached = false
    private var scrimAttached = false

    private var panelFrame: SafeArea? = null
    private var alignDockToWorkspace = false
    private var dockNightMasked = false
    private val dockUnderlay by lazy {
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xFF111214.toInt(), 0xFF090A0C.toInt()))
    }

    fun attach(dock: ViewGroup, scrim: View, layout: DisplayLayoutSnapshot) {
        detachViewFromParent(dock)
        detachViewFromParent(scrim)

        val scrimWrapper = object : FrameLayout(context) {
            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) onTouchInteraction()
                return super.dispatchTouchEvent(event)
            }
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                onObservedKey(event)
                // Knob keys first: tilt-away/toward arrive as MEDIA_NEXT/
                // PREVIOUS but must navigate as arrows inside the overlays.
                if (onKnobRotateKey(event)) return true
                if (event.keyCode in listOf(KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE)) {
                    if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) onMediaKey(event.keyCode)
                    return true
                }
                if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                    if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) {
                        if (event.eventTime - event.downTime >= android.view.ViewConfiguration.getLongPressTimeout()) onBackLongPressed()
                        else onBackPressed()
                    }
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }
        scrimWrapper.addView(
            scrim,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        scrimWrapper.visibility = View.GONE

        val dockWrapper = object : FrameLayout(context) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                onObservedKey(event)
                if (onKnobRotateKey(event)) return true
                if (event.keyCode in listOf(KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE)) {
                    if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) onMediaKey(event.keyCode)
                    return true
                }
                if (dockKeysActive && (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
                        event.keyCode == KeyEvent.KEYCODE_BACK)
                ) {
                    if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) {
                        if (event.keyCode == KeyEvent.KEYCODE_BACK && event.eventTime - event.downTime >= android.view.ViewConfiguration.getLongPressTimeout()) onBackLongPressed()
                        else onDockToWorkspace()
                    }
                    return true
                }
                return super.dispatchKeyEvent(event)
            }

            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                if (dockNightMasked) return true
                if (dockKeysActive && (event.actionMasked == MotionEvent.ACTION_DOWN ||
                        event.actionMasked == MotionEvent.ACTION_OUTSIDE)
                ) {
                    setDockKeyFocus(false)
                }
                if (event.actionMasked == MotionEvent.ACTION_DOWN) onTouchInteraction()
                return super.dispatchTouchEvent(event)
            }

            override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
                super.onWindowFocusChanged(hasWindowFocus)
                if (dockKeysActive) {
                    if (hasWindowFocus) dockHadWindowFocus = true
                    else if (dockHadWindowFocus) setDockKeyFocus(false)
                }
            }
        }
        dockWrapper.addView(
            dock,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        dock.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        dockView = dock
        dockWindow = dockWrapper
        scrimView = scrimWrapper

        val dockLp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            layout.topCommandBarBounds().height.coerceAtLeast(1),
            2024, // TYPE_NAVIGATION_BAR_PANEL covers the stock StatusBar.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
            title = "C207TopCommandBar"
        }

        val initialPanelFrame = layout.panelBounds()
        val scrimLp = createScrimLayoutParams(initialPanelFrame)

        val dockOk = runCatching {
            wm.addView(dockWrapper, dockLp)
            true
        }.getOrElse {
            dockLp.type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            runCatching {
                wm.addView(dockWrapper, dockLp)
                true
            }.getOrDefault(false)
        }
        dockAttached = dockOk
        dockLayout = dockLp.takeIf { dockOk }

        runCatching {
            wm.addView(scrimWrapper, scrimLp)
            scrimAttached = true
            panelFrame = initialPanelFrame
        }
    }

    private fun createScrimLayoutParams(frame: SafeArea): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            frame.width.coerceAtLeast(1),
            frame.height.coerceAtLeast(1),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = frame.left
            y = frame.top
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
            title = "C207ShellPanels"
        }

    fun updateLayout(layout: DisplayLayoutSnapshot) {
        applyDockInsets(layout)
        val dock = dockWindow
        val params = dockLayout
        val height = layout.topCommandBarBounds().height.coerceAtLeast(1)
        if (dockAttached && dock != null && params != null && params.height != height) {
            val previousHeight = params.height
            params.height = height
            runCatching { wm.updateViewLayout(dock, params) }.onFailure { params.height = previousHeight }
        }
        val nextPanelFrame = layout.panelBounds()
        val sv = scrimView
        if (sv != null && scrimAttached && panelFrame != nextPanelFrame) {
            runCatching { wm.updateViewLayout(sv, createScrimLayoutParams(nextPanelFrame)) }
                .onSuccess { panelFrame = nextPanelFrame }
        }
    }

    fun setWorkspaceDockAlignment(enabled: Boolean, layout: DisplayLayoutSnapshot) {
        alignDockToWorkspace = enabled
        applyDockInsets(layout)
    }

    private fun applyDockInsets(layout: DisplayLayoutSnapshot) {
        val dock = dockView ?: return
        val params = dock.layoutParams as FrameLayout.LayoutParams
        val content = layout.contentArea()
        val left = if (alignDockToWorkspace) content.left else 0
        val right = if (alignDockToWorkspace) layout.widthPx - content.right else 0
        val top = if (alignDockToWorkspace) {
            val gapBelow = (content.top - layout.effectiveInsetTop).coerceAtLeast(0)
            gapBelow.coerceAtMost(layout.topCommandBarBounds().height / 6)
        } else 0
        if (params.leftMargin != left || params.rightMargin != right || params.topMargin != top) {
            params.setMargins(left, top, right, 0)
            dock.layoutParams = params
        }
        // The full-width host still masks the stock bar through the inset and transparent corners.
        dockWindow?.let { wrapper ->
            val background = when {
                dockNightMasked -> android.graphics.drawable.ColorDrawable(0xFF000000.toInt())
                alignDockToWorkspace -> dockUnderlay
                else -> null
            }
            if (wrapper.background !== background) wrapper.background = background
        }
    }

    /** Keeps the top overlay window solid black during Night Drive so the stock StatusBar stays hidden. */
    fun setDockNightMask(masked: Boolean, fadeMs: Long = 0L) {
        dockNightMasked = masked
        val dv = dockWindow ?: return
        val content = dockView
        content?.animate()?.cancel()
        if (masked) {
            setDockKeyFocus(false)
            dv.visibility = View.VISIBLE
            dv.setBackgroundColor(0xFF000000.toInt())
            if (fadeMs > 0L && content?.visibility == View.VISIBLE) {
                content.animate().alpha(0f).setStartDelay(0L).setDuration(fadeMs)
                    .withEndAction {
                        if (dockNightMasked) {
                            content.visibility = View.INVISIBLE
                            content.alpha = 1f
                        }
                    }.start()
            } else {
                content?.visibility = View.INVISIBLE
                content?.alpha = 1f
            }
        } else {
            dv.background = if (alignDockToWorkspace) dockUnderlay else null
            content?.visibility = View.VISIBLE
            content?.alpha = 1f
        }
    }
    /** Fade the dock back over the black cover without exposing or accepting input from the OEM bar. */
    fun revealDockFromNight(durationMs: Long) {
        if (!dockNightMasked) return
        val content = dockView ?: return
        content.animate().cancel()
        if (content.visibility != View.VISIBLE) {
            content.visibility = View.VISIBLE
            content.alpha = 0f
        }
        content.animate().alpha(1f).setStartDelay(0L).setDuration(durationMs).start()
    }
    fun setDockKeyFocus(enabled: Boolean): Boolean {
        if (dockKeysActive == enabled) return true
        val window = dockWindow ?: return false
        val content = dockView ?: return false
        val params = dockLayout ?: return false
        if (!dockAttached || (enabled && window.visibility != View.VISIBLE)) return false

        val previous = params.flags
        params.flags = if (enabled) {
            previous and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv() or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
        } else {
            previous and (WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM).inv() or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        val updated = runCatching { wm.updateViewLayout(window, params) }.isSuccess
        if (!updated) {
            params.flags = previous
            return false
        }

        dockKeysActive = enabled
        dockHadWindowFocus = enabled && window.hasWindowFocus()
        window.removeCallbacks(verifyDockFocus)
        if (enabled) window.postDelayed(verifyDockFocus, 450L)
        content.descendantFocusability =
            if (enabled) ViewGroup.FOCUS_AFTER_DESCENDANTS else ViewGroup.FOCUS_BLOCK_DESCENDANTS
        if (!enabled) content.findFocus()?.clearFocus()
        return true
    }

    fun setPanelsVisible(visible: Boolean) {
        if (visible) setDockKeyFocus(false)
        val sv = scrimView ?: return
        sv.visibility = if (visible) View.VISIBLE else View.GONE
    }

    val panelsVisible: Boolean
        get() = scrimView?.visibility == View.VISIBLE

    fun setDockVisible(visible: Boolean) {
        val dv = dockWindow ?: return
        if (!visible) {
            setDockKeyFocus(false)
        } else if (dockNightMasked) {
            setDockNightMask(false)
        }
        dv.visibility = if (visible) View.VISIBLE else View.GONE
        if (!visible) {
            setPanelsVisible(false)
        }
    }

    fun release() {
        dockView?.animate()?.cancel()
        val dv = dockWindow
        if (dv != null && dockAttached) {
            dv.removeCallbacks(verifyDockFocus)
            runCatching { wm.removeViewImmediate(dv) }
            dockAttached = false
        }
        val sv = scrimView
        if (sv != null && scrimAttached) {
            runCatching { wm.removeViewImmediate(sv) }
            scrimAttached = false
        }
        dockView = null
        dockWindow = null
        dockLayout = null
        dockKeysActive = false
        scrimView = null
    }

    private fun detachViewFromParent(view: View) {
        val parent = view.parent as? ViewGroup ?: return
        parent.removeView(view)
    }
}
