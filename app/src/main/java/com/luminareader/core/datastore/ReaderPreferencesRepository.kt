package com.luminareader.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.luminareader.core.model.ChineseConversionMode
import com.luminareader.core.model.ComicReadingDirection
import com.luminareader.core.model.OneHandBookOverride
import com.luminareader.core.model.OneHandControllerSettings
import com.luminareader.core.model.OneHandLayoutStyle
import com.luminareader.core.model.OneHandVisibility
import com.luminareader.core.model.PageFlipMode
import com.luminareader.core.model.PaperTextureStyle
import com.luminareader.core.model.ReaderThemeId
import com.luminareader.core.model.ReadingConfig
import com.luminareader.core.model.ScreenOrientationMode
import com.luminareader.core.model.TapZoneCommand
import com.luminareader.core.model.TypographyPreset
import com.luminareader.core.security.SecretCipher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.readerPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "lumina_reader_prefs"
)

enum class ShelfLayoutMode {
    GRID_3_COL,
    MAGAZINE_LIST,
}

enum class ShelfSortMode {
    RECENT_READ,
    PROGRESS,
    ADDED_TIME,
}

enum class AppAppearanceMode(val label: String) {
    SYSTEM("跟随系统"),
    LIGHT("浅色"),
    DARK("深色"),
}

enum class ProceduralCoverStyle(val label: String) {
    MODERN_EDITORIAL("现代排印"),
    CLASSIC_THREAD("古籍线装"),
    MINIMAL_ART("留白艺术"),
}

data class WebDavConfig(
    val serverUrl: String = "https://dav.jianguoyun.com/dav/",
    val username: String = "",
    val password: String = "",
    val remoteFolder: String = "LuminaReader",
    val lastSyncEpochMs: Long = 0L,
    val autoSyncOnExitReader: Boolean = false,
    val autoSyncOnAppStart: Boolean = false,
) {
    val isConfigured: Boolean
        get() = serverUrl.isNotBlank() && username.isNotBlank() && password.isNotBlank()
}

/**
 * 基于 Jetpack DataStore 的排版与阅读配置仓库：
 * - 全局默认排版配置
 * - 单书独立排版配置（按 bookId 独立覆盖，未设置时自动继承全局配置）
 * - 可保存与一键切换的「Aa 排版预设方案」
 */
class ReaderPreferencesRepository(context: Context) {

    private val dataStore = context.applicationContext.readerPreferencesDataStore

    private object Keys {
        val GLOBAL_CONFIG_JSON = stringPreferencesKey("global_reading_config_json")
        val PRESETS_JSON = stringPreferencesKey("typography_presets_json")
        val SHELF_LAYOUT_MODE = stringPreferencesKey("shelf_layout_mode")
        val SHELF_SORT_MODE = stringPreferencesKey("shelf_sort_mode")
        val APP_APPEARANCE_MODE = stringPreferencesKey("app_appearance_mode")
        val LAST_DAY_THEME_ID = stringPreferencesKey("last_day_theme_id")
        val ONE_HAND_GLOBAL_JSON = stringPreferencesKey("one_hand_global_settings_json")
        val WEBDAV_CONFIG_JSON = stringPreferencesKey("webdav_config_json")
        val DAILY_GOAL_MINUTES = intPreferencesKey("daily_goal_minutes")
        val PROCEDURAL_COVER_STYLE = stringPreferencesKey("procedural_cover_style")
        fun bookConfigKey(bookId: Long) = stringPreferencesKey("book_reading_config_$bookId")
        fun oneHandBookOverrideKey(bookId: Long) = stringPreferencesKey("one_hand_book_override_$bookId")
    }

    val globalConfigFlow: Flow<ReadingConfig> = dataStore.data.map { prefs ->
        prefs[Keys.GLOBAL_CONFIG_JSON]?.let(::decodeConfig) ?: ReadingConfig()
    }

    val presetsFlow: Flow<List<TypographyPreset>> = dataStore.data.map { prefs ->
        val raw = prefs[Keys.PRESETS_JSON]
        if (raw.isNullOrBlank()) {
            defaultTypographyPresets()
        } else {
            decodePresets(raw).ifEmpty { defaultTypographyPresets() }
        }
    }

