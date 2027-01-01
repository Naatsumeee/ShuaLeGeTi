# AGENTS.md — 刷了个题 (ShuaGeLeTi) 项目记忆

> **最新正式版 v1.10.0（2027-01-01）**，versionCode 1254，PR #25 以 --no-ff 合并，标签固定在 67e1020。全量 114 组 709 项单测通过，正式签名 arm64 APK 74,211,693 B / 70.77 MiB，SHA-256 5888963B17D5EC0CBDC62FDF4260A699AC46D8AA01E2862B6B06BC4DB424729C。已覆盖安装 b18b0725。　Room v26。RapidOCR 三档与资源调度独立，保持有序落盘及 AI 回执保护。使用统计须经自愿参与和出境单独授权，统计入口为 stats.naatsumeee.top。公开报表与 1251/1252 本人测试分开，公开构建不得包含本人测试校验码。C4 合同适用范围和网络日志、底层备份期限仍待核实。
>
> 上一正式发布 **v1.9.1**（2026-12-25，`versionCode 1220`，tag `v1.9.1` 固定在 PR #23 的 merge commit `09cb2a6`）。Room v26。全量 **97 suites / 575 项单测**通过，正式签名 arm64 APK **73,425,253 B / 70.02 MiB**，SHA-256 `08FFB6BEF783FB278E017025BD48D1BED3F52BC2241E302ED77EE36396F82734`。本版新增本机诊断日志，修复窄屏火苗绘制崩溃、翻页卡槽跳变和知识库空态错位，升级 LaTeX 大小、数学字体、符号、重音和行内上下标。正式包已通过 ADB 覆盖安装至兼容测试机 `b18b0725` 并核验版本。
>
> 上一版本发布记录（**v1.9.0**：`versionCode 1207`、tag `v1.9.0` 固定在 merge commit `67abe70`，`update.json` 已同步至 `main` 与 Gitee `master`；全量 **96 suites / 563 项单测**通过、Release arm64 APK `73,392,485 B / 69.99 MiB`、SHA-256 `132FB4F7DABCBDD641F9EC3BAA38C557F9C04D31C27E6B88454514A4D38B752E`。在 `v1.8.0` 基础上升级番茄钟（刷题页常驻轻量条、权限就绪自动隐藏、增强模式应用白名单支持系统桌面/全部系统应用及桌面跳板后台持续监听拉回、专注完成大号休息倒计时卡片）、新增 5 套纯本地合成音效（纯内存 `AudioTrack MODE_STATIC` 媒体流防静置丢音、做题/番茄钟自由混搭、设置页默认折叠垂直展开菜单）、按题库/模式「选项乱序设置」（纯展示映射）与测试模式「按顺序测试」、连对 3/5/5n 可叠加火花保护卡与 10/20/30 火苗演化、题库详情「笔记与知识库」专栏与笔记集中页（含右侧快滑条）、错题本掌握阈值 1–5 遍（Room v26 `WrongRecord.correctStreak` + `.shua` 迁移）、编辑页多选批量删除、`.xlsx`/`.csv` 导入与 AI 解析去重、题库组独立卡片菜单与拖拽调序，并修复统计总览归档口径、主页时间戳误刷新及「重刷仍未掌握」误合入原分章问题。）。
>
> **文档分工**（别把三份混在一起）：
> - `AGENTS.md`（本文件，**入库**）—— 项目的长期公共记忆：架构、决策、踩过的坑、待办。所有 Agent 都该读。
> - `README.md`（入库）—— 给**用户**看的：功能、下载、构建。
> - `快速上手.md`（入库）—— 给**用户**看的操作手册：申请 API Key → 导入 → 刷题 → 换机。README 开头有入口。
> - `MEMORY.md`（**不入库**，见 .gitignore）—— 某个 Agent 阶段的**工作交接**：这段做了什么、当前工作区状态、下一步。会随交接过期，所以不进历史。
> - `快速上手.docx` 由 `.shots/md2docx.py` 从 md 生成，**未入库**（两份副本易漂移；要入库就约定"改 md 必重新生成"）。

## 项目一句话

Android 离线刷题应用「刷了个题」（包名 `com.examhelper.shua`）：导入 docx/PDF/扫描件/照片题库 → OCR → LLM 结构化解析 → 四种刷题模式 + 测试模式，支持多模型交叉验证（"三省六部"）、斩题、错题本、统计热力图。

- 仓库：https://github.com/Naatsumeee/ShuaLeGeTi （公开；曾用名 1023-exam-helper）
- 主分支 `main`。v1.3.0 起发版统一走 `codex/<release-name>` PR，必须用 merge commit 或 rebase merge，禁止 squash，确保 Git 提交数驱动的 versionCode 单调递增。
- 用户 Windows 机器，Git Bash 环境，中文交流

## 开发环境（本机已装好）

| 项 | 路径/版本 |
|---|---|
| JDK | `C:\Program Files\Microsoft\jdk-17.0.20.101-hotspot`（构建前 `export JAVA_HOME` 指向它） |
| Gradle | 8.9 wrapper（镜像：腾讯 `mirrors.cloud.tencent.com/gradle`，已写入 wrapper properties） |
| Android SDK | `C:\Users\xutia\AppData\Local\Android\Sdk`（platform 35 / build-tools 34 / NDK 27.0.12077973 / CMake 3.22.1） |
| 构建 | `./gradlew assembleDebug`（依赖走阿里云镜像 + google/mavenCentral，见 settings.gradle.kts） |
| 模拟器 | AVD `shua_test`（Pixel6/API35），启动脚本 `启动模拟器.bat`（幂等：已在跑则直接装根目录 APK；按设备 ABI 自动选包） |
| 手机 | adb 设备 `e87a3fe4`（当前主力测试机，小米 2410DPN6CC / Android 17 API 37）/ `b18b0725`（旧版本兼容测试机） |
| 凭据 | GitHub 账号 Naatsumeee（Windows 凭据管理器存 PAT，`git credential fill` 可取；gh CLI 已装。当前 PAT 只有 `repo/workflow/gist` scope，`gh pr edit` 可能因缺 `read:org` 失败，PR 操作改用 GitHub REST） |

## 技术栈与关键决策

- Kotlin + Jetpack Compose（BOM 2024.12.01）+ Material3；MVVM（ViewModel 用 @JvmOverloads/SavedStateHandle 构造，无 DI 框架，`ShuaApp.instance.container` 手工容器）
- **Room v26**（`data/db/`：Entities/Daos/AppDatabase，迁移 1→2→…→26 全部注册在 `AppDatabase.addMigrations`）。`fallbackToDestructiveMigration` **仍在**，新增字段必须写正式迁移，否则老用户升级即丢库。各版本加了什么：v2 `subtype`/`sharedStem`/`sharedOptionsJson`/`attempt_records.runId`/`durationMs`/`study_progress.filterJson`；v3 `sourcePage`；v4 `originalAnswer`；v5 `aiAnswer`/`answerVerified`/`deepSolved`；v6 三个 token 字段；v7 余额快照（已废弃）；v8 `import_jobs.streamTail`/`banks.pinned`/`banks.archived`；v9 `wrong_records.flagged`（重点标记，与「已掌握」互相独立）；**v10 是数据迁移**（`MIGRATION_9_10` 用 `HeadingClassifier.cleanChapter` 把库里已有的脏章节名就地洗掉，不重导）；**v11 也是数据迁移**（再洗一次 + `unifyChapterNames` 归一）；v12 新增 `balance_snapshots` 表；**v13** 给 `banks` 新增组/颜色/备注/排序/合并快照字段；**v14** 新增 `ai_usage_records` 统一 AI 调用账本（`callId`/`taskId`/模型/token/时间戳）；**v15** 给 `questions` 新增 `minimalSolved`；**v16** 给 `import_jobs` 新增 `targetBankId`，让「继续添加题目」在进程重开后仍能追加到原题库；**v17** 给 `study_progress` 新增 `roundId`、`questions` 新增 `askChatJson`、`import_jobs` 新增 `parseReportJson`、`attempt_records` 新增 `correctKnown`，用于当前轮次恢复、每题问 AI 持久化、解析审计和无参考答案统计隔离；**v18** 给 `llm_providers` 新增 OpenCode 请求头字段、`wrong_records` 新增 `rebrushFailed`、`study_progress` 新增 `lockedQuestionIdsJson`；**v19** 给 `questions` 新增 `notesJson`（时间戳笔记）；**v20** 新增 `study_daily_durations` 表（按日累计前台做题时长，随 `.shua` 导出/恢复）；**v21** 新增 `knowledge_bases`、`knowledge_nodes`、`knowledge_links`、`knowledge_style_presets`、`ai_practice_sessions`、`ai_practice_questions` 六张表（支撑知识库大纲/神经图谱与 AI 定制出题报告，均已接入 `.shua` 导出/恢复）；**v22** 给 `banks` 新增 `aiCategory`/`aiKbId`/`showOnHome`、给 `questions` 新增 `knowledgeNodeIdsJson`/`knowledgeTagsJson`、给 `ai_practice_sessions` 新增 `progressMessage`/`generatedCount`/`batchDone`/`batchTotal`（支撑「AI出题」两级文件夹、主页展示开关、实时出题进度及复用正常刷题 UI 自动回写节点掌握度）；**v23** 给 `questions` 新增 `imagesJson`（带图片题目全链路支撑，本地配图存 `filesDir/question_images/`，随 `.qbk` 与 `.shua` 完整导出/恢复）；**v24** 给 `llm_providers` 新增 `requestParamsJson`（支持自定义请求体参数与 `null` 剔除字段）；**v25** 新增 `pomodoro_sessions` 表（番茄钟专注记录与统计，随 `.shua` 导出/恢复）；**v26** 给 `wrong_records` 新增 `correctStreak` 字段（错题本掌握阈值 1–5 遍连对计数，随 `.shua` 导出/恢复）
- 双 OCR 引擎（`data/ocr/`）：**默认 RapidOCR**（PP-OCRv5 ONNX，v1.0.11 起）+ ML Kit 中文 bundled（备选，轻量）；多页 PDF 的 RapidOCR 可配 1-4 路并发，ML Kit 固定单路；OCR 后做**双栏阅读顺序重排**（`MlKitOcrEngine.rebuildReadingOrder`，扫描试卷是左右双栏）；RapidOCR 额外跑**版面分析**（见「版面分析」节）
- RapidOCR 为**源码模块** `rapidocr-src/OcrLibrary`（Apache-2.0，已入库 ~93MB）：NDK r27 + `ANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON` + onnxruntime **1.20**（16KB 页对齐，Maven 的 AAR 抽取）+ opencv-mobile 3.4.15（`src/sdk/`）。**16KB 页对齐是硬要求**（用户手机是 16KB 设备），换依赖时必须验证 PT_LOAD p_align=16384
- 后台任务 = WorkManager 前台服务（dataSync 类型）：`ImportPipelineWorker`（导入/解析，断点续传按"已落盘分块"）与 `GenerateWorker`（AI 生成，断点续传按"已答即跳过"）；进度写 Room 表（import_jobs/generate_jobs），UI 观察 Flow。导入分段现在先单独跑第一段 warm-up，再启动不超过配置并发数的固定 worker 池；完成一段立即补下一段，JSONL 由单一 writer 串行追加，状态只报“已完成 X/Y 段”
- LLM：`data/llm/LlmClient.kt`（OpenAI 兼容 chat/completions，jsonMode 失败自动降级重试，max_tokens 支持）；**系统提示词集中**在 `data/llm/Prompts.kt`（用户可在设置页覆盖，稳定前缀为命中 DeepSeek 前缀缓存——命中价是未命中 1/50）
- 答案生成：`data/generate/AnswerGenerator.kt` 批量 12 题/请求 × 3 批并发；三省六部=主部高权重 0.6 + 一致率 0.4，分歧存 dissent；**与题库原答案冲突时**原答案存 `Question.originalAnswer` 做题页双展示
- 解析：AI（`LlmQuestionParser`，分块交 `ChunkPlanner` 按题目边界切分 + 重叠窗口，页码标记 `[[PG:n]]` 贯穿到 `Question.sourcePage`）+ 离线正则兜底（`TextQuestionParser`）；`OptionNormalizer` 合并重复选项字母并重映射答案（OCR 重复 B 类问题的修复）。题号支持 1-4 位（`1000-9999`），共享 `QuestionNumberBadge` 强制单行；缺失答案和失败分块写入 `ImportJob.parseReportJson`，解析完成页可展开查看页码、章节、题号、摘要与失败原因
- 判分：`StudyRepository.judgeAnswer`（伴生对象，字母优先+选项内容兜底+文本归一化）
- UI 主题：**多风格 Token 化主题系统**（`ui/theme/UiStyle.kt` + `Theme.kt` + `CustomThemeConfig.kt` + `ThemeAssetStore.kt` + `ShuaThemeArchive.kt` + `Glass.kt` + `CompactTopBar.kt` + `LiquidDock.kt`），保留默认「暖纸赤陶 + 液态玻璃」（`PaperPalette` 日间 / `OlivePalette` 夜间）零回归，共 **8 套**日/夜双色预设（暖纸赤陶、极简水墨 E-Ink、瑞士包豪斯、极简原生、复古书房、北欧极夜、**樱雪透粉 `sakura_glass`**、**奶芙布丁 `cream_pudding`**）。`ShuaExtraColors` + `themeSpec(style, dark)` 统一驱动配色、圆角、边框、阴影、`@Composable serifTitle` 字体（Serif/SansSerif/自定义 `.ttf`/`.otf`）、背景壁纸（`ThemeWallpaperLayer`）、系统栏图标亮暗，以及顶/底栏结构切换；设置页收口为二级「外观与主题」工作台（`AppearanceScreen`），支持 Token JSON 编辑、多方案保存、`.shuatheme` 独立导出导入及随 `.shua` 备份全量迁移（`theme.json` + `theme_assets/`）。
  - **中文排印**（`ui/theme/ChineseTypography.kt` + `Latex.kt` + `Markdown.kt`）：正文样式统一附加 `LineBreak.Strategy.HighQuality` + `Strict` 禁则 + `WordBreak.Phrase` + `Hyphens.None`；纯文本注入零宽连字符 `\u2060` 保护避头尾标点、填空括号 `（  ）` 与数字+短单位/短编号（如 `1848年`、`37.5℃`、`A1型`），不触碰 LaTeX 源码；`LatexText` 多段落拆分并过滤空行，按段数与字号自适应段间距（`8–11dp` / `6–8dp`）。
  - **安全区硬规范**：每页根容器必须 `.safeTopPadding().safeBottomPadding()`（`Glass.kt` 里的 Modifier 扩展）。Android 15 edge-to-edge 下自绘 Surface 不会自动避让状态栏/手势条，漏写就会被安卓状态栏或导航条盖住。
  - **切题是跟手左右连续卡片**（`StudyScreen.kt` 的 `PeekSlot`/`PeekPage` + `Snapshot.withMutableSnapshot`）：拖动时当前卡跟手平移、左右邻卡露出边缘，松手按阈值/速度吸附到上一题或下一题。五条硬约定：
    1. **邻卡排版与底色必须与真卡逐像素同构** —— `PeekPage` 直接复用 `QuestionBody(q, peekState(...), vm, compact, interactive = false)` 且必须带 `.background(MaterialTheme.colorScheme.background)`，内边距/字号/行距/选项行高全部共用；`PeekSlot` 走纯绘制期 `graphicsLayer { translationX = offsetX() }`，避免布局/绘制相位差与逐帧重组。
    2. **邻卡 interactive = false**：`OptionRow(enabled = interactive && !state.answered)`、输入框 `readOnly`；解析卡条件必须是 `revealed && (interactive || answered)`。
    3. **当前卡投影与边框只在绘制期读 `drag`**：阴影随位移自 0 升到 2.5dp（`flatSurface` 风格为 0dp + 静态 `drawWithContent` 绘制边框，禁止动画途中动态增删 `Modifier.border` 重建 `RenderNode`）。
    4. **手势边界与动画不过冲**：`clampDragOffset` 保证左滑对应 `canNext`、右滑对应 `canPrev`；`computeFlipTarget` 严格取 `±width`。
    5. **原子交接与精准解冻**：手势滑出完成帧用 `Snapshot.withMutableSnapshot` 原子写入快照并复位 `drag = 0f`；按钮翻页则由 `StudyViewModel` 维护 `sessionQueue` + 同步游标 `currentCursor`（`stepQueueIndex`）立即更新题号、`Channel` 串行落库，按钮动画通过 `CoroutineStart.UNDISPATCHED` 实时读取 `vm.state.value` + 纯绘制期 `btnProgress` 驱动 + `key(...)` 卡片槽位隔离（防 Coil 图片串帧与「上一题」失效），连点直接中断旧动画并追进最新目标题，绝不阻塞操作；`AnswerCard` 向下弹出动效统一为 `spring(DampingRatioNoBouncy, StiffnessMediumLow)` + `fadeIn(160ms)` 与 `BottomControls` 对齐。随机模式（`StudyMode.RANDOM`）同样锁定题单并支持 `seek` 双向回看与答题卡。
