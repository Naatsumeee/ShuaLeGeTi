package com.examhelper.shua.data.pomodoro

import android.app.Activity
import android.app.Application
import android.os.Bundle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.atomic.AtomicInteger

/**
 * 追踪当前应用是否处于前台（Activity started 计数 > 0）。
 * 增强模式下用于零轮询、低功耗感知用户是否切出「刷了个题」。
 */
class AppForegroundTracker : Application.ActivityLifecycleCallbacks {
    private val startedCount = AtomicInteger(0)
    private val _isForeground = MutableStateFlow(true)
    val isForeground: StateFlow<Boolean> = _isForeground

    override fun onActivityStarted(activity: Activity) {
        if (startedCount.incrementAndGet() > 0) {
            _isForeground.value = true
        }
    }

    override fun onActivityStopped(activity: Activity) {
        if (startedCount.decrementAndGet() <= 0) {
            startedCount.set(0)
            _isForeground.value = false
        }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) {
        _isForeground.value = true
    }
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
