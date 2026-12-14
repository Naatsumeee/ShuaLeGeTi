package com.examhelper.shua.data.knowledge

import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 神经图谱外观与物理力度调节参数（类似 Obsidian 图谱设置）。
 */
@Serializable
data class GraphSettings(
    val showArrows: Boolean = false,
    val textAlpha: Float = 1.0f,
    val nodeScale: Float = 1.35f,
    val linkThickness: Float = 1.55f,
    val centerForce: Float = 0.52f,
    val repelForce: Float = 10.0f,
    val linkForce: Float = 1.0f,
    val linkDistance: Float = 250f
) {
    fun clamped(): GraphSettings = copy(
        textAlpha = textAlpha.coerceIn(0f, 1f),
        nodeScale = nodeScale.coerceIn(0.5f, 2.2f),
        linkThickness = linkThickness.coerceIn(0.5f, 3.0f),
        centerForce = centerForce.coerceIn(0f, 1.0f),
        repelForce = repelForce.coerceIn(1f, 20f),
        linkForce = linkForce.coerceIn(0.1f, 2.0f),
        linkDistance = linkDistance.coerceIn(80f, 500f)
    )
}

/**
 * 保留静态一次性布局入口（兼容既有单测），并新增 Obsidian 风格的实时速度-阻尼物理引擎
 * [ForceGraphSimulation] 与屏幕空间文字自动避让器 [LabelCollisionPlacer]。
 */
class ForceDirectedLayout(
    private val width: Float = 1000f,
    private val height: Float = 1000f
) {
    data class NodeInput(
        val id: Long,
        val degree: Int = 0,
        val pinned: Boolean = false
    )

    data class EdgeInput(
        val fromId: Long,
        val toId: Long,
        val weight: Float = 1f
    )

    data class NodePos(
        val x: Float,
        val y: Float
    )

    fun initialPositions(nodes: List<NodeInput>): MutableMap<Long, NodePos> {
        val map = LinkedHashMap<Long, NodePos>(nodes.size)
        val goldenAngle = (PI * (3.0 - sqrt(5.0))).toFloat()
        val scale = min(width, height) * 0.36f
        val n = max(1, nodes.size)
        nodes.forEachIndexed { i, node ->
            val r = scale * sqrt((i + 1f) / n)
            val theta = i * goldenAngle
            map[node.id] = NodePos(r * cos(theta), r * sin(theta))
        }
        return map
    }

    fun compute(
        nodes: List<NodeInput>,
        edges: List<EdgeInput>,
        iterations: Int = 120,
        initial: Map<Long, NodePos>? = null
    ): Map<Long, NodePos> {
        if (nodes.isEmpty()) return emptyMap()
        val pos = initial?.toMutableMap() ?: initialPositions(nodes)
        nodes.forEach { n -> if (!pos.containsKey(n.id)) pos[n.id] = NodePos(0f, 0f) }
        if (nodes.size == 1) {
            val only = nodes.first()
            return mapOf(only.id to (pos[only.id] ?: NodePos(0f, 0f)))
        }
        val sim = ForceGraphSimulation.create(
            nodes = nodes.map {
                ForceGraphSimulation.BodySpec(
                    id = it.id,
                    parentId = null,
                    depth = 0,
                    degree = it.degree,
                    radius = 12f,
                    pinned = it.pinned,
                    initialX = pos[it.id]?.x,
                    initialY = pos[it.id]?.y
                )
            },
            edges = edges.map { ForceGraphSimulation.SpringEdge(it.fromId, it.toId, it.weight, isHierarchy = false) }
        )
        sim.warmUp(iterations.coerceIn(20, 140))
        return sim.snapshotPositions()
    }
}

/**
 * Obsidian / d3-force 风格实时速度-阻尼物理模拟器：
 * - 按树层次径向初始化（根章节均匀分布大圆环，子节点围绕父节点展开），从源头消除打结与重叠；
 * - 拖拽任意节点时局部 reheat，弹簧实时牵引邻居摆动，松手按速度阻尼自然回弹休眠；
 * - 对大规模节点（数百个）采用空间桶裁剪近似斥力，避免 $O(N^2)$ 卡死主线程。
 */
