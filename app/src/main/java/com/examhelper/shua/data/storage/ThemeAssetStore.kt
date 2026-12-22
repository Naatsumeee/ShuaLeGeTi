package com.examhelper.shua.data.storage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.ui.text.font.FontFamily
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max

/**
 * 自定义主题资产存储：背景图与字体文件。
 * 文件均存储在应用私有目录 `filesDir/themes/`，并随 `.shuatheme` 与 `.shua` 备份迁移。
 */
object ThemeAssetStore {
    private const val MAX_BG_LONG_EDGE = 1920
    private const val BG_JPEG_QUALITY = 88
    private const val MAX_FONT_BYTES = 25 * 1024 * 1024 // 25 MB
    private val VALID_NAME_REGEX = Regex("^[a-zA-Z0-9._-]{1,80}$")
    private val fontCache = ConcurrentHashMap<String, FontFamily>()

    fun isValidAssetName(name: String?): Boolean {
        val clean = name?.trim().orEmpty()
        if (clean.isEmpty()) return false
        if (clean.contains("..") || clean.contains("/") || clean.contains("\\")) return false
        return VALID_NAME_REGEX.matches(clean)
    }

    fun resolveBackgroundFile(context: Context, fileName: String?): File? {
        if (!isValidAssetName(fileName)) return null
        val f = File(AppStorage.themeBackgroundsDir(context), fileName!!.trim())
        return f.takeIf { it.isFile && it.length() > 0L }
    }

    fun resolveFontFile(context: Context, fileName: String?): File? {
        if (!isValidAssetName(fileName)) return null
        val f = File(AppStorage.themeFontsDir(context), fileName!!.trim())
        return f.takeIf { it.isFile && it.length() > 0L }
    }

    fun loadFontFamily(context: Context, fileName: String?): FontFamily? {
        if (!isValidAssetName(fileName)) return null
        val key = fileName!!.trim()
        fontCache[key]?.let { return it }
        val file = resolveFontFile(context, key) ?: return null
        return runCatching {
            val tf = Typeface.createFromFile(file)
            FontFamily(tf).also { fontCache[key] = it }
        }.getOrNull()
    }

    fun clearFontCache(fileName: String? = null) {
        if (fileName == null) fontCache.clear() else fontCache.remove(fileName.trim())
    }

    fun hasValidFontHeader(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        val b3 = bytes[3].toInt() and 0xFF
        // TrueType 00 01 00 00
        if (b0 == 0x00 && b1 == 0x01 && b2 == 0x00 && b3 == 0x00) return true
        // OpenType CFF "OTTO"
        if (b0 == 'O'.code && b1 == 'T'.code && b2 == 'T'.code && b3 == 'O'.code) return true
        // Apple TrueType "true"
        if (b0 == 't'.code && b1 == 'r'.code && b2 == 'u'.code && b3 == 'e'.code) return true
        // TrueType Collection "ttcf"
        if (b0 == 't'.code && b1 == 't'.code && b2 == 'c'.code && b3 == 'f'.code) return true
        return false
    }

    /** 从系统 Uri 导入背景图片：采样缩放到长边 ≤1920px，JPEG 88% 落盘 */
    fun importBackground(context: Context, uri: Uri): Result<String> = runCatching {
        val raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("无法读取所选图片")
        if (raw.isEmpty()) error("所选图片为空")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) error("不支持的图片格式")

        var sample = 1
        val maxDim = max(bounds.outWidth, bounds.outHeight)
        while (maxDim / sample > MAX_BG_LONG_EDGE * 2) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(
            raw, 0, raw.size,
            BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: error("图片解码失败")

        val longEdge = max(decoded.width, decoded.height)
        val scaled = if (longEdge > MAX_BG_LONG_EDGE) {
            val ratio = MAX_BG_LONG_EDGE.toFloat() / longEdge
            val tw = (decoded.width * ratio).toInt().coerceAtLeast(1)
            val th = (decoded.height * ratio).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(decoded, tw, th, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } else decoded

        val outBytes = ByteArrayOutputStream().use { bos ->
            scaled.compress(Bitmap.CompressFormat.JPEG, BG_JPEG_QUALITY, bos)
            bos.toByteArray()
        }
        scaled.recycle()
        saveRawBackgroundBytes(context, outBytes, preferredName = null)
    }

    /** 从系统 Uri 导入字体（.ttf / .otf），校验魔数头、大小与 Typeface 可用性 */
    fun importFont(context: Context, uri: Uri): Result<String> = runCatching {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("无法读取所选字体文件")
        if (bytes.isEmpty()) error("字体文件为空")
        if (bytes.size > MAX_FONT_BYTES) error("字体文件不能超过 25 MB")
        if (!hasValidFontHeader(bytes)) error("无效的字体文件（仅支持 .ttf / .otf）")
        val savedName = saveRawFontBytes(context, bytes, preferredName = null)
        val savedFile = resolveFontFile(context, savedName) ?: error("字体保存失败")
        val valid = runCatching { Typeface.createFromFile(savedFile) }.isSuccess
        if (!valid) {
            savedFile.delete()
            error("系统无法加载该字体文件")
        }
        clearFontCache(savedName)
        savedName
    }

    fun saveRawBackgroundBytes(
        context: Context,
        bytes: ByteArray,
        preferredName: String? = null
    ): String {
        val name = if (isValidAssetName(preferredName)) {
            preferredName!!.trim()
        } else {
            "bg_${sha8(bytes)}.jpg"
        }
        val dest = File(AppStorage.themeBackgroundsDir(context), name)
        dest.writeBytes(bytes)
        return name
    }

    fun saveRawFontBytes(
        context: Context,
        bytes: ByteArray,
        preferredName: String? = null
    ): String {
        val name = if (isValidAssetName(preferredName)) {
            preferredName!!.trim()
        } else {
            "font_${sha8(bytes)}.ttf"
        }
        val dest = File(AppStorage.themeFontsDir(context), name)
        dest.writeBytes(bytes)
        clearFontCache(name)
        return name
    }

    private fun sha8(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .take(4)
            .joinToString("") { "%02x".format(it) }
}
