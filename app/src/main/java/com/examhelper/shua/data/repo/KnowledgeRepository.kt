package com.examhelper.shua.data.repo

import androidx.room.withTransaction
import com.examhelper.shua.data.db.AppDatabase
import com.examhelper.shua.data.db.KnowledgeBase
import com.examhelper.shua.data.db.KnowledgeLink
import com.examhelper.shua.data.db.KnowledgeNode
import com.examhelper.shua.data.db.KnowledgeStylePreset
import com.examhelper.shua.data.knowledge.KnowledgeJsonParser
import com.examhelper.shua.data.knowledge.KnowledgeStyles
import com.examhelper.shua.data.model.JsonCodec
import kotlinx.coroutines.flow.Flow

/** 知识库仓库：树状多级大纲展平/级联筛选、掌握度聚合、节点与关联边编辑、Markdown 导出 */
class KnowledgeRepository(private val db: AppDatabase) {

    private val dao = db.knowledgeDao()

    data class TreeRow(
        val node: KnowledgeNode,
        val depth: Int,
        val hasChildren: Boolean,
        val childCount: Int,
        val subtreeCorrect: Int,
        val subtreeTotal: Int
    ) {
        val subtreeMasteryRate: Float?
            get() = if (subtreeTotal > 0) subtreeCorrect.toFloat() / subtreeTotal else null
    }

    data class MasterySummary(
        val nodeCount: Int,
        val practicedNodes: Int,
        val correct: Int,
        val total: Int,
        val weakNodeIds: List<Long>
    ) {
        val accuracyPercent: Int?
            get() = if (total > 0) (correct * 100f / total).toInt() else null
    }

    fun observeAllBases(): Flow<List<KnowledgeBase>> = dao.observeAllBases()
    fun observeBySourceBank(bankId: Long): Flow<List<KnowledgeBase>> = dao.observeBySourceBank(bankId)
    fun observeBase(kbId: Long): Flow<KnowledgeBase?> = dao.observeBase(kbId)
    fun observeNodes(kbId: Long): Flow<List<KnowledgeNode>> = dao.observeNodes(kbId)
    fun observeLinks(kbId: Long): Flow<List<KnowledgeLink>> = dao.observeLinks(kbId)
    fun observeStylePresets(): Flow<List<KnowledgeStylePreset>> = dao.observeStylePresets()

    suspend fun getBase(kbId: Long): KnowledgeBase? = dao.getBase(kbId)
    suspend fun nodesOf(kbId: Long): List<KnowledgeNode> = dao.nodesOf(kbId)
    suspend fun linksOf(kbId: Long): List<KnowledgeLink> = dao.linksOf(kbId)

    suspend fun createBuildingBase(
        name: String,
        description: String,
        sourceBankId: Long?,
        sourceFileName: String?,
        styleKey: String,
        customStylePrompt: String?
    ): Long {
        val now = System.currentTimeMillis()
        return dao.insertBase(
            KnowledgeBase(
                name = name.trim().ifBlank { "未命名知识库" },
                description = description.trim(),
                sourceBankId = sourceBankId,
                sourceFileName = sourceFileName,
                styleKey = styleKey,
                customStylePrompt = customStylePrompt?.trim()?.takeIf { it.isNotEmpty() },
                status = "BUILDING",
                buildProgress = 0,
                buildTotal = 0,
                buildMessage = "准备提炼…",
                createdAt = now,
                updatedAt = now
            )
        )
    }

    suspend fun updateBaseMeta(kb: KnowledgeBase) = dao.updateBase(kb.copy(updatedAt = System.currentTimeMillis()))

    suspend fun deleteBase(kbId: Long) {
        db.withTransaction {
            dao.deleteLinksByKb(kbId)
            dao.deleteNodesByKb(kbId)
            dao.deleteBase(kbId)
        }
    }

    suspend fun saveStylePreset(name: String, prompt: String): Long? {
        val cleanName = name.trim()
        val cleanPrompt = prompt.trim()
        if (cleanName.isEmpty() || cleanPrompt.isEmpty()) return null
        return dao.insertStylePreset(KnowledgeStylePreset(name = cleanName, prompt = cleanPrompt))
    }

    suspend fun deleteStylePreset(id: Long) = dao.deleteStylePreset(id)