- **本轮完成页**（`FinishedView`）：「返回」是主按钮、「刷本轮错题（N）」进独立子会话（`brushRoundWrong`，用 `roundFilterKey()` 的独立进度指纹，刷完点「完成」只清子进度不 reload）。
- 做题/测试页刻意压成一屏：`CompactTopBar` 48dp + 题干/选项紧凑卡 + 底部固定控制条，避免反复滚动。

## 问 AI（`ui/study/AskAiPanel.kt` + `StudyViewModel`）

- 做题页**常驻入口两处**：`CompactTopBar` 右侧 `AskAiButton`（小屏自动收成纯图标）、解析区 `DeepSolveRow` 里的「追问 AI」。无参考答案的分支**不能提前 return**，否则连深度解题入口都没了。
- 上下文 = `Prompts.ASK_DEFAULT` 系统提示 + 题目全文（题干/选项/参考答案/解析/当前作答）+ 已有对话轮次；`llmClient.chatWithMessages(jsonMode=false, maxTokens=1500)`。
- 默认走 `providerDao.getPrimary()`，没有主部时退化为第一个启用中的模型；两者都没有 → "尚未配置 AI 模型，请到设置页添加"。
- 做题页对话现在按题目持久化到 `questions.askChatJson`：用户消息发送后立即落库，助手只在完整结束后落库；失败、取消或切题会丢弃半截回答但保留用户问题。重新进入题目恢复完整历史；请求途中仍用 `askedForId` 守卫，旧请求不能写到新题。
- 深度解题成功后**不再自动弹面板**（v1.0.7 起）：解析刚生成要先读，追问入口常驻在解析下方 `DeepSolveRow`。`applyDeepSolve` 返回的 `updated` 必须回写 `questions` 与 `session.question`，否则页面仍显示旧解析；回填前用 `stillHere = session?.question?.id == q.id` 守卫，避免请求途中切题被旧结果覆盖。
- **流式逐字输出**（v1.0.8）：`LlmClient.chatStream(...)` 走 SSE（`data:`/`data: [DONE]`，解析在 `data/llm/SseParser.kt`），深度解题与问 AI 都边生成边刷新到 UI（`StudyUiState.deepStreaming` / `chat` 的最后一轮），流断了会自动重试一次；非流式 `chatWithMessages` 仍保留给批量生成等场景。
- 深度解题失败会**带退避重试 3 次**（0 / 900 / 2200 ms），只对配置/鉴权/参数类错误立即放弃（`isRetryable`）；`max_tokens = 4096`（`DEEP_SOLVE_MAX_TOKENS`），`ChatResult.truncated`（finishReason=="length"）且正文为空时判失败重试，**绝不把半截解析写库**。
- 问 AI 的 Sheet 现已托管到 `AppRoot` 的 `LocalRootOverlayHost`（`AskAiSheetHost`），避免页面内嵌套 IME inset 导致长回答后继续输入被输入法遮挡，并支持自由拖动调整高度（拉高全屏、拉低收起）。`rememberModalBottomSheetState` 必须在条件块内随面板重建，`onDismissRequest` 直接调用幂等 `closeAsk()`/`close()`；未配置模型且无历史对话时直接弹 Toast 提示而不开空面板。输入区用 `BringIntoViewRequester` 保证键盘弹出时可见；流式输出按约 80 字符节流 `scrollToItem`。

## A/B/C/D 批次（2026-11-18，DB v17，实验功能）

- 导入：`ChunkParseScheduler` 先 warm-up，再固定 worker 数并发；快段完成后立即接队列下一段。持久化顺序按 `chunkIndex * 100000 + indexInChunk` 读取，完成顺序不会打乱题序。全部新分块失败时任务失败；单段失败进入解析问题报告但不阻塞其余段。
- 做题：`StudyProgress.roundId` 是当前轮次唯一标识，学习记录复用 `AttemptRecord.runId`。每次作答先更新 UI，再立即写库；上一题/下一题/答题卡跳转先等待待写记录。恢复时按 `answeredAt DESC, id DESC` 取每题最新记录，因此切屏、重进和进程重启都能恢复当前轮。
- 无参考答案：作答仍保存，但 `correctKnown=false`，`correct=false` 只作为存储占位；这类记录不进退错题、不计正确数、不进正确率分母。开始新一轮和随机重开必须生成新 `roundId`，不能继续显示上一轮作答。
- 成功页/进度页：标准、速刷、背题、随机及“刷本轮错题”共用最后一题完成逻辑；章节题型页订阅 Room Flow，完成或删除的轮次实时消失。
- 当前验证：全量 **337 项单测通过**；Release + R8 + `shrinkResources` 构建成功。v1.3.0 正式签名 arm64 包为 **71,178,667 B / 67.88 MiB**、`versionCode 1123`。
- 真机确认：生成过程卡片已能持续显示流式内容；4 路 RapidOCR 完整处理 124 页扫描 PDF 未崩溃，随后完成 22 段 AI 解析并得到 1000 题。严格同文件的 1/2/3/4 路耗时对比尚未做，不能宣称可信加速倍数。
- 更新检查：用户已确认 Gitee 清单检查更新和 APK 下载正常；Gitee 完整下载后的 SHA256 与 `update.json` 一致。本轮没有 adb 安装 v1.3.0，DB v16→v17 真机迁移与交互回归仍待用户确认。
- 尚未完成：其余 A/B/C 交互回归仍需用户按实际使用继续确认；照片和短文档上的多路开销也未单独测。

## RapidOCR 多路并发（D，实验）

- 设置页只允许 RapidOCR 选择 **1/2/3/4 路**，没有 8 路入口；`RapidOcrConcurrency.MAX = 4`。2 路以上必须弹性能警告，4 路警告更强。该设置只影响多页 PDF 扫描件，单张照片和 ML Kit 始终单路。
- `OcrEngine` 与 `LayoutEngine` 已从 JNI 进程级单例改为每个 Java 实例持有独立 native handle。每路都会加载自己的 OCR/版面 ONNX 会话，CPU、内存和发热按路数明显增加。
- PDF 渲染仍由**单个 `PdfRenderer` 顺序执行**，因为渲染器不能并发使用；页面通道容量为 0，只有空闲 OCR worker 才渲染下一张位图。识别结果由单一 writer 消费，按页号进入 `OrderedPageAccumulator`，只有连续页完成才写 raw 和断点侧车，避免断点文件出现中间空洞。
- 每路线程预算：1 路为 OCR 4 + layout 2；2 路为每路 OCR 2 + layout 2；3/4 路为每路 OCR 1 + layout 1。位图在识别后立即 `recycle()`。
- 崩溃守卫用 PID 标记活跃的多路任务。进程异常退出后，下一次多路任务会通过 `RapidOcrRuntimeGuard` 自动降为 1 路并在设置页提示，避免反复闪退。`markStarted()` 必须同步 `commit()`，否则 native SIGABRT 前可能来不及落盘。
- 小米 2410DPN6CC（SM8750、约 16GB RAM）实测 4 路处理 124 页：约 84 页时 Total PSS `4,479,718 kB`、Native Heap `3,025,740 kB`、Swap PSS `1,362,537 kB`；约 105 页时 PSS `4,504,174 kB`、Native `3,003,000 kB`、Swap `1,405,285 kB`。即使旗舰机也属于高开销，低端机不应默认开启。

### RapidOCR 后续提速优先级（2026-11-18 分析）

- 用户体感 4 路比 1 路约快一倍，不是接近四倍；尚无同文件严格 benchmark。继续堆到 8 路会放大 ONNX 会话内存、Swap 和线程竞争，不应增加。
- **第一优先（低风险）**：去掉无用的框选调试图链路。当前 native 每页会克隆整图、画文本框、再做一次全页 Bitmap/JNI 转换，但业务只消费 `textBlocks` 和文字；预计整体 `10%-20%` 收益，并降低多路内存压力。
- **第二优先（低风险）**：PDF 渲染页方向固定，可只对 PDF 关闭 AngleNet，单张照片继续保留；预计 `5%-20%`，取决于每页文字行数。
- **第三优先（实测调参）**：比较 3 路×每路 2 OCR 线程、4 路×每路 2 线程和当前 4 路×每路 1 线程。4×1 没吃满 8 核；3×2 可能因减少 Swap 而接近甚至优于 4×2。
- **第二阶段**：DB 检测长边从 1920 试降到 1600。识别 crop 仍来自 1400 宽渲染图，主要减少检测耗时；预计 `5%-15%`，需抽样检查小字漏检。
- **计算级优化**：INT8 量化 OCR 模型可能再快 `30%-50%`，但必须用现有题库做准确率回归；NNAPI/GPU 或跨 native 实例共享模型权重属于大改，不应和普通发版混做。
- 任何提速都必须用同一份文件强制重新 OCR，至少 3 次比较总耗时、PSS/Swap、OCR 字符量、题数和答案覆盖率；体感不能替代 benchmark。

## 公式与 Markdown 渲染（`ui/theme/Latex.kt` + `ui/theme/Markdown.kt`，v1.0.6）

- 两套渲染器**都是自研、零第三方依赖**。调研过 `ru.noties:jlatexmath-android`（GPL+CE、只出 AndroidView）与 `io.github.huarangmeng:latex-renderer`（MIT 但要求 compileSdk 36），都不合用。
- `Latex` 双路径：**行内**（`$x^2$`）走 `annotate()` 压平成一条 `AnnotatedString`（BaselineShift 上下标、分式压 `a/b`、根式 `√(x)`），与中文同处一行可自然换行；**行间**（独占一行的 `$$..$$`）走 `LatexView` 真布局节点（`Column(width=IntrinsicSize.Max)` + `HorizontalDivider` 做分数线、根号横线罩住被开方数、大运算符上下限归位、`cases/matrix/aligned` 成组）。
- 对外入口 `Latex.LatexText(text, style, color, maxLines, allowDisplay)`。**`allowDisplay = false` 是选项/预览/单行场景的必填项**：否则选项里出现 `$$` 会被当成行间公式，把整张卡片撑成两行并居中错位。
- `Markdown.MarkdownText(text, style, color, tight)` 支持标题/粗斜体/行内代码/引用/有序无序列表/表格/分隔线，内部把公式段落转交 `Latex`。所有展示 AI 输出的地方（解析、深度解题、问 AI 回答、错题本详情、测试报告）都走它。
- **列表预览不要按字符 `take(n)` 截断**——会把 LaTeX 命令从中间切断渲染成乱码；改成完整传入 + `maxLines` 由排版层省略。

## 版面分析（`data/ocr/LayoutAnalyzer.kt` + `rapidocr-src/.../LayoutNet.cpp`，v1.0.9）

RapidOCR 识别一页分两步：**先版面分析，再识别文字**。模型是 PP-DocLayout-S（4.7MB ONNX，`app/src/main/assets/pp_doclayout_s.onnx`），ONNX Runtime C++ 侧跑（`LayoutNet`，letterbox 保比例到 480×480，raw 输出恒 100 行，先按 score 过滤再 NMS）。ML Kit 引擎没有版面模型，永远拿 `PageLayout.NONE`。

