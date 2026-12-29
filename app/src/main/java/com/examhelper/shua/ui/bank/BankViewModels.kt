package com.examhelper.shua.ui.bank

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.examhelper.shua.ShuaApp
import com.examhelper.shua.data.db.QuestionBank
import com.examhelper.shua.data.model.ParsedQuestion
import com.examhelper.shua.data.model.toParsedQuestion
import com.examhelper.shua.data.parse.TextQuestionParser
import com.examhelper.shua.data.repo.BankRepository
import com.examhelper.shua.data.repo.StudyRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb

class BankListViewModel @JvmOverloads constructor(
    private val bankRepo: BankRepository = ShuaApp.instance.container.bankRepo
) : ViewModel() {
    val banks: StateFlow<List<QuestionBank>> = bankRepo.observeBanks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** 导入任务横幅（进行中/待确认） */
    val jobs: StateFlow<List<com.examhelper.shua.data.db.ImportJob>> =
        ShuaApp.instance.container.database.importJobDao().observeAll()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun deleteBank(bankId: Long) {
        viewModelScope.launch { bankRepo.deleteBank(bankId) }
    }

    /** 长按菜单：置顶 / 取消置顶 */
    fun setPinned(bankId: Long, pinned: Boolean) {
        viewModelScope.launch {
            ShuaApp.instance.container.database.bankDao()
                .setPinned(bankId, pinned)
        }
    }

    /** 长按菜单：重命名题库 */
    fun renameBank(bankId: Long, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            ShuaApp.instance.container.database.bankDao()
                .rename(bankId, trimmed, System.currentTimeMillis())
        }
    }

    /** 首页右键/AI 文件夹菜单：显示或隐藏在主页 */
    fun setShowOnHome(bankId: Long, showOnHome: Boolean) {
        viewModelScope.launch {
            ShuaApp.instance.container.database.bankDao()
                .setShowOnHome(bankId, showOnHome, System.currentTimeMillis())
        }
    }

    /** 长按菜单：归档 / 取消归档 */
    fun setArchived(bankId: Long, archived: Boolean) {
        viewModelScope.launch {
            ShuaApp.instance.container.database.bankDao()
                .setArchived(bankId, archived)
        }
    }

    fun renameAndNote(bankId: Long, name: String, note: String?, color: Long?) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val dao = ShuaApp.instance.container.database.bankDao()
            dao.rename(bankId, trimmed, System.currentTimeMillis())
            dao.setNote(bankId, note?.trim()?.takeIf { it.isNotBlank() }, System.currentTimeMillis())
            dao.setAccentColor(bankId, color, System.currentTimeMillis())
        }
    }

    fun moveBank(bankId: Long, targetIndex: Int, visibleIds: List<Long>) {
        viewModelScope.launch {
            val dao = ShuaApp.instance.container.database.bankDao()
            val ordered = visibleIds.toMutableList().apply {
                remove(bankId)
                add(targetIndex.coerceIn(0, size), bankId)
            }
            dao.setSortOrders(ordered)
        }
    }

    fun reorderBanks(orderedIds: List<Long>) {
        viewModelScope.launch {
            ShuaApp.instance.container.database.bankDao()
                .setSortOrders(orderedIds)
        }
    }

    fun createGroup(name: String, note: String?, color: Long?, ids: List<Long>, onDone: (Long) -> Unit) {
        viewModelScope.launch {
            val id = bankRepo.createGroup(name, note, color, ids)
            onDone(id)
        }
    }

    fun updateGroup(groupId: Long, name: String, note: String?, color: Long?, memberIds: List<Long>) {
        viewModelScope.launch {
            bankRepo.updateGroupMembership(groupId, name, note, color, memberIds)
        }
    }

    fun merge(name: String, note: String?, color: Long?, ids: List<Long>, onDone: (Long) -> Unit) {
        viewModelScope.launch {
            val id = bankRepo.mergeBanks(name, note, color, ids)
            onDone(id)
        }
    }

    fun undoMerge(bankId: Long) {
        viewModelScope.launch { bankRepo.undoMerge(bankId) }
    }

    fun batchDelete(ids: List<Long>) {
        viewModelScope.launch { ids.forEach { bankRepo.deleteBank(it) } }
    }

    fun batchArchive(ids: List<Long>, archived: Boolean) {
        viewModelScope.launch {
            val dao = ShuaApp.instance.container.database.bankDao()
            ids.forEach { dao.setArchived(it, archived) }
        }
    }

    /** 首页直接确认导入「待确认」任务（支持 0 道题） */
    fun confirmImportJob(job: com.examhelper.shua.data.db.ImportJob) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val lines = job.parsedPath
                    ?.let { com.examhelper.shua.data.model.JsonCodec.readParsedLines(java.io.File(it)) }
                    ?.sortedBy { it.chunkIndex * 100000 + it.indexInChunk }
                    .orEmpty()
                val parsed = lines.map { line ->
                    val pq = line.toParsedQuestion()
                    val (opts, ans) = com.examhelper.shua.data.parse.OptionNormalizer.normalize(pq.options, pq.answer)
                    val (sopts, _) = com.examhelper.shua.data.parse.OptionNormalizer.normalize(pq.sharedOptions, null)
                    pq.options.clear()
                    pq.options.addAll(opts)
                    pq.answer = ans
                    pq.sharedOptions.clear()
                    pq.sharedOptions.addAll(sopts)
                    pq
                }
                val targetId = job.targetBankId
                if (targetId != null) {
                    bankRepo.appendQuestions(targetId, parsed)
                } else {
                    bankRepo.createBank(job.bankName.ifBlank { "导入题库" }, job.sourceName.ifBlank { null }, parsed)
                }
            }.onSuccess {
                cleanupImportJob(job)
            }
        }
    }

    /** 首页直接舍弃「待确认」任务 */
    fun discardImportJob(job: com.examhelper.shua.data.db.ImportJob) {
        com.examhelper.shua.data.importjob.ImportPipelineWorker.cancel(ShuaApp.instance, job.id)
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            cleanupImportJob(job)
        }
    }

    private suspend fun cleanupImportJob(job: com.examhelper.shua.data.db.ImportJob) {
        job.rawTextPath?.let { java.io.File(it).delete() }
        job.parsedPath?.let { java.io.File(it).delete() }
        com.examhelper.shua.data.storage.AppStorage.deleteImportArtifacts(ShuaApp.instance, job.id)
        ShuaApp.instance.container.database.importJobDao().delete(job.id)
    }
}

