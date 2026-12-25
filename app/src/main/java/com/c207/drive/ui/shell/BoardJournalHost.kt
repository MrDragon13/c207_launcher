package com.c207.drive.ui.shell

import android.content.Context
import android.view.ViewGroup
import com.c207.drive.core.model.VehicleState
import com.c207.drive.journal.BoardJournalOverlay
import com.c207.drive.journal.BoardJournalService
import com.c207.drive.vehicle.LiveFrameCache

/**
 * Wires the existing 8-tab `BoardJournalOverlay` (Обзор, Текущая, История, Заправки,
 * Диагностика, 0–100, ТО и заметки, Сигналы) cleanly into the shell without bloating
 * `MainActivity`, connecting TPMS calibration callback and 0–100 high-frequency wheel callbacks.
 */
class BoardJournalHost(
    context: Context,
    private val service: BoardJournalService,
    private val container: ViewGroup,
    private val onRestoreBackup: () -> Unit = {},
    private val onHighFreqWheelChanged: (Boolean) -> Unit,
    private val onDismissed: () -> Unit = {},
) {
    private val overlay = BoardJournalOverlay(
        context = context,
        service = service,
        onRestoreBackup = onRestoreBackup,
        onClose = {
            hide()
            onDismissed()
        }
    )

    init {
        service.setOnHighFreqWheelChanged { enabled ->
            onHighFreqWheelChanged(enabled)
        }
    }

    val isVisible: Boolean
        get() = overlay.isVisible()

    fun show(tab: BoardJournalOverlay.Tab = BoardJournalOverlay.Tab.OVERVIEW) {
        if (overlay.rootView.parent == null) {
            container.addView(
                overlay.rootView,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }
        overlay.show(tab)
        overlay.rootView.bringToFront()
    }

    fun hide() {
        overlay.hide()
    }

    fun updateLiveState(state: VehicleState, cache: LiveFrameCache? = null) {
        overlay.updateLiveState(state, cache)
    }

    fun release() {
        service.setOnHighFreqWheelChanged { }
        hide()
        (overlay.rootView.parent as? ViewGroup)?.removeView(overlay.rootView)
    }
}
