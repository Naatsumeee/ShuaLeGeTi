package com.examhelper.shua.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.viewmodel.compose.viewModel
import com.examhelper.shua.BuildConfig
import com.examhelper.shua.R
import com.examhelper.shua.data.db.LlmProvider
import com.examhelper.shua.data.settings.OcrEngine
import com.examhelper.shua.ui.theme.ChipTone
import com.examhelper.shua.ui.theme.CompactTopBar
import com.examhelper.shua.ui.theme.MonoText
import com.examhelper.shua.ui.theme.PaperCard
import com.examhelper.shua.ui.theme.SectionLabel
import com.examhelper.shua.ui.theme.SemanticChip
import com.examhelper.shua.ui.theme.serifTitle
import com.examhelper.shua.ui.theme.shuaColors
import com.examhelper.shua.ui.theme.themeSpec
import com.examhelper.shua.ui.theme.UiStyle
import com.examhelper.shua.ui.sound.Haptics
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first

private const val AUTHOR = "@Natsume"
private const val CONTACT_EMAIL = "xu.tianhao@outlook.com"
private const val WEBSITE_URL = "https://www.naatsumeee.top"
private const val PROJECT_URL = "https://github.com/Naatsumeee/ShuaLeGeTi"
internal val ABOUT_ICON_RES = R.drawable.ic_launcher_foreground
internal val SPONSOR_WECHAT_RES = R.drawable.sponsor_wechat
internal val SPONSOR_ALIPAY_RES = R.drawable.sponsor_alipay

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    contentPadding: PaddingValues = PaddingValues(0.dp),
    onOpenAppearance: () -> Unit = {},
    onOpenDiagnostics: () -> Unit = {}
) {
    val vm: SettingsViewModel = viewModel()
    val providers by vm.providers.collectAsState()
    val ui by vm.ui.collectAsState()
    val test by vm.test.collectAsState()
    val bal by vm.balance.collectAsState()
    val usage by vm.usage.collectAsState()
    val update by vm.update.collectAsState()
    val pendingRestore by vm.pendingRestore.collectAsState()
    val message by vm.message.collectAsState()
    var editing by remember { mutableStateOf<LlmProvider?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var confirmClearFav by remember { mutableStateOf(false) }
    var confirmResetProgress by remember { mutableStateOf(false) }
    var showPrompts by remember { mutableStateOf(false) }
    var pendingRapidOcrConcurrency by remember { mutableStateOf<Int?>(null) }
    /** 用量情况的时间窗口：7 / 30 天 */
    var usageDays by remember { mutableIntStateOf(7) }
    var fontDraft by remember { mutableFloatStateOf(ui.fontScale) }
    var lastFontStep by remember { mutableIntStateOf((ui.fontScale * 20).roundToInt()) }
    LaunchedEffect(ui.fontScale) {
        fontDraft = ui.fontScale
        lastFontStep = (ui.fontScale * 20).roundToInt()
    }
    var uiScaleDraft by remember { mutableFloatStateOf(ui.uiScale) }
    var lastUiScaleStep by remember { mutableIntStateOf((ui.uiScale * 20).roundToInt()) }
    LaunchedEffect(ui.uiScale) {
        uiScaleDraft = ui.uiScale
        lastUiScaleStep = (ui.uiScale * 20).roundToInt()
    }

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            vm.consumeMessage()
        }
    }

    // 学习记录导出：系统文件选择器
    val exportLauncher = rememberLauncherForActivityResult(
        // Creator 的 MIME 用 octet-stream，避免部分 ROM 强制给文件名补 .json，
        // 破坏用户要求的 *.shua 单文件观感。
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri -> vm.exportShuaPackage(uri) }

    // 学习数据备份导入：系统文件选择器（不限制 MIME，确保各 ROM 均可选中 .shua）
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> vm.inspectShuaPackage(uri) }

    val extra = shuaColors

    Box(Modifier.fillMaxSize()) {
        // 顶栏放在 LazyColumn 之外：LazyColumn 的 contentPadding 会把顶栏一起向内挤，
        // 导致这一页的标题卡比题库/错题本/统计窄一圈（左 28dp vs 12dp），必须拆开。
        Column(
            Modifier.fillMaxSize().padding(top = contentPadding.calculateTopPadding() + 4.dp)
        ) {
            CompactTopBar(title = "设置")

            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp,
                    top = 2.dp, bottom = 110.dp
                ),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
            // ================= 显示与反馈 =================
            item { SectionLabel("显示与反馈") }
            item {
                PaperCard(Modifier.fillMaxWidth()) {
                    Column {
                        SettingSwitchRow(
                            title = "震动反馈",
                            subtitle = "点击与判分触感",
                            checked = ui.hapticEnabled,
                            onCheckedChange = vm::setHapticEnabled
                        )
                        if (ui.hapticEnabled) {
                            val fixedHardware = remember { Haptics.usesFixedHardwarePresets() }
                            DividerLine()
                            Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                                HapticSliderRow(
                                    title = "震动强度",
                                    hint = if (fixedHardware) "硬件预设模式下仅分 轻弹(1-2) / 标准(3-4) / 强击(5)" else "",
                                    value = ui.hapticStrength,
                                    onChange = vm::setHapticStrength
                                )
                                if (!fixedHardware) {
                                    Spacer(Modifier.height(4.dp))
                                    HapticSliderRow(
                                        title = "震动时长",
                                        hint = "",
                                        value = ui.hapticDuration,
                                        onChange = vm::setHapticDuration
                                    )
                                } else {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "当前设备已启用马达硬件清脆预设（主动刹车），强度与时长由系统底层预设接管，故细节差异较小",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        DividerLine()
                        SettingSwitchRow(
                            title = "音效反馈",
                            subtitle = "做题判分与番茄钟提示音",
                            checked = ui.soundEnabled,
                            onCheckedChange = vm::setSoundEnabled
                        )
                        if (ui.soundEnabled) {
                            SoundConfigMenu(
                                soundVolume = ui.soundVolume,
                                studyPack = ui.studySoundPack,
                                pomodoroPack = ui.pomodoroSoundPack,
                                onVolumeChange = vm::setSoundVolume,
                                onSelectStudyPack = vm::setStudySoundPack,
                                onSelectPomodoroPack = vm::setPomodoroSoundPack,
                                onPreview = vm::previewSound
                            )
                        }
                        DividerLine()
                        SettingSwitchRow(
                            title = "连对奖励反馈",
                            subtitle = "连对 3/5 题展示边沿轻彩花、进度火苗与「手感火热」提示",
                            checked = ui.streakRewardEnabled,
                            onCheckedChange = vm::setStreakRewardEnabled
                        )
                        DividerLine()
                        val modeLabel = when (ui.darkMode) {
                            true -> "夜间"
                            false -> "日间"
                            null -> "跟随系统"
                        }
                        val themeLabel = if (ui.customThemeEnabled && !ui.customThemeName.isNullOrBlank()) {
                            ui.customThemeName!!
                        } else {
                            ui.uiStyle.label
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    Haptics.tap()
                                    onOpenAppearance()
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Filled.Palette,
                                contentDescription = null,
                                tint = extra.terracotta,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        "外观与主题",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    if (ui.customThemeEnabled) {
                                        SemanticChip("自定义", ChipTone.Brand)
                                    }
                                }
                                Text(
                                    "$themeLabel · $modeLabel · 预设、字体、背景与 JSON 自定义",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = "进入外观与主题",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        DividerLine()
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "字体大小",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f)
                                )
                                MonoText("${(fontDraft * 100).toInt()}%", color = extra.terracotta)
                            }
                            Slider(
                                value = fontDraft,
                                onValueChange = {
                                    val stepped = (it * 20).roundToInt() / 20f
                                    if (stepped != fontDraft) {
                                        fontDraft = stepped
                                        val step = (stepped * 20).roundToInt()
                                        if (step != lastFontStep) {
                                            lastFontStep = step
                                            Haptics.tick()
                                        }
                                    }
                                },
                                onValueChangeFinished = { vm.setFontScale(fontDraft) },
                                valueRange = 0.8f..1.5f,
                                modifier = Modifier.fillMaxWidth().height(28.dp)
                            )
                        }
                        DividerLine()
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "渲染比例",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f)
                                )
                                MonoText("${(uiScaleDraft * 100).roundToInt()}%", color = extra.terracotta)
                            }
                            Slider(
                                value = uiScaleDraft,
                                onValueChange = {
                                    val stepped = (it * 20).roundToInt() / 20f
                                    if (stepped != uiScaleDraft) {
                                        uiScaleDraft = stepped
                                        val step = (stepped * 20).roundToInt()
                                        if (step != lastUiScaleStep) {
                                            lastUiScaleStep = step
                                            Haptics.tick()
                                        }
                                    }
                                },
                                onValueChangeFinished = { vm.setUiScale(uiScaleDraft) },
                                valueRange = 0.8f..1.25f,
                                modifier = Modifier.fillMaxWidth().height(28.dp)
                            )
                        }
                        DividerLine()
                        SettingSwitchRow(
                            title = "底部导航显示「知识库」Tab",
                            subtitle = "开启后底部悬浮栏固定显示知识库入口；关闭时也可从题库页顶栏或题库详情进入",
                            checked = ui.showKnowledgeTab,
                            onCheckedChange = vm::setShowKnowledgeTab
                        )
                    }
                }
            }

            // ================= 本地学习数据 =================
            item { SectionLabel("本地学习数据") }
            item {
                PaperCard(Modifier.fillMaxWidth()) {
                    Column {
                        SettingActionRow(
                            title = "导出学习数据",
                            subtitle = "导出为 .shua 备份文件",
                            actionLabel = "导出",
                            icon = Icons.Filled.Save,
                            onClick = { exportLauncher.launch(vm.suggestedFileName()) }
                        )
                        DividerLine()
                        SettingActionRow(
                            title = "导入学习数据",
                            subtitle = "从 .shua 备份文件一键恢复",
                            actionLabel = "导入",
                            icon = Icons.Filled.FileOpen,
                            onClick = { importLauncher.launch(arrayOf("*/*")) }
                        )
                        DividerLine()
                        SettingActionRow(
                            title = "清空收藏夹",
                            subtitle = "仅清空收藏标记",
                            actionLabel = "清空",
                            icon = Icons.Filled.Delete,
                            danger = true,
                            onClick = { confirmClearFav = true }
                        )
                        DividerLine()
                        SettingActionRow(
                            title = "重置刷题进度",
                            subtitle = "清零当前刷题进度",
                            actionLabel = "重置",
                            icon = Icons.Filled.Refresh,
                            danger = true,
                            onClick = { confirmResetProgress = true }
                        )
                    }
                }
            }

            // ================= 大模型配置 =================
            item { SectionLabel("大模型配置（三省六部）", trailing = "${providers.size} 个") }
            item {
                if (providers.isEmpty()) {
                    PaperCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("还没有配置模型", style = serifTitle(15.sp, FontWeight.Medium))
                            Text(
                                "支持任意 OpenAI 兼容接口",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(4.dp))
                            Button(onClick = { showAdd = true }, shape = RoundedCornerShape(12.dp)) {
                                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("添加模型")
                            }
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        providers.forEach { p ->
                            ProviderCard(
                                provider = p,
                                testResult = test?.takeIf { it.providerId == p.id },
                                onEdit = { editing = p },
                                onDelete = { vm.deleteProvider(p.id) },
                                onSetPrimary = { vm.setPrimary(p.id) },
                                onToggleEnabled = { vm.toggleEnabled(p) },
                                onTest = { vm.testConnection(p) }
                            )
                        }
                        TextButton(onClick = { showAdd = true }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("再添加一个模型")
                        }
                    }
                }
            }

            // ================= 账户余额（DeepSeek 官方） =================
            item {
                PaperCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "账户余额",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f)
                            )
                            if (bal.loading) {
                                Text(
                                    "查询中…",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Text(
                                    "查询",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { vm.refreshBalance() }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                        Text(
                            bal.text ?: "仅 api.deepseek.com 支持余额查询",
                            style = MaterialTheme.typography.labelSmall,
                            color = when (bal.ok) {
                                true -> extra.terracotta
                                false -> extra.sage
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            }

            // ================= 用量情况（近 7 / 30 天） =================
            //
            // DeepSeek 没有用量/账单查询接口（/user/usage、/user/bills、/billing 等实测全 404，
            // 只有 /user/balance），所以「近 N 天消费」只能自己算，两条独立算法并列展示：
            //   · 实际：窗口内余额下降量累加（充值回升跳过）—— 能对上官方账单
            //   · 估算：本地记录的 token 按峰谷价累加 —— 立刻有数、可拆构成
            // 两者差得远，本身就说明「端点没透传缓存字段」或「价目变了」。
            item {
                PaperCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "用量情况",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f)
                            )
                            if (usage.loading) {
                                Text(
                                    "统计中…",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Text(
                                    "统计",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { vm.loadUsage(usageDays) }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                        // 窗口切换：7 天 / 30 天
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            com.examhelper.shua.data.llm.UsageStats.WINDOWS.forEach { d ->
                                val on = d == usageDays
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (on) extra.terracotta.copy(alpha = 0.16f)
                                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                                        )
                                        .border(
                                            1.dp,
                                            if (on) extra.terracotta.copy(alpha = 0.5f) else Color.Transparent,
                                            RoundedCornerShape(10.dp)
                                        )
                                        .clickable {
                                            usageDays = d
                                            vm.loadUsage(d)
                                        }
                                        .padding(horizontal = 14.dp, vertical = 7.dp)
                                ) {
                                    Text(
                                        "近 $d 天",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (on) extra.terracottaDeep
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        val w = usage.window
                        when {
                            usage.error != null -> Text(
                                usage.error!!,
                                style = MaterialTheme.typography.labelSmall,
                                color = extra.sage
                            )
                            w == null && usage.loading -> Text(
                                "正在统计近 $usageDays 天用量…",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            w == null -> Text(
                                "选择窗口后点「统计」查看消费记录",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            else -> Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(
                                    w.actualSpent?.let {
                                        "实际消费 ${com.examhelper.shua.data.generate.Cost.format(it)} ${w.currency}"
                                    } ?: "实际消费 —（余额快照不足，需至少 2 次采样）",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = if (w.hasActual) extra.terracottaDeep
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    w.estimateSpent?.let {
                                        "本地估算 ${com.examhelper.shua.data.generate.Cost.format(it)} 元"
                                    } ?: "本地估算 —（该窗口内没有记录到用量的任务）",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (w.hasEstimate) extra.amber
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (w.taskCount > 0) {
                                    Text(
                                        "共 ${w.taskCount} 个任务 · ${com.examhelper.shua.data.generate.Cost.tokens(w.totalTokens)} token" +
                                            "（命中 ${com.examhelper.shua.data.generate.Cost.tokens(w.hitTokens)} / " +
                                            "未命中 ${com.examhelper.shua.data.generate.Cost.tokens(w.missTokens)} / " +
                                            "输出 ${com.examhelper.shua.data.generate.Cost.tokens(w.outTokens)}）",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    val hr = com.examhelper.shua.data.generate.Cost.hitRateOrNull(
                                        w.hitTokens, w.missTokens
                                    )
                                    Text(
                                        "缓存命中 ${hr?.let { "$it%" } ?: "—"}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // ================= 三省六部开关 =================
            item {
                PaperCard(Modifier.fillMaxWidth()) {
                    Column {
                        SettingSwitchRow(
                            title = "三省六部模式",
                            subtitle = "生成答案时多模型交叉验证，标注一致率与分歧",
                            checked = ui.sanShengLiuBu,
                            enabled = providers.count { it.enabled } >= 2,
                            onCheckedChange = vm::setSanShengLiuBu
                        )
                        if (providers.count { it.enabled } < 2) {
                            Text(
                                "需启用至少 2 个模型",
                                Modifier.padding(horizontal = 14.dp).padding(bottom = 10.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // ================= OCR 与性能 =================
            item { SectionLabel("识别与性能") }
            item {
                PaperCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("OCR 引擎", style = serifTitle(15.sp, FontWeight.Medium))
                        OcrOption(
                            selected = ui.ocrEngine == OcrEngine.ML_KIT,
                            title = "ML Kit（轻量）",
                            desc = "离线免费，速度快，印刷体效果好",
                            onClick = { vm.setOcrEngine(OcrEngine.ML_KIT) }
                        )
                        OcrOption(
                            selected = ui.ocrEngine == OcrEngine.RAPID_OCR,
                            title = "RapidOCR 高精度（已内置）",
                            desc = "PP-OCRv5 离线模型，扫描件/双栏识别更准",
                            onClick = { vm.setOcrEngine(OcrEngine.RAPID_OCR) }
                        )
                        if (ui.ocrEngine == OcrEngine.RAPID_OCR) {
                            DividerLine()
                            com.examhelper.shua.ui.import_.TierPicker(ui.ocrTier, vm::setOcrTier)
                            DividerLine()
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "RapidOCR 扫描页并发",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        "智能模式按设备能力选档，温度或内存压力过高时限速。ML Kit 固定单路",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                MonoText(if (ui.rapidOcrConcurrency == 0) "智能" else "${ui.rapidOcrConcurrency} 路", color = extra.terracotta)
                            }
                            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                (0..4).forEach { lanes ->
                                    FilterChip(
                                        selected = ui.rapidOcrConcurrency == lanes,
                                        onClick = {
                                            if (lanes <= 1) {
                                                vm.setRapidOcrConcurrency(lanes)
                                                vm.clearRapidOcrInterrupted()
                                            } else {
                                                pendingRapidOcrConcurrency = lanes
                                            }
                                        },
                                        label = { Text(if (lanes == 0) "智能" else "$lanes 路") }
                                    )
                                }
                            }
                            if (ui.rapidOcrInterrupted) {
                                Text(
                                    "上次 RapidOCR 多路任务未正常结束（可能发生闪退），建议切回 1 路。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = extra.sage
                                )
                                TextButton(onClick = {
                                    vm.setRapidOcrConcurrency(1)
                                    vm.clearRapidOcrInterrupted()
                                }) {
                                    Text("切回 1 路", color = extra.sage)
                                }
                            }
                        }
                    }
                }
            }
            item {
                PaperCard(Modifier.fillMaxWidth()) {
                    Column {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "速刷自动切换",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f)
                                )
                                MonoText("${ui.speedSeconds} 秒", color = extra.terracotta)
                            }
                            Slider(
                                value = ui.speedSeconds.toFloat(),
                                onValueChange = { vm.setSpeedSeconds(it.toInt()) },
                                valueRange = 1f..10f,
                                steps = 8,
                                modifier = Modifier.fillMaxWidth().height(28.dp)
                            )
                        }
                        DividerLine()
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "AI 解析并发",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f)
                                )
                                MonoText("${ui.parseConcurrency} 路", color = extra.terracotta)
                            }
                            Slider(
                                value = ui.parseConcurrency.toFloat(),
                                onValueChange = { vm.setParseConcurrency(it.toInt()) },
                                valueRange = 1f..8f,
                                steps = 6,
                                modifier = Modifier.fillMaxWidth().height(28.dp)
                            )
                        }
                        DividerLine()
                        Column(Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "深度解题 / 补全解析 · 思考强度",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f)
                                )
                                MonoText(ui.reasoningEffort.label, color = extra.terracotta)
                            }
                            ReasonEffortSelector(
                                current = ui.reasoningEffort,
                                onSelect = vm::setReasoningEffort
                            )
                        }
                    }
                }
            }

            // ================= 高级：提示词 =================
            item {
                PaperCard(Modifier.fillMaxWidth()) {
                    SettingActionRow(
                        title = "自定义系统提示词",
                        subtitle = "覆盖内置的题库解析与答题生成系统提示词（留空恢复默认）",
                        actionLabel = if (showPrompts) "收起" else "展开",
                        icon = Icons.Filled.Add,
                        onClick = { showPrompts = !showPrompts }
                    )
                }
            }
            if (showPrompts) {
                item {
                    PromptEditor(
                        title = "题库解析提示词",
                        default = com.examhelper.shua.data.llm.Prompts.PARSE_DEFAULT,
                        load = { it.customParsePrompt },
                        save = vm::setCustomParsePrompt
                    )
                }
                item {
                    PromptEditor(
                        title = "答题生成提示词",
                        default = com.examhelper.shua.data.llm.Prompts.ANSWER_DEFAULT,
                        load = { it.customAnswerPrompt },
                        save = vm::setCustomAnswerPrompt
                    )
                }
            }

            // ================= 关于 =================
            item { SectionLabel("关于") }
            item {
                AboutCard(
                    onOpen = vm::openUrl,
                    checkingUpdate = update.checking,
                    updateInfo = update.info,
                    onCheckUpdate = vm::checkUpdate,
                    onDismissUpdate = vm::dismissUpdate,
                    onOpenDiagnostics = onOpenDiagnostics
                )
            }
            }
        }

        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp)
        )
    }

    if (showAdd) {
        ProviderEditDialog(
            initial = LlmProvider(
                name = "",
                // DeepSeek 官方端点：不带 /v1 的短形式，客户端拼 /chat/completions 即为官方地址
                baseUrl = "https://api.deepseek.com",
                apiKey = "",
                // deepseek-chat 已下线，当前可用的是 deepseek-flash / deepseek-v4-pro
                model = "deepseek-flash"
            ),
            onDismiss = { showAdd = false },
            onSave = {
                vm.saveProvider(it)
                showAdd = false
            }
        )
    }
    editing?.let { p ->
        ProviderEditDialog(
            initial = p,
            onDismiss = { editing = null },
            onSave = {
                vm.saveProvider(it)
                editing = null
            }
        )
    }
    if (confirmClearFav) {
        ConfirmDialog(
            title = "清空收藏夹",
            text = "将删除全部收藏标记，题目和作答记录不受影响。不可撤销，确定继续？",
            confirmText = "清空",
            onDismiss = { confirmClearFav = false },
            onConfirm = {
                confirmClearFav = false
                vm.clearFavorites()
            }
        )
    }
    pendingRestore?.let { pending ->
        val p = pending.preview
        AlertDialog(
            onDismissRequest = { vm.dismissPendingRestore() },
            title = { Text("恢复学习数据", style = serifTitle(18.sp, FontWeight.Medium)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "备份文件校验通过，包含以下数据：",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "备份时间：${p.exportedAtText}\n" +
                            "题库：${p.banks} 个 · 题目：${p.questions} 题\n" +
                            "作答：${p.attempts} · 错题：${p.wrong} · 收藏：${p.favorites} · 斩题：${p.kills}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "确认恢复将覆盖当前本地全部题库与学习记录（AI 模型配置与软件偏好保留），是否继续？",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { vm.confirmImportShuaPackage() },
                    enabled = !pending.restoring,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(if (pending.restoring) "恢复中…" else "一键恢复")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { vm.dismissPendingRestore() },
                    enabled = !pending.restoring
                ) {
                    Text("取消")
                }
            }
        )
    }
    if (confirmResetProgress) {
        ConfirmDialog(
            title = "重置刷题进度",
            text = "四种模式的当前题号和随机队列都会归零，下次进入将从第一题开始。题目、错题与统计保留。",
            confirmText = "重置",
            onDismiss = { confirmResetProgress = false },
            onConfirm = {
                confirmResetProgress = false
                vm.resetStudyProgress()
            }
        )
    }
    pendingRapidOcrConcurrency?.let { lanes ->
        ConfirmDialog(
            title = "启用 RapidOCR $lanes 路并发",
            text = if (lanes >= 4) {
                "4 路会增加识别线程与缓冲区开销，低端机可能明显卡顿、内存不足或闪退。建议只在旗舰机上试用；若发生闪退，请回到这里切回 1 路。"
            } else {
                "多路会并行占用更多 CPU 与内存，老旧机型可能卡顿或闪退。建议先用较短扫描件测试；若发生闪退，请回到这里切回 1 路。"
            },
            confirmText = "仍要启用",
            onDismiss = { pendingRapidOcrConcurrency = null },
            onConfirm = {
                vm.setRapidOcrConcurrency(lanes)
                vm.clearRapidOcrInterrupted()
                pendingRapidOcrConcurrency = null
            }
        )
    }
}

