package com.examhelper.shua.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.examhelper.shua.data.model.JsonCodec
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 用户自定义主题 Token 配置：
 * 支持可视化编辑、Token JSON 源码编辑、`.shuatheme` 导出导入与 `.shua` 全量迁移。
 */
@Serializable
data class CustomThemeConfig(
    val schema: String = SCHEMA_V1,
    val id: String = "custom_default",
    val name: String = "我的主题",
    val baseStyle: String = UiStyle.WARM_PAPER.id,
    // 日间色板
    val primaryHex: String = "#D97757",
    val canvasHex: String = "#F7F4EC",
    val surfaceHex: String = "#FFFDF8",
    val inkHex: String = "#1C1B19",
    val verdantHex: String = "#3F6B4A",
    val errorHex: String = "#B53333",
    val amberHex: String = "#D97706",
    val borderHex: String = "#E2DED0",
    // 夜间覆盖色（留空则自动基于 baseStyle）
    val darkPrimaryHex: String = "",
    val darkCanvasHex: String = "",
    val darkSurfaceHex: String = "",
    val darkInkHex: String = "",
    // 几何与材质
    val cardRadiusDp: Float = 20f,
    val chipRadiusDp: Float = 8f,
    val borderWidthDp: Float = 1f,
    val useGlass: Boolean = true,
    val flatSurface: Boolean = false,
    val dockedChrome: Boolean = false,
    val topGlowAlpha: Float = 0.07f,
    val glassAlpha: Float = 0.85f,
    // 字体（sans / serif / mono / custom）
    val titleFontMode: String = FONT_SERIF,
    val bodyFontMode: String = FONT_SANS,
    val customFontFile: String? = null,
    // 背景壁纸
    val backgroundImageFile: String? = null,
    val backgroundAlpha: Float = 0.22f,
    val backgroundBlurDp: Float = 0f,
    val backgroundScrimAlpha: Float = 0.25f
) {
    fun clamped(): CustomThemeConfig = copy(
        schema = SCHEMA_V1,
        id = id.trim().ifBlank { "custom_default" }.take(64),
        name = name.trim().ifBlank { "我的主题" }.take(40),
        baseStyle = UiStyle.fromId(baseStyle).id,
        cardRadiusDp = cardRadiusDp.coerceIn(0f, 32f),
        chipRadiusDp = chipRadiusDp.coerceIn(0f, 20f),
        borderWidthDp = borderWidthDp.coerceIn(0f, 3f),
        topGlowAlpha = topGlowAlpha.coerceIn(0f, 0.25f),
        glassAlpha = glassAlpha.coerceIn(0.45f, 1f),
        titleFontMode = normalizeFontMode(titleFontMode),
        bodyFontMode = normalizeFontMode(bodyFontMode),
        customFontFile = customFontFile?.trim()?.takeIf { it.isNotBlank() },
        backgroundImageFile = backgroundImageFile?.trim()?.takeIf { it.isNotBlank() },
        backgroundAlpha = backgroundAlpha.coerceIn(0f, 0.8f),
        backgroundBlurDp = backgroundBlurDp.coerceIn(0f, 28f),
        backgroundScrimAlpha = backgroundScrimAlpha.coerceIn(0f, 0.75f)
    )

    fun toPrettyJson(): String = prettyJson.encodeToString(serializer(), clamped())

    companion object {
        const val SCHEMA_V1 = "shualegeti.theme.v1"
        const val FONT_SANS = "sans"
        const val FONT_SERIF = "serif"
        const val FONT_MONO = "mono"
        const val FONT_CUSTOM = "custom"

        private val prettyJson = Json {
            ignoreUnknownKeys = true
            isLenient = true
            encodeDefaults = true
            prettyPrint = true
        }

        private fun normalizeFontMode(mode: String): String = when (mode.trim().lowercase()) {
            FONT_SERIF -> FONT_SERIF
            FONT_MONO -> FONT_MONO
            FONT_CUSTOM -> FONT_CUSTOM
            else -> FONT_SANS
        }

        fun fromJson(raw: String): Result<CustomThemeConfig> = runCatching {
            val decoded = JsonCodec.json.decodeFromString(serializer(), raw.trim())
            decoded.clamped()
        }

        fun fromPreset(style: UiStyle, name: String = "${style.label} · 自定义"): CustomThemeConfig {
            val light = themeSpec(style, dark = false)
            val dark = themeSpec(style, dark = true)
            val le = light.extra
            val de = dark.extra
            val titleMode = if (le.titleFont == FontFamily.Serif) FONT_SERIF else FONT_SANS
            return CustomThemeConfig(
                id = "custom_${style.id}_${System.currentTimeMillis() % 100000}",
                name = name,
                baseStyle = style.id,
                primaryHex = formatHexColor(light.colorScheme.primary),
                canvasHex = formatHexColor(light.colorScheme.background),
                surfaceHex = formatHexColor(light.colorScheme.surface),
                inkHex = formatHexColor(le.ink),
                verdantHex = formatHexColor(le.verdant),
                errorHex = formatHexColor(le.sage),
                amberHex = formatHexColor(le.amber),
                borderHex = formatHexColor(le.creamLineStrong),
                darkPrimaryHex = formatHexColor(dark.colorScheme.primary),
                darkCanvasHex = formatHexColor(dark.colorScheme.background),
                darkSurfaceHex = formatHexColor(dark.colorScheme.surface),
                darkInkHex = formatHexColor(de.ink),
                cardRadiusDp = le.cardRadius.value,
                chipRadiusDp = le.chipRadius.value,
                borderWidthDp = le.borderWidth.value,
                useGlass = le.useGlass,
                flatSurface = le.flatSurface,
                dockedChrome = le.dockedChrome,
                topGlowAlpha = le.topGlowAlpha,
                glassAlpha = le.glassFill.alpha.coerceIn(0.45f, 1f),
                titleFontMode = titleMode,
                bodyFontMode = FONT_SANS
            ).clamped()
        }
    }
}

