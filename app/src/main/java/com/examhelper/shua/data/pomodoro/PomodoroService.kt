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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 番茄钟前台服务：
 * - 零轮询原生 Chronometer 常驻通知（仅在阶段状态变化时更新）；
 * - 有悬浮窗权限时渲染圆形悬浮球 / 配置卡 / 结束庆祝卡；
 * - 增强模式开启时监听 AppForegroundTracker 切出事件；若先切到桌面或白名单应用，
 *   保持低频后台看门狗监听，一旦再打开非白名单应用立即拉回并触发全屏拦截罩。
 */
class PomodoroService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var overlayManager: PomodoroOverlayManager
    private lateinit var controller: PomodoroController

    private var lastNotifiedPhase: PomodoroPhase? = null
    private var lastNotifiedEnhanced: Boolean? = null
    private var lastNotifiedSecond: Long = -1L
    private var lastPullBackAt = 0L
    private var lastObservedTopPkg: String? = null
    private var lastEventScanTs = 0L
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
                val inFg = controller.foregroundTracker.isForeground.value
                overlayManager.render(state, inFg)
                if (state.phase == PomodoroPhase.IDLE) {
                    guardJob?.cancel()
                    overlayManager.removeAll()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else if (state.phase != PomodoroPhase.FOCUS_RUNNING || !state.enhancedMode) {
                    guardJob?.cancel()
                    overlayManager.hideShield()
                } else if (!inFg && guardJob?.isActive != true) {
                    startEnhancedGuardWatchdog()
                }
            }
        }

        serviceScope.launch {
            controller.foregroundTracker.isForeground.collect { inFg ->
                overlayManager.render(controller.state.value, inFg)
                if (inFg) {
                    guardJob?.cancel()
                    lastObservedTopPkg = packageName
                    lastEventScanTs = System.currentTimeMillis()
                    overlayManager.hideShield()
                } else {
                    lastObservedTopPkg = null
                    lastEventScanTs = 0L
                    startEnhancedGuardWatchdog()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    private fun startEnhancedGuardWatchdog() {
        val state = controller.state.value
        if (!state.enhancedMode || state.phase != PomodoroPhase.FOCUS_RUNNING) return
        if (guardJob?.isActive == true) return
        guardJob = serviceScope.launch {
            // 首次切出略作缓冲，等待桌面/目标应用完成 ACTIVITY_RESUMED 上报
            delay(450L)
            while (isActive) {
                if (controller.foregroundTracker.isForeground.value) break
                val cur = controller.state.value
                if (!cur.enhancedMode || cur.phase != PomodoroPhase.FOCUS_RUNNING) {
                    overlayManager.hideShield()
                    break
                }
                if (!isScreenInteractive()) {
                    delay(1500L)
                    continue
                }

                val hasUsage = PomodoroPermissionHelper.hasUsageStatsPermission(this@PomodoroService)
                if (hasUsage) {
                    val topPkg = queryObservedForegroundPackage()
                    if (PomodoroEngine.shouldBypassEnhancedGuard(topPkg, packageName, cur.whitelistPackages)) {
                        overlayManager.hideShield()
                        // 停留在桌面或白名单应用期间持续低频监听，切换进非白名单应用即可立即捕获
                        delay(700L)
                        continue
                    }
                }

                // 拦截罩已在前台挡住非白名单应用时，不再反复弹 Toast / 抢焦点
                if (overlayManager.isShieldShowing()) {
                    delay(800L)
                    continue
                }

                val now = System.currentTimeMillis()
                if (now - lastPullBackAt >= 1500L) {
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
                    if (controller.foregroundTracker.isForeground.value) break
                    val latest = controller.state.value
                    if (latest.enhancedMode && latest.phase == PomodoroPhase.FOCUS_RUNNING) {
                        val stillBypassed = hasUsage && PomodoroEngine.shouldBypassEnhancedGuard(
                            queryObservedForegroundPackage(),
                            packageName,
                            latest.whitelistPackages
                        )
                        if (!stillBypassed) {
                            overlayManager.showShield(latest)
                        }
                    }
                }
                delay(700L)
            }
        }
    }

    private fun isScreenInteractive(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isInteractive
    }

    private fun queryObservedForegroundPackage(): String? {
        val now = System.currentTimeMillis()
        val windowStart = if (lastEventScanTs > 0L) {
            (lastEventScanTs - 1_000L).coerceAtLeast(now - 60_000L)
        } else {
            now - 30_000L
        }
        var latestEventPkg = scanLatestResumedPackage(windowStart, now)
        if (latestEventPkg == null && lastObservedTopPkg == null) {
            latestEventPkg = scanLatestResumedPackage(now - 300_000L, now)
        }
        lastEventScanTs = now
        val resolved = PomodoroEngine.resolveObservedForegroundPackage(lastObservedTopPkg, latestEventPkg)
        lastObservedTopPkg = resolved
        return resolved
    }

    private fun scanLatestResumedPackage(begin: Long, end: Long): String? {
        return runCatching {
            val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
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
