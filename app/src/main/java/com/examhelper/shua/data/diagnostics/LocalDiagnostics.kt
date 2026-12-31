package com.examhelper.shua.data.diagnostics

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.RequiresApi
import com.examhelper.shua.BuildConfig
import com.examhelper.shua.data.storage.AppStorage
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

object LocalDiagnostics {
    private const val DETAIL_DURATION_MS = 10 * 60 * 1000L
    private const val DETAIL_FLUSH_SECONDS = 2L
    private const val RETENTION_MS = 7 * 24 * 60 * 60 * 1000L
    private const val MAX_REPORT_BYTES = 48 * 1024
    private const val MAX_SYSTEM_EXITS = 8

    private val startedAtElapsed = SystemClock.elapsedRealtime()
    private val startedAtWall = System.currentTimeMillis()
    private val ring = DiagnosticRing(64)
    private val lastLayout = AtomicReference<DiagnosticLayout?>()
    private val executor = ScheduledThreadPoolExecutor(1) { task ->
        Thread(task, "local-diagnostics").apply { isDaemon = true }
    }.apply { removeOnCancelPolicy = true }
    private val dispatcher = executor.asCoroutineDispatcher()
    private val writingCrash = AtomicBoolean()

    private lateinit var app: Application
    private lateinit var crashFile: File
    private lateinit var pendingCrashFile: File
    private lateinit var detailFile: File
    private lateinit var pendingDetailFile: File
    private lateinit var clearMarker: File
    private var exits = emptyList<SystemExit>()

    @Volatile private var detail: DetailSession? = null
    private var periodicFlush: ScheduledFuture<*>? = null
    private val _recordingUntil = MutableStateFlow<Long?>(null)
    val recordingUntil = _recordingUntil.asStateFlow()

    private class DetailSession(val startWall: Long, val until: Long) {
        val ring = DiagnosticRing(256)
    }

    private data class SystemExit(val timestamp: Long, val reason: String)

    data class Reports(
        val crash: String?,
        val systemExits: String?,
        val detail: String?
    ) {
        val isEmpty get() = crash == null && systemExits == null && detail == null

        fun toExportText(): String = buildString {
            appendLine("刷了个题 · 诊断日志")
            listOf("异常报告" to crash, "系统退出记录" to systemExits, "详细记录" to detail)
                .forEach { (title, report) ->
                    if (report != null) {
                        appendLine()
                        appendLine("【$title】")
                        appendLine(report.trimEnd())
                    }
                }
        }
    }

