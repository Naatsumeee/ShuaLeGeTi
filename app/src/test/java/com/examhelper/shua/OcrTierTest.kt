package com.examhelper.shua

import com.examhelper.shua.data.importjob.ReviewStore
import com.examhelper.shua.data.importjob.ImportCheckpoint
import com.examhelper.shua.data.ocr.OcrBlock
import com.examhelper.shua.data.ocr.OcrTier
import com.examhelper.shua.data.ocr.PageRules
import com.examhelper.shua.data.storage.AppStorage
import com.examhelper.shua.data.storage.OcrCache
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

@RunWith(RobolectricTestRunner::class)
class OcrTierTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun missingAndUnknownSettingPreserveExistingQuality() {
        assertEquals(OcrTier.PRECISE, OcrTier.parse(null))
        assertEquals(OcrTier.PRECISE, OcrTier.parse(""))
        assertEquals(OcrTier.PRECISE, OcrTier.parse("unknown"))
        OcrTier.values().forEach { assertEquals(it, OcrTier.parse(it.name)) }
    }

    @Test fun balancedSkipsIneligibleChecksWithoutClearingWarnings() {
        val short = OcrBlock("2.A", com.examhelper.shua.data.ocr.Box(0,0,50,16), critical=true, disputed=true)
        val page = com.examhelper.shua.data.ocr.OcrPageResult(short.text, listOf(short), 200, 300)
        assertFalse(PageRules.shouldVerify(OcrTier.BALANCED, page))
        assertTrue(PageRules.requiresReview(PageRules.conflict(page.blocks)))
        assertTrue(PageRules.shouldVerify(OcrTier.PRECISE, page))
        val eligible = page.copy(blocks=listOf(short.copy(text="剂量 20 mg")))
        assertTrue(PageRules.shouldVerify(OcrTier.BALANCED, eligible))
        assertFalse(PageRules.shouldVerify(OcrTier.FAST, eligible))
        assertEquals("rapidocr_d1_FAST_V5", OcrTier.FAST.receiptKey("rapidocr"))
        assertNotEquals("rapidocr_d1_PRECISE_grid2_d3", OcrTier.PRECISE.cacheKey("rapidocr"))
        assertNotEquals("rapidocr_d1_FAST_V5_grid2_selective1_d3", OcrTier.FAST.cacheKey("rapidocr"))
        assertNotEquals("rapidocr_d1_FAST_V5_grid2_selective1", OcrTier.FAST.cacheKey("rapidocr"))
        assertNotEquals("rapidocr_d1_PRECISE_grid2", OcrTier.PRECISE.cacheKey("rapidocr"))
        assertNotEquals("rapidocr_d1_FAST_V5_grid2", OcrTier.FAST.cacheKey("rapidocr"))
    }

    @Test fun recoveryAndVerificationBudgetsFollowSelectedTier() {
        assertEquals(listOf(0, 2, 5), listOf(OcrTier.FAST, OcrTier.BALANCED, OcrTier.PRECISE).map { it.repairLimit })
        assertFalse(OcrTier.FAST.verify(false))
        assertFalse(OcrTier.FAST.verify(true))
        for (tier in listOf(OcrTier.BALANCED, OcrTier.PRECISE)) {
            assertFalse(tier.verify(false))
            assertTrue(tier.verify(true))
        }
        for (tier in listOf(OcrTier.FAST, OcrTier.BALANCED)) {
            assertFalse(tier.retry(false))
            assertTrue(tier.retry(true))
        }
        assertTrue(OcrTier.PRECISE.retry(false))
        assertTrue(OcrTier.PRECISE.retry(true))
    }

    @Test fun cacheReadWriteIsolatedAcrossRapidTiersAndLegacy() {
        val ctx = RuntimeEnvironment.getApplication()
        val fingerprint = OcrCache.fingerprint("ocr-tier-cache-test".toByteArray())
        val engines = OcrTier.values().map { it.cacheKey("rapidocr") }
        assertEquals(3, engines.toSet().size)
        assertEquals("FAST_V5", OcrTier.FAST.profileId)
        assertEquals(1216, OcrTier.FAST.detectionLongEdge)
        assertEquals(1920, OcrTier.BALANCED.detectionLongEdge)
        assertEquals(1920, OcrTier.PRECISE.detectionLongEdge)
        assertFalse(OcrTier.FAST.cacheKey("rapidocr") == "rapidocr_d1_FAST_V2")
        assertFalse(OcrTier.FAST.cacheKey("rapidocr") == "rapidocr_d1_FAST_V3")
        assertFalse(OcrTier.FAST.cacheKey("rapidocr") == "rapidocr_d1_FAST_V4")
        assertFalse("旧缓存不能被新档位误用", "rapidocr" in engines)
        OcrCache.write(ctx, fingerprint, "rapidocr", "旧缓存")
        engines.forEach { assertNull(OcrCache.find(ctx, fingerprint, it)) }
        engines.forEachIndexed { i, key -> OcrCache.write(ctx, fingerprint, key, "档位 $i") }
        engines.forEachIndexed { i, key -> assertEquals("档位 $i", OcrCache.read(ctx, fingerprint, key)) }
        assertEquals("旧缓存", OcrCache.read(ctx, fingerprint, "rapidocr"))
        OcrTier.values().forEach { assertEquals("mlkit_grid2", it.cacheKey("mlkit")) }
    }

    @Test fun resumeUsesStoredTierAndOldJobsStayPrecise() {
        val dir = tmp.newFolder("job")
        assertEquals(OcrTier.PRECISE, ReviewStore.readTier(dir))
        val marker = File(dir, "ocr-tier")
        for (tier in OcrTier.values()) {
            marker.writeText(tier.name)
            assertEquals(tier, ReviewStore.readTier(dir))
            assertEquals(tier, ReviewStore.readTier(File(dir.absolutePath)))
        }
        marker.writeText("invalid")
        assertEquals(OcrTier.PRECISE, ReviewStore.readTier(dir))
        marker.writeText("")
        assertEquals(OcrTier.PRECISE, ReviewStore.readTier(dir))
    }

    @Test fun initializedJobsKeepTheirTierAcrossRecreationAndSettingsChanges() {
        val ctx = RuntimeEnvironment.getApplication()
        val id = "tier-test-" + System.nanoTime()
        try {
            ReviewStore(ctx, id).initializeOptions(0, OcrTier.FAST)
            val resumed = ReviewStore(ctx, id)
            assertEquals(OcrTier.FAST, resumed.tier)
            resumed.initializeOptions(0, OcrTier.PRECISE)
            assertEquals(OcrTier.FAST, ReviewStore(ctx, id).tier)
        } finally {
            AppStorage.deleteImportArtifacts(ctx, id)
        }
    }

    @Test fun oldJobKeepsItsLegacyTierWhenReinitialized() {
        val ctx = RuntimeEnvironment.getApplication()
        val id = "tier-legacy-" + System.nanoTime()
        try {
            val old = ReviewStore(ctx, id)
            old.options.writeText("0")
            old.initializeOptions(0, OcrTier.FAST)
            assertEquals(OcrTier.PRECISE, ReviewStore(ctx, id).tier)
        } finally {
            AppStorage.deleteImportArtifacts(ctx, id)
        }
    }

    @Test fun checkpointIsOnlyRestoredByTheSameTier() {
        val raw = tmp.newFile("checkpoint-raw")
        val progress = tmp.newFile("checkpoint-progress")
        val checkpoint = ImportCheckpoint(raw, progress, OcrTier.FAST)
        val committed = "[[PG:3]]\n原文\n"
        checkpoint.commit(3, committed)
        raw.appendText("[[PG:4]]\n未提交的数据")
        val before = raw.readBytes()
        val beforeProgress = progress.readBytes()
        // Older experimental fast profiles must not be mixed with the new profile.
        for (old in listOf("FAST_V2", "FAST_V3", "FAST_V4")) {
            progress.writeBytes(beforeProgress)
            progress.writeText(progress.readText().replace(OcrTier.FAST.profileId, old))
            val oldProgress = progress.readBytes()
            try {
                ImportCheckpoint(raw, progress, OcrTier.FAST).restore(3)
                fail("旧快速档配置不应读取断点")
            } catch (_: IllegalStateException) {
                assertArrayEquals(before, raw.readBytes())
                assertArrayEquals(oldProgress, progress.readBytes())
            }
        }
        progress.writeBytes(beforeProgress)
        for (other in listOf(OcrTier.BALANCED, OcrTier.PRECISE)) {
            try {
                ImportCheckpoint(raw, progress, other).restore(3)
                fail("不同档位不应读取断点")
            } catch (_: IllegalStateException) {
                assertArrayEquals(before, raw.readBytes())
                assertArrayEquals(beforeProgress, progress.readBytes())
            }
        }
        assertEquals(4 to committed, ImportCheckpoint(raw, progress, OcrTier.FAST).restore(3))
        assertEquals(committed, raw.readText())
    }

    @Test fun legacyCheckpointRemainsUsableOnlyInPreciseTier() {
        val raw = tmp.newFile("legacy-raw")
        val progress = tmp.newFile("legacy-progress")
        val committed = "[[PG:2]]\n旧任务\n"
        raw.writeText(committed + "[[PG:3]]\n中断")
        progress.writeText("2:${committed.toByteArray().size}")
        val before = raw.readBytes()
        val beforeProgress = progress.readBytes()
        for (other in listOf(OcrTier.FAST, OcrTier.BALANCED)) {
            try {
                ImportCheckpoint(raw, progress, other).restore(2)
                fail("旧版断点只允许精准档恢复")
            } catch (_: IllegalStateException) {
                assertArrayEquals(before, raw.readBytes())
                assertArrayEquals(beforeProgress, progress.readBytes())
            }
        }
        assertEquals(3 to committed, ImportCheckpoint(raw, progress).restore(2))
        assertEquals(committed, raw.readText())
    }

    @Test fun severeAndSensitiveWarningsKeepTheirExistingGateBehavior() {
        val critical = OcrBlock("剂量 3.5 毫克", null, disputed = true, critical = true)
        val criticalNote = PageRules.conflict(listOf(critical))
        assertTrue(criticalNote.startsWith("!"))
        assertFalse(PageRules.pauseDispatch(criticalNote))
        val severeNote = PageRules.conflict(List(3) { critical })
        assertTrue(severeNote.startsWith("!"))
        assertTrue(PageRules.pauseDispatch(severeNote))
        assertTrue(PageRules.pauseDispatch("$criticalNote · !正文区域几乎未识别出文字"))
    }
}
