package com.examhelper.shua

import android.graphics.Bitmap
import com.examhelper.shua.data.model.PdfExportOptions
import com.examhelper.shua.data.model.PdfExportSource
import com.examhelper.shua.data.model.PdfQuestion
import com.examhelper.shua.data.model.WrongBookExport
import com.examhelper.shua.data.pdf.WrongBookPdfRenderer
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.io.FileOutputStream
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class WrongBookPdfImageTest {

    @Test
    fun `pdf renderer embeds question image without crashing`() {
        val context = RuntimeEnvironment.getApplication()
        PDFBoxResourceLoader.init(context)

        val imgFile = File(context.cacheDir, "test_pdf_qimg.png")
        val bmp = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(android.graphics.Color.RED)
        FileOutputStream(imgFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bmp.recycle()

        try {
            val export = WrongBookExport(
                source = PdfExportSource.UNMASTERED,
                questions = listOf(
                    PdfQuestion(
                        id = 1L,
                        bankId = 1L,
                        chapter = "第一章",
                        type = "SINGLE",
                        stem = "1. 如图所示结构属于？",
                        options = listOf("A. 选项一", "B. 选项二"),
                        answer = "A",
                        analysis = "解析正文",
                        deepSolved = true,
                        imagePaths = listOf(imgFile.absolutePath)
                    )
                )
            )
            val pdfBytes = WrongBookPdfRenderer.render(
                title = "带图导出测试",
                bankName = "带图题库",
                export = export,
                options = PdfExportOptions(),
                sansFont = context.assets.open("pdf/NotoSansSC-Bold.ttf"),
                serifFont = context.assets.open("pdf/NotoSerifSC-Regular.ttf")
            )
            assertTrue(pdfBytes.size > 1024)
            val header = pdfBytes.copyOfRange(0, 5).toString(Charsets.US_ASCII)
            assertTrue(header.startsWith("%PDF-"))
        } finally {
            imgFile.delete()
        }
    }
}
