@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.examhelper.shua.ui.study

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.examhelper.shua.data.db.Question
import com.examhelper.shua.data.db.QuestionType
import com.examhelper.shua.data.db.StudyMode
import com.examhelper.shua.data.model.ChatTurn
import com.examhelper.shua.data.model.JsonCodec
import com.examhelper.shua.data.model.QuestionChoices
import com.examhelper.shua.data.model.QuestionNote
import com.examhelper.shua.ui.bank.typeLabel
import com.examhelper.shua.ui.editor.QuestionEditDialog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.examhelper.shua.ui.theme.ChipTone
import com.examhelper.shua.ui.theme.SquishyButtonSurface
import com.examhelper.shua.ui.theme.CompactTopBar
import com.examhelper.shua.ui.theme.GlassSurface
import com.examhelper.shua.ui.theme.Markdown
import com.examhelper.shua.ui.theme.Latex
import com.examhelper.shua.ui.theme.MonoText
import com.examhelper.shua.ui.theme.PaperCard
import com.examhelper.shua.ui.theme.SemanticChip
import com.examhelper.shua.ui.theme.isCompactWidth
import com.examhelper.shua.ui.theme.monoStyle
import com.examhelper.shua.ui.theme.serifTitle
import com.examhelper.shua.ui.theme.safeBottomPadding
import com.examhelper.shua.ui.theme.safeTopPadding
import com.examhelper.shua.ui.theme.shuaColors
import com.examhelper.shua.ui.theme.UiStyle

/**
 * 做题界面（Mobile-First 紧凑布局）：
 * 顶部玻璃标题栏 → 细进度条 → 题干卡（限高可滚）→ 选项列表（占满剩余空间可滚）
 * → 底部固定玻璃控制条。目标：题干、选项与答题控制在常见机型上一屏内完成。
 */
