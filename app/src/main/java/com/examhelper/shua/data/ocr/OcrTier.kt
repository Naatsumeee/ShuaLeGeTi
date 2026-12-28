package com.examhelper.shua.data.ocr

/** Quality is fixed per import. Thermal limits and worker counts are managed independently. */
enum class OcrTier(val label: String, val hint: String, val repairLimit: Int, val nativePolicy: Int) {
    FAST("快速", "较低分辨率检测、原图识字，少量高风险行复读。小字和符号可能漏识，请核对题号、数字、单位、否定词和答案。", 0, 2),
    BALANCED("均衡", "优先复核低可信行和关键差异，减少常规复读。", 2, 1),
    PRECISE("精准", "默认沿用完整复核，适合复杂排版、小字和公式。", 5, 0);

    // Leave existing balanced/precise jobs intact. Do not mix v1 fast and single-pass pages.
    val profileId: String get() = if (this == FAST) "FAST_V5" else name
    val detectionLongEdge: Int get() = if (this == FAST) 1216 else 1920
    fun cacheKey(engine: String) = if (engine == "mlkit") engine else "${engine}_d1_$profileId"
    fun retry(severe: Boolean) = this == PRECISE || severe
    fun verify(critical: Boolean) = this != FAST && critical

    companion object {
        fun parse(value: String?) = values().firstOrNull { it.name == value } ?: PRECISE
    }
}
