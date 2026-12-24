package com.c207.drive.journal

import com.c207.drive.core.model.CentralLockState
import com.c207.drive.core.model.SignalQuality
import com.c207.drive.core.model.VehicleSignal
import com.c207.drive.core.model.VehicleState
import com.c207.drive.ui.climate.ClimateComposer
import com.c207.drive.vehicle.ClimateState
import java.util.Locale

enum class SignalTone { NEUTRAL, GOOD, WARN }

data class SignalRow(
    val label: String,
    val value: String,
    val detail: String? = null,
    val tone: SignalTone = SignalTone.NEUTRAL
)

data class SignalGroup(
    val title: String,
    val rows: List<SignalRow>,
    val collapsed: Boolean = false
)

/**
 * Human-readable inventory of everything C207Drive tracks from the car.
 * Values are formatted for the driver; raw byte arrays are never shown.
 */
object SignalsTabModel {
    private const val TEMPERATURES = "Температуры"
    private const val CLIMATE = "Климат"
    private const val LIGHTS = "Свет и поворотники"
    private const val DOORS = "Двери, окна, замок"
    private const val ENGINE = "Двигатель и КПП"
    private const val POWER = "Топливо, пробег и электрика"
    private const val PDC = "Парктроник и тормоз"
    private const val BODY = "Кузов и безопасность"
    private const val CANDIDATES = "Кандидаты и наблюдения"
    private const val OTHER = "Прочее"

    private val GROUP_ORDER = listOf(TEMPERATURES, CLIMATE, LIGHTS, DOORS, ENGINE, POWER, PDC, BODY)

    private class Spec(
        val label: String,
        val group: String?,
        val signal: (VehicleState) -> VehicleSignal<*>,
        val unit: String? = null,
        val format: ((Any) -> String)? = null
    )

    private fun dirLabel(code: Int): String = ClimateComposer.dirLabel(code) ?: "код $code"

