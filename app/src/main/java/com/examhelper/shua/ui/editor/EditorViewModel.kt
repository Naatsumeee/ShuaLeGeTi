package com.examhelper.shua.ui.editor

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.examhelper.shua.ShuaApp
import com.examhelper.shua.data.db.Question
import com.examhelper.shua.data.db.QuestionType
import com.examhelper.shua.data.model.JsonCodec
import com.examhelper.shua.data.model.ParsedQuestion
import com.examhelper.shua.data.model.QuestionOption
import com.examhelper.shua.data.parse.OptionNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ChapterBlock(
    val blockIndex: Int,
    val chapter: String?,
    val startIndex: Int,
    val endIndexInclusive: Int,
    val questions: List<Question>
) {
    val pageRange: IntRange?
        get() = questions.mapNotNull { it.sourcePage }.takeIf { it.isNotEmpty() }
            ?.let { it.min()..it.max() }
}

internal fun normalizeChapterLabel(raw: String?): String? =
    raw?.trim()?.takeIf { it.isNotEmpty() }

internal fun buildChapterBlocks(questions: List<Question>): List<ChapterBlock> {
    if (questions.isEmpty()) return emptyList()
    val blocks = mutableListOf<ChapterBlock>()
    var start = 0
    while (start < questions.size) {
        val chap = normalizeChapterLabel(questions[start].chapter)
        var end = start
        while (end + 1 < questions.size && normalizeChapterLabel(questions[end + 1].chapter) == chap) {
            end++
        }
        blocks += ChapterBlock(
            blockIndex = blocks.size,
            chapter = chap,
            startIndex = start,
            endIndexInclusive = end,
            questions = questions.subList(start, end + 1)
        )
        start = end + 1
    }
    return blocks
}

internal fun computeInsertChapterBreakRange(
    questions: List<Question>,
    atQuestionIndex: Int
): IntRange? {
    if (atQuestionIndex !in questions.indices) return null
    val base = normalizeChapterLabel(questions[atQuestionIndex].chapter)
    var end = atQuestionIndex
    while (end + 1 < questions.size && normalizeChapterLabel(questions[end + 1].chapter) == base) {
        end++
    }
    return atQuestionIndex..end
}

internal fun computeRemoveChapterBreakPlan(
    questions: List<Question>,
    blockStartIndex: Int
): Pair<String?, IntRange>? {
    if (blockStartIndex !in questions.indices) return null
    val base = normalizeChapterLabel(questions[blockStartIndex].chapter)
    var end = blockStartIndex
    while (end + 1 < questions.size && normalizeChapterLabel(questions[end + 1].chapter) == base) {
        end++
    }
    val targetChapter = if (blockStartIndex > 0) {
        normalizeChapterLabel(questions[blockStartIndex - 1].chapter)
    } else {
        null
    }
    return targetChapter to (blockStartIndex..end)
}

internal fun computeMoveQuestionsAfterBlock(
    questions: List<Question>,
    selectedIds: Set<Long>,
    targetBlockIndex: Int?,
    renameToTarget: Boolean
): List<Question> {
    if (questions.isEmpty() || selectedIds.isEmpty()) return questions
    val blocks = buildChapterBlocks(questions)
    val selected = questions.filter { it.id in selectedIds }
    if (selected.isEmpty()) return questions
    val targetBlock = targetBlockIndex?.let { blocks.getOrNull(it) }
    val moved = if (renameToTarget && targetBlock != null) {
        selected.map { it.copy(chapter = targetBlock.chapter) }
    } else {
        selected
    }
    val remaining = questions.filterNot { it.id in selectedIds }
    if (targetBlock == null) return moved + remaining
    val insertAnchorId = targetBlock.questions.lastOrNull { it.id !in selectedIds }?.id
        ?: questions.take(targetBlock.startIndex).lastOrNull { it.id !in selectedIds }?.id
        ?: return moved + remaining
    val pos = remaining.indexOfFirst { it.id == insertAnchorId }
    return remaining.toMutableList().apply { addAll(pos + 1, moved) }
}

