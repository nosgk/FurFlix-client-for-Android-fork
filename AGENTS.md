# AGENTS.md — Furay Android 客户端协作规范

面向在本仓库工作的所有协作者与 agent。

## 项目概览

- **技术栈**：Kotlin `2.5.0` + Jetpack Compose（Material 3，Compose BOM `2026.12.00`）+ Java 17，单模块 `:app`，包名 `com.furay.app`
- **构建与 SDK**：AGP `9.5.3` / KSP `2.3.16` / `minSdk 26` / `targetSdk 36` / `compileSdk 37.2`
- **上游仓库**：`FurrychX/FurFlix-client-for-Android`
- **本分支定位**：围绕现代技术栈升级、iOS 26 液态玻璃与 Monet 动态主题、Apple Books 级文档阅读器与本地书库、统一高级筛选与端侧推荐、5 引擎在线双语翻译及**简体中文本地化**持续演进
- **问题与变更追踪**：统一使用 GitHub Issues（`.github/ISSUE_TEMPLATE/`）与 GitHub Releases 发行说明；仓库不再维护独立的 `ISSUES.md` 或 `CHANGELOG.md`；内部规划/草稿文档放在 `.gitignore` 忽略的 `docs/` 本地工作区中，**严禁入库**

## 仓库结构

```text
.
├── app/            # Android 单模块源码、资源（values / values-zh-rCN 等）与 JVM 单元测试
├── site/           # 官方网站静态源码（GitHub Pages：index.html / android.html / CSS / JS / icons）
├── screenshots/    # 应用实景截图（README 与官网共享）
├── scripts/        # 本地静态基线自检脚本（lint-baseline.py）
├── config/         # 静态分析预留规则集（config/detekt/detekt.yml）
├── gradle/         # Gradle Wrapper 配置
└── .github/        # Workflows、CODEOWNERS、PR 模板与 Issue 模板
```

## 构建与验证

- **推送前必须本地检查**：在将更改推送到 GitHub 仓库（`git push`）前，必须在本地完成相关静态检查与必要验证并确认通过，不要把本应在本地完成的质量检查推迟到远程 CI：
  - Android Lint（含 i18n 翻译审计）与单元测试：`./gradlew :app:lintDebug :app:testDebugUnitTest`（或对应变更范围的检查任务）；
  - XML / YAML / HTML 改动需验证格式良构；静态基线可用 `python3 scripts/lint-baseline.py --root app/src/main` 自检；
  - 修改 Markdown 或调整文件位置后，确保所有相对链接有效。
- **禁止在 GitHub Actions 构建脚本中塞入 Lint 检查**：`.github/workflows/build.yml` 仅负责编译构建、单元测试验证、签名校验与打包发布，不得添加 `lintDebug`、`ktlint`、`detekt` 等 Lint 步骤。
- **GitHub Actions 工作流约定**：
  - `build.yml`（手动 `workflow_dispatch`）：运行 `testDebugUnitTest` + APK 构建、签名/版本校验并自动创建 GitHub Release；支持 `release_type`（预发布默认 / 正式发布）、`build_type`（v8a 正式包默认 / debug 调试包）、`version_bump`（patch 默认 / minor / major）及 `dry_run`，语义化版本号由 `.github/workflows/next_version.py` 随构建递增。
  - `quality.yml`（手动 `workflow_dispatch`）：按需运行静态基线扫描、测试清单盘点与 Markdown 内链校验。
  - `pages.yml`（`site/**`、`screenshots/**` 变更或手动触发）：将 `site/` 与 `screenshots/` 合并打包部署至 GitHub Pages。
  - `pr-title.yml`（PR 触发）：校验 PR 标题符合 Conventional Commits。

## i18n 规范（中文本地化）

1. **新增 UI 文案**：先在 `app/src/main/res/values/strings.xml` 就近注释组加英文键；同步在 `app/src/main/res/values-zh-rCN/strings.xml` 镜像位置（相同注释组、相同顺序）补中文；有歧义的键在中文文件里加 ctx 注释。
2. **调用点**：Composable 内用 `stringResource(R.string.x)`；非组合上下文（ViewModel / Toast）用 `context.getString(...)`。**硬编码的用户可见文案是 bug**，发现即清退（上游遗留的俄语硬编码同理）。
3. **缺键回落英文是设计而非错误**：中文允许暂时落后，rebase 后跑 `./gradlew :app:lintDebug`，按 `MissingTranslation`/`ExtraTranslation` 报告对账补齐。
4. **占位符与翻译边界**：与默认文件保持一致的 `%s` / `%1$s` 写法；站点抓取的内容（作品标题、简介、FA 标签、评论、注册日期等）不进入 `strings.xml`——其用户侧翻译由内置在线翻译模块（`translate/` 包，设置 → 翻译）承担。
5. **语言锚点**：语言选择器里的语言名（English / Русский / Українська / 中文）是视觉锚点，恒显母语名，不参与翻译。

## 关键不变量

- **语言切换**：不要往 `MainActivity` 的 `android:configChanges` 里加 `locale`——那会静默打断应用内语言切换（导致界面残留旧语言）。
- **系统壁纸透传**：`MainActivity.onCreate()` 需在窗口附着前保持 `window.setFormat(PixelFormat.TRANSLUCENT)`，且不得调用 `setTranslucent(true)` 或切换回 `PixelFormat.OPAQUE`——确保 HWUI `ThreadedRenderer` 初始化为可清屏透明表面（避免 `FLAG_SHOW_WALLPAPER` 黑屏），同时保持 `ActivityRecord.occludesParent() == true`（避免桌面图标透出）。

## 提交规范

- 遵循 Conventional Commits（`feat:` / `fix:` / `perf:` / `refactor:` / `docs:` / `test:` / `build:` / `ci:` / `chore:`），与仓库现有风格一致。
- 本地化改动（`values*/strings.xml`）与业务逻辑/上游源文件改动尽量拆分为独立 commit，便于后续 rebase 整块重放。