@Composable
fun StudyScreen(
    bankId: Long,
    modeName: String,
    onBack: () -> Unit,
    onOpenAiReport: ((Long) -> Unit)? = null
) {
    val vm: StudyViewModel = viewModel()
    val state by vm.state.collectAsState()
    var isAiBank by remember(bankId) { mutableStateOf(false) }
    LaunchedEffect(bankId) {
        isAiBank = com.examhelper.shua.ShuaApp.instance.container.bankRepo.getBank(bankId)?.aiCategory != null
    }
    TrackStudyDuration()
    var showSheet by remember { mutableStateOf(false) }
    var editingQuestion by remember { mutableStateOf<Question?>(null) }
    var addingNoteForId by remember { mutableStateOf<Long?>(null) }
    var editingNoteTarget by remember { mutableStateOf<Pair<Long, QuestionNote>?>(null) }
    var toastMsg by remember { mutableStateOf<String?>(null) }
    val pageScope = rememberCoroutineScope()
    val extra = shuaColors
    val compact = isCompactWidth()
    LaunchedEffect(state.toast) {
        state.toast?.let {
            toastMsg = it
            vm.clearToast()
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeTopPadding()) {
            CompactTopBar(
                title = when (state.mode) {
                    StudyMode.SEQUENTIAL -> "标准做题"
                    StudyMode.SPEED -> "速刷模式"
                    StudyMode.RECITE -> "背题模式"
                    StudyMode.RANDOM -> "随机巩固"
                    StudyMode.EXAM -> "测试模式"
                },
                onBack = onBack
            ) {
                IconAction(
                    icon = Icons.Filled.ContentCut,
                    desc = "斩题",
                    tint = if (state.killed) MaterialTheme.colorScheme.error else extra.inkFaint
                ) { vm.toggleKill() }
                IconAction(
                    icon = if (state.favorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                    desc = "收藏",
                    tint = if (state.favorite) extra.amber else extra.inkFaint
                ) { vm.toggleFavorite() }
                val hasNotes = JsonCodec.decodeNotes(state.session?.question?.notesJson).isNotEmpty()
                IconAction(
                    icon = Icons.Filled.EditNote,
                    desc = "添加笔记",
                    tint = if (hasNotes) extra.amber else extra.inkFaint
                ) {
                    state.session?.question?.let { addingNoteForId = it.id }
                }
                if ((state.session?.total ?: 0) > 1) {
                    IconAction(Icons.Filled.Apps, "答题卡", extra.inkFaint) { showSheet = true }
                }
                if (state.mode == StudyMode.RANDOM) {
                    IconAction(Icons.Filled.Refresh, "重置", extra.inkFaint) { vm.resetRandom() }
                }
                // 常驻「问 AI」入口：任何时候都能就当前题目提问
                AskAiButton(compact = compact, active = state.askOpen) {
                    if (state.askOpen) {
                        vm.closeAsk()
                    } else {
                        vm.toggleAsk()
                    }
                }
            }

            when {
                state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }

                state.session?.finished == true -> FinishedView(
                    mode = state.mode,
                    total = state.session?.total ?: 0,
                    wrongCount = state.roundWrongCount,
                    wrongOnly = state.roundWrongOnly,
                    onBack = onBack,
                    onRestart = if (state.mode == StudyMode.RANDOM) vm::resetRandom else vm::restart,
                    onBrushWrong = vm::brushRoundWrong,
                    onExitWrong = { vm.dismissRoundWrong(); onBack() },
                    onOpenAiReport = if (isAiBank && onOpenAiReport != null) {
                        { onOpenAiReport(bankId) }
                    } else null
                )

                else -> {
                    val session = state.session
                    // 翻页动画期间把整条「卡片带」冻结在拖动开始那一刻的内容快照上：
                    // reload() 是异步的，若中途换内容，滑出中的卡片会突然变成新题（闪烁）。
                    var frozen by remember { mutableStateOf(false) }
                    var snapCur by remember { mutableStateOf<Question?>(null) }
                    var snapPrev by remember { mutableStateOf<Question?>(null) }
                    var snapNext by remember { mutableStateOf<Question?>(null) }
                    val q = if (frozen) snapCur else session?.question
                    val livePrev = if (frozen) snapPrev else session?.prevQuestion
                    val liveNext = if (frozen) snapNext else session?.nextQuestion

                    // 每道题的作答快照。
                    //
                    // 为什么需要它：翻页动画中途会把「当前卡片」换成相邻题，
                    // 如果那时用的是统一清空过的「未作答态」，那么滑回一道已经做过的题时
                    // 解析会先消失、等 reload() 回来再突然出现 —— 用户看到的
                    // 「上一题已经显示的解答在动画中会丢失」就是这个。
                    // 这里按题目 id 记住作答结果，动画期间按 id 还原。
                    val answerMemo = remember { mutableStateMapOf<Long, StudyUiState>() }
                    val liveQ = session?.question
                    LaunchedEffect(
                        liveQ?.id, state.answered, state.revealed, state.selected,
                        state.textInput, state.correct, state.deepSolved, state.deepStream
                    ) {
                        if (liveQ != null && (state.answered || state.revealed)) {
                            answerMemo[liveQ.id] = state
                        }
                    }

                    // 为某道题构造渲染用的状态：有快照就按快照还原，没有才是干净态
                    fun stateFor(target: Question?): StudyUiState {
                        val memo = target?.let { answerMemo[it.id] }
                        return if (memo != null) state.copy(
                            answered = memo.answered,
                            correct = memo.correct,
                            selected = memo.selected,
                            textInput = memo.textInput,
                            revealed = memo.revealed,
                            deepSolved = memo.deepSolved,
                            deepStream = memo.deepStream,
                            deepError = memo.deepError,
                            deepSolving = false,
                            chat = memo.chat,
                            asking = false,
                            askError = null
                        ) else state.copy(
                            answered = false,
                            correct = null,
                            selected = emptySet(),
                            textInput = "",
                            revealed = state.mode == StudyMode.RECITE,
                            deepSolved = target?.deepSolved ?: false,
                            deepSolving = false,
                            deepError = null,
                            deepStream = "",
                            chat = emptyList(),
                            asking = false,
                            askError = null
                        )
                    }
                    val bodyState = if (frozen) stateFor(q) else state

                    // ---- 细进度条 + 题号 ----
                    val pomodoroCtrl = remember { com.examhelper.shua.ShuaApp.instance.container.pomodoroController }
                    val pomodoroState by pomodoroCtrl.state.collectAsState()
                    DisposableEffect(pomodoroCtrl) {
                        pomodoroCtrl.setStudyDocked(true)
                        onDispose { pomodoroCtrl.setStudyDocked(false) }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${session?.indexInQueue ?: 0} / ${session?.total ?: 0}",
                            style = monoStyle(12.sp, FontWeight.Medium),
                            color = extra.terracotta
                        )
                        Spacer(Modifier.width(10.dp))
                        var showShieldSaved by remember { mutableStateOf(false) }
                        LaunchedEffect(state.streakShieldSavedTick) {
                            if (state.streakShieldSavedTick > 0) {
                                showShieldSaved = true
                                kotlinx.coroutines.delay(2200)
                                showShieldSaved = false
                            }
                        }
                        val activeStreak = if (state.streakRewardEnabled) state.correctStreak else 0
                        ProgressThin(
                            progress = {
                                val total = session?.total ?: 0
                                if (total == 0) 0f else (session?.doneCount ?: 0).toFloat() / total
                            },
                            modifier = Modifier.weight(1f),
                            streak = activeStreak
                        )
                        if (state.streakRewardEnabled && state.correctStreak >= 3) {
                            Spacer(Modifier.width(8.dp))
                            StreakHotPill(
                                streak = state.correctStreak,
                                shieldCount = state.streakShieldCount,
                                shieldSavedActive = showShieldSaved
                            )
                        } else if (state.streakRewardEnabled && showShieldSaved) {
                            Spacer(Modifier.width(8.dp))
                            StreakShieldSavedPill()
                        }
                        state.filterSummary?.let {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                it,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    // ---- 番茄钟常驻小条（22dp，待机态和谐柔和可一键开启，运行态展示倒计时进度）----
                    val pomoActive = pomodoroState.phase.isActive
                    val remProgress = com.examhelper.shua.data.pomodoro.PomodoroEngine
                        .progressRemaining(pomodoroState.remainingMs, pomodoroState.totalDurationMs)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 2.dp)
                            .height(22.dp)
                            .onGloballyPositioned { coords ->
                                val pos = coords.positionInWindow()
                                pomodoroCtrl.updateStudyDockAnchor(
                                    com.examhelper.shua.data.pomodoro.PomodoroDockAnchor(
                                        leftPx = pos.x,
                                        topPx = pos.y,
                                        widthPx = coords.size.width.toFloat(),
                                        heightPx = coords.size.height.toFloat()
                                    )
                                )
                            }
                            .clip(CircleShape)
                            .background(
                                if (pomoActive) extra.terracottaSoft.copy(alpha = 0.52f)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                            )
                            .border(
                                width = 0.75.dp,
                                color = if (pomoActive) extra.terracotta.copy(alpha = 0.28f)
                                else extra.creamLineStrong.copy(alpha = 0.55f),
                                shape = CircleShape
                            )
                            .clickable {
                                com.examhelper.shua.ui.sound.Haptics.tap()
                                pomodoroCtrl.openPanel()
                            }
                            .padding(horizontal = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.Timer,
                            contentDescription = null,
                            tint = if (pomoActive) extra.terracottaDeep else extra.inkFaint,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        if (pomoActive) {
                            Text(
                                when {
                                    pomodoroState.phase.isPaused -> "暂停"
                                    pomodoroState.phase.isBreak -> "休息"
                                    else -> "专注"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium
                                ),
                                color = extra.terracottaDeep,
                                maxLines = 1
                            )
                            Spacer(Modifier.width(8.dp))
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(3.5.dp)
                                    .clip(CircleShape)
                                    .background(extra.terracotta.copy(alpha = 0.18f))
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxWidth(remProgress)
                                        .height(3.5.dp)
                                        .clip(CircleShape)
                                        .background(extra.terracotta)
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                com.examhelper.shua.data.pomodoro.PomodoroEngine
                                    .formatCountdown(pomodoroState.remainingMs),
                                style = monoStyle(11.sp, FontWeight.SemiBold),
                                color = extra.terracottaDeep,
                                maxLines = 1
                            )
                        } else {
                            Text(
                                "番茄专注 · ${pomodoroState.focusMinutes}m",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                "点此开启 ›",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Medium
                                ),
                                color = extra.terracotta,
                                maxLines = 1
                            )
                        }
                    }

                    // ---- 题干 + 选项：左右连续卡片（跟手 + 遮罩）----
                    // 三张卡片常驻成一条「卡片带」：上一题 / 当前 / 下一题。
                    // 拖动时整条带子跟手平移，相邻题从两侧露出，当前卡片带阴影压在
                    // 上面形成遮罩边缘；松手超过阈值才真正切题，否则弹回原位。
                    // 关键点：邻卡内容直接取自 session.prevQuestion / nextQuestion，
                    // 所以动画结束的瞬间内容已经是目标题目，不会出现"先闪一下旧题"。
                    val pageWidth = remember { mutableIntStateOf(0) }
                    val w = pageWidth.intValue.toFloat().coerceAtLeast(1f)
                    var drag by remember { mutableFloatStateOf(0f) }
                    // 按钮切题过渡动画与 ViewModel 同步步进彻底解耦：
                    // 点击立即调用 vm.next()/vm.prev() 更新题号，动画仅作视觉跟随；
                    // 连点时新点击直接中断旧动画并追进到最新目标题，绝不丢步。
                    var outgoingQ by remember { mutableStateOf<Question?>(null) }
                    var outgoingState by remember { mutableStateOf<StudyUiState?>(null) }
                    var transitionDir by remember { mutableIntStateOf(1) }
                    var btnAnimActive by remember { mutableStateOf(false) }
                    var btnAnimGen by remember { mutableIntStateOf(0) }
                    var btnAnimJob by remember { mutableStateOf<Job?>(null) }
                    var lastClickAt by remember { mutableLongStateOf(0L) }
                    val btnProgress = remember { Animatable(0f) }

                    var dragFromX by remember { mutableFloatStateOf(0f) }
                    var dragStartAt by remember { mutableLongStateOf(0L) }
                    var lastMoveAt by remember { mutableLongStateOf(0L) }

                    val pageKey = session?.indexInQueue ?: 0
                    LaunchedEffect(pageKey, session?.question?.id) {
                        if (shouldUnfreezeCard(frozen, snapCur?.id, session?.question?.id)) {
                            // 新题已在位且与快照同题：原子撤掉快照，零闪动
                            Snapshot.withMutableSnapshot {
                                frozen = false
                                drag = 0f
                            }
                        }
                    }
                    // 兜底：万一 pageKey 或题号未变（切题失败 / 卡在队尾），别把用户锁死在快照里
                    LaunchedEffect(frozen) {
                        if (frozen) {
                            kotlinx.coroutines.delay(600)
                            if (frozen) {
                                Snapshot.withMutableSnapshot {
                                    frozen = false
                                    drag = 0f
                                }
                            }
                        }
                    }
                    val canPrev = livePrev != null
                    val canNext = canMoveForward(
                        mode = state.mode,
                        answered = state.answered,
                        revealed = state.revealed,
                        hasNext = liveNext != null
                    )

                    fun runFlip(dir: Int) {
                        val latestState = vm.state.value
                        val latestSession = latestState.session
                        if (dir > 0) {
                            if (!canMoveForward(
                                    mode = latestState.mode,
                                    answered = latestState.answered,
                                    revealed = latestState.revealed,
                                    hasNext = latestSession?.nextQuestion != null
                                )
                            ) return
                            if (latestSession?.nextQuestion == null) {
                                vm.next()
                                return
                            }
                        } else {
                            if ((latestSession?.indexInQueue ?: 1) <= 1) return
                            if (latestSession?.prevQuestion == null) {
                                vm.prev()
                                return
                            }
                        }
                        val now = System.currentTimeMillis()
                        val isBurst = now - lastClickAt < 280L
                        lastClickAt = now
                        val startVal = if (isBurst) 0.52f else 1f
                        val durationMs = if (isBurst) 110 else 210

                        btnAnimJob?.cancel()
                        val gen = ++btnAnimGen
                        btnAnimJob = pageScope.launch(start = CoroutineStart.UNDISPATCHED) {
                            Snapshot.withMutableSnapshot {
                                frozen = false
                                drag = 0f
                                outgoingQ = latestSession?.question
                                outgoingState = latestState
                                transitionDir = dir
                                btnAnimActive = true
                            }
                            btnProgress.snapTo(startVal)
                            if (dir > 0) vm.next() else vm.prev()
                            try {
                                btnProgress.animateTo(
                                    0f,
                                    tween(durationMs, easing = FastOutSlowInEasing)
                                )
                                com.examhelper.shua.ui.sound.Haptics.settle()
                            } finally {
                                if (btnAnimGen == gen) {
                                    Snapshot.withMutableSnapshot {
                                        btnAnimActive = false
                                        outgoingQ = null
                                        outgoingState = null
                                    }
                                }
                            }
                        }
                    }
                    fun flipForward() = runFlip(1)
                    fun flipBackward() = runFlip(-1)

                    Box(
                        Modifier
                            .weight(1f)
                            .onSizeChanged { pageWidth.intValue = it.width }
                            .clipToBounds()
                            .draggable(
                                orientation = Orientation.Horizontal,
                                state = rememberDraggableState { delta ->
                                    if (frozen) return@rememberDraggableState
                                    if (dragStartAt == 0L) {
                                        dragFromX = drag
                                        dragStartAt = System.currentTimeMillis()
                                    }
                                    lastMoveAt = System.currentTimeMillis()
                                    // 没有邻题的那一侧只给一点点阻尼位移，暗示"到头了"；
                                    // 有邻题时上限就是一屏——最远正好滑到下一题，不会翻过头。
                                    drag = clampDragOffset(drag + delta, w, canPrev = canPrev, canNext = canNext)
                                },
                                onDragStarted = {
                                    if (!frozen) {
                                        // 记住本次手势的起点位移（上一次回弹动画没走完时它不一定是 0）
                                        dragFromX = drag
                                        dragStartAt = System.currentTimeMillis()
                                        lastMoveAt = dragStartAt
                                    }
                                },
                                onDragStopped = { velocity ->
                                    val held = (System.currentTimeMillis() - lastMoveAt).coerceAtLeast(0L)
                                    val fromX = dragFromX
                                    val moved = kotlin.math.abs(drag - fromX)
                                    // 三种提交方式，任一条满足即翻页（用户反馈「要滑好远才动」）：
                                    // 1) 拖过 12% 屏宽 —— 轻推一小段就够；
                                    // 2) 甩动（速度够快）且已离开原位 3%；
                                    // 3) 滑出一段后按住不放再松手（held ≥ 80ms）—— 慢条斯理地拖也算数。
                                    val lingerCommit = held >= 80 && moved >= w * 0.06f
                                    val goNext = canNext && !frozen && (
                                        drag < -w * 0.12f ||
                                            (velocity < -520f && drag < -w * 0.03f) ||
                                            (lingerCommit && drag < 0f)
                                        )
                                    val goPrev = canPrev && !frozen && (
                                        drag > w * 0.12f ||
                                            (velocity > 520f && drag > w * 0.03f) ||
                                            (lingerCommit && drag > 0f)
                                        )
                                    dragStartAt = 0L
                                    when {
                                        goNext -> {
                                            // 手势翻页给一记震动；按钮翻页在 BottomControls 里给，
                                            // ViewModel 的 next()/prev() 不再震（否则一次点两次响）
                                            com.examhelper.shua.ui.sound.Haptics.tick()
                                            // 先拍快照再滑出：滑到 -w 时目标题正好补位到 0，
                                            // 于是"滑出完成"与"内容交接"是同一个画面
                                            val cur = session?.question
                                            val nxt = liveNext
                                            val durationMs = ((kotlin.math.abs(-w - drag) / w).coerceIn(0.35f, 1f) * 240f).toInt()
                                            Animatable(drag).animateTo(
                                                -w, tween(durationMs, easing = FastOutSlowInEasing)
                                            ) { drag = value }
                                            com.examhelper.shua.ui.sound.Haptics.settle()
                                            Snapshot.withMutableSnapshot {
                                                snapCur = nxt
                                                snapPrev = cur
                                                snapNext = null
                                                frozen = true
                                                drag = 0f
                                            }
                                            vm.next()
                                        }
                                        goPrev -> {
                                            com.examhelper.shua.ui.sound.Haptics.tick()
                                            val cur = session?.question
                                            val prv = livePrev
                                            val durationMs = ((kotlin.math.abs(w - drag) / w).coerceIn(0.35f, 1f) * 240f).toInt()
                                            Animatable(drag).animateTo(
                                                w, tween(durationMs, easing = FastOutSlowInEasing)
                                            ) { drag = value }
                                            com.examhelper.shua.ui.sound.Haptics.settle()
                                            Snapshot.withMutableSnapshot {
                                                snapCur = prv
                                                snapPrev = null
                                                snapNext = cur
                                                frozen = true
                                                drag = 0f
                                            }
                                            vm.prev()
                                        }
                                        else -> Animatable(drag).animateTo(
                                            0f, spring(stiffness = Spring.StiffnessMediumLow)
                                        ) { drag = value }
                                    }
                                }
                            )
                    ) {
                        if (btnAnimActive && outgoingQ != null) {
                            val oq = outgoingQ!!
                            key("outgoing", oq.id) {
                                PeekSlot(offsetX = { -transitionDir * w * (1f - btnProgress.value) }) {
                                    PeekPage(oq, state.mode, vm, compact, outgoingState ?: stateFor(oq))
                                }
                            }
                        } else {
                            if (canPrev && livePrev != null) {
                                key("prev", livePrev.id) {
                                    PeekSlot(offsetX = { drag - w }) {
                                        PeekPage(livePrev, state.mode, vm, compact, stateFor(livePrev))
                                    }
                                }
                            }
                            if (liveNext != null) {
                                key("next", liveNext.id) {
                                    PeekSlot(offsetX = { drag + w }) {
                                        PeekPage(liveNext, state.mode, vm, compact, stateFor(liveNext))
                                    }
                                }
                            }
                        }
                        // 当前题：不透明底色 + 随位移柔和升起的阴影，拖动时压在邻卡之上形成遮罩。
                        // 所有随 drag/btnProgress 变化的平移/阴影/边框都在绘制期读取，避免逐帧重组与 RenderNode 重建闪屏。
                        val cardRadius = if (extra.style == UiStyle.WARM_PAPER) 16.dp else extra.cardRadius
                        val cardShape = remember(cardRadius) { RoundedCornerShape(cardRadius) }
                        val shadowTint = extra.shadowSpot
                        val currentScroll = remember(q?.id) { ScrollState(0) }
                        Column(
                            Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    val animShift = if (btnAnimActive) transitionDir * w * btnProgress.value else 0f
                                    val totalShift = drag + animShift
                                    translationX = totalShift
                                    val prog = (kotlin.math.abs(totalShift) / w).coerceIn(0f, 1f)
                                    // 极轻的一层阴影：只够让卡片"离开纸面"，不抢内容；极简水墨/包豪斯零阴影
                                    shadowElevation = if (extra.flatSurface) 0f else 2.5f * prog * density
                                    shape = cardShape
                                    clip = false
                                    ambientShadowColor = shadowTint
                                    spotShadowColor = shadowTint
                                }
                                .background(MaterialTheme.colorScheme.background)
                                .drawWithContent {
                                    drawContent()
                                    if (extra.flatSurface && kotlin.math.abs(drag) > 1f) {
                                        val r = cardRadius.toPx()
                                        drawRoundRect(
                                            color = extra.creamLineStrong,
                                            cornerRadius = CornerRadius(r, r),
                                            style = Stroke(width = extra.borderWidth.toPx())
                                        )
                                    }
                                }
                                .verticalScroll(currentScroll)
                                .padding(horizontal = 14.dp)
                                .padding(top = 2.dp, bottom = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (q == null) {
                                Text("题目加载中…")
                            } else {
                                key(q.id) {
                                    QuestionBody(
                                        q = q,
                                        state = bodyState,
                                        vm = vm,
                                        compact = compact,
                                        onEditQuestion = { editingQuestion = it },
                                        onEditNote = { qid, note -> editingNoteTarget = qid to note },
                                        onDeleteNote = { qid, noteId -> vm.deleteNote(qid, noteId) }
                                    )
                                }
                            }
                        }
                    }

                    // ---- 底部答题控制（固定）----
                    BottomControls(
                        state = state, vm = vm, onBack = onBack, compact = compact,
                        onFlipPrev = { flipBackward() },
                        onFlipNext = { flipForward() }
                    )
                }
            }
        }
    }

    // ---- 题目编辑弹窗 ----
    editingQuestion?.let { target ->
        QuestionEditDialog(
            q = target,
            bankQuestions = vm.bankQuestionsSnapshot(),
            onDismiss = { editingQuestion = null },
            onSave = { ch, type, subtype, stem, options, answer, analysis, images, removedFromSources ->
                vm.saveEditedQuestion(target.id, ch, type, subtype, stem, options, answer, analysis, images, removedFromSources)
                editingQuestion = null
            }
        )
    }

    // ---- 新增 / 编辑笔记弹窗 ----
    addingNoteForId?.let { qid ->
        NoteEditDialog(
            title = "添加笔记",
            initialContent = "",
            onDismiss = { addingNoteForId = null },
            onSave = { content ->
                vm.addNote(qid, content)
                addingNoteForId = null
            }
        )
    }
    editingNoteTarget?.let { (qid, note) ->
        NoteEditDialog(
            title = "编辑笔记",
            initialContent = note.content,
            onDismiss = { editingNoteTarget = null },
            onSave = { content ->
                vm.updateNote(qid, note.id, content)
                editingNoteTarget = null
            }
        )
    }

    // ---- 问 AI 自由高度抽屉 ----
    if (state.askOpen) {
        AskAiSheetHost(
            state = com.examhelper.shua.ui.study.AskAiState(
                chat = state.chat,
                asking = state.asking,
                askStream = state.askStream,
                askError = state.askError,
                askModelName = state.askModelName,
                deepSolved = state.deepSolved
            ),
            onAsk = vm::ask,
            onClear = vm::clearAsk,
            onDismiss = vm::closeAsk
        )
    }

    // ---- 答题卡 ----
    if (showSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val session = state.session
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("答题卡", style = serifTitle(18.sp, FontWeight.Medium))
                    Spacer(Modifier.width(8.dp))
                    MonoText(
                        "${state.answeredQuestionIds.size}/${session?.total ?: 0}",
                        color = shuaColors.terracotta
                    )
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(6),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)
                ) {
                    val total = session?.total ?: 0
                    items((0 until total).toList()) { i ->
                        val isCurrent = i + 1 == session?.indexInQueue
                        val qid = state.queueQuestionIds.getOrNull(i)
                        val isDone = if (qid != null) qid in state.answeredQuestionIds else i < (session?.doneCount ?: 0)
                        Box(
                            Modifier
                                .padding(4.dp)
                                .size(38.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(
                                    when {
                                        isCurrent -> MaterialTheme.colorScheme.primary
                                        isDone -> MaterialTheme.colorScheme.primaryContainer
                                        else -> MaterialTheme.colorScheme.surfaceVariant
                                    }
                                )
                                .clickable {
                                    vm.jumpTo(i + 1)
                                    showSheet = false
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "${i + 1}",
                                style = monoStyle(
                                    if ("${i + 1}".length >= 4) 9.sp else 12.sp,
                                    FontWeight.Medium
                                ),
                                color = if (isCurrent) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }

    // 连对 3 / 5 / 5n 题边沿轻彩花（仅解析显示时出现，切题 streakMilestone 清空即消失）
    val milestone = state.streakMilestone
    if (state.streakRewardEnabled && milestone != null && state.revealed && state.session?.finished != true) {
        EdgeConfettiOverlay(
            milestone = milestone,
            modifier = Modifier.fillMaxSize()
        )
    }

    toastMsg?.let { msg ->
        LaunchedEffect(msg) {
            kotlinx.coroutines.delay(1800)
            toastMsg = null
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Box(Modifier.padding(bottom = 96.dp)) {
                GlassSurface(Modifier, shape = RoundedCornerShape(14.dp), elevation = 16.dp) {
                    Text(
                        msg,
                        Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

internal fun clampDragOffset(
    offset: Float,
    width: Float,
    canPrev: Boolean,
    canNext: Boolean
): Float {
    val w = width.coerceAtLeast(1f)
    return offset.coerceIn(
        if (canNext) -w else -w * 0.16f,
        if (canPrev) w else w * 0.16f
    )
}

internal fun computeFlipTarget(dir: Int, width: Float): Float {
    val w = width.coerceAtLeast(1f)
    return if (dir > 0) -w else w
}

internal fun shouldUnfreezeCard(
    frozen: Boolean,
    snapCurId: Long?,
    liveQuestionId: Long?
): Boolean = frozen && snapCurId != null && liveQuestionId == snapCurId

/**
 * 邻卡槽位：整屏宽，在绘制阶段按 [offsetX] 横向偏移（与当前卡同相位，避免逐帧重组和闪屏）。
 */
@Composable
private fun PeekSlot(offsetX: () -> Float, content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { translationX = offsetX() }
    ) { content() }
}

/** 邻卡用的"未作答"干净态：只借 QuestionBody 的排版，任何作答痕迹都不带过去 */
private fun peekState(mode: StudyMode, q: Question?): StudyUiState = StudyUiState(
    loading = false,
    mode = mode,
    revealed = mode == StudyMode.RECITE,
    deepSolved = q?.deepSolved ?: false
)

/**
 * 邻卡：与真卡同构 —— 直接用 [QuestionBody] 渲染（interactive = false 关掉交互）。
 * 早先这里是手写的"降级版"（自定内边距 9dp、题干最多 6 行、选项只有两行纯文本），
 * 翻页落地时换成真卡，行高与间距 "由小到大" 跳一下，正是用户反馈的闪动来源。
 */
@Composable
private fun PeekPage(
    q: Question,
    mode: StudyMode,
    vm: StudyViewModel,
    compact: Boolean,
    // 邻卡要还原成"这道题自己的作答态"（做过就有答案和解析），
    // 而不是统一抹干净的未作答态，否则滑过去会看到解析凭空消失又出现
    state: StudyUiState = peekState(mode, q)
) {
    val clean = remember(q.id, state.answered, state.revealed, state.selected, state.textInput, state.deepSolved, state.deepStream, mode) {
        state.copy(deepSolving = false, asking = false, askError = null)
    }
    // 修饰符顺序与真卡严格一致：先 verticalScroll 再 padding（内边距属于滚动内容），
    // 这样两张卡的可用宽度、首行基线与行距完全相同，滑入落地时不会"缩一下再长开"。
    val scroll = remember(q.id) { ScrollState(0) }
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(scroll)
            .padding(horizontal = 14.dp)
            .padding(top = 2.dp, bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        QuestionBody(q = q, state = clean, vm = vm, compact = compact, interactive = false)
    }
}

@Composable
private fun ProgressThin(
    progress: () -> Float,
    modifier: Modifier = Modifier,
    streak: Int = 0
) {
    val extra = shuaColors
    val tier = StudyViewModel.resolveStreakTier(streak)
    val showFlame = tier != StudyViewModel.Companion.StreakTier.NONE
    val pct = progress().coerceIn(0f, 1f)
    val barBrush = when (tier) {
        StudyViewModel.Companion.StreakTier.NONE -> androidx.compose.ui.graphics.SolidColor(extra.terracotta)
        StudyViewModel.Companion.StreakTier.TIER_1 -> androidx.compose.ui.graphics.Brush.horizontalGradient(
            listOf(extra.terracotta, Color(0xFFFF8F42))
        )
        StudyViewModel.Companion.StreakTier.TIER_2 -> androidx.compose.ui.graphics.Brush.horizontalGradient(
            listOf(Color(0xFFE0523B), Color(0xFFFF922B), Color(0xFFFFD43B))
        )
        StudyViewModel.Companion.StreakTier.TIER_3 -> androidx.compose.ui.graphics.Brush.horizontalGradient(
            listOf(Color(0xFF1C7ED6), Color(0xFF22B8CF), Color(0xFF66D9E8))
        )
        StudyViewModel.Companion.StreakTier.TIER_4 -> androidx.compose.ui.graphics.Brush.horizontalGradient(
            listOf(Color(0xFF7048E8), Color(0xFFCC5DE8), Color(0xFFFFD43B))
        )
    }
    val (outerGlow, bodyColor, coreColor, baseRadiusDp) = when (tier) {
        StudyViewModel.Companion.StreakTier.TIER_2 -> listOf(Color(0xFFFF6B6B), Color(0xFFFF4D2E), Color(0xFFFFF3BF), 5.6f)
        StudyViewModel.Companion.StreakTier.TIER_3 -> listOf(Color(0xFF339AF0), Color(0xFF15AABF), Color(0xFFE3FAFC), 6.2f)
        StudyViewModel.Companion.StreakTier.TIER_4 -> listOf(Color(0xFFB197FC), Color(0xFFE599F7), Color(0xFFFFF9DB), 6.8f)
        else -> listOf(Color(0xFFFFA94D), Color(0xFFFF6B2B), Color(0xFFFFE599), 4.6f)
    }
    Box(
        modifier
            .height(if (showFlame) 18.dp else 4.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        val barHeight = if (tier == StudyViewModel.Companion.StreakTier.TIER_4) 5.dp else 4.dp
        Box(
            Modifier
                .fillMaxWidth()
                .height(barHeight)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Box(
                Modifier
                    .fillMaxWidth(pct)
                    .height(barHeight)
                    .clip(CircleShape)
                    .background(barBrush)
            )
        }
        if (showFlame) {
            val inf = androidx.compose.animation.core.rememberInfiniteTransition(label = "flame")
            val pulse by inf.animateFloat(
                initialValue = 0.88f,
                targetValue = 1.16f,
                animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                    animation = tween(
                        durationMillis = when (tier) {
                            StudyViewModel.Companion.StreakTier.TIER_4 -> 480
                            StudyViewModel.Companion.StreakTier.TIER_3 -> 540
                            StudyViewModel.Companion.StreakTier.TIER_2 -> 600
                            else -> 680
                        },
                        easing = FastOutSlowInEasing
                    ),
                    repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
                ),
                label = "flamePulse"
            )
            val glowColor = outerGlow as Color
            val mainColor = bodyColor as Color
            val innerColor = coreColor as Color
            val rDp = baseRadiusDp as Float
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                val fx = (size.width * pct).coerceIn(7.dp.toPx(), size.width - 7.dp.toPx())
                val fy = size.height * 0.5f
                val r = rDp.dp.toPx() * pulse
                if (tier == StudyViewModel.Companion.StreakTier.TIER_4) {
                    drawCircle(
                        color = Color(0xFFFFD43B).copy(alpha = 0.30f),
                        radius = r * 2.1f,
                        center = androidx.compose.ui.geometry.Offset(fx, fy)
                    )
                }
                drawCircle(
                    color = glowColor.copy(alpha = if (tier == StudyViewModel.Companion.StreakTier.TIER_1) 0.28f else 0.44f),
                    radius = r * 1.6f,
                    center = androidx.compose.ui.geometry.Offset(fx, fy)
                )
                drawCircle(
                    color = mainColor,
                    radius = r,
                    center = androidx.compose.ui.geometry.Offset(fx, fy)
                )
                drawCircle(
                    color = innerColor,
                    radius = r * 0.48f,
                    center = androidx.compose.ui.geometry.Offset(fx, fy - r * 0.1f)
                )
                if (tier.minStreak >= 20) {
                    drawCircle(
                        color = innerColor.copy(alpha = 0.85f),
                        radius = 1.6.dp.toPx(),
                        center = androidx.compose.ui.geometry.Offset(fx - r * 0.9f, fy - r * 0.7f)
                    )
                    drawCircle(
                        color = Color(0xFFFFE066).copy(alpha = 0.85f),
                        radius = 1.4.dp.toPx(),
                        center = androidx.compose.ui.geometry.Offset(fx + r * 0.9f, fy - r * 0.65f)
                    )
                }
            }
        }
    }
}

@Composable
private fun StreakHotPill(
    streak: Int,
    shieldCount: Int = 0,
    shieldSavedActive: Boolean = false
) {
    val tier = StudyViewModel.resolveStreakTier(streak)
    val bg = when (tier) {
        StudyViewModel.Companion.StreakTier.TIER_2 -> androidx.compose.ui.graphics.Brush.horizontalGradient(
            listOf(Color(0xFFE0523B), Color(0xFFFF922B))
        )
        StudyViewModel.Companion.StreakTier.TIER_3 -> androidx.compose.ui.graphics.Brush.horizontalGradient(
            listOf(Color(0xFF1C7ED6), Color(0xFF15AABF))
        )
        StudyViewModel.Companion.StreakTier.TIER_4 -> androidx.compose.ui.graphics.Brush.horizontalGradient(
            listOf(Color(0xFF7048E8), Color(0xFFCC5DE8))
        )
        else -> androidx.compose.ui.graphics.Brush.horizontalGradient(
            listOf(Color(0xFFFF7A3C), Color(0xFFE0523B))
        )
    }
    Row(
        Modifier
            .clip(CircleShape)
            .background(bg)
            .then(
                if (shieldCount > 0 || shieldSavedActive) {
                    Modifier.border(1.dp, Color(0xFFFFD873), CircleShape)
                } else Modifier
            )
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            if (shieldSavedActive) "保护卡生效 -1 · ×$streak" else "${tier.label} ×$streak",
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = Color.White,
            maxLines = 1,
            softWrap = false
        )
        if (shieldCount > 0) {
            Text(
                "🛡×$shieldCount",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = Color(0xFFFFF3BF),
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun StreakShieldSavedPill() {
    Row(
        Modifier
            .clip(CircleShape)
            .background(Color(0xFFFFE066).copy(alpha = 0.22f))
            .border(0.75.dp, Color(0xFFF08C00).copy(alpha = 0.6f), CircleShape)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "🛡 保护卡生效 -1",
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = Color(0xFFD9480F),
            maxLines = 1,
            softWrap = false
        )
    }
}

private data class ConfettiPiece(
    val leftSide: Boolean,
    val startYFrac: Float,
    val vxFrac: Float,
    val vyFrac: Float,
    val gravityFrac: Float,
    val drag: Float,
    val flutterFreq: Float,
    val flutterAmpFrac: Float,
    val flutterPhase: Float,
    val rot0Deg: Float,
    val rotSpeedDeg: Float,
    val flipFreq: Float,
    val flipPhase: Float,
    val widthDp: Float,
    val heightDp: Float,
    val shape: Int, // 0=ribbon, 1=diamond foil, 2=circle dot
    val color: Color,
    val delayFrac: Float
)

private data class SparkParticle(
    val leftSide: Boolean,
    val startYFrac: Float,
    val vxFrac: Float,
    val vyFrac: Float,
    val gravityFrac: Float,
    val radiusDp: Float,
    val color: Color,
    val phase: Float,
    val delayFrac: Float
)

/** 仅在左右边缘喷射飘落的拟真物理彩花与粒子微光（不遮挡中间题干与解析） */
@Composable
private fun EdgeConfettiOverlay(milestone: Int, modifier: Modifier = Modifier) {
    val confettiCount = if (milestone >= 5) 48 else 28
    val sparkCount = if (milestone >= 5) 24 else 14
    val progress = remember(milestone) { Animatable(0f) }
    LaunchedEffect(milestone) {
        progress.snapTo(0f)
        progress.animateTo(
            1f,
            tween(durationMillis = 1850, easing = androidx.compose.animation.core.LinearEasing)
        )
    }
    val (pieces, sparks) = remember(milestone, confettiCount, sparkCount) {
        val rng = java.util.Random(milestone * 97L + 13L)
        val palette = listOf(
            Color(0xFFFF6B6B),
            Color(0xFFFFB84D),
            Color(0xFFFFD86B),
            Color(0xFF5CCB9D),
            Color(0xFF5FA8F5),
            Color(0xFFEC7CB5),
            Color(0xFFFF9A62),
            Color(0xFFB388EB)
        )
        val generatedPieces = List(confettiCount) { i ->
            val leftSide = (i % 2 == 0)
            val shape = when {
                i % 5 == 0 -> 1 // diamond foil
                i % 7 == 0 -> 2 // circle dot
                else -> 0       // ribbon
            }
            val w = when (shape) {
                0 -> 7.5f + rng.nextFloat() * 4.5f
                1 -> 6.0f + rng.nextFloat() * 3.0f
                else -> 4.0f + rng.nextFloat() * 2.2f
            }
            val h = when (shape) {
                0 -> 3.0f + rng.nextFloat() * 2.2f
                1 -> w
                else -> w
            }
            ConfettiPiece(
                leftSide = leftSide,
                startYFrac = 0.26f + rng.nextFloat() * 0.20f,
                vxFrac = 0.08f + rng.nextFloat() * 0.22f,
                vyFrac = -(0.22f + rng.nextFloat() * 0.34f),
                gravityFrac = 0.72f + rng.nextFloat() * 0.42f,
                drag = 2.6f + rng.nextFloat() * 1.4f,
                flutterFreq = 6.5f + rng.nextFloat() * 5.0f,
                flutterAmpFrac = 0.012f + rng.nextFloat() * 0.020f,
                flutterPhase = rng.nextFloat() * (Math.PI * 2).toFloat(),
                rot0Deg = rng.nextFloat() * 360f,
                rotSpeedDeg = (rng.nextFloat() - 0.5f) * 760f,
                flipFreq = 7.5f + rng.nextFloat() * 8.0f,
                flipPhase = rng.nextFloat() * (Math.PI * 2).toFloat(),
                widthDp = w,
                heightDp = h,
                shape = shape,
                color = palette[rng.nextInt(palette.size)],
                delayFrac = rng.nextFloat() * 0.14f
            )
        }
        val sparkPalette = listOf(Color(0xFFFFE699), Color(0xFFFFC163), Color(0xFFFFFFFF), Color(0xFFFF9EC4))
        val generatedSparks = List(sparkCount) { i ->
            SparkParticle(
                leftSide = (i % 2 == 0),
                startYFrac = 0.24f + rng.nextFloat() * 0.24f,
                vxFrac = 0.06f + rng.nextFloat() * 0.20f,
                vyFrac = -(0.16f + rng.nextFloat() * 0.28f),
                gravityFrac = 0.34f + rng.nextFloat() * 0.26f,
                radiusDp = 1.6f + rng.nextFloat() * 2.0f,
                color = sparkPalette[rng.nextInt(sparkPalette.size)],
                phase = rng.nextFloat() * (Math.PI * 2).toFloat(),
                delayFrac = rng.nextFloat() * 0.16f
            )
        }
        generatedPieces to generatedSparks
    }
    val diamondPath = remember { androidx.compose.ui.graphics.Path() }

    androidx.compose.foundation.Canvas(modifier = modifier) {
        val tGlobal = progress.value
        val wPx = size.width
        val hPx = size.height
        if (wPx <= 0f || hPx <= 0f) return@Canvas
        val density = this.density

        // 彩纸物理喷射与 3D 翻滚
        pieces.forEach { p ->
            val localT = ((tGlobal - p.delayFrac) / (1f - p.delayFrac)).coerceIn(0f, 1f)
            if (localT <= 0f) return@forEach
            val fadeAlpha = if (localT < 0.65f) 1f else ((1f - localT) / 0.35f).coerceIn(0f, 1f)
            val edgeProgress = (1f - kotlin.math.exp((-p.drag * localT).toDouble()).toFloat()) / p.drag
            val flutter = kotlin.math.sin((p.flutterFreq * localT + p.flutterPhase).toDouble()).toFloat() * p.flutterAmpFrac
            val inwardFrac = (p.vxFrac * edgeProgress + flutter).coerceIn(0.005f, 0.24f)
            val x = if (p.leftSide) inwardFrac * wPx else wPx * (1f - inwardFrac)
            val y = (p.startYFrac + p.vyFrac * localT + 0.5f * p.gravityFrac * localT * localT) * hPx
            if (y < -24f || y > hPx + 24f) return@forEach

            val flip = kotlin.math.cos((p.flipFreq * localT + p.flipPhase).toDouble()).toFloat()
            val flipAbs = kotlin.math.abs(flip).coerceAtLeast(0.18f)
            val shadedColor = if (flip >= 0f) {
                p.color.copy(alpha = fadeAlpha * 0.94f)
            } else {
                // 背面微调亮度模拟纸面反光
                androidx.compose.ui.graphics.lerp(p.color, Color.White, 0.22f).copy(alpha = fadeAlpha * 0.88f)
            }
            val rotDeg = p.rot0Deg + p.rotSpeedDeg * localT
            val pw = p.widthDp * density
            val ph = p.heightDp * density

            drawContext.canvas.save()
            drawContext.canvas.translate(x, y)
            drawContext.canvas.rotate(rotDeg)
            when (p.shape) {
                0 -> {
                    val drawnH = ph * flipAbs
                    drawRoundRect(
                        color = shadedColor,
                        topLeft = androidx.compose.ui.geometry.Offset(-pw / 2f, -drawnH / 2f),
                        size = androidx.compose.ui.geometry.Size(pw, drawnH),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.2f * density, 1.2f * density)
                    )
                }
                1 -> {
                    val rx = pw * 0.5f
                    val ry = ph * 0.5f * flipAbs
                    diamondPath.reset()
                    diamondPath.moveTo(0f, -ry)
                    diamondPath.lineTo(rx, 0f)
                    diamondPath.lineTo(0f, ry)
                    diamondPath.lineTo(-rx, 0f)
                    diamondPath.close()
                    drawPath(diamondPath, color = shadedColor)
                }
                else -> {
                    drawCircle(
                        color = shadedColor,
                        radius = pw * 0.45f
                    )
                }
            }
            drawContext.canvas.restore()
        }

        // 微粒火花与星芒闪烁
        sparks.forEach { sp ->
            val localT = ((tGlobal - sp.delayFrac) / (1f - sp.delayFrac)).coerceIn(0f, 1f)
            if (localT <= 0f) return@forEach
            val twinkle = 0.45f + 0.55f * kotlin.math.abs(
                kotlin.math.sin((localT * 14f + sp.phase).toDouble()).toFloat()
            )
            val fadeAlpha = (1f - localT).coerceIn(0f, 1f) * twinkle
            if (fadeAlpha <= 0.03f) return@forEach

            val edgeProgress = (1f - kotlin.math.exp((-2.8 * localT).toDouble()).toFloat()) / 2.8f
            val inwardFrac = (sp.vxFrac * edgeProgress).coerceIn(0.01f, 0.25f)
            val x = if (sp.leftSide) inwardFrac * wPx else wPx * (1f - inwardFrac)
            val y = (sp.startYFrac + sp.vyFrac * localT + 0.5f * sp.gravityFrac * localT * localT) * hPx
            val r = sp.radiusDp * density

            drawCircle(
                color = sp.color.copy(alpha = fadeAlpha * 0.35f),
                radius = r * 2.4f,
                center = androidx.compose.ui.geometry.Offset(x, y)
            )
            drawCircle(
                color = sp.color.copy(alpha = fadeAlpha),
                radius = r,
                center = androidx.compose.ui.geometry.Offset(x, y)
            )
            // 十字微星芒
            val ray = r * 2.2f
            val stroke = 0.9f * density
            drawLine(
                color = Color.White.copy(alpha = fadeAlpha * 0.85f),
                start = androidx.compose.ui.geometry.Offset(x - ray, y),
                end = androidx.compose.ui.geometry.Offset(x + ray, y),
                strokeWidth = stroke
            )
            drawLine(
                color = Color.White.copy(alpha = fadeAlpha * 0.85f),
                start = androidx.compose.ui.geometry.Offset(x, y - ray),
                end = androidx.compose.ui.geometry.Offset(x, y + ray),
                strokeWidth = stroke
            )
        }
    }
}

@Composable
private fun IconAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    desc: String,
    tint: Color,
    onClick: () -> Unit
) {
    Box(
        Modifier
            .size(34.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = desc, modifier = Modifier.size(18.dp), tint = tint)
    }
}

@Composable
private fun QuestionBody(
    q: Question,
    state: StudyUiState,
    vm: StudyViewModel,
    compact: Boolean,
    // 邻卡预览时置 false：只借它的排版，不允许任何点击改到当前题的状态
    interactive: Boolean = true,
    onEditQuestion: (Question) -> Unit = {},
    onEditNote: (Long, QuestionNote) -> Unit = { _, _ -> },
    onDeleteNote: (Long, String) -> Unit = { _, _ -> }
) {
    // 判断题即使库里没存选项，也要强行造出「正确 / 错误」两行 ——
    // 否则整个选项区是空的，用户根本点不了。这里读库时统一兜底，
    // 老题库（修复前导入的）同样受益，不需要重导。
    val usesSharedChoices = QuestionChoices.usesShared(q)
    val shuffled = remember(q.id, state.optionShuffleEnabled, state.optionShuffleSeed) {
        com.examhelper.shua.data.model.OptionShuffler.build(
            question = q,
            enabled = state.optionShuffleEnabled,
            sessionSeed = state.optionShuffleSeed
        )
    }
    val options = shuffled.displayOptions
    val extra = shuaColors

    // A3 共用题干（限高，避免长病例把选项顶出屏）
    q.sharedStem?.let {
        PaperCard(
            Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            container = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            elevation = 0.dp
        ) {
            Column(
                Modifier
                    .heightIn(max = if (compact) 96.dp else 128.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 9.dp)
            ) {
                Text(
                    "共用题干 · A3",
                    style = MaterialTheme.typography.labelSmall,
                    color = extra.amber
                )
                Spacer(Modifier.height(4.dp))
                Latex.LatexText(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }

    // 题干
    PaperCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), elevation = 1.dp) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SemanticChip(
                    typeLabel(q.type) + (q.subtype?.let { " · $it" } ?: ""),
                    ChipTone.Brand
                )
                val chap = q.chapter?.takeIf { it.isNotBlank() }
                if (chap != null) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        chap,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                Spacer(Modifier.width(6.dp))
                Row(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = interactive) { onEditQuestion(q) }
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        Icons.Filled.Edit,
                        contentDescription = "编辑题目",
                        modifier = Modifier.size(13.dp),
                        tint = extra.terracotta
                    )
                    Text(
                        "编辑",
                        style = MaterialTheme.typography.labelSmall,
                        color = extra.terracotta
                    )
                }
            }
            Spacer(Modifier.height(7.dp))
            Latex.LatexText(
                text = q.stem,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            com.examhelper.shua.ui.components.QuestionImagesRow(
                imageNames = JsonCodec.decodeImages(q.imagesJson),
                interactive = interactive
            )
        }
    }

    // B 型共用选项
    if (q.sharedOptionsJson != null && !usesSharedChoices) {
        com.examhelper.shua.ui.exam.SharedOptionsCard(q.sharedOptionsJson)
    }

    when (q.type) {
        QuestionType.SINGLE, QuestionType.MULTIPLE, QuestionType.JUDGE -> {
            if (usesSharedChoices) {
                Text(
                    "共用备选答案 · ${q.subtype ?: "B"}型题",
                    style = MaterialTheme.typography.labelSmall,
                    color = extra.amber,
                    modifier = Modifier.padding(horizontal = 2.dp)
                )
            }
            options.forEach { opt ->
                val origKey = shuffled.toOriginalKey(opt.key)
                val selected = origKey in state.selected
                val isAnswer = state.revealed && !q.answer.isNullOrBlank() &&
                    q.answer!!.uppercase().contains(origKey)
                val isWrongPick = state.answered && selected && !isAnswer
                OptionRow(
                    key = opt.key,
                    text = opt.text,
                    selected = selected,
                    revealed = state.revealed,
                    isAnswer = isAnswer,
                    isWrongPick = isWrongPick,
                    enabled = interactive && !state.answered,
                    onClick = { vm.onOptionTap(origKey) }
                )
            }
            if (interactive && q.type == QuestionType.MULTIPLE && !state.answered && state.selected.isNotEmpty()) {
                Button(
                    onClick = vm::confirmMultiple,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("确认提交（已选 ${state.selected.size} 项）")
                }
            }
        }

        QuestionType.FILL, QuestionType.SHORT_ANSWER, QuestionType.TERM -> {
            if (!state.revealed) {
                // 邻卡也要把输入框画出来（只占位、不可聚焦），否则滑入落地时
                // 输入框凭空长出来，整页内容会被顶下去一截。
                OutlinedTextField(
                    value = state.textInput,
                    onValueChange = if (interactive) vm::updateTextInput else ({ _: String -> }),
                    readOnly = !interactive,
                    label = { Text(if (q.type == QuestionType.FILL) "输入你的答案" else "写下你的回答（可选）") },
                    // readOnly 的输入框本身就点不出键盘、也不接受输入，
                    // 邻卡借它占位不会影响当前题
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    minLines = if (q.type == QuestionType.FILL) 1 else 2
                )
                Button(
                    onClick = if (interactive) vm::revealReference else ({}),
                    enabled = interactive,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        "对照参考答案",
                        // 邻卡上这颗按钮只是占位，别让它看起来可以点
                        color = if (interactive) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    val showAnswer = shouldShowAnswerCard(interactive, state.answered, state.revealed, state.mode)
    if (!interactive) {
        if (showAnswer) {
            AnswerCard(q = q, state = state, vm = vm, interactive = false, shuffled = shuffled)
            val notes = JsonCodec.decodeNotes(q.notesJson)
            if (notes.isNotEmpty()) {
                QuestionNotesCard(
                    questionId = q.id,
                    notes = notes,
                    interactive = false,
                    onEditNote = onEditNote,
                    onDeleteNote = onDeleteNote
                )
            }
        }
    } else {
        val revealState = remember(q.id) { androidx.compose.animation.core.MutableTransitionState(showAnswer) }
        val wasShownOnEnter = remember(q.id) { showAnswer }
        val settledOnce = remember(q.id) { androidx.compose.runtime.mutableStateOf(false) }
        revealState.targetState = showAnswer
        LaunchedEffect(revealState.isIdle, revealState.currentState) {
            if (!wasShownOnEnter && !settledOnce.value && revealState.isIdle && revealState.currentState) {
                settledOnce.value = true
                com.examhelper.shua.ui.sound.Haptics.settle()
            }
        }
        androidx.compose.animation.AnimatedVisibility(
            visibleState = revealState,
            enter = androidx.compose.animation.expandVertically(
                expandFrom = Alignment.Top,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            ) + androidx.compose.animation.slideInVertically(
                initialOffsetY = { -it / 5 },
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            ) + fadeIn(tween(160)),
            exit = androidx.compose.animation.ExitTransition.None
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AnswerCard(q = q, state = state, vm = vm, interactive = true, shuffled = shuffled)
                val notes = JsonCodec.decodeNotes(q.notesJson)
                if (notes.isNotEmpty()) {
                    QuestionNotesCard(
                        questionId = q.id,
                        notes = notes,
                        interactive = true,
                        onEditNote = onEditNote,
                        onDeleteNote = onDeleteNote
                    )
                }
            }
        }
    }
}

@Composable
private fun QuestionNotesCard(
    questionId: Long,
    notes: List<QuestionNote>,
    interactive: Boolean,
    onEditNote: (Long, QuestionNote) -> Unit,
    onDeleteNote: (Long, String) -> Unit
) {
    val extra = shuaColors
    val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }
    PaperCard(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        container = MaterialTheme.colorScheme.surface,
        borderColor = extra.amber.copy(alpha = 0.35f),
        elevation = 1.dp
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SemanticChip("笔记", ChipTone.Amber)
                Spacer(Modifier.width(6.dp))
                Text(
                    "${notes.size} 条",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            notes.forEachIndexed { idx, note ->
                if (idx > 0) {
                    Box(Modifier.fillMaxWidth().height(1.dp).background(extra.creamLine))
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        MonoText(
                            text = fmt.format(Date(note.createdAt)),
                            size = 11.sp,
                            color = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.weight(1f)
                        )
                        if (interactive) {
                            Row(
                                Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onEditNote(questionId, note) }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("编辑", style = MaterialTheme.typography.labelSmall, color = extra.terracotta)
                            }
                            Row(
                                Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onDeleteNote(questionId, note.id) }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("删除", style = MaterialTheme.typography.labelSmall, color = extra.sage)
                            }
                        }
                    }
                    Markdown.MarkdownText(
                        text = note.content,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun NoteEditDialog(
    title: String,
    initialContent: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var content by remember(initialContent) { mutableStateOf(initialContent) }
    val extra = shuaColors
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(22.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(title, style = serifTitle(17.sp, FontWeight.Medium)) },
        text = {
            OutlinedTextField(
                value = content,
                onValueChange = { content = it },
                label = { Text("笔记内容") },
                placeholder = { Text("写下解题思路、易错点或记忆口诀…") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                maxLines = 8,
                shape = RoundedCornerShape(12.dp)
            )
        },
        confirmButton = {
            Button(
                onClick = { onSave(content) },
                enabled = content.isNotBlank(),
                shape = RoundedCornerShape(13.dp),
                colors = ButtonDefaults.buttonColors(containerColor = extra.terracotta)
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun AnswerCard(
    q: Question,
    state: StudyUiState,
    vm: StudyViewModel,
    interactive: Boolean,
    shuffled: com.examhelper.shua.data.model.ShuffledChoices? = null
) {
    val extra = shuaColors
    val hasAnswer = !q.answer.isNullOrBlank()
    if (!hasAnswer) {
        // 没有参考答案恰恰是最该让 AI 出手的时候，所以这里不能 return：
        // 仍要把深度解题 / 追问两个入口放出来
        PaperCard(
            Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            container = MaterialTheme.colorScheme.surfaceVariant,
            elevation = 0.dp
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SubmittedTextAnswerBlock(q = q, textInput = state.textInput)
                Text(
                    "本题暂无参考答案。可以让 AI 现做一遍，或直接追问这道题。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (q.analysis?.isNotBlank() == true) {
                    // 深度解题后的解析是 Markdown，这里统一走 Markdown 渲染
                    Markdown.MarkdownText(
                        text = q.analysis!!,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    AiDisclaimer()
                }
                if (!interactive || state.answered || state.mode == StudyMode.RECITE) {
                    DeepSolveRow(state = state, q = q, vm = vm, interactive = interactive)
                }
            }
        }
        return
    }

    GlassSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        elevation = 3.dp
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            SubmittedTextAnswerBlock(q = q, textInput = state.textInput)
            val contentPreview = answerContentPreview(q)
            // 参考答案优先：题库/OCR 原答案是权威，AI 答案只在附注里出现
            // 注意：q.answer 此时已是「题库答案」，AI 的异议答案在 q.aiAnswer；
            // q.originalAnswer 只是题库答案的备份副本（历史上被误当成 AI 答案显示，导致
            // 出现「AI 答案 B 与题库答案 B 不一致」这种自相矛盾的文案）。
            q.originalAnswer?.takeIf {
                !com.examhelper.shua.data.generate.AnswerGenerator.answersMatch(it, q.aiAnswer, q.type)
            }?.let { bankAns ->
                val aiAns = q.aiAnswer?.takeIf { it.isNotBlank() }
                val bankDisplay = com.examhelper.shua.data.model.JudgeOptions.answerText(q.type, bankAns)
                val aiDisplay = aiAns?.let { com.examhelper.shua.data.model.JudgeOptions.answerText(q.type, it) }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(extra.sageSoft)
                        .padding(9.dp)
                ) {
                    Column {
                        Text(
                            if (aiDisplay != null) "AI 答案 $aiDisplay 与题库答案 $bankDisplay 不一致"
                            else "题库答案 $bankDisplay 与本次核对结果不一致",
                            style = MaterialTheme.typography.labelLarge,
                            color = extra.sage
                        )
                        Text(
                            "已以题库参考答案为准，AI 解析仅供参考",
                            style = MaterialTheme.typography.labelSmall,
                            color = extra.sage
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "参考答案",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(8.dp))
                val (displayAns, originalAns) = shuffled?.formatAnswerForDisplay(q.answer)
                    ?: (q.answer.orEmpty() to null)
                // 答案本身也可能是公式（如选项内容是 $x^2+1$），走 LaTeX 行内渲染
                Latex.LatexText(
                    text = displayAns,
                    style = serifTitle(19.sp, FontWeight.SemiBold)
                        .copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                    color = extra.terracotta,
                    modifier = Modifier.weight(1f, fill = false),
                    allowDisplay = false
                )
                if (originalAns != null) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "（原项 $originalAns）",
                        style = MaterialTheme.typography.labelSmall,
                        color = extra.amber
                    )
                }
                contentPreview?.let {
                    Spacer(Modifier.width(8.dp))
                    // 选项内容同样可能带公式，走行内 LaTeX，单行省略
                    Latex.LatexText(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f, fill = false),
                        maxLines = 1,
                        allowDisplay = false
                    )
                }
            }
            if (q.aiGenerated) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (isQuestionAnswerVerified(q)) SemanticChip("与参考答案一致", ChipTone.Verdant) else SemanticChip("AI 生成", ChipTone.Amber)
                    q.confidence?.let { SemanticChip("置信 $it%", ChipTone.Neutral) }
                    q.agreement?.let { SemanticChip(it, ChipTone.Neutral) }
                }
            }
            // AI 给出的、与题库不一致的答案，单独一行弱化展示
            q.aiAnswer?.takeIf {
                it.isNotBlank() && !q.answerVerified &&
                    !com.examhelper.shua.data.generate.AnswerGenerator.answersMatch(it, q.answer, q.type)
            }?.let { ai ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "AI 答案",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        ai,
                        style = monoStyle(13.sp, FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            q.analysis?.let {
                Markdown.MarkdownText(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                AiDisclaimer()
            }

            // 深度解题 + 追问：两个 AI 入口（无参考答案的分支里也复用同一个组件）
            if (!interactive || state.answered || state.mode == StudyMode.RECITE) {
                DeepSolveRow(state = state, q = q, vm = vm, interactive = interactive)
            }

            val dissents = JsonCodec.decodeDissent(q.dissentJson)
            if (interactive && dissents.isNotEmpty()) {
                var expanded by remember { mutableStateOf(false) }
                TextButton(onClick = { expanded = !expanded }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                    Text(
                        if (expanded) "收起各部分歧" else "查看各部分歧（${dissents.size} 部）",
                        style = MaterialTheme.typography.labelMedium,
                        color = extra.terracotta
                    )
                }
                if (expanded) {
                    dissents.forEach { d ->
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(9.dp)
                        ) {
                            Column {
                                Text(
                                    "${d.provider}：${d.answer}" +
                                        (d.selfConfidence?.let { "（自评 $it%）" } ?: ""),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = extra.sage
                                )
                                d.analysis?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }

            // 主观题自评
            if (interactive &&
                (q.type == QuestionType.FILL || q.type == QuestionType.SHORT_ANSWER || q.type == QuestionType.TERM) &&
                !state.answered
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { vm.selfRate(true) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("我答对了") }
                    TextButton(
                        onClick = { vm.selfRate(false) },
                        modifier = Modifier.weight(1f)
                    ) { Text("我答错了", color = extra.sage) }
                }
            }
        }
    }
}

@Composable
private fun DeepSolveRow(
    state: StudyUiState,
    q: Question,
    vm: StudyViewModel,
    interactive: Boolean
) {
    val extra = shuaColors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // 流式输出区：模型逐字吐出的内容实时显示在这里。
        // 之前是「转圈等整包」，思考 1-3 分钟期间界面毫无变化，用户以为卡死；
        // 现在思考过程与正文都可见，等待感立刻降下来。
        if (state.deepSolving && (state.deepReasoning.isNotBlank() || state.deepStream.isNotBlank())) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (state.deepReasoning.isNotBlank()) {
                    var showReasoning by remember(state.deepStream.isBlank()) {
                        mutableStateOf(state.deepStream.isBlank())
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (showReasoning) "思考过程" else "思考过程（已折叠）",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "点击${if (showReasoning) "收起" else "展开"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = extra.terracotta,
                            modifier = Modifier.clickable { showReasoning = !showReasoning }
                        )
                    }
                    if (showReasoning) {
                        Markdown.MarkdownText(
                            text = state.deepReasoning,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (state.deepStream.isNotBlank()) {
                    Markdown.MarkdownText(
                        text = state.deepStream,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                if (state.deepStream.isBlank()) {
                    TypingDots()
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (state.deepSolving) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = extra.terracotta
                )
                Spacer(Modifier.width(6.dp))
                Text("深度解题中…", style = MaterialTheme.typography.labelSmall, color = extra.terracotta)
            } else {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(extra.terracottaSoft)
                        .clickable(enabled = interactive) { vm.deepSolve() }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        tint = extra.terracotta,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        if (state.deepSolved || q.deepSolved) "重新深度解题" else "深度解题",
                        style = MaterialTheme.typography.labelMedium,
                        color = extra.terracotta
                    )
                }
                Spacer(Modifier.width(8.dp))
                // 追问入口：深度解题后主用，没解题时也能直接问
                Row(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        .clickable(enabled = interactive) {
                            com.examhelper.shua.ui.sound.Haptics.tap()
                            vm.toggleAsk()
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.Chat,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        if (state.chat.isEmpty()) "追问 AI" else "继续问（${state.chat.count { it.isUser }}）",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        state.deepError?.let {
            Text(
                it,
                style = MaterialTheme.typography.labelSmall,
                color = extra.sage,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** 正文还没开始到达时给三个呼吸的圆点，暗示「在输出」而不是「卡住了」 */
@Composable
private fun TypingDots() {
    val extra = shuaColors
    val transition = rememberInfiniteTransition(label = "typing")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(
            animation = tween(1050, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "typingPhase"
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        repeat(3) { i ->
            val active = phase.toInt() % 3 == i
            Box(
                Modifier
                    .padding(horizontal = 2.dp)
                    .size(if (active) 7.dp else 5.dp)
                    .clip(CircleShape)
                    .background(extra.terracotta.copy(alpha = if (active) 0.85f else 0.35f))
            )
        }
    }
}

@Composable
private fun OptionRow(
    key: String,
    text: String,
    selected: Boolean,
    revealed: Boolean,
    isAnswer: Boolean,
    isWrongPick: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val extra = shuaColors
    val container = when {
        isAnswer -> extra.verdantSoft
        isWrongPick -> extra.sageSoft
        selected && !revealed -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surface
    }
    val borderColor = when {
        isAnswer -> extra.verdant.copy(alpha = 0.55f)
        isWrongPick -> extra.sage.copy(alpha = 0.5f)
        selected && !revealed -> extra.terracotta.copy(alpha = 0.45f)
        else -> extra.creamLine
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .background(container)
            .border(1.dp, borderColor, RoundedCornerShape(13.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(
                    when {
                        isAnswer -> extra.verdant
                        isWrongPick -> extra.sage
                        selected -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.surfaceVariant
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                key,
                style = monoStyle(12.sp, FontWeight.Medium),
                color = if (isAnswer || isWrongPick || selected) Color.White
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(10.dp))
        Latex.LatexText(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
            // 选项是单行高度受限的条目：不允许 $$ 撑成行间公式，否则整行错位
            allowDisplay = false
        )
        if (isAnswer) Icon(Icons.Filled.Check, "正确", modifier = Modifier.size(16.dp), tint = extra.verdant)
        if (isWrongPick) Icon(Icons.Filled.Close, "错误", modifier = Modifier.size(16.dp), tint = extra.sage)
    }
}

@Composable
private fun BottomControls(
    state: StudyUiState,
    vm: StudyViewModel,
    onBack: () -> Unit,
    compact: Boolean,
    // 翻页走卡片带动画；为空时退化为直接切题（速刷自动跳题等无动画场景）
    onFlipPrev: (() -> Unit)? = null,
    onFlipNext: (() -> Unit)? = null
) {
    val extra = shuaColors
    GlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .safeBottomPadding(minBottom = 10.dp)
            .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
        shape = RoundedCornerShape(20.dp),
        elevation = 12.dp
    ) {
        Column(
            Modifier
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .animateContentSize(),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            // 判分结果 + 速刷倒计时合并成一行，省高度
            val resultState = when {
                state.answered && state.correct == true -> "correct"
                state.answered && state.correct == false -> "wrong"
                else -> "none"
            }
            AnimatedContent(
                targetState = resultState,
                transitionSpec = {
                    fadeIn(tween(160)) togetherWith fadeOut(tween(100))
                },
                label = "answerResult"
            ) { result ->
                if (result == "correct" || result == "wrong") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (result == "correct") Icons.Filled.Check else Icons.Filled.Close,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = if (result == "correct") extra.verdant else extra.sage
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            if (result == "correct") "回答正确" else "回答错误",
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold),
                            color = if (result == "correct") extra.verdant else extra.sage
                        )
                        Spacer(Modifier.weight(1f))
                        state.countdown?.let { sec ->
                            Text(
                                "${sec}s 后下一题",
                                style = monoStyle(11.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(
                                onClick = vm::pauseCountdown,
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) {
                                Text("暂停", style = MaterialTheme.typography.labelSmall, color = extra.terracotta)
                            }
                        }
                    }
                } else state.countdown?.let { sec ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${sec}s 后自动下一题",
                            style = monoStyle(11.sp),
                            modifier = Modifier.weight(1f),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(onClick = vm::pauseCountdown) {
                            Text("暂停", style = MaterialTheme.typography.labelSmall, color = extra.terracotta)
                        }
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(
                    onClick = {
                        com.examhelper.shua.ui.sound.Haptics.tick()
                        onFlipPrev?.invoke() ?: vm.prev()
                    },
                    enabled = (state.session?.indexInQueue ?: 1) > 1,
                    modifier = Modifier
                        .weight(if (compact) 0.8f else 1f)
                        .heightIn(min = 44.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
                    shape = RoundedCornerShape(13.dp)
                ) {
                    Text(
                        "上一题",
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val canNext = state.answered || state.revealed || state.mode == StudyMode.RECITE
                val nextInteraction = remember { MutableInteractionSource() }
                val nextPressed by nextInteraction.collectIsPressedAsState()
                Box(
                    Modifier
                        .weight(1.4f)
                        .heightIn(min = 44.dp),
                    contentAlignment = Alignment.Center
                ) {
                    SquishyButtonSurface(
                        interactionSource = nextInteraction,
                        shape = RoundedCornerShape(13.dp),
                        shadowColor = Color.Black.copy(alpha = if (nextPressed) 0.30f else 0.16f),
                        backgroundColor = if (canNext) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp)
                            .clickable(
                                interactionSource = nextInteraction,
                                indication = null,
                                enabled = canNext
                            ) {
                                com.examhelper.shua.ui.sound.Haptics.tick()
                                onFlipNext?.invoke() ?: vm.next()
                            }
                    ) {
                        val label = when {
                            state.session?.nextQuestion == null && (state.answered || state.revealed) -> "完成"
                            state.answered || state.revealed -> "下一题"
                            else -> "先作答"
                        }
                        AnimatedContent(
                            targetState = label,
                            modifier = Modifier.align(Alignment.Center),
                            transitionSpec = {
                                fadeIn(tween(150)) togetherWith fadeOut(tween(90))
                            },
                            contentAlignment = Alignment.Center,
                            label = "nextButtonLabel"
                        ) { text ->
                            Text(
                                text,
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold),
                                color = if (canNext) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun canMoveForward(
    mode: StudyMode,
    answered: Boolean,
    revealed: Boolean,
    hasNext: Boolean
): Boolean = hasNext || answered || revealed || mode == StudyMode.RECITE

internal fun shouldShowAnswerCard(
    interactive: Boolean,
    answered: Boolean,
    revealed: Boolean,
    mode: StudyMode = StudyMode.SEQUENTIAL
): Boolean = revealed && (interactive || answered || mode == StudyMode.RECITE)

internal fun isQuestionAnswerVerified(q: Question): Boolean =
    q.answerVerified || (
        !q.originalAnswer.isNullOrBlank() &&
            com.examhelper.shua.data.generate.AnswerGenerator.answersMatch(q.originalAnswer, q.aiAnswer, q.type)
        )

@Composable
private fun SubmittedTextAnswerBlock(q: Question, textInput: String) {
    if (q.type != QuestionType.FILL && q.type != QuestionType.SHORT_ANSWER && q.type != QuestionType.TERM) return
    val trimmed = textInput.trim()
    if (trimmed.isEmpty()) return
    val extra = shuaColors
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            "我的作答",
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = extra.terracottaDeep
        )
        Latex.LatexText(
            text = trimmed,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            allowDisplay = false
        )
    }
}

/** 解析下方的小字免责声明（用户要求：内容为 AI 生成，可能会出错） */
@Composable
private fun AiDisclaimer() {
    Text(
        "内容为 AI 生成，可能会出错",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
    )
}

@Composable
private fun FinishedView(
    mode: StudyMode,
    total: Int,
    wrongCount: Int,
    wrongOnly: Boolean,
    onBack: () -> Unit,
    onRestart: () -> Unit,
    onBrushWrong: () -> Unit,
    onExitWrong: () -> Unit,
    onOpenAiReport: (() -> Unit)? = null
) {
    val extra = shuaColors
    Box(
        Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        GlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), elevation = 14.dp) {
            Column(
                Modifier.padding(horizontal = 22.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    Modifier.size(52.dp).clip(CircleShape).background(extra.terracottaSoft),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = null,
                        tint = extra.terracotta,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Text(
                    if (wrongOnly) "错题也刷完啦" else "这轮题目已经完成啦",
                    style = serifTitle(21.sp, FontWeight.Medium),
                    textAlign = TextAlign.Center
                )
                Text(
                    if (wrongOnly) "本轮错题 $total 题" + if (wrongCount > 0) " · 又错了 $wrongCount 题" else " · 全部拿下"
                    else "共 $total 题" + if (wrongCount > 0) " · 答错 $wrongCount 题" else " · 全对",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(4.dp))
                // 主按钮：返回（用户要求着重的是"返回"，不是"从头再来"）
                Button(
                    onClick = {
                        com.examhelper.shua.ui.sound.Haptics.done()
                        if (wrongOnly) onExitWrong() else onBack()
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                    shape = RoundedCornerShape(13.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Text(if (wrongOnly) "完成" else "返回", style = MaterialTheme.typography.labelLarge)
                }
                if (!wrongOnly && onOpenAiReport != null) {
                    OutlinedButton(
                        onClick = {
                            com.examhelper.shua.ui.sound.Haptics.done()
                            onOpenAiReport()
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                        shape = RoundedCornerShape(13.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = extra.amber),
                        border = BorderStroke(1.dp, extra.amber.copy(alpha = 0.55f))
                    ) {
                        Text(
                            "查看知识点掌握报告",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
                if (!wrongOnly && wrongCount > 0) {
                    OutlinedButton(
                        onClick = {
                            com.examhelper.shua.ui.sound.Haptics.done()
                            onBrushWrong()
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                        shape = RoundedCornerShape(13.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = extra.terracottaDeep),
                        border = BorderStroke(1.dp, extra.terracotta.copy(alpha = 0.55f))
                    ) {
                        Text(
                            "刷本轮错题（$wrongCount）",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
                if (!wrongOnly) {
                    TextButton(
                        onClick = {
                            com.examhelper.shua.ui.sound.Haptics.done()
                            onRestart()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            if (mode == StudyMode.RANDOM) "重新随机巩固" else "从头再来",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }
}

/** 选择题答案附内容预览，字母错位时用户可直接核对内容 */
private fun answerContentPreview(q: Question): String? {
    if (q.type != QuestionType.SINGLE && q.type != QuestionType.MULTIPLE) return null
    val ans = q.answer ?: return null
    val letters = ans.filter { it in 'A'..'E' }
    if (letters.isEmpty()) return null
    val options = QuestionChoices.forQuestion(q)
    return options.filter { it.key.isNotEmpty() && letters.contains(it.key[0]) }
        // 不按字符硬切：LaTeX 命令被截断后会渲染成源码。完整传入，由 maxLines + Ellipsis 在排版层省略
        .joinToString("、") { it.text }
        .ifBlank { null }
}
