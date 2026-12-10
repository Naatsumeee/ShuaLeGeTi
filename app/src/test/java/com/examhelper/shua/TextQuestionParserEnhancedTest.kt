package com.examhelper.shua

import com.examhelper.shua.data.db.QuestionType
import com.examhelper.shua.data.parse.HeadingClassifier
import com.examhelper.shua.data.parse.TextQuestionParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextQuestionParserEnhancedTest {

    @Test
    fun `同行横排多选项与两两并排都能准确切分`() {
        val text = """
            1. 下列属于人体必需氨基酸的是（ ）
            A. 亮氨酸   B. 甘氨酸   C. 丙氨酸   D. 丝氨酸
            2. 下列两两并排选项中正确的是（ ）
            A. 选项甲　B. 选项乙 √
            C. 选项丙　D. 选项丁
        """.trimIndent()
        val qs = TextQuestionParser.parse(text)
        assertEquals(2, qs.size)

        assertEquals(listOf("A", "B", "C", "D"), qs[0].options.map { it.key })
        assertEquals(listOf("亮氨酸", "甘氨酸", "丙氨酸", "丝氨酸"), qs[0].options.map { it.text })

        assertEquals(listOf("A", "B", "C", "D"), qs[1].options.map { it.key })
        assertEquals("B", qs[1].answer)
        assertEquals("选项乙", qs[1].options[1].text)
    }

    @Test
    fun `英文缩写与数字编号不会被横排选项误切`() {
        val text = """
            1. 关于 Vitamin B 族的说法正确的是（ ）
            A. 包括 Vitamin B1 和 Vitamin B12
            B. 均溶于水
        """.trimIndent()
        val qs = TextQuestionParser.parse(text)
        assertEquals(1, qs.size)
        assertEquals(2, qs[0].options.size)
        assertTrue(qs[0].options[0].text.contains("Vitamin B1"))
    }

    @Test
    fun `支持 A 到 H 八个选项及多选`() {
        val text = """
            1. 下列哪些属于八项检查指标？（多选）
            A. 甲
            B. 乙
            C. 丙
            D. 丁
            E. 戊
            F. 己
            G. 庚
            H. 辛
            答案：AFH
        """.trimIndent()
        val qs = TextQuestionParser.parse(text)
        assertEquals(1, qs.size)
        assertEquals(QuestionType.MULTIPLE, qs[0].type)
        assertEquals(8, qs[0].options.size)
        assertEquals("F", qs[0].options[5].key)
        assertEquals("H", qs[0].options[7].key)
        assertEquals("AFH", qs[0].answer)
    }

    @Test
    fun `题干括号内嵌答案与负例防护`() {
        val text = """
            1. 常染色体显性遗传的特点是（ B ）。
            A. 隔代遗传
            B. 连续传递
            2. 下列属于多选题内嵌括号答案的是( AC )
            A. 甲
            B. 乙
            C. 丙
            3. 线粒体DNA复制呈半保留方式（ √ ）
            4. 遗传物质DNA存在于细胞核中（F）
            5. 下列关于维生素(D)和基因型(AA)的描述正确的是（ ）
            A. 甲
            B. 乙
        """.trimIndent()
        val qs = TextQuestionParser.parse(text)
        assertEquals(5, qs.size)

        assertEquals("B", qs[0].answer)
        assertTrue(qs[0].stem.contains("（  ）"))
        assertFalse(qs[0].stem.contains("（ B ）"))

        assertEquals(QuestionType.MULTIPLE, qs[1].type)
        assertEquals("AC", qs[1].answer)

        assertEquals(QuestionType.JUDGE, qs[2].type)
        assertEquals("A", qs[2].answer)

        assertEquals(QuestionType.JUDGE, qs[3].type)
        assertEquals("B", qs[3].answer)

        // 负例：维生素(D) 与 (AA) 不能被误当作答案
        assertNull(qs[4].answer)
        assertTrue(qs[4].stem.contains("维生素(D)"))
        assertTrue(qs[4].stem.contains("(AA)"))
    }

    @Test
    fun `缺答案时保留小节题型提示不被覆盖为单选或简答`() {
        val text = """
            # 第一章 细胞生物学
            ## 多项选择题
            1. 细胞膜的功能包括（ ）
            A. 物质转运
            B. 信息传递
            【X型题】
            2. 线粒体具有（ ）
            A. 双层膜
            B. 环状DNA
            【判断题】
            3. 原核细胞没有核膜。
            【填空题】
            4. 细胞器的能量工厂是___。
        """.trimIndent()
        val qs = TextQuestionParser.parse(text)
        assertEquals(4, qs.size)
        assertEquals(QuestionType.MULTIPLE, qs[0].type)
        assertEquals(QuestionType.MULTIPLE, qs[1].type)
        assertEquals(QuestionType.JUDGE, qs[2].type)
        assertEquals(QuestionType.FILL, qs[3].type)
        assertEquals("第一章 细胞生物学", qs[0].chapter)
    }

    @Test
    fun `答案解析一体行拆出答案与解析且不误伤纯解析行`() {
        val text = """
            1. 下列哪项正确（ ）
            A. 甲
            B. 乙
            答案解析：B，因为乙符合临床指南。
            2. 第二题（ ）
            A. 甲
            B. 乙
            答案解析：因为乙正确。
            答案：B
        """.trimIndent()
        val qs = TextQuestionParser.parse(text)
        assertEquals(2, qs.size)
        assertEquals("B", qs[0].answer)
        assertEquals("因为乙符合临床指南。", qs[0].analysis)
        assertEquals("B", qs[1].answer)
    }

    @Test
    fun `扩展题号格式与解析内括号序号不误拆题`() {
        val text = """
            【多选】1. 下列属于基本生命特征的是（ ）
            A. 新陈代谢
            B. 兴奋性
            答案：AB
            【考点】基本生命特征包含：
            （1）新陈代谢是最基本特征；
            （2）兴奋性是反应能力。
            【2】第二题题干（ ）
            A. 甲
            B. 乙
            答案：A
            第3题 第三题题干（ ）
            A. 丙
            B. 丁
            答案：B
        """.trimIndent()
        val qs = TextQuestionParser.parse(text)
        assertEquals(3, qs.size)
        assertEquals(QuestionType.MULTIPLE, qs[0].type)
        assertTrue(qs[0].analysis!!.contains("（1）新陈代谢"))
        assertTrue(qs[0].analysis!!.contains("（2）兴奋性"))
        assertEquals(2, qs[1].sourceNumber)
        assertEquals(3, qs[2].sourceNumber)
    }

    @Test
    fun `共用病例区间防泄漏与单元讲章节识别`() {
        val text = """
            第一单元 呼吸系统疾病
            （1～2题共用病例）
            患者，男，68岁，反复咳嗽咳痰20年。
            1. 最可能的诊断是（ ）
            A. COPD
            B. 哮喘
            答案：A
            2. 首选检查是（ ）
            A. 肺功能
            B. 胃镜
            答案：A
            3. 独立普通题目（ ）
            A. 甲
            B. 乙
            答案：B
        """.trimIndent()
        val qs = TextQuestionParser.parse(text)
        assertEquals(3, qs.size)
        assertEquals("第一单元 呼吸系统疾病", qs[0].chapter)
        assertNotNull(qs[0].sharedStem)
        assertNotNull(qs[1].sharedStem)
        assertNull("超出 1~2 区间后共用病例应清空", qs[2].sharedStem)
        assertTrue(HeadingClassifier.hasChapterNumber("第三讲 免疫应答"))
    }
}
