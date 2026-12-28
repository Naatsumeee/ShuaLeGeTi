package com.examhelper.shua.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.*
import androidx.compose.ui.unit.dp
import com.examhelper.shua.data.analytics.UsageTracker

@Composable
internal fun UsagePrivacy(first: Boolean = false, close: () -> Unit = {}) {
    val snapshot by UsageTracker.state.collectAsState()
    val error by UsageTracker.error.collectAsState()
    val state = snapshot ?: return
    if (first && state.choice != null) return
    var document by rememberSaveable { mutableStateOf<String?>(null) }
    var agreed by rememberSaveable { mutableStateOf(false) }
    document?.let {
        UsageDocument(it) { document = null }
        return
    }
    if (first) {
        AlertDialog(
            onDismissRequest = { UsageTracker.choose(false, false) },
            title = { Text("欢迎使用刷了个题") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("愿意分享部分使用数据和学习数据，帮助我们改进体验吗？数据收集承诺不包含题库、AI对话内容和API Key等隐私信息，可随时关闭。感谢您的支持！")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(agreed, { agreed = it }, Modifier.semantics {
                            contentDescription = "同意用户协议和隐私政策"
                        })
                        DocumentLinks("同意", "和") { document = it }
                    }
                    if (error.isNotEmpty()) Text(error)
                }
            },
            confirmButton = {
                Button(enabled = agreed, onClick = { UsageTracker.choose(true, details = true, performance = true) }) { Text("参与全部统计") }
            },
            dismissButton = {
                TextButton(onClick = { UsageTracker.choose(false, false) }) { Text("暂不参与") }
            }
        )
        return
    }
    var details by remember(state.details) { mutableStateOf(state.details) }
    var performance by remember(state.performance) { mutableStateOf(state.performance) }
    var deleting by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = close,
        title = { Text(if (deleting) "删除统计记录？" else "隐私与使用统计") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    deleting -> Text("停止统计，清空本机队列，并联网删除服务器上与本次安装关联的明细。已汇总的历史数字会保留。")
                    state.deleting -> Text("已停止统计。正在等待联网删除，完成前请保留应用数据。")
                    else -> {
                        DocumentLinks("", " · ") { document = it }
                        Text("基础统计包括随机安装标识、日期、版本、前台次数与时长、当天是否学习。关闭不影响使用。")
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Checkbox(details, { details = it })
                            Text("同时分享当天使用过的功能")
                        }
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Checkbox(performance, { performance = it })
                            Text("分享 OCR 导入性能统计")
                        }
                        Text("按区间汇总页数、耗时、引擎、路数、解析方式、是否提前完成分段、限速与任务结果。不含文件名或识别原文。")
                        if (state.id != null) TextButton(onClick = { deleting = true }) { Text("删除已关联的统计数据") }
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

@Composable
private fun DocumentLinks(prefix: String, separator: String, open: (String) -> Unit) {
    val style = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary))
    Text(buildAnnotatedString {
        append(prefix)
        listOf("用户协议", "隐私政策").forEachIndexed { index, name ->
            if (index > 0) append(separator)
            withLink(LinkAnnotation.Clickable(name, style) { open(name) }) { append("《$name》") }
        }
    }, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun UsageDocument(name: String, back: () -> Unit) {
    AlertDialog(
        onDismissRequest = back,
        title = { Text(name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (name == "用户协议") {
                    Text("刷了个题提供本地题库管理、文字识别、练习和学习统计。首次选择「参与全部统计」将授权基础统计、功能使用明细和 OCR 性能统计，具体范围见《隐私政策》。你可以不参与，全部功能照常可用。")
                    Text("请只导入和分享有权使用的内容。向第三方 AI 发送资料前，请确认有权提供这些内容，并移除不必要的个人信息。")
                    Text("AI 功能使用你配置的服务，费用及额度由服务商决定。边识别边解析会在识别结束前发送分段。取消、超时或补发时，服务商可能已计费。")
                    Text("文字识别和 AI 结果可能有误。请核对题干、选项和答案，尤其是数字、单位和否定词。重要资料请及时导出备份。")
                } else {
                    Text("本地数据", style = MaterialTheme.typography.titleSmall)
                    Text("题库、学习记录、笔记和模型配置保存在本机。拍照或选取文件用于导入，OCR 在本机运行。请妥善保管自行导出的文件。")
                    Text("联网功能", style = MaterialTheme.typography.titleSmall)
                    Text("使用 AI 时，应用会按功能将相关原文、题目、作答或对话发送给你配置的模型服务，并使用对应密钥鉴权。检查更新需要访问更新源。联网服务会接收到 IP 地址等连接信息。")
                    Text("可选使用统计", style = MaterialTheme.typography.titleSmall)
                    Text("选择参与后，应用按北京时间向 naatsumeee.top（Cloudflare）发送随机安装标识、日期、应用版本、前台次数与时长、当天是否学习，用于统计活跃和留存。统计不含题库内容、答案、文件名、图片、对话或密钥。")
                    Text("首次选择「参与全部统计」即同时开启基础统计、功能使用明细和 OCR 性能统计。选择「暂不参与」则全部关闭，不影响正常使用。可在设置中分别调整以下两项。功能统计记录当天用过的功能类别，如刷题、测试、导入和番茄钟。OCR 性能统计按类别汇总引擎、并发路数、页数与耗时区间、解析方式、是否提前完成分段、限速及任务结果。")
                    Text("保存与删除", style = MaterialTheme.typography.titleSmall)
                    Text("离线最多补报最近 7 天。服务器保留 45 天明细，连续 90 天未活跃后清理安装索引。汇总数字长期保留。")
                    Text("在「设置 → 关于 → 隐私与使用统计」可关闭统计并清空待发数据。本机保留随机标识，方便请求删除关联明细。删除需要联网，完成前请保留应用数据。服务器保留 8 天防重放标记。")
                }
                Text("有疑问可通过「设置 → 关于 → 反馈邮箱」联系开发者。")
            }
        },
        confirmButton = { TextButton(onClick = back) { Text("返回") } }
    )
}
