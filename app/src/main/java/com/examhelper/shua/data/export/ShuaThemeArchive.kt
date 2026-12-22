package com.examhelper.shua.data.export

import com.examhelper.shua.data.storage.ThemeAssetStore
import com.examhelper.shua.ui.theme.CustomThemeConfig
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * `.shuatheme` 单文件主题包：ZIP 容器，包含 `theme.json` 以及可选的背景图与字体文件。
 * 读取时同时兼容纯文本 `.json` 主题定义文件。
 */
object ShuaThemeArchive {
    const val EXTENSION = ".shuatheme"
    const val THEME_JSON = "theme.json"
    private const val BG_ENTRY_PREFIX = "assets/background."
    private const val FONT_ENTRY_PREFIX = "assets/font."

    data class ImportedThemeArchive(
        val config: CustomThemeConfig,
        val backgroundBytes: ByteArray? = null,
        val backgroundExt: String = "jpg",
        val fontBytes: ByteArray? = null,
        val fontExt: String = "ttf"
    )

    fun suggestedFileName(themeName: String): String {
        val safe = themeName
            .replace(Regex("""[\\/:*?"<>|\s]+"""), "_")
            .trim('_')
            .take(40)
            .ifBlank { "my_theme" }
        return "$safe$EXTENSION"
    }

    fun build(
        config: CustomThemeConfig,
        backgroundBytes: ByteArray? = null,
        fontBytes: ByteArray? = null
    ): ByteArray {
        val out = ByteArrayOutputStream()
        val normalized = config.clamped()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry(THEME_JSON))
            zip.write(normalized.toPrettyJson().toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            if (backgroundBytes != null && backgroundBytes.isNotEmpty()) {
                val ext = normalized.backgroundImageFile
                    ?.substringAfterLast('.', "jpg")
                    ?.lowercase()
                    ?.filter { it.isLetterOrDigit() }
                    ?.ifBlank { "jpg" }
                    ?: "jpg"
                zip.putNextEntry(ZipEntry("$BG_ENTRY_PREFIX$ext"))
                zip.write(backgroundBytes)
                zip.closeEntry()
            }
            if (fontBytes != null && fontBytes.isNotEmpty()) {
                val ext = normalized.customFontFile
                    ?.substringAfterLast('.', "ttf")
                    ?.lowercase()
                    ?.filter { it.isLetterOrDigit() }
                    ?.ifBlank { "ttf" }
                    ?: "ttf"
                zip.putNextEntry(ZipEntry("$FONT_ENTRY_PREFIX$ext"))
                zip.write(fontBytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    fun read(bytes: ByteArray): Result<ImportedThemeArchive> = runCatching {
        if (bytes.isEmpty()) error("主题文件为空")
        val isZip = bytes.size >= 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()
        if (!isZip) {
            val rawJson = bytes.toString(Charsets.UTF_8)
            val cfg = CustomThemeConfig.fromJson(rawJson).getOrThrow()
            return@runCatching ImportedThemeArchive(
                config = cfg.copy(
                    backgroundImageFile = cfg.backgroundImageFile?.takeIf(ThemeAssetStore::isValidAssetName),
                    customFontFile = cfg.customFontFile?.takeIf(ThemeAssetStore::isValidAssetName)
                )
            )
        }

        var jsonBytes: ByteArray? = null
        var bgBytes: ByteArray? = null
        var bgExt = "jpg"
        var fontBytes: ByteArray? = null
        var fontExt = "ttf"

        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val name = entry.name
                if (!entry.isDirectory && !name.contains("..") && !name.startsWith("/") && !name.contains("\\")) {
                    when {
                        name == THEME_JSON -> jsonBytes = zip.readBytes()
                        name.startsWith(BG_ENTRY_PREFIX, ignoreCase = true) -> {
                            bgBytes = zip.readBytes()
                            bgExt = name.substringAfterLast('.', "jpg")
                                .lowercase().filter { it.isLetterOrDigit() }.ifBlank { "jpg" }
                        }
                        name.startsWith(FONT_ENTRY_PREFIX, ignoreCase = true) -> {
                            val fb = zip.readBytes()
                            if (ThemeAssetStore.hasValidFontHeader(fb)) {
                                fontBytes = fb
                                fontExt = name.substringAfterLast('.', "ttf")
                                    .lowercase().filter { it.isLetterOrDigit() }.ifBlank { "ttf" }
                            }
                        }
                    }
                }
                entry = zip.nextEntry
            }
        }

        val rawJson = jsonBytes?.toString(Charsets.UTF_8) ?: error("主题包缺少 theme.json")
        val cfg = CustomThemeConfig.fromJson(rawJson).getOrThrow()
        ImportedThemeArchive(
            config = cfg.copy(
                backgroundImageFile = if (bgBytes != null) cfg.backgroundImageFile?.takeIf(ThemeAssetStore::isValidAssetName) else null,
                customFontFile = if (fontBytes != null) cfg.customFontFile?.takeIf(ThemeAssetStore::isValidAssetName) else null
            ),
            backgroundBytes = bgBytes,
            backgroundExt = bgExt,
            fontBytes = fontBytes,
            fontExt = fontExt
        )
    }
}
