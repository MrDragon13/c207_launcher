package com.c207.drive.ui.art

import com.c207.drive.settings.DriveSettings
import com.c207.drive.settings.DriveSettingsCodec
import com.c207.drive.vehicle.VehicleStatus
import org.junit.Assert.*
import org.junit.Test

class VehicleArtworkTest {
    @Test fun combinesOpenPanelsLightsAndSteeringWithoutReplacingWholeCar() {
        val appearance = VehicleAppearance(position = true, low = true, left = true, right = true,
            driver = true, passenger = true, trunk = true, hood = true, steering = -1)
        val layers = appearance.layers(true)
        assertTrue(layers.containsAll(listOf("trunk", "passenger", "driver", "hood", "steer_right_large",
            "position", "low", "turn_left", "turn_right", "turn_mirror_open")))
        assertFalse(layers.contains("turn_rear"))
        assertFalse(layers.contains("rear_position"))
        assertFalse(layers.contains("turn_mirror"))
        assertTrue(layers.indexOf("trunk") < layers.indexOf("driver"))
        assertTrue(layers.indexOf("low") < layers.indexOf("turn_left"))
        assertTrue(appearance.layers(false).containsAll(listOf("trunk", "driver", "low", "turn_left", "turn_rear")))
    }

    @Test fun steeringUsesThreeStatesWithConfigurableThreshold() {
        val status = VehicleStatus(speed = null, speedFromGps = false, rpm = null, steeringAngleDeg = -20f)
        assertEquals(-1, VehicleAppearance.from(status).steering)
        assertEquals(0, VehicleAppearance.from(status, -1, showSteering = false).steering)
        assertEquals(0, VehicleAppearance.steeringStep(-14f, 0, thresholdDeg = 15))
        assertEquals(-1, VehicleAppearance.steeringStep(-15f, 0, thresholdDeg = 15))
        assertEquals(-1, VehicleAppearance.steeringStep(-13f, -1, thresholdDeg = 15)) // hysteresis
        assertEquals(0, VehicleAppearance.steeringStep(-10f, -1, thresholdDeg = 15))
        assertEquals(0, VehicleAppearance.steeringStep(20f, 0, thresholdDeg = 25))
        assertEquals(1, VehicleAppearance.steeringStep(25f, 0, thresholdDeg = 25))
        assertFalse(VehicleAppearance(steering = 1).layers(true).contains("steer_left_small"))
        assertFalse(VehicleAppearance(steering = -1).layers(true).contains("steer_right_small"))
        assertTrue(DriveSettingsCodec.fromJson("{}").showSteeringArtwork)
        assertEquals(15, DriveSettingsCodec.fromJson("{}").steeringThresholdDeg)
        val settings = DriveSettings(showSteeringArtwork = false, steeringThresholdDeg = 25)
        val decoded = DriveSettingsCodec.fromJson(DriveSettingsCodec.toJson(settings))
        assertFalse(decoded.showSteeringArtwork)
        assertEquals(25, decoded.steeringThresholdDeg)
    }

    @Test fun artworkMaskCanEraseOldSilhouetteAndPreserveUnchangedPixels() {
        val opaque = 0xffc08040.toInt()
        assertEquals(opaque, VehicleArtworkRenderer.blend(opaque, 0, 0))
        assertEquals(0, VehicleArtworkRenderer.blend(opaque, 0, 255))
        val half = VehicleArtworkRenderer.blend(opaque, 0, 128)
        assertEquals(127, half ushr 24)
        assertEquals(opaque and 0xffffff, half and 0xffffff)
    }

    @Test fun reverseAndBrakeHaveCombinedProfileArtworkAndNoFalseRightTurn() {
        val layers = VehicleAppearance(brake = true, reverse = true, right = true).layers(false)
        assertEquals(listOf("brake_reverse"), layers)
        assertFalse(VehicleAppearance().layers(true).contains("low"))
    }

    @Test fun `from fills folded mirrors and brake lights into appearance layers`() {
        val status = VehicleStatus(speed = null, speedFromGps = false, rpm = null, mirrorsFolded = true, brakeActive = true)
        val appearance = VehicleAppearance.from(status)
        assertTrue(appearance.mirrorsFolded); assertTrue(appearance.brake)
        val side = appearance.layers(false)
        assertTrue("mirrors_folded" in side); assertTrue("brake" in side)
        assertTrue("mirrors_folded" in VehicleAppearance(mirrorsFolded = true).layers(true))
        assertFalse("mirrors_folded" in VehicleAppearance(mirrorsFolded = true, driver = true).layers(true))
    }
}
