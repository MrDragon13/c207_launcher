package com.c207.drive.system

import com.c207.drive.core.model.BuiltInProfiles
import com.c207.drive.core.model.SceneContent
import com.c207.drive.settings.AccentTheme
import com.c207.drive.settings.DriveSettings
import com.c207.drive.settings.SpeedSource
import com.c207.drive.settings.StartupMode
import com.c207.drive.shell.v3.MotionMode
import com.c207.drive.ui.theme.CockpitAppearance
import com.c207.drive.ui.theme.CockpitTheme

/**
 * Pure JSON parse/validate/format helpers for settings backup.
 *
 * Guarantees:
 * - Single-pass typed JSON parser (never re-parses with regex or falls back silently).
 * - Validates schemaVersion, presence of real settings keys, exact JSON value types,
 *   enums, profile IDs, zone orders, package names, and exact bounds (customPrimaryPercent 50..80, vdDpi 240|300).
 * - Preserves schema v3 music placement and drive_80_20 migrations.
 * - Security invariant: NEVER enables wifiAdbAutoStart from an imported file.
 */
object BackupCodec {
    const val MAX_BACKUP_BYTES = 64 * 1024
    const val SUPPORTED_SCHEMA_MIN = 1
    const val SUPPORTED_SCHEMA_MAX = 4
    private const val REMOVED_DRIVE_PRESET = "drive_80_20"

    private val PACKAGE_NAME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")
    private val KNOWN_SCENES = BuiltInProfiles.all().associateBy { it.id }

    private sealed class JsonValue {
        data class Str(val value: String) : JsonValue()
        data class Bool(val value: Boolean) : JsonValue()
        data class IntNum(val value: Int) : JsonValue()
        data object Null : JsonValue()
    }

