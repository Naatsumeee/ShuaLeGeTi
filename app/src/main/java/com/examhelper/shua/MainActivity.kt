package com.examhelper.shua

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import com.examhelper.shua.data.update.UpdateChecker
import com.examhelper.shua.data.update.UpdateInfo
import com.examhelper.shua.ui.AppRoot
import com.examhelper.shua.ui.sound.Haptics
import com.examhelper.shua.ui.settings.UpdateAvailableDialog
import com.examhelper.shua.ui.theme.ShuaTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val review = mutableStateOf<String?>(null)
    override fun onResume() {
        super.onResume()
        com.examhelper.shua.data.analytics.UsageTracker.resume()
    }
    override fun onPause() {
        com.examhelper.shua.data.analytics.UsageTracker.pause()
        super.onPause()
    }
    override fun onNewIntent(intent:android.content.Intent) {
        super.onNewIntent(intent)
        review.value=intent.getStringExtra("reviewJob")
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pendingReview", review.value)
        super.onSaveInstanceState(outState)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        review.value = if (savedInstanceState == null) intent.getStringExtra("reviewJob") else savedInstanceState.getString("pendingReview")
        enableEdgeToEdge()
        setContent {
            val settings by remember { ShuaApp.instance.container.settings.settings }
                .collectAsState(initial = com.examhelper.shua.data.settings.AppSettings())
            var updateInfo by remember { mutableStateOf<UpdateInfo?>(null) }
            val uriHandler = LocalUriHandler.current
            // 震动总开关跟设置同步（做题页在判分时同步读取）
            Haptics.setEnabled(settings.hapticEnabled)
            Haptics.setStrength(settings.hapticStrength)
            Haptics.setDuration(settings.hapticDuration)
            com.examhelper.shua.ui.sound.SoundFx.syncConfig(
                enabled = settings.soundEnabled,
                volume = settings.soundVolume,
                studyPack = com.examhelper.shua.ui.sound.SoundPack.fromId(settings.studySoundPack),
                pomodoroPack = com.examhelper.shua.ui.sound.SoundPack.fromId(settings.pomodoroSoundPack)
            )
            ShuaTheme(
                darkTheme = settings.darkMode,
                uiStyle = settings.uiStyle,
                customTheme = if (settings.customThemeEnabled) settings.customTheme else null
            ) {
                val gate = ShuaApp.instance.agreements
                val loaded by gate.loaded.collectAsState()
                val accepted by gate.record.collectAsState()
                if (!loaded) return@ShuaTheme
                if (!com.examhelper.shua.data.analytics.Agreements.valid(accepted)) {
                    com.examhelper.shua.ui.settings.AgreementDialog(this@MainActivity, gate)
                    return@ShuaTheme
                }
                val tracker = com.examhelper.shua.data.analytics.UsageTracker
                val usage by tracker.state.collectAsState()
                val failure by tracker.error.collectAsState()
                if (tracker.policy.available && failure.isEmpty() && usage?.choice == null) {
                    if (usage != null) com.examhelper.shua.ui.settings.UsagePrivacy(first = true)
                    return@ShuaTheme
                }
                LaunchedEffect(Unit) {
                    runCatching { withContext(Dispatchers.IO) { UpdateChecker.latest() } }
                        .getOrNull()
                        ?.takeIf {
                            UpdateChecker.isUpdateAvailable(
                                currentVersion = BuildConfig.VERSION_NAME,
                                currentCode = BuildConfig.VERSION_CODE,
                                latestVersion = it.version,
                                latestCode = it.versionCode
                            )
                        }
                        ?.let { updateInfo = it }
                }
                AppRoot(fontScale = settings.fontScale, uiScale = settings.uiScale,reviewId=review.value,onReviewed={review.value=null})
                updateInfo?.let { info ->
                    UpdateAvailableDialog(
                        info = info,
                        onDismiss = { updateInfo = null },
                        onUpdate = {
                            val target = info.downloadUrl.ifBlank { info.releaseUrl }
                            if (UpdateChecker.startApkDownload(this@MainActivity, target, info.version)) {
                                Toast.makeText(
                                    this@MainActivity,
                                    "已开始下载 Shualegeti-${info.version}.apk，请在通知栏查看",
                                    Toast.LENGTH_SHORT
                                ).show()
                            } else {
                                uriHandler.openUri(target)
                            }
                            updateInfo = null
                        },
                        onFallback = info.fallbackDownloadUrl?.let { url ->
                            {
                                if (UpdateChecker.startApkDownload(this@MainActivity, url, info.version)) {
                                    Toast.makeText(
                                        this@MainActivity,
                                        "已开始下载 Shualegeti-${info.version}.apk，请在通知栏查看",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                } else {
                                    uriHandler.openUri(url)
                                }
                                updateInfo = null
                            }
                        }
                    )
                }
            }
        }
    }
}
