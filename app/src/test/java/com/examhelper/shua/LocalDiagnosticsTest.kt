package com.examhelper.shua

import com.examhelper.shua.data.diagnostics.DiagnosticEvent
import com.examhelper.shua.data.diagnostics.DiagnosticLayout
import com.examhelper.shua.data.diagnostics.DiagnosticRing
import com.examhelper.shua.data.diagnostics.DiagnosticStack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalDiagnosticsTest {
    @Test
    fun ringKeepsTheMostRecentEventsInOrderAndCanBeCleared() {
        val ring = DiagnosticRing(2)
        ring.add(10, DiagnosticEvent.APP_STARTED)
        ring.add(20, DiagnosticEvent.APP_FOREGROUND)
        ring.add(30, DiagnosticEvent.STUDY_SCREEN_OPENED)
        assertEquals(listOf("+20ms APP_FOREGROUND", "+30ms STUDY_SCREEN_OPENED"), ring.snapshot())

        ring.clear()
        assertTrue(ring.snapshot().isEmpty())
        ring.add(40, DiagnosticEvent.STUDY_SCREEN_CLOSED)
        assertEquals(listOf("+40ms STUDY_SCREEN_CLOSED"), ring.snapshot())
    }

    @Test
    fun layoutOnlyAcceptsValidDimensionsAndScale() {
        val ring = DiagnosticRing(1)
        val layout = checkNotNull(DiagnosticLayout.from(360, 640, 1.254f))
        ring.add(10, layout)
        assertEquals(listOf("+10ms STUDY_LAYOUT 360×640dp font=125%"), ring.snapshot())
        assertNull(DiagnosticLayout.from(-1, 640, 1f))
        assertNull(DiagnosticLayout.from(360, 640, Float.NaN))
        assertNull(DiagnosticLayout.from(360, 640, Float.POSITIVE_INFINITY))
    }

    @Test
    fun crashStackExcludesMessagesSourceFilenamesAndInvalidFrameText() {
        val cause = IllegalArgumentException("api-key-dont-include")
        cause.stackTrace = arrayOf(
            StackTraceElement("com.examhelper.shua.ShuaApp", "onCreate", "/sensitive/source", 42),
            StackTraceElement("https://private.example/token", "call", "secret.txt", 36)
        )
        val error = IllegalStateException("User answer and request text", cause)
        error.stackTrace = arrayOf(
            StackTraceElement("com.examhelper.shua.MainActivity", "onCreate", "private-bank.txt", 15)
        )

        val report = DiagnosticStack.format(error)

        assertTrue(report.contains("java.lang.IllegalStateException"))
        assertTrue(report.contains("java.lang.IllegalArgumentException"))
        assertTrue(report.contains("at com.examhelper.shua.ShuaApp.onCreate(SourceFile:42)"))
        for (sensitive in listOf(
            "api-key-dont-include", "User answer and request text", "/sensitive/source",
            "https://private.example/token", "private-bank.txt", "secret.txt"
        )) {
            assertFalse(report.contains(sensitive))
        }
    }

    @Test
    fun stackFrameAndCauseDepthAreBounded() {
        var error: Throwable? = null
        repeat(6) {
            error = IllegalStateException(error).apply {
                stackTrace = Array(60) { frame ->
                    StackTraceElement("com.examhelper.shua.ShuaApp", "onCreate", null, frame)
                }
            }
        }
        val report = DiagnosticStack.format(checkNotNull(error))

        assertEquals(4, report.lineSequence().count { "java.lang.IllegalStateException" in it })
        assertEquals(4 * 32, report.lineSequence().count { it.startsWith("  at ") })
    }
}
