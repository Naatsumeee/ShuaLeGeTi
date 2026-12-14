package com.examhelper.shua.ui.knowledge

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.examhelper.shua.ShuaApp
import com.examhelper.shua.data.db.KnowledgeBase
import com.examhelper.shua.data.db.KnowledgeLink
import com.examhelper.shua.data.db.KnowledgeNode
import com.examhelper.shua.data.db.KnowledgeStylePreset
import com.examhelper.shua.data.db.QuestionBank
import com.examhelper.shua.data.export.KbkArchive
import com.examhelper.shua.data.knowledge.KnowledgeBuildWorker
import com.examhelper.shua.data.model.JsonCodec
import com.examhelper.shua.data.repo.KnowledgeRepository
import com.examhelper.shua.data.storage.AppStorage
import com.examhelper.shua.data.storage.KbImageStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class KnowledgeViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as ShuaApp).container
    private val db = container.database
    private val repo = container.knowledgeRepo

    val bases: StateFlow<List<KnowledgeBase>> = repo.observeAllBases()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val stylePresets: StateFlow<List<KnowledgeStylePreset>> = repo.observeStylePresets()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val banks: StateFlow<List<QuestionBank>> = db.bankDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    fun consumeMessage() {
        _message.value = null
    }

    fun startBuildFromBank(
        bank: QuestionBank,
        name: String,
        styleKey: String,
        customStylePrompt: String?,
        onCreated: (Long) -> Unit = {}
    ) {
        viewModelScope.launch {
            val kbId = repo.createBuildingBase(
                name = name.ifBlank { "${bank.name} · 知识库" },
                description = "提炼自题库「${bank.name}」",
                sourceBankId = bank.id,
                sourceFileName = bank.sourceFileName,
                styleKey = styleKey,
                customStylePrompt = customStylePrompt
            )
            val concurrency = container.settings.settings.first().parseConcurrency.coerceIn(1, 8)
            KnowledgeBuildWorker.enqueue(
                context = getApplication(),
                kbId = kbId,
                concurrency = concurrency
            )
            onCreated(kbId)
        }
    }

    fun startBuildFromDocument(
        uri: Uri,
        fileName: String,
        name: String,
        styleKey: String,
        customStylePrompt: String?,
        onCreated: (Long) -> Unit = {}
    ) {
        viewModelScope.launch {
            runCatching {
                getApplication<Application>().contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val kbId = repo.createBuildingBase(
                name = name.ifBlank { fileName.substringBeforeLast('.').ifBlank { "文档知识库" } },
                description = "提炼自文档「$fileName」",
                sourceBankId = null,
                sourceFileName = fileName,
                styleKey = styleKey,
                customStylePrompt = customStylePrompt
            )
            val concurrency = container.settings.settings.first().parseConcurrency.coerceIn(1, 8)
            KnowledgeBuildWorker.enqueue(
                context = getApplication(),
                kbId = kbId,
                sourceUri = uri.toString(),
                concurrency = concurrency
            )
            onCreated(kbId)
        }
    }

    fun rebuildWithStyle(kb: KnowledgeBase, styleKey: String, customStylePrompt: String?) {
        viewModelScope.launch {
            val updated = kb.copy(
                styleKey = styleKey,
                customStylePrompt = customStylePrompt?.trim()?.takeIf { it.isNotEmpty() },
                status = "BUILDING",
                buildProgress = 0,
                buildTotal = 0,
                buildMessage = "准备按新风格重生成…"
            )
            repo.updateBaseMeta(updated)
            val cachedFile = AppStorage.knowledgeSourceFile(getApplication(), kb.id.toString())
            val concurrency = container.settings.settings.first().parseConcurrency.coerceIn(1, 8)
            KnowledgeBuildWorker.enqueue(
                context = getApplication(),
                kbId = kb.id,
                rawTextPath = cachedFile.takeIf { it.exists() }?.absolutePath,
                rebuild = true,
                concurrency = concurrency
            )
        }
    }

    /** 断点续跑：保留已提炼节点与已完成批次，接着未完成部分继续提炼 */
    fun resumeBuild(kb: KnowledgeBase) {
        viewModelScope.launch {
            val updated = kb.copy(
                status = "BUILDING",
                buildMessage = "正在从断点恢复提炼…"
            )
            repo.updateBaseMeta(updated)
            val cachedFile = AppStorage.knowledgeSourceFile(getApplication(), kb.id.toString())
            val concurrency = container.settings.settings.first().parseConcurrency.coerceIn(1, 8)
            KnowledgeBuildWorker.enqueue(
                context = getApplication(),
                kbId = kb.id,
                rawTextPath = cachedFile.takeIf { it.exists() }?.absolutePath,
                rebuild = false,
                concurrency = concurrency
            )
        }
    }

    /** 立即停止任务：取消 WorkManager 同时强写 DB 状态，防止 Worker 已死导致界面永远转圈 */
    fun cancelBuild(kbId: Long) {
        KnowledgeBuildWorker.cancel(getApplication(), kbId)
        viewModelScope.launch {
            repo.getBase(kbId)?.let { cur ->
                val msg = if (cur.buildTotal > 0) "已停止（已完成 ${cur.buildProgress}/${cur.buildTotal}，可继续提炼）" else "已停止提炼"
                repo.updateBaseMeta(cur.copy(status = "CANCELED", buildMessage = msg))
            }
        }
    }

    fun deleteBase(kbId: Long) {
        viewModelScope.launch {
            KnowledgeBuildWorker.cancel(getApplication(), kbId)
            repo.deleteBase(kbId)
            _message.value = "已删除知识库"
        }
    }

    fun saveStylePreset(name: String, prompt: String) {
        viewModelScope.launch {
            val id = repo.saveStylePreset(name, prompt)
            _message.value = if (id != null) "已保存风格模板「${name.trim()}」" else "请输入模板名称和风格指令"
        }
    }

    fun deleteStylePreset(id: Long) {
        viewModelScope.launch { repo.deleteStylePreset(id) }
    }

    fun observeBase(kbId: Long) = repo.observeBase(kbId)
    fun observeNodes(kbId: Long) = repo.observeNodes(kbId)
    fun observeLinks(kbId: Long) = repo.observeLinks(kbId)

    fun addManualNode(
        kbId: Long,
        parentId: Long?,
        title: String,
        summary: String?,
        contentMarkdown: String,
        keywordsRaw: String
    ) {
        viewModelScope.launch {
            val kw = keywordsRaw.split(',', '，', '、', ' ').map { it.trim() }.filter { it.isNotEmpty() }
            repo.addManualNode(kbId, parentId, title, summary, contentMarkdown, kw)
            _message.value = "已添加知识点"
        }
    }

    fun updateNode(
        node: KnowledgeNode,
        title: String,
        summary: String?,
        contentMarkdown: String,
        keywordsRaw: String,
        parentId: Long?
    ) {
        viewModelScope.launch {
            val kw = keywordsRaw.split(',', '，', '、', ' ').map { it.trim() }.filter { it.isNotEmpty() }
            val safeParent = if (parentId == node.id) node.parentId else parentId
            repo.updateNode(
                node.copy(
                    title = title.trim().ifBlank { node.title },
                    summary = summary?.trim()?.takeIf { it.isNotEmpty() },
                    contentMarkdown = contentMarkdown.trim(),
                    keywordsJson = JsonCodec.encodeStringList(kw),
                    parentId = safeParent
                )
            )
            _message.value = "已保存知识点修改"
        }
    }

    fun deleteNodeSubtree(kbId: Long, nodeId: Long) {
        viewModelScope.launch {
            repo.deleteNodeSubtree(kbId, nodeId)
            _message.value = "已删除节点及其子项"
        }
    }

    fun addLink(kbId: Long, fromNodeId: Long, toNodeId: Long, relationLabel: String) {
        viewModelScope.launch {
            repo.addLink(kbId, fromNodeId, toNodeId, relationLabel)
            _message.value = "已添加概念关联"
        }
    }

    fun deleteLink(linkId: Long) {
        viewModelScope.launch { repo.deleteLink(linkId) }
    }

    fun exportMarkdownTo(context: Context, uri: Uri, kb: KnowledgeBase, nodes: List<KnowledgeNode>, links: List<KnowledgeLink>) {
        viewModelScope.launch {
            runCatching {
                val md = KnowledgeRepository.exportMarkdown(kb, nodes, links)
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(md.toByteArray(Charsets.UTF_8))
                    } ?: error("无法写入所选文件")
                }
            }.onSuccess {
                _message.value = "已导出 Markdown 文档"
            }.onFailure {
                _message.value = "导出失败：${it.message?.take(60)}"
            }
        }
    }

    fun exportPdfTo(context: Context, uri: Uri, kb: KnowledgeBase, nodes: List<KnowledgeNode>, links: List<KnowledgeLink>) {
        if (nodes.isEmpty()) {
            _message.value = "当前知识库暂无知识点可导出"
            return
        }
        viewModelScope.launch {
            _message.value = "正在生成知识库大纲 PDF…"
            runCatching {
                withContext(Dispatchers.IO) {
                    com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(context.applicationContext)
                    val bytes = com.examhelper.shua.data.pdf.WrongBookPdfRenderer.renderKnowledgeOutline(
                        kb = kb,
                        nodes = nodes,
                        links = links,
                        sansFont = context.assets.open("pdf/NotoSansSC-Bold.ttf"),
                        serifFont = context.assets.open("pdf/NotoSerifSC-Regular.ttf")
                    )
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(bytes)
                    } ?: error("无法写入 PDF 文件")
                }
            }.onSuccess {
                _message.value = "知识库大纲 PDF 已导出"
            }.onFailure {
                _message.value = "PDF 导出失败：${it.message?.take(60)}"
            }
        }
    }

    fun exportKbkTo(context: Context, uri: Uri, kb: KnowledgeBase) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val bytes = repo.exportKbkBytes(kb.id, KbImageStore(context.applicationContext))
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(bytes)
                        out.flush()
                    } ?: error("无法写入所选文件")
                }
            }.onSuccess {
                _message.value = "已导出知识库 (.kbk)"
            }.onFailure {
                _message.value = "导出失败：${it.message?.take(60)}"
            }
        }
    }

    fun importKbkFrom(
        context: Context,
        uri: Uri,
        fallbackName: String? = null,
        onImported: (Long) -> Unit = {}
    ) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("无法读取所选文件")
                    if (bytes.isEmpty()) error("所选文件为空")
                    repo.importKbkBytes(bytes, KbImageStore(context.applicationContext), fallbackName)
                }
            }.onSuccess { newKbId ->
                _message.value = "已导入知识库"
                onImported(newKbId)
            }.onFailure {
                _message.value = "导入失败：${it.message?.take(60)}"
            }
        }
    }

    suspend fun resolveNodeAssetFiles(context: Context, node: KnowledgeNode): Map<String, File> =
        withContext(Dispatchers.IO) {
            val uuids = KbkArchive.extractAssetUuidsFromMarkdown(node.contentMarkdown)
            if (uuids.isEmpty()) return@withContext emptyMap()
            val srcs = uuids.map { "shua://asset/$it" }.toSet()
            KbImageStore(context.applicationContext).resolveMarkdownImages(srcs)
        }
}
