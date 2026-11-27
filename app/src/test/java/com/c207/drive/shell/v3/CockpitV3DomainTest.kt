package com.c207.drive.shell.v3

import com.c207.drive.core.geometry.DisplayLayoutSnapshot
import com.c207.drive.core.model.BuiltInProfiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class RecordingEffects : CockpitEffectHandler {
    val calls = mutableListOf<String>()
    override fun applyScene(sceneId: String, generation: Long) {
        calls.add("applyScene:$sceneId:$generation")
    }
    override fun launchAppInZone(zoneId: String, packageName: String): CommandProgress {
        calls.add("launchZone:$zoneId:$packageName")
        return CommandProgress.EXECUTING
    }
    override fun launchAppFullscreen(packageName: String): CommandProgress {
        calls.add("launchFull:$packageName")
        return CommandProgress.COMMITTED
    }
    override fun maximizeZone(zoneId: String): CommandProgress {
        calls.add("maximize:$zoneId")
        return CommandProgress.EXECUTING
    }
    override fun restoreZone(zoneId: String): CommandProgress {
        calls.add("restore:$zoneId")
        return CommandProgress.EXECUTING
    }
    override fun openOemCamera(): Boolean {
        calls.add("oemCamera")
        return true
    }
    override fun openOemComand(): Boolean {
        calls.add("oemComand")
        return true
    }
    override fun mediaPlayPause() { calls.add("mediaPlayPause") }
    override fun mediaNext() { calls.add("mediaNext") }
    override fun mediaPrev() { calls.add("mediaPrev") }
    override fun toggleTheme() { calls.add("toggleTheme") }
    override fun screenOff() { calls.add("screenOff") }
    override fun toggleStatusBar() { calls.add("toggleStatusBar") }
}

class CockpitV3DomainTest {

    @Test
    fun musicVisible_noDuplicateMediaCapsuleInDock() {
        val state = ShellStateV3(
            musicZoneVisibility = ObservedVisibility.VISIBLE,
            playingYandexMusic = true,
            mediaTitle = "After Dark"
        )
        val slot = AdaptiveSurfacePolicy.select(state)
        assertEquals(ContextSlotKind.EMPTY, slot.kind)
    }

    @Test
    fun musicHiddenAndPlaying_showsMediaCapsule() {
        val state = ShellStateV3(
            musicZoneVisibility = ObservedVisibility.HIDDEN,
            playingYandexMusic = true,
            mediaTitle = "After Dark",
            mediaArtist = "Mr. Kitty"
        )
        val slot = AdaptiveSurfacePolicy.select(state)
        assertEquals(ContextSlotKind.MEDIA, slot.kind)
        assertEquals("After Dark", slot.title)
    }

    @Test
    fun musicUnknownAndPlaying_showsReturnMusicFallback() {
        val state = ShellStateV3(
            musicZoneVisibility = ObservedVisibility.UNKNOWN,
            playingYandexMusic = true,
            mediaTitle = "Track"
        )
        val slot = AdaptiveSurfacePolicy.select(state)
        assertEquals(ContextSlotKind.MEDIA_RETURN, slot.kind)
    }

    @Test
    fun oemCameraPreemptsPanelsAndCapsulesAndBlocksCommands() {
        val store = CockpitStore(
            ShellStateV3(
                activePanel = ShellPanel.APPLICATIONS,
                playingYandexMusic = true,
                musicZoneVisibility = ObservedVisibility.HIDDEN
            )
        )
        val effects = RecordingEffects()
        val router = CommandRouter(store, effects)

        store.dispatch(ShellEvent.OemCameraChanged(true))
        assertEquals(ShellPanel.NONE, store.state.activePanel)
        assertEquals(ContextSlotKind.OEM_SUSPENDED, store.currentContextSlot().kind)

        val blocked = router.dispatch(CockpitCommand.OpenScenePicker)
        assertEquals(CommandProgress.BLOCKED, blocked.progress)
        assertEquals(ShellPanel.NONE, store.state.activePanel)
    }

    @Test
    fun verifiedVehicleAlertOverridesMediaCapsule() {
        val state = ShellStateV3(
            musicZoneVisibility = ObservedVisibility.HIDDEN,
            playingYandexMusic = true,
            verifiedVehicleAlert = VerifiedVehicleAlert("door_fl", "Дверь водителя открыта", "C207 Coupé")
        )
        val slot = AdaptiveSurfacePolicy.select(state)
        assertEquals(ContextSlotKind.VERIFIED_VEHICLE_ALERT, slot.kind)
        assertEquals("door_fl", slot.alertId)
    }

