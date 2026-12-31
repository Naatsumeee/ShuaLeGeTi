package com.examhelper.shua.ui.bank

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.Icons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import com.examhelper.shua.data.db.QuestionBank
import com.examhelper.shua.ui.sound.Haptics
import com.examhelper.shua.ui.theme.ChipTone
import com.examhelper.shua.ui.theme.CompactTopBar
import com.examhelper.shua.ui.theme.GlassIconButton
import com.examhelper.shua.ui.theme.GlassSurface
import com.examhelper.shua.ui.theme.MonoText
import com.examhelper.shua.ui.theme.PaperCard
import com.examhelper.shua.ui.theme.SemanticChip
import com.examhelper.shua.ui.theme.serifTitle
import com.examhelper.shua.ui.theme.shuaColors
import com.examhelper.shua.ui.theme.safeBottomPadding
import androidx.compose.animation.core.spring
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun BankListScreen(
    onOpenBank: (Long) -> Unit,
    onImportText: () -> Unit,
    onImportFile: (String?) -> Unit,
    onContinueAdd: (Long) -> Unit,
    onSearch: () -> Unit,
    onOpenKnowledge: () -> Unit = {},
    onOpenAiFolder: () -> Unit = {},
    showKnowledgeButton: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val vm: BankListViewModel = viewModel()
    val askVm: HomeAskViewModel = viewModel()
    val allBanks by vm.banks.collectAsState()
    val jobs by vm.jobs.collectAsState()
    val aiSessions by remember { com.examhelper.shua.ShuaApp.instance.container.aiPracticeRepo.observeAllSessions() }
        .collectAsState(initial = emptyList())
    val askOpen by askVm.open.collectAsState()
    val askState by askVm.state.collectAsState()
    var deleting by remember { mutableStateOf<QuestionBank?>(null) }
    var renaming by remember { mutableStateOf<QuestionBank?>(null) }
    var hidingFromHome by remember { mutableStateOf<QuestionBank?>(null) }
    var importMenuOpen by remember { mutableStateOf(false) }
    var emptyImportOpen by remember { mutableStateOf(false) }
    var showArchived by remember { mutableStateOf(false) }
    var editMode by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<Long>() }
    var groupDialog by remember { mutableStateOf<BankAction?>(null) }
    var deleteBatch by remember { mutableStateOf(false) }
    var confirmUndoMerge by remember { mutableStateOf<QuestionBank?>(null) }
    var discardingJob by remember { mutableStateOf<com.examhelper.shua.data.db.ImportJob?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    val extra = shuaColors
    val activeJobs = jobs.filter {
        it.stage != "FAILED" && it.stage != "CANCELED" &&
            !it.id.startsWith(com.examhelper.shua.data.importjob.ImportPipelineWorker.INSERT_JOB_PREFIX)
    }
    val activeAiSessions = aiSessions.filter { it.status == "GENERATING" }
    val aiFolderBanks = allBanks.filter { it.aiCategory != null && !it.archived }
    val aiCategoryCount = aiFolderBanks.mapNotNull { it.aiCategory }.distinct().size
    val showAiFolder = aiFolderBanks.isNotEmpty() || activeAiSessions.isNotEmpty()
    // 归档的默认收起来，只在最下面留一个小字按钮
    // 已归组的子题库只从对应题库组进入；AI 出题库默认只在「AI出题」文件夹内，勾选「移动到主页」后在顶层显示。
    val topLevelBanks = allBanks.filter { it.groupId == null && (it.aiCategory == null || it.showOnHome) }
    val banks = topLevelBanks.filter { !it.archived }
    val archivedBanks = topLevelBanks.filter { it.archived }
    val listState = rememberLazyListState()
    val reorderScope = rememberCoroutineScope()
    var orderedBanks by remember { mutableStateOf(banks) }
    var draggingBankId by remember { mutableStateOf<Long?>(null) }
    var dragStartOffset by remember { mutableFloatStateOf(0f) }
    var draggedHeight by remember { mutableFloatStateOf(0f) }
    var dragTotalY by remember { mutableFloatStateOf(0f) }
    var suppressClickFor by remember { mutableStateOf<Long?>(null) }
    val latestEditMode by androidx.compose.runtime.rememberUpdatedState(editMode)

    BackHandler(enabled = editMode) {
        editMode = false
        selected.clear()
    }

    LaunchedEffect(banks) {
        if (draggingBankId == null) orderedBanks = banks
    }

        Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = contentPadding.calculateTopPadding() + 4.dp)
        ) {
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
                val count = 3 + (if (allBanks.isNotEmpty()) 1 else 0) + (if (showKnowledgeButton) 1 else 0)
                val titleSpace = with(LocalDensity.current) { 48.sp.toDp() } + 76.dp
                val available = maxWidth - titleSpace
                val overflow = available < (count * 42).dp
                val showImportLabel = available >= (count * 42 + 44).dp
                val pinKnowledge = showKnowledgeButton && (!overflow || available >= 168.dp)
                val pomodoroCtrl = remember { com.examhelper.shua.ShuaApp.instance.container.pomodoroController }
                val pomodoroState by pomodoroCtrl.state.collectAsState()
                val toggleEdit = {
                    Haptics.tap()
                    editMode = !editMode
                    if (!editMode) selected.clear()
                }
                CompactTopBar(title = "刷题") {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (overflow) {
                            var menu by remember { mutableStateOf(false) }
                            Box {
                                GlassIconButton(Icons.Filled.MoreVert, "更多操作", { menu = true })
                                DropdownMenu(menu, { menu = false }) {
                                    DropdownMenuItem({ Text("番茄钟") }, { menu = false; pomodoroCtrl.openPanel() })
                                    if (allBanks.isNotEmpty()) DropdownMenuItem(
                                        { Text(if (editMode) "退出编辑" else "编辑题库") }, { menu = false; toggleEdit() })
                                    if (showKnowledgeButton && !pinKnowledge) DropdownMenuItem({ Text("知识库") }, { menu = false; onOpenKnowledge() })
                                }
                            }
                        } else {
                            GlassIconButton(Icons.Filled.Timer, "番茄钟", { Haptics.tap(); pomodoroCtrl.openPanel() },
                                tint = if (pomodoroState.phase.isActive) extra.terracottaDeep else MaterialTheme.colorScheme.onSurfaceVariant)
                            if (allBanks.isNotEmpty()) GlassIconButton(Icons.Filled.Edit,
                                if (editMode) "退出编辑" else "编辑题库", toggleEdit,
                                tint = if (editMode) extra.terracottaDeep else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (pinKnowledge) GlassIconButton(Icons.Filled.Hub, "知识库", onOpenKnowledge)
                        GlassIconButton(Icons.Filled.AutoAwesome, "问 AI", {
                            Haptics.tap()
                            if (askOpen) askVm.close() else askVm.toggle()
                        }, tint = if (askOpen) MaterialTheme.colorScheme.onPrimary else extra.terracotta,
                            containerColor = if (askOpen) extra.terracotta else extra.terracottaSoft)
                        Box {
                            Row(Modifier.height(36.dp).clip(RoundedCornerShape(18.dp))
                                .background(MaterialTheme.colorScheme.primary).clickable { importMenuOpen = true }
                                .padding(horizontal = if (showImportLabel) 12.dp else 8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Add, if (showImportLabel) null else "导入",
                                    tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp))
                                if (showImportLabel) {
                                    Spacer(Modifier.width(4.dp))
                                    Text("导入", style = MaterialTheme.typography.labelLarge, maxLines = 1,
                                        color = MaterialTheme.colorScheme.onPrimary)
                                }
                            }
                            DropdownMenu(expanded = importMenuOpen, onDismissRequest = { importMenuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text("文件 / 拍照 / 扫描 PDF（OCR）") },
                                    onClick = { importMenuOpen = false; onImportFile(null) }
                                )
                                DropdownMenuItem(
                                    text = { Text("粘贴题目文本") },
                                    onClick = { importMenuOpen = false; onImportText() }
                                )
                            }
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                    .clickable(onClick = onSearch).heightIn(min = 38.dp).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Filled.Search, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("搜索题干、选项或解析", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }

            if (allBanks.isEmpty() && activeJobs.isEmpty() && !showAiFolder) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(horizontal = 32.dp)
                    ) {
                        Box(
                            Modifier.size(64.dp).clip(CircleShape)
                                .background(extra.terracotta.copy(alpha = 0.10f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Filled.Description,
                                contentDescription = null,
                                tint = extra.terracotta,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                        Text("还没有题库", style = serifTitle(20.sp, FontWeight.Medium))
                        Text(
                            "支持 PDF / docx / 拍照 / 扫描件（OCR）与文本粘贴导入",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                        // 空状态时把导入按钮放到页面正中，作为唯一显眼的入口
                        Box {
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(MaterialTheme.colorScheme.primary)
                                    .clickable { emptyImportOpen = true }
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 22.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Filled.Add,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        "导入题库",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                }
                            }
                            DropdownMenu(expanded = emptyImportOpen, onDismissRequest = { emptyImportOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text("文件 / 拍照 / 扫描 PDF（OCR）") },
                                    onClick = { emptyImportOpen = false; onImportFile(null) }
                                )
                                DropdownMenuItem(
                                    text = { Text("粘贴题目文本") },
                                    onClick = { emptyImportOpen = false; onImportText() }
                                )
                            }
                        }
                    }
                }
        } else {
            val listDragMod = Modifier.pointerInput(listState) {
                var layoutInfoAtLastSwap: LazyListLayoutInfo? = null
                detectDragGesturesAfterLongPress(
                    onDragStart = { offset ->
                        if (latestEditMode) return@detectDragGesturesAfterLongPress
                        val hit = listState.layoutInfo.visibleItemsInfo.firstOrNull { item ->
                            item.key is Long && offset.y >= item.offset && offset.y <= item.offset + item.size
                        } ?: return@detectDragGesturesAfterLongPress
                        val bankId = hit.key as Long
                        layoutInfoAtLastSwap = null
                        draggingBankId = bankId
                        suppressClickFor = bankId
                        dragStartOffset = hit.offset.toFloat()
                        draggedHeight = hit.size.toFloat()
                        dragTotalY = 0f
                        Haptics.longPress()
                    },
                    onDrag = { change, drag ->
                        val dragId = draggingBankId ?: return@detectDragGesturesAfterLongPress
                        change.consume()
                        dragTotalY += drag.y
                        val layoutInfo = listState.layoutInfo
                        if (layoutInfo === layoutInfoAtLastSwap) return@detectDragGesturesAfterLongPress
                        val list = orderedBanks
                        val currentIndex = list.indexOfFirst { it.id == dragId }
                        if (currentIndex < 0) return@detectDragGesturesAfterLongPress
                        val bank = list[currentIndex]
                        val curInfo = layoutInfo.visibleItemsInfo
                            .firstOrNull { it.key == dragId } ?: return@detectDragGesturesAfterLongPress
                        val curSlot = com.examhelper.shua.ui.theme.VisibleSlot(curInfo.index, curInfo.offset, curInfo.size)
                        val desiredCenter = dragStartOffset + dragTotalY + draggedHeight / 2f
                        val next = list.getOrNull(currentIndex + 1)
                        val previous = list.getOrNull(currentIndex - 1)
                        val nextInfo = next?.let { cand ->
                            layoutInfo.visibleItemsInfo.firstOrNull { it.key == cand.id }
                        }
                        val prevInfo = previous?.let { cand ->
                            layoutInfo.visibleItemsInfo.firstOrNull { it.key == cand.id }
                        }
                        when {
                            next != null && next.pinned == bank.pinned && nextInfo != null &&
                                com.examhelper.shua.ui.theme.shouldSwapDown(
                                    desiredCenter,
                                    curSlot,
                                    com.examhelper.shua.ui.theme.VisibleSlot(nextInfo.index, nextInfo.offset, nextInfo.size)
                                ) -> {
                                layoutInfoAtLastSwap = layoutInfo
                                orderedBanks = list.toMutableList().apply {
                                    add(currentIndex + 1, removeAt(currentIndex))
                                }
                            }
                            previous != null && previous.pinned == bank.pinned && prevInfo != null &&
                                com.examhelper.shua.ui.theme.shouldSwapUp(
                                    desiredCenter,
                                    curSlot,
                                    com.examhelper.shua.ui.theme.VisibleSlot(prevInfo.index, prevInfo.offset, prevInfo.size)
                                ) -> {
                                layoutInfoAtLastSwap = layoutInfo
                                orderedBanks = list.toMutableList().apply {
                                    add(currentIndex - 1, removeAt(currentIndex))
                                }
                            }
                        }
                    },
                    onDragEnd = {
                        val dragId = draggingBankId ?: return@detectDragGesturesAfterLongPress
                        val finalOrder = orderedBanks.map { it.id }
                        layoutInfoAtLastSwap = null
                        dragTotalY = 0f
                        draggingBankId = null
                        vm.reorderBanks(finalOrder)
                        reorderScope.launch {
                            delay(120)
                            if (suppressClickFor == dragId) suppressClickFor = null
                        }
                    },
                    onDragCancel = {
                        val dragId = draggingBankId
                        layoutInfoAtLastSwap = null
                        dragTotalY = 0f
                        draggingBankId = null
                        orderedBanks = banks
                        if (dragId != null) {
                            reorderScope.launch {
                                delay(120)
                                if (suppressClickFor == dragId) suppressClickFor = null
                            }
                        }
                    }
                )
            }
            LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .then(listDragMod),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    state = listState
                ) {
                    item(key = "banks_top_anchor") {
                        Spacer(Modifier.height(0.dp))
                    }
                    activeJobs.forEach { job ->
                        item(key = "job_${job.id}") {
                            var jobMenuOpen by remember(job.id) { mutableStateOf(false) }
                            GlassSurface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(20.dp),
                                elevation = 6.dp,
                                onClick = { onImportFile(job.id) }
                            ) {
                                Row(
                                    Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            SemanticChip(
                                                if (job.stage == "DONE") "待确认" else if(job.stage=="REVIEW") "待复核" else "进行中",
                                                if (job.stage == "DONE") ChipTone.Brand else ChipTone.Amber
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                "《${job.bankName}》",
                                                style = serifTitle(15.sp, FontWeight.Medium),
                                                modifier = Modifier.weight(1f),
                                                maxLines = 1
                                            )
                                        }
                                        Text(
                                            when (job.stage) {
                                                "DONE" -> "解析完成，待确认导入 · 已得 ${job.parsedCount} 题"
                                                "PARSE" -> "后台解析中 ${job.doneUnits}/${job.totalUnits} 段 · 已得 ${job.parsedCount} 题"
                                                else -> "正在识别文件…"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (job.stage == "DONE") {
                                        Box {
                                            com.examhelper.shua.ui.theme.GlassIconButton(
                                                icon = Icons.Filled.MoreVert,
                                                contentDescription = "导入操作",
                                                onClick = { jobMenuOpen = true }
                                            )
                                            DropdownMenu(
                                                expanded = jobMenuOpen,
                                                onDismissRequest = { jobMenuOpen = false }
                                            ) {
                                                DropdownMenuItem(
                                                    text = { Text("确认导入") },
                                                    leadingIcon = { Icon(Icons.Filled.Check, contentDescription = null) },
                                                    onClick = {
                                                        jobMenuOpen = false
                                                        vm.confirmImportJob(job)
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("舍弃", color = extra.sage) },
                                                    leadingIcon = {
                                                        Icon(Icons.Filled.Delete, contentDescription = null, tint = extra.sage)
                                                    },
                                                    onClick = {
                                                        jobMenuOpen = false
                                                        discardingJob = job
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (showAiFolder) {
                        item(key = "ai_practice_folder") {
                            GlassSurface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(20.dp),
                                elevation = 8.dp,
                                onClick = {
                                    Haptics.tap()
                                    onOpenAiFolder()
                                }
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(13.dp))
                                            .background(extra.amberSoft),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Filled.AutoAwesome,
                                            contentDescription = null,
                                            tint = extra.amber,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                "AI出题",
                                                style = serifTitle(16.sp, FontWeight.Medium),
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            SemanticChip(
                                                if (activeAiSessions.isNotEmpty()) "生成中 ${activeAiSessions.size}" else "文件夹",
                                                if (activeAiSessions.isNotEmpty()) ChipTone.Amber else ChipTone.Brand
                                            )
                                        }
                                        Text(
                                            "${aiCategoryCount} 个知识库 · ${aiFolderBanks.size} 批题库 · 共 ${aiFolderBanks.sumOf { it.questionCount }} 题",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Icon(
                                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.outline,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                    itemsIndexed(orderedBanks, key = { _, it -> it.id }) { _, bank ->
                        val dragging = draggingBankId == bank.id
                        val dimmed = editMode && bank.id !in selected
                        val itemAlpha by animateFloatAsState(
                            targetValue = if (dimmed) 0.48f else 1f,
                            animationSpec = spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMedium),
                            label = "bankEditAlpha"
                        )
                        val itemScale by animateFloatAsState(
                            targetValue = if (dimmed) 0.965f else 1f,
                            animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
                            label = "bankEditScale"
                        )
                        val cardShape = remember(extra.cardRadius) { RoundedCornerShape(extra.cardRadius) }
                        Box(
                            Modifier
                                .animateItem(
                                    fadeInSpec = null,
                                    fadeOutSpec = null,
                                    placementSpec = if (dragging) null else spring(
                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                        stiffness = Spring.StiffnessMedium
                                    )
                                )
                                .zIndex(if (dragging) 2f else 0f)
                                .graphicsLayer {
                                    alpha = itemAlpha
                                    translationY = if (dragging) {
                                        val curItemOffset = listState.layoutInfo.visibleItemsInfo
                                            .firstOrNull { it.key == bank.id }?.offset?.toFloat() ?: dragStartOffset
                                        (dragStartOffset + dragTotalY) - curItemOffset
                                    } else 0f
                                    val scale = (if (dragging) 1.012f else 1f) * itemScale
                                    scaleX = scale
                                    scaleY = scale
                                    shape = cardShape
                                    clip = false
                                    shadowElevation = if (dragging) 10.dp.toPx() else 0f
                                }
                        ) {
                            BankCard(
                                bank = bank,
                                onClick = {
                                    if (suppressClickFor != bank.id) {
                                        if (editMode) { Haptics.tap(); toggled(selected, bank.id) } else onOpenBank(bank.id)
                                    }
                                },
                                onRename = { renaming = bank },
                                onContinueAdd = { onContinueAdd(bank.id) },
                                onPin = { vm.setPinned(bank.id, !bank.pinned) },
                                onHideFromHome = if (bank.aiCategory != null && bank.showOnHome) {
                                    { hidingFromHome = bank }
                                } else null,
                                onArchive = { vm.setArchived(bank.id, true) },
                                onDelete = { deleting = bank },
                                onUndoMerge = { confirmUndoMerge = bank },
                                editMode = editMode,
                                checked = bank.id in selected,
                                color = BankColors.fromStorage(bank.accentColor)
                                    ?: if (bank.isGroup) BankColors.Default else extra.terracotta,
                                onToggle = { toggled(selected, bank.id) },
                                dragging = dragging
                            )
                        }
                    }
                    // 归档区：默认完全收起，只在最下面一行小字提示
                    if (archivedBanks.isNotEmpty()) {
                        item(key = "archived_toggle") {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Text(
                                    if (showArchived) "收起已归档题库" else "显示已归档题库（${archivedBanks.size}）",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.outline,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { showArchived = !showArchived }
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                        if (showArchived) {
                            items(archivedBanks, key = { "arch_${it.id}" }) { bank ->
                                BankCard(
                                    bank = bank,
                                    onClick = { onOpenBank(bank.id) },
                                    onRename = { renaming = bank },
                                    onContinueAdd = { onContinueAdd(bank.id) },
                                    onPin = { vm.setPinned(bank.id, !bank.pinned) },
                                    onArchive = { vm.setArchived(bank.id, false) },
                                    onDelete = { deleting = bank }
                                )
                            }
                        }
                    }
            }
            AnimatedVisibility(
                visible = editMode && selected.isNotEmpty(),
                enter = slideInVertically(
                    animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
                    initialOffsetY = { it }
                ) + fadeIn(tween(120)),
                exit = slideOutVertically(
                    animationSpec = tween(150),
                    targetOffsetY = { it }
                ) + fadeOut(tween(100))
            ) {
                BatchActionBar(
                    selected = selected.toList(),
                    onMerge = {
                        val picked = selected.mapNotNull { id -> allBanks.firstOrNull { it.id == id } }
                        when {
                            picked.size < 2 -> actionError = "至少选择两个普通题库才能合并"
                            picked.any { it.isGroup } -> actionError = "题库组暂不支持直接合并，请选择组内题库"
                            else -> groupDialog = BankAction.MERGE
                        }
                    },
                    onGroup = {
                        val picked = selected.mapNotNull { id -> allBanks.firstOrNull { it.id == id } }
                        if (picked.any { it.isGroup }) {
                            actionError = "题库组暂不支持嵌套，请选择组内题库"
                        } else {
                            groupDialog = BankAction.GROUP
                        }
                    },
                    onArchive = {
                        vm.batchArchive(selected.toList(), true)
                        selected.clear()
                        editMode = false
                    },
                    onDelete = { deleteBatch = true }
                )
            }
        }
    }

    renaming?.let { bank ->
        val candidateBanks = remember(bank.id, allBanks) {
            if (bank.isGroup) {
                allBanks.filter { !it.isGroup && !it.archived && (it.groupId == bank.id || it.groupId == null) }
            } else {
                emptyList()
            }
        }
        BankEditDialog(
            initialName = bank.name,
            initialNote = bank.note,
            initialColor = bank.accentColor,
            isGroup = bank.isGroup,
            candidateBanks = candidateBanks,
            initialMemberIds = candidateBanks.filter { it.groupId == bank.id }.map { it.id },
            onDismiss = { renaming = null },
            onConfirm = { name, note, color, memberIds ->
                if (bank.isGroup) {
                    vm.updateGroup(bank.id, name, note, color, memberIds)
                } else {
                    vm.renameAndNote(bank.id, name, note, color)
                }
                renaming = null
            }
        )
    }

    hidingFromHome?.let { bank ->
        AlertDialog(
            onDismissRequest = { hidingFromHome = null },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(22.dp),
            title = { Text("不在主页显示？", style = serifTitle(18.sp, FontWeight.Medium)) },
            text = {
                Text(
                    "确定不在主页显示「${bank.name}」？题库及刷题记录不会被删除，仍可在「AI出题 → ${bank.aiCategory ?: "知识库"}」文件夹内随时查看。",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.setShowOnHome(bank.id, false)
                    hidingFromHome = null
                }) { Text("确认隐藏", color = extra.terracottaDeep) }
            },
            dismissButton = { TextButton(onClick = { hidingFromHome = null }) { Text("取消") } }
        )
    }

    deleting?.let { bank ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("删除题库", style = serifTitle(18.sp, FontWeight.Medium)) },
            text = {
                Text(
                    if (bank.isGroup) {
                        "确定删除题库组\"${bank.name}\"？组内题库不会删除，会回到首页普通列表。"
                    } else {
                        "确定删除\"${bank.name}\"？该题库全部 ${bank.questionCount} 道题、进度与错题记录都会被删除，不可恢复。"
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteBank(bank.id)
                    deleting = null
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } }
        )
    }

    groupDialog?.let { action ->
        val picked = selected.mapNotNull { id -> allBanks.firstOrNull { it.id == id } }
        CreateBankDialog(
            title = when (action) {
                BankAction.MERGE -> "合并题库"
                BankAction.GROUP -> "新建题库组"
            },
            confirmText = when (action) {
                BankAction.MERGE -> "合并"
                BankAction.GROUP -> "创建"
            },
            defaultName = picked.firstOrNull()?.name ?: "",
            allowColor = action == BankAction.GROUP,
            hint = when (action) {
                BankAction.MERGE -> "将 ${picked.size} 个题库的题目与学习记录合并成一个新题库。原题库会删除，可用「撤销合并」恢复。"
                BankAction.GROUP -> "把 ${picked.size} 个题库归入一个题库组，题目本身不移动。"
            },
            onDismiss = { groupDialog = null },
            onConfirm = { name, note, color ->
                val ids = selected.toList()
                groupDialog = null
                if (action == BankAction.MERGE) {
                    vm.merge(name, note, null, ids) { selected.clear(); editMode = false }
                } else {
                    vm.createGroup(name, note, color, ids) { selected.clear(); editMode = false }
                }
            }
        )
    }

    if (deleteBatch) {
        val includesGroup = selected.any { id -> allBanks.firstOrNull { it.id == id }?.isGroup == true }
        AlertDialog(
            onDismissRequest = { deleteBatch = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("批量删除题库", style = serifTitle(18.sp, FontWeight.Medium)) },
            text = {
                Text(
                    buildString {
                        append("确定删除选中的 ${selected.size} 个题库？普通题库的题目、进度与错题记录会被删除且不可恢复。")
                        if (includesGroup) append("其中题库组只删除分组，组内题库会保留。")
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.batchDelete(selected.toList())
                    selected.clear()
                    deleteBatch = false
                    editMode = false
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteBatch = false }) { Text("取消") } }
        )
    }

    confirmUndoMerge?.let { bank ->
        AlertDialog(
            onDismissRequest = { confirmUndoMerge = null },
            title = { Text("撤销合并？", style = serifTitle(18.sp, FontWeight.Medium)) },
            text = { Text("将删除合并后的「${bank.name}」，按合并前快照恢复原题库、题目顺序与学习记录。", style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                TextButton(onClick = {
                    vm.undoMerge(bank.id)
                    confirmUndoMerge = null
                }) { Text("撤销", color = extra.sage) }
            },
            dismissButton = { TextButton(onClick = { confirmUndoMerge = null }) { Text("取消") } }
        )
    }

    discardingJob?.let { job ->
        AlertDialog(
            onDismissRequest = { discardingJob = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("舍弃导入结果？", style = serifTitle(18.sp, FontWeight.Medium)) },
            text = {
                Text(
                    "确定舍弃《${job.bankName}》（已得 ${job.parsedCount} 题）？删除后不可恢复。",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.discardImportJob(job)
                    discardingJob = null
                }) { Text("确认舍弃", color = extra.sage) }
            },
            dismissButton = { TextButton(onClick = { discardingJob = null }) { Text("取消") } }
        )
    }

    actionError?.let { message ->
        AlertDialog(
            onDismissRequest = { actionError = null },
            title = { Text("无法执行", style = serifTitle(18.sp, FontWeight.Medium)) },
            text = { Text(message, style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                TextButton(onClick = { actionError = null }) { Text("知道了") }
            }
        )
    }

    // 首页问 AI 自由高度抽屉：与刷题页同一个组件，支持自由拖拽/全屏/收起与键盘防遮挡
    if (askOpen) {
        com.examhelper.shua.ui.study.AskAiSheetHost(
            state = askState.copy(
                hint = "想问什么就问什么：概念、考点、复习方法都可以"
            ),
            onAsk = askVm::ask,
            onClear = askVm::clear,
            onDismiss = askVm::close
        )
    }
}
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun BankCard(
    bank: QuestionBank,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onContinueAdd: () -> Unit,
    onPin: () -> Unit,
    onHideFromHome: (() -> Unit)? = null,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
    onUndoMerge: () -> Unit = {},
    editMode: Boolean = false,
    checked: Boolean = false,
    color: Color = shuaColors.terracotta,
    onToggle: () -> Unit = {},
    dragging: Boolean = false,
    dragModifier: Modifier = Modifier
) {
    // 菜单状态提到外层：编辑模式下拖拽/勾选会重绘卡片，不能让右键菜单
    // 因 pointerInput 或列表 key 变化意外关闭。
    var menuOpen by remember(bank.id) { mutableStateOf(false) }
    val fmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    val extra = shuaColors
    val shape = RoundedCornerShape(extra.cardRadius)
    PaperCard(
        modifier = Modifier
            .fillMaxWidth()
            .then(dragModifier)
            // 长按整张卡片进入拖拽；普通点击仍是进入题库，编辑模式下点击 = 勾选。
            .clickable(onClick = onClick),
        shape = shape,
        borderColor = if (editMode && checked) extra.terracotta.copy(alpha = 0.68f) else extra.creamLine
    ) {
        Row(Modifier.padding(16.dp).height(IntrinsicSize.Min).animateContentSize(), verticalAlignment = Alignment.CenterVertically) {
            AnimatedVisibility(
                visible = editMode,
                enter = expandHorizontally() + fadeIn(),
                exit = shrinkHorizontally() + fadeOut()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(22.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (checked) extra.terracotta else Color.Transparent)
                            .border(1.5.dp, if (checked) extra.terracotta else extra.inkFaint, RoundedCornerShape(7.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (checked) Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(15.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                }
            }
            // 左侧书脊：宽度从 3dp 加到 5dp；整行高度撑开，名称换行时自动拉长
            Box(
                Modifier
                    .width(5.dp)
                    .fillMaxHeight()
                    .heightIn(min = 42.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Brush.verticalGradient(listOf(color, color.copy(alpha = 0.25f))))
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (bank.pinned) {
                        Icon(
                            Icons.Filled.PushPin,
                            contentDescription = "已置顶",
                            tint = extra.terracotta,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                    }
                    Text(
                        bank.name,
                        style = serifTitle(16.sp, FontWeight.Medium),
                        maxLines = 3,
                        modifier = Modifier.weight(1f, fill = false),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (bank.isGroup) {
                        Spacer(Modifier.width(6.dp))
                        SemanticChip("题库组", ChipTone.Verdant)
                    } else if (bank.aiCategory != null) {
                        Spacer(Modifier.width(6.dp))
                        SemanticChip("AI出题", ChipTone.Amber)
                    }
                }
                bank.note?.takeIf { it.isNotBlank() }?.let { note ->
                    Text(note, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(5.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${bank.questionCount} 题 · ${fmt.format(Date(bank.createdAt))}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                    if (bank.archived) {
                        Spacer(Modifier.width(6.dp))
                        SemanticChip("已归档", ChipTone.Amber)
                    }
                }
            }
            Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                Crossfade(targetState = editMode, animationSpec = tween(150), label = "bankCardAction") { editing ->
                    if (editing) {
                        Icon(
                            Icons.Filled.DragHandle,
                            contentDescription = "长按卡片拖动排序",
                            tint = if (dragging) shuaColors.terracotta else MaterialTheme.colorScheme.outline,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(if (dragging) shuaColors.terracottaSoft else Color.Transparent)
                        )
                    } else {
                        Box {
                            com.examhelper.shua.ui.theme.GlassIconButton(
                                icon = Icons.Filled.MoreVert,
                                contentDescription = "更多",
                                onClick = { menuOpen = true }
                            )
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    if (onHideFromHome != null) {
                        DropdownMenuItem(
                            text = { Text("不显示在主页") },
                            leadingIcon = { Icon(Icons.Filled.VisibilityOff, contentDescription = null) },
                            onClick = { menuOpen = false; onHideFromHome() }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(if (bank.pinned) "取消置顶" else "置顶") },
                        leadingIcon = { Icon(Icons.Filled.PushPin, contentDescription = null) },
                        onClick = { menuOpen = false; onPin() }
                    )
                            DropdownMenuItem(
                        text = { Text(if (bank.isGroup) "编辑题库组" else "编辑名称") },
                        leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                        onClick = { menuOpen = false; onRename() }
                    )
                            if (!bank.isGroup && bank.aiCategory == null) {
                        DropdownMenuItem(
                            text = { Text("继续添加题目") },
                            leadingIcon = { Icon(Icons.Filled.Add, contentDescription = null) },
                            onClick = { menuOpen = false; onContinueAdd() }
                        )
                    }
                            if (bank.mergedFromJson != null) {
                        DropdownMenuItem(
                            text = { Text("撤销合并") },
                            leadingIcon = { Icon(Icons.Filled.Undo, null) },
                            onClick = { menuOpen = false; onUndoMerge() }
                        )
                    }
                            if (bank.aiCategory == null) {
                        DropdownMenuItem(
                            text = { Text(if (bank.archived) "取消归档" else "归档") },
                            leadingIcon = { Icon(Icons.Filled.Archive, contentDescription = null) },
                            onClick = { menuOpen = false; onArchive() }
                        )
                    }
                            DropdownMenuItem(
                        text = { Text(if (bank.aiCategory != null) "删除" else "删除题库", color = extra.sage) },
                        leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null, tint = extra.sage) },
                        onClick = { menuOpen = false; onDelete() }
                    )
                            }
                        }
                    }
                }
            }
        }
    }
}

enum class BankAction { MERGE, GROUP }

private fun toggled(ids: MutableList<Long>, id: Long) {
    if (id in ids) ids.remove(id) else ids.add(id)
}

/**
 * 编辑模式左下的批量操作条。只有选中后才出现，避免平时占高度。
 */
@Composable
private fun BatchActionBar(
    selected: List<Long>,
    onMerge: () -> Unit,
    onGroup: () -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit
) {
    if (selected.isEmpty()) return
    val extra = shuaColors
    GlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 84.dp)
            .safeBottomPadding(minBottom = 8.dp),
        shape = RoundedCornerShape(18.dp),
        elevation = 14.dp
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("已选择 ${selected.size} 个题库", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                BatchChip("合并题库", Icons.Filled.MergeType, extra.terracotta, Modifier.weight(1f), onMerge)
                BatchChip("新建题库组", Icons.Filled.FolderCopy, extra.verdant, Modifier.weight(1f), onGroup)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                BatchChip("批量归档", Icons.Filled.Archive, extra.amber, Modifier.weight(1f), onArchive)
                BatchChip("批量删除", Icons.Filled.Delete, extra.sage, Modifier.weight(1f), onDelete)
            }
        }
    }
}

@Composable
private fun BatchChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(color.copy(alpha = 0.13f))
            .border(1.dp, color.copy(alpha = 0.34f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(5.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1)
    }
}

/** 重命名题库：只有名字一个字段，空名直接忽略 */
@Composable
private fun RenameBankDialog(initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var value by remember(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑题库名称", style = serifTitle(17.sp, FontWeight.Medium)) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                label = { Text("题库名称") },
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                onClick = { if (value.isNotBlank()) onConfirm(value.trim()) },
                enabled = value.isNotBlank()
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

/** 新建题库组 / 合并题库：名称、备注、颜色（组） */
@Composable
private fun CreateBankDialog(
    title: String,
    confirmText: String,
    defaultName: String,
    allowColor: Boolean,
    hint: String,
    onDismiss: () -> Unit,
    onConfirm: (String, String?, Long?) -> Unit
) {
    var name by remember { mutableStateOf(defaultName) }
    var note by remember { mutableStateOf("") }
    var color by remember { mutableStateOf(BankColors.Default) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = serifTitle(18.sp, FontWeight.Medium)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(name, { name = it }, label = { Text("名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(note, { note = it }, label = { Text("备注（可选）") }, maxLines = 3, modifier = Modifier.fillMaxWidth())
                if (allowColor) {
                    BankColorEditor(initialColor = color) { color = it }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = {
                    onConfirm(
                        name.trim(),
                        note.trim().takeIf { it.isNotEmpty() },
                        BankColors.toStorage(color)
                    )
                }
            ) { Text(confirmText) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

/** 题库组/合并题库编辑：名称、备注、颜色及题库组成员拆分 */
@Composable
private fun BankEditDialog(
    initialName: String,
    initialNote: String?,
    initialColor: Long?,
    isGroup: Boolean,
    candidateBanks: List<QuestionBank> = emptyList(),
    initialMemberIds: List<Long> = emptyList(),
    onDismiss: () -> Unit,
    onConfirm: (String, String?, Long?, List<Long>) -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    var note by remember { mutableStateOf(initialNote.orEmpty()) }
    var color by remember {
        mutableStateOf(BankColors.fromStorage(initialColor) ?: BankColors.Default)
    }
    val memberIds = remember(initialMemberIds) {
        mutableStateListOf<Long>().apply { addAll(initialMemberIds) }
    }
    val extra = shuaColors
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isGroup) "编辑题库组" else "编辑题库", style = serifTitle(18.sp, FontWeight.Medium)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(note, { note = it }, label = { Text("备注") }, maxLines = 3, modifier = Modifier.fillMaxWidth())
                if (isGroup) {
                    BankColorEditor(initialColor = color) { color = it }
                    if (candidateBanks.isNotEmpty()) {
                        Text(
                            "组内题库（取消勾选可拆分回首页，当前 ${memberIds.size} 个）",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 180.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(candidateBanks, key = { it.id }) { child ->
                                val checked = child.id in memberIds
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (checked) extra.terracotta.copy(alpha = 0.08f)
                                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                        )
                                        .clickable {
                                            Haptics.tick()
                                            if (checked) memberIds.remove(child.id) else memberIds.add(child.id)
                                        }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        Modifier
                                            .size(18.dp)
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(if (checked) extra.terracotta else Color.Transparent)
                                            .border(
                                                1.5.dp,
                                                if (checked) extra.terracotta else extra.inkFaint,
                                                RoundedCornerShape(5.dp)
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (checked) {
                                            Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(13.dp))
                                        }
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        child.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    MonoText("${child.questionCount} 题", size = 11.sp)
                                }
                            }
                        }
                        if (memberIds.isEmpty()) {
                            Text(
                                "已移出全部题库，保存后将自动解散该题库组",
                                style = MaterialTheme.typography.labelSmall,
                                color = extra.sage
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                onConfirm(name.trim(), note.trim().takeIf { it.isNotEmpty() }, BankColors.toStorage(color), memberIds.toList())
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
