package com.examhelper.shua.data.ocr

/** Quality is fixed per import. Thermal limits and worker counts are managed independently. */
enum class OcrTier(val label: String, val hint: String, val repairLimit: Int, val nativePolicy: Int) {
    FAST("快速", "适合清晰印刷件，可能漏字，请核对关键内容。", 0, 2),
    BALANCED("均衡", "适合普通扫描件，重点复核存疑文字。", 2, 1),
    PRECISE("精准", "默认，适合双栏、小字、公式和复杂题库。", 5, 0);

    // Leave existing balanced/precise jobs intact. Do not mix v1 fast and single-pass pages.
    val profileId: String get() = if (this == FAST) "FAST_V5" else name
    val detectionLongEdge: Int get() = if (this == FAST) 1216 else 1920
    // Completed OCR caches can expire without invalidating in-flight AI receipts.
    fun receiptKey(engine: String) = if (engine == "mlkit") engine else "${engine}_d1_$profileId"
    fun cacheKey(engine: String) = receiptKey(engine) + "_grid2" +
        if (engine == "mlkit") "" else if (this == PRECISE) "_e2" else "_selective1_e2"
    fun retry(severe: Boolean) = this == PRECISE || severe
    fun verify(critical: Boolean) = this != FAST && critical

    companion object {
        fun parse(value: String?) = values().firstOrNull { it.name == value } ?: PRECISE
    }
}
