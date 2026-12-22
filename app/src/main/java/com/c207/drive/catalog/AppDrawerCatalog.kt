package com.c207.drive.catalog

import com.c207.drive.core.model.WorkspaceProfile
import com.c207.drive.shell.v3.Destination

enum class AppCategory(val titleRu: String) {
    ALL("Все"),
    AUTO("Авто"),
    NAVI("Навигация"),
    MEDIA("Медиа"),
    SYSTEM("Система")
}

data class RawAppInfo(val packageName: String, val activityName: String, val rawLabel: String)

data class CuratedAppEntry(
    val packageName: String,
    val activityName: String,
    val displayLabel: String,
    val category: AppCategory
)

enum class AppSort { ALPHABET, RECENT, FREQUENT }

object AppDrawerCatalog {
    fun sortApps(apps: List<CuratedAppEntry>, sort: AppSort, recent: List<String>, counts: Map<String, Long>, defaults: List<String>): List<CuratedAppEntry> {
        val alphabetical = compareBy<CuratedAppEntry> { it.displayLabel.lowercase() }.thenBy { it.packageName }
        fun order(list: List<String>, item: CuratedAppEntry): Int = list.indexOf(item.packageName).let { if (it < 0) Int.MAX_VALUE else it }
        val comparator = when (sort) {
            AppSort.ALPHABET -> alphabetical
            AppSort.RECENT -> compareBy<CuratedAppEntry> { order(recent, it) }.then(alphabetical)
            AppSort.FREQUENT -> compareByDescending<CuratedAppEntry> { counts[it.packageName] ?: 0L }
                .thenBy { order(defaults, it) }.then(alphabetical)
        }
        return apps.sortedWith(comparator)
    }

    private val LABEL_OVERRIDES = mapOf(
        "com.ivicar.avm" to "Камера ГУ (AVM)",
        "com.szchoiceway.ksw_fc" to "Фронт. камера",
        "com.szchoiceway.ksw_dashboard" to "Приборка",
        "com.szchoiceway.dsp" to "DSP",
        "com.szchoiceway.equalizer" to "Эквалайзер",
        "com.szchoiceway.btsuite" to "Bluetooth",
        "com.zjinnova.zlink" to "ZLink5 / CarPlay",
        "com.tl.tpms" to "TPMS",
        "com.szchoiceway.ambient" to "Подсветка салона",
        "com.szchoiceway.ksw_dvr" to "Регистратор",
        "com.ankai.cardvr" to "Регистратор DVR",
        "com.szchoiceway.customerui" to "Штатный экран",
        "com.szchoiceway.settings" to "Настройки ZXW",
        "com.szchoiceway.musicplayer" to "Штатный плеер",
        "com.szchoiceway.videoplayer" to "Видео",
        "com.zoulou.dab" to "DAB+ Радио",
        "ru.dublgis.dgismobile" to "2ГИС"
    )

    private val EXCLUDED_PACKAGES = setOf(
        "com.c207.drive",
        "com.ivicar.avm",
        "com.szchoiceway.ksw_fc"
    )

    private val HIDDEN_BY_DEFAULT = setOf(
        "com.szchoiceway.fatset",
        "com.szchoiceway.apkinstall",
        "com.szchoiceway.logcapture",
        "com.szchoiceway.testtools",
        "com.szchoiceway.updatemcu",
        "com.szchoiceway.transmitbt",
        "com.szchoiceway.navigation",
        "com.ucloudlink.uservice",
        "com.szchoiceway.carktv",
        "com.szchoiceway.ksw_dvd",
        "com.szchoiceway.ksw_cmmb"
    )

    fun displayLabel(packageName: String, originalLabel: String): String =
        LABEL_OVERRIDES[packageName] ?: originalLabel

