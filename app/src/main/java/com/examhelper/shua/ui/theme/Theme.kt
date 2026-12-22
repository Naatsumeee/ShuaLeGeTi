package com.examhelper.shua.ui.theme

import android.app.Activity
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowInsetsControllerCompat

/*
 * 多风格主题系统：默认 Anthropic 暖纸美学（Parchment / Ivory / Terracotta）+ 苹果液态玻璃，
 * 并行支持极简水墨、瑞士包豪斯、极简原生、复古书房 4 套风格（均支持日/夜双色）。
 */

// ---- 亮色（暖纸 / Ivory 卡面） ----
object PaperPalette {
    /** 核心画布底色：温暖羊皮纸 */
    val Parchment = Color(0xFF141413)
    /** 页面底（App 实际大面积底色，Parchment 之上提亮，避免正文刺眼） */
    val Canvas = Color(0xFFF7F4EC)
    /** 卡片浮层表面：象牙白 */
    val Ivory = Color(0xFF252523)
    /** 卡片实际填充（用 Ivory 会显得过深，这里取接近象牙白的高亮面） */
    val IvorySurface = Color(0xFFFFFDF8)
    /** 次级卡片 / 选中态底 */
    val IvorySunken = Color(0xFFF0ECE1)
    /** 核心品牌主色：Anthropic 赤陶红 */
    val Terracotta = Color(0xFFD97757)
    val TerracottaDeep = Color(0xFFB85C3C)
    val TerracottaSoft = Color(0xFFF6DBD0)
    /** 森林鼠尾草绿：错误 / 避坑语义 */
    val Sage = Color(0xFFB53333)
    val SageSoft = Color(0xFFF2D8D2)
    /**
     * 正确 / 答对语义色：暗绿。
     * 不用高饱和 emerald（会在暖纸底上跳出画面），取冷调被压下来的「墨绿」，
     * 与暖纸底色同属低饱和自然色系，既区分于赤陶主色，又不破坏整体调性。
     */
    val Verdant = Color(0xFF3F6B4A)
    val VerdantSoft = Color(0xFFDCE6DA)
    /** 琥珀黄：其他标注 */
    val Amber = Color(0xFFD97706)
    val AmberSoft = Color(0xFFF8E5C8)
    /** 极细暖奶油边框 */
    val CreamLine = Color(0xFFF0EEE6)
    val CreamLineStrong = Color(0xFFE2DED0)
    /** 正文墨色 */
    val Ink = Color(0xFF1C1B19)
    val InkSoft = Color(0xFF5A5449)
    val InkFaint = Color(0xFF8C8577)
}

// ---- 暗色（橄榄柔光夜读） ----
object OlivePalette {
    val Parchment = Color(0xFF141413)
    val Canvas = Color(0xFF17170F)
    val IvorySurface = Color(0xFF1F1F1A)
    val IvorySunken = Color(0xFF27271F)
    val Terracotta = Color(0xFFD97757)
    val TerracottaDeep = Color(0xFFF2A388)
    val TerracottaSoft = Color(0xFF4A2C22)
    val Sage = Color(0xFFE08573)
    val SageSoft = Color(0xFF4C241D)
    val Verdant = Color(0xFF8FB894)
    val VerdantSoft = Color(0xFF243528)
    val Amber = Color(0xFFE0A23F)
    val AmberSoft = Color(0xFF43301A)
    val CreamLine = Color(0xFF30302E)
    val CreamLineStrong = Color(0xFF3B3B36)
    val Ink = Color(0xFFE8E4D8)
    val InkSoft = Color(0xFFAFA99B)
    val InkFaint = Color(0xFF8A8579)
}

private val LightColors = lightColorScheme(
    primary = PaperPalette.Terracotta,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = PaperPalette.TerracottaSoft,
    onPrimaryContainer = Color(0xFF4A1D0C),
    secondary = PaperPalette.InkSoft,
    onSecondary = PaperPalette.IvorySurface,
    secondaryContainer = PaperPalette.IvorySunken,
    onSecondaryContainer = PaperPalette.Ink,
    tertiary = PaperPalette.Amber,
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = PaperPalette.AmberSoft,
    onTertiaryContainer = Color(0xFF4A2B00),
    error = PaperPalette.Sage,
    onError = Color(0xFFFFFFFF),
    errorContainer = PaperPalette.SageSoft,
    onErrorContainer = Color(0xFF4A1710),
    background = PaperPalette.Canvas,
    onBackground = PaperPalette.Ink,
    surface = PaperPalette.IvorySurface,
    onSurface = PaperPalette.Ink,
    surfaceVariant = PaperPalette.IvorySunken,
    onSurfaceVariant = PaperPalette.InkSoft,
    outline = PaperPalette.InkFaint,
    outlineVariant = PaperPalette.CreamLineStrong,
    inverseSurface = PaperPalette.Parchment,
    inverseOnSurface = PaperPalette.Canvas,
    surfaceTint = PaperPalette.Terracotta,
    surfaceDim = Color(0xFFEDE8DB),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFBF8F1),
    surfaceContainer = Color(0xFFF5F1E6),
    surfaceContainerHigh = Color(0xFFF0ECDF),
    surfaceContainerHighest = Color(0xFFEAE5D6)
)

