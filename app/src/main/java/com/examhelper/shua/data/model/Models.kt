package com.examhelper.shua.data.model

import com.examhelper.shua.data.db.QuestionType
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

/** 题目选项 */
@Serializable
data class QuestionOption(val key: String, val text: String)

/** 题目笔记（带时间戳，按添加顺序展示并随题库文件导出/导入） */
@Serializable
data class QuestionNote(
    val id: String = UUID.randomUUID().toString(),
    val content: String,
    val createdAt: Long = System.currentTimeMillis()
)

/** 解析器输出的中间题目模型 */
data class ParsedQuestion(
    var chapter: String? = null,
    var type: QuestionType = QuestionType.SINGLE,
    /** 当前题型分组的提示，用于区分无选项名词解释与简答题 */
    var sectionType: QuestionType? = null,
    /** 医学题型子类型 A1/A2/A3/B */
    var subtype: String? = null,
    var stem: String = "",
    /**
     * 原文里的题号（`1.` `2、` `（3）`）。
     *
     * 只在解析过程中使用：stem 里已经把题号剥掉了，但章末答案表是按题号索引的，
     * 没有它就无法回填答案。不写库、不序列化。
     */
    var sourceNumber: Int? = null,
    /** A3 型共用题干材料 */
    var sharedStem: String? = null,
    /** B 型共用选项组 */
    var sharedOptions: MutableList<QuestionOption> = mutableListOf(),
    val options: MutableList<QuestionOption> = mutableListOf(),
    var answer: String? = null,
    var analysis: String? = null,
    /** 原文页码（PDF 导入时记录，章节划分辅助） */
    var sourcePage: Int? = null,
    /** 导入标准题库文件时还原 AI 元数据 */
    var aiGenerated: Boolean = false,
    var deepSolved: Boolean = false,
    var minimalSolved: Boolean = false,
    var confidence: Int? = null,
    var agreement: String? = null,
    var dissent: List<DissentEntry> = emptyList(),
    var notes: List<QuestionNote> = emptyList(),
    /** 从标准题库文件导入时保留用户手改章节名，不经 OCR 脏标题清洗 */
    var preserveChapter: Boolean = false,
    /** 题目配图裸文件名列表 */
    var images: MutableList<String> = mutableListOf()
)

/** 标准题库文件格式（导出/导入/分享用） */
@Serializable
data class ShuaBankFile(
    val version: Int = 3,
    val bankId: Long? = null,
    val groupId: Long? = null,
    val groupName: String? = null,
    val isGroup: Boolean = false,
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val accentColor: Long? = null,
    val note: String? = null,
    val sortOrder: Int = 0,
    val mergedFrom: List<Long> = emptyList(),
    val aiCategory: String? = null,
    val aiKbId: Long? = null,
    val showOnHome: Boolean = false,
    val name: String,
    val sourceFileName: String? = null,
    val createdAt: Long? = null,
    val updatedAt: Long? = null,
    val exportedAt: Long,
    /** 导出选项：是否包含 AI 生成的答案与解析（false 时 AI 部分被剔除，人工内容保留） */
    val includeAiGenerated: Boolean = true,
    /** 章节分类汇总 */
    val chapters: List<ChapterSummary> = emptyList(),
    val questions: List<ShuaQuestionJson>
)

@Serializable
data class ChapterSummary(
    val chapter: String,
    val count: Int,
    val types: Map<String, Int> = emptyMap(),
    val subtypes: Map<String, Int> = emptyMap(),
    val pageFrom: Int? = null,
    val pageTo: Int? = null
)

@Serializable
data class ShuaQuestionJson(
    val id: Long? = null,
    val chapter: String? = null,
    val type: String,
    val subtype: String? = null,
    val stem: String,
    val sharedStem: String? = null,
    val sharedOptions: List<QuestionOption> = emptyList(),
    val options: List<QuestionOption> = emptyList(),
    val answer: String? = null,
    val originalAnswer: String? = null,
    val aiAnswer: String? = null,
    val answerVerified: Boolean = false,
    val analysis: String? = null,
    val sourcePage: Int? = null,
    val aiGenerated: Boolean = false,
    val deepSolved: Boolean = false,
    val minimalSolved: Boolean = false,
    val confidence: Int? = null,
    val agreement: String? = null,
    val dissent: List<DissentEntry> = emptyList(),
    val askChat: List<ChatTurn> = emptyList(),
    val notes: List<QuestionNote> = emptyList(),
    val knowledgeNodeIds: List<Long> = emptyList(),
    val knowledgeTags: List<String> = emptyList(),
    val images: List<String> = emptyList()
)

