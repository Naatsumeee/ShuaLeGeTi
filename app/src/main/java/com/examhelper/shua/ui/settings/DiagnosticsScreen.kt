package com.examhelper.shua.ui.settings

import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.examhelper.shua.data.diagnostics.LocalDiagnostics
import com.examhelper.shua.ui.theme.CompactTopBar
import com.examhelper.shua.ui.theme.PaperCard
import com.examhelper.shua.ui.theme.safeBottomPadding
import com.examhelper.shua.ui.theme.safeTopPadding
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DiagnosticsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val recordingUntil by LocalDiagnostics.recordingUntil.collectAsState()
    var remainingSeconds by remember { mutableIntStateOf(0) }
    var reports by remember { mutableStateOf<LocalDiagnostics.Reports?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var status by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    fun perform(failure: String, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        status = null
        scope.launch {
            try {
                action()
                reports = LocalDiagnostics.reports()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                status = failure
            } finally {
                busy = false
            }
        }
    }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) perform("导出失败，请重新选择可写入的位置。") {
            val snapshot = LocalDiagnostics.reports()
            check(!snapshot.isEmpty)
            withContext(Dispatchers.IO) {
                val stream = context.contentResolver.openOutputStream(uri, "wt")
                checkNotNull(stream).bufferedWriter(Charsets.UTF_8).use { it.write(snapshot.toExportText()) }
            }
            status = "诊断报告已导出"
        }
    }

    LaunchedEffect(recordingUntil, refresh) {
        try {
            reports = LocalDiagnostics.reports()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            status = "读取诊断记录失败"
        }
    }

    LaunchedEffect(recordingUntil) {
        val until = recordingUntil ?: return@LaunchedEffect
        do {
            remainingSeconds = ((until - SystemClock.elapsedRealtime()).coerceAtLeast(0) + 999L)
                .div(1000L).toInt()
            if (remainingSeconds > 0) delay(1_000)
        } while (remainingSeconds > 0)
    }

    Column(Modifier.fillMaxSize().safeTopPadding(8.dp).safeBottomPadding(8.dp)) {
        CompactTopBar(title = "诊断日志", onBack = onBack)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                DiagnosticCard("详细记录") {
                    Text(
                        "平时只在内存保留最近事件，应用异常退出时会尝试保存。开始详细记录后，" +
                            "可在十分钟内复现问题，时间到会自动结束。",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "记录包含操作类型、界面尺寸和脱敏堆栈。文件只保存在本机，保留七天。",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (recordingUntil == null) {
                        Button(
                            onClick = { perform("无法开始详细记录") { LocalDiagnostics.startDetail() } },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("开始十分钟记录") }
                    } else {
                        Text(
                            "记录中 · 剩余 ${remainingSeconds / 60} 分 ${remainingSeconds % 60} 秒",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        OutlinedButton(
                            onClick = { perform("无法保存详细记录") { LocalDiagnostics.stopDetail() } },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("结束并保存") }
                    }
                }
            }
            item {
                DiagnosticCard("报告管理") {
                    OutlinedButton(
                        onClick = { refresh++ },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("刷新预览") }
                    OutlinedButton(
                        onClick = { export.launch("刷了个题-诊断日志.txt") },
                        enabled = !busy && reports?.isEmpty == false,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("导出诊断报告") }
                    TextButton(
                        onClick = { confirmClear = true },
                        enabled = !busy && reports != null,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("清除本机记录") }
                    status?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                }
            }
            item {
                DiagnosticReportCard("最近一次异常报告", reports?.crash, "暂无异常报告")
            }
            item {
                val empty = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    "暂无可用的系统退出记录"
                } else {
                    "需要 Android 11 或更新版本"
                }
                DiagnosticReportCard("系统退出记录", reports?.systemExits, empty)
            }
            item {
                DiagnosticReportCard("详细记录预览", reports?.detail, "暂无详细记录")
            }
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清除本机记录？") },
            text = { Text("当前详细记录将结束，已有的诊断报告与退出记录将从本页清除。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    perform("未能清除全部诊断记录") {
                        LocalDiagnostics.clear()
                        status = "本机诊断记录已清除"
                    }
                }) { Text("清除") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("取消") } }
        )
    }
}

@Composable
private fun DiagnosticCard(title: String, content: @Composable () -> Unit) {
    PaperCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun DiagnosticReportCard(title: String, report: String?, empty: String) {
    DiagnosticCard(title) {
        if (report == null) {
            Text(empty, style = MaterialTheme.typography.bodyMedium)
        } else {
            SelectionContainer {
                Text(report.trimEnd(), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            }
        }
    }
}
