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
    override fun applyScene(sceneId: String, generation: Long, draft: SceneDraft?) {
        calls.add("applyScene:$sceneId:$generation")
    }
    override fun restoreScene(sceneId: String, generation: Long) {
        calls.add("restoreScene:$sceneId:$generation")
    }
    override fun launchAppInZone(zoneId: String, packageName: String, temporary: Boolean): CommandProgress {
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
    override fun swapZones(command: CockpitCommand.SwapZones): CommandProgress {
        calls.add("swap:${command.firstZoneId}:${command.secondZoneId}")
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
    fun manualMotionModeSurvivesSceneMediaAndOemStateChanges() {
        val store = CockpitStore()
        val router = CommandRouter(store, RecordingEffects())
        for (mode in MotionMode.entries) {
            router.dispatch(CockpitCommand.SetMotionMode(mode))
            assertEquals(mode, store.state.motionMode)
            for (event in listOf(
                ShellEvent.OpenPanel(ShellPanel.APPLICATIONS),
                ShellEvent.MediaPlaybackChanged(true, "Track", "Artist"),
                ShellEvent.AccSleepChanged(true),
                ShellEvent.AccSleepChanged(false),
                ShellEvent.ComandDisplayChanged(true),
                ShellEvent.ComandDisplayChanged(false),
                ShellEvent.ClosePanels
            )) {
                store.dispatch(event)
                assertEquals(mode, store.state.motionMode)
            }
        }
    }
    @Test
    fun comandRequestSuspendsCockpitBeforeTheVendorResponds() {
        val store = CockpitStore()
        val effects = RecordingEffects()
        val router = CommandRouter(store, effects)
        store.dispatch(ShellEvent.OpenPanel(ShellPanel.VEHICLE_CENTER))

        val command = router.dispatch(CockpitCommand.OpenOemComand)

        assertEquals(CommandProgress.EXECUTING, command.progress)
        assertTrue(store.state.windowChangesSuspended)
        assertEquals(ShellPanel.NONE, store.state.activePanel)
        assertEquals(ContextSlotKind.OEM_SUSPENDED, store.currentContextSlot().kind)
        assertEquals(CommandProgress.BLOCKED, router.dispatch(CockpitCommand.OpenApplications).progress)
        assertEquals(listOf("oemComand"), effects.calls)
    }

    @Test
    fun comandReleaseCannotReleaseAnOverlappingCamera() {
        val store = CockpitStore()
        store.dispatch(ShellEvent.ComandLaunchChanged(true))
        store.dispatch(ShellEvent.ComandDisplayChanged(true))
        assertFalse(store.state.comandLaunchPending)
        assertTrue(store.state.comandDisplayActive)

        store.dispatch(ShellEvent.OemCameraChanged(true))
        store.dispatch(ShellEvent.ComandDisplayChanged(false))
        assertTrue(store.state.displaySuspended)
        assertFalse(store.state.comandDisplayActive)
        store.dispatch(ShellEvent.OemCameraChanged(false))
        assertFalse(store.state.displaySuspended)
    }

    @Test
    fun requestingZoneFocusDoesNotPretendAndroidHasResizedTheWindow() {
        val store = CockpitStore()
        val effects = RecordingEffects()
        val router = CommandRouter(store, effects)

        val result = router.dispatch(CockpitCommand.MaximizeZone("nav"))

        assertEquals(CommandProgress.EXECUTING, result.progress)
        assertEquals(listOf("maximize:nav"), effects.calls)
        assertNull(store.state.maximizedZoneId)
        assertEquals(BuiltInProfiles.ID_CITY_70_30, store.state.appliedSceneId)
    }

    @Test
    fun temporaryZoneSurvivesFailedRestoreAndClearsOnConfirmation() {
        val store = CockpitStore()
        val scene = store.state.appliedSceneId
        val initial = store.dispatch(ShellEvent.SelectScene(scene))
        val presentation = ScenePresentation(
            ObservedVisibility.HIDDEN, "ru.yandex.yandexnavi", "ru.yandex.music", "nav", "nav"
        )
        store.dispatch(
            ShellEvent.TransactionUpdated(
                initial.transactionGeneration, TransactionPhase.COMMITTED, scene, presentation = presentation
            )
        )
        assertEquals("nav", store.state.maximizedZoneId)
        val failed = store.dispatch(ShellEvent.SelectScene(scene))
        store.dispatch(ShellEvent.TransactionUpdated(failed.transactionGeneration, TransactionPhase.DEGRADED))
        assertEquals("nav", store.state.maximizedZoneId)
        val restore = store.dispatch(ShellEvent.SelectScene(scene))
        store.dispatch(ShellEvent.TransactionUpdated(restore.transactionGeneration, TransactionPhase.COMMITTED, scene))
        assertNull(store.state.maximizedZoneId)
        assertEquals(scene, store.state.appliedSceneId)
    }

    @Test
    fun sceneEditorBackRestoresThePanelThatOpenedIt() {
        for (source in listOf(ShellPanel.SCENE_PICKER, ShellPanel.SETTINGS)) {
            val store = CockpitStore(ShellStateV3(activePanel = source))
            val router = CommandRouter(store, RecordingEffects())
            router.dispatch(CockpitCommand.OpenSceneEditor)
            assertEquals(ShellPanel.SCENE_EDITOR, store.state.activePanel)
            assertTrue(store.onBackPressed())
            assertEquals(source, store.state.activePanel)
        }
    }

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
    fun choosingAnAppRetainsZoneScopeAndBackReturnsToThatZone() {
        val store = CockpitStore()
        val router = CommandRouter(store, RecordingEffects())
        assertEquals(CommandProgress.BLOCKED, router.dispatch(CockpitCommand.ChooseZoneApp).progress)
        router.dispatch(CockpitCommand.OpenZoneActions("media"))
        assertEquals(CommandProgress.COMMITTED, router.dispatch(CockpitCommand.ChooseZoneApp).progress)
        assertEquals(ShellPanel.APPLICATIONS, store.state.activePanel)
        assertEquals("media", store.state.zoneActionsTargetId)

        assertTrue(store.onBackPressed())
        assertEquals(ShellPanel.ZONE_ACTIONS, store.state.activePanel)
        assertEquals("media", store.state.zoneActionsTargetId)
        assertTrue(store.onBackPressed())
        assertEquals(ShellPanel.SCENE_PICKER, store.state.activePanel)
        assertNull(store.state.zoneActionsTargetId)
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
    fun returnToCockpitRestoresLastAppliedSceneAsNewTransaction() {
        val store = CockpitStore()
        val effects = RecordingEffects()
        val router = CommandRouter(store, effects)
        val pending = store.dispatch(ShellEvent.SelectScene(BuiltInProfiles.ID_MEDIA_100))
        store.dispatch(ShellEvent.OpenPanel(ShellPanel.APPLICATIONS))

        val result = router.dispatch(CockpitCommand.ReturnToCockpit)

        val restored = store.state
        assertEquals(CommandProgress.EXECUTING, result.progress)
        assertEquals(BuiltInProfiles.ID_CITY_70_30, restored.selectedSceneId)
        assertEquals(ShellPanel.NONE, restored.activePanel)
        assertEquals(pending.transactionGeneration + 1, restored.transactionGeneration)
        assertEquals(TransactionPhase.PREPARING, restored.transactionPhase)
        assertEquals(listOf("restoreScene:${restored.appliedSceneId}:${restored.transactionGeneration}"), effects.calls)
    }
    @Test
    fun degradedSceneKeepsTheLastConfirmedComposition() {
        val store = CockpitStore()
        val target = BuiltInProfiles.ID_INFO_50_25_25
        val selected = store.dispatch(ShellEvent.SelectScene(target))

        store.dispatch(
            ShellEvent.TransactionUpdated(
                generation = selected.transactionGeneration,
                phase = TransactionPhase.DEGRADED,
                appliedSceneId = target
            )
        )

        assertEquals(TransactionPhase.DEGRADED, store.state.transactionPhase)
        assertEquals(target, store.state.selectedSceneId)
        assertEquals(BuiltInProfiles.ID_CITY_70_30, store.state.appliedSceneId)
    }

    @Test
    fun degradedSceneIsActionableUntilAnotherSceneStarts() {
        val store = CockpitStore()
        val target = BuiltInProfiles.ID_INFO_50_25_25
        val generation = store.dispatch(ShellEvent.SelectScene(target)).transactionGeneration
        store.dispatch(ShellEvent.TransactionUpdated(generation, TransactionPhase.DEGRADED))

        assertEquals("SCENE_RECOVERY", store.currentContextSlot().kind.name)
        store.dispatch(ShellEvent.OpenPanel(ShellPanel.SCENE_PICKER))
        assertEquals(ContextSlotKind.USER_PANEL, store.currentContextSlot().kind)
        store.dispatch(ShellEvent.OemCameraChanged(true))
        assertEquals(ContextSlotKind.OEM_SUSPENDED, store.currentContextSlot().kind)
        store.dispatch(ShellEvent.OemCameraChanged(false))
        store.dispatch(ShellEvent.MusicVisibilityObserved(ObservedVisibility.HIDDEN))
        store.dispatch(ShellEvent.MediaPlaybackChanged(true, "Track", "Artist"))
        assertEquals(ContextSlotKind.MEDIA, store.currentContextSlot().kind)
        store.dispatch(ShellEvent.MediaPlaybackChanged(false, "", ""))
        assertEquals("SCENE_RECOVERY", store.currentContextSlot().kind.name)
        store.dispatch(ShellEvent.SelectScene(BuiltInProfiles.ID_CITY_70_30))
        store.dispatch(ShellEvent.TransactionUpdated(generation, TransactionPhase.DEGRADED))
        assertEquals(ContextSlotKind.SCENE_TRANSITION, store.currentContextSlot().kind)
    }

    @Test
    fun aFinishedSceneCannotBeReopenedByLateWindowEvents() {
        val store = CockpitStore()
        val target = BuiltInProfiles.ID_INFO_50_25_25
        val generation = store.dispatch(ShellEvent.SelectScene(target)).transactionGeneration
        store.dispatch(ShellEvent.TransactionUpdated(generation, TransactionPhase.COMMITTED, target))

        store.dispatch(ShellEvent.TransactionUpdated(generation, TransactionPhase.VERIFYING))

        assertEquals(TransactionPhase.COMMITTED, store.state.transactionPhase)
        assertEquals(target, store.state.appliedSceneId)
    }

    @Test
    fun musicCapsuleRestoresThePreviouslyConfirmedSplitScene() {
        val store = CockpitStore()
        val effects = RecordingEffects()
        val router = CommandRouter(store, effects)
        val balance = BuiltInProfiles.ID_SPLIT_50_50
        val focus = BuiltInProfiles.ID_FOCUS_100
        for (scene in listOf(balance, focus)) {
            val tx = store.dispatch(ShellEvent.SelectScene(scene))
            store.dispatch(ShellEvent.TransactionUpdated(tx.transactionGeneration, TransactionPhase.COMMITTED, scene))
        }
        store.dispatch(ShellEvent.MusicVisibilityObserved(ObservedVisibility.HIDDEN))
        store.dispatch(ShellEvent.MediaPlaybackChanged(true, "Track", "Artist"))

        assertEquals(ContextSlotKind.MEDIA, store.currentContextSlot().kind)
        val result = router.dispatch(CockpitCommand.ReturnToMusic)

        assertEquals(CommandProgress.EXECUTING, result.progress)
        assertEquals(balance, store.state.selectedSceneId)
        assertEquals(focus, store.state.appliedSceneId)
        assertEquals(listOf("applyScene:$balance:${store.state.transactionGeneration}"), effects.calls)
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
    fun commandBarPanelsAndZonesShareTheSameReservedTopEdge() {
        val layout = DisplayLayoutSnapshot(
            widthPx = 2400,
            heightPx = 896,
            insetLeft = 8,
            insetTop = 148,
            insetRight = 12,
            insetBottom = 18,
            topCommandBarHeightPx = 136
        )
        val profile = BuiltInProfiles.byId(BuiltInProfiles.ID_CITY_70_30)
        val panel = layout.panelBounds()
        val zone = layout.zoneRects(profile).first()

        assertEquals(148, layout.topCommandBarBounds().bottom)
        assertEquals(148, panel.top)
        assertEquals(878, panel.bottom)
        assertEquals(8, panel.left)
        assertEquals(2388, panel.right)
        assertEquals(panel.top + layout.outerPaddingPx, zone.top)
        assertEquals(panel.bottom - layout.outerPaddingPx, zone.bottom)
        val hidden = layout.copy(statusBarHidden = true)
        assertEquals(136, hidden.topCommandBarBounds().bottom)
        assertEquals(150, hidden.zoneRects(profile).first().top)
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

    @Test
    fun sceneCommitPublishesObservedMusicAndFocusBeforeTheCapsuleIsSelected() {
        val store = CockpitStore(ShellStateV3(playingYandexMusic = true, musicZoneVisibility = ObservedVisibility.VISIBLE))
        val slots = mutableListOf<ContextSlotKind>()
        store.addListener { _, slot -> slots.add(slot.kind) }
        val next = store.dispatch(ShellEvent.SelectScene(BuiltInProfiles.ID_FOCUS_100))
        store.dispatch(ShellEvent.TransactionUpdated(
            next.transactionGeneration,
            TransactionPhase.COMMITTED,
            BuiltInProfiles.ID_FOCUS_100,
            presentation = ScenePresentation(ObservedVisibility.HIDDEN, "ru.dublgis.dgismobile", "ru.yandex.music", "nav")
        ))
        assertEquals(listOf(ContextSlotKind.EMPTY, ContextSlotKind.SCENE_TRANSITION, ContextSlotKind.MEDIA), slots)
        assertEquals("ru.dublgis.dgismobile", store.state.activeNavPackage)
    }

    @Test
    fun musicReturnKeepsTheCapsuleUntilTheWindowIsConfirmed() {
        val target = BuiltInProfiles.ID_SPLIT_50_50
        val store = CockpitStore(ShellStateV3(
            appliedSceneId = BuiltInProfiles.ID_FOCUS_100,
            lastSplitSceneId = target,
            playingYandexMusic = true,
            musicZoneVisibility = ObservedVisibility.HIDDEN
        ))
        val effects = RecordingEffects()
        val router = CommandRouter(store, effects)

        assertEquals(ContextSlotKind.MEDIA, store.currentContextSlot().kind)
        assertEquals(CommandProgress.EXECUTING, router.dispatch(CockpitCommand.ReturnToMusic).progress)
        val generation = store.state.transactionGeneration
        assertEquals(ContextSlotKind.MEDIA, store.currentContextSlot().kind)
        assertEquals(CommandProgress.BLOCKED, router.dispatch(CockpitCommand.ReturnToMusic).progress)
        assertEquals(listOf("applyScene:$target:$generation"), effects.calls)

        store.dispatch(ShellEvent.TransactionUpdated(generation, TransactionPhase.VERIFYING))
        assertEquals(ContextSlotKind.MEDIA, store.currentContextSlot().kind)
        store.dispatch(ShellEvent.TransactionUpdated(generation, TransactionPhase.DEGRADED))
        assertEquals(ContextSlotKind.MEDIA, store.currentContextSlot().kind)

        router.dispatch(CockpitCommand.ReturnToMusic)
        store.dispatch(ShellEvent.TransactionUpdated(
            store.state.transactionGeneration, TransactionPhase.COMMITTED, target,
            presentation = ScenePresentation(ObservedVisibility.VISIBLE, "ru.yandex.yandexnavi", "ru.yandex.music", "nav")
        ))
        assertEquals(ContextSlotKind.EMPTY, store.currentContextSlot().kind)
    }

    @Test
    fun accSleepCancelsPendingSceneAndWakeCannotReleaseCamera() {
        val store = CockpitStore()
        val router = CommandRouter(store, RecordingEffects())
        val pending = store.dispatch(ShellEvent.SelectScene(BuiltInProfiles.ID_SPLIT_50_50))
        store.dispatch(ShellEvent.AccSleepChanged(true))
        store.dispatch(ShellEvent.TransactionUpdated(pending.transactionGeneration, TransactionPhase.COMMITTED, BuiltInProfiles.ID_SPLIT_50_50))
        assertEquals(TransactionPhase.FAILED, store.state.transactionPhase)
        assertEquals(BuiltInProfiles.ID_CITY_70_30, store.state.appliedSceneId)
        assertEquals(CommandProgress.BLOCKED, router.dispatch(CockpitCommand.ReturnToCockpit).progress)

        store.dispatch(ShellEvent.OemCameraChanged(true))
        store.dispatch(ShellEvent.AccSleepChanged(false))
        assertTrue(store.state.displaySuspended)
        assertFalse(store.onBackPressed())
        store.dispatch(ShellEvent.OemCameraChanged(false))
        assertFalse(store.state.displaySuspended)
    }

    @Test
    fun accWakeWaitsForPhysicalDisplayAndDisplayWakeWaitsForAcc() {
        val store = CockpitStore()
        val router = CommandRouter(store, RecordingEffects())
        val pending = store.dispatch(ShellEvent.SelectScene(BuiltInProfiles.ID_SPLIT_50_50))

        store.dispatch(ShellEvent.DisplayAwakeChanged(false))
        store.dispatch(ShellEvent.AccSleepChanged(true))
        store.dispatch(ShellEvent.AccSleepChanged(false))
        store.dispatch(ShellEvent.TransactionUpdated(
            pending.transactionGeneration, TransactionPhase.COMMITTED, BuiltInProfiles.ID_SPLIT_50_50
        ))
        assertEquals(TransactionPhase.FAILED, store.state.transactionPhase)
        assertEquals(BuiltInProfiles.ID_CITY_70_30, store.state.appliedSceneId)
        assertEquals(CommandProgress.BLOCKED, router.dispatch(CockpitCommand.ReturnToCockpit).progress)

        store.dispatch(ShellEvent.AccSleepChanged(true))
        store.dispatch(ShellEvent.DisplayAwakeChanged(true))
        assertTrue(store.state.windowChangesSuspended)
        store.dispatch(ShellEvent.AccSleepChanged(false))
        assertFalse(store.state.windowChangesSuspended)
    }

    @Test
    fun cameraTakesPriorityBeforeLaunchAndRejectsDuplicateRequest() {
        val store = CockpitStore(ShellStateV3(activePanel = ShellPanel.APPLICATIONS))
        val effects = RecordingEffects()
        val router = CommandRouter(store, effects)
        router.dispatch(CockpitCommand.OpenOemCamera)
        assertTrue(store.state.cameraLaunchPending)
        assertEquals(ShellPanel.NONE, store.state.activePanel)
        assertEquals(ContextSlotKind.OEM_SUSPENDED, store.currentContextSlot().kind)
        assertEquals(CommandProgress.BLOCKED, router.dispatch(CockpitCommand.OpenOemCamera).progress)
        assertEquals(listOf("oemCamera"), effects.calls)

        store.dispatch(ShellEvent.OemCameraChanged(true))
        assertFalse(store.state.cameraLaunchPending)
        assertTrue(store.state.displaySuspended)
    }
}
