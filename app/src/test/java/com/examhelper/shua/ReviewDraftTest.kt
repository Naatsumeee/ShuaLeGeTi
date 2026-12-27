package com.examhelper.shua

import com.examhelper.shua.data.importjob.ReviewDraft
import com.examhelper.shua.data.ocr.*
import org.junit.*
import org.junit.rules.TemporaryFolder
import org.junit.Assert.*

class ReviewDraftTest {
    @get:Rule val tmp = TemporaryFolder()
    @Test fun draftsStayWithExactSourceAndClearOnReset() {
        val draft=ReviewDraft("key", mapOf(1 to "修改"),mapOf(2 to "候选"))
        draft.save(tmp.root)
        assertEquals(draft,ReviewDraft.load(tmp.root,"key"))
        assertNull(ReviewDraft.load(tmp.root,"changed"))
        ReviewDraft("key", emptyMap(),emptyMap()).save(tmp.root)
        assertNull(ReviewDraft.load(tmp.root,"key"))
    }
    @Test fun batchPreservesManualChangesImagesAndBrokenChoices() {
        val draft=ReviewDraft("key",mapOf(1 to "修改"),
            mapOf(1 to "新",2 to "新",3 to "A. 甲 C. 丙",4 to "[[PG:3]]",5 to "可选"))
        assertEquals(mapOf(5 to "可选"),draft.eligible(mapOf(1 to "a",2 to "[[IMG:a]]",3 to "c",4 to "d",5 to "e")))
    }
    @Test fun regionMatchesUnrotatedSource() {
        assertEquals(ReviewRegion(.5f,.75f,1f,1f),ReviewRegion.from(Box(-1,0,100,100),200,400,true))
        assertEquals(ReviewRegion(0f,0f,.5f,.25f),ReviewRegion.from(Box(-1,0,100,100),200,400,false))
        assertNull(ReviewRegion.from(Box(201,0,300,100),200,400,false))
    }
}