private val DarkColors = darkColorScheme(
    primary = OlivePalette.Terracotta,
    onPrimary = Color(0xFFFFFDF8),
    primaryContainer = OlivePalette.TerracottaSoft,
    onPrimaryContainer = Color(0xFFF5D9CB),
    secondary = OlivePalette.InkSoft,
    onSecondary = OlivePalette.Parchment,
    secondaryContainer = OlivePalette.IvorySunken,
    onSecondaryContainer = OlivePalette.Ink,
    tertiary = OlivePalette.Amber,
    onTertiary = Color(0xFF2E1E00),
    tertiaryContainer = OlivePalette.AmberSoft,
    onTertiaryContainer = Color(0xFFF3DFBE),
    error = OlivePalette.Sage,
    onError = Color(0xFF2B0E08),
    errorContainer = OlivePalette.SageSoft,
    onErrorContainer = Color(0xFFF3D6CE),
    background = OlivePalette.Canvas,
    onBackground = OlivePalette.Ink,
    surface = OlivePalette.IvorySurface,
    onSurface = OlivePalette.Ink,
    surfaceVariant = OlivePalette.IvorySunken,
    onSurfaceVariant = OlivePalette.InkSoft,
    outline = OlivePalette.InkFaint,
    outlineVariant = OlivePalette.CreamLineStrong,
    inverseSurface = PaperPalette.Canvas,
    inverseOnSurface = PaperPalette.Ink,
    surfaceTint = OlivePalette.Terracotta,
    surfaceDim = Color(0xFF12120C),
    surfaceBright = Color(0xFF2A2A22),
    surfaceContainerLowest = Color(0xFF131310),
    surfaceContainerLow = Color(0xFF1B1B15),
    surfaceContainer = Color(0xFF1F1F1A),
    surfaceContainerHigh = Color(0xFF27271F),
    surfaceContainerHighest = Color(0xFF31312A)
)

// ---- 语义扩展：玻璃参数、语义色、结构与材质 Token ----
data class ShuaExtraColors(
    val parchment: Color,
    val ivory: Color,
    val terracotta: Color,
    val terracottaDeep: Color,
    val terracottaSoft: Color,
    val sage: Color,
    val sageSoft: Color,
    /** 正确/答对：暗绿（与赤陶主色区分，符合暖纸调型） */
    val verdant: Color,
    val verdantSoft: Color,
    val amber: Color,
    val amberSoft: Color,
    val creamLine: Color,
    val creamLineStrong: Color,
    val ink: Color,
    val inkSoft: Color,
    val inkFaint: Color,
    val glassFill: Color,
    val glassStroke: Color,
    val glassInnerGlow: Color,
    val isDark: Boolean,
    // ---- 风格结构与材质 Token ----
    val style: UiStyle = UiStyle.WARM_PAPER,
    val titleFont: FontFamily = FontFamily.Serif,
    val bodyFont: FontFamily = FontFamily.SansSerif,
    val isCustom: Boolean = false,
    val titleWeightBoost: Boolean = false,
    /** true = 顶栏通栏底边线 + 底栏贴底全宽；false = 悬浮卡片顶栏 + 悬浮底栏 */
    val dockedChrome: Boolean = false,
    /** true = 零阴影、零模糊 */
    val flatSurface: Boolean = false,
    /** GlassSurface / 悬浮栏是否叠加毛玻璃与高光 */
    val useGlass: Boolean = true,
    val cardRadius: Dp = 20.dp,
    val chipRadius: Dp = 8.dp,
    val borderWidth: Dp = 1.dp,
    val topGlowAlpha: Float = 0.07f,
    val glassAlpha: Float = 0.85f,
    val backgroundImageFile: String? = null,
    val backgroundAlpha: Float = 0.22f,
    val backgroundBlurDp: Float = 0f,
    val backgroundScrimAlpha: Float = 0.25f,
    val dockBgTop: Color = Color(0xEEFFFDF9),
    val dockBgBottom: Color = Color(0xE4F4EFE2),
    val dockPillFill: Color = Color(0xFFFFF3EA),
    val shadowAmbient: Color = Color(0x1F3B2E18),
    val shadowSpot: Color = Color(0x1F322A1A)
)

private val LightExtra = ShuaExtraColors(
    parchment = PaperPalette.Parchment,
    ivory = PaperPalette.IvorySurface,
    terracotta = PaperPalette.Terracotta,
    terracottaDeep = PaperPalette.TerracottaDeep,
    terracottaSoft = PaperPalette.TerracottaSoft,
    sage = PaperPalette.Sage,
    sageSoft = PaperPalette.SageSoft,
    verdant = PaperPalette.Verdant,
    verdantSoft = PaperPalette.VerdantSoft,
    amber = PaperPalette.Amber,
    amberSoft = PaperPalette.AmberSoft,
    creamLine = PaperPalette.CreamLine,
    creamLineStrong = PaperPalette.CreamLineStrong,
    ink = PaperPalette.Ink,
    inkSoft = PaperPalette.InkSoft,
    inkFaint = PaperPalette.InkFaint,
    glassFill = Color(0xB8FFFDF8),        // rgba(255,253,248,0.72)
    glassStroke = Color(0x80FFFFFF),      // rgba(255,255,255,0.5)
    glassInnerGlow = Color(0x66FFFFFF),
    isDark = false,
    dockBgTop = Color(0xEEFFFDF9),
    dockBgBottom = Color(0xE4F4EFE2),
    dockPillFill = Color(0xFFFFF3EA),
    shadowAmbient = Color(0x1F3B2E18),
    shadowSpot = Color(0x1F322A1A)
)

private val DarkExtra = ShuaExtraColors(
    parchment = OlivePalette.Parchment,
    ivory = OlivePalette.IvorySurface,
    terracotta = OlivePalette.Terracotta,
    terracottaDeep = OlivePalette.TerracottaDeep,
    terracottaSoft = OlivePalette.TerracottaSoft,
    sage = OlivePalette.Sage,
    sageSoft = OlivePalette.SageSoft,
    verdant = OlivePalette.Verdant,
    verdantSoft = OlivePalette.VerdantSoft,
    amber = OlivePalette.Amber,
    amberSoft = OlivePalette.AmberSoft,
    creamLine = OlivePalette.CreamLine,
    creamLineStrong = OlivePalette.CreamLineStrong,
    ink = OlivePalette.Ink,
    inkSoft = OlivePalette.InkSoft,
    inkFaint = OlivePalette.InkFaint,
    glassFill = Color(0xB3262620),        // 夜间玻璃：橄榄墨半透明
    glassStroke = Color(0x33FFFFFF),
    glassInnerGlow = Color(0x1FFFFFFF),
    isDark = true,
    dockBgTop = Color(0xEC32322A),
    dockBgBottom = Color(0xE223231E),
    dockPillFill = Color(0xFF3D3D33),
    shadowAmbient = Color(0x2A000000),
    shadowSpot = Color(0x33000000)
)