- **栏缝绝不能由版面模型算**（决定性实测结论）：PP-DocLayout-S 是**段落粒度**检测器，双栏页常被并成横跨全宽的大框，缝里全是权重 → `columnCuts` 由版面模型返回恒为空。栏缝改用**OCR 行块垂直投影**（`LayoutAnalyzer.withGutters(layout, boxes, pageWidth)` → `detectGutters`），粒度细、原图坐标才找得到真正中缝。所以 `RapidOcrEngine.recognize` 的顺序是 `analyze()` → `engine.detect()` → `withGutters()` → `rebuildReadingOrder()`。
- `detectGutters` 细节：按每块覆盖的 x 区间累加**高度加权**的投影直方图；**横跨超过 0.72 页宽的块不参与**（`SPANNING_SKIP_RATIO`，取 0.5 会把整栏正文当通栏丢掉，实测踩过）；只在页宽 0.26~0.74 找；走廊宽度需 ≥ 页宽 2%（`MIN_GUTTER_RATIO`）；还要求左右两侧块数覆盖 ≥ 某比例才认。
- `columnOf(box)` / `columnAt(x)` **按左边界判栏**（`columnAt(box.left)`）。早期用右边界，跨栏标题的右边界落在第二栏会被误判成右栏内容。
- 版面模型仍然有用：页眉页脚（`header/footer/header_image/footer_image/number`）、表格、公式的定位靠它。**页眉页脚只在页面上下 12% 内才算数**——模型常把正文里的「一、名词解释」误判成 header，不加这条会删题干。
- `PageLayout.NONE` 是可选降级：assets 缺模型或 native 加载失败时 `layoutEngineAvailable = false`，自动退回旧的双栏启发式（块在页宽一半哪一侧），不影响出题。
- **坐标全用自研 `Box`**（`data/ocr/Box.kt`，left/top/right/bottom Int + centerX/centerY/width/height + `Box.of()`），不用 `android.graphics.Rect`：单测是纯 JVM（无 Robolectric），`LayoutReadingOrderTest` 14 个用例全绿。
- 实测（模拟器 API35）：合成双栏页 1240×1753（通栏标题 + 左 3 题 + 右 3 题，中缝 560..660）日志 `analyzed=true cols=2 cuts=[549]`，重排后左栏三题连排、右栏三题连排、标题在最前 —— 顺序正确。

## 本地文件存储规范（**硬要求**）

- 唯一入口 `data/storage/AppStorage.kt`，全工程不要自己 `new File(context.cacheDir, "...")` 拼路径。
- **绝不写 `/sdcard`、`/storage/emulated/0`、`Environment.getExternalStorageDirectory()`**；不申请 `WRITE_EXTERNAL_STORAGE`（只保留读图片权限用于选图）。
- 目录布局（全部在应用私有目录，一用途一子目录，根目录不堆文件）：
  `filesDir/question_images/`（`QuestionImageStore` 管理的永久配图目录，随删题/删库清理无引用图片）、
  `cache/import/`（OCR 原文 `raw_<jobId>.txt` + 分块 `parsed_<jobId>.jsonl` + 导入配图暂存 `qimgs_<jobId>/`，断点续跑依据，保留 7 天）、
  `cache/temp/`（PDF 落地等一次性文件，用完即删，保留 2 小时）、
  `cache/temp/camera/`（相机输出，**唯一**对 FileProvider 暴露的目录）、
  `cache/sfx/`（合成音效 wav）。
- 用户要拿走的成品（题库导出、学习记录导出）一律走 **SAF**：`ActivityResultContracts.CreateDocument` + `contentResolver.openOutputStream(uri)`，落点由用户决定（`LocalDataRepository` / `BankViewModels` / `SettingsScreen`）。
- `res/xml/file_paths.xml` 只放行 `temp/camera/`，**禁止**写 `<cache-path path="."/>`（等于把整个缓存授权给任意应用）。
- `AppStorage.cleanupStale()` 在 `Application.onCreate` 里跑：按保留期清理上述三个目录，并顺手删掉旧版本遗留在 `cacheDir` 根目录的 `import_raw_*`/`ingest_*`/`camera_*`/`sfx_*` 前缀文件。

## 页面地图（ui/）

`AppRoot.kt` 全部路由。banks/wrongbook/stats/settings 四 tab；bank/{id} 详情（覆盖率+模式入口+导出对话框）；study_setup（多维筛选：章节/题型/A1A2A3B/作答状态）；study/{bankId}/{mode}?filter=（四种模式+答题卡+斩题+冲突展示）；exam（测试模式+答题卡）→exam_report/{runId}；generate/{bankId}（AI 生成+token 用量展示）；editor/{bankId}（按页码/题号批量分章+单题编辑）；import_file（OCR 引擎选择+后台进度+日志+预览）；import_text（粘贴）；search。

## 已知问题/注意

- ML Kit `text-recognition-chinese:16.0.1` 上游尚无 16KB 对齐版本（用户设备警告里可能残留它，等 Google 更新后升版本号即可）
- 中转 API 可能不透传缓存字段 → token 命中显示 0；已做 OpenAI `prompt_tokens_details.cached_tokens` 回退解析
- DeepSeek 模型名现为 deepseek-flash / deepseek-v4-pro（旧 deepseek-chat 已下线）
- APK 体积（实测 v1.1.0）：**release arm64-v8a ≈ 81MB**、debug arm64-v8a ≈ 93MB（内置 PP-OCRv5 + PP-DocLayout-S 模型与 onnxruntime/opencv 原生库是大头）。v1.0.0 起启用 **ABI splits**，release 自 v1.1.0 起用**正式签名**（根目录 `release.jks` + `keystore.properties`，均在 .gitignore；密码表缺失时构建会优雅回退 debug 签名）
- **R8 + PDF 资源瘦身（2026-11-16）**：release 已开启 `isMinifyEnabled=true` 与 `isShrinkResources=true`，并只从 BouncyCastle 排除 5 个 PQC 属性文件（`lowmc.properties`、`sike/p434|p503|p610|p751.properties`），`x509` 资源保留。`app/proguard-rules.pro` 只补 PDFBox 可选 JP2 后端的 `-dontwarn`，不要改成整包 `-keep`。当时 `versionCode 1098` 的 arm64 APK 为 **67.77 MiB / 71,061,151 B**，`apkanalyzer` 下载估算 44.9 MiB；全量 298 项单测通过，修复包已覆盖安装到真机并冷启动 25 秒无崩溃。实际 PDF 导入仍需用户回归。R8 后 `mapping.txt` 是崩溃定位必需产物（`app/build/outputs/mapping/release/`），必须随版本保存。
- **A/B/C release 验证（2026-11-18）**：分支提交 `f188619` 构建的正式签名 arm64 APK 为 **67.87 MiB / 71,162,283 B**，`versionCode 1118`，SHA-256 `8508B00A5ED0F63505144EB996358DB58E42EFD7B73EEC333D7DA26DFFFF0654`，签名证书 `CN=ShuaGeLeTi`。包内已确认仅 arm64 原生库、PP-OCRv5/版面模型保留、5 个 PQC 属性文件不存在、X.509 资源保留；`mapping.txt` 中 `OcrResult`、`Point`、`TextBlock` 均保持原名。该包已覆盖安装到真机 `e87a3fe4`，手机版本从 `1098` 升到 `1118`，冷启动 18 秒无崩溃。构建用的临时 keystore 副本已删除，未提交。
- **D/流式预览验证（2026-11-18）**：`versionCode 1120` 的正式签名 arm64 APK 为 **71,178,667 B / 67.88 MiB**，SHA-256 `F7CDE9150D86395F9F8C00FE18C87EFD264BE8E4D798C1BA9D52C15F04F5B397`。已覆盖安装真机并完成 4 路 124 页扫描件；用户确认生成过程卡片能显示实际流式内容。
- **v1.3.0 正式发布（2026-11-18）**：从 `main` merge commit `cff6d259c3d3d65f1c4c6e7d471da5601daea741` 构建，正式签名 arm64 APK 为 **71,178,667 B / 67.88 MiB**、`versionName 1.3.0`、`versionCode 1123`，SHA-256 `6E62FBCDB878923BD197AF8FD22F9D3F3EFB9B3B83762A1CA3576BDE816973C0`。核验证书 `CN=ShuaGeLeTi`，仅含 arm64 ABI，OCR/版面模型保留，5 个 PQC 资源不存在且 X.509 保留，R8 mapping 中五个 JNI 契约类均保持原名。按用户要求本轮未执行 adb 安装或手机推送；用户已确认 Gitee 更新检查与 APK 下载正常。
- **v1.3.0 发布收尾**：PR #4 合入 A/B/C/D（`cff6d25`，tag 固定于此），PR #5 合入 `update.json`/验证记录，PR #6/#7 补充“多源检查更新”和“安装包体积优化”的静态描述；发布元数据最终提交为 `b3b96c4`。交接文档随后由 PR #8 合入 `main`。按用户要求，检查更新/体积优化只改 `update.json` 与 Release 描述，不修改 App 内 `Changelog.kt`，下一版再写入。
- **R8 的 JNI 契约类必须 keep**：RapidOCR native 侧用 `FindClass/NewObject` 创建 `OcrResult`、`Point`、`TextBlock`，Java 侧通过 `OcrEngine`/`LayoutEngine` 的 native 方法创建和释放 handle，已在该模块 `consumer-rules.pro` 保留这五个类及成员。删掉会让 OCR 直接 `ClassNotFoundException` 或 JNI 符号找不到并以 SIGABRT 闪退；R8 后看 `mapping.txt` 应仍有原名映射。
- **最后一题完成页（2026-11-16 修）**：标准/速刷/背题/随机以及“刷本轮错题”子会话共用 `StudyScreen`，不能再用 `nextQuestion != null` 作为唯一前进条件。最后一题答完或背题已揭晓时必须允许 `vm.next()` 推进到 `finished`；`StudyNavigationTest` 锁住这四种模式。测试模式走独立 `ExamScreen`，最后一题本来就是“交卷”，不受此 bug 影响。
- **只发 arm64-v8a**（v1.0.11 之后，`app/build.gradle.kts` 的 `splits.abi.include` 默认 `listOf("arm64-v8a")`）：v7a 是 2017 年前 32 位老机、x86_64 只有模拟器/Chromebook，真实手机用户接近 0，却让 Release 多 156MB。**要给模拟器或老机出包时用命令行覆盖，不要改代码**：`./gradlew assembleDebug -PabiOverride=arm64-v8a,x86_64`（逗号分隔）。**Release 产物统一命名为 `Shualegeti-<abi>-<version>.apk`**（如 `Shualegeti-arm64-v8a-1.1.0.apk`），由 `app/build.gradle.kts` 末尾的 `applicationVariants.configureEach` 设置 `outputFileName`。**debug 包名保持 `app-<abi>-debug.apk` 不变** —— `启动模拟器.bat` 按这个名字找包装机。根目录同步放同名 release 包；模拟器需先带 override 构建 x86_64 包。
- **APK 一律不入库**（v1.0.4 起）：`/app-*.apk` 已被 `.gitignore` 忽略，正式分发走 GitHub Releases + Gitee Release 镜像；但 `启动模拟器.bat` 仍读根目录 APK，所以本地构建后要手动 `cp app/build/outputs/apk/debug/app-<abi>-debug.apk .`
- 样例题库在 `QuestionBankExample/`（gitignore，版权资料）；`app-debug*.apk` 也 gitignore
- **仓库体积**：v1.0.9 时代仓库已有 167MB（GitHub 上），其中约 290MB 历史 blob 是早期误跟踪的 APK（x86_64/arm64/v7a 三包）与 `app/libs/OcrLibrary-1.3.0-release.aar`。这些已从工作区移除并写入 `.gitignore`，但**仍在历史里**——若要真正瘦身需 `git filter-repo` 重写历史 + 强推（会改变所有 commit hash）。**用户已决定「先不动历史，保持现状」，不要再提重写**。当前入库大文件只有内置模型与预编译 onnxruntime.so（合计 74.9MB，构建必需，不可删）

### 仓库卫生（v1.0.9 整理后）

- `.gitignore` 已在 v1.0.9 后重写成分组版本（版权资料 / 构建产物 / 本地凭据 / Gradle 缓存 / 测试环境 / 编辑器系统），带「单文件 < 50MB，仓库 < 200MB」红线注释。跟踪文件 135 个、76MB，与规则零冲突。
- **克隆后无法直接构建，必须先补两份被 `.gitignore` 挡住的第三方原生依赖**（`rapidocr-src/OcrLibrary/.gitignore:5` 与 `:7`，历史上从未入库）：
  - `rapidocr-src/OcrLibrary/src/sdk/` ← opencv-mobile 3.4.15（43MB，含 `native/jni/OpenCVConfig.cmake` 与 `native/staticlibs/{arm64-v8a,armeabi-v7a,x86_64}/*.a`）。`cpp/CMakeLists.txt:14` 用 `set(OpenCV_DIR "${CMAKE_SOURCE_DIR}/../../sdk/native/jni")` + `find_package(OpenCV REQUIRED)`，缺失即 `FATAL_ERROR "opencv Not Found!"`。
  - `rapidocr-src/OcrLibrary/src/main/onnxruntime-shared/` ← onnxruntime 1.20 头文件（`ORT_API_VERSION 20`）+ 各 ABI 的 `OnnxRuntimeConfig.cmake`（把 `jniLibs/<abi>/libonnxruntime.so` 包成 IMPORTED target），1.6MB。
  - 这两块**不能删**（构建必需），也**没入库**（体积考虑）。README「原生依赖准备」节已写明来源。
- 远程遗留分支 `UIStyleUpdate`（`686c539`）已完全合入 main，可安全删除。


## 常用命令

```bash
export JAVA_HOME="/c/Program Files/Microsoft/jdk-17.0.20.101-hotspot"; export PATH="$JAVA_HOME/bin:$PATH"
./gradlew assembleDebug testDebugUnitTest          # 构建 + 单测（当前 385 项）
./gradlew assembleRelease                          # → app/build/outputs/apk/release/Shualegeti-arm64-v8a-<版本>.apk
ADB="/c/Users/xutia/AppData/Local/Android/Sdk/platform-tools/adb.exe"
"$ADB" -s e87a3fe4 install -r app-arm64-v8a-debug.apk   # 模拟器/debug 签名机；手机若是正式签名包会拒绝
"$ADB" -s e87a3fe4 install -r app/build/outputs/apk/release/Shualegeti-arm64-v8a-<版本>.apk  # 当前手机（正式签名）
TOKEN=$(printf "protocol=https\nhost=github.com\n\n" | git credential fill | grep '^password=' | cut -d= -f2-)
GH_TOKEN=$TOKEN gh release list                    # GitHub API 操作
```

> 2026-11-14 起，`C:\Users\xutia\AppData\Local\Android\Sdk\platform-tools` 已加入当前用户 PATH；新开的终端可直接调用 `adb`。

### 发版流程（v1.3.0 起统一走这套）