    private val SPECS: List<Spec> = listOf(
        // --- Температуры ---
        Spec("ОЖ (осн.)", TEMPERATURES, { it.coolantTempC }, "°C"),
        Spec("ОЖ (вторичный)", TEMPERATURES, { it.coolantSecondaryC }, "°C"),
        Spec("Масло", TEMPERATURES, { it.oilTempC }, "°C"),
        Spec("????. 0x355.b1 (?? ???)", TEMPERATURES, { it.gearboxTempC }, "?C"),
        Spec("Улица", TEMPERATURES, { it.outsideTempC }, "°C"),

        // --- Климат ---
        Spec("Направление вод.", CLIMATE, { it.climateDirCode }, format = { dirLabel(it as Int) }),
        Spec("Направление пасс.", CLIMATE, { it.climatePassengerDirCode }, format = { dirLabel(it as Int) }),
        Spec("AUTO (CAN)", CLIMATE, { it.climateAutoCan1 }),
        Spec("Вентилятор AUTO", CLIMATE, { it.climateFanAutoCan1 }),
        Spec("Вентилятор", CLIMATE, { it.climateFanLevelCan1 }),
        Spec("Зона раздельно", CLIMATE, { it.climateZoneSplit }),
        Spec("MAX обдув", CLIMATE, { it.frontDefrost }),
        Spec("Обогрев стекла", CLIMATE, { it.rearDefrost }),
        Spec("Подогрев вод.", CLIMATE, { it.driverSeatHeat }),
        Spec("Обдув вод.", CLIMATE, { it.driverSeatVent }),
        Spec("Подогрев пасс.", CLIMATE, { it.passengerSeatHeat }),
        Spec("Обдув пасс.", CLIMATE, { it.passengerSeatVent }),
        Spec("Климат вод.", CLIMATE, { it.climateTempDriverC }, "°C"),
        Spec("Климат пасс.", CLIMATE, { it.climateTempPassengerC }, "°C"),
        Spec("Заводской климат", CLIMATE, { it.climate }),

        // --- Свет и поворотники ---
        Spec("Габариты", LIGHTS, { it.lights }),
        Spec("Ближний", LIGHTS, { it.lowBeam }),
        Spec("Дальний", LIGHTS, { it.highBeam }),
        Spec("Автодальний", LIGHTS, { it.autoHighBeam }),
        Spec("Поворот лев.", LIGHTS, { it.leftTurn }),
        Spec("Поворот прав.", LIGHTS, { it.rightTurn }),
        Spec("ПТФ перед", LIGHTS, { it.frontFog }),
        Spec("ПТФ зад", LIGHTS, { it.rearFog }),
        Spec("Габарит Л", LIGHTS, { it.parkingLightLeft }),
        Spec("Габарит П", LIGHTS, { it.parkingLightRight }),
        Spec("Плафон (вкл)", LIGHTS, { it.interiorLightOn }),
        Spec("Плафон (уровень)", LIGHTS, { it.interiorLightLevel }),

        // --- Двери, окна, замок ---
        Spec("Дверь водителя", DOORS, { it.doorDriver }),
        Spec("Дверь пассажира", DOORS, { it.doorPassenger }),
        Spec("Любая дверь", DOORS, { it.doorAnyOpen }),
        Spec("Багажник", DOORS, { it.trunk }),
        Spec("Капот", DOORS, { it.hood }),
        Spec("Окно вод. перед.", DOORS, { it.windowDriverFront }),
        Spec("Окно вод. зад.", DOORS, { it.windowDriverRear }),
        Spec("Окно пасс. перед.", DOORS, { it.windowPassengerFront }),
        Spec("Окно пасс. зад.", DOORS, { it.windowPassengerRear }),
        Spec("Зеркала сложены", DOORS, { it.mirrorsFolded }),
        Spec("Замок", DOORS, { it.centralLock }),
        Spec("Последнее событие замка", DOORS, { it.lastLockEvent }),

        // --- Двигатель и КПП ---
        Spec("Скорость", ENGINE, { it.speedKmh }, "км/ч"),
        Spec("Обороты", ENGINE, { it.rpm }, "об/мин"),
        Spec("Передача (OEM)", ENGINE, { it.gearLabel }),
        Spec("Передача (CAN1)", ENGINE, { it.gearFromCan1 }),
        Spec("Режим E/S/A/M", ENGINE, { it.driveMode }),
        Spec("Economy", ENGINE, { it.economyMode }),
        Spec("ECO Start/Stop", ENGINE, { it.ecoStartStop }),
        Spec("????? LIM/TEMPO", ENGINE, { it.limActive }, format = { if (it as Boolean) "LIM" else "TEMPO" }),
        Spec("Руль", ENGINE, { it.steeringAngleDeg }, "°"),
        Spec("Газ", ENGINE, { it.gasPedalPercent }, "%"),
        Spec("Зажигание", ENGINE, { it.ignitionState }),

        // --- Топливо и электрика ---
        Spec("АКБ", POWER, { it.batteryVoltage }, "В"),
        Spec("Топливо", POWER, { it.fuelPercent }, "%"),
        Spec("Запас", POWER, { it.rangeKm }, "км"),
        Spec("Одометр", POWER, { it.odometerKm }, "км"),
        Spec("Поездка", POWER, { it.tripDistanceKm }, "км"),
        Spec("Расход", POWER, { it.avgConsumptionL100 }, "л/100"),
        Spec("База расхода", POWER, { it.rangeBasisL100 }, "л/100"),

        // --- Парктроник и тормоз ---
        Spec("PDC выключен", PDC, { it.pdcOff }),
        Spec("Парктр. ПЛ", PDC, { it.pdcFrontLeft }),
        Spec("Парктр. ПП", PDC, { it.pdcFrontRight }),
        Spec("Парктр. ЗЛ", PDC, { it.pdcRearLeft }),
        Spec("Парктр. ЗП", PDC, { it.pdcRearRight }),
        Spec("Педаль тормоза", PDC, { it.brakePedalCan1 }),
        Spec("Стоп-сигналы", PDC, { it.brakeActive }),
        Spec("Только стоп-сигналы", PDC, { it.brakeLightsOnly }),
        Spec("HOLD", PDC, { it.holdActive }),

        // --- Кузов и безопасность ---
        Spec("Ремень вод.", BODY, { it.seatbeltAlert }),
        Spec("Ремень пасс.", BODY, { it.passengerSeatbeltAlert }),
        Spec("Ручник", BODY, { it.parkGear }),
        Spec("Дворники", BODY, { it.wiperStage }),
        Spec("Люк", BODY, { it.sunroofState }),
        Spec("Камера 360°", BODY, { it.camera360Active }),

        // --- Прочее (свёрнуто) ---
        Spec("VIN", null, { it.vinMasked }),
        Spec("VIN совпадает", null, { it.vinMatchesHistory }),
        Spec("Топливо (сырое)", null, { it.rawFuel }),
        Spec("Расход (сырой)", null, { it.rawConsumption })
    )

