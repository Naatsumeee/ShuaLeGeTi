package com.examhelper.shua.data.ingest

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

/** Workers claim page numbers before allocating bitmaps. A pressure transition never
 * cancels a page already claimed, nor does it leave an idle lane holding a bitmap. */
internal class OcrPageQueue(
    private val pages: List<Int>,
    private val limited: () -> Boolean
) {
    private var next = 0
    private var active = 0

    suspend fun consume(idle: () -> Unit = {}, process: suspend (Int) -> Unit) {
        while (true) {
            currentCoroutineContext().ensureActive()
            val page = synchronized(this) {
                if (next == pages.size) return
                if (limited() && active > 0) null else {
                    active++
                    pages[next++]
                }
            }
            if (page == null) {
                idle()
                delay(200)
                continue
            }
            try {
                process(page)
            } finally {
                synchronized(this) { active-- }
            }
        }
    }
}