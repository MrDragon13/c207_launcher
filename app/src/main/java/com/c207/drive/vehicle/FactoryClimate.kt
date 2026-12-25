package com.c207.drive.vehicle

/** EventService.onCmdKSW0x00_0xA1_0x1CEvent and CustomerUI.AirDataUtil.getTempStr. */
object FactoryClimate {
    fun decode(frame: ByteArray?): ClimateState? {
        if (frame == null || frame.size !in 11..256) return null
        fun byte(index: Int) = frame[index].toInt() and 255
        if (byte(0) != 0xf2 || byte(1) != 0 || byte(2) != 0xa1 || byte(4) != 0x1c) return null
        if (byte(3) + 5 != frame.size) return null
        fun flag(mask: Int) = byte(5) and mask != 0
        fun temperature(index: Int) = byte(index).takeIf { it in 1..39 }?.let { 15.5f + it / 2f }
        fun limit(index: Int) = when (byte(index)) { 0 -> "LO"; 255 -> "HI"; else -> null }
        fun fanLevel(raw: Int): Int? {
            val low = raw and 0x0F
            return if (low in 0..10 && low % 2 == 0) low / 2 else null
        }
        return ClimateState(powerOn = flag(128), acOn = flag(64), recircOn = flag(32),
            frontDefrost = flag(8), rearDefrost = flag(2), sync = flag(1),
            autoOn = byte(6) and 0x11 != 0, airflowMode = byte(6) ushr 5,
            rightAirflowMode = (byte(6) ushr 1) and 7, fanAuto = byte(9) and 16 != 0,
            rightFanAuto = if (frame.size > 11) byte(10) and 16 != 0 else null,
            rightFanLevel = if (frame.size > 11) fanLevel(byte(10)) else null,
            ecoOn = byte(9) and 32 != 0,
            leftTempC = temperature(7), rightTempC = temperature(8),
            leftLimit = limit(7), rightLimit = limit(8),
            fanLevel = fanLevel(byte(9)),
            rawHex = frame.take(32).joinToString(" ") { "%02X".format(it) },
            verified = frame.size == 15 && FactoryMcuFrame.isValid(frame, 0x1c) &&
                listOf(byte(7), byte(8)).all { it in 0..39 || it == 255 } &&
                fanLevel(byte(9)) != null &&
                (frame.size <= 11 || fanLevel(byte(10)) != null))
    }
}
