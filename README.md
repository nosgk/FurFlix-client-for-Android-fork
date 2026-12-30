<div align="center">
  <br>
  <a href="https://nosgk.github.io/FurFlix-client-for-Android-fork/">
    <img src="screenshots/icon.png" width="112" height="112" alt="Furay for Android">
  </a>
  <h1>Furay for Android</h1>
  <p>
    <strong>为 FurAffinity 重塑的现代原生安卓客户端（社区增强分支）</strong><br>
    <sub>Jetpack Compose · iOS 26 液态玻璃 · Apple Books 级阅读器与本地书库 · 5 引擎在线双语翻译 · 零遥测</sub>
  </p>

  <p>
    <a href="https://github.com/nosgk/FurFlix-client-for-Android-fork/releases/latest">
      <img src="https://img.shields.io/github/v/release/nosgk/FurFlix-client-for-Android-fork?style=for-the-badge&color=0EA5E9&labelColor=0F172A&label=Release" alt="Latest Release">
    </a>
    <img src="https://img.shields.io/badge/Android-8.0%2B-10B981?style=for-the-badge&logo=android&logoColor=white&labelColor=0F172A" alt="Android 8.0+">
    <img src="https://img.shields.io/badge/Kotlin-2.5.0-38BDF8?style=for-the-badge&logo=kotlin&logoColor=white&labelColor=0F172A" alt="Kotlin 2.5.0">
    <img src="https://img.shields.io/badge/Compose-Material_3-2DD4BF?style=for-the-badge&logo=jetpackcompose&logoColor=white&labelColor=0F172A" alt="Jetpack Compose Material 3">
    <img src="https://img.shields.io/badge/Telemetry-Zero-22C55E?style=for-the-badge&labelColor=0F172A" alt="Zero Telemetry">
  </p>

  <p>
    <a href="https://nosgk.github.io/FurFlix-client-for-Android-fork/"><strong>🌐 官方网站</strong></a>
    &nbsp;&nbsp;·&nbsp;&nbsp;
    <a href="https://github.com/nosgk/FurFlix-client-for-Android-fork/releases/latest"><strong>⬇️ 下载最新 APK</strong></a>
    &nbsp;&nbsp;·&nbsp;&nbsp;
    <a href="https://nosgk.github.io/FurFlix-client-for-Android-fork/android.html"><strong>📖 安装指南</strong></a>
    &nbsp;&nbsp;·&nbsp;&nbsp;
    <a href="https://github.com/nosgk/FurFlix-client-for-Android-fork/releases"><strong>📝 发行说明</strong></a>
    &nbsp;&nbsp;·&nbsp;&nbsp;
    <a href="https://github.com/nosgk/FurFlix-client-for-Android-fork/issues"><strong>🐛 问题反馈</strong></a>
  </p>
</div>

<br>

<p align="center">
  <a href="https://nosgk.github.io/FurFlix-client-for-Android-fork/">
    <img src="screenshots/hero-banner.png" width="100%" alt="Furay for Android Hero Showcase — 瀑布流浏览、Apple Books 双语阅读器与 iOS 26 液态玻璃工作室">
  </a>
</p>

<br>