    fun build(state: VehicleState, candidates: List<SignalRow> = emptyList()): List<SignalGroup> {
        val groups = GROUP_ORDER.map { title ->
            SignalGroup(title, SPECS.filter { it.group == title }.map { row(state, it) })
        }.toMutableList()
        if (candidates.isNotEmpty()) groups += SignalGroup(CANDIDATES, candidates)
        groups += SignalGroup(OTHER, SPECS.filter { it.group == null }.map { row(state, it) })
        // All groups start collapsed on the tab; the header chevron expands them on demand.
        return groups.map { it.copy(collapsed = true) }
    }

    fun signature(groups: List<SignalGroup>): String = groups.joinToString("|") { g ->
        buildString {
            append(g.title)
            append(g.collapsed)
            g.rows.forEach { row ->
                append(';')
                append(row.label)
                append('=')
                append(row.value)
                append('#')
                append(row.detail.orEmpty())
                append('#')
                append(row.tone.name)
            }
        }
    }

    fun needsSignalsRender(previousSignature: String?, nextSignature: String): Boolean =
        previousSignature != nextSignature

    private fun row(state: VehicleState, spec: Spec): SignalRow {
        val signal = spec.signal(state)
        val value = signal.value.takeIf { signal.isUsable() }
        val text = when {
            value == null -> "—"
            spec.format != null -> spec.format.invoke(value)
            value is Boolean -> if (value) "да" else "нет"
            value is CentralLockState -> if (value == CentralLockState.LOCKED) "заперт" else "отперт"
            value is ClimateState -> climateText(value)
            value is Float -> if (value % 1f == 0f) "${value.toInt()}" + unitSuffix(spec) else "%.1f".format(Locale.US, value) + unitSuffix(spec)
            else -> "$value" + unitSuffix(spec)
        }
        val quality = when (signal.quality) {
            SignalQuality.VALID -> null
            SignalQuality.STALE -> "устарело"
            SignalQuality.PROVISIONAL -> "предварительно"
            SignalQuality.UNVERIFIED -> "не подтверждено"
            SignalQuality.UNAVAILABLE -> "нет данных"
        }
        val tone = when {
            spec.group == PDC && value is Int && value >= 5 -> SignalTone.WARN
            signal.quality == SignalQuality.VALID && value != null -> SignalTone.GOOD
            else -> SignalTone.NEUTRAL
        }
        return SignalRow(spec.label, text, listOfNotNull(signal.source, quality).joinToString(" · "), tone)
    }

    private fun unitSuffix(spec: Spec): String = spec.unit?.let { " $it" } ?: ""

    private fun climateText(c: ClimateState): String = listOfNotNull(
        "AUTO".takeIf { c.autoOn == true },
        "A/C".takeIf { c.acOn == true },
        "ECO".takeIf { c.ecoOn == true },
        c.leftTempC?.let { "%.1f°".format(Locale.US, it) }
    ).joinToString(" · ").ifEmpty { "подтверждён" }
}
