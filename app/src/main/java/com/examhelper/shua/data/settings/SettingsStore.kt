package com.examhelper.shua.data.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.examhelper.shua.data.db.StudyMode
import com.examhelper.shua.data.knowledge.GraphSettings
import com.examhelper.shua.data.llm.ReasoningEffort
import com.examhelper.shua.data.model.JsonCodec
import com.examhelper.shua.ui.theme.CustomThemeConfig
import com.examhelper.shua.ui.theme.UiStyle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString

private val Context.dataStore by preferencesDataStore(name = "settings")

/** OCR 引擎选项 */
object OcrEngine {
    const val ML_KIT = "mlkit"      // 轻量，内置无需额外模型
    const val RAPID_OCR = "rapidocr" // 默认：高精度（PP-OCRv5 + 版面分析）
}

data class AppSettings(
    // 默认走 RapidOCR：中文题库基本是扫描件/照片，ML Kit 对双栏与生僻字明显更差
    val ocrEngine: String = OcrEngine.RAPID_OCR,
    /** RapidOCR 页级并行数；默认 1，实验档 2..4。ML Kit 始终单路。 */
    val rapidOcrConcurrency: Int = 1,
    val ocrTier: com.examhelper.shua.data.ocr.OcrTier = com.examhelper.shua.data.ocr.OcrTier.PRECISE,
    val speedModeSeconds: Int = 2,
    val sanShengLiuBu: Boolean = false, // 三省六部模式开关
    val parseConcurrency: Int = 4,      // AI 解析分块并发数
    val fontScale: Float = 1.0f,        // 全局字体缩放
    val uiScale: Float = 1.0f,          // 全局渲染比例缩放（0.80 ~ 1.25）
    /** 震动反馈开关 */
    val hapticEnabled: Boolean = true,
    /** 震动强度：1..5（默认 3） */
    val hapticStrength: Int = 3,
    /** 震动时长：1..5（默认 3） */
    val hapticDuration: Int = 3,
    /** 连对 3/5 题奖励反馈开关（彩花 + 震动 + 进度火苗） */
    val streakRewardEnabled: Boolean = true,
    /** 暗黑护眼（橄榄柔光夜读）模式；null = 跟随系统 */
    val darkMode: Boolean? = null,
    /** 全局 UI 主题风格 */
    val uiStyle: UiStyle = UiStyle.WARM_PAPER,
    /** 是否启用自定义主题配置 */
    val customThemeEnabled: Boolean = false,
    /** 当前编辑/生效的自定义主题 */
    val customTheme: CustomThemeConfig? = null,
    /** 用户保存的自定义主题方案列表 */
    val savedCustomThemes: List<CustomThemeConfig> = emptyList(),
    /** 自定义系统提示词（空 = 默认） */
    val customParsePrompt: String = "",
    val customAnswerPrompt: String = "",
    /**
     * 深度解题 / 补全解析的思考强度。
     *
     * 默认 [ReasoningEffort.LOW] 而不是官方默认的 high：实测 high 会把
     * max_tokens 预算整段吃掉（一次 5613 字的分块，思考烧光 8192 输出预算、
     * 一道题都没解析出来），low 才是「想一点但不至于烧穿」的档。
     *
     * 导入解析**故意不读这个设置**：那是结构化抽取，思考只会白烧钱，
     * 见 [com.examhelper.shua.data.parse.LlmQuestionParser.PARSE_REASONING]。
     */
    val reasoningEffort: ReasoningEffort = ReasoningEffort.LOW,
    val onboarded: Boolean = false,
    /** 是否在底部悬浮导航栏固定显示「知识库」Tab（默认关闭） */
    val showKnowledgeTab: Boolean = true,
    /** 神经图谱外观与物理力度参数 */
    val graphSettings: GraphSettings = GraphSettings(),
    /** 番茄钟默认专注分钟数 */
    val pomodoroFocusMinutes: Int = 25,
    /** 番茄钟默认休息分钟数 */
    val pomodoroBreakMinutes: Int = 5,
    /** 番茄钟增强模式（切出自动拉回/悬浮拦截罩） */
    val pomodoroEnhancedMode: Boolean = false,
    /** 错题本掌握阈值：连续做对 N 遍自动进入「已掌握」（1..5） */
    val wrongMasteryThreshold: Int = 1,
    val autoKillBanks: Set<Long> = emptySet(),
    /** 按题库与做题模式配置的「选项乱序显示」开关（仅影响展示，不改本地库） */
    val optionShuffleModesByBank: Map<Long, Set<StudyMode>> = emptyMap(),
    /** 全局音效开关（做题判分 + 番茄钟） */
    val soundEnabled: Boolean = true,
    /** 全局音效音量（0.1f..1.0f） */
    val soundVolume: Float = 0.75f,
    /** 做题音效风格 ID */
    val studySoundPack: String = "short_bell",
    /** 番茄钟音效风格 ID */
    val pomodoroSoundPack: String = "groove_synth",
    /** 番茄钟增强模式白名单应用包名 */
    val pomodoroWhitelistPackages: Set<String> = emptySet()
) {
    fun isOptionShuffleEnabled(bankId: Long, mode: StudyMode): Boolean =
        optionShuffleModesByBank[bankId]?.contains(mode) == true
}