// ---------------- 组件 ----------------

@Composable
private fun DividerLine() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .height(1.dp)
            .background(shuaColors.creamLine)
    )
}

/**
 * 1–5 档震动滑块（默认 3 档）。
 * 拖动过程中每跨一档就震一次作即时手感预览。
 */
@Composable
private fun HapticSliderRow(
    title: String,
    hint: String,
    value: Int,
    onChange: (Int) -> Unit
) {
    val extra = shuaColors
    // 用 float 承载滑块位置，松手/跨档时再取整，避免 Slider 抖动
    var pos by remember(value) { mutableFloatStateOf(value.toFloat()) }
    var lastPreview by remember { mutableIntStateOf(value) }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            MonoText("$value / 5", color = extra.terracotta)
        }
        if (hint.isNotBlank()) {
            Text(
                hint,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline
            )
        }
        Slider(
            value = pos,
            onValueChange = { f ->
                pos = f
                val v = f.roundToInt().coerceIn(1, 5)
                if (v != value) {
                    onChange(v)
                    // 预览：每跨一档震一下，跟着手指走
                    if (v != lastPreview) {
                        lastPreview = v
                        Haptics.preview()
                    }
                }
            },
            onValueChangeFinished = { onChange(pos.roundToInt().coerceIn(1, 5)) },
            valueRange = 1f..5f,
            steps = 3,   // 5 个整点之间的 3 个刻度
            modifier = Modifier.fillMaxWidth().height(28.dp),
            colors = SliderDefaults.colors(
                thumbColor = extra.terracotta,
                activeTrackColor = extra.terracotta,
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        )
    }
}

