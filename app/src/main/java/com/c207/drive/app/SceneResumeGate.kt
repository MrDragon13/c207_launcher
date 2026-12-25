package com.c207.drive.app

import com.c207.drive.core.model.BuiltInProfiles
import com.c207.drive.settings.DriveSettings
import com.c207.drive.settings.StartupMode

/** Coalesces simultaneous reasons to restore into one foreground transition. */
internal class SceneResumeGate {
    data class Request(val id: String, val persist: Boolean)
    private var initialSceneApplied = false
    private var pendingSceneIntentId: String? = null
    private var restore = false
    private var suppressed = false

    fun request(id: String) {
        if (BuiltInProfiles.all().any { it.id == id }) pendingSceneIntentId = id
    }

    fun defer(allowed: Boolean = true) {
        restore = true
        if (!allowed) suppressed = true
    }

    fun take(settings: DriveSettings?, started: Boolean, blocked: Boolean, currentId: String?): Request? {
        if (settings == null || !started || blocked) return null
        val explicit = pendingSceneIntentId
        val first = !initialSceneApplied
        val resume = restore && !suppressed
        restore = false
        suppressed = false
        if (explicit == null && !first && !resume) return null
        pendingSceneIntentId = null
        initialSceneApplied = true
        val id = explicit ?: when {
            first && settings.startupMode == StartupMode.DRIVING_7030 -> BuiltInProfiles.ID_CITY_70_30
            first -> settings.activeProfileId
            else -> currentId ?: settings.activeProfileId
        }
        return Request(id, explicit != null || id != settings.activeProfileId)
    }
}
