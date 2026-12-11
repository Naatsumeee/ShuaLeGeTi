package com.examhelper.shua.data.knowledge

import com.examhelper.shua.data.db.QuestionType
import com.examhelper.shua.data.model.JsonCodec
import com.examhelper.shua.data.model.JudgeOptions
import com.examhelper.shua.data.model.QuestionOption
import com.examhelper.shua.data.parse.OptionNormalizer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

enum class PracticeDifficulty(val label: String, val desc: String) {
    BASIC("基础概念", "侧重定义记忆、基本特征与直接判断"),
    MEDIUM("常规应用", "贴近标准考试真题难度，注重概念理解"),
    HARD("综合进阶", "跨知识点串联、多条件辨析与复杂干扰项"),
    SPRINT("易错冲刺", "高迷惑性陷阱、易混对比与深度推理")
}

enum class PracticeMode(val label: String, val desc: String) {
    INSTANT("逐题即时模式", "每答一题立即判分并看解析与所属考点"),
    EXAM("整卷交卷模式", "全卷作答完毕后统一交卷并生成掌握报告")
}

@Serializable
data class AiPracticeConfig(
    val sourceKind: String = "KB", // "KB" | "DOC"
    val kbId: Long? = null,
    val selectedNodeIds: List<Long> = emptyList(),
    val saveDocAsKb: Boolean = true,
    val docFileName: String? = null,
    val styleKey: String = "EXAM_CRAM",
    val customStylePrompt: String? = null,
    val count: Int = 10,
    val types: List<String> = listOf(QuestionType.SINGLE.name, QuestionType.MULTIPLE.name, QuestionType.JUDGE.name),
    val difficulty: String = PracticeDifficulty.MEDIUM.name,
    val mode: String = PracticeMode.INSTANT.name,
    val practiceStylePrompt: String? = null
)

/** 容错解析 AI 出题返回的 JSON 题目列表 */
object AiPracticeJsonParser {

    data class GeneratedQuestionDraft(
        val type: QuestionType,
        val subtype: String?,
        val stem: String,
        val options: List<QuestionOption>,
        val answer: String,
        val analysis: String,
        val knowledgeNodeIds: List<Long>,
        val knowledgeTags: List<String>
    )

    fun parseQuestions(
        raw: String,
        allowedNodeIds: Set<Long>,
        fallbackTag: String = "综合考点"
    ): List<GeneratedQuestionDraft> {
        val text = KnowledgeJsonParser.extractJsonObjectText(raw)
        val root = JsonCodec.json.parseToJsonElement(text).jsonObject
        val arr = root["questions"]?.jsonArray ?: JsonArray(emptyList())

        return arr.mapNotNull { el ->
            val obj = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
            val stem = obj.str("stem")?.trim().orEmpty()
            if (stem.isBlank()) return@mapNotNull null

            val rawType = obj.str("type")?.trim()?.uppercase().orEmpty()
            val type = runCatching { QuestionType.valueOf(rawType) }.getOrElse {
                when (rawType) {
                    "SINGLE_CHOICE" -> QuestionType.SINGLE
                    "MULTIPLE_CHOICE", "MULTI" -> QuestionType.MULTIPLE
                    "TRUE_FALSE", "TF" -> QuestionType.JUDGE
                    "FILL_IN_BLANK" -> QuestionType.FILL
                    "QA", "SHORT" -> QuestionType.SHORT_ANSWER
                    else -> QuestionType.SINGLE
                }
            }

            val rawOptions = parseOptions(obj["options"])
            var answer = parseAnswer(obj["answer"])
            val finalOptions: List<QuestionOption>

            if (type == QuestionType.JUDGE) {
                val (normOpts, normAns) = JudgeOptions.normalize(type, rawOptions, answer)
                finalOptions = normOpts
                answer = normAns.orEmpty().ifBlank { "A" }
            } else if (type == QuestionType.SINGLE || type == QuestionType.MULTIPLE) {
                val (normOpts, normAns) = OptionNormalizer.normalize(rawOptions, answer)
                if (normOpts.isEmpty()) return@mapNotNull null
                finalOptions = normOpts
                answer = normAns.orEmpty().ifBlank { normOpts.first().key }
            } else {
                finalOptions = emptyList()
            }

            if (answer.isBlank()) return@mapNotNull null

            val analysis = obj.str("analysis")?.trim().orEmpty()
            val subtype = obj.str("subtype")?.trim()?.takeIf { it.isNotEmpty() }
            val nodeIds = parseLongs(obj["knowledgeNodeIds"]).filter { it in allowedNodeIds }.distinct()
            val tags = parseStrings(obj["knowledgeTags"]).ifEmpty {
                listOf(fallbackTag.ifBlank { "综合考点" })
            }

            GeneratedQuestionDraft(
                type = type,
                subtype = subtype,
                stem = stem,
                options = finalOptions,
                answer = answer,
                analysis = analysis,
                knowledgeNodeIds = nodeIds,
                knowledgeTags = tags
            )
        }
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun parseOptions(el: kotlinx.serialization.json.JsonElement?): List<QuestionOption> {
        val arr = el as? JsonArray ?: return emptyList()
        return arr.mapNotNull { item ->
            val o = runCatching { item.jsonObject }.getOrNull() ?: return@mapNotNull null
            val k = o.str("key")?.trim().orEmpty()
            val t = o.str("text")?.trim().orEmpty()
            if (k.isNotEmpty() && t.isNotEmpty()) QuestionOption(k, t) else null
        }
    }

    private fun parseAnswer(el: kotlinx.serialization.json.JsonElement?): String {
        return when (el) {
            is JsonPrimitive -> el.contentOrNull?.trim().orEmpty()
            is JsonArray -> el.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }.joinToString("")
            else -> ""
        }
    }

    private fun parseLongs(el: kotlinx.serialization.json.JsonElement?): List<Long> {
        val arr = el as? JsonArray ?: return emptyList()
        return arr.mapNotNull {
            val p = it as? JsonPrimitive ?: return@mapNotNull null
            p.longOrNull ?: p.intOrNull?.toLong() ?: p.contentOrNull?.trim()?.toLongOrNull()
        }
    }

    private fun parseStrings(el: kotlinx.serialization.json.JsonElement?): List<String> {
        val arr = el as? JsonArray ?: return emptyList()
        return arr.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }.distinct()
    }
}
