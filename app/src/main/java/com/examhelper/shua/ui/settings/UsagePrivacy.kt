package com.examhelper.shua.ui.settings

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.ui.window.DialogProperties
import com.examhelper.shua.ShuaApp
import com.examhelper.shua.data.analytics.*
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private const val AGE = "我确认已年满14周岁，同意"
private const val TRANSFER = "个人信息出境说明"

@Composable
internal fun AgreementDialog(activity: Activity, store: AgreementStore) {
    var document by rememberSaveable { mutableStateOf<String?>(null) }
    var agreed by remember(Agreements.TERMS, Agreements.PRIVACY) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val old = store.record.value
    val existing = old != null || ShuaApp.instance.existingInstall
    val repo = ShuaApp.instance.container.localDataRepo
    val export = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) scope.launch {
            busy = true
            runCatching { repo.exportShuaPackage(activity, uri) }
                .onSuccess { Toast.makeText(activity, "学习数据已导出", Toast.LENGTH_LONG).show() }
                .onFailure { error = "导出失败，请检查存储空间和文件权限后重试" }
            busy = false
        }
    }
    document?.let { UsageDocument(it) { document = null }; return }
    AlertDialog(
        properties = DialogProperties(dismissOnClickOutside = false),
        onDismissRequest = { if (!busy) activity.finishAndRemoveTask() },
        title = { Text(if (existing) "用户协议与隐私政策更新" else "欢迎使用刷了个题") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (existing) {
                    Text("请单独确认使用规则与年龄声明。原有题库和学习记录会保留，退出前也可仅导出备份。")
                    if (old != null) Text("用户协议 " + old.termsVersion + " → " + Agreements.TERMS +
                        "，隐私政策 " + old.privacyVersion + " → " + Agreements.PRIVACY)
                }
                Section("版权与使用规范", "请在合法授权范围内使用题库资料，尊重他人知识产权和隐私。")
                Section("数据与隐私", "题库和学习记录主要保存在本机，OCR 在设备上完成。请妥善保管备份及 API Key。确认后可联网检查更新、查询模型余额和恢复任务。此处不授权使用统计。")
                Section("AI 服务", "使用 AI 会向您配置的服务商发送相关内容，可能产生费用。请核对识别结果和答案。")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(agreed, { agreed = it }, enabled = !busy, modifier = Modifier.semantics {
                        contentDescription = AGE + "《用户协议》并已阅读《隐私政策》"
                    })
                    DocumentLinks(AGE, "并已阅读") { document = it }
                }
                if (existing) {
                    TextButton({ export.launch(repo.suggestedFileName()) }, enabled = !busy) { Text("仅导出已有学习数据") }
                    Text("备份可能含笔记和对话，请选择安全的保存位置。", style = MaterialTheme.typography.bodySmall)
                }
                TextButton({ document = TRANSFER }) { Text("《$TRANSFER》") }
                if (busy) LinearProgressIndicator()
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            Button({
                busy = true
                scope.launch {
                    runCatching { store.accept(agreed) }.onFailure {
                        error = "未能保存协议记录，请检查存储空间后重试"
                        busy = false
                    }
                }
            }, enabled = agreed && !busy) { Text("同意并继续") }
        },
        dismissButton = { TextButton({ activity.finishAndRemoveTask() }, enabled = !busy) { Text("不同意并退出") } }
    )
}

private fun stamp(time: Long) = DateFormat.getDateTimeInstance().format(Date(time))

