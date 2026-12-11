package com.examhelper.shua.ui.bank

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import com.examhelper.shua.ShuaApp
import com.examhelper.shua.data.settings.AppSettings
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.examhelper.shua.data.db.StudyMode
import com.examhelper.shua.ui.theme.CompactTopBar
import com.examhelper.shua.ui.theme.GlassSurface
import com.examhelper.shua.ui.theme.MonoText
import com.examhelper.shua.ui.theme.PaperCard
import com.examhelper.shua.ui.theme.SectionLabel
import com.examhelper.shua.ui.theme.SemanticChip
import com.examhelper.shua.ui.theme.ChipTone
import com.examhelper.shua.ui.theme.serifTitle
import com.examhelper.shua.ui.theme.safeBottomPadding
import com.examhelper.shua.ui.theme.safeTopPadding
import com.examhelper.shua.ui.theme.shuaColors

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
    onOpenAiReport: (Long) -> Unit = {},
    onOpenGroupChild: (Long) -> Unit = {},
    onOpenGroupAll: () -> Unit = {}
) {
    val vm: BankDetailViewModel = viewModel()
    var bank by remember { mutableStateOf<com.examhelper.shua.data.db.QuestionBank?>(null) }
    var totalQuestions by remember { mutableStateOf(0) }
    var noAnswer by remember { mutableStateOf(0) }
    var noAnalysis by remember { mutableStateOf(0) }
    val context = LocalContext.current
    var pendingIncludeAi by remember { mutableStateOf(true) }
    var showExportDialog by remember { mutableStateOf(false) }
    var showPdfExportDialog by remember { mutableStateOf(false) }
    var pdfIncludeAnswers by remember { mutableStateOf(true) }
    var pdfPlacement by remember { mutableStateOf(com.examhelper.shua.data.model.PdfAnswerPlacement.AFTER_EACH) }
    var exportStats by remember { mutableStateOf<BankDetailViewModel.ExportStats?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var groupChildren by remember { mutableStateOf<List<com.examhelper.shua.data.db.QuestionBank>>(emptyList()) }
    val exportMsg by vm.exportMessage.collectAsState()
    val pdfExporting by vm.pdfExporting.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val settings by remember { ShuaApp.instance.container.settings.settings }
        .collectAsState(initial = AppSettings())
    val extra = shuaColors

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
        val loaded = vm.loadBank(bankId)
        bank = loaded
        groupChildren = if (loaded?.isGroup == true) vm.groupBanks(bankId) else emptyList()
        totalQuestions = loaded?.let { vm.cardCount(it) } ?: 0
        noAnswer = vm.countNoAnswer(bankId)
        noAnalysis = vm.countNoAnalysis(bankId)
    }

    Box(Modifier.fillMaxSize().safeTopPadding().safeBottomPadding(minBottom = 6.dp)) {
    Column(Modifier.fillMaxSize()) {
        CompactTopBar(title = if (allGroup) "全题库组" else bank?.name ?: "题库", onBack = onBack)

        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            bank?.let { b ->
                if (b.isGroup && !allGroup) {
                    item { SectionLabel("全题库组", trailing = "1 个题库") }
                    item {
                        PaperCard(Modifier.fillMaxWidth()) {
                            ModeRow(
                                "全题库组",
                                "题库组共 $totalQuestions 道题 · 进入聚合题库",
                                StudyMode.SEQUENTIAL
                            ) { onOpenGroupAll() }
                        }
                    }
                    item { SectionLabel("题库组", trailing = "${groupChildren.size} 个题库") }
                    item {
                        PaperCard(Modifier.fillMaxWidth()) {
                            Column {
                                groupChildren.forEachIndexed { i, child ->
                                    if (i > 0) Divider()
                                    ModeRow(
                                        child.name,
                                        "${child.questionCount} 题 · 点击进入该题库",
                                        StudyMode.SEQUENTIAL
                                    ) { onOpenGroupChild(child.id) }
                                }
                            }
                        }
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
                            if (!b.isGroup && b.aiCategory == null) {
                                ActionRow(
                                    title = "提炼为知识库 · 神经图谱 / AI 出题",
                                    subtitle = "按自定义风格提炼树状知识点与关联图谱，并针对薄弱点出题",
                                    onClick = { onOpenKnowledge(bankId) }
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
private fun Divider() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp)
            .height(1.dp)
            .background(shuaColors.creamLine)
    )
}
