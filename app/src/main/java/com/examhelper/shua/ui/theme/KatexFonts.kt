package com.examhelper.shua.ui.theme

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.examhelper.shua.R

/**
 * KaTeX 核心数学字体族（MIT 许可，随 APK 打包约 223 KB）。
 * 数字/运算符/函数名走正体 Main，变量字母走 MathItalic，黑板粗体走 Ams。
 */
object KatexFonts {
    val Main = FontFamily(
        Font(R.font.katex_main_regular, FontWeight.Normal, FontStyle.Normal),
        Font(R.font.katex_main_bold, FontWeight.Bold, FontStyle.Normal)
    )
    val MathItalic = FontFamily(
        Font(R.font.katex_math_italic, FontWeight.Normal, FontStyle.Italic),
        Font(R.font.katex_math_italic, FontWeight.Normal, FontStyle.Normal)
    )
    val Ams = FontFamily(
        Font(R.font.katex_ams_regular, FontWeight.Normal, FontStyle.Normal)
    )
    val Size1 = FontFamily(
        Font(R.font.katex_size1_regular, FontWeight.Normal, FontStyle.Normal)
    )
    val Size2 = FontFamily(
        Font(R.font.katex_size2_regular, FontWeight.Normal, FontStyle.Normal)
    )
}
