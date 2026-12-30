package com.examhelper.shua

import com.examhelper.shua.data.model.ParsedLine
import com.examhelper.shua.data.model.QuestionOption
import com.examhelper.shua.data.ocr.*
import com.examhelper.shua.data.parse.*
import org.junit.Assert.*
import org.junit.Test

class ComplexScanTest {
    private fun b(text: String, x: Int, y: Int, w: Int = 70) = OcrBlock(text, Box(x, y, x + w, y + 18))

    @Test fun damagedSuffixCannotReachAiOrSupplyMissingAnswers() {
        val broken = "A\nB\nC\nD\n15\n16\nD\nA\n题号 答案\n2 D\n3 A\n4 B\n5 C\n6 D\n7 A\n8 B"
        val body = "[[PG:1]]\n1. 首题\nA. 甲\nB. 乙\n答案：A\n2. 次题\nA. 甲\nB. 乙\n参考答案\n"
        val raw = body + broken
        assertTrue(AnswerSheet.parseAllRegions(raw).isEmpty())
        val items = (1..8).map { AnswerBinder.Item(null, "$it. 题目", setOf("A","B","C","D"), it) }
        assertTrue(AnswerBinder.bind(raw, items).isEmpty())
        assertEquals("A", TextQuestionParser.parse(raw).first().answer)
        for (size in listOf(32, 10000)) {
            val plan = ChunkPlanner.importPlan(raw, size, true)
            val safe = AnswerGrid.safeChunks(raw, plan)
            assertEquals(plan.map { it.index to it.startLine }, safe.map { it.index to it.startLine })
            assertFalse(safe.any { "2 D" in it.text || "8 B" in it.text })
            assertTrue(safe.any { "答案：A" in it.text })
        }
        val tableOnly = "[[PG:3]]\n" + broken
        assertTrue(AnswerGrid.safeChunks(tableOnly, ChunkPlanner.importPlan(tableOnly, 1000, true)).single().text.isEmpty())
        val next = raw + "\n[[PG:2]]\n第二章\n参考答案\n题号 答案\n1 A\n2 B"
        assertEquals(listOf(1 to "A", 2 to "B"), AnswerSheet.parseAllRegions(next))
        assertTrue("[[PG:2]]" in AnswerGrid.forBinding(next))
    }

    @Test fun joinedHeaderCannotSupplyMissingInlineAnswerFromDamagedTable() {
        val text = "4. 第四题\nA.甲\nB.乙\nC.丙\nD.丁\n誉素答案\n9 10 A B\n题号答案\n1A 2B 3C 4D\n11C12D"
        assertTrue(AnswerGrid.hasHeader(text))
        assertTrue(PageRules.pauseDispatch(PageRules.structure(text)))
        val item = AnswerBinder.Item(null, "第四题", setOf("A","B","C","D"), 4)
        assertTrue(AnswerBinder.bind(text, listOf(item)).isEmpty())
        assertTrue(TextQuestionParser.parse(text).single().answer.isNullOrBlank())
        val safe = AnswerGrid.safeChunks(text, ChunkPlanner.importPlan(text, 1000, true)).single().text
        assertTrue("D.丁" in safe)
        assertFalse("4D" in safe || "9 10" in safe || "11C" in safe)
        assertEquals(listOf(1 to "A",2 to "BD"), AnswerSheet.parse("题号答案\n1A\n2BD"))
        assertFalse(AnswerGrid.hasHeader("题号答案是否一致？"))
    }

    @Test fun measuredTemperatureNeedsAnExplicitCue() {
        assertEquals("体温记录为36.8℃，较前升高0.5C", FormulaGuard.normalize("体温记录为36.8C，较前升高0.5C"))
        assertEquals("体温37℃", FormulaGuard.normalize("体温37C"))
        for (s in listOf("37C", "38C", "维生素C", "体温37Ca", "体温37C+2", "体温37C型", "答案：37C"))
            assertEquals(s, FormulaGuard.normalize(s))
    }

