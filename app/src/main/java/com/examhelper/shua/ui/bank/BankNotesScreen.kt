package com.examhelper.shua.ui.bank

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.examhelper.shua.ShuaApp
import com.examhelper.shua.data.db.Question
import com.examhelper.shua.data.model.JsonCodec
import com.examhelper.shua.data.model.QuestionNote
import com.examhelper.shua.ui.theme.ChipTone
import com.examhelper.shua.ui.theme.CompactTopBar
import com.examhelper.shua.ui.theme.Latex
import com.examhelper.shua.ui.theme.Markdown
import com.examhelper.shua.ui.theme.PaperCard
import com.examhelper.shua.ui.theme.SectionLabel
import com.examhelper.shua.ui.theme.SemanticChip
import com.examhelper.shua.ui.theme.safeBottomPadding
import com.examhelper.shua.ui.theme.safeTopPadding
import com.examhelper.shua.ui.theme.serifTitle
import com.examhelper.shua.ui.theme.shuaColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class NotedQuestionItem(
    val question: Question,
    val numberInBank: Int,
    val bankName: String?,
    val notes: List<QuestionNote>
)

data class NotedChapterGroup(
    val chapter: String,
    val items: List<NotedQuestionItem>
)

/** 按原题序和章节出现顺序聚合并保留有笔记的题目 */
internal fun groupNotedQuestions(
    questions: List<Question>,
    bankNamesById: Map<Long, String> = emptyMap(),
    includeBankName: Boolean = false
): List<NotedChapterGroup> {
    if (questions.isEmpty()) return emptyList()
    val grouped = linkedMapOf<String, MutableList<NotedQuestionItem>>()
    val orderCounter = mutableMapOf<Long, Int>()
    questions.forEach { q ->
        val seq = (orderCounter[q.bankId] ?: 0) + 1
        orderCounter[q.bankId] = seq
        val notes = JsonCodec.decodeNotes(q.notesJson)
        if (notes.isEmpty()) return@forEach
        val chap = q.chapter?.trim()?.takeIf { it.isNotEmpty() } ?: "未分章"
        grouped.getOrPut(chap) { mutableListOf() }.add(
            NotedQuestionItem(
                question = q,
                numberInBank = seq,
                bankName = if (includeBankName) bankNamesById[q.bankId] else null,
                notes = notes
            )
        )
    }
    return grouped.map { (chap, list) -> NotedChapterGroup(chap, list) }
}

class BankNotesViewModel : ViewModel() {
    data class UiState(
        val loading: Boolean = true,
        val bankName: String = "",
        val isGroup: Boolean = false,
        val chapters: List<NotedChapterGroup> = emptyList(),
        val totalNotes: Int = 0,
        val totalQuestions: Int = 0
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state
    private val bankRepo = ShuaApp.instance.container.bankRepo

    fun load(bankId: Long, allGroup: Boolean) {
        viewModelScope.launch {
            val (name, isGroup, groups) = withContext(Dispatchers.IO) {
                val bank = bankRepo.getBank(bankId) ?: return@withContext Triple("", false, emptyList())
                val questions = if (bank.isGroup) {
                    bankRepo.getQuestionsForCard(bank)
                } else {
                    bankRepo.getQuestions(bankId)
                }
                val bankNames = if (bank.isGroup) {
                    bankRepo.getGroupBanks(bankId).associate { it.id to it.name }
                } else emptyMap()
                val grouped = groupNotedQuestions(
                    questions = questions,
                    bankNamesById = bankNames,
                    includeBankName = bank.isGroup || allGroup
                )
                Triple(bank.name, bank.isGroup, grouped)
            }
            val totalQ = groups.sumOf { it.items.size }
            val totalN = groups.sumOf { g -> g.items.sumOf { it.notes.size } }
            _state.value = UiState(
                loading = false,
                bankName = name,
                isGroup = isGroup,
                chapters = groups,
                totalNotes = totalN,
                totalQuestions = totalQ
            )
        }
    }

    fun addNote(bankId: Long, allGroup: Boolean, q: Question, content: String) {
        val text = content.trim()
        if (text.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val next = JsonCodec.decodeNotes(q.notesJson) + QuestionNote(content = text)
            bankRepo.updateQuestion(q.copy(notesJson = JsonCodec.encodeNotes(next)))
            load(bankId, allGroup)
        }
    }

    fun updateNote(bankId: Long, allGroup: Boolean, q: Question, noteId: String, content: String) {
        val text = content.trim()
        if (text.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val next = JsonCodec.decodeNotes(q.notesJson).map {
                if (it.id == noteId) it.copy(content = text) else it
            }
            bankRepo.updateQuestion(q.copy(notesJson = JsonCodec.encodeNotes(next)))
            load(bankId, allGroup)
        }
    }

    fun deleteNote(bankId: Long, allGroup: Boolean, q: Question, noteId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val next = JsonCodec.decodeNotes(q.notesJson).filterNot { it.id == noteId }
            bankRepo.updateQuestion(q.copy(notesJson = JsonCodec.encodeNotes(next)))
            load(bankId, allGroup)
        }
    }
}

