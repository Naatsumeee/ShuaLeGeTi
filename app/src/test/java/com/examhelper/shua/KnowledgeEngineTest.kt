package com.examhelper.shua

import com.examhelper.shua.data.db.KnowledgeBase
import com.examhelper.shua.data.db.KnowledgeLink
import com.examhelper.shua.data.db.KnowledgeNode
import com.examhelper.shua.data.knowledge.ForceDirectedLayout
import com.examhelper.shua.data.knowledge.ForceGraphSimulation
import com.examhelper.shua.data.knowledge.GraphLabelFormatter
import com.examhelper.shua.data.knowledge.KnowledgeBuildCheckpoint
import com.examhelper.shua.data.knowledge.KnowledgeBuildWorker
import com.examhelper.shua.data.knowledge.KnowledgeJsonParser
import com.examhelper.shua.data.knowledge.KnowledgeStyles
import com.examhelper.shua.data.knowledge.LabelCollisionPlacer
import com.examhelper.shua.data.model.JsonCodec
import com.examhelper.shua.data.repo.KnowledgeRepository
import java.io.File
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KnowledgeEngineTest {

    @Test
    fun `json parser handles fenced json, duplicate tempIds, and parent cycles safely`() {
        val raw = """
            ```json
            {
              "nodes": [
                {"tempId": "a", "parentTempId": "b", "title": "节点A", "contentMarkdown": "内容A", "keywords": ["k1", "k1"], "sourceQuestionIds": [1, "2"]},
                {"tempId": "b", "parentTempId": "a", "title": "节点B", "contentMarkdown": "内容B"},
                {"tempId": "a", "parentTempId": "a", "title": "重复节点C", "contentMarkdown": "内容C"}
              ],
              "links": [
                {"fromTempId": "a", "toTempId": "b", "relationLabel": "对比", "weight": 1.2},
                {"fromTempId": "b", "toTempId": "a", "relationLabel": "对比"},
                {"fromTempId": "a", "toTempId": "a", "relationLabel": "自环"}
              ]
            }
            ```
        """.trimIndent()

        val parsed = KnowledgeJsonParser.parseBatch(raw)
        assertEquals(3, parsed.nodes.size)
        assertEquals(3, parsed.nodes.map { it.tempId }.toSet().size)
        // 循环 a <-> b 至少有一个被断开为根节点，防止展平死循环
        assertTrue(parsed.nodes.any { it.parentTempId == null })
        assertEquals(listOf("k1"), parsed.nodes.first().keywords)
        assertEquals(listOf(1L, 2L), parsed.nodes.first().sourceQuestionIds)
        // 去重无向边与过滤自环
        assertEquals(1, parsed.links.size)
        assertEquals("对比", parsed.links.first().relationLabel)
    }

    @Test
    fun `tree flatten, cascade selection, subtree mastery aggregation, and markdown export work`() {
        val kb = KnowledgeBase(id = 1L, name = "药理学知识库", styleKey = "COMPARE_TABLE", description = "期末复习")
        val nodes = listOf(
            KnowledgeNode(id = 1, kbId = 1, parentId = null, orderIndex = 0, title = "总论", contentMarkdown = "总论概述"),
            KnowledgeNode(id = 2, kbId = 1, parentId = 1, orderIndex = 0, title = "药效学", contentMarkdown = "受体理论", masteryCorrect = 3, masteryTotal = 4),
            KnowledgeNode(id = 3, kbId = 1, parentId = 2, orderIndex = 0, title = "激动药", contentMarkdown = "完全激动与部分激动", masteryCorrect = 1, masteryTotal = 4),
            KnowledgeNode(id = 4, kbId = 1, parentId = null, orderIndex = 1, title = "传出神经", contentMarkdown = "M受体与N受体", masteryCorrect = 5, masteryTotal = 5)
        )
        val links = listOf(
            KnowledgeLink(id = 10, kbId = 1, fromNodeId = 2, toNodeId = 4, relationLabel = "应用")
        )

        val expandedRows = KnowledgeRepository.flattenTree(nodes)
        assertEquals(listOf(1L, 2L, 3L, 4L), expandedRows.map { it.node.id })
        assertEquals(listOf(0, 1, 2, 0), expandedRows.map { it.depth })
        // 根节点「总论」聚合了子节点 2 (3/4) + 3 (1/4) = 4/8
        assertEquals(4, expandedRows.first().subtreeCorrect)
        assertEquals(8, expandedRows.first().subtreeTotal)

        // 折叠节点 1 后，2 和 3 隐藏
        val collapsedRows = KnowledgeRepository.flattenTree(nodes, collapsedIds = setOf(1L))
        assertEquals(listOf(1L, 4L), collapsedRows.map { it.node.id })

        // 级联选择节点 1 自动包含 1, 2, 3
        assertEquals(setOf(1L, 2L, 3L), KnowledgeRepository.collectSubtreeIds(nodes, setOf(1L)))

        // 掌握度汇总：节点 3 (1/4 = 25%) 属于薄弱节点 (<70%)
        val summary = KnowledgeRepository.summarizeMastery(nodes)
        assertEquals(listOf(3L), summary.weakNodeIds)
        assertEquals(9, summary.correct)
        assertEquals(13, summary.total)

        val md = KnowledgeRepository.exportMarkdown(kb, nodes, links)
        assertTrue(md.contains("# 药理学知识库"))
        assertTrue(md.contains("#### 激动药"))
        assertTrue(md.contains("应用 → 传出神经"))
    }

    @Test
    fun `force directed layout converges cleanly without NaN and respects pinned nodes`() {
        val layout = ForceDirectedLayout(width = 800f, height = 800f)
        val inputs = listOf(
            ForceDirectedLayout.NodeInput(id = 1, degree = 2, pinned = true),
            ForceDirectedLayout.NodeInput(id = 2, degree = 1),
            ForceDirectedLayout.NodeInput(id = 3, degree = 1),
            ForceDirectedLayout.NodeInput(id = 4, degree = 0)
        )
        val edges = listOf(
            ForceDirectedLayout.EdgeInput(1, 2),
            ForceDirectedLayout.EdgeInput(1, 3)
        )
        val init = mapOf(
            1L to ForceDirectedLayout.NodePos(120f, -80f),
            2L to ForceDirectedLayout.NodePos(0f, 0f),
            3L to ForceDirectedLayout.NodePos(0f, 0f),
            4L to ForceDirectedLayout.NodePos(10f, 10f)
        )
        val result = layout.compute(inputs, edges, iterations = 100, initial = init)

        assertEquals(4, result.size)
        // pinned 节点位置保持不动
        assertEquals(120f, result.getValue(1L).x)
        assertEquals(-80f, result.getValue(1L).y)
        // 重合初始节点 2 和 3 被斥力推开且无 NaN/Infinity
        result.values.forEach { p ->
            assertTrue(p.x.isFinite() && p.y.isFinite())
        }
        val p2 = result.getValue(2L)
        val p3 = result.getValue(3L)
        assertFalse(p2.x == p3.x && p2.y == p3.y)
    }

    @Test
    fun `style instruction merges preset and custom directive`() {
        val encoded = KnowledgeStyles.encodeStyleKeys(listOf("EXAM_CRAM", "COMPARE_TABLE"))
        assertEquals("EXAM_CRAM,COMPARE_TABLE", encoded)
        val text = KnowledgeStyles.buildStyleInstruction(encoded, "每个考点加一道临床小提示")
        assertTrue(text.contains("考点速记"))
        assertTrue(text.contains("易混对比"))
        assertTrue(text.contains("每个考点加一道临床小提示"))
        assertTrue(KnowledgeStyles.displayLabel(encoded, null).contains("+"))
        assertNull(KnowledgeStyles.findPreset("NON_EXISTENT"))
    }

    @Test
    fun `search ranks by relevance and depth with full hierarchy breadcrumbs`() {
        val nodes = listOf(
            KnowledgeNode(id = 1, kbId = 1, parentId = null, orderIndex = 0, title = "呼吸系统", contentMarkdown = "支气管哮喘概述"),
            KnowledgeNode(id = 2, kbId = 1, parentId = 1, orderIndex = 0, title = "哮喘", summary = "气道慢性炎症", contentMarkdown = "支气管哮喘诊断"),
            KnowledgeNode(id = 3, kbId = 1, parentId = 2, orderIndex = 0, title = "哮喘治疗", keywordsJson = JsonCodec.encodeStringList(listOf("哮喘", "糖皮质激素")), contentMarkdown = "吸入制剂"),
            KnowledgeNode(id = 4, kbId = 1, parentId = 1, orderIndex = 1, title = "COPD", contentMarkdown = "与哮喘鉴别要点")
        )

        val results = KnowledgeRepository.searchNodes(nodes, "哮喘")
        assertEquals(4, results.size)
        // 精确标题命中最高 -> 标题前缀命中 -> 仅正文命中（且浅层优先）
        assertEquals(2L, results[0].node.id)
        assertEquals(listOf("呼吸系统", "哮喘"), results[0].pathTitles)
        assertEquals(3L, results[1].node.id)
        assertEquals(listOf("呼吸系统", "哮喘", "哮喘治疗"), results[1].pathTitles)
        assertEquals(1L, results[2].node.id)
        assertEquals(4L, results[3].node.id)
    }

    @Test
    fun `label collision placer guarantees zero overlapping rectangles`() {
        val candidates = listOf(
            LabelCollisionPlacer.Candidate(1, "核心章节", 100f, 100f, 14f, 80f, 18f, priority = 1000),
            LabelCollisionPlacer.Candidate(2, "紧邻节点A", 105f, 105f, 10f, 80f, 18f, priority = 500),
            LabelCollisionPlacer.Candidate(3, "紧邻节点B", 102f, 102f, 10f, 80f, 18f, priority = 100)
        )
        val placed = LabelCollisionPlacer.place(candidates, paddingPx = 6f)
        // 节点1占正下方，节点2自动避让到正上方，节点3上下皆冲突被隐藏
        assertEquals(2, placed.size)
        val a = placed[0]
        val b = placed[1]
        val overlaps = a.left < b.right + 6f && a.right + 6f > b.left && a.top < b.bottom + 6f && a.bottom + 6f > b.top
        assertFalse(overlaps)
    }

    @Test
    fun `large scale 250-node simulation stays finite, drags with inertia, and scales node cap`() {
        val specs = (1L..250L).map { id ->
            val parent = when {
                id <= 10L -> null
                id <= 60L -> ((id - 11L) % 10L) + 1L
                else -> ((id - 61L) % 50L) + 11L
            }
            val depth = if (parent == null) 0 else if (parent <= 10L) 1 else 2
            ForceGraphSimulation.BodySpec(id, parent, depth, degree = 2, radius = 10f)
        }
        val edges = specs.mapNotNull { s ->
            s.parentId?.let { ForceGraphSimulation.SpringEdge(it, s.id, 1f, true) }
        }
        val sim = ForceGraphSimulation.create(specs, edges)
        sim.warmUp(50)
        sim.bodies.forEach { b ->
            assertTrue(b.x.isFinite() && b.y.isFinite())
        }

        // 测试拖拽锁定与松手惯性
        sim.pinNode(1L, 300f, -200f)
        assertEquals(300f, sim.bodyOf(1L)!!.x)
        sim.step()
        assertEquals(300f, sim.bodyOf(1L)!!.x)
        sim.unpinNode(1L, 12f, -8f)
        assertFalse(sim.isSleeping)

        assertTrue(KnowledgeBuildWorker.recommendedNodeCap(20) <= 3)
        assertTrue(KnowledgeBuildWorker.recommendedNodeCap(3) >= 5)

        // 断点文件读写往返
        val tmp = File.createTempFile("kb_cp_test", ".json")
        try {
            val cp = KnowledgeBuildCheckpoint(listOf("b_1_0", "b_2_0"), mapOf("第一章" to 42L))
            KnowledgeBuildWorker.saveCheckpointFile(tmp, cp)
            val loaded = KnowledgeBuildWorker.loadCheckpointFile(tmp)
            assertEquals(cp, loaded)
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun `graph label formatter splits colon subtitle prefix and scales length cleanly`() {
        val zoomedOut = GraphLabelFormatter.format("鉴别诊断：支气管哮喘与慢阻肺核心区别", scale = 0.6f)
        assertEquals("鉴别诊断：", zoomedOut.boldPrefix)
        assertEquals(8, zoomedOut.fullText.length)
        assertTrue(zoomedOut.body.endsWith("…"))

        val zoomedIn = GraphLabelFormatter.format("病因: 遗传因素与环境诱因共同作用", scale = 1.4f)
        assertEquals("病因:", zoomedIn.boldPrefix)
        assertTrue(zoomedIn.fullText.length <= 16)

        val plain = GraphLabelFormatter.format("静息电位", scale = 0.9f)
        assertNull(plain.boldPrefix)
        assertEquals("静息电位", plain.body)
    }

    @Test
    fun `chapter cluster is default graph mode and simulation forces update cleanly`() {
        assertEquals(
            com.examhelper.shua.ui.knowledge.GraphColorMode.CHAPTER,
            com.examhelper.shua.ui.knowledge.GraphColorMode.entries.first()
        )
        val specs = listOf(
            ForceGraphSimulation.BodySpec(1L, null, 0, 2, 14f),
            ForceGraphSimulation.BodySpec(2L, 1L, 1, 1, 10f),
            ForceGraphSimulation.BodySpec(3L, 1L, 1, 1, 10f)
        )
        val edges = listOf(
            ForceGraphSimulation.SpringEdge(1L, 2L, 1f, true),
            ForceGraphSimulation.SpringEdge(1L, 3L, 1f, true)
        )
        val sim = ForceGraphSimulation.create(specs, edges)
        sim.warmUp(90)
        sim.updateForces(centerForce = 0.8f, repelForce = 16f, linkForce = 1.5f, linkDistance = 320f)
        assertFalse(sim.isSleeping)
        sim.step()
        sim.resetForGrowthAnimation(mapOf(1L to null, 2L to 1L, 3L to 1L))
        assertFalse(sim.isSleeping)
        sim.bodies.forEach { b ->
            assertTrue(b.x.isFinite() && b.y.isFinite())
        }
    }

    @Test
    fun `guaranteed label placer keeps all same-level labels visible and compresses crowded ones`() {
        val candidates = (1L..6L).map { id ->
            LabelCollisionPlacer.FlexibleCandidate(
                id = id,
                rawTitle = "超长知识点名称示例第${id}节非常详细的内容说明",
                anchorX = 100f + (id % 2) * 8f,
                anchorY = 100f + (id % 3) * 6f,
                nodeRadius = 10f,
                preferredMaxLen = 12,
                minLen = 4,
                textHeight = 16f,
                priority = (100 - id).toInt()
            )
        }
        val placed = LabelCollisionPlacer.placeGuaranteed(
            candidates = candidates,
            measureWidth = { it.length * 10f }
        )
        assertEquals(candidates.size, placed.size)
        assertTrue(placed.any { it.text.length <= 8 })
    }
}
