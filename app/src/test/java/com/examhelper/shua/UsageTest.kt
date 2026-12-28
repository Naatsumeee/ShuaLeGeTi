package com.examhelper.shua

import com.examhelper.shua.data.analytics.*
import kotlin.test.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class UsageTest {
    private val t = java.time.Instant.parse("2026-12-27T15:59:59Z").toEpochMilli()
    private val enabled = UsageState(true, id = "local")
    @Test fun wireContract() {
        val s = enabled.copy(details = true).record(System.currentTimeMillis(),"1.10.0",1232,
            feature = "SEQUENTIAL", study = true, seconds = 83)
        val sample = ImportSample(ImportSample.Mode.PIPELINE,false,2,124,360000,ImportSample.Outcome.DONE,true,true)
        val date=s.days.single().date
        assertEquals(s,s.imported(date,sample))
        val withStats=s.copy(performance=true).imported(date,sample)
        assertEquals(mapOf("PIPELINE:R:2:3:2:DONE:1:1" to 1),withStats.days.single().imports)
        assertEquals(withStats,withStats.imported("2000-01-01",sample))
        val payload = usageBody(withStats.days)
        assertEquals(withStats.days, Json.decodeFromString<Map<String,List<UsageDay>>>(payload)["days"])
        assertFalse(payload.contains("local"))
        println("USAGE_FIXTURE=" + payload)
    }
    @Test fun requiresConsent() {
        for (s in listOf(UsageState(), UsageState(false), enabled.copy(deleting = true)))
            assertEquals(s, s.record(t,"1.10.0",1232, study = true))
    }
    @Test fun midnightAndPrivacy() {
        val a = enabled.record(t,"1.10.0",1232, feature = "wrong", study = true)
        assertNull(a.days.single().features)
        val b = a.record(t+1000,"1.10.0",1232)
        assertEquals(listOf("2026-12-27","2026-12-28"), b.days.map { it.date })
        assertFalse(b.days.last().learned)
        assertEquals("2026-12-28", b.pending(t+7*86400000L).single().date)
        assertTrue(b.pending(t+8*86400000L).isEmpty())
    }
    @Test fun lateAcknowledgementAndRestore() {
        val a = enabled.copy(details = true).record(t,"1.10.0",1232, feature = "wrong")
        val b = a.record(t,"1.10.0",1232, start = true, seconds = 75, feature = "wrong")
            .copy(sent = mapOf("2026-12-27" to 1L))
        val restored = Json.decodeFromString<UsageState>(Json.encodeToString(b))
        assertEquals(2, restored.pending(t).single().sessions)
        assertEquals(setOf("wrong"), restored.days.single().features)
        assertTrue(restored.copy(sent = mapOf("2026-12-27" to 2L)).pending(t).isEmpty())
    }
}