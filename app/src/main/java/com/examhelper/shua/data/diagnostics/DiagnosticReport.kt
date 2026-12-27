package com.examhelper.shua.data.diagnostics

import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReferenceArray
import kotlin.math.roundToInt

enum class DiagnosticEvent {
    OCR_START, OCR_RETRY, OCR_LIMITED, OCR_END, OCR_REVIEW, OCR_ERROR,
    APP_STARTED,
    APP_FOREGROUND,
    APP_BACKGROUND,
    STUDY_SCREEN_OPENED,
    STUDY_SCREEN_CLOSED,
    STUDY_SESSION_READY,
    STUDY_NAVIGATION,
    STUDY_ANSWER_SAVED,
    STUDY_ANSWER_FAILED,
    STUDY_CORRECT,
    STUDY_WRONG,
    STUDY_SHIELD_USED,
    STUDY_REVEALED,
    STUDY_NEXT,
    STUDY_PREV,
    STUDY_FINISHED,
    STUDY_WRITE_FAILED
}

internal data class DiagnosticLayout(val widthDp: Int, val heightDp: Int, val fontScalePercent: Int) {
    fun format() = "${widthDp}×${heightDp}dp font=${fontScalePercent}%"

    companion object {
        fun from(widthDp: Int, heightDp: Int, fontScale: Float): DiagnosticLayout? {
            if (widthDp !in 1..20_000 || heightDp !in 1..20_000 ||
                !fontScale.isFinite() || fontScale !in 0.1f..10f
            ) return null
            return DiagnosticLayout(widthDp, heightDp, (fontScale * 100).roundToInt())
        }
    }
}

internal data class OcrSample(val page:Int,val width:Int,val height:Int,val elapsedMs:Long,val low:Boolean)

internal class DiagnosticRing(private val capacity: Int) {
    private data class Entry(
        val sequence: Long,
        val elapsedMs: Long,
        val event: DiagnosticEvent?,
        val layout: DiagnosticLayout?, val ocr:OcrSample?
    ) {
        fun format(): String = if(ocr!=null) "+$elapsedMs ms OCR $ocr" else if (layout != null) {
            "+${elapsedMs}ms STUDY_LAYOUT ${layout.format()}"
        } else {
            "+${elapsedMs}ms ${event?.name}"
        }
    }

    private val head = AtomicLong()
    private val clearedThrough = AtomicLong()
    private val entries = AtomicReferenceArray<Entry>(capacity)
    val revision get() = head.get()

    fun add(elapsedMs: Long, event: DiagnosticEvent) = add(elapsedMs, event, null)

    fun add(elapsedMs: Long, layout: DiagnosticLayout) = add(elapsedMs, null, layout)

    fun add(elapsedMs:Long,ocr:OcrSample)=add(elapsedMs,null,null,ocr)

    private fun add(elapsedMs: Long, event: DiagnosticEvent?, layout: DiagnosticLayout?, ocr:OcrSample?=null) {
        val sequence = head.incrementAndGet()
        val index = (sequence % capacity).toInt()
        val entry = Entry(sequence, elapsedMs, event, layout,ocr)
        while (sequence > clearedThrough.get()) {
            val previous = entries.get(index)
            if (previous != null && previous.sequence >= sequence) break
            if (entries.compareAndSet(index, previous, entry)) break
        }
    }

    fun snapshot(): List<String> {
        val last = head.get()
        val first = maxOf(clearedThrough.get() + 1, last - capacity + 1)
        return (first..last).mapNotNull { sequence ->
            entries.get((sequence % capacity).toInt())?.takeIf { it.sequence == sequence }?.format()
        }
    }

    fun clear() {
        val through = head.get()
        clearedThrough.set(through)
        for (index in 0 until capacity) {
            val entry = entries.get(index)
            if (entry != null && entry.sequence <= through) entries.compareAndSet(index, entry, null)
        }
    }
}

internal object DiagnosticStack {
    private val classIdentifier = Regex("[A-Za-z_\$][A-Za-z_\$0-9.]{0,159}")
    private val methodIdentifier = Regex("[A-Za-z_\$<>][A-Za-z_\$0-9<>-]{0,79}")

    fun format(error: Throwable): String = buildString {
        var cause: Throwable? = error
        repeat(4) { index ->
            val current = cause ?: return@buildString
            if (index != 0) append("Caused by: ")
            appendLine(current.javaClass.name.takeIf(classIdentifier::matches) ?: "异常")
            current.stackTrace.take(32).forEach { frame ->
                val className = frame.className
                val methodName = frame.methodName
                if (classIdentifier.matches(className) && methodIdentifier.matches(methodName)) {
                    append("  at ").append(className).append('.').append(methodName)
                    when {
                        frame.isNativeMethod -> appendLine("(Native Method)")
                        frame.lineNumber >= 0 -> appendLine("(SourceFile:${frame.lineNumber})")
                        else -> appendLine("(Unknown Source)")
                    }
                }
            }
            cause = current.cause?.takeUnless { it === current }
        }
    }
}
