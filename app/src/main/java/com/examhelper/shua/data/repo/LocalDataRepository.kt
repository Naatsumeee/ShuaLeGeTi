package com.examhelper.shua.data.repo

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.examhelper.shua.data.db.AiPracticeQuestion
import com.examhelper.shua.data.db.AiPracticeSession
import com.examhelper.shua.data.db.AppDatabase
import com.examhelper.shua.data.db.AttemptRecord
import com.examhelper.shua.data.db.FavoriteRecord
import com.examhelper.shua.data.db.KillRecord
import com.examhelper.shua.data.db.KnowledgeBase
import com.examhelper.shua.data.db.KnowledgeLink
import com.examhelper.shua.data.db.KnowledgeNode
import com.examhelper.shua.data.db.KnowledgeStylePreset
import com.examhelper.shua.data.db.PomodoroSession
import com.examhelper.shua.data.db.Question
import com.examhelper.shua.data.db.QuestionBank
import com.examhelper.shua.data.db.QuestionType
import com.examhelper.shua.data.db.StudyDailyDuration
import com.examhelper.shua.data.db.StudyMode
import com.examhelper.shua.data.db.WrongRecord
import com.examhelper.shua.data.export.ShuaArchive
import com.examhelper.shua.data.model.JsonCodec
import com.examhelper.shua.data.model.JudgeOptions
import com.examhelper.shua.data.settings.SettingsStore
import com.examhelper.shua.data.storage.ThemeAssetStore
import com.examhelper.shua.ui.theme.CustomThemeConfig
import com.examhelper.shua.ui.theme.UiStyle
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.floatOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 本地学习数据管理：学习记录导出、清空收藏夹、重置刷题进度。
 * 导出格式为可读 JSON（含题库名/题干，方便用户自留或迁移）。
 */
