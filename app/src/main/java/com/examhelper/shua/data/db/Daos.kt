package com.examhelper.shua.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BankDao {
    // 置顶的排最前，其次按最近更新；归档的由 UI 单独收起，这里一并取出
    @Query("SELECT * FROM banks ORDER BY pinned DESC, sortOrder ASC, updatedAt DESC")
    fun observeAll(): Flow<List<QuestionBank>>

    @Query("SELECT * FROM banks WHERE id = :id")
    suspend fun getById(id: Long): QuestionBank?

    @Query("UPDATE banks SET name = :name, updatedAt = :now WHERE id = :id")
    suspend fun rename(id: Long, name: String, now: Long)

    @Query("UPDATE banks SET updatedAt = :now WHERE id = :id")
    suspend fun touch(id: Long, now: Long)

    @Query("UPDATE banks SET pinned = :pinned WHERE id = :id")
    suspend fun setPinned(id: Long, pinned: Boolean)

    @Query("UPDATE banks SET archived = :archived WHERE id = :id")
    suspend fun setArchived(id: Long, archived: Boolean)

    @Query("UPDATE banks SET showOnHome = :showOnHome, updatedAt = :now WHERE id = :id")
    suspend fun setShowOnHome(id: Long, showOnHome: Boolean, now: Long)

    @Query("UPDATE banks SET aiKbId = :kbId WHERE id = :id")
    suspend fun setAiKbId(id: Long, kbId: Long?)

    @Query("UPDATE banks SET groupId = :groupId WHERE id = :id")
    suspend fun setGroup(id: Long, groupId: Long?)

    /** 删除题库组时只解散容器，组内题库必须保留并回到首页普通列表。 */
    @Query("UPDATE banks SET groupId = NULL WHERE groupId = :groupId")
    suspend fun clearGroup(groupId: Long)

    @Query("UPDATE banks SET note = :note, updatedAt = :now WHERE id = :id")
    suspend fun setNote(id: Long, note: String?, now: Long)

    @Query("UPDATE banks SET accentColor = :color, updatedAt = :now WHERE id = :id")
    suspend fun setAccentColor(id: Long, color: Long?, now: Long)

    @Query("UPDATE banks SET sortOrder = :sortOrder WHERE id = :id")
    suspend fun setSortOrder(id: Long, sortOrder: Int)

    /** 拖拽结束时一次性写入整张可见列表的顺序，避免多次独立更新产生中间态。 */
    @Transaction
    suspend fun setSortOrders(orderedIds: List<Long>) {
        orderedIds.forEachIndexed { index, id -> setSortOrder(id, index) }
    }

    @Query("UPDATE banks SET questionCount = :count, mergedFromJson = :snapshot, mergeSnapshotJson = :mergeSnapshot, updatedAt = :now WHERE id = :id")
    suspend fun setMergedState(
        id: Long,
        count: Int,
        snapshot: String?,
        mergeSnapshot: String?,
        now: Long
    )

    @Query("SELECT * FROM banks WHERE groupId = :groupId AND archived = 0 ORDER BY sortOrder ASC, updatedAt DESC")
    suspend fun getGroupBanks(groupId: Long): List<QuestionBank>

    @Query("SELECT * FROM banks WHERE isGroup = 1 ORDER BY sortOrder ASC, updatedAt DESC")
    suspend fun getGroups(): List<QuestionBank>

    @Insert
    suspend fun insert(bank: QuestionBank): Long

    @Update
    suspend fun update(bank: QuestionBank)

    @Query("DELETE FROM banks WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM banks")
    suspend fun deleteAll()
}

@Dao
interface QuestionDao {
    data class QuestionCountRow(val bankId: Long, val cnt: Int)

    @Insert
    suspend fun insertAll(questions: List<Question>): List<Long>

    @Query("SELECT * FROM questions WHERE bankId = :bankId ORDER BY orderInBank ASC")
    fun observeByBank(bankId: Long): Flow<List<Question>>

    @Query("SELECT * FROM questions WHERE bankId = :bankId ORDER BY orderInBank ASC")
    suspend fun getByBank(bankId: Long): List<Question>

    @Query("SELECT * FROM questions WHERE bankId IN (:bankIds) ORDER BY bankId, orderInBank ASC")
    suspend fun getByBanks(bankIds: List<Long>): List<Question>

    @Query("SELECT * FROM questions WHERE id = :id")
    suspend fun getById(id: Long): Question?

    @Query("SELECT * FROM questions WHERE id = :id")
    fun observeById(id: Long): Flow<Question?>

    @Query("UPDATE questions SET bankId = :bankId, orderInBank = :order WHERE id = :id")
    suspend fun moveQuestion(id: Long, bankId: Long, order: Int)

    @Query("UPDATE questions SET orderInBank = :order, chapter = :chapter WHERE id = :id")
    suspend fun updateOrderAndChapter(id: Long, order: Int, chapter: String?)

    @Transaction
    suspend fun applyOrderAndChapters(updates: List<Triple<Long, Int, String?>>) {
        updates.forEach { (id, order, chapter) ->
            updateOrderAndChapter(id, order, chapter)
        }
    }

