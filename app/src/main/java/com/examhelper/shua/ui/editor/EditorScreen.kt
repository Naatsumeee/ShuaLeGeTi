package com.examhelper.shua.ui.editor

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.examhelper.shua.data.db.Question
import com.examhelper.shua.data.db.QuestionType
import com.examhelper.shua.data.model.JsonCodec
import com.examhelper.shua.data.model.QuestionOption
import com.examhelper.shua.ui.bank.typeLabel
import com.examhelper.shua.ui.theme.ChipTone
import com.examhelper.shua.ui.theme.CompactTopBar
import com.examhelper.shua.ui.theme.GlassSurface
import com.examhelper.shua.ui.theme.Latex
import com.examhelper.shua.ui.theme.MonoText
import com.examhelper.shua.ui.theme.PaperCard
import com.examhelper.shua.ui.theme.QuestionNumberBadge
import com.examhelper.shua.ui.theme.SectionLabel
import com.examhelper.shua.ui.theme.SemanticChip
import com.examhelper.shua.ui.theme.isCompactWidth
import com.examhelper.shua.ui.theme.monoStyle
import com.examhelper.shua.ui.theme.safeBottomPadding
import com.examhelper.shua.ui.theme.safeTopPadding
import com.examhelper.shua.ui.theme.serifTitle
import com.examhelper.shua.ui.theme.shuaColors
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun EditorScreen(
    bankId: Long,
    onBack: () -> Unit,
    onOpenBatchInsert: (insertIndex: Int, chapter: String?) -> Unit = { _, _ -> }
) {
    val vm: EditorViewModel = viewModel()
    val state by vm.state.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                vm.reload()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    BackHandler(enabled = state.multiSelectMode) { vm.toggleMultiSelect() }
    BackHandler(enabled = !state.multiSelectMode, onBack = onBack)
    val extra = shuaColors
    val scope = rememberCoroutineScope()
    var toast by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(state.toast) {
        state.toast?.let {
            toast = it
            vm.clearToast()
        }
    }

    Column(Modifier.fillMaxSize().safeTopPadding().safeBottomPadding(minBottom = 6.dp)) {
        CompactTopBar(
            title = "编辑 · 章节划分",
            onBack = onBack,
            actions = {
                TextButton(onClick = vm::toggleMultiSelect) {
                    Text(
                        if (state.multiSelectMode) "完成" else "多选",
                        color = if (state.multiSelectMode) extra.terracottaDeep else MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                TextButton(onClick = vm::openBatchDialog) {
                    Text("按范围分章", color = extra.terracotta, style = MaterialTheme.typography.labelMedium)
                }
            }
        )

        if (state.loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = extra.terracotta, strokeWidth = 2.dp, modifier = Modifier.size(26.dp))
            }
            return@Column
        }

        val listState = rememberLazyListState()
        val latestQuestions by rememberUpdatedState(state.questions)
        var orderedQuestions by remember { mutableStateOf(state.questions) }
        var draggingQuestionId by remember { mutableStateOf<Long?>(null) }
        var dragStartOffset by remember { mutableFloatStateOf(0f) }
        var draggedHeight by remember { mutableFloatStateOf(0f) }
        var dragTotalY by remember { mutableFloatStateOf(0f) }
        var suppressClickFor by remember { mutableStateOf<Long?>(null) }
        LaunchedEffect(state.questions) {
            if (draggingQuestionId == null) orderedQuestions = state.questions
        }
        val activeBlocks = remember(orderedQuestions, state.chapterBlocks, draggingQuestionId) {
            if (draggingQuestionId == null) state.chapterBlocks else buildChapterBlocks(orderedQuestions)
        }
        val blockHeaderListIndices = remember(activeBlocks) {
            val map = mutableMapOf<Int, Int>()
            // 0 = 章节概况卡片；1 = SectionLabel
            var itemIdx = 2
            activeBlocks.forEach { block ->
                map[block.blockIndex] = itemIdx
                itemIdx += 1 + block.questions.size
            }
            map
        }
        val questionToListIndex = remember(activeBlocks) {
            buildQuestionToListIndex(activeBlocks)
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            val listDragMod = if (state.multiSelectMode) Modifier else Modifier.pointerInput(listState) {
                var layoutInfoAtLastSwap: LazyListLayoutInfo? = null
                detectDragGesturesAfterLongPress(
                    onDragStart = { offset ->
                        val hit = listState.layoutInfo.visibleItemsInfo.firstOrNull { item ->
                            val k = item.key as? String ?: return@firstOrNull false
                            k.startsWith("q_") && offset.y >= item.offset && offset.y <= item.offset + item.size
                        } ?: return@detectDragGesturesAfterLongPress
                        val qId = (hit.key as String).removePrefix("q_").toLongOrNull() ?: return@detectDragGesturesAfterLongPress
                        layoutInfoAtLastSwap = null
                        orderedQuestions = latestQuestions
                        draggingQuestionId = qId
                        suppressClickFor = qId
                        dragStartOffset = hit.offset.toFloat()
                        draggedHeight = hit.size.toFloat()
                        dragTotalY = 0f
                        com.examhelper.shua.ui.sound.Haptics.longPress()
                    },
                    onDrag = { change, drag ->
                        val dragId = draggingQuestionId ?: return@detectDragGesturesAfterLongPress
                        change.consume()
                        dragTotalY += drag.y
                        val layoutInfo = listState.layoutInfo
                        if (layoutInfo === layoutInfoAtLastSwap) return@detectDragGesturesAfterLongPress
                        val list = orderedQuestions
                        val curIdx = list.indexOfFirst { it.id == dragId }
                        if (curIdx < 0) return@detectDragGesturesAfterLongPress
                        val curInfo = layoutInfo.visibleItemsInfo
                            .firstOrNull { it.key == "q_$dragId" } ?: return@detectDragGesturesAfterLongPress
                        val curSlot = com.examhelper.shua.ui.theme.VisibleSlot(curInfo.index, curInfo.offset, curInfo.size)
                        val desiredCenter = dragStartOffset + dragTotalY + draggedHeight / 2f
                        val next = list.getOrNull(curIdx + 1)
                        val prev = list.getOrNull(curIdx - 1)
                        val nextInfo = next?.let { cand ->
                            layoutInfo.visibleItemsInfo.firstOrNull { it.key == "q_${cand.id}" }
                        }
                        val prevInfo = prev?.let { cand ->
                            layoutInfo.visibleItemsInfo.firstOrNull { it.key == "q_${cand.id}" }
                        }
                        when {
                            nextInfo != null && com.examhelper.shua.ui.theme.shouldSwapDown(
                                desiredCenter,
                                curSlot,
                                com.examhelper.shua.ui.theme.VisibleSlot(nextInfo.index, nextInfo.offset, nextInfo.size)
                            ) -> {
                                layoutInfoAtLastSwap = layoutInfo
                                orderedQuestions = computeDragReorderQuestion(list, curIdx, curIdx + 1)
                            }
                            prevInfo != null && com.examhelper.shua.ui.theme.shouldSwapUp(
                                desiredCenter,
                                curSlot,
                                com.examhelper.shua.ui.theme.VisibleSlot(prevInfo.index, prevInfo.offset, prevInfo.size)
                            ) -> {
                                layoutInfoAtLastSwap = layoutInfo
                                orderedQuestions = computeDragReorderQuestion(list, curIdx, curIdx - 1)
                            }
                        }
                    },
                    onDragEnd = {
                        val dragId = draggingQuestionId ?: return@detectDragGesturesAfterLongPress
                        val finalOrder = orderedQuestions
                        layoutInfoAtLastSwap = null
                        dragTotalY = 0f
                        draggingQuestionId = null
                        vm.commitDragReorder(finalOrder)
                        scope.launch {
                            kotlinx.coroutines.delay(120)
                            if (suppressClickFor == dragId) suppressClickFor = null
                        }
                    },
                    onDragCancel = {
                        val dragId = draggingQuestionId
                        layoutInfoAtLastSwap = null
                        dragTotalY = 0f
                        draggingQuestionId = null
                        orderedQuestions = latestQuestions
                        if (dragId != null) {
                            scope.launch {
                                kotlinx.coroutines.delay(120)
                                if (suppressClickFor == dragId) suppressClickFor = null
                            }
                        }
                    }
                )
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().then(listDragMod),
                contentPadding = PaddingValues(start = 16.dp, end = 24.dp, top = 2.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item(key = "overview") {
                    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), elevation = 10.dp) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("章节分块", style = serifTitle(15.sp, FontWeight.Medium), modifier = Modifier.weight(1f))
                                SemanticChip("${state.chapterBlocks.size} 段 · ${state.questions.size} 题", ChipTone.Brand)
                            }
                            if (state.chapterBlocks.isEmpty()) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        "当前题库暂无题目",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(
                                        Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                            .clickable { vm.openAddQuestion(0, null) }
                                            .padding(horizontal = 9.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(11.dp), tint = extra.terracotta)
                                        Text(
                                            "在此新增题目",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontSize = 10.sp
                                        )
                                    }
                                }
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    state.chapterBlocks.forEach { block ->
                                        val label = block.chapter ?: "未分章"
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable {
                                                    val target = blockHeaderListIndices[block.blockIndex] ?: return@clickable
                                                    scope.launch { listState.animateScrollToItem(target) }
                                                }
                                                .padding(horizontal = 4.dp, vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(
                                                Modifier
                                                    .size(5.dp)
                                                    .clip(CircleShape)
                                                    .background(if (block.chapter == null) extra.amber else extra.terracotta)
                                            )
                                            Spacer(Modifier.width(7.dp))
                                            Text(
                                                label,
                                                style = MaterialTheme.typography.bodySmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Text(
                                                "#${block.startIndex + 1}–${block.endIndexInclusive + 1} (${block.questions.size})",
                                                style = monoStyle(11.sp),
                                                color = MaterialTheme.colorScheme.outline
                                            )
                                        }
                                    }
                                }
                            }
                            state.pageRange?.let {
                                Box(Modifier.fillMaxWidth().height(1.dp).background(extra.creamLine))
                                Text(
                                    "原文页码 P${it.first} – P${it.last}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = extra.amber
                                )
                            }
                        }
                    }
                }

                item(key = "list_label") {
                    SectionLabel(
                        "题目与分章",
                        trailing = if (state.multiSelectMode) "点击题目或整章多选移动" else "点题卡编辑 · 长按拖动调序"
                    )
                }

                activeBlocks.forEach { block ->
                    item(key = "block_${block.blockIndex}") {
                        val blockIds = block.questions.map { it.id }
                        val blockAllSelected = blockIds.isNotEmpty() && blockIds.all { it in state.selectedIds }
                        Box(
                            Modifier.animateItem(
                                fadeInSpec = null,
                                fadeOutSpec = null,
                                placementSpec = spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = Spring.StiffnessMedium
                                )
                            )
                        ) {
                            ChapterBlockHeader(
                                block = block,
                                canRemoveBreak = block.startIndex > 0 || block.chapter != null,
                                multiSelectMode = state.multiSelectMode,
                                blockSelected = blockAllSelected,
                                onToggleSelectBlock = { vm.toggleSelectBlock(block) },
                                onRename = { vm.openRenameBlock(block) },
                                onRemoveBreak = { vm.openRemoveBreak(block) }
                            )
                        }
                    }
                    itemsIndexed(
                        items = block.questions,
                        key = { _, q -> "q_${q.id}" }
                    ) { localIdx, q ->
                        val globalIdx = block.startIndex + localIdx
                        val dragging = draggingQuestionId == q.id
                        val itemKey = "q_${q.id}"
                        Column(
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
                                    translationY = if (dragging) {
                                        val curItemOffset = listState.layoutInfo.visibleItemsInfo
                                            .firstOrNull { it.key == itemKey }?.offset?.toFloat() ?: dragStartOffset
                                        (dragStartOffset + dragTotalY) - curItemOffset
                                    } else 0f
                                },
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            QuestionRow(
                                index = globalIdx + 1,
                                q = q,
                                multiSelectMode = state.multiSelectMode,
                                checked = q.id in state.selectedIds,
                                dragging = dragging,
                                onClick = {
                                    if (suppressClickFor == q.id) return@QuestionRow
                                    if (state.multiSelectMode) vm.toggleSelectQuestion(q.id)
                                    else vm.openEdit(q.id)
                                }
                            )
                            if (!state.multiSelectMode) {
                                BetweenQuestionBreakBar(
                                    showSplitBreak = localIdx < block.questions.lastIndex,
                                    modifier = Modifier.graphicsLayer { alpha = if (draggingQuestionId == null) 1f else 0f },
                                    onInsertBreak = { if (draggingQuestionId == null) vm.openInsertBreak(globalIdx + 1) },
                                    onInsertQuestion = { if (draggingQuestionId == null) vm.openAddQuestion(globalIdx + 1, block.chapter) }
                                )
                            }
                        }
                    }
                }
            }

            if (state.questions.size > 4 && !state.multiSelectMode) {
                EditorFastScrollbar(
                    listState = listState,
                    questions = state.questions,
                    questionToListIndex = questionToListIndex,
                    onScrollToItem = { target -> scope.launch { listState.scrollToItem(target) } },
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .padding(top = 6.dp, bottom = 12.dp, end = 2.dp)
                )
            }
        }

        AnimatedVisibility(
            visible = state.multiSelectMode && state.selectedIds.isNotEmpty(),
            enter = slideInVertically(
                animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
                initialOffsetY = { it }
            ) + fadeIn(tween(120)),
            exit = slideOutVertically(animationSpec = tween(150), targetOffsetY = { it }) + fadeOut(tween(100))
        ) {
            GlassSurface(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                shape = RoundedCornerShape(18.dp),
                elevation = 12.dp
            ) {
                Column(
                    Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "已选 ${state.selectedIds.size} 题",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = extra.terracottaDeep,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = vm::clearSelection,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("清空", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = vm::openMoveDialog,
                            shape = RoundedCornerShape(11.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = extra.terracotta),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("移动到某章后", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        }
                        TextButton(
                            onClick = vm::openMultiRenameDialog,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text("改章名", style = MaterialTheme.typography.labelMedium, color = extra.amber, maxLines = 1)
                        }
                        Button(
                            onClick = vm::openMultiDeleteDialog,
                            shape = RoundedCornerShape(11.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text("删除", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        }
                    }
                }
            }
        }
    }

    if (state.showMultiDeleteDialog) {
        AlertDialog(
            onDismissRequest = vm::closeMultiDeleteDialog,
            title = { Text("批量删除题目？", style = serifTitle(17.sp, FontWeight.Medium)) },
            text = {
                Text(
                    "确定删除选中的 ${state.selectedIds.size} 道题目吗？其关联的作答记录、错题、收藏和斩题也会一并清理，此操作不可撤销。",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(onClick = vm::confirmMultiDelete) {
                    Text("确认删除", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = vm::closeMultiDeleteDialog) { Text("取消") }
            }
        )
    }

    if (state.showBatchDialog) {
        BatchChapterDialog(
            total = state.questions.size,
            pageRange = state.pageRange,
            firstPages = listOfNotNull(
                state.questions.firstOrNull()?.sourcePage,
                state.questions.getOrNull(state.questions.size / 2)?.sourcePage,
                state.questions.lastOrNull()?.sourcePage
            ),
            onDismiss = vm::closeBatchDialog,
            onByIndex = { f, t, n -> vm.assignByIndex(f, t, n) },
            onByPage = { f, t, n -> vm.assignByPage(f, t, n) }
        )
    }

    state.insertBreakAtIndex?.let { atIdx ->
        val block = state.chapterBlocks.firstOrNull { atIdx in it.startIndex..it.endIndexInclusive }
        InsertChapterBreakDialog(
            fromQuestion = atIdx + 1,
            untilQuestion = (block?.endIndexInclusive ?: atIdx) + 1,
            onDismiss = vm::closeInsertBreak,
            onConfirm = { name -> vm.confirmInsertBreak(atIdx, name) }
        )
    }

    state.renamingBlock?.let { block ->
        RenameChapterDialog(
            block = block,
            onDismiss = vm::closeRenameBlock,
            onConfirm = { newName -> vm.confirmRenameBlock(block, newName) }
        )
    }

    state.removingBlock?.let { block ->
        val prevChapter = if (block.startIndex > 0) {
            normalizeChapterLabel(state.questions[block.startIndex - 1].chapter)
        } else {
            null
        }
        RemoveChapterBreakDialog(
            block = block,
            prevChapter = prevChapter,
            onDismiss = vm::closeRemoveBreak,
            onConfirm = { vm.confirmRemoveBreak(block) }
        )
    }

    state.editing?.let { q ->
        QuestionEditDialog(
            q = q,
            bankQuestions = state.questions,
            onDismiss = vm::closeEdit,
            onSave = vm::saveQuestion,
            onDelete = vm::deleteEditingQuestion
        )
    }

    state.addingAt?.let { anchor ->
        val template = remember(anchor) {
            Question(
                id = -1L,
                bankId = state.questions.firstOrNull()?.bankId ?: -1L,
                orderInBank = anchor.insertIndex,
                chapter = anchor.chapter,
                type = QuestionType.SINGLE,
                stem = "",
                optionsJson = JsonCodec.encodeOptions(
                    listOf("A", "B", "C", "D").map { QuestionOption(it, "") }
                )
            )
        }
        QuestionEditDialog(
            q = template,
            bankQuestions = state.questions,
            isNew = true,
            lockChapter = true,
            onDismiss = vm::closeAddQuestion,
            onSave = { _, type, subtype, stem, options, answer, analysis, images, removedFromSources ->
                vm.createQuestion(type, subtype, stem, options, answer, analysis, images, removedFromSources)
            },
            onBatchInsert = {
                vm.closeAddQuestion()
                onOpenBatchInsert(anchor.insertIndex, anchor.chapter)
            }
        )
    }

    if (state.showMoveDialog) {
        MoveToChapterDialog(
            selectedCount = state.selectedIds.size,
            blocks = state.chapterBlocks,
            onDismiss = vm::closeMoveDialog,
            onConfirm = { targetIdx, renameToTarget -> vm.confirmMoveAfterBlock(targetIdx, renameToTarget) }
        )
    }

    if (state.showMultiRenameDialog) {
        MultiRenameChapterDialog(
            selectedCount = state.selectedIds.size,
            onDismiss = vm::closeMultiRenameDialog,
            onConfirm = vm::confirmMultiRename
        )
    }

    toast?.let { msg ->
        LaunchedEffect(msg) {
            kotlinx.coroutines.delay(1800)
            toast = null
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Box(Modifier.padding(bottom = 80.dp)) {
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

@Composable
private fun ChapterBlockHeader(
    block: ChapterBlock,
    canRemoveBreak: Boolean,
    multiSelectMode: Boolean = false,
    blockSelected: Boolean = false,
    onToggleSelectBlock: () -> Unit = {},
    onRename: () -> Unit,
    onRemoveBreak: () -> Unit
) {
    val extra = shuaColors
    val title = block.chapter ?: "未分章"
    val pages = block.pageRange
    PaperCard(
        Modifier.fillMaxWidth().padding(top = 6.dp),
        shape = RoundedCornerShape(14.dp),
        container = if (block.chapter == null) extra.amberSoft.copy(alpha = 0.35f)
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
        borderColor = if (block.chapter == null) extra.amber.copy(alpha = 0.35f)
        else extra.terracotta.copy(alpha = 0.28f),
        elevation = 0.dp
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .width(3.dp)
                    .height(26.dp)
                    .clip(CircleShape)
                    .background(if (block.chapter == null) extra.amber else extra.terracotta)
            )
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    title,
                    style = serifTitle(14.sp, FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    MonoText(
                        "#${block.startIndex + 1}–#${block.endIndexInclusive + 1} · ${block.questions.size} 题",
                        size = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (pages != null) {
                        Text(
                            "P${pages.first}–P${pages.last}",
                            style = MaterialTheme.typography.labelSmall,
                            color = extra.amber
                        )
                    }
                }
            }
            if (multiSelectMode) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (blockSelected) extra.terracottaSoft else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                        .clickable(onClick = onToggleSelectBlock)
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (blockSelected) {
                        Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(13.dp), tint = extra.terracottaDeep)
                    }
                    Text(
                        if (blockSelected) "已选本章" else "全选本章",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (blockSelected) extra.terracottaDeep else extra.terracotta
                    )
                }
            } else {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onRename)
                        .padding(horizontal = 7.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(13.dp), tint = extra.terracotta)
                    Text(
                        if (block.chapter == null) "设章" else "改名",
                        style = MaterialTheme.typography.labelSmall,
                        color = extra.terracotta
                    )
                }
                if (canRemoveBreak) {
                    Spacer(Modifier.width(2.dp))
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onRemoveBreak)
                            .padding(horizontal = 7.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(13.dp), tint = extra.sage)
                        Text("删分章", style = MaterialTheme.typography.labelSmall, color = extra.sage)
                    }
                }
            }
        }
    }
}