class SettingsStore(private val context: Context) {
    private object Keys {
        val OCR_ENGINE = stringPreferencesKey("ocr_engine")
        val OCR_TIER = stringPreferencesKey("rapid_ocr_tier")
        val RAPID_OCR_CONCURRENCY = intPreferencesKey("rapid_ocr_concurrency")
        val SPEED_SECONDS = intPreferencesKey("speed_seconds")
        val SAN_SHENG = booleanPreferencesKey("san_sheng_liu_bu")
        val PARSE_CONCURRENCY = intPreferencesKey("parse_concurrency")
        val FONT_SCALE = androidx.datastore.preferences.core.floatPreferencesKey("font_scale")
        val UI_SCALE = androidx.datastore.preferences.core.floatPreferencesKey("ui_scale")
        val HAPTIC_ENABLED = booleanPreferencesKey("haptic_enabled")
        val HAPTIC_STRENGTH = intPreferencesKey("haptic_strength_v2")
        val HAPTIC_DURATION = intPreferencesKey("haptic_duration_v2")
        val STREAK_REWARD_ENABLED = booleanPreferencesKey("streak_reward_enabled")
        val DARK_MODE = stringPreferencesKey("dark_mode") // "system" / "on" / "off"
        val UI_STYLE = stringPreferencesKey("ui_style")
        val CUSTOM_THEME_ENABLED = booleanPreferencesKey("custom_theme_enabled")
        val CUSTOM_THEME_JSON = stringPreferencesKey("custom_theme_json")
        val SAVED_CUSTOM_THEMES_JSON = stringPreferencesKey("saved_custom_themes_json")
        val CUSTOM_PARSE_PROMPT = stringPreferencesKey("custom_parse_prompt")
        val CUSTOM_ANSWER_PROMPT = stringPreferencesKey("custom_answer_prompt")
        val REASONING_EFFORT = stringPreferencesKey("reasoning_effort")
        val ONBOARDED = booleanPreferencesKey("onboarded")
        val SHOW_KNOWLEDGE_TAB = booleanPreferencesKey("show_knowledge_tab")
        val GRAPH_SETTINGS = stringPreferencesKey("graph_settings")
        val POMODORO_FOCUS_MIN = intPreferencesKey("pomodoro_focus_min")
        val POMODORO_BREAK_MIN = intPreferencesKey("pomodoro_break_min")
        val POMODORO_ENHANCED = booleanPreferencesKey("pomodoro_enhanced")
        val WRONG_MASTERY_THRESHOLD = intPreferencesKey("wrong_mastery_threshold")
        val AUTO_KILL_BANKS = stringSetPreferencesKey("auto_kill_banks")
        val OPTION_SHUFFLE_MODES_JSON = stringPreferencesKey("option_shuffle_modes_by_bank")
        val SOUND_ENABLED = booleanPreferencesKey("sound_enabled")
        val SOUND_VOLUME = androidx.datastore.preferences.core.floatPreferencesKey("sound_volume")
        val STUDY_SOUND_PACK = stringPreferencesKey("study_sound_pack")
        val POMODORO_SOUND_PACK = stringPreferencesKey("pomodoro_sound_pack")
        val POMODORO_WHITELIST_JSON = stringPreferencesKey("pomodoro_whitelist_packages")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        AppSettings(
            ocrEngine = p[Keys.OCR_ENGINE] ?: OcrEngine.RAPID_OCR,
            ocrTier = com.examhelper.shua.data.ocr.OcrTier.parse(p[Keys.OCR_TIER]),
            rapidOcrConcurrency = (p[Keys.RAPID_OCR_CONCURRENCY] ?: if (p.asMap().isEmpty()) 0 else 1).coerceIn(0, 4),
            speedModeSeconds = (p[Keys.SPEED_SECONDS] ?: 2).coerceIn(1, 10),
            sanShengLiuBu = p[Keys.SAN_SHENG] ?: false,
            parseConcurrency = (p[Keys.PARSE_CONCURRENCY] ?: 4).coerceIn(1, 8),
            fontScale = (p[Keys.FONT_SCALE] ?: 1.0f).coerceIn(0.8f, 1.5f),
            uiScale = (p[Keys.UI_SCALE] ?: 1.0f).coerceIn(0.8f, 1.25f),
            hapticEnabled = p[Keys.HAPTIC_ENABLED] ?: true,
            hapticStrength = (p[Keys.HAPTIC_STRENGTH] ?: 3).coerceIn(1, 5),
            hapticDuration = (p[Keys.HAPTIC_DURATION] ?: 3).coerceIn(1, 5),
            streakRewardEnabled = p[Keys.STREAK_REWARD_ENABLED] ?: true,
            darkMode = when (p[Keys.DARK_MODE]) {
                "on" -> true
                "off" -> false
                else -> null
            },
            uiStyle = UiStyle.fromId(p[Keys.UI_STYLE]),
            customThemeEnabled = p[Keys.CUSTOM_THEME_ENABLED] ?: false,
            customTheme = p[Keys.CUSTOM_THEME_JSON]?.let { raw ->
                CustomThemeConfig.fromJson(raw).getOrNull()
            },
            savedCustomThemes = p[Keys.SAVED_CUSTOM_THEMES_JSON]?.let { raw ->
                runCatching {
                    JsonCodec.json.decodeFromString<List<CustomThemeConfig>>(raw).map { it.clamped() }
                }.getOrNull()
            }.orEmpty(),
            customParsePrompt = p[Keys.CUSTOM_PARSE_PROMPT] ?: "",
            customAnswerPrompt = p[Keys.CUSTOM_ANSWER_PROMPT] ?: "",
            reasoningEffort = ReasoningEffort.fromName(p[Keys.REASONING_EFFORT]),
            onboarded = p[Keys.ONBOARDED] ?: false,
            showKnowledgeTab = p[Keys.SHOW_KNOWLEDGE_TAB] ?: true,
            graphSettings = p[Keys.GRAPH_SETTINGS]?.let { raw ->
                runCatching { JsonCodec.json.decodeFromString<GraphSettings>(raw).clamped() }.getOrNull()
            } ?: GraphSettings(),
            pomodoroFocusMinutes = (p[Keys.POMODORO_FOCUS_MIN] ?: 25).coerceIn(5, 90),
            pomodoroBreakMinutes = (p[Keys.POMODORO_BREAK_MIN] ?: 5).coerceIn(1, 30),
            pomodoroEnhancedMode = p[Keys.POMODORO_ENHANCED] ?: false,
            wrongMasteryThreshold = (p[Keys.WRONG_MASTERY_THRESHOLD] ?: 1).coerceIn(1, 5),
            autoKillBanks = p[Keys.AUTO_KILL_BANKS].orEmpty().mapNotNull { it.toLongOrNull() }.toSet(),
            optionShuffleModesByBank = p[Keys.OPTION_SHUFFLE_MODES_JSON]?.let { raw ->
                runCatching {
                    JsonCodec.json.decodeFromString<Map<String, List<String>>>(raw)
                        .mapNotNull { (k, vals) ->
                            val bid = k.toLongOrNull() ?: return@mapNotNull null
                            val modes = vals.mapNotNull { m -> runCatching { StudyMode.valueOf(m) }.getOrNull() }.toSet()
                            if (modes.isEmpty()) null else bid to modes
                        }.toMap()
                }.getOrNull()
            }.orEmpty(),
            soundEnabled = p[Keys.SOUND_ENABLED] ?: true,
            soundVolume = (p[Keys.SOUND_VOLUME] ?: 0.75f).coerceIn(0.1f, 1.0f),
            studySoundPack = p[Keys.STUDY_SOUND_PACK] ?: "short_bell",
            pomodoroSoundPack = p[Keys.POMODORO_SOUND_PACK] ?: "groove_synth",
            pomodoroWhitelistPackages = p[Keys.POMODORO_WHITELIST_JSON]?.let { raw ->
                runCatching { JsonCodec.json.decodeFromString<List<String>>(raw).toSet() }.getOrNull()
            }.orEmpty()
        )
    }

