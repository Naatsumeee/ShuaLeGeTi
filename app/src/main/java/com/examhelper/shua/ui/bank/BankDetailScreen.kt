package com.examhelper.shua.ui.bank

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.viewmodel.compose.viewModel
import com.examhelper.shua.ShuaApp
import com.examhelper.shua.data.db.QuestionBank
import com.examhelper.shua.data.db.StudyMode
import com.examhelper.shua.data.settings.AppSettings
import com.examhelper.shua.ui.sound.Haptics
import com.examhelper.shua.ui.theme.ChipTone
import com.examhelper.shua.ui.theme.CompactTopBar
import com.examhelper.shua.ui.theme.GlassIconButton
import com.examhelper.shua.ui.theme.GlassSurface
import com.examhelper.shua.ui.theme.MonoText
import com.examhelper.shua.ui.theme.PaperCard
import com.examhelper.shua.ui.theme.SectionLabel
import com.examhelper.shua.ui.theme.SemanticChip
import com.examhelper.shua.ui.theme.VisibleSlot
import com.examhelper.shua.ui.theme.safeBottomPadding
import com.examhelper.shua.ui.theme.safeTopPadding
import com.examhelper.shua.ui.theme.serifTitle
import com.examhelper.shua.ui.theme.shouldSwapDown
import com.examhelper.shua.ui.theme.shouldSwapUp
import com.examhelper.shua.ui.theme.shuaColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 题库详情：玻璃封面卡（大数字 + 双覆盖率）+ 模式入口列表 + 底部操作。
 */
