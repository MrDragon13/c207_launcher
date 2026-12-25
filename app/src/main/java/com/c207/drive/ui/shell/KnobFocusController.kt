package com.c207.drive.ui.shell

import android.app.Activity
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.SeekBar
import com.c207.drive.R
import com.c207.drive.vehicle.KnobAction
import kotlin.math.abs

/**
 * Owns rotary knob & DPAD focus routing across the dock bar, workspace cards,
 * and active overlays (including wrap-around, SeekBar tilt, and 15 s focus clear).
 */
internal class KnobFocusController(
    private val activity: Activity,
    private val shellHost: CockpitShellHost,
    private val isJournalVisible: () -> Boolean,
    private val isNightDriveActive: () -> Boolean,
    private val onTogglePlayPauseFallback: () -> Unit,
) {
    var dockKeysActive: Boolean = false
        private set

    private val clearKnobFocusRunnable = Runnable { clearKnobFocusVisuals() }

    fun touchKnobFocusTimer() {
        shellHost.root.removeCallbacks(clearKnobFocusRunnable)
        shellHost.root.postDelayed(clearKnobFocusRunnable, FOCUS_TIMEOUT_MS)
    }

    fun clearKnobFocusVisuals() {
        shellHost.root.removeCallbacks(clearKnobFocusRunnable)
        val focused = activity.window.decorView.findFocus()
        if (focused != null && focused !is EditText) focused.clearFocus()
        for (target in workspaceFocusTargets()) {
            target.isFocusableInTouchMode = false
        }
    }

    fun workspaceFocusTargets(): List<View> {
        val ids = listOf(
            R.id.btnLaunchNavigator,
            R.id.btnNavigationZoneActions,
            R.id.btnLike,
            R.id.btnPrev,
            R.id.btnPlayPause,
            R.id.btnNext,
            R.id.btnDislike,
            R.id.vehicleZoneCard,
            R.id.dockApps,
            R.id.dockScene,
            R.id.dockComand,
            R.id.dockQuickControls,
            R.id.dockVehicle,
        )
        return ids.mapNotNull { id -> shellHost.root.findViewById<View>(id) }
            .filter { it.isShown && it.isEnabled }
    }

    fun claimDockKeyboard(fromTouch: Boolean = false): Boolean {
        if (shellHost.isOverlayVisible() || isJournalVisible() || isNightDriveActive()) return false
        dockKeysActive = true
        val target = shellHost.dockVehicle
        return if (fromTouch) target.requestFocusFromTouch() else target.requestFocus()
    }

    fun moveWorkspaceFocus(action: KnobAction, fromDock: Boolean) {
        val targets = workspaceFocusTargets()
        if (targets.isEmpty()) return
        val current = activity.window.decorView.findFocus()
        val anchor = current?.takeIf { it in targets }?.let(::centerOf)
        val next = if (fromDock || anchor == null) {
            shellHost.root.findViewById<View>(R.id.btnPlayPause)
                ?.takeIf { it in targets }
                ?: targets.first()
        } else {
            pickDirectionalTarget(targets, current, anchor, action)
        }
        if (next != null) {
            if (fromDock) dockKeysActive = false
            next.isFocusableInTouchMode = true
            next.requestFocusFromTouch()
            touchKnobFocusTimer()
        }
    }

    fun rotateFocus(action: KnobAction): Boolean {
        if (isNightDriveActive()) return false
        val dock = !shellHost.isOverlayVisible() && !isJournalVisible()
        if (dock && action == KnobAction.DOWN) {
            moveWorkspaceFocus(KnobAction.DOWN, fromDock = dockKeysActive)
            return true
        }
        val newlyClaimed = dock && !dockKeysActive
        if (newlyClaimed && !claimDockKeyboard(fromTouch = true)) return false
        val root: View = shellHost.activeOverlay ?: shellHost.root
        touchKnobFocusTimer()
        val current = root.findFocus()?.takeIf { it !== root && it.isShown && it.isEnabled }
        if (current == null) {
            val fallback = if (dock) shellHost.dockVehicle else collectFocusableViews(root).firstOrNull()
            fallback?.requestFocusFromTouch()
            return true
        }
        if (handleSeekBarTilt(current, action)) return true
        if (action == KnobAction.ENTER) {
            if (!newlyClaimed) {
                if (current.isClickable) current.performClick() else onTogglePlayPauseFallback()
            }
            return true
        }
        moveLinearFocus(current, root, dock, action)
        return true
    }

    private fun handleSeekBarTilt(current: View, action: KnobAction): Boolean {
        if (current !is SeekBar || current.id != R.id.seekArtworkMotion) return false
        if (action != KnobAction.LEFT && action != KnobAction.RIGHT) return false
        val key = if (action == KnobAction.LEFT) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        val now = SystemClock.uptimeMillis()
        current.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, key, 0))
        current.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, key, 0))
        return true
    }

    private fun moveLinearFocus(current: View, root: View, dock: Boolean, action: KnobAction) {
        val forward = action == KnobAction.ROTATE_RIGHT ||
            action == KnobAction.RIGHT ||
            action == KnobAction.DOWN
        val dir = if (forward) View.FOCUS_RIGHT else View.FOCUS_LEFT
        val next = current.focusSearch(dir)?.takeIf { it.isShown && it.isEnabled }
        if (next != null) {
            next.requestFocusFromTouch()
            return
        }
        val all = if (dock) {
            listOf(
                shellHost.dockApps,
                shellHost.dockScene,
                shellHost.dockComand,
                shellHost.dockQuickControls,
                shellHost.dockVehicle,
            ).filter { it.isShown && it.isEnabled }
        } else {
            collectFocusableViews(root)
        }
        if (all.isNotEmpty()) {
            val idx = all.indexOf(current)
            val targetIdx = if (idx < 0) 0 else (idx + if (forward) 1 else -1 + all.size) % all.size
            all[targetIdx].requestFocusFromTouch()
        }
    }

    private fun centerOf(view: View): Pair<Float, Float> {
        val loc = IntArray(2)
        view.getLocationInWindow(loc)
        return (loc[0] + view.width / 2f) to (loc[1] + view.height / 2f)
    }

    private fun pickDirectionalTarget(
        targets: List<View>,
        current: View?,
        anchor: Pair<Float, Float>,
        action: KnobAction,
    ): View? = targets
        .filter { it !== current }
        .mapNotNull { target ->
            val (x, y) = centerOf(target)
            val dx = x - anchor.first
            val dy = y - anchor.second
            val (along, across) = when (action) {
                KnobAction.LEFT -> -dx to abs(dy)
                KnobAction.RIGHT -> dx to abs(dy)
                KnobAction.UP -> -dy to abs(dx)
                KnobAction.DOWN -> dy to abs(dx)
                else -> 0f to 0f
            }
            if (along <= MIN_DIRECTIONAL_PX) null else target to (along + across * CROSS_AXIS_WEIGHT)
        }
        .minByOrNull { it.second }
        ?.first

    private fun collectFocusableViews(root: View): List<View> {
        val out = mutableListOf<View>()
        fun walk(v: View) {
            if (!v.isShown || !v.isEnabled) return
            if (v !== root && (v.isClickable || v.isFocusable) && v !is ViewGroup) out += v
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
        }
        walk(root)
        return out
    }

    fun release() {
        shellHost.root.removeCallbacks(clearKnobFocusRunnable)
    }

    companion object {
        internal const val FOCUS_TIMEOUT_MS = 15_000L
        private const val MIN_DIRECTIONAL_PX = 8f
        private const val CROSS_AXIS_WEIGHT = 3f
    }
}
