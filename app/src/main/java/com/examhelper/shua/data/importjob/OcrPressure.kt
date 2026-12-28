package com.examhelper.shua.data.importjob

/** All times are monotonic. Require both a cool-down and headroom before resuming. */
internal class OcrPressure {
    enum class Reason { MEMORY, THERMAL }
    var reason: Reason? = null
        private set
    private var until = 0L
    private var healthySince: Long? = null

    fun update(now: Long, available: Long, threshold: Long, low: Boolean, thermal: Int): Boolean {
        val floor = maxOf(threshold * 2, 500L * 1024 * 1024)
        val trigger = when {
            low || available < floor -> Reason.MEMORY
            thermal >= 3 -> Reason.THERMAL
            else -> null
        }
        when {
            trigger != null -> {
                reason = trigger
                until = now + 30_000L
                healthySince = null
            }
            reason == null -> return false
            available < floor + floor / 5 || thermal >= 2 -> healthySince = null
            else -> {
                val since = healthySince ?: now.also { healthySince = it }
                if (now >= until && now - since >= 5_000L) reason = null
            }
        }
        return reason != null
    }
}