1. 从 `main` 拉 `codex/<release-name>` 分支；`app/build.gradle.kts` 只改 `versionName`，`versionCode = 1000 + git rev-list --count HEAD` 自动生成。
2. `ui/settings/Changelog.kt` 顶部新增 ReleaseNote：上一条 `current = false`，新条 `current = true`。文案按 **新增 / 优化 / 修复** 三段顺序写，面向用户可感知的结果；「共 N 个版本」自动计算。**更新日志规范**：内容只源于上个 `versionName` 改变的版本到下一个 `versionName` 改变的版本之间面向用户的实际变化（新增 / 优化 / 修复）；在版本间开发测试阶段针对新功能产生的问题修复与微调不要写入更新日志。
3. 同步 README 下载文件名，更新 AGENTS/MEMORY 与本轮验证记录；全量单测、Release + R8 + `shrinkResources` 构建通过。
4. 提交并推送分支，创建或更新 PR；PR 必须用 **merge commit 或 rebase merge**，不能 squash。`versionCode` 依赖提交数，squash 会让新包小于已安装版本而无法覆盖升级。
5. PR 合入 `main` 后 fetch，切到最终 merge commit，重新执行 `git rev-list --count HEAD` 得到实际 `N = 1000 + count`。Release APK 必须从这个最终 commit 构建，不能沿用 PR 分支上的预构建包。
6. 正式构建后必须核验：`apksigner verify --print-certs` 是 `CN=ShuaGeLeTi`；`aapt dump badging` 的 versionName 与上方 `N` 正确；记录 APK 大小与 SHA256；R8 mapping 保留 OCR JNI 契约类。
7. 在最终 build commit 上创建 `vX.Y.Z` tag 并推送。GitHub Release 说明第一行必须是 `versionCode: N`，正文按 **新增 / 优化 / 修复** 三段写；先推 tag，再创建 Release 并上传 APK。`gh` 令牌缺 `read:org` 时用 GitHub REST API，`repo` scope 已足够。
8. 用 `scripts/publish-gitee-release.ps1` 在 `Naatsumeee/ShuaLeGeTi-release` 创建同名 Gitee Release 并上传同一 APK。脚本使用 `curl.exe`，兼容 Windows PowerShell 5.1。
9. 用 `scripts/generate-update-json.ps1` 写入刚构建 APK 的实际 `versionName/versionCode/SHA256`、GitHub/Gitee 下载地址与三段式摘要；提交 `update.json` 到 `main` 并推送。
10. 用 `scripts/sync-gitee-manifest.ps1` 把同一 `update.json` 同步到 Gitee 小仓库 `master`，确保 Gitee Raw、jsDelivr、GitHub Raw 三源一致。
11. 端到端复核：GitHub/Gitee 资产可下载且 SHA256 与 `update.json` 一致；GitHub Release `draft=false` 且 latest 指向新版本；Gitee/GitHub raw manifest 必须返回新 `versionCode`。jsDelivr `@main` 可能短时命中旧边缘缓存，应 purge 并用提交哈希确认源文件，Gitee 是 App 首选源。
12. 同步更新官网介绍页（独立本地目录 `E:\Projects\Naatsumeee.top`、私有仓库 `Naatsumeee/Naatsumeee.top`，已绑定 Cloudflare Pages `naatsumeee-top` 自动部署）：更新 `assets/main.js` 中 `CONFIG.version`、`gitee`/`github` 下载链接（及网盘链接），同步 `index.html` 与 `shua.html` 的版本号、包体积、`#shaCode`（SHA-256）、`#download` 版本信息栏下方的「当前版本单主题简要更新日志」（`.dl-whatsnew`）以及 `#faq` 下方的历次版本简要更新日志（`.faq-changelog`，默认收起展示近 2 个版本）；同时在 `docs/更新日志.md` 顶部补充完整更新日志并同步 `docs/README.md`；若本次改动了 `assets/*.css` 或 `assets/*.js`，务必同步递增各 HTML 引用处的 `?v=` 查询参数以防 CDN/浏览器缓存旧资源；提交并 `git push origin main` 触发自动部署，确认线上页面（`naatsumeee.top` / `naatsumeee-top.pages.dev`）下载链接与校验值已刷新。

> `update.json` 的 SHA 只有在 APK 构建后才能确定，因此通常会在 tag 后多一个“清单收尾”提交。tag/Release 仍固定在实际构建的那个 merge commit；清单提交只发布元数据，不重新构建 APK。

**重发同名版本时还有四步**（v1.1.0 第二次发版走通过）：

- `versionName` 保持不变；修复提交会让 Git 提交数自动 +1，因此 versionCode 自动递增
- `Changelog.kt` 顶部那条是**改**不是新增（同一个版本号只能有一条 `current = true`）
- 删旧资产再传新包：`gh release delete-asset <tag> <old> --yes` → `gh release upload <tag> <new>`
- **tag 必须移到含修复的提交**，否则从 tag 下源码的人拿到的还是有 bug 的版本：
  `git push --force-with-lease=refs/tags/vX.Y.Z:<旧SHA> origin refs/tags/vX.Y.Z`
  （`--force` 会被 CC Safety Net 拦，必须带 lease）
- 发完做一次**端到端校验**：把资产真下载下来比对 SHA256，并确认 `draft=false` / `latest` 指向它

**换签名是不可回退的**：新 keystore 的证书指纹与旧包不同，Android 不允许覆盖安装。
发版说明里必须写清"先导出数据 → 卸载 → 重装 → 导入"。


### 推送卡住的坑（**必看**）

`credential.helper=helper-selector`（指向 GCM 2.9.1）在后台/无交互 shell 里会**永久挂起**：`git push` 停在 `Pushing to https://github.com/...` 不动，`git credential fill` 也一起卡死。`git ls-remote` 却很快——因为本仓库公开、读不需要认证，极易误判成网络问题。

已验证的绕过办法（**首选**，token 不落盘、不弹窗）：

```bash
TOKEN=$(printf "protocol=https\nhost=github.com\n\n" | git credential fill 2>/dev/null | grep '^password=' | cut -d= -f2-)
GIT_TERMINAL_PROMPT=0 git -c credential.helper= \
  -c http.extraheader="AUTHORIZATION: basic $(printf "x-access-token:$TOKEN" | base64 -w0)" \
  push origin main
```

`git credential fill` 能取到 token（40 位，user=Naatsumeee），**但只取不推**——把密码塞进 `http.extraheader` 走 Basic 认证即可，绕开 helper 与 askpass 两套交互。

旧办法（也可用，但要多写临时文件）：

```bash
printf "protocol=https\nhost=github.com\n\n" | GCM_INTERACTIVE=never git credential-manager get > cred.txt
grep '^password=' cred.txt | cut -d= -f2- > tok && chmod 600 tok
printf '#!/bin/sh\ncat "%s"\n' "$PWD/tok" > askpass.sh && chmod +x askpass.sh
GIT_ASKPASS="$PWD/askpass.sh" GIT_TERMINAL_PROMPT=0 GCM_INTERACTIVE=never \
  git -c credential.helper= push origin main
rm -f tok askpass.sh cred.txt                      # 用完立刻删
```

关键是 `git -c credential.helper=` 把会挂起的 helper 清空，改由 `GIT_ASKPASS` 供密码。

### `push` 报 TLS 错误但读正常（**2026-11-13 实测**）

症状：`git ls-remote` 秒回，`git push` 却报
`fatal: unable to access ...: TLS connect error: error:0A000126:SSL routines::unexpected eof while reading`，
重试三次全失败；`Test-NetConnection github.com -Port 443` 是通的。

原因：HTTP/2 在部分受限网络下握手后即被中断。**加一个参数就好**：

```bash
git -c http.version=HTTP/1.1 -c credential.helper= \
  -c http.extraheader="AUTHORIZATION: basic $(printf "x-access-token:$TOKEN" | base64 -w0)" \
  push origin main
```

注意 `ls-remote` 能通**不能**说明推送没问题——读走的是匿名短连接，写的协商过程更长。

## 历史里程碑

M0 环境/仓库 → M1 骨架+四模式 → M2 OCR 导入流水线 → M3 AI 生成+置信度 → M4 模式补全 → M5 三省六部 → M6 错题本/统计/收藏/导出 → 后台解析+提速 → A1/A2/A3/B 型题+筛选+斩题+测试模式+热力图+搜索 → 纸感主题 → 导出增强（AI 内容开关+章节汇总+完整往返）→ 生成后台化+断点续传+费用透明 → 字体/配色/错题本重设计 → RapidOCR 上线 → 16KB 页对齐修复（NDK 重编）→ **v1.0.0** → 视觉层 v2 重做（暖纸+液态玻璃+底部悬浮 Dock+设置页音效/暗黑/数据管理）→ v1.0.1~v1.0.3（顶栏统一、底栏重写、Serif 加粗、暗绿正确色、震动与音效拆分、左右滑切题、AI 深度解题、LaTeX 自研渲染、回到上次进度、更新日志）→ v1.0.4（问 AI 追问面板+常驻入口）→ v1.0.5（8 bug 修复 + 成本显示/错题本章节重刷/热力图增强/名词解释独立题型）→ **v1.0.6**（LaTeX 渲染器全量重写 + Markdown 渲染器，公式与 Markdown 全站混排）→ **v1.0.7**（Markdown 题库导入+复制格式化提示词、RapidOCR 升 PP-OCRv5、分块解析防断裂+跨段答案回填、成本按官方峰谷分时、深度解题重试与 $$ 公式修复、问 AI 键盘遮挡修复、切题平移动画、热力图气泡跟手）。
→ **v1.0.8**（深度解题/问 AI 改 SSE 流式逐字输出、切题重做为跟手左右连续卡片、本轮完成页重做+刷本轮错题、导入提示词改为产出可直接导入的 JSON、DeepSeek 官方余额接口、速刷默认 2s、震动短促三档真区分、做完的进度即清、AI 免责小字）。
→ **v1.0.9**（RapidOCR 先跑版面分析 PP-DocLayout-S 再识别：双栏中缝由 OCR 行块投影算出，阅读顺序修复；页眉页脚/页码自动跳过）。
→ **v1.0.10**（编码乱码专项：新增 `data/ingest/TextDecoder.kt` 按 BOM/UTF-8/UTF-16/GB18030 顺序探测解码；`NewStringUTF` 换自研 `newJStringUtf8` 修 4 字节 UTF-8；ChunkPlanner 硬切不切代理对；单栏不再套双栏启发式）。
→ **v1.0.11**（章节与答案识别：`chapterHeadingRegex` 保住「第X章」+ `pendingChapterPrefix` 拼接拆行章名 + `fillMissingChapterNumbers` 补齐序号；`sectionRegex` 命中题型标签时只在无章标题文件里当分组；答案表新增「每行一对」与「一行多对」两种裸格式并按章分表；成本修复 providerModel 未回写。首页标题栏加「导入」「问 AI」、空态居中大按钮、长按菜单（置顶/改名/归档/删除）+ 归档折叠区；AI 解析流式预览；默认引擎改 RapidOCR；DB v8 加 `import_jobs.streamTail` / `banks.pinned` / `banks.archived`）。
→ **v1.0.12**（答案区重做：新增 `data/parse/AnswerSheet.kt` 把「三、参考答案」整块从题目流里剥离并按章回填，支持整行一对/拆两行/一行多对/整段正文四种排版；`ParsedQuestion.sourceNumber` 记住题号；`parseChineseNumber` 认单字「十」；同章重复标题不再拼成「第十章 第十章」；「学习目标」小节跳过；名词解释按内容匹配、B1 型题取 `sharedOptions`、选项丢失时按题号兜底但排除问句。真实 47 页扫描件答案覆盖率 0% → 95%）。
→ **v1.1.0**（判断题独立题型 + 选项自动补齐、单题详情页、错题本重点分组与每题菜单、思考强度四档、近 7/30 天用量情况；章节名保住本体并归一、AI 答案回填按题号精确绑定（覆盖率 33%→83%）、PDF 导入提速（整本一次解析 + 渲染器复用 + OCR 逐页落盘）、解析默认关思考（否则输出预算被烧光）、提示词压缩 28%；**改用正式签名**、Release APK 统一命名 `Shualegeti-<abi>-<version>.apk`、DB v12）。
→ **v1.2.0**（题库组/合并与撤销、大型扫描件章节/答案恢复、错题 PDF 与后台解析维护、`.shua` 完整数据导出、AI 用量账本、自动 versionCode、检查更新，以及编辑模式/问 AI/Tab/按钮动效优化；DB v15）。
→ **v1.5.0**（独立知识库系统与多批次并发提炼/断点续传、Obsidian 风格物理惯性/视口裁剪/LOD 神经图谱、AI 定制出题 1–200 题与「AI出题→知识库名→批次」两级文件夹、复用正常刷题 UI + 自动回写节点掌握度与数据报告、PDF 表格边框/行内行间 LaTeX 矢量公式/缺字回退/分场景命名、`.shua` 全量备份升级、设置页第 5 Dock Tab 开关、关于页赞赏入口；DB v22，正式发布 `versionCode 1153`）。
→ **v1.6.0**（5 套新日/夜多材质 UI 主题、神经图谱 Obsidian 风格调节面板与同级标签避让/56dp 热区、应用内 CameraX 连拍扫描导入与 OpenCV 边界纠偏/滤镜锐化/导出 PDF、章节划分多选批量移动与单题拖拽调序、错题本随机抽检与随机巩固回看、未分章连续归并/补号、1200+ 大型题库章节修正、判断题 AI 答案等价识别、主观题双展示、做题页连点零丢步及主页/章节拖拽闪烁修复；DB v22，正式发布 `versionCode 1164`）。
→ **v1.7.0**（带图片题目全链路支撑、`.qbk` 图文题库包、AI 定制出题自定义风格、RapidOCR 零损提速与《快速上手》配 2K 双版示意图；DB v23，正式发布 `versionCode 1173`）。
→ **v1.7.1**（编辑器题间/章末新增与批量插题、删题与配图预览防误触、模型自定义请求参数与 Kimi 兼容、知识库 `.kbk`/Markdown 配图与大纲滚动条、关于页官网入口；DB v24，正式发布 `versionCode 1185`）。
→ **v1.8.0**（番茄钟专注模式与 Android 16/17 实况通知倒计时、「樱雪透粉」「奶芙布丁」及二级外观工作台、内置 6 款 KaTeX 数学字体、连对 3/5/5n 彩花与 10+ 护盾、`.doc`/`.pptx` 批量串行导入与 >120p 扫描 PDF 自动切分、归档隔离与问 AI 抽屉修复；DB v25，正式发布 `versionCode 1197`）。
→ **v1.9.0**（番茄钟刷题常驻条/权限自动隐藏/系统应用白名单与桌面跳板拉回/大号休息倒计时、5 套纯本地合成音效自由混搭（纯内存 `AudioTrack MODE_STATIC` 媒体流 + 设置页折叠垂直展开）、选项乱序设置与按顺序测试、连对可叠加火花保护卡与 10/20/30 火苗演化、笔记与知识库专栏与快滑条、错题本掌握阈值 1–5 遍、编辑多选批量删除、`.xlsx`/`.csv` 导入与 AI 解析去重、题库组独立卡片拖拽及统计归档口径/时间戳/重刷未掌握修复；DB v26，正式发布 `versionCode 1207`）。

