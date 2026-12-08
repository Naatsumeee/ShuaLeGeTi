package com.examhelper.shua.ui.knowledge

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Fill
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
import com.examhelper.shua.ShuaApp
import com.examhelper.shua.data.db.KnowledgeLink
import com.examhelper.shua.data.db.KnowledgeNode
import com.examhelper.shua.data.knowledge.ForceGraphSimulation
import com.examhelper.shua.data.knowledge.GraphLabelFormatter
import com.examhelper.shua.data.knowledge.GraphSettings
import com.examhelper.shua.data.knowledge.LabelCollisionPlacer
import com.examhelper.shua.data.settings.AppSettings
import com.examhelper.shua.ui.sound.Haptics
import com.examhelper.shua.ui.theme.ChipTone
import com.examhelper.shua.ui.theme.GlassSurface
import com.examhelper.shua.ui.theme.MonoText
import com.examhelper.shua.ui.theme.SemanticChip
import com.examhelper.shua.ui.theme.serifTitle
import com.examhelper.shua.ui.theme.shuaColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class GraphColorMode(val label: String) {
    CHAPTER("按章节簇"),
    MASTERY("按掌握度")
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
    val scope = rememberCoroutineScope()
    val settingsStore = remember { ShuaApp.instance.container.settings }
    val appSettings by remember { settingsStore.settings }.collectAsState(initial = AppSettings())

    var colorMode by remember { mutableStateOf(GraphColorMode.CHAPTER) }
    var selectedId by remember(focusNodeId) { mutableStateOf(focusNodeId) }
    var settingsOpen by remember { mutableStateOf(false) }
    var graphSettings by remember { mutableStateOf(appSettings.graphSettings) }
    var initializedSettings by remember { mutableStateOf(false) }
    var draggingSlider by remember { mutableStateOf(false) }
    var growthProgress by remember { mutableFloatStateOf(1f) }

    LaunchedEffect(appSettings.graphSettings) {
        if (!draggingSlider) {
            graphSettings = appSettings.graphSettings
            initializedSettings = true
        }
    }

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

    val parentById = remember(nodes) { nodes.associate { it.id to it.parentId } }
    val growthOrderMap = remember(nodes, depthMap, rootClusterMap) {
        nodes.sortedWith(
            compareBy<KnowledgeNode>(
                { depthMap[it.id] ?: 0 },
                { rootClusterMap[it.id] ?: it.id },
                { it.orderIndex },
                { it.id }
            )
        ).mapIndexed { index, node -> node.id to index }.toMap()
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
                val cur = graphSettings
                it.updateForces(
                    centerForce = cur.centerForce,
                    repelForce = cur.repelForce,
                    linkForce = cur.linkForce,
                    linkDistance = cur.linkDistance,
                    reheatAlpha = 1f
                )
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

    LaunchedEffect(simulation, graphSettings.centerForce, graphSettings.repelForce, graphSettings.linkForce, graphSettings.linkDistance) {
        val sim = simulation ?: return@LaunchedEffect
        sim.updateForces(
            centerForce = graphSettings.centerForce,
            repelForce = graphSettings.repelForce,
            linkForce = graphSettings.linkForce,
            linkDistance = graphSettings.linkDistance,
            reheatAlpha = 0.35f
        )
        frameTick++
    }

    // 实时动画驱动循环：物理引擎活跃、画布惯性滑行或渐进生长动画时按帧刷新，静止时自动挂起零耗电
    LaunchedEffect(simulation) {
        val sim = simulation ?: return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            withFrameNanos { nanos ->
                val dtSec = if (lastNanos == 0L) 0.016f else ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNanos = nanos
                var moved = false
                if (!sim.isSleeping) {
                    sim.step()
                    moved = true
                }
                if (growthProgress < 1f) {
                    growthProgress = (growthProgress + dtSec / 2.2f).coerceAtMost(1f)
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
    val graphSettingsState = rememberUpdatedState(graphSettings)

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
        val touchSlopPx = with(density) { 10.dp.toPx() }
        val minHitPx = with(density) { 28.dp.toPx() }
        val hitPadPx = with(density) { 10.dp.toPx() }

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

                        // 命中检测：使用密度相关的舒适热区（最小 56dp 直径），并按净距离优先命中最近节点
                        val curSim = simState.value
                        val curScale = scaleState.value
                        val curPan = panState.value
                        val curSelected = selectedIdState.value
                        val curNeighbors = neighborIdsState.value
                        val curNodeScale = graphSettingsState.value.nodeScale
                        val worldDown = (downPos - canvasCenter - curPan) / curScale
                        var hitNodeId: Long? = null
                        if (curSim != null) {
                            var bestNetDist = Float.MAX_VALUE
                            var bestCenterDist = Float.MAX_VALUE
                            val lodCheck = lodCheckState.value
                            val safeScale = curScale.coerceAtLeast(0.22f)
                            for (b in curSim.bodies) {
                                if (!lodCheck(b.id)) continue
                                if (curSelected != null && b.id !in curNeighbors) continue
                                val d = hypot(b.x - worldDown.x, b.y - worldDown.y)
                                val drawnR = b.radius * curNodeScale
                                val hitR = max(minHitPx / safeScale, drawnR + hitPadPx / safeScale)
                                val netDist = (d - drawnR).coerceAtLeast(0f)
                                if (d <= hitR && (netDist < bestNetDist || (netDist == bestNetDist && d < bestCenterDist))) {
                                    bestNetDist = netDist
                                    bestCenterDist = d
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

            // 缓存所有可见节点的屏幕坐标（含生长动画过滤）
            val growthQuota = growthProgress * nodes.size.coerceAtLeast(1)
            val screenPos = HashMap<Long, Offset>(sim.bodies.size)
            val growthScaleMap = HashMap<Long, Float>(sim.bodies.size)
            val radiusMap = HashMap<Long, Float>(sim.bodies.size)
            val visibleBodies = ArrayList<ForceGraphSimulation.Body>(min(sim.bodies.size, 128))
            for (b in sim.bodies) {
                if (!isNodeVisibleInLod(b.id)) continue
                val order = growthOrderMap[b.id] ?: 0
                if (growthProgress < 1f && order > growthQuota) continue
                val popScale = if (growthProgress < 1f) {
                    ((growthQuota - order).coerceIn(0f, 1f) * 0.65f + 0.35f)
                } else 1f
                growthScaleMap[b.id] = popScale
                radiusMap[b.id] = (b.radius * graphSettings.nodeScale * scale * popScale).coerceIn(5.5f, 44f)
                val sp = toScreen(b.x, b.y)
                screenPos[b.id] = sp
                if (sp.x in minX..maxX && sp.y in minY..maxY) {
                    visibleBodies += b
                }
            }
            visibleCountOnScreen = visibleBodies.size

            // 1. 绘制视口内可见边（至少一端在视口内）
            val focusEdgeLabels = ArrayList<Triple<Offset, String, Color>>()
            val thicknessMul = graphSettings.linkThickness
            val showArrows = graphSettings.showArrows
            val arrowLenPx = with(density) { (7.5f * thicknessMul.coerceIn(0.75f, 1.5f)).dp.toPx() }
            val arrowHalfW = arrowLenPx * 0.46f

            fun drawArrowHead(tip: Offset, dirX: Float, dirY: Float, color: Color) {
                val angle = atan2(dirY, dirX)
                val backX = tip.x - arrowLenPx * cos(angle)
                val backY = tip.y - arrowLenPx * sin(angle)
                val perpX = -sin(angle) * arrowHalfW
                val perpY = cos(angle) * arrowHalfW
                val arrowPath = Path().apply {
                    moveTo(tip.x, tip.y)
                    lineTo(backX + perpX, backY + perpY)
                    lineTo(backX - perpX, backY - perpY)
                    close()
                }
                drawPath(arrowPath, color = color, style = Fill)
            }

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
                val baseW = if (isFocus) 2.2f * scale.coerceIn(0.85f, 1.4f) else if (e.isHierarchy) 1.2f else 1.45f
                val strokeW = baseW * thicknessMul
                val targetR = (radiusMap[e.v] ?: 8f) + 3f

                if (e.isHierarchy) {
                    drawLine(lineColor, su, sv, strokeWidth = strokeW)
                    if (showArrows) {
                        val dx = sv.x - su.x
                        val dy = sv.y - su.y
                        val dist = hypot(dx, dy)
                        if (dist > targetR + arrowLenPx) {
                            val ux = dx / dist
                            val uy = dy / dist
                            drawArrowHead(Offset(sv.x - ux * targetR, sv.y - uy * targetR), ux, uy, lineColor)
                        }
                    }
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
                    if (showArrows) {
                        val tx = sv.x - ctrl.x
                        val ty = sv.y - ctrl.y
                        val dist = hypot(tx, ty)
                        if (dist > 1f && hypot(dx, dy) > targetR + arrowLenPx) {
                            val ux = tx / dist
                            val uy = ty / dist
                            drawArrowHead(Offset(sv.x - ux * targetR, sv.y - uy * targetR), ux, uy, lineColor)
                        }
                    }
                    if (isFocus && e.label.isNotBlank() && scale >= 0.55f) {
                        focusEdgeLabels += Triple(Offset((mx + ctrl.x) / 2f, (my + ctrl.y) / 2f), e.label, extra.terracottaDeep)
                    }
                }
            }

            // 2. 绘制视口内节点，并收集同级全显文字候选
            val labelCandidates = ArrayList<LabelCollisionPlacer.FlexibleCandidate>(visibleBodies.size)
            val baseFontSize = with(density) { 11.5.sp.toPx() }
            val rootFontSize = with(density) { 13.sp.toPx() }
            val textAlpha = graphSettings.textAlpha.coerceIn(0f, 1f)

            for (b in visibleBodies) {
                val node = nodeById[b.id] ?: continue
                val sp = screenPos[b.id] ?: continue
                val radius = radiusMap[b.id] ?: (b.radius * graphSettings.nodeScale * scale).coerceIn(5.5f, 44f)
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

                // 同级 LOD 内所有活跃节点均纳入候选（不再因 depth/scale 丢弃同级节点标签）
                if (inFocus && textAlpha > 0.01f) {
                    val textSizePx = if (b.depth == 0 || isSelected) rootFontSize else baseFontSize
                    val preferredLen = when {
                        isSelected -> 18
                        scale >= 1.25f -> 16
                        scale >= 0.82f -> 11
                        else -> 8
                    }
                    val priority = when {
                        isSelected -> 1000
                        b.id in highlightNodeIds -> 900
                        selectedId != null && b.id in neighborIds -> 800
                        b.depth == 0 -> 500 + b.degree
                        else -> 200 + b.degree * 5 - b.depth * 30
                    }
                    labelCandidates += LabelCollisionPlacer.FlexibleCandidate(
                        id = b.id,
                        rawTitle = node.title,
                        anchorX = sp.x,
                        anchorY = sp.y,
                        nodeRadius = radius,
                        preferredMaxLen = preferredLen,
                        minLen = 4,
                        textHeight = textSizePx * 1.38f,
                        priority = priority
                    )
                }
            }

            // 3. 原生 Canvas 绘制压缩避让后的无衬线节点文字（同级全部出现，支持「小标题:内容」前缀加粗）
            val nativeCanvas = drawContext.canvas.nativeCanvas
            if (labelCandidates.isNotEmpty() && textAlpha > 0.01f) {
                val labelPadPx = with(density) { 4.dp.toPx() }
                val boxExtraPx = with(density) { 10.dp.toPx() }
                val placedLabels = LabelCollisionPlacer.placeGuaranteed(
                    candidates = labelCandidates,
                    measureWidth = { text ->
                        labelNormalPaint.textSize = baseFontSize
                        labelBoldPaint.textSize = baseFontSize
                        val fmt = GraphLabelFormatter.formatWithMaxLen(text, text.length.coerceAtLeast(2))
                        if (fmt.boldPrefix != null) {
                            labelBoldPaint.measureText(fmt.boldPrefix) + labelNormalPaint.measureText(fmt.body)
                        } else {
                            labelBoldPaint.measureText(fmt.body)
                        }
                    },
                    paddingPx = labelPadPx,
                    boxExtraWidthPx = boxExtraPx
                )

                edgeLabelBgPaint.color = surfaceBg.copy(alpha = 0.86f * textAlpha).toArgb()
                for (lbl in placedLabels) {
                    val isSel = lbl.id == selectedId
                    val depth = depthMap[lbl.id] ?: 1
                    val fmt = GraphLabelFormatter.formatWithMaxLen(lbl.text, lbl.text.length.coerceAtLeast(2))
                    val textSizePx = if (depth == 0 || isSel) rootFontSize else baseFontSize
                    val textColor = (if (isSel) extra.terracottaDeep else onSurface).copy(alpha = textAlpha).toArgb()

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
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(
                            if (settingsOpen) extra.terracottaSoft
                            else MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                        )
                        .border(
                            1.dp,
                            if (settingsOpen) extra.terracotta.copy(alpha = 0.55f) else extra.creamLine,
                            CircleShape
                        )
                        .clickable {
                            Haptics.tap()
                            settingsOpen = !settingsOpen
                        }
                        .padding(9.dp)
                ) {
                    Icon(
                        Icons.Filled.Tune,
                        contentDescription = "图谱调节",
                        modifier = Modifier.size(18.dp),
                        tint = if (settingsOpen) extra.terracottaDeep else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 右侧 Obsidian 风格半透明实时调节面板
        AnimatedVisibility(
            visible = settingsOpen,
            enter = fadeIn() + expandVertically(expandFrom = Alignment.Top),
            exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Top),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 56.dp, end = 12.dp, bottom = if (selectedNode != null) 168.dp else 14.dp)
        ) {
            GraphSettingsPanel(
                settings = graphSettings,
                onChange = { next, commit ->
                    draggingSlider = !commit
                    graphSettings = next.clamped()
                    frameTick++
                    if (commit) {
                        scope.launch { settingsStore.setGraphSettings(graphSettings) }
                    }
                },
                onPlayAnimation = {
                    Haptics.tap()
                    simulation?.resetForGrowthAnimation(parentById)
                    growthProgress = 0f
                    frameTick++
                },
                onResetDefault = {
                    Haptics.tap()
                    draggingSlider = false
                    val def = GraphSettings()
                    graphSettings = def
                    frameTick++
                    scope.launch { settingsStore.setGraphSettings(def) }
                },
                onClose = { settingsOpen = false }
            )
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

@Composable
private fun GraphSettingsPanel(
    settings: GraphSettings,
    onChange: (GraphSettings, commit: Boolean) -> Unit,
    onPlayAnimation: () -> Unit,
    onResetDefault: () -> Unit,
    onClose: () -> Unit
) {
    val extra = shuaColors
    var appearanceExpanded by remember { mutableStateOf(true) }
    var forcesExpanded by remember { mutableStateOf(true) }

    Column(
        Modifier
            .width(248.dp)
            .heightIn(max = 520.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.93f))
            .border(1.dp, extra.creamLineStrong, RoundedCornerShape(18.dp))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "图谱调节",
                style = serifTitle(14.sp, FontWeight.SemiBold),
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onResetDefault,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                modifier = Modifier.height(28.dp)
            ) {
                Text("重置默认", style = MaterialTheme.typography.labelSmall, color = extra.terracotta)
            }
            Icon(
                Icons.Filled.Close,
                contentDescription = "关闭",
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onClose),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        HorizontalDivider(color = extra.creamLine)

        PanelSectionHeader(
            title = "外观",
            expanded = appearanceExpanded,
            onToggle = { appearanceExpanded = !appearanceExpanded }
        )
        if (appearanceExpanded) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("箭头", style = MaterialTheme.typography.bodySmall)
                Switch(
                    checked = settings.showArrows,
                    onCheckedChange = {
                        Haptics.tick()
                        onChange(settings.copy(showArrows = it), true)
                    },
                    colors = SwitchDefaults.colors(checkedTrackColor = extra.terracotta)
                )
            }
            SettingSliderRow(
                label = "文本透明度",
                valueText = String.format(Locale.US, "%.2f", settings.textAlpha),
                value = settings.textAlpha,
                range = 0f..1f,
                onValueChange = { onChange(settings.copy(textAlpha = it), false) },
                onValueChangeFinished = { onChange(settings, true) }
            )
            SettingSliderRow(
                label = "节点大小",
                valueText = String.format(Locale.US, "%.2f", settings.nodeScale),
                value = settings.nodeScale,
                range = 0.5f..2.0f,
                onValueChange = { onChange(settings.copy(nodeScale = it), false) },
                onValueChangeFinished = { onChange(settings, true) }
            )
            SettingSliderRow(
                label = "连线粗细",
                valueText = String.format(Locale.US, "%.2f", settings.linkThickness),
                value = settings.linkThickness,
                range = 0.4f..2.5f,
                onValueChange = { onChange(settings.copy(linkThickness = it), false) },
                onValueChangeFinished = { onChange(settings, true) }
            )
            OutlinedButton(
                onClick = onPlayAnimation,
                modifier = Modifier.fillMaxWidth().height(36.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("播放动画", style = MaterialTheme.typography.labelMedium)
            }
        }

        HorizontalDivider(color = extra.creamLine)

        PanelSectionHeader(
            title = "力度",
            expanded = forcesExpanded,
            onToggle = { forcesExpanded = !forcesExpanded }
        )
        if (forcesExpanded) {
            SettingSliderRow(
                label = "图谱向心力",
                valueText = String.format(Locale.US, "%.2f", settings.centerForce),
                value = settings.centerForce,
                range = 0f..1f,
                onValueChange = { onChange(settings.copy(centerForce = it), false) },
                onValueChangeFinished = { onChange(settings, true) }
            )
            SettingSliderRow(
                label = "节点间的排斥力",
                valueText = String.format(Locale.US, "%.1f", settings.repelForce),
                value = settings.repelForce,
                range = 1f..20f,
                onValueChange = { onChange(settings.copy(repelForce = it), false) },
                onValueChangeFinished = { onChange(settings, true) }
            )
            SettingSliderRow(
                label = "相连节点间的吸引力",
                valueText = String.format(Locale.US, "%.2f", settings.linkForce),
                value = settings.linkForce,
                range = 0.1f..2.0f,
                onValueChange = { onChange(settings.copy(linkForce = it), false) },
                onValueChangeFinished = { onChange(settings, true) }
            )
            SettingSliderRow(
                label = "连线长度",
                valueText = "${settings.linkDistance.toInt()}",
                value = settings.linkDistance,
                range = 80f..500f,
                onValueChange = { onChange(settings.copy(linkDistance = it), false) },
                onValueChangeFinished = { onChange(settings, true) }
            )
        }
    }
}

@Composable
private fun PanelSectionHeader(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onToggle)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(4.dp))
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun SettingSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit
) {
    val extra = shuaColors
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(6.dp))
            MonoText(valueText, size = 11.sp, color = extra.terracottaDeep)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = range,
            modifier = Modifier.fillMaxWidth().height(28.dp),
            colors = SliderDefaults.colors(
                thumbColor = extra.terracotta,
                activeTrackColor = extra.terracotta,
                inactiveTrackColor = extra.creamLineStrong
            )
        )
    }
}