class ForceGraphSimulation private constructor(
    val bodies: Array<Body>,
    private val indexById: Map<Long, Int>,
    private val edges: Array<EdgeIdx>,
    private val idealDist: Float,
    private val worldBound: Float
) {
    data class BodySpec(
        val id: Long,
        val parentId: Long?,
        val depth: Int,
        val degree: Int,
        val radius: Float,
        val pinned: Boolean = false,
        val initialX: Float? = null,
        val initialY: Float? = null
    )

    data class SpringEdge(
        val fromId: Long,
        val toId: Long,
        val weight: Float = 1f,
        val isHierarchy: Boolean = true
    )

    class Body(
        val id: Long,
        val depth: Int,
        val degree: Int,
        val radius: Float,
        var x: Float,
        var y: Float,
        var vx: Float = 0f,
        var vy: Float = 0f,
        var pinned: Boolean = false
    )

    private class EdgeIdx(val a: Int, val b: Int, val restLen: Float, val strength: Float)

    /** d3-force 能量温度：高于 [alphaMin] 时持续步进，低于后自动休眠零耗电 */
    var alpha: Float = 1f
        private set
    private val alphaMin = 0.008f
    private val alphaDecay = 0.965f
    private val velocityDecay = 0.78f

    var centerForce: Float = 0.52f
        private set
    var repelForce: Float = 10.0f
        private set
    var linkForce: Float = 1.0f
        private set
    var linkDistance: Float = 250f
        private set

    val isSleeping: Boolean get() = alpha < alphaMin

    fun updateForces(
        centerForce: Float = this.centerForce,
        repelForce: Float = this.repelForce,
        linkForce: Float = this.linkForce,
        linkDistance: Float = this.linkDistance,
        reheatAlpha: Float = 0.35f
    ) {
        val nextCenter = centerForce.coerceIn(0f, 1.0f)
        val nextRepel = repelForce.coerceIn(1f, 20f)
        val nextLink = linkForce.coerceIn(0.1f, 2.0f)
        val nextDist = linkDistance.coerceIn(80f, 500f)
        val changed = nextCenter != this.centerForce ||
            nextRepel != this.repelForce ||
            nextLink != this.linkForce ||
            nextDist != this.linkDistance
        this.centerForce = nextCenter
        this.repelForce = nextRepel
        this.linkForce = nextLink
        this.linkDistance = nextDist
        if (changed) reheat(reheatAlpha)
    }

    /** 将子节点暂时收缩到父节点附近并重热，用于「播放动画」的从根到叶渐进生长 */
    fun resetForGrowthAnimation(parentById: Map<Long, Long?>) {
        for (b in bodies) {
            b.vx = 0f
            b.vy = 0f
            if (b.pinned) continue
            val pid = parentById[b.id] ?: continue
            val parent = bodyOf(pid) ?: continue
            val angle = ((b.id * 37) % 360) * (PI.toFloat() / 180f)
            b.x = (parent.x + 18f * cos(angle)).coerceIn(-worldBound, worldBound)
            b.y = (parent.y + 18f * sin(angle)).coerceIn(-worldBound, worldBound)
        }
        alpha = 0.95f
    }

    fun reheat(targetAlpha: Float = 0.48f) {
        if (alpha < targetAlpha) alpha = targetAlpha.coerceIn(0.05f, 1f)
    }

    fun bodyOf(id: Long): Body? = indexById[id]?.let { bodies[it] }

    fun pinNode(id: Long, worldX: Float, worldY: Float) {
        val b = bodyOf(id) ?: return
        b.pinned = true
        b.x = worldX.coerceIn(-worldBound, worldBound)
        b.y = worldY.coerceIn(-worldBound, worldBound)
        b.vx = 0f
        b.vy = 0f
        reheat(0.42f)
    }

    fun unpinNode(id: Long, releaseVx: Float = 0f, releaseVy: Float = 0f) {
        val b = bodyOf(id) ?: return
        b.pinned = false
        b.vx = releaseVx.coerceIn(-45f, 45f)
        b.vy = releaseVy.coerceIn(-45f, 45f)
        reheat(0.32f)
    }

    /** 画布拖拽（平移）惯性冲量：按层级权重对未钉住节点施加克制反向速度 */
    fun applyPanImpulse(worldDx: Float, worldDy: Float) {
        if (hypot(worldDx, worldDy) < 0.05f) return
        var applied = false
        for (b in bodies) {
            if (b.pinned) continue
            val depthWeight = when (b.depth) {
                0 -> 0.55f
                1 -> 0.85f
                else -> 1.15f
            }
            val factor = 0.042f * depthWeight
            b.vx += (-worldDx * factor).coerceIn(-12f, 12f)
            b.vy += (-worldDy * factor).coerceIn(-12f, 12f)
            applied = true
        }
        if (applied) reheat(0.16f)
    }

    /** 缩放（捏合 / 双指）惯性冲量：沿缩放中心径向施加微弱弹性速度 */
    fun applyZoomImpulse(worldCenterX: Float, worldCenterY: Float, zoomRatio: Float) {
        val delta = (zoomRatio - 1f).coerceIn(-0.25f, 0.25f)
        if (kotlin.math.abs(delta) < 0.002f) return
        val k = delta * 0.032f
        var applied = false
        for (b in bodies) {
            if (b.pinned) continue
            b.vx += ((b.x - worldCenterX) * k).coerceIn(-10f, 10f)
            b.vy += ((b.y - worldCenterY) * k).coerceIn(-10f, 10f)
            applied = true
        }
        if (applied) reheat(0.15f)
    }

    fun warmUp(steps: Int = 90) {
        alpha = 1f
        repeat(steps) {
            if (!step()) return
        }
    }

    /** 执行单步物理更新；返回 true 表示仍在运动需要重绘 */
    fun step(): Boolean {
        val n = bodies.size
        if (n <= 1 || alpha < alphaMin) return false

        val repelScale = (repelForce / 10.0f).coerceIn(0.1f, 2.5f)
        val linkScale = linkForce.coerceIn(0.1f, 2.5f)
        val distScale = (linkDistance / 250f).coerceIn(0.32f, 2.2f)
        val centerScale = (centerForce / 0.52f).coerceIn(0f, 2.2f)

        val repulsionStrength = idealDist * idealDist * 0.95f * repelScale
        val collisionPad = 54f

        // 1. 节点斥力与防重叠碰撞：小图精确计算，大图（>120）用空间哈希网格避免 O(N^2) 崩溃
        if (n <= 120) {
            for (i in 0 until n) {
                val bi = bodies[i]
                for (j in i + 1 until n) {
                    applyRepulsion(bi, bodies[j], repulsionStrength, collisionPad)
                }
            }
        } else {
            val cellSize = idealDist * 2.4f
            val grid = HashMap<Long, MutableList<Int>>(n)
            for (i in 0 until n) {
                val cx = (bodies[i].x / cellSize).toInt()
                val cy = (bodies[i].y / cellSize).toInt()
                val key = (cx.toLong() shl 32) or (cy.toLong() and 0xffffffffL)
                grid.getOrPut(key) { ArrayList(6) }.add(i)
            }
            for (i in 0 until n) {
                val bi = bodies[i]
                val cx = (bi.x / cellSize).toInt()
                val cy = (bi.y / cellSize).toInt()
                for (dxCell in -1..1) {
                    for (dyCell in -1..1) {
                        val key = ((cx + dxCell).toLong() shl 32) or ((cy + dyCell).toLong() and 0xffffffffL)
                        val bucket = grid[key] ?: continue
                        for (k in 0 until bucket.size) {
                            val j = bucket[k]
                            if (j > i) {
                                applyRepulsion(bi, bodies[j], repulsionStrength, collisionPad)
                            }
                        }
                    }
                }
            }
        }

        // 2. 弹簧边引力（拖拽单节点时拉动整片邻接网络）
        for (e in edges) {
            val a = bodies[e.a]
            val b = bodies[e.b]
            var dx = b.x - a.x
            var dy = b.y - a.y
            var dist = hypot(dx, dy)
            if (dist < 0.5f) {
                dx = 0.5f
                dy = 0.25f
                dist = 0.56f
            }
            val targetRest = e.restLen * distScale
            val force = (dist - targetRest) * e.strength * linkScale * alpha
            val fx = (dx / dist) * force
            val fy = (dy / dist) * force
            if (!a.pinned) {
                a.vx += fx
                a.vy += fy
            }
            if (!b.pinned) {
                b.vx -= fx
                b.vy -= fy
            }
        }

        // 3. 轻柔中心引力（防止离散章节簇飞太远）+ 速度阻尼积分
        val gravity = 0.018f * centerScale * alpha
        for (b in bodies) {
            if (b.pinned) {
                b.vx = 0f
                b.vy = 0f
                continue
            }
            b.vx -= b.x * gravity
            b.vy -= b.y * gravity
            b.vx *= velocityDecay
            b.vy *= velocityDecay

            val speed = hypot(b.vx, b.vy)
            val maxSpeed = 68f
            if (speed > maxSpeed) {
                b.vx = (b.vx / speed) * maxSpeed
                b.vy = (b.vy / speed) * maxSpeed
            }
            val nx = (b.x + b.vx).coerceIn(-worldBound, worldBound)
            val ny = (b.y + b.vy).coerceIn(-worldBound, worldBound)
            if (nx.isFinite() && ny.isFinite()) {
                b.x = nx
                b.y = ny
            }
        }

        alpha *= alphaDecay
        return alpha >= alphaMin
    }

    private fun applyRepulsion(bi: Body, bj: Body, repulsionStrength: Float, collisionPad: Float) {
        var dx = bi.x - bj.x
        var dy = bi.y - bj.y
        var distSq = dx * dx + dy * dy
        if (distSq < 1f) {
            val angle = ((bi.id * 31 + bj.id * 17) % 360) * (PI.toFloat() / 180f)
            dx = cos(angle)
            dy = sin(angle)
            distSq = 1f
        }
        val dist = sqrt(distSq)
        val minDist = bi.radius + bj.radius + collisionPad
        var force = (repulsionStrength / (distSq + 64f)) * alpha
        if (dist < minDist) {
            force += (minDist - dist) * 0.42f
        }
        val fx = (dx / dist) * force
        val fy = (dy / dist) * force
        if (!bi.pinned) {
            bi.vx += fx
            bi.vy += fy
        }
        if (!bj.pinned) {
            bj.vx -= fx
            bj.vy -= fy
        }
    }

    fun snapshotPositions(): Map<Long, ForceDirectedLayout.NodePos> =
        bodies.associate { it.id to ForceDirectedLayout.NodePos(it.x, it.y) }

    companion object {
        fun create(
            nodes: List<BodySpec>,
            edges: List<SpringEdge>
        ): ForceGraphSimulation {
            val n = nodes.size.coerceAtLeast(1)
            // 针对高 DPI 手机屏大幅扩宽节点理想间距与世界边界，彻底避免节点与文字挤成一团
            val idealDist = (220f + sqrt(n.toFloat()) * 20f).coerceIn(220f, 440f)
            val worldBound = (idealDist * sqrt(n.toFloat()) * 2.2f).coerceAtLeast(2200f)

            val specById = nodes.associateBy { it.id }
            val childrenByParent = nodes.groupBy { it.parentId?.takeIf { p -> p != it.id && specById.containsKey(p) } }

            // 层次径向预布局：顶级章节点分散在大圆环上，子节点在父节点周围按扇形铺开
            val posX = HashMap<Long, Float>(n)
            val posY = HashMap<Long, Float>(n)

            val roots = childrenByParent[null].orEmpty()
            val rootRingR = if (roots.size <= 1) 0f else (idealDist * (1.45f + roots.size * 0.22f)).coerceAtMost(worldBound * 0.62f)
            val rootAngle = HashMap<Long, Float>()

            roots.forEachIndexed { i, r ->
                val theta = (2f * PI.toFloat() * i) / roots.size.coerceAtLeast(1)
                rootAngle[r.id] = theta
                posX[r.id] = r.initialX ?: (rootRingR * cos(theta))
                posY[r.id] = r.initialY ?: (rootRingR * sin(theta))
            }

            // BFS 放置深层子节点
            val queue = ArrayDeque<Pair<Long, Float>>()
            roots.forEach { queue.addLast(it.id to (rootAngle[it.id] ?: 0f)) }
            while (queue.isNotEmpty()) {
                val (pid, baseAngle) = queue.removeFirst()
                val px = posX[pid] ?: 0f
                val py = posY[pid] ?: 0f
                val kids = childrenByParent[pid].orEmpty()
                val spread = min(PI.toFloat() * 1.6f, kids.size * 0.55f)
                val distFromParent = idealDist * 1.08f
                kids.forEachIndexed { idx, child ->
                    val offset = if (kids.size == 1) 0f else -spread / 2f + (spread * idx) / (kids.size - 1)
                    val a = baseAngle + offset
                    posX[child.id] = child.initialX ?: (px + distFromParent * cos(a))
                    posY[child.id] = child.initialY ?: (py + distFromParent * sin(a))
                    queue.addLast(child.id to a)
                }
            }

            val goldenAngle = (PI * (3.0 - sqrt(5.0))).toFloat()
            val bodies = Array(nodes.size) { i ->
                val s = nodes[i]
                val fallbackR = idealDist * sqrt((i + 1).toFloat()) * 0.65f
                val x = posX[s.id] ?: s.initialX ?: (fallbackR * cos(i * goldenAngle))
                val y = posY[s.id] ?: s.initialY ?: (fallbackR * sin(i * goldenAngle))
                Body(s.id, s.depth, s.degree, s.radius, x, y, pinned = s.pinned)
            }
            val indexById = HashMap<Long, Int>(nodes.size).apply {
                bodies.forEachIndexed { idx, b -> put(b.id, idx) }
            }
            val edgeArr = edges.mapNotNull { e ->
                val a = indexById[e.fromId] ?: return@mapNotNull null
                val b = indexById[e.toId] ?: return@mapNotNull null
                if (a == b) return@mapNotNull null
                val rest = if (e.isHierarchy) idealDist * 1.05f else idealDist * 1.65f
                val strength = if (e.isHierarchy) 0.14f else (0.06f * e.weight.coerceIn(0.4f, 1.5f))
                EdgeIdx(a, b, rest, strength)
            }.toTypedArray()

            return ForceGraphSimulation(bodies, indexById, edgeArr, idealDist, worldBound)
        }
    }
}

