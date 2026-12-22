package com.examhelper.shua.data.pomodoro

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import com.examhelper.shua.R

/**
 * 番茄钟通知栏管理：
 * - 使用系统原生 Chronometer 倒计时（零轮询刷新，仅在开始/暂停/继续/结束等状态跃迁时更新）。
 * - Android 16 (API 36+) 安全启用实况通知（Live Updates / requestPromotedOngoing）。
 */
object PomodoroNotification {
    const val CHANNEL_TIMER = "pomodoro_timer"
    const val CHANNEL_FINISH = "pomodoro_finish"
    const val NOTIFICATION_ID = 41001
    const val FINISH_NOTIFICATION_ID = 41002

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_TIMER) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_TIMER,
                    "番茄钟计时",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "显示番茄钟倒计时（由系统原生时钟驱动）"
                    setShowBadge(false)
                    enableVibration(false)
                    setSound(null, null)
                }
            )
        }
        if (nm.getNotificationChannel(CHANNEL_FINISH) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_FINISH,
                    "番茄钟结束提醒",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "专注或休息结束时提醒"
                }
            )
        }
    }

    fun buildOngoingNotification(context: Context, state: PomodoroState): Notification {
        ensureChannels(context)
        val openPending = PendingIntent.getActivity(
            context,
            0,
            PomodoroPermissionHelper.bringAppToFrontIntent(context),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = when (state.phase) {
            PomodoroPhase.FOCUS_RUNNING -> if (state.enhancedMode) "专注中（增强模式）" else "专注中"
            PomodoroPhase.FOCUS_PAUSED -> "专注已暂停"
            PomodoroPhase.BREAK_RUNNING -> "休息中"
            PomodoroPhase.BREAK_PAUSED -> "休息已暂停"
            PomodoroPhase.FINISHED_FOCUS -> "专注已完成"
            PomodoroPhase.FINISHED_BREAK -> "休息已结束"
            PomodoroPhase.IDLE -> "番茄钟"
        }

        val text = when {
            state.phase.isRunning -> "今日已完成 ${state.stats.todayCount} 次 · ${state.stats.todayMinutes} 分钟"
            state.phase.isPaused -> "剩余 ${PomodoroEngine.formatCountdown(state.remainingMs)}"
            state.phase.isFinished -> state.finishedQuote.ifBlank { "点击返回刷了个题" }
            else -> "准备开始专注"
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_TIMER)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openPending)
            .setOngoing(state.phase.isActive)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setColor(state.accentColorArgb)

        if (state.phase.isRunning && state.endEpochMs > 0L) {
            builder
                .setWhen(state.endEpochMs)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
        } else {
            builder
                .setShowWhen(false)
                .setUsesChronometer(false)
        }

        if (Build.VERSION.SDK_INT >= 36 && state.phase.isActive) {
            val extras = Bundle().apply {
                putBoolean("android.requestPromotedOngoing", true)
            }
            builder.addExtras(extras)
            // 安全反射调用 Android 16 setShortCriticalText（compileSdk 35 下零报错）
            runCatching {
                val shortLabel = if (state.phase.isFocus) "专注" else "休息"
                val m = NotificationCompat.Builder::class.java.getMethod(
                    "setShortCriticalText",
                    CharSequence::class.java
                )
                m.invoke(builder, shortLabel)
            }
        }

        return builder.build()
    }

    fun notifyOngoing(context: Context, state: PomodoroState) {
        if (!PomodoroPermissionHelper.hasNotificationPermission(context)) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildOngoingNotification(context, state))
    }

    fun notifyFinished(context: Context, wasFocus: Boolean, quote: String, minutes: Int) {
        if (!PomodoroPermissionHelper.hasNotificationPermission(context)) return
        ensureChannels(context)
        val openPending = PendingIntent.getActivity(
            context,
            1,
            PomodoroPermissionHelper.bringAppToFrontIntent(context),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title = if (wasFocus) "专注 $minutes 分钟已完成" else "休息结束，准备开始下一轮"
        val notification = NotificationCompat.Builder(context, CHANNEL_FINISH)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(quote)
            .setContentIntent(openPending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(FINISH_NOTIFICATION_ID, notification)
    }
}