@Composable
internal fun UsagePrivacy(first: Boolean = false, close: () -> Unit = {}) {
    val tracker = UsageTracker
    val policy = tracker.policy
    val snapshot by tracker.state.collectAsState()
    val error by tracker.error.collectAsState()
    val state = snapshot ?: UsageState()
    if (first && (!policy.available || snapshot == null || state.choice != null)) return
    var document by rememberSaveable { mutableStateOf<String?>(null) }
    var joining by rememberSaveable { mutableStateOf(first) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var showRecord by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var opted by remember { mutableStateOf(false) }
    var transfer by remember { mutableStateOf(false) }
    var details by remember(state.details) { mutableStateOf(state.details) }
    var performance by remember(state.performance) { mutableStateOf(state.performance) }
    val scope = rememberCoroutineScope()
    val active = policy.permits(state, ShuaApp.instance.agreements.valid)
    val transferOnly = policy.accepts(state.permission) && !policy.transferValid(state.permission)
    val participate = opted || transferOnly
    val canJoin = policy.available && snapshot != null && !state.deleting && !active
    fun choose(allow: Boolean, delete: Boolean = false) {
        if (busy || (allow && !active && (!canJoin || !participate || (policy.overseas && !transfer)))) return
        busy = true
        scope.launch {
            val saved = tracker.choose(allow,
                if (!joining) details else !transferOnly || state.permission?.shareDetails == true, delete,
                if (!joining) performance else !transferOnly || state.permission?.sharePerformance == true, transfer)
            busy = false
            if (saved) { joining = false; close() }
        }
    }
    document?.let { UsageDocument(it) { document = null }; return }
    val heading = when {
        deleting -> "删除统计记录？"
        joining -> "使用体验改进计划"
        else -> "隐私与使用统计"
    }
    AlertDialog(
        onDismissRequest = { if (!busy) { if (first) choose(false) else close() } },
        title = { Text(heading) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    deleting -> Text("停止统计，清空待发数据，并向原服务联网提交本次安装的删除凭据。删除完成前请勿卸载或清除应用数据。")
                    joining && canJoin -> {
                        Text(policy.introduction)
                        Text(policy.summary)
                        Text(policy.boundary)
                        if (state.id != null) Text("本机有历史关联记录。不再参与将请求删除，联网完成前请保留应用数据。")
                        TextButton({ document = "隐私政策" }) { Text("查看隐私政策") }
                        if (transferOnly) Text("接收方或出境范围有变化，重新确认前统计暂停。")
                        else CheckLine(policy.declaration, opted) {
                            opted = it
                            if (!it) transfer = false
                        }
                        if (policy.overseas && participate) {
                            Section("境外数据处理", "仅涉及上述统计。拒绝将关闭统计，不影响正常使用。")
                            policy.notice?.sections?.forEach { (key, value) -> Section(key, value) }
                            TextButton({ document = TRANSFER }) { Text("《$TRANSFER》") }
                            CheckLine(requireNotNull(policy.notice).declaration, transfer) { transfer = it }
                        }
                    }
                    else -> {
                        DocumentLinks("", " · ") { document = it }
                        TextButton({ document = TRANSFER }) { Text("《$TRANSFER》") }
                        TextButton({ showRecord = !showRecord }) { Text(if (showRecord) "收起确认记录" else "协议确认记录") }
                        if (showRecord) ConsentRecord(state, active)
                        if (!policy.available) Text("使用体验改进计划暂未启用。不会采集或上传使用统计。")
                        if (state.deleting) Text("已停止统计，等待联网删除。完成前请保留应用数据。")
                        if (active || state.deleting) {
                            val sending by tracker.syncing.collectAsState()
                            val pending = state.deleting || state.pending(System.currentTimeMillis()).isNotEmpty()
                            val status = when {
                                sending -> if (state.deleting) "正在删除" else "正在同步"
                                pending && state.syncFailed -> "上次未成功，将自动重试"
                                pending -> "等待联网或系统调度"
                                state.lastSyncedAt > 0 -> "已完成"
                                else -> "暂无待发送数据"
                            }
                            Section(if (state.deleting) "删除状态" else "数据同步", status)
                            if (!state.deleting && state.lastSyncedAt > 0)
                                Text("最近同步 " + stamp(state.lastSyncedAt), style = MaterialTheme.typography.bodySmall)
                            if (pending) TextButton({ tracker.retryNow() }, enabled = !busy && !sending) {
                                Text(if (state.deleting) "重试删除" else if (state.syncFailed) "重新同步" else "立即同步")
                            }
                        }
                        if (active) {
                            Text("基础统计包括安装标识、日期、应用版本、前台次数与时长、当天是否学习。")
                            CheckLine("同时分享当天使用过的功能", details) { details = it }
                            CheckLine("分享 OCR 导入性能统计", performance) { performance = it }
                            TextButton({ choose(false) }, enabled = !busy) { Text(if (policy.overseas) "撤回统计及出境授权并请求删除" else "撤回统计并请求删除") }
                        } else if (canJoin) {
                            TextButton({ joining = true }, enabled = !busy) { Text("了解并参与使用体验改进计划") }
                        }
                        if (!active && !state.deleting && state.id != null && state.choice != false)
                            TextButton({ choose(false) }, enabled = !busy) { Text("撤回历史授权并请求删除") }
                        if (state.id != null && !state.deleting)
                            TextButton({ deleting = true }, enabled = !busy) { Text("删除已关联的统计数据") }
                    }
                }
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            when {
                deleting -> TextButton({ choose(false, true) }, enabled = !busy) { Text("确认删除") }
                joining && canJoin -> Button({ choose(true) },
                    enabled = !busy && participate && (!policy.overseas || transfer)) { Text("同意并参与") }
                active -> TextButton({ choose(true) }, enabled = !busy) { Text("保存") }
                else -> TextButton(close, enabled = !busy) { Text("知道了") }
            }
        },
        dismissButton = {
            if (deleting) TextButton({ deleting = false }, enabled = !busy) { Text("返回") }
            else if (joining && canJoin) TextButton({ choose(false) }, enabled = !busy) { Text("暂不参与") }
        }
    )
}