@Composable
fun BankDetailScreen(
    bankId: Long,
    allGroup: Boolean = false,
    onBack: () -> Unit,
    onStartStudy: (StudyMode, Boolean) -> Unit,
    onGenerate: (List<Long>) -> Unit,
    onEdit: (List<Long>) -> Unit,
    onOpenKnowledge: (Long) -> Unit = {},
    onOpenNotes: (Long, Boolean) -> Unit = { _, _ -> },
    onOpenAiReport: (Long) -> Unit = {},
    onOpenGroupChild: (Long) -> Unit = {},
    onOpenGroupAll: () -> Unit = {},
    onContinueAddChild: (Long) -> Unit = {}
) {
    val vm: BankDetailViewModel = viewModel()
    var bank by remember { mutableStateOf<QuestionBank?>(null) }
    var totalQuestions by remember { mutableStateOf(0) }
    var noAnswer by remember { mutableStateOf(0) }
    var noAnalysis by remember { mutableStateOf(0) }
    var noteQuestionCount by remember { mutableStateOf(0) }
    var noteTotalCount by remember { mutableStateOf(0) }
    val context = LocalContext.current
    var pendingIncludeAi by remember { mutableStateOf(true) }
    var showExportDialog by remember { mutableStateOf(false) }
    var showPdfExportDialog by remember { mutableStateOf(false) }
    var showShuffleDialog by remember { mutableStateOf(false) }
    var pdfIncludeAnswers by remember { mutableStateOf(true) }
    var pdfPlacement by remember { mutableStateOf(com.examhelper.shua.data.model.PdfAnswerPlacement.AFTER_EACH) }
    var exportStats by remember { mutableStateOf<BankDetailViewModel.ExportStats?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var groupChildren by remember { mutableStateOf<List<QuestionBank>>(emptyList()) }
    var renamingChild by remember { mutableStateOf<QuestionBank?>(null) }
    var deletingChild by remember { mutableStateOf<QuestionBank?>(null) }
    val exportMsg by vm.exportMessage.collectAsState()
    val pdfExporting by vm.pdfExporting.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val settings by remember { ShuaApp.instance.container.settings.settings }
        .collectAsState(initial = AppSettings())
    val extra = shuaColors
    val listState = rememberLazyListState()
    var draggingChildId by remember { mutableStateOf<Long?>(null) }
    var dragStartOffset by remember { mutableFloatStateOf(0f) }
    var draggedHeight by remember { mutableFloatStateOf(0f) }
    var dragTotalY by remember { mutableFloatStateOf(0f) }

    suspend fun refreshGroupData() {
        val loaded = vm.loadBank(bankId)
        bank = loaded
        groupChildren = if (loaded?.isGroup == true) vm.groupBanks(bankId) else emptyList()
        totalQuestions = loaded?.let { vm.cardCount(it) } ?: 0
        noAnswer = vm.countNoAnswer(bankId)
        noAnalysis = vm.countNoAnalysis(bankId)
        val (nq, nt) = vm.noteSummary(bankId)
        noteQuestionCount = nq
        noteTotalCount = nt
    }

    LaunchedEffect(exportMsg) {
        val m = exportMsg ?: return@LaunchedEffect
        snackbar.showSnackbar(m)
        vm.consumeExportMessage()
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) vm.exportTo(uri, bankId, pendingIncludeAi, context)
    }

    val exportQbkLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) vm.exportQbkTo(uri, bankId, pendingIncludeAi, context)
    }

    val exportPdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        if (uri != null) vm.exportPdfTo(uri, bankId, pdfIncludeAnswers, pdfPlacement, context)
    }

    LaunchedEffect(bankId) {
        refreshGroupData()
    }

    val isGroupLanding = bank?.isGroup == true && !allGroup
    val groupDragMod = if (isGroupLanding) {
        Modifier.pointerInput(listState) {
            var layoutInfoAtLastSwap: LazyListLayoutInfo? = null
            detectDragGesturesAfterLongPress(
                onDragStart = { offset ->
                    val hit = listState.layoutInfo.visibleItemsInfo.firstOrNull { item ->
                        item.key is Long && offset.y >= item.offset && offset.y <= item.offset + item.size
                    } ?: return@detectDragGesturesAfterLongPress
                    val childId = hit.key as Long
                    layoutInfoAtLastSwap = null
                    draggingChildId = childId
                    dragStartOffset = hit.offset.toFloat()
                    draggedHeight = hit.size.toFloat()
                    dragTotalY = 0f
                    Haptics.longPress()
                },
                onDrag = { change, drag ->
                    val dragId = draggingChildId ?: return@detectDragGesturesAfterLongPress
                    change.consume()
                    dragTotalY += drag.y
                    val layoutInfo = listState.layoutInfo
                    if (layoutInfo === layoutInfoAtLastSwap) return@detectDragGesturesAfterLongPress
                    val list = groupChildren
                    val currentIndex = list.indexOfFirst { it.id == dragId }
                    if (currentIndex < 0) return@detectDragGesturesAfterLongPress
                    val curInfo = layoutInfo.visibleItemsInfo.firstOrNull { it.key == dragId }
                        ?: return@detectDragGesturesAfterLongPress
                    val curSlot = VisibleSlot(curInfo.index, curInfo.offset, curInfo.size)
                    val desiredCenter = dragStartOffset + dragTotalY + draggedHeight / 2f
                    val next = list.getOrNull(currentIndex + 1)
                    val previous = list.getOrNull(currentIndex - 1)
                    val nextInfo = next?.let { cand -> layoutInfo.visibleItemsInfo.firstOrNull { it.key == cand.id } }
                    val prevInfo = previous?.let { cand -> layoutInfo.visibleItemsInfo.firstOrNull { it.key == cand.id } }
                    when {
                        next != null && nextInfo != null && shouldSwapDown(
                            desiredCenter, curSlot, VisibleSlot(nextInfo.index, nextInfo.offset, nextInfo.size)
                        ) -> {
                            layoutInfoAtLastSwap = layoutInfo
                            groupChildren = list.toMutableList().apply {
                                add(currentIndex + 1, removeAt(currentIndex))
                            }
                        }
                        previous != null && prevInfo != null && shouldSwapUp(
                            desiredCenter, curSlot, VisibleSlot(prevInfo.index, prevInfo.offset, prevInfo.size)
                        ) -> {
                            layoutInfoAtLastSwap = layoutInfo
                            groupChildren = list.toMutableList().apply {
                                add(currentIndex - 1, removeAt(currentIndex))
                            }
                        }
                    }
                },
                onDragEnd = {
                    if (draggingChildId == null) return@detectDragGesturesAfterLongPress
                    val finalOrder = groupChildren.map { it.id }
                    layoutInfoAtLastSwap = null
                    dragTotalY = 0f
                    draggingChildId = null
                    vm.reorderGroupChildren(finalOrder)
                },
                onDragCancel = {
                    layoutInfoAtLastSwap = null
                    dragTotalY = 0f
                    draggingChildId = null
                }
            )
        }
    } else Modifier

    Box(Modifier.fillMaxSize().safeTopPadding().safeBottomPadding(minBottom = 6.dp)) {
    Column(Modifier.fillMaxSize()) {
        CompactTopBar(title = if (allGroup) "全题库组" else bank?.name ?: "题库", onBack = onBack)

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().then(groupDragMod),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            bank?.let { b ->
                if (b.isGroup && !allGroup) {
                    item(key = "all_group_header") { SectionLabel("全题库组", trailing = "1 个题库") }
                    item(key = "all_group_card") {
                        PaperCard(Modifier.fillMaxWidth()) {
                            ModeRow(
                                "全题库组",
                                "题库组共 $totalQuestions 道题 · 进入聚合题库",
                                StudyMode.SEQUENTIAL
                            ) { onOpenGroupAll() }
                        }
                    }
                    item(key = "group_children_header") {
                        SectionLabel("题库组", trailing = "${groupChildren.size} 个题库 · 长按拖动排序")
                    }
                    items(groupChildren, key = { it.id }) { child ->
                        val isDragging = draggingChildId == child.id
                        GroupChildCard(
                            child = child,
                            dragging = isDragging,
                            modifier = Modifier
                                .then(if (isDragging) Modifier.zIndex(1f) else Modifier.animateItem())
                                .graphicsLayer {
                                    if (isDragging) {
                                        val info = listState.layoutInfo.visibleItemsInfo
                                            .firstOrNull { it.key == child.id }
                                        translationY = if (info != null) {
                                            (dragStartOffset + dragTotalY) - info.offset
                                        } else 0f
                                        shadowElevation = 18f
                                        scaleX = 1.02f
                                        scaleY = 1.02f
                                    } else {
                                        translationY = 0f
                                        shadowElevation = 0f
                                        scaleX = 1f
                                        scaleY = 1f
                                    }
                                },
                            onClick = { onOpenGroupChild(child.id) },
                            onRename = { renamingChild = child },
                            onRemoveFromGroup = {
                                vm.removeChildFromGroup(bankId, child.id) { dissolved ->
                                    if (dissolved) {
                                        onBack()
                                    } else {
                                        groupChildren = groupChildren.filterNot { it.id == child.id }
                                        totalQuestions = groupChildren.sumOf { it.questionCount }
                                    }
                                }
                            },
                            onContinueAdd = { onContinueAddChild(child.id) },
                            onDelete = { deletingChild = child }
                        )
                    }
                }
                if (b.isGroup && !allGroup) return@let
                item {
                    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), elevation = 12.dp) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.Bottom) {
                                if (allGroup) {
                                    Text(
                                        "题库组共",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(bottom = 8.dp, end = 5.dp)
                                    )
                                }
                                Text(
                                    "$totalQuestions",
                                    style = serifTitle(42.sp, FontWeight.Medium),
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    " 道题",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = 7.dp, start = 3.dp)
                                )
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                CoverageBar(
                                    "答案覆盖率",
                                    if (totalQuestions == 0) 0 else (totalQuestions - noAnswer) * 100 / totalQuestions,
                                    "${totalQuestions - noAnswer}/$totalQuestions",
                                    Modifier.weight(1f),
                                    extra.terracotta
                                )
                                CoverageBar(
                                    "解析覆盖率",
                                    if (totalQuestions == 0) 0 else (totalQuestions - noAnalysis) * 100 / totalQuestions,
                                    "${totalQuestions - noAnalysis}/$totalQuestions",
                                    Modifier.weight(1f),
                                    extra.amber
                                )
                            }
                            if (noAnswer > 0 || noAnalysis > 0) {
                                Text(
                                    "缺 $noAnswer 题答案 · 缺 $noAnalysis 题解析，可在下方一键生成",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                item { SectionLabel("刷题模式", trailing = "选范围后再开始") }

                item {
                    PaperCard(Modifier.fillMaxWidth()) {
                        Column {
                            ModeRow("标准做题", "作答即判对错，看解析再下一题", StudyMode.SEQUENTIAL, tag = if (allGroup) "全题库组" else null) { onStartStudy(StudyMode.SEQUENTIAL, allGroup) }
                            Divider()
                            ModeRow("速刷模式", "作答后直出答案，${settings.speedModeSeconds} 秒自动跳题", StudyMode.SPEED, tag = if (allGroup) "全题库组" else null) { onStartStudy(StudyMode.SPEED, allGroup) }
                            Divider()
                            ModeRow("背题模式", "直接展开答案与解析，快速过题", StudyMode.RECITE, tag = if (allGroup) "全题库组" else null) { onStartStudy(StudyMode.RECITE, allGroup) }
                            Divider()
                            ModeRow("随机巩固", "乱序抽题不重复，进度可重置", StudyMode.RANDOM, tag = if (allGroup) "全题库组" else null) { onStartStudy(StudyMode.RANDOM, allGroup) }
                            Divider()
                            ModeRow("测试模式", "选范围组卷，答题卡跳题，交卷出报告", StudyMode.EXAM, tag = if (allGroup) "全题库组" else null) { onStartStudy(StudyMode.EXAM, allGroup) }
                            Divider()
                            val shuffleModes = settings.optionShuffleModesByBank[bankId].orEmpty()
                            ActionRow(
                                title = "选项乱序设置",
                                subtitle = if (shuffleModes.isEmpty()) {
                                    "当前未开启 · 仅影响显示，不改本地题库"
                                } else {
                                    "已开启：${shuffleModes.joinToString("、") { studyModeShortLabel(it) }}"
                                },
                                onClick = { showShuffleDialog = true }
                            )
                            Divider()
                            val autoKill = bankId in settings.autoKillBanks
                            Row(
                                Modifier.fillMaxWidth().toggleable(
                                    value = autoKill,
                                    role = androidx.compose.ui.semantics.Role.Switch,
                                    onValueChange = { vm.setAutoKill(bankId, it) }
                                ).padding(horizontal = 14.dp, vertical = 13.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text("首次答对自动斩题", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "仅标准、速刷、随机。测试和背题自评也计入首次作答。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(checked = autoKill, onCheckedChange = null)
                            }
                        }
                    }
                }

                item { SectionLabel("题库维护") }

                item {
                    PaperCard(Modifier.fillMaxWidth()) {
                        Column {
                            if (!b.isGroup && b.aiCategory != null) {
                                ActionRow(
                                    title = "知识点掌握数据报告",
                                    subtitle = "查看各知识点正确率、薄弱点排行并一键针对薄弱点再出题",
                                    onClick = { onOpenAiReport(bankId) }
                                )
                                Divider()
                            }
                            ActionRow(
                                title = if (noAnswer > 0) "AI 生成答案 · 缺 $noAnswer 题" else "AI 重新生成答案",
                                subtitle = if (b.isGroup && !allGroup) {
                                    "请进入下方子题库生成"
                                } else {
                                    "补全答案与解析"
                                },
                                onClick = { onGenerate(if (b.isGroup) groupChildren.map { it.id } else listOf(bankId)) }
                            )
                            Divider()
                            ActionRow(
                                title = "编辑题目 / 章节划分",
                                subtitle = if (b.isGroup && !allGroup) {
                                    "请进入下方子题库编辑"
                                } else {
                                    "批量分章或逐题编辑"
                                },
                                onClick = { onEdit(if (b.isGroup) groupChildren.map { it.id } else listOf(bankId)) }
                            )
                            Divider()
                            ActionRow(
                                title = if (pdfExporting) "正在导出 PDF…" else "导出为 PDF",
                                subtitle = if (b.isGroup && !allGroup) {
                                    "请进入下方子题库导出"
                                } else {
                                    "支持仅题目 / 题后解析 / 文末解析，可打印复习"
                                },
                                onClick = {
                                    if (!b.isGroup && !pdfExporting) {
                                        showPdfExportDialog = true
                                    }
                                }
                            )
                            Divider()
                            ActionRow(
                                title = "导出题库",
                                subtitle = if (b.isGroup && !allGroup) {
                                    "请进入下方子题库导出"
                                } else {
                                    "无配图导出 .json，含配图自动打包 .qbk"
                                },
                                onClick = {
                                    if (!b.isGroup) {
                                        exportStats = null
                                        showExportDialog = true
                                    }
                                }
                            )
                        }
                    }
                }

                item { SectionLabel("笔记与知识库") }

                item {
                    PaperCard(Modifier.fillMaxWidth()) {
                        Column {
                            ActionRow(
                                title = "题目笔记",
                                subtitle = if (noteTotalCount > 0) {
                                    "共 $noteQuestionCount 道题 · $noteTotalCount 条笔记，按章节顺序查看与编辑"
                                } else {
                                    "暂无笔记 · 刷题时可随时记录并在此集中查看编辑"
                                },
                                onClick = { onOpenNotes(bankId, allGroup) }
                            )
                            if (!b.isGroup && b.aiCategory == null) {
                                Divider()
                                ActionRow(
                                    title = "提炼为知识库 · 神经图谱 / AI 出题",
                                    subtitle = "按自定义风格提炼树状知识点与关联图谱，并针对薄弱点出题",
                                    onClick = { onOpenKnowledge(bankId) }
                                )
                            }
                        }
                    }
                }

                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TextButton(
                            onClick = onBack,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 46.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
                            shape = RoundedCornerShape(14.dp)
                        ) { Text("返回", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        Button(
                            onClick = { showDeleteConfirm = true },
                            modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = extra.sageSoft)
                        ) { Text("删除题库", color = extra.sage) }
                    }
                }
            }
        }
    }
    SnackbarHost(
        hostState = snackbar,
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp)
    )
    }

    if (showPdfExportDialog) {
        AlertDialog(
            onDismissRequest = { showPdfExportDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(22.dp),
            title = { Text("导出为 PDF", style = serifTitle(18.sp, FontWeight.Medium)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("包含答案与解析", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                if (pdfIncludeAnswers) "导出题目并附带参考答案及解析" else "仅导出题目，适合打印自测",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = pdfIncludeAnswers,
                            onCheckedChange = { pdfIncludeAnswers = it },
                            colors = SwitchDefaults.colors(checkedTrackColor = MaterialTheme.colorScheme.primary)
                        )
                    }
                    if (pdfIncludeAnswers) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = pdfPlacement == com.examhelper.shua.data.model.PdfAnswerPlacement.AFTER_EACH,
                                onClick = { pdfPlacement = com.examhelper.shua.data.model.PdfAnswerPlacement.AFTER_EACH },
                                label = { Text("题后解析") },
                                modifier = Modifier.weight(1f)
                            )
                            FilterChip(
                                selected = pdfPlacement == com.examhelper.shua.data.model.PdfAnswerPlacement.AT_END,
                                onClick = { pdfPlacement = com.examhelper.shua.data.model.PdfAnswerPlacement.AT_END },
                                label = { Text("文末集中解析") },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    showPdfExportDialog = false
                    val name = bank?.name ?: "题库"
                    val prefix = if (bank?.aiCategory != null) "AI出题" else "导出题库"
                    exportPdfLauncher.launch(com.examhelper.shua.data.pdf.PdfExportNaming.fileName(name, prefix = prefix))
                }) { Text("选择位置并导出") }
            },
            dismissButton = { TextButton(onClick = { showPdfExportDialog = false }) { Text("取消") } }
        )
    }

    if (showExportDialog) {
        LaunchedEffect(Unit) { exportStats = vm.exportStats(bankId) }
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(22.dp),
            title = { Text("导出题库", style = serifTitle(18.sp, FontWeight.Medium)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    exportStats?.let {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SemanticChip("共 ${it.total} 题", ChipTone.Neutral)
                            SemanticChip("有答案 ${it.withAnswer}", ChipTone.Brand)
                            SemanticChip("AI 生成 ${it.aiCount}", ChipTone.Amber)
                        }
                        if (it.hasImages) {
                            Text(
                                "本题库含 ${it.imageCount} 张配图，将自动打包为 .qbk 格式导出",
                                style = MaterialTheme.typography.labelSmall,
                                color = extra.terracottaDeep
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("包含 AI 生成的答案与解析", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "关闭后仅保留原题与手动修改内容",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = pendingIncludeAi,
                            onCheckedChange = { pendingIncludeAi = it },
                            colors = SwitchDefaults.colors(checkedTrackColor = MaterialTheme.colorScheme.primary)
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    showExportDialog = false
                    val base = bank?.name ?: "bank"
                    if (exportStats?.hasImages == true) {
                        exportQbkLauncher.launch("$base.qbk")
                    } else {
                        exportLauncher.launch("$base.json")
                    }
                }) { Text("选择位置并导出") }
            },
            dismissButton = { TextButton(onClick = { showExportDialog = false }) { Text("取消") } }
        )
    }

    if (showShuffleDialog) {
        val currentModes = settings.optionShuffleModesByBank[bankId].orEmpty()
        var draft by remember(bankId, currentModes) { mutableStateOf(currentModes) }
        AlertDialog(
            onDismissRequest = { showShuffleDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(22.dp),
            title = { Text("选项乱序设置", style = serifTitle(18.sp, FontWeight.Medium)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "仅打乱单选/多选题的显示顺序，提交判分与入库一律映射回原选项字母，绝不影响本地数据库、错题本、测试报告与编辑页。判断题与 B1/B2 共用备选答案不打乱。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    StudyMode.entries.forEach { m ->
                        val checked = m in draft
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    draft = if (checked) draft - m else draft + m
                                }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { on ->
                                    draft = if (on) draft + m else draft - m
                                }
                            )
                            Text(
                                studyModeFullLabel(m),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        vm.setOptionShuffleModes(bankId, draft)
                        showShuffleDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = extra.terracotta)
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showShuffleDialog = false }) { Text("取消") }
            }
        )
    }

    renamingChild?.let { child ->
        var text by remember(child.id) { mutableStateOf(child.name) }
        AlertDialog(
            onDismissRequest = { renamingChild = null },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(22.dp),
            title = { Text("编辑名称", style = serifTitle(18.sp, FontWeight.Medium)) },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    label = { Text("题库名称") }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = text.trim()
                        if (trimmed.isNotEmpty()) {
                            vm.renameChildBank(child.id, trimmed) {
                                groupChildren = groupChildren.map {
                                    if (it.id == child.id) it.copy(name = trimmed) else it
                                }
                            }
                        }
                        renamingChild = null
                    },
                    enabled = text.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = extra.terracotta)
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { renamingChild = null }) { Text("取消") }
            }
        )
    }

    deletingChild?.let { child ->
        AlertDialog(
            onDismissRequest = { deletingChild = null },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(22.dp),
            title = { Text("删除题库", style = serifTitle(18.sp, FontWeight.Medium)) },
            text = {
                Text(
                    "将删除「${child.name}」及其全部题目、答题记录与进度，无法恢复。若组内无剩余题库，将自动解散该题库组。",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val targetId = child.id
                        deletingChild = null
                        vm.deleteChildBank(bankId, targetId) { dissolved ->
                            if (dissolved) {
                                onBack()
                            } else {
                                groupChildren = groupChildren.filterNot { it.id == targetId }
                                totalQuestions = groupChildren.sumOf { it.questionCount }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = extra.sage)
                ) { Text("确认删除") }
            },
            dismissButton = {
                TextButton(onClick = { deletingChild = null }) { Text("取消") }
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(22.dp),
            title = { Text("删除题库", style = serifTitle(18.sp, FontWeight.Medium)) },
            text = { Text("将删除「${bank?.name ?: ""}」及其全部题目、答题记录与进度，无法恢复。", style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        vm.deleteBank(bankId, onBack)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = extra.sage)
                ) { Text("确认删除") }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") } }
        )
    }
}

@Composable
private fun CoverageBar(label: String, percent: Int, ratio: String, modifier: Modifier, color: androidx.compose.ui.graphics.Color) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            MonoText("$percent%", size = 11.sp, color = color)
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Box(
                Modifier
                    .fillMaxWidth(percent / 100f)
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(color)
            )
        }
        Text(ratio, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
    }
}

