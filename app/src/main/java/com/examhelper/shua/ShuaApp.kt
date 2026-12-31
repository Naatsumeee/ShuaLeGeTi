package com.examhelper.shua

import android.app.Application
import com.examhelper.shua.data.storage.AppStorage
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import com.examhelper.shua.data.db.AppDatabase
import com.examhelper.shua.data.diagnostics.LocalDiagnostics
import com.examhelper.shua.data.llm.BalanceClient
import com.examhelper.shua.data.llm.AiUsageRecorder
import com.examhelper.shua.data.llm.LlmClient
import com.examhelper.shua.data.pomodoro.AppForegroundTracker
import com.examhelper.shua.data.pomodoro.PomodoroController
import com.examhelper.shua.data.repo.AiPracticeRepository
import com.examhelper.shua.data.repo.BankRepository
import com.examhelper.shua.data.repo.KnowledgeRepository
import com.examhelper.shua.data.repo.LocalDataRepository
import com.examhelper.shua.data.repo.StudyRepository
import com.examhelper.shua.data.settings.SettingsStore

class AppContainer(app: Application) {
    val database: AppDatabase = AppDatabase.get(app)
    val settings: SettingsStore = SettingsStore(app)
    val llmClient: LlmClient = LlmClient(
        usageRecorder = AiUsageRecorder(database.aiUsageDao())::record
    )
    val balanceClient: BalanceClient = BalanceClient()
    val bankRepo: BankRepository = BankRepository(database)
    val studyRepo: StudyRepository = StudyRepository(database, settingsStore = settings)
    val localDataRepo: LocalDataRepository = LocalDataRepository(database, settingsStore = settings)
    val knowledgeRepo: KnowledgeRepository = KnowledgeRepository(database)
    val aiPracticeRepo: AiPracticeRepository = AiPracticeRepository(database)
    val foregroundTracker: AppForegroundTracker = AppForegroundTracker()
    val pomodoroController: PomodoroController = PomodoroController(
        app = app,
        pomodoroDao = database.pomodoroDao(),
        settingsStore = settings,
        foregroundTracker = foregroundTracker
    )
}

class ShuaApp : Application() {
    lateinit var container: AppContainer
        private set

    internal val agreements by lazy {
        com.examhelper.shua.data.analytics.AgreementStore(AppStorage.agreementFile(this))
    }

    internal var existingInstall = false
        private set

    override fun onCreate() {
        super.onCreate()
        val startedAt = System.currentTimeMillis()
        instance = this
        existingInstall = getDatabasePath("shua.db").exists() || runCatching {
            val info = packageManager.getPackageInfo(packageName, 0)
            info.lastUpdateTime > info.firstInstallTime
        }.getOrDefault(false)
        runCatching { LocalDiagnostics.install(this) }
        container = AppContainer(this)
        com.examhelper.shua.data.analytics.UsageTracker.init(this, agreements)
        com.examhelper.shua.ui.sound.SoundFx.init(this)
        registerActivityLifecycleCallbacks(container.foregroundTracker)
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            agreements.loaded.first { it }
            val previouslyAccepted = agreements.valid
            agreements.record.first { agreements.valid }
            if (!previouslyAccepted) com.examhelper.shua.data.analytics.UsageTracker.onAccepted()
            startAuthorizedServices(startedAt, previouslyAccepted)
        }
    }

    private fun startAuthorizedServices(startedAt: Long, previouslyAccepted: Boolean) {
        // 清理过期的临时文件（PDF 落地、拍照输出等），只删过期的，不碰正在跑的任务
        runCatching {
            val app = this
            if (previouslyAccepted) AppStorage.cleanupStale(app)
        }
        // 进程被系统杀掉后，WorkManager 队列里那条导入任务也跟着没了，
        // 但库里的 stage 还停在 INGEST/PARSE → 界面永远显示「解析中」。
        // 启动时补排一次（已解析分块落盘，重排即断点续跑）。
        runCatching {
            val app = this
            Thread {
                com.examhelper.shua.data.importjob.ImportPipelineWorker.reviveStale(app, startedAt)
                com.examhelper.shua.data.knowledge.KnowledgeBuildWorker.reconcileStaleBuilds(app)
                com.examhelper.shua.data.knowledge.AiPracticeGenerateWorker.reconcileStaleSessions(app)
            }.start()
        }
        // 余额快照（每天最多一次）：DeepSeek 没有用量查询接口，「近 N 天消费」只能靠
        // 余额下降量反推。不在这里定期采样的话，快照会只散落在任务前后，
        // 两三天没跑任务的窗口就完全算不出实际消费。
        // 全程 runCatching + 后台线程：采样失败绝不能影响启动。
        runCatching {
            val app = this
            Thread {
                runCatching {
                    val dao = app.container.database.balanceSnapshotDao()
                    val provider = kotlinx.coroutines.runBlocking {
                        app.container.database.providerDao().getPrimary()
                    } ?: return@runCatching
                    kotlinx.coroutines.runBlocking {
                        com.examhelper.shua.data.llm.UsageStats.sample(
                            app.container.balanceClient, dao, provider,
                            minIntervalMs = com.examhelper.shua.data.llm.UsageStats.DAILY_SAMPLE_INTERVAL_MS
                        )
                        com.examhelper.shua.data.llm.UsageStats.purge(dao)
                        com.examhelper.shua.data.llm.UsageStats.purge(app.container.database.aiUsageDao())
                    }
                }
            }.start()
        }
    }

    companion object {
        lateinit var instance: ShuaApp
            private set
    }
}
