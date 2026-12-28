package com.examhelper.shua.ui.import_

import com.examhelper.shua.data.ingest.DocumentQuadGeometry

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.examhelper.shua.data.db.QuestionType
import com.examhelper.shua.data.llm.Prompts
import com.examhelper.shua.data.model.ParsedLine
import com.examhelper.shua.data.parse.FailedChunk
import com.examhelper.shua.data.parse.MissingAnswer
import com.examhelper.shua.data.parse.ParseReport
import com.examhelper.shua.ui.bank.typeLabel
import com.examhelper.shua.ui.theme.ChipTone
import com.examhelper.shua.ui.theme.CompactTopBar
import com.examhelper.shua.ui.theme.GlassSurface
import com.examhelper.shua.ui.theme.PaperCard
import com.examhelper.shua.ui.theme.QuestionNumberBadge
import com.examhelper.shua.ui.theme.SectionLabel
import com.examhelper.shua.ui.theme.SemanticChip
import com.examhelper.shua.ui.theme.isCompactWidth
import com.examhelper.shua.ui.theme.safeBottomPadding
import com.examhelper.shua.ui.theme.safeTopPadding
import com.examhelper.shua.ui.theme.serifTitle
import com.examhelper.shua.ui.theme.shuaColors
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ImportScreen(
    jobId: String? = null,
    targetBankId: Long? = null,
    insertAt: Int? = null,
    insertChapter: String? = null,
    onDone: () -> Unit
) {
    val vm: ImportViewModel = viewModel()
    val state by vm.state.collectAsState()
    val context = LocalContext.current
    val extra = shuaColors
    // 复制提示词是「做完了但界面无变化」的操作，必须有可见反馈
    var promptCopied by remember { mutableStateOf(false) }
    var retry by remember { mutableStateOf<com.examhelper.shua.data.db.ImportJob?>(null) }
    retry?.let { job ->
        val failures = remember(job) { ParseReport.decode(job.parseReportJson).failedChunks }
        var selected by remember(job) { mutableStateOf(failures.map { it.chunkIndex }.toSet()) }
        AlertDialog(onDismissRequest={retry=null},
            title={Text("补齐未完成的分段？")},
            text={
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("完整结果会复用。断网、超时或取消时模型可能已处理请求，补发结果未知的分段可能再次收费。")
                    failures.forEach { failure ->
                        val i = failure.chunkIndex
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Checkbox(i in selected, { selected = if (it) selected+i else selected-i })
                            Text("第 ${i+1} 段 · ${failure.reason}",style=MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton={TextButton({
                retry=null
                vm.restart(job,confirmed=true,selected=selected.takeIf { failures.isNotEmpty() })
            },enabled=failures.isEmpty() || selected.isNotEmpty()) { Text("确认补发") }},
            dismissButton={TextButton({retry=null}) { Text("暂不补发") }})
    }
    var discardConfirm by remember { mutableStateOf(false) }
    var showNextActionDialog by remember { mutableStateOf(false) }
    var reportExpanded by remember(state.jobId, state.parseReport) { mutableStateOf(false) }
    LaunchedEffect(promptCopied) {
        if (promptCopied) {
            kotlinx.coroutines.delay(4000)
            promptCopied = false
        }
    }

    LaunchedEffect(jobId, targetBankId, insertAt, insertChapter) {
        when {
            jobId != null -> vm.resumeJob(jobId)
            targetBankId != null && insertAt != null -> vm.prepareInsertTarget(targetBankId, insertAt, insertChapter)
            targetBankId != null -> vm.prepareTarget(targetBankId)
        }
    }

    var cameraUri by remember { mutableStateOf<Uri?>(null) }

    val notifPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            // flags 必须是 FLAG_GRANT_READ_URI_PERMISSION；传 0 拿不到持久读权限，
            // 进程被系统回收后 WorkManager 再跑这个 uri 会 SecurityException。
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val name = queryName(context, uri)
            vm.filePicked(uri, name)
        }
    }

    val batchFilePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            val items = uris.map { uri ->
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
                uri to queryName(context, uri)
            }
            vm.filesPicked(items)
        }
    }

    val multiImagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            val names = uris.map { uri ->
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
                queryName(context, uri)
            }
            vm.addImages(uris, names)
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = cameraUri
        if (ok && uri != null) vm.addImages(listOf(uri), listOf("拍照导入.jpg"))
    }

    val jsonPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importBankFile(uri)
    }

    val pdfExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        if (uri != null) vm.confirmImagesAndNext(exportPdfUri = uri)
    }

    LaunchedEffect(state.notice) {
        val msg = state.notice ?: return@LaunchedEffect
        android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_LONG).show()
        vm.clearNotice()
    }

    if (state.stage == ImportViewModel.Stage.CAMERA_CAPTURE) {
        androidx.activity.compose.BackHandler { vm.finishCameraCapture() }
        val lastPage = state.imagePages.lastOrNull()
        ScanCameraScreen(
            capturedCount = state.imagePages.size,
            lastPreviewModel = lastPage?.processedThumbPath ?: lastPage?.previewPath ?: lastPage?.uri,
            onPhotoCaptured = { uri, name ->
                vm.addImages(listOf(uri), listOf(name), stayInCamera = true)
            },
            onPickFromGallery = {
                multiImagePicker.launch(arrayOf("image/*"))
            },
            onDone = vm::finishCameraCapture,
            onBack = vm::finishCameraCapture
        )
        return
    }

    Column(Modifier.fillMaxSize().safeTopPadding().safeBottomPadding(minBottom = 6.dp)) {
        CompactTopBar(
            title = when (state.stage) {
                ImportViewModel.Stage.IDLE -> when {
                    state.isInsertMode -> "批量新增"
                    state.targetBankId != null -> "继续添加题目"
                    else -> "导入题库"
                }
                ImportViewModel.Stage.IMAGE_REVIEW -> "多图整理与扫描增强"
                ImportViewModel.Stage.CHOOSING_PARSE -> "选择解析方式"
                ImportViewModel.Stage.RUNNING -> "解析中"
                else -> if (state.isInsertMode) "选择要导入的题目" else "确认导入"
            },
            onBack = onDone
        )

        when (state.stage) {
            ImportViewModel.Stage.CAMERA_CAPTURE -> Unit
            ImportViewModel.Stage.IDLE -> Column(
                Modifier.fillMaxSize().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!state.isInsertMode) {
                    val history by vm.activeJobs.collectAsState()
                    history.firstOrNull {
                        it.targetBankId == targetBankId && it.stage in listOf("FAILED", "CANCELED") &&
                            !it.id.startsWith(com.examhelper.shua.data.importjob.ImportPipelineWorker.INSERT_JOB_PREFIX) &&
                            System.currentTimeMillis() - it.createdAt in 0L..604800000L
                    }?.let { previous ->
                        TextButton(onClick = { vm.resumeJob(previous.id) }) {
                            Text("查看上次中断的导入 · ${previous.sourceName}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    OutlinedTextField(
                        value = state.bankName,
                        onValueChange = vm::updateBankName,
                        enabled = state.targetBankId == null,
                        label = { Text(if (state.targetBankId != null) "追加到题库" else "题库名称（可选）") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp)
                    )
                }
                PrimaryAction("选择文件 · PDF / docx / doc / pptx / md / 图片", extra.terracotta) {
                    runCatching {
                        if (android.os.Build.VERSION.SDK_INT >= 33) {
                            notifPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                    // 不同 ROM/云盘给 docx、.md、.txt 的 MIME 极不统一。继续按
                    // MIME 白名单过滤会把文件直接置灰；这里打开全部文件，由
                    // DocumentIngestor 再做扩展名 + MIME + 文件头校验并给出可行动错误。
                    filePicker.launch(arrayOf("*/*"))
                }
                SecondaryAction("选择多个文件批量导入", Modifier.fillMaxWidth()) {
                    runCatching {
                        if (android.os.Build.VERSION.SDK_INT >= 33) {
                            notifPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                    batchFilePicker.launch(arrayOf("*/*"))
                }
                val stackActions = isCompactWidth() || LocalDensity.current.fontScale >= 1.25f
                if (stackActions) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SecondaryAction("拍照 / 多图扫描", Modifier.fillMaxWidth()) {
                            runCatching {
                                if (android.os.Build.VERSION.SDK_INT >= 33) {
                                    notifPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                }
                            }
                            vm.openCameraCapture()
                        }
                        SecondaryAction("导入 .json / .qbk", Modifier.fillMaxWidth()) {
                            // 各家文件管理器给 .json/.qbk 报的 MIME 不统一，放开类型避免文件变灰选不中
                            jsonPicker.launch(
                                arrayOf("application/json", "text/plain", "application/octet-stream", "application/zip", "*/*")
                            )
                        }
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SecondaryAction("拍照 / 多图扫描", Modifier.weight(1f)) {
                            runCatching {
                                if (android.os.Build.VERSION.SDK_INT >= 33) {
                                    notifPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                }
                            }
                            vm.openCameraCapture()
                        }
                        SecondaryAction("导入 .json / .qbk", Modifier.weight(1f)) {
                            // 各家文件管理器给 .json/.qbk 报的 MIME 不统一，放开类型避免文件变灰选不中
                            jsonPicker.launch(
                                arrayOf("application/json", "text/plain", "application/octet-stream", "application/zip", "*/*")
                            )
                        }
                    }
                }
                if (state.isInsertMode) {
                    OutlinedTextField(
                        value = state.pastedText,
                        onValueChange = vm::updatePastedText,
                        label = { Text("粘贴题目文本 / JSON") },
                        placeholder = {
                            Text(
                                "支持直接粘贴题干/选项/答案文本，或粘贴题库 JSON（自动识别）",
                                style = MaterialTheme.typography.bodySmall
                            )
                        },
                        modifier = Modifier.fillMaxWidth().weight(1f).heightIn(min = 140.dp),
                        shape = RoundedCornerShape(14.dp)
                    )
                    SecondaryAction(
                        "解析粘贴内容",
                        Modifier.fillMaxWidth(),
                        enabled = state.pastedText.isNotBlank()
                    ) { vm.submitPastedText() }
                } else {
                    // 没有电脑时不至于卡死：把格式规范复制给任意大模型，让它把 OCR 出来的
                    // 乱文本直接整理成可导入的 JSON，存成 .json 用「导入 .json」一步进来
                    SecondaryAction(
                        if (promptCopied) "已复制到剪贴板 ✓" else "复制格式化提示词给 AI",
                        Modifier.fillMaxWidth()
                    ) {
                        val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                            as android.content.ClipboardManager
                        cm.setPrimaryClip(
                            android.content.ClipData.newPlainText("题库格式化提示词", Prompts.JSON_CONVERT)
                        )
                        promptCopied = true
                    }
                    if (promptCopied) {
                        Text(
                            "已复制提示词，整理为 .json 后点击「导入 .json / .qbk」即可",
                            style = MaterialTheme.typography.labelSmall,
                            color = extra.terracottaDeep
                        )
                    }
                }
                state.error?.let { Text(it, color = extra.sage, style = MaterialTheme.typography.bodySmall) }
            }

            ImportViewModel.Stage.IMAGE_REVIEW -> Column(
                Modifier.fillMaxSize().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                PaperCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("扫描增强滤镜", style = serifTitle(14.sp, FontWeight.Medium), modifier = Modifier.weight(1f))
                            SemanticChip("${state.imagePages.size} 页", ChipTone.Brand)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ImportViewModel.ScanFilterMode.entries.forEach { mode ->
                                EngineTab(
                                    text = mode.label,
                                    selected = state.scanFilter == mode,
                                    modifier = Modifier.weight(1f)
                                ) { vm.setScanFilter(mode) }
                            }
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("自动纠偏与裁剪", style = MaterialTheme.typography.bodySmall)
                                Text(
                                    "拉正倾斜拍件并优化白底对比度；可点击单页微调四角",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.outline
                                )
                            }
                            Switch(checked = state.autoDewarp, onCheckedChange = vm::setAutoDewarp)
                        }
                    }
                }
                LazyColumn(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 6.dp)
                ) {
                    itemsIndexed(state.imagePages, key = { _, p -> p.id }) { idx, page ->
                        PaperCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { vm.openQuadEditor(page.id) }
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    Modifier
                                        .size(64.dp, 84.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                        .border(1.dp, extra.creamLineStrong, RoundedCornerShape(8.dp))
                                ) {
                                    AsyncImage(
                                        model = page.processedThumbPath ?: page.previewPath ?: page.uri,
                                        contentDescription = null,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Box(
                                        Modifier
                                            .align(Alignment.BottomCenter)
                                            .fillMaxWidth()
                                            .background(Color.Black.copy(alpha = 0.56f))
                                            .padding(vertical = 2.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            "编辑",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            color = Color.White
                                        )
                                    }
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        QuestionNumberBadge(idx + 1)
                                        Text(
                                            page.name,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        buildString {
                                            append(if (page.autoDetected) "已识别纸张边界" else "全图区域")
                                            if (page.qualityWarning.isNotEmpty()) append(" · " + page.qualityWarning)
                                            if (page.tilt != 0f && state.autoDewarp &&
                                                state.scanFilter != ImportViewModel.ScanFilterMode.ORIGINAL &&
                                                page.quad?.let { DocumentQuadGeometry.isNearFullFrame(it) } != false
                                            ) append(" · 纠偏 " + kotlin.math.abs(page.tilt) + "°")
                                            if (page.rotationDeg != 0) append(" · 旋转 ${page.rotationDeg}°")
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = extra.terracottaDeep
                                    )
                                    Row(
                                        Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(extra.terracottaSoft)
                                            .clickable { vm.openQuadEditor(page.id) }
                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            Icons.Filled.Crop,
                                            contentDescription = null,
                                            tint = extra.terracottaDeep,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            "框选 / 预览",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                            color = extra.terracottaDeep
                                        )
                                    }
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Row {
                                        IconButton(
                                            onClick = { vm.moveImagePage(idx, -1) },
                                            enabled = idx > 0,
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(Icons.Filled.ArrowUpward, "上移", modifier = Modifier.size(16.dp))
                                        }
                                        IconButton(
                                            onClick = { vm.moveImagePage(idx, 1) },
                                            enabled = idx < state.imagePages.lastIndex,
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(Icons.Filled.ArrowDownward, "下移", modifier = Modifier.size(16.dp))
                                        }
                                    }
                                    Row {
                                        IconButton(
                                            onClick = { vm.rotateImagePage(page.id) },
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(Icons.Filled.RotateRight, "旋转", modifier = Modifier.size(16.dp))
                                        }
                                        IconButton(
                                            onClick = { vm.removeImagePage(page.id) },
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(Icons.Filled.Close, "删除", modifier = Modifier.size(16.dp), tint = extra.sage)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { multiImagePicker.launch(arrayOf("image/*")) },
                        enabled = !state.processingImages,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Filled.AddPhotoAlternate, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("加图", style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = vm::openCameraCapture,
                        enabled = !state.processingImages,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Filled.AddAPhoto, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("连拍", style = MaterialTheme.typography.labelMedium)
                    }
                    Button(
                        onClick = { showNextActionDialog = true },
                        enabled = !state.processingImages && state.imagePages.isNotEmpty(),
                        modifier = Modifier.weight(1.7f).heightIn(min = 44.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = extra.terracotta)
                    ) {
                        if (state.processingImages) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            Spacer(Modifier.width(6.dp))
                            Text("扫描处理中…", style = MaterialTheme.typography.labelMedium)
                        } else {
                            Icon(Icons.Filled.Crop, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("下一步", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                TextButton(onClick = vm::clearImageReview, modifier = Modifier.fillMaxWidth(), enabled = !state.processingImages) {
                    Text("清空重选", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                state.error?.let { Text(it, color = extra.sage, style = MaterialTheme.typography.bodySmall) }
            }

            ImportViewModel.Stage.CHOOSING_PARSE -> Column(
                Modifier.fillMaxSize().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                state.exportNotice?.let { notice ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(extra.terracottaSoft)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "✓ $notice",
                            style = MaterialTheme.typography.labelMedium,
                            color = extra.terracottaDeep
                        )
                    }
                }
                if (!state.isInsertMode) {
                    OutlinedTextField(
                        value = state.bankName,
                        onValueChange = vm::updateBankName,
                        enabled = state.targetBankId == null,
                        label = { Text(if (state.targetBankId != null) "追加到题库" else "题库名称") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp)
                    )
                }
                // Markdown / 纯文本本来就有文字，不需要 OCR —— 这种情况下把引擎选择整块隐藏，
                // 否则用户会以为还要等一次「识别」，白担心一遍进度。
                val lower = state.sourceName.lowercase()
                val queueAllNonOcr = state.pendingQueue.isNotEmpty() && state.pendingQueue.all {
                    val n = it.displayName.lowercase()
                    n.endsWith(".md") || n.endsWith(".markdown") || n.endsWith(".txt") ||
                        n.endsWith(".text") || n.endsWith(".docx") || n.endsWith(".doc") ||
                        n.endsWith(".pptx") || n.endsWith(".xlsx") || n.endsWith(".csv") || n.endsWith(".tsv")
                }
                val isSpreadsheetSource = lower.endsWith(".xlsx") || lower.endsWith(".csv") || lower.endsWith(".tsv") ||
                    state.pendingQueue.any {
                        val n = it.displayName.lowercase()
                        n.endsWith(".xlsx") || n.endsWith(".csv") || n.endsWith(".tsv")
                    }
                val plainTextSource = state.pendingRawText != null || queueAllNonOcr ||
                    lower.endsWith(".md") || lower.endsWith(".markdown") ||
                    lower.endsWith(".txt") || lower.endsWith(".text") ||
                    lower.endsWith(".docx") || lower.endsWith(".doc") || lower.endsWith(".pptx") ||
                    lower.endsWith(".xlsx") || lower.endsWith(".csv") || lower.endsWith(".tsv")
                if (isSpreadsheetSource) {
                    PaperCard(
                        Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        container = extra.amberSoft,
                        borderColor = extra.amber.copy(alpha = 0.55f)
                    ) {
                        Text(
                            "非常规格式，可能无法解析出题目，如遇导入问题使用“复制提示词到电脑Agent”功能尝试解决",
                            style = MaterialTheme.typography.bodySmall,
                            color = extra.terracottaDeep,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }
                }
                if (state.pendingQueue.isNotEmpty()) {
                    PaperCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                "待串行导入队列（${state.pendingQueue.size} 项）",
                                style = serifTitle(14.sp, FontWeight.Medium),
                                color = extra.terracottaDeep
                            )
                            state.pendingQueue.forEach { item ->
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        item.displayName,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = { vm.removeQueueItem(item.id) },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Filled.Close, contentDescription = "移除", modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
                if (!plainTextSource) {
                    PaperCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("OCR 引擎", style = serifTitle(15.sp, FontWeight.Medium), modifier = Modifier.weight(1f))
                                SemanticChip(
                                    if (state.ocrEngine == "mlkit") "ML Kit" else
                                        if(state.rapidOcrConcurrency==0) "RapidOCR · 智能" else "RapidOCR · ${state.rapidOcrConcurrency} 路",
                                    ChipTone.Brand
                                )
                            }
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                EngineTab("ML Kit · 快", state.ocrEngine == "mlkit", Modifier.weight(1f)) { vm.setOcrEngine("mlkit") }
                                EngineTab("RapidOCR", state.ocrEngine == "rapidocr", Modifier.weight(1f)) { vm.setOcrEngine("rapidocr") }
                            }
                            if (state.ocrEngine != "mlkit") TierPicker(state.ocrTier, vm::setOcrTier, true)
                            if (state.ocrEngine != "mlkit" && state.rapidOcrConcurrency > 1) {
                                Text(
                                    "实验性 ${state.rapidOcrConcurrency} 路并发",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                                    when {
                                        state.pdfMode!=0 -> Unit
                                        state.checkingOcrCache -> Row(
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            CircularProgressIndicator(
                                                Modifier.size(14.dp),
                                                strokeWidth = 2.dp,
                                                color = extra.terracotta
                                            )
                                            Spacer(Modifier.width(7.dp))
                                            Text(
                                                "正在检查该文件是否有可复用的 OCR 结果…",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.outline
                                            )
                                        }
                                        state.reuseCachedOcr && state.cachedOcrAt != null -> {
                                            val cachedAt = state.cachedOcrAt
                                            Text(
                                                "将跳过 OCR，复用 ${formatCacheTime(cachedAt!!)} 的" +
                                                    " ${if (state.ocrEngine == "mlkit") "ML Kit" else "RapidOCR"} 结果。",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = extra.terracottaDeep
                                            )
                                        }
                                    }
                        }
                    }
                }
                val pdf = state.sourceName.contains(".pdf",true) || state.pendingQueue.any { it.displayName.contains(".pdf",true) }
                if(pdf || state.pendingImageBatchDir!=null || state.sourceName.substringAfterLast('.').lowercase() in listOf("jpg","jpeg","png","webp")) {
                    AdvancedOptions(pdf,state,vm)
                }
                if (state.pendingRawText == null) {
                    PaperCard(Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    "提取题目配图",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    "PDF 高清版面裁切 / Word 媒体提取（默认关闭）",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = state.extractImages,
                                onCheckedChange = vm::setExtractImages
                            )
                        }
                    }
                }
                PaperCard(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "AI解析时尝试去重",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                "不确保筛除全部重复题目，且有小概率误删，请知悉",
                                style = MaterialTheme.typography.labelSmall,
                                color = extra.amber
                            )
                        }
                        Switch(
                            checked = state.dedupOnImport,
                            onCheckedChange = vm::setDedupOnImport
                        )
                    }
                }
                val cacheDecisionPending =
                    state.checkingOcrCache || (state.cachedOcrAt != null && !state.ocrChoiceResolved)
                PrimaryAction(
                    "AI 智能解析（推荐 · 后台运行）",
                    extra.terracotta,
                    enabled = !cacheDecisionPending
                ) { vm.startPipeline("ai") }
                if (!state.providersReady) {
                    Text(
                        "尚未配置模型，请先到设置添加或改用离线解析",
                        style = MaterialTheme.typography.labelSmall,
                        color = extra.sage
                    )
                }
                SecondaryAction(
                    "离线快解析（规整文本）",
                    Modifier.fillMaxWidth(),
                    enabled = !cacheDecisionPending
                ) { vm.startPipeline("offline") }
                TextButton(onClick = vm::cancelChoosing, modifier = Modifier.fillMaxWidth()) {
                    Text("返回重选", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            ImportViewModel.Stage.RUNNING -> {
                val job = state.job
                Column(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), elevation = 10.dp) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(
                                    Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = extra.terracotta
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    when (job?.stage) {
                                        "INGEST" -> "正在识别文件（OCR）…"
                                        "PARSE" -> if (job.message?.contains("离线") == true) {
                                            "离线正则解析中"
                                        } else {
                                            "AI 后台解析中"
                                        }
                                        "FAILED" -> "解析失败"
                                        "CANCELED" -> "已取消"
                                        else -> "准备中…"
                                    },
                                    style = serifTitle(15.sp, FontWeight.Medium)
                                )
                            }
                            job?.message?.let {
                                Text(it.substringBefore('\n'), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if(it.contains('\n')) DetailText(it.substringAfter('\n'))
                            }
                            if (state.batchJobs.size > 1) {
                                val doneCnt = state.batchJobs.count { it.stage == "DONE" || it.stage == "FAILED" || it.stage == "CANCELED" }
                                Text(
                                    "批量队列：已完成 $doneCnt/${state.batchJobs.size} 个文件（全部完成后统一确认导入）",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = extra.terracottaDeep
                                )
                                state.batchJobs.forEach { bj ->
                                    val statusLabel = when (bj.stage) {
                                        "DONE" -> "已完成 · ${bj.parsedCount} 题"
                                        "FAILED" -> "失败"
                                        "CANCELED" -> "已取消"
                                        "PARSE" -> "解析中"
                                        else -> if (bj.id == job?.id) "识别中" else "排队中"
                                    }
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            bj.sourceName,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            statusLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (bj.stage == "FAILED") extra.sage else extra.terracottaDeep
                                        )
                                    }
                                }
                            }
                            if (job != null && job.totalUnits > 0) {
                                val total = job.totalUnits
                                val done = job.doneUnits
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                ) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth(done.toFloat() / total)
                                            .height(6.dp)
                                            .clip(CircleShape)
                                            .background(extra.terracotta)
                                    )
                                }
                                Text(
                                    if (job.stage == "INGEST") "识别进度 $done/$total 页" else "$done/$total 段 · 已解析 ${job.parsedCount} 题",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            // 解析也在花 token：不显示就等于把这次导入的一半开销藏起来了
                            if (job != null && job.cacheHitTokens + job.cacheMissTokens + job.outputTokens > 0) {
                                val cost = com.examhelper.shua.data.generate.Cost.yuan(
                                    job.cacheHitTokens, job.cacheMissTokens, job.outputTokens,
                                    state.providerModel
                                )
                                val hitPct = com.examhelper.shua.data.generate.Cost.hitRateOrNull(
                                    job.cacheHitTokens, job.cacheMissTokens
                                )
                                Text(
                                    "解析用量 ${com.examhelper.shua.data.generate.Cost.tokens(job.cacheHitTokens + job.cacheMissTokens + job.outputTokens)}" +
                                        " / 缓存命中 ${hitPct?.let { "$it%" } ?: "—"}" +
                                        (cost?.let { " / 参考成本 ${com.examhelper.shua.data.generate.Cost.format(it)} 元" }
                                            ?: " / 未知模型不计价"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = extra.amber
                                )
                            }
                            if (job?.stage == "FAILED") {
                                job.errorMessage?.let {
                                    Text(it, color = extra.sage, style = MaterialTheme.typography.labelSmall)
                                }
                                SecondaryAction("重试", Modifier.fillMaxWidth()) { retry=job }
                            } else {
                                // 取消后不留在「解析中」：取消本身就表示不想再等，
                                // 直接退回上一页（进度已落库，回来可继续）。
                                SecondaryAction("取消任务", Modifier.fillMaxWidth()) {
                                    vm.cancelJob { onDone() }
                                }
                            }
                        }
                    }
                    // 生成过程预览：模型正在写什么，一眼能看到。
                    // 固定高度 + 内部滚动，不铺满整页，也不让下方「已解析」列表跟着抖。
                    val tail = job?.streamTail
                    if (!tail.isNullOrBlank() && job?.stage in setOf("INGEST", "PARSE", "FAILED")) {
                        StreamPreviewCard(tail)
                    }
                    if (state.log.isNotEmpty()) {
                        state.log.takeLast(5).forEach { line ->
                            Text(
                                line,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (state.preview.isNotEmpty()) {
                        SectionLabel("已解析（实时）", trailing = "${state.preview.size} 题")
                        LazyColumn(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(bottom = 20.dp)
                        ) {
                            itemsIndexed(state.preview.takeLast(100)) { i, q ->
                                val stagingDirs = state.jobId?.let { jid ->
                                    listOf(com.examhelper.shua.data.storage.AppStorage.importQuestionImagesDir(context, jid))
                                }.orEmpty()
                                ParsedCard(state.preview.size - (state.preview.takeLast(100)).size + i + 1, q, stagingDirs)
                            }
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }

            ImportViewModel.Stage.PREVIEW, ImportViewModel.Stage.SAVING -> Column(
                Modifier.fillMaxSize().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "解析出 ${state.preview.size} 道题",
                            style = serifTitle(17.sp, FontWeight.Medium)
                        )
                        state.job?.message?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (state.batchJobs.size <= 1 && (state.job?.stage == "FAILED" || state.job?.stage == "CANCELED" ||
                        state.parseReport?.failedChunks?.isNotEmpty() == true)) {
                        TextButton(onClick = {retry=state.job}) { Text("补齐失败段", color = extra.terracotta) }
                    }
                    if (state.isInsertMode && state.preview.isNotEmpty()) {
                        val allSelected = state.selectedPreviewIndices.size == state.preview.size
                        TextButton(
                            onClick = { if (allSelected) vm.clearPreviewSelection() else vm.selectAllPreview() }
                        ) {
                            Text(
                                if (allSelected) "取消全选" else "全选 (${state.preview.size})",
                                color = extra.terracotta
                            )
                        }
                    }
                }
                if (state.isInsertMode) {
                    Text(
                        "已选 ${state.selectedPreviewIndices.size} / ${state.preview.size} 题 · 将插入当前位置（不改变原有分章）",
                        style = MaterialTheme.typography.labelSmall,
                        color = extra.terracottaDeep
                    )
                }
                state.job?.errorMessage?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                val report = state.parseReport?.takeIf {
                    it.failedChunks.isNotEmpty() || it.missingAnswers.isNotEmpty()
                }
                val failedByChunk = report?.failedChunks?.groupBy { it.chunkIndex }.orEmpty()
                val missingByChunk = report?.missingAnswers?.groupBy { it.chunkIndex }.orEmpty()
                val reportChunkIndexes = (failedByChunk.keys + missingByChunk.keys).distinct().sorted()
                LazyColumn(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                    contentPadding = PaddingValues(bottom = 6.dp)
                ) {
                    for (entry in state.batchJobs.ifEmpty { listOfNotNull(state.job) }.sortedByDescending { it.stage=="REVIEW" }) {
                        if (state.batchJobs.size > 1 && (entry.stage in listOf("FAILED","CANCELED") ||
                                ParseReport.decode(entry.parseReportJson).failedChunks.isNotEmpty())) {
                            item(key="retry-"+entry.id) {
                                TextButton({retry=entry}) { Text("补齐失败段 · ${entry.sourceName}") }
                            }
                        }
                        item(key="review-"+entry.id) { ReviewCard(entry,vm) }
                    }
                    if (report != null) {
                        item(key = "parse-report-header") {
                            ParseReportHeader(
                                report = report,
                                expanded = reportExpanded,
                                onToggle = { reportExpanded = !reportExpanded }
                            )
                        }
                        if (reportExpanded) {
                            reportChunkIndexes.forEach { chunkIndex ->
                                item(key = "report-chunk-$chunkIndex") {
                                    Text(
                                        "分段 ${chunkIndex + 1}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = extra.terracottaDeep,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                    )
                                }
                                failedByChunk[chunkIndex].orEmpty().forEachIndexed { index, failed ->
                                    item(key = "report-failed-$chunkIndex-$index") {
                                        ParseFailedChunkRow(failed)
                                    }
                                }
                                missingByChunk[chunkIndex].orEmpty().forEachIndexed { index, missing ->
                                    item(key = "report-missing-$chunkIndex-$index") {
                                        ParseMissingAnswerRow(missing)
                                    }
                                }
                            }
                        }
                    }
                    itemsIndexed(state.preview) { i, q ->
                        val stagingDirs = state.jobId?.let { jid ->
                            listOf(com.examhelper.shua.data.storage.AppStorage.importQuestionImagesDir(context, jid))
                        }.orEmpty()
                        ParsedCard(
                            index = i + 1,
                            q = q,
                            extraDirs = stagingDirs,
                            selectable = state.isInsertMode,
                            selected = i in state.selectedPreviewIndices,
                            hideChapter = state.isInsertMode,
                            onToggleSelect = { vm.togglePreviewSelection(i) }
                        )
                    }
                }
                if (state.stage == ImportViewModel.Stage.SAVING) {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = extra.terracotta)
                        Spacer(Modifier.width(8.dp))
                        Text("导入中…", style = MaterialTheme.typography.bodySmall)
                    }
                } else {
                    if (!state.isInsertMode) {
                        OutlinedTextField(
                            value = state.bankName,
                            onValueChange = vm::updateBankName,
                            enabled = state.targetBankId == null,
                            label = { Text(if (state.targetBankId != null) "追加到题库" else "题库名称") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp)
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SecondaryAction("舍弃", Modifier.weight(1f)) {
                            discardConfirm = true
                        }
                        Button(
                            onClick = { vm.save(onDone) },
                            enabled = state.job?.stage!="REVIEW" && state.batchJobs.none { it.stage=="REVIEW" } && (!state.isInsertMode || state.selectedPreviewIndices.isNotEmpty()),
                            modifier = Modifier.weight(1.8f).heightIn(min = 48.dp),
                            shape = RoundedCornerShape(15.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = extra.terracotta)
                        ) {
                            Text(
                                when {
                                    state.isInsertMode -> "插入已选 ${state.selectedPreviewIndices.size} 题"
                                    state.batchJobs.size > 1 -> "确认全部导入（共 ${state.preview.size} 题）"
                                    state.targetBankId != null -> "追加 ${state.preview.size} 题"
                                    else -> "确认导入 ${state.preview.size} 题"
                                },
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
                state.error?.let { Text(it, color = extra.sage, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }

    state.largePdfPrompt?.let { prompt ->
        val sliceSummary = prompt.slices.joinToString("、") { "${it.first}-${it.last}页" }
        AlertDialog(
            onDismissRequest = { vm.resolveLargePdf("cancel") },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("检测到超大型扫描 PDF", style = serifTitle(17.sp, FontWeight.Medium)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "「${prompt.displayName}」共 ${prompt.totalPages} 页且疑似纯图片扫描件。",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "建议整本继续（现已支持增量断点续传，且可完整保留文末答案表）；如需拆分，将按顺序切为 ${prompt.slices.size} 块导入同一题库：$sliceSummary（可能影响跨页答案表匹配）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { vm.resolveLargePdf("whole") },
                    colors = ButtonDefaults.buttonColors(containerColor = extra.terracotta)
                ) { Text("整本继续（推荐）") }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { vm.resolveLargePdf("cancel") }) {
                        Text("取消")
                    }
                    TextButton(onClick = { vm.resolveLargePdf("split") }) {
                        Text("拆分按序导入")
                    }
                }
            }
        )
    }

    state.editingQuadPageId?.let { editId ->
        state.imagePages.firstOrNull { it.id == editId }?.let { page ->
            ScanQuadEditorDialog(
                page = page,
                filter = state.scanFilter,
                onRenderPreview = vm::renderScanPreview,
                onDismiss = vm::closeQuadEditor,
                onConfirm = { quad, rot -> vm.savePageQuad(page.id, quad, rot) }
            )
        }
    }

    if (showNextActionDialog) {
        AlertDialog(
            onDismissRequest = { showNextActionDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("选择下一步操作", style = serifTitle(17.sp, FontWeight.Medium)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "共 ${state.imagePages.size} 页 · ${state.scanFilter.label}" +
                            if (state.autoDewarp) " · 自动纠偏裁剪" else " · 不裁剪",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = {
                            showNextActionDialog = false
                            vm.confirmImagesAndNext()
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = extra.terracotta)
                    ) {
                        Text("直接识别", style = MaterialTheme.typography.labelLarge)
                    }
                    OutlinedButton(
                        onClick = {
                            showNextActionDialog = false
                            val ts = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date())
                            pdfExportLauncher.launch("扫描文档_$ts.pdf")
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("识别并导出为 PDF", style = MaterialTheme.typography.labelLarge, color = extra.terracottaDeep)
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showNextActionDialog = false }) { Text("取消") }
            }
        )
    }

    if (discardConfirm) {
        AlertDialog(
            onDismissRequest = { discardConfirm = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("舍弃导入结果？", style = serifTitle(17.sp, FontWeight.Medium)) },
            text = {
                Text(
                    "已解析的 ${state.preview.size} 道题目与本次导入任务将被删除，不可恢复。",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    discardConfirm = false
                    vm.discardJob(onDone)
                }) { Text("确认舍弃", color = extra.sage) }
            },
            dismissButton = {
                TextButton(onClick = { discardConfirm = false }) { Text("取消") }
            }
        )
    }

    val cachedAt = state.cachedOcrAt
    if (cachedAt != null && !state.ocrChoiceResolved) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("发现已有 OCR 结果") },
            text = {
                Text(
                    "该文件在 ${formatCacheTime(cachedAt)} 使用 " +
                        "${if (state.ocrEngine == "mlkit") "ML Kit" else "RapidOCR"} 识别过。\n\n" +
                        "使用缓存可跳过耗时的 OCR，但仍会重新进行 AI 或离线结构解析。"
                )
            },
            confirmButton = {
                TextButton(onClick = { vm.resolveOcrCache(true) }) {
                    Text("使用已有 OCR")
                }
            },
            dismissButton = {
                TextButton(onClick = { vm.resolveOcrCache(false) }) {
                    Text("重新 OCR")
                }
            }
        )
    }
}

@Composable
private fun ParseReportHeader(report: ParseReport, expanded: Boolean, onToggle: () -> Unit) {
    val extra = shuaColors
    PaperCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(15.dp)) {
        Row(
            Modifier.fillMaxWidth().clickableTab(onToggle).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SemanticChip("解析问题", ChipTone.Amber)
            Spacer(Modifier.width(8.dp))
            Text(
                "失败 ${report.failedChunks.size} 段 · 缺答案 ${report.missingAnswers.size} 题",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                if (expanded) "收起" else "展开",
                style = MaterialTheme.typography.labelSmall,
                color = extra.terracottaDeep
            )
        }
    }
}

@Composable
private fun ParseFailedChunkRow(failed: FailedChunk) {
    val extra = shuaColors
    PaperCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SemanticChip("失败段", ChipTone.Sage)
                Text(
                    pageRangeLabel(failed.pageFrom, failed.pageTo),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }
            Text(
                failed.reason,
                style = MaterialTheme.typography.labelSmall,
                color = extra.sage,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ParseMissingAnswerRow(missing: MissingAnswer) {
    PaperCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (missing.number != null) {
                    QuestionNumberBadge(missing.number, compact = true)
                } else {
                    SemanticChip("无题号", ChipTone.Neutral)
                }
                Text(
                    pageListLabel(missing.pages),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            missing.chapter?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                listOfNotNull(missing.reason, missing.stemPreview).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun pageRangeLabel(from: Int?, to: Int?): String = when {
    from == null && to == null -> "页码未知"
    from == to || to == null -> "第 $from 页"
    from == null -> "第 $to 页"
    else -> "第 $from-$to 页"
}

private fun pageListLabel(pages: List<Int>): String =
    if (pages.isEmpty()) "页码未知" else "第 ${pages.joinToString("、")} 页"

@Composable
private fun PrimaryAction(text: String, color: androidx.compose.ui.graphics.Color, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        shape = RoundedCornerShape(15.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color)
    ) { Text(text, style = MaterialTheme.typography.labelLarge) }
}

@Composable
private fun SecondaryAction(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(15.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, shuaColors.creamLine),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun formatCacheTime(timestamp: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(timestamp))

@Composable
private fun EngineTab(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val extra = shuaColors
    Box(
        modifier
            .heightIn(min = 42.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) extra.terracotta else MaterialTheme.colorScheme.surfaceVariant)
            .then(Modifier.padding(0.dp))
            .clickableTab(onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

private fun Modifier.clickableTab(onClick: () -> Unit): Modifier =
    this.then(Modifier.clickable(onClick = onClick))

/**
 * 生成过程预览：AI 解析时模型正在写的原始输出。
 *
 * 设计取舍：
 * - **固定高度**（不铺满页面）——解析要跑几分钟，预览框抢走整屏会让人没法看下面的进度；
 * - 内部可滚动且默认停在底部，最新一行始终可见；
 * - 等宽小字 + 低对比，明确它只是「过程」，不是最终结果。
 */
@Composable
private fun StreamPreviewCard(tail: String) {
    val extra = shuaColors
    val scroll = rememberScrollState()
    LaunchedEffect(tail) { scroll.animateScrollTo(scroll.maxValue) }
    PaperCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(15.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "生成过程",
                    style = MaterialTheme.typography.labelMedium,
                    color = extra.terracottaDeep
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "模型实时输出 · 仅预览",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(132.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            ) {
                Text(
                    text = tail,
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scroll)
                        .padding(horizontal = 9.dp, vertical = 7.dp),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 16.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ParsedCard(
    index: Int,
    q: ParsedLine,
    extraDirs: List<java.io.File> = emptyList(),
    selectable: Boolean = false,
    selected: Boolean = true,
    hideChapter: Boolean = false,
    onToggleSelect: () -> Unit = {}
) {
    val extra = shuaColors
    val compact = isCompactWidth()
    PaperCard(
        Modifier
            .fillMaxWidth()
            .then(if (selectable) Modifier.clickable(onClick = onToggleSelect) else Modifier),
        shape = RoundedCornerShape(15.dp),
        borderColor = if (selectable && selected) extra.terracotta.copy(alpha = 0.65f) else extra.creamLine
    ) {
        Row(
            Modifier.padding(12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (selectable) {
                Checkbox(
                    checked = selected,
                    onCheckedChange = { onToggleSelect() },
                    colors = CheckboxDefaults.colors(checkedColor = extra.terracotta),
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    QuestionNumberBadge(index, compact = true)
                    SemanticChip(
                        runCatching { typeLabel(QuestionType.valueOf(q.type)) }.getOrDefault("单选") +
                            (q.subtype?.let { "·$it" } ?: ""),
                        ChipTone.Brand
                    )
                    if (q.answer != null) SemanticChip("有答案", ChipTone.Neutral)
                    else SemanticChip("待AI", ChipTone.Amber)
                    if (!compact && !hideChapter) {
                        q.chapter?.let {
                            SemanticChip(it.take(8), ChipTone.Neutral)
                        }
                    }
                }
                q.sharedStem?.let {
                    Text(
                        "共用题干 ${it.take(38)}…",
                        style = MaterialTheme.typography.labelSmall,
                        color = extra.amber
                    )
                }
                Text(
                    com.examhelper.shua.ui.theme.ChineseTypography.applyKinsoku(q.stem),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                com.examhelper.shua.ui.components.QuestionImagesRow(
                    imageNames = q.images,
                    interactive = true,
                    extraDirs = extraDirs,
                    maxHeight = 130.dp
                )
                if (q.options.isNotEmpty()) {
                    Text(
                        q.options.joinToString("  ") { "${it.key}.${it.text.take(10)}" },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                q.answer?.let {
                    Text("答案 $it", style = MaterialTheme.typography.labelSmall, color = extra.terracotta)
                }
            }
        }
    }
}

private fun queryName(context: android.content.Context, uri: Uri): String = runCatching {
    context.contentResolver.query(uri, null, null, null, null)?.use { c ->
        val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
        if (idx >= 0 && c.moveToFirst()) c.getString(idx) else uri.lastPathSegment ?: ""
    } ?: ""
}.getOrDefault("")

