@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.examhelper.shua.ui.study

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.examhelper.shua.data.model.ChatTurn
import com.examhelper.shua.ui.LocalRootOverlayHost
import com.examhelper.shua.ui.theme.Markdown
import com.examhelper.shua.ui.theme.Latex
import com.examhelper.shua.ui.theme.monoStyle
import com.examhelper.shua.ui.theme.safeBottomPadding
import com.examhelper.shua.ui.theme.serifTitle
import com.examhelper.shua.ui.theme.shuaColors
import com.examhelper.shua.ui.sound.Haptics
import kotlinx.coroutines.launch

/**
 * 做题页顶栏常驻的「问 AI」按钮。
 *
 * 有字面标签而不是纯图标：这是本页唯一会花钱调模型的入口，用户必须一眼看见。
 * 用 compact 时只留图标 + 短标签，避免小屏顶栏被挤爆。
 */
@Composable
fun AskAiButton(compact: Boolean, active: Boolean, onClick: () -> Unit) {
    val extra = shuaColors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val highlighted = active || pressed
    val bg = if (highlighted) extra.terracotta else extra.terracottaSoft
    val fg = if (highlighted) MaterialTheme.colorScheme.onPrimary else extra.terracotta
    Row(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = {
                    Haptics.tap()
                    onClick()
                }
            )
            .padding(horizontal = if (compact) 8.dp else 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Filled.AutoAwesome,
            contentDescription = "问 AI",
            tint = fg,
            modifier = Modifier.size(15.dp)
        )
        if (!compact) {
            Spacer(Modifier.width(4.dp))
            Text("问 AI", style = MaterialTheme.typography.labelMedium, color = fg)
        }
    }
}

/**
 * 问 AI 面板的最小状态。
 *
 * 刻意不直接吃 [StudyUiState]：首页也要用同一个面板（题库列表页问 AI），
 * 但它没有「当前题目 / 深度解题」这些概念。抽成小结构体后两处共用一套 UI，
 * 样式与交互天然保持一致。
 */
data class AskAiState(
    val chat: List<ChatTurn> = emptyList(),
    val asking: Boolean = false,
    val askStream: String = "",
    val askError: String? = null,
    val askModelName: String? = null,
    /** 深度解题之后的面板提示语；首页没有这层，传 null */
    val deepSolved: Boolean = false,
    /** 副标题提示。null 时按 deepSolved 自动选 */
    val hint: String? = null,
    /** 输入框占位提示 */
    val placeholder: String = "追问这道题…"
)

internal fun shouldAnimateToNewMessage(
    oldCount: Int,
    newCount: Int,
    asking: Boolean
): Boolean = newCount > oldCount && !asking

/**
 * 问 AI 抽屉自由拖拽吸附物理判定（纯 JVM 可测）。
 * - 低拉 / 快速下甩 → 收起关闭
 * - 高拉 / 快速上甩 → 自动全屏
 * - 其余 → 自由停在用户松手的高度
 */
internal object AskAiSheetPhysics {
    const val DEFAULT_FRACTION = 0.62f
    const val MIN_FREE_FRACTION = 0.32f
    const val DISMISS_THRESHOLD = 0.30f
    const val FULLSCREEN_THRESHOLD = 0.78f
    const val FLING_VELOCITY_PX = 1200f

    sealed interface SheetSnapTarget {
        data object Dismiss : SheetSnapTarget
        data object Fullscreen : SheetSnapTarget
        data class Free(val fraction: Float) : SheetSnapTarget
    }

    fun resolveTarget(fraction: Float, velocityPxPerSec: Float): SheetSnapTarget = when {
        velocityPxPerSec > FLING_VELOCITY_PX || fraction < DISMISS_THRESHOLD -> SheetSnapTarget.Dismiss
        velocityPxPerSec < -FLING_VELOCITY_PX || fraction > FULLSCREEN_THRESHOLD -> SheetSnapTarget.Fullscreen
        else -> SheetSnapTarget.Free(fraction.coerceIn(MIN_FREE_FRACTION, FULLSCREEN_THRESHOLD))
    }
}

/**
 * 问 AI 自由高度抽屉宿主（首页与做题页共用）：
 * - 独立 Dialog Window 开启 adjustResize + 外层 imePadding，长输出时输入框始终紧贴键盘上方；
 * - 顶部把手与标题区支持纵向自由拖拽调节高度：高拉自动全屏、低拉自动收起，带流畅弹簧动画。
 */
@Composable
fun AskAiSheetHost(
    state: AskAiState,
    onAsk: (String) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    val overlayHost = LocalRootOverlayHost.current
    val curState by rememberUpdatedState(state)
    val curOnAsk by rememberUpdatedState(onAsk)
    val curOnClear by rememberUpdatedState(onClear)
    val curOnDismiss by rememberUpdatedState(onDismiss)

    val overlayContent: @Composable () -> Unit = {
        AskAiSheetContent(
            state = curState,
            onAsk = curOnAsk,
            onClear = curOnClear,
            onDismiss = curOnDismiss
        )
    }

    if (overlayHost != null) {
        SideEffect { overlayHost.content.value = overlayContent }
        DisposableEffect(overlayHost) {
            onDispose { overlayHost.content.value = null }
        }
    } else {
        overlayContent()
    }
}

