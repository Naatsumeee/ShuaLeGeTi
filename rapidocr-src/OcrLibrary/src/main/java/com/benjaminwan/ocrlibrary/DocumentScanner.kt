package com.benjaminwan.ocrlibrary

import android.graphics.Bitmap

/**
 * 离线文档扫描前置处理（基于内置 OpenCV）：
 * - 四角边界自动检测（[detectQuad]）
 * - 透视纠偏 + 旋转 + 扫描滤镜增强（[processPage]）
 */
object DocumentScanner {
    const val MODE_ORIGINAL = 0
    const val MODE_COLOR_WHITEBOARD = 1
    const val MODE_BW_SCAN = 2

    init {
        System.loadLibrary("RapidOcr")
    }

    /** 检测文档四角，返回归一化 [0..1] 的 8 元数组 [TL.x, TL.y, TR.x, TR.y, BR.x, BR.y, BL.x, BL.y]；未检测到返回 null */
    fun detectQuad(bitmap: Bitmap): FloatArray? = runCatching {
        nativeDetectQuad(bitmap)?.takeIf { it.size == 8 }
    }.getOrNull()

    /** 对原图执行旋转、透视纠偏（可选）与扫描增强，输出到 [dstBitmap]。 */
    fun processPage(
        srcBitmap: Bitmap,
        dstBitmap: Bitmap,
        corners: FloatArray?,
        mode: Int,
        rotationDeg: Int,
        tilt: Float = 0f
    ): Boolean = nativeProcessPage(srcBitmap, dstBitmap, corners, mode, rotationDeg, tilt)

    private external fun nativeDetectQuad(bitmap: Bitmap): FloatArray?
    private external fun nativeProcessPage(
        srcBitmap: Bitmap,
        dstBitmap: Bitmap,
        corners: FloatArray?,
        mode: Int,
        rotationDeg: Int,
        tilt: Float
    ): Boolean
}