    suspend fun setOcrEngine(v: String) = context.dataStore.edit { it[Keys.OCR_ENGINE] = v }
    suspend fun setOcrTier(value: com.examhelper.shua.data.ocr.OcrTier) = context.dataStore.edit { it[Keys.OCR_TIER] = value.name }

    suspend fun setRapidOcrConcurrency(v: Int) =
        context.dataStore.edit { it[Keys.RAPID_OCR_CONCURRENCY] = v.coerceIn(0, 4) }
    suspend fun setSpeedSeconds(v: Int) = context.dataStore.edit { it[Keys.SPEED_SECONDS] = v.coerceIn(1, 10) }
    suspend fun setSanShengLiuBu(v: Boolean) = context.dataStore.edit { it[Keys.SAN_SHENG] = v }
    suspend fun setParseConcurrency(v: Int) = context.dataStore.edit { it[Keys.PARSE_CONCURRENCY] = v.coerceIn(1, 8) }
    suspend fun setFontScale(v: Float) = context.dataStore.edit { it[Keys.FONT_SCALE] = v.coerceIn(0.8f, 1.5f) }
    suspend fun setUiScale(v: Float) = context.dataStore.edit { it[Keys.UI_SCALE] = v.coerceIn(0.8f, 1.25f) }
    suspend fun setHapticEnabled(v: Boolean) = context.dataStore.edit { it[Keys.HAPTIC_ENABLED] = v }
    suspend fun setHapticStrength(v: Int) = context.dataStore.edit { it[Keys.HAPTIC_STRENGTH] = v.coerceIn(1, 5) }
    suspend fun setHapticDuration(v: Int) = context.dataStore.edit { it[Keys.HAPTIC_DURATION] = v.coerceIn(1, 5) }
    suspend fun setStreakRewardEnabled(v: Boolean) = context.dataStore.edit { it[Keys.STREAK_REWARD_ENABLED] = v }
    suspend fun setDarkMode(v: Boolean?) = context.dataStore.edit {
        it[Keys.DARK_MODE] = when (v) {
            true -> "on"
            false -> "off"
            null -> "system"
        }
    }
    suspend fun setUiStyle(v: UiStyle) = context.dataStore.edit { it[Keys.UI_STYLE] = v.id }
    suspend fun setCustomThemeEnabled(v: Boolean) = context.dataStore.edit { it[Keys.CUSTOM_THEME_ENABLED] = v }
    suspend fun setCustomTheme(v: CustomThemeConfig?) = context.dataStore.edit {
        if (v == null) it.remove(Keys.CUSTOM_THEME_JSON)
        else it[Keys.CUSTOM_THEME_JSON] = JsonCodec.json.encodeToString(v.clamped())
    }
    suspend fun saveCustomThemePreset(v: CustomThemeConfig) = context.dataStore.edit { prefs ->
        val clamped = v.clamped()
        val current = prefs[Keys.SAVED_CUSTOM_THEMES_JSON]?.let { raw ->
            runCatching { JsonCodec.json.decodeFromString<List<CustomThemeConfig>>(raw) }.getOrNull()
        }.orEmpty()
        val updated = (listOf(clamped) + current.filterNot { it.id == clamped.id }).take(24)
        prefs[Keys.SAVED_CUSTOM_THEMES_JSON] = JsonCodec.json.encodeToString(updated)
    }
    suspend fun deleteCustomThemePreset(id: String) = context.dataStore.edit { prefs ->
        val current = prefs[Keys.SAVED_CUSTOM_THEMES_JSON]?.let { raw ->
            runCatching { JsonCodec.json.decodeFromString<List<CustomThemeConfig>>(raw) }.getOrNull()
        }.orEmpty()
        val updated = current.filterNot { it.id == id }
        prefs[Keys.SAVED_CUSTOM_THEMES_JSON] = JsonCodec.json.encodeToString(updated)
    }
    suspend fun restoreThemeBundle(
        uiStyle: UiStyle,
        darkMode: Boolean?,
        customThemeEnabled: Boolean,
        customTheme: CustomThemeConfig?,
        savedCustomThemes: List<CustomThemeConfig>
    ) = context.dataStore.edit { prefs ->
        prefs[Keys.UI_STYLE] = uiStyle.id
        prefs[Keys.DARK_MODE] = when (darkMode) {
            true -> "on"
            false -> "off"
            null -> "system"
        }
        prefs[Keys.CUSTOM_THEME_ENABLED] = customThemeEnabled
        if (customTheme == null) prefs.remove(Keys.CUSTOM_THEME_JSON)
        else prefs[Keys.CUSTOM_THEME_JSON] = JsonCodec.json.encodeToString(customTheme.clamped())
        prefs[Keys.SAVED_CUSTOM_THEMES_JSON] = JsonCodec.json.encodeToString(savedCustomThemes.map { it.clamped() }.take(24))
    }
    suspend fun setCustomParsePrompt(v: String) = context.dataStore.edit { it[Keys.CUSTOM_PARSE_PROMPT] = v.take(8000) }
    suspend fun setCustomAnswerPrompt(v: String) = context.dataStore.edit { it[Keys.CUSTOM_ANSWER_PROMPT] = v.take(8000) }
    suspend fun setReasoningEffort(v: ReasoningEffort) =
        context.dataStore.edit { it[Keys.REASONING_EFFORT] = v.name }
    suspend fun setShowKnowledgeTab(v: Boolean) =
        context.dataStore.edit { it[Keys.SHOW_KNOWLEDGE_TAB] = v }
    suspend fun setGraphSettings(v: GraphSettings) =
        context.dataStore.edit { it[Keys.GRAPH_SETTINGS] = JsonCodec.json.encodeToString(v.clamped()) }
    suspend fun setPomodoroConfig(focusMin: Int, breakMin: Int, enhanced: Boolean) =
        context.dataStore.edit {
            it[Keys.POMODORO_FOCUS_MIN] = focusMin.coerceIn(5, 90)
            it[Keys.POMODORO_BREAK_MIN] = breakMin.coerceIn(1, 30)
            it[Keys.POMODORO_ENHANCED] = enhanced
        }
    suspend fun setWrongMasteryThreshold(v: Int) =
        context.dataStore.edit { it[Keys.WRONG_MASTERY_THRESHOLD] = v.coerceIn(1, 5) }
    suspend fun setAutoKill(bankId: Long, enabled: Boolean) = context.dataStore.edit { prefs ->
        val ids = prefs[Keys.AUTO_KILL_BANKS].orEmpty()
        prefs[Keys.AUTO_KILL_BANKS] = if (enabled) ids + bankId.toString() else ids - bankId.toString()
    }