    /** Short card captions: readable at a glance and never clipped in the 4-column grid. */
    private val SHORT_LABELS = mapOf(
        "ru.yandex.yandexnavi" to "Навигатор",
        "ru.yandex.music" to "Музыка",
        "ru.dublgis.dgismobile" to "2ГИС",
        "com.google.android.apps.maps" to "Карты",
        "com.google.android.deskclock" to "Часы",
        "com.android.deskclock" to "Часы",
        "com.google.android.calendar" to "Календарь",
        "com.android.calendar" to "Календарь",
        "com.android.messaging" to "Сообщения",
        "com.android.dialer" to "Телефон",
        "com.android.quicksearchbox" to "Поиск",
        "com.android.camera2" to "Камера",
        "com.android.camera" to "Камера",
        "com.google.android.contacts" to "Контакты",
        "com.android.contacts" to "Контакты",
        "com.google.android.documentsui" to "Файлы",
        "com.android.documentsui" to "Файлы",
        "com.google.android.apps.photos" to "Галерея",
        "com.android.gallery3d" to "Галерея",
        "com.android.settings" to "Настройки",
        "com.szchoiceway.customerui" to "Штатный экран",
        "com.zjinnova.zlink" to "ZLink",
        "com.tl.tpms" to "TPMS",
        "com.szchoiceway.dsp" to "DSP"
    )

    fun shortLabel(packageName: String, displayLabel: String): String =
        SHORT_LABELS[packageName] ?: displayLabel

    fun curate(raw: List<RawAppInfo>, showSystemApps: Boolean): List<CuratedAppEntry> {
        return raw
            .filter { it.packageName !in EXCLUDED_PACKAGES && (showSystemApps || it.packageName !in HIDDEN_BY_DEFAULT) }
            .map { item ->
                CuratedAppEntry(
                    packageName = item.packageName,
                    activityName = item.activityName,
                    displayLabel = displayLabel(item.packageName, item.rawLabel),
                    category = categorize(item.packageName)
                )
            }
            .distinctBy { it.packageName }
            .sortedBy { it.displayLabel.lowercase() }
    }

    fun zoneTargets(profile: WorkspaceProfile, maximizedZone: String?, existingZone: String?): List<String> =
        profile.zones.map { it.id }.filter { id ->
            (id == "nav" || id == "media" && profile.supportsMediaApp) &&
                (maximizedZone == null || id == maximizedZone) &&
                (existingZone == null || id == existingZone)
        }

    fun primaryDestination(
        category: AppCategory,
        targets: List<String>,
        activeZone: String,
        preferredZone: String?
    ): Destination = when {
        category == AppCategory.AUTO || targets.isEmpty() -> Destination.Fullscreen
        preferredZone in targets -> Destination.Zone(requireNotNull(preferredZone))
        activeZone in targets && ((category == AppCategory.NAVI && activeZone == "nav") ||
            (category == AppCategory.MEDIA && activeZone == "media")) -> Destination.Zone(activeZone)
        else -> Destination.AskUser
    }

    fun recordRecent(previous: List<String>, packageName: String): List<String> =
        (listOf(packageName) + previous).distinct().take(4)

    fun isOemApp(packageName: String): Boolean =
        categorize(packageName) == AppCategory.AUTO || packageName.startsWith("com.szchoiceway.")

    private fun categorize(pkg: String): AppCategory = when {
        pkg in setOf("ru.yandex.yandexnavi", "ru.dublgis.dgismobile", "com.google.android.apps.maps", "com.chartcross.gpstest") -> AppCategory.NAVI
        pkg in setOf("ru.yandex.music", "com.szchoiceway.musicplayer", "com.szchoiceway.videoplayer", "com.zoulou.dab", "com.szchoiceway.ksw_aux") -> AppCategory.MEDIA
        pkg in setOf("com.ivicar.avm", "com.szchoiceway.ksw_fc", "com.szchoiceway.ksw_dashboard", "com.szchoiceway.dsp", "com.szchoiceway.equalizer", "com.szchoiceway.btsuite", "com.zjinnova.zlink", "com.tl.tpms", "com.szchoiceway.ambient", "com.szchoiceway.ksw_dvr", "com.ankai.cardvr", "com.szchoiceway.customerui") -> AppCategory.AUTO
        else -> AppCategory.SYSTEM
    }
}