    @Test
    fun systemCallActiveAllowsHfpAndAvoidsOverlayCompetition() {
        val state = ShellStateV3(
            musicZoneVisibility = ObservedVisibility.HIDDEN,
            playingYandexMusic = true,
            systemCallActive = true
        )
        val slot = AdaptiveSurfacePolicy.select(state)
        assertEquals(ContextSlotKind.EMPTY, slot.kind)
    }

    @Test
    fun openAppRoutesIdenticallyFromCatalogAndZone() {
        val store = CockpitStore()
        val effects = RecordingEffects()
        val router = CommandRouter(store, effects)

        router.dispatch(CockpitCommand.OpenApp("ru.yandex.music", Destination.Zone("media")))
        router.dispatch(CockpitCommand.AssignZoneApp("media", "ru.yandex.music"))

        assertEquals(
            listOf("launchZone:media:ru.yandex.music", "launchZone:media:ru.yandex.music"),
            effects.calls
        )
    }

    @Test
    fun sceneShortTapOpensPickerNotEditorAndBackWalksHierarchy() {
        val store = CockpitStore()
        val effects = RecordingEffects()
        val router = CommandRouter(store, effects)

        router.dispatch(CockpitCommand.OpenScenePicker)
        assertEquals(ShellPanel.SCENE_PICKER, store.state.activePanel)

        router.dispatch(CockpitCommand.OpenSceneEditor)
        assertEquals(ShellPanel.SCENE_EDITOR, store.state.activePanel)

        assertTrue(store.onBackPressed())
        assertEquals(ShellPanel.SCENE_PICKER, store.state.activePanel)

        assertTrue(store.onBackPressed())
        assertEquals(ShellPanel.NONE, store.state.activePanel)
        assertFalse(store.onBackPressed())
    }

    @Test
    fun staleSceneTransactionCallbackIsRejected() {
        val store = CockpitStore()
        val s1 = store.dispatch(ShellEvent.SelectScene(BuiltInProfiles.ID_MEDIA_100))
        val s2 = store.dispatch(ShellEvent.SelectScene(BuiltInProfiles.ID_INFO_50_25_25))

        // Old generation tries to commit
        store.dispatch(
            ShellEvent.TransactionUpdated(
                generation = s1.transactionGeneration,
                phase = TransactionPhase.COMMITTED,
                appliedSceneId = BuiltInProfiles.ID_MEDIA_100
            )
        )
        assertNotEquals(BuiltInProfiles.ID_MEDIA_100, store.state.appliedSceneId)

        // Current generation commits
        store.dispatch(
            ShellEvent.TransactionUpdated(
                generation = s2.transactionGeneration,
                phase = TransactionPhase.COMMITTED,
                appliedSceneId = BuiltInProfiles.ID_INFO_50_25_25
            )
        )
        assertEquals(BuiltInProfiles.ID_INFO_50_25_25, store.state.appliedSceneId)
        assertEquals(TransactionPhase.COMMITTED, store.state.transactionPhase)
    }

    @Test
    fun displayLayoutSnapshotRespectsHiddenTopBarWithoutHardcoded112() {
        val visibleTop = DisplayLayoutSnapshot(
            widthPx = 2400,
            heightPx = 896,
            insetLeft = 0,
            insetTop = 112,
            insetRight = 0,
            insetBottom = 0,
            statusBarHidden = false
        )
        val hiddenTop = visibleTop.copy(statusBarHidden = true)

        val profile = BuiltInProfiles.byId(BuiltInProfiles.ID_CITY_70_30)
        val rectVisible = visibleTop.zoneRects(profile).first()
        val rectHidden = hiddenTop.zoneRects(profile).first()

        assertEquals(126, rectVisible.top) // 112 + 14 outer padding
        assertEquals(14, rectHidden.top)   // 0 + 14 outer padding
        assertTrue(rectHidden.heightPx > rectVisible.heightPx)
    }

    @Test
    fun split5050ProfileIsValid() {
        val p = BuiltInProfiles.byId(BuiltInProfiles.ID_SPLIT_50_50)
        assertEquals(2, p.zones.size)
        assertEquals(50, p.zones[0].fractionPercent)
        assertEquals(50, p.zones[1].fractionPercent)
    }

    @Test
    fun visibilityHysteresisPreventsFlapping() {
        val h = VisibilityHysteresis(holdMs = 220L, initial = ObservedVisibility.VISIBLE)
        assertEquals(ObservedVisibility.VISIBLE, h.update(ObservedVisibility.HIDDEN, 1000L))
        assertEquals(ObservedVisibility.VISIBLE, h.update(ObservedVisibility.HIDDEN, 1150L))
        assertEquals(ObservedVisibility.HIDDEN, h.update(ObservedVisibility.HIDDEN, 1220L))
        assertNull(ShellStateV3().maximizedZoneId)
    }
}
