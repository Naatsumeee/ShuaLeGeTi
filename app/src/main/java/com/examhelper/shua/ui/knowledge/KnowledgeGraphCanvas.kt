package com.examhelper.shua.ui.knowledge

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.examhelper.shua.data.db.KnowledgeLink
import com.examhelper.shua.data.db.KnowledgeNode
import com.examhelper.shua.data.knowledge.ForceGraphSimulation
import com.examhelper.shua.data.knowledge.GraphLabelFormatter
import com.examhelper.shua.data.knowledge.LabelCollisionPlacer
import com.examhelper.shua.ui.sound.Haptics
import com.examhelper.shua.ui.theme.ChipTone
import com.examhelper.shua.ui.theme.GlassSurface
import com.examhelper.shua.ui.theme.SemanticChip
import com.examhelper.shua.ui.theme.serifTitle
import com.examhelper.shua.ui.theme.shuaColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

enum class GraphColorMode(val label: String) {
    MASTERY("按掌握度"),
    CHAPTER("按章节簇")
}

/**
 * Obsidian 风格知识点神经图谱画布（v1.5 性能与手感重构版）：
 * 1. 单一 awaitEachGesture 统一接管双指捏合缩放、单指拖动画布（带惯性滑行）、单节点物理牵引与点击聚焦，绝不断触；
 * 2. 后台线程预热 ForceGraphSimulation，拖动节点实时拉扯邻接网络，松手阻尼自然回弹并自动休眠；
 * 3. 视口裁剪（滑到哪渲染到哪）+ 按缩放层级 LOD（大库缩小时仅显 1~2 级骨架，放大渐进显现深层子节点）；
 * 4. 原生 Paint.drawText + LabelCollisionPlacer 屏幕空间自动避让，零每帧 TextLayout OOM 崩溃。
 */
