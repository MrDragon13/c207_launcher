package com.c207.drive.journal

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Immutable historical service & ownership log for Mercedes-Benz E 300 Coupé
 * (C207, `207.355`, VIN `WDD…237426`), imported from the owner's spreadsheet
 * (`2020-09-15` at `70 510 km` through `2025-08-21` at `113 319 km`).
 *
 * Seeded **at most once** when `journal_entries` is empty. Subsequent app updates,
 * user edits, and backup restores are never overwritten; the only post-seed write is
 * the targeted [oilDateRepairs] fix for devices seeded before the real oil dates were known
 * (it touches only rows that still match the legacy seed byte-for-byte).
 */
object OwnerHistorySeed {
    const val SEED_KV_KEY = "owner_history_seeded_v1"

    /** Masked VIN for diagnostics/UI (`WDD…` + last 6); the full VIN is never stored or logged. */
    const val VIN_MASK = "WDD…237426"

    /** SHA-256 (lowercase hex) of the full VIN; used only for silent `0x0204` cross-check. */
    const val VIN_SHA256 = "6a2e018a38fca5da44f875780f2fa9835b5773fa36d0bfcdd05cceee27c1d741"

    data class SeedEntry(
        val dateIso: String,
        val odometerKm: Float,
        val category: String, // "purchase" | "service" | "cost" | "note"
        val title: String,
        val cost: Float?,
        val details: String? = null
    )

    /** Exact default service-item name updated with the latest real oil service. */
    const val OIL_SERVICE_ITEM_NAME = "Моторное масло и фильтр"

    data class SeedServiceUpdate(
        val serviceItemName: String,
        val dateIso: String,
        val odometerKm: Float
    )

