package com.examhelper.shua.ui.theme

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack

/*
 * 苹果 iOS 液态玻璃（Liquid Glass）实现层。
 *
 * Android 没有真正的"背景模糊"API，这里用 4 层叠加还原视觉：
 *  1. 背后的暖色模糊装饰（API 31+ 用 RenderEffect 真模糊，低版本退化为柔和渐变）
 *  2. 半透明白内衬 fill
 *  3. 顶部到中部的内发光（模拟玻璃倒角的高光衰减）
 *  4. 1px 白色高光描边 + 柔和外阴影
 */

private val GlassShape = RoundedCornerShape(22.dp)

/** API 31+ 才有 RenderEffect 真模糊；低版本退化成半透明填充 */
private val supportsBlur: Boolean get() = Build.VERSION.SDK_INT >= 31

/**
 * 液态玻璃容器：毛玻璃 + 半透明白内衬 + 白高光边 + 内发光立体倒角。
 */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = GlassShape,
    elevation: Dp = 10.dp,
    fillAlpha: Float = 1f,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val extra = shuaColors
    val resolvedShape = if (extra.style == UiStyle.WARM_PAPER && !extra.isCustom) shape else RoundedCornerShape(extra.cardRadius)
    var base = if (!extra.useGlass) {
        val resolvedElevation = if (extra.flatSurface) 0.dp else minOf(elevation, 4.dp)
        modifier
            .then(
                if (resolvedElevation > 0.dp) {
                    Modifier.shadow(
                        elevation = resolvedElevation,
                        shape = resolvedShape,
                        clip = false,
                        ambientColor = extra.shadowAmbient,
                        spotColor = extra.shadowSpot
                    )
                } else Modifier
            )
            .clip(resolvedShape)
            .background(MaterialTheme.colorScheme.surface)
            .border(extra.borderWidth, extra.creamLineStrong, resolvedShape)
    } else {
        val baseFillAlpha = if (extra.isCustom) extra.glassAlpha else extra.glassFill.alpha
        val fill = extra.glassFill.copy(alpha = (baseFillAlpha * fillAlpha).coerceIn(0.35f, 1f))
        modifier
            .shadow(
                elevation = elevation,
                shape = resolvedShape,
                clip = false,
                ambientColor = extra.shadowAmbient,
                spotColor = extra.shadowSpot
            )
            .clip(resolvedShape)
            .background(fill)
            .background(
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = if (extra.isDark) 0.06f else 0.42f),
                    0.45f to Color.Transparent,
                    1f to Color.White.copy(alpha = if (extra.isDark) 0.02f else 0.10f)
                )
            )
            .border(
                width = extra.borderWidth,
                brush = Brush.verticalGradient(
                    0f to extra.glassStroke,
                    1f to extra.glassStroke.copy(alpha = 0.18f)
                ),
                shape = resolvedShape
            )
    }
    if (onClick != null) base = base.clickable(onClick = onClick)
    Column(modifier = base) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            content()
        }
    }
}

/** 实心暖纸卡片（列表里的常规容器，不做玻璃，避免整页过度发白） */
@Composable
fun PaperCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(20.dp),
    container: Color = MaterialTheme.colorScheme.surface,
    borderColor: Color = shuaColors.creamLine,
    elevation: Dp = 1.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val extra = shuaColors
    val resolvedShape = if (extra.style == UiStyle.WARM_PAPER && !extra.isCustom) shape else RoundedCornerShape(extra.cardRadius)
    val resolvedElevation = if (extra.flatSurface) 0.dp else elevation
    val resolvedBorder = if (borderColor == extra.creamLine && extra.flatSurface) extra.creamLineStrong else borderColor
    val resolvedContainer = if (
        extra.backgroundImageFile != null && extra.useGlass && container == MaterialTheme.colorScheme.surface
    ) {
        container.copy(alpha = extra.glassAlpha.coerceIn(0.68f, 1f))
    } else {
        container
    }
    var base = modifier
        .then(
            if (resolvedElevation > 0.dp) {
                Modifier.shadow(
                    resolvedElevation,
                    resolvedShape,
                    clip = false,
                    ambientColor = extra.shadowAmbient,
                    spotColor = extra.shadowSpot
                )
            } else Modifier
        )
        .clip(resolvedShape)
        .background(resolvedContainer)
        .border(extra.borderWidth, resolvedBorder, resolvedShape)
    if (onClick != null) base = base.clickable(onClick = onClick)
    Column(modifier = base) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            content()
        }
    }
}

