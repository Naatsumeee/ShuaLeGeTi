package com.examhelper.shua

import com.examhelper.shua.data.export.KbkArchive
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * `.kbk` 知识库包打包 / 读取的纯 JVM 单元测试（不依赖 Room / Robolectric）。
 */
class KbkArchiveTest {

    private val svgMeta = """{"kind":"svg","width":1280,"height":720,"theme":"dark","stroke":2.5}"""
    private val htmlMeta = """{"kind":"html","version":1,"scenarios":[{"id":"s1","label":"初始态"}]}"""

    private val imgUuid = "0193a1b2-c3d4-7e5f-8a9b-0c1d2e3f4a5b"
    private val svgUuid = "0193a1b2-c3d4-7e5f-8a9b-111111111111"
    private val htmlUuid = "0193a1b2-c3d4-7e5f-8a9b-222222222222"
    private val nodeUuid = "0193a1b2-c3d4-7e5f-8a9b-333333333333"
    private val childUuid = "0193a1b2-c3d4-7e5f-8a9b-444444444444"

    private val imgBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3, 4)
    private val svgBytes = "<svg xmlns=\"http://www.w3.org/2000/svg\"><circle r=\"9\"/></svg>".toByteArray()
    private val htmlBytes = "<html><body>原理图</body></html>".toByteArray()

    private fun sampleFile() = KbkArchive.KbkFileDto(
        schemaVersion = KbkArchive.SCHEMA_VERSION,
        exportedAt = 1_700_000_000_000L,
        base = KbkArchive.KbkBaseDto(
            uuid = "0193a1b2-c3d4-7e5f-8a9b-555555555555",
            name = "中药学·第一章",
            description = "考试冲刺",
            sourceFileName = "第一章.pdf",
            styleKey = "EXAM_CRAM",
            customStylePrompt = "简洁提纲"
        ),
        nodes = listOf(
            KbkArchive.KbkNodeDto(
                uuid = nodeUuid,
                orderIndex = 0,
                title = "四气五味",
                summary = "寒热温凉",
                contentMarkdown = "见图 ![img](shua://asset/$imgUuid) 与 " +
                    "![svg](shua://asset/$svgUuid) 以及 ![html](shua://asset/$htmlUuid)",
                keywords = listOf("四气", "五味"),
                masteryCorrect = 3,
                masteryTotal = 5,
                lastPracticedAt = 1_699_999_000_000L
            ),
            KbkArchive.KbkNodeDto(
                uuid = childUuid,
                parentUuid = nodeUuid,
                orderIndex = 1,
                title = "归经",
                keywords = listOf("归经")
            )
        ),
        links = listOf(
            KbkArchive.KbkLinkDto(fromNodeUuid = nodeUuid, toNodeUuid = childUuid, weight = 0.75f)
        ),
        assets = listOf(
            KbkArchive.KbkAssetDto(
                uuid = imgUuid,
                kind = "PHOTO",
                mimeType = "image/png",
                entryPath = "images/$imgUuid.png",
                sha256 = "aa"
            ),
            KbkArchive.KbkAssetDto(
                uuid = svgUuid,
                kind = "DIAGRAM",
                mimeType = "image/svg+xml",
                entryPath = "diagrams/$svgUuid.svg",
                sha256 = "bb",
                metaJson = svgMeta
            ),
            KbkArchive.KbkAssetDto(
                uuid = htmlUuid,
                kind = "DIAGRAM",
                mimeType = "text/html",
                entryPath = "diagrams/$htmlUuid.html",
                sha256 = "cc",
                metaJson = htmlMeta
            )
        ),
        attachments = listOf(
            KbkArchive.KbkAttachmentDto(ownerNodeUuid = nodeUuid, assetUuid = svgUuid, role = "diagram"),
            KbkArchive.KbkAttachmentDto(
                ownerNodeUuid = nodeUuid,
                assetUuid = htmlUuid,
                role = "simulation",
                sortOrder = 2,
                caption = "药性变化",
                extraJson = """{"loop":true}"""
            )
        )
    )

    private fun sampleAssetsByEntryPath(): Map<String, ByteArray> = linkedMapOf(
        "images/$imgUuid.png" to imgBytes,
        "diagrams/$svgUuid.svg" to svgBytes,
        "diagrams/$htmlUuid.html" to htmlBytes
    )

    private fun entriesOf(zipBytes: ByteArray): Map<String, ByteArray> {
        val out = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zip ->
            var e = zip.nextEntry
            while (e != null) {
                if (!e.isDirectory) out[e.name] = zip.readBytes()
                e = zip.nextEntry
            }
        }
        return out
    }

    private fun zipOf(entries: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, data) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private val kbJson = """{"base":{"uuid":"b1","name":"空包"},"nodes":[],"links":[]}"""

    @Test
    fun buildAndReadRoundTrip() {
        val file = sampleFile()
        val bytes = KbkArchive.build(file, sampleAssetsByEntryPath())

        assertTrue(KbkArchive.isKbkZip(bytes))
        val parsed = KbkArchive.read(bytes)
        assertEquals(file.copy(assets = file.assets), parsed.file)
        assertEquals(setOf("images/$imgUuid.png", "diagrams/$svgUuid.svg", "diagrams/$htmlUuid.html"), parsed.assets.keys)
        assertContentEquals(imgBytes, parsed.assets.getValue("images/$imgUuid.png"))
        assertContentEquals(svgBytes, parsed.assets.getValue("diagrams/$svgUuid.svg"))
        assertContentEquals(htmlBytes, parsed.assets.getValue("diagrams/$htmlUuid.html"))

        val node = parsed.file.nodes.first { it.uuid == nodeUuid }
        assertEquals(listOf("四气", "五味"), node.keywords)
        assertEquals(3, node.masteryCorrect)
        assertEquals(1_699_999_000_000L, node.lastPracticedAt)
        assertEquals(nodeUuid, parsed.file.nodes.last().parentUuid)
        assertEquals("相关", parsed.file.links.single().relationLabel)
        assertEquals(0.75f, parsed.file.links.single().weight)
        assertEquals(KbkArchive.SCHEMA_VERSION, parsed.file.schemaVersion)
    }

    @Test
    fun buildWritesExpectedZipEntries() {
        val entries = entriesOf(KbkArchive.build(sampleFile(), sampleAssetsByEntryPath()))
        assertEquals(
            setOf(
                KbkArchive.KB_JSON,
                "assets/images/$imgUuid.png",
                "assets/diagrams/$svgUuid.svg",
                "assets/diagrams/$htmlUuid.html"
            ),
            entries.keys
        )
        assertContentEquals(svgBytes, entries.getValue("assets/diagrams/$svgUuid.svg"))
    }

    @Test
    fun svgAndHtmlMetaJsonPreserved() {
        val parsed = KbkArchive.read(KbkArchive.build(sampleFile(), sampleAssetsByEntryPath()))
        val byUuid = parsed.file.assets.associateBy { it.uuid }
        assertEquals(svgMeta, byUuid.getValue(svgUuid).metaJson)
        assertEquals(htmlMeta, byUuid.getValue(htmlUuid).metaJson)
        assertNull(byUuid.getValue(imgUuid).metaJson)
        assertEquals("image/svg+xml", byUuid.getValue(svgUuid).mimeType)
        assertEquals("text/html", byUuid.getValue(htmlUuid).mimeType)
        val sim = parsed.file.attachments.single { it.assetUuid == htmlUuid }
        assertEquals("simulation", sim.role)
        assertEquals("药性变化", sim.caption)
        assertEquals("""{"loop":true}""", sim.extraJson)
    }

    @Test
    fun entryPathsAreNormalizedAgainstTraversal() {
        val file = sampleFile()
        val bytes = KbkArchive.build(
            file,
            mapOf(
                "assets/images/$imgUuid.png" to imgBytes,
                "/diagrams//" + svgUuid + ".svg" to svgBytes,
                "diagrams\\" + htmlUuid + ".html" to htmlBytes
            )
        )
        val entries = entriesOf(bytes)
        assertTrue("assets/images/$imgUuid.png" in entries)
        assertTrue("assets/diagrams/$svgUuid.svg" in entries)
        assertTrue("assets/diagrams/$htmlUuid.html" in entries)
        assertTrue(entries.keys.none { it.contains("..") })

        val parsed = KbkArchive.read(bytes)
        assertContentEquals(svgBytes, parsed.assets.getValue("diagrams/$svgUuid.svg"))

        assertFailsWith<IllegalArgumentException> {
            KbkArchive.build(file, mapOf("../escape.png" to imgBytes))
        }
        assertFailsWith<IllegalArgumentException> {
            KbkArchive.normalizeAssetEntryPath("apps/../etc/passwd")
        }
        assertEquals("images/a.png", KbkArchive.normalizeAssetEntryPath("assets/./images/a.png"))
    }

    @Test
    fun emptyAssetBytesAreSkipped() {
        val bytes = KbkArchive.build(sampleFile(), mapOf("empty.png" to ByteArray(0)))
        assertFalse("assets/empty.png" in entriesOf(bytes))
    }

    @Test
    fun readRejectsNonZip() {
        assertFalse(KbkArchive.isKbkZip("不是压缩包".toByteArray()))
        assertFailsWith<IllegalArgumentException> {
            KbkArchive.read("不是压缩包".toByteArray())
        }
        assertFailsWith<IllegalArgumentException> {
            KbkArchive.read(ByteArray(0))
        }
    }

    @Test
    fun readRejectsMissingKbJson() {
        val bytes = zipOf(mapOf("assets/$imgUuid.png" to imgBytes))
        assertTrue(KbkArchive.isKbkZip(bytes))
        val error = assertFailsWith<IllegalArgumentException> { KbkArchive.read(bytes) }
        assertTrue(error.message.orEmpty().contains(KbkArchive.KB_JSON))
    }

    @Test
    fun readRejectsUnsafeEntryNames() {
        val bytes = zipOf(
            mapOf(
                KbkArchive.KB_JSON to kbJson.toByteArray(),
                "assets/../../evil.png" to imgBytes
            )
        )
        assertFailsWith<IllegalArgumentException> { KbkArchive.read(bytes) }
    }

    @Test
    fun readIgnoresForeignEntriesAndAcceptsRootPrefix() {
        val bytes = zipOf(
            mapOf(
                "kbk/${KbkArchive.KB_JSON}" to kbJson.toByteArray(),
                "kbk/assets/$imgUuid.png" to imgBytes,
                "__MACOSX/._kb.json" to byteArrayOf(0, 1, 2)
            )
        )
        val parsed = KbkArchive.read(bytes, fallbackName = "从文件导入.kbk")
        assertEquals("空包", parsed.file.base.name)
        assertEquals(setOf("$imgUuid.png"), parsed.assets.keys)
    }

    @Test
    fun readUsesFallbackNameWhenBaseNameBlank() {
        val blankNameJson = """{"base":{"uuid":"b1","name":""},"nodes":[],"links":[]}"""
        val bytes = zipOf(mapOf(KbkArchive.KB_JSON to blankNameJson.toByteArray()))
        val parsed = KbkArchive.read(bytes, fallbackName = "C:\\Users\\me\\下载\\药理学.kbk")
        assertEquals("药理学", parsed.file.base.name)
        assertTrue(parsed.assets.isEmpty())
    }

    @Test
    fun readRejectsMalformedKbJson() {
        val bytes = zipOf(mapOf(KbkArchive.KB_JSON to """{"base":{}}""".toByteArray()))
        assertFailsWith<IllegalArgumentException> { KbkArchive.read(bytes) }
    }

    @Test
    fun extractAssetUuidsFromMarkdown() {
        val md = """
            首段 ![a](shua://asset/$imgUuid)
            重复引用 shua://asset/$imgUuid
            大写 $(shua://asset/AB12CD34-EF56)
            非法片段 shua://asset/ 与 shua://assetx/$svgUuid
            结尾 ![b](shua://asset/$svgUuid)
        """.trimIndent()
        assertEquals(
            setOf(imgUuid, "AB12CD34-EF56", svgUuid),
            KbkArchive.extractAssetUuidsFromMarkdown(md)
        )
        assertTrue(KbkArchive.extractAssetUuidsFromMarkdown("无引用").isEmpty())
        assertTrue(KbkArchive.extractAssetUuidsFromMarkdown("").isEmpty())
    }

    @Test
    fun extractKeepsFirstAppearanceOrder() {
        val md = "shua://asset/$svgUuid shua://asset/$imgUuid shua://asset/$htmlUuid"
        assertEquals(listOf(svgUuid, imgUuid, htmlUuid), KbkArchive.extractAssetUuidsFromMarkdown(md).toList())
    }

    @Test
    fun rewriteAssetUuidsInMarkdown() {
        val newImg = "11111111-2222-3333-4444-555555555555"
        val md = "a shua://asset/$imgUuid b shua://asset/$svgUuid c shua://asset/$htmlUuid"
        val rewritten = KbkArchive.rewriteAssetUuidsInMarkdown(md, mapOf(imgUuid to newImg))
        assertEquals("a shua://asset/$newImg b shua://asset/$svgUuid c shua://asset/$htmlUuid", rewritten)
        assertEquals(
            setOf(newImg, svgUuid, htmlUuid),
            KbkArchive.extractAssetUuidsFromMarkdown(rewritten)
        )
        assertEquals(md, KbkArchive.rewriteAssetUuidsInMarkdown(md, emptyMap()))
        assertEquals("无引用", KbkArchive.rewriteAssetUuidsInMarkdown("无引用", mapOf(imgUuid to newImg)))
    }
}