/** 液态玻璃需要较大圆角，统一放宽 */
private val LiquidShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

internal data class ThemeBundle(
    val colorScheme: ColorScheme,
    val extra: ShuaExtraColors,
    val shapes: Shapes
)

private fun buildStyleBundle(
    style: UiStyle,
    dark: Boolean,
    canvas: Color,
    surface: Color,
    sunken: Color,
    ink: Color,
    inkSoft: Color,
    inkFaint: Color,
    primary: Color,
    primaryDeep: Color,
    primarySoft: Color,
    onPrimary: Color,
    onPrimaryContainer: Color,
    error: Color,
    errorSoft: Color,
    onErrorContainer: Color,
    verdant: Color,
    verdantSoft: Color,
    amber: Color,
    amberSoft: Color,
    onTertiaryContainer: Color,
    line: Color,
    lineStrong: Color,
    titleFont: FontFamily,
    titleWeightBoost: Boolean,
    dockedChrome: Boolean,
    flatSurface: Boolean,
    useGlass: Boolean,
    cardRadius: Dp,
    chipRadius: Dp,
    borderWidth: Dp,
    topGlowAlpha: Float,
    shapes: Shapes,
    dockBgTop: Color = surface,
    dockBgBottom: Color = surface,
    dockPillFill: Color = primarySoft,
    glassFill: Color = if (dark) surface.copy(alpha = 0.86f) else surface.copy(alpha = 0.82f),
    glassStroke: Color = if (dark) Color(0x30FFFFFF) else Color(0x90FFFFFF),
    shadowAmbient: Color = if (dark) Color(0x2A000000) else Color(0x16000000),
    shadowSpot: Color = if (dark) Color(0x33000000) else Color(0x1E000000)
): ThemeBundle {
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
            onTertiary = Color(0xFF1F1600),
            tertiaryContainer = amberSoft,
            onTertiaryContainer = onTertiaryContainer,
            error = error,
            onError = Color(0xFF200A08),
            errorContainer = errorSoft,
            onErrorContainer = onErrorContainer,
            background = canvas,
            onBackground = ink,
            surface = surface,
            onSurface = ink,
            surfaceVariant = sunken,
            onSurfaceVariant = inkSoft,
            outline = inkFaint,
            outlineVariant = lineStrong,
            inverseSurface = ink,
            inverseOnSurface = canvas,
            surfaceTint = primary,
            surfaceDim = canvas,
            surfaceBright = sunken,
            surfaceContainerLowest = canvas,
            surfaceContainerLow = surface,
            surfaceContainer = surface,
            surfaceContainerHigh = sunken,
            surfaceContainerHighest = line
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
            onTertiary = Color.White,
            tertiaryContainer = amberSoft,
            onTertiaryContainer = onTertiaryContainer,
            error = error,
            onError = Color.White,
            errorContainer = errorSoft,
            onErrorContainer = onErrorContainer,
            background = canvas,
            onBackground = ink,
            surface = surface,
            onSurface = ink,
            surfaceVariant = sunken,
            onSurfaceVariant = inkSoft,
            outline = inkFaint,
            outlineVariant = lineStrong,
            inverseSurface = ink,
            inverseOnSurface = canvas,
            surfaceTint = primary,
            surfaceDim = sunken,
            surfaceBright = surface,
            surfaceContainerLowest = surface,
            surfaceContainerLow = surface,
            surfaceContainer = canvas,
            surfaceContainerHigh = sunken,
            surfaceContainerHighest = line
        )
    }
    val extra = ShuaExtraColors(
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
        creamLine = line,
        creamLineStrong = lineStrong,
        ink = ink,
        inkSoft = inkSoft,
        inkFaint = inkFaint,
        glassFill = glassFill,
        glassStroke = glassStroke,
        glassInnerGlow = if (dark) Color(0x18FFFFFF) else Color(0x55FFFFFF),
        isDark = dark,
        style = style,
        titleFont = titleFont,
        titleWeightBoost = titleWeightBoost,
        dockedChrome = dockedChrome,
        flatSurface = flatSurface,
        useGlass = useGlass,
        cardRadius = cardRadius,
        chipRadius = chipRadius,
        borderWidth = borderWidth,
        topGlowAlpha = topGlowAlpha,
        dockBgTop = dockBgTop,
        dockBgBottom = dockBgBottom,
        dockPillFill = dockPillFill,
        shadowAmbient = shadowAmbient,
        shadowSpot = shadowSpot
    )
    return ThemeBundle(scheme, extra, shapes)
}

