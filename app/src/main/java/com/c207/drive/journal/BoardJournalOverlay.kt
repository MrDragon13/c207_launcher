package com.c207.drive.journal

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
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
 * Designed in the exact visual language of the E Coupé Performance cockpit &
 * frosted bronze-obsidian climate console (`bg_ecoupe_climate`).
 */
class BoardJournalOverlay(
    private val context: Context,
    private val service: BoardJournalService,
    private val onRestoreBackup: () -> Unit = {},
    private val onClose: () -> Unit
) {
    enum class Tab(val title: String) {
        OVERVIEW("Обзор"),
        CURRENT("Текущая"),
        TRIPS("История"),
        REFUELS("Заправки"),
        DIAGNOSTICS("Диагностика"),
        ACCEL("0–100"),
        SERVICE("ТО и заметки"),
        SIGNALS("Сигналы")
    }

    private enum class CurrentMode { FROM_START, SMART_JOURNEY }

    private val accent = Color.parseColor("#E1C99D")
    private val accentPrimary = Color.parseColor("#C5A675")
    private val accentMuted = Color.parseColor("#9B8663")
    private val textPrimary = Color.parseColor("#F1EEE8")
    private val textSecondary = Color.parseColor("#B5B0A6")
    private val textMuted = Color.parseColor("#7D796F")
    private val statusWarn = Color.parseColor("#D6A75F")
    private val statusDanger = Color.parseColor("#D46D66")
    private val statusOk = Color.parseColor("#86A98A")

    private val dateFmt = SimpleDateFormat("dd.MM HH:mm", Locale.US)
    private var currentTab: Tab = Tab.OVERVIEW
    private var currentMode: CurrentMode = CurrentMode.FROM_START
    private var latestSnapshot: JournalSummarySnapshot = service.currentSnapshot()
    private val tabButtons = LinkedHashMap<Tab, TextView>()
    private lateinit var contentContainer: LinearLayout
    private lateinit var headerSubtitle: TextView
    private var renderedSnapshot: JournalSummarySnapshot? = null
    private var renderedTab: Tab? = null
    private var liveState: com.c207.drive.core.model.VehicleState? = null
    private var liveCache: com.c207.drive.vehicle.LiveFrameCache? = null
    private var lastSignalsRenderMs = 0L
    private var renderedSignalsKey: String? = null
    private var renderedSignalsGroups: List<SignalGroup> = emptyList()
    private val expandedGroups = mutableSetOf<String>()

    val rootView: View = buildRoot()

    private val snapshotListener: (JournalSummarySnapshot) -> Unit = { snap ->
        latestSnapshot = snap
        if (rootView.visibility == View.VISIBLE) {
            if (needsRender(snap)) renderCurrentTab()
            else {
                updateHeader(snap)
                if (currentTab == Tab.CURRENT) updateCurrentLive(snap)
                if (currentTab == Tab.ACCEL) updateAccelLive(snap.accelLive)
            }
        }
    }

    private fun needsRender(s: JournalSummarySnapshot): Boolean {
        val old = renderedSnapshot ?: return true
        return when (currentTab) {
            Tab.CURRENT -> (old.currentTrip == null) != (s.currentTrip == null) || old.smartJourney.active != s.smartJourney.active
            Tab.ACCEL -> old.recentRuns != s.recentRuns || old.passiveAccelEnabled != s.passiveAccelEnabled
            Tab.OVERVIEW -> old.tripCount != s.tripCount || old.regression != s.regression || old.battery != s.battery || old.thermal != s.thermal || old.entries != s.entries || old.allStats != s.allStats
            Tab.TRIPS -> old.recentTrips != s.recentTrips || old.entries != s.entries
            Tab.REFUELS -> old.recentRefuels != s.recentRefuels
            Tab.DIAGNOSTICS -> old.recentCranks != s.recentCranks || old.recentWarmups != s.recentWarmups || old.recentParking != s.recentParking || old.tires != s.tires
            Tab.SERVICE -> old.entries != s.entries || old.serviceItems != s.serviceItems
            Tab.SIGNALS -> false // driven by updateLiveState, not by journal snapshots
        }
    }

    fun show(initialTab: Tab = currentTab) {
        service.startupWarning?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            service.start()
        }
        currentTab = initialTab
        rootView.visibility = View.VISIBLE
        service.addListener(snapshotListener)
        service.requestRefresh()
        updateTabStyles()
        renderCurrentTab()
        rootView.requestFocus()
    }

    fun hide() {
        service.removeListener(snapshotListener)
        rootView.visibility = View.GONE
    }

    fun isVisible(): Boolean = rootView.visibility == View.VISIBLE

    // ---- Champagne Glass drawables ----

    private fun cockpitBackdrop(): LayerDrawable {
        val base = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.parseColor("#FF151412"),
                Color.parseColor("#FF101113"),
                Color.parseColor("#FF0D0E10")
            )
        )
        val glow = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            gradientRadius = 1100f
            setGradientCenter(0.5f, 0.04f)
            colors = intArrayOf(Color.parseColor("#2EC5A675"), Color.TRANSPARENT)
        }
        return LayerDrawable(arrayOf(base, glow))
    }

    /** Matches `bg_ecoupe_climate.xml`: frosted bronze-obsidian sheen + champagne hairline. */
    private fun glassCardBg(radiusPx: Float = 22f, strokeAlpha: Int = 0x52, strongTop: Boolean = false): GradientDrawable {
        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            if (strongTop) {
                intArrayOf(Color.parseColor("#E6363129"), Color.parseColor("#DC1E1E1F"), Color.parseColor("#EC131416"))
            } else {
                intArrayOf(Color.parseColor("#DE2A2722"), Color.parseColor("#D8191A1C"), Color.parseColor("#EA121315"))
            }
        ).apply {
            cornerRadius = radiusPx
            setStroke(2, Color.argb(strokeAlpha, 0xC5, 0xA6, 0x75))
        }
    }

    private fun tabRailBg(): GradientDrawable = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        intArrayOf(Color.parseColor("#E4322D26"), Color.parseColor("#D61B1C1E"), Color.parseColor("#E8131416"))
    ).apply {
        cornerRadius = 24f
        setStroke(2, Color.parseColor("#66C5A675"))
    }

    private fun activeTabBg(): GradientDrawable = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        intArrayOf(Color.parseColor("#F0E6CFA4"), Color.parseColor("#E5C7A773"), Color.parseColor("#DFAD8A53"))
    ).apply {
        cornerRadius = 18f
        setStroke(1, Color.parseColor("#CCF1EEE8"))
    }

    private fun glassButtonBg(primary: Boolean = false): GradientDrawable = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        if (primary) {
            intArrayOf(Color.parseColor("#E83F3629"), Color.parseColor("#DE2A251E"), Color.parseColor("#E81B1815"))
        } else {
            intArrayOf(Color.parseColor("#DC322E28"), Color.parseColor("#D4212122"), Color.parseColor("#E4161718"))
        }
    ).apply {
        cornerRadius = 18f
        setStroke(2, if (primary) Color.parseColor("#99E1C99D") else Color.parseColor("#66C5A675"))
    }

    private fun hairlineDivider(): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
            topMargin = 6
            bottomMargin = 6
        }
        background = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(Color.TRANSPARENT, Color.parseColor("#44C5A675"), Color.TRANSPARENT)
        )
    }

    // ---- Layout ----

    private fun buildRoot(): View {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = cockpitBackdrop()
            setPadding(40, 22, 40, 22)
            isClickable = true
            isFocusable = false
            defaultFocusHighlightEnabled = false
            visibility = View.GONE
        }

        // Editorial header
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 10
            }
        }
        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(TextView(context).apply {
            text = "БОРТЖУРНАЛ  ·  E 300 COUPÉ"
            setTextColor(accent)
            textSize = 21f
            letterSpacing = 0.12f
            fontFeatureSettings = "tnum"
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })
        headerSubtitle = TextView(context).apply {
            text = "C207 · 207.355 · M276"
            setTextColor(textSecondary)
            textSize = 13f
            letterSpacing = 0.03f
            fontFeatureSettings = "tnum"
            setPadding(0, 4, 0, 2)
        }
        titleCol.addView(headerSubtitle)
        header.addView(titleCol)

        header.addView(TextView(context).apply {
            text = "Метка события"
            setTextColor(accent)
            textSize = 14f
            gravity = Gravity.CENTER
            background = glassButtonBg()
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(200, 56).apply { marginEnd = 16 }
            setOnClickListener { service.addEventMarker(); Toast.makeText(context, "Метка добавлена", Toast.LENGTH_SHORT).show() }
        })

        val closeBtn = TextView(context).apply {
            text = "✕"
            setTextColor(textPrimary)
            textSize = 24f
            gravity = Gravity.CENTER
            background = glassCardBg(radiusPx = 18f, strokeAlpha = 0x7A, strongTop = true)
            layoutParams = LinearLayout.LayoutParams(72, 62)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                hide()
                onClose()
            }
        }
        header.addView(closeBtn)
        root.addView(header)

        // Champagne hairline under header
        root.addView(hairlineDivider())

        // Frosted glass tab rail matching climate console
        val tabsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = tabRailBg()
            setPadding(6, 6, 6, 6)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 60).apply {
                topMargin = 8
                bottomMargin = 14
            }
        }
        Tab.values().forEachIndexed { idx, tab ->
            val tv = TextView(context).apply {
                text = tab.title
                textSize = 15f
                letterSpacing = 0.04f
                gravity = Gravity.CENTER
                includeFontPadding = false
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                    if (idx < Tab.values().size - 1) marginEnd = 6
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

        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            isVerticalScrollBarEnabled = false
            isFocusable = false
            defaultFocusHighlightEnabled = false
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
            tv.setTextColor(if (active) Color.parseColor("#14120F") else textSecondary)
            tv.background = if (active) activeTabBg() else null
            tv.typeface = Typeface.create("sans-serif-medium", if (active) Typeface.BOLD else Typeface.NORMAL)
        }
    }

    private fun renderCurrentTab() {
        val s = latestSnapshot
        renderedSnapshot = s
        val scroll = contentContainer.parent as? ScrollView
        val oldScroll = if (renderedTab == currentTab) scroll?.scrollY ?: 0 else 0
        renderedTab = currentTab
        updateHeader(s)

        contentContainer.removeAllViews()
        when (currentTab) {
            Tab.OVERVIEW -> renderOverview(s)
            Tab.CURRENT -> renderCurrentTrip(s)
            Tab.TRIPS -> renderTrips(s)
            Tab.REFUELS -> renderRefuels(s)
            Tab.DIAGNOSTICS -> renderDiagnostics(s)
            Tab.ACCEL -> renderAccel(s)
            Tab.SERVICE -> renderService(s)
            Tab.SIGNALS -> renderSignals()
        }
        scroll?.post { scroll.scrollTo(0, oldScroll) }
    }

    private fun updateHeader(s: JournalSummarySnapshot) {
        val subtitle = buildString {
            append("Одометр ")
            append(s.odometerKm?.let { String.format(Locale.US, "%.1f км", it) } ?: "—")
            append("   ·   Бак ")
            append(s.fuelLiters?.let { "$it / 66 л" } ?: "—")
            append("   ·   Моточасы ")
            append(String.format(Locale.US, "%.1f ч", s.engineHours))
            if (s.winterAlertActive) append("   ·   ❄ Возможен гололёд")
        }
        if (headerSubtitle.text.toString() != subtitle) headerSubtitle.text = subtitle
    }

    private fun updateKpi(label: String, value: String, sub: String) {
        contentContainer.findViewWithTag<TextView>("$label.value")?.let { if (it.text.toString() != value) it.text = value }
        contentContainer.findViewWithTag<TextView>("$label.sub")?.let { if (it.text.toString() != sub) it.text = sub }
    }

    private fun updateAccelLive(live: LiveAccelState) {
        updateKpi("ФАЗА", live.phase.name, live.statusText)
        updateKpi("СКОРОСТЬ", String.format(Locale.US, "%.1f км/ч", live.speedKmh), String.format(Locale.US, "Время %.2f с", live.elapsedMs / 1000f))
        updateKpi("РЕКОРД 0–100", live.personalBest0To100Ms?.let { String.format(Locale.US, "%.2f с", it / 1000f) } ?: "—", if (live.wheelSlip) "Обнаружена пробуксовка" else "Без зафиксированной пробуксовки")
        contentContainer.findViewWithTag<GMeterView>("accel.g")?.setG(live.currentG, live.peakG)
    }

    private fun updateCurrentLive(snapshot: JournalSummarySnapshot) {
        if (currentMode == CurrentMode.FROM_START) {
            val t = snapshot.currentTrip ?: snapshot.recentTrips.firstOrNull() ?: return
            updateKpi("ДИСТАНЦИЯ", String.format(Locale.US, "%.2f км", t.distanceKm), if (snapshot.currentTrip != null) "От текущего пуска" else "Последняя поездка")
            updateKpi("ВРЕМЯ", "${t.durationSec / 60} мин ${t.durationSec % 60} с", "В пути: ${t.movingSec / 60} мин · ХХ: ${t.idleSec / 60} мин")
            updateKpi("РАСХОД", t.avgL100?.let { String.format(Locale.US, "~%.1f л/100", it) } ?: "—", String.format(Locale.US, "Потрачено ~%.1f л", t.fuelUsedL))
            updateKpi("МАКС. СКОРОСТЬ", t.maxSpeedKmh?.let { String.format(Locale.US, "%.0f км/ч", it) } ?: "—", t.avgSpeedKmh?.let { String.format(Locale.US, "Средняя %.0f км/ч", it) } ?: "")
            contentContainer.findViewWithTag<SpeedProfileBarView>("trip.speed")?.setBins(t.speedBins)
            contentContainer.findViewWithTag<TextView>("trip.details")?.text = String.format(Locale.US, "Резких ускорений: %d · Торможений: %d · Пробуксовок: %d · Холодный пробег: %.1f км", t.hardAccelCount, t.hardBrakeCount, t.wheelSlipCount, t.coldDriveKm)
        } else {
            val j = snapshot.smartJourney
            if (!j.active) return
            val minutes = j.drivingSec / 60
            updateKpi("ОБЩАЯ ДИСТАНЦИЯ", String.format(Locale.US, "%.1f км", j.distanceKm), "Отрезков: ${j.segmentCount}")
            updateKpi("ВРЕМЯ В ПУТИ", "${minutes / 60} ч ${minutes % 60} м", "Остановки: ${j.stopCount} (${j.stopSec / 60} мин)")
            updateKpi("ОБЩИЙ РАСХОД", j.avgL100?.let { String.format(Locale.US, "~%.1f л/100", it) } ?: "—", String.format(Locale.US, "Сожжено ~%.1f л", j.fuelUsedL))
            updateKpi("МАКС. СКОРОСТЬ", j.maxSpeedKmh?.let { String.format(Locale.US, "%.0f км/ч", it) } ?: "—", j.startedAtMs?.let { "Старт: ${dateFmt.format(Date(it))}" } ?: "")
        }
    }

    /** Live feed from MainActivity; re-renders the Signals tab at most once per second. */
    fun updateLiveState(state: com.c207.drive.core.model.VehicleState, cache: com.c207.drive.vehicle.LiveFrameCache? = null) {
        liveState = state
        if (cache != null) liveCache = cache
        if (rootView.visibility != View.VISIBLE || currentTab != Tab.SIGNALS) {
            // State changed while Signals tab is not visible; force recompute on next show.
            renderedSignalsKey = null
            renderedSignalsGroups = emptyList()
            return
        }
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastSignalsRenderMs < 1000L) return
        lastSignalsRenderMs = now
        val groups = currentSignalsGroups()
        val key = SignalsTabModel.signature(groups)
        if (!SignalsTabModel.needsSignalsRender(renderedSignalsKey, key)) return
        renderedSignalsKey = key
        renderedSignalsGroups = groups
        renderCurrentTab()
    }

    private fun currentSignalsGroups(): List<SignalGroup> {
        val state = liveState ?: return emptyList()
        val now = android.os.SystemClock.elapsedRealtime()
        val candidates = liveCache?.let { com.c207.drive.vehicle.CandidateSignals.build(it, now) } ?: emptyList()
        return SignalsTabModel.build(state, candidates)
    }

    private fun renderSignals() {
        if (liveState == null) {
            val card = sectionCard("Сигналы", strong = true)
            card.addView(bodyText("Включите зажигание: данные CAN ещё не поступали.", textSecondary))
            contentContainer.addView(card)
            return
        }
        val groups = renderedSignalsGroups.ifEmpty {
            currentSignalsGroups().also {
                renderedSignalsGroups = it
                renderedSignalsKey = SignalsTabModel.signature(it)
            }
        }
        for (group in groups) {
            // Group.collapsed means "collapsed by default"; expandedGroups holds toggled-ON groups.
            val expanded = expandedGroups.contains(group.title)
            val card = sectionCard("", strong = false)
            val header = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            header.addView(TextView(context).apply {
                text = group.title.uppercase(Locale.getDefault())
                textSize = 12f
                setTextColor(accent)
                letterSpacing = 0.08f
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            header.addView(TextView(context).apply {
                text = if (expanded) "▴" else "▾"
                textSize = 16f
                setTextColor(textSecondary)
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                setPadding(24, 4, 0, 4)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            })
            card.addView(header)
            card.setOnClickListener {
                if (expanded) expandedGroups.remove(group.title) else expandedGroups.add(group.title)
                renderCurrentTab()
            }
            if (expanded) {
                val divider = View(context).apply {
                    setBackgroundColor(Color.parseColor("#18FFFFFF"))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply { topMargin = 8; bottomMargin = 4 }
                }
                card.addView(divider)
                addSignalRows(card, group.rows)
            }
            contentContainer.addView(card)
        }
    }

    /** Two signal cells per line: the tab stays readable and half as tall on the wide screen. */
    private fun addSignalRows(container: LinearLayout, rows: List<SignalRow>) {
        for (i in rows.indices step 2) {
            val line = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            line.addView(
                signalRowView(rows[i]),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            if (i + 1 < rows.size) {
                line.addView(
                    signalRowView(rows[i + 1]),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = 24 }
                )
            } else {
                line.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            }
            container.addView(line)
        }
    }

    private fun signalRowView(row: SignalRow): View {
        val wrap = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 10, 0, 10)
        }
        val line = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        line.addView(TextView(context).apply {
            text = row.label
            textSize = 14f
            setTextColor(textPrimary)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        line.addView(TextView(context).apply {
            text = row.value
            textSize = 14f
            gravity = Gravity.END
            setTextColor(
                when (row.tone) {
                    SignalTone.WARN -> statusWarn
                    SignalTone.GOOD -> statusOk
                    SignalTone.NEUTRAL -> textSecondary
                }
            )
            fontFeatureSettings = "tnum"
        })
        wrap.addView(line)
        row.detail?.let { detail ->
            wrap.addView(TextView(context).apply {
                text = detail
                textSize = 11f
                setTextColor(textMuted)
            })
        }
        return wrap
    }

    private fun renderCurrentTrip(s: JournalSummarySnapshot) {
        // Segmented glass mode selector: From Start vs Smart Journey
        val switchRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = tabRailBg()
            setPadding(6, 6, 6, 6)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 58).apply {
                bottomMargin = 14
            }
        }
        val modes = listOf(
            CurrentMode.FROM_START to "С запуска двигателя",
            CurrentMode.SMART_JOURNEY to "Умная поездка (с остановками до 4 ч)"
        )
        modes.forEachIndexed { idx, (mode, label) ->
            val active = currentMode == mode
            switchRow.addView(TextView(context).apply {
                text = label
                textSize = 14f
                letterSpacing = 0.04f
                gravity = Gravity.CENTER
                includeFontPadding = false
                setTextColor(if (active) Color.parseColor("#14120F") else textSecondary)
                background = if (active) activeTabBg() else null
                typeface = Typeface.create("sans-serif-medium", if (active) Typeface.BOLD else Typeface.NORMAL)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                    if (idx == 0) marginEnd = 6
                }
                setOnClickListener {
                    currentMode = mode
                    renderCurrentTab()
                }
            })
        }
        contentContainer.addView(switchRow)

        if (currentMode == CurrentMode.FROM_START) {
            val t = s.currentTrip ?: s.recentTrips.firstOrNull()
            if (t == null) {
                val empty = sectionCard("С последнего запуска двигателя", strong = true)
                empty.addView(bodyText("Двигатель не запущен или данные CAN1 ещё не поступили.", textSecondary))
                empty.addView(bodyText("Как только мотор заведётся, здесь появятся дистанция, время, расход, профиль скорости и динамика строго от текущего пуска.", textMuted))
                contentContainer.addView(empty)
                return
            }
            val row1 = hRow()
            row1.addView(kpiCard("ДИСТАНЦИЯ", String.format(Locale.US, "%.2f км", t.distanceKm), if (s.currentTrip != null) "От текущего пуска" else "Последняя поездка", strong = true))
            row1.addView(kpiCard("ВРЕМЯ", "${t.durationSec / 60} мин ${t.durationSec % 60} с", "В пути: ${t.movingSec / 60} мин · ХХ: ${t.idleSec / 60} мин"))
            row1.addView(kpiCard("РАСХОД", t.avgL100?.let { String.format(Locale.US, "%.1f л/100", it) } ?: "—", String.format(Locale.US, "Потрачено %.1f л", t.fuelUsedL)))
            row1.addView(kpiCard("МАКС. СКОРОСТЬ", t.maxSpeedKmh?.let { String.format(Locale.US, "%.0f км/ч", it) } ?: "—", t.avgSpeedKmh?.let { String.format(Locale.US, "Средняя %.0f км/ч", it) } ?: "", last = true))
            contentContainer.addView(row1)

            val detail = sectionCard("Профиль скорости и стиль")
            detail.addView(SpeedProfileBarView(context).apply {
                tag = "trip.speed"
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 72)
                setBins(t.speedBins)
            })
            detail.addView(hairlineDivider())
            detail.addView(bodyText(
                String.format(
                    Locale.US,
                    "Резких ускорений: %d  ·  Торможений: %d  ·  Пробуксовок: %d  ·  Холодный пробег: %.1f км",
                    t.hardAccelCount, t.hardBrakeCount, t.wheelSlipCount, t.coldDriveKm
                ),
                textSecondary
            ).apply { tag = "trip.details" })
            if (t.startedAfterBootDelay) {
                detail.addView(bodyText(
                    "Старт зафиксирован после загрузки ГУ (~10–15 с): первые метры и момент прокрутки пропущены.",
                    textMuted
                ))
            }
            contentContainer.addView(detail)
        } else {
            val j = s.smartJourney
            if (!j.active) {
                val empty = sectionCard("Умная поездка · Дальний маршрут", strong = true)
                empty.addView(bodyText("Активный маршрут ещё не начат.", textSecondary))
                empty.addView(bodyText("Этот режим автоматически объединяет отрезки пути даже если вы глушили двигатель на заправку или кафе (пауза до 4 часов).", textMuted))
                contentContainer.addView(empty)
                return
            }
            val totalMin = j.drivingSec / 60
            val stopMin = j.stopSec / 60
            val row1 = hRow()
            row1.addView(kpiCard("ОБЩАЯ ДИСТАНЦИЯ", String.format(Locale.US, "%.1f км", j.distanceKm), "Отрезков: ${j.segmentCount}", strong = true))
            row1.addView(kpiCard("ВРЕМЯ В ПУТИ", "${totalMin / 60} ч ${totalMin % 60} м", "Остановки: ${j.stopCount} (${stopMin} мин)"))
            row1.addView(kpiCard("ОБЩИЙ РАСХОД", j.avgL100?.let { String.format(Locale.US, "%.1f л/100", it) } ?: "—", String.format(Locale.US, "Сожжено %.1f л", j.fuelUsedL)))
            row1.addView(kpiCard("МАКС. СКОРОСТЬ", j.maxSpeedKmh?.let { String.format(Locale.US, "%.0f км/ч", it) } ?: "—", j.startedAtMs?.let { "Старт: ${dateFmt.format(Date(it))}" } ?: "", last = true))
            contentContainer.addView(row1)

            val noteCard = sectionCard("Маршрут с остановками (автосклейка до 4 часов)")
            noteCard.addView(bodyText("Данные сохраняются между выключениями двигателя, перезагрузками ГУ и заправками. Сбросьте маршрут вручную перед следующей дальней поездкой.", textSecondary))
            noteCard.addView(actionButton("Сбросить умную поездку", compact = true, primary = true, last = true) {
                service.resetSmartJourney()
                Toast.makeText(context, "Умная поездка сброшена", Toast.LENGTH_SHORT).show()
            })
            contentContainer.addView(noteCard)
        }
    }

    private fun renderOverview(s: JournalSummarySnapshot) {
        val row1 = hRow()
        row1.addView(kpiCard("ПРОБЕГ В ЖУРНАЛЕ", String.format(Locale.US, "%.1f км", s.totalDistanceKm), "${s.tripCount} поездок · ср. ${String.format(Locale.US, "%.1f км", s.avgTripKm)}", strong = true))
        val costSubtitle = when {
            s.costPerKm != null -> String.format(Locale.US, "Эксплуатация %.1f ₽/км", s.costPerKm)
            s.allStats.operatingCost > 0f -> "Учтённые расходы"
            else -> "Накопление данных"
        }
        row1.addView(kpiCard("СРЕДНИЙ РАСХОД", s.avgL100?.let { String.format(Locale.US, "~%.1f л/100", it) } ?: "—", costSubtitle))
        row1.addView(kpiCard("АКБ · ПРОГНОЗ 0 °C", s.battery.projected0cCrankV?.let { String.format(Locale.US, "%.2f В", it) } ?: "—", s.battery.warning ?: "Накопление данных", valueColor = if (s.battery.warning != null) statusWarn else textPrimary))
        val oilTracked = s.serviceItems.any { it.useAssyst && it.lastDateMs != null }
        row1.addView(kpiCard("МАСЛО · ОЦЕНКА", if (oilTracked) String.format(Locale.US, "×%.2f", s.assystOilFactor) else "—", if (oilTracked) "Расчётный коэффициент износа" else "Укажите последнее ТО", last = true))
        contentContainer.addView(row1)

        val row2 = hRow()
        val reg = s.regression
        row2.addView(kpiCard("ЗАПАС · ГОРОД", reg.cityRangeKm?.let { "$it км" } ?: "—", reg.cityL100?.let { String.format(Locale.US, "%.1f л/100", it) } ?: ""))
        row2.addView(kpiCard("ЗАПАС · ТРАССА", reg.highwayRangeKm?.let { "$it км" } ?: "—", reg.highwayL100?.let { String.format(Locale.US, "%.1f л/100", it) } ?: ""))
        row2.addView(kpiCard("ДО ЗАПРАВКИ", reg.daysUntilRefuel?.let { String.format(Locale.US, "~%.1f дн.", it) } ?: "—", reg.factorNote ?: ""))
        row2.addView(kpiCard("СВЕТ · ЧАСЫ", String.format(Locale.US, "%.1f ч", s.lowBeamHours), String.format(Locale.US, "Дальний %.1f · ПТФ %.1f", s.highBeamHours, s.fogHours), last = true))
        contentContainer.addView(row2)

        val regCard = sectionCard("Аналитика расхода и маршруты (${s.clusters.size})")
        regCard.addView(bodyText(reg.factorNote ?: "Недостаточно данных для модели", textSecondary))
        if (s.clusters.isNotEmpty()) {
            s.clusters.take(4).forEach { c ->
                regCard.addView(hairlineDivider())
                val duration = c.avgDurationSec?.let { "%.0f мин".format(Locale.US, it / 60f) } ?: "—"
                val winter = c.winterL100?.let { "%.1f".format(Locale.US, it) } ?: "—"
                val summer = c.summerL100?.let { "%.1f".format(Locale.US, it) } ?: "—"
                regCard.addView(bodyText("${c.label} · ${c.tripCount} поездок · $duration · ср. ${c.avgL100?.let { String.format(Locale.US, "%.1f л/100", it) } ?: "—"}\nРасход при ≤5 °C: $winter · при ≥15 °C: $summer").apply {
                    isFocusable = true; setOnClickListener { showRouteHistory(c) }
                })
            }
        }
        contentContainer.addView(regCard)

        val costs = sectionCard("Учтённые расходы на автомобиль")
        listOf("30 дней" to s.monthStats, "365 дней" to s.yearStats, "Вся история" to s.allStats).forEach { (period, stats) ->
            val mileage = stats.mileageKm?.let { String.format(Locale.US, "%.0f км", it) } ?: "пробег за период не учтён"
            val perKm = stats.costPerKm?.let { String.format(Locale.US, " · %.1f ₽/км", it) } ?: ""
            costs.addView(bodyText(String.format(Locale.US,
                "%s · %s · топливо %.0f ₽ · ТО %.0f ₽ · прочее %.0f ₽ · эксплуатация %.0f ₽%s",
                period, mileage, stats.fuelCost, stats.serviceCost, stats.otherCost, stats.operatingCost, perKm)))
            if (stats.purchaseCost > 0f) {
                costs.addView(bodyText(String.format(Locale.US,
                    "%s · покупка (разово, в ₽/км не входит): %.0f ₽", period, stats.purchaseCost)))
            }
        }
        contentContainer.addView(costs)

        val exportRow = hRow(bottomMargin = 2)
        val formats = JournalExporter.Format.values()
        formats.forEachIndexed { idx, fmt ->
            exportRow.addView(actionButton("Экспорт ${fmt.name}", primary = fmt == JournalExporter.Format.PDF, last = idx == formats.lastIndex) {
                service.exportDossier(fmt) { res ->
                    res.onSuccess {
                        shareFile(it, when (fmt) {
                            JournalExporter.Format.CSV -> "text/csv"
                            JournalExporter.Format.JSON -> "application/json"
                            JournalExporter.Format.HTML -> "text/html"
                            JournalExporter.Format.PDF -> "application/pdf"
                        })
                    }.onFailure {
                        Toast.makeText(context, "Ошибка экспорта: ${it.message}", Toast.LENGTH_LONG).show()
                    }
                }
            })
        }
        contentContainer.addView(exportRow)
        val backupRow = hRow()
        backupRow.addView(actionButton("Резервная копия") { service.exportBackup { result -> result.onSuccess { shareFile(it, "application/json") }.onFailure { Toast.makeText(context, it.message, Toast.LENGTH_LONG).show() } } })
        backupRow.addView(actionButton("Восстановить журнал", last = true) { onRestoreBackup() })
        contentContainer.addView(backupRow)
    }

    private fun shareFile(file: java.io.File, mimeType: String) {
        val result = runCatching {
            val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
            val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(android.content.Intent.EXTRA_STREAM, uri)
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(android.content.Intent.createChooser(intent, "Сохранить или отправить файл"))
        }
        result.onFailure { Toast.makeText(context, "Сохранено: ${file.absolutePath}", Toast.LENGTH_LONG).show() }
    }

    private fun renderTrips(s: JournalSummarySnapshot) {
        val listCard = sectionCard("История завершённых поездок (${s.recentTrips.size})")
        if (s.recentTrips.isEmpty()) {
            listCard.addView(bodyText("Пока нет завершённых поездок. Поездки пишутся автоматически от CAN1.", textSecondary))
        } else {
            s.recentTrips.take(25).forEachIndexed { idx, t ->
                if (idx > 0) listCard.addView(hairlineDivider())
                val line = String.format(
                    Locale.US,
                    "%s  ·  %.1f км  ·  %d мин  ·  %s  ·  %s  ·  резких +%d/-%d  ·  букс %d",
                    dateFmt.format(Date(t.startedAtMs)),
                    t.distanceKm,
                    t.durationSec / 60,
                    t.avgL100?.takeIf { t.calculationVersion >= 2 }?.let { String.format(Locale.US, "~%.1f л/100", it) } ?: "—",
                    t.outsideTempAvgC?.let { String.format(Locale.US, "%+.0f°C", it) } ?: "—",
                    t.hardAccelCount,
                    t.hardBrakeCount,
                    t.wheelSlipCount
                )
                listCard.addView(bodyText(line))
            }
        }
        contentContainer.addView(listCard)
        if (s.clusters.isNotEmpty()) {
            val routes = sectionCard("Повторяющиеся маршруты")
            s.clusters.forEach { cluster -> routes.addView(actionButton("${cluster.label} · ${cluster.tripCount} поездок · сравнить", compact = true, last = true) { showRouteHistory(cluster) }) }
            contentContainer.addView(routes)
        }
        val journeys = s.entries.filter { it.category == "journey" }
        if (journeys.isNotEmpty()) {
            val archive = sectionCard("Завершённые умные поездки")
            journeys.forEach { archive.addView(bodyText("${dateFmt.format(Date(it.timestampMs))} · ${it.title}\n${it.details.orEmpty()}")) }
            contentContainer.addView(archive)
        }
    }

    private fun renderRefuels(s: JournalSummarySnapshot) {
        val fuelPts = s.recentRefuels.reversed().mapNotNull { r ->
            r.tankL100?.takeIf { r.calculationVersion >= 2 }?.let { l ->
                ChartPoint(
                    value = l,
                    label = dateFmt.format(Date(r.timestampMs)),
                    sub = String.format(Locale.US, "%.1f км · +%d л", r.odometerKm, r.litersAdded),
                    timestampMs = r.timestampMs
                )
            }
        }
        val trendCard = sectionCard("Динамика расхода по заправкам (л/100) · тап для просмотра")
        trendCard.addView(SparklineView(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 130)
            setPoints(fuelPts, " л/100", accent)
            isClickable = true
            setOnClickListener {
                showInteractiveChartDialog("Расход от бака до бака (л/100)", fuelPts, " л/100", accent)
            }
        })
        contentContainer.addView(trendCard)

        val card = sectionCard("Автозаправки (${s.recentRefuels.size})")
        if (s.recentRefuels.isEmpty()) {
            card.addView(bodyText("Заправки определяются автоматически при скачке уровня топлива Δ ≥ +3 л (0x010c).", textSecondary))
        } else {
            s.recentRefuels.take(25).forEachIndexed { idx, r ->
                if (idx > 0) card.addView(hairlineDivider())
                val row = hRow(bottomMargin = 2)
                row.addView(TextView(context).apply {
                    text = String.format(
                        Locale.US,
                        "%s · %.1f км · +%d л (%d→%d) · %s · %s",
                        dateFmt.format(Date(r.timestampMs)),
                        r.odometerKm, r.litersAdded, r.litersBefore, r.litersAfter,
                        r.tankL100?.takeIf { r.calculationVersion >= 2 }?.let { String.format(Locale.US, "~%.1f л/100", it) } ?: "—",
                        r.totalCost?.let { String.format(Locale.US, "%.0f ₽", it) } ?: "цена не задана"
                    )
                    setTextColor(textPrimary)
                    textSize = 14f
                    fontFeatureSettings = "tnum"
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                row.addView(actionButton("Литры", compact = true) { promptRefuelCorrection(r) })
                row.addView(actionButton("Цена ₽/л", compact = true, last = true) { promptRefuelPrice(r) })
                card.addView(row)
            }
        }
        contentContainer.addView(card)
    }

    private fun renderDiagnostics(s: JournalSummarySnapshot) {
        val crankPts = s.recentCranks.reversed().mapNotNull { c ->
            c.minCrankVoltageV?.let { v ->
                ChartPoint(
                    value = v,
                    label = dateFmt.format(Date(c.timestampMs)),
                    sub = c.outsideTempC?.let { String.format(Locale.US, "%+.1f °C", it) } ?: "",
                    timestampMs = c.timestampMs
                )
            }
        }
        val warmPts = s.recentWarmups.reversed().mapNotNull { w ->
            w.secTo85c?.let { sec ->
                ChartPoint(
                    value = sec.toFloat(),
                    label = dateFmt.format(Date(w.timestampMs)),
                    sub = w.outsideTempC?.let { String.format(Locale.US, "старт %d °C · улица %+.0f °C", w.startCoolantC, it) } ?: "старт ${w.startCoolantC} °C",
                    timestampMs = w.timestampMs
                )
            }
        }
        val drainPts = s.recentParking.reversed().mapNotNull { p ->
            p.drainMvPerHour?.let { d ->
                ChartPoint(
                    value = d,
                    label = dateFmt.format(Date(p.parkedAtMs)),
                    sub = p.durationHours?.let { String.format(Locale.US, "стоянка %.1f ч", it) } ?: "",
                    timestampMs = p.parkedAtMs
                )
            }
        }

        val charts = hRow()
        val crankCard = sectionCard("АКБ · min пуск (В) · тап").apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = 10 }
        }
        crankCard.addView(SparklineView(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 140)
            setPoints(crankPts, " В", accent)
            isClickable = true
            setOnClickListener { showInteractiveChartDialog("АКБ · min просадка при пуске", crankPts, " В", accent) }
        })
        crankCard.addView(hairlineDivider())
        crankCard.addView(bodyText("Прогноз 0 °C: ${s.battery.projected0cCrankV?.let { String.format(Locale.US, "%.2f В", it) } ?: "—"}", textSecondary))
        charts.addView(crankCard)

        val thermCard = sectionCard("Термостат · до 85 °C (с) · тап").apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = 10 }
        }
        thermCard.addView(SparklineView(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 140)
            setPoints(warmPts, " с", statusOk)
            isClickable = true
            setOnClickListener { showInteractiveChartDialog("Прогрев двигателя до 85 °C", warmPts, " с", statusOk) }
        })
        thermCard.addView(hairlineDivider())
        thermCard.addView(bodyText("Медиана: ${s.thermal.steadyCoolantMedianC?.let { String.format(Locale.US, "%.1f °C", it) } ?: "—"}", if (s.thermal.warning != null) statusWarn else textSecondary))
        charts.addView(thermCard)

        val drainCard = sectionCard("Изменение напряжения (мВ/ч) · тап").apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        drainCard.addView(SparklineView(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 140)
            setPoints(drainPts, " мВ/ч", statusWarn)
            isClickable = true
            setOnClickListener { showInteractiveChartDialog("Изменение напряжения на стоянке", drainPts, " мВ/ч", statusWarn) }
        })
        drainCard.addView(hairlineDivider())
        drainCard.addView(bodyText("Последний: ${s.battery.lastDrainMvPerHour?.let { String.format(Locale.US, "%.0f мВ/ч", it) } ?: "—"}", textSecondary))
        charts.addView(drainCard)
        contentContainer.addView(charts)

        contentContainer.addView(bodyText(
            "Примечание: просадка пуска и саморазряд (мВ/ч) измеряются при пробуждении ГУ из сна или при включении ACC до стартера; при холодном старте ГУ загружается через 10–15 с.",
            textMuted
        ).apply { setPadding(6, 0, 6, 8) })

        val tireCard = sectionCard("Косвенный TPMS · по датчикам 0x203")
        val t = s.tires
        tireCard.addView(bodyText(
            if (t.calibrated && t.sampleCount >= 20) {
                String.format(
                    Locale.US,
                    "FL %+.2f%% · FR %+.2f%% · RL %+.2f%% · RR %+.2f%% · GPS-корр.: %s",
                    t.driftFlPct, t.driftFrPct, t.driftRlPct, t.driftRrPct,
                    t.gpsSpeedRatio?.let { String.format(Locale.US, "%.3f", it) } ?: "—"
                )
            } else if (t.calibrated) {
                "Калибровка сохранена · накопление новых наблюдений (${t.sampleCount})"
            } else {
                "Базовая калибровка не выполнена (накоплено ${t.sampleCount} выборок). Прокатитесь ровно >40 км/ч и нажмите «Калибровать»."
            },
            textSecondary
        ))
        if (t.alertWheel != null) {
            tireCard.addView(bodyText("⚠ Изменение относительной скорости колеса: ${t.alertWheel}", statusWarn))
        }
        tireCard.addView(actionButton("Калибровать шины", compact = true, primary = true, last = true) {
            service.calibrateTpms { saved ->
                Toast.makeText(context, if (saved) "Калибровка сохранена" else "Недостаточно данных. Нужно накопить 500 наблюдений на прямой", Toast.LENGTH_LONG).show()
            }
        })
        contentContainer.addView(tireCard)
        if (s.wheelHistory.isNotEmpty()) {
            val wear = sectionCard("Отношение скоростей осей по пробегу")
            val points = s.wheelHistory.reversed().map { ChartPoint(it.frontRearRatio, "${it.odometerKm.toInt()} км", "${it.sampleCount} наблюдений", it.timestampMs) }
            wear.addView(SparklineView(context).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 135)
                setPoints(points, "", accent)
                isClickable = true; setOnClickListener { showInteractiveChartDialog("Отношение скоростей передней и задней осей", points, "", accent) }
            })
            contentContainer.addView(wear)
        }
    }

    private fun renderAccel(s: JournalSummarySnapshot) {
        val live = s.accelLive
        val hero = sectionCard("Замер динамики · передняя ось 0x203 (защита от пробуксовки RWD)", strong = true)
        val topRow = hRow(bottomMargin = 8)
        topRow.addView(kpiCard("ФАЗА", live.phase.name, live.statusText, valueColor = if (live.phase == AccelPhase.ARMED) statusOk else accent, subtle = true))
        topRow.addView(kpiCard("СКОРОСТЬ", String.format(Locale.US, "%.1f км/ч", live.speedKmh), String.format(Locale.US, "Время %.2f с", live.elapsedMs / 1000f), subtle = true))
        topRow.addView(kpiCard("РЕКОРД 0–100", live.personalBest0To100Ms?.let { String.format(Locale.US, "%.2f с", it / 1000f) } ?: "—", if (live.wheelSlip) "Обнаружена пробуксовка" else "Без букса", subtle = true, last = true))
        hero.addView(topRow)

        hero.addView(GMeterView(context).apply {
            tag = "accel.g"
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 88).apply { topMargin = 4; bottomMargin = 10 }
            setG(live.currentG, live.peakG)
        })

        val btnRow = hRow(bottomMargin = 2)
        btnRow.addView(actionButton("Подготовить замер 0–100", primary = true) { service.armAccelTimer() })
        btnRow.addView(actionButton("Отмена", last = true) { service.cancelAccelTimer() })
        hero.addView(btnRow)
        hero.addView(actionButton("Автозамер: ${if (s.passiveAccelEnabled) "включён" else "выключен"}", compact = true, last = true) {
            service.setPassiveAcceleration(!s.passiveAccelEnabled)
        })
        contentContainer.addView(hero)

        val hist = sectionCard("История замеров (${s.recentRuns.size})")
        if (s.recentRuns.isEmpty()) {
            hist.addView(bodyText("Замеров пока нет. Включите «Подготовить замер 0–100» или разгонитесь с педалью газа ≥65%.", textSecondary))
        } else {
            s.recentRuns.take(20).forEachIndexed { idx, a ->
                if (idx > 0) hist.addView(hairlineDivider())
                val splits = listOfNotNull(
                    a.split30Ms?.let { String.format(Locale.US, "0–30 %.2f", it / 1000f) },
                    a.split60Ms?.let { String.format(Locale.US, "0–60 %.2f", it / 1000f) },
                    a.split80Ms?.let { String.format(Locale.US, "0–80 %.2f", it / 1000f) }
                ).joinToString(" · ")
                hist.addView(bodyText(String.format(
                    Locale.US,
                    "%s · %s · %.2f с · peak %.2f g · %s · %s   ▸ график",
                    dateFmt.format(Date(a.timestampMs)),
                    a.runType, a.durationMs / 1000f, a.peakG ?: 0f,
                    splits.ifEmpty { "—" },
                    if (a.trace.isEmpty()) "старая запись" else if (a.isValid) "OK" else "неполный"
                )).apply {
                    isClickable = true
                    setOnClickListener { showAccelCurveDialog(a) }
                })
            }
        }
        contentContainer.addView(hist)
    }

    private fun renderService(s: JournalSummarySnapshot) {
        val svcCard = sectionCard("Регламент ТО · расчётный интервал (${s.serviceItems.size})")
        s.serviceItems.forEachIndexed { idx, item ->
            if (idx > 0) svcCard.addView(hairlineDivider())
            val remKm = AssystOilEstimator.remainingWithRecordedWear(item, s.odometerKm, s.oilExtraWearKm)
            val row = hRow(bottomMargin = 2)
            row.addView(TextView(context).apply {
                text = buildString {
                    append(item.name)
                    if (remKm != null) append(String.format(Locale.US, "  ·  осталось %.0f км", remKm))
                    else if (item.intervalKm != null) append(String.format(Locale.US, "  ·  интервал %.0f км", item.intervalKm))
                    if (item.useAssyst) append(String.format(Locale.US, " (оценка ×%.2f)", s.assystOilFactor))
                    val lastDateMs = item.lastDateMs; val intervalDays = item.intervalDays; if (lastDateMs != null && intervalDays != null) {
                        val remaining = intervalDays - ((System.currentTimeMillis() - lastDateMs) / 86_400_000L).toInt()
                        append(" · ${remaining.coerceAtLeast(0)} дн.")
                    }
                    val lastEngineHours = item.lastEngineHours; val intervalHours = item.intervalHours; if (lastEngineHours != null && intervalHours != null) {
                        append(String.format(Locale.US, " · %.0f ч", (intervalHours - (s.engineHours - lastEngineHours)).coerceAtLeast(0f)))
                    }
                }
                setTextColor(if ((remKm ?: 9999f) < 500f) statusWarn else textPrimary)
                textSize = 14f
                fontFeatureSettings = "tnum"
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(actionButton("Выполнено", compact = true, last = true) { promptServiceDone(item) })
            svcCard.addView(row)
        }
        contentContainer.addView(svcCard)

        s.serviceComparison?.let {
            val comparison = sectionCard("Наблюдения до и после обслуживания")
            comparison.addView(bodyText(it, textSecondary))
            contentContainer.addView(comparison)
        }

        val notesCard = sectionCard("Журнал событий, аномалий и заметок (${s.entries.size})")
        notesCard.addView(actionButton("+ Добавить заметку / расход", compact = true, primary = true, last = true) { promptAddNote() })
        notesCard.addView(actionButton("Метка текущего состояния автомобиля", compact = true, last = true) { service.addEventMarker() })
        s.entries.take(25).forEach { e ->
            notesCard.addView(hairlineDivider())
            notesCard.addView(bodyText(
                "${dateFmt.format(Date(e.timestampMs))} · [${e.category}] ${e.title}" +
                    (e.cost?.let { String.format(Locale.US, " · %.0f ₽", it) } ?: ""),
                if (e.category == "anomaly") statusWarn else textPrimary
            ))
        }
        contentContainer.addView(notesCard)
    }

    // ---- Dialogs ----

    private fun showInteractiveChartDialog(title: String, pts: List<ChartPoint>, unit: String, colorHex: Int) {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = cockpitBackdrop()
            setPadding(36, 26, 36, 24)
        }
        val readout = TextView(context).apply {
            text = if (pts.isEmpty()) "Недостаточно данных с CAN1" else "Проведите пальцем по графику для просмотра точки"
            setTextColor(accent)
            textSize = 16f
            fontFeatureSettings = "tnum"
            setPadding(0, 6, 0, 14)
        }
        val chart = SparklineView(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 340)
            setPoints(pts, unit, colorHex, enableScrub = true) { pt ->
                if (pt != null) {
                    readout.text = String.format(Locale.US, "%s   ·   %.2f%s   %s", pt.label, pt.value, unit, pt.sub)
                }
            }
        }
        box.addView(TextView(context).apply {
            text = title.uppercase(Locale.getDefault())
            setTextColor(textPrimary)
            textSize = 17f
            letterSpacing = 0.08f
        })
        box.addView(readout)
        box.addView(chart)
        val dlg = AlertDialog.Builder(context)
            .setView(box)
            .setPositiveButton("Закрыть", null)
            .create()
        dlg.show()
        dlg.window?.setLayout((context.resources.displayMetrics.widthPixels * 0.86f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun showRouteHistory(cluster: RouteCluster) {
        service.loadRouteHistory(cluster.id) { trips ->
            if (!isVisible()) return@loadRouteHistory
            val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(30, 20, 30, 20); background = cockpitBackdrop() }
            box.addView(bodyText("${cluster.label} · ${trips.size} поездок", accent))
            val timePoints = trips.reversed().map { ChartPoint(it.durationSec / 60f, dateFmt.format(Date(it.startedAtMs)), "${it.distanceKm} км", it.startedAtMs) }
            val fuelPoints = trips.reversed().mapNotNull { trip -> trip.avgL100?.takeIf { trip.calculationVersion >= 2 }?.let { ChartPoint(it, dateFmt.format(Date(trip.startedAtMs)), "${trip.outsideTempAvgC ?: "—"} °C", trip.startedAtMs) } }
            box.addView(actionButton("Сравнить время поездки", last = true) { showInteractiveChartDialog("${cluster.label} · время", timePoints, " мин", accent) })
            box.addView(actionButton("Сравнить расход", last = true) { showInteractiveChartDialog("${cluster.label} · расход", fuelPoints, " л/100", accent) })
            AlertDialog.Builder(context).setView(box).setPositiveButton("Закрыть", null).show()
        }
    }

    private fun showAccelCurveDialog(run: AccelRun) {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = cockpitBackdrop()
            setPadding(36, 26, 36, 24)
        }
        box.addView(TextView(context).apply {
            text = String.format(Locale.US, "ЗАМЕР %s   ·   %.2f с   ·   PEAK %.2f g", run.runType, run.durationMs / 1000f, run.peakG ?: 0f)
            setTextColor(accent)
            textSize = 18f
            letterSpacing = 0.08f
            fontFeatureSettings = "tnum"
        })
        box.addView(TextView(context).apply {
            text = "${dateFmt.format(Date(run.timestampMs))} · ${if (run.wheelSlip) "Обнаружена пробуксовка RWD" else "Без зафиксированной пробуксовки"} · ${if (run.isValid) "Валидный" else "Неполные данные"} · ${if (run.trace.isEmpty()) "Схема отсечек" else "Измеренная скорость"}"
            setTextColor(textSecondary)
            textSize = 13f
            setPadding(0, 4, 0, 12)
        })
        box.addView(AccelCurveView(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 340)
            setRun(run)
        })
        val dlg = AlertDialog.Builder(context)
            .setView(box)
            .setPositiveButton("Закрыть", null)
            .create()
        dlg.show()
        dlg.window?.setLayout((context.resources.displayMetrics.widthPixels * 0.84f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
    }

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

    private fun promptRefuelCorrection(r: RefuelRecord) {
        val input = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(r.litersAdded.toString())
            selectAll()
        }
        val dialog = AlertDialog.Builder(context)
            .setTitle("Уточнить количество топлива")
            .setMessage("Укажите литры по чеку. 0 — ложное срабатывание. История изменения будет сохранена.")
            .setView(input)
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Сохранить", null)
            .create()
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val liters = input.text.toString().toIntOrNull()
            if (liters == null || liters !in 0..72) input.error = "От 0 до 72 л"
            else { service.correctRefuel(r.id, liters); dialog.dismiss() }
        }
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

    private fun hRow(bottomMargin: Int = 12): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            this.bottomMargin = bottomMargin
        }
    }

    private fun kpiCard(
        label: String,
        value: String,
        sub: String,
        valueColor: Int = textPrimary,
        strong: Boolean = false,
        subtle: Boolean = false,
        last: Boolean = false
    ): View {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = if (subtle) {
                GradientDrawable().apply {
                    cornerRadius = 16f
                    setColor(Color.parseColor("#66101112"))
                    setStroke(1, Color.parseColor("#33C5A675"))
                }
            } else {
                glassCardBg(radiusPx = 22f, strokeAlpha = if (strong) 0x7A else 0x4A, strongTop = strong)
            }
            setPadding(22, 13, 22, 13)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (!last) marginEnd = 12
            }
            addView(TextView(context).apply {
                text = label
                setTextColor(accentMuted)
                textSize = 11f
                letterSpacing = 0.11f
            })
            addView(TextView(context).apply {
                text = value
                tag = "$label.value"
                setTextColor(valueColor)
                textSize = 24f
                fontFeatureSettings = "tnum"
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(0, 2, 0, 2)
            })
            addView(TextView(context).apply {
                text = sub
                tag = "$label.sub"
                setTextColor(textMuted)
                textSize = 11f
                maxLines = 2
            })
        }
    }

    private fun sectionCard(title: String, strong: Boolean = false): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = glassCardBg(radiusPx = 24f, strokeAlpha = if (strong) 0x72 else 0x4D, strongTop = strong)
        setPadding(24, 15, 24, 15)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = 12
        }
        if (title.isNotBlank()) {
            addView(TextView(context).apply {
                text = title.uppercase(Locale.getDefault())
                setTextColor(accent)
                textSize = 13f
                letterSpacing = 0.10f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(0, 0, 0, 8)
            })
        }
    }

    private fun bodyText(text: String, color: Int = textPrimary): TextView = TextView(context).apply {
        this.text = text
        setTextColor(color)
        textSize = 14f
        fontFeatureSettings = "tnum"
        setPadding(0, 3, 0, 3)
    }

    private fun actionButton(
        label: String,
        compact: Boolean = false,
        primary: Boolean = false,
        last: Boolean = false,
        onClick: () -> Unit
    ): TextView = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        includeFontPadding = false
        setTextColor(if (primary) Color.parseColor("#F1E4CA") else accent)
        background = glassButtonBg(primary = primary)
        textSize = if (compact) 13f else 14f
        letterSpacing = 0.05f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        isClickable = true
        isFocusable = true
        if (compact) {
            setPadding(22, 10, 22, 10)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                if (!last) marginEnd = 10
                marginStart = 8
                topMargin = 4
                bottomMargin = 2
            }
        } else {
            setPadding(20, 15, 20, 15)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (!last) marginEnd = 12
                topMargin = 4
            }
        }
        setOnClickListener { onClick() }
    }
}
