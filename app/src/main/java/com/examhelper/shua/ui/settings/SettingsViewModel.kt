package com.examhelper.shua.ui.settings

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.examhelper.shua.ShuaApp
import com.examhelper.shua.data.db.LlmProvider
import com.examhelper.shua.data.llm.BalanceClient
import com.examhelper.shua.data.llm.LlmClient
import com.examhelper.shua.data.repo.LocalDataRepository
import com.examhelper.shua.data.settings.OcrEngine
import com.examhelper.shua.data.settings.SettingsStore
import com.examhelper.shua.data.ocr.RapidOcrRuntimeGuard
import com.examhelper.shua.data.update.UpdateChecker
import com.examhelper.shua.data.update.UpdateInfo
import com.examhelper.shua.ui.sound.Haptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsViewModel(
    application: Application
) : AndroidViewModel(application) {

    private val container = (application as ShuaApp).container
    private val db = container.database
    private val settingsStore: SettingsStore = container.settings
    private val llmClient: LlmClient = container.llmClient
    private val balanceClient: BalanceClient = container.balanceClient
    private val localDataRepo: LocalDataRepository = container.localDataRepo

    val providers: StateFlow<List<LlmProvider>> =
        db.providerDao().observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    data class UiState(
        val ocrEngine: String = OcrEngine.RAPID_OCR,
        val rapidOcrConcurrency: Int = 1,
        val ocrTier: com.examhelper.shua.data.ocr.OcrTier = com.examhelper.shua.data.ocr.OcrTier.PRECISE,
        val rapidOcrInterrupted: Boolean = false,
        val speedSeconds: Int = 2,
        val sanShengLiuBu: Boolean = false,
        val parseConcurrency: Int = 4,
        val fontScale: Float = 1.0f,
        val uiScale: Float = 1.0f,
        val hapticEnabled: Boolean = true,
        val hapticStrength: Int = 3,
        val hapticDuration: Int = 3,
        val streakRewardEnabled: Boolean = true,
        val soundEnabled: Boolean = true,
        val soundVolume: Float = 0.75f,
        val studySoundPack: com.examhelper.shua.ui.sound.SoundPack = com.examhelper.shua.ui.sound.SoundPack.SHORT_BELL,
        val pomodoroSoundPack: com.examhelper.shua.ui.sound.SoundPack = com.examhelper.shua.ui.sound.SoundPack.GROOVE_SYNTH,
        val darkMode: Boolean? = null,
        val uiStyle: com.examhelper.shua.ui.theme.UiStyle = com.examhelper.shua.ui.theme.UiStyle.WARM_PAPER,
        val customThemeEnabled: Boolean = false,
        val customThemeName: String? = null,
        val customParsePrompt: String = "",
        val customAnswerPrompt: String = "",
        val reasoningEffort: com.examhelper.shua.data.llm.ReasoningEffort = com.examhelper.shua.data.llm.ReasoningEffort.LOW,
        val showKnowledgeTab: Boolean = false
    )

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui

    /** 数据管理操作的一次性反馈（toast 用） */
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    data class PendingRestore(
        val uri: Uri,
        val preview: LocalDataRepository.RestorePreview,
        val restoring: Boolean = false
    )

    private val _pendingRestore = MutableStateFlow<PendingRestore?>(null)
    val pendingRestore: StateFlow<PendingRestore?> = _pendingRestore

    fun consumeMessage() {
        _message.value = null
    }

    init {
        _ui.value = _ui.value.copy(
            rapidOcrInterrupted = RapidOcrRuntimeGuard.consumeInterrupted(getApplication())
        )
        viewModelScope.launch {
            settingsStore.settings.collect {
                _ui.value = UiState(
                    ocrEngine = it.ocrEngine,
                    rapidOcrConcurrency = it.rapidOcrConcurrency,
                    ocrTier = it.ocrTier,
                    rapidOcrInterrupted = _ui.value.rapidOcrInterrupted,
                    speedSeconds = it.speedModeSeconds,
                    sanShengLiuBu = it.sanShengLiuBu,
                    parseConcurrency = it.parseConcurrency,
                    fontScale = it.fontScale,
                    uiScale = it.uiScale,
                    hapticEnabled = it.hapticEnabled,
                    hapticStrength = it.hapticStrength,
                    hapticDuration = it.hapticDuration,
                    streakRewardEnabled = it.streakRewardEnabled,
                    soundEnabled = it.soundEnabled,
                    soundVolume = it.soundVolume,
                    studySoundPack = com.examhelper.shua.ui.sound.SoundPack.fromId(it.studySoundPack),
                    pomodoroSoundPack = com.examhelper.shua.ui.sound.SoundPack.fromId(it.pomodoroSoundPack),
                    darkMode = it.darkMode,
                    uiStyle = it.uiStyle,
                    customThemeEnabled = it.customThemeEnabled,
                    customThemeName = it.customTheme?.name,
                    customParsePrompt = it.customParsePrompt,
                    customAnswerPrompt = it.customAnswerPrompt,
                    reasoningEffort = it.reasoningEffort,
                    showKnowledgeTab = it.showKnowledgeTab
                )
                Haptics.setEnabled(it.hapticEnabled)
                Haptics.setStrength(it.hapticStrength)
                Haptics.setDuration(it.hapticDuration)
                com.examhelper.shua.ui.sound.SoundFx.syncConfig(
                    enabled = it.soundEnabled,
                    volume = it.soundVolume,
                    studyPack = com.examhelper.shua.ui.sound.SoundPack.fromId(it.studySoundPack),
                    pomodoroPack = com.examhelper.shua.ui.sound.SoundPack.fromId(it.pomodoroSoundPack)
                )
            }
        }
    }

    fun setOcrEngine(v: String) = viewModelScope.launch { settingsStore.setOcrEngine(v) }
    fun setOcrTier(v: com.examhelper.shua.data.ocr.OcrTier) { viewModelScope.launch { settingsStore.setOcrTier(v) } }
    fun setRapidOcrConcurrency(v: Int) =
        viewModelScope.launch { settingsStore.setRapidOcrConcurrency(v) }
    fun clearRapidOcrInterrupted() {
        RapidOcrRuntimeGuard.clearFailure(getApplication())
        _ui.value = _ui.value.copy(rapidOcrInterrupted = false)
    }
    fun setSpeedSeconds(v: Int) = viewModelScope.launch { settingsStore.setSpeedSeconds(v) }
    fun setSanShengLiuBu(v: Boolean) = viewModelScope.launch { settingsStore.setSanShengLiuBu(v) }
    fun setParseConcurrency(v: Int) = viewModelScope.launch { settingsStore.setParseConcurrency(v) }
    fun setFontScale(v: Float) = viewModelScope.launch { settingsStore.setFontScale(v) }
    fun setUiScale(v: Float) = viewModelScope.launch { settingsStore.setUiScale(v) }
    fun setCustomParsePrompt(v: String) = viewModelScope.launch { settingsStore.setCustomParsePrompt(v) }
    fun setCustomAnswerPrompt(v: String) = viewModelScope.launch { settingsStore.setCustomAnswerPrompt(v) }

    /** 深度解题 / 补全解析的思考强度（导入解析固定 Off，不读这里） */
    fun setReasoningEffort(v: com.examhelper.shua.data.llm.ReasoningEffort) =
        viewModelScope.launch { settingsStore.setReasoningEffort(v) }

    // ---- 震动 / 暗黑模式 ----

    fun setHapticEnabled(v: Boolean) = viewModelScope.launch {
        settingsStore.setHapticEnabled(v)
        Haptics.setEnabled(v)
        if (v) Haptics.ok() // 打开时给一次触感试听
    }

    /**
     * 强度 1-10：只写振幅，预览震动由设置页的滑块（每跨一档）触发，
     * 这里不再额外震 —— 否则拖一次滑块会连成一片「嗡嗡」。
     */
    fun setHapticStrength(v: Int) {
        Haptics.setStrength(v)
        viewModelScope.launch { settingsStore.setHapticStrength(v) }
    }

    /** 时长 1-5：只写毫秒，预览同样交给设置页滑块 */
    fun setHapticDuration(v: Int) {
        Haptics.setDuration(v)
        viewModelScope.launch { settingsStore.setHapticDuration(v) }
    }

    fun setStreakRewardEnabled(v: Boolean) =
        viewModelScope.launch { settingsStore.setStreakRewardEnabled(v) }

    fun setSoundEnabled(v: Boolean) = viewModelScope.launch {
        settingsStore.setSoundEnabled(v)
        val cur = _ui.value
        com.examhelper.shua.ui.sound.SoundFx.syncConfig(v, cur.soundVolume, cur.studySoundPack, cur.pomodoroSoundPack)
        if (v) com.examhelper.shua.ui.sound.SoundFx.preview(cur.studySoundPack, com.examhelper.shua.ui.sound.SoundEvent.CORRECT, cur.soundVolume)
    }

    fun setSoundVolume(v: Float) {
        val clamped = v.coerceIn(0.1f, 1.0f)
        val cur = _ui.value
        com.examhelper.shua.ui.sound.SoundFx.syncConfig(cur.soundEnabled, clamped, cur.studySoundPack, cur.pomodoroSoundPack)
        viewModelScope.launch { settingsStore.setSoundVolume(clamped) }
    }

    fun setStudySoundPack(pack: com.examhelper.shua.ui.sound.SoundPack) {
        val cur = _ui.value
        com.examhelper.shua.ui.sound.SoundFx.syncConfig(cur.soundEnabled, cur.soundVolume, pack, cur.pomodoroSoundPack)
        com.examhelper.shua.ui.sound.SoundFx.preview(pack, com.examhelper.shua.ui.sound.SoundEvent.CORRECT, cur.soundVolume)
        viewModelScope.launch { settingsStore.setStudySoundPack(pack.id) }
    }

    fun setPomodoroSoundPack(pack: com.examhelper.shua.ui.sound.SoundPack) {
        val cur = _ui.value
        com.examhelper.shua.ui.sound.SoundFx.syncConfig(cur.soundEnabled, cur.soundVolume, cur.studySoundPack, pack)
        com.examhelper.shua.ui.sound.SoundFx.preview(pack, com.examhelper.shua.ui.sound.SoundEvent.POMODORO_FOCUS_END, cur.soundVolume)
        viewModelScope.launch { settingsStore.setPomodoroSoundPack(pack.id) }
    }

    fun previewSound(pack: com.examhelper.shua.ui.sound.SoundPack, event: com.examhelper.shua.ui.sound.SoundEvent) {
        com.examhelper.shua.ui.sound.SoundFx.preview(pack, event, _ui.value.soundVolume)
    }

    /** null = 跟随系统；true/false = 强制橄榄夜读 / 暖纸 */
    fun setDarkMode(v: Boolean?) = viewModelScope.launch { settingsStore.setDarkMode(v) }
    fun setUiStyle(v: com.examhelper.shua.ui.theme.UiStyle) = viewModelScope.launch { settingsStore.setUiStyle(v) }
    fun setShowKnowledgeTab(v: Boolean) = viewModelScope.launch { settingsStore.setShowKnowledgeTab(v) }

    // ---- 本地学习数据管理 ----

    /** 导出文件建议名（日期戳） */
    fun suggestedFileName(): String = localDataRepo.suggestedFileName()

    fun exportShuaPackage(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            runCatching { localDataRepo.exportShuaPackage(getApplication(), uri) }
                .onSuccess { s ->
                    _message.value =
                        "已导出 ${s.banks} 个题库 / ${s.questions} 题：作答 ${s.attempts} · 错题 ${s.wrong} · 收藏 ${s.favorites} · 斩题 ${s.kills}"
                }
                .onFailure { _message.value = "导出失败：${it.message?.take(80)}" }
        }
    }

    fun inspectShuaPackage(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            runCatching { localDataRepo.inspectShuaPackage(getApplication(), uri) }
                .onSuccess { preview ->
                    _pendingRestore.value = PendingRestore(uri = uri, preview = preview)
                }
                .onFailure {
                    _message.value = "备份校验失败：${it.message?.take(90) ?: "文件格式无效"}"
                }
        }
    }

    fun dismissPendingRestore() {
        if (_pendingRestore.value?.restoring == true) return
        _pendingRestore.value = null
    }

    fun confirmImportShuaPackage() {
        val pending = _pendingRestore.value ?: return
        if (pending.restoring) return
        _pendingRestore.value = pending.copy(restoring = true)
        viewModelScope.launch {
            runCatching { localDataRepo.importShuaPackage(getApplication(), pending.uri) }
                .onSuccess { s ->
                    _pendingRestore.value = null
                    _message.value =
                        "已恢复 ${s.banks} 个题库 / ${s.questions} 题：作答 ${s.attempts} · 错题 ${s.wrong} · 收藏 ${s.favorites} · 斩题 ${s.kills}"
                }
                .onFailure {
                    _pendingRestore.value = null
                    _message.value = "恢复失败：${it.message?.take(90) ?: "未知错误"}"
                }
        }
    }

    fun clearFavorites() = viewModelScope.launch {
        val n = localDataRepo.clearFavorites()
        _message.value = if (n > 0) "已清空收藏夹（$n 条）" else "收藏夹本来就是空的"
    }

    fun resetStudyProgress() = viewModelScope.launch {
        val n = localDataRepo.resetStudyProgress()
        _message.value = if (n > 0) "已重置刷题进度（$n 条进度记录）" else "没有可重置的进度"
    }

    // ---- 模型管理 ----

    fun saveProvider(provider: LlmProvider) = viewModelScope.launch {
        if (provider.id == 0L) {
            val id = db.providerDao().insert(provider)
            // 第一个添加的模型自动设为主部
            if (db.providerDao().getPrimary() == null) {
                db.providerDao().update(provider.copy(id = id, isPrimary = true))
            }
        } else {
            db.providerDao().update(provider)
        }
    }

    fun setPrimary(id: Long) = viewModelScope.launch {
        db.providerDao().clearPrimary()
        db.providerDao().getById(id)?.let { db.providerDao().update(it.copy(isPrimary = true)) }
    }

    fun deleteProvider(id: Long) = viewModelScope.launch { db.providerDao().deleteById(id) }

    fun toggleEnabled(provider: LlmProvider) = viewModelScope.launch {
        db.providerDao().update(provider.copy(enabled = !provider.enabled))
    }

    data class TestResult(val providerId: Long, val testing: Boolean, val ok: Boolean?, val message: String?)

    private val _test = MutableStateFlow<TestResult?>(null)
    val test: StateFlow<TestResult?> = _test

    fun testConnection(provider: LlmProvider) {
        _test.value = TestResult(provider.id, testing = true, ok = null, message = null)
        viewModelScope.launch {
            val r = llmClient.testConnection(provider)
            _test.value = TestResult(
                provider.id,
                testing = false,
                ok = r.isSuccess,
                message = r.fold({ "连通正常: $it" }, { it.message?.take(120) })
            )
        }
    }

    // ---- 账户余额（DeepSeek 官方接口） ----

    data class BalanceState(
        val loading: Boolean = false,
        val text: String? = null,
        val ok: Boolean? = null
    )

    private val _balance = MutableStateFlow(BalanceState())
    val balance: StateFlow<BalanceState> = _balance

    /**
     * 查询账户余额。只对 DeepSeek 官方端点有效 —— 中转站没有 /user/balance 路由。
     * 优先用主部模型，没有主部就用第一个启用的模型。
     */
    fun refreshBalance() {
        val list = providers.value
        val provider = list.firstOrNull { it.isPrimary && it.enabled }
            ?: list.firstOrNull { it.enabled }
        if (provider == null) {
            _balance.value = BalanceState(text = "还没有启用任何模型", ok = false)
            return
        }
        if (!balanceClient.supports(provider)) {
            _balance.value = BalanceState(
                text = "当前模型「${provider.name.ifBlank { provider.model }}」用的是第三方端点，官方不提供余额查询；成本行按本地 token 统计估算",
                ok = null
            )
            return
        }
        _balance.value = BalanceState(loading = true)
        viewModelScope.launch {
            balanceClient.fetch(provider).fold(
                onSuccess = { b ->
                    val info = b.primary
                    _balance.value = if (info == null) {
                        BalanceState(text = "余额接口返回空数据", ok = false)
                    } else {
                        BalanceState(
                            text = "余额 ${info.totalBalance} ${info.currency}" +
                                "（充值 ${info.toppedUpBalance} + 赠送 ${info.grantedBalance}）",
                            ok = b.isAvailable
                        )
                    }
                },
                onFailure = {
                    _balance.value = BalanceState(
                        text = "查询失败：${it.message?.take(90)}",
                        ok = false
                    )
                }
            )
        }
    }

    data class UsageState(
        val loading: Boolean = false,
        val window: com.examhelper.shua.data.llm.UsageStats.Window? = null,
        val error: String? = null
    )

    private val _usage = MutableStateFlow(UsageState())
    val usage: StateFlow<UsageState> = _usage

    data class UpdateState(
        val checking: Boolean = false,
        val info: UpdateInfo? = null
    )

    private val _update = MutableStateFlow(UpdateState())
    val update: StateFlow<UpdateState> = _update

    fun checkUpdate() {
        if (_update.value.checking) return
        _update.value = UpdateState(checking = true)
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { UpdateChecker.latest() } }.fold(
                onSuccess = { info ->
                    _update.value = UpdateState(checking = false)
                    if (
                        UpdateChecker.isUpdateAvailable(
                            currentVersion = com.examhelper.shua.BuildConfig.VERSION_NAME,
                            currentCode = com.examhelper.shua.BuildConfig.VERSION_CODE,
                            latestVersion = info.version,
                            latestCode = info.versionCode
                        )
                    ) {
                        _update.value = UpdateState(info = info)
                    } else {
                        _message.value = "当前已是最新版本"
                    }
                },
                onFailure = { error ->
                    _update.value = UpdateState(checking = false)
                    _message.value = UpdateChecker.errorMessage(error)
                }
            )
        }
    }

    fun dismissUpdate() {
        _update.value = UpdateState()
    }

    /**
     * 统计近 [days] 天用量。
     *
     * 先补采一次余额快照（节流 30 分钟），这样「刚用完就来查」也能拿到最新的基准点，
     * 不会因为缺一次采样而算不出实际消费。
     */
    fun loadUsage(days: Int) {
        val list = providers.value
        val provider = list.firstOrNull { it.isPrimary && it.enabled }
            ?: list.firstOrNull { it.enabled }
        if (provider == null) {
            _usage.value = UsageState(error = "还没有启用任何模型")
            return
        }
        _usage.value = _usage.value.copy(loading = true, error = null)
        viewModelScope.launch {
            // 补采一次快照（内部会节流，不会每次都真打接口）
            runCatching {
                com.examhelper.shua.data.llm.UsageStats.sample(
                    balanceClient, db.balanceSnapshotDao(), provider
                )
            }
            val window = runCatching {
                com.examhelper.shua.data.llm.UsageStats.compute(
                    snapshotDao = db.balanceSnapshotDao(),
                    aiUsageDao = db.aiUsageDao(),
                    providerId = provider.id,
                    days = days,
                    model = provider.model
                )
            }
            _usage.value = window.fold(
                onSuccess = { UsageState(window = it) },
                onFailure = { UsageState(error = "统计失败：${it.message?.take(80)}") }
            )
        }
    }

    /** 用系统浏览器打开项目页 / 反馈邮箱 */    fun openUrl(url: String) {
        runCatching {
            val ctx = getApplication<Application>()
            val intent = if (url.startsWith("mailto:")) {
                Intent(Intent.ACTION_SENDTO, Uri.parse(url))
            } else {
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
        }.onFailure { _message.value = "没有可打开该链接的应用" }
    }
}