internal fun themeSpec(style: UiStyle, dark: Boolean): ThemeBundle = when (style) {
    UiStyle.WARM_PAPER -> ThemeBundle(
        colorScheme = if (dark) DarkColors else LightColors,
        extra = if (dark) DarkExtra else LightExtra,
        shapes = LiquidShapes
    )

    UiStyle.E_INK -> {
        val shapes = Shapes(
            extraSmall = RoundedCornerShape(4.dp),
            small = RoundedCornerShape(6.dp),
            medium = RoundedCornerShape(6.dp),
            large = RoundedCornerShape(8.dp),
            extraLarge = RoundedCornerShape(10.dp)
        )
        if (dark) {
            buildStyleBundle(
                style = style, dark = true,
                canvas = Color(0xFF0B0B0B), surface = Color(0xFF141414), sunken = Color(0xFF1F1F1F),
                ink = Color(0xFFF0F0F0), inkSoft = Color(0xFFB0B0B0), inkFaint = Color(0xFF808080),
                primary = Color(0xFFE6E6E6), primaryDeep = Color(0xFFFFFFFF), primarySoft = Color(0xFF2A2A2A),
                onPrimary = Color(0xFF0B0B0B), onPrimaryContainer = Color(0xFFF0F0F0),
                error = Color(0xFFE57373), errorSoft = Color(0xFF3A1C1C), onErrorContainer = Color(0xFFFCDADA),
                verdant = Color(0xFF7BC496), verdantSoft = Color(0xFF1A3324),
                amber = Color(0xFFE0B050), amberSoft = Color(0xFF332914), onTertiaryContainer = Color(0xFFF8E5B8),
                line = Color(0xFF2E2E2E), lineStrong = Color(0xFF525252),
                titleFont = FontFamily.Serif, titleWeightBoost = false,
                dockedChrome = true, flatSurface = true, useGlass = false,
                cardRadius = 6.dp, chipRadius = 4.dp, borderWidth = 1.2.dp, topGlowAlpha = 0f,
                shapes = shapes, shadowAmbient = Color.Transparent, shadowSpot = Color.Transparent
            )
        } else {
            buildStyleBundle(
                style = style, dark = false,
                canvas = Color(0xFFFAFAFA), surface = Color(0xFFFFFFFF), sunken = Color(0xFFEFEFEF),
                ink = Color(0xFF111111), inkSoft = Color(0xFF4A4A4A), inkFaint = Color(0xFF767676),
                primary = Color(0xFF1A1A1A), primaryDeep = Color(0xFF000000), primarySoft = Color(0xFFE8E8E8),
                onPrimary = Color.White, onPrimaryContainer = Color(0xFF111111),
                error = Color(0xFFA62626), errorSoft = Color(0xFFF7E3E3), onErrorContainer = Color(0xFF5A1111),
                verdant = Color(0xFF235D3A), verdantSoft = Color(0xFFE1EFE6),
                amber = Color(0xFF8A5A00), amberSoft = Color(0xFFF5ECD7), onTertiaryContainer = Color(0xFF422B00),
                line = Color(0xFFD6D6D6), lineStrong = Color(0xFF262626),
                titleFont = FontFamily.Serif, titleWeightBoost = false,
                dockedChrome = true, flatSurface = true, useGlass = false,
                cardRadius = 6.dp, chipRadius = 4.dp, borderWidth = 1.2.dp, topGlowAlpha = 0f,
                shapes = shapes, shadowAmbient = Color.Transparent, shadowSpot = Color.Transparent
            )
        }
    }

    UiStyle.SWISS_GRID -> {
        val shapes = Shapes(
            extraSmall = RoundedCornerShape(2.dp),
            small = RoundedCornerShape(4.dp),
            medium = RoundedCornerShape(4.dp),
            large = RoundedCornerShape(6.dp),
            extraLarge = RoundedCornerShape(8.dp)
        )
        if (dark) {
            buildStyleBundle(
                style = style, dark = true,
                canvas = Color(0xFF131417), surface = Color(0xFF1B1D22), sunken = Color(0xFF24272E),
                ink = Color(0xFFF2F3F5), inkSoft = Color(0xFFAEB2BC), inkFaint = Color(0xFF7D828F),
                primary = Color(0xFF5B8DEF), primaryDeep = Color(0xFF89B0FF), primarySoft = Color(0xFF1D2F54),
                onPrimary = Color(0xFF0A1428), onPrimaryContainer = Color(0xFFDCE8FF),
                error = Color(0xFFF2634B), errorSoft = Color(0xFF451E18), onErrorContainer = Color(0xFFFCDAD3),
                verdant = Color(0xFF4ADE80), verdantSoft = Color(0xFF153322),
                amber = Color(0xFFF5B041), amberSoft = Color(0xFF3D2D12), onTertiaryContainer = Color(0xFFFCE6BE),
                line = Color(0xFF2F333D), lineStrong = Color(0xFF4A5060),
                titleFont = FontFamily.SansSerif, titleWeightBoost = true,
                dockedChrome = true, flatSurface = true, useGlass = false,
                cardRadius = 4.dp, chipRadius = 2.dp, borderWidth = 1.5.dp, topGlowAlpha = 0f,
                shapes = shapes, shadowAmbient = Color.Transparent, shadowSpot = Color.Transparent
            )
        } else {
            buildStyleBundle(
                style = style, dark = false,
                canvas = Color(0xFFF4F3EF), surface = Color(0xFFFFFFFF), sunken = Color(0xFFE9E7DF),
                ink = Color(0xFF121212), inkSoft = Color(0xFF4E4D48), inkFaint = Color(0xFF7D7B73),
                primary = Color(0xFF1D4ED8), primaryDeep = Color(0xFF163BA8), primarySoft = Color(0xFFDBEAFE),
                onPrimary = Color.White, onPrimaryContainer = Color(0xFF102A7A),
                error = Color(0xFFD9381E), errorSoft = Color(0xFFFDE2DC), onErrorContainer = Color(0xFF6B180A),
                verdant = Color(0xFF15803D), verdantSoft = Color(0xFFDCFCE7),
                amber = Color(0xFFC27803), amberSoft = Color(0xFFFEF3C7), onTertiaryContainer = Color(0xFF583400),
                line = Color(0xFFD4D1C7), lineStrong = Color(0xFF1E1E1E),
                titleFont = FontFamily.SansSerif, titleWeightBoost = true,
                dockedChrome = true, flatSurface = true, useGlass = false,
                cardRadius = 4.dp, chipRadius = 2.dp, borderWidth = 1.5.dp, topGlowAlpha = 0f,
                shapes = shapes, shadowAmbient = Color.Transparent, shadowSpot = Color.Transparent
            )
        }
    }

    UiStyle.CLASSIC_CLEAN -> {
        val shapes = Shapes(
            extraSmall = RoundedCornerShape(6.dp),
            small = RoundedCornerShape(10.dp),
            medium = RoundedCornerShape(14.dp),
            large = RoundedCornerShape(18.dp),
            extraLarge = RoundedCornerShape(22.dp)
        )
        if (dark) {
            buildStyleBundle(
                style = style, dark = true,
                canvas = Color(0xFF0E1117), surface = Color(0xFF181C24), sunken = Color(0xFF222834),
                ink = Color(0xFFF3F4F6), inkSoft = Color(0xFFA3ACB9), inkFaint = Color(0xFF76808F),
                primary = Color(0xFF4DA3FF), primaryDeep = Color(0xFF7AB9FF), primarySoft = Color(0xFF1A324D),
                onPrimary = Color(0xFF061A33), onPrimaryContainer = Color(0xFFD6EAFF),
                error = Color(0xFFF26D64), errorSoft = Color(0xFF421D1A), onErrorContainer = Color(0xFFFCDCD9),
                verdant = Color(0xFF4CC372), verdantSoft = Color(0xFF173623),
                amber = Color(0xFFF5A623), amberSoft = Color(0xFF3B2B12), onTertiaryContainer = Color(0xFFFCE4BC),
                line = Color(0xFF272D38), lineStrong = Color(0xFF384050),
                titleFont = FontFamily.SansSerif, titleWeightBoost = true,
                dockedChrome = true, flatSurface = false, useGlass = true,
                cardRadius = 14.dp, chipRadius = 8.dp, borderWidth = 0.75.dp, topGlowAlpha = 0f,
                shapes = shapes,
                dockBgTop = Color(0xEB181C24), dockBgBottom = Color(0xF512161E), dockPillFill = Color(0xFF1D3554),
                glassFill = Color(0xCC181C24), glassStroke = Color(0x28FFFFFF)
            )
        } else {
            buildStyleBundle(
                style = style, dark = false,
                canvas = Color(0xFFF2F3F7), surface = Color(0xFFFFFFFF), sunken = Color(0xFFE8EBF0),
                ink = Color(0xFF111827), inkSoft = Color(0xFF525B6B), inkFaint = Color(0xFF8A93A2),
                primary = Color(0xFF007AFF), primaryDeep = Color(0xFF005EC4), primarySoft = Color(0xFFDDEEFF),
                onPrimary = Color.White, onPrimaryContainer = Color(0xFF003670),
                error = Color(0xFFD93025), errorSoft = Color(0xFFFCE4E2), onErrorContainer = Color(0xFF6B140E),
                verdant = Color(0xFF1E8E3E), verdantSoft = Color(0xFFDCF4E3),
                amber = Color(0xFFD97706), amberSoft = Color(0xFFFEF0D5), onTertiaryContainer = Color(0xFF5A3100),
                line = Color(0xFFE5E7EB), lineStrong = Color(0xFFD1D5DB),
                titleFont = FontFamily.SansSerif, titleWeightBoost = true,
                dockedChrome = true, flatSurface = false, useGlass = true,
                cardRadius = 14.dp, chipRadius = 8.dp, borderWidth = 0.75.dp, topGlowAlpha = 0f,
                shapes = shapes,
                dockBgTop = Color(0xEBFFFFFF), dockBgBottom = Color(0xF5F7F8FA), dockPillFill = Color(0xFFE4F0FF),
                glassFill = Color(0xCCFFFFFF), glassStroke = Color(0xB0FFFFFF)
            )
        }
    }

    UiStyle.OXFORD_STUDY -> {
        val shapes = Shapes(
            extraSmall = RoundedCornerShape(4.dp),
            small = RoundedCornerShape(8.dp),
            medium = RoundedCornerShape(12.dp),
            large = RoundedCornerShape(16.dp),
            extraLarge = RoundedCornerShape(20.dp)
        )
        if (dark) {
            buildStyleBundle(
                style = style, dark = true,
                canvas = Color(0xFF121815), surface = Color(0xFF1A221E), sunken = Color(0xFF222C27),
                ink = Color(0xFFEAE5D8), inkSoft = Color(0xFFA8AEA4), inkFaint = Color(0xFF7D857B),
                primary = Color(0xFF5CA882), primaryDeep = Color(0xFF84C9A6), primarySoft = Color(0xFF1D382B),
                onPrimary = Color(0xFF0B2216), onPrimaryContainer = Color(0xFFD4EFE0),
                error = Color(0xFFDF7A73), errorSoft = Color(0xFF42201E), onErrorContainer = Color(0xFFF8D6D3),
                verdant = Color(0xFF77BC96), verdantSoft = Color(0xFF1C3628),
                amber = Color(0xFFD4A54A), amberSoft = Color(0xFF3B2F18), onTertiaryContainer = Color(0xFFF6E6C2),
                line = Color(0xFF2D3832), lineStrong = Color(0xFF3F4D44),
                titleFont = FontFamily.Serif, titleWeightBoost = false,
                dockedChrome = false, flatSurface = false, useGlass = false,
                cardRadius = 12.dp, chipRadius = 6.dp, borderWidth = 1.dp, topGlowAlpha = 0.04f,
                shapes = shapes,
                dockBgTop = Color(0xFF1F2924), dockBgBottom = Color(0xFF171F1B), dockPillFill = Color(0xFF273D32),
                shadowAmbient = Color(0x28080D0A), shadowSpot = Color(0x36060A08)
            )
        } else {
            buildStyleBundle(
                style = style, dark = false,
                canvas = Color(0xFFF3EFE6), surface = Color(0xFFFCF9F2), sunken = Color(0xFFE8E2D4),
                ink = Color(0xFF1E241E), inkSoft = Color(0xFF52594F), inkFaint = Color(0xFF82877C),
                primary = Color(0xFF1E523A), primaryDeep = Color(0xFF133B29), primarySoft = Color(0xFFD8E7DF),
                onPrimary = Color.White, onPrimaryContainer = Color(0xFF0D2E1F),
                error = Color(0xFF9E2F2F), errorSoft = Color(0xFFF2DADA), onErrorContainer = Color(0xFF4F1313),
                verdant = Color(0xFF2E6F4E), verdantSoft = Color(0xFFD9EAE0),
                amber = Color(0xFFA87923), amberSoft = Color(0xFFF3E7CC), onTertiaryContainer = Color(0xFF4A3309),
                line = Color(0xFFDFD8C8), lineStrong = Color(0xFFC7BCA4),
                titleFont = FontFamily.Serif, titleWeightBoost = false,
                dockedChrome = false, flatSurface = false, useGlass = false,
                cardRadius = 12.dp, chipRadius = 6.dp, borderWidth = 1.dp, topGlowAlpha = 0.04f,
                shapes = shapes,
                dockBgTop = Color(0xFFFCF9F2), dockBgBottom = Color(0xFFF2ECE0), dockPillFill = Color(0xFFE3EFE8),
                shadowAmbient = Color(0x18253026), shadowSpot = Color(0x22202A21)
            )
        }
    }

    UiStyle.NORDIC_SLATE -> {
        val shapes = Shapes(
            extraSmall = RoundedCornerShape(8.dp),
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(18.dp),
            large = RoundedCornerShape(22.dp),
            extraLarge = RoundedCornerShape(28.dp)
        )
        if (dark) {
            buildStyleBundle(
                style = style, dark = true,
                canvas = Color(0xFF0E131C), surface = Color(0xFF161E2C), sunken = Color(0xFF1F293B),
                ink = Color(0xFFE4ECF5), inkSoft = Color(0xFFA1B0C4), inkFaint = Color(0xFF74849B),
                primary = Color(0xFF68A4F2), primaryDeep = Color(0xFF91BFFF), primarySoft = Color(0xFF1D3354),
                onPrimary = Color(0xFF081A33), onPrimaryContainer = Color(0xFFDCEBFF),
                error = Color(0xFFEA757E), errorSoft = Color(0xFF441E23), onErrorContainer = Color(0xFFFCD8DB),
                verdant = Color(0xFF5EC2A6), verdantSoft = Color(0xFF193931),
                amber = Color(0xFFEAB154), amberSoft = Color(0xFF3E2E14), onTertiaryContainer = Color(0xFFFCE6BE),
                line = Color(0xFF253145), lineStrong = Color(0xFF364660),
                titleFont = FontFamily.SansSerif, titleWeightBoost = true,
                dockedChrome = false, flatSurface = false, useGlass = true,
                cardRadius = 18.dp, chipRadius = 8.dp, borderWidth = 1.dp, topGlowAlpha = 0.06f,
                shapes = shapes,
                dockBgTop = Color(0xEC1E293B), dockBgBottom = Color(0xE2141C2A), dockPillFill = Color(0xFF243756),
                glassFill = Color(0xB8182233), glassStroke = Color(0x38C7E0FF),
                shadowAmbient = Color(0x30050A14), shadowSpot = Color(0x42040812)
            )
        } else {
            buildStyleBundle(
                style = style, dark = false,
                canvas = Color(0xFFEEF3F8), surface = Color(0xFFF9FCFF), sunken = Color(0xFFE2EAF3),
                ink = Color(0xFF142030), inkSoft = Color(0xFF4E5E73), inkFaint = Color(0xFF8090A5),
                primary = Color(0xFF2E66B8), primaryDeep = Color(0xFF1E4D94), primarySoft = Color(0xFFD8E7FA),
                onPrimary = Color.White, onPrimaryContainer = Color(0xFF0F2D5C),
                error = Color(0xFFC73E4A), errorSoft = Color(0xFFF9E0E3), onErrorContainer = Color(0xFF61141C),
                verdant = Color(0xFF247A63), verdantSoft = Color(0xFFD8EFE8),
                amber = Color(0xFFC9821E), amberSoft = Color(0xFFF8EAD2), onTertiaryContainer = Color(0xFF543200),
                line = Color(0xFFDCE4EE), lineStrong = Color(0xFFC4D2E2),
                titleFont = FontFamily.SansSerif, titleWeightBoost = true,
                dockedChrome = false, flatSurface = false, useGlass = true,
                cardRadius = 18.dp, chipRadius = 8.dp, borderWidth = 1.dp, topGlowAlpha = 0.06f,
                shapes = shapes,
                dockBgTop = Color(0xEEF9FCFF), dockBgBottom = Color(0xE4E6EFF8), dockPillFill = Color(0xFFE3EFFD),
                glassFill = Color(0xB8F9FCFF), glassStroke = Color(0x99FFFFFF),
                shadowAmbient = Color(0x221A3252), shadowSpot = Color(0x30162B47)
            )
        }
    }

    UiStyle.SAKURA_GLASS -> {
        val shapes = Shapes(
            extraSmall = RoundedCornerShape(10.dp),
            small = RoundedCornerShape(14.dp),
            medium = RoundedCornerShape(20.dp),
            large = RoundedCornerShape(24.dp),
            extraLarge = RoundedCornerShape(30.dp)
        )
        if (dark) {
            buildStyleBundle(
                style = style, dark = true,
                canvas = Color(0xFF171115), surface = Color(0xFF21181E), sunken = Color(0xFF2B1F27),
                ink = Color(0xFFFBEFF3), inkSoft = Color(0xFFCBB2BC), inkFaint = Color(0xFF967B86),
                primary = Color(0xFFF48FB1), primaryDeep = Color(0xFFFFB2CE), primarySoft = Color(0xFF442432),
                onPrimary = Color(0xFF2E0B1A), onPrimaryContainer = Color(0xFFFFD8E6),
                error = Color(0xFFFF7A90), errorSoft = Color(0xFF461F28), onErrorContainer = Color(0xFFFFD9DF),
                verdant = Color(0xFF7FD1AE), verdantSoft = Color(0xFF1D3A2F),
                amber = Color(0xFFF7B977), amberSoft = Color(0xFF3E2D1B), onTertiaryContainer = Color(0xFFFFE5CA),
                line = Color(0xFF382932), lineStrong = Color(0xFF4E3845),
                titleFont = FontFamily.SansSerif, titleWeightBoost = true,
                dockedChrome = false, flatSurface = false, useGlass = true,
                cardRadius = 22.dp, chipRadius = 10.dp, borderWidth = 1.dp, topGlowAlpha = 0.08f,
                shapes = shapes,
                dockBgTop = Color(0xEC2B1E26), dockBgBottom = Color(0xE41E151B), dockPillFill = Color(0xFF4A2838),
                glassFill = Color(0xBA241A20), glassStroke = Color(0x38FFD4E5),
                shadowAmbient = Color(0x2E1A0810), shadowSpot = Color(0x3C14060C)
            )
        } else {
            buildStyleBundle(
                style = style, dark = false,
                canvas = Color(0xFFFFF6F9), surface = Color(0xFFFFFCFD), sunken = Color(0xFFFCE9F0),
                ink = Color(0xFF3A2430), inkSoft = Color(0xFF775666), inkFaint = Color(0xFFA98897),
                primary = Color(0xFFE86A92), primaryDeep = Color(0xFFC94A73), primarySoft = Color(0xFFFDE2EB),
                onPrimary = Color.White, onPrimaryContainer = Color(0xFF6B1E38),
                error = Color(0xFFD64561), errorSoft = Color(0xFFFCE0E5), onErrorContainer = Color(0xFF621222),
                verdant = Color(0xFF3F8C6E), verdantSoft = Color(0xFFDEF2EA),
                amber = Color(0xFFDE8B3D), amberSoft = Color(0xFFFCEBD8), onTertiaryContainer = Color(0xFF5D340C),
                line = Color(0xFFF6DFE7), lineStrong = Color(0xFFEAC7D4),
                titleFont = FontFamily.SansSerif, titleWeightBoost = true,
                dockedChrome = false, flatSurface = false, useGlass = true,
                cardRadius = 22.dp, chipRadius = 10.dp, borderWidth = 1.dp, topGlowAlpha = 0.09f,
                shapes = shapes,
                dockBgTop = Color(0xF0FFFCFE), dockBgBottom = Color(0xE8FCEEF3), dockPillFill = Color(0xFFFDE4ED),
                glassFill = Color(0xC2FFFDFE), glassStroke = Color(0xB8FFFFFF),
                shadowAmbient = Color(0x1EE06E96), shadowSpot = Color(0x26C45880)
            )
        }
    }

    UiStyle.CREAM_PUDDING -> {
        val shapes = Shapes(
            extraSmall = RoundedCornerShape(10.dp),
            small = RoundedCornerShape(14.dp),
            medium = RoundedCornerShape(22.dp),
            large = RoundedCornerShape(26.dp),
            extraLarge = RoundedCornerShape(32.dp)
        )
        if (dark) {
            buildStyleBundle(
                style = style, dark = true,
                canvas = Color(0xFF191510), surface = Color(0xFF231D16), sunken = Color(0xFF2E261C),
                ink = Color(0xFFFFF4E3), inkSoft = Color(0xFFD0BE9F), inkFaint = Color(0xFF9C896C),
                primary = Color(0xFFF4B85B), primaryDeep = Color(0xFFFFD185), primarySoft = Color(0xFF423117),
                onPrimary = Color(0xFF2D1E05), onPrimaryContainer = Color(0xFFFFE6BF),
                error = Color(0xFFEB7B6E), errorSoft = Color(0xFF452420), onErrorContainer = Color(0xFFFFDBD6),
                verdant = Color(0xFF83C78F), verdantSoft = Color(0xFF1F3824),
                amber = Color(0xFFEFA546), amberSoft = Color(0xFF412D13), onTertiaryContainer = Color(0xFFFFE4C2),
                line = Color(0xFF392F22), lineStrong = Color(0xFF4F412F),
                titleFont = FontFamily.SansSerif, titleWeightBoost = true,
                dockedChrome = false, flatSurface = false, useGlass = true,
                cardRadius = 24.dp, chipRadius = 12.dp, borderWidth = 1.dp, topGlowAlpha = 0.08f,
                shapes = shapes,
                dockBgTop = Color(0xEC2B231A), dockBgBottom = Color(0xE41E1812), dockPillFill = Color(0xFF46351A),
                glassFill = Color(0xBA261F17), glassStroke = Color(0x36FFE6BD),
                shadowAmbient = Color(0x2E1A1205), shadowSpot = Color(0x3C140E04)
            )
        } else {
            buildStyleBundle(
                style = style, dark = false,
                canvas = Color(0xFFFFFBF0), surface = Color(0xFFFFFEF8), sunken = Color(0xFFFBF0D5),
                ink = Color(0xFF463420), inkSoft = Color(0xFF7B6346), inkFaint = Color(0xFFAB9374),
                primary = Color(0xFFE89B3C), primaryDeep = Color(0xFFC9781D), primarySoft = Color(0xFFFFEBD0),
                onPrimary = Color.White, onPrimaryContainer = Color(0xFF5D3406),
                error = Color(0xFFD95B50), errorSoft = Color(0xFFFCE2DF), onErrorContainer = Color(0xFF5F1A14),
                verdant = Color(0xFF4C8E5B), verdantSoft = Color(0xFFE0F2E3),
                amber = Color(0xFFD98720), amberSoft = Color(0xFFFFEBC7), onTertiaryContainer = Color(0xFF5A3300),
                line = Color(0xFFF4E6C9), lineStrong = Color(0xFFE7D0A5),
                titleFont = FontFamily.SansSerif, titleWeightBoost = true,
                dockedChrome = false, flatSurface = false, useGlass = true,
                cardRadius = 24.dp, chipRadius = 12.dp, borderWidth = 1.dp, topGlowAlpha = 0.09f,
                shapes = shapes,
                dockBgTop = Color(0xF0FFFEF9), dockBgBottom = Color(0xE8FDF3DC), dockPillFill = Color(0xFFFFEDD2),
                glassFill = Color(0xC2FFFEF9), glassStroke = Color(0xB8FFFFFF),
                shadowAmbient = Color(0x1ED89838), shadowSpot = Color(0x26C08028)
            )
        }
    }
}

