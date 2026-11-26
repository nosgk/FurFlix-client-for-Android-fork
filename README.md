# FurFlix — FurAffinity 安卓客户端（社区分支）

<p align="center">
  <img src="screenshots/icon.png" width="140" style="border-radius: 22%;" alt="FurFlix">
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white" alt="Android">
  <img src="https://img.shields.io/badge/Kotlin-2.4.20-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin">
  <img src="https://img.shields.io/badge/Compose-Material_3-4285F4?logo=jetpackcompose&logoColor=white" alt="Compose">
  <img src="https://img.shields.io/badge/AGP-9.4.1-3DDC84?logo=gradle&logoColor=white" alt="AGP">
</p>

非官方 FurAffinity 安卓客户端 —— 快速、现代、完全基于 Jetpack Compose 构建。本仓库是上游 [FurrychX/FurFlix-client-for-Android](https://github.com/FurrychX/FurFlix-client-for-Android) 的社区分支（fork），聚焦四条主线：**现代技术栈升级、更深的 FA 平台集成、精细的浏览体验打磨、简体中文本地化**。

> 本项目与 FurAffinity 及 IMVU Inc. 无任何隶属关系。

---

## 界面预览

<p align="center">

<table align="center">
<tr>
  <td align="center" width="200"><b>浏览</b><br><img src="screenshots/browse.png" width="180"></td>
  <td align="center" width="200"><b>用户主页</b><br><img src="screenshots/userprofile.png" width="180"></td>
  <td align="center" width="200"><b>标签搜索</b><br><img src="screenshots/tagsearch.png" width="180"></td>
</tr>
</table>

</p>

---

## 功能总览

### 📱 信息流

作品瀑布流无限滚动，网格 / 列表双视图随意切换。登录后可查看关注画师的作品更新流（Submissions 最新动态）。下拉刷新带橡皮筋回弹手感，滚动位置跨会话记忆，断网时缓存秒开并明确标注"来自缓存"。

### 🔍 搜索

全文与标签双路搜索，标签输入自动补全。筛选维度覆盖：分级（Rating）、类型（Type）、分类（Category）、物种（Species）、性别（Gender）、排序（多种预设合并 FA 的 order-by × order-direction）、上传日期（含自定义区间）。搜索状态与可分享的 FA 搜索 URL **精准双向同步**——站内改筛选，URL 跟着变；粘贴 FA 搜索链接，筛选自动还原。高级筛选使用 FA 原生 Lucene 语法词表，`!tag` 排除语义与站点一致。

### 🖼️ 作品详情

完整作品卡片：主图、画师、统计（浏览 / 评论 / 收藏）、标签、描述、评论区。左右滑动即可在相邻作品间切换，双指缩放与平移查看原图。内置文档查看器（txt/docx/odt/rtf/PDF）、Flash（Ruffle 模拟）、GIF 逐帧控制、音频播放器（波形可视化 + 播放列表）。详情主图解析优先读取 FA 新版页面的 `data-fullview-src` 官方原图属性，加载过程带字节级进度环与网速显示。

### 👤 主页与关注

画师主页聚合：主画廊、Scraps、收藏夹、树状文件夹（实测 FA 两级封顶结构完整适配）、日志（Journals）。一键收藏、一键关注。还可浏览**其他用户的收藏夹合集**并保存为本地条目。

### ⬇️ 下载

作品原图带元数据存入专属下载区，展示文件与原始文件两种取法可选。已下载作品登记入本地索引——详情页优先读本地文件，零流量回看。音频、视频、文档、Flash 全类型下载分流支持。

### 🔒 内容过滤与安全

屏蔽词静默过滤标题、NSFW 一键开关（SFW 模式下成人内容直接消失）。**Cloudflare 挑战在应用内自动处理**：后台无 UI WebView 静默验证（多轮判据复查 + 刷新补刀），绝大多数情况用户全程无感；验证期间顶部小横幅实时展示进度，并提供"人工过验证"一键升级入口；CF 限流封禁页（人工无法通过的 1015/1020）如实报错而非弹出无意义的验证框。全链路统一运行时真实 WebView UA，`cf_clearance` 按 UA 绑定校验。

### 🌐 在线翻译

站点抓取内容（作品描述、评论、日志、标签）支持机翻，翻译引擎可独立配置（与全局设置分离），文档查看器内也可整篇翻译。

### 🎨 个性化

多套配色主题（默认 / 樱花 / 薄荷 / 金色 / 霓虹星河 / 夏日晴空 / 彩虹 / 深色 / Netflix 风启动图标）、毛玻璃拟态 UI（Haze 模糊）、四档界面语言（English / Русский / Українська / 简体中文）、字体缩放、缩略图清晰度档位、图像重采样插值与高保真解码开关、详情页画质档位（自动 / 限分辨率 / 原图）。

---

## 技术栈

| 层 | 选型 |
| --- | --- |
| 语言 | Kotlin 2.4.20（AGP 9 内置 Kotlin，KGP 经 `buildscript` 钉版） |
| UI | Jetpack Compose + Material 3，BOM `2026.09.00` |
| 架构 | 无框架；Repository + ViewModel，单例访问器 |
| 网络 | OkHttp 5.4.0 + Jsoup 1.22.2（HTML 解析） |
| 图片 | Coil 3.6.3（compose / gif / network-okhttp） |
| 持久化 | DataStore Preferences + Room 2.8.5 |
| 异步 | Kotlin Coroutines 1.10.2 + Flow |
| SDK | minSdk 26 / targetSdk 36 / compileSdk 37 |
| 模块 | 单模块 `:app` |

### 架构要点

- **CF 验证体系**：`classifyCloudflare` 纯函数三分判决（挑战 / 封禁 / 无关），`CloudflareGate` 相位机（静默 → 交互式）+ `CloudflareSilentVerifier` 后台 WebView + 全局对话框，语义由 `CloudflareChallengeTest` 单测锁定。
- **抓取拟真**：请求头带 Fetch Metadata / Client Hints 全套（`FurHeaders`），UA 全链路单一来源（`UserAgent`），cookie 经 `CookieMerger` 按"运行时 CF 值权威"策略合并。
- **图片管线**：有界进度注册表（`ImageLoadProgress`，96 上限淘汰 + 120ms 节流）、动态缩略图档位协商（`DynamicThumbnail`）、失败退避重试（`RetryInterceptor`）、前后台流量闸门（`AppLifecycleTracker`）。
- **搜索 ↔ URL 契约**：`FaLinks` 纯 Kotlin 解析 + `SearchUrlContractTest` 锁定四方镜像（站内状态 / URL / 预设 / 筛选面板）。

---

## 构建与验证

**本项目禁止本地构建。** 所有验证一律走 GitHub Actions（`.github/workflows/build.yml`，仅 `workflow_dispatch` 手动触发，推送不自动构建）：

- `./gradlew :app:lintDebug` — lint（含 i18n 翻译审计）
- `./gradlew :app:testDebugUnitTest` — JVM 单元测试
- `./gradlew :app:assembleRelease -Pabi=arm64-v8a` — arm64-v8a 签名 release APK
- `build_type: debug` 可产出全 ABI debug 包

签名密钥只存在于 CI secrets（`KEYSTORE_BASE64` 等四件套），本地无 keystore、无构建链，属有意设计。R8 混淆映射（mapping.txt）随每次构建归档，崩溃堆栈可用其还原。

---

## 贡献指南

动手前先读：

- [`AGENTS.md`](AGENTS.md) — 仓库协作规范（i18n、提交风格、禁止本地构建）
- [`ISSUES.md`](ISSUES.md) — 实时维护的结构化问题清单

提交信息遵循 [Conventional Commits](https://www.conventionalcommits.org/)：`feat:` / `fix:` / `refactor:` / `docs:` / `build:` / `test:` / `chore:`。本地化改动与触碰上游源文件的改动分属独立 commit，便于 rebase 整块重放。

### i18n 简则

1. 新增用户可见文案：先在 `app/src/main/res/values/strings.xml` 就近注释组加英文键，同步在 `values-zh-rCN/strings.xml` 镜像位置（相同注释组、相同顺序）补中文。
2. 硬编码的用户可见文案是 bug。组合内用 `stringResource(R.string.x)`，非组合上下文用 `context.getString(...)`。
3. 缺键回落英文是设计而非错误：zh 允许暂时落后，按 `MissingTranslation` / `ExtraTranslation` 报告对账补齐。
4. 站点抓取的内容（FA 标签、注册日期等）**不进入**字符串资源体系——其翻译由应用内在线翻译功能承担。
5. 永远不要往 `MainActivity` 的 `android:configChanges` 里加 `locale`——那会静默打断应用内语言切换。

---

## 已知问题

见 [`ISSUES.md`](ISSUES.md)——按架构、复杂度、重复、测试、安全、性能、i18n、CI 分类的优先级清单。

---

## 许可与声明

- 第三方客户端，请在 FurAffinity 服务条款允许的范围内自行斟酌使用。
- 本仓库为社区分支，与上游原作者的捐赠渠道、社交账号一律无关（相关内容已移除）。
- 与 FurAffinity / IMVU Inc. 无任何隶属关系。
