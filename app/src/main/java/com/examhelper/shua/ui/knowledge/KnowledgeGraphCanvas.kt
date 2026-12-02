package com.examhelper.shua.ui.knowledge

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.examhelper.shua.data.db.KnowledgeLink
import com.examhelper.shua.data.db.KnowledgeNode
import com.examhelper.shua.data.knowledge.ForceDirectedLayout
import com.examhelper.shua.ui.sound.Haptics
import com.examhelper.shua.ui.theme.ChipTone
import com.examhelper.shua.ui.theme.GlassSurface
import com.examhelper.shua.ui.theme.SemanticChip
import com.examhelper.shua.ui.theme.serifTitle
import com.examhelper.shua.ui.theme.shuaColors
import kotlin.math.hypot

enum class GraphColorMode(val label: String) {
    MASTERY("按掌握度"),
    CHAPTER("按章节簇")
}

/**
 * Obsidian 风格知识点神经图谱画布：
 * - 力导向布局（父子关系边 + 概念关联边共同驱动）
 * - 支持双指缩放、拖动画布、直接拖曳单节点、点击高亮 1-hop 邻接关系与边标签
 */
@Composable
fun KnowledgeGraphCanvas(
    nodes: List<KnowledgeNode>,
    links: List<KnowledgeLink>,
    highlightNodeIds: Set<Long> = emptySet(),
    onOpenNode: (KnowledgeNode) -> Unit,
    onPracticeNode: (KnowledgeNode) -> Unit,
    modifier: Modifier = Modifier
) {
    val extra = shuaColors
    val textMeasurer = rememberTextMeasurer()
    var colorMode by remember { mutableStateOf(GraphColorMode.MASTERY) }
    var selectedId by remember { mutableStateOf<Long?>(null) }

    // 视图变换状态：zoom 与画布中心偏移
    var scale by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }

    // 节点位置（世界坐标，中心为 0,0）
    val positions = remember { mutableStateMapOf<Long, Offset>() }

    // 构建物理图输入（包含 parentId 隐式层级边 + KnowledgeLink 显式语义边）
    val nodeIdsSet = remember(nodes) { nodes.map { it.id }.toSet() }
    val allEdges = remember(nodes, links) {
        val list = ArrayList<Triple<Long, Long, String>>()
        val dedup = HashSet<Pair<Long, Long>>()
        links.forEach { l ->
            if (l.fromNodeId in nodeIdsSet && l.toNodeId in nodeIdsSet && l.fromNodeId != l.toNodeId) {
                val key = if (l.fromNodeId < l.toNodeId) l.fromNodeId to l.toNodeId else l.toNodeId to l.fromNodeId
                if (dedup.add(key)) list += Triple(l.fromNodeId, l.toNodeId, l.relationLabel)
            }
        }
        nodes.forEach { n ->
            val p = n.parentId
            if (p != null && p in nodeIdsSet && p != n.id) {
                val key = if (p < n.id) p to n.id else n.id to p
                if (dedup.add(key)) list += Triple(p, n.id, "细分")
            }
        }
        list
    }

    val degreeMap = remember(nodes, allEdges) {
        val m = HashMap<Long, Int>(nodes.size)
        allEdges.forEach { (u, v, _) ->
            m[u] = (m[u] ?: 0) + 1
            m[v] = (m[v] ?: 0) + 1
        }
        m
    }

    // 计算节点所属顶层根节点（用于按章节簇着色）
    val rootClusterMap = remember(nodes) {
        val byId = nodes.associateBy { it.id }
        val res = HashMap<Long, Long>(nodes.size)
        nodes.forEach { n ->
            var cur = n
            val visited = hashSetOf(cur.id)
            while (cur.parentId != null) {
                val p = byId[cur.parentId] ?: break
                if (!visited.add(p.id)) break
                cur = p
            }
            res[n.id] = cur.id
        }
        res
    }

    LaunchedEffect(nodes, allEdges) {
        if (nodes.isEmpty()) {
            positions.clear()
            return@LaunchedEffect
        }
        val engine = ForceDirectedLayout(width = 960f, height = 960f)
        val inputs = nodes.map { ForceDirectedLayout.NodeInput(it.id, degreeMap[it.id] ?: 0) }
        val edges = allEdges.map { (u, v, label) ->
            ForceDirectedLayout.EdgeInput(u, v, if (label == "细分") 1.25f else 0.9f)
        }
        val computed = engine.compute(inputs, edges, iterations = 130)
        positions.clear()
        computed.forEach { (id, pos) -> positions[id] = Offset(pos.x, pos.y) }
    }

    val clusterPalette = remember {
        listOf(
            Color(0xFFD97757),
            Color(0xFF2E6F4E),
            Color(0xFFD97706),
            Color(0xFF4B7BEC),
            Color(0xFF8854D0),
            Color(0xFF20BF6B),
            Color(0xFFEB3B5A),
            Color(0xFF0FB9B1)
        )
    }

    val nodeById = remember(nodes) { nodes.associateBy { it.id } }
    val selectedNode = selectedId?.let { nodeById[it] }
    val neighborIds = remember(selectedId, allEdges) {
        val sid = selectedId ?: return@remember emptySet<Long>()
        buildSet {
            add(sid)
            allEdges.forEach { (u, v, _) ->
                if (u == sid) add(v)
                if (v == sid) add(u)
            }
        }
    }

    var draggingNodeId by remember { mutableStateOf<Long?>(null) }

    Box(modifier.fillMaxSize()) {
        val surfaceOutline = MaterialTheme.colorScheme.outline
        val onSurface = MaterialTheme.colorScheme.onSurface
        val primary = MaterialTheme.colorScheme.primary

        Canvas(
            Modifier
                .fillMaxSize()
                // 双指缩放 + 单指平移画布（未命中拖拽节点时生效）
                .pointerInput(nodes, scale, pan) {
                    detectTransformGestures { centroid, gesturePan, zoom, _ ->
                        if (draggingNodeId != null) return@detectTransformGestures
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val oldScale = scale
                        val newScale = (scale * zoom).coerceIn(0.35f, 3.2f)
                        val factor = if (oldScale > 0f) newScale / oldScale else 1f
                        pan = (pan + gesturePan) * factor + (centroid - center) * (1f - factor)
                        scale = newScale
                    }
                }
                // 点击选中节点（命中半径随缩放适配）
                .pointerInput(nodes, scale, pan) {
                    detectTapGestures { tap ->
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val worldTap = (tap - center - pan) / scale
                        val hit = nodes.minByOrNull { n ->
                            val p = positions[n.id] ?: return@minByOrNull Float.MAX_VALUE
                            hypot(p.x - worldTap.x, p.y - worldTap.y)
                        }
                        val hitPos = hit?.let { positions[it.id] }
                        val hitRadius = (28f + (degreeMap[hit?.id] ?: 0) * 2.5f) / scale.coerceAtLeast(0.6f)
                        if (hit != null && hitPos != null && hypot(hitPos.x - worldTap.x, hitPos.y - worldTap.y) <= hitRadius) {
                            Haptics.tap()
                            selectedId = if (selectedId == hit.id) null else hit.id
                        } else {
                            selectedId = null
                        }
                    }
                }
                // 拖拽单个节点位置（长按/按住节点即可微调图谱）
                .pointerInput(nodes, scale, pan) {
                    detectDragGestures(
                        onDragStart = { start ->
                            val center = Offset(size.width / 2f, size.height / 2f)
                            val world = (start - center - pan) / scale
                            val hit = nodes.minByOrNull { n ->
                                val p = positions[n.id] ?: return@minByOrNull Float.MAX_VALUE
                                hypot(p.x - world.x, p.y - world.y)
                            }
                            val p = hit?.let { positions[it.id] }
                            if (hit != null && p != null && hypot(p.x - world.x, p.y - world.y) <= 28f / scale.coerceAtLeast(0.6f)) {
                                draggingNodeId = hit.id
                                selectedId = hit.id
                                Haptics.tick()
                            } else {
                                draggingNodeId = null
                            }
                        },
                        onDrag = { change, dragAmount ->
                            val dragId = draggingNodeId
                            if (dragId != null) {
                                change.consume()
                                val cur = positions[dragId] ?: Offset.Zero
                                positions[dragId] = cur + dragAmount / scale
                            } else {
                                change.consume()
                                pan += dragAmount
                            }
                        },
                        onDragEnd = { draggingNodeId = null },
                        onDragCancel = { draggingNodeId = null }
                    )
                }
        ) {
            val center = Offset(size.width / 2f, size.height / 2f)
            fun toScreen(world: Offset): Offset = center + pan + world * scale

            // 1. 绘制连线与选中态关系标签
            allEdges.forEach { (u, v, label) ->
                val pu = positions[u] ?: return@forEach
                val pv = positions[v] ?: return@forEach
                val su = toScreen(pu)
                val sv = toScreen(pv)
                val isFocus = selectedId != null && (u == selectedId || v == selectedId)
                val dimmed = selectedId != null && !isFocus
                val lineColor = when {
                    isFocus -> extra.terracotta.copy(alpha = 0.88f)
                    dimmed -> surfaceOutline.copy(alpha = 0.14f)
                    label == "细分" -> surfaceOutline.copy(alpha = 0.34f)
                    else -> extra.amber.copy(alpha = 0.45f)
                }
                drawLine(
                    color = lineColor,
                    start = su,
                    end = sv,
                    strokeWidth = if (isFocus) 2.4f * scale.coerceIn(0.8f, 1.5f) else 1.2f * scale.coerceIn(0.7f, 1.3f)
                )

                if (isFocus && label.isNotBlank() && scale >= 0.65f) {
                    val mid = Offset((su.x + sv.x) / 2f, (su.y + sv.y) / 2f)
                    drawNodeLabel(
                        textMeasurer = textMeasurer,
                        text = label,
                        centerTop = mid,
                        color = extra.terracottaDeep,
                        fontSizeSp = 10f
                    )
                }
            }

            // 2. 绘制节点圆点与标题
            nodes.forEach { node ->
                val wp = positions[node.id] ?: return@forEach
                val sp = toScreen(wp)
                val deg = degreeMap[node.id] ?: 0
                val isRoot = node.parentId == null
                val baseRadius = (if (isRoot) 14f else 9.5f) + (deg.coerceAtMost(6) * 1.4f)
                val radius = (baseRadius * scale).coerceIn(6f, 36f)

                val isSelected = node.id == selectedId
                val inFocus = selectedId == null || node.id in neighborIds
                val isExternalHighlight = node.id in highlightNodeIds

                val nodeColor = when (colorMode) {
                    GraphColorMode.MASTERY -> when {
                        node.masteryTotal == 0 -> surfaceOutline.copy(alpha = 0.72f)
                        node.masteryCorrect.toFloat() / node.masteryTotal >= 0.75f -> extra.verdant
                        node.masteryCorrect.toFloat() / node.masteryTotal >= 0.5f -> extra.amber
                        else -> extra.sage
                    }
                    GraphColorMode.CHAPTER -> {
                        val clusterId = rootClusterMap[node.id] ?: node.id
                        clusterPalette[((clusterId % clusterPalette.size).toInt()).let { if (it < 0) -it else it }]
                    }
                }
                val alpha = if (inFocus) 1f else 0.20f

                if (isSelected || isExternalHighlight) {
                    drawCircle(
                        color = primary.copy(alpha = 0.24f),
                        radius = radius + 6.dp.toPx(),
                        center = sp
                    )
                }

                drawCircle(
                    color = nodeColor.copy(alpha = alpha),
                    radius = radius,
                    center = sp
                )

                if (isSelected || isRoot) {
                    drawCircle(
                        color = Color.White.copy(alpha = alpha * 0.85f),
                        radius = radius,
                        center = sp,
                        style = Stroke(width = if (isSelected) 2.5.dp.toPx() else 1.2.dp.toPx())
                    )
                }

                // 足够放大或焦点节点才绘制文字，避免节点密集时文字糊成一团
                if (isSelected || (inFocus && (scale >= 0.85f || isRoot))) {
                    drawNodeLabel(
                        textMeasurer = textMeasurer,
                        text = node.title,
                        centerTop = Offset(sp.x, sp.y + radius + 4f),
                        color = onSurface.copy(alpha = alpha),
                        fontSizeSp = if (isRoot) 11.5f else 10.5f
                    )
                }
            }
        }

        // 顶部图例与控制条
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f))
                    .border(1.dp, extra.creamLine, RoundedCornerShape(14.dp))
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                GraphColorMode.entries.forEach { mode ->
                    val on = colorMode == mode
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (on) extra.terracottaSoft else Color.Transparent)
                            .clickable {
                                Haptics.tap()
                                colorMode = mode
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            mode.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (on) extra.terracottaDeep else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Box(
                Modifier
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
                    .border(1.dp, extra.creamLine, CircleShape)
                    .clickable {
                        Haptics.tap()
                        scale = 1f
                        pan = Offset.Zero
                    }
                    .padding(9.dp)
            ) {
                Icon(
                    Icons.Filled.CenterFocusStrong,
                    contentDescription = "居中复位",
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 图例（按掌握度着色时提示颜色含义）
        if (colorMode == GraphColorMode.MASTERY && selectedNode == null) {
            Row(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 14.dp, bottom = 14.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.88f))
                    .border(1.dp, extra.creamLine, RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LegendDot("已掌握", extra.verdant)
                LegendDot("巩固中", extra.amber)
                LegendDot("薄弱", extra.sage)
                LegendDot("未测", MaterialTheme.colorScheme.outline)
            }
        }

        // 选中节点底部预览浮卡
        selectedNode?.let { node ->
            GlassSurface(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(14.dp),
                shape = RoundedCornerShape(20.dp),
                elevation = 10.dp
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            node.title,
                            style = serifTitle(16.sp, FontWeight.Medium),
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (node.masteryTotal > 0) {
                            val pct = (node.masteryCorrect * 100f / node.masteryTotal).toInt()
                            SemanticChip(
                                "掌握 $pct%",
                                if (pct >= 75) ChipTone.Verdant else if (pct >= 50) ChipTone.Amber else ChipTone.Sage
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = "关闭",
                            modifier = Modifier
                                .size(20.dp)
                                .clickable { selectedId = null },
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        node.summary?.ifBlank { null } ?: node.contentMarkdown.take(100),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onOpenNode(node) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) { Text("查看/编辑节点") }
                        Button(
                            onClick = { onPracticeNode(node) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) { Text("以此出题") }
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawNodeLabel(
    textMeasurer: TextMeasurer,
    text: String,
    centerTop: Offset,
    color: Color,
    fontSizeSp: Float
) {
    val clipped = if (text.length > 14) text.take(13) + "…" else text
    val result = textMeasurer.measure(
        text = clipped,
        style = TextStyle(color = color, fontSize = fontSizeSp.sp, fontWeight = FontWeight.Medium)
    )
    drawText(
        textLayoutResult = result,
        topLeft = Offset(
            (centerTop.x - result.size.width / 2f).coerceIn(4f, size.width - result.size.width - 4f),
            centerTop.y.coerceIn(4f, size.height - result.size.height - 4f)
        )
    )
}