@Composable
private fun AskAiSheetContent(
    state: AskAiState,
    onAsk: (String) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val heightFraction = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }

    val snapSpec = remember {
        spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
    }

    LaunchedEffect(Unit) {
        heightFraction.animateTo(AskAiSheetPhysics.DEFAULT_FRACTION, snapSpec)
        Haptics.settle()
    }

    fun animateDismiss() {
        if (closing) return
        closing = true
        Haptics.tap()
        scope.launch {
            try {
                heightFraction.animateTo(0f, snapSpec)
            } finally {
                onDismiss()
            }
        }
    }

    fun toggleFullscreen() {
        Haptics.tap()
        val target = if (heightFraction.value > 0.90f) AskAiSheetPhysics.DEFAULT_FRACTION else 1f
        scope.launch {
            heightFraction.animateTo(target, snapSpec)
            Haptics.settle()
        }
    }

    BackHandler(onBack = ::animateDismiss)

    val imeBottomPx = WindowInsets.ime.getBottom(density)
    val imeOpen = imeBottomPx > 0
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
    ) {
        val availH = maxHeight
        val availHPx = with(density) { availH.toPx().coerceAtLeast(1f) }
        val frac = heightFraction.value.coerceIn(0f, 1f)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.42f * frac))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = ::animateDismiss
                )
        )

        val sheetHeight = if (imeOpen && !closing) {
            maxOf(availH * frac, minOf(availH, 320.dp)).coerceAtMost(availH)
        } else {
            (availH * frac).coerceAtMost(availH)
        }
        val fullProgress = ((frac - 0.85f) / 0.15f).coerceIn(0f, 1f)
        val cornerRadius = (24f * (1f - fullProgress)).dp
        val topSafe = statusTop * ((frac - 0.82f) / 0.18f).coerceIn(0f, 1f)
        val bottomInset = if (imeOpen) 6.dp else maxOf(navBottom, 10.dp)

        val dragState = rememberDraggableState { deltaY ->
            val next = (heightFraction.value - deltaY / availHPx).coerceIn(0.05f, 1f)
            scope.launch { heightFraction.snapTo(next) }
        }

        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(sheetHeight),
            shape = RoundedCornerShape(topStart = cornerRadius, topEnd = cornerRadius),
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 12.dp
        ) {
            AskAiPanel(
                state = state,
                onAsk = onAsk,
                onClear = onClear,
                onDismiss = ::animateDismiss,
                isFullscreen = frac > 0.90f,
                onToggleFullscreen = ::toggleFullscreen,
                bottomInset = bottomInset,
                headerModifier = Modifier
                    .padding(top = topSafe)
                    .draggable(
                        orientation = Orientation.Vertical,
                        state = dragState,
                        onDragStopped = { velocity ->
                            when (val target = AskAiSheetPhysics.resolveTarget(heightFraction.value, velocity)) {
                                AskAiSheetPhysics.SheetSnapTarget.Dismiss -> animateDismiss()
                                AskAiSheetPhysics.SheetSnapTarget.Fullscreen -> {
                                    scope.launch {
                                        heightFraction.animateTo(1f, snapSpec)
                                        Haptics.settle()
                                    }
                                }
                                is AskAiSheetPhysics.SheetSnapTarget.Free -> {
                                    scope.launch {
                                        heightFraction.animateTo(target.fraction, snapSpec)
                                        Haptics.settle()
                                    }
                                }
                            }
                        }
                    )
            )
        }
    }
}

/**
 * 追问面板（内容组件，由 [AskAiSheetHost] 承载）。
 *
 * 深度解题之后这里就是"继续问"的入口，也可以不深度解题直接问。对话按题目持久化，
 * 切题时只切换当前题目的历史，不会把上一题的上下文带进来聊错。
 */