val LocalShuaColors = staticCompositionLocalOf { LightExtra }

/** 在任意 Composable 里取扩展语义色 */
val shuaColors: ShuaExtraColors
    @Composable get() = LocalShuaColors.current

// ---- 排版：按风格切换衬线/无衬线标题 / 无衬线正文 / 等宽数据 ----
private val SansFamily = FontFamily.SansSerif
private val MonoFamily = FontFamily.Monospace

private fun titleTextStyle(
    font: FontFamily,
    size: TextUnit,
    weight: FontWeight,
    weightBoost: Boolean = false
): TextStyle {
    val resolvedWeight = if (weightBoost && weight == FontWeight.Medium) FontWeight.SemiBold else weight
    return TextStyle(
        fontFamily = font,
        fontWeight = resolvedWeight,
        fontSize = size,
        lineHeight = size * 1.35f,
        letterSpacing = if (font == SansFamily) 0.sp else 0.2.sp
    )
}

/** 大标题与卡片标题：默认 Medium Serif；切换风格时自动随当前风格的 titleFont / titleWeightBoost 变化 */
@Composable
fun serifTitle(size: TextUnit = 22.sp, weight: FontWeight = FontWeight.Medium): TextStyle {
    val extra = shuaColors
    return titleTextStyle(extra.titleFont, size, weight, extra.titleWeightBoost)
}

