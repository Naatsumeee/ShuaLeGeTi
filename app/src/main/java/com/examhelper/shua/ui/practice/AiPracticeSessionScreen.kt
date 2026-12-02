package com.examhelper.shua.ui.practice

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.viewmodel.compose.viewModel
import com.examhelper.shua.data.db.AiPracticeQuestion
import com.examhelper.shua.data.db.KnowledgeNode
import com.examhelper.shua.data.db.QuestionType
import com.examhelper.shua.data.knowledge.PracticeDifficulty
import com.examhelper.shua.data.knowledge.PracticeMode
import com.examhelper.shua.data.model.JsonCodec
import com.examhelper.shua.data.model.QuestionOption
import com.examhelper.shua.ui.sound.Haptics
import com.examhelper.shua.ui.theme.ChipTone
import com.examhelper.shua.ui.theme.CompactTopBar
import com.examhelper.shua.ui.theme.GlassIconButton
import com.examhelper.shua.ui.theme.Latex
import com.examhelper.shua.ui.theme.Markdown
import com.examhelper.shua.ui.theme.MonoText
import com.examhelper.shua.ui.theme.PaperCard
import com.examhelper.shua.ui.theme.SemanticChip
import com.examhelper.shua.ui.theme.safeBottomPadding
import com.examhelper.shua.ui.theme.safeTopPadding
import com.examhelper.shua.ui.theme.serifTitle
import com.examhelper.shua.ui.theme.shuaColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiPracticeSessionScreen(
    sessionId: String,
    onBack: () -> Unit,
    onFinished: (String) -> Unit
) {
    val vm: AiPracticeViewModel = viewModel()
    val extra = shuaColors
    val session by remember(sessionId) { vm.observeSession(sessionId) }.collectAsState(initial = null)
    val questions by remember(sessionId) { vm.observeQuestions(sessionId) }.collectAsState(initial = emptyList())
    val kbNodes by remember(session?.kbId) {
        session?.kbId?.let { vm.observeNodes(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsState(initial = emptyList())

    var currentIndex by remember { mutableIntStateOf(0) }
    var questionEnterMs by remember(currentIndex) { mutableLongStateOf(System.currentTimeMillis()) }
    var showSheet by remember { mutableStateOf(false) }
    var confirmSubmit by remember { mutableStateOf(false) }
    var previewNode by remember { mutableStateOf<KnowledgeNode?>(null) }

    val safeIndex = currentIndex.coerceIn(0, (questions.size - 1).coerceAtLeast(0))
    val currentQ = questions.getOrNull(safeIndex)
    val isExamMode = session?.mode == PracticeMode.EXAM.name

    // 针对多选题与主观题的草稿状态
    var multiSelected by remember(currentQ?.id, currentQ?.userAnswer) {
        mutableStateOf(
            currentQ?.userAnswer?.filter { it in 'A'..'H' }?.map { it.toString() }?.toSet() ?: emptySet()
        )
    }
    var textDraft by remember(currentQ?.id, currentQ?.userAnswer) {
        mutableStateOf(currentQ?.userAnswer.orEmpty())
    }
    var revealedSubjective by remember(currentQ?.id) {
        mutableStateOf(currentQ?.correct != null)
    }

    LaunchedEffect(session?.status) {
        if (session?.status == "COMPLETED") {
            onFinished(sessionId)
        }
    }

    Column(Modifier.fillMaxSize().safeTopPadding().safeBottomPadding(minBottom = 8.dp)) {
        CompactTopBar(
            title = session?.title ?: "AI 练习",
            onBack = onBack
        ) {
            if (questions.isNotEmpty()) {
                MonoText("${safeIndex + 1}/${questions.size}", color = extra.terracottaDeep)
                Spacer(Modifier.width(8.dp))
                GlassIconButton(
                    icon = Icons.Filled.GridView,
                    contentDescription = "答题卡",
                    onClick = { showSheet = true }
                )
            }
        }

        val curSession = session
        when {
            curSession == null -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            curSession.status == "GENERATING" -> {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    PaperCard(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(color = extra.terracotta)
                            Text("AI 正在根据选定知识点命题…", style = serifTitle(17.sp, FontWeight.Medium))
                            Text(
                                "目标 ${curSession.totalCount} 题 · ${PracticeDifficulty.entries.firstOrNull { it.name == curSession.difficulty }?.label ?: curSession.difficulty}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(onClick = {
                                vm.cancelGeneration(sessionId)
                                onBack()
                            }) { Text("取消生成", color = extra.sage) }
                        }
                    }
                }
            }
            questions.isEmpty() -> {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    PaperCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("暂无可用练习题", style = serifTitle(17.sp, FontWeight.Medium))
                            Text(curSession.title, style = MaterialTheme.typography.bodySmall, color = extra.sage)
                            Button(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("返回") }
                        }
                    }
                }
            }
            currentQ != null -> {
                val answered = currentQ.correct != null
                val showAnalysis = answered && !isExamMode
                val options = JsonCodec.decodeOptions(currentQ.optionsJson)
                val nodeById = remember(kbNodes) { kbNodes.associateBy { it.id } }
                val boundNodeIds = JsonCodec.decodeIdList(currentQ.knowledgeNodeIdsJson)
                val tags = JsonCodec.decodeStringList(currentQ.knowledgeTagsJson)

                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 题型 & 难度 & 知识点标签
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SemanticChip(typeLabel(currentQ.type), ChipTone.Brand)
                        val diffLabel = PracticeDifficulty.entries.firstOrNull { it.name == currentQ.difficulty }?.label
                        if (diffLabel != null) SemanticChip(diffLabel, ChipTone.Neutral)
                        if (boundNodeIds.isNotEmpty()) {
                            boundNodeIds.forEach { nid ->
                                val node = nodeById[nid]
                                val label = node?.title ?: tags.firstOrNull() ?: "考点 #$nid"
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(extra.amberSoft)
                                        .clickable(enabled = node != null) { previewNode = node }
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(label, style = MaterialTheme.typography.labelMedium, color = extra.amber)
                                }
                            }
                        } else {
                            tags.forEach { tag -> SemanticChip(tag, ChipTone.Amber) }
                        }
                    }

                    // 题干卡片
                    PaperCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Latex.LatexText(
                                text = currentQ.stem,
                                style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 26.sp),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    // 作答区
                    when (currentQ.type) {
                        QuestionType.SINGLE, QuestionType.JUDGE -> {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                options.forEach { opt ->
                                    val picked = currentQ.userAnswer.equals(opt.key, ignoreCase = true)
                                    val isRightOpt = currentQ.answer.equals(opt.key, ignoreCase = true)
                                    PracticeOptionRow(
                                        option = opt,
                                        selected = picked,
                                        revealed = showAnalysis,
                                        isCorrectOption = isRightOpt,
                                        enabled = !showAnalysis,
                                        onClick = {
                                            val spent = (System.currentTimeMillis() - questionEnterMs).coerceAtLeast(300L)
                                            questionEnterMs = System.currentTimeMillis()
                                            vm.submitAnswer(currentQ, opt.key, spent)
                                            Haptics.tap()
                                        }
                                    )
                                }
                            }
                        }
                        QuestionType.MULTIPLE -> {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                options.forEach { opt ->
                                    val picked = opt.key in multiSelected
                                    val isRightOpt = currentQ.answer.contains(opt.key, ignoreCase = true)
                                    PracticeOptionRow(
                                        option = opt,
                                        selected = picked,
                                        revealed = showAnalysis,
                                        isCorrectOption = isRightOpt,
                                        enabled = !showAnalysis,
                                        onClick = {
                                            Haptics.tap()
                                            multiSelected = if (picked) multiSelected - opt.key else multiSelected + opt.key
                                        }
                                    )
                                }
                                if (!showAnalysis) {
                                    Button(
                                        onClick = {
                                            val ans = multiSelected.sorted().joinToString("")
                                            val spent = (System.currentTimeMillis() - questionEnterMs).coerceAtLeast(300L)
                                            questionEnterMs = System.currentTimeMillis()
                                            vm.submitAnswer(currentQ, ans, spent)
                                        },
                                        enabled = multiSelected.isNotEmpty(),
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp)
                                    ) { Text(if (isExamMode && answered) "更新答案" else "确认提交") }
                                }
                            }
                        }
                        QuestionType.FILL, QuestionType.SHORT_ANSWER, QuestionType.TERM -> {
                            OutlinedTextField(
                                value = textDraft,
                                onValueChange = { textDraft = it },
                                label = { Text("输入你的作答（或先思考后核对）") },
                                minLines = 2,
                                maxLines = 5,
                                readOnly = showAnalysis,
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (!revealedSubjective && !isExamMode) {
                                OutlinedButton(
                                    onClick = { revealedSubjective = true },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                ) { Text("查看参考答案并自评") }
                            } else if (isExamMode && !answered) {
                                Button(
                                    onClick = {
                                        val spent = (System.currentTimeMillis() - questionEnterMs).coerceAtLeast(300L)
                                        questionEnterMs = System.currentTimeMillis()
                                        vm.submitAnswer(currentQ, textDraft, spent)
                                    },
                                    enabled = textDraft.isNotBlank(),
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                ) { Text("保存本题作答") }
                            }

                            if (revealedSubjective && !answered && !isExamMode) {
                                PaperCard(Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("参考答案", style = serifTitle(14.sp, FontWeight.Medium), color = extra.terracottaDeep)
                                        Markdown.MarkdownText(
                                            text = currentQ.answer,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            OutlinedButton(
                                                onClick = {
                                                    val spent = (System.currentTimeMillis() - questionEnterMs).coerceAtLeast(300L)
                                                    vm.submitAnswer(currentQ, textDraft.ifBlank { "未掌握" }, spent, selfCorrect = false)
                                                },
                                                modifier = Modifier.weight(1f),
                                                shape = RoundedCornerShape(12.dp)
                                            ) { Text("未掌握", color = extra.sage) }
                                            Button(
                                                onClick = {
                                                    val spent = (System.currentTimeMillis() - questionEnterMs).coerceAtLeast(300L)
                                                    vm.submitAnswer(currentQ, textDraft.ifBlank { "已掌握" }, spent, selfCorrect = true)
                                                },
                                                modifier = Modifier.weight(1f),
                                                shape = RoundedCornerShape(12.dp),
                                                colors = ButtonDefaults.buttonColors(containerColor = extra.verdant)
                                            ) { Text("已掌握") }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 解析卡
                    if (showAnalysis) {
                        val isOk = currentQ.correct == true
                        PaperCard(
                            Modifier.fillMaxWidth(),
                            borderColor = if (isOk) extra.verdant.copy(alpha = 0.45f) else extra.sage.copy(alpha = 0.45f)
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SemanticChip(
                                        if (isOk) "回答正确" else "回答有误",
                                        if (isOk) ChipTone.Verdant else ChipTone.Sage
                                    )
                                    Text("参考答案：${currentQ.answer}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                }
                                if (currentQ.analysis.isNotBlank()) {
                                    Markdown.MarkdownText(
                                        text = currentQ.analysis,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }

                // 底部翻题 / 交卷控制条
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { if (safeIndex > 0) currentIndex = safeIndex - 1 },
                        enabled = safeIndex > 0,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("上一题") }

                    if (safeIndex < questions.lastIndex) {
                        Button(
                            onClick = { currentIndex = safeIndex + 1 },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) { Text("下一题") }
                    } else {
                        Button(
                            onClick = {
                                val unanswered = questions.count { it.correct == null }
                                if (unanswered > 0) confirmSubmit = true
                                else vm.finishSession(sessionId) { onFinished(sessionId) }
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) { Text("完成并看报告") }
                    }
                }
            }
        }
    }

    if (showSheet) {
        Dialog(onDismissRequest = { showSheet = false }) {
            PaperCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("答题卡", style = serifTitle(18.sp, FontWeight.Medium), modifier = Modifier.weight(1f))
                        TextButton(onClick = { showSheet = false }) { Text("关闭") }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        questions.forEachIndexed { idx, q ->
                            val bg = when {
                                idx == safeIndex -> extra.terracotta
                                isExamMode && q.correct != null -> extra.terracottaSoft
                                !isExamMode && q.correct == true -> extra.verdantSoft
                                !isExamMode && q.correct == false -> extra.sageSoft
                                else -> MaterialTheme.colorScheme.surfaceVariant
                            }
                            val fg = when {
                                idx == safeIndex -> Color.White
                                isExamMode && q.correct != null -> extra.terracottaDeep
                                !isExamMode && q.correct == true -> extra.verdant
                                !isExamMode && q.correct == false -> extra.sage
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            Box(
                                Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(bg)
                                    .clickable {
                                        currentIndex = idx
                                        showSheet = false
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                MonoText("${idx + 1}", size = 13.sp, color = fg)
                            }
                        }
                    }
                    Button(
                        onClick = {
                            showSheet = false
                            val unanswered = questions.count { it.correct == null }
                            if (unanswered > 0) confirmSubmit = true
                            else vm.finishSession(sessionId) { onFinished(sessionId) }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("提前交卷并生成报告") }
                }
            }
        }
    }

    if (confirmSubmit) {
        val unanswered = questions.count { it.correct == null }
        AlertDialog(
            onDismissRequest = { confirmSubmit = false },
            title = { Text("提交本次练习", style = serifTitle(17.sp, FontWeight.Medium)) },
            text = { Text("还有 $unanswered 道题未作答，确认现在交卷并生成知识点掌握报告吗？") },
            confirmButton = {
                Button(onClick = {
                    confirmSubmit = false
                    vm.finishSession(sessionId) { onFinished(sessionId) }
                }) { Text("确认交卷") }
            },
            dismissButton = { TextButton(onClick = { confirmSubmit = false }) { Text("继续作答") } }
        )
    }

    previewNode?.let { node ->
        Dialog(onDismissRequest = { previewNode = null }) {
            PaperCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                Column(
                    Modifier.verticalScroll(rememberScrollState()).padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(node.title, style = serifTitle(16.sp, FontWeight.Medium), modifier = Modifier.weight(1f))
                        Icon(Icons.Filled.Close, contentDescription = "关闭", modifier = Modifier.clickable { previewNode = null })
                    }
                    Markdown.MarkdownText(
                        text = node.contentMarkdown,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun PracticeOptionRow(
    option: QuestionOption,
    selected: Boolean,
    revealed: Boolean,
    isCorrectOption: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val extra = shuaColors
    val borderColor = when {
        revealed && isCorrectOption -> extra.verdant
        revealed && selected && !isCorrectOption -> extra.sage
        selected -> extra.terracotta
        else -> extra.creamLine
    }
    val bgColor = when {
        revealed && isCorrectOption -> extra.verdantSoft
        revealed && selected && !isCorrectOption -> extra.sageSoft
        selected -> extra.terracottaSoft
        else -> MaterialTheme.colorScheme.surface
    }

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(if (selected) borderColor else MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            if (revealed && isCorrectOption) {
                Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(15.dp), tint = Color.White)
            } else if (revealed && selected && !isCorrectOption) {
                Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(15.dp), tint = Color.White)
            } else {
                MonoText(option.key, size = 12.sp, color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f)) {
            Latex.LatexText(
                text = option.text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                allowDisplay = false
            )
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