    val shelfLayoutModeFlow: Flow<ShelfLayoutMode> = dataStore.data.map { prefs ->
        prefs[Keys.SHELF_LAYOUT_MODE]
            ?.let { runCatching { ShelfLayoutMode.valueOf(it) }.getOrNull() }
            ?: ShelfLayoutMode.GRID_3_COL
    }

    val shelfSortModeFlow: Flow<ShelfSortMode> = dataStore.data.map { prefs ->
        prefs[Keys.SHELF_SORT_MODE]
            ?.let { runCatching { ShelfSortMode.valueOf(it) }.getOrNull() }
            ?: ShelfSortMode.RECENT_READ
    }

    val appAppearanceModeFlow: Flow<AppAppearanceMode> = dataStore.data.map { prefs ->
        prefs[Keys.APP_APPEARANCE_MODE]
            ?.let { runCatching { AppAppearanceMode.valueOf(it) }.getOrNull() }
            ?: AppAppearanceMode.SYSTEM
    }

    val dailyGoalMinutesFlow: Flow<Int> = dataStore.data.map { prefs ->
        (prefs[Keys.DAILY_GOAL_MINUTES] ?: 30).coerceIn(10, 240)
    }

    suspend fun setDailyGoalMinutes(minutes: Int) {
        dataStore.edit { prefs ->
            prefs[Keys.DAILY_GOAL_MINUTES] = minutes.coerceIn(10, 240)
        }
    }

    val proceduralCoverStyleFlow: Flow<ProceduralCoverStyle> = dataStore.data.map { prefs ->
        prefs[Keys.PROCEDURAL_COVER_STYLE]
            ?.let { runCatching { ProceduralCoverStyle.valueOf(it) }.getOrNull() }
            ?: ProceduralCoverStyle.MODERN_EDITORIAL
    }

    suspend fun setProceduralCoverStyle(style: ProceduralCoverStyle) {
        dataStore.edit { prefs ->
            prefs[Keys.PROCEDURAL_COVER_STYLE] = style.name
        }
    }

    val lastDayThemeIdFlow: Flow<ReaderThemeId> = dataStore.data.map { prefs ->
        prefs[Keys.LAST_DAY_THEME_ID]
            ?.let { runCatching { ReaderThemeId.valueOf(it) }.getOrNull() }
            ?: ReaderThemeId.APPLE_WARM_PAPER
    }

    val globalOneHandSettingsFlow: Flow<OneHandControllerSettings> = dataStore.data.map { prefs ->
        prefs[Keys.ONE_HAND_GLOBAL_JSON]?.let(::decodeOneHandSettings) ?: OneHandControllerSettings()
    }

    val webDavConfigFlow: Flow<WebDavConfig> = dataStore.data.map { prefs ->
        prefs[Keys.WEBDAV_CONFIG_JSON]?.let(::decodeWebDavConfig) ?: WebDavConfig()
    }

    suspend fun saveWebDavConfig(config: WebDavConfig) {
        dataStore.edit { prefs ->
            prefs[Keys.WEBDAV_CONFIG_JSON] = JSONObject().apply {
                put("serverUrl", config.serverUrl.trim())
                put("username", config.username.trim())
                put("password", SecretCipher.encrypt(config.password))
                put("remoteFolder", config.remoteFolder.trim().ifBlank { "LuminaReader" })
                put("lastSyncEpochMs", config.lastSyncEpochMs)
                put("autoSyncOnExitReader", config.autoSyncOnExitReader)
                put("autoSyncOnAppStart", config.autoSyncOnAppStart)
            }.toString()
        }
    }