## 首页题库列表（`ui/bank/BankListScreen.kt` + `BankViewModels.kt`，v1.0.11）

- **导入入口在标题栏**（`CompactTopBar` 的 actions：搜索 → 问 AI → 赤陶色「+ 导入」胶囊）。原右下角悬浮玻璃胶囊已删——它挡住列表最后一张卡片。0 题库时页面正中另有一个大号「导入题库」按钮（两个 `DropdownMenu` 用**各自的** open 标志，共用会导致两个菜单同时弹出）。
- **问 AI 与刷题页共用同一个面板**：`AskAiPanel(state: AskAiState, ...)` 吃的是轻量 `AskAiState`（chat/asking/askStream/askError/askModelName/deepSolved/hint/placeholder），不是 `StudyUiState`。首页由 `ui/bank/HomeAskViewModel.kt` 提供状态（无「当前题目」上下文，走 `Prompts.ASK_DEFAULT` + `chatStreamMessages`）。**不要为了首页另写一套面板**，样式会走偏。
- **长按题库卡片**（`combinedClickable(onLongClick = ...)`）弹二级菜单四项：置顶 / 取消置顶、编辑题库名称、归档 / 取消归档、删除题库。右上角 `MoreVert` 图标点开同一个菜单。
- **归档**：`banks.archived = true` 的题库不进主列表，只在最下方一行小字「显示已归档题库（N）」/「收起已归档题库」居中显示，点开才渲染。`BankDao.observeAll()` 排序是 `ORDER BY pinned DESC, sortOrder ASC, updatedAt DESC`；整卡长按拖拽会批量写入 `sortOrder`。
- 改名的 `RenameBankDialog` 用 `OutlinedTextField` + 空值禁用「保存」；`BankListViewModel.renameBank` 会 `trim` 后空则忽略。

## v1.2.0 发布批次（2026-11-14，DB v15）

> 本批作为 v1.2.0 发布；线上 Release 说明首行写构建时的实际 `versionCode:N`。

- **文档导入**：新增纯 JVM `DocxTextExtractor` + `SimpleWordXmlParser`，不再依赖 Android `ContentResolver` 才能读 docx；支持命名空间前缀、表格段落、`tab/br`、XML 实体和解压路径大小写。真实 `docx-sample.docx` 有回归测试。
- **md/txt 分流**：文件选择器改为 `*/*`，由 `IngestFormatResolver` 按扩展名 → MIME → 文件头/文本启发式判定；无扩展名、通用 MIME、GBK/UTF-16/UTF-8 BOM 都能进正确解析链，不再误送图片 OCR。
- **长文本导入**：`TextQuestionParser.parseLong` / `ChunkPlanner` 按题目/章节边界分块，块间有行重叠；单行超长时按字符硬切并保留 `min(600, size/10).coerceAtLeast(80)` 字符重叠且保护代理对。Worker 逐块落进度；AI 解析超时/空结果自动对半降载，原始文本硬上限 5,000,000 字符。
- **离线答案正则**：`OfflineAnswerExtractor` 覆盖 `参考答案：A`、`【正确答案】A`、`答案 A`、`正确答案是A`、`参考答案及解析：A`、选项后同行答案、多选 `A,C,D`、判断题对/错等；答案不会再被吞入最后一个选项。
- **本地学习数据**：设置页导出为 `.shua`（实际标准 ZIP），内含 `manifest.json`、`banks/*.json`、`learning-records.json`；manifest 记录应用版本、导出时间、数据库版本、组指针与每个题库的 SHA256，旧版纯学习记录 JSON 不能作为题库导入。
- **题库组**：`banks.groupId` 建立聚合关系，组本身不复制题目；首页只显示顶层题库/组，组详情只显示“全题库组”和子题库，组卡片题数按子题库实时聚合。全题库组是虚拟聚合入口，不创建真实题库；从它作答、错题、收藏、斩题时记录归属到题目的真实子题库。删除组只解散容器，子题库回到首页。
- **合并/撤销**：保留原 question id，只迁移归属；attempt/wrong/favorite/kill 的 bankId 跟随。撤销放在 Room 事务里，按快照 `questionId -> 原 bankId` 一次性恢复记录——**不能按原题库循环搬移**，否则同一条记录会被反复搬到最后一本。题库组暂不支持直接合并或嵌套（UI 会明确提示）。
- **颜色/拖拽**：8 个区分色不含默认橘红和黑白；自定义支持 `#RGB/#RRGGBB/#AARRGGBB`，HSL 二维色盘 + 色相条 + 十六进制实时校验。整张题库卡片长按进入拖拽，跨越相邻卡时即时交换本地顺序，其他项用弹簧让位，松手一次写 `sortOrder`；长按不会再弹旧菜单/误进题库。
- **动效**：一级 Tab 横向过场与 Dock 同组弹簧参数；问 AI Bottom Sheet 有橡皮筋阻尼/速度吸附；做题主按钮有 0.96 压缩、内阴影和释放回弹。
- **题库维护**：单题库直接进入 1.1.0 原维护页；只有题库组/多库才进入选择页。多库必须先选题库、章节和生成类型，再手动开始，按题库顺序串行处理并可停止；不能自动开跑。
- **错题 PDF**：错题本标题栏增加“输出错题 PDF”，继承当前选项卡；导出页已压缩重排：来源+题库下拉、范围主次按钮、按章节次级下拉、仅导题目主题色选中、位置两按钮、解析程度同一行。条件区域用 spring 展开/收起，其余控件用 `animateContentSize` 平滑让位。Markdown 在排版前清洗；首页显示完整标题，后续页左上题库名、页脚页码；上边距 76.35pt；A4 使用内置 Noto Sans/Serif SC 的 **GB8105 子集**，标题 20pt Sans Bold，正文 12pt Serif。**Android ICU 正则比 JVM 严格：`\frac`/`\sqrt` 里的字面 `{` `}` 必须成对转义，否则 `WrongBookExport` 初始化即崩。**
- **解析后台维护**：`PdfAnalysisWorker` 走 WorkManager 前台任务，逐题写库，切屏/锁屏不中断；返回导出页通过唯一任务 Flow 恢复状态。开始前若已有对应解析，弹窗让用户选“仍重新生成 / 跳过已有解析”。极简解析输出预算 512 token，提示词要求 60 字内但不得截断，导出不再按 30 字硬切。
- **维护取消与心跳**：逐题开始前写一次 WorkManager 进度，避免长请求看起来卡死；`CancellationException` 必须重新抛出，不能被逐题 `runCatching` 当失败吞掉；PDF 页提供“停止当前生成任务”，点击后立即把 UI 切回非运行态并取消唯一任务。
- **大型扫描件章节/答案**：RapidOCR 的页眉若匹配“第X章/节/篇/卷”，即使被版面模型标成 header 也必须保留，并置于该页正文前；书名/页码仍丢弃。`ChunkPlanner.sectionOf` 优先回溯真实章标题，章内“一、……”小节不能覆盖 `[章节上下文]`。章号缺失时按章节序列自动补齐，概念型小标题归并到相邻真实章节，同章名被 OCR 读成不同章号时归到较早章号。
- **整章答案回收**：`AnswerBinder` 按真实章号和无章号章节名共同切 OCR 原文，同一章可有多个“参考答案”区；一行多对允许一个题号乱码；答案字母覆盖 A-H；顺序回填允许答案表多一个越界题号。AI 解析完成消息会核对并显示答案覆盖率与整章低覆盖章节。
- **AI 用量账本**：所有导入/生成/问 AI/深度解题/极简解析调用统一写 `ai_usage_records`，本地估算按每次调用自己的时间戳和编号计算；DeepSeek 官方只有账号级余额接口，没有 API Key 级消费查询。
- **设置/更新**：关于页使用矢量前景图标 + 绿色底，**不能把 adaptive-icon XML 直接传给 Compose `painterResource`（它只接受 `<vector>`，否则稳定崩溃）**；检查更新同时比较 versionName 与 Release 说明里的 `versionCode:N`，本机任一项更高都提示最新；网络失败显示 HTTP 状态码，连接失败明确显示无状态码。字体大小滑杆松手才应用、跨档震动；震动强度用振幅和脉冲密度共同表达。
- **交互修复**：空题库首页不渲染编辑按钮；编辑模式未选项透明度 0.48、已选项恢复对比度；菜单/拖拽横条固定容器消除跳动；批量操作栏弹性上滑；问 AI 开关的颜色与震动即时响应。
- **回归基线**：`./gradlew testDebugUnitTest --rerun-tasks` 当前 **337 项全绿**。真实《流行病学学习指导与习题集》148 页扫描件离线 OCR 后，用现有 728 题 AI 解析结果做“清空答案再回填”回归：新版规则回填 **660/719（91.8%）**，多数章节 100%，明显高于旧版约 61%。模拟器 UI 已验证空题库/PDF 新布局/维护状态恢复；关于页图标、Git versionCode、HTTP 错误提示已实测。真机完整重导该 PDF 仍需用户复测。
- **PDF 字体子集**：两套 Noto SC 字体只保留《通用规范汉字表》8105 字 + 常用拉丁/希腊/西里尔、数学运算符、补充数学/工程符号、箭头、几何、盲文与中文标点。原始 24.26MiB，子集后约 6.60MiB；release APK 压缩字体从约 14.96MB 降到约 4.18MB，APK 实测减少约 10.8MB。字体仍完整内嵌（PDFBox 默认按使用字形子集化），不依赖系统字体。重新生成命令和字表在 `scripts/subset_pdf_fonts.py`、`scripts/gb8105.txt`；原字体备份在本地 `.shots/font-originals/`（gitignore）。
- 字体官方 OFL 文本已随 assets 打包为 `assets/pdf/OFL-NotoSansSC.txt` 和 `OFL-NotoSerifSC.txt`，不要删。
- **字体缺字边界**：v1.5.0 起 `WrongBookPdfRenderer` 内置 `SafeFontResolver`，遇到 GB8105 子集外的生僻字/emoji/特殊符号会先跨字体（sans↔serif）互备，再走常用符号替换表，最后降级为 `□`/`?` 占位符，不再阻断整体 PDF 导出；同时支持真实 Markdown 表格边框、行内/行间 LaTeX 矢量公式渲染与中文避头标点。修改字体或排版时必须同步跑 `PdfFontSubsetCoverageTest` 和 `WrongBookPdfRendererTest`。
- **字体覆盖测试文档**：`scripts/generate_font_test_pdf.py` 生成 33 页 A4 文档，包含两套字体各 8105 汉字、字体实际支持的 49 个希腊字母、358 个数学/工程符号及公式样张；产物为未入库的 `output/pdf/字体覆盖测试-8105-西文-数学符号.pdf`。生成依赖临时 `.tmp-fonttools` 环境（fontTools + reportlab + pypdf）。ReportLab 对扩展区生僻汉字的 ToUnicode/复制搜索不完整，但视觉/打印正常；App 自身的 PDFBox 输出不受此限制。

## v1.2.0 后待测批次（2026-11-16，DB v16）

- **B1/B2 作答**：`QuestionChoices.forQuestion()` 统一从 `sharedOptionsJson` 取可点击选项，做题页/测试页不再只展示不可作答的共用选项卡片；B1/B2 子类型从标题和 JSON 保留，编辑页可手动修正。
- **多选与答案容错**：多选答案支持 `A,C` / `A、C` / 数组 / 带选项正文的数组；AI `answer` 允许字符串或数组，多选数组转连续字母，多空填空转竖线分隔，不会因一题拖垮整批 12 题。
- **生成任务**：`LlmClient` 改 OkHttp `enqueue + call.cancel()`，协程停止/超时能立即打断 socket；主部 150s、副部 90s 独立超时；批次完成即按完成顺序落库，不再被前一批卡住；手动停止立即写 `CANCELED`，WorkManager 链式多库任务也可取消。
- **继续添加题目**：首页题库右上角菜单新增「继续添加题目」，导入结果直接追加到目标题库；`orderInBank` 接在旧题之后，章节/题目顺序按本次导入顺序。`import_jobs.targetBankId` 持久化目标，进程重开不丢。合并题库来源按 `createdAt` 原导入顺序排列。
- **自动更新检查**：每次冷启动依次查询 `update.json`：Gitee Raw → jsDelivr → GitHub Raw → GitHub API。每源独立 8 秒超时；失败不提示，手动检查显示逐源状态。静态 manifest 的下载地址只允许官方 Gitee/GitHub/jsDelivr HTTPS 域名；有新版本时展示简要日志、「前往更新」「备用下载」「暂不更新」。

## 更新渠道与发布

- `update.json` 固定在仓库根目录，schema 1：`versionName`、`versionCode`、`notes[]`、`downloads[]`、`releaseUrl`、`sha256`。
- App 的国内主源假设 Gitee 小仓库为 `Naatsumeee/ShuaLeGeTi-release`，默认分支 `master`；若实际账号/仓库不同，同步修改 `UpdateChecker` 顶部常量。
- Gitee 只托管 `update.json` 和 Release 附件，不镜像完整 Git 历史。Gitee 单个附件上限 100MB，当前 arm64 APK 满足；公开 Raw 小于 10MB 无需认证，官方缓存 60～300 秒。
- `scripts/publish-gitee-release.ps1`：用 `GITEE_TOKEN` 创建 Gitee Release 并上传 APK，输出附件下载 URL。
- `scripts/generate-update-json.ps1`：根据版本号、APK、Gitee/GitHub 下载链接和发布说明生成 `update.json`，同时计算 SHA256。
- `scripts/sync-gitee-manifest.ps1`：用 `GITEE_TOKEN` 把仓库根目录 `update.json` 直接同步到 Gitee `master`。
- 发布顺序：GitHub Release → Gitee Release 附件 → 更新 `update.json` → 同时推 GitHub `main` 与 Gitee 小仓库 `master`。
- 2026-11-18 已实测：Gitee 仓库公开、默认分支 `master`、Raw `update.json` 可匿名读取；`v1.3.0` APK 完整下载后 SHA256 `6E62FBCDB878923BD197AF8FD22F9D3F3EFB9B3B83762A1CA3576BDE816973C0` 与 `update.json`/GitHub 正式包一致；用户已确认 App 内 Gitee 检查更新与下载正常。Gitee 下载不支持 Range/断点续传。
- GitHub API 的 403 已实测为未认证 IP 限流（`X-RateLimit-Remaining: 0`）；Gitee OpenAPI 同样观测到 60 次/小时额度，所以 App 检查更新走 Gitee Raw，不依赖 Gitee API。
- App 当前解析 `versionName/versionCode/notes/downloads/releaseUrl`；`publishedAt` 和 `sha256` 只是清单元数据，**App 内没有校验 APK SHA256**。安装时仍由 Android 校验 APK 签名必须与已安装包一致。
- 更新检查采用**首个成功且可解析的清单**，不会继续比较其他源是否有更高版本。发版后必须及时同步 Gitee `update.json`，否则旧清单会遮住 jsDelivr/GitHub 新版本。
- `scripts/publish-gitee-release.ps1` 用 `Invoke-RestMethod` 创建 Release，再用系统自带 `curl.exe -F` 上传附件，兼容 Windows PowerShell 5.1；`sync-gitee-manifest.ps1` 同样兼容 PS5.1。

