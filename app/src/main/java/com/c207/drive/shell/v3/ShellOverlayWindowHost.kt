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
 * Hosts the Bottom Dock and L1/L2 Overlay Scrim in TYPE_APPLICATION_OVERLAY windows
 * so tapping dock anchors or opening menus NEVER brings the fullscreen MainActivity
 * above active freeform navigation/music windows.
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

    private var dockHeightPx = 104
    private var scrimTopPx = 112
    private var scrimBottomMarginPx = 104

    fun attach(dock: View, scrim: View, dockHeight: Int, topInset: Int) {
        dockHeightPx = dockHeight
        scrimTopPx = topInset
        scrimBottomMarginPx = dockHeight

        detachDockWithSpacer(dock)
        detachViewFromParent(scrim)

        // Wrap scrim in a FrameLayout that intercepts KEYCODE_BACK when visible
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
            dockHeightPx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.START
            title = "C207ShellDock"
        }

        val scrimLp = createScrimLayoutParams()

        runCatching {
            wm.addView(dock, dockLp)
            dockAttached = true
        }
        runCatching {
            wm.addView(scrimWrapper, scrimLp)
            scrimAttached = true
        }
    }

    private fun createScrimLayoutParams(): WindowManager.LayoutParams {
        val dm = context.resources.displayMetrics
        val h = (dm.heightPixels - scrimTopPx - scrimBottomMarginPx).coerceAtLeast(200)
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            h,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            y = scrimTopPx
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
            title = "C207ShellPanels"
        }
    }

    fun updateInsets(topInset: Int, dockHeight: Int) {
        if (scrimTopPx == topInset && dockHeightPx == dockHeight) return
        scrimTopPx = topInset
        dockHeightPx = dockHeight
        scrimBottomMarginPx = dockHeight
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

    private fun detachDockWithSpacer(dock: View) {
        val parent = dock.parent as? ViewGroup ?: return
        val index = parent.indexOfChild(dock)
        val lp = dock.layoutParams
        parent.removeView(dock)
        val spacer = View(context).apply { layoutParams = lp }
        parent.addView(spacer, index)
    }

    private fun detachViewFromParent(view: View) {
        val parent = view.parent as? ViewGroup ?: return
        parent.removeView(view)
    }
}