/**
 * 屏幕空间文字标签自动避让器：
 * 按优先级放置标签，先试正下方、冲突时试正上方，均冲突则隐藏低优先级标签（放大后自动浮现）。
 */
object LabelCollisionPlacer {
    data class Candidate(
        val id: Long,
        val text: String,
        val anchorX: Float,
        val anchorY: Float,
        val nodeRadius: Float,
        val textWidth: Float,
        val textHeight: Float,
        val priority: Int
    )

    data class PlacedLabel(
        val id: Long,
        val text: String,
        val centerX: Float,
        val baselineY: Float,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float
    )

    fun place(candidates: List<Candidate>, paddingPx: Float = 6f, maxLabels: Int = 60): List<PlacedLabel> {
        if (candidates.isEmpty()) return emptyList()
        val sorted = candidates.sortedByDescending { it.priority }
        val placed = ArrayList<PlacedLabel>(min(sorted.size, maxLabels))

        for (c in sorted) {
            if (placed.size >= maxLabels) break
            val halfW = c.textWidth / 2f
            val h = c.textHeight
            val gap = c.nodeRadius + 5f

            // 尝试两个候选位置：正下方优先，其次正上方
            val tryTops = floatArrayOf(
                c.anchorY + gap,
                c.anchorY - gap - h
            )
            for (top in tryTops) {
                val left = c.anchorX - halfW
                val right = c.anchorX + halfW
                val bottom = top + h
                val overlaps = placed.any { p ->
                    left < p.right + paddingPx &&
                        right + paddingPx > p.left &&
                        top < p.bottom + paddingPx &&
                        bottom + paddingPx > p.top
                }
                if (!overlaps) {
                    placed += PlacedLabel(
                        id = c.id,
                        text = c.text,
                        centerX = c.anchorX,
                        baselineY = top + h * 0.82f,
                        left = left,
                        top = top,
                        right = right,
                        bottom = bottom
                    )
                    break
                }
            }
        }
        return placed
    }
    data class FlexibleCandidate(
        val id: Long,
        val rawTitle: String,
        val anchorX: Float,
        val anchorY: Float,
        val nodeRadius: Float,
        val preferredMaxLen: Int,
        val minLen: Int = 4,
        val textHeight: Float,
        val priority: Int
    )