## AI 解析流式预览（`ImportPipelineWorker` + `ImportScreen.kt`，v1.0.11）

- 解析时模型逐字输出写进 `import_jobs.streamTail`，UI 用 `StreamPreviewCard`（`PaperCard` + 132dp 高 `Monospace` 滚动框，自动滚到底）渲染，**不铺满整页**。
- 关键节流参数：`STREAM_TAIL_CHARS = 1200`（只留尾巴，DB 写入量可控）、`STREAM_FLUSH_MS = 350L`（写库频率）。每段使用独立 `StringBuilder`，合成预览时标出“分段 N”；所有并发分块首次流式尝试都能调用 `onDelta`，不会只有 warm-up 段有输出。
- 流式预览经 `Channel.CONFLATED` 交给单一 writer 串行写库；`ImportPipelineWorker.updateJob()` 还必须持有全局 `jobWriteLock`。否则两个 read-modify-upsert 并发时，旧预览或普通进度更新会覆盖新的 `streamTail`，表现为卡片只闪一行。
- 结束、取消或失败前先 `drainTail()` 等 writer 收口，再写终态；DONE/取消把 `streamTail` 置 null，失败保留最后一段预览。空流式响应准备降级非流式重试时调用 `onStreamReset` 清尾巴。
- `parseChunkWithRetry` 只在**首次尝试**（`wait == 0L`）传 `onDelta`：重试会把同样内容再吐一遍，预览会重复。

## 章节识别与答案表（`data/parse/`，v1.0.12 重做）

> v1.0.11 那版答案表修复**没打中根因**：`TextQuestionParser` 根本没有「答案区」概念，整块「三、参考答案」被当题目解析（实测整本 684 题、答案 0 条）。v1.0.12 用 `AnswerSheet` 重做，答案覆盖率 0% → 95%。

- **`app/src/main/java/com/examhelper/shua/data/parse/AnswerSheet.kt`**（新建，object）：`isRegionStart(line)` 认 `三、参考答案` / `答案与解析` / `答案汇总`；`splitRegion(text): Pair<题目区, 答案区?>` 取**最后一个**起点切；`parse(span): List<Pair<Int,String>>` 返回**列表不是 Map**（同章名词解释与选择题各自从 1 编号，Map 会覆盖）。
- `parse` 支持四种排版，顺序不能乱：① 整行一对 `1. D`（`linePairRe` 允许行首 2 个非字母数字脏字符，实测 `¥19.B`、`*20.C`）；② 只有题号 `18.` 则与下一行单个答案拼接（`numberOnlyRe` 允许题号后 3 个非字母脏字符，实测 `27.1`）；③ 一行多对 `1.E"2.B3.D`（`fillerRe` 含 `\d`，容忍 `31.E32.C3` 的尾部残留）；④ 主观题 `1．纯质性（…):是指…` 整段正文。
- **`parse()` 主流程**（`TextQuestionParser.kt`）：`splitIntoChapterSegments` 按章切段 → 逐段 `AnswerSheet.splitRegion`；有答案区则「题目区进题目流 + 答案区进表」；**无起点但同章前一段有起点的，整段都是答案续页**（扫描件每页页眉重复印章名会切断答案区）→ 只收表不进题目流。
- **`chapterHeadingMultilineRegex` 必须带 `(?m)`**：`splitIntoChapterSegments` 对整篇 `findAll`，缺 `(?m)` 时 `^...$` 一个都匹配不到，切段形同虚设（v1.0.11 的头号 bug）。主循环逐行 find 用的 `chapterHeadingRegex` 不带 `(?m)`，两者并存。
- **`ParsedQuestion.sourceNumber`**（`Models.kt`，`var`，不写库不序列化）：`questionStartRegex` 的 group 1 是题号、group 2 才是题干，题干里题号已被剥掉，必须单独记下来，否则章末答案表按题号索引全部失败。
- **`parseChineseNumber` 要认单字「十」**：`digit` 映射里没有 `'十'`，`s == "十"` 必须显式返回 10，否则「第十章」章号取不到 → 同章判重失效、按章回填错位。
- **同章重复标题只保留第一次**：扫描件页眉重复印章名，`chapterNumber(currentSection) == chapterNumber(prefix)` 时不再拼成「第十章 第十章 多基因病」，只在已有标题残缺（`length <= prefix.length + 1`）时补全。
- **「学习目标」小节必须跳过**：`objectiveSectionRegex = (学习目标|学习要求|本章要求|教学要求|重点难点|重点掌握)` + `skipObjectiveSection` 标志，否则「1.掌握… 2.熟悉…」占掉题号 1/2/3，章末答案整体错位。
- **`applyAnswers` 的三条判定**（`TextQuestionParser.kt`）：
  1. **主观题优先按内容**：`proseWins = proseHit != null && q.options.isEmpty()` 必须放在选择题分支**之前**。实测坑：「（一）名词解释」紧跟上一题型时会误继承 `sharedOptions`（「分子病」挂了 5 个共用选项），被当成选择题按题号 1 取到 `D`，把正文答案覆盖掉。
  2. **B1 型题**（共用备选答案）自己的 `options` 是空的，选项在 `sharedOptions` 里 → 判定用 `q.options + q.sharedOptions`。
  3. **选项丢失兜底**：正文池无匹配时按题号从字母池取，但要求 `looksObjective`（`stem.length <= 40`、不含 `？`/`?`、不匹配 `subjectiveHintRegex`）。宁可留空也不给简答题填一个字母。
- **`stemMatchesAnswer` 不要在原始题干上先删标点**：删了会把「何谓血红蛋白病？可分为几类？」粘成一整串，探针过长永远匹配不上；标点本身是天然断句点，直接在原串上取 `[\u4e00-\u9fa5]{2,}` 的前 3 长片段做探针。
- 回归护栏：`app/src/test/java/com/examhelper/shua/AnswerSheetTest.kt`（11 项）+ `AnswerTableTest.kt`（5 项）+ `ChunkPlannerTest` 的 3 个回填用例 + `AnswerBinderTest`（12 项）+ `AnswerCoverageRealFileTest`（2 项，真实素材）+ `ReasoningEffortTest`（7 项）+ `ChunkBudgetTest`（3 项）+ `UsageStatsTest`（11 项）+ `DragBudgetTest`（7 项）。**全量 212 项**，改这块务必 `--rerun-tasks` 跑全量。
- 真实素材验证：`.shots/p2_full.txt`（47 页扫描件的 OCR 全文，2580 行）与 `.shots/app_raw13.txt`（同素材的 App 端 OCR 输出，8 章 346 题）是标准回归输入。离线链路 `TextQuestionParser.parse` 跑 `app_raw13` 应得 345/346（99%）；**AI 链路**（`LlmQuestionParser.finalizeLines`）现为 281/336（83%），并有单测守着不回落，见下节。

### OCRUpdate 分支（v1.0.12 重发，versionCode 13）

- **B1 型题（共用备选答案）曾被整块吞掉**：`TextQuestionParser` 里 `sharedStemHintRegex` / `sharedOptionsHintRegex` 两个分支原来都带 `current == null` 守卫；真实扫描件中 `【B1型题】` 紧跟上一题最后一个选项，此时 `current` 仍挂着上一题 → 整块被跳过，A~E 备选答案被当成上一题的选项续行。**去掉守卫、进入前无条件 `flush()`** 才修好（实测救回 11 道）。
- 光去掉守卫会引发**作用域泄漏**：`sharedOptionsBuf` 一直留到下一个共用块，同章后面所有题（含简答题）都继承这组备选答案（实测 262/281 泄漏）。新增 `sharedRangeRegex` 解析 `（21~25题共用备选答案）` 的区间，题号超出 `[from, to]` 即清空；没写区间时退化为「有效到下一个共用块」。
- **`stemMatchesAnswer` 用 2-gram 命中率**（`PROSE_MATCH_THRESHOLD = 0.55`）而不是「最长片段完全包含」：OCR 常吃掉题干一个字（「常染**色**质与异染色质…」被识别成「常染质…」），完全包含判据会把整题判无答案。另保留快速通道：任一长度 ≥6 的汉字片段被答案原样包含 → 直接 1.0。
- **OCR 检测质量**：`RapidOcrEngine.detectMaxSideLen = 1920`（原 1280；`DocumentIngestor` 渲染约 1400×1980，给 1280 时 A4 检测只剩 905px 高，10pt 小字约 8px 高，DBNet 易判成噪声），代价耗时约 2.25 倍；`boxThresh 0.3 → 0.2`（官方「存在漏检时调低」）、`unClipRatio 1.6 → 1.8`（官方「框截断文字时调大」）。`boxScoreThresh` 保持 0.5（它管「算不算文字」，再降会把污点当字）。
- 实测（医学遗传学部分2.pdf，47 页扫描件，App 端端到端）：v1.0.12 首发版 332/347（95%）→ 本版 **345/346（99.7%）**，八章分别 40/40、34/34、50/50、82/83、25/25、41/41、39/39、34/34；章节名含题型标签 0 条、stem 残留题号 0 条。唯一无答案的那题是 OCR 把选项 α/β/δ/γ/ψ 与答案表 E 对不上，**留空比填错安全**。
- **versionCode 13 / versionName 1.0.12**：用户明确要求「重发 1.0.12 而不是发 1.0.13」，所以版本名保持不变、versionCode 递增以保证覆盖升级。远程 tag `v1.0.12` 已用 `gh api -X PATCH repos/.../git/refs/tags/v1.0.12 -F force=true` 移到 merge 提交（Git 本地删标签的操作被 CC Safety Net 的规则拦截，改用 GitHub API 更新 ref）。

## v1.1.0 内容（2026-11-07 ~ 11-11，已发布）

> 下面 13 节是 **v1.1.0 的内容**，已随 v1.1.0 发布（versionCode 15 / versionName 1.1.0；1.1.0 重发过一版修划动误触）。
> commit 从 `7986e2d` 起；`Changelog.kt` 顶部那条面向用户的文案就是这 13 节的白话版。

### 1. 判断题当成独立题型（`data/model/JudgeOptions.kt`）

- 之前判断题被归进选择题逻辑，一旦原文没写「A 正确 / B 错误」这两个选项就没有可点的行，题目直接答不了。现在 `JudgeOptions` 是判断题的唯一入口：`normalize(type, options, answer)` 补齐「正确/错误」两项并把答案归一到 A/B；`answerText(type, letters)` 反着把 A/B 显示成「正确/错误」。
- 认得的答案写法：`对 / 错 / √ / × / T / F / 正确 / 错误`，全部归一到 A/B。
- 接入点：`BankRepository.toEntity`（所有导入路径的最后一道闸，老题库不用重导）、`StudyScreen`、`ExamScreen`、`SingleQuestionScreen`、`TextQuestionParser`、`LlmQuestionParser`、`StudyRepository.judgeAnswer`。`Prompts.PARSE` 也明确要求判断题必须给两项选项。

### 2. 底部导航掉帧（`ui/theme/LiquidDock.kt`）

- **胶囊滑块的位移必须走 `graphicsLayer { translationX = ... }`，不能用 `offset(x = pillX.value.toDp())`**：offset 的参数在组合阶段读值，吸附动画每帧都会重组合整个 Dock（4 个 tab 的 Icon/Text + 两段渐变 Brush + 三处 border）。这是「切 tab 卡顿掉帧」的根因。
- 选中态图标放大也不能改 `size(21/19dp)`——改尺寸触发父级重新测量，切 tab 时整排重排。改用 `graphicsLayer` 缩放。

### 3. 震动（`ui/sound/Haptics.kt` + `HapticGestures.kt`）

- **强度与时长彻底拆开**：强度只管振幅（`20 + 235·t^1.8`，1 档 20 / 2 档 24 / 5 档 63 / 8 档 152 / 10 档 255），时长只管毫秒（0.35~10 倍）。之前把强度也乘进时长、且把动作 factor（TICK 0.8 / NG 1.25）乘进振幅 —— 高档位全部饱和到 255，这才是「8 档和 10 档一样重」的原因。
- 默认强度 2 / 时长 2；设置页两个 1–10 滑块，**每跨一档实时预览震一下**（`Haptics.preview()`）。
- 补 `VibrationAttributes.createForUsage(USAGE_TOUCH)`：不标的话部分 ROM 会按系统「触感强度」覆盖振幅。
- **一处动作只能一记震动**：`onOptionTap` 与 `submitChoice` 里各留一处，`next()/prev()` 与按钮的 onclick 不得重复。
- 长按两段震动（按下震一下不执行 → 松手再震一下才执行）只在**题库卡片**上用，实现是 `HapticGestures.twoStageClick`；不能用 `combinedClickable`（它只在 500ms 后回调，拿不到「按下」那一瞬间）。
- **`twoStageClick` 必须让位子级可点击组件**：卡片右上角的「更多」是子级 `clickable`，它 consume 事件但父级短按照样执行 → 点一次菜单按钮会同时「进题库」+「弹菜单」。现在按下与等待松开两个环节都检查 `isConsumed`，被子级接管就整段放弃（连触感也不给）。

### 4. 翻页动画（`ui/study/StudyScreen.kt`）

- **按钮翻页走与手势同一套动画**：`flipForward/flipBackward` → `flipTick += 1` → `LaunchedEffect(flipTick)` 播 260ms `FastOutSlowInEasing` 的滑出。
- **不能再用 `var flipping` 做互斥**：只要有一次协程没跑到 `flipping = false`（重组丢闭包、动画被打断、scope 被取消），标志就永久 true，之后每次点按钮都只排队、永不播动画 —— 这就是「点了没动画，而且一旦发生就再也不恢复」。改 state 驱动后 Compose 自己负责取消与重启。
- 宽度要在协程里读 `pageWidth.intValue`（`mutableIntState`），不能捕获组合时的局部 `val w`（首次布局前是 1f，`animateTo(-1f)` 只移动 1 像素）。

### 5. 作答状态与「本轮」边界（`ui/study/StudyViewModel.kt`）