    fun importStrictFromJson(rawInput: String, fallback: DriveSettings = DriveSettings()): Result<DriveSettings> = runCatching {
        val raw = rawInput.trim()
        require(raw.length in 2..MAX_BACKUP_BYTES) { "Невалидный или слишком большой JSON" }
        require(raw.startsWith("{") && raw.endsWith("}")) { "Некорректный формат JSON" }

        val entries = parseStrictFlatObject(raw)
        require(entries.isNotEmpty()) { "Пустой объект JSON" }

        val schemaVersion = entries["schemaVersion"]?.let { tok ->
            require(tok is JsonValue.IntNum) { "schemaVersion должен быть целым числом" }
            require(tok.value in SUPPORTED_SCHEMA_MIN..SUPPORTED_SCHEMA_MAX) {
                "Неподдерживаемая версия схемы: ${tok.value}"
            }
            tok.value
        }

        val payloadKeys = entries.keys - "schemaVersion"
        require(payloadKeys.isNotEmpty()) { "В файле нет настроек (только schemaVersion)" }

        fun reqBool(key: String): Boolean? {
            val tok = entries[key] ?: return null
            require(tok is JsonValue.Bool) { "$key должен быть boolean" }
            return tok.value
        }

        fun reqInt(key: String): Int? {
            val tok = entries[key] ?: return null
            require(tok is JsonValue.IntNum) { "$key должен быть целым числом" }
            return tok.value
        }

        fun reqString(key: String): String? {
            val tok = entries[key] ?: return null
            require(tok is JsonValue.Str) { "$key должен быть строкой" }
            return tok.value
        }

        fun validatePackage(key: String, value: String) {
            if (value.isNotBlank()) {
                require(PACKAGE_NAME_REGEX.matches(value)) { "Некорректное имя пакета в $key: $value" }
            }
        }

        fun reqEnumName(key: String, allowed: Array<out Enum<*>>): String? {
            val s = reqString(key) ?: return null
            return allowed.firstOrNull { it.name == s }?.name
                ?: error("Неизвестное значение $key: $s")
        }

        val customPrimary = reqInt("customPrimaryPercent")?.also { pct ->
            require(pct in 50..80) { "customPrimaryPercent вне диапазона (50..80): $pct" }
        } ?: fallback.customPrimaryPercent

        val vdDpi = reqInt("vdDpi")?.also { dpi ->
            require(dpi == 240 || dpi == 300) { "vdDpi должен быть 240 или 300: $dpi" }
        } ?: fallback.vdDpi

        val rawActiveProfile = reqString("activeProfileId")
        if (rawActiveProfile != null && rawActiveProfile != REMOVED_DRIVE_PRESET) {
            require(rawActiveProfile in KNOWN_SCENES) { "Неизвестный профиль activeProfileId: $rawActiveProfile" }
        }
        val rawLastSplit = reqString("lastSplitSceneId")
        if (rawLastSplit != null && rawLastSplit != REMOVED_DRIVE_PRESET) {
            require(BuiltInProfiles.isSplitScene(rawLastSplit)) { "Некорректный lastSplitSceneId: $rawLastSplit" }
        }

        val defaultNav = reqString("defaultNavPackage")?.also {
            require(it.isNotBlank()) { "defaultNavPackage не может быть пустым" }
            validatePackage("defaultNavPackage", it)
        } ?: fallback.defaultNavPackage

        val preferredMediaRaw = reqString("preferredMediaPackage")?.also { validatePackage("preferredMediaPackage", it) }

        val migrateMusicPlacement = schemaVersion == 3
        fun migrateMedia(pkg: String?): String? =
            pkg?.takeIf { it.isNotBlank() }?.takeUnless { migrateMusicPlacement && it == "ru.yandex.music" }

        // Validate and parse all scene.* keys strictly
        val sceneKeys = entries.keys.filter { it.startsWith("scene.") }
        val touchedScenes = LinkedHashSet<String>()
        for (k in sceneKeys) {
            val parts = k.split('.')
            require(parts.size == 3) { "Некорректный ключ сцены: $k" }
            val sid = parts[1]
            val field = parts[2]
            require(sid in KNOWN_SCENES || sid == REMOVED_DRIVE_PRESET) { "Неизвестная сцена: $sid" }
            require(field in setOf("nav", "media", "order")) { "Неизвестное поле сцены: $k" }
            touchedScenes += sid
        }

        val parsedScenes = fallback.sceneContents.toMutableMap()
        for (sid in touchedScenes) {
            val navKey = "scene.$sid.nav"
            val mediaKey = "scene.$sid.media"
            val orderKey = "scene.$sid.order"
            val navVal = reqString(navKey)?.also {
                require(it.isNotBlank()) { "$navKey не может быть пустым" }
                validatePackage(navKey, it)
            } ?: continue
            val mediaVal = reqString(mediaKey)?.also { validatePackage(mediaKey, it) }
                ?.takeIf { it.isNotBlank() && it != navVal }
            val orderRaw = reqString(orderKey)
            val order = if (!orderRaw.isNullOrBlank()) {
                val ids = orderRaw.split(',').map(String::trim).filter(String::isNotBlank)
                val expectedProfile = KNOWN_SCENES[sid]
                if (expectedProfile != null) {
                    val expectedIds = expectedProfile.zones.map { it.id }.toSet()
                    require(ids.size == expectedIds.size && ids.toSet() == expectedIds) {
                        "Некорректный порядок зон для $orderKey: $orderRaw"
                    }
                }
                ids
            } else emptyList()

            if (sid != REMOVED_DRIVE_PRESET) {
                parsedScenes[sid] = SceneContent(navVal, migrateMedia(mediaVal), order)
            }
        }

        // Preserve legacy drive_80_20 migration from DriveSettingsCodec
        val customSceneId = BuiltInProfiles.ID_CUSTOM
        val restoreAsCustom = (rawActiveProfile == REMOVED_DRIVE_PRESET || rawLastSplit == REMOVED_DRIVE_PRESET) &&
            rawActiveProfile != customSceneId && customSceneId !in parsedScenes && customPrimary == 70
        val replacement = if (restoreAsCustom) customSceneId else BuiltInProfiles.ID_CITY_70_30
        if (restoreAsCustom) {
            val legacyNav = reqString("scene.$REMOVED_DRIVE_PRESET.nav")?.takeIf { it.isNotBlank() } ?: defaultNav
            parsedScenes[customSceneId] = SceneContent(legacyNav, null)
        }

        val resolvedActiveProfile = when (rawActiveProfile) {
            null -> fallback.activeProfileId
            REMOVED_DRIVE_PRESET -> replacement
            else -> rawActiveProfile
        }
        val resolvedLastSplit = when (rawLastSplit) {
            null -> fallback.lastSplitSceneId
            REMOVED_DRIVE_PRESET -> replacement
            else -> rawLastSplit
        }.takeIf(BuiltInProfiles::isSplitScene)
            ?: resolvedActiveProfile.takeIf(BuiltInProfiles::isSplitScene)
            ?: fallback.lastSplitSceneId

        val activeZonesRaw = reqString("activeZoneApps")
        val activeZones = if (activeZonesRaw != null) {
            activeZonesRaw.split(',').map(String::trim).filter(String::isNotBlank).onEach { zid ->
                require(zid in setOf("nav", "media", "vehicle")) { "Неизвестная активная зона: $zid" }
            }.toSet()
        } else fallback.activeZoneApps

        val fullMusicLegacy = reqBool("fullMusicInZone") ?: fallback.fullMusicInZone
        val showFuelLiters = reqBool("showFuelLiters") ?: fallback.showFuelLiters

        DriveSettings(
            startupMode = reqEnumName("startupMode", StartupMode.values())?.let(StartupMode::valueOf) ?: fallback.startupMode,
            defaultNavPackage = defaultNav,
            accentTheme = reqEnumName("accentTheme", AccentTheme.values())?.let(AccentTheme::valueOf) ?: fallback.accentTheme,
            speedSource = reqEnumName("speedSource", SpeedSource.values())?.let(SpeedSource::valueOf) ?: fallback.speedSource,
            autoRestoreAfterAcc = reqBool("autoRestoreAfterAcc") ?: fallback.autoRestoreAfterAcc,
            autoRestoreAfter360 = reqBool("autoRestoreAfter360") ?: fallback.autoRestoreAfter360,
            showSystemApps = reqBool("showSystemApps") ?: fallback.showSystemApps,
            activeProfileId = resolvedActiveProfile,
            fullMusicInZone = !migrateMusicPlacement && fullMusicLegacy,
            customPrimaryPercent = if (restoreAsCustom) 80 else customPrimary,
            hideStatusBar = reqBool("hideStatusBar") ?: fallback.hideStatusBar,
            lastSplitSceneId = resolvedLastSplit,
            preferredMediaPackage = if (entries.containsKey("preferredMediaPackage")) {
                migrateMedia(preferredMediaRaw)
            } else {
                fallback.preferredMediaPackage
            },
            sceneContents = parsedScenes,
            motionMode = reqEnumName("motionMode", MotionMode.values())?.let(MotionMode::valueOf) ?: fallback.motionMode,
            cockpitTheme = reqEnumName("cockpitTheme", CockpitTheme.values())?.let(CockpitTheme::valueOf) ?: fallback.cockpitTheme,
            cockpitAppearance = reqEnumName("cockpitAppearance", CockpitAppearance.values())?.let(CockpitAppearance::valueOf) ?: fallback.cockpitAppearance,
            musicArtworkBackground = reqBool("musicArtworkBackground") ?: fallback.musicArtworkBackground,
            musicArtworkBlur = if (entries.containsKey("musicArtworkBlur")) reqBool("musicArtworkBlur") else fallback.musicArtworkBlur,
            musicArtworkCenter = if (entries.containsKey("musicArtworkCenter")) reqBool("musicArtworkCenter") else fallback.musicArtworkCenter,
            musicBackgroundTexture = reqBool("musicBackgroundTexture") ?: fallback.musicBackgroundTexture,
            musicAutostart = reqBool("musicAutostart") ?: fallback.musicAutostart,
            activeZoneApps = activeZones,
            vdDpi = vdDpi,
            clockShowsSpeed = reqBool("clockShowsSpeed") ?: fallback.clockShowsSpeed,
            // Security invariant: never enable remote debugging from an imported backup.
            wifiAdbAutoStart = false,
            preferredWifiAutoConnect = reqBool("preferredWifiAutoConnect") ?: fallback.preferredWifiAutoConnect,
            catalogSort = reqEnumName("catalogSort", com.c207.drive.catalog.AppSort.values())?.let(com.c207.drive.catalog.AppSort::valueOf) ?: fallback.catalogSort,
            fullCatalogTab = reqEnumName("fullCatalogTab", com.c207.drive.settings.FullCatalogTab.values())?.let(com.c207.drive.settings.FullCatalogTab::valueOf) ?: fallback.fullCatalogTab,
            favoritePackages = reqString("favoritePackages")?.split(',')?.filter(String::isNotBlank)?.distinct()?.also { packages -> packages.forEach { validatePackage("favoritePackages", it) } } ?: fallback.favoritePackages,
            thirdPartyMediaBroadcast = reqBool("thirdPartyMediaBroadcast") ?: fallback.thirdPartyMediaBroadcast,
            artworkTransitionMs = reqInt("artworkTransitionMs")?.also { ms ->
                require(ms in 500..5000) { "artworkTransitionMs вне диапазона (500..5000): $ms" }
            } ?: fallback.artworkTransitionMs,
            showSteeringArtwork = reqBool("showSteeringArtwork") ?: fallback.showSteeringArtwork,
            steeringThresholdDeg = reqInt("steeringThresholdDeg")?.also { require(it in 5..60) }
                ?: fallback.steeringThresholdDeg,
            blinkerHalfPeriodMs = reqInt("blinkerHalfPeriodMs")?.also { require(it in 150..1000) }
                ?: fallback.blinkerHalfPeriodMs,
            windowSmartLogic = reqBool("windowSmartLogic") ?: fallback.windowSmartLogic,
            debugHttpEnabled = reqBool("debugHttpEnabled") ?: fallback.debugHttpEnabled,
            showFuelLiters = showFuelLiters,
        ).also {
            // Still touch explicit wifiAdbAutoStart key so wrong type like "true" is rejected.
            reqBool("wifiAdbAutoStart")
        }
    }

