package com.examhelper.shua.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * 统一页面顶栏。
 *
 * 视觉规范：
 * - **圆角矩形**（16dp），实心暖纸卡面 + 极细奶油边 + 极轻外阴影；
 * - 与底部 Dock 的液态玻璃刻意区分：这里是"实体纸卡"，不透明、无毛玻璃；
 * - 标题衬线 SemiBold 20sp，**只保留标题本身**，不放副标题说明文字（统计/进度等
 *   信息请用 [BarMeta] 放在栏下的内容区里，保持全站顶栏一致）；
 * - 需配合页面根部的 [safeTopPadding] 使用（本组件只管视觉，不管状态栏内边距）。
 */
@Composable
fun CompactTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    val extra = shuaColors
    if (extra.dockedChrome) {
        Column(Modifier.fillMaxWidth()) {
            TopBarContent(
                title,
                onBack,
                leadingInset = 10.dp,
                modifier = Modifier.heightIn(min = 54.dp).padding(start = 8.dp, end = 14.dp),
                actions = actions
            )
            HorizontalDivider(thickness = extra.borderWidth, color = extra.creamLineStrong)
        }
        return
    }
    val barShape = RoundedCornerShape(if (extra.style == UiStyle.WARM_PAPER && !extra.isCustom) 16.dp else extra.cardRadius)
    val barBorder = if (extra.style == UiStyle.WARM_PAPER && !extra.isCustom) extra.creamLine else extra.creamLineStrong
    TopBarContent(
        title,
        onBack,
        leadingInset = 14.dp,
        modifier = Modifier
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .shadow(
                elevation = if (extra.flatSurface) 0.dp else if (extra.style == UiStyle.WARM_PAPER && !extra.isCustom) 3.dp else 2.dp,
                shape = barShape,
                clip = false,
                ambientColor = extra.shadowAmbient,
                spotColor = extra.shadowSpot
            )
            .clip(barShape)
            .background(MaterialTheme.colorScheme.surface)
            .then(
                if (extra.useGlass) {
                    Modifier.background(
                        Brush.verticalGradient(
                            0f to Color.White.copy(alpha = if (extra.isDark) 0.04f else 0.5f),
                            1f to Color.Transparent
                        )
                    )
                } else Modifier
            )
            .border(extra.borderWidth, barBorder, barShape)
            .heightIn(min = 58.dp)
            .padding(start = 6.dp, end = 16.dp),
        actions = actions
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TopBarContent(
    title: String,
    onBack: (() -> Unit)?,
    leadingInset: Dp,
    modifier: Modifier,
    actions: @Composable RowScope.() -> Unit
) {
    val titleLines = if (LocalDensity.current.fontScale >= 1.25f) 2 else 1
    Layout(
        modifier = Modifier.fillMaxWidth().then(modifier),
        content = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onBack == null) {
                    Spacer(Modifier.width(leadingInset))
                } else {
                    IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                            modifier = Modifier.size(22.dp),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                Text(
                    title,
                    style = serifTitle(21.sp, FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = titleLines,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.End,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) { actions() }
        }
    ) { (titleRow, actionRow), constraints ->
        val width = constraints.maxWidth
        val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val actionPlaceable = actionRow.measure(childConstraints)
        val gap = if (actionPlaceable.width > 0) 6.dp.roundToPx() else 0
        val remaining = (width - actionPlaceable.width - gap).coerceAtLeast(0)
        val leadingWidth = if (onBack == null) leadingInset else 40.dp
        val minTitleWidth = minOf(
            titleRow.maxIntrinsicWidth(constraints.maxHeight),
            leadingWidth.roundToPx() + 64.sp.toPx().roundToInt()
        )
        val stack = actionPlaceable.height > 0 && remaining < minTitleWidth
        val titlePlaceable = titleRow.measure(childConstraints.copy(maxWidth = if (stack) width else remaining))
        val contentHeight = if (stack) {
            titlePlaceable.height + actionPlaceable.height + 8.dp.roundToPx()
        } else {
            maxOf(titlePlaceable.height, actionPlaceable.height)
        }
        val height = constraints.constrainHeight(contentHeight)
        layout(width, height) {
            if (stack) {
                titlePlaceable.placeRelative(0, 0)
                actionPlaceable.placeRelative(width - actionPlaceable.width, titlePlaceable.height + 4.dp.roundToPx())
            } else {
                titlePlaceable.placeRelative(0, (height - titlePlaceable.height) / 2)
                actionPlaceable.placeRelative(width - actionPlaceable.width, (height - actionPlaceable.height) / 2)
            }
        }
    }
}

/**
 * 顶栏下的一行元信息（统计 / 进度 / 计时）：从旧副标题里搬出来的必要信息，
 * 放在内容区首行，左右内边距与卡片对齐。
 */
@Composable
fun BarMeta(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp).then(modifier)) { content() }
}

/** 常用形态：一行等宽小字 */
@Composable
fun BarMetaText(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = monoStyle(12.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}
