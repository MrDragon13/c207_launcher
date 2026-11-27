package com.c207.drive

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

object AppDrawerCatalog {
    private val LABEL_OVERRIDES = mapOf(
        "com.ivicar.avm" to "Камера 360",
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

    private val HIDDEN_BY_DEFAULT = setOf(
        "com.c207.drive",
        "com.szchoiceway.fatset",
        "com.szchoiceway.apkinstall",
        "com.szchoiceway.logcapture",
        "com.szchoiceway.testtools",
        "com.szchoiceway.updatemcu",
        "com.szchoiceway.transmitbt",
        "com.szchoiceway.navigation"
    )

    fun curate(raw: List<RawAppInfo>, showSystemApps: Boolean): List<CuratedAppEntry> {
        return raw
            .filter { showSystemApps || it.packageName !in HIDDEN_BY_DEFAULT }
            .map { item ->
                CuratedAppEntry(
                    packageName = item.packageName,
                    activityName = item.activityName,
                    displayLabel = LABEL_OVERRIDES[item.packageName] ?: item.rawLabel,
                    category = categorize(item.packageName)
                )
            }
            .sortedBy { it.displayLabel.lowercase() }
    }

    private fun categorize(pkg: String): AppCategory = when {
        pkg in setOf("ru.yandex.yandexnavi", "ru.dublgis.dgismobile", "com.google.android.apps.maps", "com.chartcross.gpstest") -> AppCategory.NAVI
        pkg in setOf("ru.yandex.music", "com.szchoiceway.musicplayer", "com.szchoiceway.videoplayer", "com.zoulou.dab", "com.szchoiceway.ksw_aux") -> AppCategory.MEDIA
        pkg in setOf("com.ivicar.avm", "com.szchoiceway.ksw_fc", "com.szchoiceway.ksw_dashboard", "com.szchoiceway.dsp", "com.szchoiceway.equalizer", "com.szchoiceway.btsuite", "com.zjinnova.zlink", "com.tl.tpms", "com.szchoiceway.ambient", "com.szchoiceway.ksw_dvr", "com.ankai.cardvr", "com.szchoiceway.customerui") -> AppCategory.AUTO
        else -> AppCategory.SYSTEM
    }
}