@Composable
private fun BetweenQuestionBreakBar(
    showSplitBreak: Boolean,
    modifier: Modifier = Modifier,
    onInsertBreak: () -> Unit,
    onInsertQuestion: () -> Unit
) {
    val extra = shuaColors
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.weight(1f).height(1.dp).background(extra.creamLine))
        if (showSplitBreak) {
            BreakBarPill("在此新建分章", extra.terracotta, onInsertBreak)
            Spacer(Modifier.width(6.dp))
        }
        BreakBarPill("在此新增题目", extra.terracotta, onInsertQuestion)
        Box(Modifier.weight(1f).height(1.dp).background(extra.creamLine))
    }
}

@Composable
private fun BreakBarPill(
    label: String,
    iconTint: Color,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(11.dp), tint = iconTint)
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 10.sp
        )
    }
}

@Composable
private fun EditorFastScrollbar(
    listState: LazyListState,
    questions: List<Question>,
    questionToListIndex: IntArray,
    onScrollToItem: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val extra = shuaColors
    val density = LocalDensity.current
    var trackHeightPx by remember { mutableIntStateOf(0) }
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    val listFraction by remember(listState, questionToListIndex) {
        derivedStateOf {
            val totalItems = listState.layoutInfo.totalItemsCount.coerceAtLeast(1)
            val first = listState.firstVisibleItemIndex
            val visibleCount = listState.layoutInfo.visibleItemsInfo.size.coerceAtLeast(1)
            val maxFirst = (totalItems - visibleCount).coerceAtLeast(1)
            (first.toFloat() / maxFirst).coerceIn(0f, 1f)
        }
    }
    val activeFraction = if (dragging) dragFraction else listFraction
    val currentQuestionIndex = remember(activeFraction, questions.size) {
        ((questions.size - 1) * activeFraction).roundToInt().coerceIn(0, (questions.size - 1).coerceAtLeast(0))
    }

    fun jumpByFraction(frac: Float) {
        val clamped = frac.coerceIn(0f, 1f)
        dragFraction = clamped
        if (questionToListIndex.isEmpty()) return
        val qIdx = ((questionToListIndex.size - 1) * clamped).roundToInt()
            .coerceIn(0, questionToListIndex.lastIndex)
        onScrollToItem(questionToListIndex[qIdx])
    }

    val thumbHeightDp = 44.dp
    val thumbHeightPx = with(density) { thumbHeightDp.toPx() }
    val usablePx = (trackHeightPx - thumbHeightPx).coerceAtLeast(1f)
    val thumbOffsetY = (usablePx * activeFraction).roundToInt()

    Box(modifier.width(22.dp)) {
        if (dragging && questions.isNotEmpty()) {
            val previewQ = questions[currentQuestionIndex]
            val chap = normalizeChapterLabel(previewQ.chapter) ?: "未分章"
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(with(density) { -30.dp.roundToPx() }, thumbOffsetY) }
            ) {
                GlassSurface(
                    shape = RoundedCornerShape(12.dp),
                    elevation = 10.dp
                ) {
                    Row(
                        Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        MonoText("#${currentQuestionIndex + 1}", size = 12.sp, color = extra.terracotta, weight = FontWeight.SemiBold)
                        Text(
                            chap,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.width(120.dp)
                        )
                    }
                }
            }
        }

        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(22.dp)
                .onSizeChanged { trackHeightPx = it.height }
                .pointerInput(questionToListIndex) {
                    detectTapGestures { offset ->
                        val frac = ((offset.y - thumbHeightPx / 2f) / usablePx).coerceIn(0f, 1f)
                        jumpByFraction(frac)
                    }
                }
                .pointerInput(questionToListIndex) {
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            dragging = true
                            val frac = ((offset.y - thumbHeightPx / 2f) / usablePx).coerceIn(0f, 1f)
                            jumpByFraction(frac)
                        },
                        onDragEnd = { dragging = false },
                        onDragCancel = { dragging = false },
                        onVerticalDrag = { change, _ ->
                            change.consume()
                            val frac = ((change.position.y - thumbHeightPx / 2f) / usablePx).coerceIn(0f, 1f)
                            jumpByFraction(frac)
                        }
                    )
                }
        ) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 4.dp)
                    .width(3.dp)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(extra.creamLineStrong.copy(alpha = 0.45f))
            )
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(0, thumbOffsetY) }
                    .padding(end = 2.dp)
                    .width(if (dragging) 9.dp else 6.dp)
                    .height(thumbHeightDp)
                    .clip(CircleShape)
                    .background(if (dragging) extra.terracotta else extra.terracotta.copy(alpha = 0.7f))
            )
        }
    }
}

