package com.c207.drive.core.model

import com.c207.drive.core.geometry.SafeArea
import com.c207.drive.core.geometry.WorkspaceGeometryEngine
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceValidatorTest {
    @Test
    fun validatesBuiltIn7030And502525At300Dpi() {
        val content = SafeArea(0, 112, 2400, 792)
        val p7030 = BuiltInProfiles.byId(BuiltInProfiles.ID_CITY_70_30, fullMusicInZone = true)
        val rects7030 = WorkspaceGeometryEngine.computeZoneRects(
            content, p7030.zones.map { it.fractionPercent }, p7030.zones.map { it.id }, 300
        )
        assertTrue(WorkspaceValidator.validate(p7030.zones, rects7030).valid)

        val p3 = BuiltInProfiles.byId(BuiltInProfiles.ID_INFO_50_25_25, fullMusicInZone = false)
        val rects3 = WorkspaceGeometryEngine.computeZoneRects(
            content, p3.zones.map { it.fractionPercent }, p3.zones.map { it.id }, 300
        )
        assertTrue(WorkspaceValidator.validate(p3.zones, rects3).valid)
    }

    @Test
    fun rejectsNarrowZoneBelowMinWidthDp() {
        val content = SafeArea(0, 112, 2400, 792)
        val zones = listOf(
            ZoneSpec("nav", 80, ContentSpec.AndroidApp("ru.yandex.yandexnavi"), minWidthDp = 420),
            ZoneSpec("media", 20, ContentSpec.AndroidApp("ru.yandex.music"), minWidthDp = 320)
        )
        val rects = WorkspaceGeometryEngine.computeZoneRects(content, listOf(80, 20), listOf("nav", "media"), 300)
        val res = WorkspaceValidator.validate(zones, rects)
        assertFalse(res.valid)
        assertTrue(res.reason?.contains("zone_media_too_narrow") == true)
    }
}