@Composable
fun BankNotesScreen(
    bankId: Long,
    allGroup: Boolean = false,
    onBack: () -> Unit,
    onOpenQuestion: (Long) -> Unit
) {
    val vm: BankNotesViewModel = viewModel()
    val state by vm.state.collectAsState()
    val extra = shuaColors
    val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }

    var editingTarget by remember { mutableStateOf<Pair<Question, QuestionNote?>?>(null) }

    LaunchedEffect(bankId, allGroup) {
        vm.load(bankId, allGroup)
    }

    Column(Modifier.fillMaxSize().safeTopPadding().safeBottomPadding(minBottom = 6.dp)) {
        CompactTopBar(
            title = if (state.bankName.isNotBlank()) "${state.bankName} · 笔记" else "题目笔记",
            onBack = onBack
        )

        if (state.loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        } else if (state.chapters.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        Icons.Filled.EditNote,
                        contentDescription = null,
                        modifier = Modifier.size(44.dp),
                        tint = extra.inkFaint
                    )
                    Text(
                        "还没有题目笔记",
                        style = serifTitle(17.sp, FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        "在刷题页点击右上角笔记图标即可随时记录，笔记会按章节与题序汇总在此",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Text(
                        "共 ${state.totalQuestions} 道题 · ${state.totalNotes} 条笔记",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
                state.chapters.forEach { group ->
                    item(key = "chap_${group.chapter}") {
                        SectionLabel(group.chapter, trailing = "${group.items.size} 题")
                    }
                    items(group.items, key = { it.question.id }) { item ->
                        val q = item.question
                        PaperCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                            Column(
                                Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    SemanticChip("第 ${item.numberInBank} 题", ChipTone.Brand)
                                    SemanticChip(typeLabel(q.type), ChipTone.Neutral)
                                    item.bankName?.let {
                                        SemanticChip(it.take(8), ChipTone.Verdant)
                                    }
                                    Spacer(Modifier.weight(1f))
                                    Text(
                                        "查看原题",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = extra.terracotta,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .clickable { onOpenQuestion(q.id) }
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                                Latex.LatexText(
                                    text = q.stem,
                                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 3,
                                    allowDisplay = false
                                )
                                item.notes.forEach { note ->
                                    Column(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                fmt.format(Date(note.createdAt)),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = extra.inkFaint,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Text(
                                                "编辑",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = extra.terracotta,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .clickable { editingTarget = q to note }
                                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text(
                                                "删除",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = extra.sage,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .clickable { vm.deleteNote(bankId, allGroup, q, note.id) }
                                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        Markdown.MarkdownText(
                                            text = note.content,
                                            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            tight = true
                                        )
                                    }
                                }
                                TextButton(
                                    onClick = { editingTarget = q to null },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Icon(Icons.Filled.Add, null, modifier = Modifier.size(15.dp), tint = extra.terracotta)
                                    Spacer(Modifier.width(4.dp))
                                    Text("添加笔记", style = MaterialTheme.typography.labelSmall, color = extra.terracotta)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    editingTarget?.let { (q, note) ->
        var text by remember(q.id, note?.id) { mutableStateOf(note?.content.orEmpty()) }
        AlertDialog(
            onDismissRequest = { editingTarget = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(if (note == null) "添加笔记" else "编辑笔记", style = serifTitle(17.sp, FontWeight.Medium)) },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("输入笔记内容（支持 Markdown）") },
                    minLines = 3,
                    maxLines = 8,
                    shape = RoundedCornerShape(12.dp)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (note == null) vm.addNote(bankId, allGroup, q, text)
                        else vm.updateNote(bankId, allGroup, q, note.id, text)
                        editingTarget = null
                    },
                    enabled = text.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = extra.terracotta)
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { editingTarget = null }) { Text("取消") }
            }
        )
    }
}