    /**
     * 观察某本书实际生效的单手模式配置：enabled 与 rightHand 优先取单本覆盖，视觉/坐标/节奏走全局配置。
     */
    fun observeEffectiveOneHandSettings(bookId: Long): Flow<OneHandControllerSettings> = dataStore.data.map { prefs ->
        val global = prefs[Keys.ONE_HAND_GLOBAL_JSON]?.let(::decodeOneHandSettings) ?: OneHandControllerSettings()
        val ov = prefs[Keys.oneHandBookOverrideKey(bookId)]?.let(::decodeOneHandOverride) ?: OneHandBookOverride()
        val effectiveRightHand = ov.rightHand ?: global.rightHand
        global.withRightHand(effectiveRightHand).copy(
            enabled = ov.enabled ?: global.enabled,
        ).normalized()
    }

    fun observeOneHandBookOverride(bookId: Long): Flow<OneHandBookOverride> = dataStore.data.map { prefs ->
        prefs[Keys.oneHandBookOverrideKey(bookId)]?.let(::decodeOneHandOverride) ?: OneHandBookOverride()
    }

    suspend fun updateGlobalOneHandSettings(transform: (OneHandControllerSettings) -> OneHandControllerSettings) {
        dataStore.edit { prefs ->
            val current = prefs[Keys.ONE_HAND_GLOBAL_JSON]?.let(::decodeOneHandSettings) ?: OneHandControllerSettings()
            val updated = transform(current).normalized()
            prefs[Keys.ONE_HAND_GLOBAL_JSON] = encodeOneHandSettings(updated).toString()
        }
    }

    suspend fun updateOneHandBookOverride(
        bookId: Long,
        transform: (OneHandBookOverride) -> OneHandBookOverride,
    ) {
        dataStore.edit { prefs ->
            val key = Keys.oneHandBookOverrideKey(bookId)
            val current = prefs[key]?.let(::decodeOneHandOverride) ?: OneHandBookOverride()
            val updated = transform(current)
            if (!updated.hasAnyOverride) {
                prefs.remove(key)
            } else {
                prefs[key] = encodeOneHandOverride(updated).toString()
            }
        }
    }

    /**
     * 观察某本书实际生效的配置：若该书有独立配置则优先使用，否则自动回退全局配置。
     */
    fun observeEffectiveConfig(bookId: Long): Flow<ReadingConfig> = dataStore.data.map { prefs ->
        val perBookRaw = prefs[Keys.bookConfigKey(bookId)]
        val effectiveRaw = perBookRaw ?: prefs[Keys.GLOBAL_CONFIG_JSON]
        effectiveRaw?.let(::decodeConfig) ?: ReadingConfig()
    }