    @Test fun detachedCellsAroundHeaderNeverShiftAnswers() {
        val broken = "9\n10\n11\n12\n答案：A\nA\nB\nC\nD\n15\n16\nB\nC\n题号 答案\nA\n2\nB\n3\nc\n4\nD\n5\nA"
        assertTrue(PageRules.pauseDispatch(PageRules.structure(broken)))
        assertTrue(AnswerSheet.parse(broken).isEmpty())
        assertTrue(AnswerSheet.parse("题号 答案\n1 A\n3 B").isEmpty())
        assertFalse(PageRules.pauseDispatch(PageRules.structure("1. 题目\nA. 甲 B. 乙\n答案：A\nC. 丙")))
        assertEquals(listOf(7 to "AC",8 to "B"), AnswerSheet.parse("题号 7 8\n[[PG:2]]\n答案 AC B"))
    }

    @Test fun alignedPairsWithOnlyOneHeaderAreRecovered() {
        val rows = listOf("题号 答案","1 A 3 C","2 BD 4 D").flatMapIndexed { i, line ->
            line.split(" ").mapIndexed { j, token -> b(token, 20 + j*200, i*40) }
        }
        val text = MlKitOcrEngine.rebuildReadingOrder(rows.reversed(), 1000)
        assertEquals(listOf(1 to "A",2 to "BD",3 to "C",4 to "D"),AnswerSheet.parseAllRegions(text))
        assertEquals("", PageRules.structure(text))
    }

    @Test fun explicitGridCannotBecomeAnOptionList() {
        assertEquals("",PageRules.structure("题号 答案 题号 答案\n1 A 3 C\n2 B 4 D"))
        assertTrue(PageRules.pauseDispatch(PageRules.structure("题号 答案\n1 A 3 C\n2 B 4 D")))
    }

    @Test fun mixedWidthsWithThreeColumnsAndTrailingOptions() {
        val blocks = listOf(b("第一章 总论", 400, 0, 200),
            b("1. 甲", 20, 40), b("2. 乙", 20, 90), b("3. 丙", 365, 40), b("4. 丁", 365, 90),
            b("5. 戊", 710, 40), b("6. 己", 710, 90),
            b("共用材料", 60, 130, 830), b("7. 左", 30, 170), b("8. 左", 30, 210),
            b("9. 右", 530, 170), b("10. 右", 530, 210),
            b("11. 通栏", 30, 250, 880), b("A. 甲", 30, 290), b("B. 乙", 210, 290),
            b("C. 丙", 390, 290), b("D. 丁", 890, 290))
        assertEquals(blocks.joinToString("\n") { it.text }, MlKitOcrEngine.rebuildReadingOrder(blocks.reversed(), 1000))
        val weak = blocks.subList(1, 6) + b("8. 跳号", 710, 90)
        assertTrue(MlKitOcrEngine.resolveColumns(weak, 1000, PageLayout.NONE).columnCount < 3)
    }

    @Test fun repeatedVerticalColumnsBeforeAnotherSection() {
        val cells = listOf("题号 答案 题号 答案", "1 AD 3 C", "2 B 4 D").flatMapIndexed { i, row ->
            row.split(" ").mapIndexed { j, text -> b(text, 40 + 225*j, 50*i) }
        }
        val next = listOf(b("5. 左",30,180), b("6. 左",30,230), b("7. 右",560,180), b("8. 右",560,230))
        val text = MlKitOcrEngine.rebuildReadingOrder((cells + next).reversed(), 1000)
        assertEquals(listOf(1 to "AD", 2 to "B", 3 to "C", 4 to "D"), AnswerSheet.parseAllRegions(text))
        assertTrue(text.endsWith(next.joinToString("\n") { it.text }))
    }

    @Test fun misalignedCellsCannotShiftAnswers() {
        val cells = listOf(b("参考答案", 30, 0), b("题号",30,40), b("1",220,40), b("2",480,40),
            b("答案",30,80), b("A",480,80), b("B",750,80))
        assertTrue(AnswerSheet.parseAllRegions(MlKitOcrEngine.rebuildReadingOrder(cells, 1000)).isEmpty())
    }

