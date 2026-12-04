package com.examhelper.shua.data.repo

import androidx.room.withTransaction
import com.examhelper.shua.data.db.AiPracticeQuestion
import com.examhelper.shua.data.db.AiPracticeSession
import com.examhelper.shua.data.db.AppDatabase
import com.examhelper.shua.data.db.KnowledgeNode
import com.examhelper.shua.data.db.Question
import com.examhelper.shua.data.db.QuestionBank
import com.examhelper.shua.data.model.JsonCodec
import kotlinx.coroutines.flow.Flow

/** AI 定制出题会话、作答回写、知识点掌握报告聚合与转存正式题库 */
class AiPracticeRepository(private val db: AppDatabase) {

    private val practiceDao = db.aiPracticeDao()
    private val knowledgeDao = db.knowledgeDao()
    private val bankDao = db.bankDao()
    private val questionDao = db.questionDao()

    data class KnowledgeMasteryStat(
        val key: String,
        val nodeId: Long?,
        val title: String,
        val total: Int,
        val correct: Int,
        val avgDurationMs: Long,
        val isWeak: Boolean
    ) {
        val accuracyPercent: Int get() = if (total > 0) (correct * 100f / total).toInt() else 0
    }

    data class PracticeReport(
        val session: AiPracticeSession,
        val total: Int,
        val answered: Int,
        val correct: Int,
        val accuracyPercent: Int,
        val totalDurationMs: Long,
        val knowledgeStats: List<KnowledgeMasteryStat>,
        val weakNodeIds: List<Long>,
        val wrongQuestions: List<AiPracticeQuestion>
    )

    fun observeAllSessions(): Flow<List<AiPracticeSession>> = practiceDao.observeAllSessions()
    fun observeSessionsForKb(kbId: Long): Flow<List<AiPracticeSession>> = practiceDao.observeSessionsForKb(kbId)
    fun observeSession(sessionId: String): Flow<AiPracticeSession?> = practiceDao.observeSession(sessionId)
    fun observeQuestions(sessionId: String): Flow<List<AiPracticeQuestion>> = practiceDao.observeQuestions(sessionId)

    suspend fun getSession(sessionId: String): AiPracticeSession? = practiceDao.getSession(sessionId)
    suspend fun questionsOf(sessionId: String): List<AiPracticeQuestion> = practiceDao.questionsOf(sessionId)

    /** 基于独立 AI 题库与正常做题/测试产生的 AttemptRecord 实时聚合知识点掌握数据报告 */
    suspend fun buildReportForBank(bankId: Long): PracticeReport? {
        val bank = bankDao.getById(bankId) ?: return null
        val questions = questionDao.getByBank(bankId)
        val attempts = db.recordDao().attemptsByBank(bankId)
        val kbNodes = bank.aiKbId?.let { knowledgeDao.nodesOf(it) }.orEmpty()
        val linkedSession = practiceDao.getSessionBySavedBankId(bankId)
        return buildBankReport(bank, questions, attempts, kbNodes, linkedSession)
    }

    suspend fun deleteSession(sessionId: String) {
        db.withTransaction {
            practiceDao.deleteQuestionsBySession(sessionId)
            practiceDao.deleteSession(sessionId)
        }
    }