/** 解析 `#RGB` / `#RRGGBB` / `#AARRGGBB` Hex 色码 */
fun parseHexColor(hex: String?): Color? {
    val clean = hex?.trim()?.removePrefix("#") ?: return null
    if (clean.isEmpty()) return null
    val normalized = when (clean.length) {
        3 -> buildString {
            append("FF")
            for (c in clean) { append(c); append(c) }
        }
        6 -> "FF$clean"
        8 -> clean
        else -> return null
    }
    val argb = normalized.toLongOrNull(16) ?: return null
    return Color(argb.toInt())
}

/** 将 Color 格式化为 `#RRGGBB` */
fun formatHexColor(color: Color): String {
    val rgb = color.toArgb() and 0x00FFFFFF
    return "#%06X".format(rgb)
}

private fun contrastingOn(bg: Color): Color =
    if (bg.luminance() > 0.5f) Color(0xFF1A1917) else Color.White

private fun resolveFontFamily(mode: String, customFontFamily: FontFamily?): FontFamily = when (mode) {
    CustomThemeConfig.FONT_SERIF -> FontFamily.Serif
    CustomThemeConfig.FONT_MONO -> FontFamily.Monospace
    CustomThemeConfig.FONT_CUSTOM -> customFontFamily ?: FontFamily.SansSerif
    else -> FontFamily.SansSerif
}