/**
 * 思考强度选择器：四档横排 chip。
 *
 * 只给 DeepSeek 真实支持的 none/low/high/max 四档 —— 官方文档明确
 * `medium` 会被映射成 `high`，多给一档等于让用户以为选了个更省的选项。
 */
@Composable
private fun ReasonEffortSelector(
    current: com.examhelper.shua.data.llm.ReasoningEffort,
    onSelect: (com.examhelper.shua.data.llm.ReasoningEffort) -> Unit
) {
    val extra = shuaColors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        com.examhelper.shua.data.llm.ReasoningEffort.entries.forEach { e ->
            val on = e == current
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(11.dp))
                    .background(
                        if (on) extra.terracotta.copy(alpha = 0.16f)
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    )
                    .border(
                        1.dp,
                        if (on) extra.terracotta.copy(alpha = 0.55f) else Color.Transparent,
                        RoundedCornerShape(11.dp)
                    )
                    .clickable {
                        com.examhelper.shua.ui.sound.Haptics.tap()
                        onSelect(e)
                    }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    e.label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (on) extra.terracottaDeep else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SoundConfigMenu(
    soundVolume: Float,
    studyPack: com.examhelper.shua.ui.sound.SoundPack,
    pomodoroPack: com.examhelper.shua.ui.sound.SoundPack,
    onVolumeChange: (Float) -> Unit,
    onSelectStudyPack: (com.examhelper.shua.ui.sound.SoundPack) -> Unit,
    onSelectPomodoroPack: (com.examhelper.shua.ui.sound.SoundPack) -> Unit,
    onPreview: (com.examhelper.shua.ui.sound.SoundPack, com.examhelper.shua.ui.sound.SoundEvent) -> Unit
) {
    val extra = shuaColors
    var expanded by remember { mutableStateOf(false) }
    var volumeDraft by remember { mutableFloatStateOf(soundVolume) }
    LaunchedEffect(soundVolume) { volumeDraft = soundVolume }

    DividerLine()
    Row(
        Modifier
            .fillMaxWidth()
            .clickable {
                Haptics.tap()
                expanded = !expanded
            }
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "音效搭配与音量",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(2.dp))
            Text(
                "做题：${studyPack.label} · 番茄：${pomodoroPack.label} · ${(volumeDraft * 100).roundToInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                if (expanded) "收起" else "配置",
                style = MaterialTheme.typography.labelSmall,
                color = extra.terracotta,
                fontWeight = FontWeight.Medium
            )
            Icon(
                if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = if (expanded) "收起音效配置" else "展开音效配置",
                tint = extra.terracotta,
                modifier = Modifier.size(18.dp)
            )
        }
    }

    AnimatedVisibility(
        visible = expanded,
        enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
        exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut()
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 14.dp, bottom = 12.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f))
                .border(0.75.dp, extra.creamLine, RoundedCornerShape(12.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 音量滑块
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "音效音量",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    MonoText(
                        "${(volumeDraft * 100).roundToInt()}%",
                        size = 12.sp,
                        color = extra.terracottaDeep,
                        weight = FontWeight.SemiBold
                    )
                }
                Slider(
                    value = volumeDraft,
                    onValueChange = {
                        volumeDraft = it
                        onVolumeChange(it)
                    },
                    onValueChangeFinished = {
                        onVolumeChange(volumeDraft)
                        onPreview(studyPack, com.examhelper.shua.ui.sound.SoundEvent.CORRECT)
                    },
                    valueRange = 0.1f..1.0f,
                    modifier = Modifier.fillMaxWidth().height(28.dp),
                    colors = SliderDefaults.colors(
                        thumbColor = extra.terracotta,
                        activeTrackColor = extra.terracotta,
                        inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                )
            }

            DividerLine()

            // 做题音效风格
            SoundPackPickerGroup(
                title = "做题音效",
                selected = studyPack,
                onSelect = onSelectStudyPack,
                previews = listOf(
                    "答对" to com.examhelper.shua.ui.sound.SoundEvent.CORRECT,
                    "答错" to com.examhelper.shua.ui.sound.SoundEvent.WRONG
                ),
                onPreview = { ev -> onPreview(studyPack, ev) }
            )

            DividerLine()

            // 番茄钟音效风格
            SoundPackPickerGroup(
                title = "番茄钟音效",
                selected = pomodoroPack,
                onSelect = onSelectPomodoroPack,
                previews = listOf(
                    "开始专注" to com.examhelper.shua.ui.sound.SoundEvent.POMODORO_START,
                    "专注结束" to com.examhelper.shua.ui.sound.SoundEvent.POMODORO_FOCUS_END,
                    "休息结束" to com.examhelper.shua.ui.sound.SoundEvent.POMODORO_BREAK_END
                ),
                onPreview = { ev -> onPreview(pomodoroPack, ev) }
            )
        }
    }
}