/** 后台解析 JSONL 行 DTO：带分块索引用于恢复全局顺序 */
@Serializable
data class ParsedLine(
    val chunkIndex: Int,
    val indexInChunk: Int,
    val chapter: String? = null,
    val type: String = "SINGLE",
    val subtype: String? = null,
    /**
     * 原文题号。
     *
     * 章末集中答案区是按题号索引的（每章各自从 1 编号），而 AI 解析产出的
     * 题干常被剥掉题号 —— 没有这个字段，[com.examhelper.shua.data.parse.AnswerBinder]
     * 只能按出现顺序猜题号，遇到答案表跳号就会整列错位。
     */
    val number: Int? = null,
    val stem: String,
    val sharedStem: String? = null,
    val sharedOptions: List<QuestionOption> = emptyList(),
    val options: List<QuestionOption> = emptyList(),
    val answer: String? = null,
    val analysis: String? = null,
    val page: Int? = null,
    val images: List<String> = emptyList()
)

/** 三省六部各部分歧展示模型 */
@Serializable
data class DissentEntry(
    val provider: String,
    val answer: String,
    val analysis: String? = null,
    val selfConfidence: Int? = null
)

@Serializable
data class ChatTurn(
    val role: String,
    val text: String,
    val id: String = UUID.randomUUID().toString(),
    val createdAt: Long = System.currentTimeMillis()
) {
    val isUser: Boolean get() = role == "user"
}

object JsonCodec {
    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun encodeOptions(options: List<QuestionOption>): String = json.encodeToString(options)

    fun decodeOptions(raw: String?): List<QuestionOption> =
        runCatching { json.decodeFromString<List<QuestionOption>>(raw ?: return emptyList()) }
            .getOrDefault(emptyList())

    fun encodeDissent(entries: List<DissentEntry>): String = json.encodeToString(entries)

    fun decodeDissent(raw: String?): List<DissentEntry> =
        runCatching { json.decodeFromString<List<DissentEntry>>(raw ?: return emptyList()) }
            .getOrDefault(emptyList())

    fun encodeIdList(ids: List<Long>): String = json.encodeToString(ids)

    fun decodeIdList(raw: String?): List<Long> =
        runCatching { json.decodeFromString<List<Long>>(raw ?: return emptyList()) }
            .getOrDefault(emptyList())

    fun encodeChat(turns: List<ChatTurn>): String = json.encodeToString(turns)

    fun decodeChat(raw: String?): List<ChatTurn> =
        runCatching { json.decodeFromString<List<ChatTurn>>(raw ?: return emptyList()) }
            .getOrDefault(emptyList())

    fun encodeNotes(notes: List<QuestionNote>): String? =
        if (notes.isEmpty()) null else json.encodeToString(notes.sortedBy { it.createdAt })

    fun decodeNotes(raw: String?): List<QuestionNote> =
        runCatching { json.decodeFromString<List<QuestionNote>>(raw ?: return emptyList()) }
            .getOrDefault(emptyList())
            .sortedBy { it.createdAt }

    fun encodeStringList(items: List<String>): String? =
        if (items.isEmpty()) null else json.encodeToString(items)

    fun decodeStringList(raw: String?): List<String> =
        runCatching { json.decodeFromString<List<String>>(raw ?: return emptyList()) }
            .getOrDefault(emptyList())

    fun encodeImages(images: List<String>): String? =
        images.distinct().takeIf { it.isNotEmpty() }?.let { json.encodeToString(it) }

    fun decodeImages(raw: String?): List<String> =
        decodeStringList(raw).distinct()

    /** 读取 JSONL（容忍空行与坏行） */
    fun readParsedLines(file: java.io.File): List<ParsedLine> =
        runCatching {
            file.readLines().filter { it.isNotBlank() }.mapNotNull { line ->
                runCatching { json.decodeFromString<ParsedLine>(line) }.getOrNull()
            }
        }.getOrDefault(emptyList())

    /** 编码中间 JSONL；不能直接写 data class 的 toString()，否则恢复时全部被跳过。 */
    fun encodeParsedLines(lines: List<ParsedLine>): String =
        lines.joinToString("\n", postfix = "\n") { json.encodeToString(it) }
}

fun ParsedLine.toParsedQuestion(): ParsedQuestion = ParsedQuestion(
    chapter = chapter,
    type = runCatching { QuestionType.valueOf(type) }.getOrDefault(QuestionType.SINGLE),
    subtype = subtype,
    stem = stem,
    sharedStem = sharedStem,
    sharedOptions = sharedOptions.toMutableList(),
    options = options.toMutableList(),
    answer = answer,
    analysis = analysis,
    sourcePage = page,
    images = images.toMutableList()
)
