package com.examhelper.shua.ui.settings

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.examhelper.shua.ShuaApp
import com.examhelper.shua.data.export.ShuaThemeArchive
import com.examhelper.shua.data.settings.SettingsStore
import com.examhelper.shua.data.storage.ThemeAssetStore
import com.examhelper.shua.ui.theme.CustomThemeConfig
import com.examhelper.shua.ui.theme.UiStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AppearanceViewModel(application: Application) : AndroidViewModel(application) {
    private val settingsStore: SettingsStore = (application as ShuaApp).container.settings

    data class UiState(
        val uiStyle: UiStyle = UiStyle.WARM_PAPER,
        val darkMode: Boolean? = null,
        val customThemeEnabled: Boolean = false,
        val customTheme: CustomThemeConfig = CustomThemeConfig.fromPreset(UiStyle.WARM_PAPER),
        val savedCustomThemes: List<CustomThemeConfig> = emptyList()
    )

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    init {
        viewModelScope.launch {
            settingsStore.settings.collect { s ->
                _ui.value = UiState(
                    uiStyle = s.uiStyle,
                    darkMode = s.darkMode,
                    customThemeEnabled = s.customThemeEnabled,
                    customTheme = s.customTheme ?: CustomThemeConfig.fromPreset(s.uiStyle),
                    savedCustomThemes = s.savedCustomThemes
                )
            }
        }
    }

    fun consumeMessage() {
        _message.value = null
    }

    fun setDarkMode(v: Boolean?) = viewModelScope.launch {
        settingsStore.setDarkMode(v)
    }

    fun selectPreset(style: UiStyle) = viewModelScope.launch {
        settingsStore.setUiStyle(style)
        settingsStore.setCustomThemeEnabled(false)
    }

    fun setCustomThemeEnabled(enabled: Boolean) = viewModelScope.launch {
        if (enabled && _ui.value.customTheme.id.isBlank()) {
            settingsStore.setCustomTheme(CustomThemeConfig.fromPreset(_ui.value.uiStyle))
        } else if (enabled) {
            settingsStore.setCustomTheme(_ui.value.customTheme.clamped())
        }
        settingsStore.setCustomThemeEnabled(enabled)
    }

    fun updateCustom(transform: (CustomThemeConfig) -> CustomThemeConfig) {
        val next = transform(_ui.value.customTheme).clamped()
        _ui.value = _ui.value.copy(customTheme = next)
        viewModelScope.launch {
            settingsStore.setCustomTheme(next)
            if (!_ui.value.customThemeEnabled) settingsStore.setCustomThemeEnabled(true)
        }
    }

    fun generateFromCurrentPreset() = viewModelScope.launch {
        val fresh = CustomThemeConfig.fromPreset(_ui.value.uiStyle)
        settingsStore.setCustomTheme(fresh)
        settingsStore.setCustomThemeEnabled(true)
        _message.value = "已基于「${_ui.value.uiStyle.label}」生成自定义主题"
    }

    fun resetCustomTheme() = viewModelScope.launch {
        val fresh = CustomThemeConfig.fromPreset(_ui.value.uiStyle)
        settingsStore.setCustomTheme(fresh)
        settingsStore.setCustomThemeEnabled(false)
        _message.value = "已还原为当前预设默认外观"
    }

    fun applyJson(raw: String): Result<Unit> {
        return CustomThemeConfig.fromJson(raw).map { cfg ->
            viewModelScope.launch {
                settingsStore.setCustomTheme(cfg)
                settingsStore.setCustomThemeEnabled(true)
                _message.value = "已应用主题 JSON：${cfg.name}"
            }
        }
    }

    fun savePreset(name: String) = viewModelScope.launch {
        val clean = name.trim().ifBlank { _ui.value.customTheme.name }.take(40)
        val entry = _ui.value.customTheme.copy(
            id = "custom_${System.currentTimeMillis()}",
            name = clean
        ).clamped()
        settingsStore.setCustomTheme(entry)
        settingsStore.setCustomThemeEnabled(true)
        settingsStore.saveCustomThemePreset(entry)
        _message.value = "已保存方案「$clean」"
    }

    fun applySavedPreset(preset: CustomThemeConfig) = viewModelScope.launch {
        settingsStore.setCustomTheme(preset.clamped())
        settingsStore.setCustomThemeEnabled(true)
        _message.value = "已套用方案「${preset.name}」"
    }

    fun deleteSavedPreset(id: String) = viewModelScope.launch {
        settingsStore.deleteCustomThemePreset(id)
        _message.value = "已删除方案"
    }

    fun importBackgroundImage(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                ThemeAssetStore.importBackground(getApplication(), uri)
            }
            result.onSuccess { fileName ->
                updateCustom { it.copy(backgroundImageFile = fileName) }
                _message.value = "已导入背景图片"
            }.onFailure { e ->
                _message.value = "背景导入失败：${e.message?.take(60) ?: "未知错误"}"
            }
        }
    }

    fun clearBackgroundImage() {
        updateCustom { it.copy(backgroundImageFile = null) }
        _message.value = "已清除背景图片"
    }

    fun importCustomFont(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                ThemeAssetStore.importFont(getApplication(), uri)
            }
            result.onSuccess { fileName ->
                updateCustom {
                    it.copy(
                        customFontFile = fileName,
                        titleFontMode = CustomThemeConfig.FONT_CUSTOM,
                        bodyFontMode = CustomThemeConfig.FONT_CUSTOM
                    )
                }
                _message.value = "已导入自定义字体"
            }.onFailure { e ->
                _message.value = "字体导入失败：${e.message?.take(60) ?: "未知错误"}"
            }
        }
    }

    fun clearCustomFont() {
        updateCustom {
            it.copy(
                customFontFile = null,
                titleFontMode = if (it.titleFontMode == CustomThemeConfig.FONT_CUSTOM) CustomThemeConfig.FONT_SERIF else it.titleFontMode,
                bodyFontMode = if (it.bodyFontMode == CustomThemeConfig.FONT_CUSTOM) CustomThemeConfig.FONT_SANS else it.bodyFontMode
            )
        }
        _message.value = "已清除自定义字体"
    }

    fun suggestedThemeFileName(): String =
        ShuaThemeArchive.suggestedFileName(_ui.value.customTheme.name)

    fun exportThemePackage(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            runCatching {
                val app = getApplication<Application>()
                val cfg = _ui.value.customTheme.clamped()
                val bytes = withContext(Dispatchers.IO) {
                    val bgBytes = ThemeAssetStore.resolveBackgroundFile(app, cfg.backgroundImageFile)?.readBytes()
                    val fontBytes = ThemeAssetStore.resolveFontFile(app, cfg.customFontFile)?.readBytes()
                    ShuaThemeArchive.build(cfg, bgBytes, fontBytes)
                }
                withContext(Dispatchers.IO) {
                    app.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                        ?: error("无法写入目标文件")
                }
                cfg.name
            }.onSuccess { name ->
                _message.value = "已导出主题「$name」(.shuatheme)"
            }.onFailure { e ->
                _message.value = "导出失败：${e.message?.take(70) ?: "未知错误"}"
            }
        }
    }

    fun importThemePackage(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            runCatching {
                val app = getApplication<Application>()
                val bytes = withContext(Dispatchers.IO) {
                    app.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("无法读取所选文件")
                }
                val archive = ShuaThemeArchive.read(bytes).getOrThrow()
                val savedBg = withContext(Dispatchers.IO) {
                    archive.backgroundBytes?.let {
                        val name = archive.config.backgroundImageFile
                            ?.takeIf(ThemeAssetStore::isValidAssetName)
                            ?: "bg_imp_${System.currentTimeMillis() % 100000}.${archive.backgroundExt}"
                        ThemeAssetStore.saveRawBackgroundBytes(app, it, preferredName = name)
                    }
                }
                val savedFont = withContext(Dispatchers.IO) {
                    archive.fontBytes?.let {
                        val name = archive.config.customFontFile
                            ?.takeIf(ThemeAssetStore::isValidAssetName)
                            ?: "font_imp_${System.currentTimeMillis() % 100000}.${archive.fontExt}"
                        ThemeAssetStore.saveRawFontBytes(app, it, preferredName = name)
                    }
                }
                val cfg = archive.config.copy(
                    id = "custom_${System.currentTimeMillis()}",
                    backgroundImageFile = savedBg,
                    customFontFile = savedFont
                ).clamped()
                settingsStore.setCustomTheme(cfg)
                settingsStore.setCustomThemeEnabled(true)
                settingsStore.saveCustomThemePreset(cfg)
                cfg.name
            }.onSuccess { name ->
                _message.value = "已导入并应用主题「$name」"
            }.onFailure { e ->
                _message.value = "导入失败：${e.message?.take(70) ?: "文件格式无效"}"
            }
        }
    }
}
