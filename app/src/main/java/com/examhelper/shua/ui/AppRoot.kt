package com.examhelper.shua.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.runtime.remember
import com.examhelper.shua.ShuaApp
import com.examhelper.shua.data.settings.AppSettings
import com.examhelper.shua.ui.knowledge.KnowledgeDetailScreen
import com.examhelper.shua.ui.knowledge.KnowledgeListScreen
import com.examhelper.shua.ui.practice.AiPracticeReportScreen
import com.examhelper.shua.ui.practice.AiPracticeSessionScreen
import com.examhelper.shua.ui.practice.AiPracticeSetupScreen
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import com.examhelper.shua.data.diagnostics.DiagnosticEvent
import com.examhelper.shua.data.diagnostics.LocalDiagnostics
import com.examhelper.shua.ui.settings.DiagnosticsScreen
import coil.compose.AsyncImage
import com.examhelper.shua.data.storage.ThemeAssetStore
import com.examhelper.shua.ui.pomodoro.PomodoroDialog
import com.examhelper.shua.ui.pomodoro.PomodoroInAppFloatingOrb
import com.examhelper.shua.ui.settings.AppearanceScreen
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.examhelper.shua.data.db.StudyMode
import com.examhelper.shua.ui.bank.AiBankFolderScreen
import com.examhelper.shua.ui.bank.BankDetailScreen
import com.examhelper.shua.ui.bank.BankListScreen
import com.examhelper.shua.ui.bank.ImportTextScreen
import com.examhelper.shua.ui.editor.EditorScreen
import com.examhelper.shua.ui.exam.ExamReportScreen
import com.examhelper.shua.ui.exam.ExamScreen
import com.examhelper.shua.ui.generate.GenerateScreen
import com.examhelper.shua.ui.import_.ImportScreen
import com.examhelper.shua.ui.maintenance.MaintenanceSetupScreen
import com.examhelper.shua.ui.question.SingleQuestionScreen
import com.examhelper.shua.ui.search.SearchScreen
import com.examhelper.shua.ui.settings.SettingsScreen
import com.examhelper.shua.ui.stats.StatsScreen
import com.examhelper.shua.ui.study.StudyScreen
import com.examhelper.shua.ui.study.StudySetupScreen
import com.examhelper.shua.ui.theme.DockTab
import com.examhelper.shua.ui.theme.shuaColors
import com.examhelper.shua.ui.theme.LiquidDock
import com.examhelper.shua.ui.wrongbook.WrongBookScreen
import com.examhelper.shua.ui.wrongbook.WrongBookPdfExportScreen

object Routes {
    const val BANKS = "banks"
    const val WRONGBOOK = "wrongbook"
    const val STATS = "stats"
    const val SETTINGS = "settings"
    const val APPEARANCE = "appearance"
    const val DIAGNOSTICS = "diagnostics"
    const val IMPORT_TEXT = "import_text"
    const val IMPORT_FILE = "import_file?jobId={jobId}&targetBankId={targetBankId}&insertAt={insertAt}&insertChapter={insertChapter}"
    const val GENERATE = "generate/{bankId}"
    const val SEARCH = "search"
    const val BANK_DETAIL = "bank/{bankId}?allGroup={allGroup}"
    const val BANK_NOTES = "bank_notes/{bankId}?allGroup={allGroup}"
    const val STUDY_SETUP = "study_setup/{bankId}/{mode}?allGroup={allGroup}"
    const val STUDY = "study/{bankId}/{mode}?filter={filter}"
    const val EXAM = "exam/{bankId}?filter={filter}&count={count}"
    const val EXAM_REPORT = "exam_report/{runId}"
    /**
     * 单题查看页：测试报告与错题本共用。
     *
     * runId 为空表示「不是从测试报告进来的」，页面底部按钮显示「返回错题本」。
     * 用 query 参数而不是路径段，是因为空字符串没法作为可选路径段。
     */
    const val SINGLE_QUESTION = "single_question/{questionId}?runId={runId}"
    const val EDITOR = "editor/{bankId}?queueIds={queueIds}&queueIndex={queueIndex}"
    const val MAINTENANCE = "maintenance/{kind}?ids={ids}"
    const val PDF_EXPORT = "pdf_export/{source}"
    const val KNOWLEDGE_TAB = "knowledge_tab"
    const val KNOWLEDGE_LIST = "knowledge_list?bankId={bankId}"
    const val KNOWLEDGE_DETAIL = "knowledge/{kbId}?graph={graph}&highlight={highlight}"
    const val AI_PRACTICE_SETUP = "ai_practice_setup?kbId={kbId}&nodeIds={nodeIds}"
    const val AI_PRACTICE_SESSION = "ai_practice_session/{sessionId}"
    const val AI_PRACTICE_REPORT = "ai_practice_report/{sessionId}"
    const val AI_BANK_FOLDER = "ai_bank_folder?category={category}"

