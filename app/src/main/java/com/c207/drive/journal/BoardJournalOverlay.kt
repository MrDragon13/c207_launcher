package com.c207.drive.journal

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Full-screen Dark Luxury / Champagne Glass overlay for the C207 Board Journal.
 * Programmatically built for crisp rendering on the 2400×896 automotive display
 * with zero XML inflation overhead and instant tab switching.
 */
class BoardJournalOverlay(
    private val context: Context,
    private val service: BoardJournalService,
    private val onClose: () -> Unit
) {
    enum class Tab(val title: String) {
        OVERVIEW("Обзор"),
        TRIPS("Поездки"),
        REFUELS("Заправки"),
        DIAGNOSTICS("Диагностика"),
        ACCEL("0–100"),
        SERVICE("ТО и заметки")
    }

    private val bgPrimary = Color.parseColor("#F5111214")
    private val bgCard = Color.parseColor("#E61A1B1D")
    private val borderSubtle = Color.parseColor("#28FFFFFF")
    private val accent = Color.parseColor("#E1C99D")
    private val accentMuted = Color.parseColor("#806B4E")
    private val textPrimary = Color.parseColor("#F1EEE8")
    private val textSecondary = Color.parseColor("#B5B0A6")
    private val statusWarn = Color.parseColor("#D6A75F")
    private val statusDanger = Color.parseColor("#D46D66")
    private val statusOk = Color.parseColor("#86A98A")

    private val dateFmt = SimpleDateFormat("dd.MM HH:mm", Locale.US)
    private var currentTab: Tab = Tab.OVERVIEW
    private var latestSnapshot: JournalSummarySnapshot = service.currentSnapshot()
    private val tabButtons = LinkedHashMap<Tab, TextView>()
    private lateinit var contentContainer: LinearLayout
    private lateinit var headerSubtitle: TextView

    val rootView: View = buildRoot()

    private val snapshotListener: (JournalSummarySnapshot) -> Unit = { snap ->
        latestSnapshot = snap
        if (rootView.visibility == View.VISIBLE) renderCurrentTab()
    }

    fun show(initialTab: Tab = currentTab) {
        currentTab = initialTab
        rootView.visibility = View.VISIBLE
        service.addListener(snapshotListener)
        service.requestRefresh()
        updateTabStyles()
        renderCurrentTab()
    }

    fun hide() {
        service.removeListener(snapshotListener)
        rootView.visibility = View.GONE
    }

    fun isVisible(): Boolean = rootView.visibility == View.VISIBLE

    private fun buildRoot(): View {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgPrimary)
            setPadding(36, 22, 36, 22)
            isClickable = true
            isFocusable = true
            visibility = View.GONE
        }

        // Header
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 8
            }
        }
        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(TextView(context).apply {
            text = "БОРТЖУРНАЛ · E 300 COUPÉ"
            setTextColor(accent)
            textSize = 22f
            letterSpacing = 0.08f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })
        headerSubtitle = TextView(context).apply {
            text = "C207 · 207.355 · M276"
            setTextColor(textSecondary)
            textSize = 13f
            setPadding(0, 4, 0, 2)
        }
        titleCol.addView(headerSubtitle)
        header.addView(titleCol)

        val closeBtn = TextView(context).apply {
            text = "✕"
            setTextColor(textPrimary)
            textSize = 26f
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#22FFFFFF"))
            layoutParams = LinearLayout.LayoutParams(76, 64)
            setOnClickListener {
                hide()
                onClose()
            }
        }
        header.addView(closeBtn)
        root.addView(header)

        // Tabs bar
        val tabsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 58).apply {
                topMargin = 10
                bottomMargin = 16
            }
        }
        Tab.values().forEach { tab ->
            val tv = TextView(context).apply {
                text = tab.title
                textSize = 16f
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                    marginEnd = 8
                }
                setOnClickListener {
                    currentTab = tab
                    updateTabStyles()
                    renderCurrentTab()
                }
            }
            tabButtons[tab] = tv
            tabsRow.addView(tv)
        }
        root.addView(tabsRow)

        // Scrollable tab content
        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            isVerticalScrollBarEnabled = false
        }
        contentContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        scroll.addView(contentContainer)
        root.addView(scroll)

        updateTabStyles()
        return root
    }

    private fun updateTabStyles() {
        tabButtons.forEach { (tab, tv) ->
            val active = tab == currentTab
            tv.setTextColor(if (active) Color.parseColor("#111214") else textPrimary)
            tv.setBackgroundColor(if (active) accent else Color.parseColor("#1AFFFFFF"))
            tv.typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
    }

    private fun renderCurrentTab() {
        val s = latestSnapshot
        headerSubtitle.text = buildString {
            append("Одометр: ")
            append(s.odometerKm?.let { String.format(Locale.US, "%.1f км", it) } ?: "—")
            append("   ·   Бак: ")
            append(s.fuelLiters?.let { "$it / 66 л" } ?: "—")
            append("   ·   Моточасы: ")
            append(String.format(Locale.US, "%.1f ч", s.engineHours))
            if (s.winterAlertActive) append("   ·   ❄ Гололёд ≤ +3 °C")
        }

        contentContainer.removeAllViews()
        when (currentTab) {
            Tab.OVERVIEW -> renderOverview(s)
            Tab.TRIPS -> renderTrips(s)
            Tab.REFUELS -> renderRefuels(s)
            Tab.DIAGNOSTICS -> renderDiagnostics(s)
            Tab.ACCEL -> renderAccel(s)
            Tab.SERVICE -> renderService(s)
        }
    }

    private fun renderOverview(s: JournalSummarySnapshot) {
        val row1 = hRow()
        row1.addView(kpiCard("ПРОБЕГ В ЖУРНАЛЕ", String.format(Locale.US, "%.1f км", s.totalDistanceKm), "${s.tripCount} поездок · ср. ${String.format(Locale.US, "%.1f км", s.avgTripKm)}"))
        row1.addView(kpiCard("СРЕДНИЙ РАСХОД", s.avgL100?.let { String.format(Locale.US, "%.1f л/100", it) } ?: "—", s.costPerKm?.let { String.format(Locale.US, "%.1f ₽/км", it) } ?: "Укажите цену топлива"))
        row1.addView(kpiCard("АКБ · ПРОГНОЗ 0 °C", s.battery.projected0cCrankV?.let { String.format(Locale.US, "%.2f В", it) } ?: "—", s.battery.warning ?: "Пуск в норме", if (s.battery.warning != null) statusWarn else statusOk))
        row1.addView(kpiCard("ASSYST · МАСЛО", String.format(Locale.US, "×%.2f", s.assystOilFactor), s.thermal.warning ?: "Коэффициент износа"))
        contentContainer.addView(row1)

        val row2 = hRow()
        val reg = s.regression
        row2.addView(kpiCard("ЗАПАС · ГОРОД", reg.cityRangeKm?.let { "$it км" } ?: "—", reg.cityL100?.let { String.format(Locale.US, "%.1f л/100", it) } ?: ""))
        row2.addView(kpiCard("ЗАПАС · ТРАССА", reg.highwayRangeKm?.let { "$it км" } ?: "—", reg.highwayL100?.let { String.format(Locale.US, "%.1f л/100", it) } ?: ""))
        row2.addView(kpiCard("ДО ЗАПРАВКИ", reg.daysUntilRefuel?.let { String.format(Locale.US, "~%.1f дн.", it) } ?: "—", reg.factorNote ?: ""))
        row2.addView(kpiCard("СВЕТ · ЧАСЫ", String.format(Locale.US, "%.1f ч", s.lowBeamHours), String.format(Locale.US, "Дальний: %.1f · ПТФ: %.1f", s.highBeamHours, s.fogHours)))
        contentContainer.addView(row2)

        val regCard = sectionCard("Аналитика расхода и маршруты (${s.clusters.size})")
        regCard.addView(bodyText(reg.factorNote ?: "Недостаточно данных для модели"))
        if (s.clusters.isNotEmpty()) {
            s.clusters.take(4).forEach { c ->
                regCard.addView(bodyText("• ${c.label}: ${c.tripCount} поездок · ср. ${c.avgL100?.let { String.format(Locale.US, "%.1f л/100", it) } ?: "—"}"))
            }
        }
        contentContainer.addView(regCard)

        val exportRow = hRow()
        JournalExporter.Format.values().forEach { fmt ->
            exportRow.addView(actionButton("Экспорт ${fmt.name}") {
                service.exportDossier(fmt) { res ->
                    res.onSuccess {
                        Toast.makeText(context, "Сохранено: ${it.name}", Toast.LENGTH_LONG).show()
                    }.onFailure {
                        Toast.makeText(context, "Ошибка экспорта: ${it.message}", Toast.LENGTH_LONG).show()
                    }
                }
            })
        }
        contentContainer.addView(exportRow)
    }

    private fun renderTrips(s: JournalSummarySnapshot) {
        s.currentTrip?.let { t ->
            val cur = sectionCard("Текущая поездка (live)")
            cur.addView(bodyText(String.format(Locale.US, "Дистанция: %.2f км · Время: %d мин %d с · Расход: %s",
                t.distanceKm, t.durationSec / 60, t.durationSec % 60, t.avgL100?.let { String.format(Locale.US, "%.1f л/100", it) } ?: "—")))
            cur.addView(bodyText("Профиль скорости: ${t.speedBins.formatSummary()}"))
            contentContainer.addView(cur)
        }
        val listCard = sectionCard("История поездок (${s.recentTrips.size})")
        if (s.recentTrips.isEmpty()) {
            listCard.addView(bodyText("Пока нет завершённых поездок. Поездки пишутся автоматически от CAN1."))
        } else {
            s.recentTrips.take(25).forEach { t ->
                val line = String.format(
                    Locale.US,
                    "%s  ·  %.1f км  ·  %d мин  ·  %s  ·  %s  ·  резких +%d/-%d  ·  букс %d",
                    dateFmt.format(Date(t.startedAtMs)),
                    t.distanceKm,
                    t.durationSec / 60,
                    t.avgL100?.let { String.format(Locale.US, "%.1f л/100", it) } ?: "—",
                    t.outsideTempAvgC?.let { String.format(Locale.US, "%+.0f°C", it) } ?: "—",
                    t.hardAccelCount,
                    t.hardBrakeCount,
                    t.wheelSlipCount
                )
                listCard.addView(bodyText(line))
            }
        }
        contentContainer.addView(listCard)
    }

    private fun renderRefuels(s: JournalSummarySnapshot) {
        val card = sectionCard("Автозаправки (${s.recentRefuels.size})")
        if (s.recentRefuels.isEmpty()) {
            card.addView(bodyText("Заправки определяются автоматически при скачке уровня топлива Δ ≥ +3 л (0x010c)."))
        } else {
            s.recentRefuels.take(25).forEach { r ->
                val row = hRow()
                row.addView(TextView(context).apply {
                    text = String.format(
                        Locale.US,
                        "%s · %.1f км · +%d л (%d→%d) · %s · %s",
                        dateFmt.format(Date(r.timestampMs)),
                        r.odometerKm, r.litersAdded, r.litersBefore, r.litersAfter,
                        r.tankL100?.let { String.format(Locale.US, "%.1f л/100", it) } ?: "—",
                        r.totalCost?.let { String.format(Locale.US, "%.0f ₽", it) } ?: "цена не задана"
                    )
                    setTextColor(textPrimary)
                    textSize = 15f
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                row.addView(actionButton("Цена ₽/л", compact = true) { promptRefuelPrice(r) })
                card.addView(row)
            }
        }
        contentContainer.addView(card)
    }

    private fun renderDiagnostics(s: JournalSummarySnapshot) {
        val charts = hRow()
        val crankCard = sectionCard("АКБ · min просадка при пуске (В)").apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = 10 }
        }
        crankCard.addView(SparklineView(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 150)
            setData(s.recentCranks.reversed().mapNotNull { it.minCrankVoltageV }, " В", accent)
        })
        crankCard.addView(bodyText(
            "Прогноз 0 °C: ${s.battery.projected0cCrankV?.let { String.format(Locale.US, "%.2f В", it) } ?: "—"} · " +
                "Саморазряд: ${s.battery.lastDrainMvPerHour?.let { String.format(Locale.US, "%.0f мВ/ч", it) } ?: "—"}"
        ))
        charts.addView(crankCard)

        val thermCard = sectionCard("Термостат · прогрев до 85 °C (с)").apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        thermCard.addView(SparklineView(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 150)
            setData(s.recentWarmups.reversed().mapNotNull { it.secTo85c?.toFloat() }, " с", statusOk)
        })
        thermCard.addView(bodyText(
            "Медиана на трассе: ${s.thermal.steadyCoolantMedianC?.let { String.format(Locale.US, "%.1f °C", it) } ?: "—"} · " +
                (s.thermal.warning ?: "В норме")
        ))
        charts.addView(thermCard)
        contentContainer.addView(charts)

        val tireCard = sectionCard("Косвенный TPMS (по 0x203)")
        val t = s.tires
        tireCard.addView(bodyText(
            if (t.calibrated) {
                String.format(
                    Locale.US,
                    "FL %+.2f%% · FR %+.2f%% · RL %+.2f%% · RR %+.2f%% · GPS-корр.: %s",
                    t.driftFlPct, t.driftFrPct, t.driftRlPct, t.driftRrPct,
                    t.gpsSpeedRatio?.let { String.format(Locale.US, "%.3f", it) } ?: "—"
                )
            } else {
                "Базовая калибровка не выполнена (накоплено ${t.sampleCount} выборок). Прокатитесь ровно >40 км/ч и нажмите «Калибровать»."
            }
        ))
        if (t.alertWheel != null) {
            tireCard.addView(bodyText("⚠ Подозрение на падение давления: ${t.alertWheel}", statusDanger))
        }
        tireCard.addView(actionButton("Калибровать шины", compact = true) {
            service.calibrateTpms()
            Toast.makeText(context, "Запрос калибровки шин отправлен", Toast.LENGTH_SHORT).show()
        })
        contentContainer.addView(tireCard)
    }

    private fun renderAccel(s: JournalSummarySnapshot) {
        val live = s.accelLive
        val hero = sectionCard("Замер динамики (передняя ось 0x203 · защита от пробуксовки RWD)")
        val topRow = hRow()
        topRow.addView(kpiCard("ФАЗА", live.phase.name, live.statusText, if (live.phase == AccelPhase.ARMED) statusOk else accent))
        topRow.addView(kpiCard("СКОРОСТЬ", String.format(Locale.US, "%.1f км/ч", live.speedKmh), String.format(Locale.US, "Время: %.2f с", live.elapsedMs / 1000f)))
        topRow.addView(kpiCard("РЕКОРД 0–100", live.personalBest0To100Ms?.let { String.format(Locale.US, "%.2f с", it / 1000f) } ?: "—", if (live.wheelSlip) "Обнаружена пробуксовка" else "Без букса"))
        hero.addView(topRow)

        hero.addView(GMeterView(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 76).apply { topMargin = 8; bottomMargin = 8 }
            setG(live.currentG, live.peakG)
        })

        val btnRow = hRow()
        btnRow.addView(actionButton("Подготовить замер 0–100") { service.armAccelTimer() })
        btnRow.addView(actionButton("Отмена") { service.cancelAccelTimer() })
        hero.addView(btnRow)
        contentContainer.addView(hero)

        val hist = sectionCard("История замеров (${s.recentRuns.size})")
        if (s.recentRuns.isEmpty()) {
            hist.addView(bodyText("Замеров пока нет. Включите «Подготовить замер» или разгонитесь с педалью газа ≥65%."))
        } else {
            s.recentRuns.take(20).forEach { a ->
                val splits = listOfNotNull(
                    a.split30Ms?.let { String.format(Locale.US, "0–30 %.2f", it / 1000f) },
                    a.split60Ms?.let { String.format(Locale.US, "0–60 %.2f", it / 1000f) },
                    a.split80Ms?.let { String.format(Locale.US, "0–80 %.2f", it / 1000f) }
                ).joinToString(" · ")
                hist.addView(bodyText(String.format(
                    Locale.US,
                    "%s · %s · %.2f с · peak %.2f g · %s · %s",
                    dateFmt.format(Date(a.timestampMs)),
                    a.runType, a.durationMs / 1000f, a.peakG ?: 0f,
                    splits.ifEmpty { "—" },
                    if (a.isValid) "OK" else "invalid"
                )))
            }
        }
        contentContainer.addView(hist)
    }

    private fun renderService(s: JournalSummarySnapshot) {
        val svcCard = sectionCard("Регламент ТО и ASSYST (${s.serviceItems.size})")
        s.serviceItems.forEach { item ->
            val remKm = AssystOilEstimator.remainingEffectiveKm(item, s.odometerKm, s.assystOilFactor)
            val row = hRow()
            row.addView(TextView(context).apply {
                text = buildString {
                    append(item.name)
                    if (remKm != null) append(String.format(Locale.US, "  ·  осталось %.0f км", remKm))
                    else if (item.intervalKm != null) append(String.format(Locale.US, "  ·  интервал %.0f км", item.intervalKm))
                    if (item.useAssyst) append(String.format(Locale.US, " (ASSYST ×%.2f)", s.assystOilFactor))
                }
                setTextColor(if ((remKm ?: 9999f) < 500f) statusWarn else textPrimary)
                textSize = 15f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(actionButton("Выполнено", compact = true) { promptServiceDone(item) })
            svcCard.addView(row)
        }
        contentContainer.addView(svcCard)

        val notesCard = sectionCard("Журнал событий, аномалий и заметок (${s.entries.size})")
        notesCard.addView(actionButton("+ Добавить заметку / расход", compact = true) { promptAddNote() })
        s.entries.take(25).forEach { e ->
            notesCard.addView(bodyText(
                "${dateFmt.format(Date(e.timestampMs))} · [${e.category}] ${e.title}" +
                    (e.cost?.let { String.format(Locale.US, " · %.0f ₽", it) } ?: ""),
                if (e.category == "anomaly") statusWarn else textPrimary
            ))
        }
        contentContainer.addView(notesCard)
    }

    // ---- Dialogs ----

    private fun promptRefuelPrice(r: RefuelRecord) {
        val input = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            hint = "Например: 62.5"
            r.pricePerLiter?.let { setText(it.toString()) }
        }
        AlertDialog.Builder(context)
            .setTitle("Цена топлива ₽/л (+${r.litersAdded} л)")
            .setView(input)
            .setPositiveButton("Сохранить") { _, _ ->
                val price = input.text.toString().replace(',', '.').toFloatOrNull()
                if (price != null && price > 0f) service.updateRefuelPrice(r.id, price)
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun promptServiceDone(item: ServiceItem) {
        val input = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            hint = "Стоимость, ₽ (необязательно)"
        }
        AlertDialog.Builder(context)
            .setTitle("Отметить выполненным: ${item.name}")
            .setView(input)
            .setPositiveButton("Готово") { _, _ ->
                val cost = input.text.toString().replace(',', '.').toFloatOrNull()
                service.markServiceDone(item, cost)
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun promptAddNote() {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 16, 36, 0)
        }
        val titleEt = EditText(context).apply { hint = "Заголовок заметки" }
        val costEt = EditText(context).apply {
            hint = "Стоимость, ₽ (необязательно)"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        }
        box.addView(titleEt)
        box.addView(costEt)
        AlertDialog.Builder(context)
            .setTitle("Новая запись в бортжурнал")
            .setView(box)
            .setPositiveButton("Добавить") { _, _ ->
                val title = titleEt.text.toString()
                val cost = costEt.text.toString().replace(',', '.').toFloatOrNull()
                if (title.isNotBlank()) service.addNote(title, cost = cost)
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    // ---- UI helpers ----

    private fun hRow(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = 10
        }
    }

    private fun kpiCard(label: String, value: String, sub: String, valueColor: Int = textPrimary): View {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgCard)
            setPadding(20, 12, 20, 12)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = 10
            }
            addView(TextView(context).apply {
                text = label
                setTextColor(accentMuted)
                textSize = 11f
                letterSpacing = 0.08f
            })
            addView(TextView(context).apply {
                text = value
                setTextColor(valueColor)
                textSize = 22f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            })
            addView(TextView(context).apply {
                text = sub
                setTextColor(textSecondary)
                textSize = 11f
                maxLines = 2
            })
        }
    }

    private fun sectionCard(title: String): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(bgCard)
        setPadding(22, 12, 22, 12)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = 10
        }
        addView(TextView(context).apply {
            text = title
            setTextColor(accent)
            textSize = 15f
            letterSpacing = 0.05f
            setPadding(0, 0, 0, 8)
        })
    }

    private fun bodyText(text: String, color: Int = textPrimary): TextView = TextView(context).apply {
        this.text = text
        setTextColor(color)
        textSize = 14f
        setPadding(0, 4, 0, 4)
    }

    private fun actionButton(label: String, compact: Boolean = false, onClick: () -> Unit): TextView = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        includeFontPadding = false
        setTextColor(accent)
        setBackgroundColor(Color.parseColor("#2A2824"))
        textSize = if (compact) 13f else 15f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        isClickable = true
        isFocusable = true
        if (compact) {
            setPadding(24, 12, 24, 12)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = 12
                topMargin = 4
                bottomMargin = 4
            }
        } else {
            setPadding(20, 16, 20, 16)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = 10
                topMargin = 6
            }
        }
        setOnClickListener { onClick() }
    }
}
