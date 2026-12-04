package com.examhelper.shua.ui.practice

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.examhelper.shua.data.db.AiPracticeQuestion
import com.examhelper.shua.data.db.QuestionBank
import com.examhelper.shua.data.model.JsonCodec
import com.examhelper.shua.data.repo.AiPracticeRepository
import com.examhelper.shua.ui.theme.ChipTone
import com.examhelper.shua.ui.theme.CompactTopBar
import com.examhelper.shua.ui.theme.GlassSurface
import com.examhelper.shua.ui.theme.Latex
import com.examhelper.shua.ui.theme.Markdown
import com.examhelper.shua.ui.theme.MonoText
import com.examhelper.shua.ui.theme.PaperCard
import com.examhelper.shua.ui.theme.SectionLabel
import com.examhelper.shua.ui.theme.SemanticChip
import com.examhelper.shua.ui.theme.safeBottomPadding
import com.examhelper.shua.ui.theme.safeTopPadding
import com.examhelper.shua.ui.theme.serifTitle
import com.examhelper.shua.ui.theme.shuaColors

@Composable
fun AiPracticeReportScreen(
    sessionId: String,
    onBack: () -> Unit,
    onPracticeWeak: (Long, List<Long>) -> Unit,
    onOpenGraph: (Long, List<Long>) -> Unit
) {
    val vm: AiPracticeViewModel = viewModel()
    val context = androidx.compose.ui.platform.LocalContext.current
    val extra = shuaColors
    val banks by vm.banks.collectAsState()
    val message by vm.message.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    var report by remember { mutableStateOf<AiPracticeRepository.PracticeReport?>(null) }
    var reportQuestions by remember { mutableStateOf<List<AiPracticeQuestion>>(emptyList()) }
    var wrongOnlyFilter by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var showPdfDialog by remember { mutableStateOf(false) }
    var pdfIncludeAnswers by remember { mutableStateOf(true) }
    var pdfPlacement by remember { mutableStateOf(com.examhelper.shua.data.model.PdfAnswerPlacement.AFTER_EACH) }

    val exportPdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        val bid = report?.session?.savedBankId ?: return@rememberLauncherForActivityResult
        if (uri != null) vm.exportBankToPdf(context, uri, bid, pdfIncludeAnswers, pdfPlacement)
    }

    LaunchedEffect(sessionId) {
        report = vm.loadReport(sessionId)
        reportQuestions = vm.loadReportQuestions(sessionId)
    }

    LaunchedEffect(message) {
        val m = message ?: return@LaunchedEffect
        snackbar.showSnackbar(m)
        vm.consumeMessage()
    }

    Box(Modifier.fillMaxSize().safeTopPadding().safeBottomPadding(minBottom = 6.dp)) {
        Column(Modifier.fillMaxSize()) {
            CompactTopBar(title = "知识点掌握报告", onBack = onBack)

            val rep = report
            if (rep == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                val liveQuestions = reportQuestions
                val displayList = if (wrongOnlyFilter) liveQuestions.filter { it.correct == false } else liveQuestions

                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 顶部总览卡
                    item {
                        GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), elevation = 10.dp) {
                            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(rep.session.title, style = serifTitle(17.sp, FontWeight.Medium))
                                Row(verticalAlignment = Alignment.Bottom) {
                                    Text(
                                        "${rep.accuracyPercent}%",
                                        style = serifTitle(42.sp, FontWeight.Medium),
                                        color = if (rep.accuracyPercent >= 75) extra.verdant else if (rep.accuracyPercent >= 50) extra.amber else extra.sage
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        "答对 ${rep.correct}/${rep.answered} 题（共 ${rep.total} 题）",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(bottom = 7.dp)
                                    )
                                }
                                Text(
                                    "总用时 ${formatDuration(rep.totalDurationMs)}" +
                                        if (rep.session.kbId != null) " · 已自动累计回写知识库节点掌握度" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (rep.session.kbId != null && rep.weakNodeIds.isNotEmpty()) {
                                        Button(
                                            onClick = { onPracticeWeak(rep.session.kbId, rep.weakNodeIds) },
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(12.dp)
                                        ) {
                                            Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("薄弱点再练")
                                        }
                                    }
                                    if (rep.session.kbId != null) {
                                        OutlinedButton(
                                            onClick = { onOpenGraph(rep.session.kbId, rep.weakNodeIds) },
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(12.dp)
                                        ) {
                                            Icon(Icons.Filled.Hub, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("神经图谱")
                                        }
                                    }
                                }

                                if (rep.session.savedBankId != null) {
                                    OutlinedButton(
                                        onClick = { showPdfDialog = true },
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("导出为 PDF（题目 / 答案解析）")
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = { showExportDialog = true },
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("转存为正式题库（全部或仅错题）")
                                    }
                                }
                            }
                        }
                    }

                    // 知识点掌握数据分解
                    if (rep.knowledgeStats.isNotEmpty()) {
                        item { SectionLabel("知识点掌握度排行", trailing = "${rep.knowledgeStats.size} 项") }
                        item {
                            PaperCard(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    rep.knowledgeStats.forEach { st ->
                                        val barColor = if (st.accuracyPercent >= 75) extra.verdant else if (st.accuracyPercent >= 50) extra.amber else extra.sage
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    st.title,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.Medium,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                if (st.isWeak) {
                                                    SemanticChip("薄弱", ChipTone.Sage)
                                                    Spacer(Modifier.width(6.dp))
                                                }
                                                MonoText("${st.correct}/${st.total} (${st.accuracyPercent}%)", size = 12.sp, color = barColor)
                                            }
                                            Box(
                                                Modifier
                                                    .fillMaxWidth()
                                                    .height(6.dp)
                                                    .clip(CircleShape)
                                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                            ) {
                                                Box(
                                                    Modifier
                                                        .fillMaxWidth((st.accuracyPercent / 100f).coerceIn(0f, 1f))
                                                        .height(6.dp)
                                                        .clip(CircleShape)
                                                        .background(barColor)
                                                )
                                            }
                                            Text(
                                                "平均耗时 ${formatDuration(st.avgDurationMs)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.outline
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 题目明细
                    item {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("答题明细", style = serifTitle(15.sp, FontWeight.Medium), modifier = Modifier.weight(1f))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(
                                    selected = !wrongOnlyFilter,
                                    onClick = { wrongOnlyFilter = false },
                                    label = { Text("全部(${liveQuestions.size})") }
                                )
                                FilterChip(
                                    selected = wrongOnlyFilter,
                                    onClick = { wrongOnlyFilter = true },
                                    label = { Text("错题(${rep.wrongQuestions.size})") }
                                )
                            }
                        }
                    }

                    itemsIndexed(displayList, key = { _, q -> q.id }) { idx, q ->
                        val isOk = q.correct == true
                        PaperCard(
                            Modifier.fillMaxWidth(),
                            borderColor = when (q.correct) {
                                true -> extra.verdant.copy(alpha = 0.35f)
                                false -> extra.sage.copy(alpha = 0.45f)
                                null -> extra.creamLine
                            }
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    MonoText("#${idx + 1}", size = 12.sp, color = extra.terracottaDeep)
                                    SemanticChip(
                                        when (q.correct) {
                                            true -> "正确"
                                            false -> "错误"
                                            null -> "未答"
                                        },
                                        when (q.correct) {
                                            true -> ChipTone.Verdant
                                            false -> ChipTone.Sage
                                            null -> ChipTone.Neutral
                                        }
                                    )
                                    JsonCodec.decodeStringList(q.knowledgeTagsJson).take(2).forEach { tag ->
                                        SemanticChip(tag, ChipTone.Amber)
                                    }
                                }
                                Latex.LatexText(
                                    text = q.stem,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    "你的作答：${q.userAnswer ?: "未作答"} · 参考答案：${q.answer}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isOk) extra.verdant else extra.sage
                                )
                                if (q.analysis.isNotBlank()) {
                                    Markdown.MarkdownText(
                                        text = q.analysis,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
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

    if (showExportDialog && report != null) {
        ExportPracticeToBankDialog(
            defaultName = report!!.session.title,
            wrongCount = report!!.wrongQuestions.size,
            banks = banks.filter { !it.isGroup },
            onDismiss = { showExportDialog = false },
            onConfirm = { wrongOnly, targetBankId, newName ->
                showExportDialog = false
                vm.exportToBank(sessionId, wrongOnly, targetBankId, newName)
            }
        )
    }

    if (showPdfDialog && report != null) {
        AlertDialog(
            onDismissRequest = { showPdfDialog = false },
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
                    showPdfDialog = false
                    val name = report!!.session.title
                    exportPdfLauncher.launch(com.examhelper.shua.data.pdf.PdfExportNaming.fileName(name, prefix = "AI出题"))
                }) { Text("选择位置并导出") }
            },
            dismissButton = { TextButton(onClick = { showPdfDialog = false }) { Text("取消") } }
        )
    }
}

@Composable
private fun ExportPracticeToBankDialog(
    defaultName: String,
    wrongCount: Int,
    banks: List<QuestionBank>,
    onDismiss: () -> Unit,
    onConfirm: (Boolean, Long?, String?) -> Unit
) {
    val extra = shuaColors
    var wrongOnly by remember { mutableStateOf(wrongCount > 0) }
    var createNew by remember { mutableStateOf(true) }
    var newName by remember { mutableStateOf(defaultName) }
    var selectedBank by remember(banks) { mutableStateOf(banks.firstOrNull()) }
    var menuOpen by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("转存为正式题库", style = serifTitle(18.sp, FontWeight.Medium)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("仅转存错题（$wrongCount 题）", style = MaterialTheme.typography.bodyMedium)
                        Text("关闭则转存本场全部题目", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = wrongOnly,
                        onCheckedChange = { wrongOnly = it },
                        enabled = wrongCount > 0,
                        colors = SwitchDefaults.colors(checkedTrackColor = MaterialTheme.colorScheme.primary)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = createNew, onClick = { createNew = true }, label = { Text("新建题库") })
                    FilterChip(selected = !createNew, onClick = { createNew = false }, enabled = banks.isNotEmpty(), label = { Text("追加到已有题库") })
                }

                if (createNew) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("新题库名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Box {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .border(1.dp, extra.creamLine, RoundedCornerShape(10.dp))
                                .clickable { menuOpen = true }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(selectedBank?.name ?: "选择题库", modifier = Modifier.weight(1f))
                            Text("切换", color = extra.terracotta, style = MaterialTheme.typography.labelMedium)
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            banks.forEach { b ->
                                DropdownMenuItem(
                                    text = { Text(b.name) },
                                    onClick = { selectedBank = b; menuOpen = false }
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(
                        wrongOnly,
                        if (createNew) null else selectedBank?.id,
                        if (createNew) newName else null
                    )
                },
                enabled = if (createNew) newName.isNotBlank() else selectedBank != null
            ) { Text("确认转存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

private fun formatDuration(ms: Long): String {
    val sec = (ms / 1000).coerceAtLeast(0)
    val m = sec / 60
    val s = sec % 60
    return if (m > 0) "${m}分${s}秒" else "${s}秒"
}
