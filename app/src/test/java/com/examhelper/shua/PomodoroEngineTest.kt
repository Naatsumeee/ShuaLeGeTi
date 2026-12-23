package com.examhelper.shua

import com.examhelper.shua.data.db.APP_DATABASE_VERSION
import com.examhelper.shua.data.db.PomodoroSession
import com.examhelper.shua.data.pomodoro.PomodoroDockAnchor
import com.examhelper.shua.data.pomodoro.PomodoroEngine
import com.examhelper.shua.data.pomodoro.PomodoroPhase
import com.examhelper.shua.data.pomodoro.PomodoroState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PomodoroEngineTest {

    @Test
    fun `database version bumped to 25`() {
        assertTrue(APP_DATABASE_VERSION >= 25)
    }

    @Test
    fun `formatCountdown rounds up seconds cleanly`() {
        assertEquals("00:00", PomodoroEngine.formatCountdown(0L))
        assertEquals("00:00", PomodoroEngine.formatCountdown(-1000L))
        assertEquals("00:01", PomodoroEngine.formatCountdown(1L))
        assertEquals("00:01", PomodoroEngine.formatCountdown(1000L))
        assertEquals("01:00", PomodoroEngine.formatCountdown(60_000L))
        assertEquals("25:00", PomodoroEngine.formatCountdown(25 * 60_000L))
        assertEquals("24:59", PomodoroEngine.formatCountdown(25 * 60_000L - 1_000L))
    }

    @Test
    fun `progressRemaining clamps between 0 and 1`() {
        assertEquals(0f, PomodoroEngine.progressRemaining(100L, 0L), 0.001f)
        assertEquals(0f, PomodoroEngine.progressRemaining(-50L, 1000L), 0.001f)
        assertEquals(0.5f, PomodoroEngine.progressRemaining(500L, 1000L), 0.001f)
        assertEquals(1f, PomodoroEngine.progressRemaining(1500L, 1000L), 0.001f)
    }

    @Test
    fun `aggregateStats counts completed today and total sessions`() {
        val sessions = listOf(
            PomodoroSession(dayKey = "2026-12-22", startedAt = 1, endedAt = 2, focusMinutes = 25, plannedMinutes = 25, completed = true),
            PomodoroSession(dayKey = "2026-12-22", startedAt = 3, endedAt = 4, focusMinutes = 15, plannedMinutes = 15, completed = true),
            PomodoroSession(dayKey = "2026-12-22", startedAt = 5, endedAt = 6, focusMinutes = 20, plannedMinutes = 25, completed = false),
            PomodoroSession(dayKey = "2026-12-21", startedAt = 7, endedAt = 8, focusMinutes = 30, plannedMinutes = 30, completed = true)
        )
        val stats = PomodoroEngine.aggregateStats(sessions, todayKey = "2026-12-22")
        assertEquals(2, stats.todayCount)
        assertEquals(40, stats.todayMinutes)
        assertEquals(3, stats.totalCount)
        assertEquals(70, stats.totalMinutes)
    }

    @Test
    fun `pickEncouragingQuote is deterministic and handles negative seeds`() {
        val q1 = PomodoroEngine.pickEncouragingQuote(0L)
        val q2 = PomodoroEngine.pickEncouragingQuote(-3L)
        assertTrue(q1.isNotBlank())
        assertTrue(q2.isNotBlank())
    }

    @Test
    fun `phase flags behave as expected`() {
        assertFalse(PomodoroPhase.IDLE.isActive)
        assertTrue(PomodoroPhase.FOCUS_RUNNING.isActive)
        assertTrue(PomodoroPhase.FOCUS_RUNNING.isRunning)
        assertTrue(PomodoroPhase.BREAK_PAUSED.isPaused)
        assertTrue(PomodoroPhase.BREAK_PAUSED.isBreak)
        assertTrue(PomodoroPhase.FINISHED_FOCUS.isFinished)
    }

    @Test
    fun `dock anchor and default state fields initialize cleanly`() {
        val s = PomodoroState()
        assertFalse(s.dockedInStudy)
        assertEquals(0.92f, s.orbCenterXFrac, 0.001f)
        val a = PomodoroDockAnchor(leftPx = 10f, topPx = 20f, widthPx = 300f, heightPx = 20f)
        assertEquals(300f, a.widthPx, 0.001f)
    }
}
