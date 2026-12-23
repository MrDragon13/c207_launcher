package com.c207.drive.vehicle

/** Complete EventCenter MCU serial envelopes, not arbitrary CAN payloads. */
object FactoryMcuFrame {
    fun isValid(frame: ByteArray?, command: Int): Boolean {
        if (frame == null || frame.size !in 6..256) return false
        fun b(i: Int) = frame[i].toInt() and 255
        if (b(0) != 0xf2 || b(1) != 0 || b(2) != 0xa1 || b(3) + 5 != frame.size || b(4) != command) return false
        var sum = 0
        for (i in 1 until frame.size) sum += frame[i].toInt() and 0xFF
        return (sum and 0xFF) == 255
    }

    /** RPM and signed ambient temperature are independent of the display unit.
     * Raw speed and range remain diagnostic until their unit policy is supplied by 8902. */
    fun dashboard(frame: ByteArray?): CanReading.Dashboard? {
        if (!isValid(frame, 0x19) || frame?.size != 24) return null
        fun word(i: Int) = ((frame[i].toInt() and 255) shl 8) or (frame[i + 1].toInt() and 255)
        val rpm = BroadcastSanitizer.sanitizeRpm(word(13))
        val temp = Ntg45TelemetrySanitizer.sanitizeOutsideTempC(word(17).toShort().toFloat() / 10f)
        return CanReading.Dashboard(null, rpm, temp, rawFuel = word(15).toString(),
            rawConsumption = (word(6) / 10f).toString(), source = "zxw_mcu_dashboard")
    }

    data class Openings(val driver: Boolean, val passenger: Boolean, val hood: Boolean, val trunk: Boolean)

    /** EventService.onCmdKSW0x00_0xA1_0x12Event: doorLeftFront 0x10,
     * doorRightFront 0x20, doorFront 0x08, doorBack 0x04. Front doors
     * confirmed on this C207; hood/trunk still need a physical capture. */
    fun openings(frame: ByteArray?): Openings? {
        if (!isValid(frame, 0x12) || frame?.size != 7) return null
        val flags = frame[5].toInt() and 255
        return Openings(flags and 0x10 != 0, flags and 0x20 != 0,
            flags and 0x08 != 0, flags and 0x04 != 0)
    }

    fun driverDoor(frame: ByteArray?): Boolean? = openings(frame)?.driver
    fun passengerDoor(frame: ByteArray?): Boolean? = openings(frame)?.passenger

    /** 0x1D raw CAN frame envelope forwarded by EventCenter (`onCmdKSW0x00_0xA1_0x1DEvent`).
     * Supports standard 11-bit data frames (`frame[9] & 0xF == 0`, `frame[10] & 0xF == 0`). */
    fun rawCan1D(frame: ByteArray?): Pair<Int, ByteArray>? {
        if (!isValid(frame, 0x1D) || frame == null || frame.size < 13) return null
        fun b(i: Int) = frame[i].toInt() and 255
        if ((b(9) and 0x0F) != 0) return null // data frame only
        if ((b(10) and 0x0F) != 0) return null // standard 11-bit ID only
        val dlc = b(11) and 0x0F
        if (dlc !in 1..8 || frame.size != 13 + dlc) return null
        val canId = (b(7) shl 8) or b(8)
        if (canId !in 0..0x7ff) return null
        return canId to frame.copyOfRange(12, 12 + dlc)
    }

    /** 0x10 status as decoded by EventService and the OEM gear enum. */
    fun controls(frame: ByteArray?): CanReading.Controls? {
        if (!isValid(frame, 0x10) || frame?.size != 8) return null
        val first = frame[5].toInt() and 255
        val second = frame[6].toInt() and 255
        return CanReading.Controls(
            gear = (second shr 1) and 3,
            smallLight = first and 1 != 0,
            lowBeam = first and 16 != 0,
            highBeam = first and 32 != 0,
            autoHighBeam = first and 64 != 0,
            belt = second and 1 != 0,
            park = first and 8 != 0,
            leftTurn = second and 8 != 0,
            rightTurn = second and 16 != 0
        )
    }
}
