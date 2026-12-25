package com.examhelper.shua.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import kotlinx.coroutines.launch
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.examhelper.shua.ui.sound.Haptics
import kotlin.math.roundToInt

/*
 * 液态玻璃 Dock —— 按 Kyant0/AndroidLiquidGlass 的「连续高光 + 光斑跟随」思路重做。
 *
 * 相对旧实现修掉的三件事：
 *  1. **动画卡顿**：旧版每个 tab 各跑 animateDpAsState + animateFloatAsState，页签变化时
 *     8 条动画同时启动、每帧重组 4 个 Column。新版只维护 **一个** 胶囊滑块位置
 *     （单个 Animatable<Float>），页签本身完全静态，动画期间不重组列表。
 *  2. **浅色无高光**：旧版玻璃填充是 0xB8FFFDF8（白底上等于白，看不出边界）。新版叠
 *     四层：暖白半透底 + 顶部镜面白带 + 斜向反射光 + 1dp 渐变白描边，并使用暖赤陶
 *     作为底衬色，白纸上也能读出厚度与高光。
 *  3. **长按滑动切换**：长按 400ms 后胶囊吸附到手指所在格（短促震动），拖动时胶囊连续
 *     跟手、每跨一格给一次轻触感，松手切到该 tab。同一节点上并行挂了 tap 手势，快速
 *     点击仍是普通切换。
 */

data class DockTab(val route: String, val label: String, val icon: ImageVector)

private val DockShape = RoundedCornerShape(26.dp)
private val PillShape = RoundedCornerShape(20.dp)
private val DockHeight = 64.dp

/** 主 Tab 页面切换使用与 Dock 胶囊相同的弹簧参数，避免页面与按钮各弹各的。 */