    fun importFile(
        jobId: String? = null,
        targetBankId: Long? = null,
        insertAt: Int? = null,
        insertChapter: String? = null
    ): String {
        val query = buildList {
            jobId?.let { add("jobId=$it") }
            targetBankId?.let { add("targetBankId=$it") }
            insertAt?.let { add("insertAt=$it") }
            insertChapter?.takeIf { it.isNotBlank() }?.let { add("insertChapter=${Uri.encode(it)}") }
        }
        return "import_file" + query.takeIf { it.isNotEmpty() }?.joinToString("&", prefix = "?").orEmpty()
    }
    fun bankDetail(bankId: Long, allGroup: Boolean = false) = "bank/$bankId" + (if (allGroup) "?allGroup=true" else "")
    fun bankNotes(bankId: Long, allGroup: Boolean = false) = "bank_notes/$bankId" + (if (allGroup) "?allGroup=true" else "")
    fun generate(bankId: Long) = "generate/$bankId"
    fun maintenance(kind: String, ids: List<Long>) = "maintenance/$kind?ids=${ids.joinToString(",")}"
    fun pdfExport(source: com.examhelper.shua.data.model.PdfExportSource) = "pdf_export/${source.name}"
    fun editor(bankId: Long, queueIds: List<Long> = emptyList(), queueIndex: Int = -1) = "editor/$bankId" + (if (queueIds.isEmpty()) "" else "?queueIds=${queueIds.joinToString(",")}&queueIndex=$queueIndex")
    fun studySetup(bankId: Long, mode: StudyMode, allGroup: Boolean = false) = "study_setup/$bankId/${mode.name}" + (if (allGroup) "?allGroup=true" else "")
    fun study(bankId: Long, mode: StudyMode, filterJson: String? = null) =
        "study/$bankId/${mode.name}" + (filterJson?.let { "?filter=${Uri.encode(it)}" } ?: "")
    fun exam(bankId: Long, filterJson: String? = null, count: Int) =
        "exam/$bankId?count=$count" + (filterJson?.let { "&filter=${Uri.encode(it)}" } ?: "")

    /** 单题查看页；runId 非空表示从测试报告进入（决定底部按钮文案） */
    fun singleQuestion(questionId: Long, runId: String? = null) =
        "single_question/$questionId" + (runId?.let { "?runId=${Uri.encode(it)}" } ?: "")

    fun knowledgeList(bankId: Long? = null) =
        "knowledge_list" + (bankId?.let { "?bankId=$it" } ?: "")

    fun knowledgeDetail(kbId: Long, graph: Boolean = false, highlightIds: List<Long> = emptyList()): String {
        val parts = buildList {
            if (graph) add("graph=true")
            if (highlightIds.isNotEmpty()) add("highlight=${highlightIds.joinToString(",")}")
        }
        return "knowledge/$kbId" + parts.takeIf { it.isNotEmpty() }?.joinToString("&", prefix = "?").orEmpty()
    }

    fun aiPracticeSetup(kbId: Long? = null, nodeIds: List<Long> = emptyList()): String {
        val parts = buildList {
            kbId?.let { add("kbId=$it") }
            if (nodeIds.isNotEmpty()) add("nodeIds=${nodeIds.joinToString(",")}")
        }
        return "ai_practice_setup" + parts.takeIf { it.isNotEmpty() }?.joinToString("&", prefix = "?").orEmpty()
    }

