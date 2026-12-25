package com.examhelper.shua.ui.knowledge

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.viewmodel.compose.viewModel
import com.examhelper.shua.data.db.KnowledgeBase
import com.examhelper.shua.data.db.KnowledgeStylePreset
import com.examhelper.shua.data.db.QuestionBank
import com.examhelper.shua.data.knowledge.KnowledgeStyles
import com.examhelper.shua.ui.sound.Haptics
import com.examhelper.shua.ui.theme.ChipTone
import com.examhelper.shua.ui.theme.CompactTopBar
import com.examhelper.shua.ui.theme.MonoText
import com.examhelper.shua.ui.theme.PaperCard
import com.examhelper.shua.ui.theme.SemanticChip
import com.examhelper.shua.ui.theme.safeBottomPadding
import com.examhelper.shua.ui.theme.safeTopPadding
import com.examhelper.shua.ui.theme.serifTitle
import com.examhelper.shua.ui.theme.shuaColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KnowledgeListScreen(
    initialBankId: Long? = null,
    onBack: (() -> Unit)? = null,
    onOpenKb: (Long) -> Unit,
    onOpenPracticeSetup: (Long?) -> Unit,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val vm: KnowledgeViewModel = viewModel()
    val context = LocalContext.current
    val bases by vm.bases.collectAsState()
    val banks by vm.banks.collectAsState()
    val presets by vm.stylePresets.collectAsState()
    val message by vm.message.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val extra = shuaColors

    var showCreate by rememberSaveable(initialBankId) { mutableStateOf(initialBankId != null) }
    var deletingKb by remember { mutableStateOf<KnowledgeBase?>(null) }

    val importKbkLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            vm.importKbkFrom(context, uri, queryFileName(context, uri)) { newKbId ->
                onOpenKb(newKbId)
            }
        }
    }

    LaunchedEffect(message) {
        val m = message ?: return@LaunchedEffect
        snackbar.showSnackbar(m)
        vm.consumeMessage()
    }

    val topPad = contentPadding.calculateTopPadding()
    Box(
        Modifier
            .fillMaxSize()
            .let { if (onBack != null) it.safeTopPadding().safeBottomPadding(minBottom = 6.dp) else it.padding(top = topPad + 4.dp) }
    ) {
        Column(Modifier.fillMaxSize()) {
            CompactTopBar(
                title = "知识库",
                onBack = onBack
            ) {
                com.examhelper.shua.ui.theme.GlassIconButton(
                    icon = Icons.Filled.FileOpen,
                    contentDescription = "导入知识库 (.kbk)",
                    onClick = {
                        Haptics.tap()
                        importKbkLauncher.launch(arrayOf("*/*"))
                    }
                )
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(extra.terracottaSoft)
                        .clickable {
                            Haptics.tap()
                            onOpenPracticeSetup(null)
                        }
                        .padding(horizontal = 11.dp, vertical = 7.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp), tint = extra.terracottaDeep)
                        Spacer(Modifier.width(4.dp))
                        Text("AI出题", style = MaterialTheme.typography.labelMedium, color = extra.terracottaDeep, fontWeight = FontWeight.Medium)
                    }
                }
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable {
                            Haptics.tap()
                            showCreate = true
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimary)
                        Spacer(Modifier.width(4.dp))
                        Text("建库", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Medium)
                    }
                }
            }

            if (bases.isEmpty()) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .heightIn(min = maxHeight)
                            .padding(horizontal = 20.dp)
                            .padding(top = 16.dp, bottom = if (onBack == null) 110.dp else 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        PaperCard(Modifier.widthIn(max = 540.dp).fillMaxWidth()) {
                            Column(
                                Modifier.fillMaxWidth().padding(18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(Icons.Filled.Hub, contentDescription = null, modifier = Modifier.size(40.dp), tint = extra.terracotta)
                                Text(
                                    "还没有知识库",
                                    style = serifTitle(19.sp, FontWeight.Medium),
                                    textAlign = TextAlign.Center
                                )
                                Text(
                                    "可从已有题库一键提炼，或上传 docx / PDF / 笔记文档，按你的风格生成树状大纲与神经图谱。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    lineHeight = 19.sp,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(Modifier.height(4.dp))
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { importKbkLauncher.launch(arrayOf("*/*")) },
                                        shape = RoundedCornerShape(12.dp)
                                    ) { Text("导入 .kbk", textAlign = TextAlign.Center) }
                                    OutlinedButton(
                                        onClick = { onOpenPracticeSetup(null) },
                                        shape = RoundedCornerShape(12.dp)
                                    ) { Text("文档出题", textAlign = TextAlign.Center) }
                                    Button(
                                        onClick = { showCreate = true },
                                        shape = RoundedCornerShape(12.dp)
                                    ) { Text("建库", textAlign = TextAlign.Center) }
                                }
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 6.dp,
                        bottom = if (onBack == null) 110.dp else 28.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(bases, key = { it.id }) { kb ->
                        KnowledgeBaseCard(
                            kb = kb,
                            onClick = { onOpenKb(kb.id) },
                            onPractice = { onOpenPracticeSetup(kb.id) },
                            onResume = { vm.resumeBuild(kb) },
                            onCancel = { vm.cancelBuild(kb.id) },
                            onDelete = { deletingKb = kb }
                        )
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = if (onBack == null) 96.dp else 20.dp)
        )
    }

    if (showCreate) {
        CreateKnowledgeDialog(
            banks = banks.filter { !it.isGroup },
            initialBankId = initialBankId,
            presets = presets,
            onSavePreset = vm::saveStylePreset,
            onDeletePreset = vm::deleteStylePreset,
            onDismiss = { showCreate = false },
            onCreateFromBank = { bank, name, styleKey, customPrompt ->
                showCreate = false
                vm.startBuildFromBank(bank, name, styleKey, customPrompt) { kbId ->
                    onOpenKb(kbId)
                }
            },
            onCreateFromDoc = { uri, fileName, name, styleKey, customPrompt ->
                showCreate = false
                vm.startBuildFromDocument(uri, fileName, name, styleKey, customPrompt) { kbId ->
                    onOpenKb(kbId)
                }
            },
            onImportKbk = {
                showCreate = false
                importKbkLauncher.launch(arrayOf("*/*"))
            }
        )
    }

    deletingKb?.let { kb ->
        AlertDialog(
            onDismissRequest = { deletingKb = null },
            title = { Text("删除知识库", style = serifTitle(18.sp, FontWeight.Medium)) },
            text = { Text("确定删除「${kb.name}」及其全部知识点与图谱关联吗？原题库不会受影响。") },
            confirmButton = {
                Button(
                    onClick = {
                        vm.deleteBase(kb.id)
                        deletingKb = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = extra.sage)
                ) { Text("确认删除") }
            },
            dismissButton = { TextButton(onClick = { deletingKb = null }) { Text("取消") } }
        )
    }
}