    suspend fun saveAnswer(
        question: AiPracticeQuestion,
        userAnswer: String,
        correct: Boolean,
        durationMs: Long
    ) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            practiceDao.updateQuestion(
                question.copy(
                    userAnswer = userAnswer,
                    correct = correct,
                    durationMs = question.durationMs + durationMs.coerceAtLeast(0L),
                    answeredAt = now
                )
            )
            val all = practiceDao.questionsOf(question.sessionId)
            val session = practiceDao.getSession(question.sessionId) ?: return@withTransaction
            val answered = all.count { it.correct != null }
            val correctCount = all.count { it.correct == true }
            val totalDur = all.sumOf { it.durationMs }
            practiceDao.upsertSession(
                session.copy(
                    answeredCount = answered,
                    correctCount = correctCount,
                    durationMs = totalDur
                )
            )
        }
    }

    /**
     * 完成会话并在事务内将本次作答按知识点回写到 KnowledgeNode 长期掌握度。
     * 幂等护栏：仅当 session.status != "COMPLETED" 时执行回写，防止反复进入报告页重复累加。
     */
    suspend fun finishSessionAndCommitMastery(sessionId: String): PracticeReport? = db.withTransaction {
        val session = practiceDao.getSession(sessionId) ?: return@withTransaction null
        val questions = practiceDao.questionsOf(sessionId)
        val now = System.currentTimeMillis()
        val answered = questions.count { it.correct != null }
        val correctCount = questions.count { it.correct == true }
        val totalDur = questions.sumOf { it.durationMs }

        if (session.status != "COMPLETED") {
            if (session.kbId != null) {
                questions.forEach { q ->
                    val isCorrect = q.correct ?: return@forEach
                    val nodeIds = JsonCodec.decodeIdList(q.knowledgeNodeIdsJson)
                    nodeIds.forEach { nid ->
                        knowledgeDao.addNodeMastery(
                            nodeId = nid,
                            correctDelta = if (isCorrect) 1 else 0,
                            totalDelta = 1,
                            practicedAt = now
                        )
                    }
                }
            }
            practiceDao.upsertSession(
                session.copy(
                    status = "COMPLETED",
                    answeredCount = answered,
                    correctCount = correctCount,
                    durationMs = totalDur,
                    completedAt = now
                )
            )
        }
        val finalSession = practiceDao.getSession(sessionId) ?: session
        val kbNodes = finalSession.kbId?.let { knowledgeDao.nodesOf(it) }.orEmpty()
        buildReport(finalSession, questions, kbNodes)
    }

    /** 将本次练习的全部题目或仅错题转存为正式题库（支持新建或追加到关联题库） */
    suspend fun exportToOfficialBank(
        sessionId: String,
        wrongOnly: Boolean,
        targetBankId: Long?,
        newBankName: String?
    ): Long = db.withTransaction {
        val session = practiceDao.getSession(sessionId) ?: error("练习会话不存在")
        val all = practiceDao.questionsOf(sessionId)
        val picked = if (wrongOnly) all.filter { it.correct == false } else all
        if (picked.isEmpty()) error(if (wrongOnly) "本轮没有错题可转存" else "本轮暂无题目")

        val now = System.currentTimeMillis()
        val bankId = if (targetBankId != null) {
            val existing = bankDao.getById(targetBankId) ?: error("目标题库不存在")
            existing.id
        } else {
            val name = newBankName?.trim()?.takeIf { it.isNotEmpty() }
                ?: "${session.title}${if (wrongOnly) " · 错题集" else ""}"
            bankDao.insert(
                QuestionBank(
                    name = name,
                    sourceFileName = "AI定制练习",
                    questionCount = 0,
                    createdAt = now,
                    updatedAt = now
                )
            )
        }

        val startOrder = questionDao.nextOrder(bankId)
        val entities = picked.mapIndexed { idx, q ->
            val tags = JsonCodec.decodeStringList(q.knowledgeTagsJson)
            Question(
                bankId = bankId,
                orderInBank = startOrder + idx,
                chapter = tags.firstOrNull() ?: session.kbName,
                type = q.type,
                subtype = q.subtype,
                stem = q.stem,
                optionsJson = q.optionsJson,
                answer = q.answer,
                analysis = q.analysis,
                aiGenerated = true,
                createdAt = now
            )
        }
        questionDao.insertAll(entities)
        val count = questionDao.countByBank(bankId)
        bankDao.getById(bankId)?.let { b ->
            bankDao.update(b.copy(questionCount = count, updatedAt = now))
        }
        practiceDao.upsertSession(session.copy(savedBankId = bankId))
        bankId
    }

    companion object {
        /** 判断单道 AI 练习题答案是否正确（直接复用 StudyRepository.judgeAnswer） */
        fun judge(q: AiPracticeQuestion, userAnswer: String): Boolean {
            val temp = Question(
                id = q.id,
                bankId = 0L,
                orderInBank = q.orderIndex,
                type = q.type,
                subtype = q.subtype,
                stem = q.stem,
                optionsJson = q.optionsJson,
                answer = q.answer
            )
            return StudyRepository.judgeAnswer(temp, userAnswer)
        }

        /** 聚合计算知识点掌握数据报告（按薄弱程度升序排序） */
        fun buildReport(
            session: AiPracticeSession,
            questions: List<AiPracticeQuestion>,
            kbNodes: List<KnowledgeNode>
        ): PracticeReport {
            val nodeById = kbNodes.associateBy { it.id }

            data class Bucket(
                val key: String,
                val nodeId: Long?,
                val title: String,
                var total: Int = 0,
                var correct: Int = 0,
                var durationSum: Long = 0L
            )

            val buckets = LinkedHashMap<String, Bucket>()
            questions.forEach { q ->
                val isCorrect = q.correct ?: return@forEach
                val nodeIds = JsonCodec.decodeIdList(q.knowledgeNodeIdsJson)
                val tags = JsonCodec.decodeStringList(q.knowledgeTagsJson)

                if (nodeIds.isNotEmpty()) {
                    nodeIds.forEach { nid ->
                        val title = nodeById[nid]?.title ?: tags.firstOrNull() ?: "知识点 #$nid"
                        val key = "node:$nid"
                        val b = buckets.getOrPut(key) { Bucket(key, nid, title) }
                        b.total++
                        if (isCorrect) b.correct++
                        b.durationSum += q.durationMs
                    }
                } else {
                    val tagList = tags.ifEmpty { listOf("综合考点") }
                    tagList.forEach { tag ->
                        val key = "tag:$tag"
                        val b = buckets.getOrPut(key) { Bucket(key, null, tag) }
                        b.total++
                        if (isCorrect) b.correct++
                        b.durationSum += q.durationMs
                    }
                }
            }

            val stats = buckets.values.map { b ->
                val rate = if (b.total > 0) b.correct.toFloat() / b.total else 0f
                KnowledgeMasteryStat(
                    key = b.key,
                    nodeId = b.nodeId,
                    title = b.title,
                    total = b.total,
                    correct = b.correct,
                    avgDurationMs = if (b.total > 0) b.durationSum / b.total else 0L,
                    isWeak = rate < 0.7f
                )
            }.sortedWith(compareBy<KnowledgeMasteryStat> { it.accuracyPercent }.thenByDescending { it.total })

            val answered = questions.count { it.correct != null }
            val correctCount = questions.count { it.correct == true }
            val accuracy = if (answered > 0) (correctCount * 100f / answered).toInt() else 0
            val weakNodeIds = stats.filter { it.isWeak && it.nodeId != null }.mapNotNull { it.nodeId }.distinct()

            return PracticeReport(
                session = session,
                total = questions.size,
                answered = answered,
                correct = correctCount,
                accuracyPercent = accuracy,
                totalDurationMs = questions.sumOf { it.durationMs },
                knowledgeStats = stats,
                weakNodeIds = weakNodeIds,
                wrongQuestions = questions.filter { it.correct == false }
            )
        }

        /** 纯函数：基于普通题库题目与 AttemptRecord 聚合知识点掌握数据报告 */
        fun buildBankReport(
            bank: QuestionBank,
            questions: List<Question>,
            attempts: List<com.examhelper.shua.data.db.AttemptRecord>,
            kbNodes: List<KnowledgeNode>,
            linkedSession: AiPracticeSession? = null
        ): PracticeReport {
            val latestByQ = attempts.groupBy { it.questionId }.mapValues { (_, rows) ->
                rows.maxWith(compareBy<com.examhelper.shua.data.db.AttemptRecord> { it.answeredAt }.thenBy { it.id })
            }
            val syntheticSession = linkedSession?.copy(
                kbId = bank.aiKbId ?: linkedSession.kbId,
                kbName = bank.aiCategory ?: linkedSession.kbName,
                title = bank.name,
                savedBankId = bank.id,
                totalCount = questions.size
            ) ?: AiPracticeSession(
                id = "bank_${bank.id}",
                kbId = bank.aiKbId,
                kbName = bank.aiCategory ?: bank.name,
                title = bank.name,
                status = "COMPLETED",
                totalCount = questions.size,
                savedBankId = bank.id,
                createdAt = bank.createdAt
            )
            val mapped = questions.mapIndexed { idx, q ->
                val latest = latestByQ[q.id]
                val tags = JsonCodec.decodeStringList(q.knowledgeTagsJson)
                    .ifEmpty { listOfNotNull(q.chapter?.takeIf { it.isNotBlank() }) }
                AiPracticeQuestion(
                    id = q.id,
                    sessionId = syntheticSession.id,
                    orderIndex = idx,
                    type = q.type,
                    subtype = q.subtype,
                    stem = q.stem,
                    optionsJson = q.optionsJson,
                    answer = q.answer.orEmpty(),
                    analysis = q.analysis.orEmpty(),
                    difficulty = syntheticSession.difficulty,
                    knowledgeNodeIdsJson = q.knowledgeNodeIdsJson,
                    knowledgeTagsJson = JsonCodec.encodeStringList(tags),
                    userAnswer = latest?.userAnswer,
                    correct = latest?.takeIf { it.correctKnown }?.correct,
                    durationMs = latest?.durationMs ?: 0L,
                    answeredAt = latest?.answeredAt
                )
            }
            return buildReport(syntheticSession, mapped, kbNodes)
        }
    }
}