    internal fun install(application: Application) {
        if (::app.isInitialized) return
        app = application
        crashFile = AppStorage.diagnosticCrashFile(application)
        pendingCrashFile = AppStorage.diagnosticPendingCrashFile(application)
        detailFile = AppStorage.diagnosticDetailFile(application)
        pendingDetailFile = AppStorage.diagnosticPendingDetailFile(application)
        clearMarker = AppStorage.diagnosticClearMarker(application)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                if (writingCrash.compareAndSet(false, true)) {
                    runCatching { saveCrash(thread, throwable) }
                }
            } finally {
                previous?.uncaughtException(thread, throwable)
            }
        }
        app.registerActivityLifecycleCallbacks(DiagnosticActivityCallbacks())
        record(DiagnosticEvent.APP_STARTED)
        executor.execute {
            runCatching { pruneExpiredFiles() }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                exits = runCatching { readSystemExits() }.getOrDefault(emptyList())
            }
        }
    }

    fun record(event: DiagnosticEvent) {
        val now = SystemClock.elapsedRealtime()
        val offset = now - startedAtElapsed
        ring.add(offset, event)
        detail?.takeIf { now < it.until }?.ring?.add(offset, event)
    }

    internal fun page(sample:OcrSample) {
        val now=SystemClock.elapsedRealtime()
        detail?.takeIf { now<it.until }?.ring?.add(now-startedAtElapsed,sample)
    }

    fun recordLayout(widthDp: Int, heightDp: Int, fontScale: Float) {
        val layout = DiagnosticLayout.from(widthDp, heightDp, fontScale) ?: return
        if (lastLayout.getAndSet(layout) == layout) return
        val now = SystemClock.elapsedRealtime()
        val offset = now - startedAtElapsed
        ring.add(offset, layout)
        detail?.takeIf { now < it.until }?.ring?.add(offset, layout)
    }

    suspend fun reports(): Reports = withContext(dispatcher) {
        if (!::crashFile.isInitialized) return@withContext Reports(null, null, null)
        pruneExpiredFiles()
        val exitsAfter = maxOf(System.currentTimeMillis() - RETENTION_MS, clearedAt())
        val exitText = exits.filter { it.timestamp > exitsAfter }
            .joinToString("\n") { "${Instant.ofEpochMilli(it.timestamp)} · ${it.reason}" }
            .ifEmpty { null }
        Reports(
            crash = readReport(crashFile),
            systemExits = exitText,
            detail = detail?.let { formatDetail(it, "记录中") } ?: readReport(detailFile)
        )
    }

    suspend fun startDetail() = withContext(dispatcher) {
        if (detail != null) return@withContext
        check(::detailFile.isInitialized)
        val now = SystemClock.elapsedRealtime()
        val session = DetailSession(System.currentTimeMillis(), now + DETAIL_DURATION_MS)
        lastLayout.get()?.let { session.ring.add(now - startedAtElapsed, it) }
        var lastSaved = session.ring.revision
        replaceReport(detailFile, pendingDetailFile, formatDetail(session, "最近一次保存"))
        detail = session
        _recordingUntil.value = session.until
        periodicFlush = executor.scheduleAtFixedRate({
            runCatching {
                val revision = session.ring.revision
                if (SystemClock.elapsedRealtime() >= session.until) {
                    finishDetail(session, "十分钟记录已结束")
                } else if (revision != lastSaved) {
                    replaceReport(detailFile, pendingDetailFile, formatDetail(session, "最近一次保存"))
                    lastSaved = revision
                }
            }
        }, DETAIL_FLUSH_SECONDS, DETAIL_FLUSH_SECONDS, TimeUnit.SECONDS)
    }

    suspend fun stopDetail() = withContext(dispatcher) {
        detail?.let { finishDetail(it, "手动结束") }
        Unit
    }

    suspend fun clear() = withContext(dispatcher) {
        check(::clearMarker.isInitialized)
        stopDetailCapture()
        ring.clear()
        lastLayout.set(null)
        val now = System.currentTimeMillis()
        writeReport(clearMarker, now.toString())
        listOf(crashFile, pendingCrashFile, detailFile, pendingDetailFile).forEach { file ->
            check(!file.exists() || file.delete())
        }
    }

    private fun saveCrash(thread: Thread, throwable: Throwable) {
        val report = buildString {
            appendLine(formatHeader(System.currentTimeMillis()))
            appendLine(if (thread === Looper.getMainLooper().thread) "线程：主线程" else "线程：后台线程")
            lastLayout.get()?.let { appendLine("界面尺寸：${it.format()}") }
            appendLine("异常堆栈")
            append(DiagnosticStack.format(throwable))
            appendLine()
            appendLine("最近事件（进程启动后的相对时间）")
            ring.snapshot().forEach { appendLine(it) }
        }
        // 崩溃线程不等待调度器或数据库。先写固定临时文件，避免部分写入覆盖旧报告。
        replaceReport(crashFile, pendingCrashFile, report)
    }

    private fun formatHeader(now: Long): String =
        "${Instant.ofEpochMilli(now)}\n刷了个题 v${BuildConfig.VERSION_NAME} " +
            "(${BuildConfig.VERSION_CODE}) · Android API ${Build.VERSION.SDK_INT}"

    private fun formatDetail(session: DetailSession, status: String): String = buildString {
        appendLine(formatHeader(session.startWall))
        appendLine(status)
        appendLine("事件（进程启动后的相对时间）")
        session.ring.snapshot().forEach { appendLine(it) }
    }

    private fun finishDetail(session: DetailSession, status: String) {
        stopDetailCapture()
        replaceReport(detailFile, pendingDetailFile, formatDetail(session, status))
    }

    private fun stopDetailCapture() {
        detail = null
        _recordingUntil.value = null
        periodicFlush?.cancel(false)
        periodicFlush = null
    }

    private fun replaceReport(file: File, temporary: File, report: String) {
        writeReport(temporary, report)
        Files.move(
            temporary.toPath(), file.toPath(),
            StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING
        )
    }

    private fun writeReport(file: File, report: String) {
        val bytes = report.toByteArray(Charsets.UTF_8)
        check(bytes.size <= MAX_REPORT_BYTES)
        file.parentFile?.mkdirs()
        file.writeBytes(bytes)
    }

    private fun readReport(file: File): String? =
        file.takeIf { it.isFile && it.length() in 1..MAX_REPORT_BYTES.toLong() }
            ?.readText(Charsets.UTF_8)

    private fun clearedAt(): Long = readReport(clearMarker)?.toLongOrNull() ?: 0

    private fun pruneExpiredFiles() {
        val oldest = System.currentTimeMillis() - RETENTION_MS
        listOf(crashFile, pendingCrashFile, detailFile, pendingDetailFile, clearMarker).forEach { file ->
            if (file.isFile && (file.lastModified() <= oldest || file.length() > MAX_REPORT_BYTES)) {
                file.delete()
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun readSystemExits(): List<SystemExit> {
        val manager = app.getSystemService(ActivityManager::class.java) ?: return emptyList()
        return manager.getHistoricalProcessExitReasons(app.packageName, 0, MAX_SYSTEM_EXITS)
            .filter { it.timestamp <= startedAtWall }
            .map { SystemExit(it.timestamp, exitReason(it.reason)) }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun exitReason(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_CRASH -> "应用异常退出"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "原生代码异常退出"
        ApplicationExitInfo.REASON_ANR -> "应用无响应（ANR）"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "内存不足"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "资源占用过高"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "用户请求结束"
        ApplicationExitInfo.REASON_USER_STOPPED -> "系统用户已停止"
        ApplicationExitInfo.REASON_SIGNALED -> "收到进程终止信号"
        ApplicationExitInfo.REASON_EXIT_SELF -> "应用自行结束"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "依赖进程已结束"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "进程初始化失败"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "应用权限变化"
        ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "应用已更新"
        ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE -> "应用状态变化"
        ApplicationExitInfo.REASON_FREEZER -> "系统冻结进程"
        else -> "其他或未知原因（$reason）"
    }

    private class DiagnosticActivityCallbacks : Application.ActivityLifecycleCallbacks {
        private var started = 0

        override fun onActivityStarted(activity: Activity) {
            if (started++ == 0) record(DiagnosticEvent.APP_FOREGROUND)
        }

        override fun onActivityStopped(activity: Activity) {
            if (--started == 0) record(DiagnosticEvent.APP_BACKGROUND)
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }
}