@Composable
fun AskAiPanel(
    state: AskAiState,
    onAsk: (String) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
    isFullscreen: Boolean = false,
    onToggleFullscreen: (() -> Unit)? = null,
    bottomInset: androidx.compose.ui.unit.Dp? = null,
    headerModifier: Modifier = Modifier
) {
    val extra = shuaColors
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val inputBringIntoView = remember { BringIntoViewRequester() }
    var previousChatCount by remember { mutableIntStateOf(state.chat.size) }
    val imeOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    // 完整消息只触发一次滚动；流式输出另走节流，避免每个 token 重启动画。
    LaunchedEffect(state.chat.size, state.asking) {
        val shouldAnimate = shouldAnimateToNewMessage(previousChatCount, state.chat.size, state.asking)
        previousChatCount = state.chat.size
        if (shouldAnimate) {
            listState.animateScrollToItem(state.chat.lastIndex)
        }
    }
    LaunchedEffect(state.asking, state.askStream.length / 80) {
        if (state.asking && state.askStream.isNotBlank()) {
            listState.scrollToItem(state.chat.size.coerceAtLeast(0))
        }
    }
    LaunchedEffect(imeOpen) {
        if (imeOpen && state.chat.isNotEmpty()) {
            listState.scrollToItem(state.chat.lastIndex)
        }
    }

    val send = {
        val text = input.trim()
        if (text.isNotEmpty() && !state.asking) {
            onAsk(text)
            input = ""
        }
    }

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val resolvedBottom = bottomInset ?: maxOf(navBottom, 10.dp)

    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .padding(bottom = resolvedBottom)
    ) {
        // 可拖拽顶部把手 + 标题栏
        Column(modifier = Modifier.fillMaxWidth().then(headerModifier)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier
                        .width(38.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.32f))
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("问 AI", style = serifTitle(18.sp, FontWeight.Medium))
                Spacer(Modifier.width(8.dp))
                // 模型名可能很长（名称+模型），限宽省略，别把标题挤掉
                Text(
                    text = state.askModelName ?: "未配置模型",
                    style = monoStyle(12.sp, FontWeight.Medium),
                    color = extra.terracotta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(Modifier.weight(1f))
                if (onToggleFullscreen != null) {
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onToggleFullscreen)
                            .padding(6.dp)
                    ) {
                        Icon(
                            if (isFullscreen) Icons.Filled.CloseFullscreen else Icons.Filled.OpenInFull,
                            contentDescription = if (isFullscreen) "还原高度" else "全屏展开",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                if (state.chat.isNotEmpty() && !state.asking) {
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onClear)
                            .padding(6.dp)
                    ) {
                        Icon(
                            Icons.Filled.DeleteOutline,
                            contentDescription = "清空对话",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.padding(top = 2.dp))
            Text(
                state.hint ?: if (state.deepSolved) "已深度解题，可以继续追问考点、易错点或相似题"
                else "就当前这道题提问，例如「为什么不选 C」「这题考的什么」",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.padding(top = 8.dp))
        }

        // ---- 对话区 ----
        if (state.chat.isEmpty() && !state.asking) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "还没有提问",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(state.chat) { _, turn ->
                    ChatBubble(turn)
                }
                if (state.asking) {
                    item {
                        // 流式输出：正文到达后就地渲染成气泡，逐字增长；
                        // 还没收到第一段正文时显示「思考中」+ 呼吸圆点，避免看起来卡死
                        if (state.askStream.isNotBlank()) {
                            ChatBubble(ChatTurn("assistant", state.askStream))
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(13.dp),
                                    strokeWidth = 2.dp,
                                    color = extra.terracotta
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "模型思考中…",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = extra.terracotta
                                )
                            }
                        }
                    }
                }
            }
        }

        state.askError?.let {
            Spacer(Modifier.padding(top = 8.dp))
            Text(
                it,
                style = MaterialTheme.typography.labelSmall,
                color = extra.sage,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.padding(top = 10.dp))
        // ---- 输入区 ----
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.bringIntoViewRequester(inputBringIntoView)
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it.take(500) },
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged {
                        if (it.isFocused) scope.launch { inputBringIntoView.bringIntoView() }
                    },
                placeholder = {
                    Text(state.placeholder, style = MaterialTheme.typography.bodySmall)
                },
                textStyle = MaterialTheme.typography.bodyMedium,
                shape = RoundedCornerShape(14.dp),
                maxLines = 3,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() })
            )
            Spacer(Modifier.width(8.dp))
            val enabled = input.isNotBlank() && !state.asking
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(if (enabled) extra.terracotta else MaterialTheme.colorScheme.surfaceVariant)
                    .clickable(enabled = enabled) { send() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.Send,
                    contentDescription = "发送",
                    tint = if (enabled) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
        Spacer(Modifier.padding(top = 8.dp))
        Text(
            "关闭",
            style = monoStyle(12.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onDismiss)
                .padding(horizontal = 12.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun ChatBubble(turn: ChatTurn) {
    val extra = shuaColors
    val isUser = turn.isUser
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Box(
            Modifier
                .fillMaxWidth(if (isUser) 0.86f else 1f)
                .clip(
                    RoundedCornerShape(
                        topStart = 14.dp,
                        topEnd = 14.dp,
                        bottomStart = if (isUser) 14.dp else 4.dp,
                        bottomEnd = if (isUser) 4.dp else 14.dp
                    )
                )
                .background(if (isUser) extra.terracottaSoft else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                .padding(horizontal = 12.dp, vertical = 9.dp)
        ) {
            if (isUser) {
                Text(turn.text, style = MaterialTheme.typography.bodyMedium)
            } else {
                // 模型回答常带 Markdown 与 $公式$，交给 Markdown 渲染器统一处理
                // （Markdown 内部会把公式段落转交 Latex 渲染，两者混排表现一致）
                Markdown.MarkdownText(
                    text = turn.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    tight = true
                )
            }
        }
    }
}
