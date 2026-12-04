package com.examhelper.shua.ui.practice

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.examhelper.shua.data.db.AiPracticeSession
import com.examhelper.shua.data.db.QuestionType
import com.examhelper.shua.data.knowledge.AiPracticeGenerateWorker
import com.examhelper.shua.data.knowledge.KnowledgeStyles
import com.examhelper.shua.data.knowledge.PracticeDifficulty
import com.examhelper.shua.data.knowledge.PracticeMode
import com.examhelper.shua.data.repo.KnowledgeRepository
import com.examhelper.shua.ui.sound.Haptics
import com.examhelper.shua.ui.theme.ChipTone
import com.examhelper.shua.ui.theme.CompactTopBar
import com.examhelper.shua.ui.theme.MonoText
import com.examhelper.shua.ui.theme.PaperCard
import com.examhelper.shua.ui.theme.SectionLabel
import com.examhelper.shua.ui.theme.SemanticChip
import com.examhelper.shua.ui.theme.safeBottomPadding
import com.examhelper.shua.ui.theme.safeTopPadding
import com.examhelper.shua.ui.theme.serifTitle
import com.examhelper.shua.ui.theme.shuaColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiPracticeSetupScreen(
    initialKbId: Long? = null,
    initialNodeIds: List<Long> = emptyList(),
    onBack: () -> Unit,
    onOpenSession: (String) -> Unit,
    onOpenReport: (String) -> Unit,
    onOpenBank: (Long) -> Unit = {}
) {
    val vm: AiPracticeViewModel = viewModel()
    val context = LocalContext.current
    val extra = shuaColors
    val bases by vm.bases.collectAsState()
    val sessions by vm.sessions.collectAsState()
    val message by vm.message.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(message) {
        val m = message ?: return@LaunchedEffect
        snackbar.showSnackbar(m)
        vm.consumeMessage()
    }

    var useKb by remember(bases, initialKbId) { mutableStateOf(initialKbId != null || bases.isNotEmpty()) }
    var selectedKb by remember(bases, initialKbId) {
        mutableStateOf(bases.firstOrNull { it.id == initialKbId } ?: bases.firstOrNull())
    }
    var kbMenuOpen by remember { mutableStateOf(false) }

    val kbNodes by remember(selectedKb?.id) {
        selectedKb?.let { vm.observeNodes(it.id) } ?: kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsState(initial = emptyList())

    var selectedNodeIds by remember(selectedKb?.id, initialNodeIds) {
        mutableStateOf(
            if (selectedKb?.id == initialKbId && initialNodeIds.isNotEmpty()) initialNodeIds.toSet()
            else emptySet()
        )
    }

    var docUri by remember { mutableStateOf<Uri?>(null) }
    var docName by remember { mutableStateOf("") }
    var saveDocAsKb by remember { mutableStateOf(true) }
    var docStyleKey by remember { mutableStateOf(KnowledgeStyles.PRESETS.first().key) }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            docUri = uri
            docName = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull() ?: "知识库文档"
        }
    }

    var countText by remember { mutableStateOf("10") }
    val parsedCount = countText.trim().toIntOrNull()
    val countValid = parsedCount != null && parsedCount in AiPracticeGenerateWorker.MIN_COUNT..AiPracticeGenerateWorker.MAX_COUNT
    var selectedTypes by remember {
        mutableStateOf(setOf(QuestionType.SINGLE, QuestionType.MULTIPLE, QuestionType.JUDGE))
    }
    var difficulty by remember { mutableStateOf(PracticeDifficulty.MEDIUM) }

    val treeRows = remember(kbNodes) { KnowledgeRepository.flattenTree(kbNodes, emptySet()) }
    val weakIds = remember(kbNodes) { KnowledgeRepository.summarizeMastery(kbNodes).weakNodeIds.toSet() }

    Box(Modifier.fillMaxSize().safeTopPadding().safeBottomPadding(minBottom = 6.dp)) {
        Column(Modifier.fillMaxSize()) {
            CompactTopBar(title = "AI 定制出题", onBack = onBack)

            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    PaperCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("1. 知识来源", style = serifTitle(15.sp, FontWeight.Medium))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = useKb,
                                    onClick = { useKb = true },
                                    enabled = bases.isNotEmpty(),
                                    label = { Text("已有知识库") }
                                )
                                FilterChip(
                                    selected = !useKb,
                                    onClick = { useKb = false },
                                    label = { Text("上传知识文档") }
                                )
                            }

                            if (useKb) {
                                Box {
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .border(1.dp, extra.creamLine, RoundedCornerShape(12.dp))
                                            .clickable { kbMenuOpen = true }
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            selectedKb?.let { "${it.name}（${it.nodeCount} 节点）" } ?: "选择知识库",
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text("切换", color = extra.terracotta, style = MaterialTheme.typography.labelMedium)
                                    }
                                    DropdownMenu(expanded = kbMenuOpen, onDismissRequest = { kbMenuOpen = false }) {
                                        bases.forEach { b ->
                                            DropdownMenuItem(
                                                text = { Text("${b.name}（${b.nodeCount} 节点）") },
                                                onClick = {
                                                    selectedKb = b
                                                    selectedNodeIds = emptySet()
                                                    kbMenuOpen = false
                                                }
                                            )
                                        }
                                    }
                                }

                                if (treeRows.isNotEmpty()) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            if (selectedNodeIds.isEmpty()) "知识范围：全库" else "已选 ${selectedNodeIds.size} 节点",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = extra.terracottaDeep,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (weakIds.isNotEmpty()) {
                                            TextButton(onClick = { selectedNodeIds = weakIds }) {
                                                Text("仅选薄弱(${weakIds.size})")
                                            }
                                        }
                                        TextButton(onClick = {
                                            selectedNodeIds = if (selectedNodeIds.size == kbNodes.size) emptySet()
                                            else kbNodes.map { it.id }.toSet()
                                        }) {
                                            Text(if (selectedNodeIds.size == kbNodes.size) "全不选" else "全选")
                                        }
                                    }

                                    Column(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f))
                                            .padding(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        treeRows.take(60).forEach { row ->
                                            val n = row.node
                                            val checked = n.id in selectedNodeIds
                                            val indent = (row.depth * 14).coerceAtMost(42).dp
                                            Row(
                                                Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = indent)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .clickable {
                                                        val subtree = KnowledgeRepository.collectSubtreeIds(kbNodes, setOf(n.id))
                                                        selectedNodeIds = if (checked) selectedNodeIds - subtree else selectedNodeIds + subtree
                                                    }
                                                    .padding(horizontal = 6.dp, vertical = 5.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(
                                                    if (checked) Icons.Filled.CheckBox else Icons.Filled.CheckBoxOutlineBlank,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp),
                                                    tint = if (checked) extra.terracotta else MaterialTheme.colorScheme.outline
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    n.title,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                if (row.subtreeMasteryRate != null) {
                                                    val pct = (row.subtreeMasteryRate!! * 100).toInt()
                                                    MonoText(
                                                        "$pct%",
                                                        size = 11.sp,
                                                        color = if (pct < 70) extra.sage else extra.verdant
                                                    )
                                                }
                                            }
                                        }
                                        if (treeRows.size > 60) {
                                            Text(
                                                "还有 ${treeRows.size - 60} 个子节点（可通过父节点级联包含或「全选」）",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.outline
                                            )
                                        }
                                    }
                                }
                            } else {
                                OutlinedButton(
                                    onClick = { filePicker.launch(arrayOf("*/*")) },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Filled.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (docName.isBlank()) "选择 docx / PDF / 图片 / md / txt" else "已选：$docName")
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("同时沉淀为持久知识库", style = MaterialTheme.typography.bodyMedium)
                                        Text(
                                            if (saveDocAsKb) "自动提炼节点并长期记录知识点掌握度" else "仅本次临时出题，不保存知识库",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = saveDocAsKb,
                                        onCheckedChange = { saveDocAsKb = it },
                                        colors = SwitchDefaults.colors(checkedTrackColor = MaterialTheme.colorScheme.primary)
                                    )
                                }
                                if (saveDocAsKb) {
                                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        KnowledgeStyles.PRESETS.forEach { spec ->
                                            FilterChip(
                                                selected = docStyleKey == spec.key,
                                                onClick = { docStyleKey = spec.key },
                                                label = { Text(spec.label) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    PaperCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("2. 题目数量", style = serifTitle(15.sp, FontWeight.Medium), modifier = Modifier.weight(1f))
                                MonoText(
                                    if (countValid) "${parsedCount} 题" else "范围 1–200",
                                    color = if (countValid) extra.terracottaDeep else extra.sage
                                )
                            }
                            OutlinedTextField(
                                value = countText,
                                onValueChange = { raw ->
                                    val digits = raw.filter { it.isDigit() }.take(3)
                                    countText = digits
                                },
                                label = { Text("自定义出题数量（1–200）") },
                                placeholder = { Text("输入 1 到 200 之间的整数") },
                                singleLine = true,
                                isError = countText.isNotEmpty() && !countValid,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                supportingText = {
                                    Text(
                                        if (countText.isNotEmpty() && !countValid) {
                                            "请输入 1–200 之间的整数"
                                        } else {
                                            "支持自定义 1–200 题，生成后自动存入「题库 → AI出题」并可使用全部刷题模式"
                                        },
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                listOf(10, 20, 50, 100).forEach { n ->
                                    FilterChip(
                                        selected = parsedCount == n,
                                        onClick = { countText = n.toString() },
                                        label = { Text("$n 题") }
                                    )
                                }
                            }

                            Text("3. 题型选择（可多选）", style = serifTitle(15.sp, FontWeight.Medium))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                val labels = listOf(
                                    QuestionType.SINGLE to "单选",
                                    QuestionType.MULTIPLE to "多选",
                                    QuestionType.JUDGE to "判断",
                                    QuestionType.FILL to "填空",
                                    QuestionType.SHORT_ANSWER to "简答",
                                    QuestionType.TERM to "名词解释"
                                )
                                labels.forEach { (type, label) ->
                                    val on = type in selectedTypes
                                    FilterChip(
                                        selected = on,
                                        onClick = {
                                            val next = if (on) selectedTypes - type else selectedTypes + type
                                            if (next.isNotEmpty()) selectedTypes = next
                                        },
                                        label = { Text(label) }
                                    )
                                }
                            }

                            Text("4. 难度梯度", style = serifTitle(15.sp, FontWeight.Medium))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                PracticeDifficulty.entries.forEach { d ->
                                    FilterChip(
                                        selected = difficulty == d,
                                        onClick = { difficulty = d },
                                        label = { Text(d.label) }
                                    )
                                }
                            }
                            Text(difficulty.desc, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                            val canSubmit = countValid && (if (useKb) selectedKb != null else docUri != null)
                            Button(
                                onClick = {
                                    Haptics.tap()
                                    val finalCount = (parsedCount ?: 10).coerceIn(
                                        AiPracticeGenerateWorker.MIN_COUNT,
                                        AiPracticeGenerateWorker.MAX_COUNT
                                    )
                                    if (useKb) {
                                        selectedKb?.let { kb ->
                                            vm.startFromKnowledgeBase(
                                                kb = kb,
                                                selectedNodeIds = selectedNodeIds,
                                                count = finalCount,
                                                types = selectedTypes,
                                                difficulty = difficulty,
                                                mode = PracticeMode.INSTANT
                                            ) { sid -> onOpenSession(sid) }
                                        }
                                    } else {
                                        docUri?.let { uri ->
                                            vm.startFromDocument(
                                                uri = uri,
                                                fileName = docName,
                                                saveAsKb = saveDocAsKb,
                                                styleKey = docStyleKey,
                                                customStylePrompt = null,
                                                count = finalCount,
                                                types = selectedTypes,
                                                difficulty = difficulty,
                                                mode = PracticeMode.INSTANT
                                            ) { sid -> onOpenSession(sid) }
                                        }
                                    }
                                },
                                enabled = canSubmit,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("开始生成 AI 练习题")
                            }
                        }
                    }
                }

                if (sessions.isNotEmpty()) {
                    item { SectionLabel("历史 AI 练习", trailing = "${sessions.size} 场") }
                    items(sessions, key = { it.id }) { s ->
                        PaperCard(
                            Modifier.fillMaxWidth(),
                            onClick = {
                                when {
                                    s.status == "GENERATING" -> onOpenSession(s.id)
                                    s.savedBankId != null -> onOpenBank(s.savedBankId)
                                    s.status == "COMPLETED" -> onOpenReport(s.id)
                                    else -> onOpenSession(s.id)
                                }
                            }
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        s.title,
                                        style = serifTitle(15.sp, FontWeight.Medium),
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val tone = when (s.status) {
                                        "COMPLETED", "IN_PROGRESS" -> ChipTone.Verdant
                                        "GENERATING" -> ChipTone.Amber
                                        "FAILED", "CANCELED" -> ChipTone.Sage
                                        else -> ChipTone.Brand
                                    }
                                    val statusLabel = when (s.status) {
                                        "COMPLETED" -> "已完成"
                                        "GENERATING" -> "生成中"
                                        "FAILED" -> "失败"
                                        "CANCELED" -> "已停止"
                                        else -> "已入库"
                                    }
                                    SemanticChip(statusLabel, tone)
                                }
                                if (s.status == "GENERATING") {
                                    if (s.totalCount > 0 && s.generatedCount > 0) {
                                        LinearProgressIndicator(
                                            progress = { (s.generatedCount.toFloat() / s.totalCount).coerceIn(0f, 1f) },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    } else {
                                        LinearProgressIndicator(Modifier.fillMaxWidth())
                                    }
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            s.progressMessage ?: "已生成 ${s.generatedCount}/${s.totalCount} 题",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(onClick = { vm.cancelGeneration(s.id) }) { Text("停止", color = extra.sage) }
                                    }
                                } else {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        val sub = s.progressMessage?.takeIf { it.isNotBlank() }
                                            ?: "共 ${s.totalCount} 题 · 点击进入题库刷题"
                                        Text(
                                            sub,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(onClick = { vm.deleteSession(s.id) }) {
                                            Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.outline)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp)
        )
    }
}
