package com.examhelper.shua.data.repo

import androidx.room.withTransaction
import com.examhelper.shua.data.db.AppDatabase
import com.examhelper.shua.data.db.KnowledgeBase
import com.examhelper.shua.data.db.KnowledgeLink
import com.examhelper.shua.data.db.KnowledgeNode
import com.examhelper.shua.data.db.KnowledgeStylePreset
import com.examhelper.shua.data.export.KbkArchive
import com.examhelper.shua.data.knowledge.KnowledgeJsonParser
import com.examhelper.shua.data.knowledge.KnowledgeStyles
import com.examhelper.shua.data.model.JsonCodec
import com.examhelper.shua.data.storage.KbImageStore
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
        val subtreeTotal: Int,
        /** 是否为同父级中的最后一个兄弟（用于画树状折线 └ 与 ├） */
        val isLastSibling: Boolean = false,
        /** 各祖先层级是否仍有后续兄弟（用于决定左侧是否画连续竖向引导线 │） */
        val ancestorGuides: List<Boolean> = emptyList(),
        /** 文档大纲智能防重序号前缀（一级：一、二、；二级：1. 2.） */
        val outlinePrefix: String = ""
    ) {
        val subtreeMasteryRate: Float?
            get() = if (subtreeTotal > 0) subtreeCorrect.toFloat() / subtreeTotal else null
    }

    data class SearchResult(
        val node: KnowledgeNode,
        val pathTitles: List<String>,
        val depth: Int,
        val score: Int,
        val matchedSnippet: String?
    )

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

    /** 将知识库导出为 `.kbk` 字节（与 Shualegeti-Next 100% 互通） */
    suspend fun exportKbkBytes(kbId: Long, imageStore: KbImageStore): ByteArray {
        val kb = dao.getBase(kbId) ?: throw IllegalArgumentException("知识库不存在：$kbId")
        val nodes = dao.nodesOf(kbId)
        val links = dao.linksOf(kbId)

        fun nodeUuidOf(id: Long) = "kb-$kbId-node-$id"
        val nodeIds = nodes.map { it.id }.toSet()
        val assetEntries = LinkedHashMap<String, KbkArchive.KbkAssetDto>()
        val assetsByEntryPath = LinkedHashMap<String, ByteArray>()

        nodes.forEach { n ->
            KbkArchive.extractAssetUuidsFromMarkdown(n.contentMarkdown).forEach { uuid ->
                if (uuid in assetEntries) return@forEach
                val stored = imageStore.findByUuid(uuid) ?: return@forEach
                val data = stored.file.readBytes()
                if (data.isEmpty()) return@forEach
                val kind = when (stored.mimeType) {
                    "image/svg+xml" -> "SVG"
                    "text/html" -> "HTML_DIAGRAM"
                    else -> "IMAGE"
                }
                assetEntries[uuid] = KbkArchive.KbkAssetDto(
                    uuid = uuid,
                    kind = kind,
                    mimeType = stored.mimeType,
                    entryPath = stored.relativePath,
                    sha256 = stored.sha256,
                    metaJson = stored.metaJson
                )
                assetsByEntryPath[stored.relativePath] = data
            }
        }

        val dto = KbkArchive.KbkFileDto(
            schemaVersion = KbkArchive.SCHEMA_VERSION,
            exportedAt = System.currentTimeMillis(),
            base = KbkArchive.KbkBaseDto(
                uuid = "kb-$kbId",
                name = kb.name,
                description = kb.description,
                sourceFileName = kb.sourceFileName,
                styleKey = kb.styleKey,
                customStylePrompt = kb.customStylePrompt
            ),
            nodes = nodes.map { n ->
                KbkArchive.KbkNodeDto(
                    uuid = nodeUuidOf(n.id),
                    parentUuid = n.parentId?.takeIf { it in nodeIds && it != n.id }?.let(::nodeUuidOf),
                    orderIndex = n.orderIndex,
                    title = n.title,
                    summary = n.summary,
                    contentMarkdown = n.contentMarkdown,
                    keywords = JsonCodec.decodeStringList(n.keywordsJson),
                    masteryCorrect = n.masteryCorrect,
                    masteryTotal = n.masteryTotal,
                    lastPracticedAt = n.lastPracticedAt
                )
            },
            links = links.mapNotNull { l ->
                if (l.fromNodeId !in nodeIds || l.toNodeId !in nodeIds || l.fromNodeId == l.toNodeId) return@mapNotNull null
                KbkArchive.KbkLinkDto(
                    fromNodeUuid = nodeUuidOf(l.fromNodeId),
                    toNodeUuid = nodeUuidOf(l.toNodeId),
                    relationLabel = l.relationLabel,
                    weight = l.weight
                )
            },
            assets = assetEntries.values.toList()
        )
        return KbkArchive.build(dto, assetsByEntryPath)
    }

    /** 从 `.kbk` 字节导入为新知识库，返回新 `kbId` */
    suspend fun importKbkBytes(
        bytes: ByteArray,
        imageStore: KbImageStore,
        fallbackName: String? = null
    ): Long {
        val parsed = KbkArchive.read(bytes, fallbackName)
        val file = parsed.file

        val assetUuidMap = LinkedHashMap<String, String>()
        file.assets.forEach { a ->
            val entry = runCatching { KbkArchive.normalizeAssetEntryPath(a.entryPath) }.getOrNull()
            val data = (entry?.let { parsed.assets[it] } ?: parsed.assets[a.uuid]) ?: return@forEach
            if (data.isEmpty()) return@forEach
            val ext = entry?.substringAfterLast('.', "")?.takeIf { it.isNotBlank() }
                ?: when {
                    "svg" in a.mimeType -> "svg"
                    "html" in a.mimeType -> "html"
                    "png" in a.mimeType -> "png"
                    "webp" in a.mimeType -> "webp"
                    else -> "jpg"
                }
            val saved = imageStore.saveBytes(preferredUuid = null, bytes = data, ext = ext, metaJson = a.metaJson)
            assetUuidMap[a.uuid] = saved.uuid
        }

        // 拓扑排序（父节点先插入）
        val byUuid = file.nodes.associateBy { it.uuid }
        val ordered = ArrayList<KbkArchive.KbkNodeDto>(file.nodes.size)
        val visited = HashSet<String>(file.nodes.size)
        fun visit(n: KbkArchive.KbkNodeDto, stack: HashSet<String>) {
            if (n.uuid in visited || !stack.add(n.uuid)) return
            n.parentUuid?.let { byUuid[it] }?.let { visit(it, stack) }
            stack.remove(n.uuid)
            if (visited.add(n.uuid)) ordered += n
        }
        file.nodes.forEach { visit(it, HashSet()) }

        val now = System.currentTimeMillis()
        val importName = file.base.name.trim()
            .ifBlank { fallbackName?.substringBeforeLast('.')?.trim().orEmpty() }
            .ifBlank { "导入的知识库" }

        return db.withTransaction {
            val newKbId = dao.insertBase(
                KnowledgeBase(
                    name = importName,
                    description = file.base.description,
                    sourceBankId = null,
                    sourceFileName = file.base.sourceFileName,
                    styleKey = file.base.styleKey.ifBlank { "EXAM_CRAM" },
                    customStylePrompt = file.base.customStylePrompt,
                    status = "READY",
                    createdAt = now,
                    updatedAt = now
                )
            )
            val newNodeIdByOld = LinkedHashMap<String, Long>(ordered.size)
            ordered.forEach { n ->
                val newParentId = n.parentUuid?.let { newNodeIdByOld[it] }
                val newId = dao.insertNode(
                    KnowledgeNode(
                        kbId = newKbId,
                        parentId = newParentId,
                        orderIndex = n.orderIndex,
                        title = n.title.trim().ifBlank { "未命名知识点" },
                        summary = n.summary?.trim()?.takeIf { it.isNotEmpty() },
                        contentMarkdown = KbkArchive.rewriteAssetUuidsInMarkdown(n.contentMarkdown, assetUuidMap),
                        keywordsJson = JsonCodec.encodeStringList(n.keywords).takeIf { n.keywords.isNotEmpty() },
                        masteryCorrect = n.masteryCorrect.coerceAtLeast(0),
                        masteryTotal = n.masteryTotal.coerceAtLeast(0),
                        lastPracticedAt = n.lastPracticedAt
                    )
                )
                newNodeIdByOld[n.uuid] = newId
            }
            val linksToInsert = file.links.mapNotNull { l ->
                val from = newNodeIdByOld[l.fromNodeUuid] ?: return@mapNotNull null
                val to = newNodeIdByOld[l.toNodeUuid] ?: return@mapNotNull null
                if (from == to) return@mapNotNull null
                KnowledgeLink(
                    kbId = newKbId,
                    fromNodeId = from,
                    toNodeId = to,
                    relationLabel = l.relationLabel.ifBlank { "相关" },
                    weight = l.weight
                )
            }
            if (linksToInsert.isNotEmpty()) dao.insertLinks(linksToInsert)
            dao.updateNodeCount(newKbId, dao.countNodes(newKbId))
            newKbId
        }
    }

    companion object {
        private val TOP_LEVEL_NUM_RE = Regex("""^([一二三四五六七八九十百]+[、.．]|第[一二三四五六七八九十百0-9]+[章节篇讲部])""")
        private val SECOND_LEVEL_NUM_RE = Regex("""^(\d{1,3}[.、．)）]|[(（]\d{1,3}[)）])""")

        fun toChineseNumeral(n: Int): String {
            if (n <= 0 || n >= 1000) return n.toString()
            val digits = charArrayOf('零', '一', '二', '三', '四', '五', '六', '七', '八', '九')
            val hundreds = n / 100
            val tens = (n % 100) / 10
            val ones = n % 10
            val sb = StringBuilder()
            if (hundreds > 0) {
                sb.append(digits[hundreds]).append('百')
                if (tens == 0 && ones > 0) sb.append('零')
            }
            if (tens > 0) {
                if (!(hundreds == 0 && tens == 1)) sb.append(digits[tens])
                sb.append('十')
            }
            if (ones > 0) sb.append(digits[ones])
            return sb.toString()
        }

        fun computeOutlinePrefix(depth: Int, siblingIndexZeroBased: Int, rawTitle: String): String {
            val clean = rawTitle.trim()
            return when (depth) {
                0 -> if (TOP_LEVEL_NUM_RE.containsMatchIn(clean)) "" else "${toChineseNumeral(siblingIndexZeroBased + 1)}、"
                1 -> if (SECOND_LEVEL_NUM_RE.containsMatchIn(clean)) "" else "${siblingIndexZeroBased + 1}. "
                else -> ""
            }
        }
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
            fun walk(parentId: Long?, depth: Int, guides: List<Boolean>) {
                val siblings = childrenMap[parentId].orEmpty()
                siblings.forEachIndexed { idx, node ->
                    if (!visited.add(node.id)) return@forEachIndexed
                    val isLast = idx == siblings.lastIndex
                    val children = childrenMap[node.id].orEmpty()
                    val (sc, st) = subtreeStats[node.id] ?: (node.masteryCorrect to node.masteryTotal)
                    out += TreeRow(
                        node = node,
                        depth = depth,
                        hasChildren = children.isNotEmpty(),
                        childCount = children.size,
                        subtreeCorrect = sc,
                        subtreeTotal = st,
                        isLastSibling = isLast,
                        ancestorGuides = guides,
                        outlinePrefix = computeOutlinePrefix(depth, idx, node.title)
                    )
                    if (children.isNotEmpty() && node.id !in collapsedIds) {
                        walk(node.id, depth + 1, guides + !isLast)
                    }
                }
            }
            walk(null, 0, emptyList())
            return out
        }

        /**
         * 知识库节点搜索：匹配标题、关键词、摘要与正文，返回所属层级路径，
         * 按关联度（标题精确 > 标题包含 > 关键词 > 摘要 > 正文）+ 层级浅优先排序。
         */
        fun searchNodes(nodes: List<KnowledgeNode>, rawQuery: String): List<SearchResult> {
            val q = rawQuery.trim().lowercase()
            if (q.isEmpty() || nodes.isEmpty()) return emptyList()
            val byId = nodes.associateBy { it.id }

            fun pathAndDepth(node: KnowledgeNode): Pair<List<String>, Int> {
                val chain = ArrayList<String>()
                var cur: KnowledgeNode? = node
                val seen = HashSet<Long>()
                while (cur != null && seen.add(cur.id)) {
                    chain.add(cur.title)
                    cur = cur.parentId?.let { byId[it] }
                }
                chain.reverse()
                return chain to (chain.size - 1).coerceAtLeast(0)
            }

            fun extractSnippet(text: String): String {
                val idx = text.lowercase().indexOf(q)
                if (idx < 0) return text.take(70)
                val start = (idx - 18).coerceAtLeast(0)
                val end = (idx + q.length + 42).coerceAtMost(text.length)
                val prefix = if (start > 0) "…" else ""
                val suffix = if (end < text.length) "…" else ""
                return prefix + text.substring(start, end).replace('\n', ' ').trim() + suffix
            }

            return nodes.mapNotNull { node ->
                val titleLower = node.title.lowercase()
                val keywords = JsonCodec.decodeStringList(node.keywordsJson)
                val summary = node.summary.orEmpty()
                val content = node.contentMarkdown

                var score = 0
                var snippet: String? = null
                when {
                    titleLower == q -> score += 200
                    titleLower.startsWith(q) -> score += 120
                    titleLower.contains(q) -> score += 90
                }
                if (keywords.any { it.lowercase() == q }) score += 50
                else if (keywords.any { it.lowercase().contains(q) }) score += 35

                if (summary.lowercase().contains(q)) {
                    score += 25
                    snippet = extractSnippet(summary)
                }
                if (content.lowercase().contains(q)) {
                    score += 15
                    if (snippet == null) snippet = extractSnippet(content)
                }

                if (score == 0) return@mapNotNull null
                val (path, depth) = pathAndDepth(node)
                // 浅层节点略微加权，同时最终排序以 score 降序为主、depth 升序为次
                SearchResult(
                    node = node,
                    pathTitles = path,
                    depth = depth,
                    score = score,
                    matchedSnippet = snippet ?: summary.takeIf { it.isNotBlank() }?.take(60)
                )
            }.sortedWith(
                compareByDescending<SearchResult> { it.score }
                    .thenBy { it.depth }
                    .thenBy { it.node.orderIndex }
            )
        }

        /** 计算默认折叠集合（用于大知识库默认仅展开前 maxExpandedDepth 层，保持阅读与渲染轻快） */
        fun defaultCollapsedIds(nodes: List<KnowledgeNode>, maxExpandedDepth: Int = 1): Set<Long> {
            val rows = flattenTree(nodes, emptySet())
            return rows.filter { it.hasChildren && it.depth >= maxExpandedDepth }
                .map { it.node.id }
                .toSet()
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
