package com.examhelper.shua.data.pomodoro

import android.app.Application
import android.content.Intent
import androidx.core.content.ContextCompat
import com.examhelper.shua.data.db.PomodoroDao
import com.examhelper.shua.data.db.PomodoroSession
import com.examhelper.shua.data.settings.SettingsStore
import com.examhelper.shua.ui.sound.Haptics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 番茄钟全局控制器：管理计时状态机、落库统计、配置持久化与前台服务启停。
 */
class PomodoroController(
    private val app: Application,
    private val pomodoroDao: PomodoroDao,
    private val settingsStore: SettingsStore,
    val foregroundTracker: AppForegroundTracker
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(PomodoroState())
    val state: StateFlow<PomodoroState> = _state

    private var timerJob: Job? = null
    private var currentSessionStartedAt: Long = 0L

    init {
        scope.launch {
            runCatching {
                val s = settingsStore.settings.first()
                _state.value = _state.value.copy(
                    focusMinutes = s.pomodoroFocusMinutes,
                    breakMinutes = s.pomodoroBreakMinutes,
                    enhancedMode = s.pomodoroEnhancedMode,
                    whitelistPackages = s.pomodoroWhitelistPackages,
                    totalDurationMs = s.pomodoroFocusMinutes * 60_000L,
                    remainingMs = s.pomodoroFocusMinutes * 60_000L
                )
            }
        }
        scope.launch {
            pomodoroDao.observeAll().collect { sessions ->
                val summary = PomodoroEngine.aggregateStats(sessions)
                _state.value = _state.value.copy(stats = summary)
            }
        }
    }

    fun openPanel() {
        _state.value = _state.value.copy(showInAppPanel = true)
    }

    fun closePanel() {
        _state.value = _state.value.copy(showInAppPanel = false)
    }

    fun updateAccentColor(argb: Int) {
        if (_state.value.accentColorArgb != argb) {
            _state.value = _state.value.copy(accentColorArgb = argb)
        }
    }

    fun setStudyDocked(docked: Boolean) {
        if (_state.value.dockedInStudy != docked) {
            _state.value = _state.value.copy(dockedInStudy = docked)
        }
    }

    fun updateStudyDockAnchor(anchor: PomodoroDockAnchor) {
        val cur = _state.value.dockAnchor
        if (cur == null ||
            kotlin.math.abs(cur.leftPx - anchor.leftPx) > 1f ||
            kotlin.math.abs(cur.topPx - anchor.topPx) > 1f ||
            kotlin.math.abs(cur.widthPx - anchor.widthPx) > 1f ||
            kotlin.math.abs(cur.heightPx - anchor.heightPx) > 1f
        ) {
            _state.value = _state.value.copy(dockAnchor = anchor)
        }
    }

    fun updateOrbCenterXFrac(frac: Float) {
        val clamped = frac.coerceIn(0f, 1f)
        if (kotlin.math.abs(_state.value.orbCenterXFrac - clamped) > 0.01f) {
            _state.value = _state.value.copy(orbCenterXFrac = clamped)
        }
    }

    fun requestOverlayRefresh() {
        _state.value = _state.value.copy(overlayRefreshTick = _state.value.overlayRefreshTick + 1)
    }

    fun updateConfig(
        focusMinutes: Int = _state.value.focusMinutes,
        breakMinutes: Int = _state.value.breakMinutes,
        enhancedMode: Boolean = _state.value.enhancedMode
    ) {
        val f = focusMinutes.coerceIn(5, 90)
        val b = breakMinutes.coerceIn(1, 30)
        val cur = _state.value
        val nextTotal = if (cur.phase == PomodoroPhase.IDLE) f * 60_000L else cur.totalDurationMs
        val nextRem = if (cur.phase == PomodoroPhase.IDLE) f * 60_000L else cur.remainingMs
        _state.value = cur.copy(
            focusMinutes = f,
            breakMinutes = b,
            enhancedMode = enhancedMode,
            totalDurationMs = nextTotal,
            remainingMs = nextRem
        )
        scope.launch(Dispatchers.IO) {
            runCatching { settingsStore.setPomodoroConfig(f, b, enhancedMode) }
        }
    }

    fun updateWhitelist(packages: Set<String>) {
        _state.value = _state.value.copy(whitelistPackages = packages)
        scope.launch(Dispatchers.IO) {
            runCatching { settingsStore.setPomodoroWhitelistPackages(packages) }
        }
    }

    fun startFocus() {
        com.examhelper.shua.data.analytics.UsageTracker.feature("focus")
        val cur = _state.value
        val totalMs = cur.focusMinutes * 60_000L
        val now = System.currentTimeMillis()
        currentSessionStartedAt = now
        _state.value = cur.copy(
            phase = PomodoroPhase.FOCUS_RUNNING,
            totalDurationMs = totalMs,
            remainingMs = totalMs,
            endEpochMs = now + totalMs,
            finishedQuote = "",
            showBreakPrompt = false,
            showInAppPanel = false
        )
        Haptics.tap()
        com.examhelper.shua.ui.sound.SoundFx.playPomodoro(com.examhelper.shua.ui.sound.SoundEvent.POMODORO_START)
        startTicker()
        ensureServiceRunning()
    }

    fun startBreak() {
        val cur = _state.value
        val totalMs = cur.breakMinutes * 60_000L
        val now = System.currentTimeMillis()
        currentSessionStartedAt = now
        _state.value = cur.copy(
            phase = PomodoroPhase.BREAK_RUNNING,
            totalDurationMs = totalMs,
            remainingMs = totalMs,
            endEpochMs = now + totalMs,
            finishedQuote = "",
            showBreakPrompt = false,
            showInAppPanel = false
        )
        Haptics.tap()
        startTicker()
        ensureServiceRunning()
    }

    fun dismissBreakPrompt() {
        if (_state.value.showBreakPrompt) {
            _state.value = _state.value.copy(showBreakPrompt = false)
        }
    }

    fun skipBreak() {
        timerJob?.cancel()
        val cur = _state.value
        val totalMs = cur.focusMinutes * 60_000L
        _state.value = cur.copy(
            phase = PomodoroPhase.IDLE,
            totalDurationMs = totalMs,
            remainingMs = totalMs,
            endEpochMs = 0L,
            finishedQuote = "",
            showBreakPrompt = false,
            showInAppPanel = false
        )
        Haptics.tick()
        stopService()
    }

    fun togglePause() {
        val cur = _state.value
        val now = System.currentTimeMillis()
        when (cur.phase) {
            PomodoroPhase.FOCUS_RUNNING -> {
                timerJob?.cancel()
                val rem = (cur.endEpochMs - now).coerceAtLeast(1_000L)
                _state.value = cur.copy(
                    phase = PomodoroPhase.FOCUS_PAUSED,
                    remainingMs = rem,
                    endEpochMs = 0L
                )
            }
            PomodoroPhase.BREAK_RUNNING -> {
                timerJob?.cancel()
                val rem = (cur.endEpochMs - now).coerceAtLeast(1_000L)
                _state.value = cur.copy(
                    phase = PomodoroPhase.BREAK_PAUSED,
                    remainingMs = rem,
                    endEpochMs = 0L
                )
            }
            PomodoroPhase.FOCUS_PAUSED -> {
                _state.value = cur.copy(
                    phase = PomodoroPhase.FOCUS_RUNNING,
                    endEpochMs = now + cur.remainingMs
                )
                startTicker()
            }
            PomodoroPhase.BREAK_PAUSED -> {
                _state.value = cur.copy(
                    phase = PomodoroPhase.BREAK_RUNNING,
                    endEpochMs = now + cur.remainingMs
                )
                startTicker()
            }
            else -> Unit
        }
        Haptics.tick()
    }

    fun forceStop() {
        timerJob?.cancel()
        val cur = _state.value
        val totalMs = cur.focusMinutes * 60_000L
        _state.value = cur.copy(
            phase = PomodoroPhase.IDLE,
            totalDurationMs = totalMs,
            remainingMs = totalMs,
            endEpochMs = 0L,
            finishedQuote = "",
            showBreakPrompt = false,
            showInAppPanel = false
        )
        Haptics.ng()
        stopService()
    }

    fun dismissFinished() {
        val cur = _state.value
        if (!cur.phase.isFinished) return
        val totalMs = cur.focusMinutes * 60_000L
        _state.value = cur.copy(
            phase = PomodoroPhase.IDLE,
            totalDurationMs = totalMs,
            remainingMs = totalMs,
            endEpochMs = 0L,
            finishedQuote = "",
            showInAppPanel = false
        )
        stopService()
    }

    private fun startTicker() {
        timerJob?.cancel()
        timerJob = scope.launch {
            while (true) {
                val cur = _state.value
                if (!cur.phase.isRunning) break
                val rem = cur.endEpochMs - System.currentTimeMillis()
                if (rem <= 0L) {
                    onPhaseFinished(cur)
                    break
                }
                _state.value = cur.copy(remainingMs = rem)
                delay(500L)
            }
        }
    }

    private fun onPhaseFinished(cur: PomodoroState) {
        val now = System.currentTimeMillis()
        val quote = PomodoroEngine.pickEncouragingQuote(now)
        val wasFocus = cur.phase == PomodoroPhase.FOCUS_RUNNING
        Haptics.done()
        if (wasFocus) {
            com.examhelper.shua.ui.sound.SoundFx.playPomodoro(com.examhelper.shua.ui.sound.SoundEvent.POMODORO_FOCUS_END)
            val started = if (currentSessionStartedAt > 0L) currentSessionStartedAt else (now - cur.focusMinutes * 60_000L)
            scope.launch(Dispatchers.IO) {
                runCatching {
                    pomodoroDao.insert(
                        PomodoroSession(
                            dayKey = PomodoroEngine.todayDayKey(now),
                            startedAt = started,
                            endedAt = now,
                            focusMinutes = cur.focusMinutes,
                            plannedMinutes = cur.focusMinutes,
                            completed = true,
                            enhancedMode = cur.enhancedMode
                        )
                    )
                }
            }
            PomodoroNotification.notifyFinished(app, true, quote, cur.focusMinutes)
            // 专注结束后直接进入强制休息并弹出大号提示框
            val breakMs = cur.breakMinutes * 60_000L
            currentSessionStartedAt = now
            _state.value = cur.copy(
                phase = PomodoroPhase.BREAK_RUNNING,
                totalDurationMs = breakMs,
                remainingMs = breakMs,
                endEpochMs = now + breakMs,
                finishedQuote = quote,
                showBreakPrompt = true,
                showInAppPanel = false
            )
            startTicker()
        } else {
            com.examhelper.shua.ui.sound.SoundFx.playPomodoro(com.examhelper.shua.ui.sound.SoundEvent.POMODORO_BREAK_END)
            _state.value = cur.copy(
                phase = PomodoroPhase.FINISHED_BREAK,
                remainingMs = 0L,
                endEpochMs = 0L,
                finishedQuote = quote,
                showBreakPrompt = false
            )
            PomodoroNotification.notifyFinished(app, false, quote, cur.focusMinutes)
        }
    }

    private fun ensureServiceRunning() {
        runCatching {
            val intent = Intent(app, PomodoroService::class.java)
            ContextCompat.startForegroundService(app, intent)
        }
    }

    private fun stopService() {
        runCatching {
            app.stopService(Intent(app, PomodoroService::class.java))
        }
    }
}
