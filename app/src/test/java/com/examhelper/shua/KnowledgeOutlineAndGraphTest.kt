package com.examhelper.shua

import com.examhelper.shua.data.db.KnowledgeNode
import com.examhelper.shua.data.knowledge.ForceGraphSimulation
import com.examhelper.shua.data.knowledge.StableLabelLayout
import com.examhelper.shua.data.repo.KnowledgeRepository
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 知识库大纲智能序号 + 神经图谱标签布局 / 物理冲量的纯 JVM 单元测试
 * （不依赖 Room / Robolectric，可离线快速回归）。
 */
class KnowledgeOutlineAndGraphTest {

    // ------------------------------------------------------------------
    // 1. 中文数字
    // ------------------------------------------------------------------

    @Test
    fun chineseNumeralCoversOneToNine() {
        val expected = listOf("一", "二", "三", "四", "五", "六", "七", "八", "九")
        expected.forEachIndexed { idx, cn ->
            assertEquals(cn, KnowledgeRepository.toChineseNumeral(idx + 1), "${idx + 1} 应写作 $cn")
        }
    }

    @Test
    fun chineseNumeralHandlesTens() {
        assertEquals("十", KnowledgeRepository.toChineseNumeral(10))
        assertEquals("十一", KnowledgeRepository.toChineseNumeral(11))
        assertEquals("十九", KnowledgeRepository.toChineseNumeral(19))
        assertEquals("二十", KnowledgeRepository.toChineseNumeral(20))
        assertEquals("二十一", KnowledgeRepository.toChineseNumeral(21))
        assertEquals("二十五", KnowledgeRepository.toChineseNumeral(25))
        assertEquals("九十九", KnowledgeRepository.toChineseNumeral(99))
    }

    @Test
    fun chineseNumeralHandlesHundreds() {
        assertEquals("一百", KnowledgeRepository.toChineseNumeral(100))
        // 中间缺十位必须补「零」：一百零一 / 一百零五
        assertEquals("一百零一", KnowledgeRepository.toChineseNumeral(101))
        assertEquals("一百零五", KnowledgeRepository.toChineseNumeral(105))
        assertEquals("一百一十", KnowledgeRepository.toChineseNumeral(110))
        assertEquals("一百一十五", KnowledgeRepository.toChineseNumeral(115))
        assertEquals("一百二十三", KnowledgeRepository.toChineseNumeral(123))
        assertEquals("二百", KnowledgeRepository.toChineseNumeral(200))
        assertEquals("九百九十九", KnowledgeRepository.toChineseNumeral(999))
    }

    @Test
    fun chineseNumeralPassthroughOutOfRange() {
        assertEquals("0", KnowledgeRepository.toChineseNumeral(0))
        assertEquals("-1", KnowledgeRepository.toChineseNumeral(-1))
        assertEquals("1000", KnowledgeRepository.toChineseNumeral(1000))
    }

    @Test
    fun chineseNumeralOutputIsWellFormed() {
        // 1..999 全量扫描：不出现零位（个位/十位为 0 时直接省略）、非空、且只含合法字符
        val pair = mapOf(
            '一' to 1, '二' to 2, '三' to 3, '四' to 4, '五' to 5,
            '六' to 6, '七' to 7, '八' to 8, '九' to 9
        )
        (1..999).forEach { n ->
            val cn = KnowledgeRepository.toChineseNumeral(n)
            assertTrue(cn.isNotEmpty(), "$n → $cn 不应为空")
            cn.forEach { c -> assertTrue(c in pair || c == '十' || c == '百' || c == '零', "$n → $cn 含非法字符 $c") }
        }
    }

    // ------------------------------------------------------------------
    // 2. 大纲智能序号（防重）
    // ------------------------------------------------------------------

    @Test
    fun topLevelAddsChineseNumeralWhenTitleHasNone() {
        assertEquals("一、", KnowledgeRepository.computeOutlinePrefix(0, 0, "总论"))
        assertEquals("二、", KnowledgeRepository.computeOutlinePrefix(0, 1, "各论"))
        val twentyFive = (0..24).map { KnowledgeRepository.computeOutlinePrefix(0, it, "章节$it") }
        assertEquals("二十五、", twentyFive.last())
    }