    fun parseDateMs(dateIso: String): Long {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Europe/Moscow")
        }
        return (fmt.parse(dateIso)?.time ?: 0L) + 12L * 3_600_000L
    }

    val entries: List<SeedEntry> = listOf(
        SeedEntry("2020-09-15", 70510f, "purchase", "Покупка", 1380000f, "Хабаровск, детка)"),
        SeedEntry("2020-09-16", 70510f, "purchase", "Прочие расходы", 120000f, "Перелет, проживание, автовоз, страховка, номера, дорога и т.п."),
        SeedEntry("2020-10-01", 70800f, "service", "Замена масла ДВС", 4390f, "Перед дорогой мск-лип, 700р работа, 3020 масло, фильтр 530 и пробка 140"),
        SeedEntry("2020-10-11", 71400f, "service", "Воздушные фильтра", 2130f, "Салонный и двигателя"),
        SeedEntry("2020-10-11", 71400f, "service", "Замена тормозухи", 1278f, "3,5л - тормозухи много не бывает =)"),
        SeedEntry("2020-10-12", 71420f, "service", "Крышка двигателя пластик", 3000f, "Передняя крышка, хз где ее прошлые владелецы пролюбили"),
        SeedEntry("2020-10-13", 71450f, "cost", "Щетки стеклоочистителя", 2230f, "орига"),
        SeedEntry("2020-10-13", 71450f, "cost", "Преды", 140f, "в багажник кинуть, на всякий случай"),
        SeedEntry("2020-10-13", 71450f, "cost", "манометр", 1220f, "подкачка колес"),
        SeedEntry("2020-10-13", 71450f, "cost", "Компрессор", 2460f, "подкачка колес"),
        SeedEntry("2020-10-13", 71450f, "cost", "ОпенПорт", 2071f, "плюс распиновыватель и контролька"),
        SeedEntry("2020-10-13", 71450f, "cost", "Коврики эво", 2500f),
        SeedEntry("2020-10-13", 71450f, "service", "Подтянуть конусный подшипник", 600f, "с 2х сторон спереди"),
        SeedEntry("2020-10-13", 71450f, "cost", "Очиститель кожи от мерса", 870f),
        SeedEntry("2020-10-22", 71600f, "service", "Замена свечей", 6230f, "2000 работа"),
        SeedEntry("2020-10-27", 71750f, "service", "Замена масла АКПП", 17610f, "ебанный пздц"),
        SeedEntry("2020-10-27", 71750f, "cost", "Омывашка", 390f, "зимняя"),
        SeedEntry("2020-10-27", 71750f, "cost", "Сопутка", 500f, "смазка, тряпки"),
        SeedEntry("2021-02-05", 74000f, "service", "Замена резины перед лево", 5500f, "Уебал колесо, долбоеб( 500р работа"),
        SeedEntry("2021-02-06", 74030f, "service", "Сход-развал 3д", 2500f, "в мишлен, руль криво поставили уроды"),
        SeedEntry("2021-03-13", 75750f, "service", "Обновление ПО", 5000f, "Акпп, есп, рейка, топливный насос, колижн ассист"),
        SeedEntry("2021-03-14", 75765f, "note", "Кодирование через ведиамо", 0f, "эко режим, топливо в литрах, агилити"),
        SeedEntry("2021-04-04", 76300f, "service", "Смазка люка", 1898f, "панорама чистка + ориг.смазка мерса, диллер"),
        SeedEntry("2021-04-10", 76950f, "service", "Прошивка от e350", 15866f, "Лаборатория скорости, без тюнинга + дорога в МСК и обратно (4к на бензин в уме)"),
        SeedEntry("2021-04-11", 77411f, "service", "Шины Continental PremiumContact 6", 39929f, "Мосавтошина + доставка"),
        SeedEntry("2021-04-11", 77411f, "service", "Прокатка всех дисков", 4400f, "У аргонщика ютубера)"),
        SeedEntry("2021-04-11", 77411f, "service", "Переобувка на лето", 2000f),
        SeedEntry("2021-04-13", 77475f, "service", "Тормоза в круг (диски+колодки), задние амморты, замена масла ДВС, подтянуть ступичные подшипники спереди", 62990f, "Тормоза и амморты оригинал, работа 8000"),
        SeedEntry("2021-04-15", 77550f, "cost", "Транспондер", 1200f),
        SeedEntry("2021-04-25", 77777f, "cost", "Химчистка детейлинг теврдый воск", 11000f, "бумеранг детейлинг химчистка 5к мойка 3к воск 3к"),
        SeedEntry("2021-04-25", 77850f, "service", "Сход-развал 3д", 4500f, "Дилер 3к сход 1,5к диагностика подвески"),
        SeedEntry("2021-04-25", 77904f, "service", "Развальный болт справа", 2250f, "Дилер 1к работа"),
        SeedEntry("2021-05-29", 79000f, "service", "Замена лобового", 26121f, "Воронеж, автотрейд, пилкингтон, оригинал  (1к на бензин в уме)"),
        SeedEntry("2021-06-03", 79100f, "service", "Сброс адаптаций эура", 500f, "диллер"),
        SeedEntry("2021-06-05", 79200f, "cost", "Шумка полки", 1700f),
        SeedEntry("2021-07-14", 81692f, "service", "Мойка радиаторов", 8813f, "в Руле, со снятием радиков и полной заменой антифриза(hepu p999)"),
        SeedEntry("2021-07-16", 81720f, "service", "Промывка системы охлаждения", 0f, "Залили не тот антифриз, поменяли по гарантии + промыли все"),
        SeedEntry("2021-08-15", 83000f, "cost", "3х фазная мойка + кондер кожи", 2500f),
        SeedEntry("2021-08-29", 83500f, "cost", "Паркинг", 4300f),
        SeedEntry("2021-09-20", 83700f, "cost", "Страховка", 10682f),
        SeedEntry("2021-09-28", 83908f, "service", "Бампер", 5375f, "Регулировка зазоров, диллер + автоспа ремонт бампера"),
        SeedEntry("2021-10-12", 84000f, "cost", "Уход за кожей", 2100f),
        SeedEntry("2021-10-31", 84605f, "service", "Масло ДВС", 4340f, "Лукой Mann замена"),
        SeedEntry("2021-10-31", 84605f, "service", "Переобувка на зиму", 2000f),
        SeedEntry("2021-11-04", 84650f, "service", "Замена воздушного фильтра салонный", 1180f, "Mann"),
        SeedEntry("2021-11-04", 84650f, "service", "Замена воздушного фильтра ДВС", 1310f, "Mann угольный + фильтр с али перед вентилятором"),
        SeedEntry("2021-12-24", 85801f, "service", "Замена обводных роликов, натяжного ролика и ремня генератор", 8310f, "Gates"),
        SeedEntry("2022-04-10", 88500f, "cost", "Бегающие поворотники в зеркала и проекция в двери", 8000f),
        SeedEntry("2022-04-17", 88700f, "service", "Переобувка на лето", 1700f),
        SeedEntry("2022-04-23", 88958f, "service", "Масло ДВС", 5308f, "Лукой Mann замена"),
        SeedEntry("2022-07-01", 90245f, "cost", "Уход за кожей", 2100f),
        SeedEntry("2022-08-02", 91535f, "service", "Подкрас сколов, косметический ремонт по кузову", 35000f),
        SeedEntry("2022-08-29", 92145f, "cost", "Полировка и керамика", 26000f),
        SeedEntry("2022-10-29", 95250f, "service", "Переобувка на зиму", 3100f),
        SeedEntry("2022-11-17", 95938f, "service", "Масло ДВС", 4919f, "Лукой Mann замена"),
        SeedEntry("2022-11-17", 95938f, "service", "Передняя камера замена", 6800f, "Из за пескоструя ничего не видно было, плюс микротрещины"),
        SeedEntry("2022-11-17", 95938f, "service", "Замена воздушного фильтра салонный", 200f, "Фильтр с али перед вентилятором"),
        SeedEntry("2023-01-22", 97949f, "service", "Патрубок на радиатор", 12400f, "Патрубок оригинал, плюс работа плюс антифриз хепу"),
        SeedEntry("2023-03-02", 99012f, "service", "Ремонт прокола колеса", 500f),
        SeedEntry("2023-04-16", 99451f, "service", "Переобувка на лето", 3600f),
        SeedEntry("2023-05-05", 99679f, "service", "Замена масла", 5000f),
        SeedEntry("2023-05-05", 99679f, "service", "Замена воздушного фильтра ДВС", 3000f, "Mann"),
        SeedEntry("2023-11-29", 103843f, "service", "Замена масла ДВС", null),
        SeedEntry("2024-06-21", 106894f, "service", "Замена масла ДВС", null),
        SeedEntry("2025-08-21", 113319f, "service", "Замена масла ДВС", null)
    )

    val serviceUpdates: List<SeedServiceUpdate> = listOf(
        SeedServiceUpdate("Моторное масло и фильтр", "2025-08-21", 113319f),
        SeedServiceUpdate("Воздушный и салонный фильтры", "2023-05-05", 99679f),
        SeedServiceUpdate("Тормозная жидкость", "2020-10-11", 71400f),
        SeedServiceUpdate("Свечи зажигания (M276)", "2020-10-22", 71600f),
        SeedServiceUpdate("Сезонный шиномонтаж", "2023-04-16", 99451f),
        SeedServiceUpdate("Страховка (ОСАГО / КАСКО)", "2021-09-20", 83700f)
    )

    /**
     * KV flag: the legacy-seed oil-date repair has run (idempotent, never repeats).
     */
    const val OIL_DATES_REPAIR_KV_KEY = "owner_history_oil_dates_v2"

    /** Note written by the original seed for the three oil changes without a known date. */
    const val LEGACY_OIL_DETAILS = "Дата не указана — добавлено по пробегу"

    data class OilDateRepair(
        val odometerKm: Float,
        val legacyTimestampMs: Long,
        val actualTimestampMs: Long
    )

    private fun legacyUndatedTimestampMs(dayOffset: Long): Long =
        parseDateMs("2023-05-05") + dayOffset * 86_400_000L

    /**
     * Old seed (builds up to `73589c6`) wrote these three entries at synthetic timestamps
     * `2023-05-05 + 1/2/3 days` (`06/07/08.05.2023`) with [LEGACY_OIL_DETAILS] and no cost.
     * Devices seeded with the corrected dates never match these values.
     */
    val oilDateRepairs: List<OilDateRepair> = listOf(
        OilDateRepair(103843f, legacyUndatedTimestampMs(1), parseDateMs("2023-11-29")),
        OilDateRepair(106894f, legacyUndatedTimestampMs(2), parseDateMs("2024-06-21")),
        OilDateRepair(113319f, legacyUndatedTimestampMs(3), parseDateMs("2025-08-21"))
    )

    /**
     * Returns the date fix only when [entry] is an untouched legacy-seed oil row.
     * Any owner edit (date, cost, note, title, odometer, code/category) makes it non-matching.
     */
    fun legacyOilRepairFor(entry: JournalEntry): OilDateRepair? {
        if (entry.code != "HISTORY_IMPORT" || entry.category != "service") return null
        if (entry.title != "Замена масла ДВС" || entry.details != LEGACY_OIL_DETAILS) return null
        if (entry.cost != null) return null
        val odo = entry.odometerKm ?: return null
        return oilDateRepairs.firstOrNull { it.odometerKm == odo && it.legacyTimestampMs == entry.timestampMs }
    }

    /**
     * Old seed left "Моторное масло и фильтр" with `lastDateMs = null` and `lastOdoKm = 113319`.
     * Returns the real date only when the item is still in exactly that untouched state.
     */
    fun legacyOilServiceItemDateMs(item: ServiceItem): Long? {
        if (item.name != OIL_SERVICE_ITEM_NAME) return null
        if (item.lastDateMs != null || item.lastOdoKm != 113319f) return null
        val upd = serviceUpdates.firstOrNull { it.serviceItemName == OIL_SERVICE_ITEM_NAME } ?: return null
        return parseDateMs(upd.dateIso)
    }

    val extraServices: List<ServiceItem> = listOf(
        ServiceItem(
            name = "Масло АКПП (7G-Tronic)",
            category = "other",
            lastDateMs = parseDateMs("2020-10-27"),
            lastOdoKm = 71750f,
            intervalKm = 60000f,
            intervalDays = 1825
        ),
        ServiceItem(
            name = "Ремень и ролики генератора",
            category = "other",
            lastDateMs = parseDateMs("2021-12-24"),
            lastOdoKm = 85801f,
            intervalKm = 60000f,
            intervalDays = 1825
        )
    )

    fun toJournalEntries(): List<JournalEntry> =
        entries.map { e ->
            JournalEntry(
                timestampMs = parseDateMs(e.dateIso),
                odometerKm = e.odometerKm,
                category = e.category,
                code = "HISTORY_IMPORT",
                title = e.title,
                details = e.details,
                cost = e.cost?.takeIf { it > 0f }
            )
        }
}
