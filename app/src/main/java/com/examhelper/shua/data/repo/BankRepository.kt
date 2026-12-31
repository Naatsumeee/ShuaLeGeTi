package com.examhelper.shua.data.repo

import androidx.room.withTransaction
import com.examhelper.shua.data.db.AppDatabase
import com.examhelper.shua.data.db.BankDao
import com.examhelper.shua.data.db.Question
import com.examhelper.shua.data.db.QuestionBank
import com.examhelper.shua.data.db.QuestionDao
import com.examhelper.shua.data.db.QuestionType
import com.examhelper.shua.data.db.RecordDao
import com.examhelper.shua.data.db.ProgressDao
import com.examhelper.shua.data.model.ChapterSummary
import com.examhelper.shua.data.model.JudgeOptions
import com.examhelper.shua.data.model.JsonCodec
import com.examhelper.shua.data.model.ParsedQuestion
import com.examhelper.shua.data.model.ShuaBankFile
import com.examhelper.shua.data.model.ShuaQuestionJson
import com.examhelper.shua.data.parse.HeadingClassifier
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.serialization.encodeToString

class BankRepository(
    private val db: AppDatabase,
    private val bankDao: BankDao = db.bankDao(),
    private val questionDao: QuestionDao = db.questionDao(),
    private val progressDao: ProgressDao = db.progressDao(),
    private val recordDao: RecordDao = db.recordDao()
) {
    fun observeBanks(): Flow<List<QuestionBank>> = combine(
        bankDao.observeAll(),
        questionDao.observeCountsByBank()
    ) { banks, countRows ->
        withLiveGroupCounts(banks, countRows.associate { it.bankId to it.cnt })
    }

    suspend fun getBank(id: Long): QuestionBank? = bankDao.getById(id)

    /** 题库组包含的子题库（组本身不复制题目） */
    suspend fun getGroupBanks(groupId: Long): List<QuestionBank> = bankDao.getGroupBanks(groupId)

    /**
     * 解析「首页卡片 → 可作答的题目集合」。
     *
     * 普通题库直接取自己的题；题库组把组内子题库按组内顺序拼接。
     * **合并题库**是真实题库（题目已搬到自己名下），所以也走普通分支。
     */
    suspend fun getQuestionsForCard(bank: QuestionBank): List<Question> {
        if (!bank.isGroup) return questionDao.getByBank(bank.id)
        val children = bankDao.getGroupBanks(bank.id)
        return children.flatMap { questionDao.getByBank(it.id) }
    }

    suspend fun cardQuestionCount(bank: QuestionBank): Int =
        if (bank.isGroup) bankDao.getGroupBanks(bank.id).sumOf { it.questionCount }
        else bank.questionCount

    /**
     * 首页卡片上「题库组」的真实题数 / 学习记录同步。
     *
     * 组本身不搬题目，子题库的 bankId 仍指向自身；因此：
     * - 统计只做聚合；
     * - 组内刷题仍以子题库 id 落 attempt/wrong，错题本自然会显示子题库名。
     * 这里先从 groupId 找子题库，再按子题库 id 批量取题，避免 N+1。
     */
    suspend fun groupQuestionStats(group: QuestionBank): Pair<Int, Int> {
        if (!group.isGroup) return group.questionCount to group.questionCount
        val children = bankDao.getGroupBanks(group.id)
        val ids = children.map { it.id }
        val questions = if (ids.isEmpty()) emptyList() else questionDao.getByBanks(ids)
        return questions.size to children.size
    }

    /** 新建题库组；只建立归属关系，不移动任何题目 */
    suspend fun createGroup(name: String, note: String?, color: Long?, childIds: List<Long>): Long {
        val children = childIds.distinct().mapNotNull { bankDao.getById(it) }
        require(children.size == childIds.distinct().size) { "部分题库已不存在" }
        require(children.none { it.isGroup }) { "题库组暂不支持嵌套，请选择组内题库" }
        val now = System.currentTimeMillis()
        val totalQuestions = children.sumOf { questionDao.countByBank(it.id) }
        val id = bankDao.insert(
            QuestionBank(
                name = name.trim().ifBlank { "未命名题库组" },
                note = note?.trim()?.takeIf { it.isNotBlank() },
                accentColor = color,
                isGroup = true,
                questionCount = totalQuestions,
                updatedAt = now
            )
        )
        childIds.distinct().forEach { child -> bankDao.setGroup(child, id) }
        return id
    }

    /**
     * 编辑题库组（改名/备注/配色 + 成员调整/拆分）：
     * - 取消勾选的子题库移回首页顶层；
     * - 新勾选的未分组题库归入该组；
     * - 若组内子题库全部被拆出，自动解散该空题库组。
     */
    suspend fun updateGroupMembership(
        groupId: Long,
        name: String,
        note: String?,
        color: Long?,
        memberBankIds: List<Long>
    ) {
        val trimmed = name.trim().ifBlank { "未命名题库组" }
        val targetSet = memberBankIds.distinct().toSet()
        db.withTransaction {
            val group = bankDao.getById(groupId) ?: return@withTransaction
            if (!group.isGroup) return@withTransaction
            val now = System.currentTimeMillis()
            val currentChildren = bankDao.getGroupBanks(groupId)
            currentChildren.forEach { child ->
                if (child.id !in targetSet) {
                    bankDao.setGroup(child.id, null)
                }
            }
            if (targetSet.isEmpty()) {
                bankDao.clearGroup(groupId)
                bankDao.deleteById(groupId)
                progressDao.deleteByBank(groupId)
                return@withTransaction
            }
            targetSet.forEach { id ->
                val b = bankDao.getById(id)
                if (b != null && !b.isGroup && b.groupId != groupId) {
                    bankDao.setGroup(id, groupId)
                }
            }
            val totalCount = targetSet.sumOf { questionDao.countByBank(it) }
            bankDao.update(
                group.copy(
                    name = trimmed,
                    note = note?.trim()?.takeIf { it.isNotBlank() },
                    accentColor = color,
                    questionCount = totalCount,
                    updatedAt = now
                )
            )
        }
    }

    /**
     * 合并题库：把选中题库的题目与学习记录搬到新题库，然后删除旧库。
     *
     * 不能只做展示聚合：用户要求「合并后的题库」在错题本中也同步，
     * 所以 attempt/wrong/favorite/kill 的 bankId 必须一起迁移。
     * 原子题库 id 存在 mergedFromJson，用于撤销时重建空壳与恢复归属关系。
     */
    suspend fun mergeBanks(name: String, note: String?, color: Long?, sourceIds: List<Long>): Long {
        val ids = sourceIds.distinct()
        require(ids.size >= 2) { "至少选择两个题库才能合并" }
        return db.withTransaction {
            val sources = ids.mapNotNull { bankDao.getById(it) }.sortedBy { it.createdAt }
            require(sources.size == ids.size) { "部分题库已不存在" }
            require(sources.none { it.isGroup }) { "题库组暂不支持直接合并，请选择组内题库" }
            val sourceQuestions = sources.associate { it.id to questionDao.getByBank(it.id) }
            val now = System.currentTimeMillis()
            val mergedId = bankDao.insert(
                QuestionBank(
                    name = name.trim().ifBlank { sources.first().name },
                    note = note?.trim()?.takeIf { it.isNotBlank() },
                    accentColor = color,
                    questionCount = sourceQuestions.values.sumOf { it.size },
                    updatedAt = now
                )
            )
            var order = 0
            sources.forEach { source ->
                // **保留原题 id，只改归属和顺序**。复制成新 id 会让撤销快照失效，
                // 也会让尝试/错题/收藏等按 questionId 关联的记录变成孤儿。
                sourceQuestions.getValue(source.id).forEach { q ->
                    questionDao.moveQuestion(q.id, mergedId, order++)
                }
                recordDao.moveAttemptsBank(source.id, mergedId)
                recordDao.moveWrongBank(source.id, mergedId)
                recordDao.moveFavoritesBank(source.id, mergedId)
                recordDao.moveKillsBank(source.id, mergedId)
                progressDao.deleteByBank(source.id)
                bankDao.deleteById(source.id)
            }
            // 完整快照：撤销合并时按原 bankId/原题 id/原顺序还原，不能只恢复空壳。
            val snapshot = MergeSnapshot(
                banks = sources.map { s ->
                    MergeBankSnapshot(
                        id = s.id,
                        name = s.name,
                        sourceFileName = s.sourceFileName,
                        questionCount = sourceQuestions.getValue(s.id).size,
                        createdAt = s.createdAt,
                        updatedAt = s.updatedAt,
                        pinned = s.pinned,
                        archived = s.archived,
                        groupId = s.groupId,
                        isGroup = s.isGroup,
                        accentColor = s.accentColor,
                        note = s.note,
                        sortOrder = s.sortOrder
                    )
                },
                questions = sources.flatMap { source ->
                    sourceQuestions.getValue(source.id).map { q ->
                        MergeQuestionSnapshot(
                            bankId = source.id,
                            questionId = q.id,
                            order = q.orderInBank
                        )
                    }
                }
            )
            // mergedFromJson 只存原 id，保留给旧版数据/调试；真正撤销用完整快照。
            bankDao.setMergedState(
                mergedId,
                count = order,
                snapshot = JsonCodec.json.encodeToString(sources.map { it.id }),
                mergeSnapshot = MergeSnapshotCodec.encode(snapshot),
                now = now
            )
            mergedId
        }
    }

    /** 撤销合并：删除合并库，按完整快照恢复原题库、题目顺序与学习记录归属。 */
    suspend fun undoMerge(mergedId: Long): Boolean {
        return db.withTransaction {
            val merged = bankDao.getById(mergedId) ?: return@withTransaction false
            val raw = merged.mergedFromJson ?: return@withTransaction false
            val ids = runCatching {
                JsonCodec.json.decodeFromString<List<Long>>(raw)
            }.getOrDefault(emptyList())
            if (ids.isEmpty()) return@withTransaction false
            val snapshot = MergeSnapshotCodec.decode(merged.mergeSnapshotJson)
                ?: return@withTransaction false
            if (snapshot.banks.map { it.id }.toSet() != ids.toSet()) {
                return@withTransaction false
            }
            snapshot.banks.forEach { saved ->
                bankDao.insert(
                    QuestionBank(
                        id = saved.id,
                        name = saved.name,
                        sourceFileName = saved.sourceFileName,
                        questionCount = saved.questionCount,
                        createdAt = saved.createdAt,
                        updatedAt = saved.updatedAt,
                        pinned = saved.pinned,
                        archived = saved.archived,
                        groupId = saved.groupId,
                        isGroup = saved.isGroup,
                        accentColor = saved.accentColor,
                        note = saved.note,
                        sortOrder = saved.sortOrder
                    )
                )
            }
            snapshot.questions.forEach { saved ->
                questionDao.moveQuestion(saved.questionId, saved.bankId, saved.order)
            }
            // 题目归属已恢复，记录再按 questionId 对应到正确原题库；一次 SQL 完成，
            // 不会像按题库循环搬移那样把同一批记录反复搬到最后一个题库。
            recordDao.restoreAttemptsBankFromQuestions(mergedId)
            recordDao.restoreWrongBankFromQuestions(mergedId)
            recordDao.restoreFavoritesBankFromQuestions(mergedId)
            recordDao.restoreKillsBankFromQuestions(mergedId)
            bankDao.deleteById(mergedId)
            true
        }
    }

    fun observeQuestions(bankId: Long): Flow<List<Question>> = questionDao.observeByBank(bankId)

    suspend fun getQuestions(bankId: Long): List<Question> = questionDao.getByBank(bankId)

    suspend fun getQuestionsByIds(ids: List<Long>): List<Question> =
        if (ids.isEmpty()) emptyList() else questionDao.getByIds(ids)

    suspend fun countNoAnswer(bankId: Long): Int = questionDao.countNoAnswer(bankId)

    suspend fun countAiGenerated(bankId: Long): Int = questionDao.countAiGenerated(bankId)

    suspend fun countNoAnalysis(bankId: Long): Int = questionDao.countNoAnalysis(bankId)

    private fun ParsedQuestion.toEntity(bankId: Long, order: Int): Question {
        // 判断题统一在这里补选项+对齐答案字母：所有导入路径（正则解析 / AI 解析 /
        // JSON 导入）最后都会走到这里，放在这里一处就够，不必每个解析器各写一遍。
        val (judgeOpts, judgeAns) = JudgeOptions.normalize(type, options, answer)
        val finalOptions = if (type == QuestionType.JUDGE) judgeOpts else options
        val finalAnswer = if (type == QuestionType.JUDGE) judgeAns else answer
        // 章节名最后一道闸：OCR/AI 导入路径走 cleanChapter 过滤题型假标题；
        // 从标准题库文件导入（preserveChapter = true）则保留用户手动调整好的章节名。
        val finalChapter = if (preserveChapter) {
            chapter?.trim()?.takeIf { it.isNotEmpty() }
        } else {
            HeadingClassifier.cleanChapter(chapter)
        }
        return Question(
            bankId = bankId,
            orderInBank = order,
            chapter = finalChapter,
            type = type,
            subtype = subtype,
            stem = stem,
            sharedStem = sharedStem,
            sharedOptionsJson = sharedOptions.takeIf { it.isNotEmpty() }?.let(JsonCodec::encodeOptions),
            optionsJson = finalOptions.takeIf { it.isNotEmpty() }?.let(JsonCodec::encodeOptions),
            answer = finalAnswer,
            analysis = analysis,
            sourcePage = sourcePage,
            aiGenerated = aiGenerated,
            deepSolved = deepSolved,
            minimalSolved = minimalSolved,
            confidence = confidence,
            agreement = agreement,
            dissentJson = dissent.takeIf { it.isNotEmpty() }?.let(JsonCodec::encodeDissent),
            notesJson = JsonCodec.encodeNotes(notes),
            imagesJson = JsonCodec.encodeImages(images)
        )
    }

    /** 由解析结果创建题库 */
    suspend fun createBank(name: String, sourceFileName: String?, parsed: List<ParsedQuestion>): Long {
        val bankId = bankDao.insert(
            QuestionBank(name = name, sourceFileName = sourceFileName, questionCount = parsed.size)
        )
        questionDao.insertAll(parsed.mapIndexed { index, p -> p.toEntity(bankId, index) })
        return bankId
    }

    /** 把新导入的题目追加到已有题库末尾，章节/题目顺序严格按本次导入顺序。 */
    suspend fun appendQuestions(bankId: Long, parsed: List<ParsedQuestion>): Long {
        require(parsed.isNotEmpty()) { "没有可追加的题目" }
        return db.withTransaction {
            val bank = bankDao.getById(bankId) ?: error("目标题库不存在")
            require(!bank.isGroup) { "题库组不能直接添加题目，请选择组内题库" }
            val start = questionDao.nextOrder(bankId)
            questionDao.insertAll(parsed.mapIndexed { index, p -> p.toEntity(bankId, start + index) })
            bankDao.update(
                bank.copy(
                    questionCount = questionDao.countByBank(bankId),
                    updatedAt = System.currentTimeMillis()
                )
            )
            bankId
        }
    }

    /** 在指定下标插入若干题目，强制统一归属为 [chapter]（不破坏原有分章结构）。 */
    suspend fun insertQuestionsAt(
        bankId: Long,
        insertIndex: Int,
        chapter: String?,
        parsed: List<ParsedQuestion>
    ): Int {
        require(parsed.isNotEmpty()) { "没有可插入的题目" }
        val targetChapter = chapter?.trim()?.takeIf { it.isNotEmpty() }
        return db.withTransaction {
            val bank = bankDao.getById(bankId) ?: error("目标题库不存在")
            require(!bank.isGroup) { "题库组不能直接添加题目，请选择组内题库" }
            val existing = questionDao.getByBank(bankId)
            val sanitized = parsed.map { it.copy(chapter = targetChapter, preserveChapter = true) }
            val newIds = questionDao.insertAll(
                sanitized.mapIndexed { idx, p -> p.toEntity(bankId, existing.size + idx) }
            )
            val orderedIds = computeInsertedOrder(existing.map { it.id }, newIds, insertIndex)
            val chapterById = HashMap<Long, String?>(orderedIds.size).apply {
                existing.forEach { put(it.id, it.chapter?.trim()?.takeIf { c -> c.isNotEmpty() }) }
                newIds.forEach { put(it, targetChapter) }
            }
            questionDao.applyOrderAndChapters(
                orderedIds.mapIndexed { idx, id -> Triple(id, idx, chapterById[id]) }
            )
            bankDao.update(
                bank.copy(
                    questionCount = orderedIds.size,
                    updatedAt = System.currentTimeMillis()
                )
            )
            newIds.size
        }
    }

    /** 删除单道题目并清理其关联学习记录与孤儿配图。 */
    suspend fun deleteQuestion(bankId: Long, questionId: Long): Boolean =
        deleteQuestions(bankId, listOf(questionId)) == 1

    // 同一道题也可能在题库组或其他模式的锁定题单中，保留原轮次和剩余题序。
    private suspend fun pruneDeletedQuestions(ids: Set<Long>) {
        for (p in progressDao.lockedRounds()) {
            val locked = JsonCodec.decodeIdList(p.lockedQuestionIdsJson)
            val random = JsonCodec.decodeIdList(p.randomOrderJson)
            val shuffled = p.mode == com.examhelper.shua.data.db.StudyMode.RANDOM
            val order = if (shuffled) random else locked
            if (order.none { it in ids }) continue
            val remaining = order.filterNot { it in ids }
            if (remaining.isEmpty()) {
                progressDao.deleteOne(p.bankId, p.mode)
                continue
            }
            val cursor = if (shuffled) p.randomCursor else p.currentIndex
            val next = if (cursor >= order.size) remaining.size else
                order.take(cursor.coerceAtLeast(0)).count { it !in ids }.coerceAtMost(remaining.lastIndex)
            progressDao.upsert(
                p.copy(
                    lockedQuestionIdsJson = JsonCodec.encodeIdList(locked.filterNot { it in ids }),
                    randomOrderJson = if (shuffled) JsonCodec.encodeIdList(remaining) else p.randomOrderJson,
                    currentIndex = if (shuffled) p.currentIndex else next,
                    randomCursor = if (shuffled) next else p.randomCursor
                )
            )
        }
    }

    /** 批量删除指定题库内的多道题目并清理关联学习记录与孤儿配图。 */
    suspend fun deleteQuestions(bankId: Long, questionIds: Collection<Long>): Int {
        val uniqueIds = questionIds.distinct()
        if (uniqueIds.isEmpty()) return 0
        val deletedCount = db.withTransaction {
            val validIds = questionDao.getByIds(uniqueIds)
                .filter { it.bankId == bankId }
                .map { it.id }
            if (validIds.isEmpty()) return@withTransaction 0
            questionDao.deleteByIds(validIds)
            recordDao.deleteAttemptsByQuestions(validIds)
            recordDao.removeWrongsByQuestions(validIds)
            recordDao.removeFavoritesByQuestions(validIds)
            recordDao.removeKillsByQuestions(validIds)
            pruneDeletedQuestions(validIds.toSet())
            val remaining = questionDao.getByBank(bankId)
            if (remaining.isNotEmpty()) {
                questionDao.applyOrderAndChapters(
                    remaining.mapIndexed { idx, q ->
                        Triple(q.id, idx, q.chapter?.trim()?.takeIf { it.isNotEmpty() })
                    }
                )
            }
            bankDao.getById(bankId)?.let { bank ->
                bankDao.update(
                    bank.copy(
                        questionCount = remaining.size,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
            validIds.size
        }
        if (deletedCount > 0) pruneOrphanImagesSafely()
        return deletedCount
    }

    suspend fun deleteBank(bankId: Long) {
        val bank = bankDao.getById(bankId)
        if (bank?.isGroup == true) {
            bankDao.clearGroup(bankId)
        }
        questionDao.deleteByBank(bankId)
        progressDao.deleteByBank(bankId)
        recordDao.deleteAttemptsByBank(bankId)
        recordDao.deleteWrongByBank(bankId)
        recordDao.deleteFavoritesByBank(bankId)
        recordDao.deleteKillsByBank(bankId)
        db.aiPracticeDao().deleteSessionsBySavedBankId(bankId)
        bankDao.deleteById(bankId)
        pruneOrphanImagesSafely()
    }

    /**
     * 将单个子题库移出题库组（回到首页顶层）；
     * 若移除后题库组为空，自动解散该空题库组并返回 true。
     */
    suspend fun removeBankFromGroup(groupId: Long, childId: Long): Boolean = db.withTransaction {
        bankDao.setGroup(childId, null)
        val remaining = bankDao.getGroupBanks(groupId)
        if (remaining.isEmpty()) {
            bankDao.deleteById(groupId)
            progressDao.deleteByBank(groupId)
            true
        } else {
            val group = bankDao.getById(groupId)
            if (group != null) {
                val total = remaining.sumOf { questionDao.countByBank(it.id) }
                bankDao.update(group.copy(questionCount = total))
            }
            false
        }
    }

    /**
     * 删除题库组内的单个子题库；
     * 若删除后题库组为空，自动解散该空题库组并返回 true。
     */
    suspend fun deleteChildInGroup(groupId: Long, childId: Long): Boolean {
        deleteBank(childId)
        return db.withTransaction {
            val remaining = bankDao.getGroupBanks(groupId)
            if (remaining.isEmpty()) {
                bankDao.deleteById(groupId)
                progressDao.deleteByBank(groupId)
                true
            } else {
                val group = bankDao.getById(groupId)
                if (group != null) {
                    val total = remaining.sumOf { questionDao.countByBank(it.id) }
                    bankDao.update(group.copy(questionCount = total))
                }
                false
            }
        }
    }

    private suspend fun pruneOrphanImagesSafely() {
        runCatching {
            val ctx = com.examhelper.shua.ShuaApp.instance
            val referenced = questionDao.allImagesJson()
                .flatMap { JsonCodec.decodeImages(it) }
                .toSet()
            com.examhelper.shua.data.storage.QuestionImageStore.pruneOrphans(ctx, referenced)
        }
    }

    suspend fun bankImageCount(bankId: Long): Int =
        questionDao.getByBank(bankId)
            .flatMap { JsonCodec.decodeImages(it.imagesJson) }
            .distinct()
            .size

    suspend fun saveQuestionWithImageTransfers(
        updated: Question,
        removedFromSources: Map<Long, Set<String>>
    ) {
        db.withTransaction {
            questionDao.update(updated)
            removedFromSources.forEach { (sourceId, names) ->
                if (sourceId == updated.id || names.isEmpty()) return@forEach
                val src = questionDao.getById(sourceId) ?: return@forEach
                val remaining = JsonCodec.decodeImages(src.imagesJson).filterNot { it in names }
                questionDao.update(src.copy(imagesJson = JsonCodec.encodeImages(remaining)))
            }
            bankDao.touch(updated.bankId, System.currentTimeMillis())
        }
    }

    suspend fun updateQuestion(q: Question) {
        db.withTransaction {
            questionDao.update(q)
            bankDao.touch(q.bankId, System.currentTimeMillis())
        }
    }

    suspend fun updateQuestionsChapter(bankId: Long, questionIds: List<Long>, chapter: String?) {
        if (questionIds.isEmpty()) return
        val normalized = chapter?.trim()?.takeIf { it.isNotEmpty() }
        db.withTransaction {
            questionDao.updateChapterBatch(questionIds, normalized)
            bankDao.touch(bankId, System.currentTimeMillis())
        }
    }

    suspend fun reorderQuestions(bankId: Long, ordered: List<Pair<Long, String?>>) {
        if (ordered.isEmpty()) return
        db.withTransaction {
            val updates = ordered.mapIndexed { idx, (id, chapter) ->
                Triple(id, idx, chapter?.trim()?.takeIf { it.isNotEmpty() })
            }
            questionDao.applyOrderAndChapters(updates)
            bankDao.touch(bankId, System.currentTimeMillis())
        }
    }

    suspend fun chapters(bankId: Long): List<String> = questionDao.chaptersOfBank(bankId)

    suspend fun searchAll(keyword: String) = questionDao.searchAll(keyword)

    // ---- 标准题库文件导出/导入 ----

    /**
     * 导出题库（当前数据库状态，含用户手动修改）。
     * @param includeAiGenerated false 时剔除 AI 生成的答案/解析/置信度/分歧，
     * 原题库自带答案与用户内容保留
     */
    suspend fun exportBank(bankId: Long, includeAiGenerated: Boolean = true): ShuaBankFile? {
        val bank = bankDao.getById(bankId) ?: return null
        val groupName = bank.groupId?.let { bankDao.getById(it)?.name }
        val questions = questionDao.getByBank(bankId)
        val exported = questions.map { q ->
            val stripAi = !includeAiGenerated && q.aiGenerated
            ShuaQuestionJson(
                id = q.id,
                chapter = q.chapter,
                type = q.type.name,
                subtype = q.subtype,
                stem = q.stem,
                sharedStem = q.sharedStem,
                sharedOptions = JsonCodec.decodeOptions(q.sharedOptionsJson),
                options = JsonCodec.decodeOptions(q.optionsJson),
                answer = if (stripAi) null else q.answer,
                originalAnswer = q.originalAnswer,
                aiAnswer = if (stripAi) null else q.aiAnswer,
                answerVerified = if (stripAi) false else q.answerVerified,
                analysis = if (stripAi) null else q.analysis,
                sourcePage = q.sourcePage,
                aiGenerated = if (stripAi) false else q.aiGenerated,
                deepSolved = if (stripAi) false else q.deepSolved,
                minimalSolved = if (stripAi) false else q.minimalSolved,
                confidence = if (stripAi) null else q.confidence,
                agreement = if (stripAi) null else q.agreement,
                dissent = if (stripAi) emptyList() else JsonCodec.decodeDissent(q.dissentJson),
                askChat = JsonCodec.decodeChat(q.askChatJson),
                notes = JsonCodec.decodeNotes(q.notesJson),
                knowledgeNodeIds = JsonCodec.decodeIdList(q.knowledgeNodeIdsJson),
                knowledgeTags = JsonCodec.decodeStringList(q.knowledgeTagsJson),
                images = JsonCodec.decodeImages(q.imagesJson)
            )
        }
        return ShuaBankFile(
            bankId = bank.id,
            groupId = bank.groupId,
            groupName = groupName,
            isGroup = bank.isGroup,
            pinned = bank.pinned,
            archived = bank.archived,
            accentColor = bank.accentColor,
            note = bank.note,
            sortOrder = bank.sortOrder,
            mergedFrom = JsonCodec.decodeIdList(bank.mergedFromJson),
            aiCategory = bank.aiCategory,
            aiKbId = bank.aiKbId,
            showOnHome = bank.showOnHome,
            name = bank.name,
            sourceFileName = bank.sourceFileName,
            createdAt = bank.createdAt,
            updatedAt = bank.updatedAt,
            exportedAt = System.currentTimeMillis(),
            includeAiGenerated = includeAiGenerated,
            chapters = buildChapterSummaries(exported),
            questions = exported
        )
    }

    private fun buildChapterSummaries(questions: List<ShuaQuestionJson>): List<ChapterSummary> =
        questions.groupBy { it.chapter ?: "未分章" }
            .map { (chapter, list) ->
                ChapterSummary(
                    chapter = chapter,
                    count = list.size,
                    types = list.groupingBy { it.type }.eachCount(),
                    subtypes = list.mapNotNull { it.subtype }.groupingBy { it }.eachCount()
                        .takeIf { it.isNotEmpty() } ?: emptyMap(),
                    pageFrom = list.mapNotNull { it.sourcePage }.minOrNull(),
                    pageTo = list.mapNotNull { it.sourcePage }.maxOrNull()
                )
            }
            .sortedBy { it.pageFrom ?: Int.MAX_VALUE }

    suspend fun importBankFile(file: ShuaBankFile): Long {
        val parsed = file.questions.map { it.toParsedQuestion() }
        return createBank(file.name, file.sourceFileName, parsed)
    }

    suspend fun appendBankFile(bankId: Long, file: ShuaBankFile): Long =
        appendQuestions(bankId, file.questions.map { it.toParsedQuestion() })

    private fun ShuaQuestionJson.toParsedQuestion(): ParsedQuestion = ParsedQuestion(
        chapter = chapter,
        type = runCatching { QuestionType.valueOf(type) }.getOrElse { QuestionType.SINGLE },
        subtype = subtype,
        stem = stem,
        sharedStem = sharedStem,
        sharedOptions = sharedOptions.toMutableList(),
        options = options.toMutableList(),
        answer = answer,
        analysis = analysis,
        sourcePage = sourcePage,
        aiGenerated = aiGenerated,
        deepSolved = deepSolved,
        minimalSolved = minimalSolved,
        confidence = confidence,
        agreement = agreement,
        dissent = dissent,
        notes = notes,
        preserveChapter = true,
        images = images.toMutableList()
    )
}

internal fun computeInsertedOrder(
    existingIds: List<Long>,
    newIds: List<Long>,
    insertIndex: Int
): List<Long> {
    if (newIds.isEmpty()) return existingIds
    val pos = insertIndex.coerceIn(0, existingIds.size)
    return ArrayList<Long>(existingIds.size + newIds.size).apply {
        addAll(existingIds.subList(0, pos))
        addAll(newIds)
        addAll(existingIds.subList(pos, existingIds.size))
    }
}

/**
 * 题库组本身不存题，题数必须按组内子题库实时聚合。
 * 子库被合并/删除后，首页不能继续显示建组时的旧数字。
 */
internal fun withLiveGroupCounts(
    banks: List<QuestionBank>,
    questionCounts: Map<Long, Int>
): List<QuestionBank> = banks.map { bank ->
    if (!bank.isGroup) {
        bank
    } else {
        val total = banks.asSequence()
            .filter { it.groupId == bank.id && !it.archived }
            .sumOf { questionCounts[it.id] ?: it.questionCount }
        bank.copy(questionCount = total)
    }
}