    @Test
    fun topLevelSkipsWhenTitleAlreadyNumbered() {
        // 自带「一、」「二．」「十一.」等中文序号
        assertEquals("", KnowledgeRepository.computeOutlinePrefix(0, 0, "一、总论"))
        assertEquals("", KnowledgeRepository.computeOutlinePrefix(0, 3, "二．各论"))
        assertEquals("", KnowledgeRepository.computeOutlinePrefix(0, 0, "十一. 方剂"))
        // 自带「第一章」「第3讲」「第 12 篇」等章节序号
        assertEquals("", KnowledgeRepository.computeOutlinePrefix(0, 0, "第一章 绪论"))
        assertEquals("", KnowledgeRepository.computeOutlinePrefix(0, 1, "第3讲 辨证"))
        assertEquals("", KnowledgeRepository.computeOutlinePrefix(0, 2, "第十二篇 综合"))
        // 前后空白不影响识别
        assertEquals("", KnowledgeRepository.computeOutlinePrefix(0, 0, "  一、总论  "))
    }

    @Test
    fun topLevelNonNumberedLookalikesStillGetPrefix() {
        // 阿拉伯数字开头的一级标题不视为自带编号，仍需生成中文序号
        assertEquals("一、", KnowledgeRepository.computeOutlinePrefix(0, 0, "1 总论"))
        // 只有中文数字、没有顿号 / 章节关键字时不算编号
        assertEquals("二、", KnowledgeRepository.computeOutlinePrefix(0, 1, "一是总论"))
        // 「第」后无数字不匹配
        assertEquals("三、", KnowledgeRepository.computeOutlinePrefix(0, 2, "第几讲"))
        // 形似但非法的连接符
        assertEquals("一、", KnowledgeRepository.computeOutlinePrefix(0, 0, "一-总论"))
    }

    @Test
    fun secondLevelUsesArabicIndex() {
        assertEquals("1. ", KnowledgeRepository.computeOutlinePrefix(1, 0, "四气"))
        assertEquals("2. ", KnowledgeRepository.computeOutlinePrefix(1, 1, "五味"))
        assertEquals("12. ", KnowledgeRepository.computeOutlinePrefix(1, 11, "归经"))
    }

    @Test
    fun secondLevelSkipsWhenTitleAlreadyNumbered() {
        assertEquals("", KnowledgeRepository.computeOutlinePrefix(1, 0, "1. 四气"))
        assertEquals("", KnowledgeRepository.computeOutlinePrefix(1, 0, "2、五味"))
        assertEquals("", KnowledgeRepository.computeOutlinePrefix(1, 0, "3) 归经"))
        assertEquals("", KnowledgeRepository.computeOutlinePrefix(1, 0, "4）归经"))
        assertEquals("", KnowledgeRepository.computeOutlinePrefix(1, 0, "(5) 升降"))
        assertEquals("", KnowledgeRepository.computeOutlinePrefix(1, 0, "（6）浮沉"))
        assertEquals("", KnowledgeRepository.computeOutlinePrefix(1, 4, "  123. 超长序号  "))
    }

    @Test
    fun secondLevelIgnoresChineseNumeralsAndFourDigitNumbers() {
        // 中文序号只在一级防重，二级仍补阿拉伯序号
        assertEquals("1. ", KnowledgeRepository.computeOutlinePrefix(1, 0, "一、四气"))
        // 四位及以上的阿拉伯数字不在 \d{1,3} 范围内，不视为自带序号
        assertEquals("1. ", KnowledgeRepository.computeOutlinePrefix(1, 0, "1234. 伪序号"))
    }

    @Test
    fun thirdLevelAndBelowNeverNumbered() {
        assertEquals("", KnowledgeRepository.computeOutlinePrefix(2, 0, "麻黄"))
        assertEquals("", KnowledgeRepository.computeOutlinePrefix(3, 7, "桂枝"))
        assertEquals("", KnowledgeRepository.computeOutlinePrefix(10, 0, "任意"))
    }

    // ------------------------------------------------------------------
    // 3. flattenTree 写入 outlinePrefix
    // ------------------------------------------------------------------

    private fun node(id: Long, parentId: Long?, order: Int, title: String) = KnowledgeNode(
        id = id,
        kbId = 1L,
        parentId = parentId,
        orderIndex = order,
        title = title
    )

