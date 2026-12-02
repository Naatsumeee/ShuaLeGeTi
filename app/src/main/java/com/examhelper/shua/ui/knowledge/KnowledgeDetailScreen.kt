package com.examhelper.shua.ui.knowledge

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
import androidx.compose.foundation.lazy.items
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
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.viewmodel.compose.viewModel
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
    var menuOpen by remember { mutableStateOf(false) }
    var inspectingNode by remember { mutableStateOf<KnowledgeNode?>(null) }
    var addingParent by remember { mutableStateOf<KnowledgeNode?>(null) }
    var showAddNode by remember { mutableStateOf(false) }
    var showRebuild by remember { mutableStateOf(false) }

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

    val rows = remember(nodes, collapsedIds) { KnowledgeRepository.flattenTree(nodes, collapsedIds) }
    val summary = remember(nodes) { KnowledgeRepository.summarizeMastery(nodes) }

    Box(Modifier.fillMaxSize().safeTopPadding().safeBottomPadding(minBottom = 6.dp)) {
        Column(Modifier.fillMaxSize()) {
            CompactTopBar(
                title = kb?.name ?: "知识库",
                onBack = onBack
            ) {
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
                    }
                }
            }

            // 视图切换条 + 状态摘要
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
                    listOf("树状大纲", "神经图谱").forEachIndexed { idx, label ->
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
                summary.accuracyPercent?.let { pct ->
                    SemanticChip("掌握 $pct%", if (pct >= 75) ChipTone.Verdant else if (pct >= 50) ChipTone.Amber else ChipTone.Sage)
                } ?: SemanticChip("${nodes.size} 节点", ChipTone.Neutral)
            }

            kb?.let { cur ->
                if (cur.status == "BUILDING") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                        val p = if (cur.buildTotal > 0) (cur.buildProgress.toFloat() / cur.buildTotal).coerceIn(0f, 1f) else null
                        if (p != null) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                        else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(3.dp))
                        Text(cur.buildMessage ?: "提炼中…", style = MaterialTheme.typography.labelSmall, color = extra.terracotta)
                    }
                }
            }

            if (viewMode == 0) {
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
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 90.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(rows, key = { it.node.id }) { row ->
                            val node = row.node
                            val isCollapsed = node.id in collapsedIds
                            val indent = (row.depth * 16).coerceAtMost(64).dp
                            val rate = row.subtreeMasteryRate
                            val statusColor = when {
                                rate == null -> MaterialTheme.colorScheme.outline
                                rate >= 0.75f -> extra.verdant
                                rate >= 0.50f -> extra.amber
                                else -> extra.sage
                            }
                            val linkCount = links.count { it.fromNodeId == node.id || it.toNodeId == node.id }

                            PaperCard(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(start = indent),
                                shape = RoundedCornerShape(16.dp),
                                onClick = { inspectingNode = node }
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (row.hasChildren) {
                                        Icon(
                                            if (isCollapsed) Icons.Filled.ExpandMore else Icons.Filled.ExpandLess,
                                            contentDescription = "展开/折叠",
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clickable {
                                                    collapsedIds = if (isCollapsed) collapsedIds - node.id else collapsedIds + node.id
                                                },
                                            tint = extra.terracotta
                                        )
                                        Spacer(Modifier.width(6.dp))
                                    } else {
                                        Box(Modifier.size(8.dp).clip(CircleShape).background(statusColor))
                                        Spacer(Modifier.width(10.dp))
                                    }

                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(
                                            node.title,
                                            style = serifTitle(if (row.depth == 0) 16.sp else 14.5.sp, FontWeight.Medium),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        if (!node.summary.isNullOrBlank()) {
                                            Text(
                                                node.summary,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        val keywords = JsonCodec.decodeStringList(node.keywordsJson)
                                        if (keywords.isNotEmpty() || linkCount > 0 || row.hasChildren) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                if (row.hasChildren) {
                                                    MonoText("${row.childCount} 子项", size = 10.sp, color = MaterialTheme.colorScheme.outline)
                                                }
                                                if (linkCount > 0) {
                                                    MonoText("$linkCount 关联", size = 10.sp, color = extra.amber)
                                                }
                                                keywords.take(3).forEach { kw ->
                                                    SemanticChip(kw, ChipTone.Neutral)
                                                }
                                            }
                                        }
                                    }

                                    if (rate != null) {
                                        MonoText("${(rate * 100).toInt()}%", size = 12.sp, color = statusColor)
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                KnowledgeGraphCanvas(
                    nodes = nodes,
                    links = links,
                    highlightNodeIds = highlightIds,
                    onOpenNode = { inspectingNode = it },
                    onPracticeNode = { node ->
                        val subtree = KnowledgeRepository.collectSubtreeIds(nodes, setOf(node.id)).toList()
                        onPractice(kbId, subtree)
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // 底部悬浮快速 AI 出题按钮（大纲模式时可见）
        if (viewMode == 0 && nodes.isNotEmpty()) {
            Button(
                onClick = { onPractice(kbId, emptyList()) },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 24.dp, vertical = 16.dp)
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
        // 读取最新节点对象，避免编辑后弹窗里还是旧引用
        val liveNode = nodes.firstOrNull { it.id == target.id } ?: target
        NodeDetailAndEditDialog(
            node = liveNode,
            allNodes = nodes,
            links = links.filter { it.fromNodeId == liveNode.id || it.toNodeId == liveNode.id },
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
    onPractice: () -> Unit
) {
    val extra = shuaColors
    val nodeById = remember(allNodes) { allNodes.associateBy { it.id } }
    var editing by remember { mutableStateOf(false) }
    var title by remember(node) { mutableStateOf(node.title) }
    var summary by remember(node) { mutableStateOf(node.summary.orEmpty()) }
    var md by remember(node) { mutableStateOf(node.contentMarkdown) }
    var kw by remember(node) { mutableStateOf(JsonCodec.decodeStringList(node.keywordsJson).joinToString("，")) }
    var parentId by remember(node) { mutableStateOf(node.parentId) }
    var parentMenuOpen by remember { mutableStateOf(false) }

    var showAddLink by remember { mutableStateOf(false) }
    var linkTargetMenu by remember { mutableStateOf(false) }
    var linkTarget by remember { mutableStateOf<KnowledgeNode?>(allNodes.firstOrNull { it.id != node.id }) }
    var linkLabel by remember { mutableStateOf("对比") }

    Dialog(onDismissRequest = onDismiss) {
        PaperCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (editing) "编辑知识点" else node.title,
                        style = serifTitle(17.sp, FontWeight.Medium),
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        if (editing) Icons.Filled.Close else Icons.Filled.Edit,
                        contentDescription = null,
                        modifier = Modifier
                            .size(20.dp)
                            .clickable { editing = !editing },
                        tint = extra.terracotta
                    )
                    Spacer(Modifier.width(12.dp))
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "关闭",
                        modifier = Modifier.size(20.dp).clickable(onClick = onDismiss)
                    )
                }

                if (!editing) {
                    val keywords = JsonCodec.decodeStringList(node.keywordsJson)
                    if (keywords.isNotEmpty() || node.masteryTotal > 0) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                            if (node.masteryTotal > 0) {
                                val pct = (node.masteryCorrect * 100f / node.masteryTotal).toInt()
                                SemanticChip(
                                    "掌握 $pct% (${node.masteryCorrect}/${node.masteryTotal})",
                                    if (pct >= 75) ChipTone.Verdant else if (pct >= 50) ChipTone.Amber else ChipTone.Sage
                                )
                            }
                            keywords.forEach { SemanticChip(it, ChipTone.Neutral) }
                        }
                    }

                    if (node.contentMarkdown.isNotBlank()) {
                        Markdown.MarkdownText(
                            text = node.contentMarkdown,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    } else if (!node.summary.isNullOrBlank()) {
                        Text(node.summary, style = MaterialTheme.typography.bodyMedium)
                    }

                    // 关联知识点区块
                    Box(Modifier.fillMaxWidth().height(1.dp).background(extra.creamLine))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("关联知识点（${links.size}）", style = serifTitle(14.sp, FontWeight.Medium), modifier = Modifier.weight(1f))
                        TextButton(onClick = { showAddLink = !showAddLink }) {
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

                    links.forEach { l ->
                        val peerId = if (l.fromNodeId == node.id) l.toNodeId else l.fromNodeId
                        val peerTitle = nodeById[peerId]?.title ?: "未知节点"
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SemanticChip(l.relationLabel, ChipTone.Amber)
                            Spacer(Modifier.width(8.dp))
                            Text(peerTitle, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "断开关联",
                                modifier = Modifier.size(16.dp).clickable { onDeleteLink(l.id) },
                                tint = MaterialTheme.colorScheme.outline
                            )
                        }
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onAddChild,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) { Text("+ 子节点") }
                        Button(
                            onClick = onPractice,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) { Text("专项出题") }
                    }
                    TextButton(
                        onClick = onDelete,
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(16.dp), tint = extra.sage)
                        Spacer(Modifier.width(4.dp))
                        Text("删除此节点（含子节点）", color = extra.sage)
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
                        minLines = 5,
                        maxLines = 10,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            onSave(title, summary.ifBlank { null }, md, kw, parentId)
                            editing = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("保存修改") }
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
    var styleKey by remember(kb) { mutableStateOf(kb.styleKey) }
    var customPrompt by remember(kb) { mutableStateOf(kb.customStylePrompt.orEmpty()) }

    Dialog(onDismissRequest = onDismiss) {
        PaperCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("切换风格并重新生成", style = serifTitle(17.sp, FontWeight.Medium))
                Text(
                    "注意：重生成将用新风格替换当前全部 AI 提炼的知识点与关系边。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KnowledgeStyles.PRESETS.forEach { spec ->
                        FilterChip(selected = styleKey == spec.key, onClick = { styleKey = spec.key }, label = { Text(spec.label) })
                    }
                    FilterChip(selected = styleKey == KnowledgeStyles.CUSTOM_KEY, onClick = { styleKey = KnowledgeStyles.CUSTOM_KEY }, label = { Text("纯自定义") })
                }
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
                    Button(onClick = { onConfirm(styleKey, customPrompt.ifBlank { null }) }) { Text("开始重生成") }
                }
            }
        }
    }
}
