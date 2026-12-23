package com.examhelper.shua.ui.pomodoro

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.examhelper.shua.data.pomodoro.PomodoroController
import com.examhelper.shua.data.pomodoro.PomodoroEngine
import com.examhelper.shua.data.pomodoro.PomodoroPermissionHelper
import com.examhelper.shua.data.pomodoro.PomodoroPhase
import com.examhelper.shua.ui.sound.Haptics
import com.examhelper.shua.ui.theme.MonoText
import com.examhelper.shua.ui.theme.serifTitle
import com.examhelper.shua.ui.theme.shuaColors
import kotlin.math.roundToInt

@Composable
fun PomodoroDialog(controller: PomodoroController) {
    val state by controller.state.collectAsState()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // 权限状态：在 ON_RESUME 时实时刷新（用户从系统权限页返回立即更新）
    var hasNotif by remember {
        mutableStateOf(PomodoroPermissionHelper.hasNotificationPermission(context))
    }
    var hasOverlay by remember {
        mutableStateOf(PomodoroPermissionHelper.hasOverlayPermission(context))
    }
    var hasUsage by remember {
        mutableStateOf(PomodoroPermissionHelper.hasUsageStatsPermission(context))
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val prevOverlay = hasOverlay
                hasNotif = PomodoroPermissionHelper.hasNotificationPermission(context)
                hasOverlay = PomodoroPermissionHelper.hasOverlayPermission(context)
                hasUsage = PomodoroPermissionHelper.hasUsageStatsPermission(context)
                if (!prevOverlay && hasOverlay && controller.state.value.phase.isActive) {
                    controller.requestOverlayRefresh()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 悬浮窗权限已开时，结束/强制休息大弹窗由系统悬浮窗单独弹出，避免两个窗格重叠
    val isBreakPrompt = state.phase.isBreak && state.showBreakPrompt
    val shouldShow = state.showInAppPanel || ((state.phase.isFinished || isBreakPrompt) && !hasOverlay)
    if (!shouldShow) return
    val extra = shuaColors
    var confirmStop by remember(state.phase) { mutableStateOf(false) }
    var showWhitelistDialog by remember { mutableStateOf(false) }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasNotif = granted }

    if (showWhitelistDialog) {
        PomodoroWhitelistDialog(
            selected = state.whitelistPackages,
            hasUsagePermission = hasUsage,
            onRequestUsage = { PomodoroPermissionHelper.openUsageStatsSettings(context) },
            onSave = { pkgs ->
                controller.updateWhitelist(pkgs)
                showWhitelistDialog = false
            },
            onDismiss = { showWhitelistDialog = false }
        )
        return
    }

    if (isBreakPrompt && !state.showInAppPanel) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { controller.dismissBreakPrompt() },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) {
            val progress = PomodoroEngine.progressRemaining(state.remainingMs, state.totalDurationMs)
            val ringColor = lerp(extra.terracotta, Color.Black, 0.2f)
            Column(
                Modifier
                    .fillMaxWidth(0.92f)
                    .clip(RoundedCornerShape(26.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.5.dp, extra.terracotta.copy(alpha = 0.55f), RoundedCornerShape(26.dp))
                    .padding(horizontal = 24.dp, vertical = 26.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.Timer, contentDescription = null, tint = extra.terracotta, modifier = Modifier.size(22.dp))
                    Text("专注完成", style = serifTitle(21.sp, FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurface)
                }
                Text(
                    state.finishedQuote.ifBlank { "站起来活动一下、看看远处，让大脑充个电。" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Box(Modifier.size(144.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) {
                        val stroke = 10.dp.toPx()
                        drawArc(
                            color = extra.terracottaSoft,
                            startAngle = -90f,
                            sweepAngle = 360f,
                            useCenter = false,
                            style = Stroke(width = stroke, cap = StrokeCap.Round)
                        )
                        drawArc(
                            color = ringColor,
                            startAngle = -90f,
                            sweepAngle = 360f * progress,
                            useCenter = false,
                            style = Stroke(width = stroke, cap = StrokeCap.Round)
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            PomodoroEngine.formatCountdown(state.remainingMs),
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontSize = 36.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            ),
                            color = extra.terracottaDeep
                        )
                        Text("休息倒计时", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("今日专注", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        MonoText("${state.stats.todayCount}次 · ${state.stats.todayMinutes}分", color = extra.terracottaDeep, weight = FontWeight.Bold)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("累计专注", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        MonoText("${state.stats.totalCount}次 · ${state.stats.totalMinutes}分", color = MaterialTheme.colorScheme.onSurface, weight = FontWeight.Bold)
                    }
                }
                Button(
                    onClick = { controller.dismissBreakPrompt() },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("关闭页面（后台继续休息）", modifier = Modifier.padding(vertical = 4.dp))
                }
                OutlinedButton(
                    onClick = { controller.skipBreak() },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("跳过休息", modifier = Modifier.padding(vertical = 2.dp))
                }
            }
        }
        return
    }

    AlertDialog(
        onDismissRequest = {
            if (state.phase.isFinished) controller.dismissFinished() else controller.closePanel()
        },
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Timer,
                    contentDescription = null,
                    tint = extra.terracotta,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    when (state.phase) {
                        PomodoroPhase.FINISHED_FOCUS -> "本轮专注圆满完成"
                        PomodoroPhase.FINISHED_BREAK -> "休息结束啦"
                        PomodoroPhase.FOCUS_RUNNING -> "番茄钟 · 专注中"
                        PomodoroPhase.FOCUS_PAUSED -> "番茄钟 · 已暂停"
                        PomodoroPhase.BREAK_RUNNING -> "番茄钟 · 休息中"
                        PomodoroPhase.BREAK_PAUSED -> "番茄钟 · 休息暂停"
                        PomodoroPhase.IDLE -> "番茄钟"
                    },
                    style = serifTitle(19.sp, FontWeight.SemiBold)
                )
            }
        },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // 统计信息
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("今日专注", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        MonoText("${state.stats.todayCount}次 · ${state.stats.todayMinutes}分", color = extra.terracottaDeep, weight = FontWeight.Bold)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("已专注", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        MonoText("${state.stats.totalCount}次 · ${state.stats.totalMinutes}分", color = MaterialTheme.colorScheme.onSurface, weight = FontWeight.Bold)
                    }
                }

                if (state.phase.isFinished) {
                    Text(
                        state.finishedQuote,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                } else {
                    // 圆形倒计时环
                    val progress = PomodoroEngine.progressRemaining(state.remainingMs, state.totalDurationMs)
                    val ringColor = lerp(extra.terracotta, Color.Black, 0.25f)
                    Box(Modifier.size(116.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            val stroke = 8.dp.toPx()
                            drawArc(
                                color = extra.terracottaSoft,
                                startAngle = -90f,
                                sweepAngle = 360f,
                                useCenter = false,
                                style = Stroke(width = stroke, cap = StrokeCap.Round)
                            )
                            drawArc(
                                color = ringColor,
                                startAngle = -90f,
                                sweepAngle = 360f * progress,
                                useCenter = false,
                                style = Stroke(width = stroke, cap = StrokeCap.Round)
                            )
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                PomodoroEngine.formatCountdown(state.remainingMs),
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = extra.terracottaDeep
                            )
                            Text(
                                when {
                                    state.phase.isPaused -> "已暂停"
                                    state.phase.isBreak -> "休息"
                                    else -> "专注"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // 仅未启动时允许调整时长
                    if (state.phase == PomodoroPhase.IDLE) {
                        DurationStepperRow(
                            label = "专注",
                            value = state.focusMinutes,
                            presets = listOf(15, 25, 45),
                            enabled = true,
                            onChange = { controller.updateConfig(focusMinutes = it) }
                        )
                        DurationStepperRow(
                            label = "休息",
                            value = state.breakMinutes,
                            presets = listOf(5, 10, 15),
                            enabled = true,
                            onChange = { controller.updateConfig(breakMinutes = it) }
                        )
                    }

                    HorizontalDivider(color = extra.creamLine)

                    // 增强模式开关
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("增强模式", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                "专注期间切出应用立即拉回并提示",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.enhancedMode,
                            onCheckedChange = {
                                Haptics.tap()
                                controller.updateConfig(enhancedMode = it)
                            }
                        )
                    }

                    // 增强模式应用白名单按钮
                    if (state.enhancedMode) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { showWhitelistDialog = true }
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("增强模式应用白名单", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                Text(
                                    if (state.whitelistPackages.isEmpty()) "未设置 · 切出任何应用均会拉回"
                                    else "已允许 ${state.whitelistPackages.size} 个应用免拉回",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text("选择 ›", style = MaterialTheme.typography.labelMedium, color = extra.terracotta)
                        }
                    }

                    // 权限引导区：全部获取后自动隐藏
                    val allPermsGranted = hasNotif && hasOverlay && (!state.enhancedMode || hasUsage)
                    if (state.phase == PomodoroPhase.IDLE && !allPermsGranted) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (!hasNotif) {
                                PermissionRow("通知权限", false, "状态栏倒计时与结束提醒") {
                                    if (Build.VERSION.SDK_INT >= 33) {
                                        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        PomodoroPermissionHelper.openNotificationSettings(context)
                                    }
                                }
                            }
                            if (!hasOverlay) {
                                PermissionRow("悬浮窗权限", false, "全局圆形倒计时浮球") {
                                    PomodoroPermissionHelper.openOverlaySettings(context)
                                }
                            }
                            if (state.enhancedMode && !hasUsage) {
                                PermissionRow("使用情况访问", false, "增强模式精准防切出与白名单") {
                                    PomodoroPermissionHelper.openUsageStatsSettings(context)
                                }
                            }
                        }
                    }

                    if (state.phase.isActive) {
                        OutlinedButton(
                            onClick = {
                                if (state.phase.isBreak) {
                                    controller.skipBreak()
                                } else if (!confirmStop) {
                                    confirmStop = true
                                } else {
                                    confirmStop = false
                                    controller.forceStop()
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = if (confirmStop) Color.White else extra.sage,
                                containerColor = if (confirmStop) extra.sage else Color.Transparent
                            )
                        ) {
                            Text(
                                when {
                                    state.phase.isBreak -> "跳过休息"
                                    confirmStop -> "确认强行停止？再次点击停止"
                                    else -> "强行停止"
                                }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            when {
                state.phase == PomodoroPhase.FINISHED_FOCUS -> {
                    Button(
                        onClick = { controller.startBreak() },
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("开始休息 ${state.breakMinutes}m") }
                }
                state.phase == PomodoroPhase.FINISHED_BREAK -> {
                    Button(
                        onClick = { controller.startFocus() },
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("再来一轮 ${state.focusMinutes}m") }
                }
                state.phase.isActive -> {
                    Button(
                        onClick = { controller.togglePause() },
                        shape = RoundedCornerShape(12.dp)
                    ) { Text(if (state.phase.isRunning) "暂停" else "继续") }
                }
                else -> {
                    Button(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= 33 && !hasNotif) {
                                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            controller.startFocus()
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("开始专注") }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = {
                if (state.phase.isFinished) controller.dismissFinished() else controller.closePanel()
            }) {
                Text(if (state.phase.isFinished) "关闭" else "收起")
            }
        }
    )
}

@Composable
private fun DurationStepperRow(
    label: String,
    value: Int,
    presets: List<Int>,
    enabled: Boolean,
    onChange: (Int) -> Unit
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("$label 时长", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            IconButton(onClick = { onChange(value - 1) }, enabled = enabled, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Filled.Remove, contentDescription = "减少", modifier = Modifier.size(16.dp))
            }
            MonoText("${value}m", color = shuaColors.terracottaDeep, weight = FontWeight.Bold)
            IconButton(onClick = { onChange(value + 1) }, enabled = enabled, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Filled.Add, contentDescription = "增加", modifier = Modifier.size(16.dp))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            presets.forEach { p ->
                FilterChip(
                    selected = value == p,
                    onClick = { if (enabled) onChange(p) },
                    enabled = enabled,
                    label = { Text("${p}m", fontSize = 11.sp) }
                )
            }
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    granted: Boolean,
    desc: String,
    onRequest: () -> Unit
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
            Text(desc, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (granted) {
            Text("已开启", style = MaterialTheme.typography.labelSmall, color = shuaColors.verdant)
        } else {
            TextButton(onClick = onRequest) {
                Text("去开启", style = MaterialTheme.typography.labelSmall, color = shuaColors.terracotta)
            }
        }
    }
}

/** 增强模式应用白名单二级选择弹窗（支持系统桌面与全部系统应用检索） */
@Composable
private fun PomodoroWhitelistDialog(
    selected: Set<String>,
    hasUsagePermission: Boolean,
    onRequestUsage: () -> Unit,
    onSave: (Set<String>) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var showAllSystem by remember { mutableStateOf(false) }
    var draft by remember(selected) { mutableStateOf(selected) }
    var apps by remember { mutableStateOf<List<com.examhelper.shua.data.pomodoro.WhitelistAppEntry>?>(null) }
    val extra = shuaColors

    androidx.compose.runtime.LaunchedEffect(Unit) {
        apps = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val pm = context.packageManager
            val selfPkg = context.packageName

            val homeIntent = android.content.Intent(android.content.Intent.ACTION_MAIN).apply {
                addCategory(android.content.Intent.CATEGORY_HOME)
            }
            val homeLabels = LinkedHashMap<String, String>()
            runCatching {
                (pm.queryIntentActivities(homeIntent, 0) +
                    pm.queryIntentActivities(homeIntent, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY))
                    .forEach { info ->
                        val pkg = info.activityInfo?.packageName ?: return@forEach
                        if (pkg != selfPkg && pkg !in homeLabels) {
                            homeLabels[pkg] = runCatching { info.loadLabel(pm).toString() }
                                .getOrDefault(pkg).ifBlank { pkg }
                        }
                    }
            }

            val launcherIntent = android.content.Intent(android.content.Intent.ACTION_MAIN).apply {
                addCategory(android.content.Intent.CATEGORY_LAUNCHER)
            }
            val launcherLabels = LinkedHashMap<String, String>()
            runCatching {
                pm.queryIntentActivities(launcherIntent, 0).forEach { info ->
                    val pkg = info.activityInfo?.packageName ?: return@forEach
                    if (pkg != selfPkg && pkg !in launcherLabels) {
                        launcherLabels[pkg] = runCatching { info.loadLabel(pm).toString() }
                            .getOrDefault(pkg).ifBlank { pkg }
                    }
                }
            }

            val byPkg = LinkedHashMap<String, com.examhelper.shua.data.pomodoro.WhitelistAppEntry>()
            val installed = runCatching {
                pm.getInstalledApplications(android.content.pm.PackageManager.MATCH_ALL)
            }.getOrElse {
                runCatching { pm.getInstalledApplications(0) }.getOrDefault(emptyList())
            }
            for (appInfo in installed) {
                val pkg = appInfo.packageName ?: continue
                if (pkg == selfPkg) continue
                val isSystem = (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0 ||
                    (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
                val isHome = pkg in homeLabels
                val hasLauncher = pkg in launcherLabels
                val label = homeLabels[pkg]
                    ?: launcherLabels[pkg]
                    ?: runCatching { appInfo.loadLabel(pm).toString() }.getOrDefault(pkg).ifBlank { pkg }
                byPkg[pkg] = com.examhelper.shua.data.pomodoro.WhitelistAppEntry(
                    packageName = pkg,
                    label = label,
                    isHomeLauncher = isHome,
                    isSystemApp = isSystem,
                    hasLauncherEntry = hasLauncher
                )
            }
            // 兜底补入 queryIntentActivities 返回但未在 installed 中的条目（如部分 ROM 过滤）
            for ((pkg, label) in homeLabels) {
                if (pkg !in byPkg) {
                    byPkg[pkg] = com.examhelper.shua.data.pomodoro.WhitelistAppEntry(
                        packageName = pkg,
                        label = label,
                        isHomeLauncher = true,
                        isSystemApp = true,
                        hasLauncherEntry = pkg in launcherLabels
                    )
                }
            }
            for ((pkg, label) in launcherLabels) {
                if (pkg !in byPkg) {
                    byPkg[pkg] = com.examhelper.shua.data.pomodoro.WhitelistAppEntry(
                        packageName = pkg,
                        label = label,
                        isHomeLauncher = pkg in homeLabels,
                        isSystemApp = false,
                        hasLauncherEntry = true
                    )
                }
            }
            byPkg.values.toList()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("增强模式应用白名单", style = serifTitle(18.sp, FontWeight.SemiBold)) },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!hasUsagePermission) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(extra.amberSoft)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "需开启「使用情况访问」才能识别前台白名单应用",
                            style = MaterialTheme.typography.labelSmall,
                            color = extra.amber,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onRequestUsage) {
                            Text("去开启", style = MaterialTheme.typography.labelSmall, color = extra.terracotta)
                        }
                    }
                }
                androidx.compose.material3.OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("搜索应用名或包名（如 桌面 / 设置）", fontSize = 13.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showAllSystem = !showAllSystem }
                        .padding(horizontal = 2.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    androidx.compose.material3.Checkbox(
                        checked = showAllSystem,
                        onCheckedChange = { showAllSystem = it },
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "显示全部系统应用（搜索时自动包含）",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val list = apps
                if (list == null) {
                    Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                        androidx.compose.material3.CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    }
                } else {
                    // 排序以打开弹窗时的已选集合为准，勾选过程中列表不跳动
                    val filtered = remember(list, selected, query, showAllSystem) {
                        PomodoroEngine.filterAndSortWhitelistApps(
                            apps = list,
                            selected = selected,
                            query = query,
                            showAllSystem = showAllSystem
                        )
                    }
                    if (filtered.isEmpty()) {
                        Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                            Text(
                                "未找到匹配应用",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        androidx.compose.foundation.lazy.LazyColumn(
                            Modifier.fillMaxWidth().height(260.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            items(filtered.size, key = { filtered[it].packageName }) { idx ->
                                val item = filtered[idx]
                                val pkg = item.packageName
                                val checked = pkg in draft
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            draft = if (checked) draft - pkg else draft + pkg
                                        }
                                        .padding(horizontal = 4.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    androidx.compose.material3.Checkbox(
                                        checked = checked,
                                        onCheckedChange = { on ->
                                            draft = if (on) draft + pkg else draft - pkg
                                        }
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                item.label,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal,
                                                maxLines = 1,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            if (item.isHomeLauncher) {
                                                Text(
                                                    "桌面",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                    color = extra.terracottaDeep,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(4.dp))
                                                        .background(extra.terracottaSoft)
                                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                                )
                                            } else if (item.isSystemApp) {
                                                Text(
                                                    "系统",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(4.dp))
                                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            pkg,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            color = MaterialTheme.colorScheme.outline,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(draft) },
                shape = RoundedCornerShape(12.dp)
            ) { Text("保存（${draft.size}）") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

/** 未授系统悬浮窗权限时的应用内回退圆形悬浮球 */
@Composable
fun PomodoroInAppFloatingOrb(controller: PomodoroController) {
    val state by controller.state.collectAsState()
    val context = LocalContext.current
    if (!state.phase.isActive) return
    if (state.dockedInStudy) return
    if (PomodoroPermissionHelper.hasOverlayPermission(context)) return

    val extra = shuaColors
    val density = LocalDensity.current
    val screenW = context.resources.displayMetrics.widthPixels.coerceAtLeast(1)
    var offsetX by remember { mutableFloatStateOf(with(density) { 16.dp.toPx() }) }
    var offsetY by remember { mutableFloatStateOf(with(density) { 160.dp.toPx() }) }
    val progress = PomodoroEngine.progressRemaining(state.remainingMs, state.totalDurationMs)
    val ringColor = lerp(extra.terracotta, Color.Black, 0.30f)

    Box(
        Modifier
            .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
            .size(58.dp)
            .shadow(8.dp, CircleShape)
            .clip(CircleShape)
            .background(extra.terracotta)
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    offsetX += dragAmount.x
                    offsetY += dragAmount.y
                    controller.updateOrbCenterXFrac((offsetX + with(density) { 29.dp.toPx() }) / screenW)
                }
            }
            .clickable {
                Haptics.tap()
                controller.openPanel()
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize().padding(3.dp)) {
            val stroke = 4.dp.toPx()
            drawArc(
                color = Color.White.copy(alpha = 0.28f),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
            drawArc(
                color = ringColor,
                startAngle = -90f,
                sweepAngle = 360f * progress,
                useCenter = false,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                PomodoroEngine.formatCountdown(state.remainingMs),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp
                ),
                color = Color.White
            )
            Text(
                if (state.phase.isPaused) "暂停" else if (state.phase.isBreak) "休息" else "专注",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                color = Color.White.copy(alpha = 0.9f)
            )
        }
    }
}