    @Test fun damagedNumbersDoNotOverrideValidKeys() {
        assertEquals(listOf(9 to "A", 17 to "D", 18 to "C"),
            AnswerSheet.parse("9.A\n17.D 18.C I9.C"))
        val item = AnswerBinder.Item("第一章 基础", "题干", setOf("A","B"), 1)
        assertTrue(AnswerBinder.bind("第一章 基础\n第二章 提高\n参考答案\n1.B", listOf(item)).isEmpty())
    }

    @Test fun incompleteTablePausesButAHeaderAloneMayContinueAcrossPages() {
        val note = PageRules.structure("题号 1 2 3\n答案 A B")
        assertTrue(note.contains("答案表"))
        assertTrue(PageRules.pauseDispatch(note))
        assertEquals("", PageRules.structure("题号 1 2 3"))
        assertEquals("", PageRules.structure("题号 1 2 3\n答案 A BC D"))
    }

    @Test fun rowMajorGridDoesNotTransposeKeys() {
        assertEquals(listOf(1 to "A", 2 to "CD", 3 to "B", 4 to "F"),
            AnswerSheet.parse("题号 答案 题号 答案\n1 A 2 CD\n3 B 4 F"))
        assertTrue(AnswerSheet.parse("题号 答案 题号 答案\n1 A 2 CD\n2 B 4 F").isEmpty())
    }

    @Test fun compactAndSplitTables() {
        assertEquals("ABDCAFC", AnswerSheet.parse("1–5 ABDCA 6~7 FC").joinToString("") { it.second })
        assertTrue(AnswerSheet.parse("1–5 ABC 6–8 DC").isEmpty())
        assertEquals(listOf(7 to "AC", 8 to "B", 9 to "F"),
            AnswerSheet.parseAllRegions("参考答案\n题号 7 8\n[[PG:2]]\n答案 AC B\n9.\n[[PG:3]]\nF"))
        assertEquals(listOf(1 to "A", 2 to "B"), AnswerSheet.parse("题号 答案\n1 A\n[[PG:2]]\n2 B"))
    }

    @Test fun offlineConflictingKeysStayEmpty() {
        val raw = "第一章 练习\n1. 下列说法哪项正确？\nA. 甲\nB. 乙\n参考答案\n1.A"
        assertEquals("A", TextQuestionParser.parse(raw).single().answer)
        assertNull(TextQuestionParser.parse(raw + "\n1.B").single().answer)
    }

    @Test fun missingReasonsSurviveSerialization() {
        val lines = listOf(1, 1, 2, 3, null).mapIndexed { i, n ->
            ParsedLine(0, i, number = n, stem = "题目 $i", options = listOf(QuestionOption("A","甲"), QuestionOption("B","乙")))
        }
        val raw = "参考答案\n1.A\n2.B\n2.A\n3.AB"
        val report = ParseReport.decode(ParseReportBuilder.build(emptyList(), raw, lines, emptyList()).encode())
        val reasons = report.missingAnswers.map { it.reason }
        assertEquals(listOf("同章题号重复", "同章题号重复", "答案表冲突（B / A）", "题型与多选答案不符", "缺少可核对的题号"), reasons)
        assertEquals("AB", LlmQuestionParser.finalizeLines(listOf(lines[3].copy(type = "MULTIPLE")), raw).single().answer)
    }

    @Test fun splitCasesStayInOneStableChunk() {
        for (label in listOf("（2～3题共用题干）", "第2-3题共用备选答案")) {
            val raw = "第一章 练习\n1. " + "甲".repeat(66) + "\n$label\n病例材料\nA. 甲\n[[PG:2]]\n第一章 练习\nB. 乙\n2. 首问\n[[PG:3]]\n续行\n3. 次问\n解析说明\n[[PG:4]]\n续解析\n" +
                (4..15).joinToString("\n") { "$it. " + "题".repeat(27) }
            val plan = ChunkPlanner.importPlan(raw, 70, true, true)
            assertTrue(plan.single { label in it.text }.text.contains("续解析"))
            for (step in listOf(1, 17, 48, 93)) {
                val cursor = ChunkPlanner.Cursor(70, true, true)
                val early = raw.chunked(step).flatMap { cursor.append(it) }
                assertTrue(early.isNotEmpty())
                assertEquals(plan.take(early.size), early)
            }
        }
    }
}