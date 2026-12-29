package com.examhelper.shua.ui.study

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.examhelper.shua.ShuaApp
import com.examhelper.shua.data.diagnostics.DiagnosticEvent
import com.examhelper.shua.data.diagnostics.LocalDiagnostics
import com.examhelper.shua.data.db.Question
import com.examhelper.shua.data.db.QuestionType
import com.examhelper.shua.data.db.StudyMode
import com.examhelper.shua.data.model.ChatTurn
import com.examhelper.shua.data.model.JsonCodec
import com.examhelper.shua.data.model.QuestionNote
import com.examhelper.shua.data.model.QuestionOption
import com.examhelper.shua.data.model.StudyFilter
import com.examhelper.shua.data.repo.BankRepository
import com.examhelper.shua.data.repo.RoundAnswer
import com.examhelper.shua.data.repo.StudyRepository
import com.examhelper.shua.data.repo.StudySession
import com.examhelper.shua.data.settings.AppSettings
import com.examhelper.shua.data.settings.SettingsStore
import com.examhelper.shua.ui.sound.Haptics
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

data class StudyUiState(
    val loading: Boolean = true,
    val bankName: String = "",
    val mode: StudyMode = StudyMode.SEQUENTIAL,
    val session: StudySession? = null,
    val answered: Boolean = false,
    val correct: Boolean? = null,
    val selected: Set<String> = emptySet(),
    val textInput: String = "",
    val revealed: Boolean = false,
    val countdown: Int? = null,
    val favorite: Boolean = false,
    val killed: Boolean = false,
    val filterSummary: String? = null,
    /** 该题是否已深度解题过 */
    val deepSolved: Boolean = false,
    /** 深度解题进行中 */
    val deepSolving: Boolean = false,
    /** 深度解题失败原因 */
    val deepError: String? = null,
    /** 深度解题流式正文（逐字增长，完成后并入解析并清空） */
    val deepStream: String = "",
    /** 深度解题流式思维链（推理型模型先吐思考过程） */
    val deepReasoning: String = "",
    /** 追问面板是否展开 */
    val askOpen: Boolean = false,
    /** 当前题目的追问对话（按题目从 askChatJson 恢复） */
    val chat: List<ChatTurn> = emptyList(),
    /** 追问请求进行中 */
    val asking: Boolean = false,
    /** 追问流式正文（逐字增长，完成后并入 chat） */
    val askStream: String = "",
    /** 追问失败原因 */
    val askError: String? = null,
    /** 追问所用模型名（面板上明示走的是哪个模型，空 = 未配置） */
    val askModelName: String? = null,
    /** 本轮做错的题数（完成页「刷本轮错题」按钮用） */
    val roundWrongCount: Int = 0,
    /** 当前是否已在「刷本轮错题」的子会话里 */
    val roundWrongOnly: Boolean = false,
    /** 当前轮次已作答的题目 ID（供答题卡标记） */
    val answeredQuestionIds: Set<Long> = emptySet(),
    /** 当前轮次有序题目 ID 列表（供答题卡对照） */
    val queueQuestionIds: List<Long> = emptyList(),
    /** 当前连对题数（仅计有参考答案或自评判分，答错无卡归零，有卡消耗 1 张保住连对数） */
    val correctStreak: Int = 0,
    /** 当前题触发的连对里程碑（3 / 5 / 10 / 15...），切题立即清空 */
    val streakMilestone: Int? = null,
    /** 当前持有的火花保护卡数量（每连对 5 题 +1，答错消耗 1 张） */
    val streakShieldCount: Int = 0,
    /** 每次触发火花保护卡保住连对数时自增，用于短暂展示提示 */
    val streakShieldSavedTick: Int = 0,
    val streakRewardEnabled: Boolean = true,
    /** 当前题库与模式下是否开启选项乱序（纯展示层） */
    val optionShuffleEnabled: Boolean = false,
    /** 当前轮次的选项乱序确定性种子 */
    val optionShuffleSeed: Long = 0L,
    val toast: String? = null
)

/** 深度解题返回的 JSON 结构 */
@Serializable
private data class DeepSolvePayload(
    val answer: String? = null,
    val analysis: String? = null,
    val confidence: Int? = null
)

/** 兼容模型误用批量结构 {"results":[...]} 的情况 */
@Serializable
private data class DeepSolveBatchPayload(
    val results: List<DeepSolvePayload> = emptyList()
)

/**
 * 深度解题的输出预算。
 *
 * 推理型模型（deepseek-v4-pro / reasoner 一类）会先花预算写思维链，正文才轮到输出。
 * 2600 在带 Markdown 章节的深度解析上时常不够，会出现「正文被砍半」或「只有思考没有正文」，
 * 用户侧表现就是"概率性生成失败"。4096 兼顾完整性；仍被截断时上层会重试。
 */
private const val DEEP_SOLVE_MAX_TOKENS = 4096

internal data class RestoredStudyAnswer(
    val selected: Set<String>,
    val textInput: String,
    val answered: Boolean,
    val correct: Boolean?
)

internal fun restoreStudyAnswer(
    questionType: com.examhelper.shua.data.db.QuestionType?,
    answer: RoundAnswer?
): RestoredStudyAnswer {
    if (answer == null) return RestoredStudyAnswer(emptySet(), "", false, null)
    val choice = questionType == com.examhelper.shua.data.db.QuestionType.SINGLE ||
        questionType == com.examhelper.shua.data.db.QuestionType.MULTIPLE ||
        questionType == com.examhelper.shua.data.db.QuestionType.JUDGE
    return RestoredStudyAnswer(
        selected = if (choice) {
            answer.userAnswer.filter { it.isLetter() }
                .map { it.uppercaseChar().toString() }
                .toSet()
        } else {
            emptySet()
        },
        textInput = if (choice) "" else answer.userAnswer,
        answered = true,
        correct = answer.correct
    )
}

internal fun restoreStudyCard(
    mode: StudyMode,
    question: Question,
    answer: RoundAnswer?,
    shuffleEnabled: Boolean,
    shuffleSeed: Long
): StudyUiState {
    val restored = restoreStudyAnswer(question.type, answer)
    return StudyUiState(
        loading = false,
        mode = mode,
        selected = restored.selected,
        textInput = restored.textInput,
        answered = restored.answered,
        correct = restored.correct,
        revealed = restored.answered || mode == StudyMode.RECITE,
        deepSolved = question.deepSolved,
        optionShuffleEnabled = shuffleEnabled,
        optionShuffleSeed = shuffleSeed
    )
}

internal fun stepQueueIndex(
    currentIndex: Int,
    delta: Int,
    total: Int,
    allowFinish: Boolean
): Int {
    if (total <= 0) return 0
    val maxIdx = if (allowFinish) total else (total - 1).coerceAtLeast(0)
    return (currentIndex + delta).coerceIn(0, maxIdx)
}

/** Tracks in-flight Ask AI requests per question so stale streams cannot overwrite a cleared chat. */
internal class AskRevisionState {
    private val revisions = ConcurrentHashMap<Long, AtomicLong>()

    fun begin(questionId: Long): Long =
        revisions.computeIfAbsent(questionId) { AtomicLong() }.incrementAndGet()

    fun invalidate(questionId: Long): Long = begin(questionId)

    fun isCurrent(questionId: Long, revision: Long): Boolean =
        revisions[questionId]?.get() == revision
}

