package com.c207.drive.windowing

/** Pure decisions for when an empty VirtualDisplay zone may sleep and which expected zones must be woken. */
internal object ZoneAwakePolicy {
    fun canAutoCloseEmpty(
        @Suppress("UNUSED_PARAMETER") zoneId: String,
        isExpected: Boolean,
        everPresented: Boolean,
        graceActive: Boolean,
        misses: Int,
        afterUserBack: Boolean = false
    ): Boolean {
        if (graceActive) return false
        // After an explicit user Back press, 2+ empty polls confirm the root Activity exited
        // (even if Back arrived before placement verification flipped everPresented).
        if (afterUserBack && misses >= 2) return true
        // An expected zone that has never presented is still starting (cold boot / warm launch);
        // an empty task list there is not proof the zone is unwanted.
        if (isExpected && !everPresented) return false
        return misses >= 2 || !isExpected
    }

    fun shouldRestore(expected: Set<String>, awake: Map<String, Boolean>, active: Boolean): Set<String> {
        if (!active) return emptySet()
        return expected.filterTo(LinkedHashSet()) { awake[it] == false }
    }
}
