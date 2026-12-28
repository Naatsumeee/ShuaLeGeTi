package com.examhelper.shua.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.examhelper.shua.data.analytics.UsageTracker

@Composable
internal fun UsagePrivacy(first: Boolean = false, close: () -> Unit = {}) {
    val snapshot by UsageTracker.state.collectAsState()
    val error by UsageTracker.error.collectAsState()
    val state = snapshot ?: return
    if (first && state.choice != null) return
    var details by remember(state.details) { mutableStateOf(state.details) }
    var performance by remember(state.performance) { mutableStateOf(state.performance) }
    var deleting by remember { mutableStateOf(false) }
    fun dismiss() {
        if (first) UsageTracker.choose(false, false)
        close()
    }
    AlertDialog(onDismissRequest = ::dismiss,
        title = { Text(if (deleting) "删除统计记录？" else if (first) "帮助改进刷了个题" else "隐私与使用统计") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    deleting -> Text("停止统计，清空本机队列，并联网删除服务器上与本次安装关联的明细。已汇总的历史数字会保留。")
                    state.deleting -> Text("已停止统计。正在等待联网删除，完成前请保留应用数据。")
                    else -> {
                        Text("自愿参与，随时可在设置中关闭。选择不参与也能使用全部功能。")
                        Text("允许后，每天向 naatsumeee.top（Cloudflare）发送随机安装标识、北京时间日期、应用版本、前台次数与时长、当天是否学习。用于了解活跃与留存。")
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Checkbox(details, { details = it })
                            Text("同时分享当天使用过的功能")
                        }
                        Text("功能包括刷题模式、测试、错题本、导入、笔记、知识库、导出、AI 生成和番茄钟。不会上传题库、答案、图片、对话或密钥。")
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Checkbox(performance, { performance = it })
                            Text("分享 OCR 导入性能统计")
                        }
                        Text("按区间汇总页数、耗时、引擎、路数、解析方式、是否提前完成分段、限速与任务结果。不含文件名或识别原文。")
                        Text("离线最多补报 7 天。服务器按随机标识关联每日记录，明细保留 45 天，连续 90 天未使用后清理安装索引。关闭后清空待发数据，保留本机标识供删除。")
                        if (!first && state.id != null) TextButton(onClick = { deleting = true }) { Text("删除已关联的统计数据") }
                    }
                }
                if (error.isNotEmpty()) Text(error)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (!state.deleting) UsageTracker.choose(!deleting, details, deleting, performance)
                close()
            }) { Text(when { state.deleting -> "知道了"; deleting -> "确认删除"; state.choice == true -> "保存"; else -> "允许统计" }) }
        },
        dismissButton = {
            if (!state.deleting) TextButton(onClick = {
                if (deleting) deleting = false
                else { UsageTracker.choose(false, false); close() }
            }) { Text(if (deleting) "返回" else if (state.choice == true) "关闭统计" else "不参与") }
        })
}