package com.examhelper.shua.data.pdf

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object PdfExportNaming {
    fun fileName(
        bankName: String,
        prefix: String = "导出错题",
        timestamp: Date = Date(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val safePrefix = prefix.trim()
            .replace(Regex("""[\\/:*?"<>|\s]+"""), "_")
            .trim('_')
            .ifBlank { "导出" }
        val fallbackName = if (safePrefix == "导出错题") "错题本" else "文档"
        val safeBank = bankName.ifBlank { fallbackName }
            .replace(Regex("""[\\/:*?"<>|\s]+"""), "_")
            .trim('_')
            .take(60)
            .ifBlank { fallbackName }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.getDefault())
            .apply { this.timeZone = timeZone }
            .format(timestamp)
        return "$safePrefix-$safeBank-$stamp.pdf"
    }
}
