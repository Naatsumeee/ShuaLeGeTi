package com.examhelper.shua.ui.practice

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.examhelper.shua.ShuaApp
import com.examhelper.shua.data.db.AiPracticeQuestion
import com.examhelper.shua.data.db.AiPracticeSession
import com.examhelper.shua.data.db.KnowledgeBase
import com.examhelper.shua.data.db.KnowledgeNode
import com.examhelper.shua.data.db.QuestionBank
import com.examhelper.shua.data.db.QuestionType
import com.examhelper.shua.data.knowledge.AiPracticeConfig
import com.examhelper.shua.data.knowledge.AiPracticeGenerateWorker
import com.examhelper.shua.data.knowledge.PracticeDifficulty
import com.examhelper.shua.data.knowledge.PracticeMode
import com.examhelper.shua.data.model.JsonCodec
import com.examhelper.shua.data.repo.AiPracticeRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

class AiPracticeViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as ShuaApp).container
    private val db = container.database
    private val practiceRepo = container.aiPracticeRepo
    private val kbRepo = container.knowledgeRepo

    val bases: StateFlow<List<KnowledgeBase>> = kbRepo.observeAllBases()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val sessions: StateFlow<List<AiPracticeSession>> = practiceRepo.observeAllSessions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val banks: StateFlow<List<QuestionBank>> = db.bankDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    fun consumeMessage() {
        _message.value = null
    }

    fun observeNodes(kbId: Long) = kbRepo.observeNodes(kbId)
    fun observeSession(sessionId: String) = practiceRepo.observeSession(sessionId)
    fun observeQuestions(sessionId: String) = practiceRepo.observeQuestions(sessionId)

    fun startFromKnowledgeBase(
        kb: KnowledgeBase,
        selectedNodeIds: Set<Long>,
        count: Int,
        types: Set<QuestionType>,
        difficulty: PracticeDifficulty,
        mode: PracticeMode,
        onCreated: (String) -> Unit
    ) {
        viewModelScope.launch {
            val sessionId = UUID.randomUUID().toString()
            val config = AiPracticeConfig(
                sourceKind = "KB",
                kbId = kb.id,
                selectedNodeIds = selectedNodeIds.toList(),
                count = count,
                types = types.map { it.name },
                difficulty = difficulty.name,
                mode = mode.name
            )
            db.aiPracticeDao().upsertSession(
                AiPracticeSession(
                    id = sessionId,
                    kbId = kb.id,
                    kbName = kb.name,
                    title = "${kb.name} · ${difficulty.label}",
                    mode = mode.name,
                    difficulty = difficulty.name,
                    configJson = JsonCodec.json.encodeToString(AiPracticeConfig.serializer(), config),
                    status = "GENERATING",
                    totalCount = count
                )
            )
            AiPracticeGenerateWorker.enqueue(getApplication(), sessionId)
            onCreated(sessionId)
        }
    }

    fun startFromDocument(
        uri: Uri,
        fileName: String,
        saveAsKb: Boolean,
        styleKey: String,
        customStylePrompt: String?,
        count: Int,
        types: Set<QuestionType>,
        difficulty: PracticeDifficulty,
        mode: PracticeMode,
        onCreated: (String) -> Unit
    ) {
        viewModelScope.launch {
            runCatching {
                getApplication<Application>().contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val sessionId = UUID.randomUUID().toString()
            val titleBase = fileName.substringBeforeLast('.').ifBlank { "文档出题" }
            val config = AiPracticeConfig(
                sourceKind = "DOC",
                saveDocAsKb = saveAsKb,
                docFileName = fileName,
                styleKey = styleKey,
                customStylePrompt = customStylePrompt,
                count = count,
                types = types.map { it.name },
                difficulty = difficulty.name,
                mode = mode.name
            )
            db.aiPracticeDao().upsertSession(
                AiPracticeSession(
                    id = sessionId,
                    kbId = null,
                    kbName = titleBase,
                    title = "$titleBase · ${difficulty.label}",
                    mode = mode.name,
                    difficulty = difficulty.name,
                    configJson = JsonCodec.json.encodeToString(AiPracticeConfig.serializer(), config),
                    status = "GENERATING",
                    totalCount = count
                )
            )
            AiPracticeGenerateWorker.enqueue(getApplication(), sessionId, uri.toString())
            onCreated(sessionId)
        }
    }

    fun cancelGeneration(sessionId: String) {
        AiPracticeGenerateWorker.cancel(getApplication(), sessionId)
    }

    fun deleteSession(sessionId: String) {
        viewModelScope.launch {
            AiPracticeGenerateWorker.cancel(getApplication(), sessionId)
            practiceRepo.deleteSession(sessionId)
            _message.value = "已删除练习记录"
        }
    }

    fun submitAnswer(question: AiPracticeQuestion, userAnswer: String, durationMs: Long, selfCorrect: Boolean? = null) {
        viewModelScope.launch {
            val correct = selfCorrect ?: AiPracticeRepository.judge(question, userAnswer)
            practiceRepo.saveAnswer(question, userAnswer, correct, durationMs)
        }
    }

    fun finishSession(sessionId: String, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            practiceRepo.finishSessionAndCommitMastery(sessionId)
            onDone()
        }
    }

    suspend fun loadReport(sessionId: String): AiPracticeRepository.PracticeReport? {
        val session = practiceRepo.getSession(sessionId) ?: return null
        val questions = practiceRepo.questionsOf(sessionId)
        val nodes: List<KnowledgeNode> = session.kbId?.let { kbRepo.nodesOf(it) }.orEmpty()
        return AiPracticeRepository.buildReport(session, questions, nodes)
    }

    fun exportToBank(
        sessionId: String,
        wrongOnly: Boolean,
        targetBankId: Long?,
        newBankName: String?
    ) {
        viewModelScope.launch {
            runCatching {
                practiceRepo.exportToOfficialBank(sessionId, wrongOnly, targetBankId, newBankName)
            }.onSuccess {
                _message.value = if (targetBankId != null) "已追加到目标题库" else "已保存为新题库"
            }.onFailure {
                _message.value = it.message ?: "转存失败"
            }
        }
    }
}
