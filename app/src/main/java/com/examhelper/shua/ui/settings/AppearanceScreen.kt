package com.examhelper.shua.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.FontDownload
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.examhelper.shua.data.storage.ThemeAssetStore
import com.examhelper.shua.ui.sound.Haptics
import com.examhelper.shua.ui.theme.ChipTone
import com.examhelper.shua.ui.theme.CompactTopBar
import com.examhelper.shua.ui.theme.CustomThemeConfig
import com.examhelper.shua.ui.theme.MonoText
import com.examhelper.shua.ui.theme.PaperCard
import com.examhelper.shua.ui.theme.SectionLabel
import com.examhelper.shua.ui.theme.SemanticChip
import com.examhelper.shua.ui.theme.UiStyle
import com.examhelper.shua.ui.theme.formatHexColor
import com.examhelper.shua.ui.theme.parseHexColor
import com.examhelper.shua.ui.theme.safeBottomPadding
import com.examhelper.shua.ui.theme.safeTopPadding
import com.examhelper.shua.ui.theme.serifTitle
import com.examhelper.shua.ui.theme.shuaColors
import com.examhelper.shua.ui.theme.themeSpec
import kotlin.math.roundToInt

@Composable
fun AppearanceScreen(onBack: () -> Unit) {
    val vm: AppearanceViewModel = viewModel()
    val ui by vm.ui.collectAsState()
    val message by vm.message.collectAsState()
    val extra = shuaColors
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            vm.consumeMessage()
        }
    }

    var editingColorTarget by remember { mutableStateOf<ColorFieldSpec?>(null) }
    var showJsonDialog by remember { mutableStateOf(false) }
    var showSaveDialog by remember { mutableStateOf(false) }

    val bgPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> vm.importBackgroundImage(uri) }

    val fontPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> vm.importCustomFont(uri) }

    val exportThemeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri -> vm.exportThemePackage(uri) }

    val importThemeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> vm.importThemePackage(uri) }

    Box(Modifier.fillMaxSize().safeTopPadding(8.dp).safeBottomPadding(8.dp)) {
        Column(Modifier.fillMaxSize()) {
            CompactTopBar(title = "外观与主题", onBack = onBack)

            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. 深浅色模式
                item { SectionLabel("深浅色模式") }
                item {
                    PaperCard(Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                Triple(null, "跟随系统", ui.darkMode == null),
                                Triple(false, "日间", ui.darkMode == false),
                                Triple(true, "夜间", ui.darkMode == true)
                            ).forEach { (value, label, selected) ->
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        Haptics.tap()
                                        vm.setDarkMode(value)
                                    },
                                    label = { Text(label) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                // 2. 8 款预设主题
                item { SectionLabel("预设主题（8 款）") }
                item {
                    PaperCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val rows = UiStyle.entries.chunked(2)
                            rows.forEach { row ->
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    row.forEach { style ->
                                        UiStylePreviewCard(
                                            style = style,
                                            isDark = extra.isDark,
                                            selected = !ui.customThemeEnabled && ui.uiStyle == style,
                                            onClick = {
                                                Haptics.tap()
                                                vm.selectPreset(style)
                                            },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    if (row.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }

                // 3. 实时预览与自定义总开关
                item { SectionLabel("主题深度自定义") }
                item {
                    PaperCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            LiveThemePreviewStrip()
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "启用自定义主题",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        if (ui.customThemeEnabled) "当前正在使用：${ui.customTheme.name}"
                                        else "开启后覆盖预设配色、材质、圆角、字体与背景",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = ui.customThemeEnabled,
                                    onCheckedChange = {
                                        Haptics.tap()
                                        vm.setCustomThemeEnabled(it)
                                    }
                                )
                            }
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        Haptics.tap()
                                        vm.generateFromCurrentPreset()
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp)
                                ) { Text("从当前预设生成", textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
                                TextButton(
                                    onClick = {
                                        Haptics.tap()
                                        vm.resetCustomTheme()
                                    }
                                ) { Text("还原默认") }
                            }
                        }
                    }
                }

                // 4. 配色定制
                item { SectionLabel("配色定制（日间核心色板）") }
                item {
                    val cfg = ui.customTheme
                    val fields = listOf(
                        ColorFieldSpec("主色", cfg.primaryHex) { hex -> vm.updateCustom { it.copy(primaryHex = hex) } },
                        ColorFieldSpec("画布底色", cfg.canvasHex) { hex -> vm.updateCustom { it.copy(canvasHex = hex) } },
                        ColorFieldSpec("卡片表面", cfg.surfaceHex) { hex -> vm.updateCustom { it.copy(surfaceHex = hex) } },
                        ColorFieldSpec("正文墨色", cfg.inkHex) { hex -> vm.updateCustom { it.copy(inkHex = hex) } },
                        ColorFieldSpec("答对语义色", cfg.verdantHex) { hex -> vm.updateCustom { it.copy(verdantHex = hex) } },
                        ColorFieldSpec("答错语义色", cfg.errorHex) { hex -> vm.updateCustom { it.copy(errorHex = hex) } },
                        ColorFieldSpec("强调/警示色", cfg.amberHex) { hex -> vm.updateCustom { it.copy(amberHex = hex) } },
                        ColorFieldSpec("描边色", cfg.borderHex) { hex -> vm.updateCustom { it.copy(borderHex = hex) } }
                    )
                    PaperCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            fields.chunked(2).forEach { pair ->
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    pair.forEach { spec ->
                                        ColorSwatchTile(
                                            label = spec.label,
                                            hex = spec.hex,
                                            onClick = { editingColorTarget = spec },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 5. 材质与结构
                item { SectionLabel("材质与结构") }
                item {
                    val cfg = ui.customTheme
                    PaperCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            AppearanceSwitchRow("液态玻璃质感", "卡片与悬浮栏叠加柔光半透材质", cfg.useGlass) { v ->
                                vm.updateCustom { it.copy(useGlass = v, flatSurface = if (v) false else it.flatSurface) }
                            }
                            AppearanceSwitchRow("零阴影平面线框", "适合极简/墨水屏风格", cfg.flatSurface) { v ->
                                vm.updateCustom { it.copy(flatSurface = v, useGlass = if (v) false else it.useGlass) }
                            }
                            AppearanceSwitchRow("通栏贴底顶/底栏", "关闭时使用悬浮圆角顶栏与胶囊 Dock", cfg.dockedChrome) { v ->
                                vm.updateCustom { it.copy(dockedChrome = v) }
                            }
                            HorizontalDivider(Modifier.padding(vertical = 4.dp), color = extra.creamLine)
                            AppearanceSlider("卡片圆角", "${cfg.cardRadiusDp.roundToInt()} dp", cfg.cardRadiusDp, 0f..32f) { v ->
                                vm.updateCustom { it.copy(cardRadiusDp = v) }
                            }
                            AppearanceSlider("标签圆角", "${cfg.chipRadiusDp.roundToInt()} dp", cfg.chipRadiusDp, 0f..20f) { v ->
                                vm.updateCustom { it.copy(chipRadiusDp = v) }
                            }
                            AppearanceSlider("描边宽度", "%.1f dp".format(cfg.borderWidthDp), cfg.borderWidthDp, 0f..3f) { v ->
                                vm.updateCustom { it.copy(borderWidthDp = v) }
                            }
                            AppearanceSlider("顶部氛围光", "${(cfg.topGlowAlpha * 100).roundToInt()}%", cfg.topGlowAlpha, 0f..0.25f) { v ->
                                vm.updateCustom { it.copy(topGlowAlpha = v) }
                            }
                            AppearanceSlider("玻璃透光度", "${(cfg.glassAlpha * 100).roundToInt()}%", cfg.glassAlpha, 0.45f..1f) { v ->
                                vm.updateCustom { it.copy(glassAlpha = v) }
                            }
                        }
                    }
                }

                // 6. 字体设置
                item { SectionLabel("字体设置") }
                item {
                    val cfg = ui.customTheme
                    val hasCustomFont = !cfg.customFontFile.isNullOrBlank()
                    PaperCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("标题字体", style = MaterialTheme.typography.labelLarge)
                            FontModeRow(
                                selected = cfg.titleFontMode,
                                hasCustomFont = hasCustomFont,
                                onSelect = { mode -> vm.updateCustom { it.copy(titleFontMode = mode) } }
                            )
                            Text("正文字体", style = MaterialTheme.typography.labelLarge)
                            FontModeRow(
                                selected = cfg.bodyFontMode,
                                hasCustomFont = hasCustomFont,
                                onSelect = { mode -> vm.updateCustom { it.copy(bodyFontMode = mode) } }
                            )
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = { fontPicker.launch(arrayOf("*/*")) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Filled.FontDownload, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (hasCustomFont) "更换 .ttf/.otf" else "导入 .ttf/.otf")
                                }
                                if (hasCustomFont) {
                                    TextButton(onClick = { vm.clearCustomFont() }) {
                                        Text("清除", color = extra.sage)
                                    }
                                }
                            }
                            cfg.customFontFile?.let { f ->
                                Text(
                                    "已加载字体：$f",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // 7. 背景图片
                item { SectionLabel("背景图片") }
                item {
                    val cfg = ui.customTheme
                    val bgFile = remember(cfg.backgroundImageFile) {
                        ThemeAssetStore.resolveBackgroundFile(context, cfg.backgroundImageFile)
                    }
                    PaperCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (bgFile != null) {
                                AsyncImage(
                                    model = bgFile,
                                    contentDescription = "背景预览",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(92.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .border(1.dp, extra.creamLineStrong, RoundedCornerShape(12.dp))
                                )
                            }
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = { bgPicker.launch(arrayOf("image/*")) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Filled.Image, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (bgFile != null) "更换背景图片" else "选择背景图片")
                                }
                                if (bgFile != null) {
                                    TextButton(onClick = { vm.clearBackgroundImage() }) {
                                        Text("清除", color = extra.sage)
                                    }
                                }
                            }
                            AppearanceSlider("背景透明度", "${(cfg.backgroundAlpha * 100).roundToInt()}%", cfg.backgroundAlpha, 0f..0.8f) { v ->
                                vm.updateCustom { it.copy(backgroundAlpha = v) }
                            }
                            AppearanceSlider(
                                if (Build.VERSION.SDK_INT >= 31) "背景模糊度" else "背景模糊度（需 Android 12+）",
                                "${cfg.backgroundBlurDp.roundToInt()} dp",
                                cfg.backgroundBlurDp,
                                0f..28f
                            ) { v -> vm.updateCustom { it.copy(backgroundBlurDp = v) } }
                            AppearanceSlider("文字保护遮罩", "${(cfg.backgroundScrimAlpha * 100).roundToInt()}%", cfg.backgroundScrimAlpha, 0f..0.75f) { v ->
                                vm.updateCustom { it.copy(backgroundScrimAlpha = v) }
                            }
                        }
                    }
                }

                // 8. 源码、方案与文件迁移
                item { SectionLabel("源码、方案与导出") }
                item {
                    PaperCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { showJsonDialog = true },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Filled.Code, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("编辑 JSON")
                                }
                                Button(
                                    onClick = { showSaveDialog = true },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Filled.Save, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("保存方案")
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { exportThemeLauncher.launch(vm.suggestedThemeFileName()) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("导出 .shuatheme", textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                }
                                OutlinedButton(
                                    onClick = { importThemeLauncher.launch(arrayOf("*/*")) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Filled.FileOpen, null, Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("导入主题", maxLines = 1)
                                }
                            }
                            if (ui.savedCustomThemes.isNotEmpty()) {
                                HorizontalDivider(color = extra.creamLine)
                                Text("已保存方案", style = MaterialTheme.typography.labelLarge)
                                ui.savedCustomThemes.forEach { preset ->
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                                            .clickable { vm.applySavedPreset(preset) }
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            Modifier
                                                .size(18.dp)
                                                .clip(CircleShape)
                                                .background(parseHexColor(preset.primaryHex) ?: extra.terracotta)
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            preset.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        IconButton(
                                            onClick = { vm.deleteSavedPreset(preset.id) },
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(
                                                Icons.Filled.Delete,
                                                contentDescription = "删除方案",
                                                tint = extra.sage,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            Text(
                                "提示：自定义主题（含配图与字体）会随设置页的「.shua 学习包导出」一并备份迁移。",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp))
    }

    editingColorTarget?.let { target ->
        HexColorDialog(
            label = target.label,
            initialHex = target.hex,
            onDismiss = { editingColorTarget = null },
            onConfirm = { newHex ->
                target.onApply(newHex)
                editingColorTarget = null
            }
        )
    }

    if (showJsonDialog) {
        ThemeJsonEditorDialog(
            initialJson = ui.customTheme.toPrettyJson(),
            onDismiss = { showJsonDialog = false },
            onApply = { raw ->
                vm.applyJson(raw).onSuccess { showJsonDialog = false }
            }
        )
    }

    if (showSaveDialog) {
        var name by remember { mutableStateOf(ui.customTheme.name) }
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("保存自定义方案", style = serifTitle(17.sp, FontWeight.Medium)) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    label = { Text("方案名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        vm.savePreset(name)
                        showSaveDialog = false
                    },
                    shape = RoundedCornerShape(12.dp)
                ) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showSaveDialog = false }) { Text("取消") } }
        )
    }
}

private data class ColorFieldSpec(
    val label: String,
    val hex: String,
    val onApply: (String) -> Unit
)

@Composable
private fun LiveThemePreviewStrip() {
    val extra = shuaColors
    val shape = RoundedCornerShape(extra.cardRadius.coerceIn(4.dp, 24.dp))
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.background)
            .border(extra.borderWidth, extra.creamLineStrong, shape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("实时预览 · 刷了个题", style = serifTitle(15.sp, FontWeight.SemiBold))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                SemanticChip("答对", ChipTone.Verdant)
                SemanticChip("待改", ChipTone.Sage)
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                "正文字体与圆角将立即应用于全站页面",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(extra.chipRadius))
                    .background(MaterialTheme.colorScheme.primary)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text("主按钮", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimary)
            }
        }
    }
}