/** 数据、公式与代码 */
fun monoStyle(size: TextUnit = 13.sp, weight: FontWeight = FontWeight.Normal) =
    TextStyle(
        fontFamily = MonoFamily,
        fontWeight = weight,
        fontSize = size,
        lineHeight = size * 1.5f,
        letterSpacing = 0.sp
    )

private fun shuaTypography(
    titleFont: FontFamily,
    bodyFont: FontFamily = SansFamily,
    weightBoost: Boolean
) = Typography(
    displayLarge = titleTextStyle(titleFont, 46.sp, FontWeight.Medium, weightBoost),
    displayMedium = titleTextStyle(titleFont, 40.sp, FontWeight.Medium, weightBoost),
    displaySmall = titleTextStyle(titleFont, 34.sp, FontWeight.Medium, weightBoost),
    headlineLarge = titleTextStyle(titleFont, 30.sp, FontWeight.Medium, weightBoost),
    headlineMedium = titleTextStyle(titleFont, 26.sp, FontWeight.Medium, weightBoost),
    headlineSmall = titleTextStyle(titleFont, 22.sp, FontWeight.Medium, weightBoost),
    titleLarge = titleTextStyle(titleFont, 20.sp, FontWeight.Medium, weightBoost),
    titleMedium = titleTextStyle(titleFont, 16.sp, FontWeight.Medium, weightBoost),
    titleSmall = TextStyle(
        fontFamily = bodyFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = bodyFont,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 27.sp,   // 1.68
        letterSpacing = 0.15.sp,
        lineBreak = ChineseTypography.CjkLineBreak,
        hyphens = Hyphens.None
    ),
    bodyMedium = TextStyle(
        fontFamily = bodyFont,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 23.sp,   // 1.64
        letterSpacing = 0.1.sp,
        lineBreak = ChineseTypography.CjkLineBreak,
        hyphens = Hyphens.None
    ),
    bodySmall = TextStyle(
        fontFamily = bodyFont,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 19.sp,   // 1.58
        letterSpacing = 0.1.sp,
        lineBreak = ChineseTypography.CjkLineBreak,
        hyphens = Hyphens.None
    ),
    labelLarge = TextStyle(
        fontFamily = bodyFont,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.2.sp
    ),
    labelMedium = TextStyle(
        fontFamily = bodyFont,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.3.sp
    ),
    labelSmall = TextStyle(
        fontFamily = MonoFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.4.sp
    )
)

