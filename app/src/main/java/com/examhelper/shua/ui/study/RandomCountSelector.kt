package com.examhelper.shua.ui.study

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.examhelper.shua.ui.theme.serifTitle
import com.examhelper.shua.ui.theme.shuaColors

/** 返回预设的随机抽题数量选项（末尾 0 表示「全部」；超过总题数的预设自动过滤） */
internal fun presetRandomCounts(total: Int): List<Int> {
    if (total <= 1) return listOf(0)
    val base = listOf(10, 20, 30, 50).filter { it < total }.toMutableList()
    if (base.size < 2 && total > 5) {
        base.add(0, 5)
    }
    base.add(0)
    return base
}

internal sealed interface CustomCountResult {
    data object Empty : CustomCountResult
    data class Valid(val count: Int) : CustomCountResult
    data class Invalid(val message: String) : CustomCountResult
}

internal fun validateRandomCountInput(raw: String, maxTotal: Int): CustomCountResult {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return CustomCountResult.Empty
    if (trimmed.any { !it.isDigit() }) {
        return CustomCountResult.Invalid("请输入正整数")
    }
    val parsed = trimmed.toIntOrNull()
        ?: return CustomCountResult.Invalid("输入数字过大")
    if (parsed <= 0) {
        return CustomCountResult.Invalid("数量必须大于 0")
    }
    if (maxTotal > 0 && parsed > maxTotal) {
        return CustomCountResult.Invalid("不能超过当前可选题数（$maxTotal 题）")
    }
    return CustomCountResult.Valid(parsed)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RandomCountPickerContent(
    totalCount: Int,
    selectedPreset: Int,
    customText: String,
    onSelectPreset: (Int) -> Unit,
    onCustomTextChange: (String) -> Unit
) {
    val extra = shuaColors
    val presets = remember(totalCount) { presetRandomCounts(totalCount) }
    val customValidation = remember(customText, totalCount) {
        validateRandomCountInput(customText, totalCount)
    }
    val usingCustom = customText.isNotBlank()

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            presets.forEach { n ->
                val selected = !usingCustom && selectedPreset == n
                val label = if (n == 0) "全部 ($totalCount 题)" else "$n 题"
                Box(
                    Modifier
                        .clip(RoundedCornerShape(11.dp))
                        .background(if (selected) extra.terracottaSoft else MaterialTheme.colorScheme.surfaceVariant)
                        .border(
                            1.dp,
                            if (selected) extra.terracotta.copy(alpha = 0.55f) else extra.creamLine,
                            RoundedCornerShape(11.dp)
                        )
                        .clickable { onSelectPreset(n) }
                        .padding(horizontal = 11.dp, vertical = 7.dp)
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) extra.terracottaDeep else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        OutlinedTextField(
            value = customText,
            onValueChange = onCustomTextChange,
            label = { Text("自定义数量（1 ~ $totalCount）") },
            placeholder = { Text("留空则按上方选项") },
            singleLine = true,
            isError = customValidation is CustomCountResult.Invalid,
            supportingText = (customValidation as? CustomCountResult.Invalid)?.let { err ->
                { Text(err.message, color = MaterialTheme.colorScheme.error) }
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun RandomSampleCountDialog(
    title: String,
    totalCount: Int,
    onDismiss: () -> Unit,
    onConfirm: (limit: Int?) -> Unit
) {
    val presets = remember(totalCount) { presetRandomCounts(totalCount) }
    var selectedPreset by remember(totalCount) { mutableIntStateOf(presets.firstOrNull() ?: 0) }
    var customText by remember(totalCount) { mutableStateOf("") }
    val customValidation = remember(customText, totalCount) {
        validateRandomCountInput(customText, totalCount)
    }
    val canConfirm = totalCount > 0 && customValidation !is CustomCountResult.Invalid

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(22.dp),
        title = { Text(title, style = serifTitle(18.sp, FontWeight.Medium)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "当前共有 $totalCount 道错题，请选择本次随机抽检数量：",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                RandomCountPickerContent(
                    totalCount = totalCount,
                    selectedPreset = selectedPreset,
                    customText = customText,
                    onSelectPreset = {
                        selectedPreset = it
                        customText = ""
                    },
                    onCustomTextChange = { customText = it }
                )
            }
        },
        confirmButton = {
            Button(
                enabled = canConfirm,
                onClick = {
                    val limit = when (customValidation) {
                        is CustomCountResult.Valid -> customValidation.count
                        CustomCountResult.Empty -> selectedPreset.takeIf { it > 0 }
                        is CustomCountResult.Invalid -> return@Button
                    }
                    onConfirm(limit)
                }
            ) {
                Text("开始抽检")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
