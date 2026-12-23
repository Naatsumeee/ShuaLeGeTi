package com.examhelper.shua

import com.examhelper.shua.data.pomodoro.PomodoroEngine
import com.examhelper.shua.data.pomodoro.WhitelistAppEntry
import com.examhelper.shua.ui.sound.SoundEvent
import com.examhelper.shua.ui.sound.SoundPack
import com.examhelper.shua.ui.sound.SoundSynthesizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

class Round3PomodoroAndSfxTest {

    @Test
    fun `synthesizer generates 25 valid non-silent WAVs for 5 packs and exports preview directory`() {
        val rootDir = File(System.getProperty("user.dir") ?: ".").let { cwd ->
            if (cwd.name == "app") cwd.parentFile ?: cwd else cwd
        }
        val previewBase = File(rootDir, "output/sfx-preview")
        File(previewBase, "crisp_marimba").deleteRecursively()
        var generatedCount = 0

        assertEquals(5, SoundPack.entries.size)
        for (pack in SoundPack.entries) {
            val packDir = File(previewBase, pack.id)
            packDir.mkdirs()
            for (event in SoundEvent.entries) {
                val pcm = SoundSynthesizer.synthesizePcm(pack, event)
                assertTrue("${pack.id}/${event.id} pcm too short", pcm.size > 4000)
                val peak = pcm.maxOf { abs(it.toInt()) }
                assertTrue("${pack.id}/${event.id} appears silent (peak=$peak)", peak > 1000)

                val wav = SoundSynthesizer.synthesizeWav(pack, event)
                assertEquals(44 + pcm.size * 2, wav.size)
                assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
                assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))
                assertEquals("fmt ", String(wav, 12, 4, Charsets.US_ASCII))
                assertEquals("data", String(wav, 36, 4, Charsets.US_ASCII))

                File(packDir, "${event.id}.wav").writeBytes(wav)
                generatedCount++
            }
        }
        assertEquals(25, generatedCount)
    }

    @Test
    fun `sound pack lookup falls back safely after crisp_marimba removal`() {
        assertEquals(SoundPack.GROOVE_SYNTH, SoundPack.fromId("groove_synth"))
        assertEquals(SoundPack.WIND_CHIME, SoundPack.fromId("wind_chime"))
        assertEquals(SoundPack.SHORT_BELL, SoundPack.fromId("crisp_marimba"))
        assertEquals(SoundPack.SHORT_BELL, SoundPack.fromId("unknown_id"))
        assertEquals(SoundPack.SHORT_BELL, SoundPack.fromId(null))
    }

    @Test
    fun `enhanced guard respects self, systemui, and user whitelist`() {
        val self = "com.examhelper.shua"
        val wl = setOf("com.tencent.mm", "com.android.calculator2")
        assertTrue(PomodoroEngine.shouldBypassEnhancedGuard(self, self, wl))
        assertTrue(PomodoroEngine.shouldBypassEnhancedGuard("com.android.systemui", self, wl))
        assertTrue(PomodoroEngine.shouldBypassEnhancedGuard("com.tencent.mm", self, wl))
        assertFalse(PomodoroEngine.shouldBypassEnhancedGuard("com.ss.android.ugc.aweme", self, wl))
        assertFalse(PomodoroEngine.shouldBypassEnhancedGuard(null, self, wl))
    }

    @Test
    fun `whitelist picker exposes system launcher by default and searches hidden system apps`() {
        val apps = listOf(
            WhitelistAppEntry("com.tencent.mm", "微信", isHomeLauncher = false, isSystemApp = false, hasLauncherEntry = true),
            WhitelistAppEntry("com.miui.home", "系统桌面", isHomeLauncher = true, isSystemApp = true, hasLauncherEntry = false),
            WhitelistAppEntry("com.android.settings", "设置", isHomeLauncher = false, isSystemApp = true, hasLauncherEntry = true),
            WhitelistAppEntry("com.android.incallui", "电话界面", isHomeLauncher = false, isSystemApp = true, hasLauncherEntry = false)
        )

        // 默认视图：系统桌面排在最前（未选前），无桌面图标的底层系统应用暂隐藏
        val defaultList = PomodoroEngine.filterAndSortWhitelistApps(apps, emptySet(), "", showAllSystem = false)
        assertEquals(listOf("com.miui.home", "com.tencent.mm", "com.android.settings"), defaultList.map { it.packageName })

        // 搜索时无需打开开关也能直接检索系统应用和包名
        val searchHome = PomodoroEngine.filterAndSortWhitelistApps(apps, emptySet(), "桌面", showAllSystem = false)
        assertEquals(listOf("com.miui.home"), searchHome.map { it.packageName })
        val searchHiddenSys = PomodoroEngine.filterAndSortWhitelistApps(apps, emptySet(), "incallui", showAllSystem = false)
        assertEquals(listOf("com.android.incallui"), searchHiddenSys.map { it.packageName })

        // 开启显示全部系统应用时完整露出
        val allSys = PomodoroEngine.filterAndSortWhitelistApps(apps, setOf("com.android.settings"), "", showAllSystem = true)
        assertEquals(4, allSys.size)
        assertEquals("com.android.settings", allSys.first().packageName)
        assertEquals("com.miui.home", allSys[1].packageName)
    }

    @Test
    fun `enhanced guard watchdog tracks home to non-whitelisted app transition without losing state`() {
        val self = "com.examhelper.shua"
        val wl = setOf("com.miui.home")

        // 1. 切回系统桌面 -> 命中白名单，放行
        var observed = PomodoroEngine.resolveObservedForegroundPackage(null, "com.miui.home")
        assertEquals("com.miui.home", observed)
        assertTrue(PomodoroEngine.shouldBypassEnhancedGuard(observed, self, wl))

        // 2. 在桌面停留较久，窗口内无新 ACTIVITY_RESUMED 事件 -> 沿用上一次包名，不误拉回
        observed = PomodoroEngine.resolveObservedForegroundPackage(observed, null)
        assertEquals("com.miui.home", observed)
        assertTrue(PomodoroEngine.shouldBypassEnhancedGuard(observed, self, wl))

        // 3. 从桌面打开未在白名单的 App -> 立即识别为非白名单并触发拉回
        observed = PomodoroEngine.resolveObservedForegroundPackage(observed, "com.ss.android.ugc.aweme")
        assertEquals("com.ss.android.ugc.aweme", observed)
        assertFalse(PomodoroEngine.shouldBypassEnhancedGuard(observed, self, wl))
    }
}