@Composable
private fun ConsentRecord(state: UsageState, active: Boolean) {
    ShuaApp.instance.agreements.record.value?.let {
        Text("用户协议 " + it.termsVersion + " · 隐私政策 " + it.privacyVersion +
            "\n已声明年满14周岁\n" + stamp(it.time) + " · v" + it.app + " (" + it.code + ")")
    }
    state.permission?.let {
        Text("统计 " + it.version + " · 范围 " + it.scope)
        if (it.acceptedAt > 0) Text("统计同意于 " + stamp(it.acceptedAt))
        it.transferAt?.let { time -> Text("出境同意于 " + stamp(time) +
            "\n接收方 " + it.recipient + " · 范围 " + it.transferScope) }
        it.invalidatedAt?.let { time -> Text("已失效 " + stamp(time)) }
        it.revokedAt?.let { time -> Text("已拒绝或撤回 " + stamp(time)) }
    }
    Text(when {
        state.deleting -> "等待删除"
        active -> "当前参与统计"
        state.choice == false -> "不参与统计"
        state.id != null -> "历史授权已暂停"
        else -> "未参与统计"
    })
}

@Composable
private fun CheckLine(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, change, Modifier.semantics { contentDescription = label })
        Text(label)
    }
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
    }, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun Section(heading: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(heading, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        SelectionContainer { Text(body, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
private fun UsageDocument(name: String, back: () -> Unit) {
    val policy = UsageTracker.policy
    val sections = when (name) {
        "用户协议" -> terms
        "隐私政策" -> privacy
        else -> policy.notice?.sections ?: listOf(
            "统计服务暂未启用" to "计划使用 Cloudflare Workers 和 D1。拟用数据库的区域为亚太，未限定具体国家。全球边缘处理、实际接收主体、分包、访问地点及日志和备份期限仍待核实。当前不采集或上传使用统计。",
            "单独选择" to "如需向境外提供统计数据，启用前将列明接收方和处理范围并单独征求同意。拒绝不影响正常使用。授权不涵盖第三方 AI、SDK 或更新服务。",
            "历史数据" to "已申请的删除请求仍可联网处理，提交本次安装的删除凭据，网络服务会处理 IP 等连接信息。如需帮助，请联系上方邮箱，不要发送凭据或题库。"
        )
    }
    AlertDialog(onDismissRequest = back, title = { Text(name) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val version = when (name) {
                "用户协议" -> Agreements.TERMS
                "隐私政策" -> Agreements.PRIVACY
                else -> policy.notice?.recipientVersion ?: "待核实"
            }
            Text("刷了个题 · $version\n$PROCESSOR")
            sections.forEach { (key, body) -> Section(key, body) }
        }
    }, confirmButton = { TextButton(onClick = back) { Text("返回") } })
}