    /** 批量写入 AI 解析出的节点树和局部连线，返回 tempId -> 真实 DB nodeId 映射 */
    suspend fun insertBatch(
        kbId: Long,
        parentOverride: Long?,
        batch: KnowledgeJsonParser.ParsedKnowledgeBatch
    ): Map<String, Long> = db.withTransaction {
        val existingCount = dao.countNodes(kbId)
        val tempToDb = LinkedHashMap<String, Long>(batch.nodes.size)
        val childrenOf = batch.nodes.groupBy { it.parentTempId }
        val queue = ArrayDeque<Triple<KnowledgeJsonParser.NodeDraft, Long?, Int>>()

        // 先入队根级（parentTempId == null）或断连到 parentOverride 的节点
        val roots = batch.nodes.filter { it.parentTempId == null || !batch.nodes.any { p -> p.tempId == it.parentTempId } }
        roots.forEachIndexed { idx, draft ->
            queue.addLast(Triple(draft, parentOverride, existingCount + idx))
        }

        while (queue.isNotEmpty()) {
            val (draft, realParentId, orderIdx) = queue.removeFirst()
            val nodeId = dao.insertNode(
                KnowledgeNode(
                    kbId = kbId,
                    parentId = realParentId,
                    orderIndex = orderIdx,
                    title = draft.title,
                    summary = draft.summary,
                    contentMarkdown = draft.contentMarkdown,
                    keywordsJson = JsonCodec.encodeStringList(draft.keywords),
                    sourceQuestionIdsJson = if (draft.sourceQuestionIds.isEmpty()) null else JsonCodec.encodeIdList(draft.sourceQuestionIds),
                    updatedAt = System.currentTimeMillis()
                )
            )
            tempToDb[draft.tempId] = nodeId
            childrenOf[draft.tempId].orEmpty().forEachIndexed { idx, child ->
                queue.addLast(Triple(child, nodeId, idx))
            }
        }

        val linksToInsert = batch.links.mapNotNull { link ->
            val from = tempToDb[link.fromTempId] ?: return@mapNotNull null
            val to = tempToDb[link.toTempId] ?: return@mapNotNull null
            if (from == to) return@mapNotNull null
            KnowledgeLink(
                kbId = kbId,
                fromNodeId = from,
                toNodeId = to,
                relationLabel = link.relationLabel,
                weight = link.weight
            )
        }
        if (linksToInsert.isNotEmpty()) dao.insertLinks(linksToInsert)
        dao.updateNodeCount(kbId, dao.countNodes(kbId))
        tempToDb
    }

    suspend fun replaceCrossLinks(kbId: Long, drafts: List<KnowledgeJsonParser.CrossLinkDraft>) {
        if (drafts.isEmpty()) return
        db.withTransaction {
            val existing = dao.linksOf(kbId)
                .map { if (it.fromNodeId < it.toNodeId) it.fromNodeId to it.toNodeId else it.toNodeId to it.fromNodeId }
                .toSet()
            val added = drafts.mapNotNull { d ->
                val pair = if (d.fromNodeId < d.toNodeId) d.fromNodeId to d.toNodeId else d.toNodeId to d.fromNodeId
                if (pair in existing) null
                else KnowledgeLink(
                    kbId = kbId,
                    fromNodeId = d.fromNodeId,
                    toNodeId = d.toNodeId,
                    relationLabel = d.relationLabel,
                    weight = d.weight
                )
            }
            if (added.isNotEmpty()) dao.insertLinks(added)
        }
    }

    suspend fun clearContentForRebuild(kbId: Long) = db.withTransaction {
        dao.deleteLinksByKb(kbId)
        dao.deleteNodesByKb(kbId)
        dao.updateNodeCount(kbId, 0)
    }

    suspend fun addManualNode(
        kbId: Long,
        parentId: Long?,
        title: String,
        summary: String?,
        contentMarkdown: String,
        keywords: List<String>
    ): Long = db.withTransaction {
        val siblings = dao.nodesOf(kbId).count { it.parentId == parentId }
        val id = dao.insertNode(
            KnowledgeNode(
                kbId = kbId,
                parentId = parentId,
                orderIndex = siblings,
                title = title.trim().ifBlank { "未命名知识点" },
                summary = summary?.trim()?.takeIf { it.isNotEmpty() },
                contentMarkdown = contentMarkdown.trim(),
                keywordsJson = JsonCodec.encodeStringList(keywords.map { it.trim() }.filter { it.isNotEmpty() }),
                updatedAt = System.currentTimeMillis()
            )
        )
        dao.updateNodeCount(kbId, dao.countNodes(kbId))
        id
    }

