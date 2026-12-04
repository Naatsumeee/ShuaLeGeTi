package com.examhelper.shua.ui.practice

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.examhelper.shua.data.db.Question
import com.examhelper.shua.data.db.QuestionType
import com.examhelper.shua.data.knowledge.PracticeDifficulty
import com.examhelper.shua.data.model.JsonCodec
import com.examhelper.shua.data.model.PdfAnswerPlacement
import com.examhelper.shua.data.pdf.PdfExportNaming
import com.examhelper.shua.ui.sound.Haptics
import com.examhelper.shua.ui.theme.ChipTone
import com.examhelper.shua.ui.theme.CompactTopBar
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

/**
 * AI 智能出题进度与实时预览页：
 * - 居中展示具体进度条、已生成题数与批次数；
 * - 下方实时流式预览已落库的题目（支持展开查看参考答案与解析）；
 * - 生成完成后直接跳进普通题库详情/做题选项页（享用全套正常刷题 UI 与动效）或一键导出 PDF。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiPracticeSessionScreen(
    sessionId: String,
    onBack: () -> Unit,
    onFinished: (String) -> Unit,
    onOpenBank: (Long) -> Unit = {}
) {
    val vm: AiPracticeViewModel = viewModel()
    val context = LocalContext.current
    val extra = shuaColors
    val session by remember(sessionId) { vm.observeSession(sessionId) }.collectAsState(initial = null)
    val bankId = session?.savedBankId
    val liveQuestions by remember(bankId) {
        bankId?.let { vm.observeBankQuestions(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    val message by vm.message.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    var showPdfDialog by remember { mutableStateOf(false) }
    var pdfIncludeAnswers by remember { mutableStateOf(true) }
    var pdfPlacement by remember { mutableStateOf(PdfAnswerPlacement.AFTER_EACH) }

    LaunchedEffect(message) {
        val m = message ?: return@LaunchedEffect
        snackbar.showSnackbar(m)
        vm.consumeMessage()
    }

    val exportPdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        val bid = bankId ?: return@rememberLauncherForActivityResult
        if (uri != null) vm.exportBankToPdf(context, uri, bid, pdfIncludeAnswers, pdfPlacement)
    }

    Box(Modifier.fillMaxSize().safeTopPadding().safeBottomPadding(minBottom = 8.dp)) {
        Column(Modifier.fillMaxSize()) {
            CompactTopBar(
                title = session?.title ?: "AI 定制出题",
                onBack = onBack
            )

            val curSession = session
            if (curSession == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = extra.terracotta)
                }
            } else {
                val targetTotal = curSession.totalCount.coerceAtLeast(1)
                val doneCount = maxOf(curSession.generatedCount, liveQuestions.size)
                val progressFraction = (doneCount.toFloat() / targetTotal).coerceIn(0f, 1f)
                val diffLabel = PracticeDifficulty.entries
                    .firstOrNull { it.name == curSession.difficulty }?.label ?: curSession.difficulty

                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 顶部居中状态与进度卡
                    item(key = "status_card") {
                        PaperCard(Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 22.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                when (curSession.status) {
                                    "GENERATING" -> {
                                        CircularProgressIndicator(
                                            color = extra.terracotta,
                                            modifier = Modifier.size(38.dp),
                                            strokeWidth = 3.5.dp
                                        )
                                        Text(
                                            "AI 正在根据选定知识点命题…",
                                            style = serifTitle(17.sp, FontWeight.Medium),
                                            textAlign = TextAlign.Center
                                        )
                                        MonoText(
                                            "已生成 $doneCount / $targetTotal 题" +
                                                if (curSession.batchTotal > 0) " · 第 ${curSession.batchDone}/${curSession.batchTotal} 批" else "",
                                            size = 13.sp,
                                            color = extra.terracottaDeep
                                        )
                                        if (doneCount > 0 || curSession.batchDone > 0) {
                                            LinearProgressIndicator(
                                                progress = { progressFraction },
                                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                                                color = extra.terracotta,
                                                trackColor = extra.creamLine
                                            )
                                        } else {
                                            LinearProgressIndicator(
                                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                                                color = extra.terracotta,
                                                trackColor = extra.creamLine
                                            )
                                        }
                                        Text(
                                            curSession.progressMessage ?: "难度：$diffLabel · 生成的题目将在下方实时预览",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center
                                        )
                                        TextButton(
                                            onClick = {
                                                Haptics.tap()
                                                vm.cancelGeneration(sessionId)
                                            }
                                        ) {
                                            Text("停止生成", color = extra.sage)
                                        }
                                    }

                                    "IN_PROGRESS", "COMPLETED" -> {
                                        Icon(
                                            Icons.Filled.CheckCircle,
                                            contentDescription = null,
                                            tint = extra.verdant,
                                            modifier = Modifier.size(40.dp)
                                        )
                                        Text(
                                            "出题完成 · 共 ${liveQuestions.size} 题",
                                            style = serifTitle(18.sp, FontWeight.Medium),
                                            textAlign = TextAlign.Center
                                        )
                                        Text(
                                            curSession.progressMessage ?: "已存入「题库 → AI出题 → ${curSession.kbName}」",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center
                                        )
                                        if (bankId != null) {
                                            Button(
                                                onClick = {
                                                    Haptics.tap()
                                                    onOpenBank(bankId)
                                                },
                                                modifier = Modifier.fillMaxWidth(),
                                                shape = RoundedCornerShape(14.dp)
                                            ) {
                                                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text("进入题库开始刷题")
                                            }
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                OutlinedButton(
                                                    onClick = { showPdfDialog = true },
                                                    modifier = Modifier.weight(1f),
                                                    shape = RoundedCornerShape(12.dp)
                                                ) {
                                                    Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(5.dp))
                                                    Text("导出 PDF")
                                                }
                                                OutlinedButton(
                                                    onClick = onBack,
                                                    modifier = Modifier.weight(1f),
                                                    shape = RoundedCornerShape(12.dp)
                                                ) { Text("稍后再刷") }
                                            }
                                        } else {
                                            Button(
                                                onClick = { onFinished(sessionId) },
                                                modifier = Modifier.fillMaxWidth(),
                                                shape = RoundedCornerShape(14.dp)
                                            ) { Text("查看知识点掌握报告") }
                                        }
                                    }

                                    else -> {
                                        Text(
                                            if (curSession.status == "CANCELED") "已停止生成" else "生成失败",
                                            style = serifTitle(17.sp, FontWeight.Medium),
                                            color = extra.sage,
                                            textAlign = TextAlign.Center
                                        )
                                        Text(
                                            curSession.progressMessage ?: curSession.title,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center
                                        )
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            if (bankId != null && liveQuestions.isNotEmpty()) {
                                                Button(
                                                    onClick = { onOpenBank(bankId) },
                                                    modifier = Modifier.weight(1f),
                                                    shape = RoundedCornerShape(12.dp)
                                                ) { Text("刷已生成的 ${liveQuestions.size} 题") }
                                            }
                                            OutlinedButton(
                                                onClick = onBack,
                                                modifier = Modifier.weight(1f),
                                                shape = RoundedCornerShape(12.dp)
                                            ) { Text("返回") }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 实时题目预览区
                    if (liveQuestions.isNotEmpty()) {
                        item(key = "preview_header") {
                            SectionLabel(
                                "实时题目预览",
                                trailing = "已生成 ${liveQuestions.size} 题"
                            )
                        }
                        itemsIndexed(liveQuestions, key = { _, q -> q.id }) { idx, q ->
                            PreviewQuestionCard(index = idx + 1, question = q)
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

    if (showPdfDialog) {
        AlertDialog(
            onDismissRequest = { showPdfDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(22.dp),
            title = { Text("导出 AI 练习 PDF", style = serifTitle(18.sp, FontWeight.Medium)) },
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
                                selected = pdfPlacement == PdfAnswerPlacement.AFTER_EACH,
                                onClick = { pdfPlacement = PdfAnswerPlacement.AFTER_EACH },
                                label = { Text("题后解析") },
                                modifier = Modifier.weight(1f)
                            )
                            FilterChip(
                                selected = pdfPlacement == PdfAnswerPlacement.AT_END,
                                onClick = { pdfPlacement = PdfAnswerPlacement.AT_END },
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
                    val name = session?.title ?: "AI练习"
                    exportPdfLauncher.launch(PdfExportNaming.fileName(name, prefix = "AI出题"))
                }) { Text("选择位置并导出") }
            },
            dismissButton = { TextButton(onClick = { showPdfDialog = false }) { Text("取消") } }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PreviewQuestionCard(index: Int, question: Question) {
    val extra = shuaColors
    var expanded by remember(question.id) { mutableStateOf(false) }
    val options = remember(question.optionsJson) { JsonCodec.decodeOptions(question.optionsJson) }
    val tags = remember(question.knowledgeTagsJson, question.chapter) {
        JsonCodec.decodeStringList(question.knowledgeTagsJson)
            .ifEmpty { listOfNotNull(question.chapter?.takeIf { it.isNotBlank() }) }
    }

    PaperCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = { expanded = !expanded }
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                MonoText("#$index", size = 12.sp, color = extra.terracottaDeep)
                Spacer(Modifier.width(8.dp))
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    SemanticChip(typeLabel(question.type), ChipTone.Brand)
                    tags.take(2).forEach { tag ->
                        SemanticChip(tag, ChipTone.Amber)
                    }
                }
                Icon(
                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "收起解析" else "查看答案",
                    tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(18.dp)
                )
            }

            Latex.LatexText(
                text = question.stem,
                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
                color = MaterialTheme.colorScheme.onSurface
            )

            if (options.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    options.forEach { opt ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MonoText("${opt.key}.", size = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Box(Modifier.weight(1f)) {
                                Latex.LatexText(
                                    text = opt.text,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    allowDisplay = false
                                )
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(extra.terracottaSoft.copy(alpha = 0.35f))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        "参考答案：${question.answer?.ifBlank { "无" } ?: "无"}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = extra.terracottaDeep
                    )
                    if (!question.analysis.isNullOrBlank()) {
                        Markdown.MarkdownText(
                            text = question.analysis,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

private fun typeLabel(type: QuestionType): String = when (type) {
    QuestionType.SINGLE -> "单选"
    QuestionType.MULTIPLE -> "多选"
    QuestionType.JUDGE -> "判断"
    QuestionType.FILL -> "填空"
    QuestionType.SHORT_ANSWER -> "简答"
    QuestionType.TERM -> "名词解释"
}
