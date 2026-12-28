package com.examhelper.shua.data.analytics

/** No URI, file name, provider, task ID, exact duration or OCR text enters the payload. */
internal data class ImportSample(
    val mode: Mode, val mlKit: Boolean, val lanes: Int, val pages: Int,
    val durationMs: Long, val result: Outcome, val throttled: Boolean, val overlapped: Boolean
) {
    enum class Mode { SERIAL, PIPELINE, OFFLINE }
    enum class Outcome { DONE, PARTIAL, FAILED, REVIEW, CANCEL }
    fun bucket(): String {
        val volume = when { pages <= 10 -> 0; pages <= 50 -> 1; pages <= 100 -> 2; else -> 3 }
        val time = when { durationMs < 60000 -> 0; durationMs < 300000 -> 1; durationMs < 600000 -> 2; else -> 3 }
        return listOf(mode.name, if (mlKit) "M" else "R", lanes.coerceIn(1,4), volume, time,
            result.name, if (throttled) 1 else 0, if (overlapped) 1 else 0).joinToString(":")
    }
}