    fun aiPracticeSession(sessionId: String) = "ai_practice_session/$sessionId"
    fun aiPracticeReport(sessionId: String) = "ai_practice_report/$sessionId"
    fun aiBankFolder(category: String? = null) =
        "ai_bank_folder" + (category?.let { "?category=${Uri.encode(it)}" } ?: "")
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val baseTabs = listOf(
    Tab(Routes.BANKS, "题库", Icons.Filled.Folder),
    Tab(Routes.WRONGBOOK, "错题本", Icons.Filled.Warning),
    Tab(Routes.STATS, "统计", Icons.Filled.BarChart),
    Tab(Routes.SETTINGS, "设置", Icons.Filled.Settings)
)

private val withKnowledgeTabs = listOf(
    Tab(Routes.BANKS, "题库", Icons.Filled.Folder),
    Tab(Routes.KNOWLEDGE_TAB, "知识库", Icons.Filled.Hub),
    Tab(Routes.WRONGBOOK, "错题本", Icons.Filled.Warning),
    Tab(Routes.STATS, "统计", Icons.Filled.BarChart),
    Tab(Routes.SETTINGS, "设置", Icons.Filled.Settings)
)

/**
 * 底部 iOS 悬浮 Dock：毛玻璃胶囊 + 阴影 + 舒适圆角，逐项弹性放大选中态。
 * 距屏幕底部留 max(14dp, 手势条安全区)。
 */
@Composable
private fun FloatingDock(tabs: List<DockTab>, currentRoute: String?, onSelect: (String) -> Unit) {
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LiquidDock(
        tabs = tabs,
        currentRoute = currentRoute,
        bottomInset = navInset,
        onSelect = onSelect
    )
}

@Composable
fun AppRoot(fontScale: Float = 1f, uiScale: Float = 1f, reviewId:String?=null,onReviewed:()->Unit={}) {
    val density = LocalDensity.current
    val effectiveScale = uiScale.coerceIn(0.8f, 1.25f)
    val settings by remember { ShuaApp.instance.container.settings.settings }
        .collectAsState(initial = AppSettings())
    val activeTabs = if (settings.showKnowledgeTab) withKnowledgeTabs else baseTabs
    val activeDockTabs = remember(activeTabs) { activeTabs.map { DockTab(it.route, it.label, it.icon) } }
    val activeRoutes = remember(activeTabs) { activeTabs.map { it.route } }

    CompositionLocalProvider(
        LocalDensity provides Density(density.density * effectiveScale, fontScale)
    ) {
        val navController = rememberNavController()
        androidx.compose.runtime.LaunchedEffect(reviewId) {
            if(reviewId!=null && reviewId.matches(Regex("[a-zA-Z0-9_-]{1,64}"))) {
                if(ShuaApp.instance.container.database.importJobDao().getById(reviewId)!=null)
                    navController.navigate(Routes.importFile(reviewId))
                onReviewed()
            }
        }
        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = backStackEntry?.destination?.route
        androidx.compose.runtime.LaunchedEffect(currentRoute) {
            val feature = when (currentRoute) {
                Routes.WRONGBOOK -> "wrong"
                Routes.IMPORT_TEXT, Routes.IMPORT_FILE -> "import"
                Routes.KNOWLEDGE_TAB, Routes.KNOWLEDGE_LIST, Routes.KNOWLEDGE_DETAIL -> "knowledge"
                Routes.BANK_NOTES -> "notes"
                Routes.PDF_EXPORT -> "pdf"
                Routes.GENERATE -> "generate"
                else -> null
            }
            if (feature != null) com.examhelper.shua.data.analytics.UsageTracker.feature(feature)
        }
        val configuration = LocalConfiguration.current
        androidx.compose.runtime.LaunchedEffect(configuration, effectiveScale, fontScale) {
            LocalDiagnostics.recordLayout(
                (configuration.screenWidthDp / effectiveScale).toInt(),
                (configuration.screenHeightDp / effectiveScale).toInt(),
                fontScale
            )
        }
        if (currentRoute == Routes.STUDY) {
            androidx.compose.runtime.DisposableEffect(backStackEntry?.id) {
                LocalDiagnostics.record(DiagnosticEvent.STUDY_SCREEN_OPENED)
                onDispose { LocalDiagnostics.record(DiagnosticEvent.STUDY_SCREEN_CLOSED) }
            }
        }
        val showBottomBar = currentRoute in activeRoutes
        val lastNavEntryId = remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
        val lastNavRoute = remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
        androidx.compose.runtime.LaunchedEffect(backStackEntry?.id) {
            val id = backStackEntry?.id ?: return@LaunchedEffect
            val prevId = lastNavEntryId.value
            val prevRoute = lastNavRoute.value
            lastNavEntryId.value = id
            lastNavRoute.value = currentRoute
            if (prevId != null && prevId != id) {
                val delayMs = if (isTabToTab(prevRoute, currentRoute, activeRoutes)) 155L else 220L
                kotlinx.coroutines.delay(delayMs)
                com.examhelper.shua.ui.sound.Haptics.settle()
            }
        }
        val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val overlayHost = remember { RootOverlayHost() }
        val pomodoroController = remember { ShuaApp.instance.container.pomodoroController }
        val primaryArgb = MaterialTheme.colorScheme.primary.toArgb()
        androidx.compose.runtime.LaunchedEffect(primaryArgb) {
            pomodoroController.updateAccentColor(primaryArgb)
        }

        CompositionLocalProvider(LocalRootOverlayHost provides overlayHost) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                // 自定义背景壁纸层（位于氛围光与页面内容之下）
                ThemeWallpaperLayer()
                // 顶部氛围晕染：平淡/极简风格 topGlowAlpha == 0 时跳过
                if (shuaColors.topGlowAlpha > 0f) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .background(
                                androidx.compose.ui.graphics.Brush.verticalGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.primary.copy(alpha = shuaColors.topGlowAlpha),
                                        androidx.compose.ui.graphics.Color.Transparent
                                    )
                                )
                            )
                    )
                }

            Scaffold(
                containerColor = androidx.compose.ui.graphics.Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onBackground,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    if (showBottomBar) {
                        FloatingDock(
                            tabs = activeDockTabs,
                            currentRoute = currentRoute,
                            onSelect = { route ->
                                // 目标 tab 若仍在返回栈里，先弹回去（这是「点题库没反应」的根因：
                                // 栈里已有 banks 时，popUpTo(start)+navigate(start) 不会产生任何
                                // 可见跳转，看起来就像按钮失灵）。栈里没有才走新建 + 恢复状态。
                                val popped = navController.popBackStack(route, inclusive = false)
                                if (!popped) {
                                    navController.navigate(route) {
                                        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            }
                        )
                    }
                }
            ) { padding ->
                NavHost(
                    navController = navController,
                    startDestination = Routes.BANKS,
                    // 一级 tab 横向切换：方向按 tab 索引判断，速度与 Dock 胶囊同一组弹簧。
                    // 只在一级 tab 之间做横移，进出二级页保持默认快速转场，避免列表页
                    // 与详情页之间来回横滑造成“层级不清”。
                    enterTransition = {
                        if (!isTabToTab(initialState.destination.route, targetState.destination.route, activeRoutes)) {
                            slideInHorizontally(
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = Spring.StiffnessMedium
                                ),
                                initialOffsetX = { full -> full / 7 }
                            ) + fadeIn(tween(110))
                        } else {
                            val from = tabIndex(initialState.destination.route.orEmpty(), activeRoutes)
                            val to = tabIndex(targetState.destination.route.orEmpty(), activeRoutes)
                            val dir = if (to >= from) 1 else -1
                            slideInHorizontally(
                                animationSpec = tween(
                                    durationMillis = 155,
                                    easing = androidx.compose.animation.core.FastOutSlowInEasing
                                ),
                                initialOffsetX = { full -> dir * full / 12 }
                            ) + fadeIn(tween(110))
                        }
                    },
                    exitTransition = {
                        if (!isTabToTab(initialState.destination.route, targetState.destination.route, activeRoutes)) {
                            slideOutHorizontally(
                                animationSpec = tween(140, easing = androidx.compose.animation.core.FastOutLinearInEasing),
                                targetOffsetX = { full -> -full / 10 }
                            ) + fadeOut(tween(100))
                        } else {
                            val from = tabIndex(initialState.destination.route.orEmpty(), activeRoutes)
                            val to = tabIndex(targetState.destination.route.orEmpty(), activeRoutes)
                            val dir = if (to >= from) 1 else -1
                            slideOutHorizontally(
                                animationSpec = tween(
                                    durationMillis = 140,
                                    easing = androidx.compose.animation.core.FastOutLinearInEasing
                                ),
                                targetOffsetX = { full -> -dir * full / 12 }
                            ) + fadeOut(tween(95))
                        }
                    },
                    popEnterTransition = {
                        if (isTabToTab(initialState.destination.route, targetState.destination.route, activeRoutes)) {
                            val from = tabIndex(initialState.destination.route.orEmpty(), activeRoutes)
                            val to = tabIndex(targetState.destination.route.orEmpty(), activeRoutes)
                            val dir = if (to >= from) 1 else -1
                            slideInHorizontally(
                                animationSpec = tween(
                                    durationMillis = 155,
                                    easing = androidx.compose.animation.core.FastOutSlowInEasing
                                ),
                                initialOffsetX = { full -> dir * full / 12 }
                            ) + fadeIn(tween(110))
                        } else {
                            slideInHorizontally(
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = Spring.StiffnessMedium
                                ),
                                initialOffsetX = { full -> -full / 7 }
                            ) + fadeIn(tween(100))
                        }
                    },
                    popExitTransition = {
                        if (isTabToTab(initialState.destination.route, targetState.destination.route, activeRoutes)) {
                            val from = tabIndex(initialState.destination.route.orEmpty(), activeRoutes)
                            val to = tabIndex(targetState.destination.route.orEmpty(), activeRoutes)
                            val dir = if (to >= from) 1 else -1
                            slideOutHorizontally(
                                animationSpec = tween(
                                    durationMillis = 140,
                                    easing = androidx.compose.animation.core.FastOutLinearInEasing
                                ),
                                targetOffsetX = { full -> -dir * full / 12 }
                            ) + fadeOut(tween(95))
                        } else {
                            slideOutHorizontally(
                                animationSpec = tween(140, easing = androidx.compose.animation.core.FastOutLinearInEasing),
                                targetOffsetX = { full -> full / 10 }
                            ) + fadeOut(tween(100))
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                ) {
                    composable(Routes.BANKS) {
                        BankListScreen(
                            contentPadding = PaddingValues(top = topInset, bottom = 8.dp),
                            onOpenBank = { navController.navigate(Routes.bankDetail(it)) },
                            onImportText = { navController.navigate(Routes.IMPORT_TEXT) },
                            onImportFile = { jobId -> navController.navigate(Routes.importFile(jobId)) },
                            onContinueAdd = { bankId -> navController.navigate(Routes.importFile(targetBankId = bankId)) },
                            onSearch = { navController.navigate(Routes.SEARCH) },
                            onOpenKnowledge = { navController.navigate(Routes.knowledgeList()) },
                            onOpenAiFolder = { navController.navigate(Routes.aiBankFolder()) },
                            showKnowledgeButton = !settings.showKnowledgeTab
                        )
                    }
                    composable(Routes.AI_BANK_FOLDER) { entry ->
                        val category = entry.arguments?.getString("category")?.takeIf { it.isNotBlank() }
                        AiBankFolderScreen(
                            category = category,
                            onBack = { navController.popBackStack() },
                            onOpenCategory = { cat -> navController.navigate(Routes.aiBankFolder(cat)) },
                            onOpenBank = { bankId -> navController.navigate(Routes.bankDetail(bankId)) },
                            onOpenSession = { sid -> navController.navigate(Routes.aiPracticeSession(sid)) },
                            onStartAiPractice = { kbId -> navController.navigate(Routes.aiPracticeSetup(kbId)) }
                        )
                    }
                    composable(Routes.KNOWLEDGE_TAB) {
                        KnowledgeListScreen(
                            contentPadding = PaddingValues(top = topInset),
                            onBack = null,
                            onOpenKb = { kbId -> navController.navigate(Routes.knowledgeDetail(kbId)) },
                            onOpenPracticeSetup = { kbId -> navController.navigate(Routes.aiPracticeSetup(kbId)) }
                        )
                    }
                    composable(Routes.WRONGBOOK) {
                        WrongBookScreen(
                            contentPadding = PaddingValues(top = topInset),
                            onOpenBank = { navController.navigate(Routes.bankDetail(it)) },
                            onStartStudy = { bankId, mode, filterJson ->
                                navController.navigate(Routes.study(bankId, mode, filterJson))
                            },
                            onOpenQuestion = { qid -> navController.navigate(Routes.singleQuestion(qid, null)) },
                            onExportPdf = { source -> navController.navigate(Routes.pdfExport(source)) }
                        )
                    }
                    composable(Routes.STATS) {
                        StatsScreen(
                            contentPadding = PaddingValues(top = topInset),
                            onStartStudy = { bankId, mode, filterJson ->
                                navController.navigate(Routes.study(bankId, mode, filterJson))
                            },
                            onOpenQuestion = { qid ->
                                navController.navigate(Routes.singleQuestion(qid, null))
                            }
                        )
                    }
                    composable(Routes.SETTINGS) {
                        SettingsScreen(
                            contentPadding = PaddingValues(top = topInset),
                            onOpenAppearance = { navController.navigate(Routes.APPEARANCE) },
                            onOpenDiagnostics = { navController.navigate(Routes.DIAGNOSTICS) }
                        )
                    }
                    composable(Routes.APPEARANCE) {
                        AppearanceScreen(onBack = { navController.popBackStack() })
                    }
                    composable(Routes.DIAGNOSTICS) {
                        DiagnosticsScreen(onBack = { navController.popBackStack() })
                    }
                    composable(Routes.SEARCH) {
                        SearchScreen(onBack = { navController.popBackStack() })
                    }
                    composable(Routes.IMPORT_TEXT) {
                        ImportTextScreen(onDone = { navController.popBackStack() })
                    }
                    composable(Routes.IMPORT_FILE) { entry ->
                        val jobId = entry.arguments?.getString("jobId")
                        val targetBankId = entry.arguments?.getString("targetBankId")?.toLongOrNull()
                        val insertAt = entry.arguments?.getString("insertAt")?.toIntOrNull()
                        val insertChapter = entry.arguments?.getString("insertChapter")?.takeIf { it.isNotBlank() }
                        ImportScreen(
                            jobId = jobId,
                            targetBankId = targetBankId,
                            insertAt = insertAt,
                            insertChapter = insertChapter,
                            onDone = { navController.popBackStack() }
                        )
                    }
                    composable(Routes.GENERATE) { entry ->
                        val bankId = entry.arguments?.getString("bankId")?.toLongOrNull() ?: return@composable
                        GenerateScreen(bankId = bankId, onBack = { navController.popBackStack() })
                    }
                    composable(Routes.BANK_DETAIL) { entry ->
                        val bankId = entry.arguments?.getString("bankId")?.toLongOrNull() ?: return@composable
                        BankDetailScreen(
                            bankId = bankId,
                            allGroup = entry.arguments?.getString("allGroup") == "true",
                            onBack = { navController.popBackStack() },
                            onStartStudy = { mode, allGroupMode -> navController.navigate(Routes.studySetup(bankId, mode, allGroupMode)) },
                            onGenerate = { ids ->
                                if (ids.size == 1) navController.navigate(Routes.generate(ids.first()))
                                else navController.navigate(Routes.maintenance("generate", ids))
                            },
                            onEdit = { ids ->
                                if (ids.size == 1) navController.navigate(Routes.editor(ids.first()))
                                else navController.navigate(Routes.maintenance("edit", ids))
                            },
                            onOpenKnowledge = { bId -> navController.navigate(Routes.knowledgeList(bId)) },
                            onOpenNotes = { bId, isAllGroup -> navController.navigate(Routes.bankNotes(bId, isAllGroup)) },
                            onOpenAiReport = { bId -> navController.navigate(Routes.aiPracticeReport("bank_$bId")) },
                            onOpenGroupChild = { childId -> navController.navigate(Routes.bankDetail(childId)) },
                            onOpenGroupAll = { navController.navigate(Routes.bankDetail(bankId, true)) },
                            onContinueAddChild = { childId -> navController.navigate(Routes.importFile(targetBankId = childId)) }
                        )
                    }
                    composable(Routes.BANK_NOTES) { entry ->
                        val bankId = entry.arguments?.getString("bankId")?.toLongOrNull() ?: return@composable
                        val allGroup = entry.arguments?.getString("allGroup") == "true"
                        com.examhelper.shua.ui.bank.BankNotesScreen(
                            bankId = bankId,
                            allGroup = allGroup,
                            onBack = { navController.popBackStack() },
                            onOpenQuestion = { qid -> navController.navigate(Routes.singleQuestion(qid, null)) }
                        )
                    }
                    composable(Routes.STUDY_SETUP) { entry ->
                        val bankId = entry.arguments?.getString("bankId")?.toLongOrNull() ?: return@composable
                        val mode = runCatching {
                            StudyMode.valueOf(entry.arguments?.getString("mode").orEmpty())
                        }.getOrDefault(StudyMode.SEQUENTIAL)
                        val allGroup = entry.arguments?.getString("allGroup") == "true"
                        val goStudy: (String?, Int) -> Unit = { filterJson, examCount ->
                            val route = if (mode == StudyMode.EXAM) {
                                Routes.exam(bankId, filterJson, examCount)
                            } else {
                                Routes.study(bankId, mode, filterJson)
                            }
                            navController.navigate(route)
                        }
                        StudySetupScreen(
                            bankId = bankId,
                            modeName = mode.name,
                            allGroup = allGroup,
                            onStart = goStudy,
                            onBack = { navController.popBackStack() },
                            onResumeMode = { resumeMode, filterJson ->
                                val route = if (resumeMode == StudyMode.EXAM) {
                                    Routes.exam(bankId, filterJson, 0)
                                } else {
                                    Routes.study(bankId, resumeMode, filterJson)
                                }
                                navController.navigate(route)
                            }
                        )
                    }
                    composable(Routes.MAINTENANCE) { entry ->
                        val kind = entry.arguments?.getString("kind") ?: "generate"
                        val ids = entry.arguments?.getString("ids").orEmpty().split(',').mapNotNull { it.toLongOrNull() }
                        MaintenanceSetupScreen(
                            kind = kind,
                            bankIds = ids,
                            onBack = { navController.popBackStack() },
                            onStartOne = { id ->
                                if (kind == "generate") {
                                    navController.navigate(Routes.generate(id))
                                } else {
                                    navController.navigate(Routes.editor(id))
                                }
                            },
                            onStartSequence = { sequence ->
                                if (sequence.isNotEmpty() && kind != "generate") {
                                    navController.navigate(Routes.editor(sequence.first(), sequence, 0))
                                }
                            }
                        )
                    }
                    composable(Routes.PDF_EXPORT) {
                        WrongBookPdfExportScreen(onBack = { navController.popBackStack() })
                    }
                    composable(Routes.STUDY) { entry ->
                        val bankId = entry.arguments?.getString("bankId")?.toLongOrNull() ?: return@composable
                        val mode = entry.arguments?.getString("mode") ?: "SEQUENTIAL"
                        StudyScreen(
                            bankId = bankId,
                            modeName = mode,
                            onBack = { navController.popBackStack() },
                            onOpenAiReport = { bId -> navController.navigate(Routes.aiPracticeReport("bank_$bId")) }
                        )
                    }
                    composable(Routes.EXAM) { entry ->
                        val bankId = entry.arguments?.getString("bankId")?.toLongOrNull() ?: return@composable
                        ExamScreen(
                            bankId = bankId,
                            onSubmitted = { runId ->
                                navController.navigate("exam_report/$runId") {
                                    popUpTo(Routes.BANK_DETAIL)
                                }
                            },
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable(Routes.EXAM_REPORT) { entry ->
                        val runId = entry.arguments?.getString("runId") ?: return@composable
                        ExamReportScreen(
                            runId = runId,
                            onBack = { navController.popBackStack() },
                            // 点某一道题 → 单题详情（默认展开解析，底部按钮回报告）
                            onOpenQuestion = { qid ->
                                navController.navigate(Routes.singleQuestion(qid, runId))
                            },
                            onOpenAiReport = { bId ->
                                navController.navigate(Routes.aiPracticeReport("bank_$bId"))
                            }
                        )
                    }
                    composable(Routes.SINGLE_QUESTION) { entry ->
                        val qid = entry.arguments?.getString("questionId")?.toLongOrNull() ?: return@composable
                        val runId = entry.arguments?.getString("runId")?.takeIf { it.isNotBlank() }
                        SingleQuestionScreen(
                            questionId = qid,
                            runId = runId,
                            backLabel = if (runId != null) "返回测试报告" else "返回错题本",
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable(Routes.EDITOR) { entry ->
                        val bankId = entry.arguments?.getString("bankId")?.toLongOrNull() ?: return@composable
                        val queueIds = entry.arguments?.getString("queueIds").orEmpty()
                            .split(',')
                            .mapNotNull { it.toLongOrNull() }
                        val queueIndex = entry.arguments?.getString("queueIndex")?.toIntOrNull() ?: -1
                        EditorScreen(
                            bankId = bankId,
                            onBack = {
                                val next = queueIndex + 1
                                if (next in queueIds.indices) {
                                    navController.navigate(Routes.editor(queueIds[next], queueIds, next)) {
                                        popUpTo(entry.destination.id) { inclusive = true }
                                    }
                                } else {
                                    navController.popBackStack()
                                }
                            },
                            onOpenBatchInsert = { insertIdx, chap ->
                                navController.navigate(
                                    Routes.importFile(
                                        targetBankId = bankId,
                                        insertAt = insertIdx,
                                        insertChapter = chap
                                    )
                                )
                            }
                        )
                    }
                    composable(Routes.KNOWLEDGE_LIST) { entry ->
                        val bankId = entry.arguments?.getString("bankId")?.toLongOrNull()
                        KnowledgeListScreen(
                            initialBankId = bankId,
                            onBack = { navController.popBackStack() },
                            onOpenKb = { kbId -> navController.navigate(Routes.knowledgeDetail(kbId)) },
                            onOpenPracticeSetup = { kbId -> navController.navigate(Routes.aiPracticeSetup(kbId)) }
                        )
                    }
                    composable(Routes.KNOWLEDGE_DETAIL) { entry ->
                        val kbId = entry.arguments?.getString("kbId")?.toLongOrNull() ?: return@composable
                        val graph = entry.arguments?.getString("graph") == "true"
                        val highlight = entry.arguments?.getString("highlight").orEmpty()
                            .split(',').mapNotNull { it.toLongOrNull() }.toSet()
                        KnowledgeDetailScreen(
                            kbId = kbId,
                            initialGraphTab = graph,
                            highlightIds = highlight,
                            onBack = { navController.popBackStack() },
                            onPractice = { id, nodeIds ->
                                navController.navigate(Routes.aiPracticeSetup(id, nodeIds))
                            }
                        )
                    }
                    composable(Routes.AI_PRACTICE_SETUP) { entry ->
                        val kbId = entry.arguments?.getString("kbId")?.toLongOrNull()
                        val nodeIds = entry.arguments?.getString("nodeIds").orEmpty()
                            .split(',').mapNotNull { it.toLongOrNull() }
                        AiPracticeSetupScreen(
                            initialKbId = kbId,
                            initialNodeIds = nodeIds,
                            onBack = { navController.popBackStack() },
                            onOpenSession = { sid -> navController.navigate(Routes.aiPracticeSession(sid)) },
                            onOpenReport = { sid -> navController.navigate(Routes.aiPracticeReport(sid)) },
                            onOpenBank = { bId -> navController.navigate(Routes.bankDetail(bId)) }
                        )
                    }
                    composable(Routes.AI_PRACTICE_SESSION) { entry ->
                        val sid = entry.arguments?.getString("sessionId") ?: return@composable
                        AiPracticeSessionScreen(
                            sessionId = sid,
                            onBack = { navController.popBackStack() },
                            onFinished = { finishedId ->
                                navController.navigate(Routes.aiPracticeReport(finishedId)) {
                                    popUpTo(entry.destination.id) { inclusive = true }
                                }
                            },
                            onOpenBank = { bId -> navController.navigate(Routes.bankDetail(bId)) }
                        )
                    }
                    composable(Routes.AI_PRACTICE_REPORT) { entry ->
                        val sid = entry.arguments?.getString("sessionId") ?: return@composable
                        AiPracticeReportScreen(
                            sessionId = sid,
                            onBack = { navController.popBackStack() },
                            onPracticeWeak = { kbId, weakIds ->
                                navController.navigate(Routes.aiPracticeSetup(kbId, weakIds))
                            },
                            onOpenGraph = { kbId, weakIds ->
                                navController.navigate(Routes.knowledgeDetail(kbId, graph = true, highlightIds = weakIds))
                            }
                        )
                    }
                }
            }
            PomodoroInAppFloatingOrb(pomodoroController)
            PomodoroDialog(pomodoroController)
            overlayHost.content.value?.invoke()
        }
        }
    }
}

@Composable
private fun ThemeWallpaperLayer() {
    val extra = shuaColors
    val fileName = extra.backgroundImageFile ?: return
    val context = LocalContext.current
    val file = remember(fileName) { ThemeAssetStore.resolveBackgroundFile(context, fileName) } ?: return
    val blurModifier = if (android.os.Build.VERSION.SDK_INT >= 31 && extra.backgroundBlurDp > 0.5f) {
        Modifier.blur(extra.backgroundBlurDp.dp)
    } else {
        Modifier
    }
    Box(Modifier.fillMaxSize()) {
        AsyncImage(
            model = file,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alpha = extra.backgroundAlpha.coerceIn(0f, 0.8f),
            modifier = Modifier.fillMaxSize().then(blurModifier)
        )
        if (extra.backgroundScrimAlpha > 0f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background.copy(alpha = extra.backgroundScrimAlpha.coerceIn(0f, 0.75f)))
            )
        }
    }
}

/** 顶层窗口内覆盖层宿主：让 AskAiSheetHost 运行在 MainActivity 主窗口内以可靠接收 WindowInsets.ime */
internal class RootOverlayHost {
    val content = androidx.compose.runtime.mutableStateOf<(@Composable () -> Unit)?>(null)
}

internal val LocalRootOverlayHost = androidx.compose.runtime.staticCompositionLocalOf<RootOverlayHost?> { null }

private fun tabIndex(route: String, activeRoutes: List<String>): Int =
    activeRoutes.indexOf(route).coerceAtLeast(0)

private fun isTabRoute(route: String?, activeRoutes: List<String>): Boolean =
    route != null && route in activeRoutes

private fun isTabToTab(from: String?, to: String?, activeRoutes: List<String>): Boolean =
    isTabRoute(from, activeRoutes) && isTabRoute(to, activeRoutes) && from != to
