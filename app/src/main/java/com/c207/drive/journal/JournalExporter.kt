package com.c207.drive.journal

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Exports the Board Journal car dossier to CSV, JSON, standalone HTML,
 * or native Android PDF (`PdfDocument`). Never includes WireGuard keys or raw CAN dumps.
 */
object JournalExporter {
    enum class Format(val ext: String) { CSV("csv"), JSON("json"), HTML("html"), PDF("pdf") }

    private val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
    private val fileFmt = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US)

    fun directory(context: Context): File = (context.getExternalFilesDir("journal_exports") ?: File(context.filesDir, "journal_exports")).apply { mkdirs() }

    fun export(context: Context, snapshot: JournalSummarySnapshot, format: Format, completeHistory: org.json.JSONObject? = null): File {
        val dir = directory(context)
        val file = File(dir, "c207_journal_${fileFmt.format(Date())}.${format.ext}")
        when (format) {
            Format.CSV -> file.writeText(buildCsv(snapshot), Charsets.UTF_8)
            Format.JSON -> file.writeText(if (completeHistory == null) buildJson(snapshot) else completeHistory.put("summary", org.json.JSONObject(buildJson(snapshot))).toString(2), Charsets.UTF_8)
            Format.HTML -> file.writeText(buildHtml(snapshot), Charsets.UTF_8)
            Format.PDF -> writePdf(file, snapshot)
        }
        return file
    }

    private fun buildCsv(s: JournalSummarySnapshot): String = buildString {
        fun csv(value: Any?): String {
            val text = value?.toString().orEmpty()
            val safe = if (value is String && text.firstOrNull() in listOf('=', '+', '-', '@')) "'$text" else text
            return "\"${safe.replace("\"", "\"\"")}\""
        }
        fun row(vararg fields: Any?) = appendLine(fields.joinToString(",") { csv(it) })
        appendLine("section,timestamp,odometer_km,metric1,metric2,metric3,note")
        s.recentTrips.forEach { t ->
            row("trip", dateFmt.format(Date(t.startedAtMs)), t.endOdoKm, t.distanceKm, t.durationSec,
                t.avgL100?.takeIf { t.calculationVersion >= 2 }, "bins=${t.speedBins.totalSec}s; calc_version=${t.calculationVersion}")
        }
        s.recentRefuels.forEach { r ->
            row("refuel", dateFmt.format(Date(r.timestampMs)), r.odometerKm, r.litersAdded,
                r.tankL100?.takeIf { r.calculationVersion >= 2 }, r.totalCost, r.note)
        }
        s.recentRuns.forEach { a ->
            row("accel", dateFmt.format(Date(a.timestampMs)), null, a.runType, a.durationMs / 1000f, a.peakG, "validated=${a.isValid && a.trace.isNotEmpty()}")
        }
        s.entries.forEach { e ->
            row("entry", dateFmt.format(Date(e.timestampMs)), e.odometerKm, e.category, e.code, e.cost, listOfNotNull(e.title, e.details).joinToString("\n"))
        }
        s.recentCranks.forEach { row("crank", dateFmt.format(Date(it.timestampMs)), null, it.restVoltageV, it.minCrankVoltageV, it.outsideTempC, "recovery_ms=${it.altRecoveryMs ?: ""}") }
        s.recentParking.forEach { row("parking", dateFmt.format(Date(it.parkedAtMs)), null, it.voltageParkV, it.voltageWakeV, it.drainMvPerHour, "duration_h=${it.durationHours ?: ""}") }
        s.recentWarmups.forEach { row("warmup", dateFmt.format(Date(it.timestampMs)), null, it.startCoolantC, it.secTo85c, it.steadyCoolantMedianC, "outside_c=${it.outsideTempC ?: ""}") }
        s.serviceItems.forEach { row("service", it.lastDateMs?.let { ms -> dateFmt.format(Date(ms)) }, it.lastOdoKm, it.intervalKm, it.intervalDays, it.lastEngineHours, it.name) }
        s.recentRuns.forEach { run -> run.trace.forEach { point -> row("accel_trace", dateFmt.format(Date(run.timestampMs)), null, point.elapsedMs, point.speedKmh, point.accelerationG, run.id) } }
    }

    private fun buildJson(s: JournalSummarySnapshot): String = buildString {
        appendLine("{")
        appendLine("""  "vehicle": "Mercedes-Benz E 300 Coupe C207 (207.355)", """)
        appendLine("""  "exported_at": "${dateFmt.format(Date())}", """)
        appendLine("""  "odometer_km": ${s.odometerKm ?: "null"}, """)
        appendLine("""  "fuel_liters": ${s.fuelLiters ?: "null"}, """)
        appendLine("""  "engine_hours": ${String.format(Locale.US, "%.1f", s.engineHours)}, """)
        appendLine("""  "trips_count": ${s.tripCount}, """)
        appendLine("""  "total_distance_km": ${String.format(Locale.US, "%.1f", s.totalDistanceKm)}, """)
        appendLine("""  "avg_l100": ${s.avgL100?.let { String.format(Locale.US, "%.2f", it) } ?: "null"}, """)
        appendLine("""  "assyst_oil_factor": ${String.format(Locale.US, "%.2f", s.assystOilFactor)}, """)
        appendLine("""  "refuels_count": ${s.recentRefuels.size}, """)
        appendLine("""  "accel_runs_count": ${s.recentRuns.size}, """)
        appendLine("""  "entries_count": ${s.entries.size}""")
        appendLine("}")
    }

    private fun buildHtml(s: JournalSummarySnapshot): String = buildString {
        fun esc(v: String) = v.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        appendLine("<!doctype html><html lang='ru'><head><meta charset='utf-8'>")
        appendLine("<title>Бортжурнал E 300 Coupé C207</title>")
        appendLine("<style>body{background:#121315;color:#f1eee8;font-family:sans-serif;padding:28px;max-width:960px;margin:auto}h1,h2{color:#e1c99d;font-weight:500}table{width:100%;border-collapse:collapse;margin:12px 0 24px}th,td{padding:8px 10px;border-bottom:1px solid #2b2c2a;text-align:left;font-size:13px}th{color:#9a968c;text-transform:uppercase;font-size:11px}</style></head><body>")
        appendLine("<h1>Mercedes-Benz E 300 Coupé (C207 · 207.355)</h1>")
        appendLine("<p>Экспорт: ${dateFmt.format(Date())} · Пробег: ${s.odometerKm?.let { "%.1f км".format(Locale.US, it) } ?: "—"} · Моточасы: ${"%.1f ч".format(Locale.US, s.engineHours)}</p>")
        appendLine("<h2>Поездки (${s.recentTrips.size})</h2><table><tr><th>Дата</th><th>Пробег</th><th>Длительность</th><th>Расход (оценка)</th></tr>")
        s.recentTrips.forEach { appendLine("<tr><td>${dateFmt.format(Date(it.startedAtMs))}</td><td>${it.distanceKm} км</td><td>${it.durationSec / 60} мин</td><td>${it.avgL100 ?: "—"}</td></tr>") }
        appendLine("</table><h2>Расходы</h2><table><tr><th>Период</th><th>Пробег (одометр)</th><th>Топливо</th><th>ТО</th><th>Прочее</th><th>Покупка</th><th>Эксплуатация</th><th>₽/км</th></tr>")
        listOf("30 дней" to s.monthStats, "365 дней" to s.yearStats, "Вся история" to s.allStats).forEach { (period, stats) ->
            val mileage = stats.mileageKm?.let { "%.0f км".format(Locale.US, it) } ?: "нет покрытия"
            val perKm = stats.costPerKm?.let { "%.1f".format(Locale.US, it) } ?: "—"
            appendLine("<tr><td>$period</td><td>$mileage</td><td>${stats.fuelCost}</td><td>${stats.serviceCost}</td><td>${stats.otherCost}</td><td>${stats.purchaseCost}</td><td>${stats.operatingCost}</td><td>$perKm</td></tr>")
        }
        appendLine("</table><h2>Наблюдения АКБ</h2><table><tr><th>Дата</th><th>Пуск В</th><th>Температура</th></tr>")
        s.recentCranks.forEach { appendLine("<tr><td>${dateFmt.format(Date(it.timestampMs))}</td><td>${it.minCrankVoltageV ?: "—"}</td><td>${it.outsideTempC ?: "—"}</td></tr>") }
        appendLine("</table><h2>Прогрев</h2><table><tr><th>Дата</th><th>Начальная температура ОЖ</th><th>До 85°C, сек</th></tr>")
        s.recentWarmups.forEach { appendLine("<tr><td>${dateFmt.format(Date(it.timestampMs))}</td><td>${it.startCoolantC}</td><td>${it.secTo85c ?: "—"}</td></tr>") }
        appendLine("</table>")
        fun trend(title: String, points: List<Pair<Long, Float>>) {
            if (points.size < 2) return
            val ordered = points.sortedBy { it.first }
            val max = ordered.maxOf { it.second }.coerceAtLeast(0.1f)
            appendLine("<h2>${esc(title)}</h2><table><tr><th>Дата</th><th>Значение</th><th>График</th></tr>")
            ordered.forEach { (time, value) ->
                appendLine("<tr><td>${dateFmt.format(Date(time))}</td><td>${"%.2f".format(Locale.US, value)}</td><td><meter min='0' max='$max' value='${value.coerceAtLeast(0f)}' style='width:100%;accent-color:#e1c99d'></meter></td></tr>")
            }
            appendLine("</table>")
        }
        trend("Минимум напряжения при пуске, В", s.recentCranks.mapNotNull { r -> r.minCrankVoltageV?.let { r.timestampMs to it } })
        trend("Прогрев до 85 °C, с", s.recentWarmups.mapNotNull { r -> r.secTo85c?.let { r.timestampMs to it.toFloat() } })
        trend("Расход по заправкам, л/100 км", s.recentRefuels.mapNotNull { r -> r.tankL100?.takeIf { r.calculationVersion >= 2 }?.let { r.timestampMs to it } })
        appendLine("<h2>Заправки (${s.recentRefuels.size})</h2><table><tr><th>Дата</th><th>Одометр</th><th>Литры</th><th>л/100</th><th>Сумма</th></tr>")
        s.recentRefuels.forEach {
            appendLine("<tr><td>${dateFmt.format(Date(it.timestampMs))}</td><td>${"%.1f".format(Locale.US, it.odometerKm)}</td><td>+${it.litersAdded} л</td><td>${it.tankL100?.let { v -> "%.1f".format(Locale.US, v) } ?: "—"}</td><td>${it.totalCost?.let { v -> "%.0f ₽".format(Locale.US, v) } ?: "—"}</td></tr>")
        }
        appendLine("</table><h2>Замеры динамики (${s.recentRuns.size})</h2><table><tr><th>Дата</th><th>Тип</th><th>Время</th><th>Peak g</th><th>Статус</th></tr>")
        s.recentRuns.forEach {
            appendLine("<tr><td>${dateFmt.format(Date(it.timestampMs))}</td><td>${esc(it.runType)}</td><td>${"%.2f с".format(Locale.US, it.durationMs / 1000f)}</td><td>${it.peakG?.let { v -> "%.2f".format(Locale.US, v) } ?: "—"}</td><td>${if (it.isValid) "OK" else "invalid"}</td></tr>")
        }
        appendLine("</table><h2>Журнал ТО и событий (${s.entries.size})</h2><table><tr><th>Дата</th><th>Категория</th><th>Запись</th><th>Детали</th></tr>")
        s.entries.forEach {
            appendLine("<tr><td>${dateFmt.format(Date(it.timestampMs))}</td><td>${esc(it.category)}</td><td>${esc(it.title)}</td><td>${esc(it.details ?: "")}</td></tr>")
        }
        appendLine("</table></body></html>")
    }

    private fun writePdf(file: File, s: JournalSummarySnapshot) {
        val doc = PdfDocument()
        var pageNumber = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNumber).create())
        var c = page.canvas
        c.drawColor(Color.WHITE)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1B1C1E")
            textSize = 18f
            isFakeBoldText = true
        }
        val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#8A6E41")
            textSize = 12f
            isFakeBoldText = true
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#2A2B2E")
            textSize = 10f
        }

        var y = 48f
        fun row(text: String, paint: Paint = bodyPaint, spacing: Float = 15f) {
            if (y > 790f) {
                doc.finishPage(page)
                page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, ++pageNumber).create())
                c = page.canvas
                c.drawColor(Color.WHITE)
                y = 48f
            }
            c.drawText(text.take(100), 36f, y, paint)
            y += spacing
        }
        fun trend(title: String, values: List<Pair<Long, Float>>) {
            if (values.size < 2) return
            if (y > 650f) {
                doc.finishPage(page); page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, ++pageNumber).create()); c = page.canvas; c.drawColor(Color.WHITE); y = 48f
            }
            row(title, headPaint, 18f)
            val sorted = values.sortedBy { it.first }
            val min = sorted.minOf { it.second }; val max = sorted.maxOf { it.second }
            val span = (max - min).coerceAtLeast(0.1f)
            val duration = (sorted.last().first - sorted.first().first).coerceAtLeast(1L)
            val line = android.graphics.Path()
            sorted.forEachIndexed { index, (time, value) ->
                val x = 70f + ((time - sorted.first().first).toDouble() / duration).toFloat() * 480f
                val py = y + 100f - (value - min) / span * 100f
                if (index == 0) line.moveTo(x, py) else line.lineTo(x, py)
            }
            c.drawPath(line, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(138, 110, 65); style = Paint.Style.STROKE; strokeWidth = 2f })
            c.drawText("%.1f".format(Locale.US, max), 36f, y + 6f, bodyPaint)
            c.drawText("%.1f".format(Locale.US, min), 36f, y + 100f, bodyPaint)
            y += 125f
        }
        c.drawText("Бортжурнал Mercedes-Benz E 300 Coupé (C207)", 36f, y, titlePaint)
        y += 20f
        c.drawText("Экспорт: ${dateFmt.format(Date())}   Пробег: ${s.odometerKm?.let { "%.1f км".format(Locale.US, it) } ?: "—"}   Моточасы: ${"%.1f ч".format(Locale.US, s.engineHours)}", 36f, y, bodyPaint)
        y += 24f

        c.drawText("Сводка", 36f, y, headPaint); y += 16f
        c.drawText("Поездок: ${s.tripCount}   Дистанция: ${"%.1f км".format(Locale.US, s.totalDistanceKm)}   Ср. расход: ${s.avgL100?.let { "%.1f л/100".format(Locale.US, it) } ?: "—"}   ASSYST: ×${"%.2f".format(Locale.US, s.assystOilFactor)}", 36f, y, bodyPaint)
        y += 14f
        c.drawText("АКБ пуск (0 °C): ${s.battery.projected0cCrankV?.let { "%.2f В".format(Locale.US, it) } ?: "—"}   Прогрев до 85 °C: ${s.thermal.lastWarmupSecTo85?.let { "${it / 60} мин ${it % 60} с" } ?: "—"}", 36f, y, bodyPaint)
        y += 24f

        c.drawText("Последние заправки", 36f, y, headPaint); y += 16f
        s.recentRefuels.forEach { r ->
            row("${dateFmt.format(Date(r.timestampMs))}  |  ${"%.1f км".format(Locale.US, r.odometerKm)}  |  +${r.litersAdded} л  |  ${r.tankL100?.let { "%.1f л/100".format(Locale.US, it) } ?: "—"}")
        }
        y += 12f
        row("Замеры динамики", headPaint, 18f)
        s.recentRuns.forEach { a ->
            row("${dateFmt.format(Date(a.timestampMs))}  |  ${a.runType}  |  ${"%.2f с".format(Locale.US, a.durationMs / 1000f)}  |  ${if (a.isValid) "OK" else "invalid"}")
        }
        y += 12f
        row("Поездки", headPaint, 18f)
        s.recentTrips.forEach { row("${dateFmt.format(Date(it.startedAtMs))} · ${it.distanceKm} км · ${it.durationSec / 60} мин · ${it.avgL100 ?: "—"} л/100") }
        row("Наблюдения АКБ и прогрева", headPaint, 18f)
        s.recentCranks.forEach { row("${dateFmt.format(Date(it.timestampMs))} · пуск ${it.minCrankVoltageV ?: "—"} В · ${it.outsideTempC ?: "—"} °C") }
        s.recentWarmups.forEach { row("${dateFmt.format(Date(it.timestampMs))} · прогрев ${it.secTo85c ?: "—"} с · старт ${it.startCoolantC} °C") }
        trend("Минимум напряжения при пуске, В", s.recentCranks.mapNotNull { r -> r.minCrankVoltageV?.let { r.timestampMs to it } })
        trend("Прогрев до 85 °C, с", s.recentWarmups.mapNotNull { r -> r.secTo85c?.let { r.timestampMs to it.toFloat() } })
        trend("Расход по заправкам, л/100 км", s.recentRefuels.mapNotNull { r -> r.tankL100?.takeIf { r.calculationVersion >= 2 }?.let { r.timestampMs to it } })
        row("Записи журнала и ТО", headPaint, 18f)
        s.entries.forEach { e ->
            row("${dateFmt.format(Date(e.timestampMs))}  |  ${e.category}  |  ${e.title}")
        }

        doc.finishPage(page)
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
    }
}