@Composable
private fun SoundPackPickerGroup(
    title: String,
    selected: com.examhelper.shua.ui.sound.SoundPack,
    onSelect: (com.examhelper.shua.ui.sound.SoundPack) -> Unit,
    previews: List<Pair<String, com.examhelper.shua.ui.sound.SoundEvent>>,
    onPreview: (com.examhelper.shua.ui.sound.SoundEvent) -> Unit
) {
    val extra = shuaColors
    val rows = remember { com.examhelper.shua.ui.sound.SoundPack.entries.chunked(3) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.width(8.dp))
            Text(
                selected.desc,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.End
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            rows.forEach { rowPacks ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    rowPacks.forEach { pack ->
                        val active = pack == selected
                        Box(
                            Modifier
                                .weight(1f)
                                .heightIn(min = 34.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(
                                    if (active) extra.terracotta.copy(alpha = 0.16f)
                                    else MaterialTheme.colorScheme.surface
                                )
                                .border(
                                    1.dp,
                                    if (active) extra.terracotta.copy(alpha = 0.6f)
                                    else extra.creamLine,
                                    RoundedCornerShape(9.dp)
                                )
                                .clickable {
                                    Haptics.tap()
                                    onSelect(pack)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                pack.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (active) extra.terracottaDeep else MaterialTheme.colorScheme.onSurface,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                        }
                    }
                    repeat(3 - rowPacks.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            previews.forEach { (label, ev) ->
                Row(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(extra.terracotta.copy(alpha = 0.08f))
                        .clickable { onPreview(ev) }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = extra.terracottaDeep,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(2.dp))
                    Text(
                        label,
                        style = MaterialTheme.typography.labelSmall,
                        color = extra.terracottaDeep,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline
            )
            Spacer(Modifier.height(2.dp))
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(10.dp))
        Switch(
            checked = checked,
            onCheckedChange = { onCheckedChange(it) },
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
                uncheckedThumbColor = MaterialTheme.colorScheme.outline,
                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        )
    }
}

@Composable
private fun SettingActionRow(
    title: String,
    subtitle: String,
    actionLabel: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val extra = shuaColors
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(if (danger) extra.sageSoft else MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = if (danger) extra.sage else MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (danger) extra.sage else MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(2.dp))
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            actionLabel,
            style = MaterialTheme.typography.labelLarge,
            color = if (danger) extra.sage else MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
private fun OcrOption(
    selected: Boolean,
    title: String,
    desc: String,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(
                desc,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PromptEditor(
    title: String,
    default: String,
    load: (com.examhelper.shua.data.settings.AppSettings) -> String,
    save: (String) -> Unit
) {
    var text by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        text = load(
            com.examhelper.shua.ShuaApp.instance.container.settings.settings.first()
        ).ifBlank { default }
    }
    PaperCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = serifTitle(14.sp, FontWeight.Medium))
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth(),
                minLines = 4,
                maxLines = 10,
                shape = RoundedCornerShape(12.dp)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { save(text) }, shape = RoundedCornerShape(10.dp)) { Text("保存") }
                TextButton(onClick = {
                    text = default
                    save(default)
                }) { Text("恢复默认") }
            }
        }
    }
}

@Composable
private fun AboutCard(
    onOpen: (String) -> Unit,
    checkingUpdate: Boolean,
    updateInfo: com.examhelper.shua.data.update.UpdateInfo?,
    onCheckUpdate: () -> Unit,
    onDismissUpdate: () -> Unit,
    onOpenDiagnostics: () -> Unit
) {
    val extra = shuaColors
    var showChangelog by remember { mutableStateOf(false) }
    var showSponsor by remember { mutableStateOf(false) }
    PaperCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF1B6E53)),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(ABOUT_ICON_RES),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("刷了个题", style = serifTitle(18.sp, FontWeight.Medium))
                }
                SemanticChip("v${BuildConfig.VERSION_NAME}", ChipTone.Brand)
            }

            Box(Modifier.fillMaxWidth().height(1.dp).background(extra.creamLine))

            AboutLine("作者", AUTHOR, onClick = null)
            AboutLine("反馈邮箱", CONTACT_EMAIL, onClick = { onOpen("mailto:$CONTACT_EMAIL") })
            AboutLine("官网", WEBSITE_URL, onClick = { onOpen(WEBSITE_URL) })
            AboutLine("项目地址", PROJECT_URL, onClick = { onOpen(PROJECT_URL) })
            AboutLine("版本", "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", onClick = null)
            var usageOpen by remember { mutableStateOf(false) }
            val usage by com.examhelper.shua.data.analytics.UsageTracker.state.collectAsState()
            AboutLine("隐私与使用统计", when {
                usage?.deleting == true -> "等待删除"
                usage?.choice == true -> "已开启"
                else -> "未开启"
            }) { usageOpen = true }
            if (usageOpen) UsagePrivacy { usageOpen = false }
            AboutLine("诊断日志", "查看、记录与导出故障信息", onClick = onOpenDiagnostics)
            AboutLine(
                "检查更新",
                if (checkingUpdate) "正在查询 GitHub Release…" else "检查是否有新版本",
                onClick = if (checkingUpdate) null else onCheckUpdate
            )
            AboutLine(
                "更新日志",
                "查看历次版本改动（共 ${RELEASE_NOTES.size} 个版本）",
                onClick = { showChangelog = true }
            )
            AboutLine(
                "支持作者",
                "个人开发者开源免费无盈利，自愿赞赏支持维护",
                onClick = { showSponsor = true }
            )

            Box(Modifier.fillMaxWidth().height(1.dp).background(extra.creamLine))

            Text(
                "开源声明",
                style = serifTitle(13.sp, FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "本项目以 MIT License 开源，源码公开于 GitHub，欢迎查阅与共建。" +
                    "OCR 采用 Google ML Kit（离线中文识别）与 RapidOCR（PP-OCRv5，Apache-2.0）。" +
                    "题库内容与解析结果均由用户自行导入或 AI 生成，仅用于个人学习，" +
                    "请遵守所使用模型服务商的条款与当地法律法规。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 17.sp
            )
            Text(
                "© 2026 刷了个题 · Made with care by $AUTHOR",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline
            )
        }
    }

    if (showChangelog) {
        ChangelogDialog(notes = RELEASE_NOTES, onDismiss = { showChangelog = false })
    }
    if (showSponsor) {
        SponsorDialog(onDismiss = { showSponsor = false })
    }

    val context = androidx.compose.ui.platform.LocalContext.current
    updateInfo?.let { info ->
        UpdateAvailableDialog(
            info = info,
            onDismiss = onDismissUpdate,
            onUpdate = {
                val target = info.downloadUrl.ifBlank { info.releaseUrl }
                if (com.examhelper.shua.data.update.UpdateChecker.startApkDownload(context, target, info.version)) {
                    android.widget.Toast.makeText(
                        context,
                        "已开始下载 Shualegeti-${info.version}.apk，请在通知栏查看",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                } else {
                    onOpen(target)
                }
                onDismissUpdate()
            },
            onFallback = info.fallbackDownloadUrl?.let { url ->
                {
                    if (com.examhelper.shua.data.update.UpdateChecker.startApkDownload(context, url, info.version)) {
                        android.widget.Toast.makeText(
                            context,
                            "已开始下载 Shualegeti-${info.version}.apk，请在通知栏查看",
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        onOpen(url)
                    }
                    onDismissUpdate()
                }
            }
        )
    }
}

@Composable
fun UpdateAvailableDialog(
    info: com.examhelper.shua.data.update.UpdateInfo,
    onDismiss: () -> Unit,
    onUpdate: () -> Unit,
    onFallback: (() -> Unit)? = null
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("检查到新版本") },
        text = {
            Text(
                "发现新版本 v${info.version}" +
                    info.versionCode?.let { "（versionCode $it）" }.orEmpty() +
                    "，是否前往更新？\n\n更新内容：\n" +
                    briefUpdateNotes(info.notes)
            )
        },
        confirmButton = { TextButton(onClick = onUpdate) { Text("前往更新") } },
        dismissButton = {
            Row {
                onFallback?.let { fallback ->
                    TextButton(onClick = fallback) { Text("备用下载") }
                }
                TextButton(onClick = onDismiss) { Text("暂不更新") }
            }
        }
    )
}