internal fun computeDragReorderQuestion(
    questions: List<Question>,
    fromIndex: Int,
    toIndex: Int
): List<Question> {
    if (fromIndex !in questions.indices || toIndex !in questions.indices || fromIndex == toIndex) {
        return questions
    }
    val list = questions.toMutableList()
    val moved = list.removeAt(fromIndex)
    list.add(toIndex, moved)
    val newChapter = when {
        toIndex > 0 -> normalizeChapterLabel(list[toIndex - 1].chapter)
        list.size > 1 -> normalizeChapterLabel(list[1].chapter)
        else -> normalizeChapterLabel(moved.chapter)
    }
    list[toIndex] = moved.copy(chapter = newChapter)
    return list
}

class EditorViewModel(
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    val bankId: Long = savedStateHandle.get<String>("bankId")?.toLongOrNull() ?: -1L

    data class InsertAnchor(val insertIndex: Int, val chapter: String?)

    data class UiState(
        val loading: Boolean = true,
        val busy: Boolean = false,
        val bankName: String = "",
        val questions: List<Question> = emptyList(),
        val chapterBlocks: List<ChapterBlock> = emptyList(),
        val editing: Question? = null,
        val addingAt: InsertAnchor? = null,
        val showBatchDialog: Boolean = false,
        val insertBreakAtIndex: Int? = null,
        val renamingBlock: ChapterBlock? = null,
        val removingBlock: ChapterBlock? = null,
        val multiSelectMode: Boolean = false,
        val selectedIds: Set<Long> = emptySet(),
        val showMoveDialog: Boolean = false,
        val showMultiRenameDialog: Boolean = false,
        val showMultiDeleteDialog: Boolean = false,
        val toast: String? = null
    ) {
        val chapterSummary: List<Pair<String, Int>>
            get() {
                val counts = linkedMapOf<String, Int>()
                questions.forEach { q ->
                    val name = normalizeChapterLabel(q.chapter) ?: "未分章"
                    counts[name] = (counts[name] ?: 0) + 1
                }
                return counts.entries.map { it.key to it.value }
            }
        val pageRange: IntRange?
            get() = questions.mapNotNull { it.sourcePage }.takeIf { it.isNotEmpty() }
                ?.let { it.min()..it.max() }
    }

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state

    private val container = ShuaApp.instance.container
    private val bankRepo = container.bankRepo

    init {
        reload()
    }

    fun reload() {
        viewModelScope.launch {
            val bank = bankRepo.getBank(bankId)
            val questions = bankRepo.getQuestions(bankId)
            _state.value = _state.value.copy(
                loading = false,
                busy = false,
                bankName = bank?.name.orEmpty(),
                questions = questions,
                chapterBlocks = buildChapterBlocks(questions)
            )
        }
    }

    fun openBatchDialog() {
        _state.value = _state.value.copy(showBatchDialog = true)
    }

    fun closeBatchDialog() {
        _state.value = _state.value.copy(showBatchDialog = false)
    }

    /** 按题号范围批量分章（1-based，闭区间） */
    fun assignByIndex(fromQ: Int, toQ: Int, chapterName: String) {
        val normalized = normalizeChapterLabel(chapterName) ?: return
        val qs = _state.value.questions
        if (qs.isEmpty() || _state.value.busy) return
        val from = fromQ.coerceIn(1, qs.size)
        val to = toQ.coerceIn(from, qs.size)
        val ids = qs.subList(from - 1, to).map { it.id }
        _state.value = _state.value.copy(busy = true)
        viewModelScope.launch(Dispatchers.IO) {
            bankRepo.updateQuestionsChapter(bankId, ids, normalized)
            withContext(Dispatchers.Main) {
                _state.value = _state.value.copy(
                    showBatchDialog = false,
                    toast = "已将第 $from-$to 题划分为「$normalized」(${ids.size} 题)"
                )
                reload()
            }
        }
    }

    /** 按页码范围批量分章 */
    fun assignByPage(fromPage: Int, toPage: Int, chapterName: String) {
        val normalized = normalizeChapterLabel(chapterName) ?: return
        if (_state.value.busy) return
        val qs = _state.value.questions
        val lo = minOf(fromPage, toPage)
        val hi = maxOf(fromPage, toPage)
        val hit = qs.filter { it.sourcePage != null && it.sourcePage in lo..hi }
        if (hit.isEmpty()) {
            _state.value = _state.value.copy(toast = "该页码范围内没有题目")
            return
        }
        _state.value = _state.value.copy(busy = true)
        viewModelScope.launch(Dispatchers.IO) {
            bankRepo.updateQuestionsChapter(bankId, hit.map { it.id }, normalized)
            withContext(Dispatchers.Main) {
                _state.value = _state.value.copy(
                    showBatchDialog = false,
                    toast = "已把第 $lo-$hi 页的 ${hit.size} 题划分为「$normalized」"
                )
                reload()
            }
        }
    }

    fun openInsertBreak(atQuestionIndex: Int) {
        _state.value = _state.value.copy(insertBreakAtIndex = atQuestionIndex)
    }

    fun closeInsertBreak() {
        _state.value = _state.value.copy(insertBreakAtIndex = null)
    }

    /** 在任意两道题之间新建分章标记，作用到当前分章块的末尾（下一个分章边界前） */
    fun confirmInsertBreak(atQuestionIndex: Int, chapterName: String) {
        val normalized = normalizeChapterLabel(chapterName) ?: return
        val qs = _state.value.questions
        if (_state.value.busy) return
        val range = computeInsertChapterBreakRange(qs, atQuestionIndex) ?: return
        val currentChap = normalizeChapterLabel(qs[atQuestionIndex].chapter)
        if (currentChap == normalized) {
            _state.value = _state.value.copy(insertBreakAtIndex = null, toast = "该区间已属于「$normalized」")
            return
        }
        val ids = qs.subList(range.first, range.last + 1).map { it.id }
        _state.value = _state.value.copy(busy = true)
        viewModelScope.launch(Dispatchers.IO) {
            bankRepo.updateQuestionsChapter(bankId, ids, normalized)
            withContext(Dispatchers.Main) {
                _state.value = _state.value.copy(
                    insertBreakAtIndex = null,
                    toast = "已从第 ${range.first + 1} 题新建分章「$normalized」(${ids.size} 题)"
                )
                reload()
            }
        }
    }

    fun openRenameBlock(block: ChapterBlock) {
        _state.value = _state.value.copy(renamingBlock = block)
    }

    fun closeRenameBlock() {
        _state.value = _state.value.copy(renamingBlock = null)
    }

    fun confirmRenameBlock(block: ChapterBlock, newName: String) {
        val normalized = normalizeChapterLabel(newName)
        if (_state.value.busy) return
        val ids = block.questions.map { it.id }
        if (ids.isEmpty()) return
        _state.value = _state.value.copy(busy = true)
        viewModelScope.launch(Dispatchers.IO) {
            bankRepo.updateQuestionsChapter(bankId, ids, normalized)
            withContext(Dispatchers.Main) {
                _state.value = _state.value.copy(
                    renamingBlock = null,
                    toast = if (normalized != null) "已将该段 ${ids.size} 题设为「$normalized」"
                    else "已将该段 ${ids.size} 题设为未分章"
                )
                reload()
            }
        }
    }

    fun openRemoveBreak(block: ChapterBlock) {
        _state.value = _state.value.copy(removingBlock = block)
    }

    fun closeRemoveBreak() {
        _state.value = _state.value.copy(removingBlock = null)
    }

    /** 删除分章标记：将该分章块合并回上一章（首块删除则设为未分章） */
    fun confirmRemoveBreak(block: ChapterBlock) {
        val qs = _state.value.questions
        if (_state.value.busy) return
        val plan = computeRemoveChapterBreakPlan(qs, block.startIndex) ?: return
        val (targetChapter, range) = plan
        val ids = qs.subList(range.first, range.last + 1).map { it.id }
        _state.value = _state.value.copy(busy = true)
        viewModelScope.launch(Dispatchers.IO) {
            bankRepo.updateQuestionsChapter(bankId, ids, targetChapter)
            withContext(Dispatchers.Main) {
                _state.value = _state.value.copy(
                    removingBlock = null,
                    toast = if (targetChapter != null) {
                        "已删除分章并合并至「$targetChapter」"
                    } else {
                        "已取消分章标记"
                    }
                )
                reload()
            }
        }
    }

    fun clearToast() {
        _state.value = _state.value.copy(toast = null)
    }

    fun toggleMultiSelect() {
        val next = !_state.value.multiSelectMode
        _state.value = _state.value.copy(
            multiSelectMode = next,
            selectedIds = if (next) _state.value.selectedIds else emptySet(),
            showMoveDialog = false,
            showMultiRenameDialog = false,
            showMultiDeleteDialog = false
        )
    }

    fun clearSelection() {
        _state.value = _state.value.copy(selectedIds = emptySet())
    }

    fun toggleSelectQuestion(questionId: Long) {
        val cur = _state.value.selectedIds
        _state.value = _state.value.copy(
            selectedIds = if (questionId in cur) cur - questionId else cur + questionId
        )
    }

    fun toggleSelectBlock(block: ChapterBlock) {
        val blockIds = block.questions.map { it.id }.toSet()
        if (blockIds.isEmpty()) return
        val cur = _state.value.selectedIds
        val allSelected = blockIds.all { it in cur }
        _state.value = _state.value.copy(
            selectedIds = if (allSelected) cur - blockIds else cur + blockIds
        )
    }

    fun openMoveDialog() {
        if (_state.value.selectedIds.isEmpty()) return
        _state.value = _state.value.copy(showMoveDialog = true)
    }

    fun closeMoveDialog() {
        _state.value = _state.value.copy(showMoveDialog = false)
    }

    fun confirmMoveAfterBlock(targetBlockIndex: Int?, renameToTarget: Boolean) {
        val s = _state.value
        if (s.busy || s.selectedIds.isEmpty()) return
        val reordered = computeMoveQuestionsAfterBlock(s.questions, s.selectedIds, targetBlockIndex, renameToTarget)
        val targetBlock = targetBlockIndex?.let { s.chapterBlocks.getOrNull(it) }
        val targetLabel = if (targetBlock == null) "题库最前" else "「${targetBlock.chapter ?: "未分章"}」后"
        _state.value = s.copy(busy = true, showMoveDialog = false)
        viewModelScope.launch(Dispatchers.IO) {
            bankRepo.reorderQuestions(bankId, reordered.map { it.id to it.chapter })
            withContext(Dispatchers.Main) {
                _state.value = _state.value.copy(
                    multiSelectMode = false,
                    selectedIds = emptySet(),
                    toast = "已将 ${s.selectedIds.size} 题移至$targetLabel"
                )
                reload()
            }
        }
    }

    fun openMultiRenameDialog() {
        if (_state.value.selectedIds.isEmpty()) return
        _state.value = _state.value.copy(showMultiRenameDialog = true)
    }

    fun closeMultiRenameDialog() {
        _state.value = _state.value.copy(showMultiRenameDialog = false)
    }

    fun openMultiDeleteDialog() {
        if (_state.value.selectedIds.isEmpty()) return
        _state.value = _state.value.copy(showMultiDeleteDialog = true)
    }

    fun closeMultiDeleteDialog() {
        _state.value = _state.value.copy(showMultiDeleteDialog = false)
    }

    fun confirmMultiDelete() {
        val s = _state.value
        if (s.busy || s.selectedIds.isEmpty()) return
        val ids = s.selectedIds.toList()
        _state.value = s.copy(busy = true, showMultiDeleteDialog = false)
        viewModelScope.launch(Dispatchers.IO) {
            val deleted = bankRepo.deleteQuestions(bankId, ids)
            withContext(Dispatchers.Main) {
                _state.value = _state.value.copy(
                    multiSelectMode = false,
                    selectedIds = emptySet(),
                    toast = if (deleted > 0) "已删除 $deleted 道题目" else "删除失败"
                )
                reload()
            }
        }
    }

    fun confirmMultiRename(newName: String) {
        val s = _state.value
        if (s.busy || s.selectedIds.isEmpty()) return
        val normalized = normalizeChapterLabel(newName)
        val ids = s.selectedIds.toList()
        _state.value = s.copy(busy = true, showMultiRenameDialog = false)
        viewModelScope.launch(Dispatchers.IO) {
            bankRepo.updateQuestionsChapter(bankId, ids, normalized)
            withContext(Dispatchers.Main) {
                _state.value = _state.value.copy(
                    multiSelectMode = false,
                    selectedIds = emptySet(),
                    toast = if (normalized != null) "已将 ${ids.size} 题设为「$normalized」"
                    else "已将 ${ids.size} 题设为未分章"
                )
                reload()
            }
        }
    }

    fun commitDragReorder(reordered: List<Question>) {
        if (_state.value.busy || reordered.isEmpty()) return
        _state.value = _state.value.copy(
            questions = reordered,
            chapterBlocks = buildChapterBlocks(reordered)
        )
        viewModelScope.launch(Dispatchers.IO) {
            bankRepo.reorderQuestions(bankId, reordered.map { it.id to it.chapter })
        }
    }

    fun openEdit(questionId: Long) {
        _state.value = _state.value.copy(editing = _state.value.questions.firstOrNull { it.id == questionId })
    }

    fun closeEdit() {
        _state.value = _state.value.copy(editing = null)
    }

    fun openAddQuestion(insertIndex: Int, chapter: String?) {
        _state.value = _state.value.copy(
            addingAt = InsertAnchor(insertIndex, normalizeChapterLabel(chapter))
        )
    }

    fun closeAddQuestion() {
        _state.value = _state.value.copy(addingAt = null)
    }

    fun createQuestion(
        type: QuestionType,
        subtype: String?,
        stem: String,
        options: List<QuestionOption>,
        answer: String?,
        analysis: String?,
        images: List<String> = emptyList(),
        removedFromSources: Map<Long, Set<String>> = emptyMap()
    ) {
        val anchor = _state.value.addingAt ?: return
        val cleanStem = stem.trim()
        if (cleanStem.isBlank()) return
        val cleanOpts = options.filter { it.text.isNotBlank() }
        val (normOpts, normAns) = OptionNormalizer.normalize(cleanOpts, answer?.trim()?.takeIf { it.isNotBlank() })
        val pq = ParsedQuestion(
            chapter = anchor.chapter,
            type = type,
            subtype = subtype?.takeIf { it.isNotBlank() },
            stem = cleanStem,
            options = normOpts.toMutableList(),
            answer = normAns,
            analysis = analysis?.trim()?.takeIf { it.isNotBlank() },
            preserveChapter = true,
            images = images.toMutableList()
        )
        viewModelScope.launch(Dispatchers.IO) {
            bankRepo.insertQuestionsAt(bankId, anchor.insertIndex, anchor.chapter, listOf(pq))
            if (removedFromSources.isNotEmpty()) {
                removedFromSources.forEach { (sourceId, names) ->
                    if (names.isEmpty()) return@forEach
                    val src = bankRepo.getQuestionsByIds(listOf(sourceId)).firstOrNull() ?: return@forEach
                    val remaining = JsonCodec.decodeImages(src.imagesJson).filterNot { it in names }
                    bankRepo.updateQuestion(src.copy(imagesJson = JsonCodec.encodeImages(remaining)))
                }
            }
            withContext(Dispatchers.Main) {
                _state.value = _state.value.copy(addingAt = null, toast = "题目已添加")
                reload()
            }
        }
    }

    fun deleteEditingQuestion() {
        val q = _state.value.editing ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val ok = bankRepo.deleteQuestion(bankId, q.id)
            withContext(Dispatchers.Main) {
                _state.value = _state.value.copy(
                    editing = null,
                    toast = if (ok) "题目已删除" else "删除失败"
                )
                reload()
            }
        }
    }

    fun saveQuestion(
        chapter: String?, type: QuestionType, subtype: String?, stem: String,
        options: List<QuestionOption>, answer: String?, analysis: String?,
        images: List<String> = emptyList(),
        removedFromSources: Map<Long, Set<String>> = emptyMap()
    ) {
        val q = _state.value.editing ?: return
        viewModelScope.launch(Dispatchers.IO) {
            bankRepo.saveQuestionWithImageTransfers(
                updated = q.copy(
                    chapter = chapter?.trim()?.takeIf { it.isNotBlank() },
                    type = type,
                    subtype = subtype,
                    stem = stem.trim(),
                    optionsJson = options.filter { it.text.isNotBlank() }.takeIf { it.isNotEmpty() }
                        ?.let(JsonCodec::encodeOptions),
                    answer = answer?.trim()?.takeIf { it.isNotBlank() },
                    analysis = analysis?.trim()?.takeIf { it.isNotBlank() },
                    imagesJson = JsonCodec.encodeImages(images)
                ),
                removedFromSources = removedFromSources
            )
            withContext(Dispatchers.Main) {
                _state.value = _state.value.copy(editing = null, toast = "题目已保存")
                reload()
            }
        }
    }
}