    @Test
    fun flattenTreeAssignsOutlinePrefixBySiblingIndex() {
        val nodes = listOf(
            node(1, null, 0, "总论"),
            node(2, null, 1, "一、各论"), // 自带序号，留空但序号仍推进
            node(3, null, 2, "方剂"),
            node(4, 1, 0, "四气"),
            node(5, 1, 1, "1. 五味"), // 自带序号
            node(6, 4, 0, "寒热"),
            node(7, 2, 0, "解表")
        )
        val rows = KnowledgeRepository.flattenTree(nodes).associateBy { it.node.id }

        assertEquals("一、", rows.getValue(1L).outlinePrefix)
        assertEquals("", rows.getValue(2L).outlinePrefix)
        assertEquals("三、", rows.getValue(3L).outlinePrefix)
        assertEquals("1. ", rows.getValue(4L).outlinePrefix)
        assertEquals("", rows.getValue(5L).outlinePrefix)
        assertEquals("", rows.getValue(6L).outlinePrefix)
        assertEquals("1. ", rows.getValue(7L).outlinePrefix)
    }

    @Test
    fun flattenTreePrefixFollowsSortedOrderNotInputOrder() {
        val nodes = listOf(
            node(10, null, 2, "后"),
            node(11, null, 0, "前"),
            node(12, null, 1, "中")
        )
        val byId = KnowledgeRepository.flattenTree(nodes).associateBy { it.node.id }
        assertEquals("一、", byId.getValue(11L).outlinePrefix)
        assertEquals("二、", byId.getValue(12L).outlinePrefix)
        assertEquals("三、", byId.getValue(10L).outlinePrefix)
    }

    // ------------------------------------------------------------------
    // 4. StableLabelLayout 密度裁剪 + 平移不变性
    // ------------------------------------------------------------------

    /** 与生产实现同口径的等宽字体测量：每个字符 10px，强调态放大 1.25 倍 */
    private val measure: (String, Boolean) -> Float = { text, emphasized ->
        text.length * 10f * (if (emphasized) 1.25f else 1f)
    }

    private fun spec(
        id: Long,
        title: String,
        x: Float,
        y: Float,
        depth: Int = 1,
        degree: Int = 0,
        priority: Int = 0,
        pinned: Boolean = false
    ) = StableLabelLayout.NodeLabelSpec(
        id = id,
        rawTitle = title,
        worldX = x,
        worldY = y,
        worldRadius = 12f,
        depth = depth,
        degree = degree,
        priority = priority,
        isPinnedVisible = pinned
    )

    private fun denseGrid(count: Int, step: Float = 4f): List<StableLabelLayout.NodeLabelSpec> {
        val cols = kotlin.math.ceil(kotlin.math.sqrt(count.toDouble())).toInt()
        return (0 until count).map { i ->
            spec(id = i + 1L, title = "知识点标题$i", x = (i % cols) * step, y = (i / cols) * step)
        }
    }

    @Test
    fun stableLabelLayoutReturnsNothingForEmptyInput() {
        val result = StableLabelLayout.compute(emptyList(), 1f, 1f, 1f, measure)
        assertTrue(result.visibleIds.isEmpty())
        assertTrue(result.formattedById.isEmpty())
    }

    @Test
    fun stableLabelLayoutCropsDenseCrowd() {
        val nodes = denseGrid(120)
        val result = StableLabelLayout.compute(nodes, evalScale = 1f, nodeScale = 1f, densityPx = 1f, measureWidth = measure)
        assertTrue(result.visibleIds.isNotEmpty(), "稠密图上仍应保留部分标签")
        assertTrue(
            result.visibleIds.size < nodes.size,
            "节点几乎重合时不能全部显示：visible=${result.visibleIds.size}/${nodes.size}"
        )
        // 显示出来的每个节点都必须有对应格式化文本
        assertEquals(result.visibleIds, result.formattedById.keys)
        // 可见标签两两满足生产实现的 pad 分离条件（left/top/right/bottom，padX=8、padY=6）
        val boxes = result.visibleIds.map { id ->
            val node = nodes.first { it.id == id }
            val w = measure(result.formattedById.getValue(id).fullText, true) + 10f
            val top = node.worldY * 1f + (node.worldRadius * 1f * 1f).coerceAtLeast(4f) + 5f
            floatArrayOf(node.worldX - w / 2f, top, node.worldX + w / 2f, top + 16f)
        }
        boxes.forEachIndexed { i, a ->
            boxes.drop(i + 1).forEach { b ->
                val overlap = a[0] < b[2] + 8f &&
                    a[2] + 8f > b[0] &&
                    a[1] < b[3] + 6f &&
                    a[3] + 6f > b[1]
                assertFalse(overlap, "可见标签违反 pad 分离：${a.toList()} vs ${b.toList()}")
            }
        }
    }