    suspend fun updateNode(node: KnowledgeNode) = db.withTransaction {
        dao.updateNode(node.copy(updatedAt = System.currentTimeMillis()))
        dao.updateNodeCount(node.kbId, dao.countNodes(node.kbId))
    }

    /** 删除节点及其全部后代节点和关联边 */
    suspend fun deleteNodeSubtree(kbId: Long, rootNodeId: Long) = db.withTransaction {
        val all = dao.nodesOf(kbId)
        val toDelete = collectSubtreeIds(all, setOf(rootNodeId)).toList()
        if (toDelete.isNotEmpty()) {
            dao.deleteLinksTouchingNodes(toDelete)
            dao.deleteNodesByIds(toDelete)
            dao.updateNodeCount(kbId, dao.countNodes(kbId))
        }
    }

    suspend fun addLink(kbId: Long, fromNodeId: Long, toNodeId: Long, relationLabel: String) {
        if (fromNodeId == toNodeId) return
        val existing = dao.linksOf(kbId).any {
            (it.fromNodeId == fromNodeId && it.toNodeId == toNodeId) ||
                (it.fromNodeId == toNodeId && it.toNodeId == fromNodeId)
        }
        if (!existing) {
            dao.insertLink(
                KnowledgeLink(
                    kbId = kbId,
                    fromNodeId = fromNodeId,
                    toNodeId = toNodeId,
                    relationLabel = relationLabel.trim().ifBlank { "相关" }.take(12)
                )
            )
        }
    }

    suspend fun deleteLink(linkId: Long) = dao.deleteLink(linkId)