@Composable
private fun ModeRow(title: String, subtitle: String, mode: StudyMode, tag: String? = null, onStart: (StudyMode) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onStart(mode) }
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
        )
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = serifTitle(15.sp, FontWeight.Medium), color = MaterialTheme.colorScheme.onSurface)
                tag?.let {
                    Spacer(Modifier.width(6.dp))
                    SemanticChip(it, ChipTone.Brand)
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.outline
        )
    }
}

@Composable
private fun ActionRow(title: String, subtitle: String, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun GroupChildCard(
    child: QuestionBank,
    dragging: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onRemoveFromGroup: () -> Unit,
    onContinueAdd: () -> Unit,
    onDelete: () -> Unit
) {
    val extra = shuaColors
    var menuOpen by remember(child.id) { mutableStateOf(false) }
    val fmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    val spineColor = child.accentColor?.let { Color(it.toInt()) } ?: extra.terracotta
    PaperCard(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(extra.cardRadius),
        borderColor = if (dragging) extra.terracotta.copy(alpha = 0.65f) else extra.creamLine
    ) {
        Row(
            Modifier.padding(16.dp).height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .width(5.dp)
                    .fillMaxHeight()
                    .heightIn(min = 42.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Brush.verticalGradient(listOf(spineColor, spineColor.copy(alpha = 0.25f))))
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    child.name,
                    style = serifTitle(16.sp, FontWeight.Medium),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface
                )
                child.note?.takeIf { it.isNotBlank() }?.let { note ->
                    Text(
                        note,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(5.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MonoText("${child.questionCount} 题")
                    Text(" · ", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                    Text(
                        fmt.format(Date(child.createdAt)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            }
            Box {
                GlassIconButton(
                    icon = Icons.Filled.MoreVert,
                    contentDescription = "更多操作",
                    onClick = { menuOpen = true }
                )
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("编辑名称") },
                        onClick = { menuOpen = false; onRename() }
                    )
                    DropdownMenuItem(
                        text = { Text("移出题库组") },
                        onClick = { menuOpen = false; onRemoveFromGroup() }
                    )
                    DropdownMenuItem(
                        text = { Text("继续添加题目") },
                        onClick = { menuOpen = false; onContinueAdd() }
                    )
                    DropdownMenuItem(
                        text = { Text("删除题库", color = extra.sage) },
                        onClick = { menuOpen = false; onDelete() }
                    )
                }
            }
        }
    }
}

private fun studyModeShortLabel(mode: StudyMode): String = when (mode) {
    StudyMode.SEQUENTIAL -> "标准"
    StudyMode.SPEED -> "速刷"
    StudyMode.RECITE -> "背题"
    StudyMode.RANDOM -> "随机"
    StudyMode.EXAM -> "测试"
}

private fun studyModeFullLabel(mode: StudyMode): String = when (mode) {
    StudyMode.SEQUENTIAL -> "标准做题"
    StudyMode.SPEED -> "速刷模式"
    StudyMode.RECITE -> "背题模式"
    StudyMode.RANDOM -> "随机巩固"
    StudyMode.EXAM -> "测试模式"
}

@Composable
private fun Divider() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp)
            .height(1.dp)
            .background(shuaColors.creamLine)
    )
}
