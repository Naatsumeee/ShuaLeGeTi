package com.examhelper.shua.data.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/** 刷题前的多维筛选条件（也作为进度重置的指纹） */
@Serializable
data class StudyFilter(
    /** 选中的子题库 id（空 = 全部；仅题库组范围页使用） */
    val bankIds: List<Long> = emptyList(),
    /** 选中的章节（空 = 全部） */
    val chapters: List<String> = emptyList(),
    /** 选中的题型 QuestionType.name（空 = 全部） */
    val types: List<String> = emptyList(),
    /** 选中的医学子类型 A1/A2/A3/B（空 = 全部） */
    val subtypes: List<String> = emptyList(),
    /** ALL / UNDONE 未做 / WRONG 错题 / FAVORITE 收藏 / UNKILLED 未斩 / KILLED 已斩 */
    val status: String = "ALL",
    /** 跨题库按指定题目 id 列表重刷（如统计页「当日错题一键重刷」）；非空时优先按该列表取题 */
    val questionIds: List<Long> = emptyList(),
    /**
     * 重新作答（忽略历史作答记录）。
     *
     * 错题本「全部重刷 / 随机抽检」的题以前都答过，`reload()` 会把上次的答案与解析
     * 直接还原出来，用户看到的是一屏已揭晓的解析、没法再作答。
     * true = 当作全新题目（默认从错题本进入），false = 沿用历史作答状态。
     */
    val freshAnswer: Boolean = false,
    /** 随机抽题/随机巩固的数量上限（null 或 <=0 表示全部） */
    val limit: Int? = null,
    /** 每次主动重新抽检的随机种子（用于让进度指纹唯一，确保触发全新一轮抽题） */
    val sampleSeed: Long? = null,
    /** 测试模式：true = 按所选范围的原始题序出题而不打乱 */
    val orderedExam: Boolean = false
) {
    val isDefault: Boolean
        get() = bankIds.isEmpty() && chapters.isEmpty() && types.isEmpty() && subtypes.isEmpty() &&
            status == "ALL" && questionIds.isEmpty() && !freshAnswer && limit == null &&
            sampleSeed == null && !orderedExam

    fun fingerprint(): String = JsonCodec.json.encodeToString(this)

    companion object {
        fun fromFingerprint(raw: String?): StudyFilter? =
            raw?.let { runCatching { JsonCodec.json.decodeFromString<StudyFilter>(it) }.getOrNull() }

        val STATUS_OPTIONS = listOf("ALL" to "全部", "UNDONE" to "未做", "WRONG" to "错题", "FAVORITE" to "收藏", "UNKILLED" to "未斩", "KILLED" to "已斩")
    }
}
