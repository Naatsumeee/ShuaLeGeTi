package com.examhelper.shua.ui.knowledge

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import com.examhelper.shua.data.db.KnowledgeBase
import com.examhelper.shua.data.db.KnowledgeLink
import com.examhelper.shua.data.db.KnowledgeNode
import com.examhelper.shua.data.db.KnowledgeStylePreset
import com.examhelper.shua.data.knowledge.KnowledgeStyles
import com.examhelper.shua.data.model.JsonCodec
import com.examhelper.shua.data.repo.KnowledgeRepository
import com.examhelper.shua.ui.sound.Haptics
import com.examhelper.shua.ui.theme.ChipTone
import com.examhelper.shua.ui.theme.CompactTopBar
import com.examhelper.shua.ui.theme.GlassIconButton
import com.examhelper.shua.ui.theme.Markdown
import com.examhelper.shua.ui.theme.MonoText
import com.examhelper.shua.ui.theme.PaperCard
import com.examhelper.shua.ui.theme.SemanticChip
import com.examhelper.shua.ui.theme.safeBottomPadding
import com.examhelper.shua.ui.theme.safeTopPadding
import com.examhelper.shua.ui.theme.serifTitle
import com.examhelper.shua.ui.theme.shuaColors

@Composable
fun KnowledgeDetailScreen(
    kbId: Long,
    initialGraphTab: Boolean = false,
    highlightIds: Set<Long> = emptySet(),
    onBack: () -> Unit,
    onPractice: (Long, List<Long>) -> Unit
) {
    val vm: KnowledgeViewModel = viewModel()
    val context = LocalContext.current
    val extra = shuaColors
    val kb by remember(kbId) { vm.observeBase(kbId) }.collectAsState(initial = null)
    val nodes by remember(kbId) { vm.observeNodes(kbId) }.collectAsState(initial = emptyList())
    val links by remember(kbId) { vm.observeLinks(kbId) }.collectAsState(initial = emptyList())
    val presets by vm.stylePresets.collectAsState()
    val message by vm.message.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    var viewMode by remember(initialGraphTab) { mutableIntStateOf(if (initialGraphTab) 1 else 0) }
    var collapsedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var initializedCollapse by remember(kbId) { mutableStateOf(false) }

    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var graphFocusNodeId by remember { mutableStateOf<Long?>(null) }

    var menuOpen by remember { mutableStateOf(false) }
    var inspectingNode by remember { mutableStateOf<KnowledgeNode?>(null) }
    var addingParent by remember { mutableStateOf<KnowledgeNode?>(null) }
    var showAddNode by remember { mutableStateOf(false) }
    var showRebuild by remember { mutableStateOf(false) }

    // 节点数较多时默认折叠深层（仅展开顶级与二级），提升文档阅读清晰度
    LaunchedEffect(nodes.size) {
        if (!initializedCollapse && nodes.isNotEmpty()) {
            initializedCollapse = true
            if (nodes.size > 30) {
                collapsedIds = KnowledgeRepository.defaultCollapsedIds(nodes, maxExpandedDepth = 1)
            }
        }
    }

    LaunchedEffect(message) {
        val m = message ?: return@LaunchedEffect
        snackbar.showSnackbar(m)
        vm.consumeMessage()
    }

    val exportMdLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/markdown")
    ) { uri ->
        val curKb = kb ?: return@rememberLauncherForActivityResult
        if (uri != null) vm.exportMarkdownTo(context, uri, curKb, nodes, links)
    }

    val exportPdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        val curKb = kb ?: return@rememberLauncherForActivityResult
        if (uri != null) vm.exportPdfTo(context, uri, curKb, nodes, links)
    }

    // .kbk 知识库包：Zip 内含正文树、连线与全部图片 / SVG 资产，可跨设备无损迁移
    val exportKbkLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            val curKb = kb ?: return@rememberLauncherForActivityResult
            vm.exportKbkTo(context, uri, curKb)
        }
    }

    val rows = remember(nodes, collapsedIds) { KnowledgeRepository.flattenTree(nodes, collapsedIds) }
    val searchResults = remember(nodes, searchQuery) {
        if (searchQuery.isBlank()) emptyList() else KnowledgeRepository.searchNodes(nodes, searchQuery)
    }
    val summary = remember(nodes) { KnowledgeRepository.summarizeMastery(nodes) }
    val linkCountByNode = remember(links) {
        val m = HashMap<Long, Int>()
        links.forEach { l ->
            m[l.fromNodeId] = (m[l.fromNodeId] ?: 0) + 1
            m[l.toNodeId] = (m[l.toNodeId] ?: 0) + 1
        }
        m
    }

    Box(Modifier.fillMaxSize().safeTopPadding().safeBottomPadding(minBottom = 6.dp)) {
        Column(Modifier.fillMaxSize()) {
            CompactTopBar(
                title = kb?.name ?: "知识库",
                onBack = onBack
            ) {
                GlassIconButton(
                    icon = Icons.Filled.Search,
                    contentDescription = "搜索知识点",
                    tint = if (searchOpen) extra.terracottaDeep else MaterialTheme.colorScheme.onSurfaceVariant,
                    containerColor = if (searchOpen) extra.terracottaSoft else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                    onClick = {
                        Haptics.tap()
                        searchOpen = !searchOpen
                        if (!searchOpen) searchQuery = ""
                    }
                )
                Spacer(Modifier.width(6.dp))
                GlassIconButton(
                    icon = Icons.Filled.Add,
                    contentDescription = "新增知识点",
                    onClick = {
                        addingParent = null
                        showAddNode = true
                    }
                )
                Spacer(Modifier.width(6.dp))
                Box {
                    GlassIconButton(
                        icon = Icons.Filled.MoreVert,
                        contentDescription = "更多操作",
                        onClick = { menuOpen = true }
                    )
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("AI 定制出题") },
                            onClick = {
                                menuOpen = false
                                onPractice(kbId, emptyList())
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("切换风格重生成") },
                            onClick = {
                                menuOpen = false
                                showRebuild = true
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("导出为 Markdown (.md)") },
                            onClick = {
                                menuOpen = false
                                val name = kb?.name ?: "知识库"
                                exportMdLauncher.launch("$name.md")
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("导出大纲为 PDF (.pdf)") },
                            onClick = {
                                menuOpen = false
                                val name = kb?.name ?: "知识库"
                                exportPdfLauncher.launch(com.examhelper.shua.data.pdf.PdfExportNaming.fileName(name, prefix = "知识库大纲"))
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("导出知识库 (.kbk)") },
                            onClick = {
                                menuOpen = false
                                val name = (kb?.name ?: "知识库").replace(Regex("""[\\/:*?"<>|]"""), "_").ifBlank { "知识库" }
                                exportKbkLauncher.launch("$name.kbk")
                            }
                        )
                    }
                }
            }

            // 展开式搜索栏
            if (searchOpen) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("搜索知识点标题、关键词或内容…") },
                    singleLine = true,
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "清空",
                                modifier = Modifier.clickable { searchQuery = "" }
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }

            // 视图切换条 + 折叠快捷操作
            if (searchQuery.isBlank()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        listOf("文档大纲", "神经图谱").forEachIndexed { idx, label ->
                            val on = viewMode == idx
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(if (on) MaterialTheme.colorScheme.surface else Color.Transparent)
                                    .clickable {
                                        Haptics.tap()
                                        viewMode = idx
                                    }
                                    .padding(horizontal = 14.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (on) extra.terracottaDeep else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Spacer(Modifier.weight(1f))

                    if (viewMode == 0 && nodes.isNotEmpty()) {
                        val anyCollapsed = collapsedIds.isNotEmpty()
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    Haptics.tap()
                                    collapsedIds = if (anyCollapsed) emptySet()
                                    else KnowledgeRepository.defaultCollapsedIds(nodes, maxExpandedDepth = 1)
                                }
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                if (anyCollapsed) Icons.Filled.UnfoldMore else Icons.Filled.UnfoldLess,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.width(2.dp))
                            Text(
                                if (anyCollapsed) "展开" else "收起",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    summary.accuracyPercent?.let { pct ->
                        SemanticChip("掌握 $pct%", if (pct >= 75) ChipTone.Verdant else if (pct >= 50) ChipTone.Amber else ChipTone.Sage)
                    } ?: MonoText("${nodes.size} 节点", size = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            // 提炼中 / 中断续跑提示条
            kb?.let { cur ->
                if (cur.status == "BUILDING") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                        val p = if (cur.buildTotal > 0) (cur.buildProgress.toFloat() / cur.buildTotal).coerceIn(0f, 1f) else null
                        if (p != null) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                        else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                cur.buildMessage ?: "并发提炼中…",
                                style = MaterialTheme.typography.labelSmall,
                                color = extra.terracotta,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { vm.cancelBuild(cur.id) }) { Text("停止", color = extra.sage) }
                        }
                    }
                } else if (cur.status == "CANCELED" || cur.status == "FAILED") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(extra.amberSoft)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            cur.buildMessage ?: "提炼未完成，已保留进度",
                            style = MaterialTheme.typography.labelSmall,
                            color = extra.amber,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { vm.resumeBuild(cur) }) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp), tint = extra.terracottaDeep)
                            Text("继续提炼", color = extra.terracottaDeep, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            // 主内容区：搜索结果 / 文档流树状大纲 / 神经图谱
            if (searchQuery.isNotBlank()) {
                if (searchResults.isEmpty()) {
                    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                        Text("未找到与「$searchQuery」相关的知识点", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 32.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        item {
                            Text(
                                "找到 ${searchResults.size} 个匹配节点（按关联度与层级排序）",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        items(searchResults, key = { it.node.id }) { res ->
                            SearchResultRow(
                                res = res,
                                onOpenDetail = { inspectingNode = res.node },
                                onLocateInGraph = {
                                    graphFocusNodeId = res.node.id
                                    searchOpen = false
                                    searchQuery = ""
                                    viewMode = 1
                                }
                            )
                        }
                    }
                }
            } else if (viewMode == 0) {
                if (rows.isEmpty()) {
                    Box(Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("暂无知识点内容", style = serifTitle(17.sp, FontWeight.Medium))
                            Text(
                                "点击右上角「+」可手动新建多级节点，或通过「切换风格重生成」让 AI 重新梳理。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    // 文档流大纲：连贯暖纸表面 + 清晰章节页眉 + 左侧精准树状层级线，全无衬线易读排版
                    // 节点较多（≥ 12 行）时右侧叠加快速导航滑块，长大纲可一拖直达章节
                    val outlineListState = rememberLazyListState()
                    Box(Modifier.fillMaxSize()) {
                        LazyColumn(
                            Modifier
                                .fillMaxSize()
                                .padding(horizontal = 12.dp)
                                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .border(1.dp, extra.creamLine, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)),
                            state = outlineListState,
                            contentPadding = PaddingValues(top = 6.dp, bottom = 96.dp)
                        ) {
                            itemsIndexed(rows, key = { _, r -> r.node.id }) { idx, row ->
                                DocumentTreeRow(
                                    row = row,
                                    isFirstItem = idx == 0,
                                    isCollapsed = row.node.id in collapsedIds,
                                    linkCount = linkCountByNode[row.node.id] ?: 0,
                                    onToggleCollapse = {
                                        Haptics.tick()
                                        collapsedIds = if (row.node.id in collapsedIds) {
                                            collapsedIds - row.node.id
                                        } else {
                                            collapsedIds + row.node.id
                                        }
                                    },
                                    onClick = { inspectingNode = row.node }
                                )
                            }
                        }
                        if (rows.size >= 12) {
                            OutlineFastScroller(
                                listState = outlineListState,
                                rows = rows,
                                modifier = Modifier.align(Alignment.CenterEnd)
                            )
                        }
                    }
                }
            } else {
                KnowledgeGraphCanvas(
                    nodes = nodes,
                    links = links,
                    highlightNodeIds = highlightIds,
                    focusNodeId = graphFocusNodeId,
                    onOpenNode = { inspectingNode = it },
                    onPracticeNode = { node ->
                        val subtree = KnowledgeRepository.collectSubtreeIds(nodes, setOf(node.id)).toList()
                        onPractice(kbId, subtree)
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // 底部悬浮快速 AI 出题按钮（文档大纲非搜索态时可见）
        if (viewMode == 0 && searchQuery.isBlank() && nodes.isNotEmpty()) {
            Button(
                onClick = { onPractice(kbId, emptyList()) },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 24.dp, vertical = 14.dp)
                    .fillMaxWidth(),
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("基于此知识库 AI 定制出题")
            }
        }

        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 76.dp)
        )
    }

    inspectingNode?.let { target ->
        val liveNode = nodes.firstOrNull { it.id == target.id } ?: target
        NodeDetailAndEditDialog(
            node = liveNode,
            allNodes = nodes,
            links = links.filter { it.fromNodeId == liveNode.id || it.toNodeId == liveNode.id },
            resolveAssets = { n -> vm.resolveNodeAssetFiles(context, n) },
            onDismiss = { inspectingNode = null },
            onSave = { title, summaryText, md, kwRaw, parentId ->
                vm.updateNode(liveNode, title, summaryText, md, kwRaw, parentId)
            },
            onAddChild = {
                inspectingNode = null
                addingParent = liveNode
                showAddNode = true
            },
            onDelete = {
                vm.deleteNodeSubtree(kbId, liveNode.id)
                inspectingNode = null
            },
            onAddLink = { toId, rel -> vm.addLink(kbId, liveNode.id, toId, rel) },
            onDeleteLink = vm::deleteLink,
            onJumpToNode = { peer -> inspectingNode = peer },
            onPractice = {
                val ids = KnowledgeRepository.collectSubtreeIds(nodes, setOf(liveNode.id)).toList()
                inspectingNode = null
                onPractice(kbId, ids)
            }
        )
    }

    if (showAddNode) {
        AddNodeDialog(
            parentTitle = addingParent?.title,
            onDismiss = { showAddNode = false },
            onConfirm = { title, sum, md, kw ->
                vm.addManualNode(kbId, addingParent?.id, title, sum, md, kw)
                showAddNode = false
            }
        )
    }

    if (showRebuild && kb != null) {
        RebuildStyleDialog(
            kb = kb!!,
            presets = presets,
            onDismiss = { showRebuild = false },
            onConfirm = { styleKey, customPrompt ->
                showRebuild = false
                vm.rebuildWithStyle(kb!!, styleKey, customPrompt)
            }
        )
    }
}

/** 自动将「小标题:内容」或「小标题：内容」的前缀加粗，统一无衬线阅读视觉 */
private fun annotatedColonTitle(raw: String, baseWeight: FontWeight): AnnotatedString = buildAnnotatedString {
    val clean = raw.trim()
    val colonIdx = clean.indexOfFirst { it == '：' || it == ':' }
    if (colonIdx in 1..10 && colonIdx < clean.lastIndex) {
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
            append(clean.substring(0, colonIdx + 1))
        }
        withStyle(SpanStyle(fontWeight = baseWeight)) {
            append(clean.substring(colonIdx + 1))
        }
    } else {
        withStyle(SpanStyle(fontWeight = baseWeight)) {
            append(clean)
        }
    }
}

/**
 * 大纲序号 + 标题的一体化富文本：序号用主题强调色与对应字重提亮，
 * 标题主体沿用「小标题:」加粗规则。序号为空时退化为纯 [annotatedColonTitle]，
 * 避免与标题自带的「1.」「（2）」重复编号。
 */
internal fun outlinePrefixedTitle(
    outlinePrefix: String,
    rawTitle: String,
    baseWeight: FontWeight,
    prefixColor: Color
): AnnotatedString {
    val base = annotatedColonTitle(rawTitle, baseWeight)
    if (outlinePrefix.isEmpty()) return base
    return buildAnnotatedString {
        withStyle(SpanStyle(color = prefixColor, fontWeight = baseWeight)) {
            append(outlinePrefix)
        }
        append(base)
    }
}

/**
 * 文档风格树状大纲行（全无衬线 + 章节头暖底留白 + 精细树状引导线）：
 * - depth == 0 作为清晰章节页眉区（顶部留白 + 暖赤陶竖条 + 极淡底色条 + 大号无衬线粗体）
 * - depth >= 1 左侧按 ancestorGuides 绘制精细树状引导线（│ 与 ├/└），正文阶梯排版
 */
@Composable
private fun DocumentTreeRow(
    row: KnowledgeRepository.TreeRow,
    isFirstItem: Boolean,
    isCollapsed: Boolean,
    linkCount: Int,
    onToggleCollapse: () -> Unit,
    onClick: () -> Unit
) {
    val extra = shuaColors
    val node = row.node
    val guideColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.26f)
    val rate = row.subtreeMasteryRate
    val masteryColor = when {
        rate == null -> MaterialTheme.colorScheme.outline.copy(alpha = 0.50f)
        rate >= 0.75f -> extra.verdant
        rate >= 0.50f -> extra.amber
        else -> extra.sage
    }

    val clampedDepth = row.depth.coerceAtMost(5)
    val stepDp = 20.dp
    val leftGuideWidth = if (clampedDepth == 0) 0.dp else stepDp * clampedDepth

    Column(Modifier.fillMaxWidth()) {
        if (row.depth == 0 && !isFirstItem) {
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp)
                    .height(1.dp)
                    .background(extra.creamLine)
            )
            Spacer(Modifier.height(4.dp))
        }
        Row(
            Modifier
                .fillMaxWidth()
                .let {
                    if (row.depth == 0) {
                        it
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(extra.terracotta.copy(alpha = if (extra.isDark) 0.09f else 0.055f))
                    } else it
                }
                .clickable(onClick = onClick)
                .drawBehind {
                    if (clampedDepth > 0) {
                        val stepPx = stepDp.toPx()
                        val stroke = 1.dp.toPx()
                        val midY = 20.dp.toPx().coerceAtMost(size.height * 0.5f)
                        for (level in 0 until clampedDepth - 1) {
                            val drawLine = row.ancestorGuides.getOrElse(level + 1) { false }
                            if (drawLine) {
                                val x = 18.dp.toPx() + level * stepPx + stepPx * 0.45f
                                drawLine(guideColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = stroke)
                            }
                        }
                        val curX = 18.dp.toPx() + (clampedDepth - 1) * stepPx + stepPx * 0.45f
                        val branchEndY = if (row.isLastSibling) midY else size.height
                        drawLine(guideColor, Offset(curX, 0f), Offset(curX, branchEndY), strokeWidth = stroke)
                        drawLine(guideColor, Offset(curX, midY), Offset(curX + stepPx * 0.45f, midY), strokeWidth = stroke)
                    }
                }
                .padding(
                    start = (if (row.depth == 0) 10.dp else 18.dp) + leftGuideWidth,
                    end = 14.dp,
                    top = if (row.depth == 0) 11.dp else 9.dp,
                    bottom = if (row.depth == 0) 11.dp else 9.dp
                ),
            verticalAlignment = Alignment.Top
        ) {
            if (row.depth == 0) {
                Box(
                    Modifier
                        .padding(top = 3.dp)
                        .width(3.5.dp)
                        .height(17.dp)
                        .clip(CircleShape)
                        .background(extra.terracotta)
                )
                Spacer(Modifier.width(9.dp))
            }

            if (row.hasChildren) {
                Box(
                    Modifier
                        .padding(top = 1.dp)
                        .size(22.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onToggleCollapse),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (isCollapsed) Icons.Filled.ExpandMore else Icons.Filled.ExpandLess,
                        contentDescription = "展开/折叠",
                        modifier = Modifier.size(18.dp),
                        tint = extra.terracotta
                    )
                }
                Spacer(Modifier.width(5.dp))
            } else if (row.depth > 0) {
                Box(
                    Modifier
                        .padding(top = 7.dp, start = 4.dp, end = 9.dp)
                        .size(5.5.dp)
                        .clip(CircleShape)
                        .background(masteryColor)
                )
            }

            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val baseWeight = when (row.depth) {
                    0 -> FontWeight.Bold
                    1 -> FontWeight.SemiBold
                    2 -> FontWeight.Medium
                    else -> FontWeight.Normal
                }
                Text(
                    text = outlinePrefixedTitle(
                        outlinePrefix = row.outlinePrefix,
                        rawTitle = node.title,
                        baseWeight = baseWeight,
                        prefixColor = if (row.depth == 0) extra.terracottaDeep else extra.terracotta
                    ),
                    style = when (row.depth) {
                        0 -> MaterialTheme.typography.titleMedium.copy(fontSize = 16.5.sp, lineHeight = 23.sp)
                        1 -> MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 21.sp)
                        2 -> MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp)
                        else -> MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp, lineHeight = 19.sp)
                    },
                    color = if (row.depth <= 1) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f)
                )

                val nodeSummary = node.summary
                if (!nodeSummary.isNullOrBlank()) {
                    Text(
                        text = nodeSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 19.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                val keywords = JsonCodec.decodeStringList(node.keywordsJson)
                val metaParts = buildList {
                    if (row.hasChildren) add(if (isCollapsed) "展开 ${row.childCount} 项" else "${row.childCount} 子项")
                    if (linkCount > 0) add("$linkCount 关联")
                    if (keywords.isNotEmpty()) add(keywords.take(3).joinToString(" ") { "#$it" })
                }
                if (metaParts.isNotEmpty()) {
                    Text(
                        text = metaParts.joinToString("  ·  "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (rate != null) {
                Spacer(Modifier.width(8.dp))
                MonoText(
                    "${(rate * 100).toInt()}%",
                    size = 11.5.sp,
                    color = masteryColor,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
    }
}

/** 搜索结果卡片：清晰展示层级路径面包屑、层级标签与命中摘要，支持一键图谱定位 */
@Composable
private fun SearchResultRow(
    res: KnowledgeRepository.SearchResult,
    onOpenDetail: () -> Unit,
    onLocateInGraph: () -> Unit
) {
    val extra = shuaColors
    PaperCard(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        onClick = onOpenDetail
    ) {
        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "L${res.depth + 1}",
                    style = MaterialTheme.typography.labelSmall,
                    color = extra.terracottaDeep,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(extra.terracottaSoft)
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                )
                Text(
                    res.pathTitles.joinToString(" › "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    Icons.Filled.Hub,
                    contentDescription = "在神经图谱定位",
                    modifier = Modifier
                        .size(18.dp)
                        .clickable(onClick = onLocateInGraph),
                    tint = extra.terracotta
                )
            }
            Text(
                annotatedColonTitle(res.node.title, FontWeight.SemiBold),
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.5.sp)
            )
            val snippet = res.matchedSnippet
            if (!snippet.isNullOrBlank()) {
                Text(
                    snippet,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 19.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * 重新设计的宽幅沉浸式知识点阅读器弹窗：
 * - 占宽 94%、高 86%，让 Markdown 表格、列表与 LaTeX 公式舒展呈现
 * - 顶部固定页眉（层级面包屑 + 无衬线加粗大标题 + 掌握度与关键词）
 * - 中部独立滚动阅读区（核心摘要 Callout + 舒适行高正文 + 可直接点击跳转的双向关联知识点）
 * - 底部固定操作栏（+ 子节点 / 删除 / 针对此点 AI 出题），不随滚动消失
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NodeDetailAndEditDialog(
    node: KnowledgeNode,
    allNodes: List<KnowledgeNode>,
    links: List<KnowledgeLink>,
    onDismiss: () -> Unit,
    onSave: (String, String?, String, String, Long?) -> Unit,
    onAddChild: () -> Unit,
    onDelete: () -> Unit,
    onAddLink: (Long, String) -> Unit,
    onDeleteLink: (Long) -> Unit,
    onJumpToNode: (KnowledgeNode) -> Unit,
    onPractice: () -> Unit,
    /** 把正文 `shua://asset/<uuid>` 解析为本地文件，供 Markdown 图片实际渲染 */
    resolveAssets: suspend (KnowledgeNode) -> Map<String, java.io.File> = { emptyMap() }
) {
    val extra = shuaColors
    val nodeById = remember(allNodes) { allNodes.associateBy { it.id } }
    var assetFileMap by remember(node.id) { mutableStateOf<Map<String, java.io.File>>(emptyMap()) }
    LaunchedEffect(node.id, node.contentMarkdown) {
        assetFileMap = runCatching { resolveAssets(node) }.getOrDefault(emptyMap())
    }
    val breadcrumb = remember(node.id, allNodes) {
        val list = ArrayList<String>()
        var cur: KnowledgeNode? = node.parentId?.let { nodeById[it] }
        val seen = hashSetOf(node.id)
        while (cur != null && seen.add(cur.id)) {
            list += cur.title
            cur = cur.parentId?.let { nodeById[it] }
        }
        list.reverse()
        list.joinToString(" › ")
    }

    var editing by remember(node.id) { mutableStateOf(false) }
    var title by remember(node) { mutableStateOf(node.title) }
    var summary by remember(node) { mutableStateOf(node.summary.orEmpty()) }
    var md by remember(node) { mutableStateOf(node.contentMarkdown) }
    var kw by remember(node) { mutableStateOf(JsonCodec.decodeStringList(node.keywordsJson).joinToString("，")) }
    var parentId by remember(node) { mutableStateOf(node.parentId) }
    var parentMenuOpen by remember { mutableStateOf(false) }

    var showAddLink by remember(node.id) { mutableStateOf(false) }
    var linkTargetMenu by remember { mutableStateOf(false) }
    var linkTarget by remember(node.id, allNodes) { mutableStateOf<KnowledgeNode?>(allNodes.firstOrNull { it.id != node.id }) }
    var linkLabel by remember { mutableStateOf("对比") }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        PaperCard(
            Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.86f),
            shape = RoundedCornerShape(24.dp)
        ) {
            Column(Modifier.fillMaxSize()) {
                // 顶部固定阅读页眉
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 14.dp, top = 16.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (editing) "编辑知识点" else breadcrumb.ifBlank { "顶级章节" },
                            style = MaterialTheme.typography.labelSmall,
                            color = extra.terracottaDeep,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (editing) extra.terracottaSoft else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                                .clickable { editing = !editing }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(
                                    if (editing) Icons.Filled.Close else Icons.Filled.Edit,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = if (editing) extra.terracottaDeep else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    if (editing) "预览" else "编辑",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (editing) extra.terracottaDeep else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Box(
                            Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onDismiss),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "关闭", modifier = Modifier.size(19.dp))
                        }
                    }

                    if (!editing) {
                        Text(
                            text = annotatedColonTitle(node.title, FontWeight.Bold),
                            style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp, lineHeight = 26.sp),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        val keywords = JsonCodec.decodeStringList(node.keywordsJson)
                        if (keywords.isNotEmpty() || node.masteryTotal > 0) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (node.masteryTotal > 0) {
                                    val pct = (node.masteryCorrect * 100f / node.masteryTotal).toInt()
                                    SemanticChip(
                                        "掌握 $pct% (${node.masteryCorrect}/${node.masteryTotal})",
                                        if (pct >= 75) ChipTone.Verdant else if (pct >= 50) ChipTone.Amber else ChipTone.Sage
                                    )
                                }
                                keywords.forEach { tag ->
                                    Text(
                                        "#$tag",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Box(Modifier.fillMaxWidth().height(1.dp).background(extra.creamLine))

                // 中部独立滚动阅读 / 编辑区
                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (!editing) {
                        // 核心摘要 Callout（若摘要存在且与正文开篇不完全重复，以暖纸引用块突出展示）
                        val summaryText = node.summary?.trim().orEmpty()
                        val mdText = node.contentMarkdown.trim()
                        if (summaryText.isNotEmpty() && !mdText.startsWith(summaryText)) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(extra.terracotta.copy(alpha = if (extra.isDark) 0.10f else 0.06f))
                                    .padding(12.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Box(
                                    Modifier
                                        .padding(top = 2.dp)
                                        .width(3.dp)
                                        .height(28.dp)
                                        .clip(CircleShape)
                                        .background(extra.terracotta)
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("核心摘要", style = MaterialTheme.typography.labelSmall, color = extra.terracottaDeep, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        summaryText,
                                        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }

                        if (mdText.isNotEmpty()) {
                            Markdown.MarkdownText(
                                text = mdText,
                                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 24.sp),
                                color = MaterialTheme.colorScheme.onSurface,
                                imageResolver = { src ->
                                    assetFileMap[src.trim()]
                                        ?: assetFileMap[src.trim().substringBefore('?').substringBefore('#')]
                                }
                            )
                        } else if (summaryText.isEmpty()) {
                            Text("暂无详细内容，点击右上角「编辑」可补充笔记或公式。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                        }

                        // 双向概念关联区（点击关联节点直接跳转阅读）
                        Spacer(Modifier.height(4.dp))
                        Box(Modifier.fillMaxWidth().height(1.dp).background(extra.creamLine))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "关联知识点（${links.size}）",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { showAddLink = !showAddLink }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                                Icon(Icons.Filled.Link, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (showAddLink) "收起" else "添加关联")
                            }
                        }

                        if (showAddLink && allNodes.size > 1) {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box {
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(MaterialTheme.colorScheme.surface)
                                            .clickable { linkTargetMenu = true }
                                            .padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(linkTarget?.title ?: "选择目标节点", modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("选择", color = extra.terracotta, style = MaterialTheme.typography.labelMedium)
                                    }
                                    DropdownMenu(expanded = linkTargetMenu, onDismissRequest = { linkTargetMenu = false }) {
                                        allNodes.filter { it.id != node.id }.forEach { cand ->
                                            DropdownMenuItem(
                                                text = { Text(cand.title) },
                                                onClick = {
                                                    linkTarget = cand
                                                    linkTargetMenu = false
                                                }
                                            )
                                        }
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(
                                        value = linkLabel,
                                        onValueChange = { linkLabel = it },
                                        label = { Text("关系标签") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Button(
                                        onClick = {
                                            linkTarget?.let { t ->
                                                onAddLink(t.id, linkLabel)
                                                showAddLink = false
                                            }
                                        },
                                        enabled = linkTarget != null
                                    ) { Text("连接") }
                                }
                            }
                        }

                        if (links.isEmpty()) {
                            Text("暂无横向概念关联，点击「添加关联」可手动连接相关考点。", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                        } else {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                links.forEach { l ->
                                    val peerId = if (l.fromNodeId == node.id) l.toNodeId else l.fromNodeId
                                    val peerNode = nodeById[peerId]
                                    val peerTitle = peerNode?.title ?: "未知节点"
                                    Row(
                                        Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                            .border(1.dp, extra.creamLine, RoundedCornerShape(12.dp))
                                            .clickable(enabled = peerNode != null) {
                                                peerNode?.let { onJumpToNode(it) }
                                            }
                                            .padding(horizontal = 10.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            l.relationLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = extra.amber,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text("·", color = MaterialTheme.colorScheme.outline)
                                        Text(
                                            peerTitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Icon(
                                            Icons.Filled.Close,
                                            contentDescription = "断开关联",
                                            modifier = Modifier.size(14.dp).clickable { onDeleteLink(l.id) },
                                            tint = MaterialTheme.colorScheme.outline
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("标题") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Box {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .border(1.dp, extra.creamLine, RoundedCornerShape(12.dp))
                                    .clickable { parentMenuOpen = true }
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "父节点：${parentId?.let { nodeById[it]?.title } ?: "（顶级节点）"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                Text("调整", color = extra.terracotta, style = MaterialTheme.typography.labelMedium)
                            }
                            DropdownMenu(expanded = parentMenuOpen, onDismissRequest = { parentMenuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text("（设为顶级节点）") },
                                    onClick = { parentId = null; parentMenuOpen = false }
                                )
                                allNodes.filter { it.id != node.id }.forEach { cand ->
                                    DropdownMenuItem(
                                        text = { Text(cand.title) },
                                        onClick = { parentId = cand.id; parentMenuOpen = false }
                                    )
                                }
                            }
                        }
                        OutlinedTextField(value = summary, onValueChange = { summary = it }, label = { Text("一句话摘要") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = kw, onValueChange = { kw = it }, label = { Text("关键词（逗号分隔）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(
                            value = md,
                            onValueChange = { md = it },
                            label = { Text("Markdown / LaTeX 正文") },
                            minLines = 7,
                            maxLines = 14,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // 底部固定操作栏
                Box(Modifier.fillMaxWidth().height(1.dp).background(extra.creamLine))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!editing) {
                        TextButton(onClick = onDelete, contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(16.dp), tint = extra.sage)
                            Spacer(Modifier.width(3.dp))
                            Text("删除", color = extra.sage)
                        }
                        OutlinedButton(
                            onClick = onAddChild,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        ) { Text("+ 子节点") }
                        Spacer(Modifier.weight(1f))
                        Button(
                            onClick = onPractice,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("专项出题")
                        }
                    } else {
                        OutlinedButton(
                            onClick = { editing = false },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) { Text("取消") }
                        Button(
                            onClick = {
                                onSave(title, summary.ifBlank { null }, md, kw, parentId)
                                editing = false
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) { Text("保存修改") }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddNodeDialog(
    parentTitle: String?,
    onDismiss: () -> Unit,
    onConfirm: (String, String?, String, String) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var summary by remember { mutableStateOf("") }
    var md by remember { mutableStateOf("") }
    var kw by remember { mutableStateOf("") }

    Dialog(onDismissRequest = onDismiss) {
        PaperCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    if (parentTitle != null) "在「$parentTitle」下新建子节点" else "新建顶级知识点",
                    style = serifTitle(17.sp, FontWeight.Medium)
                )
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("节点标题") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = summary, onValueChange = { summary = it }, label = { Text("一句话摘要（可选）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = kw, onValueChange = { kw = it }, label = { Text("关键词（逗号分隔，可选）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = md, onValueChange = { md = it }, label = { Text("正文内容（支持 Markdown / LaTeX）") }, minLines = 4, maxLines = 8, modifier = Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = { onConfirm(title, summary.ifBlank { null }, md, kw) },
                        enabled = title.isNotBlank()
                    ) { Text("添加") }
                }
            }
        }
    }
}

@Composable
private fun RebuildStyleDialog(
    kb: KnowledgeBase,
    presets: List<KnowledgeStylePreset>,
    onDismiss: () -> Unit,
    onConfirm: (String, String?) -> Unit
) {
    var selectedKeys by remember(kb) {
        mutableStateOf(
            KnowledgeStyles.parseStyleKeys(kb.styleKey).filter { KnowledgeStyles.findPreset(it) != null }.toSet()
        )
    }
    var customPrompt by remember(kb) { mutableStateOf(kb.customStylePrompt.orEmpty()) }

    Dialog(onDismissRequest = onDismiss) {
        PaperCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("切换风格并重新生成", style = serifTitle(17.sp, FontWeight.Medium))
                Text(
                    "注意：重生成将用新风格替换当前全部知识点与关系边。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                MultiStyleDropdownSelector(
                    selectedKeys = selectedKeys,
                    onToggleKey = { k -> selectedKeys = if (k in selectedKeys) selectedKeys - k else selectedKeys + k },
                    customPrompt = customPrompt
                )
                if (presets.isNotEmpty()) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        presets.forEach { p ->
                            FilterChip(selected = customPrompt == p.prompt, onClick = { customPrompt = p.prompt }, label = { Text(p.name) })
                        }
                    }
                }
                OutlinedTextField(
                    value = customPrompt,
                    onValueChange = { customPrompt = it },
                    label = { Text("补充风格指令") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            onConfirm(KnowledgeStyles.encodeStyleKeys(selectedKeys), customPrompt.ifBlank { null })
                        },
                        enabled = selectedKeys.isNotEmpty() || customPrompt.isNotBlank()
                    ) { Text("开始重生成") }
                }
            }
        }
    }
}

/**
 * 文档大纲右侧快速导航滑块：
 * - 支持点击与垂直拖动轨道，按比例直达大纲任意行；
 * - 拖动时左侧浮显当前所属顶级章节（带序号）与行号进度胶囊。
 */
@Composable
private fun OutlineFastScroller(
    listState: androidx.compose.foundation.lazy.LazyListState,
    rows: List<KnowledgeRepository.TreeRow>,
    modifier: Modifier = Modifier
) {
    if (rows.isEmpty()) return
    val extra = shuaColors
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val density = androidx.compose.ui.platform.LocalDensity.current
    var trackHeightPx by remember { mutableIntStateOf(1) }
    var dragging by remember { mutableStateOf(false) }
    var dragRatio by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }

    val total = rows.size
    val firstVisible = listState.firstVisibleItemIndex.coerceIn(0, (total - 1).coerceAtLeast(0))
    val currentRatio = if (dragging) dragRatio else if (total <= 1) 0f else firstVisible.toFloat() / (total - 1)
    val targetIndex = (currentRatio * (total - 1)).toInt().coerceIn(0, total - 1)

    val currentChapterTitle = remember(targetIndex, rows) {
        var idx = targetIndex
        while (idx >= 0 && rows[idx].depth != 0) idx--
        val ch = if (idx >= 0) rows[idx] else rows[targetIndex]
        (ch.outlinePrefix + ch.node.title).trim()
    }

    fun jumpToRatio(rawY: Float) {
        val h = trackHeightPx.coerceAtLeast(1).toFloat()
        val r = (rawY / h).coerceIn(0f, 1f)
        dragRatio = r
        val idx = (r * (total - 1)).toInt().coerceIn(0, total - 1)
        scope.launch { listState.scrollToItem(idx) }
    }

    Box(
        modifier = modifier
            .fillMaxHeight()
            .padding(top = 12.dp, bottom = 84.dp, end = 6.dp)
    ) {
        AnimatedVisibility(
            visible = dragging,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = 30.dp)
                .offset(
                    y = with(density) {
                        ((trackHeightPx * currentRatio) - 24f).coerceAtLeast(0f).toDp()
                    }
                )
        ) {
            Row(
                Modifier
                    .widthIn(max = 220.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.96f))
                    .border(1.dp, extra.terracotta.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    currentChapterTitle,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = extra.terracottaDeep,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                MonoText(
                    "${targetIndex + 1}/$total",
                    size = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .width(24.dp)
                .fillMaxHeight()
                .onSizeChanged { trackHeightPx = it.height }
                .pointerInput(total) {
                    detectTapGestures { offset ->
                        Haptics.tick()
                        jumpToRatio(offset.y)
                    }
                }
                .pointerInput(total) {
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            dragging = true
                            Haptics.tick()
                            jumpToRatio(offset.y)
                        },
                        onDragEnd = { dragging = false },
                        onDragCancel = { dragging = false },
                        onVerticalDrag = { change, _ ->
                            change.consume()
                            jumpToRatio(change.position.y)
                        }
                    )
                },
            contentAlignment = Alignment.TopCenter
        ) {
            Box(
                Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.14f))
            )
            val thumbHeightPx = with(density) { 36.dp.toPx() }
            val maxTravel = (trackHeightPx - thumbHeightPx).coerceAtLeast(0f)
            Box(
                Modifier
                    .offset(y = with(density) { (maxTravel * currentRatio).toDp() })
                    .width(if (dragging) 8.dp else 6.dp)
                    .height(36.dp)
                    .clip(CircleShape)
                    .background(if (dragging) extra.terracotta else extra.terracotta.copy(alpha = 0.65f))
            )
        }
    }
}
