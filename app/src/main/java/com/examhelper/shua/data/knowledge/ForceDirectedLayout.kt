package com.examhelper.shua.data.knowledge

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Obsidian 神经图谱用的纯 Kotlin 力导向物理布局引擎（Fruchterman-Reingold 变体）。
 * 无 Android UI 依赖，可在纯 JVM 单元测试中直接验证稳定性与收敛性。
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

    /** 生成确定性黄金角螺旋初始坐标，避免所有节点重叠在原点 */
    fun initialPositions(nodes: List<NodeInput>): MutableMap<Long, NodePos> {
        val map = LinkedHashMap<Long, NodePos>(nodes.size)
        val goldenAngle = (PI * (3.0 - sqrt(5.0))).toFloat()
        val scale = min(width, height) * 0.36f
        val n = max(1, nodes.size)
        nodes.forEachIndexed { i, node ->
            val r = scale * sqrt((i + 1f) / n)
            val theta = i * goldenAngle
            map[node.id] = NodePos(
                x = r * cos(theta),
                y = r * sin(theta)
            )
        }
        return map
    }

    /** 运行多轮物理迭代直到平衡 */
    fun compute(
        nodes: List<NodeInput>,
        edges: List<EdgeInput>,
        iterations: Int = 120,
        initial: Map<Long, NodePos>? = null
    ): Map<Long, NodePos> {
        if (nodes.isEmpty()) return emptyMap()
        val pos = initial?.toMutableMap() ?: initialPositions(nodes)
        nodes.forEach { n ->
            if (!pos.containsKey(n.id)) pos[n.id] = NodePos(0f, 0f)
        }
        if (nodes.size == 1) {
            val only = nodes.first()
            return mapOf(only.id to (pos[only.id] ?: NodePos(0f, 0f)))
        }

        val n = nodes.size
        val area = width * height
        val k = sqrt(area / max(1, n)).coerceIn(75f, 220f)
        val dispX = HashMap<Long, Float>(n)
        val dispY = HashMap<Long, Float>(n)
        val pinnedIds = nodes.filter { it.pinned }.map { it.id }.toSet()

        var temp = min(width, height) * 0.14f
        val cooling = temp / max(1, iterations)

        repeat(iterations) {
            nodes.forEach {
                dispX[it.id] = 0f
                dispY[it.id] = 0f
            }

            // 1. 库仑斥力（任意两点互相排斥）
            for (i in 0 until n) {
                val u = nodes[i].id
                val pu = pos.getValue(u)
                for (j in i + 1 until n) {
                    val v = nodes[j].id
                    val pv = pos.getValue(v)
                    var dx = pu.x - pv.x
                    var dy = pu.y - pv.y
                    var dist = hypot(dx, dy)
                    if (dist < 0.5f) {
                        dx = 0.5f * cos((i + j).toFloat())
                        dy = 0.5f * sin((i + j).toFloat())
                        dist = 0.5f
                    }
                    val repulse = (k * k) / dist
                    val fx = (dx / dist) * repulse
                    val fy = (dy / dist) * repulse
                    dispX[u] = dispX.getValue(u) + fx
                    dispY[u] = dispY.getValue(u) + fy
                    dispX[v] = dispX.getValue(v) - fx
                    dispY[v] = dispY.getValue(v) - fy
                }
            }

            // 2. 胡克弹簧引力（有边相连节点拉近）
            for (edge in edges) {
                val pu = pos[edge.fromId] ?: continue
                val pv = pos[edge.toId] ?: continue
                val dx = pu.x - pv.x
                val dy = pu.y - pv.y
                val dist = hypot(dx, dy).coerceAtLeast(0.5f)
                val attract = ((dist * dist) / k) * edge.weight.coerceIn(0.4f, 2.0f)
                val fx = (dx / dist) * attract
                val fy = (dy / dist) * attract
                dispX[edge.fromId] = dispX.getValue(edge.fromId) - fx
                dispY[edge.fromId] = dispY.getValue(edge.fromId) - fy
                dispX[edge.toId] = dispX.getValue(edge.toId) + fx
                dispY[edge.toId] = dispY.getValue(edge.toId) + fy
            }

            // 3. 中心微弱向心力（防止孤立子图飞出画布）
            for (node in nodes) {
                val p = pos.getValue(node.id)
                dispX[node.id] = dispX.getValue(node.id) - p.x * 0.055f
                dispY[node.id] = dispY.getValue(node.id) - p.y * 0.055f
            }

            // 4. 应用退火限幅位移
            val boundX = width * 1.4f
            val boundY = height * 1.4f
            for (node in nodes) {
                if (node.id in pinnedIds) continue
                val p = pos.getValue(node.id)
                val dx = dispX.getValue(node.id)
                val dy = dispY.getValue(node.id)
                val d = hypot(dx, dy)
                if (d > 0.0001f && d.isFinite()) {
                    val step = min(d, temp)
                    val nx = (p.x + (dx / d) * step).coerceIn(-boundX, boundX)
                    val ny = (p.y + (dy / d) * step).coerceIn(-boundY, boundY)
                    if (nx.isFinite() && ny.isFinite()) {
                        pos[node.id] = NodePos(nx, ny)
                    }
                }
            }
            temp = max(0.8f, temp - cooling)
        }
        return pos
    }
}