> **Furay（社区分支）** 基于上游 [FurrychX/FurFlix-client-for-Android](https://github.com/FurrychX/FurFlix-client-for-Android) 深度重构演进，完全以 **Kotlin 2.5 + Jetpack Compose (Material 3)** 原生构建。本分支围绕 **iOS 26 液态玻璃光学视觉、Apple Books 级文档阅读器与本地书库、统一高级筛选与端侧个性推荐、多引擎在线双语翻译、现代 HTTP/3 抓取栈与完整简体中文本地化** 持续打磨，最终产物保持约 **17 MB** 精简体积且**不含任何遥测追踪**。
>
> *本项目为第三方独立开源客户端，与 FurAffinity 及 IMVU Inc. 无任何隶属关系。*

---

## 界面实景

<div align="center">
  <table>
    <tr>
      <td align="center" width="33%">
        <img src="screenshots/browse.png" width="240" alt="瀑布流浏览与液态玻璃">
        <br><sub><b>瀑布流浏览 & 为你推荐</b><br>iOS 26 液态玻璃悬浮栏与统一高级筛选</sub>
      </td>
      <td align="center" width="33%">
        <img src="screenshots/detail.png" width="240" alt="作品详情、双语翻译与楼中楼">
        <br><sub><b>作品详情 & 楼中楼评论</b><br>标题 / 标签 / 评论双语对照与树形回复</sub>
      </td>
      <td align="center" width="33%">
        <img src="screenshots/reader.png" width="240" alt="Apple Books 风格文档阅读器">
        <br><sub><b>Apple Books 风格阅读器</b><br>6 套主题 · 霞鹜文楷 · 双语样式与本地书库</sub>
      </td>
    </tr>
    <tr>
      <td align="center" width="33%">
        <img src="screenshots/search.png" width="240" alt="高级搜索与 20 万离线标签补全">
        <br><sub><b>Lucene 高级搜索</b><br>20 万离线标签补全 · <code>!tag</code> 排除 · URL 同步</sub>
      </td>
      <td align="center" width="33%">
        <img src="screenshots/userprofile.png" width="240" alt="画师主页、封面横幅与文件夹">
        <br><sub><b>画师主页 & 树状文件夹</b><br>实景封面横幅 · 双语简介 · 两级文件夹浏览</sub>
      </td>
      <td align="center" width="33%">
        <img src="screenshots/liquidglass.png" width="240" alt="iOS 26 液态玻璃与 Monet 工作室">
        <br><sub><b>液态玻璃 & Monet 工作室</b><br>AGSL 光学折射调节 · Spec 2025 · 8 款图标</sub>
      </td>
    </tr>
  </table>
</div>

---

## 核心特性

<table>
  <tr>
    <td valign="top" width="50%">
      <h3>✨ iOS 26 液态玻璃与 Material 3 Expressive</h3>
      <ul>
        <li><strong>实时 AGSL 光学材质</strong>：Android 13+ 完整光学透镜折射、边缘镜面高光、棱镜 RGB 色散与触控形变流光，并提供交互式实时预览工作室（4 套背景场景 × 4 套光学预设）。</li>
        <li><strong>Monet 动态取色引擎</strong>：支持 Material 3 Spec 2021 / 2025 与 9 种调色板算法，可从系统壁纸、自定义壁纸或收藏作品自动提取主题种子。</li>
        <li><strong>背景壁纸与外观定制</strong>：支持系统壁纸透传（兼容静态与动态壁纸）、收藏作品导入、自定义图片与纯色背景，配合 8 款启动图标、5 档全局字体缩放与纯黑 OLED 模式。</li>
      </ul>
    </td>
    <td valign="top" width="50%">
      <h3>🖼️ 多形态画廊、统一筛选与端侧推荐</h3>
      <ul>
        <li><strong>四种画廊视图</strong>：瀑布流（按真实宽高比预占位零跳动）、网格、Twitter/X 时间流与紧凑列表，支持 2–5 列自由调节与全显式 CDN 缩略图清晰度档位（200–600px）。</li>
        <li><strong>统一浏览高级筛选</strong>：「为你推荐」「关注」「最新发布」统一复用搜索级高级筛选体系（类别、物种、评级、时间范围、排序与快捷筛选栏）。</li>
        <li><strong>完全本地推荐画像</strong>：基于浏览与收藏偏好构建端侧推荐流，支持收藏夹冷启动导入、自定义偏好标签与可视化画像分析——数据 100% 留存本机；平板 / 折叠屏自适应双栏详情布局。</li>
      </ul>
    </td>
  </tr>
  <tr>
    <td valign="top" width="50%">
      <h3>📖 Apple Books 级阅读器与本地书库</h3>
      <ul>
        <li><strong>精细排版与多模式阅读</strong>：内置 6 套阅读主题、5 种模式（单页 / 双页中缝阴影对开 / 连续滚动 / 段落聚焦行引导 / RSVP+Bionic 快读），支持首行缩进（0–4 em）、自定义字重、四向页边距、内嵌媒体画廊与 6 种双语译文样式。</li>
        <li><strong>霞鹜文楷与本地文档书库</strong>：内置 Brotli 压缩的 <code>LXGWWenKai-Medium</code> 字体并支持自定义 <code>.ttf/.otf</code>；原生解析 <code>txt / md / html / docx / odt / rtf / epub / fb2 / pdf</code>，支持 SAF 多文件导入与持久授权本地文件夹（含 GB18030 / UTF-16 自动解码）。</li>
        <li><strong>全能媒体栈</strong>：智能连环漫画瀑布流阅读器、<strong>Ruffle 0.8.0</strong> 移动端 Flash 引擎、<strong>Media3 ExoPlayer</strong> 变速不变调音频播放器（波形 + 后台媒体控制 + 播放列表）与 GIF 逐帧控制。</li>
      </ul>
    </td>
    <td valign="top" width="50%">
      <h3>🌐 5 引擎在线翻译与楼中楼互动</h3>
      <ul>
        <li><strong>五套内置翻译引擎</strong>：Microsoft Edge（默认免 Key、中国大陆直连）、Google 双免费端点、Azure Translator 与任意 OpenAI 兼容中转接口。</li>
        <li><strong>精细双语显示</strong>：按标题、作品简介（保留 HTML 格式）、标签、评论、画师简介与文档独立设置原文 / 双语对照 / 仅译文；内置持久化 LRU 缓存与中文智能跳过。</li>
        <li><strong>楼中楼树形评论</strong>：精确还原 FA 嵌套回复结构，带自适应折行树形连线与分支聚焦模式；点击统计栏评论图标一键平滑定位。</li>
      </ul>
    </td>
  </tr>
  <tr>
    <td valign="top" width="50%">
      <h3>🔍 Lucene 高级搜索与双向 URL 同步</h3>
      <ul>
        <li><strong>20 万+ 离线标签补全</strong>：内置 Brotli-11 压缩词库毫秒级联想，零网络延迟。</li>
        <li><strong>原生排除语法与统计</strong>：标签胶囊轻触切换 <code>!tag</code> 排除态（红线划除），并发展示单关键词结果数与快捷搜索预设。</li>
        <li><strong>精准双向同步</strong>：站内调整筛选实时同步为标准 FA 搜索 URL；粘贴任意 FA 搜索 / 用户 / 收藏夹链接自动还原对应视图与筛选器。</li>
      </ul>
    </td>
    <td valign="top" width="50%">
      <h3>⚡ 现代网络栈、下载管线与稳定性治理</h3>
      <ul>
        <li><strong>Cloudflare 无感验证体系</strong>：后台静默 WebView 多轮复查，绝大多数情况用户全程无感；必要时可一键升级人工验证，封禁页（1015/1020）如实提示。</li>
        <li><strong>HTTP/3 + Zstd + Brotli</strong>：Android 14+ 优先启用原生 C++ <code>HttpEngine</code> (HTTP/3)，降级路径由 OkHttp 5.5.1 + Zstd/Brotli + DNS 缓存与优先级车道接管。</li>
        <li><strong>下载队列与全链路内存安全</strong>：串行下载队列（实时网速 + 重试 + 命名模板 + 无损 EXIF 写入）、长按批量收藏/下载、缓存二级页、JSON 配置备份及全链路 Android 内存泄漏治理。</li>
      </ul>
    </td>
  </tr>
</table>

---

## 下载与安装

- **正式签名安装包（推荐）**：前往 [GitHub Releases 最新版本](https://github.com/nosgk/FurFlix-client-for-Android-fork/releases/latest) 下载 `Furay-v*-arm64-v8a.apk`（约 **17 MB**）与配套 `.sha256` 校验文件；各版本更新内容均附于对应 Release 发行说明中。
- **安装与更新步骤**：详见官方网站 [Android 安装与校验指南](https://nosgk.github.io/FurFlix-client-for-Android-fork/android.html)。
- **签名一致性审计**：CI 发布使用固定 PKCS12 密钥签名并在日志中打印证书指纹，支持无缝覆盖升级。
- **支持语言**：English · Русский · Українська · 简体中文（支持 Android 13+ 系统级单应用语言设置）。

---

## 仓库结构

```text
FurFlix-client-for-Android-fork/
├── app/                # Android 单模块工程（源码、多语言资源与 JVM 单元测试）
├── site/               # 官方网站静态源码（GitHub Pages 自动部署）
├── screenshots/        # 应用实景截图（README 与官网共享）
├── scripts/            # 零依赖静态基线扫描脚本（lint-baseline.py）
├── config/             # 静态分析预留规则集（detekt）
├── gradle/             # Gradle Wrapper 配置
├── .github/            # GitHub Actions 工作流、CODEOWNERS 与 PR/Issue 模板
├── AGENTS.md           # 协作规范、构建验证与 i18n 指南
└── README.md           # 项目说明
```

---

## 技术栈与架构

| 层次 | 核心选型 |
| :--- | :--- |
| **语言与构建** | Kotlin `2.5.0` · AGP `9.5.3` · KSP `2.3.16` · Java 17 · 单模块 `:app` |
| **UI 与视觉** | Jetpack Compose BOM `2026.12.00` · Material 3 · Haze `2.2.0` · AGSL Liquid Glass |
| **网络与解析** | OkHttp `5.5.1` (`brotli` + `zstd`) · Android 14+ HTTP/3 `HttpEngine` · Jsoup `1.24.1` |
| **图像与媒体** | Coil `3.7.0` (compose / gif / okhttp) · Media3 ExoPlayer `1.11.2` · PDFBox-Android · Ruffle `0.8.0` |
| **本地持久化** | Room `2.8.5` (v3 压缩二进制历史库) · DataStore Preferences `1.3.0` · ExifInterface `1.4.2` |
| **异步与序列化** | Kotlin Coroutines `1.11.0` · `kotlinx.serialization 1.13.0` · Baseline Profile |
| **目标平台** | `minSdk 26` (Android 8.0+) · `targetSdk 36` · `compileSdk 37.2` |

### 架构亮点

- **无框架清晰分层**：Repository + ViewModel + 纯 Kotlin 解析/契约层，关键逻辑由 JVM 单元测试锁定（Cloudflare 判决机、浏览/搜索 URL 契约、阅读器分页与文本解析、翻译引擎、推荐画像、主题 Monet 与压缩编解码单测）。
- **Cloudflare 三分判决机**：`classifyCloudflare` 纯函数隔离挑战 / 封禁 / 正常页面，`CloudflareGate` 相位机协调静默验证与交互式回退，UA 与 Cookie 全链路单一权威来源。
- **高保真图像与流量管线**：有界进度注册表（`ImageLoadProgress`）、按实测列宽协商的动态 CDN 缩略图（`DynamicThumbnail`）、真实像素重采样插值、自动指数退避重试与前后台流量闸门。
- **隐私审计零遥测**：无任何统计分析、崩溃上报或第三方追踪 SDK；应用自身仅与 `furaffinity.net`（以及用户主动开启的翻译接口）通信。

---

## 参与贡献与本地化规范

提交代码、反馈问题或协助翻译前，请先阅读协作规范：

- [`AGENTS.md`](AGENTS.md) — 仓库结构、本地构建验证、i18n 规范、提交风格与关键不变量
- [GitHub Issues](https://github.com/nosgk/FurFlix-client-for-Android-fork/issues) — 缺陷反馈与功能建议
- [GitHub Releases](https://github.com/nosgk/FurFlix-client-for-Android-fork/releases) — 完整版本发布历史与变更摘要

### 本地验证与提交约定

```bash
# 推送前必须在本地通过静态检查与单元测试
./gradlew :app:lintDebug :app:testDebugUnitTest
python3 scripts/lint-baseline.py --root app/src/main
```

1. **Conventional Commits**：提交信息遵循 `feat:` / `fix:` / `perf:` / `refactor:` / `docs:` / `build:` / `test:` / `ci:`；本地化改动与业务逻辑改动尽量分属独立 commit。
2. **i18n 镜像规范**：新增 UI 文案先加入 `app/src/main/res/values/strings.xml` 对应注释组，同步在 `values-zh-rCN/strings.xml` 相同位置补全中文；严禁硬编码用户可见字符串，切勿向 `MainActivity` 的 `android:configChanges` 添加 `locale`。
3. **翻译边界**：站点动态抓取内容（作品标题、描述、标签、评论、画师简介）由内置 `translate/` 在线翻译系统承担，不进入 `strings.xml`。

---

## 声明与许可

- 本项目为社区独立维护的开源分支，与上游作者的捐赠渠道及个人社交账号无关。
- 请在 FurAffinity 服务条款允许的范围内合理使用第三方客户端。
- 本项目与 FurAffinity 及 IMVU Inc. 无任何官方合作或隶属关系。

<div align="center">
  <br>
  <sub>Built with craft for the FurAffinity community · <a href="https://nosgk.github.io/FurFlix-client-for-Android-fork/">Visit Official Website</a></sub>
</div>