@Composable
fun ShuaTheme(
    /** null = 跟随系统；true/false = 用户手动指定 */
    darkTheme: Boolean? = null,
    uiStyle: UiStyle = UiStyle.WARM_PAPER,
    customTheme: CustomThemeConfig? = null,
    content: @Composable () -> Unit
) {
    val dark = darkTheme ?: isSystemInDarkTheme()
    val view = LocalView.current
    val loadedCustomFont = if (!view.isInEditMode && customTheme?.customFontFile != null) {
        androidx.compose.runtime.remember(customTheme.customFontFile) {
            com.examhelper.shua.data.storage.ThemeAssetStore.loadFontFamily(
                view.context,
                customTheme.customFontFile
            )
        }
    } else null
    val bundle = if (customTheme != null) {
        applyCustomTheme(
            base = themeSpec(UiStyle.fromId(customTheme.baseStyle), dark),
            custom = customTheme,
            dark = dark,
            customFontFamily = loadedCustomFont
        )
    } else {
        themeSpec(uiStyle, dark)
    }
    if (!view.isInEditMode) {
        SideEffect {
            val window = generateSequence(view.context) { (it as? ContextWrapper)?.baseContext }
                .filterIsInstance<Activity>()
                .firstOrNull()
                ?.window
            if (window != null) {
                val controller = WindowInsetsControllerCompat(window, view)
                controller.isAppearanceLightStatusBars = !dark
                controller.isAppearanceLightNavigationBars = !dark
            }
        }
    }
    CompositionLocalProvider(LocalShuaColors provides bundle.extra) {
        MaterialTheme(
            colorScheme = bundle.colorScheme,
            typography = shuaTypography(
                titleFont = bundle.extra.titleFont,
                bodyFont = bundle.extra.bodyFont,
                weightBoost = bundle.extra.titleWeightBoost
            ),
            shapes = bundle.shapes
        ) {
            CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides bundle.colorScheme.onSurface,
                content = content
            )
        }
    }
}
