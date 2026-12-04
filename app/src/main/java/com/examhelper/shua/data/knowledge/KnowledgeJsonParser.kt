package com.examhelper.shua.data.knowledge

import com.examhelper.shua.data.model.JsonCodec
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** 容错解析大模型返回的知识点树与关联边 JSON */
object KnowledgeJsonParser {

    data class NodeDraft(
        val tempId: String,
        val parentTempId: String?,
        val title: String,
        val summary: String?,
        val contentMarkdown: String,
        val keywords: List<String>,
        val sourceQuestionIds: List<Long>
    )

    data class LinkDraft(
        val fromTempId: String,
        val toTempId: String,
        val relationLabel: String,
        val weight: Float = 1f
    )

    data class ParsedKnowledgeBatch(
        val nodes: List<NodeDraft>,
        val links: List<LinkDraft>
    )

    @Serializable
    data class CrossLinkDraft(
        val fromNodeId: Long,
        val toNodeId: Long,
        val relationLabel: String = "相关",
        val weight: Float = 1f
    )

    /** 从响应文本中提取最外层 JSON 对象文本（自动去除 ```json 围栏） */
    fun extractJsonObjectText(raw: String): String {
        val cleaned = raw.trim()
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        return if (start >= 0 && end > start) cleaned.substring(start, end + 1) else cleaned
    }

    fun parseBatch(raw: String): ParsedKnowledgeBatch {
        val text = extractJsonObjectText(raw)
        val root = JsonCodec.json.parseToJsonElement(text).jsonObject
        val rawNodes = root["nodes"]?.jsonArray ?: JsonArray(emptyList())

        val seenIds = linkedSetOf<String>()
        val preliminary = mutableListOf<NodeDraft>()

        rawNodes.forEachIndexed { idx, el ->
            val obj = runCatching { el.jsonObject }.getOrNull() ?: return@forEachIndexed
            val title = obj.str("title").orEmpty().trim()
            val content = obj.str("contentMarkdown")
                ?: obj.str("content")
                ?: obj.str("markdown")
                ?: obj.str("summary")
                ?: ""
            if (title.isBlank() && content.isBlank()) return@forEachIndexed

            var tempId = obj.str("tempId")?.trim().takeUnless { it.isNullOrBlank() } ?: "n_$idx"
            if (!seenIds.add(tempId)) {
                tempId = "${tempId}_$idx"
                seenIds.add(tempId)
            }
            val parentTempId = obj.str("parentTempId")?.trim()?.takeIf { it.isNotEmpty() && it != tempId }
            val resolvedTitle = title.ifBlank { content.lineSequence().firstOrNull()?.take(24) ?: "知识点 ${idx + 1}" }
            val summary = obj.str("summary")?.trim()?.takeIf { it.isNotEmpty() }
                ?: content.replace(Regex("[#*`>\\n]+"), " ").trim().take(80).takeIf { it.isNotEmpty() }
            val keywords = parseStringList(obj["keywords"])
            val qIds = parseLongList(obj["sourceQuestionIds"])

            preliminary += NodeDraft(
                tempId = tempId,
                parentTempId = parentTempId,
                title = resolvedTitle,
                summary = summary,
                contentMarkdown = content.ifBlank { resolvedTitle },
                keywords = keywords,
                sourceQuestionIds = qIds
            )
        }

        // 校验 parentTempId 存在且无环
        val validIds = preliminary.map { it.tempId }.toSet()
        val byId = preliminary.associateBy { it.tempId }
        val sanitizedNodes = preliminary.map { node ->
            val p = node.parentTempId?.takeIf { it in validIds }
            val safeParent = if (p != null && createsCycle(node.tempId, p, byId)) null else p
            node.copy(parentTempId = safeParent)
        }

        val rawLinks = root["links"]?.jsonArray ?: JsonArray(emptyList())
        val linkDedup = linkedSetOf<Triple<String, String, String>>()
        val links = rawLinks.mapNotNull { el ->
            val obj = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
            val from = obj.str("fromTempId")?.trim() ?: obj.str("from")?.trim() ?: return@mapNotNull null
            val to = obj.str("toTempId")?.trim() ?: obj.str("to")?.trim() ?: return@mapNotNull null
            if (from == to || from !in validIds || to !in validIds) return@mapNotNull null
            val label = (obj.str("relationLabel") ?: obj.str("label") ?: "相关").trim().ifBlank { "相关" }.take(12)
            val key = if (from < to) Triple(from, to, label) else Triple(to, from, label)
            if (!linkDedup.add(key)) return@mapNotNull null
            val weight = (obj["weight"] as? JsonPrimitive)?.floatOrNull?.coerceIn(0.3f, 2f) ?: 1f
            LinkDraft(from, to, label, weight)
        }

        return ParsedKnowledgeBatch(sanitizedNodes, links)
    }

    fun parseCrossLinks(raw: String, validNodeIds: Set<Long>): List<CrossLinkDraft> {
        val text = extractJsonObjectText(raw)
        val root = runCatching { JsonCodec.json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return emptyList()
        val arr = root["links"]?.jsonArray ?: return emptyList()
        val dedup = linkedSetOf<Pair<Long, Long>>()
        return arr.mapNotNull { el ->
            val obj = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
            val from = obj["fromNodeId"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
            val to = obj["toNodeId"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
            if (from == to || from !in validNodeIds || to !in validNodeIds) return@mapNotNull null
            val pair = if (from < to) from to to else to to from
            if (!dedup.add(pair)) return@mapNotNull null
            val label = (obj.str("relationLabel") ?: "相关").trim().ifBlank { "相关" }.take(12)
            val weight = (obj["weight"] as? JsonPrimitive)?.floatOrNull?.coerceIn(0.3f, 2f) ?: 1f
            CrossLinkDraft(from, to, label, weight)
        }
    }

    private fun createsCycle(startId: String, candidateParent: String, byId: Map<String, NodeDraft>): Boolean {
        var cur: String? = candidateParent
        val visited = hashSetOf(startId)
        while (cur != null) {
            if (!visited.add(cur)) return true
            cur = byId[cur]?.parentTempId
        }
        return false
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun parseStringList(el: JsonElement?): List<String> {
        val arr = el as? JsonArray ?: return emptyList()
        return arr.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }.distinct()
    }

    private fun parseLongList(el: JsonElement?): List<Long> {
        val arr = el as? JsonArray ?: return emptyList()
        return arr.mapNotNull { item ->
            val p = item as? JsonPrimitive ?: return@mapNotNull null
            p.longOrNull ?: p.intOrNull?.toLong() ?: p.contentOrNull?.trim()?.toLongOrNull()
        }.distinct()
    }
}