@Composable
fun KnowledgeGraphCanvas(
    nodes: List<KnowledgeNode>,
    links: List<KnowledgeLink>,
    highlightNodeIds: Set<Long> = emptySet(),
    focusNodeId: Long? = null,
    onOpenNode: (KnowledgeNode) -> Unit,
    onPracticeNode: (KnowledgeNode) -> Unit,
    modifier: Modifier = Modifier
) {
    val extra = shuaColors
    val density = LocalDensity.current

    var colorMode by remember { mutableStateOf(GraphColorMode.MASTERY) }
    var selectedId by remember(focusNodeId) { mutableStateOf(focusNodeId) }

    // 相机变换状态（用 State 供 Canvas 读，不放进 pointerInput key！）
    var scale by remember { mutableFloatStateOf(0.85f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var panVelocity by remember { mutableStateOf(Offset.Zero) }
    var frameTick by remember { mutableLongStateOf(0L) }
    var loadingLayout by remember { mutableStateOf(true) }
    var simulation by remember { mutableStateOf<ForceGraphSimulation?>(null) }

    // 预计算节点深度、根簇与全部边（父子边 + 语义关联边）
    val nodeById = remember(nodes) { nodes.associateBy { it.id } }
    val nodeIdsSet = remember(nodes) { nodeById.keys }

    val (depthMap, rootClusterMap) = remember(nodes) {
        val dMap = HashMap<Long, Int>(nodes.size)
        val cMap = HashMap<Long, Long>(nodes.size)
        nodes.forEach { n ->
            var cur = n
            var d = 0
            val seen = hashSetOf(cur.id)
            while (cur.parentId != null) {
                val p = nodeById[cur.parentId] ?: break
                if (!seen.add(p.id)) break
                cur = p
                d++
            }
            dMap[n.id] = d
            cMap[n.id] = cur.id
        }
        dMap to cMap
    }

    val allEdges = remember(nodes, links) {
        val list = ArrayList<QuadEdge>()
        val dedup = HashSet<Pair<Long, Long>>()
        links.forEach { l ->
            if (l.fromNodeId in nodeIdsSet && l.toNodeId in nodeIdsSet && l.fromNodeId != l.toNodeId) {
                val key = if (l.fromNodeId < l.toNodeId) l.fromNodeId to l.toNodeId else l.toNodeId to l.fromNodeId
                if (dedup.add(key)) list += QuadEdge(l.fromNodeId, l.toNodeId, l.relationLabel, false, l.weight)
            }
        }
        nodes.forEach { n ->
            val p = n.parentId
            if (p != null && p in nodeIdsSet && p != n.id) {
                val key = if (p < n.id) p to n.id else n.id to p
                if (dedup.add(key)) list += QuadEdge(p, n.id, "", true, 1.2f)
            }
        }
        list
    }

    val degreeMap = remember(nodes, allEdges) {
        val m = HashMap<Long, Int>(nodes.size)
        allEdges.forEach { e ->
            m[e.u] = (m[e.u] ?: 0) + 1
            m[e.v] = (m[e.v] ?: 0) + 1
        }
        m
    }

    // 在 Default 后台线程计算初始力导向布局，防止百节点阻塞主线程
    LaunchedEffect(nodes, allEdges) {
        if (nodes.isEmpty()) {
            simulation = null
            loadingLayout = false
            return@LaunchedEffect
        }
        loadingLayout = true
        val sim = withContext(Dispatchers.Default) {
            val specs = nodes.map { n ->
                val depth = depthMap[n.id] ?: 0
                val deg = degreeMap[n.id] ?: 0
                val r = when (depth) {
                    0 -> 15.5f + deg.coerceAtMost(8) * 1.1f
                    1 -> 10.5f + deg.coerceAtMost(6) * 0.9f
                    else -> 7.5f + deg.coerceAtMost(5) * 0.7f
                }
                ForceGraphSimulation.BodySpec(
                    id = n.id,
                    parentId = n.parentId,
                    depth = depth,
                    degree = deg,
                    radius = r
                )
            }
            val springEdges = allEdges.map {
                ForceGraphSimulation.SpringEdge(it.u, it.v, it.weight, it.isHierarchy)
            }
            ForceGraphSimulation.create(specs, springEdges).also {
                val warmSteps = if (nodes.size > 150) 65 else 95
                it.warmUp(warmSteps)
                // 预留极轻入场呼吸感
                it.reheat(0.16f)
            }
        }
        simulation = sim
        // 根据规模自适应初始缩放，百节点默认缩至舒适概览尺度（LOD 自动收起深层，避免密密麻麻）
        scale = when {
            nodes.size > 120 -> 0.48f
            nodes.size > 60 -> 0.65f
            else -> 0.92f
        }
        pan = Offset.Zero
        loadingLayout = false
        frameTick++
    }

    // 如果传入了 focusNodeId，飞镜到该节点并放大显示
    LaunchedEffect(focusNodeId, simulation) {
        val targetId = focusNodeId ?: return@LaunchedEffect
        val body = simulation?.bodyOf(targetId) ?: return@LaunchedEffect
        scale = 1.25f
        pan = Offset(-body.x * scale, -body.y * scale)
        selectedId = targetId
        frameTick++
    }

    // 实时动画驱动循环：物理引擎活跃或画布惯性滑行时按帧刷新，静止时自动挂起零耗电
    LaunchedEffect(simulation) {
        val sim = simulation ?: return@LaunchedEffect
        while (true) {
            withFrameNanos {
                var moved = false
                if (!sim.isSleeping) {
                    sim.step()
                    moved = true
                }
                if (panVelocity.getDistance() > 0.6f) {
                    pan += panVelocity
                    panVelocity *= 0.88f
                    moved = true
                } else if (panVelocity != Offset.Zero) {
                    panVelocity = Offset.Zero
                }
                if (moved) frameTick++
            }
        }
    }

    val neighborIds = remember(selectedId, allEdges) {
        val sid = selectedId ?: return@remember emptySet<Long>()
        buildSet {
            add(sid)
            allEdges.forEach { e ->
                if (e.u == sid) add(e.v)
                if (e.v == sid) add(e.u)
            }
        }
    }

    // LOD 层级决定：节点过多时，缩放较小时仅显示低层级，放大后自动细化渲染
    val lodMaxDepth = remember(nodes.size, scale) {
        when {
            nodes.size <= 45 -> Int.MAX_VALUE
            scale < 0.56f -> 0
            scale < 0.92f -> 1
            scale < 1.35f -> 2
            else -> Int.MAX_VALUE
        }
    }

    val isNodeVisibleInLod: (Long) -> Boolean = remember(lodMaxDepth, depthMap, neighborIds, highlightNodeIds) {
        { id ->
            (depthMap[id] ?: 0) <= lodMaxDepth || id in neighborIds || id in highlightNodeIds
        }
    }

    // 始终通过 rememberUpdatedState 给单一手势协程读取最新值（彻底消灭手势重启截断！）
    val simState = rememberUpdatedState(simulation)
    val scaleState = rememberUpdatedState(scale)
    val panState = rememberUpdatedState(pan)
    val lodCheckState = rememberUpdatedState(isNodeVisibleInLod)
    val selectedIdState = rememberUpdatedState(selectedId)
    val neighborIdsState = rememberUpdatedState(neighborIds)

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

    // 复用 Android 原生无衬线 Paint（常规 + 加粗），零每帧对象分配，彻底防 OOM
    val labelNormalPaint = remember(density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.LEFT
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
    }
    val labelBoldPaint = remember(density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.LEFT
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
    }
    val edgeLabelBgPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    }
    val edgeLabelTextPaint = remember(density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            textSize = with(density) { 10.sp.toPx() }
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
    }

    val selectedNode = selectedId?.let { nodeById[it] }
    var visibleCountOnScreen by remember { mutableIntStateOf(0) }

    Box(modifier.fillMaxSize()) {
        val surfaceOutline = MaterialTheme.colorScheme.outline
        val onSurface = MaterialTheme.colorScheme.onSurface
        val surfaceBg = MaterialTheme.colorScheme.surface
        val primary = MaterialTheme.colorScheme.primary
        val touchSlopPx = with(density) { 8.dp.toPx() }

        Canvas(
            Modifier
                .fillMaxSize()
                // 单一永不重启的手势处理器：双指缩放 + 单指自由拖动(含惯性) + 节点物理拖拽 + 点击选中
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val firstDown = awaitFirstDown(requireUnconsumed = false)
                        panVelocity = Offset.Zero
                        val downPos = firstDown.position
                        val canvasCenter = Offset(size.width / 2f, size.height / 2f)

                        // 命中检测：已有选中节点时，仅允许命中当前聚焦节点及其高亮邻接；
                        // 划动或点击未高亮背景区域一律视为画布背景，彻底防止划动背景时误选中暗淡节点。
                        val curSim = simState.value
                        val curScale = scaleState.value
                        val curPan = panState.value
                        val curSelected = selectedIdState.value
                        val curNeighbors = neighborIdsState.value
                        val worldDown = (downPos - canvasCenter - curPan) / curScale
                        var hitNodeId: Long? = null
                        if (curSim != null) {
                            var bestDist = Float.MAX_VALUE
                            val lodCheck = lodCheckState.value
                            for (b in curSim.bodies) {
                                if (!lodCheck(b.id)) continue
                                if (curSelected != null && b.id !in curNeighbors) continue
                                val d = hypot(b.x - worldDown.x, b.y - worldDown.y)
                                val hitR = max(24f / curScale.coerceAtLeast(0.45f), b.radius + 8f)
                                if (d <= hitR && d < bestDist) {
                                    bestDist = d
                                    hitNodeId = b.id
                                }
                            }
                        }

                        var movedDistance = 0f
                        var isMultiTouch = false
                        var draggingNode: Long? = null
                        var lastPanDelta = Offset.Zero
                        var lastNodeDeltaWorld = Offset.Zero

                        while (true) {
                            val event = awaitPointerEvent()
                            val activePointers = event.changes.filter { it.pressed }
                            if (activePointers.isEmpty()) break

                            if (activePointers.size >= 2) {
                                // 进入多指缩放/平移模式：释放可能误触的单节点锁定
                                if (draggingNode != null) {
                                    simState.value?.unpinNode(draggingNode!!, 0f, 0f)
                                    draggingNode = null
                                }
                                isMultiTouch = true
                                val zoomChange = event.calculateZoom()
                                val panChange = event.calculatePan()
                                val centroid = event.calculateCentroid(useCurrent = true)

                                val oldS = scaleState.value
                                val newS = (oldS * zoomChange).coerceIn(0.22f, 3.6f)
                                val factor = if (oldS > 0f) newS / oldS else 1f
                                pan = (panState.value + panChange) * factor + (centroid - canvasCenter) * (1f - factor)
                                scale = newS
                                frameTick++
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            } else if (!isMultiTouch) {
                                val change = activePointers.first()
                                val delta = change.position - change.previousPosition
                                movedDistance += delta.getDistance()

                                if (movedDistance > touchSlopPx) {
                                    change.consume()
                                    if (hitNodeId != null && draggingNode == null) {
                                        draggingNode = hitNodeId
                                        selectedId = hitNodeId
                                        Haptics.tick()
                                    }

                                    val dNode = draggingNode
                                    if (dNode != null) {
                                        val s = scaleState.value
                                        val worldCur = (change.position - canvasCenter - panState.value) / s
                                        simState.value?.pinNode(dNode, worldCur.x, worldCur.y)
                                        lastNodeDeltaWorld = delta / s
                                        frameTick++
                                    } else {
                                        pan = panState.value + delta
                                        lastPanDelta = delta
                                        frameTick++
                                    }
                                }
                            }
                        }

                        // 抬手收尾：点击 / 节点惯性释放 / 画布惯性滑行
                        if (!isMultiTouch && movedDistance <= touchSlopPx) {
                            if (hitNodeId != null) {
                                Haptics.tap()
                                selectedId = if (selectedId == hitNodeId) null else hitNodeId
                                simState.value?.reheat(0.12f)
                            } else {
                                selectedId = null
                            }
                            frameTick++
                        } else if (draggingNode != null) {
                            simState.value?.unpinNode(
                                draggingNode!!,
                                lastNodeDeltaWorld.x * 0.45f,
                                lastNodeDeltaWorld.y * 0.45f
                            )
                            Haptics.tap()
                            frameTick++
                        } else if (!isMultiTouch && lastPanDelta.getDistance() > 2.5f) {
                            panVelocity = lastPanDelta * 0.85f
                            frameTick++
                        }
                    }
                }
        ) {
            // 读取 frameTick 触发每帧重绘
            @Suppress("UNUSED_VARIABLE")
            val tick = frameTick
            val sim = simulation ?: return@Canvas

            val center = Offset(size.width / 2f, size.height / 2f)
            fun toScreen(wx: Float, wy: Float): Offset = Offset(center.x + pan.x + wx * scale, center.y + pan.y + wy * scale)

            // 暖纸点阵背景（随画布平移，增强空间移动反馈）
            val dotSpacing = (42f * scale).coerceIn(22f, 72f)
            val dotColor = surfaceOutline.copy(alpha = if (extra.isDark) 0.14f else 0.18f)
            val startX = ((center.x + pan.x) % dotSpacing + dotSpacing) % dotSpacing
            val startY = ((center.y + pan.y) % dotSpacing + dotSpacing) % dotSpacing
            var gx = startX
            while (gx < size.width) {
                var gy = startY
                while (gy < size.height) {
                    drawCircle(dotColor, radius = 1.2.dp.toPx(), center = Offset(gx, gy))
                    gy += dotSpacing
                }
                gx += dotSpacing
            }

            // 视口裁剪边界（含 110px 缓冲，保证连线和平滑移入不闪现）
            val cullPad = 110f
            val minX = -cullPad
            val maxX = size.width + cullPad
            val minY = -cullPad
            val maxY = size.height + cullPad

            // 缓存所有可见节点的屏幕坐标
            val screenPos = HashMap<Long, Offset>(sim.bodies.size)
            val visibleBodies = ArrayList<ForceGraphSimulation.Body>(min(sim.bodies.size, 128))
            for (b in sim.bodies) {
                if (!isNodeVisibleInLod(b.id)) continue
                val sp = toScreen(b.x, b.y)
                screenPos[b.id] = sp
                if (sp.x in minX..maxX && sp.y in minY..maxY) {
                    visibleBodies += b
                }
            }
            visibleCountOnScreen = visibleBodies.size

            // 1. 绘制视口内可见边（至少一端在视口内）
            val focusEdgeLabels = ArrayList<Triple<Offset, String, Color>>()
            for (e in allEdges) {
                val su = screenPos[e.u] ?: continue
                val sv = screenPos[e.v] ?: continue
                val uIn = su.x in minX..maxX && su.y in minY..maxY
                val vIn = sv.x in minX..maxX && sv.y in minY..maxY
                if (!uIn && !vIn) continue

                val isFocus = selectedId != null && (e.u == selectedId || e.v == selectedId)
                val dimmed = selectedId != null && !isFocus
                val lineColor = when {
                    isFocus -> extra.terracotta.copy(alpha = 0.88f)
                    dimmed -> surfaceOutline.copy(alpha = 0.10f)
                    e.isHierarchy -> surfaceOutline.copy(alpha = 0.28f)
                    else -> extra.amber.copy(alpha = 0.42f)
                }
                val strokeW = if (isFocus) 2.2f * scale.coerceIn(0.85f, 1.4f) else if (e.isHierarchy) 1.2f else 1.45f

                if (e.isHierarchy) {
                    drawLine(lineColor, su, sv, strokeWidth = strokeW)
                } else {
                    // 语义关联边用极轻的微弯弧线，视觉上与层级树边自然区分
                    val mx = (su.x + sv.x) / 2f
                    val my = (su.y + sv.y) / 2f
                    val dx = sv.x - su.x
                    val dy = sv.y - su.y
                    val bend = 0.08f
                    val ctrl = Offset(mx - dy * bend, my + dx * bend)
                    val path = Path().apply {
                        moveTo(su.x, su.y)
                        quadraticTo(ctrl.x, ctrl.y, sv.x, sv.y)
                    }
                    drawPath(path, color = lineColor, style = Stroke(width = strokeW))
                    if (isFocus && e.label.isNotBlank() && scale >= 0.55f) {
                        focusEdgeLabels += Triple(Offset((mx + ctrl.x) / 2f, (my + ctrl.y) / 2f), e.label, extra.terracottaDeep)
                    }
                }
            }

            // 2. 绘制视口内节点，并收集文字避让候选
            val labelCandidates = ArrayList<LabelCollisionPlacer.Candidate>(visibleBodies.size)
            val formattedById = HashMap<Long, GraphLabelFormatter.FormattedLabel>(visibleBodies.size)
            val baseFontSize = with(density) { 11.5.sp.toPx() }
            val rootFontSize = with(density) { 13.sp.toPx() }

            for (b in visibleBodies) {
                val node = nodeById[b.id] ?: continue
                val sp = screenPos[b.id] ?: continue
                val radius = (b.radius * scale).coerceIn(5.5f, 34f)
                val isSelected = b.id == selectedId
                val inFocus = selectedId == null || b.id in neighborIds
                val isExternalHighlight = b.id in highlightNodeIds
                val alpha = if (inFocus) 1f else 0.16f

                val fillColor = when (colorMode) {
                    GraphColorMode.MASTERY -> when {
                        node.masteryTotal == 0 -> if (b.depth == 0) extra.terracotta.copy(alpha = 0.78f) else surfaceOutline.copy(alpha = 0.72f)
                        node.masteryCorrect.toFloat() / node.masteryTotal >= 0.75f -> extra.verdant
                        node.masteryCorrect.toFloat() / node.masteryTotal >= 0.5f -> extra.amber
                        else -> extra.sage
                    }
                    GraphColorMode.CHAPTER -> {
                        val cid = rootClusterMap[b.id] ?: b.id
                        clusterPalette[((cid % clusterPalette.size).toInt()).let { if (it < 0) -it else it }]
                    }
                }

                // 聚焦或根节点的暖纸外光晕
                if (isSelected || isExternalHighlight) {
                    drawCircle(
                        color = primary.copy(alpha = 0.22f),
                        radius = radius + 8.dp.toPx(),
                        center = sp
                    )
                } else if (b.depth == 0 && inFocus) {
                    drawCircle(
                        color = fillColor.copy(alpha = 0.14f),
                        radius = radius + 4.dp.toPx(),
                        center = sp
                    )
                }

                drawCircle(color = fillColor.copy(alpha = alpha), radius = radius, center = sp)

                if (isSelected || b.depth == 0) {
                    drawCircle(
                        color = Color.White.copy(alpha = alpha * 0.88f),
                        radius = radius,
                        center = sp,
                        style = Stroke(width = if (isSelected) 2.4.dp.toPx() else 1.2.dp.toPx())
                    )
                }

                // 收集高优先级文字标签交给避让器（聚焦节点/根节点/足够放大时参与）
                if (inFocus && (isSelected || b.depth == 0 || scale >= 0.78f || (selectedId != null && b.id in neighborIds))) {
                    val fmt = GraphLabelFormatter.format(node.title, scale, emphasized = isSelected)
                    formattedById[b.id] = fmt
                    val textSizePx = if (b.depth == 0 || isSelected) rootFontSize else baseFontSize
                    labelNormalPaint.textSize = textSizePx
                    labelBoldPaint.textSize = textSizePx
                    val tw = if (fmt.boldPrefix != null) {
                        labelBoldPaint.measureText(fmt.boldPrefix) + labelNormalPaint.measureText(fmt.body)
                    } else if (b.depth == 0 || isSelected) {
                        labelBoldPaint.measureText(fmt.body)
                    } else {
                        labelNormalPaint.measureText(fmt.body)
                    }
                    val priority = when {
                        isSelected -> 1000
                        b.id in highlightNodeIds -> 900
                        selectedId != null && b.id in neighborIds -> 800
                        b.depth == 0 -> 500 + b.degree
                        else -> 200 + b.degree * 5 - b.depth * 30
                    }
                    labelCandidates += LabelCollisionPlacer.Candidate(
                        id = b.id,
                        text = fmt.fullText,
                        anchorX = sp.x,
                        anchorY = sp.y,
                        nodeRadius = radius,
                        textWidth = tw + with(density) { 12.dp.toPx() },
                        textHeight = textSizePx * 1.38f,
                        priority = priority
                    )
                }
            }

            // 3. 原生 Canvas 绘制自动避让后的无衬线节点文字（支持「小标题:内容」前缀加粗）
            val maxLabelsForScale = when {
                selectedId != null -> 32
                scale < 0.65f -> 16
                scale < 1.0f -> 26
                else -> 44
            }
            val labelPadPx = with(density) { 11.dp.toPx() }
            val placedLabels = LabelCollisionPlacer.place(labelCandidates, paddingPx = labelPadPx, maxLabels = maxLabelsForScale)
            val nativeCanvas = drawContext.canvas.nativeCanvas

            edgeLabelBgPaint.color = surfaceBg.copy(alpha = 0.86f).toArgb()
            for (lbl in placedLabels) {
                val isSel = lbl.id == selectedId
                val depth = depthMap[lbl.id] ?: 1
                val fmt = formattedById[lbl.id] ?: GraphLabelFormatter.FormattedLabel(null, lbl.text)
                val textSizePx = if (depth == 0 || isSel) rootFontSize else baseFontSize
                val textColor = (if (isSel) extra.terracottaDeep else onSurface).toArgb()

                labelNormalPaint.textSize = textSizePx
                labelNormalPaint.color = textColor
                labelBoldPaint.textSize = textSizePx
                labelBoldPaint.color = textColor

                nativeCanvas.drawRoundRect(
                    lbl.left,
                    lbl.top,
                    lbl.right,
                    lbl.bottom,
                    10f,
                    10f,
                    edgeLabelBgPaint
                )

                if (fmt.boldPrefix != null) {
                    val pw = labelBoldPaint.measureText(fmt.boldPrefix)
                    val bw = labelNormalPaint.measureText(fmt.body)
                    val startX = lbl.centerX - (pw + bw) / 2f
                    nativeCanvas.drawText(fmt.boldPrefix, startX, lbl.baselineY, labelBoldPaint)
                    nativeCanvas.drawText(fmt.body, startX + pw, lbl.baselineY, labelNormalPaint)
                } else {
                    val p = if (depth == 0 || isSel) labelBoldPaint else labelNormalPaint
                    val w = p.measureText(fmt.body)
                    nativeCanvas.drawText(fmt.body, lbl.centerX - w / 2f, lbl.baselineY, p)
                }
            }

            // 绘制焦点边关系标签
            for ((pos, label, color) in focusEdgeLabels) {
                val tw = edgeLabelTextPaint.measureText(label)
                edgeLabelBgPaint.color = surfaceBg.copy(alpha = 0.92f).toArgb()
                nativeCanvas.drawRoundRect(
                    pos.x - tw / 2f - 8f,
                    pos.y - 14f,
                    pos.x + tw / 2f + 8f,
                    pos.y + 8f,
                    10f,
                    10f,
                    edgeLabelBgPaint
                )
                edgeLabelTextPaint.color = color.toArgb()
                nativeCanvas.drawText(label, pos.x, pos.y + 2f, edgeLabelTextPaint)
            }
        }

        if (loadingLayout) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(color = extra.terracotta, modifier = Modifier.size(28.dp))
                    Text("正在排布神经图谱…", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // 顶部控制条：着色切换 + LOD 状态提示 + 居中复位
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
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
                    .border(1.dp, extra.creamLine, RoundedCornerShape(14.dp))
                    .padding(horizontal = 5.dp, vertical = 4.dp),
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

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (nodes.size > 45) {
                    val lodHint = when (lodMaxDepth) {
                        0 -> "概览(1级) · 放大展开"
                        1 -> "中览(2级) · 放大展开"
                        2 -> "详览(3级)"
                        else -> "全量($visibleCountOnScreen)"
                    }
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.88f))
                            .border(1.dp, extra.creamLine, RoundedCornerShape(10.dp))
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        Text(lodHint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
                        .border(1.dp, extra.creamLine, CircleShape)
                        .clickable {
                            Haptics.tap()
                            scale = if (nodes.size > 120) 0.48f else if (nodes.size > 60) 0.65f else 0.92f
                            pan = Offset.Zero
                            panVelocity = Offset.Zero
                            simulation?.reheat(0.18f)
                            frameTick++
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
        }

        // 左下角掌握度图例
        if (colorMode == GraphColorMode.MASTERY && selectedNode == null) {
            Row(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 14.dp, bottom = 14.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.90f))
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
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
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
                                .clickable { selectedId = null; frameTick++ },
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
                            onClick = { onPracticeNode(node) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) { Text("以此出题") }
                        Button(
                            onClick = { onOpenNode(node) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) { Text("查看节点") }
                    }
                }
            }
        }
    }
}

private data class QuadEdge(
    val u: Long,
    val v: Long,
    val label: String,
    val isHierarchy: Boolean,
    val weight: Float
)

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