    @Query("SELECT * FROM questions WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<Long>): List<Question>

    @Query("SELECT COUNT(*) FROM questions WHERE bankId = :bankId")
    suspend fun countByBank(bankId: Long): Int

    @Query("SELECT COALESCE(MAX(orderInBank), -1) + 1 FROM questions WHERE bankId = :bankId")
    suspend fun nextOrder(bankId: Long): Int

    @Query("SELECT bankId, COUNT(*) AS cnt FROM questions GROUP BY bankId")
    fun observeCountsByBank(): Flow<List<QuestionCountRow>>

    // 缺失判定必须与 UI 的 isNullOrBlank() 口径一致：纯空白串也算缺失。
    // 之前只判断 = ''，AI 返回空白串时统计不报缺失，覆盖率却算成不满。
    @Query("SELECT COUNT(*) FROM questions WHERE bankId = :bankId AND (answer IS NULL OR TRIM(answer) = '')")
    suspend fun countNoAnswer(bankId: Long): Int

    @Query("SELECT COUNT(*) FROM questions WHERE bankId = :bankId AND (analysis IS NULL OR TRIM(analysis) = '')")
    suspend fun countNoAnalysis(bankId: Long): Int

    @Query("SELECT COUNT(*) FROM questions WHERE bankId = :bankId AND aiGenerated = 1")
    suspend fun countAiGenerated(bankId: Long): Int

    @Query("SELECT imagesJson FROM questions WHERE imagesJson IS NOT NULL AND imagesJson != ''")
    suspend fun allImagesJson(): List<String>

    @Update
    suspend fun update(question: Question)

    @Query("UPDATE questions SET chapter = :chapter WHERE id IN (:ids)")
    suspend fun updateChapterBatchChunk(ids: List<Long>, chapter: String?)

    @Transaction
    suspend fun updateChapterBatch(ids: List<Long>, chapter: String?) {
        ids.chunked(500).forEach { chunk ->
            updateChapterBatchChunk(chunk, chapter)
        }
    }

    @Query("UPDATE questions SET askChatJson = :json WHERE id = :questionId")
    suspend fun updateAskChat(questionId: Long, json: String?)

    @Query("UPDATE questions SET knowledgeNodeIdsJson = :json WHERE id = :questionId")
    suspend fun updateKnowledgeNodeIds(questionId: Long, json: String?)

    @Query("DELETE FROM questions WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM questions WHERE id IN (:ids)")
    suspend fun deleteByIdsChunk(ids: List<Long>)

    @Transaction
    suspend fun deleteByIds(ids: List<Long>) {
        ids.chunked(500).forEach { deleteByIdsChunk(it) }
    }

    @Query("DELETE FROM questions WHERE bankId = :bankId")
    suspend fun deleteByBank(bankId: Long)

    @Query("DELETE FROM questions")
    suspend fun deleteAll()

    @Query("SELECT DISTINCT chapter FROM questions WHERE bankId = :bankId AND chapter IS NOT NULL ORDER BY chapter")
    suspend fun chaptersOfBank(bankId: Long): List<String>

    // 全库搜索
    data class SearchRow(
        val id: Long,
        val bankId: Long,
        val bankName: String,
        val type: QuestionType,
        val stem: String,
        val answer: String?
    )

    @Query("""
        SELECT q.id AS id, q.bankId AS bankId, b.name AS bankName, q.type AS type,
               q.stem AS stem, q.answer AS answer
        FROM questions q JOIN banks b ON b.id = q.bankId
        WHERE q.stem LIKE '%' || :keyword || '%'
           OR q.answer LIKE '%' || :keyword || '%'
           OR q.analysis LIKE '%' || :keyword || '%'
           OR q.optionsJson LIKE '%' || :keyword || '%'
        ORDER BY q.bankId, q.orderInBank
        LIMIT :limit
    """)
    suspend fun searchAll(keyword: String, limit: Int = 200): List<SearchRow>
}

@Dao
interface ProgressDao {
    @Query("SELECT * FROM study_progress WHERE lockedQuestionIdsJson IS NOT NULL OR randomOrderJson IS NOT NULL")
    suspend fun lockedRounds(): List<StudyProgress>

    @Query("SELECT * FROM study_progress WHERE bankId = :bankId AND mode = :mode")
    suspend fun get(bankId: Long, mode: StudyMode): StudyProgress?

    @Query("SELECT * FROM study_progress WHERE bankId = :bankId AND mode = :mode")
    fun observe(bankId: Long, mode: StudyMode): Flow<StudyProgress?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(progress: StudyProgress)

    /** 全库各模式进度（「回到上次进度」用，按最近活动倒序） */
    @Query("SELECT * FROM study_progress WHERE bankId = :bankId ORDER BY updatedAt DESC")
    suspend fun allByBank(bankId: Long): List<StudyProgress>

    @Query("SELECT * FROM study_progress WHERE bankId = :bankId ORDER BY updatedAt DESC")
    fun observeAllByBank(bankId: Long): Flow<List<StudyProgress>>

    /** 实时刷新最近活动时间：作答即算触达，不必等点“下一题” */
    @Query("UPDATE study_progress SET updatedAt = :ts WHERE bankId = :bankId AND mode = :mode")
    suspend fun touch(bankId: Long, mode: StudyMode, ts: Long)

    @Query("DELETE FROM study_progress WHERE bankId = :bankId")
    suspend fun deleteByBank(bankId: Long)