    companion object {
        /**
         * 将节点列表按无限嵌套大纲树展平，供 LazyColumn 渲染与掌握度聚合。
         * 内置环路保护，防止异常数据时无限递归。
         */
        fun flattenTree(
            nodes: List<KnowledgeNode>,
            collapsedIds: Set<Long> = emptySet()
        ): List<TreeRow> {
            if (nodes.isEmpty()) return emptyList()
            val byId = nodes.associateBy { it.id }
            val childrenMap = LinkedHashMap<Long?, MutableList<KnowledgeNode>>()
            nodes.sortedWith(compareBy<KnowledgeNode> { it.orderIndex }.thenBy { it.id }).forEach { node ->
                val effectiveParent = node.parentId?.takeIf { it != node.id && byId.containsKey(it) }
                childrenMap.getOrPut(effectiveParent) { mutableListOf() }.add(node)
            }

            // 自底向上计算每个节点的子树掌握度（带 visited 防环）
            val subtreeStats = HashMap<Long, Pair<Int, Int>>(nodes.size)
            fun calcSubtree(node: KnowledgeNode, stack: HashSet<Long>): Pair<Int, Int> {
                subtreeStats[node.id]?.let { return it }
                if (!stack.add(node.id)) return node.masteryCorrect to node.masteryTotal
                var c = node.masteryCorrect
                var t = node.masteryTotal
                childrenMap[node.id].orEmpty().forEach { child ->
                    val (cc, ct) = calcSubtree(child, stack)
                    c += cc
                    t += ct
                }
                stack.remove(node.id)
                return (c to t).also { subtreeStats[node.id] = it }
            }
            nodes.forEach { calcSubtree(it, hashSetOf()) }

            val out = ArrayList<TreeRow>(nodes.size)
            val visited = HashSet<Long>(nodes.size)
            fun walk(parentId: Long?, depth: Int) {
                childrenMap[parentId].orEmpty().forEach { node ->
                    if (!visited.add(node.id)) return@forEach
                    val children = childrenMap[node.id].orEmpty()
                    val (sc, st) = subtreeStats[node.id] ?: (node.masteryCorrect to node.masteryTotal)
                    out += TreeRow(
                        node = node,
                        depth = depth,
                        hasChildren = children.isNotEmpty(),
                        childCount = children.size,
                        subtreeCorrect = sc,
                        subtreeTotal = st
                    )
                    if (children.isNotEmpty() && node.id !in collapsedIds) {
                        walk(node.id, depth + 1)
                    }
                }
            }
            walk(null, 0)
            return out
        }

        /** 给定任意选中节点 ID 集合，递归收集包含其自身及所有后代节点 ID */
        fun collectSubtreeIds(nodes: List<KnowledgeNode>, rootIds: Set<Long>): Set<Long> {
            if (rootIds.isEmpty() || nodes.isEmpty()) return emptySet()
            val childrenMap = nodes.groupBy { it.parentId }
            val result = LinkedHashSet<Long>()
            val queue = ArrayDeque<Long>()
            val valid = nodes.map { it.id }.toSet()
            rootIds.filter { it in valid }.forEach {
                if (result.add(it)) queue.add(it)
            }
            while (queue.isNotEmpty()) {
                val cur = queue.removeFirst()
                childrenMap[cur].orEmpty().forEach { child ->
                    if (result.add(child.id)) queue.add(child.id)
                }
            }
            return result
        }

        /** 计算整个知识库的总体掌握度与薄弱节点（正确率 < 70% 或有错题） */
        fun summarizeMastery(nodes: List<KnowledgeNode>): MasterySummary {
            var practiced = 0
            var correct = 0
            var total = 0
            val weak = mutableListOf<Long>()
            nodes.forEach { n ->
                if (n.masteryTotal > 0) {
                    practiced++
                    correct += n.masteryCorrect
                    total += n.masteryTotal
                    val rate = n.masteryCorrect.toFloat() / n.masteryTotal
                    if (rate < 0.7f) weak += n.id
                }
            }
            return MasterySummary(
                nodeCount = nodes.size,
                practicedNodes = practiced,
                correct = correct,
                total = total,
                weakNodeIds = weak
            )
        }

        /** 将知识库导出为完整可阅读的 Markdown 文档 */
        fun exportMarkdown(
            kb: KnowledgeBase,
            nodes: List<KnowledgeNode>,
            links: List<KnowledgeLink>
        ): String {
            val sb = StringBuilder()
            sb.appendLine("# ${kb.name}")
            sb.appendLine()
            sb.appendLine("> 风格：${KnowledgeStyles.displayLabel(kb.styleKey, kb.customStylePrompt)} · 共 ${nodes.size} 个知识点")
            if (kb.description.isNotBlank()) {
                sb.appendLine("> ${kb.description}")
            }
            sb.appendLine()

            val nodeById = nodes.associateBy { it.id }
            val linksByNode = HashMap<Long, MutableList<Pair<String, String>>>()
            links.forEach { l ->
                val fromTitle = nodeById[l.fromNodeId]?.title ?: return@forEach
                val toTitle = nodeById[l.toNodeId]?.title ?: return@forEach
                linksByNode.getOrPut(l.fromNodeId) { mutableListOf() }.add(l.relationLabel to toTitle)
                linksByNode.getOrPut(l.toNodeId) { mutableListOf() }.add(l.relationLabel to fromTitle)
            }

            val rows = flattenTree(nodes, emptySet())
            rows.forEach { row ->
                val n = row.node
                val hashes = "#".repeat((row.depth + 2).coerceAtMost(6))
                sb.appendLine("$hashes ${n.title}")
                sb.appendLine()
                val keywords = JsonCodec.decodeStringList(n.keywordsJson)
                if (keywords.isNotEmpty()) {
                    sb.appendLine("**关键词**：${keywords.joinToString(" · ") { "`$it`" }}")
                    sb.appendLine()
                }
                if (n.masteryTotal > 0) {
                    val pct = (n.masteryCorrect * 100f / n.masteryTotal).toInt()
                    sb.appendLine("**掌握度**：$pct%（${n.masteryCorrect}/${n.masteryTotal}）")
                    sb.appendLine()
                }
                if (n.contentMarkdown.isNotBlank()) {
                    sb.appendLine(n.contentMarkdown.trim())
                    sb.appendLine()
                }
                val rels = linksByNode[n.id].orEmpty()
                if (rels.isNotEmpty()) {
                    sb.appendLine("**关联知识点**：${rels.joinToString("；") { "${it.first} → ${it.second}" }}")
                    sb.appendLine()
                }
            }
            return sb.toString().trimEnd() + "\n"
        }
    }
}