    private fun parseStrictFlatObject(raw: String): Map<String, JsonValue> {
        val result = LinkedHashMap<String, JsonValue>()
        var i = 1
        val end = raw.length - 1
        fun skipWs() {
            while (i < end && raw[i].isWhitespace()) i++
        }
        fun readQuotedString(): String {
            require(i < end && raw[i] == '"') { "Ожидалась строка в позиции $i" }
            i++
            val sb = StringBuilder()
            while (i < end) {
                val ch = raw[i++]
                if (ch == '\\') {
                    require(i < end) { "Незавершённая escape-последовательность" }
                    val esc = raw[i++]
                    when (esc) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        else -> error("Неизвестная escape-последовательность \\$esc")
                    }
                } else if (ch == '"') {
                    return sb.toString()
                } else {
                    sb.append(ch)
                }
            }
            error("Незакрытая строка JSON")
        }

        skipWs()
        if (i == end) return result
        while (true) {
            skipWs()
            val key = readQuotedString()
            require(key !in result) { "Дубликат ключа JSON: $key" }
            skipWs()
            require(i < end && raw[i] == ':') { "Ожидался ':' после ключа $key" }
            i++
            skipWs()
            val value: JsonValue = when {
                i < end && raw[i] == '"' -> JsonValue.Str(readQuotedString())
                raw.startsWith("true", i) -> { i += 4; JsonValue.Bool(true) }
                raw.startsWith("false", i) -> { i += 5; JsonValue.Bool(false) }
                raw.startsWith("null", i) -> { i += 4; JsonValue.Null }
                i < end && (raw[i].isDigit() || raw[i] == '-') -> {
                    val start = i
                    if (raw[i] == '-') i++
                    require(i < end && raw[i].isDigit()) { "Некорректное число в позиции $start" }
                    while (i < end && raw[i].isDigit()) i++
                    require(i == end || raw[i] != '.') { "Дробное число не поддерживается для ключа $key" }
                    val num = raw.substring(start, i).toIntOrNull()
                        ?: error("Число вне диапазона Int для ключа $key")
                    JsonValue.IntNum(num)
                }
                else -> error("Некорректное значение JSON для ключа $key в позиции $i")
            }
            result[key] = value
            skipWs()
            if (i == end) return result
            require(raw[i] == ',') { "Ожидалась ',' или '}' в позиции $i" }
            i++
            skipWs()
            require(i < end) { "Висячая запятая в JSON" }
        }
    }
}
