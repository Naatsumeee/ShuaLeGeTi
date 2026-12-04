package com.examhelper.shua.data.knowledge

/** 内置知识库生成风格与多选组合器（styleKey 支持逗号分隔多选，零表结构变更） */
data class KnowledgeStyleSpec(
    val key: String,
    val label: String,
    val subtitle: String,
    val instruction: String
)

object KnowledgeStyles {
    const val CUSTOM_KEY = "CUSTOM"

    val PRESETS: List<KnowledgeStyleSpec> = listOf(
        KnowledgeStyleSpec(
            key = "EXAM_CRAM",
            label = "考点速记 · 口诀",
            subtitle = "高频考点、得分关键词、记忆口诀与避坑提示",
            instruction = "【考点速记与应试口诀】：突出核心考点、得分关键词、记忆口诀与命题陷阱。"
        ),
        KnowledgeStyleSpec(
            key = "DEEP_TEXTBOOK",
            label = "深度教材讲解",
            subtitle = "概念定义、底层原理/机制、逻辑推导与例证",
            instruction = "【深度教材讲解】：阐述基本定义、核心原理机制、因果推导与典型例证。"
        ),
        KnowledgeStyleSpec(
            key = "COMPARE_TABLE",
            label = "易混对比表格",
            subtitle = "横向对比表、异同辨析、鉴别判定维度",
            instruction = "【易混对比与辨析】：善用 Markdown 对比表格横向梳理相似概念、异同与鉴别要点。"
        ),
        KnowledgeStyleSpec(
            key = "CONCISE_OUTLINE",
            label = "极简大纲提炼",
            subtitle = "树状骨架高度浓缩，适合考前快速过一遍",
            instruction = "【极简大纲提炼】：用层级清晰的短句要点高度浓缩核心结论，去冗余修饰。"
        ),
        KnowledgeStyleSpec(
            key = "CLINICAL_CASE",
            label = "案例 / 应用导向",
            subtitle = "题干线索→结论映射链与实战应用拆解",
            instruction = "【案例与应用导向】：围绕「典型题干线索 → 判断结论 → 核心依据」组织内容。"
        )
    )

    fun findPreset(key: String): KnowledgeStyleSpec? =
        PRESETS.firstOrNull { it.key.equals(key.trim(), ignoreCase = true) }

    /** 解析逗号分隔的多选 styleKey 列表 */
    fun parseStyleKeys(raw: String?): List<String> =
        raw.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    /** 编码多选 styleKey 为紧凑存储字符串 */
    fun encodeStyleKeys(keys: Collection<String>): String =
        keys.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            .ifEmpty { listOf(CUSTOM_KEY) }
            .joinToString(",")

    fun displayLabel(styleKey: String, customPrompt: String?): String {
        val presets = parseStyleKeys(styleKey).mapNotNull { findPreset(it)?.label }
        val base = when {
            presets.size > 2 -> "${presets.take(2).joinToString(" + ")} 等${presets.size}项"
            presets.isNotEmpty() -> presets.joinToString(" + ")
            else -> null
        }
        return when {
            base != null && !customPrompt.isNullOrBlank() -> "$base + 自定义"
            base != null -> base
            !customPrompt.isNullOrBlank() -> "自定义风格"
            else -> PRESETS.first().label
        }
    }

    fun buildStyleInstruction(styleKey: String, customPrompt: String?): String {
        val selected = parseStyleKeys(styleKey).mapNotNull { findPreset(it)?.instruction }
        val parts = buildList {
            if (selected.isNotEmpty()) {
                add("风格要求（请融合以下维度）：")
                selected.forEach { add("- $it") }
            }
            customPrompt?.trim()?.takeIf { it.isNotEmpty() }?.let {
                add("用户补充风格指令（优先遵守）：$it")
            }
        }
        return if (parts.isEmpty()) "风格要求：${PRESETS.first().instruction}" else parts.joinToString("\n")
    }
}
