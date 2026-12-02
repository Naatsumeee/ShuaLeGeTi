package com.examhelper.shua

import android.content.res.XmlResourceParser
import android.graphics.BitmapFactory
import com.examhelper.shua.ui.settings.ABOUT_ICON_RES
import com.examhelper.shua.ui.settings.SPONSOR_ALIPAY_RES
import com.examhelper.shua.ui.settings.SPONSOR_WECHAT_RES
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class SettingsIconResourceTest {

    @Test
    fun `关于页图标是 Compose 可加载的 vector`() {
        val parser = RuntimeEnvironment.getApplication().resources.getXml(ABOUT_ICON_RES)
        while (parser.eventType != XmlResourceParser.START_TAG) parser.next()

        assertEquals("vector", parser.name)
    }

    @Test
    fun `赞赏码资源可正确解码为位图`() {
        val res = RuntimeEnvironment.getApplication().resources
        listOf(SPONSOR_WECHAT_RES, SPONSOR_ALIPAY_RES).forEach { id ->
            val bmp = BitmapFactory.decodeResource(res, id)
            assertNotNull(bmp)
            assertTrue(bmp.width > 0 && bmp.height > 0)
        }
    }
}