    @Test
    fun stableLabelLayoutShowsNoLessWhenZoomedIn() {
        val nodes = denseGrid(160)
        val zoomedOut = StableLabelLayout.compute(nodes, evalScale = 0.5f, nodeScale = 1f, densityPx = 1f, measureWidth = measure)
        val zoomedIn = StableLabelLayout.compute(nodes, evalScale = 2f, nodeScale = 1f, densityPx = 1f, measureWidth = measure)
        assertTrue(
            zoomedIn.visibleIds.size >= zoomedOut.visibleIds.size,
            "放大后标签不应变少：in=${zoomedIn.visibleIds.size} out=${zoomedOut.visibleIds.size}"
        )
    }

    @Test
    fun stableLabelLayoutPrefersHighPriorityAndKeepsFocus() {
        // 三个节点完全重合：只有优先级最高的焦点标签可见
        val nodes = listOf(
            spec(1, "低优先", 0f, 0f, priority = 0),
            spec(2, "根章节", 0f, 0f, depth = 0, priority = 50),
            spec(3, "中优先", 0f, 0f, priority = 10)
        )
        val result = StableLabelLayout.compute(nodes, evalScale = 1f, nodeScale = 1f, densityPx = 1f, measureWidth = measure)
        assertEquals(setOf(2L), result.visibleIds)
    }

    @Test
    fun stableLabelLayoutKeepsPinnedLabelEvenWhenCrowded() {
        val nodes = listOf(
            spec(1, "根章节", 0f, 0f, depth = 0, priority = 50),
            spec(2, "当前选中", 0f, 0f, priority = 0, pinned = true)
        )
        val result = StableLabelLayout.compute(nodes, evalScale = 1f, nodeScale = 1f, densityPx = 1f, measureWidth = measure)
        assertTrue(2L in result.visibleIds, "钉住可见的标签即使重叠也必须保留")
        assertTrue(1L in result.visibleIds)
    }

    @Test
    fun stableLabelLayoutIsTranslationInvariant() {
        val base = (0 until 40).map { i ->
            spec(id = i + 1L, title = "节点${i}", x = (i % 8) * 90f, y = (i / 8) * 70f, priority = i % 5)
        }
        val baseResult = StableLabelLayout.compute(base, evalScale = 1f, nodeScale = 1f, densityPx = 1f, measureWidth = measure)
        // 视口平移等价于整图世界坐标同向平移：可见集合与截断文本必须完全一致
        listOf(37f to -91f, 1500f to 2400f, -640f to 17f).forEach { (dx, dy) ->
            val shifted = base.map { it.copy(worldX = it.worldX + dx, worldY = it.worldY + dy) }
            val shiftedResult = StableLabelLayout.compute(shifted, evalScale = 1f, nodeScale = 1f, densityPx = 1f, measureWidth = measure)
            assertEquals(baseResult.visibleIds, shiftedResult.visibleIds, "平移 ($dx,$dy) 后可见集合应不变")
            assertEquals(baseResult.formattedById, shiftedResult.formattedById, "平移 ($dx,$dy) 后文本应不变")
        }
    }

    @Test
    fun stableLabelLayoutIsDeterministicForIdenticalInput() {
        val nodes = denseGrid(90)
        val a = StableLabelLayout.compute(nodes, evalScale = 0.9f, nodeScale = 1f, densityPx = 1f, measureWidth = measure)
        val b = StableLabelLayout.compute(nodes, evalScale = 0.9f, nodeScale = 1f, densityPx = 1f, measureWidth = measure)
        assertEquals(a.visibleIds, b.visibleIds)
        assertEquals(a.formattedById, b.formattedById)
    }