private fun briefUpdateNotes(notes: String): String =
    notes.lineSequence()
        .map(String::trim)
        .filter(String::isNotEmpty)
        .take(6)
        .joinToString("\n")
        .take(600)
        .ifBlank { "暂无更新说明" }

/** 更新日志弹窗：按版本倒序，重点条目用彩色小标签区分新增 / 优化 / 修复 */
@Composable
private fun ChangelogDialog(notes: List<ReleaseNote>, onDismiss: () -> Unit) {
    val extra = shuaColors
    Dialog(onDismissRequest = onDismiss) {
        PaperCard(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.82f),
            shape = RoundedCornerShape(22.dp)
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 12.dp, top = 16.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("更新日志", style = serifTitle(18.sp, FontWeight.Medium))
                    Text(
                        "记录每一次能感知到的变化",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = onDismiss) { Text("关闭") }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(extra.creamLine))
            LazyColumn(
                Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(notes.size) { index ->
                    val note = notes[index]
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "v${note.version}",
                                style = serifTitle(16.sp, FontWeight.Medium),
                                color = if (note.current) extra.terracotta else MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                note.date,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline
                            )
                            if (note.current) {
                                Spacer(Modifier.width(8.dp))
                                SemanticChip("当前版本", ChipTone.Brand)
                            }
                        }
                        note.items.forEach { item ->
                            Row(Modifier.fillMaxWidth()) {
                                NoteTag(item.kind)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    item.text,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    lineHeight = 19.sp,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NoteTag(kind: NoteItem.Kind) {
    val extra = shuaColors
    val (label, color) = when (kind) {
        NoteItem.Kind.NEW -> "新增" to extra.terracotta
        NoteItem.Kind.IMPROVE -> "优化" to extra.amber
        NoteItem.Kind.FIX -> "修复" to extra.sage
    }
    Box(
        Modifier
            .width(34.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(color.copy(alpha = 0.13f))
            .padding(vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = color, fontSize = 10.sp)
    }
}

/** 支持作者赞赏弹窗：微信 / 支付宝并排展示，支持点击放大查看 */
@Composable
private fun SponsorDialog(onDismiss: () -> Unit) {
    val extra = shuaColors
    var zoomTarget by remember { mutableStateOf<Pair<String, Int>?>(null) }

    Dialog(onDismissRequest = onDismiss) {
        PaperCard(
            Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp)
        ) {
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("支持作者", style = serifTitle(18.sp, FontWeight.Medium))
                        Text(
                            "个人开发者开源免费无盈利 · 自愿赞赏支持维护",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = onDismiss) { Text("关闭") }
                }

                Box(Modifier.fillMaxWidth().height(1.dp).background(extra.creamLine))

                Text(
                    "「刷了个题」完全离线免费、无广告无商业化。如果这款工具帮到了你的备考或刷题，欢迎自愿请作者喝杯咖啡，鼓励持续迭代。点击二维码可放大查看。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    lineHeight = 19.sp
                )

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SponsorQrCard(
                        title = "微信赞赏",
                        resId = SPONSOR_WECHAT_RES,
                        accent = Color(0xFF07C160),
                        modifier = Modifier.weight(1f),
                        onClick = { zoomTarget = "微信赞赏" to SPONSOR_WECHAT_RES }
                    )
                    SponsorQrCard(
                        title = "支付宝",
                        resId = SPONSOR_ALIPAY_RES,
                        accent = Color(0xFF1677FF),
                        modifier = Modifier.weight(1f),
                        onClick = { zoomTarget = "支付宝赞赏" to SPONSOR_ALIPAY_RES }
                    )
                }

                Text(
                    "感谢每一位支持与反馈的朋友，项目全部功能始终保持免费开源。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        }
    }

    zoomTarget?.let { (label, resId) ->
        Dialog(onDismissRequest = { zoomTarget = null }) {
            PaperCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(
                    Modifier.padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(label, style = serifTitle(17.sp, FontWeight.Medium), modifier = Modifier.weight(1f))
                        TextButton(onClick = { zoomTarget = null }) { Text("收起") }
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White)
                            .padding(12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(resId),
                            contentDescription = label,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Text(
                        "可截图后在对应 App 中扫一扫识别",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun SponsorQrCard(
    title: String,
    resId: Int,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .clickable(onClick = onClick)
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.White)
                .padding(6.dp),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(resId),
                contentDescription = title,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(accent))
            Text(title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun AboutLine(label: String, value: String, onClick: (() -> Unit)?) {
    val extra = shuaColors
    Row(
        Modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onClick)
                else Modifier
            )
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(64.dp)
        )
        Text(
            value,
            style = MaterialTheme.typography.labelMedium,
            color = if (onClick != null) extra.terracotta else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        if (onClick != null) {
            Icon(
                if (value.contains("@")) Icons.Filled.Email else Icons.Filled.Link,
                contentDescription = null,
                modifier = Modifier.size(13.dp),
                tint = extra.terracotta
            )
        }
    }
}

@Composable
private fun ConfirmDialog(
    title: String,
    text: String,
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(title, style = serifTitle(17.sp, FontWeight.Medium)) },
        text = { Text(text, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(confirmText, color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun ProviderCard(
    provider: LlmProvider,
    testResult: SettingsViewModel.TestResult?,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onSetPrimary: () -> Unit,
    onToggleEnabled: () -> Unit,
    onTest: () -> Unit
) {
    val extra = shuaColors
    PaperCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            provider.name.ifBlank { "未命名" },
                            style = serifTitle(14.sp, FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (provider.isPrimary) {
                            Spacer(Modifier.width(6.dp))
                            SemanticChip("主部", ChipTone.Brand)
                        }
                        if (!provider.enabled) {
                            Spacer(Modifier.width(6.dp))
                            SemanticChip("已停用", ChipTone.Neutral)
                        }
                        if (provider.openCodeHeaderEnabled) {
                            Spacer(Modifier.width(6.dp))
                            SemanticChip("OpenCode", ChipTone.Neutral)
                        }
                        if (!provider.requestParamsJson.isNullOrBlank()) {
                            Spacer(Modifier.width(6.dp))
                            SemanticChip("自定义参数", ChipTone.Neutral)
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "${provider.model} @ ${provider.baseUrl.removePrefix("https://").take(28)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = provider.enabled,
                    onCheckedChange = { onToggleEnabled() },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        checkedTrackColor = MaterialTheme.colorScheme.primary
                    )
                )
            }
            testResult?.let { tr ->
                if (!tr.testing) {
                    Text(
                        tr.message.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (tr.ok == true) extra.terracotta else extra.sage
                    )
                } else {
                    Text(
                        "测试中…",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onEdit) { Text("编辑", style = MaterialTheme.typography.labelMedium) }
                TextButton(onClick = onTest) { Text("测试", style = MaterialTheme.typography.labelMedium) }
                if (!provider.isPrimary) {
                    TextButton(onClick = onSetPrimary) { Text("设为主部", style = MaterialTheme.typography.labelMedium) }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDelete) {
                    Text("删除", style = MaterialTheme.typography.labelMedium, color = extra.sage)
                }
            }
        }
    }
}

@Composable
private fun ProviderEditDialog(
    initial: LlmProvider,
    onDismiss: () -> Unit,
    onSave: (LlmProvider) -> Unit
) {
    var name by remember { mutableStateOf(initial.name) }
    var baseUrl by remember { mutableStateOf(initial.baseUrl) }
    var apiKey by remember { mutableStateOf(initial.apiKey) }
    var model by remember { mutableStateOf(initial.model) }
    var openCodeEnabled by remember { mutableStateOf(initial.openCodeHeaderEnabled) }
    var openCodeUa by remember { mutableStateOf(initial.openCodeUserAgent.orEmpty()) }
    var requestParamsJson by remember(initial.id) { mutableStateOf(initial.requestParamsJson) }
    var showParamsDialog by remember { mutableStateOf(false) }
    var showKey by remember { mutableStateOf(false) }
    val extra = shuaColors

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                if (initial.id == 0L) "添加模型" else "编辑模型",
                style = serifTitle(17.sp, FontWeight.Medium)
            )
        },
        text = {
            Column(
                Modifier
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("名称（如：吏部·DeepSeek）") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)
                )
                OutlinedTextField(
                    value = baseUrl, onValueChange = { baseUrl = it },
                    label = { Text("Base URL") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("API Key") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    visualTransformation = if (showKey) androidx.compose.ui.text.input.VisualTransformation.None
                    else PasswordVisualTransformation(),
                    trailingIcon = {
                        TextButton(onClick = { showKey = !showKey }) { Text(if (showKey) "隐藏" else "显示") }
                    }
                )
                OutlinedTextField(
                    value = model, onValueChange = { model = it },
                    label = { Text("模型名（如 deepseek-chat）") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { openCodeEnabled = !openCodeEnabled }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "启用 OpenCode 请求头",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = openCodeEnabled,
                        onCheckedChange = { openCodeEnabled = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                            checkedTrackColor = MaterialTheme.colorScheme.primary
                        )
                    )
                }
                if (openCodeEnabled) {
                    OutlinedTextField(
                        value = openCodeUa,
                        onValueChange = { openCodeUa = it },
                        label = { Text("User-Agent（可选）") },
                        placeholder = { Text(com.examhelper.shua.data.llm.LlmClient.DEFAULT_OPENCODE_USER_AGENT) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )
                }
                val isKimiFixed = com.examhelper.shua.data.llm.LlmClient.requiresFixedOrOmittedTemperature(model)
                val customized = !requestParamsJson.isNullOrBlank()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                        .clickable { showParamsDialog = true }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("自定义请求参数", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            if (isKimiFixed) "Kimi 模型默认自动省略 temperature"
                            else "配置 JSON 请求体参数（如 temperature / top_p）",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        if (customized) "已自定义 ›" else "默认 ›",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (customized) extra.terracotta else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        initial.copy(
                            name = name.trim(),
                            baseUrl = baseUrl.trim().removeSuffix("/"),
                            apiKey = apiKey.trim(),
                            model = model.trim(),
                            openCodeHeaderEnabled = openCodeEnabled,
                            openCodeUserAgent = openCodeUa.trim().takeIf { it.isNotEmpty() },
                            requestParamsJson = requestParamsJson?.trim()?.takeIf { it.isNotEmpty() }
                        )
                    )
                },
                enabled = name.isNotBlank() && baseUrl.isNotBlank() &&
                    apiKey.isNotBlank() && model.isNotBlank(),
                shape = RoundedCornerShape(12.dp)
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )

    if (showParamsDialog) {
        RequestParamsConfigDialog(
            model = model,
            defaultTemperature = initial.temperature,
            currentParamsJson = requestParamsJson,
            onDismiss = { showParamsDialog = false },
            onResetDefault = {
                requestParamsJson = null
                showParamsDialog = false
            },
            onApply = { updated ->
                requestParamsJson = updated
                showParamsDialog = false
            }
        )
    }
}

@Composable
private fun RequestParamsConfigDialog(
    model: String,
    defaultTemperature: Float,
    currentParamsJson: String?,
    onDismiss: () -> Unit,
    onResetDefault: () -> Unit,
    onApply: (String?) -> Unit
) {
    val defaultTemplate = remember(model, defaultTemperature) {
        com.examhelper.shua.data.llm.LlmClient.defaultRequestParamsTemplate(model, defaultTemperature)
    }
    var draft by remember(currentParamsJson, defaultTemplate) {
        mutableStateOf(currentParamsJson?.takeIf { it.isNotBlank() } ?: defaultTemplate)
    }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val extra = shuaColors

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("自定义请求参数", style = serifTitle(17.sp, FontWeight.Medium)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "JSON 对象格式，会合并到请求体；任意字段设为 null 表示不传该字段（如 \"temperature\": null、\"top_p\": 0.9、\"max_tokens\": 4096）。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = draft,
                    onValueChange = {
                        draft = it
                        errorMsg = null
                    },
                    label = { Text("请求参数 JSON") },
                    textStyle = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                    ),
                    minLines = 6,
                    maxLines = 12,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
                errorMsg?.let { err ->
                    Text(err, style = MaterialTheme.typography.labelSmall, color = extra.sage)
                }
                TextButton(
                    onClick = onResetDefault,
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                ) {
                    Text("恢复默认", style = MaterialTheme.typography.labelMedium, color = extra.amber)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = draft.trim()
                    if (trimmed.isEmpty()) {
                        onResetDefault()
                        return@Button
                    }
                    com.examhelper.shua.data.llm.LlmClient.parseCustomRequestParams(trimmed).fold(
                        onSuccess = { onApply(trimmed) },
                        onFailure = { e -> errorMsg = "JSON 格式有误：${e.message ?: "请检查括号与引号"}" }
                    )
                },
                shape = RoundedCornerShape(12.dp)
            ) { Text("应用") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
