package com.examhelper.shua.data.storage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/**
 * 题目配图本地存储：
 * - 数据库与 JSON 只保存单段裸文件名（如 `qimg_a1b2c3d4_1.jpg`），不存绝对路径；
 * - 正式题库图片落在 `filesDir/question_images`，不会被系统清理缓存误删；
 * - 导入过程中的临时裁切/解压图先落在 `cacheDir/import/qimgs_<jobId>`，确认导入后晋升到永久目录。
 */
object QuestionImageStore {
    private val SAFE_NAME_RE = Regex("^[A-Za-z0-9._-]+$")
    private val RASTER_EXTS = setOf("png", "jpg", "jpeg", "webp", "bmp", "gif")
    private const val MIN_IMAGE_BYTES = 512
    private const val MAX_USER_IMAGE_LONG_SIDE = 2048
    private val seq = AtomicInteger(0)

    fun isValidFileName(name: String): Boolean {
        if (name.isBlank() || name.length > 120) return false
        if (name.contains("..") || name.contains('/') || name.contains('\\')) return false
        return SAFE_NAME_RE.matches(name)
    }

    fun resolveFile(
        context: Context,
        fileName: String,
        extraDirs: List<File> = emptyList()
    ): File? {
        if (!isValidFileName(fileName)) return null
        val permanent = File(AppStorage.questionImagesDir(context), fileName)
        if (permanent.isFile) return permanent
        for (dir in extraDirs) {
            val f = File(dir, fileName)
            if (f.isFile) return f
        }
        return null
    }

    fun newFileName(ext: String = "jpg"): String {
        val cleanExt = ext.lowercase().trimStart('.').takeIf { it in RASTER_EXTS } ?: "jpg"
        val uid = UUID.randomUUID().toString().replace("-", "").take(8)
        val n = seq.incrementAndGet()
        return "qimg_${uid}_$n.$cleanExt"
    }

    fun saveBitmap(bitmap: Bitmap, dir: File, quality: Int = 88): String {
        if (!dir.exists()) dir.mkdirs()
        val name = newFileName("jpg")
        val target = File(dir, name)
        FileOutputStream(target).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(50, 100), out)
        }
        return name
    }

    fun saveBytes(
        bytes: ByteArray,
        ext: String,
        dir: File,
        preferredName: String? = null
    ): String? {
        val cleanExt = ext.lowercase().trimStart('.')
        if (cleanExt !in RASTER_EXTS) return null
        if (bytes.size < MIN_IMAGE_BYTES) return null
        if (!dir.exists()) dir.mkdirs()
        val name = if (preferredName != null && isValidFileName(preferredName)) {
            preferredName
        } else {
            newFileName(cleanExt)
        }
        File(dir, name).writeBytes(bytes)
        return name
    }

    fun copyFromUri(context: Context, uri: Uri): String {
        val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalArgumentException("无法读取所选图片")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw IllegalArgumentException("所选文件不是有效图片")
        }
        val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
        val dir = AppStorage.questionImagesDir(context)
        if (maxSide <= MAX_USER_IMAGE_LONG_SIDE && rawBytes.size <= 2 * 1024 * 1024) {
            val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
            val ext = when {
                "png" in mime -> "png"
                "webp" in mime -> "webp"
                else -> "jpg"
            }
            return saveBytes(rawBytes, ext, dir) ?: throw IllegalArgumentException("图片太小或已损坏")
        }
        val sample = computeSampleSize(bounds.outWidth, bounds.outHeight, MAX_USER_IMAGE_LONG_SIDE)
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts)
            ?: throw IllegalArgumentException("无法解码图片")
        try {
            val scaled = scaleDownIfNeeded(decoded, MAX_USER_IMAGE_LONG_SIDE)
            try {
                return saveBitmap(scaled, dir, quality = 88)
            } finally {
                if (scaled !== decoded) scaled.recycle()
            }
        } finally {
            decoded.recycle()
        }
    }

    fun promoteStagedImages(
        context: Context,
        stagingDir: File?,
        referencedNames: Collection<String>
    ) {
        if (stagingDir == null || !stagingDir.isDirectory || referencedNames.isEmpty()) return
        val destDir = AppStorage.questionImagesDir(context)
        referencedNames.distinct().forEach { name ->
            if (!isValidFileName(name)) return@forEach
            val src = File(stagingDir, name)
            val dst = File(destDir, name)
            if (src.isFile && !dst.exists()) {
                src.copyTo(dst, overwrite = false)
            }
        }
    }

    fun pruneOrphans(context: Context, referencedNames: Set<String>) {
        val dir = AppStorage.questionImagesDir(context)
        if (!dir.isDirectory) return
        dir.listFiles()?.forEach { f ->
            if (f.isFile && f.name !in referencedNames) {
                runCatching { f.delete() }
            }
        }
    }

    private fun computeSampleSize(w: Int, h: Int, maxLongSide: Int): Int {
        var sample = 1
        val longSide = maxOf(w, h)
        while (longSide / sample > maxLongSide * 2) {
            sample *= 2
        }
        return sample
    }

    private fun scaleDownIfNeeded(bmp: Bitmap, maxLongSide: Int): Bitmap {
        val longSide = maxOf(bmp.width, bmp.height)
        if (longSide <= maxLongSide) return bmp
        val ratio = maxLongSide.toFloat() / longSide.toFloat()
        val targetW = (bmp.width * ratio).toInt().coerceAtLeast(1)
        val targetH = (bmp.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bmp, targetW, targetH, true)
    }
}