    @Test
    fun stableLabelLayoutRespectsDensityScaling() {
        val nodes = (0 until 30).map { i -> spec(id = i + 1L, title = "节点${i}", x = i * 40f, y = 0f) }
        val sparse = StableLabelLayout.compute(nodes, evalScale = 1f, nodeScale = 1f, densityPx = 1f, measureWidth = measure)
        val scaled = StableLabelLayout.compute(nodes, evalScale = 1f, nodeScale = 1f, densityPx = 2f, measureWidth = measure)
        assertTrue(
            scaled.visibleIds.size <= sparse.visibleIds.size,
            "densityPx 越大标签越稀疏：${sparse.visibleIds.size} vs ${scaled.visibleIds.size}"
        )
    }

    // ------------------------------------------------------------------
    // 5. shouldReevaluateLabels 12% 滞回阈值
    // ------------------------------------------------------------------

    @Test
    fun reevaluateRequiredOnFirstEvaluation() {
        assertTrue(StableLabelLayout.shouldReevaluateLabels(currentScale = 1f, lastEvalScale = 0f))
        assertTrue(StableLabelLayout.shouldReevaluateLabels(currentScale = 1f, lastEvalScale = -1f))
    }

    @Test
    fun reevaluateNotRequiredWithinTwelvePercent() {
        assertFalse(StableLabelLayout.shouldReevaluateLabels(currentScale = 1.0f, lastEvalScale = 1.0f))
        assertFalse(StableLabelLayout.shouldReevaluateLabels(currentScale = 1.10f, lastEvalScale = 1.0f))
        assertFalse(StableLabelLayout.shouldReevaluateLabels(currentScale = 0.92f, lastEvalScale = 1.0f))
        assertFalse(StableLabelLayout.shouldReevaluateLabels(currentScale = 2.2f, lastEvalScale = 2.0f))
    }

    @Test
    fun reevaluateRequiredBeyondTwelvePercent() {
        assertTrue(StableLabelLayout.shouldReevaluateLabels(currentScale = 1.13f, lastEvalScale = 1.0f))
        assertTrue(StableLabelLayout.shouldReevaluateLabels(currentScale = 0.87f, lastEvalScale = 1.0f))
        assertTrue(StableLabelLayout.shouldReevaluateLabels(currentScale = 2.0f, lastEvalScale = 1.0f))
        assertTrue(StableLabelLayout.shouldReevaluateLabels(currentScale = 0.5f, lastEvalScale = 1.0f))
    }

    @Test
    fun reevaluateThresholdIsInclusiveAtExactlyTwelvePercent() {
        // 恰好 12%：实现用 >=，属于触发边界
        assertTrue(StableLabelLayout.shouldReevaluateLabels(currentScale = 1.12f, lastEvalScale = 1.0f))
        assertTrue(StableLabelLayout.shouldReevaluateLabels(currentScale = 0.88f, lastEvalScale = 1.0f))
    }

    @Test
    fun reevaluateThresholdIsSymmetricAndConfigurable() {
        // 基准点放大 / 缩小同样按比例判定
        assertFalse(StableLabelLayout.shouldReevaluateLabels(currentScale = 4.4f, lastEvalScale = 4.0f))
        assertTrue(StableLabelLayout.shouldReevaluateLabels(currentScale = 4.6f, lastEvalScale = 4.0f))
        // 自定义阈值
        assertTrue(StableLabelLayout.shouldReevaluateLabels(1.05f, 1.0f, thresholdRatio = 0.02f))
        assertFalse(StableLabelLayout.shouldReevaluateLabels(1.05f, 1.0f, thresholdRatio = 0.5f))
    }

    // ------------------------------------------------------------------
    // 6. ForceGraphSimulation.applyPanImpulse / applyZoomImpulse
    // ------------------------------------------------------------------

    private fun twoNodeSimulation(
        a: ForceGraphSimulation.BodySpec? = null,
        b: ForceGraphSimulation.BodySpec? = null
    ): ForceGraphSimulation = ForceGraphSimulation.create(
        nodes = listOf(
            a ?: ForceGraphSimulation.BodySpec(id = 1L, parentId = null, depth = 0, degree = 1, radius = 12f),
            b ?: ForceGraphSimulation.BodySpec(id = 2L, parentId = null, depth = 0, degree = 1, radius = 12f)
        ),
        edges = listOf(ForceGraphSimulation.SpringEdge(1L, 2L))
    )