class ImportTextViewModel @JvmOverloads constructor(
    private val bankRepo: BankRepository = ShuaApp.instance.container.bankRepo
) : ViewModel() {

    data class UiState(
        val text: String = "",
        val parsed: List<ParsedQuestion>? = null,
        val bankName: String = "",
        val importing: Boolean = false,
        val error: String? = null
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state

    fun updateText(text: String) {
        _state.value = _state.value.copy(text = text, parsed = null)
    }

    fun updateBankName(name: String) {
        _state.value = _state.value.copy(bankName = name)
    }

    fun parse() {
        val result = TextQuestionParser.parse(_state.value.text)
        _state.value = _state.value.copy(
            parsed = result,
            error = if (result.isEmpty()) "没有解析出题目，请检查格式（题号如 1. 或 1、，选项如 A.）" else null
        )
    }

    fun confirmImport(onDone: () -> Unit) {
        val s = _state.value
        val parsed = s.parsed ?: return
        if (parsed.isEmpty() || s.importing) return
        viewModelScope.launch {
            _state.value = s.copy(importing = true)
            val name = s.bankName.ifBlank { "导入题库 ${System.currentTimeMillis() % 10000}" }
            runCatching { bankRepo.createBank(name, null, parsed) }
                .onSuccess {
                    _state.value = _state.value.copy(importing = false)
                    onDone()
                }
                .onFailure {
                    _state.value = _state.value.copy(importing = false, error = "导入失败: ${it.message}")
                }
        }
    }
}

class BankDetailViewModel @JvmOverloads constructor(
    private val bankRepo: BankRepository = ShuaApp.instance.container.bankRepo,
    private val studyRepo: StudyRepository = ShuaApp.instance.container.studyRepo
) : ViewModel() {
    suspend fun loadBank(bankId: Long): QuestionBank? = bankRepo.getBank(bankId)
    suspend fun groupBanks(bankId: Long): List<QuestionBank> = bankRepo.getGroupBanks(bankId)
    suspend fun cardCount(bank: QuestionBank): Int = bankRepo.cardQuestionCount(bank)
    suspend fun countNoAnswer(bankId: Long): Int {
        val bank = bankRepo.getBank(bankId) ?: return 0
        if (bank.isGroup) return bankRepo.getGroupBanks(bankId).sumOf { bankRepo.countNoAnswer(it.id) }
        return bankRepo.countNoAnswer(bankId)
    }
    suspend fun countNoAnalysis(bankId: Long): Int {
        val bank = bankRepo.getBank(bankId) ?: return 0
        if (bank.isGroup) return bankRepo.getGroupBanks(bankId).sumOf { bankRepo.countNoAnalysis(it.id) }
        return bankRepo.countNoAnalysis(bankId)
    }
    fun deleteBank(bankId: Long, onDone: () -> Unit) {
        viewModelScope.launch {
            bankRepo.deleteBank(bankId)
            onDone()
        }
    }

    /** 返回 (有笔记题数, 笔记总条数) */
    suspend fun noteSummary(bankId: Long): Pair<Int, Int> {
        val bank = bankRepo.getBank(bankId) ?: return 0 to 0
        val qs = if (bank.isGroup) bankRepo.getQuestionsForCard(bank) else bankRepo.getQuestions(bankId)
        var qCount = 0
        var nCount = 0
        qs.forEach { q ->
            val cnt = com.examhelper.shua.data.model.JsonCodec.decodeNotes(q.notesJson).size
            if (cnt > 0) {
                qCount++
                nCount += cnt
            }
        }
        return qCount to nCount
    }

    fun renameChildBank(childId: Long, newName: String, onDone: () -> Unit) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            ShuaApp.instance.container.database.bankDao()
                .rename(childId, trimmed, System.currentTimeMillis())
            onDone()
        }
    }

    fun removeChildFromGroup(groupId: Long, childId: Long, onDone: (dissolved: Boolean) -> Unit) {
        viewModelScope.launch {
            val dissolved = bankRepo.removeBankFromGroup(groupId, childId)
            onDone(dissolved)
        }
    }

    fun deleteChildBank(groupId: Long, childId: Long, onDone: (dissolved: Boolean) -> Unit) {
        viewModelScope.launch {
            val dissolved = bankRepo.deleteChildInGroup(groupId, childId)
            onDone(dissolved)
        }
    }

    fun reorderGroupChildren(orderedChildIds: List<Long>) {
        viewModelScope.launch {
            ShuaApp.instance.container.database.bankDao().setSortOrders(orderedChildIds)
        }
    }

    fun setAutoKill(bankId: Long, enabled: Boolean) {
        viewModelScope.launch { ShuaApp.instance.container.settings.setAutoKill(bankId, enabled) }
    }

    fun setOptionShuffleModes(bankId: Long, modes: Set<com.examhelper.shua.data.db.StudyMode>) {
        viewModelScope.launch {
            ShuaApp.instance.container.settings.setOptionShuffleModes(bankId, modes)
        }
    }

    private val _exportMessage = MutableStateFlow<String?>(null)
    val exportMessage: StateFlow<String?> = _exportMessage
    private val _pdfExporting = MutableStateFlow(false)
    val pdfExporting: StateFlow<Boolean> = _pdfExporting

    fun consumeExportMessage() {
        _exportMessage.value = null
    }

    var lastExport: String? = null
        private set

    data class ExportStats(val total: Int, val withAnswer: Int, val aiCount: Int, val imageCount: Int = 0) {
        val hasImages: Boolean get() = imageCount > 0
    }

    suspend fun exportStats(bankId: Long): ExportStats? {
        val bank = bankRepo.getBank(bankId) ?: return null
        val noAnswer = bankRepo.countNoAnswer(bankId)
        return ExportStats(
            total = bank.questionCount,
            withAnswer = bank.questionCount - noAnswer,
            aiCount = bankRepo.countAiGenerated(bankId),
            imageCount = bankRepo.bankImageCount(bankId)
        )
    }

    /** 导出为标准题库 JSON 文件（includeAiGenerated=false 时剔除 AI 生成的答案解析） */
    fun exportTo(uri: android.net.Uri, bankId: Long, includeAiGenerated: Boolean, context: android.content.Context) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val file = bankRepo.exportBank(bankId, includeAiGenerated) ?: error("题库不存在")
                // 换行缩进美化，便于用户阅读与二次编辑
                val text = kotlinx.serialization.json.Json {
                    prettyPrint = true
                    ignoreUnknownKeys = true
                }.encodeToString(file)
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(text.toByteArray(Charsets.UTF_8))
                } ?: error("无法写入文件")
            }.onSuccess {
                lastExport = "导出成功（${if (includeAiGenerated) "含" else "不含"}AI答案）"
                _exportMessage.value = lastExport
            }.onFailure {
                lastExport = "导出失败：${it.message}"
                _exportMessage.value = lastExport
            }
        }
    }

    /** 含配图题库导出为 `.qbk` 压缩包（bank.json + images 目录） */
    fun exportQbkTo(uri: android.net.Uri, bankId: Long, includeAiGenerated: Boolean, context: android.content.Context) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val file = bankRepo.exportBank(bankId, includeAiGenerated) ?: error("题库不存在")
                val jsonBytes = kotlinx.serialization.json.Json {
                    prettyPrint = true
                    ignoreUnknownKeys = true
                }.encodeToString(file).toByteArray(Charsets.UTF_8)
                val images = linkedMapOf<String, ByteArray>()
                file.questions.flatMap { it.images }.distinct().forEach { name ->
                    val f = com.examhelper.shua.data.storage.QuestionImageStore.resolveFile(context, name)
                    if (f != null && f.isFile) {
                        images[name] = f.readBytes()
                    }
                }
                val qbkBytes = com.examhelper.shua.data.export.QbkArchive.build(jsonBytes, images)
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(qbkBytes)
                } ?: error("无法写入文件")
            }.onSuccess {
                lastExport = "已导出 .qbk 题库包（${if (includeAiGenerated) "含" else "不含"}AI答案）"
                _exportMessage.value = lastExport
            }.onFailure {
                lastExport = "导出失败：${it.message}"
                _exportMessage.value = lastExport
            }
        }
    }

    /** 导出整本题库为 PDF（复用错题本同一套字形安全 PDF 排版引擎） */
    fun exportPdfTo(
        uri: android.net.Uri,
        bankId: Long,
        includeAnswers: Boolean,
        placement: com.examhelper.shua.data.model.PdfAnswerPlacement,
        context: android.content.Context
    ) {
        if (_pdfExporting.value) return
        _pdfExporting.value = true
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val bank = bankRepo.getBank(bankId) ?: error("题库不存在")
                val questions = bankRepo.getQuestionsForCard(bank)
                if (questions.isEmpty()) error("题库暂无可导出的题目")
                com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(context.applicationContext)
                val pdfQuestions = questions.map { q ->
                    val opts = com.examhelper.shua.data.model.JsonCodec.decodeOptions(q.optionsJson)
                        .ifEmpty { com.examhelper.shua.data.model.JsonCodec.decodeOptions(q.sharedOptionsJson) }
                    com.examhelper.shua.data.model.PdfQuestion(
                        id = q.id,
                        bankId = q.bankId,
                        chapter = q.chapter,
                        type = q.type.name,
                        stem = q.stem,
                        options = opts.map { "${it.key}. ${it.text}" },
                        answer = q.answer,
                        analysis = q.analysis,
                        deepSolved = !q.analysis.isNullOrBlank(),
                        minimalSolved = !q.analysis.isNullOrBlank(),
                        imagePaths = com.examhelper.shua.data.model.JsonCodec.decodeImages(q.imagesJson)
                            .mapNotNull { name ->
                                com.examhelper.shua.data.storage.QuestionImageStore
                                    .resolveFile(context, name)?.absolutePath
                            }
                    )
                }
                val bytes = com.examhelper.shua.data.pdf.WrongBookPdfRenderer.render(
                    title = bank.name,
                    bankName = bank.name,
                    export = com.examhelper.shua.data.model.WrongBookExport(
                        source = com.examhelper.shua.data.model.PdfExportSource.UNMASTERED,
                        questions = pdfQuestions
                    ),
                    options = com.examhelper.shua.data.model.PdfExportOptions(
                        includeAnswers = includeAnswers,
                        mode = com.examhelper.shua.data.model.PdfAnswerMode.DEEP,
                        placement = placement
                    ),
                    sansFont = context.assets.open("pdf/NotoSansSC-Bold.ttf"),
                    serifFont = context.assets.open("pdf/NotoSerifSC-Regular.ttf")
                )
                context.contentResolver.openOutputStream(uri)?.use { out -> out.write(bytes) }
                    ?: error("无法写入 PDF 文件")
            }.onSuccess {
                _pdfExporting.value = false
                _exportMessage.value = "题库 PDF 已导出"
            }.onFailure {
                _pdfExporting.value = false
                _exportMessage.value = "PDF 导出失败：${it.message?.take(60)}"
            }
        }
    }
}
