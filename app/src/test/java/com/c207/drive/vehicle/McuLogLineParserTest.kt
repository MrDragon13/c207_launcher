package com.c207.drive.vehicle

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class McuLogLineParserTest {
    private fun frame(cmd: Int, vararg payload: Int): ByteArray {
        val body = mutableListOf(0xf2, 0x00, 0xa1, payload.size + 1, cmd)
        body += payload.toList()
        var sum = 0
        for (i in 1 until body.size) sum += body[i] and 0xFF
        body += (255 - (sum and 0xFF)) and 0xFF
        return body.map { it.toByte() }.toByteArray()
    }

    private fun line(bytes: ByteArray): String =
        "1797975000.123 3152 3152 D SerialPortData: receiveData: " +
            bytes.joinToString(" ") { "0x%02x".format(it.toInt() and 0xFF) }

    @Test fun parsesValidFrames() {
        val raw = frame(0x1d, 0x00, 0x00, 0x03, 0x88, 0x00, 0x00, 0x08, 0x08, 0xff, 0x07, 0x30, 0x00, 0x8f, 0x07, 0xff)
        assertArrayEquals(raw, McuLogLineParser.parse(line(raw)))
        val status = frame(0x10, 0x01, 0x04)
        assertArrayEquals(status, McuLogLineParser.parse(line(status)))
        val padded = "  " + line(status) + "  "
        assertArrayEquals(status, McuLogLineParser.parse(padded))
    }

    @Test fun rejectsMalformedLines() {
        val valid = frame(0x10, 0x01, 0x04)
        assertNull(McuLogLineParser.parse("no serial here"))
        assertNull(McuLogLineParser.parse("SerialPortData: something else"))
        val badChecksum = valid.copyOf()
        badChecksum[badChecksum.lastIndex] = (badChecksum[badChecksum.lastIndex] + 1).toByte()
        assertNull(McuLogLineParser.parse(line(badChecksum)))
        assertNull(McuLogLineParser.parse(line(valid).replace("0x01", "0X01")))
        assertNull(McuLogLineParser.parse(line(valid).replace("0x01", "0x1")))
        assertNull(McuLogLineParser.parse(line(valid).replace("0x01", "junk")))
        assertNull(McuLogLineParser.parse("SerialPortData: receiveData: " + "0x00 ".repeat(300)))
        assertNull(McuLogLineParser.parse("SerialPortData: receiveData: 0xf2 0x00 0xa1"))
        assertNotNull(McuLogLineParser.parse(line(valid)))
        assertEquals(8, McuLogLineParser.parse(line(valid))!!.size)
    }
}