    @Test
    fun panImpulsePushesBodiesOppositeToDrag() {
        val sim = twoNodeSimulation()
        val before = sim.bodies.map { it.x to it.y }
        sim.bodies.forEach { assertTrue(it.vx == 0f && it.vy == 0f) }

        sim.applyPanImpulse(worldDx = 100f, worldDy = -50f)

        sim.bodies.forEachIndexed { i, body ->
            assertTrue(body.vx < 0f, "画布向右拖动时节点应获得向左速度，实际 vx=${body.vx}")
            assertTrue(body.vy > 0f, "画布向上拖动时节点应获得向下速度，实际 vy=${body.vy}")
            // 冲量只改速度，不直接瞬移位置
            assertEquals(before[i].first, body.x)
            assertEquals(before[i].second, body.y)
        }
    }

    @Test
    fun panImpulseWeighsDeeperNodesMore() {
        val root = ForceGraphSimulation.BodySpec(id = 1L, parentId = null, depth = 0, degree = 1, radius = 12f, pinned = true)
        val mid = ForceGraphSimulation.BodySpec(id = 2L, parentId = 1L, depth = 1, degree = 1, radius = 12f)
        val leaf = ForceGraphSimulation.BodySpec(id = 3L, parentId = 2L, depth = 2, degree = 1, radius = 12f)
        val sim = ForceGraphSimulation.create(
            nodes = listOf(root, mid, leaf),
            edges = listOf(
                ForceGraphSimulation.SpringEdge(1L, 2L),
                ForceGraphSimulation.SpringEdge(2L, 3L)
            )
        )
        sim.applyPanImpulse(10f, 0f)
        val rootBody = sim.bodyOf(1L)!!
        val midBody = sim.bodyOf(2L)!!
        val leafBody = sim.bodyOf(3L)!!
        assertEquals(0f, rootBody.vx, "钉住的节点不响应冲量")
        assertTrue(abs(midBody.vx) < abs(leafBody.vx), "层级越深冲量越大：mid=${midBody.vx} leaf=${leafBody.vx}")
        assertTrue(midBody.vx < 0f && leafBody.vx < 0f)
    }

    @Test
    fun panImpulseIgnoresNegligibleDrag() {
        val sim = twoNodeSimulation()
        sim.applyPanImpulse(0.01f, 0.01f)
        sim.bodies.forEach { b ->
            assertEquals(0f, b.vx)
            assertEquals(0f, b.vy)
        }
        // 亚阈值拖动连 reheat 都不应触发：先用休眠态验证唤醒行为
        repeat(400) { sim.step() }
        assertTrue(sim.isSleeping)
        sim.applyPanImpulse(0.01f, 0f)
        assertTrue(sim.isSleeping, "微小抖动不应唤醒已休眠的图谱")
    }

    @Test
    fun panImpulseWakesSleepingGraph() {
        val sim = twoNodeSimulation()
        repeat(400) { sim.step() }
        assertTrue(sim.isSleeping, "满足收敛条件后应进入休眠")
        sim.applyPanImpulse(60f, 60f)
        assertFalse(sim.isSleeping, "拖拽冲量必须重新唤醒图谱")
        assertTrue(sim.alpha >= 0.16f)
    }

    @Test
    fun panImpulseCapsVelocityContribution() {
        val sim = twoNodeSimulation()
        sim.applyPanImpulse(100_000f, -100_000f)
        sim.bodies.forEach { b ->
            assertTrue(abs(b.vx) <= 12f + 1e-4f, "单次冲量应限制在 12f 内，实际 ${b.vx}")
            assertTrue(abs(b.vy) <= 12f + 1e-4f, "单次冲量应限制在 12f 内，实际 ${b.vy}")
        }
    }

    @Test
    fun zoomImpulsePushesNodesAwayFromCenterWhenZoomingIn() {
        val sim = ForceGraphSimulation.create(
            nodes = listOf(
                ForceGraphSimulation.BodySpec(id = 1L, parentId = null, depth = 0, degree = 0, radius = 12f, pinned = true),
                ForceGraphSimulation.BodySpec(
                    id = 2L, parentId = null, depth = 0, degree = 1, radius = 12f, initialX = 200f, initialY = 0f
                )
            ),
            edges = emptyList()
        )
        val body = sim.bodyOf(2L)!!
        val startX = body.x
        assertTrue(startX > 0f)

        sim.applyZoomImpulse(worldCenterX = 0f, worldCenterY = 0f, zoomRatio = 1.2f)
        assertTrue(body.vx > 0f, "放大时远离缩放中心的节点应获得向外速度，实际 vx=${body.vx}")
        assertEquals(0f, body.vy)
        assertEquals(startX, body.x, "冲量不改变当前坐标")
        assertEquals(0f, sim.bodyOf(1L)!!.vx, "钉住的节点不响应缩放冲量")
    }