@Composable
private fun ColorSwatchTile(
    label: String,
    hex: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val color = parseHexColor(hex) ?: MaterialTheme.colorScheme.primary
    Row(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(color)
                .border(1.dp, shuaColors.creamLineStrong, CircleShape)
        )
        Spacer(Modifier.width(8.dp))
        Column {
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            Text(hex.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AppearanceSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun AppearanceSlider(
    title: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            MonoText(valueText, color = shuaColors.terracotta)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            modifier = Modifier.fillMaxWidth().height(26.dp)
        )
    }
}

@Composable
private fun FontModeRow(
    selected: String,
    hasCustomFont: Boolean,
    onSelect: (String) -> Unit
) {
    val options = buildList {
        add(CustomThemeConfig.FONT_SANS to "无衬线")
        add(CustomThemeConfig.FONT_SERIF to "衬线")
        add(CustomThemeConfig.FONT_MONO to "等宽")
        if (hasCustomFont) add(CustomThemeConfig.FONT_CUSTOM to "自定义")
    }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { (mode, label) ->
            FilterChip(
                selected = selected == mode,
                onClick = {
                    Haptics.tap()
                    onSelect(mode)
                },
                label = { Text(label) }
            )
        }
    }
}

@Composable
private fun HexColorDialog(
    label: String,
    initialHex: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var draft by remember(initialHex) { mutableStateOf(initialHex.uppercase()) }
    val parsed = parseHexColor(draft)
    val quickPalette = listOf(
        "#E86A92", "#F48FB1", "#D97757", "#E89B3C",
        "#2E66B8", "#1E523A", "#7C5CBF", "#1A1A1A",
        "#FFF6F9", "#FFFBF0", "#F7F4EC", "#FFFFFF"
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("设置 $label", style = serifTitle(17.sp, FontWeight.Medium)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it.take(9) },
                    label = { Text("Hex 色码（如 #E86A92）") },
                    singleLine = true,
                    isError = parsed == null,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    quickPalette.forEach { hex ->
                        val c = parseHexColor(hex) ?: Color.Gray
                        Box(
                            Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(c)
                                .border(1.5.dp, if (draft.equals(hex, true)) MaterialTheme.colorScheme.primary else shuaColors.creamLineStrong, CircleShape)
                                .clickable { draft = hex }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { parsed?.let { onConfirm(formatHexColor(it)) } },
                enabled = parsed != null,
                shape = RoundedCornerShape(12.dp)
            ) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun ThemeJsonEditorDialog(
    initialJson: String,
    onDismiss: () -> Unit,
    onApply: (String) -> Unit
) {
    val context = LocalContext.current
    var draft by remember(initialJson) { mutableStateOf(initialJson) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("编辑 Token JSON 源码", style = serifTitle(17.sp, FontWeight.Medium)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = {
                        draft = it
                        errorMsg = null
                    },
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    minLines = 8,
                    maxLines = 14,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
                errorMsg?.let { err ->
                    Text(err, style = MaterialTheme.typography.labelSmall, color = shuaColors.sage)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        CustomThemeConfig.fromJson(draft).fold(
                            onSuccess = { draft = it.toPrettyJson(); errorMsg = null },
                            onFailure = { errorMsg = "JSON 解析失败：${it.message?.take(60)}" }
                        )
                    }) { Text("格式化") }
                    TextButton(onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("theme.json", draft))
                    }) { Text("复制") }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    CustomThemeConfig.fromJson(draft).fold(
                        onSuccess = { onApply(it.toPrettyJson()) },
                        onFailure = { errorMsg = "JSON 格式有误：${it.message?.take(80)}" }
                    )
                },
                shape = RoundedCornerShape(12.dp)
            ) { Text("应用") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
internal fun UiStylePreviewCard(
    style: UiStyle,
    isDark: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val spec = remember(style, isDark) { themeSpec(style, isDark) }
    val p = spec.extra
    val cs = spec.colorScheme
    val cardShape = RoundedCornerShape(p.cardRadius.coerceIn(4.dp, 16.dp))
    val borderColor = if (selected) MaterialTheme.colorScheme.primary else shuaColors.creamLineStrong
    val borderWidth = if (selected) 2.dp else 1.dp

    Column(
        modifier
            .clip(cardShape)
            .background(cs.background)
            .border(borderWidth, borderColor, cardShape)
            .clickable(onClick = onClick)
            .padding(8.dp)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .height(48.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            if (p.dockedChrome) {
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Box(Modifier.width(24.dp).height(4.dp).background(p.ink, RoundedCornerShape(2.dp)))
                        Box(Modifier.size(5.dp).background(p.terracotta, CircleShape))
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(p.creamLineStrong))
                }
            } else {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(cs.surface)
                        .border(0.75.dp, p.creamLineStrong, RoundedCornerShape(4.dp))
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Box(Modifier.width(20.dp).height(3.dp).background(p.ink, RoundedCornerShape(1.dp)))
                }
            }

            val miniCardShape = RoundedCornerShape((p.cardRadius / 3f).coerceIn(2.dp, 6.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(18.dp)
                    .clip(miniCardShape)
                    .background(cs.surface)
                    .border(0.75.dp, if (p.flatSurface) p.creamLineStrong else p.creamLine, miniCardShape)
                    .padding(horizontal = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(Modifier.width(34.dp).height(4.dp).background(p.inkSoft.copy(alpha = 0.7f), RoundedCornerShape(2.dp)))
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Box(Modifier.size(6.dp).background(p.terracotta, CircleShape))
                    Box(Modifier.size(6.dp).background(p.verdant, CircleShape))
                }
            }

            if (p.dockedChrome) {
                Column(Modifier.fillMaxWidth()) {
                    Box(Modifier.fillMaxWidth().height(1.dp).background(p.creamLineStrong))
                    Row(
                        Modifier.fillMaxWidth().background(cs.surface).padding(horizontal = 8.dp, vertical = 3.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Box(Modifier.width(12.dp).height(2.5.dp).background(p.terracottaDeep, RoundedCornerShape(1.dp)))
                        Box(Modifier.width(10.dp).height(2.5.dp).background(p.inkFaint.copy(alpha = 0.5f), RoundedCornerShape(1.dp)))
                        Box(Modifier.width(10.dp).height(2.5.dp).background(p.inkFaint.copy(alpha = 0.5f), RoundedCornerShape(1.dp)))
                    }
                }
            } else {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp)
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(p.dockBgTop)
                        .border(0.75.dp, p.creamLineStrong, RoundedCornerShape(4.dp))
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Box(Modifier.width(14.dp).height(4.dp).background(p.terracotta.copy(alpha = 0.7f), RoundedCornerShape(2.dp)))
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                style.label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = p.titleFont,
                    fontWeight = FontWeight.SemiBold
                ),
                color = p.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (selected) {
                Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = "已选中",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
        Text(
            style.subtitle,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = p.inkSoft,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