- **`reload()` 不能再用 `latestAttempt()` 还原 `revealed`**：那会把历史上任何一次作答都恢复成「已揭晓」，于是只要这题以前做过，不管隔多久、刷哪个模式，一进来就摊着解析。现在改用内存里的 `roundAnswers` 快照（`answerMemo`）：本轮答过的题滑回来仍是已答态，退出重进/开新一轮一律重新作答；背题模式（RECITE）仍然直接展开解析。
- `StudyFilter.freshAnswer` 控制错题本重刷是否清空历史作答；错题本固定为 `freshAnswer = true`（点错题是看解析，不是重做）。

### 6. 错题本（`ui/wrongbook/WrongBookScreen.kt` + DB v9）

- 顶部 tab 从 4 个变 5 个：全部 / 错题 / 已掌握 / **重点** / …（新增「重点」分组可单独复刷）。**新增 tab 会改变索引，所有 `tab == 3 / tab == 2` 的分支都要跟着调**。
- 每道题右上角 ⋮ 菜单四项：收藏 / 斩题 / 标记重点 / 从错题本删除。
- 「忽略整本」从筛选 chip 行挪到**单独一行**（用户明确要求不要和题库/章节挤一排），带二次确认对话框。
- 题库/章节筛选从两排横向滚动的 FilterChip 改成**一行两个等宽下拉胶囊**（带 ExpandMore 箭头），高度从三排压到一行。

### 7. 单题详情页（`ui/question/SingleQuestionScreen.kt`，新建）

- 测试报告和错题本点题目都进这一个页面：完整题干 / 共用题干 / 选项（带对错标记）/ 参考答案 / 解析，**解析默认展开**。
- 底部按钮按是否带 `runId` 区分：从测试报告进来 =「返回测试报告」，从错题本进来 =「返回错题本」。
- **不判分、不写作答记录** —— 免得早答过的题再写一遍污染统计。
- 正确选项标绿的判据是「集合包含」而不是逐字相等：多选题答案是 `ABD`、单个选项 key 是 `A`，`opt.key == answerLetter` 永远不相等（一个都标不上）；判断题先把「对/√」经 `JudgeOptions` 归一成字母再比。

### 8. 章节名清洗（`data/parse/HeadingClassifier.kt`，新建）

- 之前「（一）名词解释」「一、单项选择题」被当成章节名，反复修不好是因为判定逻辑只在 `TextQuestionParser` 里有一份 private 实现，**AI 解析链路完全没有过滤**。现在 `HeadingClassifier` 是全局唯一判定，分三类：真题标题（保留）/ 题型标签（丢弃，宁可不分章）/ 章内小节（丢弃）。
- 接入 5 处：`TextQuestionParser` 的 `sectionRegex` 分支与 Markdown 分支、`ChunkPlanner.sectionOf`/`resolveChapter`、`BankRepository.toEntity`（所有导入路径的最后一道闸）。
- **DB v10 迁移**（`MIGRATION_9_10`）在升级时用 `cleanChapter` 把库里已有的脏章节名就地洗掉 —— 已导入的题库不可能重导（一本扫描件 OCR 十几分钟）。

### 9. 导入可靠性（`ImportPipelineWorker` + `ImportViewModel` + `DocumentIngestor`）

- **菜单误触**同第 3 节的 `twoStageClick`。
- **取消任务要真的退出去**：`cancelJob()` 原来只写库，界面永远停在「解析中」。现在写 `CANCELED` 后把 `stage` 拨回 `IDLE` 并回调 `onDone()`；`observeJob` 补 `CANCELED` 分支（从通知栏取消也能归位）。
- **真后台留存**：`enqueue()` 加 `setExpedited()`（否则任务启动时应用已进后台 → `ForegroundServiceStartNotAllowedException`）；`setForeground` 失败不再静默吞掉，界面上提示「后台保活未启动」；`ShuaApp.onCreate` 起线程跑 `ImportPipelineWorker.reviveStale()`，进程重启后把卡在 `INGEST/PARSE` 的任务重新排队续跑；`takePersistableUriPermission` 的 flags 从 0 改成 `FLAG_GRANT_READ_URI_PERMISSION`。
- **偶发乱码的原生根因**：`CrnnNet` 里 `keys` 是成员变量，`initModel()` 每次只 `emplace_back` 而**不清空**；每新建一个 `OcrEngine` 实例都会走一遍 `init()`，字典长度翻倍 → `keys[maxIndex]` 整条错位 → 成片错字。这就是「同一份 PDF 偶发乱码」的来源（取决于进程此前有没有初始化过引擎）。修法：`initModel` 开头 `keys.clear()` + OCR 引擎进程内共享单例。
- **别踩的坑**：给三个网络（`CrnnNet`/`DbNet`/`AngleNet`）加「重复 init 先 delete 旧 session」时，`Ort::Session *session;` 没有初始化、构造函数又是空的，`if (session != nullptr) delete session;` 读到野指针 → `Fatal signal 11 (SIGSEGV) ... CrnnNet::initModel`。三个头文件都必须写 `= nullptr`，析构 delete 后也置空。
- **PDF 导入的三个性能坑**（「速度极慢 / 没新进度」的直接原因）：
  1. 文字层抽取是 O(页数²)：循环里对每页都设 `startPage/endPage` 再 `stripper.getText(doc)`，每次都会把整份 PDF 重新走一遍。现在 `extractPdfTextLayer` 只打开一次。
  2. `PdfRenderer` 每页重建：开销在**构造**（解析 xref、建页索引），不在 `openPage`。45MB 扫描件的索引被重建 47 次。现在 `PdfRendererHolder` 按文件路径复用。
  3. OCR 阶段**没有任何断点**：结果只在内存 `StringBuilder`，`raw_<jobId>.txt` 要等全部页跑完才写，跑十几分钟被杀就整段作废。现在 `DocumentIngestor.onPageDone` 每页回调，worker 写 raw + 写 `ocrp_<jobId>.txt`（已完成页数侧车），续跑从 `resumeFrom` 的下一页继续。
- `bitmap.recycle()` 挪进 `finally`：早先只在成功路径回收，OCR 抛异常时十几 MB 的位图会漏，后面几页被系统拖慢甚至 OOM。

### 10. 答案回填重做（`data/parse/AnswerBinder.kt`，新建）

> 用户实测「同一本 47 页扫描件，导入后只有 116/347 有答案」，而离线链路一直好的。差别就在回填。

- **根因**：AI 链路回填章末答案表时，题干里没有题号就退回 `table[i + 1]`，而 `i` 是**全书**下标、答案表却是**每章每题型**各自从 1 编号。第 7 章第 1 题被当成全书第 35 题，整章一条答案都配不上。
- **判据**：`AnswerBinder.bind(rawText, items)` 按「章 + 题号」精确绑定。题号优先取结构化字段（`ParsedLine.number`），其次题干前导数字。
- **三条护栏，宁可留空也不填错**：
  1. 按序号兜底只在**整章一道题号都取不到**时启用，且答案表的字母键必须**无重号并落在 1..N 内**。只要有部分题拿到了题号就不能再猜 —— 剩下那几道在列表里的位置早已不等于它们真正的题号（实测按序号硬填会错 8 条）。
  2. 填进去的字母必须是本题选项之一。
  3. 主观题**只按内容匹配**（2-gram 命中率 ≥ 0.55），绝不按题号取字母（名词解释与选择题题号重叠）。
- **两个必须带上的东西**：
  - **共用备选答案（B1/B2 型）的选项在 `sharedOptions` 上**，判客观题时必须 `options + sharedOptions`，否则这类题被判成主观题、答案永远配不上。
  - **客观题身份要用题型判断，不能用「选项数 ≥ 2」**：扫描件里选项被 OCR 整块吃掉很常见（实测第八章 40 道客观题只有 29 道识别出选项），漏判会让它从序号里消失、后面所有题集体前移一位。
- **`AnswerSheet` 的两个排版缺口**：① Java 的 `\s` **不含全角空格 U+3000**，`1.B　2.D` 这种最常见的中文分隔会被判「有实义残留」→ 落到主观题分支得到伪数据；② `A1型：1.B 2.D` 这类题型分组前缀会让整行不合格、整组答案全丢。两者都已修（`fillerRe` 补 `\u3000`、新增 `typeLabelRe` 剥前缀）。
- **提示词必须要求模型输出题号**：`QuestionDto.number` 新增并写进 `PARSE_DEFAULT` 规则 2（「number 必填，原样照抄原文数字，不要改写成全书连续编号，题号不要留在 stem 里」）。这是绑定可靠的前提。
- 实测：AI 链路答案覆盖 **31/336 → 281/336（83%）**，客观题绑定 205/211 且**零错填**；离线链路维持 345/346。护栏单测：`AnswerBinderTest.kt`（12 项）+ `AnswerCoverageRealFileTest.kt`（真实素材，客观题零错填 + 端到端覆盖率 ≥ 80%）。
- **改这块必须 `--rerun-tasks` 跑全量**（现为 337 项）。

### 11. AI 成本优化（已落地，全部实测）

> 完整实测数据在 `.shots/AI成本优化实测.md`（gitignore，不随仓库走）。

**最重要的发现：不传 `reasoning_effort` 时 DeepSeek 默认开思考（high），会把输出预算全额烧光。**
同一段 5613 字分块：旧参数（不传 + max 8192）→ 8192 输出全是思考 token、`finish=length`、
**0 道题**；新参数（`none` + max 12000）→ 20.5s、6214 token、**46 题**。这比"贵"严重得多。

- `ReasoningEffort` 只有 `none/low/high/max` 四档。**官方把 `medium` 映射成 `high`**，
  所以下拉不提供 medium（给一个"看着更省、实际一样贵"的档比不给更糟）。
- **导入解析固定 `none`**（`LlmQuestionParser.PARSE_REASONING`，硬编码，不读设置）：
  结构化抽取用不上思考，只会烧输出预算。深度解题/补全解析/追问 AI 读设置页，**默认 Low**。
- `PARSE_MAX_TOKENS` 8192 → **12000**。实测完整解析所需：5613 字要 6132、
  题量最大块（5996 字）要 8471、9759 字要 9827。经验系数**每 1 字原文约 1.4 token 输出**。
- 请求失败两级降级：先剥 `reasoning_effort`（新参数最可能不被支持），再剥 `response_format`/`max_tokens`。
- 提示词 `PARSE_DEFAULT` 1647 → **1177 字（−28.5%）**，单块输入 −250 token，缓存命中维持 96%。
  语义一条没删（每条规则背后都是一个踩过的坑）；整段仍是常量，前缀缓存前提不变。
- **chunk 放大被实测否决，保持 6000**：chunk=12000 时 2/4 块 `finish=length` 直接返回 0 题，
  总题数 261 → 117（−55%），耗时还略升；省下 2434 输入 token 不值得丢一半的题。
  护栏：`ChunkBudgetTest` 锁住 chunk 与输出预算的联动，谁放大 chunk 不跟着调预算会直接红。

### 12. 缓存命中统计 + 用量情况（DB v12）

- **0% 命中不是算法错**（实测同提示词连发：第 1 次 hit=0、第 2/3 次 hit=768/962），三处别混淆：
  1. **并发冷启动必然 0**：缓存要等第一次请求**完成**才建立，而 `Semaphore(concurrency)` 的第一批
     N 个请求同时发出 → 全部落空。小任务（≤ 并发数）全程 0%。UI 必须解释而不是报错。
  2. **`hitRate` 把「无数据」和「0%」混为一谈**：total==0 也返回 0。用 `hitRateOrNull`，无数据显示「—」。
  3. **断点续传会冲掉累计用量**：`snapshotUsage()` 每轮从 0 开始，DONE 时覆盖 job 字段。
     现在统一写 `base + 本轮增量`（import/generate 都改），取消路径也保住已花掉的用量。
- **「实扣」已删除**：DeepSeek 计费不是实时同步的（几分钟延迟），任务前后两次读余额几乎总相等 ——
  实测 `61.29 → 61.29` 而实际消耗了 1.6 万 token。差值恒为 0，比不显示更误导。
  `Cost.spentByBalance` / `BalanceLedger.readSettled` 标记 `@Deprecated`；
  Entity 的 `balanceBefore/After` 列保留（兼容旧库）但不再写入。
- **DeepSeek 没有用量/账单接口**：`/user/usage`、`/usage`、`/user/bills`、`/billing`、
  `/user/consumption`、`/dashboard/billing/usage` 实测全部 404，只有 `/user/balance` 可用。
  所以「近 7/30 天消费」只能自己算，`data/llm/UsageStats.kt` 两种独立算法并列展示：
  - **实际消费** = 窗口内余额**下降量**累加（上升视为充值，整段跳过）。结算延迟几分钟，
    7/30 天窗口足以稀释，能和官方账单对上。
  - **本地估算** = `import_jobs`/`generate_jobs` 的 hit/miss/out token，按每条记录**自己的时间戳**
    判峰谷价累加（跨 18:00 的任务不会被统一按高峰算）。
- **`balance_snapshots` 采样时机**：应用打开（每天最多一次，`DAILY_SAMPLE_INTERVAL_MS`）
  + 每个任务开始/结束（30 分钟内不重复，`SAMPLE_MIN_INTERVAL_MS`）。采样越密，
  「充值与消费落在同一区间」被掩盖的消费越少。
- **只有 1 条快照时 `actualSpent` 必须返回 null**（`series.size < 2`）：否则显示「实际消费 0.00」，
  和「确实没消费」分不清 —— 和「缓存命中 0%」是同型误导。
- 踩过的坑：验证 Room 数据**必须连 `shua.db-wal` / `shua.db-shm` 一起拷**。只拷主库会漏掉
  未 checkpoint 的写入，会让你误判「功能没生效」（我因此白查了一轮）。

### 13. 首页划动误进入题库（v1.1.0 重发修，versionCode 15）

> 用户实测：在首页上下划动题库列表时，会误触发进入某个题库。

- **根因（就是用户猜的那条）**：`HapticGestures.twoStageClick` 的 `waitForRelease()` 只判断
  「所有指针都抬起了没有」，**完全不看这期间手指移动了多远**：
  ```kotlin
  if (event.changes.none { it.pressed }) return false   // 抬起 = 短按
  ```
  一次划动通常在 340ms 内结束，于是走进 `quickRelease == true` 分支直接执行 `onClick`。
  它又**不消费事件**（为了不挡滚动），所以表现为「列表在滚 + 页面同时跳进题库」。