    fun placeGuaranteed(
        candidates: List<FlexibleCandidate>,
        measureWidth: (String) -> Float,
        paddingPx: Float = 4f,
        boxExtraWidthPx: Float = 10f
    ): List<PlacedLabel> {
        if (candidates.isEmpty()) return emptyList()
        val sorted = candidates.sortedByDescending { it.priority }
        val placed = ArrayList<PlacedLabel>(sorted.size)

        fun buildSlots(c: FlexibleCandidate, w: Float): List<Pair<Float, Float>> {
            val gap = c.nodeRadius + 5f
            val h = c.textHeight
            return listOf(
                c.anchorX to (c.anchorY + gap),
                c.anchorX to (c.anchorY - gap - h),
                (c.anchorX + gap + w / 2f) to (c.anchorY - h / 2f),
                (c.anchorX - gap - w / 2f) to (c.anchorY - h / 2f),
                (c.anchorX + gap * 0.7f + w / 3f) to (c.anchorY + gap),
                (c.anchorX + gap * 0.7f + w / 3f) to (c.anchorY - gap - h)
            )
        }

        for (c in sorted) {
            val clean = c.rawTitle.trim().replace(Regex("\\s+"), " ")
            val pref = c.preferredMaxLen.coerceAtLeast(c.minLen)
            val mid = (pref * 0.65f).toInt().coerceAtLeast(c.minLen + 1)
            val lengths = listOf(pref, mid, c.minLen)
                .map { it.coerceAtMost(clean.length.coerceAtLeast(1)) }
                .distinct()
                .sortedDescending()

            var placedLabel: PlacedLabel? = null
            for (len in lengths) {
                val fmt = GraphLabelFormatter.formatWithMaxLen(clean, len)
                val w = measureWidth(fmt.fullText) + boxExtraWidthPx
                val h = c.textHeight
                for ((cx, top) in buildSlots(c, w)) {
                    val left = cx - w / 2f
                    val right = cx + w / 2f
                    val bottom = top + h
                    val overlaps = placed.any { p ->
                        left < p.right + paddingPx &&
                            right + paddingPx > p.left &&
                            top < p.bottom + paddingPx &&
                            bottom + paddingPx > p.top
                    }
                    if (!overlaps) {
                        placedLabel = PlacedLabel(
                            id = c.id,
                            text = fmt.fullText,
                            centerX = cx,
                            baselineY = top + h * 0.82f,
                            left = left,
                            top = top,
                            right = right,
                            bottom = bottom
                        )
                        break
                    }
                }
                if (placedLabel != null) break
            }

            if (placedLabel == null) {
                val minLen = lengths.last()
                val fmt = GraphLabelFormatter.formatWithMaxLen(clean, minLen)
                val w = measureWidth(fmt.fullText) + boxExtraWidthPx
                val h = c.textHeight
                val slots = buildSlots(c, w) + listOf(
                    c.anchorX to (c.anchorY + c.nodeRadius + 5f + h * 0.65f),
                    c.anchorX to (c.anchorY - c.nodeRadius - 5f - h * 1.65f)
                )
                var bestSlot = slots.first()
                var bestOverlap = Float.MAX_VALUE
                for ((cx, top) in slots) {
                    val left = cx - w / 2f
                    val right = cx + w / 2f
                    val bottom = top + h
                    var area = 0f
                    for (p in placed) {
                        val ox = min(right + paddingPx, p.right + paddingPx) - max(left, p.left)
                        val oy = min(bottom + paddingPx, p.bottom + paddingPx) - max(top, p.top)
                        if (ox > 0f && oy > 0f) area += ox * oy
                    }
                    if (area < bestOverlap) {
                        bestOverlap = area
                        bestSlot = cx to top
                    }
                }
                val (cx, top) = bestSlot
                placedLabel = PlacedLabel(
                    id = c.id,
                    text = fmt.fullText,
                    centerX = cx,
                    baselineY = top + h * 0.82f,
                    left = cx - w / 2f,
                    top = top,
                    right = cx + w / 2f,
                    bottom = top + h
                )
            }
            placed += placedLabel
        }
        return placed
    }
}

