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
    private val fileFmt = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US)

    fun export(context: Context, snapshot: JournalSummarySnapshot, format: Format): File {
        val dir = File(context.getExternalFilesDir("journal_exports") ?: context.filesDir, "").apply { mkdirs() }
        val file = File(dir, "c207_journal_${fileFmt.format(Date())}.${format.ext}")
        when (format) {
            Format.CSV -> file.writeText(buildCsv(snapshot), Charsets.UTF_8)
            Format.JSON -> file.writeText(buildJson(snapshot), Charsets.UTF_8)
            Format.HTML -> file.writeText(buildHtml(snapshot), Charsets.UTF_8)
            Format.PDF -> writePdf(file, snapshot)
        }
        return file
    }

    private fun buildCsv(s: JournalSummarySnapshot): String = buildString {
        appendLine("section,timestamp,odometer_km,metric1,metric2,metric3,note")
        s.recentTrips.forEach { t ->
            appendLine(
                "trip,${dateFmt.format(Date(t.startedAtMs))},${t.endOdoKm ?: ""}," +
                    "${String.format(Locale.US, "%.2f", t.distanceKm)},${t.durationSec}," +
                    "${t.avgL100?.let { String.format(Locale.US, "%.2f", it) } ?: ""},\"bins=${t.speedBins.totalSec}s\""
            )
        }
        s.recentRefuels.forEach { r ->
            appendLine(
                "refuel,${dateFmt.format(Date(r.timestampMs))},${r.odometerKm}," +
                    "${r.litersAdded},${r.tankL100 ?: ""},${r.totalCost ?: ""},\"${(r.note ?: "").replace("\"", "'")}\""
            )
        }
        s.recentRuns.forEach { a ->
            appendLine(
                "accel,${dateFmt.format(Date(a.timestampMs))},,${a.runType},${a.durationMs / 1000f},${a.peakG ?: ""},\"valid=${a.isValid}\""
            )
        }
        s.entries.forEach { e ->
            appendLine(
                "entry,${dateFmt.format(Date(e.timestampMs))},${e.odometerKm ?: ""},${e.category},${e.code ?: ""},${e.cost ?: ""},\"${e.title.replace("\"", "'")}\""
            )
        }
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
        val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create()
        val page = doc.startPage(pageInfo)
        val c = page.canvas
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
        s.recentRefuels.take(8).forEach { r ->
            c.drawText("${dateFmt.format(Date(r.timestampMs))}  |  ${"%.1f км".format(Locale.US, r.odometerKm)}  |  +${r.litersAdded} л  |  ${r.tankL100?.let { "%.1f л/100".format(Locale.US, it) } ?: "—"}", 36f, y, bodyPaint)
            y += 13f
        }
        y += 12f
        c.drawText("Замеры динамики", 36f, y, headPaint); y += 16f
        s.recentRuns.take(8).forEach { a ->
            c.drawText("${dateFmt.format(Date(a.timestampMs))}  |  ${a.runType}  |  ${"%.2f с".format(Locale.US, a.durationMs / 1000f)}  |  ${if (a.isValid) "OK" else "invalid"}", 36f, y, bodyPaint)
            y += 13f
        }
        y += 12f
        c.drawText("Записи журнала и ТО", 36f, y, headPaint); y += 16f
        s.entries.take(12).forEach { e ->
            if (y > 800f) return@forEach
            c.drawText("${dateFmt.format(Date(e.timestampMs))}  |  ${e.category}  |  ${e.title.take(65)}", 36f, y, bodyPaint)
            y += 13f
        }

        doc.finishPage(page)
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
    }
}
