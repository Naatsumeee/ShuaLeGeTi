package com.examhelper.shua

import com.examhelper.shua.data.ocr.Box
import com.examhelper.shua.data.ocr.LayoutAnalyzer
import com.examhelper.shua.data.ocr.LayoutRegion
import com.examhelper.shua.data.ocr.OcrBlock
import kotlin.test.Test
import kotlin.test.assertEquals

class LayoutFigureMergeTest {

    @Test
    fun `buildMergedFigureBoxes deduplicates overlapping image and chart regions`() {
        val regions = listOf(
            LayoutRegion("image", Box(100, 200, 700, 600), score = 0.88f),
            LayoutRegion("chart", Box(106, 204, 696, 595), score = 0.76f)
        )
        val merged = LayoutAnalyzer.buildMergedFigureBoxes(
            regions = regions,
            pageWidth = 1000,
            pageHeight = 1400,
            noiseBoxes = emptyList()
        )
        assertEquals(1, merged.size)
        assertEquals(Box(100, 200, 700, 600), merged.first())
    }

    @Test
    fun `buildMergedFigureBoxes merges adjacent figure_title and ignores distant title`() {
        val regions = listOf(
            LayoutRegion("chart", Box(150, 300, 850, 700), score = 0.85f),
            LayoutRegion("chart_title", Box(240, 258, 760, 294), score = 0.62f),
            LayoutRegion("figure_title", Box(240, 708, 760, 742), score = 0.58f),
            LayoutRegion("figure_title", Box(240, 1050, 760, 1085), score = 0.70f)
        )
        val merged = LayoutAnalyzer.buildMergedFigureBoxes(
            regions = regions,
            pageWidth = 1000,
            pageHeight = 1400,
            noiseBoxes = emptyList()
        )
        assertEquals(1, merged.size)
        assertEquals(Box(150, 258, 850, 742), merged.first())
    }

    @Test
    fun `expandFiguresWithOcrCaptions absorbs short caption but rejects stem and options`() {
        val figs = listOf(Box(150, 300, 850, 650))
        val blocks = listOf(
            OcrBlock("1. 观察下图心电图最可能的诊断是：", Box(80, 230, 920, 266)),
            OcrBlock("图1 胸前导联 V3 心电图", Box(260, 658, 740, 686)),
            OcrBlock("A. 急性前壁心肌梗死", Box(80, 700, 520, 732))
        )
        val expanded = LayoutAnalyzer.expandFiguresWithOcrCaptions(
            figureBoxes = figs,
            blocks = blocks,
            pageWidth = 1000,
            pageHeight = 1400
        )
        assertEquals(1, expanded.size)
        assertEquals(Box(150, 300, 850, 686), expanded.first())
    }
}