/** 将 [CustomThemeConfig] 覆盖到基础预设 [ThemeBundle] 上 */
internal fun applyCustomTheme(
    base: ThemeBundle,
    custom: CustomThemeConfig,
    dark: Boolean,
    customFontFamily: FontFamily? = null
): ThemeBundle {
    val c = custom.clamped()
    val be = base.extra

    val primary = (if (dark) parseHexColor(c.darkPrimaryHex) else null)
        ?: parseHexColor(c.primaryHex)
        ?: base.colorScheme.primary
    val canvas = (if (dark) parseHexColor(c.darkCanvasHex) else null)
        ?: parseHexColor(c.canvasHex)
        ?: base.colorScheme.background
    val surface = (if (dark) parseHexColor(c.darkSurfaceHex) else null)
        ?: parseHexColor(c.surfaceHex)
        ?: base.colorScheme.surface
    val ink = (if (dark) parseHexColor(c.darkInkHex) else null)
        ?: parseHexColor(c.inkHex)
        ?: be.ink
    val verdant = parseHexColor(c.verdantHex) ?: be.verdant
    val error = parseHexColor(c.errorHex) ?: be.sage
    val amber = parseHexColor(c.amberHex) ?: be.amber
    val borderStrong = if (dark) {
        parseHexColor(c.borderHex)?.takeIf { it.luminance() < 0.45f } ?: lerp(surface, Color.White, 0.16f)
    } else {
        parseHexColor(c.borderHex) ?: be.creamLineStrong
    }
    val borderSoft = lerp(surface, borderStrong, 0.55f)
    val sunken = if (dark) lerp(surface, Color.White, 0.06f) else lerp(canvas, ink, 0.05f)
    val inkSoft = lerp(ink, canvas, if (dark) 0.30f else 0.34f)
    val inkFaint = lerp(ink, canvas, if (dark) 0.50f else 0.54f)
    val primarySoft = if (dark) lerp(surface, primary, 0.24f) else lerp(Color.White, primary, 0.16f)
    val primaryDeep = if (dark) lerp(primary, Color.White, 0.28f) else lerp(primary, Color.Black, 0.22f)
    val onPrimary = contrastingOn(primary)
    val onPrimaryContainer = if (dark) lerp(primary, Color.White, 0.72f) else lerp(primary, Color.Black, 0.58f)
    val errorSoft = if (dark) lerp(surface, error, 0.24f) else lerp(Color.White, error, 0.14f)
    val onErrorContainer = if (dark) lerp(error, Color.White, 0.72f) else lerp(error, Color.Black, 0.55f)
    val verdantSoft = if (dark) lerp(surface, verdant, 0.22f) else lerp(Color.White, verdant, 0.14f)
    val amberSoft = if (dark) lerp(surface, amber, 0.22f) else lerp(Color.White, amber, 0.16f)
    val onTertiaryContainer = if (dark) lerp(amber, Color.White, 0.72f) else lerp(amber, Color.Black, 0.55f)

    val cardRadius = c.cardRadiusDp.dp
    val chipRadius = c.chipRadiusDp.dp
    val borderWidth = c.borderWidthDp.dp
    val titleFont = resolveFontFamily(c.titleFontMode, customFontFamily)
    val bodyFont = resolveFontFamily(c.bodyFontMode, customFontFamily)

    val shapes = Shapes(
        extraSmall = RoundedCornerShape((chipRadius * 0.65f).coerceAtLeast(2.dp)),
        small = RoundedCornerShape(chipRadius),
        medium = RoundedCornerShape((cardRadius * 0.78f).coerceAtLeast(4.dp)),
        large = RoundedCornerShape(cardRadius),
        extraLarge = RoundedCornerShape((cardRadius + 4.dp).coerceAtMost(32.dp))
    )

    val scheme = if (dark) {
        darkColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = primarySoft,
            onPrimaryContainer = onPrimaryContainer,
            secondary = inkSoft,
            onSecondary = canvas,
            secondaryContainer = sunken,
            onSecondaryContainer = ink,
            tertiary = amber,
            onTertiary = contrastingOn(amber),
            tertiaryContainer = amberSoft,
            onTertiaryContainer = onTertiaryContainer,
            error = error,
            onError = contrastingOn(error),
            errorContainer = errorSoft,
            onErrorContainer = onErrorContainer,
            background = canvas,
            onBackground = ink,
            surface = surface,
            onSurface = ink,
            surfaceVariant = sunken,
            onSurfaceVariant = inkSoft,
            outline = inkFaint,
            outlineVariant = borderStrong,
            inverseSurface = ink,
            inverseOnSurface = canvas,
            surfaceTint = primary,
            surfaceDim = canvas,
            surfaceBright = sunken,
            surfaceContainerLowest = canvas,
            surfaceContainerLow = surface,
            surfaceContainer = surface,
            surfaceContainerHigh = sunken,
            surfaceContainerHighest = borderSoft
        )
    } else {
        lightColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = primarySoft,
            onPrimaryContainer = onPrimaryContainer,
            secondary = inkSoft,
            onSecondary = surface,
            secondaryContainer = sunken,
            onSecondaryContainer = ink,
            tertiary = amber,
            onTertiary = contrastingOn(amber),
            tertiaryContainer = amberSoft,
            onTertiaryContainer = onTertiaryContainer,
            error = error,
            onError = contrastingOn(error),
            errorContainer = errorSoft,
            onErrorContainer = onErrorContainer,
            background = canvas,
            onBackground = ink,
            surface = surface,
            onSurface = ink,
            surfaceVariant = sunken,
            onSurfaceVariant = inkSoft,
            outline = inkFaint,
            outlineVariant = borderStrong,
            inverseSurface = ink,
            inverseOnSurface = canvas,
            surfaceTint = primary,
            surfaceDim = sunken,
            surfaceBright = surface,
            surfaceContainerLowest = surface,
            surfaceContainerLow = surface,
            surfaceContainer = canvas,
            surfaceContainerHigh = sunken,
            surfaceContainerHighest = borderSoft
        )
    }

    val effectiveGlassAlpha = c.glassAlpha.coerceIn(0.45f, 1f)
    val extra = be.copy(
        parchment = ink,
        ivory = surface,
        terracotta = primary,
        terracottaDeep = primaryDeep,
        terracottaSoft = primarySoft,
        sage = error,
        sageSoft = errorSoft,
        verdant = verdant,
        verdantSoft = verdantSoft,
        amber = amber,
        amberSoft = amberSoft,
        creamLine = borderSoft,
        creamLineStrong = borderStrong,
        ink = ink,
        inkSoft = inkSoft,
        inkFaint = inkFaint,
        glassFill = surface.copy(alpha = effectiveGlassAlpha),
        glassStroke = if (dark) Color.White.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.65f),
        glassInnerGlow = if (dark) Color(0x18FFFFFF) else Color(0x55FFFFFF),
        isDark = dark,
        style = UiStyle.fromId(c.baseStyle),
        titleFont = titleFont,
        bodyFont = bodyFont,
        isCustom = true,
        dockedChrome = c.dockedChrome,
        flatSurface = c.flatSurface,
        useGlass = c.useGlass && !c.flatSurface,
        cardRadius = cardRadius,
        chipRadius = chipRadius,
        borderWidth = borderWidth,
        topGlowAlpha = c.topGlowAlpha,
        glassAlpha = effectiveGlassAlpha,
        dockBgTop = surface.copy(alpha = if (c.useGlass && !c.flatSurface) 0.92f else 1f),
        dockBgBottom = lerp(surface, canvas, 0.45f).copy(alpha = if (c.useGlass && !c.flatSurface) 0.90f else 1f),
        dockPillFill = primarySoft,
        shadowAmbient = if (c.flatSurface) Color.Transparent else be.shadowAmbient,
        shadowSpot = if (c.flatSurface) Color.Transparent else be.shadowSpot,
        backgroundImageFile = c.backgroundImageFile,
        backgroundAlpha = c.backgroundAlpha,
        backgroundBlurDp = c.backgroundBlurDp,
        backgroundScrimAlpha = c.backgroundScrimAlpha
    )
    return ThemeBundle(scheme, extra, shapes)
}
