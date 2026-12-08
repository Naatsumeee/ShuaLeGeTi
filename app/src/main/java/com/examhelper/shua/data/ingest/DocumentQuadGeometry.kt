package com.examhelper.shua.data.ingest

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 扫描件四角坐标（归一化 [0f..1f]，顺序 TL, TR, BR, BL）的纯几何计算。
 */
object DocumentQuadGeometry {

    val FULL_QUAD: FloatArray = floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)

    fun clamp(quad: FloatArray): FloatArray {
        if (quad.size != 8) return FULL_QUAD.copyOf()
        return FloatArray(8) { i -> quad[i].coerceIn(0f, 1f) }
    }

    /** 将归一化四角坐标顺时针旋转 90° 并重新按 TL/TR/BR/BL 排序 */
    fun rotate90Cw(quad: FloatArray): FloatArray {
        if (quad.size != 8) return FULL_QUAD.copyOf()
        val rotated = FloatArray(8)
        for (i in 0 until 4) {
            val x = quad[i * 2]
            val y = quad[i * 2 + 1]
            rotated[i * 2] = 1f - y
            rotated[i * 2 + 1] = x
        }
        return orderAndClamp(rotated)
    }

    /** 将任意顺序的 4 点按 TL, TR, BR, BL 排序并夹紧到 [0, 1]。 */
    fun orderAndClamp(quad: FloatArray): FloatArray {
        if (quad.size != 8) return FULL_QUAD.copyOf()
        val pts = (0 until 4).map { i ->
            quad[i * 2].coerceIn(0f, 1f) to quad[i * 2 + 1].coerceIn(0f, 1f)
        }
        val tl = pts.minBy { it.first + it.second }
        val br = pts.maxBy { it.first + it.second }
        val tr = pts.minBy { it.second - it.first }
        val bl = pts.maxBy { it.second - it.first }
        return floatArrayOf(tl.first, tl.second, tr.first, tr.second, br.first, br.second, bl.first, bl.second)
    }

    fun isNearFullFrame(quad: FloatArray?): Boolean {
        if (quad == null || quad.size != 8) return true
        val eps = 0.015f
        return kotlin.math.abs(quad[0] - 0f) < eps &&
            kotlin.math.abs(quad[1] - 0f) < eps &&
            kotlin.math.abs(quad[2] - 1f) < eps &&
            kotlin.math.abs(quad[3] - 0f) < eps &&
            kotlin.math.abs(quad[4] - 1f) < eps &&
            kotlin.math.abs(quad[5] - 1f) < eps &&
            kotlin.math.abs(quad[6] - 0f) < eps &&
            kotlin.math.abs(quad[7] - 1f) < eps
    }

    /**
     * 计算透视变换 + 旋转后的目标尺寸，长边限制在 [maxSide] 内。
     */
    fun targetSize(
        srcWidth: Int,
        srcHeight: Int,
        rotationDeg: Int,
        quad: FloatArray?,
        maxSide: Int = 2200
    ): Pair<Int, Int> {
        val rot = ((rotationDeg % 360) + 360) % 360
        val rotW = if (rot == 90 || rot == 270) srcHeight else srcWidth
        val rotH = if (rot == 90 || rot == 270) srcWidth else srcHeight
        val wBase = rotW.coerceAtLeast(1)
        val hBase = rotH.coerceAtLeast(1)

        val (rawW, rawH) = if (quad == null || quad.size != 8 || isNearFullFrame(quad)) {
            wBase.toDouble() to hBase.toDouble()
        } else {
            val tlX = quad[0] * wBase
            val tlY = quad[1] * hBase
            val trX = quad[2] * wBase
            val trY = quad[3] * hBase
            val brX = quad[4] * wBase
            val brY = quad[5] * hBase
            val blX = quad[6] * wBase
            val blY = quad[7] * hBase
            val topW = hypot((trX - tlX).toDouble(), (trY - tlY).toDouble())
            val bottomW = hypot((brX - blX).toDouble(), (brY - blY).toDouble())
            val leftH = hypot((blX - tlX).toDouble(), (blY - tlY).toDouble())
            val rightH = hypot((brX - trX).toDouble(), (brY - trY).toDouble())
            max(topW, bottomW).coerceAtLeast(16.0) to max(leftH, rightH).coerceAtLeast(16.0)
        }

        val longest = max(rawW, rawH)
        val scale = if (longest > maxSide) maxSide / longest else 1.0
        return (rawW * scale).roundToInt().coerceAtLeast(16) to
            (rawH * scale).roundToInt().coerceAtLeast(16)
    }

    /**
     * 计算 BitmapFactory.Options.inSampleSize（2 的幂次）：
     * 保证下采样后的长边尽量接近且不低于 [targetMaxSide]（除非原图本身小于它）。
     */
    fun computeInSampleSize(rawWidth: Int, rawHeight: Int, targetMaxSide: Int): Int {
        val rawMax = maxOf(rawWidth, rawHeight).coerceAtLeast(1)
        val target = targetMaxSide.coerceAtLeast(1)
        var sample = 1
        while (rawMax / (sample * 2) >= target) {
            sample *= 2
        }
        return sample
    }

    /** 计算导出 PDF 单页的点阵尺寸（pt）：竖版固定 595pt 宽，横版固定 842pt 宽，等比缩放高度。 */
    fun pdfPageSizePt(bitmapWidth: Int, bitmapHeight: Int): Pair<Int, Int> {
        val w = bitmapWidth.coerceAtLeast(1)
        val h = bitmapHeight.coerceAtLeast(1)
        val pageW = if (w > h) 842 else 595
        val pageH = (pageW.toDouble() * h / w).roundToInt().coerceIn(200, 1400)
        return pageW to pageH
    }
}
