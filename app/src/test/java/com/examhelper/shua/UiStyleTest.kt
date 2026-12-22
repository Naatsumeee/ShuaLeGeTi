package com.examhelper.shua

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.examhelper.shua.ui.theme.UiStyle
import com.examhelper.shua.ui.theme.themeSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiStyleTest {

    @Test
    fun uiStyleEntriesAreDistinctAndFallbackToWarmPaper() {
        assertEquals(8, UiStyle.entries.size)
        val ids = UiStyle.entries.map { it.id }
        assertEquals(ids.size, ids.distinct().size)
        assertTrue(ids.all { it.isNotBlank() })

        UiStyle.entries.forEach { style ->
            assertEquals(style, UiStyle.fromId(style.id))
        }
        assertEquals(UiStyle.WARM_PAPER, UiStyle.fromId(null))
        assertEquals(UiStyle.WARM_PAPER, UiStyle.fromId("unknown_style"))
    }

    @Test
    fun themeSpecMatchesDesignTokensAcrossLightAndDark() {
        for (style in UiStyle.entries) {
            for (dark in listOf(false, true)) {
                val bundle = themeSpec(style, dark)
                assertEquals(style, bundle.extra.style)
                assertEquals(dark, bundle.extra.isDark)
            }
        }

        val warmLight = themeSpec(UiStyle.WARM_PAPER, false).extra
        assertEquals(20.dp, warmLight.cardRadius)
        assertEquals(FontFamily.Serif, warmLight.titleFont)
        assertFalse(warmLight.dockedChrome)
        assertFalse(warmLight.flatSurface)
        assertTrue(warmLight.useGlass)

        val einkLight = themeSpec(UiStyle.E_INK, false).extra
        assertTrue(einkLight.dockedChrome)
        assertTrue(einkLight.flatSurface)
        assertFalse(einkLight.useGlass)
        assertEquals(0f, einkLight.topGlowAlpha, 0.0001f)
        assertEquals(FontFamily.Serif, einkLight.titleFont)

        val swissLight = themeSpec(UiStyle.SWISS_GRID, false).extra
        assertTrue(swissLight.dockedChrome)
        assertTrue(swissLight.flatSurface)
        assertFalse(swissLight.useGlass)
        assertEquals(0f, swissLight.topGlowAlpha, 0.0001f)
        assertEquals(FontFamily.SansSerif, swissLight.titleFont)
        assertTrue(swissLight.titleWeightBoost)

        val cleanDark = themeSpec(UiStyle.CLASSIC_CLEAN, true).extra
        assertTrue(cleanDark.dockedChrome)
        assertFalse(cleanDark.flatSurface)
        assertTrue(cleanDark.useGlass)
        assertEquals(FontFamily.SansSerif, cleanDark.titleFont)

        val oxfordLight = themeSpec(UiStyle.OXFORD_STUDY, false).extra
        assertFalse(oxfordLight.dockedChrome)
        assertFalse(oxfordLight.flatSurface)
        assertFalse(oxfordLight.useGlass)
        assertEquals(FontFamily.Serif, oxfordLight.titleFont)

        val nordicDark = themeSpec(UiStyle.NORDIC_SLATE, true).extra
        assertFalse(nordicDark.dockedChrome)
        assertFalse(nordicDark.flatSurface)
        assertTrue(nordicDark.useGlass)
        assertEquals(FontFamily.SansSerif, nordicDark.titleFont)
        assertTrue(nordicDark.titleWeightBoost)

        val sakuraLight = themeSpec(UiStyle.SAKURA_GLASS, false).extra
        assertFalse(sakuraLight.dockedChrome)
        assertFalse(sakuraLight.flatSurface)
        assertTrue(sakuraLight.useGlass)
        assertEquals(22.dp, sakuraLight.cardRadius)

        val puddingLight = themeSpec(UiStyle.CREAM_PUDDING, false).extra
        assertFalse(puddingLight.dockedChrome)
        assertFalse(puddingLight.flatSurface)
        assertTrue(puddingLight.useGlass)
        assertEquals(24.dp, puddingLight.cardRadius)
    }
}
