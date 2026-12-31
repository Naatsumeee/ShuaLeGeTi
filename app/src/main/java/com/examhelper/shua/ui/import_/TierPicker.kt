package com.examhelper.shua.ui.import_

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.examhelper.shua.data.ocr.OcrTier

@Composable
internal fun TierPicker(current: OcrTier, onPick: (OcrTier) -> Unit, temporary: Boolean = false) {
    Column {
        Text(if (temporary) "本次识别精度" else "题库导入默认识别精度", style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OcrTier.values().forEach { tier ->
                FilterChip(current == tier, { onPick(tier) }, { Text(tier.label) }, Modifier.weight(1f))
            }
        }
        Text(current.hint, style = MaterialTheme.typography.labelSmall,
            color = if (current == OcrTier.FAST) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