/** 页面级顶部安全区：防止被安卓状态栏 / 水滴屏 / 摄像头遮挡 */
@Composable
fun Modifier.safeTopPadding(minTop: Dp = 16.dp): Modifier {
    val inset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    return this.padding(top = if (inset > minTop) inset else minTop)
}

/** 底部安全区：适配全面屏手势横条 */
@Composable
fun Modifier.safeBottomPadding(minBottom: Dp = 14.dp): Modifier {
    val pad = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
    return this.padding(bottom = if (pad > minBottom) pad else minBottom)
}

/** 历史别名：顶栏已统一为实体圆角纸卡（见 CompactTopBar），此处保留入口便于迁移 */
@Composable
fun GlassTopBar(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) = CompactTopBar(title = title, onBack = onBack, actions = actions)

/** 小圆角语义标签：正确 / 错误 / 提示 / 标注 */
@Composable
fun SemanticChip(
    text: String,
    tone: ChipTone = ChipTone.Neutral,
    modifier: Modifier = Modifier
) {
    val extra = shuaColors
    val (bg, fg) = when (tone) {
        ChipTone.Neutral -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
        ChipTone.Brand -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        ChipTone.Sage -> extra.sageSoft to extra.sage
        ChipTone.Amber -> extra.amberSoft to extra.amber
        ChipTone.Verdant -> extra.verdantSoft to extra.verdant
    }
    val chipShape = RoundedCornerShape(extra.chipRadius)
    Box(
        modifier
            .clip(chipShape)
            .background(bg)
            .then(
                if (extra.flatSurface) Modifier.border(0.75.dp, fg.copy(alpha = 0.35f), chipShape)
                else Modifier
            )
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = fg, maxLines = 1)
    }
}

enum class ChipTone { Neutral, Brand, Sage, Amber, Verdant }

/** 章节 / 分组小标题：衬线 + 细分隔线 */
@Composable
fun SectionLabel(
    text: String,
    modifier: Modifier = Modifier,
    trailing: String? = null
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text,
            style = serifTitle(15.sp, FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (trailing != null) {
            Text(
                trailing,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline
            )
        }
    }
}

/** 圆形玻璃按钮（免填充的图标动作） */
@Composable
fun GlassIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    containerColor: Color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
    borderColor: Color = shuaColors.creamLine
) {
    val extra = shuaColors
    val btnShape: Shape = if (extra.flatSurface) RoundedCornerShape(extra.cardRadius) else CircleShape
    Box(
        modifier
            .size(36.dp)
            .clip(btnShape)
            .background(containerColor)
            .border(extra.borderWidth, if (extra.flatSurface && borderColor == extra.creamLine) extra.creamLineStrong else borderColor, btnShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(18.dp), tint = tint)
    }
}

/** 暖纸装饰背景：给玻璃层提供可模糊的底纹 */
@Composable
fun ParchmentBackdrop(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val extra = shuaColors
    val bgModifier = if (extra.topGlowAlpha <= 0f) {
        modifier
    } else {
        modifier.background(
            Brush.verticalGradient(
                listOf(
                    extra.terracotta.copy(alpha = extra.topGlowAlpha),
                    Color.Transparent,
                    extra.amber.copy(alpha = extra.topGlowAlpha * 0.6f)
                )
            )
        )
    }
    Box(bgModifier) {
        content(this)
    }
}

/** 以应用缩放后的 dp 判断窄屏。 */
@Composable
fun isCompactWidth(): Boolean {
    val configuration = LocalConfiguration.current
    val systemDensity = configuration.densityDpi / 160f
    val appWidth = configuration.screenWidthDp * systemDensity / LocalDensity.current.density
    return appWidth < 380f
}

/** 等距数据文本（分数、时长、token 数） */
@Composable
fun MonoText(
    text: String,
    modifier: Modifier = Modifier,
    size: androidx.compose.ui.unit.TextUnit = 13.sp,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    weight: FontWeight = FontWeight.Medium
) {
    Text(text, modifier = modifier, style = monoStyle(size, weight), color = color)
}
