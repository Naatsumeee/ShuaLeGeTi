package com.examhelper.shua.data.repo

import com.examhelper.shua.data.db.AppDatabase
import com.examhelper.shua.data.db.AttemptRecord
import com.examhelper.shua.data.db.FavoriteRecord
import com.examhelper.shua.data.db.Question
import com.examhelper.shua.data.db.RecordDao
import com.examhelper.shua.data.db.StudyMode
import com.examhelper.shua.data.db.StudyProgress
import com.examhelper.shua.data.db.ProgressDao
import com.examhelper.shua.data.model.JsonCodec
import com.examhelper.shua.data.settings.SettingsStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import java.util.UUID

/** 学习会话状态：当前应展示的题目与游标信息 */
data class StudySession(
    val mode: StudyMode,
    val roundId: String,
    val question: Question?,
    val indexInQueue: Int,   // 当前第几题（1-based 展示用）
    val total: Int,
    val doneCount: Int,      // 已完成数
    val finished: Boolean,
    /** 上一题（用于左右连续滑动的左邻卡片；没有则 null） */
    val prevQuestion: Question? = null,
    /** 下一题（右邻卡片） */
    val nextQuestion: Question? = null,
    /** 当前轮次锁定后的完整有序题目列表（供同步切题与答题卡使用） */
    val queueQuestions: List<Question> = emptyList()
)

data class RoundAnswer(
    val userAnswer: String,
    val correct: Boolean?,
    val answeredAt: Long,
    val attemptId: Long
)

internal fun latestAnswerMap(records: List<AttemptRecord>): Map<Long, RoundAnswer> =
    records.groupBy { it.questionId }.mapValues { (_, rows) ->
        val latest = rows.maxWith(compareBy<AttemptRecord> { it.answeredAt }.thenBy { it.id })
        RoundAnswer(
            userAnswer = latest.userAnswer,
            correct = latest.correct.takeIf { latest.correctKnown },
            answeredAt = latest.answeredAt,
            attemptId = latest.id
        )
    }

