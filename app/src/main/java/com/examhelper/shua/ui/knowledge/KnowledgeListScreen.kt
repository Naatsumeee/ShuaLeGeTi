package com.examhelper.shua.ui.knowledge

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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

@Composable
fun KnowledgeListScreen(
    initialBankId: Long? = null,
    onBack: (() -> Unit)? = null,
    onOpenKb: (Long) -> Unit,
    onOpenPracticeSetup: (Long?) -> Unit,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val vm: KnowledgeViewModel = viewModel()
    val bases by vm.bases.collectAsState()
    val banks by vm.banks.collectAsState()
    val presets by vm.stylePresets.collectAsState()
    val message by vm.message.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val extra = shuaColors

    var showCreate by remember(initialBankId) { mutableStateOf(initialBankId != null) }
    var deletingKb by remember { mutableStateOf<KnowledgeBase?>(null) }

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
                Box(Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
                    PaperCard(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.padding(22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Filled.Hub, contentDescription = null, modifier = Modifier.size(40.dp), tint = extra.terracotta)
                            Text("还没有知识库", style = serifTitle(19.sp, FontWeight.Medium))
                            Text(
                                "可从已有题库一键提炼，或上传 docx / PDF / 笔记文档，按你的风格生成树状大纲与神经图谱。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 19.sp
                            )
                            Spacer(Modifier.height(4.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(
                                    onClick = { onOpenPracticeSetup(null) },
                                    shape = RoundedCornerShape(12.dp)
                                ) { Text("直接文档出题") }
                                Button(
                                    onClick = { showCreate = true },
                                    shape = RoundedCornerShape(12.dp)
                                ) { Text("建立第一个知识库") }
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
    onCancel: () -> Unit,
    onDelete: () -> Unit
) {
    val extra = shuaColors
    val building = kb.status == "BUILDING"
    val failed = kb.status == "FAILED"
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
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        SemanticChip(
                            if (kb.sourceBankId != null) "题库提炼" else "文档建库",
                            if (kb.sourceBankId != null) ChipTone.Brand else ChipTone.Amber
                        )
                        SemanticChip(KnowledgeStyles.displayLabel(kb.styleKey, kb.customStylePrompt), ChipTone.Neutral)
                    }
                }
                MonoText("${kb.nodeCount} 节点", color = extra.terracottaDeep)
            }

            if (kb.description.isNotBlank()) {
                Text(
                    kb.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (building) {
                val p = if (kb.buildTotal > 0) (kb.buildProgress.toFloat() / kb.buildTotal).coerceIn(0f, 1f) else null
                if (p != null) {
                    LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        kb.buildMessage ?: "提炼中…",
                        style = MaterialTheme.typography.labelSmall,
                        color = extra.terracotta,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onCancel) { Text("停止", color = extra.sage) }
                }
            } else {
                if (failed && !kb.buildMessage.isNullOrBlank()) {
                    Text(
                        "提炼中断：${kb.buildMessage}",
                        style = MaterialTheme.typography.labelSmall,
                        color = extra.sage
                    )
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDelete) {
                        Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.outline)
                        Spacer(Modifier.width(3.dp))
                        Text("删除", color = MaterialTheme.colorScheme.outline)
                    }
                    Spacer(Modifier.weight(1f))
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

@Composable
internal fun CreateKnowledgeDialog(
    banks: List<QuestionBank>,
    initialBankId: Long?,
    presets: List<KnowledgeStylePreset>,
    onSavePreset: (String, String) -> Unit,
    onDeletePreset: (Long) -> Unit,
    onDismiss: () -> Unit,
    onCreateFromBank: (QuestionBank, String, String, String?) -> Unit,
    onCreateFromDoc: (Uri, String, String, String, String?) -> Unit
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
    var selectedStyleKey by remember { mutableStateOf(KnowledgeStyles.PRESETS.first().key) }
    var customPrompt by remember { mutableStateOf("") }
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
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("新建知识库", style = serifTitle(18.sp, FontWeight.Medium), modifier = Modifier.weight(1f))
                    Icon(Icons.Filled.Close, contentDescription = "关闭", modifier = Modifier.clickable(onClick = onDismiss))
                }

                // 来源切换
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = fromBank,
                        onClick = { fromBank = true },
                        label = { Text("从已有题库提炼") },
                        enabled = banks.isNotEmpty()
                    )
                    FilterChip(
                        selected = !fromBank,
                        onClick = { fromBank = false },
                        label = { Text("上传文档建库") }
                    )
                }

                if (fromBank) {
                    Box {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .border(1.dp, extra.creamLine, RoundedCornerShape(12.dp))
                                .clickable { bankMenuOpen = true }
                                .padding(horizontal = 12.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                selectedBank?.let { "${it.name}（${it.questionCount} 题）" } ?: "请选择源题库",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Text("切换", style = MaterialTheme.typography.labelMedium, color = extra.terracotta)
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
                        Text(if (pickedName.isBlank()) "选择 docx / PDF / 图片 / md / txt" else "已选：$pickedName", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                OutlinedTextField(
                    value = kbName,
                    onValueChange = { kbName = it },
                    label = { Text("知识库名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("知识库风格", style = serifTitle(14.sp, FontWeight.Medium))
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    KnowledgeStyles.PRESETS.forEach { spec ->
                        FilterChip(
                            selected = selectedStyleKey == spec.key,
                            onClick = { selectedStyleKey = spec.key },
                            label = { Text(spec.label) }
                        )
                    }
                    FilterChip(
                        selected = selectedStyleKey == KnowledgeStyles.CUSTOM_KEY,
                        onClick = { selectedStyleKey = KnowledgeStyles.CUSTOM_KEY },
                        label = { Text("纯自定义") }
                    )
                }

                KnowledgeStyles.findPreset(selectedStyleKey)?.let {
                    Text(it.subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                if (presets.isNotEmpty()) {
                    Text("我的风格模板", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        presets.forEach { p ->
                            FilterChip(
                                selected = customPrompt == p.prompt,
                                onClick = { customPrompt = p.prompt },
                                label = { Text(p.name) },
                                trailingIcon = {
                                    Icon(
                                        Icons.Filled.Close,
                                        contentDescription = "删除模板",
                                        modifier = Modifier.size(14.dp).clickable { onDeletePreset(p.id) }
                                    )
                                }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = customPrompt,
                    onValueChange = { customPrompt = it },
                    label = { Text("自定义风格补充说明（可选）") },
                    placeholder = { Text("例如：用临床思维树梳理，每个重点标出易混对比和口诀") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )

                if (customPrompt.isNotBlank()) {
                    if (!showSavePreset) {
                        TextButton(onClick = { showSavePreset = true }) {
                            Text("将当前指令保存为常用模板")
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
                            }) { Text("存模板") }
                        }
                    }
                }

                val canStart = if (fromBank) selectedBank != null else pickedUri != null
                Button(
                    onClick = {
                        if (fromBank) {
                            selectedBank?.let { b ->
                                onCreateFromBank(b, kbName, selectedStyleKey, customPrompt.ifBlank { null })
                            }
                        } else {
                            pickedUri?.let { uri ->
                                onCreateFromDoc(uri, pickedName, kbName, selectedStyleKey, customPrompt.ifBlank { null })
                            }
                        }
                    },
                    enabled = canStart,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("开始 AI 提炼知识库")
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