@Composable
private fun InsertChapterBreakDialog(
    fromQuestion: Int,
    untilQuestion: Int,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    val extra = shuaColors
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(22.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("新建分章标记", style = serifTitle(17.sp, FontWeight.Medium)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "将第 $fromQuestion – $untilQuestion 题划入新章节（至下一个分章边界前）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("新章节名") },
                    placeholder = { Text("如：第三章 遗传病诊断") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name) },
                enabled = name.isNotBlank(),
                shape = RoundedCornerShape(13.dp),
                colors = ButtonDefaults.buttonColors(containerColor = extra.terracotta)
            ) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun RenameChapterDialog(
    block: ChapterBlock,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember(block.startIndex) { mutableStateOf(block.chapter.orEmpty()) }
    val extra = shuaColors
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(22.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(if (block.chapter == null) "设置章节名称" else "修改章节名称", style = serifTitle(17.sp, FontWeight.Medium)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "作用于第 ${block.startIndex + 1} – ${block.endIndexInclusive + 1} 题（共 ${block.questions.size} 题）；留空则设为未分章。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("章节名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name) },
                shape = RoundedCornerShape(13.dp),
                colors = ButtonDefaults.buttonColors(containerColor = extra.terracotta)
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun RemoveChapterBreakDialog(
    block: ChapterBlock,
    prevChapter: String?,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val extra = shuaColors
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(22.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("删除分章标记", style = serifTitle(17.sp, FontWeight.Medium)) },
        text = {
            Text(
                if (block.startIndex == 0) {
                    "确认取消第 1 – ${block.endIndexInclusive + 1} 题的分章标记（将归为未分章）？"
                } else {
                    "确认删除此分章标记，并将第 ${block.startIndex + 1} – ${block.endIndexInclusive + 1} 题合并至上一章节「${prevChapter ?: "未分章"}」？"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                shape = RoundedCornerShape(13.dp),
                colors = ButtonDefaults.buttonColors(containerColor = extra.sage)
            ) { Text("删除分章") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun QuestionRow(
    index: Int,
    q: Question,
    multiSelectMode: Boolean = false,
    checked: Boolean = false,
    dragging: Boolean = false,
    onClick: () -> Unit
) {
    val extra = shuaColors
    val cardShape = remember { RoundedCornerShape(15.dp) }
    PaperCard(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                shape = cardShape
                clip = false
                shadowElevation = if (dragging) 10.dp.toPx() else 0f
                val sc = if (dragging) 1.015f else 1f
                scaleX = sc
                scaleY = sc
            },
        shape = cardShape,
        borderColor = if (multiSelectMode && checked) extra.terracotta.copy(alpha = 0.68f) else extra.creamLine,
        onClick = onClick
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (multiSelectMode) {
                Box(
                    Modifier
                        .size(20.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (checked) extra.terracotta else Color.Transparent)
                        .border(1.5.dp, if (checked) extra.terracotta else extra.inkFaint, RoundedCornerShape(6.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (checked) Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(13.dp))
                }
                Spacer(Modifier.width(9.dp))
            }
            QuestionNumberBadge(index)
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Latex.LatexText(
                    text = q.stem,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    q.sourcePage?.let { SemanticChip("P$it", ChipTone.Neutral) }
                    val imgCount = JsonCodec.decodeImages(q.imagesJson).size
                    if (imgCount > 0) SemanticChip("图×$imgCount", ChipTone.Brand)
                    Text(
                        typeLabel(q.type) + (q.subtype?.let { "·$it" } ?: ""),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                    Text(
                        "· " + (q.chapter?.take(9) ?: "未分章"),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (q.chapter == null) extra.amber else MaterialTheme.colorScheme.outline,
                        maxLines = 1
                    )
                }
            }
            if (!multiSelectMode) {
                Icon(
                    Icons.Filled.DragHandle,
                    contentDescription = "长按拖动",
                    modifier = Modifier.size(15.dp),
                    tint = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
                )
                Spacer(Modifier.width(4.dp))
                Text("编辑 ›", style = MaterialTheme.typography.labelSmall, color = extra.terracotta)
            }
        }
    }
}

@Composable
private fun MoveToChapterDialog(
    selectedCount: Int,
    blocks: List<ChapterBlock>,
    onDismiss: () -> Unit,
    onConfirm: (targetBlockIndex: Int?, renameToTarget: Boolean) -> Unit
) {
    var selectedTarget by remember { mutableStateOf<Int?>(blocks.firstOrNull()?.blockIndex) }
    var moveToFront by remember { mutableStateOf(false) }
    var renameToTarget by remember { mutableStateOf(true) }
    val extra = shuaColors
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(22.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("移动 $selectedCount 题到章节后", style = serifTitle(17.sp, FontWeight.Medium)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { renameToTarget = !renameToTarget }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = renameToTarget,
                        onCheckedChange = { renameToTarget = it },
                        colors = CheckboxDefaults.colors(checkedColor = extra.terracotta)
                    )
                    Text(
                        "同时将所选题目改名为目标章节",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val frontPicked = moveToFront
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (frontPicked) extra.terracottaSoft else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                            .clickable { moveToFront = true }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "移到题库最前面",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = if (frontPicked) extra.terracottaDeep else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    blocks.forEach { block ->
                        val picked = !moveToFront && selectedTarget == block.blockIndex
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (picked) extra.terracottaSoft else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                                .clickable {
                                    moveToFront = false
                                    selectedTarget = block.blockIndex
                                }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                block.chapter ?: "未分章",
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                color = if (picked) extra.terracottaDeep else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            MonoText(
                                "#${block.startIndex + 1}–#${block.endIndexInclusive + 1} (${block.questions.size})",
                                size = 11.sp,
                                color = if (picked) extra.terracottaDeep else MaterialTheme.colorScheme.outline
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(if (moveToFront) null else selectedTarget, renameToTarget) },
                shape = RoundedCornerShape(13.dp),
                colors = ButtonDefaults.buttonColors(containerColor = extra.terracotta)
            ) { Text("确认移动") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun MultiRenameChapterDialog(
    selectedCount: Int,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    val extra = shuaColors
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(22.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("批量修改 $selectedCount 题章节名", style = serifTitle(17.sp, FontWeight.Medium)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("章节名称（留空则设为未分章）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name) },
                shape = RoundedCornerShape(13.dp),
                colors = ButtonDefaults.buttonColors(containerColor = extra.terracotta)
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun BatchChapterDialog(
    total: Int,
    pageRange: IntRange?,
    firstPages: List<Int>,
    onDismiss: () -> Unit,
    onByIndex: (Int, Int, String) -> Unit,
    onByPage: (Int, Int, String) -> Unit
) {
    var byPage by remember { mutableStateOf(pageRange != null) }
    var name by remember { mutableStateOf("") }
    var from by remember { mutableStateOf("1") }
    var to by remember { mutableStateOf(total.toString()) }
    val extra = shuaColors
    val compact = isCompactWidth()

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(22.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("按范围划分章节", style = serifTitle(18.sp, FontWeight.Medium)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ModeSwitch("按题号", !byPage) { byPage = false }
                    ModeSwitch("按页码", byPage, enabled = pageRange != null) { byPage = true }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("章节名") },
                    placeholder = { Text("如：第二章 伦理原则") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = from,
                        onValueChange = { from = it.filter(Char::isDigit) },
                        singleLine = true,
                        label = { Text(if (byPage) "起页" else "起题号") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    )
                    OutlinedTextField(
                        value = to,
                        onValueChange = { to = it.filter(Char::isDigit) },
                        singleLine = true,
                        label = { Text(if (byPage) "止页" else "止题号") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    )
                }
                Text(
                    if (!byPage)
                        "共 $total 题 · 首题 P${firstPages.getOrNull(0) ?: "-"} / 中部 P${firstPages.getOrNull(1) ?: "-"} / 末题 P${firstPages.getOrNull(2) ?: "-"}"
                    else
                        "页码范围 P${pageRange?.first} – P${pageRange?.last}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val f = from.toIntOrNull() ?: return@Button
                    val t = to.toIntOrNull() ?: return@Button
                    if (byPage) onByPage(f, t, name) else onByIndex(f, t, name)
                },
                enabled = name.isNotBlank(),
                shape = RoundedCornerShape(13.dp),
                colors = ButtonDefaults.buttonColors(containerColor = extra.terracotta)
            ) { Text("划分") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun ModeSwitch(text: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val extra = shuaColors
    Box(
        Modifier
            .clip(RoundedCornerShape(11.dp))
            .background(if (selected) extra.terracotta else MaterialTheme.colorScheme.surfaceVariant)
            .then(if (enabled) Modifier.clickableSafe(onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            softWrap = false,
            color = when {
                !enabled -> MaterialTheme.colorScheme.outline
                selected -> MaterialTheme.colorScheme.onPrimary
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
        )
    }
}

private fun Modifier.clickableSafe(onClick: () -> Unit): Modifier =
    this.then(Modifier.clickable(onClick = onClick))

@Composable
fun QuestionEditDialog(
    q: Question,
    bankQuestions: List<Question> = emptyList(),
    isNew: Boolean = false,
    lockChapter: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (String?, QuestionType, String?, String, List<QuestionOption>, String?, String?, List<String>, Map<Long, Set<String>>) -> Unit,
    onDelete: (() -> Unit)? = null,
    onBatchInsert: (() -> Unit)? = null
) {
    var chapter by remember(q.id, q.chapter) { mutableStateOf(q.chapter.orEmpty()) }
    var type by remember(q.id) { mutableStateOf(q.type) }
    var subtype by remember(q.id) { mutableStateOf(q.subtype.orEmpty()) }
    var stem by remember(q.id) { mutableStateOf(q.stem) }
    var options by remember(q.id) { mutableStateOf(JsonCodec.decodeOptions(q.optionsJson)) }
    var answer by remember(q.id) { mutableStateOf(q.answer.orEmpty()) }
    var analysis by remember(q.id) { mutableStateOf(q.analysis.orEmpty()) }
    var images by remember(q.id) { mutableStateOf(JsonCodec.decodeImages(q.imagesJson)) }
    var removedFromSources by remember(q.id) { mutableStateOf<Map<Long, Set<String>>>(emptyMap()) }
    var showBankImagePicker by remember { mutableStateOf(false) }
    var imageError by remember { mutableStateOf<String?>(null) }
    var previewImageIndex by remember(q.id) { mutableStateOf<Int?>(null) }
    var pendingRemoveImageIndex by remember(q.id) { mutableStateOf<Int?>(null) }
    var confirmDeleteQuestion by remember(q.id) { mutableStateOf(false) }
    val extra = shuaColors
    val context = androidx.compose.ui.platform.LocalContext.current

    val resolvedImageFiles = remember(images) {
        images.mapNotNull { fn ->
            com.examhelper.shua.data.storage.QuestionImageStore.resolveFile(context, fn)
        }
    }

    val pickImageLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            runCatching {
                com.examhelper.shua.data.storage.QuestionImageStore.copyFromUri(context, uri)
            }.onSuccess { fileName ->
                if (fileName !in images) images = images + fileName
                imageError = null
            }.onFailure { err ->
                imageError = err.message ?: "添加图片失败"
            }
        }
    }

    val otherBankImages = remember(bankQuestions, q.id, removedFromSources) {
        bankQuestions.mapIndexedNotNull { idx, other ->
            if (other.id == q.id) return@mapIndexedNotNull null
            val removed = removedFromSources[other.id].orEmpty()
            val imgs = JsonCodec.decodeImages(other.imagesJson).filterNot { it in removed }
            if (imgs.isEmpty()) null else imgs.map { fn -> Triple(idx + 1, other, fn) }
        }.flatten()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(22.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (isNew) "新增题目" else "编辑题目",
                    style = serifTitle(18.sp, FontWeight.Medium),
                    modifier = Modifier.weight(1f)
                )
                if (!isNew && onDelete != null) {
                    TextButton(
                        onClick = { confirmDeleteQuestion = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(15.dp), tint = extra.sage)
                        Spacer(Modifier.width(3.dp))
                        Text("删除此题", style = MaterialTheme.typography.labelMedium, color = extra.sage)
                    }
                } else if (isNew && onBatchInsert != null) {
                    TextButton(
                        onClick = onBatchInsert,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text("在此批量新增", style = MaterialTheme.typography.labelMedium, color = extra.terracotta)
                    }
                }
            }
        },
        text = {
            Column(
                Modifier
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = stem,
                    onValueChange = { stem = it },
                    label = { Text("题干") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    shape = RoundedCornerShape(12.dp)
                )
                Text("题目配图", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                if (images.isNotEmpty()) {
                    androidx.compose.foundation.lazy.LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(images.size) { idx ->
                            val fileName = images[idx]
                            val resolved = remember(fileName) {
                                com.examhelper.shua.data.storage.QuestionImageStore.resolveFile(context, fileName)
                            }
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier
                                    .width(104.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                                    .padding(6.dp)
                            ) {
                                coil.compose.AsyncImage(
                                    model = resolved,
                                    contentDescription = "配图（点击放大预览）",
                                    contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                                    modifier = Modifier
                                        .size(92.dp, 68.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable(enabled = resolved != null) {
                                            val resolvedIdx = resolved?.let { f ->
                                                resolvedImageFiles.indexOfFirst { it.absolutePath == f.absolutePath }
                                            } ?: -1
                                            if (resolvedIdx >= 0) previewImageIndex = resolvedIdx
                                        }
                                )
                                Box(Modifier.fillMaxWidth().height(1.dp).background(extra.creamLine))
                                if (images.size > 1) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceEvenly,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (idx > 0) {
                                            Text(
                                                "←",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = extra.terracotta,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .clickable {
                                                        val list = images.toMutableList()
                                                        val item = list.removeAt(idx)
                                                        list.add(idx - 1, item)
                                                        images = list
                                                    }
                                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        if (idx < images.lastIndex) {
                                            Text(
                                                "→",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = extra.terracotta,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .clickable {
                                                        val list = images.toMutableList()
                                                        val item = list.removeAt(idx)
                                                        list.add(idx + 1, item)
                                                        images = list
                                                    }
                                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .border(1.dp, extra.sage.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                                        .background(extra.sage.copy(alpha = 0.08f))
                                        .clickable { pendingRemoveImageIndex = idx }
                                        .padding(vertical = 3.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("移除", style = MaterialTheme.typography.labelSmall, color = extra.sage)
                                }
                            }
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    androidx.compose.material3.OutlinedButton(
                        onClick = { pickImageLauncher.launch("image/*") },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("+ 添加图片", style = MaterialTheme.typography.labelSmall)
                    }
                    if (otherBankImages.isNotEmpty()) {
                        androidx.compose.material3.OutlinedButton(
                            onClick = { showBankImagePicker = true },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("移入/复用他题图片", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                imageError?.let { err ->
                    Text(err, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
                Text("题型", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                FlowRowCompat {
                    listOf(
                        QuestionType.SINGLE to "单选", QuestionType.MULTIPLE to "多选",
                        QuestionType.JUDGE to "判断", QuestionType.FILL to "填空",
                        QuestionType.SHORT_ANSWER to "简答", QuestionType.TERM to "名词解释"
                    ).forEach { (t, label) ->
                        ModeSwitch(label, type == t) { type = t }
                    }
                }
                Text("子类型", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                FlowRowCompat {
                    listOf(
                        "" to "无", "A1" to "A1", "A2" to "A2", "A3" to "A3",
                        "B1" to "B1", "B2" to "B2", "B" to "旧B"
                    ).forEach { (s, label) ->
                        ModeSwitch(label, subtype == s) { subtype = s }
                    }
                }
                OutlinedTextField(
                    value = if (lockChapter) chapter.ifBlank { "未分章" } else chapter,
                    onValueChange = { if (!lockChapter) chapter = it },
                    enabled = !lockChapter,
                    label = { Text("章节") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
                if (lockChapter) {
                    Text(
                        "将插入当前位置所属章节，不破坏原题库分章",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
                if (options.isNotEmpty()) {
                    Text("选项", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                    options.forEachIndexed { i, opt ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(extra.terracottaSoft),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(opt.key, style = MaterialTheme.typography.labelSmall, color = extra.terracotta)
                            }
                            OutlinedTextField(
                                value = opt.text,
                                onValueChange = { v ->
                                    options = options.toMutableList().also { l -> l[i] = opt.copy(text = v) }
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            )
                            TextButton(onClick = { options = options.filterIndexed { idx, _ -> idx != i } }) {
                                Text("删", color = extra.sage)
                            }
                        }
                    }
                }
                if (type == QuestionType.SINGLE || type == QuestionType.MULTIPLE || type == QuestionType.JUDGE) {
                    TextButton(onClick = {
                        val nextKey = ('A'..'H').firstOrNull { c -> options.none { it.key == c.toString() } }?.toString() ?: "X"
                        options = options + QuestionOption(nextKey, "")
                    }) { Text("+ 添加选项", color = extra.terracotta) }
                }
                OutlinedTextField(
                    value = answer,
                    onValueChange = { answer = it },
                    label = { Text("答案（B / ABD / 对 / 文本）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
                OutlinedTextField(
                    value = analysis,
                    onValueChange = { analysis = it },
                    label = { Text("解析") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    shape = RoundedCornerShape(12.dp)
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(chapter, type, subtype.ifBlank { null }, stem, options, answer, analysis, images, removedFromSources) },
                enabled = !isNew || stem.isNotBlank(),
                shape = RoundedCornerShape(13.dp),
                colors = ButtonDefaults.buttonColors(containerColor = extra.terracotta)
            ) { Text(if (isNew) "添加" else "保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )

    previewImageIndex?.let { pIdx ->
        if (resolvedImageFiles.isNotEmpty()) {
            com.examhelper.shua.ui.components.ZoomableImageDialog(
                files = resolvedImageFiles,
                initialIndex = pIdx,
                onDismiss = { previewImageIndex = null }
            )
        }
    }

    pendingRemoveImageIndex?.let { rmIdx ->
        AlertDialog(
            onDismissRequest = { pendingRemoveImageIndex = null },
            shape = RoundedCornerShape(20.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("移除配图？", style = serifTitle(17.sp, FontWeight.Medium)) },
            text = { Text("确认从本题移除这张配图？", style = MaterialTheme.typography.bodySmall) },
            confirmButton = {
                Button(
                    onClick = {
                        images = images.filterIndexed { i, _ -> i != rmIdx }
                        pendingRemoveImageIndex = null
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = extra.sage)
                ) { Text("确认移除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemoveImageIndex = null }) { Text("取消") }
            }
        )
    }

    if (confirmDeleteQuestion) {
        AlertDialog(
            onDismissRequest = { confirmDeleteQuestion = false },
            shape = RoundedCornerShape(20.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("删除题目？", style = serifTitle(17.sp, FontWeight.Medium)) },
            text = {
                Text(
                    "从原题库永久删除此题？笔记、问 AI 对话、错题、收藏、斩题和作答记录也会清除，无法恢复。",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDeleteQuestion = false
                        onDelete?.invoke()
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = extra.sage)
                ) { Text("确认删除") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteQuestion = false }) { Text("取消") }
            }
        )
    }

    if (showBankImagePicker) {
        BankImagePickerDialog(
            items = otherBankImages,
            alreadyAdded = images.toSet(),
            onDismiss = { showBankImagePicker = false },
            onMove = { srcQuestion, fileName ->
                if (fileName !in images) images = images + fileName
                val prev = removedFromSources[srcQuestion.id].orEmpty()
                removedFromSources = removedFromSources + (srcQuestion.id to (prev + fileName))
            },
            onReuse = { fileName ->
                if (fileName !in images) images = images + fileName
            }
        )
    }
}

@Composable
private fun BankImagePickerDialog(
    items: List<Triple<Int, Question, String>>,
    alreadyAdded: Set<String>,
    onDismiss: () -> Unit,
    onMove: (Question, String) -> Unit,
    onReuse: (String) -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val extra = shuaColors
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(22.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("从本题库其他题移入或复用", style = serifTitle(17.sp, FontWeight.Medium)) },
        text = {
            if (items.isEmpty()) {
                Text("本题库其他题目暂无可用配图", style = MaterialTheme.typography.bodySmall)
            } else {
                LazyColumn(
                    Modifier.heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(items.size) { i ->
                        val (num, srcQ, fileName) = items[i]
                        val resolved = remember(fileName) {
                            com.examhelper.shua.data.storage.QuestionImageStore.resolveFile(context, fileName)
                        }
                        val added = fileName in alreadyAdded
                        PaperCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                            Row(
                                Modifier.padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                coil.compose.AsyncImage(
                                    model = resolved,
                                    contentDescription = null,
                                    contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                                    modifier = Modifier.size(64.dp, 54.dp)
                                )
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        "#$num · ${srcQ.stem.take(30)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        TextButton(
                                            enabled = !added,
                                            onClick = { onMove(srcQ, fileName) },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text(if (added) "已添加" else "移到本题", color = extra.terracotta)
                                        }
                                        TextButton(
                                            enabled = !added,
                                            onClick = { onReuse(fileName) },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text("复用", color = extra.amber)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("完成") }
        }
    )
}

internal fun buildQuestionToListIndex(blocks: List<ChapterBlock>): IntArray {
    val total = blocks.maxOfOrNull { it.startIndex + it.questions.size } ?: 0
    val arr = IntArray(total)
    var itemIdx = 2
    blocks.forEach { block ->
        itemIdx += 1 // 跳过 ChapterBlockHeader
        block.questions.indices.forEach { local ->
            val pos = block.startIndex + local
            if (pos in arr.indices) arr[pos] = itemIdx
            itemIdx++
        }
    }
    return arr
}

/** 真正的流式折行：小屏放不下就换行，绝不把文字压成竖排或被右缘裁切 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun FlowRowCompat(content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) { content() }
}