class StudyRepository(
    private val db: AppDatabase,
    private val progressDao: ProgressDao = db.progressDao(),
    private val recordDao: RecordDao = db.recordDao(),
    private val bankRepo: BankRepository = BankRepository(db),
    private val settingsStore: SettingsStore? = null
) {
    private suspend fun resolveMasteryThreshold(override: Int? = null): Int =
        (override ?: settingsStore?.settings?.first()?.wrongMasteryThreshold ?: 1).coerceIn(1, 5)
    private val json = Json { ignoreUnknownKeys = true }

    fun observeWrongBook() = recordDao.observeWrongBook()
    fun observeMasteredWrong() = recordDao.observeMasteredWrong()
    /** 重点标记的错题：错题本里单独成组复刷 */
    fun observeFlaggedWrong() = recordDao.observeFlaggedWrong()
    fun observeFavorites() = recordDao.observeFavorites()
    fun observeTodayStats() = recordDao.observeAttemptCountSince(startOfToday())
    fun observeTotalStats() = recordDao.observeTotalAttempts()

    /** 确保某模式进度存在；筛选条件变化时自动重置；随机巩固首次进入生成乱序队列 */
    suspend fun ensureProgress(
        bankId: Long,
        mode: StudyMode,
        questionIds: List<Long>,
        filterJson: String? = null
    ): StudyProgress {
        val existing = progressDao.get(bankId, mode)
        if (existing != null && existing.filterJson == filterJson &&
            !(mode == StudyMode.RANDOM && existing.randomOrderJson == null)
        ) {
            if (existing.roundId != null && existing.lockedQuestionIdsJson != null) return existing
            val upgraded = existing.copy(
                roundId = existing.roundId ?: UUID.randomUUID().toString(),
                lockedQuestionIdsJson = existing.lockedQuestionIdsJson ?: JsonCodec.encodeIdList(questionIds),
                updatedAt = System.currentTimeMillis()
            )
            progressDao.upsert(upgraded)
            return upgraded
        }
        val roundId = UUID.randomUUID().toString()
        val fresh = if (mode == StudyMode.RANDOM) {
            val picked = pickRandomIds(questionIds, filterJson)
            val lockedJson = JsonCodec.encodeIdList(picked)
            StudyProgress(
                bankId = bankId, mode = mode, filterJson = filterJson,
                randomOrderJson = lockedJson,
                roundId = roundId,
                lockedQuestionIdsJson = lockedJson
            )
        } else {
            val lockedJson = JsonCodec.encodeIdList(questionIds)
            StudyProgress(
                bankId = bankId,
                mode = mode,
                filterJson = filterJson,
                roundId = roundId,
                lockedQuestionIdsJson = lockedJson
            )
        }
        progressDao.upsert(fresh)
        return fresh
    }

    private fun pickRandomIds(questionIds: List<Long>, filterJson: String?): List<Long> {
        val shuffled = questionIds.shuffled()
        val limit = com.examhelper.shua.data.model.StudyFilter.fromFingerprint(filterJson)?.limit
        return if (limit != null && limit > 0) shuffled.take(limit) else shuffled
    }

    /** 取当前会话状态 */
    suspend fun currentSession(
        bankId: Long,
        mode: StudyMode,
        questions: List<Question>,
        filterJson: String? = null
    ): StudySession {
        val progress = ensureProgress(bankId, mode, questions.map { it.id }, filterJson)
        val roundId = requireNotNull(progress.roundId)
        val initialById = questions.associateBy { it.id }
        val lockedIds = JsonCodec.decodeIdList(progress.lockedQuestionIdsJson)
        val order = if (mode == StudyMode.RANDOM) JsonCodec.decodeIdList(progress.randomOrderJson) else emptyList()
        val missingIds = (lockedIds + order).distinct().filter { it !in initialById }
        val byId = if (missingIds.isEmpty()) {
            initialById
        } else {
            initialById + bankRepo.getQuestionsByIds(missingIds).associateBy { it.id }
        }
        val queueQuestions = if (lockedIds.isNotEmpty()) {
            lockedIds.mapNotNull(byId::get).ifEmpty { questions }
        } else {
            questions
        }
        return when (mode) {
            StudyMode.RANDOM -> {
                val randomQuestions = order.mapNotNull(byId::get)
                val cursor = progress.randomCursor.coerceIn(0, order.size)
                StudySession(
                    mode = mode,
                    roundId = roundId,
                    question = order.getOrNull(cursor)?.let(byId::get),
                    indexInQueue = cursor + 1,
                    total = order.size,
                    doneCount = cursor,
                    finished = cursor >= order.size,
                    prevQuestion = order.getOrNull(cursor - 1)?.let(byId::get),
                    nextQuestion = order.getOrNull(cursor + 1)?.let(byId::get),
                    queueQuestions = randomQuestions
                )
            }
            else -> {
                val index = progress.currentIndex.coerceIn(0, queueQuestions.size)
                StudySession(
                    mode = mode,
                    roundId = roundId,
                    question = queueQuestions.getOrNull(index),
                    indexInQueue = index + 1,
                    total = queueQuestions.size,
                    doneCount = index,
                    finished = index >= queueQuestions.size,
                    prevQuestion = queueQuestions.getOrNull(index - 1),
                    nextQuestion = queueQuestions.getOrNull(index + 1),
                    queueQuestions = queueQuestions
                )
            }
        }
    }

    /** 判分（填空/简答由界面自评，不走这里） */
    fun judge(question: Question, userAnswer: String): Boolean = judgeAnswer(question, userAnswer)

    suspend fun submitAnswer(
        question: Question,
        mode: StudyMode,
        userAnswer: String,
        correct: Boolean,
        correctKnown: Boolean = true,
        selfRated: Boolean = false,
        runId: String? = null,
        durationMs: Long? = null,
        deferMastered: Boolean = false,
        isRebrush: Boolean = false,
        masteryThreshold: Int? = null,
        autoKill: Boolean = false
    ) {
        val existing = recordDao.getWrong(question.id)
        val threshold = resolveMasteryThreshold(masteryThreshold)
        recordDao.submitAnswer(
            AttemptRecord(
                // 题目自己的 bankId 才是学习记录的真实归属。题库组只是聚合入口，
                // 从「全题库组」作答时也必须落到题目所在的子题库，错题本/统计才不会串组。
                bankId = question.bankId,
                questionId = question.id,
                mode = mode,
                userAnswer = userAnswer,
                correct = correct,
                correctKnown = correctKnown,
                selfRated = selfRated,
                runId = runId,
                durationMs = durationMs
            ),
            existing,
            deferMastered = deferMastered,
            isRebrush = isRebrush,
            masteryThreshold = threshold,
            autoKill = autoKill && !question.answer.isNullOrBlank()
        )
        // AI 出题绑定知识库节点时，普通做题与测试模式作答后自动累计回写节点掌握度
        if (correctKnown && !question.knowledgeNodeIdsJson.isNullOrBlank()) {
            val nodeIds = JsonCodec.decodeIdList(question.knowledgeNodeIdsJson)
            if (nodeIds.isNotEmpty()) {
                val now = System.currentTimeMillis()
                val kDao = db.knowledgeDao()
                nodeIds.forEach { nid ->
                    kDao.addNodeMastery(
                        nodeId = nid,
                        correctDelta = if (correct) 1 else 0,
                        totalDelta = 1,
                        practicedAt = now
                    )
                }
            }
        }
    }

    /** 本轮错题重刷全部完成后，统一按掌握阈值推进本轮最终答对的错题连对数/已掌握状态 */
    suspend fun finalizeRoundMastered(questionIds: List<Long>, masteryThreshold: Int? = null) {
        if (questionIds.isNotEmpty()) {
            recordDao.recordRoundCorrectBatch(questionIds, resolveMasteryThreshold(masteryThreshold))
        }
    }

    /** 做题页编辑题目后，按新答案/题型同步更新当前轮次最新一条作答记录与错题状态 */
    suspend fun rejudgeRoundAnswer(
        question: Question,
        runId: String?,
        correct: Boolean?,
        isRebrush: Boolean
    ) {
        val known = correct != null
        val isCorrect = correct == true
        if (runId != null) {
            val latest = recordDao.latestAttemptInRun(runId, question.id)
            if (latest != null) {
                recordDao.updateAttemptResult(latest.id, isCorrect, known)
            }
        }
        if (!known) return
        val existing = recordDao.getWrong(question.id)
        if (!isCorrect) {
            if (existing != null) {
                recordDao.upsertWrong(
                    existing.copy(
                        lastWrongAt = System.currentTimeMillis(),
                        mastered = false,
                        rebrushFailed = existing.rebrushFailed || isRebrush,
                        correctStreak = 0
                    )
                )
            } else {
                recordDao.upsertWrong(
                    com.examhelper.shua.data.db.WrongRecord(
                        questionId = question.id,
                        bankId = question.bankId,
                        wrongCount = 1,
                        lastWrongAt = System.currentTimeMillis(),
                        rebrushFailed = isRebrush,
                        correctStreak = 0
                    )
                )
            }
        } else if (existing != null && !isRebrush && !existing.mastered) {
            recordDao.recordRoundCorrectBatch(listOf(question.id), resolveMasteryThreshold())
        }
    }

    suspend fun latestAnswersByRound(runId: String): Map<Long, RoundAnswer> =
        latestAnswerMap(recordDao.getByRun(runId))

    /** 测试模式报告数据 */
    suspend fun examReport(runId: String): ExamReport? {
        val records = recordDao.getByRun(runId)
        if (records.isEmpty()) return null
        val questions = bankRepo.getQuestionsByIds(records.map { it.questionId }).associateBy { it.id }
        val details = records.mapNotNull { r ->
            questions[r.questionId]?.let { q ->
                ExamItem(
                    question = q,
                    userAnswer = r.userAnswer,
                    correct = r.correct,
                    durationMs = r.durationMs
                )
            }
        }
        val totalDuration = records.sumOf { it.durationMs ?: 0L }
        val chapterStats = details.groupBy { it.question.chapter ?: "未分章" }.map { (chapter, items) ->
            ChapterStat(chapter, items.size, items.count { it.correct })
        }
        return ExamReport(
            runId = runId,
            bankId = records.first().bankId,
            total = details.size,
            correctCount = details.count { it.correct },
            totalDurationMs = totalDuration,
            chapterStats = chapterStats.sortedByDescending { it.total },
            items = details
        )
    }

    data class ExamItem(
        val question: Question,
        val userAnswer: String,
        val correct: Boolean,
        val durationMs: Long?
    )

    data class ChapterStat(val chapter: String, val total: Int, val correct: Int)

    data class ExamReport(
        val runId: String,
        val bankId: Long,
        val total: Int,
        val correctCount: Int,
        val totalDurationMs: Long,
        val chapterStats: List<ChapterStat>,
        val items: List<ExamItem>
    )

    /** 前进到下一题；随机巩固推进 cursor，其余推进 index */
    suspend fun advance(bankId: Long, mode: StudyMode) {
        val p = progressDao.get(bankId, mode) ?: return
        progressDao.upsert(
            when (mode) {
                StudyMode.RANDOM -> p.copy(randomCursor = p.randomCursor + 1, updatedAt = System.currentTimeMillis())
                else -> p.copy(currentIndex = p.currentIndex + 1, updatedAt = System.currentTimeMillis())
            }
        )
    }

    /**
     * 本轮结束：直接删掉这条进度记录。
     *
     * 为什么不是「置 0 重来」——置 0 会让范围页立刻又出现一条
     * 「第 1 / 30 题 · 继续」，用户以为还留着上一轮；删掉才是真的干净。
     * 筛选条件指纹随之消失，下次进来按当前筛选重建，行为可预期。
     */
    suspend fun clearRound(bankId: Long, mode: StudyMode) {
        progressDao.deleteOne(bankId, mode)
    }

    /** 随机巩固重置（重新乱序） */
    suspend fun resetRandom(bankId: Long, questionIds: List<Long>) {
        val lockedJson = JsonCodec.encodeIdList(questionIds.shuffled())
        progressDao.upsert(
            StudyProgress(
                bankId = bankId,
                mode = StudyMode.RANDOM,
                randomOrderJson = lockedJson,
                randomCursor = 0,
                roundId = UUID.randomUUID().toString(),
                lockedQuestionIdsJson = lockedJson
            )
        )
    }

    /** 原地开始新一轮，保留当前筛选条件但换 roundId，不能恢复上一轮作答。 */
    suspend fun startNewRound(bankId: Long, mode: StudyMode, questionIds: List<Long>) {
        val existing = progressDao.get(bankId, mode)
        val pickedIds = if (mode == StudyMode.RANDOM) {
            pickRandomIds(questionIds, existing?.filterJson)
        } else {
            questionIds
        }
        val lockedJson = JsonCodec.encodeIdList(pickedIds)
        progressDao.upsert(
            StudyProgress(
                bankId = bankId,
                mode = mode,
                currentIndex = 0,
                randomOrderJson = if (mode == StudyMode.RANDOM) {
                    lockedJson
                } else {
                    existing?.randomOrderJson
                },
                randomCursor = 0,
                filterJson = existing?.filterJson,
                roundId = UUID.randomUUID().toString(),
                updatedAt = System.currentTimeMillis(),
                lockedQuestionIdsJson = lockedJson
            )
        )
    }

    /** 跳回上一题/指定题（顺序类与随机模式均支持） */
    suspend fun seek(bankId: Long, mode: StudyMode, index: Int) {
        val p = progressDao.get(bankId, mode) ?: return
        val safeIdx = index.coerceAtLeast(0)
        progressDao.upsert(
            when (mode) {
                StudyMode.RANDOM -> p.copy(randomCursor = safeIdx, updatedAt = System.currentTimeMillis())
                else -> p.copy(currentIndex = safeIdx, updatedAt = System.currentTimeMillis())
            }
        )
    }

    /** 作答即刷新该模式的最近活动时间，保证「上次进度」的时间戳真实可信 */
    suspend fun touchProgress(bankId: Long, mode: StudyMode) {
        progressDao.touch(bankId, mode, System.currentTimeMillis())
    }

    /** 清掉某模式进度（「重新开始 / 忽略」用） */
    suspend fun resetProgress(bankId: Long, mode: StudyMode) {
        progressDao.deleteOne(bankId, mode)
    }

    /**
     * 开一条「刷本轮错题」子进度：游标归零、指纹指向错题集合。
     *
     * 指纹换掉是必须的——否则 ensureProgress 会认为筛选条件没变，直接复用
     * 原整轮进度（游标已在队尾），点进去就是个空完成页。
     */
    suspend fun resetRoundWrong(
        bankId: Long,
        mode: StudyMode,
        filterKey: String,
        questionIds: List<Long> = emptyList()
    ) {
        progressDao.upsert(
            StudyProgress(
                bankId = bankId,
                mode = mode,
                filterJson = filterKey,
                currentIndex = 0,
                randomOrderJson = if (mode == StudyMode.RANDOM) JsonCodec.encodeIdList(questionIds.shuffled()) else null,
                randomCursor = 0,
                roundId = UUID.randomUUID().toString(),
                lockedQuestionIdsJson = if (questionIds.isNotEmpty()) JsonCodec.encodeIdList(questionIds) else null
            )
        )
    }

    /** 一条可恢复的学习进度，「回到上次进度」列表用 */
    data class SavedProgress(
        val mode: StudyMode,
        /** 当前第几题（1-based） */
        val position: Int,
        val total: Int,
        /** 所在章节（无章节时为空） */
        val chapter: String?,
        val updatedAt: Long,
        val filterJson: String?
    ) {
        val hasRealProgress: Boolean get() = position > 1 || total > 0
    }

    /**
     * 该题库下所有"做了一半"的模式进度，按最近活动倒序。
     * 只有真的往前走过（position > 1）才算可恢复，避免刚进入就提示。
     */
    suspend fun savedProgress(bankId: Long, filterJson: String? = null): List<SavedProgress> {
        return progressDao.allByBank(bankId)
            .mapNotNull { savedProgressFor(bankId, it) }
            .sortedByDescending { it.updatedAt }
    }

    fun observeSavedProgress(bankId: Long): Flow<List<SavedProgress>> =
        progressDao.observeAllByBank(bankId).map { rows ->
            rows.mapNotNull { savedProgressFor(bankId, it) }
                .sortedByDescending { it.updatedAt }
        }

    private suspend fun savedProgressFor(bankId: Long, row: StudyProgress): SavedProgress? {
        if (row.filterJson?.contains("\"roundWrong\"") == true) return null
        val questions = filteredQuestions(
            bankId,
            com.examhelper.shua.data.model.StudyFilter.fromFingerprint(row.filterJson)
        )
        val randomOrder = if (row.mode == StudyMode.RANDOM) {
            JsonCodec.decodeIdList(row.randomOrderJson)
        } else emptyList()
        val total = if (row.mode == StudyMode.RANDOM) {
            randomOrder.size
        } else {
            questions.size
        }
        val position = if (row.mode == StudyMode.RANDOM) row.randomCursor + 1 else row.currentIndex + 1
        if (position <= 1) return null
        if (total > 0 && position > total) return null
        val currentQuestion = if (row.mode == StudyMode.RANDOM) {
            val id = randomOrder.getOrNull(row.randomCursor)
            if (id != null) questions.firstOrNull { it.id == id } else null
        } else {
            questions.getOrNull(position - 1)
        }
        val chapter = currentQuestion?.chapter?.takeIf { it.isNotBlank() }
        return SavedProgress(
            mode = row.mode,
            position = position.coerceAtMost(total.coerceAtLeast(position)),
            total = total,
            chapter = chapter,
            updatedAt = row.updatedAt,
            filterJson = row.filterJson
        )
    }

    suspend fun toggleFavorite(question: Question): Boolean {
        val existing = recordDao.getFavorite(question.id)
        return if (existing != null) {
            recordDao.removeFavorite(question.id)
            false
        } else {
            recordDao.addFavorite(FavoriteRecord(questionId = question.id, bankId = question.bankId))
            true
        }
    }

    suspend fun isFavorite(questionId: Long): Boolean = recordDao.getFavorite(questionId) != null

    suspend fun saveChat(questionId: Long, turns: List<com.examhelper.shua.data.model.ChatTurn>) {
        db.questionDao().updateAskChat(
            questionId,
            turns.takeIf { it.isNotEmpty() }?.let(JsonCodec::encodeChat)
        )
    }

    fun loadChat(question: Question): List<com.examhelper.shua.data.model.ChatTurn> =
        JsonCodec.decodeChat(question.askChatJson)

    /** 该题最近一次作答（用于「划回已做题不重复作答」） */
    suspend fun latestAttempt(questionId: Long) = recordDao.latestAttempt(questionId)

    /**
     * 深度解题：把详细解析写回题目，并标记 deepSolved。
     *
     * 除了替换解析，**还要把 AI 给出的答案回写为最终答案**（用户明确要求）：
     * 深度解题往往能纠正批量生成阶段的错判，若最终答案与最初解析给出的答案不一致，
     * 应以深度解题的结论为准，并把旧答案留在 originalAnswer 里供对照，
     * 避免出现「解析说选 A、参考答案却还写着 B」这种自相矛盾的展示。
     */
    suspend fun applyDeepSolve(
        question: Question,
        analysis: String,
        deepAnswer: String? = null
    ): Question {
        val rawNewAnswer = deepAnswer?.trim()?.takeIf { it.isNotEmpty() }
        val newAnswer = if (question.type == com.examhelper.shua.data.db.QuestionType.JUDGE && rawNewAnswer != null) {
            com.examhelper.shua.data.model.JudgeOptions.letterFor(rawNewAnswer) ?: rawNewAnswer
        } else rawNewAnswer
        // 题库原答案（权威旁证）：优先取已存的 originalAnswer（生成阶段与 AI 冲突时留下的），
        // 其次取「已核对过与题库一致」的当前答案。二者都没有说明题库本来就没答案。
        val bankAnswer = question.originalAnswer?.takeIf { it.isNotBlank() }
            ?: question.answer?.takeIf { it.isNotBlank() && question.answerVerified }
        val sameAsBank = newAnswer != null && bankAnswer != null &&
            com.examhelper.shua.data.generate.AnswerGenerator.answersMatch(bankAnswer, newAnswer, question.type)
        val conflict = newAnswer != null && bankAnswer != null && !sameAsBank
        val updated = question.copy(
            analysis = analysis,
            deepSolved = true,
            minimalSolved = false,
            // 深度解题的结论作为最终答案（用户明确要求：与最初解析不一致时以它为准）
            answer = newAnswer ?: question.answer,
            aiAnswer = newAnswer ?: question.aiAnswer,
            // 与题库原答案冲突时保留题库答案作对照；一致则清掉过期的冲突标记
            originalAnswer = when {
                conflict -> bankAnswer
                sameAsBank -> null
                else -> question.originalAnswer
            },
            answerVerified = when {
                conflict -> false
                sameAsBank -> true
                else -> question.answerVerified
            }
        )
        bankRepo.updateQuestion(updated)
        return updated
    }

    /** 极简解析只更新解析，不把题目标记为深度解题。 */
    suspend fun applyMinimalSolve(question: Question, analysis: String): Question {
        val updated = question.copy(
            analysis = analysis,
            aiGenerated = true,
            deepSolved = false,
            minimalSolved = true
        )
        bankRepo.updateQuestion(updated)
        return updated
    }

    suspend fun markMastered(questionId: Long) = recordDao.markMastered(questionId)

    suspend fun removeWrong(questionId: Long) = recordDao.removeWrong(questionId)

    /** 重点标记开关（只对已在错题本里的题有意义） */
    suspend fun toggleFlag(questionId: Long): Boolean {
        val cur = recordDao.getWrong(questionId)?.flagged ?: false
        recordDao.setFlagged(questionId, !cur)
        return !cur
    }

    /** 整本忽略：把某题库的错题记录一次清空 */
    suspend fun ignoreWrongBank(bankId: Long) = recordDao.deleteWrongByBank(bankId)

    /** 按筛选条件过滤题库题目 */
    suspend fun filteredQuestions(bankId: Long, filter: com.examhelper.shua.data.model.StudyFilter?): List<Question> {
        if (filter != null && filter.questionIds.isNotEmpty()) {
            val byId = bankRepo.getQuestionsByIds(filter.questionIds).associateBy { it.id }
            return filter.questionIds.mapNotNull { byId[it] }
        }
        val bank = bankRepo.getBank(bankId)
        val groupQuestions = if (bank?.isGroup == true) bankRepo.getQuestionsForCard(bank) else bankRepo.getQuestions(bankId)
        val all = if (filter != null && filter.bankIds.isNotEmpty()) {
            groupQuestions.filter { it.bankId in filter.bankIds }
        } else groupQuestions
        if (filter == null || filter.isDefault) return all
        val wrong = recordDao.wrongIds().toSet()
        val rebrushFailed = recordDao.rebrushFailedIds().toSet()
        val favorite = recordDao.favoriteIds().toSet()
        val killed = recordDao.killedIds().toSet()
        val wantsRebrushChapter = REBRUSH_UNMASTERED_CHAPTER in filter.chapters
        val normalChapters = filter.chapters.filterNot { it == REBRUSH_UNMASTERED_CHAPTER }
        // 题库组的题目来自多个子题库；按组 id 查作答记录会永远查不到。
        // 空 bankIds 也保持有意义的查询语义（返回空集合）。
        val questionBankIds = all.map { it.bankId }.distinct()
        val answered = if (questionBankIds.isEmpty()) {
            emptySet()
        } else {
            recordDao.answeredIdsForBanks(questionBankIds).toSet()
        }
        return all.filter { q ->
            val chapterMatch = filter.chapters.isEmpty() ||
                (q.chapter != null && q.chapter in normalChapters) ||
                (wantsRebrushChapter && q.id in rebrushFailed)
            chapterMatch &&
                (filter.types.isEmpty() || filter.types.contains(q.type.name)) &&
                (filter.subtypes.isEmpty() || filter.subtypes.contains(q.subtype)) &&
                when (filter.status) {
                    "UNDONE" -> q.id !in answered
                    "WRONG" -> q.id in wrong
                    "FAVORITE" -> q.id in favorite
                    "KILLED" -> q.id in killed
                    "UNKILLED" -> q.id !in killed
                    else -> true
                }
        }
    }

    suspend fun hasRebrushFailedForBanks(bankIds: List<Long>): Boolean {
        if (bankIds.isEmpty()) return false
        return recordDao.rebrushFailedIdsForBanks(bankIds).isNotEmpty()
    }

    // ---- 斩题 ----

    suspend fun toggleKill(question: Question): Boolean {
        val existing = recordDao.getKill(question.id)
        return if (existing != null) {
            recordDao.removeKill(question.id)
            false
        } else {
            recordDao.addKill(com.examhelper.shua.data.db.KillRecord(questionId = question.id, bankId = question.bankId))
            true
        }
    }

    suspend fun isKilled(questionId: Long): Boolean = recordDao.getKill(questionId) != null

    fun observeKills() = recordDao.observeKills()

    suspend fun reviveKill(questionId: Long) = recordDao.removeKill(questionId)

    private fun startOfToday(): Long {
        val cal = java.util.Calendar.getInstance()
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
        cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    companion object {
        const val REBRUSH_UNMASTERED_CHAPTER = "重刷仍未掌握"

        /**
         * 判分：字母匹配优先，选项内容匹配兜底。
         * 兜底覆盖两类真实场景：
         * 1) OCR 字母错位/重排后，答案字母与选项字母对不上，但内容是对的
         * 2) 答案存的是"字母+内容"或纯内容（AI 生成常见），按内容对齐到选项
         */
        fun judgeAnswer(question: Question, userAnswer: String): Boolean {
            val expectedRaw = question.answer?.trim()?.takeIf { it.isNotBlank() } ?: return false

            // 判断题单独一条通道：库里可能只有「答案：对」而完全没有选项
            // （修复前导入的老题库），走通用字母逻辑必然判错。这里先用
            // JudgeOptions 把选项与答案都归一成 A/B，再比较。
            if (question.type == com.examhelper.shua.data.db.QuestionType.JUDGE) {
                val (opts, ans) = com.examhelper.shua.data.model.JudgeOptions.normalize(
                    question.type, JsonCodec.decodeOptions(question.optionsJson), expectedRaw
                )
                val expected = com.examhelper.shua.data.model.JudgeOptions.letterFor(ans)
                    ?: com.examhelper.shua.data.model.JudgeOptions.letterFor(expectedRaw)
                val actual = com.examhelper.shua.data.model.JudgeOptions.letterFor(userAnswer)
                    ?: opts.firstOrNull {
                        normalizeText(it.text) == normalizeText(userAnswer)
                    }?.key
                if (expected != null && actual != null) return expected == actual
            }

            val options = com.examhelper.shua.data.model.QuestionChoices.forQuestion(question)

            val expected = resolveToLetters(expectedRaw, options) ?: expectedRaw.uppercase()
            val actual = resolveToLetters(userAnswer.trim(), options) ?: userAnswer.trim().uppercase()
            if (expected == actual) return true
            if (
                question.type == com.examhelper.shua.data.db.QuestionType.SINGLE ||
                question.type == com.examhelper.shua.data.db.QuestionType.MULTIPLE ||
                question.type == com.examhelper.shua.data.db.QuestionType.JUDGE
            ) {
                val expectedSet = expected.filter { it in 'A'..'Z' }.toSet()
                val actualSet = actual.filter { it in 'A'..'Z' }.toSet()
                if (expectedSet.isNotEmpty() && expectedSet == actualSet) return true
            }

            val isLetterAnswer = expected.length in 1..5 && expected.all { it in 'A'..'E' }
            val isLetterActual = actual.length in 1..5 && actual.all { it in 'A'..'E' }
            return if (isLetterAnswer && isLetterActual) {
                // 字母不同：比较各自指向的选项内容
                val expTexts = options.filter { expected.contains(it.key) }.map { normalizeText(it.text) }
                val actTexts = options.filter { actual.contains(it.key) }.map { normalizeText(it.text) }
                expTexts.isNotEmpty() && actTexts.isNotEmpty() &&
                    expTexts.sorted() == actTexts.sorted()
            } else {
                normalizeText(expected) == normalizeText(actual)
            }
        }

        /** "B"、"b"、"B. 内容"、"内容恰好等于某选项" → 选项字母；解析不了返回 null */
        private fun resolveToLetters(raw: String, options: List<com.examhelper.shua.data.model.QuestionOption>): String? {
            val trimmed = raw.trim()
            // "A,C" / "A、C" / "A C" 这类多选答案也很常见。
            if (
                trimmed.any { it.uppercaseChar() in 'A'..'E' } &&
                trimmed.none { it.isLetter() && it.uppercaseChar() !in 'A'..'E' }
            ) {
                val letters = trimmed.mapNotNull {
                    it.uppercaseChar().takeIf { c -> c in 'A'..'E' }
                }.distinct().sorted().joinToString("")
                if (letters.length in 1..5) return letters
            }
            val m = Regex("""^\(?([A-Ea-e]{1,5})\)?\s*[、.．,，:：)\s]?(.*)$""").find(trimmed)
            if (m != null && m.groupValues[1].length in 1..5) {
                return m.groupValues[1].uppercase()
            }
            val hit = options.firstOrNull { normalizeText(it.text) == normalizeText(trimmed) }
            return hit?.key
        }

        fun normalizeText(s: String): String = buildString {
            for (c in s) {
                when (c) {
                    '，', ',', '、', '。', '.', '．', '；', ';', '：', ':', '（', '(', '）', ')',
                    ' ', '　', '\t', '\n', '\r' -> {}
                    else -> append(c.lowercaseChar())
                }
            }
        }
    }
}