class StudyViewModel(
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val bankId: Long = savedStateHandle.get<String>("bankId")?.toLongOrNull() ?: -1L
    private val mode: StudyMode = runCatching {
        StudyMode.valueOf(savedStateHandle.get<String>("mode") ?: "SEQUENTIAL")
    }.getOrDefault(StudyMode.SEQUENTIAL)
    private val filter: StudyFilter? =
        StudyFilter.fromFingerprint(savedStateHandle.get<String>("filter"))
    private val filterJson: String? = filter?.fingerprint()

    private val bankRepo: BankRepository = ShuaApp.instance.container.bankRepo
    private val studyRepo: StudyRepository = ShuaApp.instance.container.studyRepo
    private val settingsStore: SettingsStore = ShuaApp.instance.container.settings
    private val providerDao = ShuaApp.instance.container.database.providerDao()
    private val llmClient = ShuaApp.instance.container.llmClient
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val _state = MutableStateFlow(StudyUiState(mode = mode))
    val state: StateFlow<StudyUiState> = _state

    private var questions: List<Question> = emptyList()
    private var sessionQueue: List<Question> = emptyList()
    private var currentCursor: Int = 0
    private var appSettings: AppSettings = AppSettings()
    private var countdownJob: Job? = null
    private var answerWriteJob: Job? = null
    private var questionShownAt: Long = 0L
    private val askRevisions = AskRevisionState()
    private val activeAskQuestions = ConcurrentHashMap.newKeySet<Long>()
    private var openingAsk = false

    private val navChannel = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    /** 本轮做错的题号集合（完成页「刷本轮错题」用；开始新一轮即清空） */
    private var roundWrongIds: MutableSet<Long> = mutableSetOf()

    /** 非空 = 当前在「刷本轮错题」子会话里，题目只取这些 id */
    private var roundWrongFilter: Set<Long>? = null

    /** 主轮总题数（错题子会话结束后要回到主轮完成页，得知道它是几题） */
    private var mainRoundTotal: Int = 0

    private val isWrongRebrushRound: Boolean
        get() = roundWrongFilter != null ||
            filter?.status == "WRONG" ||
            filter?.chapters?.contains(StudyRepository.REBRUSH_UNMASTERED_CHAPTER) == true

    /** 当前轮次内答过的题，由 roundId 对应的数据库记录恢复。 */
    private val roundAnswers = mutableMapOf<Long, RoundAnswer>()

    internal fun neighborCardState(question: Question, state: StudyUiState): StudyUiState {
        return restoreStudyCard(
            state.mode, question, roundAnswers[question.id],
            state.optionShuffleEnabled, state.optionShuffleSeed
        ).copy(chat = studyRepo.loadChat(question))
    }

    /** 当前轮次的连对状态（含 ≥10 题一次容错护盾） */
    private var streakState: StreakState = StreakState()

    /** 新一轮开始：清掉本轮的作答记忆（题库/模式/筛选变化走这里） */
    private fun beginNewRound() {
        roundAnswers.clear()
        roundWrongIds.clear()
        mainRoundTotal = 0
        streakState = StreakState()
    }

    init {
        viewModelScope.launch {
            for (task in navChannel) {
                runCatching {
                    answerWriteJob?.join()
                    task()
                }.onFailure { LocalDiagnostics.record(DiagnosticEvent.STUDY_WRITE_FAILED) }
            }
        }
        viewModelScope.launch {
            appSettings = settingsStore.settings.first()
            reload()
            settingsStore.settings.collect { latest ->
                appSettings = latest
                _state.value = _state.value.copy(
                    streakRewardEnabled = latest.streakRewardEnabled,
                    optionShuffleEnabled = latest.isOptionShuffleEnabled(bankId, mode)
                )
            }
        }
    }

    private suspend fun reload() {
        val bank = bankRepo.getBank(bankId)
        val base = studyRepo.filteredQuestions(bankId, filter)
        // 「刷本轮错题」子会话：题目只取本轮错的那几道，进度指纹也换成独立的，
        // 这样它自己是一轮新的进度，不会污染/续上原来的整轮进度。
        val wrongOnly = roundWrongFilter
        questions = if (wrongOnly == null) base else base.filter { it.id in wrongOnly }
        if (wrongOnly == null && mainRoundTotal == 0) mainRoundTotal = questions.size
        val sessionFilter = if (wrongOnly == null) filterJson else roundFilterKey()
        val session = studyRepo.currentSession(bankId, mode, questions, sessionFilter)
        sessionQueue = session.queueQuestions.ifEmpty { questions }
        currentCursor = if (session.finished) sessionQueue.size else (session.indexInQueue - 1).coerceIn(0, sessionQueue.size)
        questionShownAt = System.currentTimeMillis()
        // 只恢复当前 roundId 的记录；历史轮次仍用于统计/错题本，但不能混进本轮。
        val q = session.question
        val dbAnswers = studyRepo.latestAnswersByRound(session.roundId)
        LocalDiagnostics.record(DiagnosticEvent.STUDY_SESSION_READY)
        // 这轮已经刷完（游标推到队尾）：若为错题重刷轮次，此时统一把本轮答对的错题标为「已掌握」，
        // 然后再清掉这条进度，保证作答途中队列不缩水、不跳题漏刷。
        if (session.finished && questions.isNotEmpty()) {
            if (isWrongRebrushRound) {
                val masteredIds = dbAnswers.filterValues { it.correct == true }.keys.toList()
                runCatching { studyRepo.finalizeRoundMastered(masteredIds) }
            }
            runCatching { studyRepo.clearRound(bankId, mode) }
        }
        roundAnswers.clear()
        roundAnswers.putAll(dbAnswers)
        roundWrongIds.clear()
        dbAnswers.forEach { (questionId, answer) ->
            if (answer.correct == false) roundWrongIds.add(questionId)
        }
        streakState = StreakState()
        val restoredAnswer = restoreStudyAnswer(q?.type, q?.let { dbAnswers[it.id] })
        _state.value = StudyUiState(
            loading = false,
            bankName = bank?.name ?: if (filter?.questionIds?.isNotEmpty() == true) "当日错题重刷" else "",
            mode = mode,
            session = session,
            answered = restoredAnswer.answered,
            correct = restoredAnswer.correct,
            selected = restoredAnswer.selected,
            textInput = restoredAnswer.textInput,
            revealed = restoredAnswer.answered || mode == StudyMode.RECITE,
            favorite = session.question?.let { studyRepo.isFavorite(it.id) } ?: false,
            killed = session.question?.let { studyRepo.isKilled(it.id) } ?: false,
            deepSolved = q?.deepSolved ?: false,
            chat = q?.let(studyRepo::loadChat).orEmpty(),
            asking = q?.id?.let(activeAskQuestions::contains) == true,
            roundWrongCount = roundWrongIds.size,
            roundWrongOnly = roundWrongFilter != null,
            answeredQuestionIds = roundAnswers.keys.toSet(),
            queueQuestionIds = sessionQueue.map { it.id },
            correctStreak = 0,
            streakMilestone = null,
            streakShieldCount = 0,
            streakShieldSavedTick = 0,
            streakRewardEnabled = appSettings.streakRewardEnabled,
            optionShuffleEnabled = appSettings.isOptionShuffleEnabled(bankId, mode),
            optionShuffleSeed = session.roundId.hashCode().toLong(),
            filterSummary = filter?.takeIf { !it.isDefault }?.let { f ->
                buildList {
                    if (f.chapters.isNotEmpty()) add("${f.chapters.size}章")
                    if (f.types.isNotEmpty()) add("${f.types.size}种题型")
                    if (f.subtypes.isNotEmpty()) add(f.subtypes.joinToString("/"))
                    StudyFilter.STATUS_OPTIONS.firstOrNull { it.first == f.status }?.second?.let { add(it) }
                }.joinToString("·")
            }
        )
    }

    private fun elapsedMs(): Long = System.currentTimeMillis() - questionShownAt

    fun onOptionTap(key: String) {
        val s = _state.value
        val q = s.session?.question ?: return
        if (s.answered) return
        when (q.type) {
            com.examhelper.shua.data.db.QuestionType.SINGLE,
            com.examhelper.shua.data.db.QuestionType.JUDGE -> {
                if (s.selected.isNotEmpty()) return
                submitChoice(setOf(key))
            }
            com.examhelper.shua.data.db.QuestionType.MULTIPLE -> {
                // 多选的「勾上/取消」给一记；提交时不再额外震（见 submitChoice），
                // 两处都震就是用户说的「无论怎么点都震两下」。
                Haptics.click()
                _state.value = s.copy(
                    selected = if (key in s.selected) s.selected - key else s.selected + key
                )
            }
            else -> Unit
        }
    }

    fun confirmMultiple() {
        val s = _state.value
        if (s.selected.isEmpty() || s.answered) return
        submitChoice(s.selected)
    }

    private fun recordAnswer(correct: Boolean?, streak: StreakState) {
        val event = when (correct) {
            true -> DiagnosticEvent.STUDY_CORRECT
            false -> DiagnosticEvent.STUDY_WRONG
            null -> DiagnosticEvent.STUDY_REVEALED
        }
        LocalDiagnostics.record(event)
        if (streak.lastShieldSaved && appSettings.streakRewardEnabled && mode != StudyMode.RECITE) {
            LocalDiagnostics.record(DiagnosticEvent.STUDY_SHIELD_USED)
        }
    }

    private fun submitChoice(selected: Set<String>) {
        val s = _state.value
        val q = s.session?.question ?: return
        if (s.answered) return
        com.examhelper.shua.data.analytics.UsageTracker.feature(mode.name, study = true)
        val answerStr = selected.sorted().joinToString("")
        val hasAnswer = !q.answer.isNullOrBlank()
        val correct = if (hasAnswer) studyRepo.judge(q, answerStr) else null
        val duration = elapsedMs()
        _state.value = s.copy(
            answered = true,
            correct = correct,
            revealed = true,
            selected = selected
        )
        // 先更新内存，再立即落库；翻页会等待这条写入，避免刚答完就被 reload 覆盖。
        roundAnswers[q.id] = RoundAnswer(answerStr, correct, System.currentTimeMillis(), 0L)
        val (nextStreakState, milestone) = advanceStreak(streakState, correct)
        streakState = nextStreakState
        recordAnswer(correct, nextStreakState)
        val emitMilestone = if (appSettings.streakRewardEnabled && mode != StudyMode.RECITE) milestone else null
        when {
            emitMilestone != null -> Haptics.streak(emitMilestone)
            correct == true -> Haptics.ok()
            correct == false -> Haptics.ng()
            else -> Haptics.click()
        }
        when (correct) {
            true -> com.examhelper.shua.ui.sound.SoundFx.playStudy(com.examhelper.shua.ui.sound.SoundEvent.CORRECT)
            false -> com.examhelper.shua.ui.sound.SoundFx.playStudy(com.examhelper.shua.ui.sound.SoundEvent.WRONG)
            null -> Unit
        }
        // 记进「本轮错题」：完成页据此提供「刷本轮错题」入口
        if (correct == false) roundWrongIds.add(q.id)
        _state.value = _state.value.copy(
            answeredQuestionIds = roundAnswers.keys.toSet(),
            roundWrongCount = roundWrongIds.size,
            correctStreak = nextStreakState.streak,
            streakMilestone = emitMilestone,
            streakShieldCount = nextStreakState.shieldCount,
            streakShieldSavedTick = if (nextStreakState.lastShieldSaved && appSettings.streakRewardEnabled && mode != StudyMode.RECITE) {
                _state.value.streakShieldSavedTick + 1
            } else {
                _state.value.streakShieldSavedTick
            }
        )
        answerWriteJob = viewModelScope.launch {
            runCatching {
                studyRepo.submitAnswer(
                    question = q, mode = mode,
                    userAnswer = answerStr, correct = correct == true,
                    correctKnown = hasAnswer,
                    runId = s.session?.roundId,
                    durationMs = duration,
                    deferMastered = isWrongRebrushRound,
                    isRebrush = isWrongRebrushRound,
                    autoKill = bankId in appSettings.autoKillBanks
                )
                if (correct == true && bankId in appSettings.autoKillBanks) {
                    val killed = studyRepo.isKilled(q.id)
                    if (_state.value.session?.question?.id == q.id) {
                        _state.value = _state.value.copy(killed = killed)
                    }
                }
                // 作答即刷新进度时间戳：即便用户直接杀进程，下次也能看到准确时间
                studyRepo.touchProgress(bankId, mode)
            }.onSuccess { LocalDiagnostics.record(DiagnosticEvent.STUDY_ANSWER_SAVED) }
                .onFailure { LocalDiagnostics.record(DiagnosticEvent.STUDY_ANSWER_FAILED) }
        }
        if (mode == StudyMode.SPEED) beginCountdown(appSettings.speedModeSeconds)
    }

    fun updateTextInput(v: String) {
        _state.value = _state.value.copy(textInput = v)
    }

    fun revealReference() {
        val s = _state.value
        if (s.session?.question == null || s.revealed) return
        com.examhelper.shua.data.analytics.UsageTracker.feature(mode.name, study = true)
        LocalDiagnostics.record(DiagnosticEvent.STUDY_REVEALED)
        _state.value = s.copy(revealed = true)
    }

    fun selfRate(correct: Boolean) {
        val s = _state.value
        val q = s.session?.question ?: return
        if (s.answered) return
        val duration = elapsedMs()
        com.examhelper.shua.data.analytics.UsageTracker.feature(mode.name, study = true)
        _state.value = s.copy(answered = true, correct = correct, revealed = true)
        roundAnswers[q.id] = RoundAnswer(s.textInput.trim().take(2000), correct, System.currentTimeMillis(), 0L)
        if (!correct) roundWrongIds.add(q.id)
        val (nextStreakState, milestone) = advanceStreak(streakState, correct)
        streakState = nextStreakState
        recordAnswer(correct, nextStreakState)
        val emitMilestone = if (appSettings.streakRewardEnabled && mode != StudyMode.RECITE) milestone else null
        _state.value = _state.value.copy(
            answeredQuestionIds = roundAnswers.keys.toSet(),
            roundWrongCount = roundWrongIds.size,
            correctStreak = nextStreakState.streak,
            streakMilestone = emitMilestone,
            streakShieldCount = nextStreakState.shieldCount,
            streakShieldSavedTick = if (nextStreakState.lastShieldSaved && appSettings.streakRewardEnabled && mode != StudyMode.RECITE) {
                _state.value.streakShieldSavedTick + 1
            } else {
                _state.value.streakShieldSavedTick
            }
        )
        when {
            emitMilestone != null -> Haptics.streak(emitMilestone)
            correct -> Haptics.ok()
            else -> Haptics.ng()
        }
        com.examhelper.shua.ui.sound.SoundFx.playStudy(
            if (correct) com.examhelper.shua.ui.sound.SoundEvent.CORRECT
            else com.examhelper.shua.ui.sound.SoundEvent.WRONG
        )
        answerWriteJob = viewModelScope.launch {
            runCatching {
                studyRepo.submitAnswer(
                    question = q, mode = mode,
                    userAnswer = s.textInput.trim().take(2000),
                    correct = correct, correctKnown = true, selfRated = true,
                    runId = s.session?.roundId,
                    durationMs = duration,
                    deferMastered = isWrongRebrushRound,
                    isRebrush = isWrongRebrushRound
                )
                studyRepo.touchProgress(bankId, mode)
            }.onSuccess { LocalDiagnostics.record(DiagnosticEvent.STUDY_ANSWER_SAVED) }
                .onFailure { LocalDiagnostics.record(DiagnosticEvent.STUDY_ANSWER_FAILED) }
        }
        if (mode == StudyMode.SPEED) beginCountdown(appSettings.speedModeSeconds)
    }

    fun next() {
        val s = _state.value
        if (s.session?.finished == true) return
        if (mode == StudyMode.RECITE && s.session?.question != null) com.examhelper.shua.data.analytics.UsageTracker.feature(mode.name, study = true)
        val allowFinish = s.answered || s.revealed || mode == StudyMode.RECITE
        val target = stepQueueIndex(currentCursor, +1, sessionQueue.size, allowFinish)
        navigateToCursor(target)
    }

    fun prev() {
        if (sessionQueue.isEmpty()) return
        val target = stepQueueIndex(currentCursor, -1, sessionQueue.size, allowFinish = false)
        navigateToCursor(target)
    }

    /** 答题卡跳题（顺序类与随机模式均支持） */
    fun jumpTo(indexInQueue: Int) {
        if (sessionQueue.isEmpty()) return
        val target = (indexInQueue - 1).coerceIn(0, (sessionQueue.size - 1).coerceAtLeast(0))
        navigateToCursor(target)
    }

    private fun navigateToCursor(target: Int, queueChanged: Boolean = false) {
        if (!queueChanged && (target == currentCursor || _state.value.loading)) return
        val event = when {
            target >= sessionQueue.size -> DiagnosticEvent.STUDY_FINISHED
            target == currentCursor + 1 -> DiagnosticEvent.STUDY_NEXT
            target == currentCursor - 1 -> DiagnosticEvent.STUDY_PREV
            else -> DiagnosticEvent.STUDY_NAVIGATION
        }
        LocalDiagnostics.record(event)
        countdownJob?.cancel()
        currentCursor = target
        questionShownAt = System.currentTimeMillis()
        val curSession = _state.value.session ?: return
        val newQ = sessionQueue.getOrNull(target)
        val finished = target >= sessionQueue.size
        val nextSession = curSession.copy(
            question = newQ,
            indexInQueue = target + 1,
            total = sessionQueue.size,
            doneCount = target,
            finished = finished,
            prevQuestion = sessionQueue.getOrNull(target - 1),
            nextQuestion = sessionQueue.getOrNull(target + 1),
            queueQuestions = sessionQueue
        )
        val roundAns = newQ?.let { roundAnswers[it.id] }
        val restored = restoreStudyAnswer(newQ?.type, roundAns)
        _state.value = _state.value.copy(
            session = nextSession,
            loading = false,
            favorite = false,
            killed = false,
            queueQuestionIds = if (queueChanged) sessionQueue.map { it.id } else _state.value.queueQuestionIds,
            answeredQuestionIds = if (queueChanged) roundAnswers.keys.toSet() else _state.value.answeredQuestionIds,
            answered = restored.answered,
            correct = restored.correct,
            selected = restored.selected,
            textInput = restored.textInput,
            revealed = restored.answered || mode == StudyMode.RECITE,
            deepSolved = newQ?.deepSolved ?: false,
            deepSolving = false,
            deepError = null,
            deepStream = "",
            deepReasoning = "",
            chat = newQ?.let(studyRepo::loadChat).orEmpty(),
            asking = newQ?.id?.let(activeAskQuestions::contains) == true,
            askError = null,
            askStream = "",
            countdown = null,
            roundWrongCount = roundWrongIds.size,
            streakMilestone = null
        )
        navChannel.trySend {
            studyRepo.seek(bankId, mode, target)
            if (finished && sessionQueue.isNotEmpty()) {
                if (isWrongRebrushRound) {
                    val masteredIds = roundAnswers.filterValues { it.correct == true }.keys.toList()
                    runCatching { studyRepo.finalizeRoundMastered(masteredIds) }
                }
                studyRepo.clearRound(bankId, mode)
            }
        }
        if (newQ != null) {
            navChannel.trySend {
                val fav = studyRepo.isFavorite(newQ.id)
                val killed = studyRepo.isKilled(newQ.id)
                if (_state.value.session?.question?.id == newQ.id) {
                    _state.value = _state.value.copy(favorite = fav, killed = killed)
                }
            }
        }
    }

    fun resetRandom() {
        countdownJob?.cancel()
        // 重新随机巩固同样算开新一轮
        beginNewRound()
        viewModelScope.launch {
            answerWriteJob?.join()
            studyRepo.startNewRound(bankId, StudyMode.RANDOM, questions.map { it.id })
            reload()
        }
    }

    fun restart() {
        countdownJob?.cancel()
        roundWrongFilter = null
        // 开新一轮：本轮作答记忆必须一起清掉，否则「从头再来」之后滑到旧题
        // 还是直接摊着解析（用户报的「任何模式都直接显示解析」的另一半原因）。
        beginNewRound()
        viewModelScope.launch {
            answerWriteJob?.join()
            studyRepo.startNewRound(bankId, mode, questions.map { it.id })
            reload()
        }
    }

    /**
     * 只刷本轮做错的题。
     *
     * 用独立进度指纹开一条子会话（而不是复用原进度）：
     * ① 原进度在本轮结束时已被 clearRound 删掉，硬塞回去会让「上次进度」列表复活；
     * ② 错题子会话自己刷完就该自然消失，不该留痕。
     */
    fun brushRoundWrong() {
        val ids = roundWrongIds.toSet()
        if (ids.isEmpty()) return
        countdownJob?.cancel()
        Haptics.click()
        roundWrongFilter = ids
        roundWrongIds = mutableSetOf()
        viewModelScope.launch {
            studyRepo.resetRoundWrong(bankId, mode, roundFilterKey(), ids.toList())
            reload()
        }
    }

    /**
     * 错题子会话也刷完、用户点「完成」离开：只清掉这条子进度，不 reload。
     * reload 会让主轮进度被 ensureProgress 重建成第 1 题，页面闪一下再被导航销毁。
     */
    fun dismissRoundWrong() {
        countdownJob?.cancel()
        roundWrongFilter = null
        viewModelScope.launch { runCatching { studyRepo.clearRound(bankId, mode) } }
    }

    private fun roundFilterKey(): String {
        val ids = roundWrongFilter.orEmpty().sorted().joinToString(",")
        return """{"roundWrong":[$ids]}"""
    }

    fun toggleFavorite() {
        val q = _state.value.session?.question ?: return
        navChannel.trySend {
            val fav = studyRepo.toggleFavorite(q)
            if (_state.value.session?.question?.id == q.id) _state.value = _state.value.copy(favorite = fav)
        }
    }

    /** 斩题：默认不再出现在"未斩"筛选里 */
    fun toggleKill() {
        val q = _state.value.session?.question ?: return
        navChannel.trySend {
            val killed = studyRepo.toggleKill(q)
            if (_state.value.session?.question?.id == q.id) _state.value = _state.value.copy(killed = killed)
        }
    }

    fun deleteCurrentQuestion(q: Question, onEmpty: () -> Unit) {
        val state = _state.value
        if (state.loading || state.session?.question?.id != q.id) return
        _state.value = state.copy(loading = true)
        navChannel.trySend {
            if (!runCatching { bankRepo.deleteQuestion(q.bankId, q.id) }.getOrDefault(false)) {
                _state.value = _state.value.copy(loading = false, toast = "删除失败，请重试")
                return@trySend
            }
            askRevisions.invalidate(q.id)
            roundAnswers.remove(q.id)
            roundWrongIds.remove(q.id)
            roundWrongFilter = roundWrongFilter?.minus(q.id)
            mainRoundTotal = (mainRoundTotal - 1).coerceAtLeast(0)
            fun compact(items: List<Question>) = items.mapNotNull {
                when {
                    it.id == q.id -> null
                    it.bankId == q.bankId && it.orderInBank > q.orderInBank -> it.copy(orderInBank = it.orderInBank - 1)
                    else -> it
                }
            }
            questions = compact(questions)
            sessionQueue = compact(sessionQueue)
            if (sessionQueue.isEmpty()) onEmpty()
            else navigateToCursor(currentCursor.coerceAtMost(sessionQueue.lastIndex), queueChanged = true)
        }
    }

    fun clearToast() {
        _state.value = _state.value.copy(toast = null)
    }

    fun bankQuestionsSnapshot(): List<Question> = questions

    /** 做题页单题编辑保存：刷新当前题展示，并在已作答时按新答案/题型重判 */
    fun saveEditedQuestion(
        questionId: Long,
        chapter: String?,
        type: QuestionType,
        subtype: String?,
        stem: String,
        options: List<QuestionOption>,
        answer: String?,
        analysis: String?,
        images: List<String> = emptyList(),
        removedFromSources: Map<Long, Set<String>> = emptyMap()
    ) {
        val s = _state.value
        val target = questions.firstOrNull { it.id == questionId }
            ?: s.session?.question?.takeIf { it.id == questionId }
            ?: return
        val updated = target.copy(
            chapter = chapter?.trim()?.takeIf { it.isNotBlank() },
            type = type,
            subtype = subtype,
            stem = stem.trim().ifBlank { target.stem },
            optionsJson = options.filter { it.text.isNotBlank() }.takeIf { it.isNotEmpty() }
                ?.let(JsonCodec::encodeOptions),
            answer = answer?.trim()?.takeIf { it.isNotBlank() },
            analysis = analysis?.trim()?.takeIf { it.isNotBlank() },
            imagesJson = JsonCodec.encodeImages(images)
        )
        fun applyTransfer(q: Question): Question {
            if (q.id == updated.id) return updated
            val removed = removedFromSources[q.id] ?: return q
            val remaining = JsonCodec.decodeImages(q.imagesJson).filterNot { it in removed }
            return q.copy(imagesJson = JsonCodec.encodeImages(remaining))
        }
        questions = questions.map(::applyTransfer)
        sessionQueue = sessionQueue.map(::applyTransfer)
        val curSession = _state.value.session
        val stillHere = curSession?.question?.id == updated.id
        var nextCorrect = _state.value.correct
        val isObjective = updated.type == QuestionType.SINGLE ||
            updated.type == QuestionType.MULTIPLE ||
            updated.type == QuestionType.JUDGE
        val shouldRejudge = stillHere && _state.value.answered && isObjective
        val previousAnswer = roundAnswers[updated.id]
        val userAns = previousAnswer?.userAnswer ?: if (_state.value.selected.isNotEmpty()) {
            _state.value.selected.sorted().joinToString("")
        } else {
            _state.value.textInput.take(200)
        }
        if (shouldRejudge) {
            val hasAnswer = !updated.answer.isNullOrBlank()
            nextCorrect = if (hasAnswer) studyRepo.judge(updated, userAns) else null
            roundAnswers[updated.id] = previousAnswer?.copy(correct = nextCorrect)
                ?: RoundAnswer(userAns, nextCorrect, System.currentTimeMillis(), 0L)
            if (nextCorrect == false) roundWrongIds.add(updated.id) else roundWrongIds.remove(updated.id)
        }
        _state.value = _state.value.copy(
            session = curSession?.copy(
                question = curSession.question?.let(::applyTransfer),
                prevQuestion = curSession.prevQuestion?.let(::applyTransfer),
                nextQuestion = curSession.nextQuestion?.let(::applyTransfer)
            ),
            correct = if (shouldRejudge) nextCorrect else _state.value.correct,
            roundWrongCount = roundWrongIds.size,
            toast = "题目已保存"
        )
        viewModelScope.launch {
            withContext(NonCancellable) {
                bankRepo.saveQuestionWithImageTransfers(updated, removedFromSources)
                if (shouldRejudge) {
                    studyRepo.rejudgeRoundAnswer(
                        question = updated,
                        runId = curSession?.roundId,
                        correct = nextCorrect,
                        isRebrush = isWrongRebrushRound
                    )
                }
            }
        }
    }

    /** 添加带时间戳的题目笔记（按添加时间先后升序存放） */
    fun addNote(questionId: Long, content: String) {
        val text = content.trim()
        if (text.isEmpty()) return
        val q = questions.firstOrNull { it.id == questionId }
            ?: _state.value.session?.question?.takeIf { it.id == questionId }
            ?: return
        val existing = JsonCodec.decodeNotes(q.notesJson)
        val note = QuestionNote(content = text, createdAt = System.currentTimeMillis())
        persistNotes(q, existing + note, "笔记已保存")
    }

    fun updateNote(questionId: Long, noteId: String, newContent: String) {
        val text = newContent.trim()
        val q = questions.firstOrNull { it.id == questionId }
            ?: _state.value.session?.question?.takeIf { it.id == questionId }
            ?: return
        val existing = JsonCodec.decodeNotes(q.notesJson)
        val next = if (text.isEmpty()) {
            existing.filterNot { it.id == noteId }
        } else {
            existing.map { if (it.id == noteId) it.copy(content = text) else it }
        }
        persistNotes(q, next, if (text.isEmpty()) "笔记已删除" else "笔记已更新")
    }

    fun deleteNote(questionId: Long, noteId: String) {
        val q = questions.firstOrNull { it.id == questionId }
            ?: _state.value.session?.question?.takeIf { it.id == questionId }
            ?: return
        val next = JsonCodec.decodeNotes(q.notesJson).filterNot { it.id == noteId }
        persistNotes(q, next, "笔记已删除")
    }

    private fun persistNotes(q: Question, notes: List<QuestionNote>, toastMsg: String) {
        val updated = q.copy(notesJson = JsonCodec.encodeNotes(notes))
        questions = questions.map { if (it.id == updated.id) updated else it }
        sessionQueue = sessionQueue.map { if (it.id == updated.id) updated else it }
        val curSession = _state.value.session
        _state.value = _state.value.copy(
            session = curSession?.copy(
                question = if (curSession.question?.id == updated.id) updated else curSession.question,
                prevQuestion = if (curSession.prevQuestion?.id == updated.id) updated else curSession.prevQuestion,
                nextQuestion = if (curSession.nextQuestion?.id == updated.id) updated else curSession.nextQuestion
            ),
            toast = toastMsg
        )
        Haptics.click()
        viewModelScope.launch {
            withContext(NonCancellable) {
                bankRepo.updateQuestion(updated)
            }
        }
    }

    private fun beginCountdown(seconds: Int) {
        countdownJob?.cancel()
        _state.value = _state.value.copy(countdown = seconds)
        countdownJob = viewModelScope.launch {
            for (i in seconds downTo 1) {
                delay(1000)
                _state.value = _state.value.copy(countdown = i - 1)
            }
            next()
        }
    }

    fun pauseCountdown() {
        countdownJob?.cancel()
        _state.value = _state.value.copy(countdown = null)
    }

    /**
     * 深度解题：调 AI 详细分析，结果**替换原解析**并落库（deepSolved = true）。
     * 主部模型优先，没有配置模型时给明确提示。
     */
    fun deepSolve() {
        val s = _state.value
        val q = s.session?.question ?: return
        if (s.deepSolving) return
        _state.value = s.copy(deepSolving = true, deepError = null, deepStream = "", deepReasoning = "")
        Haptics.click()
        viewModelScope.launch {
            val result = requestDeepSolveWithRetry(q)
            result.fold(
                onSuccess = { payload ->
                    val analysis = payload.analysis?.takeIf { it.isNotBlank() }
                    if (analysis == null) {
                        _state.value = _state.value.copy(
                            deepSolving = false,
                            deepError = "模型未返回解析内容，请重试",
                            deepStream = "",
                            deepReasoning = ""
                        )
                    } else {
                        // 深度解题给出的答案回写为最终答案（与最初解析不一致时以它为准）
                        val updated = studyRepo.applyDeepSolve(q, analysis, payload.answer)
                        // 同步内存里的这道题，否则页面仍显示旧解析（deepSolve 后要立刻读到新内容）
                        questions = questions.map { if (it.id == updated.id) updated else it }
                        sessionQueue = sessionQueue.map { if (it.id == updated.id) updated else it }
                        // 只有还停在原来那道题时才回填，否则请求期间的切题会被旧结果覆盖
                        val stillHere = _state.value.session?.question?.id == q.id
                        _state.value = _state.value.copy(
                            deepSolving = false,
                            deepSolved = if (stillHere) true else _state.value.deepSolved,
                            deepError = null,
                            deepStream = "",
                            deepReasoning = "",
                            // 深度解题完成后**不要**自动弹出追问面板：解析刚生成，用户要先读。
                            // 追问入口常驻在解析下方（DeepSolveRow），想接着问点一下即可。
                            session = if (stillHere) {
                                _state.value.session?.copy(question = updated)
                            } else {
                                _state.value.session
                            }
                        )
                        Haptics.click()
                    }
                },
                onFailure = { e ->
                    _state.value = _state.value.copy(
                        deepSolving = false,
                        deepError = e.message?.take(120) ?: "深度解题失败",
                        // 失败时保留已收到的片段，用户能看到模型到底吐了什么，便于判断是否该重试
                        deepStream = _state.value.deepStream,
                        deepReasoning = _state.value.deepReasoning
                    )
                }
            )
        }
    }

    /**
     * 深度解题重试包装。
     *
     * 「概率性生成失败」的真实成因是一批**非确定性**失败：模型偶发返回空内容
     * （推理型模型把 token 先花在思考上，被 max_tokens 截断后 content 为空）、
     * 网关偶发 5xx / 连接被重置、长回答撞上读超时。这些全都换一次请求就能过，
     * 直接抛给用户就表现为「有时能生成、有时不能」。所以这里做 3 次带退避的重试，
     * 只对「确定不该重试」的错误（未配置模型、鉴权失败、参数错误）立即放弃。
     */
    private suspend fun requestDeepSolveWithRetry(q: Question): Result<DeepSolvePayload> {
        var lastError: Throwable? = null
        val delays = longArrayOf(0L, 900L, 2200L)
        for ((attempt, wait) in delays.withIndex()) {
            if (wait > 0) kotlinx.coroutines.delay(wait)
            // 每次重试都清空上一轮的流式片段，否则界面会把两次尝试的文字接在一起
            _state.value = _state.value.copy(deepStream = "", deepReasoning = "")
            val r = runCatching { requestDeepSolve(q) }
            val payload = r.getOrNull()
            if (payload != null && !payload.analysis.isNullOrBlank()) return r
            val err = r.exceptionOrNull()
                ?: IllegalStateException("模型未返回解析内容（第 ${attempt + 1} 次尝试）")
            lastError = err
            if (!isRetryable(err)) break
        }
        return Result.failure(lastError ?: IllegalStateException("深度解题失败"))
    }

    /** 鉴权 / 配置 / 参数类错误重试多少次都一样，立刻失败（省时也省钱） */
    private fun isRetryable(e: Throwable): Boolean {
        val msg = e.message.orEmpty()
        if (msg.contains("尚未配置 AI 模型")) return false
        if (msg.contains("HTTP 401") || msg.contains("HTTP 403")) return false
        if (msg.contains("HTTP 400") || msg.contains("HTTP 404") || msg.contains("HTTP 422")) return false
        if (msg.contains("无效") && msg.contains("API Key")) return false
        // 余额不足 / 鉴权失败这类错误重复请求没有意义
        if (msg.contains("Insufficient Balance") || msg.contains("insufficient_quota")) return false
        if (msg.contains("Authentication") || msg.contains("Unauthorized")) return false
        return true
    }

    private suspend fun requestDeepSolve(q: Question): DeepSolvePayload {
        val provider = resolveProvider()
        val options = com.examhelper.shua.data.model.JsonCodec.decodeOptions(q.optionsJson)
        val prompt = buildString {
            appendLine("题型：${typeCn(q.type)}" + (q.subtype?.let { "（$it）" } ?: ""))
            q.sharedStem?.takeIf { it.isNotBlank() }?.let { appendLine("【共用题干】$it") }
            appendLine("题干：${q.stem}")
            val sharedOpts = q.sharedOptionsJson?.let {
                com.examhelper.shua.data.model.JsonCodec.decodeOptions(it)
            }.orEmpty()
            if (sharedOpts.isNotEmpty()) {
                appendLine("【共用选项】" + sharedOpts.joinToString("；") { "${it.key}.${it.text}" })
            }
            if (options.isNotEmpty()) {
                appendLine("选项：" + options.joinToString("；") { "${it.key}.${it.text}" })
            }
            val bank = q.answer?.takeIf { it.isNotBlank() }
            if (bank != null) appendLine("题库给出的参考答案：$bank（如你认为有误，请在解析中明确指出）")
            q.analysis?.takeIf { it.isNotBlank() }?.let {
                appendLine("现有简析（供参考，可推翻）：${it.take(300)}")
            }
        }
        // 深度解题用「单题 Markdown」提示词（用户明确要求输出 Markdown，不再强制 JSON）。
        // 早先这里错把「批量生成答案」的自定义提示词（长度>200 即采用）拿来复用，
        // 而它要求模型输出 {"results":[...]}，解析成 DeepSolvePayload 时 analysis 必为 null，
        // 于是永远报「模型未返回解析内容」——那曾是该 bug 的根因。
        val system = com.examhelper.shua.data.llm.Prompts.DEEP_SOLVE_DEFAULT
        // 流式输出：推理型模型会先吐一段思维链（reasoning_content），正文随后逐字到达。
        // 之前是「等整包返回」，模型思考 1-3 分钟期间界面只有一个转圈，用户以为卡死；
        // 现在思考和正文都实时上屏，等待感显著下降，也不再需要靠「猜」判断是否在跑。
        //
        // 状态更新用 40ms 节流：SSE 每帧都写一次 StateFlow 会触发大量重组，
        // 在低端机上反而更卡；40ms≈25fps 的观感已经足够「逐字」。
        val streamBuf = StringBuilder()
        val reasoningBuf = StringBuilder()
        var lastPush = 0L
        fun push(force: Boolean = false) {
            val now = System.currentTimeMillis()
            if (!force && now - lastPush < 40L) return
            lastPush = now
            _state.value = _state.value.copy(
                deepStream = streamBuf.toString(),
                deepReasoning = reasoningBuf.toString()
            )
        }
        val result = llmClient.chatStream(
            provider = provider,
            systemPrompt = system,
            userPrompt = prompt,
            jsonMode = false,
            maxTokens = DEEP_SOLVE_MAX_TOKENS,
            // 深度解题是唯一「值得花思考」的场景：要推演病例、排除干扰项。
            // 强度读设置页（默认 Low）；关掉的话长解析更容易写全，但推理深度会降。
            reasoningEffort = appSettings.reasoningEffort,
            usageContext = com.examhelper.shua.data.llm.AiUsageContext(
                com.examhelper.shua.data.llm.AiUsageCategory.DEEP_SOLVE,
                "deep:${q.id}:${java.util.UUID.randomUUID()}"
            ),
            onReasoning = { delta ->
                reasoningBuf.append(delta)
                push()
            },
            onDelta = { delta ->
                streamBuf.append(delta)
                push()
            }
        )
        push(force = true)
        val payload = parseDeepSolve(result.content)
        // 被 max_tokens 截断时解析必然是残缺的，直接判失败让上层重试，
        // 绝不能把半截解析写库覆盖原解析（那比报错更糟，用户会以为解析就该这么短）。
        if (result.truncated && payload.analysis.isNullOrBlank()) {
            error("模型输出被长度限制截断，请重试")
        }
        return payload
    }

    /**
     * 容错解析深度解题返回。
     *
     * 模型（尤其非 DeepSeek 的兼容端点）常常不严格输出 {"analysis":...}：
     * 可能包在代码块里、可能输出 {"results":[{...}]}、也可能干脆只吐一段纯文本解析。
     * 这几种都要能取到解析，否则用户会反复看到「模型未返回解析内容」。
     */
    private val NL_JOIN = "\n"

    private fun parseDeepSolve(raw: String): DeepSolvePayload {
        val cleaned = raw.trim()
            .removePrefix("```markdown").removePrefix("```md").removePrefix("```")
            .removeSuffix("```").trim()
        if (cleaned.isEmpty()) return DeepSolvePayload(null, null, null)

        // 新格式（Markdown）：首行「答案：X」，其余整段是解析。
        // 但历史数据 / 部分兼容端点仍可能回 JSON，所以先试 JSON，再按 Markdown 解析。
        val start = cleaned.indexOfFirst { it == '{' || it == '[' }
        val end = maxOf(cleaned.lastIndexOf('}'), cleaned.lastIndexOf(']'))
        if (start >= 0 && end > start) {
            val body = cleaned.substring(start, end + 1)
            runCatching { json.decodeFromString<DeepSolvePayload>(body) }
                .getOrNull()
                ?.takeIf { !it.analysis.isNullOrBlank() }
                ?.let { return it }
            runCatching {
                json.decodeFromString<DeepSolveBatchPayload>(body).results.firstOrNull()
            }.getOrNull()
                ?.takeIf { !it.analysis.isNullOrBlank() }
                ?.let { return it }
        }

        // Markdown 正文：取首行的「答案：…」，剩下的作为解析
        val lines = cleaned.lines()
        val answerRe = Regex("""^\s*(?:\*\*)?(?:最终)?答案(?:\*\*)?\s*[:：]\s*(.+)$""")
        var answer: String? = null
        var consumed = 0
        for ((idx, line) in lines.withIndex()) {
            if (line.isBlank()) {
                if (answer != null) { consumed = idx + 1; break }
                continue
            }
            val m = answerRe.find(line)
            if (m != null) {
                answer = m.groupValues[1].trim().trim('*', ' ', '`', '。')
                consumed = idx + 1
                break
            }
            // 首行不是答案行，说明模型没按格式走，整段当解析
            break
        }
        val body = lines.drop(consumed).joinToString(NL_JOIN).trim().ifBlank { cleaned }
        return DeepSolvePayload(
            answer = answer?.takeIf { it.isNotBlank() },
            analysis = body.takeIf { it.isNotBlank() },
            confidence = null
        )
    }

    // ------------------------------------------------------------------
    // 问 AI：做题页常驻入口 + 深度解题后的连续追问
    // ------------------------------------------------------------------

    /** 幂等关闭追问面板 */
    fun closeAsk() {
        val s = _state.value
        if (s.askOpen || s.askError != null) {
            _state.value = s.copy(askOpen = false, askError = null)
        }
    }

    /** 展开 / 收起追问面板；未配置模型且无历史对话时直接提示而不弹窗 */
    fun toggleAsk() {
        val s = _state.value
        // 收起永远允许（哪怕题目已经切换/卸载），否则面板会卡在屏幕上关不掉
        if (s.askOpen) {
            closeAsk()
            return
        }
        if (s.session?.question == null || openingAsk) return
        openingAsk = true
        viewModelScope.launch {
            try {
                val provider = runCatching { resolveProvider() }.getOrNull()
                val cur = _state.value
                if (cur.session?.question == null || cur.askOpen) return@launch
                if (provider == null) {
                    if (cur.chat.isEmpty()) {
                        _state.value = cur.copy(
                            askModelName = "未配置模型",
                            toast = "尚未配置 AI 模型，请先到设置页添加"
                        )
                    } else {
                        _state.value = cur.copy(
                            askOpen = true,
                            askModelName = "未配置模型",
                            askError = "尚未配置 AI 模型，请先到设置页添加"
                        )
                    }
                } else {
                    _state.value = cur.copy(
                        askOpen = true,
                        askError = null,
                        askModelName = "${provider.name} · ${provider.model}"
                    )
                }
            } finally {
                openingAsk = false
            }
        }
    }

    /**
     * 向模型追问当前题目。
     *
     * 上下文 = 系统提示（追问专用）+ 题目全文（题干/选项/参考答案/解析）+ 已有对话轮次，
     * 这样连续追问能接着上一轮说，而不是每问一次都从零开始。
     * 默认使用主部模型（未设置主部时退化为第一个启用中的模型）。
     */
    fun ask(userText: String) {
        val text = userText.trim()
        if (text.isEmpty()) return
        val s = _state.value
        val q = s.session?.question ?: return
        if (s.asking) return
        if (!activeAskQuestions.add(q.id)) return

        val userTurn = ChatTurn("user", text)
        val history = s.chat + userTurn
        val revision = askRevisions.begin(q.id)
        _state.value = s.copy(chat = history, asking = true, askError = null, askOpen = true, askStream = "")
        Haptics.click()
        // 记下提问时的题目 id：请求途中切题的话，回答不能落到新题目头上
        val askedForId = q.id
        viewModelScope.launch {
            try {
                // 用户问题先落库；即使随后切题或请求失败，也不会丢提问。
                withContext(NonCancellable) { studyRepo.saveChat(q.id, history) }
                val buf = StringBuilder()
                var lastPush = 0L
                fun push(force: Boolean = false) {
                    val now = System.currentTimeMillis()
                    if (!force && now - lastPush < 40L) return
                    lastPush = now
                    if (!askRevisions.isCurrent(q.id, revision)) return
                    if (_state.value.session?.question?.id != askedForId) return
                    _state.value = _state.value.copy(askStream = buf.toString())
                }
                runCatching {
                    requestAsk(q, history) { delta ->
                        buf.append(delta)
                        push()
                    }
                }.fold(
                    onSuccess = { reply ->
                        if (askRevisions.isCurrent(q.id, revision)) {
                            val assistantTurn = ChatTurn("assistant", reply)
                            withContext(NonCancellable) {
                                studyRepo.saveChat(q.id, history + assistantTurn)
                            }
                            if (_state.value.session?.question?.id == askedForId) {
                                _state.value = _state.value.copy(
                                    chat = history + assistantTurn,
                                    asking = false,
                                    askError = null,
                                    askStream = ""
                                )
                            }
                        }
                    },
                    onFailure = { e ->
                        if (_state.value.session?.question?.id != askedForId) return@fold
                        // 失败时把这条提问留在列表里（用户能改改再问），并给出原因
                        _state.value = _state.value.copy(
                            asking = false,
                            askError = e.message?.take(140) ?: "追问失败，请重试",
                            askStream = ""
                        )
                    }
                )
            } finally {
                activeAskQuestions.remove(q.id)
                if (_state.value.session?.question?.id == askedForId) {
                    _state.value = _state.value.copy(asking = false, askStream = "")
                }
            }
        }
    }

    /** 清空当前题目的追问记录 */
    fun clearAsk() {
        Haptics.click()
        val q = _state.value.session?.question
        q?.let {
            askRevisions.invalidate(it.id)
            askBaseContexts.remove(it.id)
        }
        _state.value = _state.value.copy(chat = emptyList(), askError = null)
        if (q != null) {
            viewModelScope.launch(NonCancellable) {
                studyRepo.saveChat(q.id, emptyList())
            }
        }
    }

    /** 冻结同一道题的首轮题目上下文，确保多轮追问前缀完全稳定 */
    private val askBaseContexts = mutableMapOf<Long, String>()

    /** 当前题目 + 对话轮次 → 消息列表（流式：边收边通过 [onDelta] 上屏） */
    private suspend fun requestAsk(
        q: Question,
        history: List<ChatTurn>,
        onDelta: (String) -> Unit = {}
    ): String {
        val provider = resolveProvider()
        val baseContext = askBaseContexts.getOrPut(q.id) { buildBaseAskContext(q) }
        val statusDelta = buildAskStatusDelta(q, baseContext)
        val messages = buildAskMessages(baseContext, history, statusDelta)
        return llmClient.chatStreamMessages(
            provider = provider,
            messages = messages,
            jsonMode = false,
            maxTokens = 1500,
            // 追问 AI 是简短问答，跟深度解题同档（默认 Low）。
            // 1500 的输出预算经不起 high 的思考开销，开了反而容易答到一半就截断。
            reasoningEffort = appSettings.reasoningEffort,
            usageContext = com.examhelper.shua.data.llm.AiUsageContext(
                com.examhelper.shua.data.llm.AiUsageCategory.ASK_AI,
                "ask:${q.id}:${java.util.UUID.randomUUID()}"
            ),
            onDelta = onDelta
        ).content.trim()
    }

    private fun buildBaseAskContext(q: Question): String = buildString {
        appendLine("【当前题目】")
        appendLine("题型：${typeCn(q.type)}" + (q.subtype?.let { "（$it）" } ?: ""))
        q.sharedStem?.takeIf { it.isNotBlank() }?.let { appendLine("共用题干：$it") }
        appendLine("题干：${q.stem}")
        val opts = com.examhelper.shua.data.model.JsonCodec.decodeOptions(q.optionsJson)
        val sharedOpts = com.examhelper.shua.data.model.JsonCodec.decodeOptions(q.sharedOptionsJson)
        if (sharedOpts.isNotEmpty()) {
            appendLine("共用选项：" + sharedOpts.joinToString("；") { "${it.key}.${it.text}" })
        }
        if (opts.isNotEmpty()) {
            appendLine("选项：" + opts.joinToString("；") { "${it.key}.${it.text}" })
        }
        q.answer?.takeIf { it.isNotBlank() }?.let { appendLine("参考答案：$it") }
        q.aiAnswer?.takeIf { it.isNotBlank() && !q.answerVerified }?.let { appendLine("AI 给出但存疑的答案：$it") }
        q.analysis?.takeIf { it.isNotBlank() }?.let { appendLine("现有解析：${it.take(1200)}") }
        val picked = _state.value.selected.sorted().joinToString("")
        if (_state.value.answered) {
            appendLine("学生的作答：${picked.ifBlank { _state.value.textInput.take(120) }}")
            _state.value.correct?.let { appendLine(if (it) "作答结果：正确" else "作答结果：错误") }
        }
    }

    private fun buildAskStatusDelta(q: Question, baseContext: String): String? {
        val parts = mutableListOf<String>()
        val analysisLine = q.analysis?.takeIf { it.isNotBlank() }?.let { "现有解析：${it.take(1200)}" }
        if (analysisLine != null && !baseContext.contains(analysisLine)) {
            parts += analysisLine
        }
        if (_state.value.answered && !baseContext.contains("学生的作答：")) {
            val picked = _state.value.selected.sorted().joinToString("")
            parts += "学生的作答：${picked.ifBlank { _state.value.textInput.take(120) }}"
            _state.value.correct?.let { parts += if (it) "作答结果：正确" else "作答结果：错误" }
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }

    /** 主部模型优先；没配主部时退化为第一个启用中的模型 */
    private suspend fun resolveProvider(): com.examhelper.shua.data.db.LlmProvider {
        return providerDao.getPrimary()
            ?: providerDao.observeAll().first().firstOrNull { it.enabled }
            ?: error("尚未配置 AI 模型，请到设置页添加")
    }

    /** 读出追踪模型名给面板显示（失败不影响提问） */
    private suspend fun resolveModelName(): String? =
        runCatching { resolveProvider().let { "${it.name} · ${it.model}" } }.getOrNull()

    private fun typeCn(t: com.examhelper.shua.data.db.QuestionType): String = when (t) {
        com.examhelper.shua.data.db.QuestionType.SINGLE -> "单选题"
        com.examhelper.shua.data.db.QuestionType.MULTIPLE -> "多选题"
        com.examhelper.shua.data.db.QuestionType.JUDGE -> "判断题"
        com.examhelper.shua.data.db.QuestionType.FILL -> "填空题"
        com.examhelper.shua.data.db.QuestionType.SHORT_ANSWER -> "简答题"
        com.examhelper.shua.data.db.QuestionType.TERM -> "名词解释题"
    }

    companion object {
        internal enum class StreakTier(val minStreak: Int, val label: String) {
            NONE(0, ""),
            TIER_1(3, "手感火热"),
            TIER_2(10, "火力全开"),
            TIER_3(20, "势不可挡"),
            TIER_4(30, "超神连击")
        }

        internal fun resolveStreakTier(streak: Int): StreakTier = when {
            streak >= 30 -> StreakTier.TIER_4
            streak >= 20 -> StreakTier.TIER_3
            streak >= 10 -> StreakTier.TIER_2
            streak >= 3 -> StreakTier.TIER_1
            else -> StreakTier.NONE
        }

        internal data class StreakState(
            val streak: Int = 0,
            val shieldCount: Int = 0,
            val lastShieldSaved: Boolean = false
        )

        internal fun advanceStreak(current: StreakState, correct: Boolean?): Pair<StreakState, Int?> = when (correct) {
            null -> current.copy(lastShieldSaved = false) to null
            true -> {
                val next = current.streak + 1
                val milestone = resolveStreakMilestone(next)
                val earned = if (next >= 5 && next % 5 == 0) 1 else 0
                StreakState(
                    streak = next,
                    shieldCount = current.shieldCount + earned,
                    lastShieldSaved = false
                ) to milestone
            }
            false -> {
                if (current.shieldCount > 0) {
                    StreakState(
                        streak = current.streak,
                        shieldCount = current.shieldCount - 1,
                        lastShieldSaved = true
                    ) to null
                } else {
                    StreakState() to null
                }
            }
        }

        /** 连对里程碑：3 题、5 题及后续每逢 5 的倍数（10/15/...） */
        internal fun resolveStreakMilestone(streak: Int): Int? = when {
            streak == 3 -> 3
            streak >= 5 && streak % 5 == 0 -> streak
            else -> null
        }

        internal fun buildAskMessages(
            baseContext: String,
            history: List<ChatTurn>,
            statusDelta: String? = null
        ): List<com.examhelper.shua.data.llm.ChatMessage> = buildList {
            add(com.examhelper.shua.data.llm.ChatMessage("system", com.examhelper.shua.data.llm.Prompts.ASK_DEFAULT))
            if (history.isEmpty()) {
                add(com.examhelper.shua.data.llm.ChatMessage("user", baseContext))
                return@buildList
            }
            history.forEachIndexed { idx, turn ->
                val role = if (turn.isUser) "user" else "assistant"
                val baseText = if (idx == 0 && turn.isUser) {
                    "$baseContext\n\n【学生提问】\n${turn.text}"
                } else {
                    turn.text
                }
                val finalText = if (idx == history.lastIndex && turn.isUser && !statusDelta.isNullOrBlank()) {
                    "$baseText\n\n【最新作答状态】\n$statusDelta"
                } else {
                    baseText
                }
                add(com.examhelper.shua.data.llm.ChatMessage(role, finalText))
            }
        }
    }
}
