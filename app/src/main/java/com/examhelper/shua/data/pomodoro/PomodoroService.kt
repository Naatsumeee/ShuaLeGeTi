package com.examhelper.shua.data.pomodoro

import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.widget.Toast
import androidx.core.app.ServiceCompat
import com.examhelper.shua.ShuaApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 番茄钟前台服务：
 * - 零轮询原生 Chronometer 常驻通知（仅在阶段状态变化时更新）；
 * - 有悬浮窗权限时渲染圆形悬浮球 / 配置卡 / 结束庆祝卡；
 * - 增强模式开启时监听 AppForegroundTracker 切出事件，双保险拉回 + 全屏拦截罩。
 */
class PomodoroService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var overlayManager: PomodoroOverlayManager
    private lateinit var controller: PomodoroController

    private var lastNotifiedPhase: PomodoroPhase? = null
    private var lastNotifiedEnhanced: Boolean? = null
    private var lastNotifiedSecond: Long = -1L
    private var lastPullBackAt = 0L
    private var guardJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        controller = (application as ShuaApp).container.pomodoroController
        overlayManager = PomodoroOverlayManager(this, controller)

        val notification = PomodoroNotification.buildOngoingNotification(this, controller.state.value)
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        runCatching {
            ServiceCompat.startForeground(this, PomodoroNotification.NOTIFICATION_ID, notification, fgsType)
        }
        lastNotifiedPhase = controller.state.value.phase
        lastNotifiedEnhanced = controller.state.value.enhancedMode
        lastNotifiedSecond = ((controller.state.value.remainingMs.coerceAtLeast(0L) + 999L) / 1000L)

        serviceScope.launch {
            controller.state.collect { state ->
                val curSec = ((state.remainingMs.coerceAtLeast(0L) + 999L) / 1000L)
                val stateChanged = state.phase != lastNotifiedPhase || state.enhancedMode != lastNotifiedEnhanced
                val islandTickChanged = Build.VERSION.SDK_INT >= 36 && state.phase.isRunning && curSec != lastNotifiedSecond
                if (stateChanged || islandTickChanged) {
                    lastNotifiedPhase = state.phase
                    lastNotifiedEnhanced = state.enhancedMode
                    lastNotifiedSecond = curSec
                    if (state.phase != PomodoroPhase.IDLE) {
                        PomodoroNotification.notifyOngoing(this@PomodoroService, state)
                    }
                }
                overlayManager.render(state, controller.foregroundTracker.isForeground.value)
                if (state.phase == PomodoroPhase.IDLE) {
                    overlayManager.removeAll()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else if (state.phase != PomodoroPhase.FOCUS_RUNNING || !state.enhancedMode) {
                    overlayManager.hideShield()
                }
            }
        }

        serviceScope.launch {
            controller.foregroundTracker.isForeground.collect { inFg ->
                overlayManager.render(controller.state.value, inFg)
                if (inFg) {
                    guardJob?.cancel()
                    overlayManager.hideShield()
                } else {
                    scheduleEnhancedGuard()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    private fun scheduleEnhancedGuard() {
        val state = controller.state.value
        if (!state.enhancedMode || state.phase != PomodoroPhase.FOCUS_RUNNING) return
        guardJob?.cancel()
        guardJob = serviceScope.launch {
            delay(450L)
            if (controller.foregroundTracker.isForeground.value) return@launch
            val cur = controller.state.value
            if (!cur.enhancedMode || cur.phase != PomodoroPhase.FOCUS_RUNNING) return@launch
            if (!isScreenInteractive()) return@launch
            if (PomodoroPermissionHelper.hasUsageStatsPermission(this@PomodoroService)) {
                val topPkg = queryRecentForegroundPackage()
                if (PomodoroEngine.shouldBypassEnhancedGuard(topPkg, packageName, cur.whitelistPackages)) {
                    return@launch
                }
            }
            val now = System.currentTimeMillis()
            if (now - lastPullBackAt < 1500L) return@launch
            lastPullBackAt = now

            Toast.makeText(
                this@PomodoroService,
                "专注模式已开启，已为你切回刷了个题",
                Toast.LENGTH_SHORT
            ).show()
            runCatching {
                startActivity(PomodoroPermissionHelper.bringAppToFrontIntent(this@PomodoroService))
            }
            delay(600L)
            if (!controller.foregroundTracker.isForeground.value) {
                val latest = controller.state.value
                if (latest.enhancedMode && latest.phase == PomodoroPhase.FOCUS_RUNNING) {
                    if (PomodoroPermissionHelper.hasUsageStatsPermission(this@PomodoroService)) {
                        val topPkg2 = queryRecentForegroundPackage()
                        if (PomodoroEngine.shouldBypassEnhancedGuard(topPkg2, packageName, latest.whitelistPackages)) {
                            return@launch
                        }
                    }
                    overlayManager.showShield(latest)
                }
            }
        }
    }

    private fun isScreenInteractive(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isInteractive
    }

    private fun queryRecentForegroundPackage(): String? {
        return runCatching {
            val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val end = System.currentTimeMillis()
            val begin = end - 10_000L
            val events = usm.queryEvents(begin, end) ?: return@runCatching null
            val ev = UsageEvents.Event()
            var latestPkg: String? = null
            var latestTs = 0L
            while (events.hasNextEvent()) {
                events.getNextEvent(ev)
                if (ev.eventType == UsageEvents.Event.ACTIVITY_RESUMED && ev.timeStamp >= latestTs) {
                    latestTs = ev.timeStamp
                    latestPkg = ev.packageName
                }
            }
            latestPkg
        }.getOrNull()
    }

    override fun onDestroy() {
        guardJob?.cancel()
        overlayManager.removeAll()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
