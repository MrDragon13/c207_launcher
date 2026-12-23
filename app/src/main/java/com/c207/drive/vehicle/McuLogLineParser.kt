package com.c207.drive.vehicle

/**
 * Allocation-light parser for OEM `SerialPortData: receiveData:` log lines.
 * Semantically identical to the former Regex-based parser: accepts only
 * whitespace-separated `0xHH` tokens (lowercase `0x`), 6..256 bytes, payload
 * length at most 1280 chars, and a valid [FactoryMcuFrame] envelope checksum.
 */
internal object McuLogLineParser {
    fun parse(line: String): ByteArray? {
        if (!line.contains("SerialPortData") || !line.contains("receiveData:")) return null
        var start = line.indexOf("receiveData:") + "receiveData:".length
        while (start < line.length && line[start].isWhitespace()) start++
        var end = line.length
        while (end > start && line[end - 1].isWhitespace()) end--
        if (end - start > 1280) return null

        // First pass: count tokens.
        var count = 0
        var i = start
        while (i < end) {
            while (i < end && line[i].isWhitespace()) i++
            if (i >= end) break
            count++
            if (count > 256) return null
            while (i < end && !line[i].isWhitespace()) i++
        }
        if (count !in 6..256) return null

        // Second pass: decode into the exact-size result.
        val bytes = ByteArray(count)
        var index = 0
        i = start
        while (i < end) {
            while (i < end && line[i].isWhitespace()) i++
            if (i >= end) break
            if (i + 4 > end || line[i] != '0' || line[i + 1] != 'x') return null
            val hi = hexValue(line[i + 2])
            val lo = hexValue(line[i + 3])
            if (hi < 0 || lo < 0) return null
            bytes[index++] = ((hi shl 4) or lo).toByte()
            i += 4
            if (i < end && !line[i].isWhitespace()) return null
        }
        if (index != count) return null
        return bytes.takeIf { FactoryMcuFrame.isValid(it, it[4].toInt() and 0xFF) }
    }

    private fun hexValue(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }
}