class LocalDataRepository(
    private val db: AppDatabase,
    private val bankRepo: BankRepository = BankRepository(db),
    private val settingsStore: SettingsStore? = null
) {
    @Serializable
    private data class ShuaThemeBackup(
        val uiStyle: String = UiStyle.WARM_PAPER.id,
        val darkMode: Boolean? = null,
        val customThemeEnabled: Boolean = false,
        val customTheme: CustomThemeConfig? = null,
        val savedCustomThemes: List<CustomThemeConfig> = emptyList()
    )
    private val recordDao = db.recordDao()
    private val bankDao = db.bankDao()
    private val questionDao = db.questionDao()
    private val progressDao = db.progressDao()
    private val knowledgeDao = db.knowledgeDao()
    private val aiPracticeDao = db.aiPracticeDao()
    private val pomodoroDao = db.pomodoroDao()

    data class ExportSummary(
        val fileName: String,
        val attempts: Int,
        val wrong: Int,
        val favorites: Int,
        val kills: Int,
        val banks: Int = 0,
        val questions: Int = 0
    )

    data class RestorePreview(
        val exportedAtText: String,
        val banks: Int,
        val questions: Int,
        val attempts: Int,
        val wrong: Int,
        val favorites: Int,
        val kills: Int
    )

    /**
     * 导出为单个 `.shua` 学习包：manifest + 每个题库一份标准 JSON + 学习记录 JSON。
     *
     * 这是「学习数据导出」和「题库导出」的整合入口。内部仍是可读 JSON，
     * 外部扩展名让它在文件管理器中看起来像一个应用文件。
     */
    suspend fun exportShuaPackage(context: Context, uri: Uri): ExportSummary =
        withContext(Dispatchers.IO) {
            val (bytes, summary) = exportShuaPackageBytes(context)
            context.contentResolver.openOutputStream(uri)?.use { out -> out.write(bytes) }
                ?: error("无法写入所选文件")
            summary
        }

    suspend fun exportShuaPackageBytes(context: Context? = null): Pair<ByteArray, ExportSummary> =
        withContext(Dispatchers.IO) {
            val banks = bankDao.observeAll().first()
            // 题库组也作为元数据记录导出；子题库通过 groupId 指向它。
            val exported = banks.mapNotNull { b ->
                bankRepo.exportBank(b.id, includeAiGenerated = true)?.let { file ->
                    file to Json { prettyPrint = true; ignoreUnknownKeys = true }
                        .encodeToString(com.examhelper.shua.data.model.ShuaBankFile.serializer(), file)
                        .toByteArray(Charsets.UTF_8)
                }
            }
            val bankShaById = exported.mapNotNull { (file, bytes) -> file.bankId?.let { it to ShuaArchive.sha256(bytes) } }.toMap()
            val recordJson = buildLearningRecordsJson(bankShaById)
            val knowledgeJson = buildKnowledgeJson()
            val images = if (context != null) {
                val map = linkedMapOf<String, ByteArray>()
                exported.flatMap { (file, _) -> file.questions }
                    .flatMap { it.images }
                    .distinct()
                    .forEach { name ->
                        val f = com.examhelper.shua.data.storage.QuestionImageStore.resolveFile(context, name)
                        if (f != null && f.isFile) map[name] = f.readBytes()
                    }
                map
            } else emptyMap()
            val (themeJsonBytes, themeAssets) = buildThemeBackup(context)
            val bytes = ShuaArchive.build(
                exportedAt = System.currentTimeMillis(),
                banks = exported,
                learningRecordsJson = recordJson.toByteArray(Charsets.UTF_8),
                knowledgeJson = knowledgeJson?.toByteArray(Charsets.UTF_8),
                images = images,
                themeJson = themeJsonBytes,
                themeAssets = themeAssets
            )
            val summary = ExportSummary(
                fileName = ShuaArchive.suggestedFileName(dateStamp()),
                attempts = recordDao.allAttempts().size,
                wrong = recordDao.allWrong().size,
                favorites = recordDao.allFavorites().size,
                kills = recordDao.allKills().size,
                banks = banks.size,
                questions = exported.sumOf { it.first.questions.size }
            )
            bytes to summary
        }

    /** 校验并预览 `.shua` 备份包内容（不修改本地数据库）。 */
    suspend fun inspectShuaPackage(context: Context, uri: Uri): RestorePreview =
        withContext(Dispatchers.IO) {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("无法读取所选文件")
            inspectShuaPackageBytes(bytes)
        }

    suspend fun inspectShuaPackageBytes(bytes: ByteArray): RestorePreview =
        withContext(Dispatchers.IO) {
            val archive = ShuaArchive.validate(bytes)
            RestorePreview(
                exportedAtText = archive.exportedAtText,
                banks = archive.banks.size,
                questions = archive.questionCount,
                attempts = archive.attemptCount,
                wrong = archive.wrongCount,
                favorites = archive.favoriteCount,
                kills = archive.killCount
            )
        }

    /**
     * 从校验通过的 `.shua` 备份包一键全量恢复题库与学习数据（事务内原子替换）。
     * AI 模型配置与软件偏好设置不受影响。
     */
    suspend fun importShuaPackage(context: Context, uri: Uri): ExportSummary =
        withContext(Dispatchers.IO) {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("无法读取所选文件")
            importShuaPackageBytes(bytes, context)
        }

    suspend fun importShuaPackageBytes(bytes: ByteArray, context: Context? = null): ExportSummary =
        withContext(Dispatchers.IO) {
            val archive = ShuaArchive.validate(bytes)
            if (context != null && archive.images.isNotEmpty()) {
                val destDir = com.examhelper.shua.data.storage.AppStorage.questionImagesDir(context)
                archive.images.forEach { (name, imgBytes) ->
                    val ext = name.substringAfterLast('.', "jpg")
                    com.examhelper.shua.data.storage.QuestionImageStore.saveBytes(
                        bytes = imgBytes,
                        ext = ext,
                        dir = destDir,
                        preferredName = name
                    )
                }
            }
            val now = System.currentTimeMillis()
            val summary = db.withTransaction {
                recordDao.deleteAllAttempts()
                recordDao.deleteAllWrong()
                recordDao.clearAllFavorites()
                recordDao.deleteAllKills()
                recordDao.deleteAllDailyDurations()
                recordDao.clearAllProgress()
                pomodoroDao.deleteAll()
                aiPracticeDao.deleteAllQuestions()
                aiPracticeDao.deleteAllSessions()
                knowledgeDao.deleteAllLinks()
                knowledgeDao.deleteAllNodes()
                knowledgeDao.deleteAllBases()
                questionDao.deleteAll()
                bankDao.deleteAll()

                val oldBankIdToNew = mutableMapOf<Long, Long>()
                val groupNameToNewId = mutableMapOf<String, Long>()
                val insertedBanks = mutableListOf<Pair<com.examhelper.shua.data.model.ShuaBankFile, Long>>()

                archive.banks.forEachIndexed { idx, bankFile ->
                    val newBankId = bankDao.insert(
                        QuestionBank(
                            name = bankFile.name,
                            sourceFileName = bankFile.sourceFileName,
                            questionCount = if (bankFile.isGroup) 0 else bankFile.questions.size,
                            createdAt = bankFile.createdAt ?: bankFile.exportedAt.takeIf { it > 0L } ?: now,
                            updatedAt = bankFile.updatedAt ?: bankFile.createdAt ?: now,
                            pinned = bankFile.pinned,
                            archived = bankFile.archived,
                            groupId = null,
                            isGroup = bankFile.isGroup,
                            accentColor = bankFile.accentColor,
                            note = bankFile.note,
                            sortOrder = if (bankFile.sortOrder != 0) bankFile.sortOrder else idx,
                            aiCategory = bankFile.aiCategory,
                            aiKbId = bankFile.aiKbId,
                            showOnHome = bankFile.showOnHome
                        )
                    )
                    bankFile.bankId?.let { oldBankIdToNew[it] = newBankId }
                    if (bankFile.isGroup) {
                        groupNameToNewId[bankFile.name] = newBankId
                    }
                    insertedBanks += bankFile to newBankId
                }

                // 第二轮：回填子题库的 groupId 关联
                insertedBanks.forEach { (bankFile, newBankId) ->
                    if (!bankFile.isGroup) {
                        val mappedGroupId = bankFile.groupId?.let { oldBankIdToNew[it] }
                            ?: bankFile.groupName?.let { groupNameToNewId[it] }
                        if (mappedGroupId != null) {
                            bankDao.setGroup(newBankId, mappedGroupId)
                        }
                    }
                }

                val oldQuestionIdToNew = mutableMapOf<Long, Pair<Long, Long>>()
                val fallbackByBankAndStem = mutableMapOf<Pair<Long, String>, Pair<Long, Long>>()
                val fallbackByBankNameAndStem = mutableMapOf<Pair<String, String>, Pair<Long, Long>>()
                var totalQuestions = 0

                insertedBanks.forEach { (bankFile, newBankId) ->
                    if (bankFile.isGroup || bankFile.questions.isEmpty()) return@forEach
                    val entities = bankFile.questions.mapIndexed { index, q ->
                        val type = runCatching { QuestionType.valueOf(q.type) }.getOrElse { QuestionType.SINGLE }
                        val (judgeOpts, judgeAns) = JudgeOptions.normalize(type, q.options, q.answer)
                        val finalOptions = if (type == QuestionType.JUDGE) judgeOpts else q.options
                        val finalAnswer = if (type == QuestionType.JUDGE) judgeAns else q.answer
                        Question(
                            bankId = newBankId,
                            orderInBank = index,
                            chapter = q.chapter?.trim()?.takeIf { it.isNotEmpty() },
                            type = type,
                            subtype = q.subtype,
                            stem = q.stem,
                            sharedStem = q.sharedStem,
                            sharedOptionsJson = q.sharedOptions.takeIf { it.isNotEmpty() }?.let(JsonCodec::encodeOptions),
                            optionsJson = finalOptions.takeIf { it.isNotEmpty() }?.let(JsonCodec::encodeOptions),
                            answer = finalAnswer,
                            originalAnswer = q.originalAnswer,
                            aiAnswer = q.aiAnswer,
                            answerVerified = q.answerVerified,
                            deepSolved = q.deepSolved,
                            minimalSolved = q.minimalSolved,
                            analysis = q.analysis,
                            aiGenerated = q.aiGenerated,
                            confidence = q.confidence,
                            agreement = q.agreement,
                            dissentJson = q.dissent.takeIf { it.isNotEmpty() }?.let(JsonCodec::encodeDissent),
                            createdAt = now,
                            askChatJson = q.askChat.takeIf { it.isNotEmpty() }?.let(JsonCodec::encodeChat),
                            notesJson = JsonCodec.encodeNotes(q.notes),
                            knowledgeNodeIdsJson = q.knowledgeNodeIds.takeIf { it.isNotEmpty() }?.let(JsonCodec::encodeIdList),
                            knowledgeTagsJson = JsonCodec.encodeStringList(q.knowledgeTags),
                            imagesJson = JsonCodec.encodeImages(q.images)
                        )
                    }
                    val newIds = questionDao.insertAll(entities)
                    totalQuestions += newIds.size
                    bankFile.questions.forEachIndexed { index, q ->
                        val newQId = newIds[index]
                        val mapped = newQId to newBankId
                        q.id?.let { oldQuestionIdToNew[it] = mapped }
                        val stemKey = q.stem.take(80)
                        bankFile.bankId?.let { oldBId ->
                            fallbackByBankAndStem.putIfAbsent(oldBId to stemKey, mapped)
                        }
                        fallbackByBankNameAndStem.putIfAbsent(bankFile.name to stemKey, mapped)
                    }
                }

                fun resolveQuestion(obj: JsonObject): Pair<Long, Long>? {
                    val oldQId = obj["questionId"]?.jsonPrimitive?.longOrNull
                    if (oldQId != null) {
                        oldQuestionIdToNew[oldQId]?.let { return it }
                    }
                    val stem = obj["stem"]?.jsonPrimitive?.contentOrNull.orEmpty().take(80)
                    val oldBId = obj["bankId"]?.jsonPrimitive?.longOrNull
                    if (oldBId != null && stem.isNotEmpty()) {
                        fallbackByBankAndStem[oldBId to stem]?.let { return it }
                    }
                    val bankName = obj["bankName"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (bankName.isNotEmpty() && stem.isNotEmpty()) {
                        fallbackByBankNameAndStem[bankName to stem]?.let { return it }
                    }
                    return null
                }

                val attemptsToInsert = archive.records["attempts"]?.jsonArray.orEmpty().mapNotNull { el ->
                    val obj = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
                    val (qId, bId) = resolveQuestion(obj) ?: return@mapNotNull null
                    val mode = runCatching {
                        StudyMode.valueOf(obj["mode"]?.jsonPrimitive?.contentOrNull.orEmpty())
                    }.getOrDefault(StudyMode.SEQUENTIAL)
                    val duration = obj["durationMs"]?.jsonPrimitive?.longOrNull?.takeIf { it > 0L }
                    AttemptRecord(
                        bankId = bId,
                        questionId = qId,
                        mode = mode,
                        userAnswer = obj["userAnswer"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        correct = obj["correct"]?.jsonPrimitive?.booleanOrNull ?: false,
                        selfRated = obj["selfRated"]?.jsonPrimitive?.booleanOrNull ?: false,
                        runId = obj["runId"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
                        durationMs = duration,
                        answeredAt = obj["answeredAt"]?.jsonPrimitive?.longOrNull ?: now,
                        correctKnown = obj["correctKnown"]?.jsonPrimitive?.booleanOrNull ?: true
                    )
                }
                if (attemptsToInsert.isNotEmpty()) {
                    attemptsToInsert.chunked(500).forEach { recordDao.insertAttempts(it) }
                }

                val wrongsToInsert = archive.records["wrongBook"]?.jsonArray.orEmpty().mapNotNull { el ->
                    val obj = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
                    val (qId, bId) = resolveQuestion(obj) ?: return@mapNotNull null
                    WrongRecord(
                        questionId = qId,
                        bankId = bId,
                        wrongCount = (obj["wrongCount"]?.jsonPrimitive?.intOrNull ?: 1).coerceAtLeast(1),
                        lastWrongAt = obj["lastWrongAt"]?.jsonPrimitive?.longOrNull ?: now,
                        mastered = obj["mastered"]?.jsonPrimitive?.booleanOrNull ?: false,
                        flagged = obj["flagged"]?.jsonPrimitive?.booleanOrNull ?: false,
                        rebrushFailed = obj["rebrushFailed"]?.jsonPrimitive?.booleanOrNull ?: false,
                        correctStreak = (obj["correctStreak"]?.jsonPrimitive?.intOrNull ?: 0).coerceAtLeast(0)
                    )
                }
                if (wrongsToInsert.isNotEmpty()) {
                    wrongsToInsert.chunked(500).forEach { recordDao.insertWrongs(it) }
                }

                val favoritesToInsert = archive.records["favorites"]?.jsonArray.orEmpty().mapNotNull { el ->
                    val obj = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
                    val (qId, bId) = resolveQuestion(obj) ?: return@mapNotNull null
                    FavoriteRecord(
                        questionId = qId,
                        bankId = bId,
                        createdAt = obj["createdAt"]?.jsonPrimitive?.longOrNull ?: now
                    )
                }
                if (favoritesToInsert.isNotEmpty()) {
                    favoritesToInsert.chunked(500).forEach { recordDao.insertFavorites(it) }
                }

                val killsToInsert = archive.records["kills"]?.jsonArray.orEmpty().mapNotNull { el ->
                    val obj = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
                    val (qId, bId) = resolveQuestion(obj) ?: return@mapNotNull null
                    KillRecord(
                        questionId = qId,
                        bankId = bId,
                        killedAt = obj["killedAt"]?.jsonPrimitive?.longOrNull ?: now
                    )
                }
                if (killsToInsert.isNotEmpty()) {
                    killsToInsert.chunked(500).forEach { recordDao.insertKills(it) }
                }

                val durationsToInsert = archive.records["studyDurations"]?.jsonArray.orEmpty().mapNotNull { el ->
                    val obj = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
                    val dayKey = obj["dayKey"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                        ?: return@mapNotNull null
                    val durationMs = obj["durationMs"]?.jsonPrimitive?.longOrNull?.coerceAtLeast(0L) ?: 0L
                    StudyDailyDuration(
                        dayKey = dayKey,
                        durationMs = durationMs,
                        updatedAt = obj["updatedAt"]?.jsonPrimitive?.longOrNull ?: now
                    )
                }
                if (durationsToInsert.isNotEmpty()) {
                    durationsToInsert.chunked(500).forEach { recordDao.insertDailyDurations(it) }
                }

                val pomodorosToInsert = archive.records["pomodoroSessions"]?.jsonArray.orEmpty().mapNotNull { el ->
                    val obj = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
                    val dayKey = obj["dayKey"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                        ?: return@mapNotNull null
                    PomodoroSession(
                        dayKey = dayKey,
                        startedAt = obj["startedAt"]?.jsonPrimitive?.longOrNull ?: now,
                        endedAt = obj["endedAt"]?.jsonPrimitive?.longOrNull ?: now,
                        focusMinutes = (obj["focusMinutes"]?.jsonPrimitive?.intOrNull ?: 0).coerceAtLeast(0),
                        plannedMinutes = (obj["plannedMinutes"]?.jsonPrimitive?.intOrNull ?: 25).coerceAtLeast(1),
                        completed = obj["completed"]?.jsonPrimitive?.booleanOrNull ?: true,
                        enhancedMode = obj["enhancedMode"]?.jsonPrimitive?.booleanOrNull ?: false
                    )
                }
                if (pomodorosToInsert.isNotEmpty()) {
                    pomodorosToInsert.chunked(500).forEach { pomodoroDao.insertAll(it) }
                }

                archive.knowledge?.let { kObj ->
                    val (oldKbIdToNew, oldNodeIdToNew) = restoreKnowledgeBundle(kObj, oldBankIdToNew, oldQuestionIdToNew, now)
                    // 回填 AI 出题库的 aiKbId 与题目的 knowledgeNodeIdsJson 新 ID 映射
                    insertedBanks.forEach { (bankFile, newBankId) ->
                        val oldKb = bankFile.aiKbId
                        if (oldKb != null) {
                            bankDao.setAiKbId(newBankId, oldKbIdToNew[oldKb])
                        }
                        if (!bankFile.isGroup && bankFile.questions.any { it.knowledgeNodeIds.isNotEmpty() }) {
                            val qs = questionDao.getByBank(newBankId)
                            qs.forEach { q ->
                                val oldIds = JsonCodec.decodeIdList(q.knowledgeNodeIdsJson)
                                if (oldIds.isNotEmpty()) {
                                    val mapped = oldIds.mapNotNull { oldNodeIdToNew[it] }
                                    questionDao.updateKnowledgeNodeIds(
                                        q.id,
                                        mapped.takeIf { it.isNotEmpty() }?.let(JsonCodec::encodeIdList)
                                    )
                                }
                            }
                        }
                    }
                }

                ExportSummary(
                    fileName = "",
                    attempts = attemptsToInsert.size,
                    wrong = wrongsToInsert.size,
                    favorites = favoritesToInsert.size,
                    kills = killsToInsert.size,
                    banks = insertedBanks.size,
                    questions = totalQuestions
                )
            }
            restoreThemeBackup(archive, context)
            summary
        }

    private suspend fun buildThemeBackup(context: Context?): Pair<ByteArray?, Map<String, ByteArray>> {
        val store = settingsStore ?: return null to emptyMap()
        val s = store.settings.first()
        val backup = ShuaThemeBackup(
            uiStyle = s.uiStyle.id,
            darkMode = s.darkMode,
            customThemeEnabled = s.customThemeEnabled,
            customTheme = s.customTheme?.clamped(),
            savedCustomThemes = s.savedCustomThemes.map { it.clamped() }
        )
        val jsonBytes = JsonCodec.json.encodeToString(backup).toByteArray(Charsets.UTF_8)
        val assets = linkedMapOf<String, ByteArray>()
        if (context != null) {
            val allThemes = listOfNotNull(backup.customTheme) + backup.savedCustomThemes
            allThemes.mapNotNull { it.backgroundImageFile }.distinct().forEach { name ->
                ThemeAssetStore.resolveBackgroundFile(context, name)?.let { f ->
                    assets["bg/$name"] = f.readBytes()
                }
            }
            allThemes.mapNotNull { it.customFontFile }.distinct().forEach { name ->
                ThemeAssetStore.resolveFontFile(context, name)?.let { f ->
                    assets["font/$name"] = f.readBytes()
                }
            }
        }
        return jsonBytes to assets
    }

    private suspend fun restoreThemeBackup(archive: ShuaArchive.ValidatedArchive, context: Context?) {
        val store = settingsStore ?: return
        val raw = archive.themeJson ?: return
        val backup = runCatching {
            JsonCodec.json.decodeFromString<ShuaThemeBackup>(raw)
        }.getOrNull() ?: return
        if (context != null) {
            archive.themeAssets.forEach { (relPath, data) ->
                when {
                    relPath.startsWith("bg/") -> {
                        val name = relPath.removePrefix("bg/")
                        if (ThemeAssetStore.isValidAssetName(name)) {
                            ThemeAssetStore.saveRawBackgroundBytes(context, data, preferredName = name)
                        }
                    }
                    relPath.startsWith("font/") -> {
                        val name = relPath.removePrefix("font/")
                        if (ThemeAssetStore.isValidAssetName(name) && ThemeAssetStore.hasValidFontHeader(data)) {
                            ThemeAssetStore.saveRawFontBytes(context, data, preferredName = name)
                        }
                    }
                }
            }
        }
        store.restoreThemeBundle(
            uiStyle = UiStyle.fromId(backup.uiStyle),
            darkMode = backup.darkMode,
            customThemeEnabled = backup.customThemeEnabled,
            customTheme = backup.customTheme?.clamped(),
            savedCustomThemes = backup.savedCustomThemes.map { it.clamped() }
        )
    }

    private suspend fun buildLearningRecordsJson(bankShaById: Map<Long, String> = emptyMap()): String {
        val banks = bankDao.observeAll().first()
        val bankNames = banks.associate { it.id to it.name }
        val attempts = recordDao.allAttempts()
        val wrong = recordDao.allWrong()
        val favorites = recordDao.allFavorites()
        val kills = recordDao.allKills()
        val durations = recordDao.allDailyDurations()
        val pomodoros = pomodoroDao.allSessions()
        val questions = questionDao.getByIds(
            (attempts.map { it.questionId } + wrong.map { it.questionId } +
                favorites.map { it.questionId } + kills.map { it.questionId }).distinct()
        ).associateBy { it.id }
        fun stemOf(id: Long): String = questions[id]?.stem.orEmpty().take(80)
        val json = buildJsonObject {
            put("schema", "shualegeti.export.v1")
            put("exportedAt", System.currentTimeMillis())
            put("exportedAtText", nowText())
            put("bankCount", banks.size)
            put("questionCount", questions.size)
            put("attempts", buildJsonArray { attempts.forEach { r -> add(buildJsonObject {
                put("questionId", r.questionId); put("bankId", r.bankId); put("bankSha256", bankShaById[r.bankId] ?: "")
                put("bankName", bankNames[r.bankId] ?: ""); put("stem", stemOf(r.questionId))
                put("mode", r.mode.name); put("userAnswer", r.userAnswer); put("correct", r.correct)
                put("correctKnown", r.correctKnown)
                r.runId?.let { put("runId", it) }
                put("selfRated", r.selfRated); put("durationMs", r.durationMs ?: 0L); put("answeredAt", r.answeredAt)
            }) } })
            put("wrongBook", buildJsonArray { wrong.forEach { r -> add(buildJsonObject {
                put("questionId", r.questionId); put("bankId", r.bankId); put("bankSha256", bankShaById[r.bankId] ?: ""); put("bankName", bankNames[r.bankId] ?: "")
                put("stem", stemOf(r.questionId)); put("wrongCount", r.wrongCount)
                put("mastered", r.mastered); put("flagged", r.flagged); put("rebrushFailed", r.rebrushFailed); put("correctStreak", r.correctStreak); put("lastWrongAt", r.lastWrongAt)
            }) } })
            put("favorites", buildJsonArray { favorites.forEach { r -> add(buildJsonObject {
                put("questionId", r.questionId); put("bankId", r.bankId); put("bankSha256", bankShaById[r.bankId] ?: ""); put("bankName", bankNames[r.bankId] ?: "")
                put("stem", stemOf(r.questionId)); put("createdAt", r.createdAt)
            }) } })
            put("kills", buildJsonArray { kills.forEach { r -> add(buildJsonObject {
                put("questionId", r.questionId); put("bankId", r.bankId); put("bankSha256", bankShaById[r.bankId] ?: ""); put("bankName", bankNames[r.bankId] ?: "")
                put("stem", stemOf(r.questionId)); put("killedAt", r.killedAt)
            }) } })
            put("studyDurations", buildJsonArray { durations.forEach { d -> add(buildJsonObject {
                put("dayKey", d.dayKey); put("durationMs", d.durationMs); put("updatedAt", d.updatedAt)
            }) } })
            put("pomodoroSessions", buildJsonArray { pomodoros.forEach { p -> add(buildJsonObject {
                put("dayKey", p.dayKey); put("startedAt", p.startedAt); put("endedAt", p.endedAt)
                put("focusMinutes", p.focusMinutes); put("plannedMinutes", p.plannedMinutes)
                put("completed", p.completed); put("enhancedMode", p.enhancedMode)
            }) } })
        }
        return Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), json)
    }

    /** 导出全部学习记录到用户选定的 Uri；返回统计 */
    suspend fun exportLearningRecords(context: Context, uri: Uri): ExportSummary =
        withContext(Dispatchers.IO) {
            val banks = bankDao.observeAll().first()
            val bankNames = banks.associate { it.id to it.name }
            val questions = questionDao.getByIds(
                (recordDao.allAttempts().map { it.questionId } +
                    recordDao.allWrong().map { it.questionId } +
                    recordDao.allFavorites().map { it.questionId } +
                    recordDao.allKills().map { it.questionId }).distinct()
            ).associateBy { it.id }

            fun stemOf(id: Long): String = questions[id]?.stem.orEmpty().take(80)

            val attempts = recordDao.allAttempts()
            val wrong = recordDao.allWrong()
            val favorites = recordDao.allFavorites()
            val kills = recordDao.allKills()

            val json = buildJsonObject {
                put("schema", "shualegeti.export.v1")
                put("exportedAt", System.currentTimeMillis())
                put("exportedAtText", nowText())
                put("bankCount", banks.size)
                put("questionCount", questions.size)
                put(
                    "attempts", buildJsonArray {
                        attempts.forEach { r ->
                            add(buildJsonObject {
                                put("questionId", r.questionId)
                                put("bankId", r.bankId)
                                put("bankName", bankNames[r.bankId] ?: "")
                                put("stem", stemOf(r.questionId))
                                put("mode", r.mode.name)
                                put("userAnswer", r.userAnswer)
                                put("correct", r.correct)
                                put("selfRated", r.selfRated)
                                put("durationMs", r.durationMs ?: 0L)
                                put("answeredAt", r.answeredAt)
                            })
                        }
                    }
                )
                put(
                    "wrongBook", buildJsonArray {
                        wrong.forEach { r ->
                            add(buildJsonObject {
                                put("questionId", r.questionId)
                                put("bankName", bankNames[r.bankId] ?: "")
                                put("stem", stemOf(r.questionId))
                                put("wrongCount", r.wrongCount)
                                put("mastered", r.mastered)
                                put("correctStreak", r.correctStreak)
                                put("lastWrongAt", r.lastWrongAt)
                            })
                        }
                    }
                )
                put(
                    "favorites", buildJsonArray {
                        favorites.forEach { r ->
                            add(buildJsonObject {
                                put("questionId", r.questionId)
                                put("bankName", bankNames[r.bankId] ?: "")
                                put("stem", stemOf(r.questionId))
                                put("createdAt", r.createdAt)
                            })
                        }
                    }
                )
                put(
                    "kills", buildJsonArray {
                        kills.forEach { r ->
                            add(buildJsonObject {
                                put("questionId", r.questionId)
                                put("bankName", bankNames[r.bankId] ?: "")
                                put("stem", stemOf(r.questionId))
                                put("killedAt", r.killedAt)
                            })
                        }
                    }
                )
            }

            val text = Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), json)
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(text.toByteArray(Charsets.UTF_8))
            } ?: error("无法写入所选文件")

            ExportSummary(
                fileName = "shualegeti-learning-${dateStamp()}.json",
                attempts = attempts.size,
                wrong = wrong.size,
                favorites = favorites.size,
                kills = kills.size,
                banks = banks.size,
                questions = questions.size
            )
        }

    /** 清空收藏夹 */
    suspend fun clearFavorites(): Int = withContext(Dispatchers.IO) { recordDao.clearAllFavorites() }

    /** 重置刷题进度（四种模式的游标与乱序队列） */
    suspend fun resetStudyProgress(): Int = withContext(Dispatchers.IO) { recordDao.clearAllProgress() }

    private suspend fun buildKnowledgeJson(): String? {
        val bases = knowledgeDao.allBases()
        val nodes = knowledgeDao.allNodes()
        val links = knowledgeDao.allLinks()
        val presets = knowledgeDao.allStylePresets()
        val sessions = aiPracticeDao.allSessions()
        val questions = aiPracticeDao.allQuestions()
        if (bases.isEmpty() && presets.isEmpty() && sessions.isEmpty()) return null

        val obj = buildJsonObject {
            put("schema", "shualegeti.knowledge.v1")
            put("bases", buildJsonArray {
                bases.forEach { b ->
                    add(buildJsonObject {
                        put("id", b.id); put("name", b.name); put("description", b.description)
                        b.sourceBankId?.let { put("sourceBankId", it) }
                        b.sourceFileName?.let { put("sourceFileName", it) }
                        put("styleKey", b.styleKey)
                        b.customStylePrompt?.let { put("customStylePrompt", it) }
                        put("nodeCount", b.nodeCount); put("status", b.status)
                        put("createdAt", b.createdAt); put("updatedAt", b.updatedAt)
                    })
                }
            })
            put("nodes", buildJsonArray {
                nodes.forEach { n ->
                    add(buildJsonObject {
                        put("id", n.id); put("kbId", n.kbId)
                        n.parentId?.let { put("parentId", it) }
                        put("orderIndex", n.orderIndex); put("title", n.title)
                        n.summary?.let { put("summary", it) }
                        put("contentMarkdown", n.contentMarkdown)
                        n.keywordsJson?.let { put("keywordsJson", it) }
                        n.sourceQuestionIdsJson?.let { put("sourceQuestionIdsJson", it) }
                        put("masteryCorrect", n.masteryCorrect); put("masteryTotal", n.masteryTotal)
                        n.lastPracticedAt?.let { put("lastPracticedAt", it) }
                        put("updatedAt", n.updatedAt)
                    })
                }
            })
            put("links", buildJsonArray {
                links.forEach { l ->
                    add(buildJsonObject {
                        put("kbId", l.kbId); put("fromNodeId", l.fromNodeId); put("toNodeId", l.toNodeId)
                        put("relationLabel", l.relationLabel); put("weight", l.weight)
                    })
                }
            })
            put("presets", buildJsonArray {
                presets.forEach { p ->
                    add(buildJsonObject {
                        put("name", p.name); put("prompt", p.prompt); put("createdAt", p.createdAt)
                    })
                }
            })
            put("sessions", buildJsonArray {
                sessions.forEach { s ->
                    add(buildJsonObject {
                        put("id", s.id); s.kbId?.let { put("kbId", it) }; put("kbName", s.kbName)
                        put("title", s.title); put("mode", s.mode); put("difficulty", s.difficulty)
                        put("configJson", s.configJson); put("status", s.status)
                        put("totalCount", s.totalCount); put("answeredCount", s.answeredCount)
                        put("correctCount", s.correctCount); put("durationMs", s.durationMs)
                        s.savedBankId?.let { put("savedBankId", it) }
                        put("createdAt", s.createdAt); s.completedAt?.let { put("completedAt", it) }
                    })
                }
            })
            put("practiceQuestions", buildJsonArray {
                questions.forEach { q ->
                    add(buildJsonObject {
                        put("sessionId", q.sessionId); put("orderIndex", q.orderIndex)
                        put("type", q.type.name); q.subtype?.let { put("subtype", it) }
                        put("stem", q.stem); q.optionsJson?.let { put("optionsJson", it) }
                        put("answer", q.answer); put("analysis", q.analysis); put("difficulty", q.difficulty)
                        q.knowledgeNodeIdsJson?.let { put("knowledgeNodeIdsJson", it) }
                        q.knowledgeTagsJson?.let { put("knowledgeTagsJson", it) }
                        q.userAnswer?.let { put("userAnswer", it) }
                        q.correct?.let { put("correct", it) }
                        put("durationMs", q.durationMs); q.answeredAt?.let { put("answeredAt", it) }
                    })
                }
            })
        }
        return Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), obj)
    }

    private suspend fun restoreKnowledgeBundle(
        kObj: JsonObject,
        oldBankIdToNew: Map<Long, Long>,
        oldQuestionIdToNew: Map<Long, Pair<Long, Long>>,
        now: Long
    ): Pair<Map<Long, Long>, Map<Long, Long>> {
        val oldKbIdToNew = HashMap<Long, Long>()
        kObj["bases"]?.jsonArray.orEmpty().forEach { el ->
            val obj = runCatching { el.jsonObject }.getOrNull() ?: return@forEach
            val oldId = obj["id"]?.jsonPrimitive?.longOrNull ?: return@forEach
            val oldSourceBank = obj["sourceBankId"]?.jsonPrimitive?.longOrNull
            val newId = knowledgeDao.insertBase(
                KnowledgeBase(
                    name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "恢复的知识库" },
                    description = obj["description"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    sourceBankId = oldSourceBank?.let { oldBankIdToNew[it] },
                    sourceFileName = obj["sourceFileName"]?.jsonPrimitive?.contentOrNull,
                    styleKey = obj["styleKey"]?.jsonPrimitive?.contentOrNull ?: "EXAM_CRAM",
                    customStylePrompt = obj["customStylePrompt"]?.jsonPrimitive?.contentOrNull,
                    nodeCount = obj["nodeCount"]?.jsonPrimitive?.intOrNull ?: 0,
                    status = obj["status"]?.jsonPrimitive?.contentOrNull ?: "READY",
                    createdAt = obj["createdAt"]?.jsonPrimitive?.longOrNull ?: now,
                    updatedAt = obj["updatedAt"]?.jsonPrimitive?.longOrNull ?: now
                )
            )
            oldKbIdToNew[oldId] = newId
        }

        val oldNodeIdToNew = HashMap<Long, Long>()
        val pendingParents = mutableListOf<Triple<Long, Long, Long?>>() // (newNodeId, oldParentId, oldNodeId)
        val rawNodes = kObj["nodes"]?.jsonArray.orEmpty().mapNotNull { runCatching { it.jsonObject }.getOrNull() }
        rawNodes.forEach { obj ->
            val oldId = obj["id"]?.jsonPrimitive?.longOrNull ?: return@forEach
            val oldKbId = obj["kbId"]?.jsonPrimitive?.longOrNull ?: return@forEach
            val newKbId = oldKbIdToNew[oldKbId] ?: return@forEach
            val oldSrcQIds = JsonCodec.decodeIdList(obj["sourceQuestionIdsJson"]?.jsonPrimitive?.contentOrNull)
            val mappedSrcQIds = oldSrcQIds.mapNotNull { oldQuestionIdToNew[it]?.first }

            val newNodeId = knowledgeDao.insertNode(
                KnowledgeNode(
                    kbId = newKbId,
                    parentId = null,
                    orderIndex = obj["orderIndex"]?.jsonPrimitive?.intOrNull ?: 0,
                    title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "知识点" },
                    summary = obj["summary"]?.jsonPrimitive?.contentOrNull,
                    contentMarkdown = obj["contentMarkdown"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    keywordsJson = obj["keywordsJson"]?.jsonPrimitive?.contentOrNull,
                    sourceQuestionIdsJson = if (mappedSrcQIds.isEmpty()) null else JsonCodec.encodeIdList(mappedSrcQIds),
                    masteryCorrect = obj["masteryCorrect"]?.jsonPrimitive?.intOrNull ?: 0,
                    masteryTotal = obj["masteryTotal"]?.jsonPrimitive?.intOrNull ?: 0,
                    lastPracticedAt = obj["lastPracticedAt"]?.jsonPrimitive?.longOrNull,
                    updatedAt = obj["updatedAt"]?.jsonPrimitive?.longOrNull ?: now
                )
            )
            oldNodeIdToNew[oldId] = newNodeId
            val oldParentId = obj["parentId"]?.jsonPrimitive?.longOrNull
            if (oldParentId != null) {
                pendingParents += Triple(newNodeId, oldParentId, oldId)
            }
        }

        pendingParents.forEach { (newNodeId, oldParentId, _) ->
            val mappedParent = oldNodeIdToNew[oldParentId] ?: return@forEach
            knowledgeDao.getNode(newNodeId)?.let { n ->
                knowledgeDao.updateNode(n.copy(parentId = mappedParent))
            }
        }

        val linksToInsert = kObj["links"]?.jsonArray.orEmpty().mapNotNull { el ->
            val obj = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
            val newKbId = oldKbIdToNew[obj["kbId"]?.jsonPrimitive?.longOrNull] ?: return@mapNotNull null
            val fromId = oldNodeIdToNew[obj["fromNodeId"]?.jsonPrimitive?.longOrNull] ?: return@mapNotNull null
            val toId = oldNodeIdToNew[obj["toNodeId"]?.jsonPrimitive?.longOrNull] ?: return@mapNotNull null
            KnowledgeLink(
                kbId = newKbId,
                fromNodeId = fromId,
                toNodeId = toId,
                relationLabel = obj["relationLabel"]?.jsonPrimitive?.contentOrNull ?: "相关",
                weight = obj["weight"]?.jsonPrimitive?.floatOrNull ?: 1f
            )
        }
        if (linksToInsert.isNotEmpty()) knowledgeDao.insertLinks(linksToInsert)

        val existingPresets = knowledgeDao.allStylePresets().map { it.name to it.prompt }.toSet()
        kObj["presets"]?.jsonArray.orEmpty().forEach { el ->
            val obj = runCatching { el.jsonObject }.getOrNull() ?: return@forEach
            val name = obj["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@forEach
            val prompt = obj["prompt"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@forEach
            if ((name to prompt) !in existingPresets) {
                knowledgeDao.insertStylePreset(
                    KnowledgeStylePreset(
                        name = name,
                        prompt = prompt,
                        createdAt = obj["createdAt"]?.jsonPrimitive?.longOrNull ?: now
                    )
                )
            }
        }

        kObj["sessions"]?.jsonArray.orEmpty().forEach { el ->
            val obj = runCatching { el.jsonObject }.getOrNull() ?: return@forEach
            val sid = obj["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@forEach
            val oldKb = obj["kbId"]?.jsonPrimitive?.longOrNull
            val oldSavedBank = obj["savedBankId"]?.jsonPrimitive?.longOrNull
            aiPracticeDao.upsertSession(
                AiPracticeSession(
                    id = sid,
                    kbId = oldKb?.let { oldKbIdToNew[it] },
                    kbName = obj["kbName"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    mode = obj["mode"]?.jsonPrimitive?.contentOrNull ?: "INSTANT",
                    difficulty = obj["difficulty"]?.jsonPrimitive?.contentOrNull ?: "MEDIUM",
                    configJson = obj["configJson"]?.jsonPrimitive?.contentOrNull ?: "{}",
                    status = obj["status"]?.jsonPrimitive?.contentOrNull ?: "COMPLETED",
                    totalCount = obj["totalCount"]?.jsonPrimitive?.intOrNull ?: 0,
                    answeredCount = obj["answeredCount"]?.jsonPrimitive?.intOrNull ?: 0,
                    correctCount = obj["correctCount"]?.jsonPrimitive?.intOrNull ?: 0,
                    durationMs = obj["durationMs"]?.jsonPrimitive?.longOrNull ?: 0L,
                    savedBankId = oldSavedBank?.let { oldBankIdToNew[it] },
                    createdAt = obj["createdAt"]?.jsonPrimitive?.longOrNull ?: now,
                    completedAt = obj["completedAt"]?.jsonPrimitive?.longOrNull
                )
            )
        }

        val practiceQuestions = kObj["practiceQuestions"]?.jsonArray.orEmpty().mapNotNull { el ->
            val obj = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
            val sid = obj["sessionId"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val oldNodeIds = JsonCodec.decodeIdList(obj["knowledgeNodeIdsJson"]?.jsonPrimitive?.contentOrNull)
            val newNodeIds = oldNodeIds.mapNotNull { oldNodeIdToNew[it] }
            AiPracticeQuestion(
                sessionId = sid,
                orderIndex = obj["orderIndex"]?.jsonPrimitive?.intOrNull ?: 0,
                type = runCatching { QuestionType.valueOf(obj["type"]?.jsonPrimitive?.contentOrNull.orEmpty()) }.getOrDefault(QuestionType.SINGLE),
                subtype = obj["subtype"]?.jsonPrimitive?.contentOrNull,
                stem = obj["stem"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                optionsJson = obj["optionsJson"]?.jsonPrimitive?.contentOrNull,
                answer = obj["answer"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                analysis = obj["analysis"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                difficulty = obj["difficulty"]?.jsonPrimitive?.contentOrNull ?: "MEDIUM",
                knowledgeNodeIdsJson = if (newNodeIds.isEmpty()) null else JsonCodec.encodeIdList(newNodeIds),
                knowledgeTagsJson = obj["knowledgeTagsJson"]?.jsonPrimitive?.contentOrNull,
                userAnswer = obj["userAnswer"]?.jsonPrimitive?.contentOrNull,
                correct = obj["correct"]?.jsonPrimitive?.booleanOrNull,
                durationMs = obj["durationMs"]?.jsonPrimitive?.longOrNull ?: 0L,
                answeredAt = obj["answeredAt"]?.jsonPrimitive?.longOrNull
            )
        }
        if (practiceQuestions.isNotEmpty()) {
            practiceQuestions.chunked(500).forEach { aiPracticeDao.insertQuestions(it) }
        }
        return oldKbIdToNew to oldNodeIdToNew
    }

    /** 建议的导出文件名 */
    fun suggestedFileName(): String = ShuaArchive.suggestedFileName(dateStamp())

    private fun dateStamp(): String =
        SimpleDateFormat("yyyyMMdd-HHmm", Locale.getDefault()).format(Date())

    private fun nowText(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
}
