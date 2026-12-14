package com.examhelper.shua.data.export

import com.examhelper.shua.data.ingest.TextDecoder
import com.examhelper.shua.data.model.JsonCodec
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * `.kbk` 知识库压缩包：`kb.json` + `assets/<entryPath>`（与 Shualegeti-Next 100% 互通）。
 */
object KbkArchive {
    const val EXTENSION = ".kbk"
    const val KB_JSON = "kb.json"
    const val ASSETS_DIR = "assets/"
    const val SCHEMA_VERSION = 1

    private const val MAX_ENTRY_BYTES = 256 * 1024 * 1024
    private const val ROOT_PREFIX = "kbk/"
    private val ASSET_URI_RE = Regex("""shua://asset/([0-9a-zA-Z_-]+)""")

    @Serializable
    data class KbkFileDto(
        val schemaVersion: Int = SCHEMA_VERSION,
        val exportedAt: Long = System.currentTimeMillis(),
        val base: KbkBaseDto,
        val nodes: List<KbkNodeDto>,
        val links: List<KbkLinkDto>,
        val assets: List<KbkAssetDto> = emptyList(),
        val attachments: List<KbkAttachmentDto> = emptyList()
    )

    @Serializable
    data class KbkBaseDto(
        val uuid: String,
        val name: String,
        val description: String = "",
        val sourceFileName: String? = null,
        val styleKey: String = "EXAM_CRAM",
        val customStylePrompt: String? = null
    )

    @Serializable
    data class KbkNodeDto(
        val uuid: String,
        val parentUuid: String? = null,
        val orderIndex: Int = 0,
        val title: String,
        val summary: String? = null,
        val contentMarkdown: String = "",
        val keywords: List<String> = emptyList(),
        val masteryCorrect: Int = 0,
        val masteryTotal: Int = 0,
        val lastPracticedAt: Long? = null
    )

    @Serializable
    data class KbkLinkDto(
        val fromNodeUuid: String,
        val toNodeUuid: String,
        val relationLabel: String = "相关",
        val weight: Float = 1f
    )

    @Serializable
    data class KbkAssetDto(
        val uuid: String,
        val kind: String,
        val mimeType: String,
        val entryPath: String,
        val sha256: String,
        val metaJson: String? = null
    )

    @Serializable
    data class KbkAttachmentDto(
        val ownerNodeUuid: String,
        val assetUuid: String,
        val role: String = "diagram",
        val sortOrder: Int = 0,
        val caption: String? = null,
        val extraJson: String? = null
    )

    data class ParsedKbk(
        val file: KbkFileDto,
        val assets: Map<String, ByteArray>
    )

    fun isKbkZip(bytes: ByteArray): Boolean =
        bytes.size >= 4 &&
            bytes[0] == 'P'.code.toByte() &&
            bytes[1] == 'K'.code.toByte() &&
            (bytes[2] == 3.toByte() || bytes[2] == 5.toByte() || bytes[2] == 7.toByte())

    fun normalizeAssetEntryPath(entryPath: String): String {
        var path = entryPath.replace('\\', '/').trim()
        if (path.isEmpty()) throw IllegalArgumentException("资产条目路径为空")
        if (path.contains('\u0000')) throw IllegalArgumentException("资产条目路径包含非法字符：$entryPath")
        while (true) {
            path = path.trimStart('/')
            when {
                path.startsWith(ASSETS_DIR, ignoreCase = true) -> path = path.substring(ASSETS_DIR.length)
                path.startsWith(ROOT_PREFIX, ignoreCase = true) -> path = path.substring(ROOT_PREFIX.length)
                else -> break
            }
        }
        val segments = ArrayList<String>()
        for (seg in path.split('/')) {
            when {
                seg.isEmpty() || seg == "." -> continue
                seg == ".." -> throw IllegalArgumentException("资产条目路径非法（禁止 ..）：$entryPath")
                seg.contains(':') -> throw IllegalArgumentException("资产条目路径非法（禁止盘符）：$entryPath")
                else -> segments += seg
            }
        }
        if (segments.isEmpty()) throw IllegalArgumentException("资产条目路径无效：$entryPath")
        return segments.joinToString("/")
    }

