package com.examhelper.shua.data.pomodoro

import com.examhelper.shua.data.db.PomodoroSession
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class PomodoroPhase {
    IDLE,
    FOCUS_RUNNING,
    FOCUS_PAUSED,
    BREAK_RUNNING,
    BREAK_PAUSED,
    FINISHED_FOCUS,
    FINISHED_BREAK;

    val isRunning: Boolean get() = this == FOCUS_RUNNING || this == BREAK_RUNNING
    val isPaused: Boolean get() = this == FOCUS_PAUSED || this == BREAK_PAUSED
    val isActive: Boolean get() = isRunning || isPaused
    val isFocus: Boolean get() = this == FOCUS_RUNNING || this == FOCUS_PAUSED || this == FINISHED_FOCUS
    val isBreak: Boolean get() = this == BREAK_RUNNING || this == BREAK_PAUSED || this == FINISHED_BREAK
    val isFinished: Boolean get() = this == FINISHED_FOCUS || this == FINISHED_BREAK
}

data class PomodoroStatsSummary(
    val todayCount: Int = 0,
    val todayMinutes: Int = 0,
    val totalCount: Int = 0,
    val totalMinutes: Int = 0
)

data class PomodoroDockAnchor(
    val leftPx: Float,
    val topPx: Float,
    val widthPx: Float,
    val heightPx: Float
)

data class PomodoroState(
    val phase: PomodoroPhase = PomodoroPhase.IDLE,
    val focusMinutes: Int = 25,
    val breakMinutes: Int = 5,
    val enhancedMode: Boolean = false,
    val whitelistPackages: Set<String> = emptySet(),
    val showBreakPrompt: Boolean = false,
    val totalDurationMs: Long = 25 * 60_000L,
    val remainingMs: Long = 25 * 60_000L,
    val endEpochMs: Long = 0L,
    val stats: PomodoroStatsSummary = PomodoroStatsSummary(),
    val finishedQuote: String = "",
    val showInAppPanel: Boolean = false,
    val accentColorArgb: Int = 0xFFD97757.toInt(),
    val dockedInStudy: Boolean = false,
    val dockAnchor: PomodoroDockAnchor? = null,
    val orbCenterXFrac: Float = 0.92f,
    val overlayRefreshTick: Int = 0
)

object PomodoroEngine {
    private val QUOTES = listOf(
        "稳扎稳打的每一分钟，都在替未来的自己铺路。",
        "刚刚这段专注，已经让你比昨天更靠近目标。",
        "不急不躁，把眼前的一题一道慢慢拿下。",
        "休息一下，让大脑把刚才的知识点好好沉淀。",
        "高质量的 25 分钟，胜过分心的两小时。",
        "节奏保持得很棒，继续按自己的步伐前进。",
        "每一次按时收心，都是自律的实打实得分。",
        "抬头松口气，喝口水，下一轮状态会更好。",
        "积跬步以至千里，今天的专注已为你记账。",
        "做得漂亮，这一轮专注圆满收官。"
    )

    fun formatCountdown(remainingMs: Long): String {
        val totalSec = ((remainingMs.coerceAtLeast(0L) + 999L) / 1000L)
        val min = totalSec / 60L
        val sec = totalSec % 60L
        return "%02d:%02d".format(min, sec)
    }

    fun progressRemaining(remainingMs: Long, totalMs: Long): Float {
        if (totalMs <= 0L) return 0f
        return (remainingMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
    }

    fun todayDayKey(nowMs: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMs))

    fun aggregateStats(
        sessions: List<PomodoroSession>,
        todayKey: String = todayDayKey()
    ): PomodoroStatsSummary {
        var todayCount = 0
        var todayMin = 0
        var totalCount = 0
        var totalMin = 0
        for (s in sessions) {
            if (!s.completed) continue
            totalCount += 1
            totalMin += s.focusMinutes.coerceAtLeast(0)
            if (s.dayKey == todayKey) {
                todayCount += 1
                todayMin += s.focusMinutes.coerceAtLeast(0)
            }
        }
        return PomodoroStatsSummary(
            todayCount = todayCount,
            todayMinutes = todayMin,
            totalCount = totalCount,
            totalMinutes = totalMin
        )
    }

    fun pickEncouragingQuote(seed: Long = System.currentTimeMillis()): String {
        val idx = ((seed % QUOTES.size) + QUOTES.size) % QUOTES.size
        return QUOTES[idx.toInt()]
    }

    /** 增强模式防切出白名单判定：自身、系统界面或用户白名单应用均不拉回 */
    fun shouldBypassEnhancedGuard(
        topPackage: String?,
        selfPackage: String,
        whitelist: Set<String>
    ): Boolean = topPackage == selfPackage ||
        topPackage == "com.android.systemui" ||
        (topPackage != null && topPackage in whitelist)

    /**
     * 结合上一次观测到的前台包名与本轮 UsageEvents 采样，解析当前前台包名。
     * 若近期窗口内没有新的 ACTIVITY_RESUMED 事件（例如用户一直停留在系统桌面或白名单应用），
     * 保留上一次观测值，避免因窗口过期变成 null 而误触发拉回。
     */
    fun resolveObservedForegroundPackage(
        previousPkg: String?,
        latestEventPkg: String?
    ): String? = latestEventPkg?.takeIf { it.isNotBlank() } ?: previousPkg

    /** 增强模式白名单候选应用筛选与排序：始终包含已选与系统桌面，搜索时全量检索系统应用 */
    fun filterAndSortWhitelistApps(
        apps: List<WhitelistAppEntry>,
        selected: Set<String>,
        query: String,
        showAllSystem: Boolean
    ): List<WhitelistAppEntry> {
        val q = query.trim().lowercase()
        val filtered = apps.filter { app ->
            val visible = q.isNotEmpty() ||
                showAllSystem ||
                app.packageName in selected ||
                app.isHomeLauncher ||
                app.hasLauncherEntry
            if (!visible) return@filter false
            if (q.isEmpty()) true
            else app.label.lowercase().contains(q) || app.packageName.lowercase().contains(q)
        }
        return filtered.sortedWith(
            compareByDescending<WhitelistAppEntry> { it.packageName in selected }
                .thenByDescending { it.isHomeLauncher }
                .thenByDescending { it.hasLauncherEntry && !it.isSystemApp }
                .thenByDescending { it.hasLauncherEntry }
                .thenBy { it.label.lowercase() }
        )
    }
}

data class WhitelistAppEntry(
    val packageName: String,
    val label: String,
    val isHomeLauncher: Boolean = false,
    val isSystemApp: Boolean = false,
    val hasLauncherEntry: Boolean = false
)
