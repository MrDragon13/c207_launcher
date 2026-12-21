package com.c207.drive

import com.c207.drive.vehicle.VehicleStatus
import org.junit.Assert.*
import org.junit.Test

class VehicleArtworkTest {
    @Test fun combinesOpenPanelsLightsAndSteeringWithoutReplacingWholeCar() {
        val appearance = VehicleAppearance(position = true, low = true, left = true, right = true,
            driver = true, passenger = true, trunk = true, hood = true, steering = -2)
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

    @Test fun steeringPreferenceDefaultsOnAndCanBePersistentlyDisabled() {
        val status = VehicleStatus(speed = null, speedFromGps = false, rpm = null, steeringAngleDeg = -350f)
        assertEquals(-2, VehicleAppearance.from(status).steering)
        assertEquals(0, VehicleAppearance.from(status, -2, showSteering = false).steering)
        assertEquals(-2, VehicleAppearance.steeringStep(-270f, -2))
        assertEquals(-1, VehicleAppearance.steeringStep(-80f, -1))
        assertTrue(DriveSettingsCodec.fromJson("{}").showSteeringArtwork)
        val settings = DriveSettings(showSteeringArtwork = false)
        assertFalse(DriveSettingsCodec.fromJson(DriveSettingsCodec.toJson(settings)).showSteeringArtwork)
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
}