    fun build(file: KbkFileDto, assetsByEntryPath: Map<String, ByteArray>): ByteArray {
        val normalizedAssets = linkedMapOf<String, ByteArray>()
        assetsByEntryPath.forEach { (rawPath, data) ->
            if (data.isEmpty()) return@forEach
            val norm = normalizeAssetEntryPath(rawPath)
            normalizedAssets.putIfAbsent(norm, data)
        }
        val normalizedDto = file.copy(
            assets = file.assets.map { a ->
                val norm = a.entryPath.takeIf { it.isNotBlank() }?.let { normalizeAssetEntryPath(it) } ?: ""
                a.copy(entryPath = norm)
            }
        )
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry(KB_JSON))
            zip.write(JsonCodec.json.encodeToString(normalizedDto).toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            normalizedAssets.forEach { (normPath, data) ->
                zip.putNextEntry(ZipEntry("$ASSETS_DIR$normPath"))
                zip.write(data)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    fun read(bytes: ByteArray, fallbackName: String? = null): ParsedKbk {
        if (!isKbkZip(bytes)) {
            throw IllegalArgumentException("所选文件不是有效的 .kbk 知识库包")
        }
        var kbJsonBytes: ByteArray? = null
        val assets = linkedMapOf<String, ByteArray>()
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val rawName = entry.name
                        val clean = rawName.replace('\\', '/').trimStart('/')
                        if (clean.split('/').any { it == ".." || it.contains(':') }) {
                            throw IllegalArgumentException("压缩包存在非法路径：$rawName")
                        }
                        val stripped = if (clean.startsWith(ROOT_PREFIX, ignoreCase = true)) {
                            clean.substring(ROOT_PREFIX.length)
                        } else clean
                        when {
                            stripped.equals(KB_JSON, ignoreCase = true) -> {
                                kbJsonBytes = readEntryLimited(zip, rawName)
                            }
                            stripped.startsWith(ASSETS_DIR, ignoreCase = true) -> {
                                val rel = normalizeAssetEntryPath(stripped)
                                val data = readEntryLimited(zip, rawName)
                                if (data.isNotEmpty()) assets[rel] = data
                            }
                        }
                    }
                    entry = zip.nextEntry
                }
            }
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (e: IOException) {
            throw IllegalArgumentException(".kbk 压缩包读取失败：${e.message}", e)
        }

        val jsonBytes = kbJsonBytes ?: throw IllegalArgumentException(".kbk 知识库包缺少 $KB_JSON")
        val text = TextDecoder.decode(jsonBytes)
        val parsed = try {
            JsonCodec.json.decodeFromString<KbkFileDto>(text)
        } catch (e: SerializationException) {
            throw IllegalArgumentException(".kbk 包内 $KB_JSON 格式无效：${e.message}", e)
        }
        val finalBase = if (parsed.base.name.isBlank() && !fallbackName.isNullOrBlank()) {
            val baseName = fallbackName.substringAfterLast('/').substringAfterLast('\\')
            parsed.base.copy(name = baseName.substringBeforeLast('.').ifBlank { baseName })
        } else parsed.base
        return ParsedKbk(file = parsed.copy(base = finalBase), assets = assets)
    }

    private fun readEntryLimited(zip: ZipInputStream, name: String): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val n = zip.read(buf)
            if (n <= 0) break
            total += n
            if (total > MAX_ENTRY_BYTES) {
                throw IllegalArgumentException("压缩包条目体积超限：$name")
            }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    fun extractAssetUuidsFromMarkdown(md: String): Set<String> {
        if (md.isBlank() || "shua://asset/" !in md) return emptySet()
        val set = LinkedHashSet<String>()
        ASSET_URI_RE.findAll(md).forEach { m ->
            val id = m.groupValues[1].trim()
            if (id.isNotEmpty()) set += id
        }
        return set
    }

    fun rewriteAssetUuidsInMarkdown(md: String, uuidMap: Map<String, String>): String {
        if (md.isBlank() || uuidMap.isEmpty() || "shua://asset/" !in md) return md
        return ASSET_URI_RE.replace(md) { m ->
            val old = m.groupValues[1]
            val next = uuidMap[old] ?: old
            "shua://asset/$next"
        }
    }
}