@Composable
fun LiquidDock(
    tabs: List<DockTab>,
    currentRoute: String?,
    bottomInset: Dp,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val extra = shuaColors
    val density = LocalDensity.current
    val selectedIndex = tabs.indexOfFirst { it.route == currentRoute }.coerceAtLeast(0)

    // 手势闭包（pointerInput）只在 key 变化时重建，若直接捕获 currentRoute / onSelect，
    // 拿到的是首次组合时的陈旧值。这里用 rememberUpdatedState 保证读到的永远是最新值。
    val currentRouteState = rememberUpdatedState(currentRoute)
    val onSelectState = rememberUpdatedState(onSelect)

    val outerModifier = if (extra.dockedChrome) {
        modifier.fillMaxWidth()
    } else {
        modifier
            .fillMaxWidth()
            .padding(
                start = 14.dp,
                end = 14.dp,
                bottom = if (bottomInset > 14.dp) bottomInset else 14.dp
            )
    }
    val dockShape = if (extra.style == UiStyle.WARM_PAPER && !extra.isCustom) DockShape else RoundedCornerShape(extra.cardRadius)
    val pillShape = if (extra.style == UiStyle.WARM_PAPER && !extra.isCustom) PillShape else RoundedCornerShape((extra.cardRadius - 2.dp).coerceAtLeast(4.dp))
    val containerModifier = if (extra.dockedChrome) {
        val bg = if (extra.useGlass) MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
        else MaterialTheme.colorScheme.surface
        Modifier
            .fillMaxWidth()
            .background(bg)
            .padding(bottom = bottomInset)
            .height(58.dp)
    } else if (!extra.useGlass) {
        Modifier
            .fillMaxWidth()
            .height(DockHeight)
            .shadow(
                elevation = 8.dp,
                shape = dockShape,
                clip = false,
                ambientColor = extra.shadowAmbient,
                spotColor = extra.shadowSpot
            )
            .clip(dockShape)
            .background(Brush.verticalGradient(listOf(extra.dockBgTop, extra.dockBgBottom)))
            .border(extra.borderWidth, extra.creamLineStrong, dockShape)
    } else {
        Modifier
            .fillMaxWidth()
            .height(DockHeight)
            .shadow(
                elevation = 16.dp,
                shape = dockShape,
                clip = false,
                ambientColor = if (extra.style == UiStyle.WARM_PAPER) Color(0x2B4A3A22) else extra.shadowAmbient,
                spotColor = if (extra.style == UiStyle.WARM_PAPER) Color(0x403A2C18) else extra.shadowSpot
            )
            .clip(dockShape)
            // ① 玻璃本体：提高不透明度 + 内层高斯模糊柔光，保持通透感同时避免底层文字透出干扰
            .background(
                Brush.verticalGradient(
                    listOf(extra.dockBgTop, extra.dockBgBottom)
                )
            )
            // ② 顶部镜面高光带（浅色下这一层才是"玻璃感"的来源）
            .background(
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = if (extra.isDark) 0.14f else 0.92f),
                    0.30f to Color.White.copy(alpha = if (extra.isDark) 0.04f else 0.28f),
                    0.62f to Color.Transparent,
                    1f to extra.terracotta.copy(alpha = if (extra.isDark) 0.05f else 0.10f)
                )
            )
            // ③ 渐变描边：上缘纯白、下缘暖赤陶，模拟凸面折射
            .border(
                1.dp,
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = if (extra.isDark) 0.26f else 1f),
                        extra.terracotta.copy(alpha = if (extra.isDark) 0.12f else 0.18f),
                        Color.White.copy(alpha = if (extra.isDark) 0.10f else 0.60f)
                    )
                ),
                dockShape
            )
    }

    Box(outerModifier) {
        BoxWithConstraints(containerModifier) {
            val cellW = maxWidth / tabs.size
            // 为选中时的放大留出空间，五栏与大字组合下也能显示完整标签。
            val longestLabel = tabs.maxOf { it.label.length }.coerceAtLeast(1)
            val labelSize = with(density) {
                (cellW * 0.86f / longestLabel).toSp().value.coerceAtMost(10f).sp
            }
            val cellPx = with(density) { cellW.toPx() }
            val pillW = cellW - 8.dp
            val scope = rememberCoroutineScope()

            if (extra.dockedChrome) {
                HorizontalDivider(
                    modifier = Modifier.align(Alignment.TopCenter),
                    thickness = extra.borderWidth,
                    color = extra.creamLineStrong
                )
            } else if (extra.useGlass) {
                // 内层高斯模糊柔光层（API 31+ 硬件 RenderEffect 高斯模糊），只柔化玻璃底衬，不影响前景图标锐度
                Box(
                    Modifier
                        .matchParentSize()
                        .blur(12.dp)
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    extra.terracotta.copy(alpha = if (extra.isDark) 0.08f else 0.06f),
                                    Color.White.copy(alpha = if (extra.isDark) 0.06f else 0.24f),
                                    extra.amber.copy(alpha = if (extra.isDark) 0.07f else 0.05f)
                                )
                            )
                        )
                )
            }

            val pillX = remember { Animatable(0f) }
            val liftProgress = remember { Animatable(0f) }
            var lifted by remember { mutableStateOf(false) }
            var snapIndex by remember { mutableIntStateOf(-1) }
            // 手指当前位置（px），长按拖动时直接驱动 pillX.snapTo，避免松手时坐标跳变
            var fingerPx by remember { mutableFloatStateOf(0f) }
            val effectiveIndex = if (snapIndex >= 0) snapIndex else selectedIndex
            val target = effectiveIndex * cellPx
            val maxPillX = cellPx * (tabs.size - 1).coerceAtLeast(0)

            fun dragPillXFor(px: Float): Float = (px - cellPx / 2f).coerceIn(0f, maxPillX)

            LaunchedEffect(lifted) {
                liftProgress.animateTo(
                    if (lifted) 1f else 0f,
                    spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessHigh)
                )
            }

            LaunchedEffect(target, lifted) {
                if (!lifted) {
                    pillX.animateTo(
                        target,
                        spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessHigh)
                    )
                }
            }

            // 胶囊/顶线滑块（唯一的动画元素）
            if (extra.dockedChrome && extra.flatSurface) {
                Box(
                    Modifier
                        .graphicsLayer {
                            val lift = liftProgress.value
                            translationX = pillX.value
                            scaleX = 1f + 0.08f * lift
                        }
                        .padding(horizontal = 14.dp)
                        .width((cellW - 28.dp).coerceAtLeast(16.dp))
                        .height(3.dp)
                        .background(extra.terracottaDeep)
                )
            } else {
                val pillModifier = Modifier
                    .graphicsLayer {
                        val lift = liftProgress.value
                        translationX = pillX.value
                        translationY = -2.5.dp.toPx() * lift
                        scaleX = 1f + 0.08f * lift
                        scaleY = 1f + 0.12f * lift
                    }
                    .padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)
                    .width(pillW)
                    .fillMaxHeight()
                    .clip(pillShape)
                    .background(extra.dockPillFill)
                Box(
                    if (extra.useGlass && !extra.dockedChrome) {
                        pillModifier
                            // 斜向镜面反射
                            .background(
                                Brush.linearGradient(
                                    0f to Color.White.copy(alpha = if (extra.isDark) 0.18f else 0.95f),
                                    0.45f to Color.White.copy(alpha = if (extra.isDark) 0.04f else 0.25f),
                                    1f to Color.Transparent,
                                    start = Offset.Zero,
                                    end = Offset(220f, 160f)
                                )
                            )
                            .background(
                                Brush.verticalGradient(
                                    0f to extra.terracotta.copy(alpha = 0.22f),
                                    1f to extra.terracotta.copy(alpha = 0.05f)
                                )
                            )
                            .border(
                                1.dp,
                                Brush.verticalGradient(
                                    listOf(
                                        Color.White.copy(alpha = if (extra.isDark) 0.32f else 1f),
                                        extra.terracotta.copy(alpha = 0.24f)
                                    )
                                ),
                                pillShape
                            )
                    } else if (!extra.dockedChrome) {
                        pillModifier.border(1.dp, extra.terracotta.copy(alpha = 0.28f), pillShape)
                    } else {
                        pillModifier
                    }
                )
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .height(if (extra.dockedChrome) 58.dp else DockHeight)
                    // 注意：pointerInput 的 key 必须包含当前路由。否则闭包会一直持有首次
                    // 组合时的 currentRoute（通常是 startDestination="banks"），导致离开题库页
                    // 后点「题库」时 tabs[0].route == 陈旧的 currentRoute 恒为 true，只发震动
                    // 不导航 —— 表现就是「题库 tab 点了没反应」。用 rememberUpdatedState 兜底，
                    // 手势块无需因路由变化而重启，也能读到最新值。
                    .pointerInput(tabs.size, cellPx) {
                        detectTapGestures { offset ->
                            val idx = (offset.x / cellPx).toInt().coerceIn(0, tabs.size - 1)
                            Haptics.tap()
                            if (tabs[idx].route != currentRouteState.value) {
                                onSelectState.value(tabs[idx].route)
                            }
                        }
                    }
                    .pointerInput(tabs.size, cellPx) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { offset ->
                                Haptics.longPress()
                                val idx = (offset.x / cellPx).toInt().coerceIn(0, tabs.size - 1)
                                fingerPx = offset.x.coerceIn(0f, cellPx * tabs.size)
                                lifted = true
                                snapIndex = idx
                                scope.launch { pillX.snapTo(dragPillXFor(fingerPx)) }
                                // 长按起手就切到该按钮，符合"滑到哪个就切哪个"的直觉
                                if (tabs[idx].route != currentRouteState.value) {
                                    onSelectState.value(tabs[idx].route)
                                }
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                fingerPx = (fingerPx + amount.x)
                                    .coerceIn(0f, cellPx * tabs.size)
                                scope.launch { pillX.snapTo(dragPillXFor(fingerPx)) }
                                val idx = (fingerPx / cellPx).toInt()
                                    .coerceIn(0, tabs.size - 1)
                                if (idx != snapIndex) {
                                    snapIndex = idx
                                    Haptics.tick()
                                    if (tabs[idx].route != currentRouteState.value) {
                                        onSelectState.value(tabs[idx].route)
                                    }
                                }
                            },
                            onDragEnd = {
                                lifted = false
                                snapIndex = -1
                                Haptics.tap()
                            },
                            onDragCancel = {
                                lifted = false
                                snapIndex = -1
                            }
                        )
                    },
                verticalAlignment = Alignment.CenterVertically
            ) {
                tabs.forEachIndexed { index, tab ->
                    // 高亮只依赖离散的 effectiveIndex，拖动跨格时才变化一次
                    val highlighted = index == effectiveIndex
                    Column(
                        Modifier
                            .width(cellW)
                            .graphicsLayer {
                                val lift = if (highlighted) liftProgress.value else 0f
                                scaleX = 1f + 0.14f * lift
                                scaleY = 1f + 0.14f * lift
                                translationY = -2.dp.toPx() * lift
                            }
                            .padding(vertical = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // 选中态的放大不能用 size(21/19dp)：改尺寸会触发父级重新测量，
                        // 切 tab 时整排 Icon+Text 都要重排一次。放大改用 graphicsLayer
                        // 缩放，只影响绘制、不参与测量，也不触发重组。
                        Icon(
                            tab.icon,
                            contentDescription = tab.label,
                            modifier = Modifier
                                .size(19.dp)
                                .graphicsLayer {
                                    val s = if (highlighted) 1.1f else 1f
                                    scaleX = s
                                    scaleY = s
                                },
                            tint = if (highlighted) extra.terracottaDeep
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            tab.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = labelSize,
                                lineHeight = labelSize * 1.3f,
                                fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (highlighted) extra.terracottaDeep
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Clip,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                }
            }
        }
    }
}