    suspend fun setOptionShuffleModes(bankId: Long, modes: Set<StudyMode>) =
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.OPTION_SHUFFLE_MODES_JSON]?.let { raw ->
                runCatching { JsonCodec.json.decodeFromString<Map<String, List<String>>>(raw) }.getOrNull()
            }.orEmpty().toMutableMap()
            val key = bankId.toString()
            if (modes.isEmpty()) current.remove(key)
            else current[key] = modes.map { it.name }.sorted()
            prefs[Keys.OPTION_SHUFFLE_MODES_JSON] = JsonCodec.json.encodeToString(current)
        }
    suspend fun setSoundEnabled(v: Boolean) = context.dataStore.edit { it[Keys.SOUND_ENABLED] = v }
    suspend fun setSoundVolume(v: Float) = context.dataStore.edit { it[Keys.SOUND_VOLUME] = v.coerceIn(0.1f, 1.0f) }
    suspend fun setStudySoundPack(id: String) = context.dataStore.edit { it[Keys.STUDY_SOUND_PACK] = id }
    suspend fun setPomodoroSoundPack(id: String) = context.dataStore.edit { it[Keys.POMODORO_SOUND_PACK] = id }
    suspend fun setPomodoroWhitelistPackages(pkgs: Set<String>) =
        context.dataStore.edit {
            it[Keys.POMODORO_WHITELIST_JSON] = JsonCodec.json.encodeToString(pkgs.sorted())
        }
}