    @Test
    fun zoomImpulsePullsNodesInwardWhenZoomingOut() {
        val sim = ForceGraphSimulation.create(
            nodes = listOf(
                ForceGraphSimulation.BodySpec(
                    id = 1L, parentId = null, depth = 0, degree = 0, radius = 12f, initialX = 0f, initialY = -300f
                )
            ),
            edges = emptyList()
        )
        val body = sim.bodyOf(1L)!!
        sim.applyZoomImpulse(worldCenterX = 0f, worldCenterY = 0f, zoomRatio = 0.85f)
        assertTrue(body.vy > 0f, "缩小时节点应向缩放中心回吸，实际 vy=${body.vy}")
        assertEquals(0f, body.vx)
    }

    @Test
    fun zoomImpulseIgnoresTinyRatioChanges() {
        val sim = ForceGraphSimulation.create(
            nodes = listOf(
                ForceGraphSimulation.BodySpec(
                    id = 1L, parentId = null, depth = 0, degree = 0, radius = 12f, initialX = 150f, initialY = 150f
                ),
                ForceGraphSimulation.BodySpec(
                    id = 2L, parentId = null, depth = 0, degree = 0, radius = 12f, initialX = -150f, initialY = -150f
                )
            ),
            edges = emptyList()
        )
        repeat(400) { sim.step() }
        assertTrue(sim.isSleeping)
        val prevVx = sim.bodyOf(1L)!!.vx
        val prevVy = sim.bodyOf(1L)!!.vy
        sim.applyZoomImpulse(0f, 0f, zoomRatio = 1.001f)
        assertEquals(prevVx, sim.bodyOf(1L)!!.vx)
        assertEquals(prevVy, sim.bodyOf(1L)!!.vy)
        assertTrue(sim.isSleeping, "亚阈值缩放不应唤醒图谱")
    }

    @Test
    fun zoomImpulseCapsPerAxisVelocityAndClampsRatio() {
        val sim = ForceGraphSimulation.create(
            nodes = listOf(
                ForceGraphSimulation.BodySpec(
                    id = 1L, parentId = null, depth = 0, degree = 0, radius = 12f, initialX = 5000f, initialY = -5000f
                )
            ),
            edges = emptyList()
        )
        // zoomRatio 超过 ±0.25 时被夹紧：k = 0.25 * 0.032 = 0.008，5000 * 0.008 = 40 → 再夹到 ±10
        sim.applyZoomImpulse(0f, 0f, zoomRatio = 10f)
        val body = sim.bodyOf(1L)!!
        assertTrue(abs(body.vx) <= 10f + 1e-4f, "缩放冲量应按轴限制在 10f 内，实际 ${body.vx}")
        assertTrue(abs(body.vy) <= 10f + 1e-4f, "缩放冲量应按轴限制在 10f 内，实际 ${body.vy}")
        assertTrue(body.vx > 0f && body.vy < 0f, "节点应沿远离中心的径向获得速度")
    }

    @Test
    fun impulsesKeepPositionsFiniteAfterManySteps() {
        val sim = twoNodeSimulation()
        repeat(30) {
            sim.applyPanImpulse(400f, -400f)
            sim.applyZoomImpulse(0f, 0f, if (it % 2 == 0) 1.25f else 0.8f)
            sim.step()
        }
        sim.bodies.forEach { b ->
            assertTrue(b.x.isFinite() && b.y.isFinite(), "坐标必须保持有限值：(${b.x}, ${b.y})")
            assertTrue(b.vx.isFinite() && b.vy.isFinite(), "速度必须保持有限值：(${b.vx}, ${b.vy})")
        }
        assertEquals(2, sim.snapshotPositions().size)
        assertNull(sim.bodyOf(999L))
    }
}
