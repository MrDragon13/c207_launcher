package com.c207.drive.shell.v3

import android.content.Context
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout

/**
 * Hosts the unified 2400x112px Top Command Bar (dock) above the stock StatusBar
 * and the L1/L2 Overlay Scrim below it (112..896), freeing the entire bottom 104px
 * for navigation and media windows.
 */
class ShellOverlayWindowHost(
    private val context: Context,
    private val onBackPressed: () -> Boolean
) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var dockView: View? = null
    private var scrimView: View? = null
    private var dockAttached = false
    private var scrimAttached = false

    private var topBarHeightPx = 112

    fun attach(dock: View, scrim: View, dockHeight: Int = 0, topInset: Int = 112) {
        topBarHeightPx = topInset.coerceAtLeast(112)

        detachViewFromParent(dock)
        detachViewFromParent(scrim)

        val scrimWrapper = object : FrameLayout(context) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    if (onBackPressed()) return true
                }
                return super.dispatchKeyEvent(event)
            }
        }
        scrimWrapper.addView(
            scrim,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        scrimWrapper.visibility = View.GONE

        dockView = dock
        scrimView = scrimWrapper

        val dockLp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            topBarHeightPx,
            2024, // TYPE_NAVIGATION_BAR_PANEL: covers stock 112px StatusBar cleanly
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

        val scrimLp = createScrimLayoutParams()

        val dockOk = runCatching {
            wm.addView(dock, dockLp)
            true
        }.getOrElse {
            dockLp.type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            runCatching {
                wm.addView(dock, dockLp)
                true
            }.getOrDefault(false)
        }
        dockAttached = dockOk

        runCatching {
            wm.addView(scrimWrapper, scrimLp)
            scrimAttached = true
        }
    }

    private fun createScrimLayoutParams(): WindowManager.LayoutParams {
        val dm = context.resources.displayMetrics
        val h = (dm.heightPixels - topBarHeightPx).coerceAtLeast(200)
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            h,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            y = topBarHeightPx
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
            title = "C207ShellPanels"
        }
    }

    fun updateInsets(topInset: Int, dockHeight: Int = 0) {
        val safeTop = topInset.coerceAtLeast(112)
        if (topBarHeightPx == safeTop) return
        topBarHeightPx = safeTop
        val sv = scrimView
        if (sv != null && scrimAttached) {
            runCatching { wm.updateViewLayout(sv, createScrimLayoutParams()) }
        }
    }

    fun setPanelsVisible(visible: Boolean) {
        val sv = scrimView ?: return
        sv.visibility = if (visible) View.VISIBLE else View.GONE
    }

    fun setDockVisible(visible: Boolean) {
        val dv = dockView ?: return
        dv.visibility = if (visible) View.VISIBLE else View.GONE
        if (!visible) {
            setPanelsVisible(false)
        }
    }

    fun release() {
        val dv = dockView
        if (dv != null && dockAttached) {
            runCatching { wm.removeViewImmediate(dv) }
            dockAttached = false
        }
        val sv = scrimView
        if (sv != null && scrimAttached) {
            runCatching { wm.removeViewImmediate(sv) }
            scrimAttached = false
        }
        dockView = null
        scrimView = null
    }

    private fun detachViewFromParent(view: View) {
        val parent = view.parent as? ViewGroup ?: return
        parent.removeView(view)
    }
}