/**
 * 神经图谱节点标签格式化器：
 * - 按缩放级别与选中态自适应截断长度，避免长句拥挤
 * - 识别「小标题:内容」或「小标题：内容」格式，拆分出加粗前缀 [boldPrefix] 与正文 [body]
 */
object GraphLabelFormatter {
    data class FormattedLabel(
        val boldPrefix: String?,
        val body: String
    ) {
        val fullText: String get() = (boldPrefix ?: "") + body
    }

    fun format(raw: String, scale: Float, emphasized: Boolean = false): FormattedLabel {
        val maxLen = when {
            emphasized -> 18
            scale >= 1.25f -> 16
            scale >= 0.82f -> 11
            else -> 8
        }
        return formatWithMaxLen(raw, maxLen)
    }

    fun formatWithMaxLen(raw: String, maxLen: Int): FormattedLabel {
        val clean = raw.trim().replace(Regex("\\s+"), " ")
        val limit = maxLen.coerceAtLeast(2)
        val clipped = if (clean.length > limit) clean.take(limit - 1) + "…" else clean

        val colonIdx = clipped.indexOfFirst { it == '：' || it == ':' }
        return if (colonIdx in 1..8 && colonIdx < clipped.lastIndex) {
            FormattedLabel(
                boldPrefix = clipped.substring(0, colonIdx + 1),
                body = clipped.substring(colonIdx + 1)
            )
        } else {
            FormattedLabel(boldPrefix = null, body = clipped)
        }
    }
}

