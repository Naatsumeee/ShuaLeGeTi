# 刷了个题 ShuaGeLeTi

> ## 📖 第一次用？从这里开始
>
> 先看 **[快速上手.md](快速上手.md)** —— 从申请 DeepSeek API Key、导入题库，到刷题、错题重刷、换机迁移，一份文档走完全流程，含截图级的界面路径说明与常见问题。
>
> 下载正式版请前往 [Releases](https://github.com/Naatsumeee/ShuaLeGeTi/releases)，选择最新版本的 arm64-v8a 安装包。

[![Release](https://img.shields.io/github/v/release/Naatsumeee/ShuaLeGeTi)](https://github.com/Naatsumeee/ShuaLeGeTi/releases)
[![License: MIT](https://img.shields.io/badge/License-MIT-brightgreen.svg)](LICENSE)
[![Platform](https://img.shields.io/badge/platform-Android%208.0%2B-3DDC84.svg)](https://github.com/Naatsumeee/ShuaLeGeTi/releases)

一款**离线优先**的 Android 刷题应用：导入自己的题库（docx / PDF / Markdown / 扫描件 / 照片），OCR 识别并 AI 结构化，配合四种刷题模式、测试模式与多模型交叉验证，把任何习题册变成你的私人题库。

不配置模型也可以离线识别、解析和刷题。使用 AI 功能时，应用会把完成任务所需的内容发送给你配置的模型服务，可能产生费用。

## v1.10.0 使用指南

- **第一次导入扫描件**，保持默认精准档即可。想逐页检查原文或让 AI 提前处理长卷，请展开「高级选项」。[查看操作步骤](快速上手.md#扫描题库怎么选)
- **第一次刷大题库**，可在题库详情开启「首次答对自动斩题」。发现乱码题，可直接在刷题页编辑或删除。[了解斩题与删题的区别](快速上手.md#斩题和删题有什么区别)
- **查题和看笔记**，首页上方可直接搜索，知识库默认显示在底部导航。关闭设置中的「底部导航显示知识库」后，入口回到首页顶栏。

## ☕ 支持作者

「刷了个题」由个人开发者利用业余时间独立开发与维护，开源免费、无广告无内购，没有任何盈利方式；AI 相关功能同样由用户自行配置 API Key 驱动，作者不从中获取任何分成。如果这个小工具切实帮到了你的日常刷题或复习备考，欢迎扫码支持一下——你的捐赠能更好地鼓励并支撑本项目持续维护和迭代下去，谢谢你的认可！

<p align="center">
  <img src="docs/assets/sponsor-wechat.png" alt="微信赞赏码" width="220" />
  &nbsp;&nbsp;&nbsp;&nbsp;
  <img src="docs/assets/sponsor-alipay.jpg" alt="支付宝赞赏码" width="220" />
</p>

## ✨ 功能特性

### 题库导入
- **多源导入**：docx / **doc** / **pptx** / **xlsx / csv** / 文字型 PDF / 扫描型 PDF / 拍照 / 粘贴文本 / **Markdown 题库** / 标准题库 `.json` 与图文题库包 **`.qbk`**；支持**多文件批量串行队列导入**、**>120 页纯图扫描 PDF 自动切分**（<200 页对半切分，≥200 页每份 ≤80 页）与**AI 解析时尝试去重**
- **带图片题目全链路**：导入页可选「同时提取配图」（Word 原图抽取 / PDF 版面裁切与图注合并），题干支持多图点击放大与双指缩放画廊，编辑题目支持跨题移动/复用图片
- **让 AI 帮你整理题库**：复制内置格式化提示词给任意 AI，让它直接产出可一键导入的 `.json` 或 `.qbk`（含自动抽图与打包指引）
- **离线文字识别**可选 RapidOCR（PP-OCRv5）和 ML Kit。RapidOCR 默认精准，另有快速与均衡两档。识别精度与并发分开设置，智能模式会按内存和温度调节并发，也可手选 1～4 路
- **按需复核**默认关闭。开启后可查看识别质量报告、对照原图改字、局部重读或批量比较重识别结果，重新打开时可恢复本机校对草稿
- **扫描与版面分析**结合拍照质量提示、倾斜校正和 PP-DocLayout-S 版面分析，减少页眉页脚干扰，重点核对数字、单位、否定词和公式符号
- **混合排版**按区域处理通栏标题、双栏正文和横排选项，分段时尽量保留跨页的共用题干与选项
- **AI 结构化解析**：题目、选项、答案、章节、页码、题型全部分类；支持医学 **A1/A2/A3/B 型题**分组（共用题干、共用选项自动聚合）；章末集中答案表按题号回填；OCR 错字按"只修不改"原则纠正
- **判断题自动成型**：原文没给「正确 / 错误」两个选项也会自动补齐，答案写成「对 / 错 / √ / × / T / F」都能识别，不会因为缺选项就答不了
- **文末答案**按章节、题型和题号匹配横排、竖排及紧凑答案表。发现错列或编号冲突时隔离可疑部分，缺少可靠依据的题目可能留空，请对照原卷检查
- **轻量、便宜、可控**：导入解析默认关闭思考模式，尽量按完整题目分段。模型服务是否支持前缀缓存及具体费用以服务商为准
- **边识别边解析**可让 AI 提前处理已稳定的分段。遇到严重异常时可暂停提前发送。已发送的请求可能计费，取消导入也无法撤回
- **后台恢复**按连续页保存 OCR 进度，按原顺序合并 AI 结果。恢复时复用匹配的已完成分段，结果未知的请求需确认后补发，可能再次收费

### 刷题模式
| 模式 | 说明 |
|---|---|
| 标准做题 | 作答即判分（字母+选项内容双通道），展示答案解析，手动下一题 |
| 速刷模式 | 作答后展示答案，2 秒自动下一题（1–10 秒可调，可暂停） |
| 背题模式 | 默认显示答案与解析 |
| 随机巩固 | 乱序抽题不重复，进度自动记忆，可手动重置 |
| 测试模式 | 选范围组卷整卷作答（支持底部勾选「按顺序测试」不打乱题序），答题卡跳题计时，交卷出报告（得分/用时/分章节正确率/错题清单） |

### 学习工具
- **多维筛选**：章节 / 题型 / A1A2A3B / 未做 · 错题 · 收藏 · 未斩 · 已斩（切换筛选自动重置对应进度）
- **连续卡片切题**：左右滑动时当前题卡跟手平移、两侧露出相邻题卡边缘，滑一小段即可翻页；手指滑动中按住片刻再松手也能翻页。上一题 / 下一题按钮走同一套动画
- **单题详情页**：测试报告或错题本里点任意题目，都能进完整页面看题干、共用材料、选项（对错标色）、参考答案与解析，解析默认展开
- **斩题**可手动操作，也可按题库开启「首次答对自动斩题」，默认关闭。首次已判分作答须在标准、速刷或随机模式由系统判对。可从斩题墙恢复
- **刷题时删题**在「编辑题目」中选择「删除此题」，二次确认后从原题库永久删除，并清除该题的笔记、对话和作答等记录
- **错题本**：按题库分组，**全部 / 错题 / 已掌握 / 重点** 分组管理；顶栏菜单支持配置「掌握阈值」（连续答对 1–5 遍进入已掌握，卡片显示连对进度）；每题右上角菜单可收藏、斩题、标记重点、从错题本删除；标记为重点的题能单独拿出来复刷
- **题库组与拆分**：支持把多本相关题库归入「题库组」统一刷题；组内子题库以独立卡片陈列，支持长按拖拽调序及右侧菜单（编辑名称、移出题库组、继续添加题目、删除题库）
- **选项乱序与笔记专栏（v1.9.0 新增）**：题库详情支持按题库、按模式开启「选项乱序设置」（纯展示映射不改库）；新增「笔记与知识库」专栏集中按章查阅编辑本题库笔记（带右侧快速导航条）并收口「提炼为知识库」入口
- **番茄钟专注模式与本地合成音效（v1.9.0 升级）**：首页顶栏与刷题页常驻轻量番茄钟条一键直达，权限就绪后自动隐藏引导条目；支持全局圆形悬浮球、通知栏与 Android 16/17 实况岛倒计时、「增强模式」应用白名单（含系统桌面与桌面跳板拉回）、专注完成大号休息倒计时卡片；内置 5 套零依赖纯本地合成音效风格（做题与番茄钟自由混搭、音量调节与试听）
- **外观与主题自定义工作台（v1.8.0 新增）**：内置 8 套日/夜双色预设（新增「樱雪透粉」「奶芙布丁」），二级「外观与主题」页面支持 Hex 配色、材质、圆角描边、自定义 `.ttf`/`.otf` 字体、背景壁纸、Token JSON 源码编辑、`.shuatheme` 导出导入与 `.shua` 迁移
- **KaTeX 原生公式字体与连对火花保护卡（v1.9.0 升级）**：内置 6 款 KaTeX 核心字体并升级 8 类矢量重音渲染；连对 3 题触发小奖励、每逢 5 题触发大奖励并获得 1 张可叠加火花保护卡（答错自动消耗保住连对），进度条火苗与提示随 10/20/30 连对递进演化
- **统计**：顶部常驻今日/累计刷题数与刷题时长（分钟）、8/16/32 周热力图（长按磁吸连续预览）及每日数据与「查看当日错题」一键重刷（总览数据保留归档题库历史，仅底部单库列表与错题本隐藏已归档题库）
- **全库搜索**：跨题库搜题干 / 选项 / 解析
- **章节划分编辑器**：按原文页码或题号范围批量分章，多选支持批量移动与批量删除题目，逐题编辑题干/选项/答案/解析/题型

### AI 能力（自带 API Key）
- 兼容所有 **OpenAI 兼容接口**：DeepSeek / GLM / Kimi / Qwen / OpenAI / Ollama 等，多模型管理 + 连通性测试
- **一键生成答案与解析**：批量 12 题/请求 × 3 批并发，每题标注置信度
- **逐字流式输出**：深度解题与「问 AI」边生成边显示，推理过程与正文都可见，不用对着转圈干等
- **三省六部模式**：多模型交叉验证——主部高权重（置信度 = 0.6×主部自评 + 0.4×各部一致率），分歧模型答案可展开查看；AI 与题库原答案冲突时**双答案对照展示**
- **费用与用量**生成页显示 token 用量和缓存命中率。已完成的题目可跳过，服务商实际收费以账单为准。
- **思考强度可调**：深度解题 / 补全解析可选 `Off / Low / High / Max`（默认 Low，越高越会推演但也越慢越贵）；**导入解析固定关闭思考**——结构化抽取用不上推理，开着只会把输出预算烧光
- **用量情况**：设置页可查近 7 天 / 30 天的消费，两个独立算法并列对照——「实际消费」按余额下降量累计（能对上官方账单），「本地估算」按记录到的 token 与峰谷单价算，并拆出缓存命中 / 未命中 / 输出
- **账户余额（仅 DeepSeek 官方端点）**：设置页可随时查询剩余余额
- **系统提示词可自定义**：设置页直接在默认提示词基础上修改

> 说明：早期版本曾提供「实扣」——用任务前后两次余额之差当作本轮花费。该功能已移除，
> 因为 DeepSeek 计费有几分钟延迟，任务刚结束时两次读数几乎总相等，差值恒为 0。
> 想看实际消费请用「用量情况」的多天累计。

### 知识库与 AI 定制出题（v1.5.0 新增）
- **独立知识库与多风格提炼**：从已有题库或外部文档（docx / PDF / OCR / md / txt）多批次并发提炼树状知识点，支持 5 种内置风格多选组合与自定义模板、断点续传、树状层级文档排版、宽幅阅读/编辑弹窗及按关联度+层级排序的全文搜索
- **Obsidian 风格神经图谱**：力导向物理惯性拖动与跟手双指缩放，支持视口裁剪与缩放分级渲染、标签自动避让与小标题加粗、点击聚焦关联边并按掌握度动态着色
- **AI 定制出题与掌握度报告**：支持文本框自定义 **1–200 题**、按知识点子树或上传文档分批并发出题、**自定义出题风格（最高优先级）** 并实时预览；生成结果自动按「题库 → AI出题 → 知识库名 → 批次」两级文件夹管理，直接复用正常刷题 UI 与切题动效，作答自动回写节点掌握度并生成薄弱点报告，支持置顶/改名/删除与「移动到主页 / 不显示在主页（二次确认）」
- **多场景 PDF 导出**：错题本、知识库大纲、AI 出题与普通题库均支持导出 A4 PDF，完整渲染 Markdown 表格线框、行内/行间 LaTeX 公式与中文避头标点，内置删减字库缺字回退保护

### 数据与隐私
- **首次使用或从旧版升级**时，请阅读《用户协议》和《隐私政策》，自行确认年满 14 周岁并同意用户协议后进入。旧用户也可只导出原有学习数据。协议确认记录仅保存在本机，不随 `.shua` 迁移。
- **使用体验改进计划**自愿参与，参与和统计信息出境需分别勾选，默认均不勾选。拒绝不影响正常使用。在「设置 → 关于 → 隐私与使用统计」可查看同步状态、分别关闭功能和 OCR 统计或撤回并请求删除。测试授权不自动转为公开版授权。
- 在「设置 → 关于 → 隐私与使用统计」可离线查看协议、确认记录和《个人信息出境说明》。原测试版已拒绝的选择会保留，旧版参与记录不自动转为新授权。撤回时会停止统计、清空待发数据，并为有关联记录的安装请求删除历史明细。离线时会保留请求，联网后重试。
- 题库、进度、错题、收藏和知识库存储在本机。OCR 在本机完成。使用 AI 时，相关内容和认证信息将发送给你配置的服务，请确认服务地址可信。
- 学习数据支持 `.shua` 一键导出与导入全量恢复：整合题库、配图、题库组、知识库与图谱、笔记、问 AI 历史、学习记录与刷题时长，`manifest.json` 带应用/数据库版本、时间戳和题库 SHA256 校验
- 标准题库 `.json` / `.qbk` 导出（无配图导 `.json`，含配图自动打包 `.qbk`，可勾选是否包含 AI 生成内容），导出→导入完整往返不丢字段
- 数据库平滑迁移（**v1 → v26**），升级不丢数据；章节名的历史脏数据在升级时**就地清洗**，不用重导题库
- 首页题库菜单支持「继续添加题目」，新导入内容按顺序追加到已有题库
- 每次启动静默检查 Gitee/jsDelivr/GitHub 多源静态更新清单；有新版本时才提示简要更新内容，可前往更新、备用下载或暂不更新

## 📥 下载安装

前往 [Releases](https://github.com/Naatsumeee/ShuaLeGeTi/releases) 下载最新 APK：

| 文件 | 架构 | 适用 |
|---|---|---|
| `Shualegeti-arm64-v8a-<版本>.apk` | arm64-v8a | 绝大多数主流手机（**当前只发这一种**） |

- 安装包命名规则为 `Shualegeti-<架构>-<版本号>.apk`
- 系统：Android 8.0（API 26）及以上；原生库全部按 **16KB 页对齐**构建，兼容新设备
- AI 功能需在「设置」配置任意 OpenAI 兼容模型；不配置也可正常离线刷题
- 从 **v1.1.0 起使用正式签名**。此前所有版本都是调试签名，两者证书不同，
  **升级到 v1.1.0 必须先卸载旧版**（会清空应用数据，请先在旧版导出题库/学习记录）；
  v1.1.0 之后签名固定，后续可正常覆盖升级
- 需要在模拟器或旧 32 位设备上运行时，自行构建并指定 ABI：
  `./gradlew assembleRelease -PabiOverride=arm64-v8a,x86_64`

## 🚀 快速上手

> 图文版逐步说明（含配模型、导入、刷题、常见问题）见 **[快速上手.md](快速上手.md)**。

1. 需要 AI 时，安装后进入「设置 → 大模型配置」，填入 Base URL / API Key / 模型名（如 DeepSeek 官方：`https://api.deepseek.com` + `deepseek-flash`），点「测试」确认连通
2. 在首页导入文件或拍照。按需展开「高级选项」，选择 AI 或离线解析。默认不在 OCR 完成后停留在复核页。
3. 回到预览页确认解析结果（可核对章节 / A1A2A3B 标签 / 页码），点「确认导入」
4. 题库详情页可「AI 生成答案」补全缺失答案与解析；随后选择任意模式开始刷题
5. 建议用「编辑题目 / 章节划分」按页码把题库分成章节，配合筛选按章复习

## 🧰 技术栈

Kotlin · Jetpack Compose (Material 3) · Room · DataStore · WorkManager · OkHttp · [ML Kit Text Recognition](https://developers.google.com/ml-kit/vision/text-recognition/v2) · [RapidOCR / PP-OCRv5 (ONNX Runtime)](https://github.com/RapidAI/RapidOcrAndroidOnnx) · [PDFBox-Android](https://github.com/tomroush/pdfbox-android) · PdfRenderer

## 📁 项目结构

```
app/src/main/java/com/examhelper/shua/
├── data/
│   ├── db/          # Room：实体、DAO、迁移（v1→v26）
│   ├── knowledge/   # 知识库并发提炼、风格多选、力导向图谱引擎、AI 定制出题 Worker
│   ├── pdf/         # A4 PDF 排版引擎（字形兜底、Markdown 表格、行内/行间 LaTeX）
│   ├── ocr/         # 双 OCR 引擎 + 版面分析 + 双栏阅读顺序重排
│   ├── ingest/      # docx/PDF/图片/Markdown 统一提取（页码标记贯穿、逐页落盘）
│   ├── parse/       # AI 结构化解析（分块防断裂）/ 答案表绑定 / 离线正则 / 选项规范化
│   ├── generate/    # 批量答案生成、三省六部聚合、峰谷计价、后台 Worker
│   ├── importjob/   # 导入流水线 Worker（断点续传）
│   ├── llm/         # OpenAI 兼容客户端（含 SSE 流式）、集中式系统提示词、用量统计
│   ├── repo/        # BankRepository / StudyRepository（判分逻辑）
│   ├── storage/     # 本地文件存储唯一入口（缓存分区与清理）
│   └── settings/    # DataStore 设置
├── ui/              # Compose 页面
│   ├── bank/ study/ exam/ editor/ generate/ import_/ search/
│   ├── knowledge/   # 知识库树状大纲、阅读器与 Obsidian 风格神经图谱
│   ├── practice/    # AI 定制出题配置、实时预览与知识点掌握数据报告
│   ├── question/    # 单题详情页（测试报告与错题本共用）
│   ├── stats/ wrongbook/ settings/ sound/
│   └── theme/       # 暖纸主题、液态玻璃组件、自研 LaTeX 与 Markdown 渲染
rapidocr-src/OcrLibrary/  # 内置的 RapidOCR 原生模块（NDK r27, 16KB 对齐）
app/src/main/assets/      # 内置 ONNX 模型（PP-OCRv5 / PP-DocLayout-S）
AGENTS.md           # 项目完整记忆（供任何模型/Agent 接手开发）
```

## 🔨 开发构建

```bash
git clone https://github.com/Naatsumeee/ShuaLeGeTi.git
cd ShuaLeGeTi
./gradlew assembleDebug          # 需 JDK 17 与 Android SDK（compileSdk 35）
./gradlew testDebugUnitTest      # 单元测试（563 项）
./gradlew assembleRelease        # 出正式包 → Shualegeti-arm64-v8a-<版本>.apk
```

### 正式签名

发布用的 keystore **不入库**。要在本地出正式签名包，在仓库根目录放 `keystore.properties`：

```properties
storeFile=release.jks
storePassword=<你的密码>
keyAlias=<你的别名>
keyPassword=<你的密码>
```

没有这个文件时，`assembleRelease` 会**优雅回退到 debug 签名**（包能出，但不能覆盖已装的正版），
所以克隆下来直接构建不会失败。

### 原生依赖准备（克隆后必做）

仓库不入库体积庞大的第三方原生依赖，构建 `rapidocr-src/OcrLibrary` 前需手动放置两份：

| 目录 | 来源 | 说明 |
|---|---|---|
| `rapidocr-src/OcrLibrary/src/sdk/` | [opencv-mobile 3.4.15](https://github.com/nolange/opencv-mobile/releases) | 解压后保证 `src/sdk/native/jni/OpenCVConfig.cmake` 存在，约 43MB |
| `rapidocr-src/OcrLibrary/src/main/onnxruntime-shared/` | [onnxruntime-android 1.20.0](https://github.com/microsoft/onnxruntime/releases) | 头文件 + `OnnxRuntimeConfig.cmake` 包装层，约 1.6MB |

两处缺任一项，CMake 会直接 `FATAL_ERROR: opencv Not Found!`，构建无法完成。

架构决策、环境细节、已知问题与路线图见 [AGENTS.md](AGENTS.md)。

## 🗺️ 路线图

- [x] Release 正式签名（v1.1.0 起）
- [ ] 应用商店分发
- [ ] ML Kit 16KB 对齐版本跟进
- [ ] 拍照搜题功能（AI API 驱动）
- [x] 题目配图支持（docx 内嵌图片 / PDF 版面裁切，v1.7.0 起）
- [ ] 超大题库分页加载优化

## 🙏 致谢与参考

- [RapidAI/RapidOcrAndroidOnnx](https://github.com/RapidAI/RapidOcrAndroidOnnx)（Apache-2.0）— RapidOCR 引擎
- [onnxruntime](https://github.com/microsoft/onnxruntime)（MIT）· [opencv-mobile](https://github.com/nolange/opencv-mobile)（Apache-2.0）· [PDFBox-Android](https://github.com/tomroush/pdfbox-android)（Apache-2.0）
- [qyn1126/LearnHelper](https://github.com/qyn1126/LearnHelper) · [ERRRC/kaogong-shuati](https://github.com/ERRRC/kaogong-shuati) · [nanguaguag/yibubang](https://github.com/nanguaguag/yibubang)（功能设计参考）
- [alchaincyf/huashu-design](https://github.com/alchaincyf/huashu-design)（editorial-reader 视觉风格参考）

## 📄 许可证

本项目基于 [MIT License](LICENSE) 开源。

内置第三方组件遵循各自许可证：RapidOcrAndroidOnnx / opencv-mobile / PDFBox（Apache-2.0）、onnxruntime（MIT）、ML Kit（Google 服务条款）。内置的 PP-OCRv5 模型与字典来自 PaddleOCR 生态（Apache-2.0）。
