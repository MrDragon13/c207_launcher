package com.c207.drive.vehicle

import com.c207.drive.journal.SignalRow

/**
 * Human-labeled readings for values we interpret outside [com.c207.drive.core.model.VehicleState],
 * each with our confidence in the label. Values are always readable text, never hex dumps;
 * the only hex is the CAN id inside the source name.
 */
object CandidateSignals {
    private const val VISIBLE_WINDOW_MS = 120_000L

    fun build(cache: LiveFrameCache, nowMs: Long): List<SignalRow> {
        fun fresh(id: Int): ByteArray? {
            val seen = cache.lastSeenMs(id) ?: return null
            if (nowMs - seen > VISIBLE_WINDOW_MS) return null
            return cache.latest(id)
        }
        fun b(data: ByteArray, i: Int): Int = if (i < data.size) data[i].toInt() and 0xFF else -1
        fun pad(value: Int): String = value.toString().padStart(2, '0')

        val rows = mutableListOf<SignalRow>()

                fresh(0x355)?.let { d ->
            val b0 = b(d, 0)
            if (b0 in 0..0xFE) rows += SignalRow("?? (0x355.b0)", "${b0 - 40} ?C", "0x355.b0 ? ???????? ????????")
        }
        fresh(0x355)?.let { d ->
            val b1 = b(d, 1)
            if (b1 in 0..0xFE) rows += SignalRow("Темп. 0x355.b1 (не КПП)", "${b1 - 40} (raw)", "0x355.b1 · кандидат, не КПП")
        }
        fresh(0x231)?.let { d ->
            val b1 = b(d, 1)
            if (b1 in 0..0xFE) rows += SignalRow("?? (0x231.b1)", "${b1} ?C", "0x231.b1 ? ?????????/?????????")
        }
        fresh(0x31f)?.let { d ->
            val level = b(d, 7)
            if (level >= 0) rows += SignalRow("Плафон (уровень)", level.toString(), "0x031F.b7 · наблюдение")
        }
        fresh(0x105)?.let { d ->
            val raw = b(d, 2)
            if (raw >= 0) rows += SignalRow("Не-ОЖ из 0x105", raw.toString(), "опровергнуто как ОЖ")
            val gasCombined = b(d, 3)
            if (gasCombined >= 0) rows += SignalRow("Газ совмещённый (сырой)", "$gasCombined / 255", "0x105.b3 · наблюдение")
            val gasPedal = b(d, 4)
            if (gasPedal >= 0) rows += SignalRow("Газ педаль (сырой)", "$gasPedal / 255", "0x105.b4 · наблюдение")
            val load = b(d, 5)
            if (load >= 0) rows += SignalRow("Нагрузка двигателя (сырая)", "$load / 255", "0x105.b5 · наблюдение")
        }
        fresh(0x39f)?.let { d ->
            if (d.size >= 6) {
                rows += SignalRow(
                    "Часы ГУ",
                    "${pad(b(d, 0))}:${pad(b(d, 1))}:${pad(b(d, 2))} ${pad(b(d, 3))}.${pad(b(d, 4))}.${pad(b(d, 5))}",
                    "0x39F · подтверждено"
                )
            }
        }
        fresh(0x3e9)?.let { d ->
            if (d.size >= 8) {
                val year = (b(d, 0) shl 8) or b(d, 1)
                val centis = (b(d, 6) shl 8) or b(d, 7)
                rows += SignalRow(
                    "UTC",
                    "${pad(b(d, 4))}:${pad(b(d, 5))}:${pad(centis / 100)} ${pad(b(d, 3))}.${pad(b(d, 2))}.$year UTC",
                    "0x3E9 · подтверждено"
                )
            }
        }
        return rows
    }
}