    /** 只清某一个模式的进度（这轮刷完即清，范围页不该再挂着一个不存在的「第 N/N 题」） */
    @Query("DELETE FROM study_progress WHERE bankId = :bankId AND mode = :mode")
    suspend fun deleteOne(bankId: Long, mode: StudyMode)
}

@Dao
interface RecordDao {
    @Query("SELECT EXISTS(SELECT 1 FROM attempt_records WHERE questionId = :questionId AND correctKnown = 1)")
    suspend fun hasGradedAttempt(questionId: Long): Boolean

    @Insert
    suspend fun insertAttempt(record: AttemptRecord)

    @Query("SELECT * FROM attempt_records WHERE questionId = :questionId ORDER BY answeredAt DESC LIMIT 1")
    suspend fun latestAttempt(questionId: Long): AttemptRecord?

    @Query("SELECT COUNT(*) FROM attempt_records WHERE answeredAt >= :since")
    fun observeAttemptCountSince(since: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM attempt_records WHERE correctKnown = 1 AND answeredAt >= :since")
    fun observeKnownAttemptCountSince(since: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM attempt_records WHERE correct = 1 AND correctKnown = 1 AND answeredAt >= :since")
    fun observeCorrectCountSince(since: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM attempt_records")
    fun observeTotalAttempts(): Flow<Int>

    @Query("SELECT COUNT(*) FROM attempt_records WHERE correctKnown = 1")
    fun observeKnownTotalAttempts(): Flow<Int>

    @Query("SELECT COUNT(*) FROM attempt_records WHERE correct = 1 AND correctKnown = 1")
    fun observeTotalCorrect(): Flow<Int>

    // 测试模式报告
    @Query("SELECT * FROM attempt_records WHERE runId = :runId ORDER BY answeredAt ASC")
    suspend fun getByRun(runId: String): List<AttemptRecord>

    @Query("SELECT * FROM attempt_records WHERE runId = :runId AND questionId = :questionId ORDER BY answeredAt DESC, id DESC LIMIT 1")
    suspend fun latestAttemptInRun(runId: String, questionId: Long): AttemptRecord?

    @Query("UPDATE attempt_records SET correct = :correct, correctKnown = :correctKnown WHERE id = :id")
    suspend fun updateAttemptResult(id: Long, correct: Boolean, correctKnown: Boolean)

    // 热力图：日期聚合在 Kotlin 层做
    @Query("SELECT answeredAt FROM attempt_records WHERE answeredAt >= :since")
    suspend fun timestampsSince(since: Long): List<Long>

    @Query("SELECT answeredAt FROM attempt_records WHERE answeredAt >= :since")
    fun observeTimestampsSince(since: Long): Flow<List<Long>>

    @Query("SELECT * FROM attempt_records WHERE answeredAt >= :startMs AND answeredAt < :endMs ORDER BY answeredAt DESC, id DESC")
    fun observeAttemptsInRange(startMs: Long, endMs: Long): Flow<List<AttemptRecord>>

    // ---- 每日刷题时长 ----
    @Query("SELECT COALESCE((SELECT durationMs FROM study_daily_durations WHERE dayKey = :dayKey), 0)")
    fun observeDayDurationMs(dayKey: String): Flow<Long>

    @Query("SELECT COALESCE(SUM(durationMs), 0) FROM study_daily_durations")
    fun observeTotalDurationMs(): Flow<Long>

    @Query("SELECT * FROM study_daily_durations ORDER BY dayKey ASC")
    suspend fun allDailyDurations(): List<StudyDailyDuration>

    @Query("DELETE FROM study_daily_durations")
    suspend fun deleteAllDailyDurations(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDailyDurations(items: List<StudyDailyDuration>)

    @Query("SELECT * FROM study_daily_durations WHERE dayKey = :dayKey LIMIT 1")
    suspend fun getDailyDuration(dayKey: String): StudyDailyDuration?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDailyDuration(item: StudyDailyDuration)

    @Transaction
    suspend fun addStudyDuration(dayKey: String, deltaMs: Long, now: Long) {
        if (deltaMs <= 0L) return
        val existing = getDailyDuration(dayKey)
        upsertDailyDuration(
            StudyDailyDuration(
                dayKey = dayKey,
                durationMs = (existing?.durationMs ?: 0L) + deltaMs,
                updatedAt = now
            )
        )
    }

    // 筛选用：已作答/做错/收藏/已斩 的题目集合
    @Query("SELECT DISTINCT questionId FROM attempt_records WHERE bankId = :bankId")
    suspend fun answeredIds(bankId: Long): List<Long>

    @Query("SELECT * FROM attempt_records WHERE bankId = :bankId ORDER BY answeredAt ASC, id ASC")
    suspend fun attemptsByBank(bankId: Long): List<AttemptRecord>

    /** 题库组筛选用：一次取出多个子题库的已作答题目 */
    @Query("SELECT DISTINCT questionId FROM attempt_records WHERE bankId IN (:bankIds)")
    suspend fun answeredIdsForBanks(bankIds: List<Long>): List<Long>

    @Query("SELECT questionId FROM wrong_records WHERE mastered = 0")
    suspend fun wrongIds(): List<Long>

    @Query("SELECT questionId FROM wrong_records WHERE mastered = 0 AND rebrushFailed = 1")
    suspend fun rebrushFailedIds(): List<Long>

    @Query("SELECT questionId FROM wrong_records WHERE bankId = :bankId AND mastered = 0 AND rebrushFailed = 1")
    suspend fun rebrushFailedIdsByBank(bankId: Long): List<Long>

    @Query("SELECT questionId FROM wrong_records WHERE bankId IN (:bankIds) AND mastered = 0 AND rebrushFailed = 1")
    suspend fun rebrushFailedIdsForBanks(bankIds: List<Long>): List<Long>

    @Query("SELECT questionId FROM favorites")
    suspend fun favoriteIds(): List<Long>

    @Query("SELECT questionId FROM kill_records")
    suspend fun killedIds(): List<Long>

    data class BankStatRow(val bankId: Long, val cnt: Int, val ok: Int)

    @Query("""
        SELECT r.bankId AS bankId,
               SUM(CASE WHEN r.correctKnown = 1 THEN 1 ELSE 0 END) as cnt,
               SUM(CASE WHEN r.correctKnown = 1 AND r.correct = 1 THEN 1 ELSE 0 END) as ok
        FROM attempt_records r
        LEFT JOIN banks b ON b.id = r.bankId
        LEFT JOIN banks g ON g.id = b.groupId
        WHERE COALESCE(b.archived, 0) = 0 AND COALESCE(g.archived, 0) = 0
        GROUP BY r.bankId
    """)
    fun observeBankStats(): Flow<List<BankStatRow>>

    // ---- 错题本 ----
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWrong(record: WrongRecord)

    @Query("SELECT w.* FROM wrong_records w LEFT JOIN banks b ON b.id = w.bankId LEFT JOIN banks g ON g.id = b.groupId WHERE COALESCE(b.archived, 0) = 0 AND COALESCE(g.archived, 0) = 0 AND w.mastered = 0 ORDER BY w.lastWrongAt DESC")
    fun observeWrongBook(): Flow<List<WrongRecord>>

    @Query("SELECT w.* FROM wrong_records w LEFT JOIN banks b ON b.id = w.bankId LEFT JOIN banks g ON g.id = b.groupId WHERE COALESCE(b.archived, 0) = 0 AND COALESCE(g.archived, 0) = 0 AND w.mastered = 1 ORDER BY w.lastWrongAt DESC")
    fun observeMasteredWrong(): Flow<List<WrongRecord>>

    @Query("SELECT * FROM wrong_records WHERE questionId = :questionId")
    suspend fun getWrong(questionId: Long): WrongRecord?

    /** 重点标记的分组：按标记时间无存储，统一按最近做错时间排 */
    @Query("SELECT w.* FROM wrong_records w LEFT JOIN banks b ON b.id = w.bankId LEFT JOIN banks g ON g.id = b.groupId WHERE COALESCE(b.archived, 0) = 0 AND COALESCE(g.archived, 0) = 0 AND w.flagged = 1 ORDER BY w.lastWrongAt DESC")
    fun observeFlaggedWrong(): Flow<List<WrongRecord>>

    @Query("UPDATE wrong_records SET flagged = :flagged WHERE questionId = :questionId")
    suspend fun setFlagged(questionId: Long, flagged: Boolean)

    @Query("UPDATE wrong_records SET mastered = 1, rebrushFailed = 0 WHERE questionId = :questionId")
    suspend fun markMastered(questionId: Long)

    @Query("UPDATE wrong_records SET mastered = 1, rebrushFailed = 0 WHERE questionId IN (:questionIds)")
    suspend fun markMasteredBatch(questionIds: List<Long>)

    @Query("DELETE FROM wrong_records WHERE questionId = :questionId")
    suspend fun removeWrong(questionId: Long)

    @Query("DELETE FROM wrong_records WHERE questionId IN (:questionIds)")
    suspend fun removeWrongsByQuestionsChunk(questionIds: List<Long>)

    @Transaction
    suspend fun removeWrongsByQuestions(questionIds: List<Long>) {
        questionIds.chunked(500).forEach { removeWrongsByQuestionsChunk(it) }
    }

    // ---- 收藏 ----
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addFavorite(record: FavoriteRecord)

    @Query("DELETE FROM favorites WHERE questionId = :questionId")
    suspend fun removeFavorite(questionId: Long)

    @Query("DELETE FROM favorites WHERE questionId IN (:questionIds)")
    suspend fun removeFavoritesByQuestionsChunk(questionIds: List<Long>)

    @Transaction
    suspend fun removeFavoritesByQuestions(questionIds: List<Long>) {
        questionIds.chunked(500).forEach { removeFavoritesByQuestionsChunk(it) }
    }

    @Query("SELECT * FROM favorites WHERE questionId = :questionId")
    suspend fun getFavorite(questionId: Long): FavoriteRecord?

    @Query("SELECT f.* FROM favorites f LEFT JOIN banks b ON b.id = f.bankId LEFT JOIN banks g ON g.id = b.groupId WHERE COALESCE(b.archived, 0) = 0 AND COALESCE(g.archived, 0) = 0 ORDER BY f.createdAt DESC")
    fun observeFavorites(): Flow<List<FavoriteRecord>>

    @Query("DELETE FROM attempt_records WHERE questionId = :questionId")
    suspend fun deleteAttemptsByQuestion(questionId: Long)

    @Query("DELETE FROM attempt_records WHERE questionId IN (:questionIds)")
    suspend fun deleteAttemptsByQuestionsChunk(questionIds: List<Long>)

    @Transaction
    suspend fun deleteAttemptsByQuestions(questionIds: List<Long>) {
        questionIds.chunked(500).forEach { deleteAttemptsByQuestionsChunk(it) }
    }

    @Query("DELETE FROM attempt_records WHERE bankId = :bankId")
    suspend fun deleteAttemptsByBank(bankId: Long)

    @Query("UPDATE attempt_records SET bankId = :toBankId WHERE bankId = :fromBankId")
    suspend fun moveAttemptsBank(fromBankId: Long, toBankId: Long)

    /**
     * 撤销合并：按题目当前恢复后的 bankId 一次性还原作答记录。
     *
     * 不能按原题库循环 `moveAttemptsBank`：合并期间所有记录都在 mergedId 下，
     * 第一次搬移后后续循环只会继续把同一批记录搬到下一个题库，最终全部落到最后一本。
     */
    @Query("""
        UPDATE attempt_records
        SET bankId = (SELECT q.bankId FROM questions q WHERE q.id = attempt_records.questionId)
        WHERE bankId = :mergedId
          AND EXISTS (SELECT 1 FROM questions q WHERE q.id = attempt_records.questionId)
    """)
    suspend fun restoreAttemptsBankFromQuestions(mergedId: Long): Int

    @Query("DELETE FROM wrong_records WHERE bankId = :bankId")
    suspend fun deleteWrongByBank(bankId: Long)

    @Query("UPDATE wrong_records SET bankId = :toBankId WHERE bankId = :fromBankId")
    suspend fun moveWrongBank(fromBankId: Long, toBankId: Long)

    @Query("""
        UPDATE wrong_records
        SET bankId = (SELECT q.bankId FROM questions q WHERE q.id = wrong_records.questionId)
        WHERE bankId = :mergedId
          AND EXISTS (SELECT 1 FROM questions q WHERE q.id = wrong_records.questionId)
    """)
    suspend fun restoreWrongBankFromQuestions(mergedId: Long): Int

    @Query("DELETE FROM favorites WHERE bankId = :bankId")
    suspend fun deleteFavoritesByBank(bankId: Long)

    @Query("UPDATE favorites SET bankId = :toBankId WHERE bankId = :fromBankId")
    suspend fun moveFavoritesBank(fromBankId: Long, toBankId: Long)

    @Query("""
        UPDATE favorites
        SET bankId = (SELECT q.bankId FROM questions q WHERE q.id = favorites.questionId)
        WHERE bankId = :mergedId
          AND EXISTS (SELECT 1 FROM questions q WHERE q.id = favorites.questionId)
    """)
    suspend fun restoreFavoritesBankFromQuestions(mergedId: Long): Int

    @Query("DELETE FROM kill_records WHERE bankId = :bankId")
    suspend fun deleteKillsByBank(bankId: Long)

    @Query("UPDATE kill_records SET bankId = :toBankId WHERE bankId = :fromBankId")
    suspend fun moveKillsBank(fromBankId: Long, toBankId: Long)

    @Query("""
        UPDATE kill_records
        SET bankId = (SELECT q.bankId FROM questions q WHERE q.id = kill_records.questionId)
        WHERE bankId = :mergedId
          AND EXISTS (SELECT 1 FROM questions q WHERE q.id = kill_records.questionId)
    """)
    suspend fun restoreKillsBankFromQuestions(mergedId: Long): Int

    // ---- 斩题 ----
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addKill(record: KillRecord)

    @Query("DELETE FROM kill_records WHERE questionId = :questionId")
    suspend fun removeKill(questionId: Long)

    @Query("DELETE FROM kill_records WHERE questionId IN (:questionIds)")
    suspend fun removeKillsByQuestionsChunk(questionIds: List<Long>)

    @Transaction
    suspend fun removeKillsByQuestions(questionIds: List<Long>) {
        questionIds.chunked(500).forEach { removeKillsByQuestionsChunk(it) }
    }

    @Query("SELECT k.* FROM kill_records k LEFT JOIN banks b ON b.id = k.bankId LEFT JOIN banks g ON g.id = b.groupId WHERE COALESCE(b.archived, 0) = 0 AND COALESCE(g.archived, 0) = 0 ORDER BY k.killedAt DESC")
    fun observeKills(): Flow<List<KillRecord>>

    @Query("SELECT * FROM kill_records WHERE questionId = :questionId")
    suspend fun getKill(questionId: Long): KillRecord?

    // ---- 本地学习数据管理（设置页） ----

    /** 导出用：全部作答记录 */
    @Query("SELECT * FROM attempt_records ORDER BY answeredAt ASC")
    suspend fun allAttempts(): List<AttemptRecord>

    /** 导出用：全部错题记录 */
    @Query("SELECT * FROM wrong_records ORDER BY lastWrongAt ASC")
    suspend fun allWrong(): List<WrongRecord>

    /** 导出用：全部收藏 */
    @Query("SELECT * FROM favorites ORDER BY createdAt ASC")
    suspend fun allFavorites(): List<FavoriteRecord>

    /** 导出用：全部斩题记录 */
    @Query("SELECT * FROM kill_records ORDER BY killedAt ASC")
    suspend fun allKills(): List<KillRecord>

    /** 清空收藏夹（返回删除条数） */
    @Query("DELETE FROM favorites")
    suspend fun clearAllFavorites(): Int

    /** 重置刷题进度（游标/乱序队列全清，题库与作答历史保留） */
    @Query("DELETE FROM study_progress")
    suspend fun clearAllProgress(): Int

    @Query("DELETE FROM attempt_records")
    suspend fun deleteAllAttempts(): Int

    @Query("DELETE FROM wrong_records")
    suspend fun deleteAllWrong(): Int

    @Query("DELETE FROM kill_records")
    suspend fun deleteAllKills(): Int

    @Insert
    suspend fun insertAttempts(records: List<AttemptRecord>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWrongs(records: List<WrongRecord>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFavorites(records: List<FavoriteRecord>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertKills(records: List<KillRecord>)

    @Transaction
    suspend fun recordRoundCorrectBatch(questionIds: List<Long>, masteryThreshold: Int = 1) {
        val threshold = masteryThreshold.coerceIn(1, 5)
        questionIds.distinct().forEach { qid ->
            val existing = getWrong(qid) ?: return@forEach
            if (existing.mastered) return@forEach
            val next = existing.correctStreak + 1
            if (next >= threshold) {
                upsertWrong(existing.copy(mastered = true, rebrushFailed = false, correctStreak = next))
            } else {
                upsertWrong(existing.copy(correctStreak = next))
            }
        }
    }

    @Transaction
    suspend fun submitAnswer(
        record: AttemptRecord,
        existingWrong: WrongRecord?,
        deferMastered: Boolean = false,
        isRebrush: Boolean = false,
        masteryThreshold: Int = 1,
        autoKill: Boolean = false
    ) {
        // 在写入本次作答前检查跨轮次、跨模式的已判分历史。撤斩不会重置首次机会。
        if (autoKill && record.correctKnown && record.correct && !record.selfRated && !isRebrush &&
            (record.mode == StudyMode.SEQUENTIAL || record.mode == StudyMode.SPEED || record.mode == StudyMode.RANDOM) &&
            !hasGradedAttempt(record.questionId) && getKill(record.questionId) == null
        ) {
            addKill(KillRecord(questionId = record.questionId, bankId = record.bankId))
        }
        insertAttempt(record)
        if (!record.correctKnown) return
        if (!record.correct) {
            if (existingWrong != null) {
                upsertWrong(
                    existingWrong.copy(
                        wrongCount = existingWrong.wrongCount + 1,
                        lastWrongAt = record.answeredAt,
                        mastered = false,
                        rebrushFailed = existingWrong.rebrushFailed || isRebrush,
                        correctStreak = 0
                    )
                )
            } else {
                upsertWrong(
                    WrongRecord(
                        questionId = record.questionId,
                        bankId = record.bankId,
                        wrongCount = 1,
                        lastWrongAt = record.answeredAt,
                        rebrushFailed = isRebrush,
                        correctStreak = 0
                    )
                )
            }
        } else if (existingWrong != null && !deferMastered && !existingWrong.mastered) {
            val next = existingWrong.correctStreak + 1
            if (next >= masteryThreshold.coerceIn(1, 5)) {
                upsertWrong(existingWrong.copy(mastered = true, rebrushFailed = false, correctStreak = next))
            } else {
                upsertWrong(existingWrong.copy(correctStreak = next))
            }
        }
    }
}

@Dao
interface ProviderDao {
    @Query("SELECT * FROM llm_providers ORDER BY createdAt ASC")
    fun observeAll(): Flow<List<LlmProvider>>

    @Query("SELECT * FROM llm_providers WHERE enabled = 1 ORDER BY createdAt ASC")
    fun observeEnabled(): Flow<List<LlmProvider>>

    @Query("SELECT * FROM llm_providers WHERE isPrimary = 1 LIMIT 1")
    suspend fun getPrimary(): LlmProvider?

    @Query("SELECT * FROM llm_providers WHERE isPrimary = 1 LIMIT 1")
    fun observePrimary(): Flow<LlmProvider?>

    @Query("SELECT * FROM llm_providers WHERE id = :id")
    suspend fun getById(id: Long): LlmProvider?

    @Insert
    suspend fun insert(provider: LlmProvider): Long

    @Update
    suspend fun update(provider: LlmProvider)

    @Query("DELETE FROM llm_providers WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE llm_providers SET isPrimary = 0")
    suspend fun clearPrimary()
}

@Dao
interface ImportJobDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(job: ImportJob)

    @Query("SELECT * FROM import_jobs ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<ImportJob>>

    @Query("SELECT * FROM import_jobs WHERE id = :id")
    suspend fun getById(id: String): ImportJob?

    @Query("SELECT * FROM import_jobs WHERE id = :id")
    fun observe(id: String): Flow<ImportJob?>

    /** 还在进行中的任务（进程重启后自愈用） */
    @Query("SELECT * FROM import_jobs WHERE stage IN ('INGEST', 'PARSE') ORDER BY createdAt DESC")
    suspend fun activeJobs(): List<ImportJob>

    @Query("DELETE FROM import_jobs WHERE id = :id")
    suspend fun delete(id: String)

    /** 窗口内的导入任务（用量统计用） */
    @Query("SELECT * FROM import_jobs WHERE createdAt >= :since")
    suspend fun since(since: Long): List<ImportJob>
}

@Dao
interface GenerateJobDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(job: GenerateJob)

    @Query("SELECT * FROM generate_jobs WHERE bankId = :bankId")
    fun observe(bankId: Long): Flow<GenerateJob?>

    @Query("SELECT * FROM generate_jobs WHERE bankId = :bankId")
    suspend fun get(bankId: Long): GenerateJob?

    /** 窗口内的生成任务（用量统计用，按 updatedAt 近似任务完成时间） */
    @Query("SELECT * FROM generate_jobs WHERE updatedAt >= :since")
    suspend fun since(since: Long): List<GenerateJob>
}

@Dao
interface BalanceSnapshotDao {
    @Insert
    suspend fun insert(snapshot: BalanceSnapshot): Long

    /** 该 provider 最近一次快照（判断是否需要再采一次） */
    @Query("SELECT * FROM balance_snapshots WHERE providerId = :providerId ORDER BY sampledAt DESC LIMIT 1")
    suspend fun latest(providerId: Long): BalanceSnapshot?

    /**
     * 窗口内快照。多取一条窗口起点之前的值 —— 只有「起点之前」和「窗口内第一条」
     * 之间的差值才能覆盖窗口开头那段时间的消费。
     */
    @Query("SELECT * FROM balance_snapshots WHERE providerId = :providerId AND sampledAt >= :since ORDER BY sampledAt ASC")
    suspend fun since(providerId: Long, since: Long): List<BalanceSnapshot>

    @Query("SELECT * FROM balance_snapshots WHERE providerId = :providerId AND sampledAt < :before ORDER BY sampledAt DESC LIMIT 1")
    suspend fun lastBefore(providerId: Long, before: Long): BalanceSnapshot?

    /** 只留最近 [before] 之后的快照，避免无限增长 */
    @Query("DELETE FROM balance_snapshots WHERE sampledAt < :before")
    suspend fun purgeBefore(before: Long): Int
}

@Dao
interface AiUsageDao {
    @Query("SELECT * FROM ai_usage_records WHERE taskId = :task")
    suspend fun forImport(task: String): List<AiUsageRecord>

    @Insert
    suspend fun insert(record: AiUsageRecord)

    @Query("SELECT * FROM ai_usage_records WHERE createdAt >= :since ORDER BY createdAt ASC")
    suspend fun since(since: Long): List<AiUsageRecord>

    @Query("DELETE FROM ai_usage_records WHERE createdAt < :before")
    suspend fun purgeBefore(before: Long)
}

@Dao
interface KnowledgeDao {
    @Query("SELECT * FROM knowledge_bases ORDER BY updatedAt DESC")
    fun observeAllBases(): Flow<List<KnowledgeBase>>

    @Query("SELECT * FROM knowledge_bases ORDER BY updatedAt DESC")
    suspend fun allBases(): List<KnowledgeBase>

    @Query("SELECT * FROM knowledge_bases WHERE sourceBankId = :bankId ORDER BY updatedAt DESC")
    fun observeBySourceBank(bankId: Long): Flow<List<KnowledgeBase>>

    @Query("SELECT * FROM knowledge_bases WHERE sourceBankId = :bankId ORDER BY updatedAt DESC")
    suspend fun getBySourceBank(bankId: Long): List<KnowledgeBase>

    @Query("SELECT * FROM knowledge_bases WHERE id = :id")
    fun observeBase(id: Long): Flow<KnowledgeBase?>

    @Query("SELECT * FROM knowledge_bases WHERE id = :id")
    suspend fun getBase(id: Long): KnowledgeBase?

    @Insert
    suspend fun insertBase(kb: KnowledgeBase): Long

    @Update
    suspend fun updateBase(kb: KnowledgeBase)

    @Query("DELETE FROM knowledge_bases WHERE id = :id")
    suspend fun deleteBase(id: Long)

    @Query("DELETE FROM knowledge_bases")
    suspend fun deleteAllBases()

    // ---- 知识点节点 ----
    @Query("SELECT * FROM knowledge_nodes WHERE kbId = :kbId ORDER BY orderIndex ASC, id ASC")
    fun observeNodes(kbId: Long): Flow<List<KnowledgeNode>>

    @Query("SELECT * FROM knowledge_nodes WHERE kbId = :kbId ORDER BY orderIndex ASC, id ASC")
    suspend fun nodesOf(kbId: Long): List<KnowledgeNode>

    @Query("SELECT * FROM knowledge_nodes ORDER BY kbId ASC, orderIndex ASC, id ASC")
    suspend fun allNodes(): List<KnowledgeNode>

    @Query("SELECT * FROM knowledge_nodes WHERE id = :id")
    suspend fun getNode(id: Long): KnowledgeNode?

    @Insert
    suspend fun insertNode(node: KnowledgeNode): Long

    @Insert
    suspend fun insertNodes(nodes: List<KnowledgeNode>): List<Long>

    @Update
    suspend fun updateNode(node: KnowledgeNode)

    @Query("DELETE FROM knowledge_nodes WHERE id IN (:ids)")
    suspend fun deleteNodesByIds(ids: List<Long>)

    @Query("DELETE FROM knowledge_nodes WHERE kbId = :kbId")
    suspend fun deleteNodesByKb(kbId: Long)

    @Query("DELETE FROM knowledge_nodes")
    suspend fun deleteAllNodes()

    @Query("SELECT COUNT(*) FROM knowledge_nodes WHERE kbId = :kbId")
    suspend fun countNodes(kbId: Long): Int

    @Query("UPDATE knowledge_bases SET nodeCount = :count, updatedAt = :updatedAt WHERE id = :kbId")
    suspend fun updateNodeCount(kbId: Long, count: Int, updatedAt: Long = System.currentTimeMillis())

    @Query(
        "UPDATE knowledge_nodes SET masteryCorrect = masteryCorrect + :correctDelta, " +
            "masteryTotal = masteryTotal + :totalDelta, lastPracticedAt = :practicedAt, updatedAt = :practicedAt " +
            "WHERE id = :nodeId"
    )
    suspend fun addNodeMastery(nodeId: Long, correctDelta: Int, totalDelta: Int, practicedAt: Long)

    // ---- 知识点关系边 ----
    @Query("SELECT * FROM knowledge_links WHERE kbId = :kbId ORDER BY id ASC")
    fun observeLinks(kbId: Long): Flow<List<KnowledgeLink>>

    @Query("SELECT * FROM knowledge_links WHERE kbId = :kbId ORDER BY id ASC")
    suspend fun linksOf(kbId: Long): List<KnowledgeLink>

    @Query("SELECT * FROM knowledge_links ORDER BY kbId ASC, id ASC")
    suspend fun allLinks(): List<KnowledgeLink>

    @Insert
    suspend fun insertLink(link: KnowledgeLink): Long

    @Insert
    suspend fun insertLinks(links: List<KnowledgeLink>)

    @Query("DELETE FROM knowledge_links WHERE id = :id")
    suspend fun deleteLink(id: Long)

    @Query("DELETE FROM knowledge_links WHERE kbId = :kbId")
    suspend fun deleteLinksByKb(kbId: Long)

    @Query("DELETE FROM knowledge_links")
    suspend fun deleteAllLinks()

    @Query("DELETE FROM knowledge_links WHERE fromNodeId IN (:nodeIds) OR toNodeId IN (:nodeIds)")
    suspend fun deleteLinksTouchingNodes(nodeIds: List<Long>)

    // ---- 自定义风格模板 ----
    @Query("SELECT * FROM knowledge_style_presets ORDER BY createdAt DESC")
    fun observeStylePresets(): Flow<List<KnowledgeStylePreset>>

    @Query("SELECT * FROM knowledge_style_presets ORDER BY createdAt DESC")
    suspend fun allStylePresets(): List<KnowledgeStylePreset>

    @Insert
    suspend fun insertStylePreset(preset: KnowledgeStylePreset): Long

    @Query("DELETE FROM knowledge_style_presets WHERE id = :id")
    suspend fun deleteStylePreset(id: Long)
}

@Dao
interface AiPracticeDao {
    @Query("SELECT * FROM ai_practice_sessions ORDER BY createdAt DESC")
    fun observeAllSessions(): Flow<List<AiPracticeSession>>

    @Query("SELECT * FROM ai_practice_sessions ORDER BY createdAt DESC")
    suspend fun allSessions(): List<AiPracticeSession>

    @Query("SELECT * FROM ai_practice_sessions WHERE kbId = :kbId ORDER BY createdAt DESC")
    fun observeSessionsForKb(kbId: Long): Flow<List<AiPracticeSession>>

    @Query("SELECT * FROM ai_practice_sessions WHERE id = :id")
    fun observeSession(id: String): Flow<AiPracticeSession?>

    @Query("SELECT * FROM ai_practice_sessions WHERE id = :id")
    suspend fun getSession(id: String): AiPracticeSession?

    @Query("SELECT * FROM ai_practice_sessions WHERE savedBankId = :bankId ORDER BY createdAt DESC LIMIT 1")
    suspend fun getSessionBySavedBankId(bankId: Long): AiPracticeSession?

    @Query("DELETE FROM ai_practice_sessions WHERE savedBankId = :bankId")
    suspend fun deleteSessionsBySavedBankId(bankId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSession(session: AiPracticeSession)

    @Query("DELETE FROM ai_practice_sessions WHERE id = :id")
    suspend fun deleteSession(id: String)

    @Query("DELETE FROM ai_practice_sessions")
    suspend fun deleteAllSessions()

    // ---- 练习题 ----
    @Query("SELECT * FROM ai_practice_questions WHERE sessionId = :sessionId ORDER BY orderIndex ASC, id ASC")
    fun observeQuestions(sessionId: String): Flow<List<AiPracticeQuestion>>

    @Query("SELECT * FROM ai_practice_questions WHERE sessionId = :sessionId ORDER BY orderIndex ASC, id ASC")
    suspend fun questionsOf(sessionId: String): List<AiPracticeQuestion>

    @Query("SELECT * FROM ai_practice_questions ORDER BY sessionId ASC, orderIndex ASC, id ASC")
    suspend fun allQuestions(): List<AiPracticeQuestion>

    @Insert
    suspend fun insertQuestions(questions: List<AiPracticeQuestion>): List<Long>

    @Update
    suspend fun updateQuestion(question: AiPracticeQuestion)

    @Query("DELETE FROM ai_practice_questions WHERE sessionId = :sessionId")
    suspend fun deleteQuestionsBySession(sessionId: String)

    @Query("DELETE FROM ai_practice_questions")
    suspend fun deleteAllQuestions()
}

@Dao
interface PomodoroDao {
    @Insert
    suspend fun insert(session: PomodoroSession): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(sessions: List<PomodoroSession>)

    @Query("SELECT * FROM pomodoro_sessions ORDER BY startedAt DESC")
    suspend fun allSessions(): List<PomodoroSession>

    @Query("SELECT * FROM pomodoro_sessions ORDER BY startedAt DESC")
    fun observeAll(): Flow<List<PomodoroSession>>

    @Query("DELETE FROM pomodoro_sessions")
    suspend fun deleteAll()
}
