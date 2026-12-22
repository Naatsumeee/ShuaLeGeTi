package com.examhelper.shua

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import com.examhelper.shua.data.export.ShuaArchive
import com.examhelper.shua.data.export.ShuaThemeArchive
import com.examhelper.shua.data.storage.ThemeAssetStore
import com.examhelper.shua.ui.theme.CustomThemeConfig
import com.examhelper.shua.ui.theme.UiStyle
import com.examhelper.shua.ui.theme.applyCustomTheme
import com.examhelper.shua.ui.theme.formatHexColor
import com.examhelper.shua.ui.theme.parseHexColor
import com.examhelper.shua.ui.theme.themeSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomThemeEngineTest {

    @Test
    fun `all 8 UiStyle presets resolve cleanly for light and dark modes`() {
        assertEquals(8, UiStyle.entries.size)
        UiStyle.entries.forEach { style ->
            val light = themeSpec(style, dark = false)
            val dark = themeSpec(style, dark = true)
            assertFalse(light.extra.isDark)
            assertTrue(dark.extra.isDark)
            assertEquals(style, light.extra.style)
            assertEquals(style, dark.extra.style)
        }
        assertEquals(UiStyle.SAKURA_GLASS, UiStyle.fromId("sakura_glass"))
        assertEquals(UiStyle.CREAM_PUDDING, UiStyle.fromId("cream_pudding"))
    }

    @Test
    fun `parseHexColor and formatHexColor roundtrip and reject invalid values`() {
        val pink = parseHexColor("#e86a92")
        assertNotNull(pink)
        assertEquals("#E86A92", formatHexColor(pink!!))
        assertEquals("#FFFFFF", formatHexColor(parseHexColor("#fff")!!))
        assertNull(parseHexColor(""))
        assertNull(parseHexColor("#12345"))
        assertNull(parseHexColor("not-a-color"))
    }

    @Test
    fun `CustomThemeConfig clamps out of bounds values and roundtrips json`() {
        val raw = CustomThemeConfig(
            name = "  测试主题  ",
            baseStyle = "unknown_style",
            cardRadiusDp = 99f,
            chipRadiusDp = -5f,
            borderWidthDp = 9f,
            topGlowAlpha = 1.0f,
            glassAlpha = 0.1f,
            backgroundAlpha = 2.0f,
            backgroundBlurDp = 100f,
            backgroundScrimAlpha = 5.0f,
            titleFontMode = "invalid"
        )
        val clamped = raw.clamped()
        assertEquals("测试主题", clamped.name)
        assertEquals(UiStyle.WARM_PAPER.id, clamped.baseStyle)
        assertEquals(32f, clamped.cardRadiusDp, 0.01f)
        assertEquals(0f, clamped.chipRadiusDp, 0.01f)
        assertEquals(3f, clamped.borderWidthDp, 0.01f)
        assertEquals(0.25f, clamped.topGlowAlpha, 0.01f)
        assertEquals(0.45f, clamped.glassAlpha, 0.01f)
        assertEquals(0.8f, clamped.backgroundAlpha, 0.01f)
        assertEquals(28f, clamped.backgroundBlurDp, 0.01f)
        assertEquals(0.75f, clamped.backgroundScrimAlpha, 0.01f)
        assertEquals(CustomThemeConfig.FONT_SANS, clamped.titleFontMode)

        val decoded = CustomThemeConfig.fromJson(clamped.toPrettyJson()).getOrThrow()
        assertEquals(clamped, decoded)
    }

    @Test
    fun `applyCustomTheme overrides palette, geometry, font and material tokens`() {
        val base = themeSpec(UiStyle.WARM_PAPER, dark = false)
        val cfg = CustomThemeConfig(
            name = "樱粉自定义",
            baseStyle = UiStyle.SAKURA_GLASS.id,
            primaryHex = "#E86A92",
            canvasHex = "#FFF6F9",
            surfaceHex = "#FFFFFF",
            inkHex = "#2A1F24",
            cardRadiusDp = 24f,
            chipRadiusDp = 12f,
            borderWidthDp = 1.5f,
            useGlass = true,
            flatSurface = false,
            dockedChrome = true,
            titleFontMode = CustomThemeConfig.FONT_MONO,
            bodyFontMode = CustomThemeConfig.FONT_SERIF,
            glassAlpha = 0.72f,
            backgroundImageFile = "bg_test.jpg"
        )
        val applied = applyCustomTheme(base, cfg, dark = false)
        assertTrue(applied.extra.isCustom)
        assertEquals("#E86A92", formatHexColor(applied.colorScheme.primary))
        assertEquals("#FFF6F9", formatHexColor(applied.colorScheme.background))
        assertEquals(Color.White, applied.colorScheme.onPrimary)
        assertEquals(24f, applied.extra.cardRadius.value, 0.01f)
        assertEquals(12f, applied.extra.chipRadius.value, 0.01f)
        assertEquals(1.5f, applied.extra.borderWidth.value, 0.01f)
        assertTrue(applied.extra.dockedChrome)
        assertEquals(FontFamily.Monospace, applied.extra.titleFont)
        assertEquals(FontFamily.Serif, applied.extra.bodyFont)
        assertEquals(0.72f, applied.extra.glassAlpha, 0.01f)
        assertEquals("bg_test.jpg", applied.extra.backgroundImageFile)
    }

    @Test
    fun `ShuaThemeArchive roundtrips zip package and plain json`() {
        val fakeFont = byteArrayOf(0x00, 0x01, 0x00, 0x00, 0x01, 0x02, 0x03, 0x04)
        val fakeBg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3)
        val cfg = CustomThemeConfig.fromPreset(UiStyle.CREAM_PUDDING, "奶芙测试").copy(
            backgroundImageFile = "bg_abc.jpg",
            customFontFile = "font_xyz.ttf"
        )
        val zipBytes = ShuaThemeArchive.build(cfg, backgroundBytes = fakeBg, fontBytes = fakeFont)
        val imported = ShuaThemeArchive.read(zipBytes).getOrThrow()
        assertEquals("奶芙测试", imported.config.name)
        assertEquals("bg_abc.jpg", imported.config.backgroundImageFile)
        assertEquals("font_xyz.ttf", imported.config.customFontFile)
        assertTrue(imported.backgroundBytes!!.contentEquals(fakeBg))
        assertTrue(imported.fontBytes!!.contentEquals(fakeFont))

        // Plain JSON compatibility
        val jsonImported = ShuaThemeArchive.read(cfg.toPrettyJson().toByteArray(Charsets.UTF_8)).getOrThrow()
        assertEquals("奶芙测试", jsonImported.config.name)
        assertNull(jsonImported.backgroundBytes)

        // Asset path traversal defense
        assertFalse(ThemeAssetStore.isValidAssetName("../secret.ttf"))
        assertFalse(ThemeAssetStore.isValidAssetName("a/b.jpg"))
        assertTrue(ThemeAssetStore.isValidAssetName("bg_12ab34cd.jpg"))
    }

    @Test
    fun `ShuaArchive preserves backward compatibility with optional theme payload`() {
        val records = """{"schema":"shualegeti.export.v1","attempts":[],"wrongBook":[],"favorites":[],"kills":[]}"""
            .toByteArray(Charsets.UTF_8)

        val withoutTheme = ShuaArchive.build(
            exportedAt = 1700000000000L,
            banks = emptyList(),
            learningRecordsJson = records
        )
        val validatedLegacy = ShuaArchive.validate(withoutTheme)
        assertNull(validatedLegacy.themeJson)
        assertTrue(validatedLegacy.themeAssets.isEmpty())

        val themeJson = """{"uiStyle":"sakura_glass","customThemeEnabled":false}""".toByteArray(Charsets.UTF_8)
        val asset = byteArrayOf(1, 2, 3, 4)
        val withTheme = ShuaArchive.build(
            exportedAt = 1700000000000L,
            banks = emptyList(),
            learningRecordsJson = records,
            themeJson = themeJson,
            themeAssets = mapOf("bg/bg_test.jpg" to asset)
        )
        val validatedNew = ShuaArchive.validate(withTheme)
        assertEquals("""{"uiStyle":"sakura_glass","customThemeEnabled":false}""", validatedNew.themeJson)
        assertTrue(validatedNew.themeAssets["bg/bg_test.jpg"]!!.contentEquals(asset))
    }
}