    fun observeHasPerBookOverride(bookId: Long): Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[Keys.bookConfigKey(bookId)] != null
    }

    suspend fun updateGlobalConfig(transform: (ReadingConfig) -> ReadingConfig) {
        dataStore.edit { prefs ->
            val current = prefs[Keys.GLOBAL_CONFIG_JSON]?.let(::decodeConfig) ?: ReadingConfig()
            val updated = transform(current)
            prefs[Keys.GLOBAL_CONFIG_JSON] = encodeConfig(updated).toString()
        }
    }

    suspend fun saveBookConfig(bookId: Long, config: ReadingConfig) {
        dataStore.edit { prefs ->
            prefs[Keys.bookConfigKey(bookId)] = encodeConfig(config).toString()
        }
    }

    suspend fun clearBookConfig(bookId: Long) {
        dataStore.edit { prefs ->
            prefs.remove(Keys.bookConfigKey(bookId))
        }
    }

    suspend fun savePreset(preset: TypographyPreset) {
        dataStore.edit { prefs ->
            val current = prefs[Keys.PRESETS_JSON]
                ?.let(::decodePresets)
                ?.ifEmpty { defaultTypographyPresets() }
                ?: defaultTypographyPresets()
            val updated = current.filterNot { it.id == preset.id } + preset
            prefs[Keys.PRESETS_JSON] = encodePresets(updated)
        }
    }

    suspend fun deletePreset(presetId: String) {
        dataStore.edit { prefs ->
            val current = prefs[Keys.PRESETS_JSON]
                ?.let(::decodePresets)
                ?.ifEmpty { defaultTypographyPresets() }
                ?: defaultTypographyPresets()
            prefs[Keys.PRESETS_JSON] = encodePresets(current.filterNot { it.id == presetId })
        }
    }

    suspend fun setShelfLayoutMode(mode: ShelfLayoutMode) {
        dataStore.edit { it[Keys.SHELF_LAYOUT_MODE] = mode.name }
    }

    suspend fun setShelfSortMode(mode: ShelfSortMode) {
        dataStore.edit { it[Keys.SHELF_SORT_MODE] = mode.name }
    }

    suspend fun setAppAppearanceMode(mode: AppAppearanceMode) {
        dataStore.edit { it[Keys.APP_APPEARANCE_MODE] = mode.name }
    }

    suspend fun setLastDayThemeId(themeId: ReaderThemeId) {
        dataStore.edit { it[Keys.LAST_DAY_THEME_ID] = themeId.name }
    }

    /**
     * 导出全局阅读排版、预设方案、单手模式与外观偏好快照，供全库 JSON 备份无损迁移。
     */
    suspend fun exportPreferencesSnapshot(): JSONObject {
        val prefs = dataStore.data.first()
        return JSONObject().apply {
            prefs[Keys.GLOBAL_CONFIG_JSON]?.let { put("globalConfigJson", it) }
            prefs[Keys.PRESETS_JSON]?.let { put("presetsJson", it) }
            prefs[Keys.ONE_HAND_GLOBAL_JSON]?.let { put("oneHandGlobalJson", it) }
            prefs[Keys.APP_APPEARANCE_MODE]?.let { put("appAppearanceMode", it) }
            prefs[Keys.SHELF_LAYOUT_MODE]?.let { put("shelfLayoutMode", it) }
            prefs[Keys.SHELF_SORT_MODE]?.let { put("shelfSortMode", it) }
            prefs[Keys.LAST_DAY_THEME_ID]?.let { put("lastDayThemeId", it) }
            prefs[Keys.DAILY_GOAL_MINUTES]?.let { put("dailyGoalMinutes", it) }
            prefs[Keys.PROCEDURAL_COVER_STYLE]?.let { put("proceduralCoverStyle", it) }
        }
    }

    /**
     * 从全库备份安全恢复全局阅读排版、预设与单手配置（逐项校验解码合法性防脏数据破坏）。
     */
    suspend fun importPreferencesSnapshot(snapshot: JSONObject): Boolean {
        var applied = false
        dataStore.edit { prefs ->
            snapshot.optString("globalConfigJson").takeIf { it.isNotBlank() }?.let { raw ->
                val decoded = decodeConfig(raw)
                prefs[Keys.GLOBAL_CONFIG_JSON] = encodeConfig(decoded).toString()
                applied = true
            }
            snapshot.optString("presetsJson").takeIf { it.isNotBlank() }?.let { raw ->
                val decoded = decodePresets(raw)
                if (decoded.isNotEmpty()) {
                    prefs[Keys.PRESETS_JSON] = encodePresets(decoded)
                    applied = true
                }
            }
            snapshot.optString("oneHandGlobalJson").takeIf { it.isNotBlank() }?.let { raw ->
                val decoded = decodeOneHandSettings(raw)
                prefs[Keys.ONE_HAND_GLOBAL_JSON] = encodeOneHandSettings(decoded).toString()
                applied = true
            }
            snapshot.optString("appAppearanceMode").takeIf { it.isNotBlank() }?.let { raw ->
                runCatching { AppAppearanceMode.valueOf(raw) }.getOrNull()?.let {
                    prefs[Keys.APP_APPEARANCE_MODE] = it.name
                    applied = true
                }
            }
            snapshot.optString("shelfLayoutMode").takeIf { it.isNotBlank() }?.let { raw ->
                runCatching { ShelfLayoutMode.valueOf(raw) }.getOrNull()?.let {
                    prefs[Keys.SHELF_LAYOUT_MODE] = it.name
                }
            }
            snapshot.optString("shelfSortMode").takeIf { it.isNotBlank() }?.let { raw ->
                runCatching { ShelfSortMode.valueOf(raw) }.getOrNull()?.let {
                    prefs[Keys.SHELF_SORT_MODE] = it.name
                }
            }
            snapshot.optString("lastDayThemeId").takeIf { it.isNotBlank() }?.let { raw ->
                runCatching { ReaderThemeId.valueOf(raw) }.getOrNull()?.let {
                    prefs[Keys.LAST_DAY_THEME_ID] = it.name
                }
            }
            snapshot.optInt("dailyGoalMinutes", -1).takeIf { it in 10..240 }?.let { goal ->
                prefs[Keys.DAILY_GOAL_MINUTES] = goal
            }
            snapshot.optString("proceduralCoverStyle").takeIf { it.isNotBlank() }?.let { raw ->
                runCatching { ProceduralCoverStyle.valueOf(raw) }.getOrNull()?.let {
                    prefs[Keys.PROCEDURAL_COVER_STYLE] = it.name
                }
            }
        }
        return applied
    }

    companion object {
        fun defaultTypographyPresets(): List<TypographyPreset> = listOf(
            TypographyPreset(
                id = "preset_day_editorial",
                name = "日间精排",
                config = ReadingConfig(
                    themeId = ReaderThemeId.APPLE_WARM_PAPER,
                    fontSizeSp = 18.5f,
                    lineHeightMultiplier = 1.65f,
                    paragraphSpacingDp = 12f,
                    letterSpacingEm = 0.02f,
                    marginStartDp = 22f,
                    marginEndDp = 22f,
                    fontWeight = 400,
                    panguSpacingEnabled = true,
                ),
            ),
            TypographyPreset(
                id = "preset_bedtime_large",
                name = "睡前大字",
                config = ReadingConfig(
                    themeId = ReaderThemeId.SERENE_MIDNIGHT_BLUE,
                    fontSizeSp = 23f,
                    lineHeightMultiplier = 1.85f,
                    paragraphSpacingDp = 16f,
                    letterSpacingEm = 0.03f,
                    marginStartDp = 20f,
                    marginEndDp = 20f,
                    fontWeight = 500,
                    panguSpacingEnabled = true,
                ),
            ),
            TypographyPreset(
                id = "preset_classic_scroll",
                name = "护眼古籍",
                config = ReadingConfig(
                    themeId = ReaderThemeId.KRAFT_PARCHMENT,
                    fontSizeSp = 19.5f,
                    lineHeightMultiplier = 1.75f,
                    paragraphSpacingDp = 14f,
                    letterSpacingEm = 0.04f,
                    marginStartDp = 26f,
                    marginEndDp = 26f,
                    chineseFontId = "builtin_kaiti",
                    latinFontId = "builtin_palatino",
                    fontWeight = 450,
                    panguSpacingEnabled = true,
                ),
            ),
        )

        private fun encodeConfig(config: ReadingConfig): JSONObject = JSONObject().apply {
            put("themeId", config.themeId.name)
            put("followSystemDarkMode", config.followSystemDarkMode)
            put("customBackgroundArgb", config.customBackgroundArgb)
            put("customTextArgb", config.customTextArgb)
            put("customBackgroundImagePath", config.customBackgroundImagePath ?: JSONObject.NULL)
            put("paperTexture", config.paperTexture.name)
            put("warmFilterStrength", config.warmFilterStrength.toDouble())
            put("focusRulerEnabled", config.focusRulerEnabled)
            put("fontSizeSp", config.fontSizeSp.toDouble())
            put("lineHeightMultiplier", config.lineHeightMultiplier.toDouble())
            put("paragraphSpacingDp", config.paragraphSpacingDp.toDouble())
            put("letterSpacingEm", config.letterSpacingEm.toDouble())
            put("marginTopDp", config.marginTopDp.toDouble())
            put("marginBottomDp", config.marginBottomDp.toDouble())
            put("marginStartDp", config.marginStartDp.toDouble())
            put("marginEndDp", config.marginEndDp.toDouble())
            put("firstLineIndentEnabled", config.firstLineIndentEnabled)
            put("twoColumnMode", config.twoColumnMode)
            put("chineseFontId", config.chineseFontId)
            put("latinFontId", config.latinFontId)
            put("fontWeight", config.fontWeight)
            put("textStrokeWidthPx", config.textStrokeWidthPx.toDouble())
            put("panguSpacingEnabled", config.panguSpacingEnabled)
            put("chineseConversionMode", config.chineseConversionMode.name)
            put("pageFlipMode", config.pageFlipMode.name)
            put("tapZoneCommands", config.tapZoneCommands.joinToString(",") { it.name })
            put("volumeKeyTurnPage", config.volumeKeyTurnPage)
            put("showMinimalFooter", config.showMinimalFooter)
            put("keepScreenOn", config.keepScreenOn)
            put("screenOrientation", config.screenOrientation.name)
            put("leftEdgeBrightnessGesture", config.leftEdgeBrightnessGesture)
            put("autoBrightness", config.autoBrightness)
            put("manualBrightness", config.manualBrightness.toDouble())
            put("autoScrollSpeedPxPerSec", config.autoScrollSpeedPxPerSec.toDouble())
            put("ttsSpeechRate", config.ttsSpeechRate.toDouble())
            put("ttsPitch", config.ttsPitch.toDouble())
            put("ttsVoiceName", config.ttsVoiceName)
            put("pdfNightInvert", config.pdfNightInvert)
            put("pdfAutoCropMargin", config.pdfAutoCropMargin)
            put("comicDirection", config.comicDirection.name)
            put("comicDoublePageSpread", config.comicDoublePageSpread)
        }

        private fun decodeConfig(jsonStr: String): ReadingConfig = runCatching {
            decodeConfigObject(JSONObject(jsonStr))
        }.getOrDefault(ReadingConfig())

        private fun decodeConfigObject(obj: JSONObject): ReadingConfig {
            val defaults = ReadingConfig()
            return ReadingConfig(
                themeId = obj.optString("themeId").let {
                    runCatching { ReaderThemeId.valueOf(it) }.getOrDefault(defaults.themeId)
                },
                followSystemDarkMode = obj.optBoolean("followSystemDarkMode", defaults.followSystemDarkMode),
                customBackgroundArgb = obj.optLong("customBackgroundArgb", defaults.customBackgroundArgb),
                customTextArgb = obj.optLong("customTextArgb", defaults.customTextArgb),
                customBackgroundImagePath = if (obj.isNull("customBackgroundImagePath")) null
                else obj.optString("customBackgroundImagePath").takeIf { it.isNotBlank() },
                paperTexture = obj.optString("paperTexture").let {
                    runCatching { PaperTextureStyle.valueOf(it) }.getOrDefault(defaults.paperTexture)
                },
                warmFilterStrength = obj.optDouble("warmFilterStrength", defaults.warmFilterStrength.toDouble()).toFloat(),
                focusRulerEnabled = obj.optBoolean("focusRulerEnabled", defaults.focusRulerEnabled),
                fontSizeSp = obj.optDouble("fontSizeSp", defaults.fontSizeSp.toDouble()).toFloat(),
                lineHeightMultiplier = obj.optDouble("lineHeightMultiplier", defaults.lineHeightMultiplier.toDouble()).toFloat(),
                paragraphSpacingDp = obj.optDouble("paragraphSpacingDp", defaults.paragraphSpacingDp.toDouble()).toFloat(),
                letterSpacingEm = obj.optDouble("letterSpacingEm", defaults.letterSpacingEm.toDouble()).toFloat(),
                marginTopDp = obj.optDouble("marginTopDp", defaults.marginTopDp.toDouble()).toFloat(),
                marginBottomDp = obj.optDouble("marginBottomDp", defaults.marginBottomDp.toDouble()).toFloat(),
                marginStartDp = obj.optDouble("marginStartDp", defaults.marginStartDp.toDouble()).toFloat(),
                marginEndDp = obj.optDouble("marginEndDp", defaults.marginEndDp.toDouble()).toFloat(),
                firstLineIndentEnabled = obj.optBoolean("firstLineIndentEnabled", defaults.firstLineIndentEnabled),
                twoColumnMode = obj.optBoolean("twoColumnMode", defaults.twoColumnMode),
                chineseFontId = obj.optString("chineseFontId", defaults.chineseFontId),
                latinFontId = obj.optString("latinFontId", defaults.latinFontId),
                fontWeight = obj.optInt("fontWeight", defaults.fontWeight),
                textStrokeWidthPx = obj.optDouble("textStrokeWidthPx", defaults.textStrokeWidthPx.toDouble()).toFloat(),
                panguSpacingEnabled = obj.optBoolean("panguSpacingEnabled", defaults.panguSpacingEnabled),
                chineseConversionMode = obj.optString("chineseConversionMode").let {
                    runCatching { ChineseConversionMode.valueOf(it) }.getOrDefault(defaults.chineseConversionMode)
                },
                pageFlipMode = obj.optString("pageFlipMode").let {
                    runCatching { PageFlipMode.valueOf(it) }.getOrDefault(defaults.pageFlipMode)
                },
                tapZoneCommands = obj.optString("tapZoneCommands").takeIf { it.isNotBlank() }
                    ?.split(',')
                    ?.mapNotNull { runCatching { TapZoneCommand.valueOf(it) }.getOrNull() }
                    ?.takeIf { it.size == 9 }
                    ?: defaults.tapZoneCommands,
                volumeKeyTurnPage = obj.optBoolean("volumeKeyTurnPage", defaults.volumeKeyTurnPage),
                showMinimalFooter = obj.optBoolean("showMinimalFooter", defaults.showMinimalFooter),
                keepScreenOn = obj.optBoolean("keepScreenOn", defaults.keepScreenOn),
                screenOrientation = obj.optString("screenOrientation").let {
                    runCatching { ScreenOrientationMode.valueOf(it) }.getOrDefault(defaults.screenOrientation)
                },
                leftEdgeBrightnessGesture = obj.optBoolean("leftEdgeBrightnessGesture", defaults.leftEdgeBrightnessGesture),
                autoBrightness = obj.optBoolean("autoBrightness", defaults.autoBrightness),
                manualBrightness = obj.optDouble("manualBrightness", defaults.manualBrightness.toDouble()).toFloat(),
                autoScrollSpeedPxPerSec = obj.optDouble("autoScrollSpeedPxPerSec", defaults.autoScrollSpeedPxPerSec.toDouble()).toFloat(),
                ttsSpeechRate = obj.optDouble("ttsSpeechRate", defaults.ttsSpeechRate.toDouble()).toFloat(),
                ttsPitch = obj.optDouble("ttsPitch", defaults.ttsPitch.toDouble()).toFloat(),
                ttsVoiceName = obj.optString("ttsVoiceName", defaults.ttsVoiceName),
                pdfNightInvert = obj.optBoolean("pdfNightInvert", defaults.pdfNightInvert),
                pdfAutoCropMargin = obj.optBoolean("pdfAutoCropMargin", defaults.pdfAutoCropMargin),
                comicDirection = obj.optString("comicDirection").let {
                    runCatching { ComicReadingDirection.valueOf(it) }.getOrDefault(defaults.comicDirection)
                },
                comicDoublePageSpread = obj.optBoolean("comicDoublePageSpread", defaults.comicDoublePageSpread),
            )
        }

        private fun encodePresets(presets: List<TypographyPreset>): String {
            val array = JSONArray()
            presets.forEach { preset ->
                array.put(
                    JSONObject().apply {
                        put("id", preset.id)
                        put("name", preset.name)
                        put("config", encodeConfig(preset.config))
                    }
                )
            }
            return array.toString()
        }

        private fun decodePresets(raw: String): List<TypographyPreset> = runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.getJSONObject(i)
                    val id = item.optString("id")
                    val name = item.optString("name")
                    val cfg = item.optJSONObject("config")
                    if (id.isNotBlank() && name.isNotBlank() && cfg != null) {
                        add(TypographyPreset(id = id, name = name, config = decodeConfigObject(cfg)))
                    }
                }
            }
        }.getOrDefault(emptyList())

        private fun encodeOneHandSettings(s: OneHandControllerSettings): JSONObject = JSONObject().apply {
            put("enabled", s.enabled)
            put("rightHand", s.rightHand)
            put("layoutStyle", s.layoutStyle.name)
            put("avoidTextOverlap", s.avoidTextOverlap)
            put("autoFadeIdle", s.autoFadeIdle)
            put("guardPaddingDp", s.guardPaddingDp)
            put("visibility", s.visibility.name)
            put("reversed", s.reversed)
            put("opacity", s.opacity.toDouble())
            put("sizeDp", s.sizeDp)
            put("spacingDp", s.spacingDp)
            put("landscapeX", s.landscapeX.toDouble())
            put("landscapeY", s.landscapeY.toDouble())
            put("portraitX", s.portraitX.toDouble())
            put("portraitY", s.portraitY.toDouble())
            put("holdMs", s.holdMs)
            put("repeatMs", s.repeatMs)
            put("haptics", s.haptics)
        }

        private fun decodeOneHandSettings(raw: String): OneHandControllerSettings = runCatching {
            val o = JSONObject(raw)
            val d = OneHandControllerSettings()
            OneHandControllerSettings(
                enabled = o.optBoolean("enabled", d.enabled),
                rightHand = o.optBoolean("rightHand", d.rightHand),
                layoutStyle = o.optString("layoutStyle").let {
                    runCatching { OneHandLayoutStyle.valueOf(it) }.getOrDefault(d.layoutStyle)
                },
                avoidTextOverlap = o.optBoolean("avoidTextOverlap", d.avoidTextOverlap),
                autoFadeIdle = o.optBoolean("autoFadeIdle", d.autoFadeIdle),
                guardPaddingDp = o.optInt("guardPaddingDp", d.guardPaddingDp),
                visibility = o.optString("visibility").let {
                    runCatching { OneHandVisibility.valueOf(it) }.getOrDefault(d.visibility)
                },
                reversed = o.optBoolean("reversed", d.reversed),
                opacity = o.optDouble("opacity", d.opacity.toDouble()).toFloat(),
                sizeDp = o.optInt("sizeDp", d.sizeDp),
                spacingDp = o.optInt("spacingDp", d.spacingDp),
                landscapeX = o.optDouble("landscapeX", d.landscapeX.toDouble()).toFloat(),
                landscapeY = o.optDouble("landscapeY", d.landscapeY.toDouble()).toFloat(),
                portraitX = o.optDouble("portraitX", d.portraitX.toDouble()).toFloat(),
                portraitY = o.optDouble("portraitY", d.portraitY.toDouble()).toFloat(),
                holdMs = o.optInt("holdMs", d.holdMs),
                repeatMs = o.optInt("repeatMs", d.repeatMs),
                haptics = o.optBoolean("haptics", d.haptics),
            ).normalized()
        }.getOrDefault(OneHandControllerSettings())

        private fun encodeOneHandOverride(ov: OneHandBookOverride): JSONObject = JSONObject().apply {
            put("enabled", ov.enabled ?: JSONObject.NULL)
            put("rightHand", ov.rightHand ?: JSONObject.NULL)
        }

        private fun decodeOneHandOverride(raw: String): OneHandBookOverride = runCatching {
            val o = JSONObject(raw)
            OneHandBookOverride(
                enabled = if (o.isNull("enabled")) null else o.optBoolean("enabled"),
                rightHand = if (o.isNull("rightHand")) null else o.optBoolean("rightHand"),
            )
        }.getOrDefault(OneHandBookOverride())

        private fun decodeWebDavConfig(raw: String): WebDavConfig = runCatching {
            val o = JSONObject(raw)
            val d = WebDavConfig()
            WebDavConfig(
                serverUrl = o.optString("serverUrl", d.serverUrl),
                username = o.optString("username", d.username),
                password = SecretCipher.decrypt(o.optString("password", d.password)),
                remoteFolder = o.optString("remoteFolder", d.remoteFolder).ifBlank { "LuminaReader" },
                lastSyncEpochMs = o.optLong("lastSyncEpochMs", 0L),
                autoSyncOnExitReader = o.optBoolean("autoSyncOnExitReader", false),
                autoSyncOnAppStart = o.optBoolean("autoSyncOnAppStart", false),
            )
        }.getOrDefault(WebDavConfig())
    }
}
