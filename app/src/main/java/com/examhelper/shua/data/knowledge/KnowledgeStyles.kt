package com.examhelper.shua.data.knowledge

/** 内置知识库生成风格与提示词指令组合器 */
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
            instruction = "风格要求【考点速记与应试口诀】：每个知识点突出「核心考点」「得分关键词」「记忆口诀/联想」「常见命题陷阱」，精炼直击得分点。"
        ),
        KnowledgeStyleSpec(
            key = "DEEP_TEXTBOOK",
            label = "深度教材讲解",
            subtitle = "概念定义、底层原理/机制、逻辑推导与例证",
            instruction = "风格要求【深度教材讲解】：系统阐述「基本定义」「核心原理/机制」「前后逻辑推导」「典型例证」，保证概念严谨、因果链条完整。"
        ),
        KnowledgeStyleSpec(
            key = "COMPARE_TABLE",
            label = "易混对比表格",
            subtitle = "横向对比表、异同辨析、鉴别判定维度",
            instruction = "风格要求【易混对比与辨析】：善用 Markdown 对比表格横向梳理相似概念、分类或指标差异，明确「鉴别要点」与「判断依据」。"
        ),
        KnowledgeStyleSpec(
            key = "CONCISE_OUTLINE",
            label = "极简大纲提炼",
            subtitle = "树状骨架高度浓缩，适合考前快速过一遍",
            instruction = "风格要求【极简大纲提炼】：使用层级清晰的要点列表（`-`）高度浓缩核心结论，去掉冗余修饰语，每条要点控制在精简短句内。"
        ),
        KnowledgeStyleSpec(
            key = "CLINICAL_CASE",
            label = "案例 / 应用导向",
            subtitle = "题干线索→结论映射链与实战应用拆解",
            instruction = "风格要求【案例与应用导向】：围绕「典型情境/题干特征 → 判断/处理结论 → 核心依据」组织内容，强化实战解题迁移能力。"
        )
    )

    fun findPreset(key: String): KnowledgeStyleSpec? =
        PRESETS.firstOrNull { it.key.equals(key, ignoreCase = true) }

    fun displayLabel(styleKey: String, customPrompt: String?): String {
        val preset = findPreset(styleKey)?.label
        return when {
            preset != null && !customPrompt.isNullOrBlank() -> "$preset + 自定义"
            preset != null -> preset
            !customPrompt.isNullOrBlank() -> "自定义风格"
            else -> PRESETS.first().label
        }
    }

    fun buildStyleInstruction(styleKey: String, customPrompt: String?): String {
        val parts = buildList {
            findPreset(styleKey)?.instruction?.let { add(it) }
            customPrompt?.trim()?.takeIf { it.isNotEmpty() }?.let {
                add("用户补充风格指令（优先遵守）：$it")
            }
        }
        return if (parts.isEmpty()) PRESETS.first().instruction else parts.joinToString("\n")
    }
}