@Composable
private fun KnowledgeBaseCard(
    kb: KnowledgeBase,
    onClick: () -> Unit,
    onPractice: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit
) {
    val extra = shuaColors
    val building = kb.status == "BUILDING"
    val interrupted = kb.status == "FAILED" || kb.status == "CANCELED"
    PaperCard(
        Modifier.fillMaxWidth(),
        onClick = onClick
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        kb.name,
                        style = serifTitle(17.sp, FontWeight.Medium),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "${if (kb.sourceBankId != null) "题库提炼" else "文档建库"} · ${KnowledgeStyles.displayLabel(kb.styleKey, kb.customStylePrompt)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                MonoText("${kb.nodeCount} 节点", color = extra.terracottaDeep)
            }

            if (building) {
                val p = if (kb.buildTotal > 0) (kb.buildProgress.toFloat() / kb.buildTotal).coerceIn(0f, 1f) else null
                if (p != null) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        kb.buildMessage ?: "并发提炼中…",
                        style = MaterialTheme.typography.labelSmall,
                        color = extra.terracotta,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onCancel) { Text("停止", color = extra.sage) }
                }
            } else {
                if (interrupted && !kb.buildMessage.isNullOrBlank()) {
                    Text(
                        kb.buildMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (kb.status == "FAILED") extra.sage else extra.amber
                    )
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDelete) {
                        Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.outline)
                        Spacer(Modifier.width(3.dp))
                        Text("删除", color = MaterialTheme.colorScheme.outline)
                    }
                    Spacer(Modifier.weight(1f))
                    if (interrupted) {
                        Button(
                            onClick = onResume,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("继续提炼", style = MaterialTheme.typography.labelMedium)
                        }
                    } else {
                        OutlinedButton(
                            onClick = onPractice,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("AI出题", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}

/** 风格多选下拉选择器（新建与切换风格重生成共用） */
@Composable
internal fun MultiStyleDropdownSelector(
    selectedKeys: Set<String>,
    onToggleKey: (String) -> Unit,
    customPrompt: String,
    modifier: Modifier = Modifier
) {
    val extra = shuaColors
    var open by remember { mutableStateOf(false) }
    val summary = KnowledgeStyles.displayLabel(KnowledgeStyles.encodeStyleKeys(selectedKeys), customPrompt)

    Box(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.32f))
                .border(1.dp, extra.creamLine, RoundedCornerShape(12.dp))
                .clickable { open = true }
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    summary,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "已选 ${selectedKeys.size} 种预设风格（可多选组合）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(Icons.Filled.ExpandMore, contentDescription = "展开风格菜单", tint = extra.terracotta)
        }

        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            modifier = Modifier.fillMaxWidth(0.76f)
        ) {
            KnowledgeStyles.PRESETS.forEach { spec ->
                val checked = spec.key in selectedKeys
                DropdownMenuItem(
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(
                                if (checked) Icons.Filled.CheckBox else Icons.Filled.CheckBoxOutlineBlank,
                                contentDescription = null,
                                modifier = Modifier.size(19.dp),
                                tint = if (checked) extra.terracotta else MaterialTheme.colorScheme.outline
                            )
                            Column(Modifier.weight(1f)) {
                                Text(spec.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(spec.subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    },
                    onClick = { onToggleKey(spec.key) }
                )
            }
            DropdownMenuItem(
                text = {
                    Text(
                        "完成选择",
                        color = extra.terracottaDeep,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                onClick = { open = false }
            )
        }
    }
}

@Composable
internal fun CreateKnowledgeDialog(
    banks: List<QuestionBank>,
    initialBankId: Long?,
    presets: List<KnowledgeStylePreset>,
    onSavePreset: (String, String) -> Unit,
    onDeletePreset: (Long) -> Unit,
    onDismiss: () -> Unit,
    onCreateFromBank: (QuestionBank, String, String, String?) -> Unit,
    onCreateFromDoc: (Uri, String, String, String, String?) -> Unit,
    onImportKbk: () -> Unit = {}
) {
    val context = LocalContext.current
    val extra = shuaColors
    var fromBank by remember(initialBankId, banks) { mutableStateOf(initialBankId != null || banks.isNotEmpty()) }
    var selectedBank by remember(initialBankId, banks) {
        mutableStateOf(banks.firstOrNull { it.id == initialBankId } ?: banks.firstOrNull())
    }
    var bankMenuOpen by remember { mutableStateOf(false) }

    var pickedUri by remember { mutableStateOf<Uri?>(null) }
    var pickedName by remember { mutableStateOf("") }
    var kbName by remember(selectedBank) {
        mutableStateOf(selectedBank?.let { "${it.name} · 知识库" } ?: "")
    }
    var selectedStyleKeys by remember { mutableStateOf(setOf(KnowledgeStyles.PRESETS.first().key)) }
    var customPrompt by remember { mutableStateOf("") }
    var presetMenuOpen by remember { mutableStateOf(false) }
    var presetName by remember { mutableStateOf("") }
    var showSavePreset by remember { mutableStateOf(false) }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            pickedUri = uri
            pickedName = queryFileName(context, uri) ?: "学习文档"
            if (kbName.isBlank() || kbName.endsWith("· 知识库")) {
                kbName = pickedName.substringBeforeLast('.') + " · 知识库"
            }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        PaperCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("新建知识库", style = serifTitle(18.sp, FontWeight.Medium), modifier = Modifier.weight(1f))
                    Icon(Icons.Filled.Close, contentDescription = "关闭", modifier = Modifier.clickable(onClick = onDismiss))
                }

                Column(
                    Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // 1. 来源选择（清晰分段条）
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("1. 选择内容来源", style = MaterialTheme.typography.labelLarge, color = extra.terracottaDeep)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            listOf(true to "从已有题库提炼", false to "上传文档建库").forEach { (isB, label) ->
                                val on = fromBank == isB
                                val enabled = !isB || banks.isNotEmpty()
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (on) MaterialTheme.colorScheme.surface else Color.Transparent)
                                        .clickable(enabled = enabled) { fromBank = isB }
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (!enabled) MaterialTheme.colorScheme.outline else if (on) extra.terracottaDeep else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        if (fromBank) {
                            Box {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.32f))
                                        .border(1.dp, extra.creamLine, RoundedCornerShape(12.dp))
                                        .clickable { bankMenuOpen = true }
                                        .padding(horizontal = 12.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        selectedBank?.let { "${it.name}（${it.questionCount} 题）" } ?: "点击选择源题库",
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(Icons.Filled.ExpandMore, contentDescription = null, tint = extra.terracotta)
                                }
                                DropdownMenu(expanded = bankMenuOpen, onDismissRequest = { bankMenuOpen = false }) {
                                    banks.forEach { b ->
                                        DropdownMenuItem(
                                            text = { Text("${b.name}（${b.questionCount} 题）") },
                                            onClick = {
                                                selectedBank = b
                                                kbName = "${b.name} · 知识库"
                                                bankMenuOpen = false
                                            }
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
                                Text(
                                    if (pickedName.isBlank()) "选择 docx / PDF / 图片 / md / txt" else "已选：$pickedName",
                                    maxLines = if (pickedName.isBlank()) Int.MAX_VALUE else 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center
                                )
                            }
                            OutlinedButton(
                                onClick = onImportKbk,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Filled.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("导入 .kbk 知识库文件", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }

                    // 2. 名称
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("2. 知识库名称", style = MaterialTheme.typography.labelLarge, color = extra.terracottaDeep)
                        OutlinedTextField(
                            value = kbName,
                            onValueChange = { kbName = it },
                            placeholder = { Text("例如：内科学期末复习知识库") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    // 3. 风格多选下拉 + 自定义指令
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("3. 知识库风格", style = MaterialTheme.typography.labelLarge, color = extra.terracottaDeep, modifier = Modifier.weight(1f))
                            if (presets.isNotEmpty()) {
                                Box {
                                    Text(
                                        "选用模板(${presets.size})",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = extra.terracotta,
                                        modifier = Modifier.clickable { presetMenuOpen = true }
                                    )
                                    DropdownMenu(expanded = presetMenuOpen, onDismissRequest = { presetMenuOpen = false }) {
                                        presets.forEach { p ->
                                            DropdownMenuItem(
                                                text = {
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Text(p.name, modifier = Modifier.weight(1f))
                                                        Icon(
                                                            Icons.Filled.Delete,
                                                            contentDescription = "删除模板",
                                                            modifier = Modifier.size(16.dp).clickable { onDeletePreset(p.id) },
                                                            tint = MaterialTheme.colorScheme.outline
                                                        )
                                                    }
                                                },
                                                onClick = {
                                                    customPrompt = p.prompt
                                                    presetMenuOpen = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        MultiStyleDropdownSelector(
                            selectedKeys = selectedStyleKeys,
                            onToggleKey = { k ->
                                selectedStyleKeys = if (k in selectedStyleKeys) selectedStyleKeys - k else selectedStyleKeys + k
                            },
                            customPrompt = customPrompt
                        )

                        OutlinedTextField(
                            value = customPrompt,
                            onValueChange = { customPrompt = it },
                            label = { Text("自定义风格补充说明（可选）") },
                            placeholder = { Text("例如：重点标出鉴别诊断表和数值口诀") },
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (customPrompt.isNotBlank()) {
                            if (!showSavePreset) {
                                TextButton(onClick = { showSavePreset = true }, contentPadding = PaddingValues(0.dp)) {
                                    Text("存为我的常用模板")
                                }
                            } else {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = presetName,
                                        onValueChange = { presetName = it },
                                        label = { Text("模板名") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Button(onClick = {
                                        onSavePreset(presetName, customPrompt)
                                        presetName = ""
                                        showSavePreset = false
                                    }) { Text("保存") }
                                }
                            }
                        }
                    }
                }

                val canStart = (if (fromBank) selectedBank != null else pickedUri != null) &&
                    (selectedStyleKeys.isNotEmpty() || customPrompt.isNotBlank())
                val encodedStyle = KnowledgeStyles.encodeStyleKeys(selectedStyleKeys)
                Button(
                    onClick = {
                        if (fromBank) {
                            selectedBank?.let { b ->
                                onCreateFromBank(b, kbName, encodedStyle, customPrompt.ifBlank { null })
                            }
                        } else {
                            pickedUri?.let { uri ->
                                onCreateFromDoc(uri, pickedName, kbName, encodedStyle, customPrompt.ifBlank { null })
                            }
                        }
                    },
                    enabled = canStart,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("开始并发 AI 提炼")
                }
            }
        }
    }
}

private fun queryFileName(context: android.content.Context, uri: Uri): String? =
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
