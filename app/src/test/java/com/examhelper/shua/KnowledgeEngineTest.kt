package com.examhelper.shua

import com.examhelper.shua.data.db.KnowledgeBase
import com.examhelper.shua.data.db.KnowledgeLink
import com.examhelper.shua.data.db.KnowledgeNode
import com.examhelper.shua.data.knowledge.ForceDirectedLayout
import com.examhelper.shua.data.knowledge.KnowledgeJsonParser
import com.examhelper.shua.data.knowledge.KnowledgeStyles
import com.examhelper.shua.data.repo.KnowledgeRepository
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
        val text = KnowledgeStyles.buildStyleInstruction("EXAM_CRAM", "每个考点加一道临床小提示")
        assertTrue(text.contains("考点速记"))
        assertTrue(text.contains("每个考点加一道临床小提示"))
        assertNull(KnowledgeStyles.findPreset("NON_EXISTENT"))
    }
}