/**
 * 稳定密度标签布局器：
 * - 只依赖「全图世界坐标 × 评估缩放」，平移 / 视口变化绝不触发重算；
 * - 每个标签固定锚定在节点正下方，按优先级与局部网格密度上限控制显示数量。
 */
object StableLabelLayout {
    data class NodeLabelSpec(
        val id: Long,
        val rawTitle: String,
        val worldX: Float,
        val worldY: Float,
        val worldRadius: Float,
        val depth: Int,
        val degree: Int,
        val priority: Int,
        val isPinnedVisible: Boolean = false
    )

    data class Result(
        val visibleIds: Set<Long>,
        val formattedById: Map<Long, GraphLabelFormatter.FormattedLabel>
    )

    fun shouldReevaluateLabels(
        currentScale: Float,
        lastEvalScale: Float,
        thresholdRatio: Float = 0.12f
    ): Boolean = lastEvalScale <= 0f ||
        kotlin.math.abs(currentScale - lastEvalScale) / lastEvalScale >= thresholdRatio

    fun compute(
        nodes: List<NodeLabelSpec>,
        evalScale: Float,
        nodeScale: Float,
        densityPx: Float,
        measureWidth: (text: String, isEmphasized: Boolean) -> Float
    ): Result {
        if (nodes.isEmpty()) return Result(emptySet(), emptyMap())

        val sorted = nodes.sortedWith(
            compareByDescending<NodeLabelSpec> { it.priority }
                .thenBy { it.depth }
                .thenByDescending { it.degree }
                .thenBy { it.id }
        )

        val cellW = 160f * densityPx
        val cellH = 110f * densityPx
        val maxNonFocusPerCell = when {
            evalScale < 0.65f -> 2
            evalScale < 1.0f -> 3
            evalScale < 1.4f -> 5
            else -> 8
        }
        val crowdBoost = if (nodes.size > 80 && evalScale < 0.9f) 1.35f else 1f
        val padX = 8f * densityPx * crowdBoost
        val padY = 6f * densityPx * crowdBoost
        val labelH = 16f * densityPx

        val visibleIds = LinkedHashSet<Long>()
        val formattedById = LinkedHashMap<Long, GraphLabelFormatter.FormattedLabel>()
        val kept = ArrayList<FloatArray>(sorted.size)
        val cellCounts = HashMap<Long, Int>()

        fun overlapsKept(left: Float, top: Float, right: Float, bottom: Float): Boolean =
            kept.any { r ->
                left < r[2] + padX &&
                    right + padX > r[0] &&
                    top < r[3] + padY &&
                    bottom + padY > r[1]
            }

        for (n in sorted) {
            val sx = n.worldX * evalScale
            val sy = n.worldY * evalScale
            val screenR = (n.worldRadius * nodeScale * evalScale).coerceAtLeast(4f * densityPx)
            val top = sy + screenR + 5f * densityPx
            val bottom = top + labelH

            val cx = kotlin.math.floor(sx / cellW).toInt()
            val cy = kotlin.math.floor(sy / cellH).toInt()
            val cellKey = (cx.toLong() shl 32) or (cy.toLong() and 0xffffffffL)

            val isFocus = n.isPinnedVisible || n.depth == 0
            val preferredLen = when {
                n.isPinnedVisible -> 18
                evalScale >= 1.25f -> 16
                evalScale >= 0.82f -> 11
                else -> 8
            }
            val lengths = listOf(preferredLen, max(5, (preferredLen * 0.65f).toInt())).distinct()

            var firstFormatted: GraphLabelFormatter.FormattedLabel? = null
            var accepted = false
            for (len in lengths) {
                val fmt = GraphLabelFormatter.formatWithMaxLen(n.rawTitle, len)
                if (firstFormatted == null) firstFormatted = fmt
                val w = measureWidth(fmt.fullText, isFocus) + 10f * densityPx
                val left = sx - w / 2f
                val right = sx + w / 2f
                val noOverlap = !overlapsKept(left, top, right, bottom)
                val budgetOk = isFocus || (cellCounts[cellKey] ?: 0) < maxNonFocusPerCell
                if (noOverlap && budgetOk) {
                    kept += floatArrayOf(left, top, right, bottom)
                    visibleIds += n.id
                    formattedById[n.id] = fmt
                    if (!isFocus) cellCounts[cellKey] = (cellCounts[cellKey] ?: 0) + 1
                    accepted = true
                    break
                }
            }

            if (!accepted && n.isPinnedVisible) {
                val fmt = firstFormatted ?: GraphLabelFormatter.formatWithMaxLen(n.rawTitle, lengths.first())
                visibleIds += n.id
                formattedById[n.id] = fmt
            }
        }
        return Result(visibleIds, formattedById)
    }
}
