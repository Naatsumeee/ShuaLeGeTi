package com.examhelper.shua.data.model

import com.examhelper.shua.data.db.Question
import com.examhelper.shua.data.db.QuestionType
import java.util.Random

/**
 * 纯展示层的选项乱序映射结果：
 * - [displayOptions] 是重新标号为 A/B/C... 的展示列表；
 * - [displayToOriginal] 把用户点击/界面显示的字母映射回原选项字母；
 * - [originalToDisplay] 把数据库里的参考答案字母映射为当前显示字母。
 *
 * 绝不修改本地数据库中的选项顺序、答案或历史作答记录。
 */
data class ShuffledChoices(
    val displayOptions: List<QuestionOption>,
    val displayToOriginal: Map<String, String>,
    val originalToDisplay: Map<String, String>,
    val isShuffled: Boolean
) {
    fun toOriginalKey(displayKey: String): String =
        displayToOriginal[displayKey.uppercase()] ?: displayKey.uppercase()

    fun toDisplayKey(originalKey: String): String =
        originalToDisplay[originalKey.uppercase()] ?: originalKey.uppercase()

    /**
     * 格式化参考答案供解析区对照：
     * 返回 Pair(当前显示答案, 原项答案)；未打乱时 second 为 null。
     */
    fun formatAnswerForDisplay(originalAnswer: String?): Pair<String, String?> {
        val raw = originalAnswer?.trim().orEmpty()
        if (!isShuffled || raw.isEmpty()) return raw to null
        val letters = raw.uppercase().filter { it in 'A'..'Z' }.toList()
        if (letters.isEmpty()) return raw to null
        val mapped = letters.map { toDisplayKey(it.toString()) }.sorted().joinToString("")
        val orig = letters.sorted().joinToString("")
        return mapped to orig
    }
}

object OptionShuffler {
    fun build(question: Question, enabled: Boolean, sessionSeed: Long): ShuffledChoices {
        val options = QuestionChoices.forQuestion(question)
        val usesShared = QuestionChoices.usesShared(question)
        val canShuffle = enabled &&
            (question.type == QuestionType.SINGLE || question.type == QuestionType.MULTIPLE) &&
            !usesShared &&
            options.size >= 2
        if (!canShuffle) {
            val identity = options.associate { it.key.uppercase() to it.key.uppercase() }
            return ShuffledChoices(
                displayOptions = options,
                displayToOriginal = identity,
                originalToDisplay = identity,
                isShuffled = false
            )
        }
        val rng = Random(sessionSeed xor (question.id * 31_769L + 17L))
        val permuted = options.shuffled(rng)
        val displayOptions = mutableListOf<QuestionOption>()
        val displayToOriginal = linkedMapOf<String, String>()
        val originalToDisplay = linkedMapOf<String, String>()
        permuted.forEachIndexed { idx, opt ->
            val displayKey = ('A' + idx).toString()
            val origKey = opt.key.uppercase()
            displayOptions += QuestionOption(key = displayKey, text = opt.text)
            displayToOriginal[displayKey] = origKey
            originalToDisplay[origKey] = displayKey
        }
        return ShuffledChoices(
            displayOptions = displayOptions,
            displayToOriginal = displayToOriginal,
            originalToDisplay = originalToDisplay,
            isShuffled = true
        )
    }
}