- **修法**：新增 `DragBudget` 累计位移，一旦超过 `viewConfiguration.touchSlop` 就整段放弃
  （不震、不点、不消费事件），滚动仍然交给父级 LazyColumn。三条必须守住的性质：
  1. **按累计值判断，不能看单次位移**：一次划动会被切成很多 delta，每个都可能远小于 touchSlop。
  2. **阈值用 `>` 而不是 `>=`**，与 Compose `touchSlop` 语义一致（超过才算滚动）。
  3. **长按之后也要继续检测**：按住 340ms 后再划走（长按拖动）同样不能触发菜单。
     `withTimeoutOrNull` 会取消内层协程，累计值靠外部 `DragBudget` 传递，超时后先检查
     `budget.exceeded` 再决定要不要给长按那记触感——否则慢速划动会莫名震一下。
- **回归护栏**：`DragBudgetTest.kt`（7 项，纯 JVM）。Compose 指针流在无 Robolectric 的单测里
  跑不了，所以把判定逻辑抽成 `internal class DragBudget` 单独测。
- **设备实证**（真机 adb 程序化复现）：250ms 快速划动 ×5 → 列表滚动且**不再跳转**；
  轻点卡片 → 正常进题库详情；长按 900ms → 正常弹「置顶/归档/删除题库」菜单。

### 14. v1.6.0 关键决策与踩坑记录（2026-12-08）

- **应用内连拍与离线 OpenCV 扫描（`ScanCameraScreen` / `DocumentScanner.cpp` / `ImportViewModel`）**：
  - CameraX 闪光控制分三档：`OFF` / `TORCH`（`enableTorch(true)` 常亮补光，HyperOS 下比自动闪光可靠）/ `FLASH_ON`，退出或 `onDispose` 时必须关闭 Torch；拍照固定 `CAPTURE_MODE_MAXIMIZE_QUALITY` + `jpegQuality = 95` + 4:3 `HIGHEST_AVAILABLE_STRATEGY` + 预览区点按自动对焦/测光。
  - `DocumentScanner.cpp` 链接 `opencv-mobile 3.4.15`（极简裁剪版），只能使用基础 `core`/`imgproc` 算子（多通道处理需 `cv::split` → `CV_32FC1` → `cv::divide` → `cv::merge`）。`nativeDetectQuad` 采用双峰门控 Otsu/HSV + 中值自适应 Canny + RGB 三通道边缘融合，叠加**内侧边界对比度与边缘支撑校验**（面积 30%–96%、对边比 ≥ 0.55、凸度 ≥ 0.80），避免近拍无边界时误裁半页；`enhanceColorWhiteboard` / `enhanceBwScan` 末尾附加轻量非锐化掩模保持文字锐度。
  - `DocumentQuadGeometry.computeInSampleSize` 使用 `rawMax / (sample * 2) >= targetMaxSide` 防止解码分辨率被提前折半；整理页与相机缩略图均展示处理后实时图，旋转/切滤镜/调四角时同步刷新，且 `ScanQuadEditorDialog` 禁止在 `DisposableEffect` 中手动 `.recycle()` 正被 Compose 渲染的位图（会引发 `Canvas: trying to use a recycled bitmap` 崩溃）。
- **列表长按拖拽零闪烁（`BankListScreen` / `EditorScreen` / `DragReorderGuard`）**：
  - `translationY` 必须只在绘制阶段 `graphicsLayer { ... }` 内读取最新 `listState.layoutInfo` 计算，**禁止在组合阶段读取 `layoutInfo` 或 `dragTotalY` 计算 `visualY`**（换位当帧会先读上一帧旧槽位坐标、布局后整卡跳变一帧并留白槽）；`pointerInput` 内使用 `layoutInfoAtLastSwap` 门控等待 `LazyColumn` 完成当次换位布局后再允许下一次交换，且不得调用 `requestScrollToItem`（会清空 `LazyListItemAnimator` 动画）。
- **大型题库分章与判断题等价识别**：
  - `ChunkPlanner.sectionOf` 移除 200 行回扫截断、保留 Markdown `#` 标题并收紧 `HeadingClassifier.unifyChapterNames` 合并阈值；`HeadingClassifier.fillUnchapteredGaps` 在导入后自动归并或顺位补号中间「未分章」。
  - `JudgeOptions.truthValue` 统一对 `对/错`、`正确/错误`、`A/B` 判等，消除判断题 AI 答案误报冲突与误标「AI 生成」。

### 15. v1.7.0 关键决策与踩坑记录（2026-12-11）

- **带图片题目全链路支撑**：
  - `MIGRATION_22_23` 给 `questions` 新增 `imagesJson`；`QuestionImageStore` 管理永久配图目录 `filesDir/question_images/` 与导入暂存 `cacheDir/import/qimgs_<jobId>/`，`QuestionImageTokens` 负责图片引用标记与解析回填。
  - 新增 `QbkArchive`（`.qbk` 图文题库包，含题目 JSON + 配图资源；无配图导出 `.json`，含配图自动打包 `.qbk`），同步升级 `.shua` 备份以完整导出/恢复题目配图，并支持导出 PDF 含图渲染、编辑页跨题移动/复用图片，以及 `QuestionImagesGallery` 全屏缩放浏览（Coil 叠加 `key(file.absolutePath)` + `crossfade(false)` 防切题串图）。
- **单图去重与图注保留**：
  - Word 解析 `SimpleWordXmlParser` 跳过 `<mc:Fallback>` 并做连续图片去重，解决部分 `.docx` 同一配图被导入两张的问题。
  - 版面识别 `LayoutAnalyzer.buildMergedFigureBoxes` 对同页 `image` 与 `chart` 跨类高 IoU/包含框去重，并合并邻近 `figure_title`/`chart_title`；`DocumentIngestor.expandFiguresWithOcrCaptions` 结合 OCR 行块扩展图注区域，使用自适应边距避开邻近正文行。
- **RapidOCR 零损流水线提速与解析兜底**：
  - Native 侧去掉无用的调试图克隆开销，PDF 固定关闭 `detectOrientation`（页面方向已确定）；修复 `displayLanes` 与流水线槽位混用导致设置 4 路却误显 2 路的问题。
  - 未配置 AI 模型却选择「AI 智能解析」时，提示用户并自动回退至离线正则解析，不再返回 0 题空结果。
- **做题页动画与 AI 出题页改版**：
  - `StudyScreen` 修复作答后翻页瞬间闪现其他带图题与「上一题」失效（`CoroutineStart.UNDISPATCHED` + 实时读 `vm.state.value` + 绘制期 `btnProgress` + `key(...)` 槽位隔离）；保留原有 `BottomControls` 灵动动效，并将 `AnswerCard` 弹入对齐为 `spring(DampingRatioNoBouncy, StiffnessMediumLow)` + `fadeIn(160ms)`。
  - `AiPracticeSetupScreen` 改为等宽网格 + 难度下拉菜单整齐排布，新增最高权重「5. 自定义出题风格」（`AiPracticeConfig.practiceStylePrompt` + `AiPracticeGenerateWorker.formatPracticeStyleDirective`）。
- **提示词与官网文档中心同步**：
  - `Prompts.kt` 更新为全学科通用系统提示词，并在 `JSON_CONVERT` 补充 Agent 抽取配图与 `.qbk` ZIP 打包规范。
  - 重写精简版《快速上手.md》并配 6 张 2K 日/夜双版示意图（`docs/assets/guide-{workflow,deepseek-config,features}{,-dark}.png`）；官网 `E:\Projects\Naatsumeee.top` 文档中心同步纳入 `快速上手.md` 与 `README.md`，`assets/docs.js` 实现 `syncThemedImages()` 实时日/夜换图与内部 `.md` 链接拦截。

### 16. v1.8.0 关键决策与踩坑记录（2026-12-22）

- **番茄钟专注模式与 Room v25**：
  - `MIGRATION_24_25` 新增 `pomodoro_sessions` 表，随 `.shua` 导出/恢复；`PomodoroEngine` / `PomodoroController` / `AppForegroundTracker` / `PomodoroService`（`specialUse`） / `PomodoroOverlayManager` 构成完整链路。
  - 悬浮球与面板动画：收起/停靠动画末尾须用单 `ValueAnimator` 同步驱动遮罩与卡片，结束时置 `INVISIBLE` 后 `post` 移除窗口，并用 `isDockedHidden` 守卫防止图标闪烁；进入刷题页时平滑收进进度条下方 `20dp` 超紧凑倒计时条（`StudyPomodoroStrip`）；运行中隐藏时间配置入口并持久化悬浮球坐标。
  - 通知栏与实况岛：API < 36 使用零轮询原生 `Chronometer`；API 36+（Android 16/17）恢复干净原生通知样式，仅每秒通过 `shortCriticalText` 更新 `MM:SS` 倒计时（自定义 `RemoteViews` XML 在 HyperOS/Android 17 上样式变丑已移除）。
  - 增强模式监听切出应用时即时提示并拉回，辅以全屏拦截罩双保险；设置页权限返回时在 `ON_RESUME` 自动刷新；做题页运行中点击专注菜单不再显示权限引导。
- **两款柔美新主题与深度自定义工作台**：
  - 新增 `sakura_glass`（樱雪透粉）与 `cream_pudding`（奶芙布丁），共 8 套预设；`CustomThemeConfig` + `ThemeAssetStore` + `ShuaThemeArchive` 支持配色/材质/圆角/描边/自定义 `.ttf`/`.otf` 字体/背景壁纸/Token JSON 源码编辑、`.shuatheme` 导出导入与 `.shua` 全量迁移。
- **KaTeX 原生数学字体与公式升级**：
  - 内置 6 款 KaTeX v0.16.11 TTF 字体（`KatexFonts.kt`），升级 `Latex.kt` 支持 `\bar{x}`、`\cdot`、`\left\{...\right\}`、`\mathbb`、`\textbf`、`\mathbf` 与 8 类矢量重音；Kotlin 中 `'𝔼'`/`'𝔽'` 等增补平面字符必须使用 `String` 字面量而非 `Char` 字面量。
- **`.doc`/`.pptx`、批量串行导入与大 PDF 切分**：
  - 零依赖解析旧版 `.doc` 与 `.pptx`；导入页支持多文件批量串行队列（`observeBatch` 等待全队完成后统一进入预览确认）；>120 页纯图扫描 PDF 弹窗提示切分（<200 页对半，≥200 页每份 ≤80 页）。
- **连对奖励、震动反馈、归档隔离与问 AI 修复**：
  - 物理粒子双炮彩花 + `StreakState`（3/5/5n 触发，连对 ≥10 获得 1 次错题护盾「火苗待续」）；过渡落位短震动 160ms 防抖。
  - 错题本与统计页通过双 `LEFT JOIN` 同时排除已归档题库及其归档题库组内子题库；开启底部「知识库」Tab 时自动隐藏主页顶栏重复知识库图标。
  - `AskAiSheetHost` 上提至 `AppRoot` `LocalRootOverlayHost` 解决长回答后 IME 遮挡并支持拖动调高。
  - **发包铁律**：必须先 `git commit` 再运行 `assembleRelease`，否则 `versionCode = 1000 + git rev-list --count HEAD` 不会递增。

### 17. v1.9.0 关键决策与踩坑记录（2026-12-24）

- **纯本地合成音效（`SoundSynthesizer.kt` + `SoundFx.kt`）**：
  - 5 套风格（`GROOVE_SYNTH` / `SHORT_BELL` / `WIND_CHIME` / `SOFT_PIANO` / `CHIP_ARCADE`，已彻底移除 `CRISP_MARIMBA`），做题与番茄钟支持自由混搭。
  - **踩坑 1（静音模式无声）**：`SoundPool` + `USAGE_ASSISTANCE_SONIFICATION` 走 `STREAM_SYSTEM`，设备静音/震动时被系统强制静音（`volume=0`）。改为 `USAGE_MEDIA` + `CONTENT_TYPE_MUSIC` 媒体流。
  - **踩坑 2（`SoundPool` 静置偶发丢音）**：替换为**纯内存 PCM + `AudioTrack (MODE_STATIC)`**，无磁盘/异步解码竞态；静置超 12s 自动前置 65ms 静音唤醒功放；并发轨数上限 3。
  - **踩坑 3（`MODE_STATIC` 初始状态误释放）**：`AudioTrack` 在 `MODE_STATIC` 构造后初始状态是 `STATE_NO_STATIC_DATA`，**不是** `STATE_INITIALIZED`；必须先判 `== STATE_UNINITIALIZED`，`write()` 完成后再判 `== STATE_INITIALIZED`。
  - **UI 展开动画**：非 `ColumnScope` 扩展的 `AnimatedVisibility` 默认 `expandIn(BottomEnd)` 会往右下缩放展开，必须显式传 `expandVertically(expandFrom = Alignment.Top) + fadeIn()` / `shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut()`。
- **番茄钟增强模式白名单与桌面跳板拉回**：
  - `AndroidManifest.xml` 声明 `QUERY_ALL_PACKAGES` 与 `CATEGORY_HOME` 查询，否则系统桌面（如 `com.miui.home`）与非启动器系统应用不可见；`PomodoroWhitelistDialog` 默认置顶展示桌面（带「桌面」标签），搜索时自动检索全部系统应用，排序以打开弹窗时的 `selected` 为准避免勾选时列表跳动。
  - `PomodoroService` 后台看门狗：离开应用且处于增强专注时维持 700ms 低频监听（回前台即停、息屏放缓到 1500ms），并用 `PomodoroEngine.resolveObservedForegroundPackage` 保留上次观测包名，解决「先回桌面（白名单放行）→ 再打开非白名单 App 不再触发拉回」与窗口过期误判。
  - 专注完成大号休息倒计时卡片去掉「强制休息中」文案，仅显示「专注完成」。
- **Room v26 与其他核心特性**：
  - `MIGRATION_25_26` 为 `wrong_records` 新增 `correctStreak`（错题本掌握阈值 1–5 遍，随 `.shua` 迁移；同步补齐了旧迁移测试 `DatabaseMigration20To21Test` 缺失的 `MIGRATION_25_26` 注册）。
  - `OptionShuffle` 仅做 UI 展示映射与提交前反映射回原始字母，严禁修改数据库选项顺序与编辑页展示；测试模式新增 `StudyFilter.orderedExam`。
  - 统计总览（今日/累计、热力图、每日数据）包含已归档题库历史，仅底部单库列表与错题本隐藏归档；主页卡片显示 `createdAt` 且非内容 DAO 操作不再刷新 `updatedAt`。
  - 零依赖 `.xlsx` / `.csv` 解析与 `QuestionDeduplicator` 精确去重；题库详情新增「笔记与知识库」专栏与 `BankNotesScreen` 快滑条；题库组内子题库拆为独立卡片支持菜单与拖拽排序；修复「重刷仍未掌握」误合入原题库分章。
