package com.examhelper.shua.ui.settings

/**
 * 版本更新日志（App 内「关于」展示）。
 *
 * 维护约定：每次发版在最前面插入一条，[version] 与 app/build.gradle.kts 的 versionName 保持一致。
 * 文案面向用户，写"能感知到什么"，不写技术实现。
 */
data class ReleaseNote(
    val version: String,
    val date: String,
    /** true = 当前运行版本，界面高亮 */
    val current: Boolean = false,
    val items: List<NoteItem>
)

data class NoteItem(val kind: Kind, val text: String) {
    enum class Kind { NEW, IMPROVE, FIX }
}

val RELEASE_NOTES: List<ReleaseNote> = listOf(
    ReleaseNote(
        version = "1.10.0",
        date = "2027-01-01",
        current = true,
        items = listOf(
            NoteItem(NoteItem.Kind.NEW, "🎉 新年快乐！感谢大家过去一年的陪伴与支持。新的一年，愿你刷过的每一道题，都能成为考场上的底气。祝大家所学有成，逢考必过！"),
            NoteItem(NoteItem.Kind.NEW, "本次针对OCR模块进行深度打磨优化，有效改善漏字、答案匹配错误等问题"),
            NoteItem(NoteItem.Kind.NEW, "长卷可选「边识别边解析」。识别后续页面时，AI 可以先处理已分好的题目。提前发送的内容可能产生费用。"),
            NoteItem(NoteItem.Kind.NEW, "RapidOCR 新增快速、均衡、精准三档，默认精准。导入时可临时切换，智能并发会根据内存和温度调整。"),
            NoteItem(NoteItem.Kind.NEW, "导入默认直接解析。想先校对时，在高级选项开启复核，可对照原图、局部重读、批量重识别或手动改字。"),
            NoteItem(NoteItem.Kind.NEW, "可按题库开启「首次答对自动斩题」。第一次判分时在标准、速刷或随机模式答对就自动斩，蒙对了可手动取消。"),
            NoteItem(NoteItem.Kind.NEW, "刷题时点「编辑题目 → 删除此题」，确认后从原题库永久删除，相关笔记、对话和作答记录也会清除。"),
            NoteItem(NoteItem.Kind.IMPROVE, "改善双栏、跨页共用题干和文末答案表的识别。遇到错位的答案表，跳过不可靠的对应关系，减少答案串题。"),
            NoteItem(NoteItem.Kind.IMPROVE, "拍照时提示反光、模糊和光照不均，自动校正确认倾斜的文字。改善小字、横排选项、否定词、温度单位和方程变量识别，减少页眉和已修正文字引起的重点核对误报。"),
            NoteItem(NoteItem.Kind.IMPROVE, "首页常驻搜索栏，知识库默认放在底部导航。精简设置说明，改善窄屏排版，修复导入高级选项展开后无法滚动及切换精度时的闪烁。"),
            NoteItem(NoteItem.Kind.FIX, "修复导入中断后可能重复恢复任务的问题。复用已完成的匹配分段，结果未知的请求由你确认是否补发。"),
        )
    ),
    ReleaseNote(
        version = "1.9.1",
        date = "2026-12-25",
        current = false,
        items = listOf(
            NoteItem(NoteItem.Kind.NEW, "新增诊断日志。在「设置 → 关于 → 诊断日志」可查看异常报告，手动开启 10 分钟详细记录，并导出或清除本机日志。"),
            NoteItem(NoteItem.Kind.IMPROVE, "公式更清晰。行内公式放大 1sp，独立公式放大 2sp。x 等变量使用数学斜体，与中文混排时更易辨认。"),
            NoteItem(NoteItem.Kind.IMPROVE, "继续刷题更顺手。「上次进度」的「忽略」和「继续」改为左右排列。护盾消耗时在计数旁短暂浮出「−1」，所选范围摘要保留在进度条右侧。"),
            NoteItem(NoteItem.Kind.FIX, "修复窄屏或大字号下，连对提示挤压进度条可能引发的闪退。减少连续刷题时作答状态缓存的内存占用。"),
            NoteItem(NoteItem.Kind.FIX, "修复切题时旧题滚动位置跳变、回看时解析状态短暂不一致的问题。减少解析展开和番茄钟刷新引起的画面跳动。"),
            NoteItem(NoteItem.Kind.FIX, "修复行内小字号公式的横线、帽号和上下标错位。同一底数的上标和下标在右侧对齐，即使输入顺序不同，排版也一致。"),
            NoteItem(NoteItem.Kind.FIX, "修复 \\geqslant、\\leqslant 等符号显示为命令名的问题。改善 Markdown 中的公式识别，无法完整解析时保留原文。"),
            NoteItem(NoteItem.Kind.FIX, "修复知识库空态的文字和按钮错位，改善窄屏、平板横屏及大字号下的顶栏和按钮布局。")
        )
    ),
    ReleaseNote(
        version = "1.9.0",
        date = "2026-12-24",
        current = false,
        items = listOf(
            NoteItem(NoteItem.Kind.NEW, "刷题页常驻轻量番茄钟条（待机态可一键直达启动），番茄钟全部权限就绪后自动隐藏引导条目；增强模式新增应用白名单（支持检索系统桌面与全部系统应用，先回桌面再打开非白名单应用同样实时拉回）；专注结束后直接进入大号休息倒计时卡片（支持后台继续休息或跳过）"),
            NoteItem(NoteItem.Kind.NEW, "内置 5 套纯本地合成音效风格（节奏合成器、短促清铃、空灵风铃、柔和钢琴、轻快电子），做题答对/答错与番茄钟开启/专注结束/休息结束提示音支持自由混搭、音量调节与点击试听，设置页默认折叠收纳"),
            NoteItem(NoteItem.Kind.NEW, "题库详情「刷题模式」下方新增「选项乱序设置」，支持按题库与做题模式独立打乱单选/多选选项展示顺序（纯展示映射，不影响本地题库原顺序与编辑）；测试模式范围页底部新增「按顺序测试」开关"),
            NoteItem(NoteItem.Kind.NEW, "连对奖励机制升级：连对 3 题触发小奖励，每逢 5 题（5/10/15…）触发大奖励并获得 1 张可叠加火花保护卡，答错自动消耗抵消保住连对；进度条火苗形态与提示文案随连对 10 / 20 / 30 题递进变化"),
            NoteItem(NoteItem.Kind.NEW, "题库详情新增「笔记与知识库」专栏（按章节与题序集中展示/编辑本题库全部笔记，配右侧快速导航条，并收口「提炼为知识库」入口）；错题本顶栏菜单新增「掌握阈值」配置（连续答对 1–5 遍进入已掌握，卡片展示连对进度并随 .shua 迁移）"),
            NoteItem(NoteItem.Kind.NEW, "支持 .xlsx / .csv 表格题库导入，导入页新增「AI 解析时尝试去重」（提示词去重 + 精确去重）；「编辑题目 / 章节划分」多选模式新增批量删除题目按钮"),
            NoteItem(NoteItem.Kind.IMPROVE, "题库组内子题库拆分为与主页一致的独立卡片，支持右侧菜单（编辑名称、移出题库组、继续添加题目、删除题库）与长按拖拽调整顺序"),
            NoteItem(NoteItem.Kind.FIX, "统计页顶部热力图与累计刷题数不再因归档题库减少，仅底部单库列表隐藏已归档题库"),
            NoteItem(NoteItem.Kind.FIX, "修复主页题库时间戳被置顶、排序或归档误刷新为当前时间的问题，以及错题「重刷仍未掌握」被误合入原题库分章的问题")
        )
    ),
    ReleaseNote(
        version = "1.8.0",
        date = "2026-12-22",
        current = false,
        items = listOf(
            NoteItem(NoteItem.Kind.NEW, "番茄钟专注模式：首页顶栏新增番茄钟入口（默认 25 分钟专注 + 5 分钟休息），支持全局圆形倒计时悬浮球（外圈加深进度环、拖动自动吸边、位置记忆、展开/收起流畅动画与震动反馈）；进入刷题页自动平滑收进进度条下方 20dp 超紧凑倒计时条；支持通知栏原生倒计时与 Android 16/17 实况通知/超级岛实时倒计时；支持「增强模式」（切出应用即时提示并拉回，双保险全屏拦截罩）、「强行停止」二次确认、结束庆祝与励志小句，以及今日/累计专注次数与分钟统计（支持 .shua 备份迁移）"),
            NoteItem(NoteItem.Kind.NEW, "两款柔美新主题与「外观与主题」深度自定义工作台：新增日/夜双色主题「樱雪透粉」与「奶芙布丁」（共 8 套预设）；设置页收口为二级「外观与主题」工作台，支持自定义配色（Hex 色码）、液态玻璃/平面/通栏材质、圆角与描边、自定义 .ttf/.otf 字体、自定义背景图片（透明度/模糊度/保护遮罩）、Token JSON 源码直接编辑、多方案保存、.shuatheme 独立导出导入及 .shua 换机全量迁移"),
            NoteItem(NoteItem.Kind.NEW, "KaTeX 原生公式引擎与内置数学字体：内置 6 款 KaTeX 核心字体，升级行内与行间 LaTeX 渲染，完整支持 \\bar{x}、\\cdot、\\left\\{...\\right\\}、\\mathbb、\\textbf、\\mathbf 及 8 类矢量重音（上划线/下划线/向量箭头/帽/波浪/单双点等），数学符号与变量斜体更接近论文排版效果"),
            NoteItem(NoteItem.Kind.NEW, "刷题连对奖励反馈与 10+ 容错护盾：连对 3 题、5 题及每逢 5 的倍数在解析展示时触发屏幕双侧物理粒子彩花与强弱区分震动（切题即消，不遮挡题干），进度条末端点亮小火花并显示「手感火热 ×N」胶囊；连对满 10 题自动充能护盾，允许 1 次答错进入「火苗待续」，下题答对恢复连对火花（设置页可随时开关）"),
            NoteItem(NoteItem.Kind.NEW, ".doc / .pptx 原生导入与多文件批量串行导入：零依赖解析旧版 .doc（含伪装格式及内嵌图）与 .pptx 课件；导入页新增「选择多个文件批量导入」串行队列，等待全队解析完毕后统一预览确认；针对 >120 页纯图扫描 PDF 弹窗提供自动分割导入（<200 页对半切分，≥200 页每份 ≤80 页），并修复超大扫描件 OCR 断点续跑问题"),
            NoteItem(NoteItem.Kind.NEW, "知识库建库入口与触感反馈升级：新建知识库「上传文档建库」新增一键导入 .kbk 知识库文件；补齐页面路由切换、翻题落位、解析展开及抽屉落位的克制短震动（160ms 防抖节流）"),
            NoteItem(NoteItem.Kind.IMPROVE, "AI 前缀缓存命中率与调用成本优化：系统提示词前置固定化、会话与批量解析序列化精简，进一步提升缓存命中率并降低重复 Token 消耗；开启底部「知识库」Tab 时自动隐藏主页顶栏重复的知识库图标"),
            NoteItem(NoteItem.Kind.FIX, "归档隔离、问 AI 抽屉与显示修复：修复已归档题库（含归档题库组内子题库）仍出现在错题本与统计页的问题；修复「问 AI」长回答后继续输入被输入法遮挡的问题并支持抽屉自由拖动调整高度（拉高全屏、拉低收起）；修复导入文件页「导入 .json/.qbk」按钮窄屏截断显示不全的问题")
        )
    ),
    ReleaseNote(
        version = "1.7.1",
        date = "2026-12-16",
        current = false,
        items = listOf(
            NoteItem(NoteItem.Kind.NEW, "维护题库「编辑题目 / 章节划分」页新增题间、章末及空题库「在此新增题目」入口：支持手动录入新题（自动归属当前章节、不破坏原分章），弹窗右上角提供「在此批量新增」"),
            NoteItem(NoteItem.Kind.NEW, "「批量新增」支持从文件（PDF / docx / Markdown / 图片）、拍照/多图扫描、.json / .qbk 及「粘贴题目文本 / JSON」导入，自动清除原分章并以复选框列表勾选需要插入的题目，精准插入目标位置"),
            NoteItem(NoteItem.Kind.NEW, "编辑题目弹窗右上角新增「删除题目」（二次确认并连带清理错题、收藏、斩题及作答记录），配图支持点击全屏缩放预览，移除按钮加独立边框并增加移除前确认提示"),
            NoteItem(NoteItem.Kind.NEW, "模型配置弹窗新增「自定义请求参数」JSON 配置入口（可自由覆盖或设 null 剔除任意请求体字段，支持一键恢复默认）"),
            NoteItem(NoteItem.Kind.NEW, "知识库支持 Markdown 配图渲染与 .kbk 图文知识库包导出/导入（无损迁移正文树、连线与图片资产）；大纲页新增层级编号与右侧快速滚动条（拖动浮显当前章节进度）"),
            NoteItem(NoteItem.Kind.NEW, "设置页「关于」新增官网入口（https://www.naatsumeee.top，点击跳转）"),
            NoteItem(NoteItem.Kind.IMPROVE, "兼容 Kimi 系列模型（如 kimi-k3.1-pro、kimi-k3、kimi-k2.5 等）：默认自动省略 temperature，并在遇到温度限制报错时自动适配重试，避免 HTTP 400"),
            NoteItem(NoteItem.Kind.IMPROVE, "优化知识库神经图谱缩放拖动手势与节点标签密度排布")
        )
    ),
    ReleaseNote(
        version = "1.7.0",
        date = "2026-12-11",
        current = false,
        items = listOf(
            NoteItem(NoteItem.Kind.NEW, "新增带图片题目全链路支持：导入页可选「同时提取配图」，支持 Word 原图抽取、PDF/扫描件版面裁切并自动合并图注、题干多图缩放画廊、编辑题目跨题复用/移动配图，以及错题本/题库 PDF 渲染插图"),
            NoteItem(NoteItem.Kind.NEW, "新增 .qbk 图文题库包格式（无配图导 .json，含配图自动打包 .qbk），.shua 全量备份同步支持配图迁移与恢复"),
            NoteItem(NoteItem.Kind.NEW, "AI 定制出题新增「5. 自定义出题风格」（填写后以最高权重优先贯彻，内置临床病例/陷阱对比/计算推导快捷模板），并优化题量/题型网格与难度下拉菜单排布"),
            NoteItem(NoteItem.Kind.IMPROVE, "RapidOCR 跨页流水线零损提速、增强离线正则解析兼容性，并升级全学科系统提示词与「复制格式化提示词给 AI」（支持 Agent 自动抽图与打包 .qbk）"),
            NoteItem(NoteItem.Kind.IMPROVE, "优化做题页解析区向下弹出动画以匹配底部控制区弹簧手感；重写「快速上手」指南并配 2K 高清日/夜示意图"),
            NoteItem(NoteItem.Kind.FIX, "修复单张图片被误导成两张相同图片（Word 兼容块与版面重叠去重）、图注偶发被裁切、作答后切题动画闪现含图他题及「上一题」按钮失效、未配模型点 AI 智能解析返回 0 题未自动回退离线正则、4 路 OCR 进度误显 2 路等问题")
        )
    ),
    ReleaseNote(
        version = "1.6.0",
        date = "2026-12-08",
        current = false,
        items = listOf(
            NoteItem(NoteItem.Kind.NEW, "新增 5 套日/夜多材质主题风格（极简水墨 E-Ink、瑞士包豪斯、极简原生、复古书房、北欧极夜），连同暖纸赤陶共 6 套色卡可在设置页实时切换"),
            NoteItem(NoteItem.Kind.NEW, "神经图谱新增 Obsidian 风格调节面板（默认按章节簇着色、外观 5 项含从根到叶生长动画与力度 4 项本地持久化），并升级同级标签全显避让与 56dp 点击热区"),
            NoteItem(NoteItem.Kind.NEW, "新增应用内多图连拍扫描导入与 PDF 导出：支持闪光关/补光常亮/拍照闪光、点按对焦、4:3 高画质与相册多选；离线 OpenCV 自动识别纸张边界并透视纠偏，支持彩色白底/黑白扫描增强与锐化、处理后缩略图实时同步、旋转与四角微调预览，下一步可选「直接识别」或「识别并导出为 PDF」"),
            NoteItem(NoteItem.Kind.NEW, "章节划分页支持多选题目或整章批量移动到指定章节后（附题号区间参考与同步改章名），并支持长按单题上下拖拽微调顺序"),
            NoteItem(NoteItem.Kind.NEW, "错题本新增「随机抽检」弹窗，随机巩固支持自定义题数与校验，并解锁随机模式「上一题」、右滑回看与答题卡且不删题"),
            NoteItem(NoteItem.Kind.IMPROVE, "优化做题页中文排印段间距；填空/简答/名词解释作答后同时展示「我的作答」与「参考答案」（保存上限提至 2000 字）；参考答案与解析区新增弹性向下入场动画，底部判分提示与「上一题/下一题」清晰加粗放大"),
            NoteItem(NoteItem.Kind.IMPROVE, "题库导入自动归并或顺位补号中间丢失章名的「未分章」片段，避免按章刷题漏题"),
            NoteItem(NoteItem.Kind.FIX, "修复 1200+ 大型题库导入时较后章节题目误归到前面某章的问题"),
            NoteItem(NoteItem.Kind.FIX, "修复判断题 AI 答案输出「对/错」「正确/错误」时与原题库 A/B 误报不一致或误标「AI 生成」的问题"),
            NoteItem(NoteItem.Kind.FIX, "修复做题页快速连点「上一题/下一题」丢步、问 AI 抽屉卡死与切题闪屏、题库主页与章节划分页长按上下拖拽闪烁跳动，以及部分机型拍照绿图和扫描预览崩溃问题")
        )
    ),
    ReleaseNote(
        version = "1.5.0",
        date = "2026-12-04",
        current = false,
        items = listOf(
            NoteItem(NoteItem.Kind.NEW, "新增「知识库」系统：支持从已有题库多批次并发提炼或上传 docx/PDF/OCR/md/txt 建库，风格支持多选下拉与自定义模板；提供树状文档层级大纲、沉浸式节点阅读/编辑弹窗、层级搜索排序、断点续传及 Markdown / PDF 导出"),
            NoteItem(NoteItem.Kind.NEW, "新增 Obsidian 风格「知识点神经图谱」：力导向物理惯性拖动与跟手双指缩放，支持视口裁剪与缩放分级渲染（防大库卡顿崩溃）、标签自动避让与无衬线小标题加粗，并按掌握度动态着色"),
            NoteItem(NoteItem.Kind.NEW, "新增「AI 定制出题」与「知识点掌握数据报告」：支持文本框自定义 1–200 题并发生成与实时题目预览；结果按「题库 → AI出题 → 知识库名 → 批次」两级文件夹管理，直接复用全套正常刷题模式与切题动效，作答自动回写节点掌握度并支持菜单置顶、改名、删除与「移动到主页 / 不显示在主页（二次确认）」"),
            NoteItem(NoteItem.Kind.NEW, "知识库大纲、AI 出题与普通题库均支持导出 PDF（含真实 Markdown 表格线框、行内/行间 LaTeX 矢量公式渲染、中文避头标点排版与分场景命名前缀）"),
            NoteItem(NoteItem.Kind.NEW, "设置页支持开关是否在底部悬浮栏固定第 5 个「知识库」Tab；「关于」卡片新增「支持作者」自愿赞赏入口（微信/支付宝双码）"),
            NoteItem(NoteItem.Kind.IMPROVE, ".shua 全量备份与一键恢复升级支持完整迁移知识库、关联图谱、风格模板与 AI 定制出题归类及知识点绑定，同时向下兼容旧版备份"),
            NoteItem(NoteItem.Kind.FIX, "修复 PDF 删减字库遇到生僻字/符号时阻断整体导出的问题，改为跨字体回退与占位符兜底；修复知识库提炼中断后无法续跑或停止、从题库维护返回重复弹出新建框及图谱暗化背景误触选中节点等问题")
        )
    ),
    ReleaseNote(
        version = "1.4.2",
        date = "2026-11-22",
        current = false,
        items = listOf(
            NoteItem(NoteItem.Kind.NEW, "首页题库组右侧菜单新增「编辑题库组」，支持勾选拆分子题库回首页或调整组成员；修复长标题挤压「题库组」标签问题"),
            NoteItem(NoteItem.Kind.NEW, "统计页顶部常驻「今日刷题数 / 累计刷题数 / 今日时长 / 累计时长（分钟）」，做题页与测试页自动采集停留时长并随 .shua 导出恢复"),
            NoteItem(NoteItem.Kind.NEW, "热力图下方新增「每日数据」卡片（做题数、正确率），支持「查看当日错题」并一键进入标准做题页跨题库重刷"),
            NoteItem(NoteItem.Kind.IMPROVE, "热力图「近 8 周」格子尺寸缩小约 28% 减少切换落差；支持单击选日与长按磁吸斜向避让浮窗（松手 0.5s 过渡收起）"),
            NoteItem(NoteItem.Kind.IMPROVE, "震动反馈适配系统硬件主动刹车预设（清脆无余振）并修正 1–5 档强弱顺序"),
            NoteItem(NoteItem.Kind.FIX, "修复设置页「用量情况」查询时整页刷新闪动的问题"),
        )
    ),
    ReleaseNote(
        version = "1.4.1",
        date = "2026-11-22",
        current = false,
        items = listOf(
            NoteItem(NoteItem.Kind.NEW, "设置页「本地学习数据」新增「导入学习数据」入口，支持选择并校验 .shua 备份文件后一键恢复全量题库、题库组、笔记、问 AI 对话与学习记录"),
            NoteItem(NoteItem.Kind.IMPROVE, "导出 .shua 备份包补全题库置顶/归档/配色/备注、题目问 AI 历史与错题标记字段，同时向下兼容导入旧版 .shua 备份文件"),
        )
    ),
    ReleaseNote(
        version = "1.4.0",
        date = "2026-11-22",
        current = false,
        items = listOf(
            NoteItem(NoteItem.Kind.NEW, "设置页新增全局渲染比例调节（80%–125%），方便适配不同屏幕尺寸与分辨率"),
            NoteItem(NoteItem.Kind.NEW, "大模型配置支持开启 OpenCode 请求头（含 User-Agent 与 x-opencode-session），兼容 OpenCode Go 等端点"),
            NoteItem(NoteItem.Kind.NEW, "编辑题目/章节划分页支持按章节分块展示、题间新建/删除分章标记、点击章标题改名与右侧快速滑块定位"),
            NoteItem(NoteItem.Kind.NEW, "做题页新增题干右上角快捷编辑与顶栏时间戳笔记，笔记按时间先后展示在解析下方并随题库文件导出/导入"),
            NoteItem(NoteItem.Kind.NEW, "错题重刷支持「重刷未掌握」标记与专属章节，整轮完成后统一标为已掌握，避免途中跳题漏刷"),
            NoteItem(NoteItem.Kind.IMPROVE, "震动反馈改为 5 档调节（默认 3 档），优化前强后脆冲击曲线并修复空闲后首下震动消失问题"),
            NoteItem(NoteItem.Kind.IMPROVE, "主页底部导航栏改为真悬浮毛玻璃并叠加柔光模糊，支持长按拿起连续跟手移动；减弱页面切换弹性晃动"),
            NoteItem(NoteItem.Kind.IMPROVE, "优化设置页滑块间距与深色模式文字对比度，速刷模式说明同步显示设置的自动跳题秒数，精简各页冗余说明文案"),
            NoteItem(NoteItem.Kind.FIX, "修复 LaTeX 下标偏上、长公式折行挤压及根号长顶线未完整渲染的问题，并新增横向滚动条与组合数支持"),
            NoteItem(NoteItem.Kind.FIX, "修复百炼流式端点报 400（stream_options 缺少 include_usage）、背题模式切题邻卡无解析、模式进度串联及 0 题待确认导入问题"),
            NoteItem(NoteItem.Kind.FIX, "修复 Gitee 更新下载被系统浏览器追加 .zip 后缀变成 .apk.zip 的问题"),
        )
    ),
    ReleaseNote(
        version = "1.3.0",
        date = "2026-11-18",
        current = false,
        items = listOf(
            NoteItem(NoteItem.Kind.NEW, "AI 题库导入新增“首段优先”和连续接力解析：开始后更快看到首批题目，后续分段持续推进，不再长时间空白"),
            NoteItem(NoteItem.Kind.NEW, "做题进度按每一轮实时保存；切屏、退出或重新进入后，已答题目、作答结果与解析会自动恢复"),
            NoteItem(NoteItem.Kind.NEW, "每道题的“问 AI”对话会随题目保存，重新进入后仍能查看完整回答并继续追问"),
            NoteItem(NoteItem.Kind.NEW, "RapidOCR 新增 1/2/3/4 路实验并发设置，多页扫描件可按设备性能提速；2 路以上会明确提示内存和闪退风险"),
            NoteItem(NoteItem.Kind.NEW, "同一文件已有 OCR 结果时，可查看识别时间与所用引擎，并选择复用旧结果或重新识别"),
            NoteItem(NoteItem.Kind.NEW, "解析完成页可展开查看缺失答案与失败分段，精确定位到页码、章节和题号；题号支持 1000-9999 四位数"),
            NoteItem(NoteItem.Kind.IMPROVE, "AI 导入改为固定并发池即时补位，状态按“已完成几段”展示；前一段完成并空出线程后立即接续下一段，不按分段死等"),
            NoteItem(NoteItem.Kind.IMPROVE, "生成过程卡片持续显示各分段的真实流式内容，并保持顺序和最终状态稳定，不再只闪出开头一行"),
            NoteItem(NoteItem.Kind.IMPROVE, "做题页补齐“下一题 / 请先作答 / 回答正确 / 回答错误”及面板高度变化的过渡动画"),
            NoteItem(NoteItem.Kind.IMPROVE, "已作答的解析在切题动画期间持续显示；“深度解题”和“问 AI”入口保持常驻，长题滚动后切题也始终回到题目顶部"),
            NoteItem(NoteItem.Kind.IMPROVE, "问 AI 的键盘避让、输入框可见性和流式滚动重新整理，避免输入法遮挡与动画错乱"),
            NoteItem(NoteItem.Kind.IMPROVE, "章节题型页每次进入都会刷新进度，已经做完的轮次会及时消失"),
            NoteItem(NoteItem.Kind.IMPROVE, "扫描 PDF 采用单渲染器、多路 OCR、按页号顺序落盘；4 路在旗舰机上约比 1 路快一倍，但内存与发热开销更高"),
            NoteItem(NoteItem.Kind.IMPROVE, "安装包继续精简资源并保留 OCR、PDF、公式与字体所需能力，正式 Release 包更小"),
            NoteItem(NoteItem.Kind.FIX, "修复 AI 导入每段都返回空结果后无限循环、始终无法解析出题目的问题"),
            NoteItem(NoteItem.Kind.FIX, "修复离线解析在最后一段卡住、无法正常完成的问题"),
            NoteItem(NoteItem.Kind.FIX, "修复标准做题模式最后一题答完后无法进入完成页，并同步覆盖速刷、背题、随机和本轮错题模式"),
            NoteItem(NoteItem.Kind.FIX, "修复重新进入答题后旧作答结果消失、轮次进度错乱，以及已做完轮次仍显示旧进度的问题"),
            NoteItem(NoteItem.Kind.FIX, "修复题号超过三位数时题号圆圈换行、数字与题干错位的问题"),
            NoteItem(NoteItem.Kind.FIX, "修复 RapidOCR 导入意外闪退后，重新进入任务仍会再次闪退的问题；异常退出后下次会自动切回 1 路并提示"),
            NoteItem(NoteItem.Kind.FIX, "修复“下一题 / 请先作答”文字跑到左上角、按钮未常驻，以及滑动时控件跳动的问题"),
            NoteItem(NoteItem.Kind.FIX, "修复问 AI 再次输入时输入法遮挡、旧回答覆盖新对话，以及切换题目后历史丢失的问题"),
            NoteItem(NoteItem.Kind.FIX, "修复 AI 实时解析只显示最开始一行、后续流式输出看不到的问题"),
        )
    ),
    ReleaseNote(
        version = "1.2.0",
        date = "2026-11-14",
        current = false,
        items = listOf(
            NoteItem(NoteItem.Kind.NEW, "新增题库组、题库合并与撤销合并，支持自定义名称、备注和装饰色"),
            NoteItem(NoteItem.Kind.NEW, "新增错题 PDF 导出，支持题库/章节、题后或文末解析、深度/极简/仅答案及无答案模式"),
            NoteItem(NoteItem.Kind.NEW, "学习数据新增 .shua 标准导出格式，整合题库、题库组、合并关系和学习记录"),
            NoteItem(NoteItem.Kind.NEW, "导出数据中 manifest.json 新增应用版本、versionCode、数据库版本、导出时间和题库 SHA256"),
            NoteItem(NoteItem.Kind.NEW, "新增 AI 用量统一统计，以及基于 GitHub Release 的检查更新功能"),
            NoteItem(NoteItem.Kind.NEW, "新增首页题库编辑模式和拖拽排序，题库管理更简便"),
            NoteItem(NoteItem.Kind.IMPROVE, "优化首页编辑模式、拖拽排序、批量操作栏、问 AI 抽屉、Tab 切换和主要按钮的弹簧动效"),
            NoteItem(NoteItem.Kind.IMPROVE, "优化极简解析长度限制，取消固定字符截断，保证输出句子完整"),
            NoteItem(NoteItem.Kind.IMPROVE, "优化 docx、Markdown、纯文本和长文档导入，增加安全拆分、重叠识别及超时降载"),
            NoteItem(NoteItem.Kind.IMPROVE, "优化扫描件章节识别：保留页眉章号，过滤概念小标题，自动补齐、归并和统一章节名称"),
            NoteItem(NoteItem.Kind.IMPROVE, "优化章末答案回收，支持多个答案区、题号乱码和整章低覆盖检查；真实扫描 PDF 答案回归覆盖显著增高"),
            NoteItem(NoteItem.Kind.IMPROVE, ".shua 导出保留题库组指针、合并状态、深度解析和极简解析状态，避免同名题库错误归属"),
            NoteItem(NoteItem.Kind.IMPROVE, "震动强度、字体大小、问 AI 开关和编辑模式反馈改为更及时、更跟手的交互"),
            NoteItem(NoteItem.Kind.FIX, "修复维护任务切后台后进度卡住、取消异常被吞掉、无法真正停止的问题"),
            NoteItem(NoteItem.Kind.FIX, "修复问 AI 关闭时按钮颜色和震动反馈延迟恢复的问题"),
            NoteItem(NoteItem.Kind.FIX, "修复编辑模式菜单与拖拽横条上下抖动、遮罩区分不明显的问题"),
            NoteItem(NoteItem.Kind.FIX, "修复题库合并后错题、收藏、斩题及作答记录归属错误的问题"),
            NoteItem(NoteItem.Kind.FIX, "修复旧版纯学习记录 JSON 被误当题库导入，以及导出缺少版本和完整性校验的问题"),
        )
    ),
    ReleaseNote(
        version = "1.1.0",
        date = "2026-11-11",
        current = false,
        items = listOf(
            NoteItem(NoteItem.Kind.FIX, "修复首页上下滑动题库列表时会误进入题库：现在划动只滚动列表，轻点才进入"),
            NoteItem(NoteItem.Kind.NEW, "判断题成了独立题型：原文没写「A 正确 / B 错误」也会自动补齐两项，答案写成「对/错/√/×/T/F」都能识别，不会再出现「没有可点的选项、答不了」"),
            NoteItem(NoteItem.Kind.NEW, "新增单题详情页：测试报告和错题本里点任意题目都能进，完整题干、共用材料、选项、参考答案与解析一次看全，解析默认展开"),
            NoteItem(NoteItem.Kind.NEW, "正确答案标绿修好了：多选题会标出全部正确项，判断题也能正确标出「正确/错误」"),
            NoteItem(NoteItem.Kind.NEW, "错题本新增「重点」分组：题目右上角菜单可标记重点，重点题能单独拿出来复刷"),
            NoteItem(NoteItem.Kind.NEW, "错题本每道题新增「⋯」菜单：收藏、斩题、标记重点、从错题本删除"),
            NoteItem(NoteItem.Kind.NEW, "设置页新增「深度解题 / 补全解析 · 思考强度」四档（Off / Low / High / Max），默认 Low；调高更会推演，但更慢更贵"),
            NoteItem(NoteItem.Kind.NEW, "设置页「账户余额」下方新增「用量情况」：可查近 7 天 / 30 天的实际消费与本地估算，并拆出缓存命中、未命中、输出 token"),
            NoteItem(NoteItem.Kind.IMPROVE, "导入解析快得多：PDF 整本只解析一次、渲染器跨页复用，并支持逐页落盘——跑一半被杀掉不用从头再来"),
            NoteItem(NoteItem.Kind.IMPROVE, "导入解析更省钱：解析默认不开启思考模式（同样内容以前会把输出预算烧光、几乎解析不出题），提示词也精简了约三成"),
            NoteItem(NoteItem.Kind.IMPROVE, "缓存命中统计不再误导：新增区分「还没有数据」和「真的 0%」；断点续传也不会再把已累计的用量冲掉"),
            NoteItem(NoteItem.Kind.IMPROVE, "震动强度和时长彻底分开：强度只管轻重、时长只管长短，默认都是 2；拖动滑块时每一档都有实时预览"),
            NoteItem(NoteItem.Kind.IMPROVE, "错题本的题库 / 章节筛选改成下拉，占位从三排压到一行；「忽略整本」独立成一行，不再和筛选挤在一起"),
            NoteItem(NoteItem.Kind.IMPROVE, "底部导航切换更顺，滑动胶囊不再掉帧"),
            NoteItem(NoteItem.Kind.FIX, "修复章节名被弄坏：不会再出现只剩「第X章」、只剩章名、或同时冒出「第X章」和「第X章 名字」两条的情况。已导入的题库升级后会自动修好，不用重导"),
            NoteItem(NoteItem.Kind.FIX, "修复 AI 导入答案识别不全：章末答案表现在按题号精确对应，同一本扫描件的答案覆盖率从约三成提升到八成以上（离线解析仍维持九成九）"),
            NoteItem(NoteItem.Kind.FIX, "修复题库卡片右上角「更多」按钮会误进入题库、菜单点了没反应"),
            NoteItem(NoteItem.Kind.FIX, "修复导入任务点「取消」后界面卡在「解析中」、不自动返回"),
            NoteItem(NoteItem.Kind.FIX, "修复切后台 / 锁屏后导入任务中断：现在锁屏也会继续跑完"),
            NoteItem(NoteItem.Kind.FIX, "修复同一份 PDF 偶发导入出成片乱码"),
            NoteItem(NoteItem.Kind.FIX, "修复刷题时以前答过的题一进来就直接摊着解析、不等你作答"),
            NoteItem(NoteItem.Kind.FIX, "修复「上一题 / 下一题」按钮动画消失、连点没反应"),
            NoteItem(NoteItem.Kind.FIX, "修复偶发的启动崩溃"),
        )
    ),
    ReleaseNote(
        version = "1.0.12",
        date = "2026-11-04",
        current = false,
        items = listOf(
            NoteItem(NoteItem.Kind.FIX, "彻底修复章末集中答案识别不出：扫描件每章末的「三、参考答案」现在会被单独识别成答案表，不再被当成题目"),
            NoteItem(NoteItem.Kind.FIX, "答案表支持三种排版：每行一对「1.A」、题号与答案被拆到两行、以及一行挤了多道「1.E 2.B 3.D」"),
            NoteItem(NoteItem.Kind.FIX, "答案按章节分开对应。同一章里名词解释与选择题各自从 1 编号，不会再互相错位"),
            NoteItem(NoteItem.Kind.FIX, "名词解释、简答题的答案按内容匹配，不再被当成选择题套上一个字母"),
            NoteItem(NoteItem.Kind.FIX, "修复「第十章」这类章号识别不出，以及页眉重复导致章节名变成「第十章 第十章 多基因病」"),
            NoteItem(NoteItem.Kind.FIX, "B1 型题（共用备选答案）的 A~E 选项不再被上一题吞掉，整组题都能拿到选项与答案"),
            NoteItem(NoteItem.Kind.IMPROVE, "「一、学习目标」下的「1.掌握… 2.熟悉…」不再被当成题目，章末答案的题号不会因此错位"),
            NoteItem(NoteItem.Kind.IMPROVE, "扫描件 OCR 提高识别分辨率并放宽检测阈值，A4 小字选项的漏检明显减少（答案覆盖率 95% → 99.7%）"),
        )
    ),
    ReleaseNote(
        version = "1.0.11",
        date = "2026-11-03",
        current = false,
        items = listOf(
            NoteItem(NoteItem.Kind.NEW, "首页标题栏新增「导入」按钮，空题库时页面正中也有一个大按钮，不用再找右下角"),
            NoteItem(NoteItem.Kind.NEW, "首页标题栏新增「问 AI」，与刷题页同一套面板，可以直接问概念、考点和复习方法"),
            NoteItem(NoteItem.Kind.NEW, "长按题库可弹出菜单：置顶、编辑题库名称、归档、删除。归档的题库收在列表最下方，点「显示已归档题库」展开"),
            NoteItem(NoteItem.Kind.NEW, "AI 解析题库时实时显示模型的生成过程，解析出一批题目就在下方显示一批"),
            NoteItem(NoteItem.Kind.IMPROVE, "默认 OCR 引擎改为 RapidOCR（PP-OCRv5 + 版面分析），中文扫描件与照片的识别准确率明显更高"),
            NoteItem(NoteItem.Kind.FIX, "修复章节识别：「（一）名词解释」「（三）简答题」这类题型标签不再被当成章节名，「第X章」也不会再丢失；OCR 漏掉的章号会按顺序补齐，前后编号连续"),
            NoteItem(NoteItem.Kind.FIX, "修复章末集中答案大范围识别不出：答案区常见的「1.A」「2. D」每行一对格式现在能正确解析，并按章节分开对应，不会把上一章的答案填到下一章"),
            NoteItem(NoteItem.Kind.FIX, "修复解析成本显示「未知模型不计价」：实际使用的模型没有传到界面，导致一直无法计价"),
        )
    ),
    ReleaseNote(
        version = "1.0.10",
        date = "2026-11-02",
        current = false,
        items = listOf(
            NoteItem(NoteItem.Kind.FIX, "修复文本题库乱码：GBK / GB18030 / UTF-16 编码的 .txt、.md 文件现在能正确识别，不再出现成片的「�」"),
            NoteItem(NoteItem.Kind.FIX, "修复带 BOM 的文件首行失效（章节标题识别不出、第一题丢失）"),
            NoteItem(NoteItem.Kind.FIX, "修复生僻字、数学符号、emoji 在 OCR 与长文本切分时被从中间截断成乱码"),
            NoteItem(NoteItem.Kind.FIX, "修复单栏扫描件被误判成双栏，导致题号与选项被拆到文件两端"),
            NoteItem(NoteItem.Kind.FIX, "PDF 文字层抽出来就是乱码时，自动改用 OCR 识别该页"),
            NoteItem(NoteItem.Kind.IMPROVE, "页眉页脚过滤真正生效，导入后需要手工删的杂行明显减少"),
        )
    ),
    ReleaseNote(
        version = "1.0.9",
        date = "2026-11-02",
        current = false,
        items = listOf(
            NoteItem(NoteItem.Kind.FIX, "⚠️ 此版本存在文本题库乱码的恶性 bug，不建议下载，请使用 1.0.10 或更新版本"),
            NoteItem(NoteItem.Kind.NEW, "扫描件与拍照识别改为「先看版面、再认字」：先用版面模型把整页切成标题、正文段落、表格、公式等区域，再逐块识别"),
            NoteItem(NoteItem.Kind.FIX, "修复双栏排版试卷识别后文字整段串行的问题，现在能找准中缝，左栏读完再读右栏"),
            NoteItem(NoteItem.Kind.IMPROVE, "页眉、页脚、页码不再混进题干"),
            NoteItem(NoteItem.Kind.IMPROVE, "版面模型缺失或机型不支持时自动退回原来的识别方式"),
        )
    ),
    ReleaseNote(
        version = "1.0.8",
        date = "2026-11-02",
        current = false,
        items = listOf(
            NoteItem(NoteItem.Kind.NEW, "本轮做完全新完成页：文案改为「这轮题目已经完成啦」，主按钮变成醒目的「返回」；答错的话多一个「刷本轮错题（N）」入口，一键只刷本轮做错的那几道"),
            NoteItem(NoteItem.Kind.NEW, "深度解题与「问 AI」改为逐字流式输出：答案和推理过程边生成边显示，不再让用户对着转圈干等"),
            NoteItem(NoteItem.Kind.NEW, "切题做成左右连续卡片：拖动时当前卡片跟手平移，两侧还能看到相邻题卡的边缘，滑一小段就能翻页"),
            NoteItem(NoteItem.Kind.NEW, "AI 任务花钱看得见了：「导入解析」和「AI 生成」都在开工前后各查一次 DeepSeek 官方余额，直接显示本轮实际扣了多少钱、账户还剩多少钱（与官方账单一致，不再是拿 token 单价估出来的数）"),
            NoteItem(NoteItem.Kind.FIX, "修复左右滑动切题时「动画播两遍 + 中间闪一下」：现在滑出动画走完的那一帧，新题就已经在原位，不再从对侧弹回来补一遍动画"),
            NoteItem(NoteItem.Kind.FIX, "修复滑动切题手感：手指拖多远卡片就走多远（最远正好滑到下一题，不会翻过头），轻轻滑一小段再短暂按住松手也能跳题，不必甩得飞快"),
            NoteItem(NoteItem.Kind.IMPROVE, "切题时卡片投影大幅减淡：由原来一离手就糊上 20dp 的硬边黑影，改为随位移从 0 平滑升起的一层浅浅暖色投影，滑完几乎看不出来"),
            NoteItem(NoteItem.Kind.FIX, "修复切题动画中与落地后「题干、选项行距和字号突然变一下」的跳动：相邻题卡不再用简化的预览排版，而是与正式题卡完全同构，滑入落地时一个像素都不动"),
            NoteItem(NoteItem.Kind.NEW, "导入页的「复制格式化提示词给 AI」改为让 AI 直接产出可导入的 JSON：拿到 .json 文件用「导入 .json」一步入库，不必再写成 Markdown 导回来重解析一遍"),
            NoteItem(NoteItem.Kind.IMPROVE, "速刷模式默认等待时间从 3 秒改为 2 秒（设置页仍可 1~10 秒自行调）"),
            NoteItem(NoteItem.Kind.IMPROVE, "震动反馈更短促有力：点选项、切题、判分都是一下干净利落的触感，三档强度现在真正有区别（不支持幅度控制的设备也做了区分）"),
            NoteItem(NoteItem.Kind.IMPROVE, "所有题目解析下方加一行小字提示「内容为 AI 生成，可能会出错」"),
            NoteItem(NoteItem.Kind.IMPROVE, "成本统计接入 DeepSeek 官方余额接口：设置页可直接查到账户余额，不再只靠 token 反推"),
            NoteItem(NoteItem.Kind.FIX, "修复范围刷题刷完后「第 30 / 30 题」这类做完的进度还挂在选择页上、点进去却是空页的问题：一轮做完即清"),
            NoteItem(NoteItem.Kind.FIX, "修复答案与题库原件冲突时的提示文案自相矛盾（出现「AI 答案 B 与题库答案 B 不一致」），现在明确以题库参考答案为准"),
            NoteItem(NoteItem.Kind.FIX, "修复 AI 解析整段失败重试后仍拿不到结果的问题，深度解题给出的答案会回写为最终答案，旧答案留作对照"),
        )
    ),
    ReleaseNote(
        version = "1.0.7",
        date = "2026-10-30",
        current = false,
        items = listOf(
            NoteItem(NoteItem.Kind.NEW, "支持直接导入 Markdown 题库（.md / .markdown）：识别 # 章节标题、1. 题号、- A. 选项、【答案】【解析】、公式与表格，无需先转成 PDF 或 docx"),
            NoteItem(NoteItem.Kind.NEW, "导入页新增「复制格式化提示词给 AI」：一键复制整理规范，粘给任意 AI 让它把杂乱题目整理成标准 Markdown，再存成 .md 导回即可"),
            NoteItem(NoteItem.Kind.IMPROVE, "RapidOCR 升级到 PP-OCRv5 模型：中文、符号（β、t₁/₂）与密集小字的识别明显更准，同时删掉旧模型与多余词表，安装包反而更小"),
            NoteItem(NoteItem.Kind.FIX, "修复扫描件里同一行并排的两个选项顺序颠倒的问题（如「A. 支气管哮喘  B. 高血压」被识别成 B 在前），该问题会导致选项与答案字母错位"),
            NoteItem(NoteItem.Kind.FIX, "修复长文本切块解析时把一道题劈成两半、造成缺题或选项不全的问题：现在按题目边界切分并保留重叠，跨段落的答案会自动回填到对应题目"),
            NoteItem(NoteItem.Kind.FIX, "修复成本预估不准：改为按 DeepSeek 官方价目分模型（flash / v4-pro）计价，并正确区分高峰与空闲时段（周末与法定节假日全天按空闲价）"),
            NoteItem(NoteItem.Kind.FIX, "修复 AI 回答与解析里单行 *斜体* / _斜体_ 标记不生效、直接露出星号下划线的问题，同时保证公式中的下标不被误当斜体"),
            NoteItem(NoteItem.Kind.FIX, "修复深度解题与「问 AI」输出里 ${'$'}${'$'}…${'$'}${'$'} 行间公式被当成普通文字整段吐出的问题（现在分式、根号、积分求和都能正常排版）"),
            NoteItem(NoteItem.Kind.FIX, "修复积分号与求和号的上下限被后面的变量指数覆盖（∫₀¹x² 曾显示成 ∫₀²x），以及 \\bigcup / \\bigcap 原样吐出符号名的问题"),
            NoteItem(NoteItem.Kind.FIX, "修复深度解题「有时能生成、有时报错」：对模型空返回、网关偶发错误与超时自动重试，上下文长度上限放宽，正文被截断时直接重试而不会写入半截解析"),
            NoteItem(NoteItem.Kind.IMPROVE, "深度解题完成后不再自动弹出「问 AI」面板——解析刚出来，先读为要；想追问点解析下方的「追问 AI」即可"),
            NoteItem(NoteItem.Kind.FIX, "修复「问 AI」还没有任何消息时，键盘弹起会把输入框压在一大片空白下、发送按钮不见的问题"),
            NoteItem(NoteItem.Kind.NEW, "切题增加左右平移动画：新题从手势方向滑入、旧题反向滑出，配合左右滑动切题的操作直觉"),
            NoteItem(NoteItem.Kind.IMPROVE, "统计页热力图长按后，日期与题数气泡改为悬浮在手指上方，不再固定在图下方"),
        )
    ),
    ReleaseNote(
        version = "1.0.6",
        date = "2026-10-29",
        current = false,
        items = listOf(
            NoteItem(NoteItem.Kind.NEW, "公式渲染全面重写：行内公式（如 x²、aₙ₊₁、Σᵢ₌₁ⁿ i）与正文同处一行自然换行；独占一行的公式按真实排版绘制——分式真正上下分层并带分数线、根号带横线罩住被开方数、求和与积分符号上下限归位、矩阵与分段函数成组排版"),
            NoteItem(NoteItem.Kind.NEW, "解析区支持完整 Markdown：标题、粗体、斜体、代码、引用、有序/无序列表、表格、分隔线都与公式混排，AI 回答不再是一坨纯文本"),
            NoteItem(NoteItem.Kind.NEW, "深度解题与「问 AI」的回答同样走 Markdown + 公式渲染，多步推导可以分条列出"),
            NoteItem(NoteItem.Kind.IMPROVE, "参考答案、选项、共用题干、错题本详情、测试报告、编辑列表统一接入公式渲染，不再出现裸露的 $\\frac{a}{b}$ 源码"),
            NoteItem(NoteItem.Kind.IMPROVE, "列表预览改为按行数省略，不再按字符硬截断（避免把公式命令从中间切断写成乱码）"),
            NoteItem(NoteItem.Kind.FIX, "选项里混入行间公式时整张卡片被撑成两行、内容居中错位的问题")
        )
    ),
    ReleaseNote(
        version = "1.0.5",
        date = "2026-10-29",
        current = false,
        items = listOf(
            NoteItem(NoteItem.Kind.NEW, "成本显示：生成答案的 Token 用量改为「总 token / 缓存命中 / 参考成本（元）」，按 DeepSeek 官方峰谷分时定价计算"),
            NoteItem(NoteItem.Kind.NEW, "错题本章节重刷：错题按章节归拢，可单选或多选章节做「全部重刷 / 随机抽检」，做题页与题库刷题完全一致"),
            NoteItem(NoteItem.Kind.NEW, "热力图增强：格子加大、默认近 8 周，可切换 8 / 16 / 32 周，长按任意格子查看当天日期与所刷题数"),
            NoteItem(NoteItem.Kind.NEW, "名词解释独立题型：解析时把「解释××」这类纯概念题与简答题分开，筛选、编辑、统计各自独立"),
            NoteItem(NoteItem.Kind.NEW, "生成范围新增「错误范围」：已有答案但缺解析的题单独成组，可批量补齐"),
            NoteItem(NoteItem.Kind.NEW, "「仅生成答案和极简解析」：解析压到 30 字以内，费用约为标准模式的一半"),
            NoteItem(NoteItem.Kind.NEW, "生成范围可按章节排序筛选，大题库只重跑某几章"),
            NoteItem(NoteItem.Kind.IMPROVE, "生成缺失统计改为「缺解析」口径，不再与缺答案混在一起"),
            NoteItem(NoteItem.Kind.IMPROVE, "导入 OCR 过程在应用内也显示进度条与已解析题数，不必只盯通知栏"),
            NoteItem(NoteItem.Kind.IMPROVE, "底栏按住横滑：改为滑到哪一格就切到哪一页，胶囊非线性弹簧吸附，跨多格不再卡顿"),
            NoteItem(NoteItem.Kind.FIX, "深度解题拿不到解析内容的问题"),
            NoteItem(NoteItem.Kind.FIX, "缓存命中率恒显示 0% 的统计问题"),
            NoteItem(NoteItem.Kind.FIX, "问 AI 输入框被输入法弹起的空白遮挡、发送按钮丢失"),
            NoteItem(NoteItem.Kind.FIX, "全库搜索搜不到结果"),
            NoteItem(NoteItem.Kind.FIX, "AI 生成完成后解析覆盖率统计不全")
        )
    ),
    ReleaseNote(
        version = "1.0.4",
        date = "2026-10-29",
        current = false,
        items = listOf(
            NoteItem(NoteItem.Kind.NEW, "问 AI 追问：深度解题完成后自动弹出对话输入框，可以接着问「为什么不选 C」「这题考的什么」这类追问，模型带着整道题和之前的对话回答"),
            NoteItem(NoteItem.Kind.NEW, "做题页常驻「问 AI」按钮：顶栏与解析区各有一个入口，不必先深度解题也能直接提问"),
            NoteItem(NoteItem.Kind.IMPROVE, "追问默认走主部模型，与深度解题同一套配置；没有配置模型时会明确提示去哪添加"),
            NoteItem(NoteItem.Kind.FIX, "追问途中切题不会再让回答串到新题目上"),
            NoteItem(NoteItem.Kind.FIX, "深度解题后题目解析不刷新的问题")
        )
    ),
    ReleaseNote(
        version = "1.0.3",
        date = "2026-10-29",
        current = false,
        items = listOf(
            NoteItem(NoteItem.Kind.NEW, "AI 深度解题：答完后一键让模型重做本题，给出完整推理链并覆盖保存，题干旁标注「已深度解析」"),
            NoteItem(NoteItem.Kind.NEW, "左右滑动切题：手指在题面上左右划即可上一题/下一题，切到做过的题自动还原当时的作答状态"),
            NoteItem(NoteItem.Kind.NEW, "回到上次进度：退出后再进来，做题范围页会置顶显示「上次进度」卡片，带时间戳与所在章节，多条记录可自选；忽略后不再打扰"),
            NoteItem(NoteItem.Kind.NEW, "公式渲染：题干与解析里的 LaTeX（分数、上下标、根号、求和积分等）改为真正的数学排版，不再显示反斜杠源码"),
            NoteItem(NoteItem.Kind.NEW, "生成进度自愈：若后台任务被系统回收，页面会识别并给出「修正进度」按钮，可按章节范围重新生成，不再永远卡在同一格"),
            NoteItem(NoteItem.Kind.NEW, "震动反馈独立开关：与提示音拆开，可各自开关"),
            NoteItem(NoteItem.Kind.IMPROVE, "顶栏统一为圆角矩形实体纸卡（去掉毛玻璃与副标题），字号加大、高度略增，设置页与其他页面完全对齐"),
            NoteItem(NoteItem.Kind.IMPROVE, "底部 Dock 重写：修掉切换页签时的动画掉帧；浅色模式补上高光描边；长按可拖动横滑切换，每跨一格短促震动"),
            NoteItem(NoteItem.Kind.IMPROVE, "所有页面标题改用更粗的衬线字重，像书页扉页"),
            NoteItem(NoteItem.Kind.IMPROVE, "做题页正确选项改为柔和的暗绿（原橄榄色偏灰），答错用赤陶红，一眼可辨"),
            NoteItem(NoteItem.Kind.IMPROVE, "参考答案优先：题库缺答案或选项不清时以 AI 参考答案为准，并标注「与参考答案一致」；两答案不一致时双栏对照"),
            NoteItem(NoteItem.Kind.IMPROVE, "解题提示词宽限到 80 字，解析更详尽，同时继续要求 LaTeX 公式"),
            NoteItem(NoteItem.Kind.FIX, "修复部分页面底部内容被系统手势条遮挡"),
            NoteItem(NoteItem.Kind.FIX, "修复设置页开关偶发点击无响应")
        )
    ),
    ReleaseNote(
        version = "1.0.2",
        date = "2026-10-28",
        items = listOf(
            NoteItem(NoteItem.Kind.NEW, "设置页重构为分组列表：学习、外观、数据、模型、提示词、关于，一屏可扫完"),
            NoteItem(NoteItem.Kind.NEW, "本地学习数据管理：学习记录导出为 JSON、清空收藏夹、重置刷题进度，均二次确认"),
            NoteItem(NoteItem.Kind.NEW, "做题音效开关（答对/答错不同音色，可静音）"),
            NoteItem(NoteItem.Kind.NEW, "暗黑护眼模式：橄榄柔光夜读配色，独立于系统深色设置，可手动切换"),
            NoteItem(NoteItem.Kind.NEW, "「关于」补齐作者 @Natsume、反馈邮箱、项目地址（可点击跳转）与开源声明"),
            NoteItem(NoteItem.Kind.IMPROVE, "安卓状态栏/水滴屏安全边距全页面统一，内容不再顶到摄像头上"),
            NoteItem(NoteItem.Kind.IMPROVE, "做题界面紧凑化：题干、选项、控制条尽量一屏装下"),
            NoteItem(NoteItem.Kind.IMPROVE, "小屏（<380dp）按钮组弹性折行，杜绝横向滚动与文字竖排挤压"),
            NoteItem(NoteItem.Kind.FIX, "修复窄屏下部分按钮被屏幕右缘裁切")
        )
    ),
    ReleaseNote(
        version = "1.0.1",
        date = "2026-10-27",
        items = listOf(
            NoteItem(NoteItem.Kind.NEW, "全新视觉系统：Anthropic 暖纸美学 + 苹果液态玻璃，羊皮纸底色、赤陶红主色、象牙白浮层"),
            NoteItem(NoteItem.Kind.NEW, "底部 iOS 悬浮 Dock 导航（毛玻璃胶囊 + 手势条避让），一级导航全部下移"),
            NoteItem(NoteItem.Kind.IMPROVE, "全站卡片、弹窗、导航栏改用毛玻璃 + 高光描边 + 内发光倒角"),
            NoteItem(NoteItem.Kind.IMPROVE, "衬线标题 + 无衬线正文 + 等宽数据的排版体系落地"),
            NoteItem(NoteItem.Kind.IMPROVE, "题库详情、导入、生成、编辑、搜索、测试报告等页面逐一视觉对齐"),
            NoteItem(NoteItem.Kind.FIX, "修复生成页在进度中断后无法重新开始")
        )
    ),
    ReleaseNote(
        version = "1.0.0",
        date = "2026-10-24",
        items = listOf(
            NoteItem(NoteItem.Kind.NEW, "多源导入：docx / 文字 PDF / 扫描 PDF / 拍照 / 粘贴文本，双 OCR 引擎（ML Kit 中文 + RapidOCR PP-OCRv3），双栏试卷阅读顺序自动重排"),
            NoteItem(NoteItem.Kind.NEW, "AI 结构化解析：题目、选项、答案、章节、页码、A1A2A3B 医学题型分组，后台运行断点续传"),
            NoteItem(NoteItem.Kind.NEW, "四种刷题模式 + 测试模式（组卷、答题卡、交卷报告）"),
            NoteItem(NoteItem.Kind.NEW, "三省六部多模型交叉验证：置信度 = 0.6×主部自评 + 0.4×一致率，分歧可展开"),
            NoteItem(NoteItem.Kind.NEW, "费用透明：批量生成 + 前缀缓存友好提示词，token 用量与命中率实时显示"),
            NoteItem(NoteItem.Kind.NEW, "学习工具：错题本、斩题墙、收藏、16 周热力图、每题用时、全库搜索"),
            NoteItem(NoteItem.Kind.NEW, "题库导出为通用 JSON（可选含/不含 AI 内容），完整往返导入"),
            NoteItem(NoteItem.Kind.IMPROVE, "全部原生库按 16KB 页对齐，兼容新设备"),
            NoteItem(NoteItem.Kind.IMPROVE, "ABI 分包，按设备架构安装对应 APK，体积更小")
        )
    )
)
