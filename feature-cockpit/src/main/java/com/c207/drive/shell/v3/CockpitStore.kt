package com.c207.drive.shell.v3

import java.util.concurrent.CopyOnWriteArrayList

class CockpitStore(initialState: ShellStateV3 = ShellStateV3()) {
    @Volatile
    var state: ShellStateV3 = initialState
        private set

    private val listeners = CopyOnWriteArrayList<(ShellStateV3, ContextSlotState) -> Unit>()

    fun dispatch(event: ShellEvent): ShellStateV3 {
        val next = ShellReducer.reduce(state, event)
        if (next != state) {
            state = next
            val slot = AdaptiveSurfacePolicy.select(next)
            for (listener in listeners) {
                listener(next, slot)
            }
        }
        return next
    }

    fun onBackPressed(): Boolean {
        val (next, consumed) = ShellReducer.onBackPressed(state)
        if (next != state) {
            state = next
            val slot = AdaptiveSurfacePolicy.select(next)
            for (listener in listeners) {
                listener(next, slot)
            }
        }
        return consumed
    }

    fun currentContextSlot(): ContextSlotState = AdaptiveSurfacePolicy.select(state)

    fun addListener(listener: (ShellStateV3, ContextSlotState) -> Unit) {
        listeners.add(listener)
        listener(state, currentContextSlot())
    }

    fun removeListener(listener: (ShellStateV3, ContextSlotState) -> Unit) {
        listeners.remove(listener)
    }
}
