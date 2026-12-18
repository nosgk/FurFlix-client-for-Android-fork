# AGENTS.md — FurFlix Android 客户端协作规范

面向在本仓库工作的所有协作者与 agent。

## 项目概览

- Kotlin 2.x + Jetpack Compose(Material 3),单模块 `:app`,包名 `com.furflix.app`
- minSdk 26 / targetSdk 36 / compileSdk 37,AGP 9.4.1,Compose BOM 2026.09
- 上游:FurrychX/FurFlix-client-for-Androi
- 本 fork 的主线差异化工作:技术栈升级、专业化高级功能增强与**简体中文本地化**(规划细则文档按开发
  文档安全规范不入库,仅保留在仓库外的本地备份中)

## 构建与验证

- **推送前必须本地检查**：在将更改推送到 GitHub 仓库（`git push`）前，必须在本地完成相关静态检查与必要验证并确认通过，不要把本应在本地完成的质量检查推迟到远程 CI：
  - Android Lint（含 i18n 翻译审计）与单元测试：`./gradlew :app:lintDebug :app:testDebugUnitTest`（或对应变更范围的检查任务）；
  - XML 改动用解析器验良构；静态基线可用 `python scripts/lint-baseline.py --root app/src/main` 自检。
- **禁止在 GitHub Actions 构建脚本中塞入 Lint 检查**：`.github/workflows/build.yml` 仅负责编译构建、单元测试验证、签名校验与打包发布，不得添加 `lintDebug`、`ktlint`、`detekt` 等 Lint 步骤。
- 远程发布构建仍走 GitHub Actions 手动 `workflow_dispatch` 触发（推送不再自动构建，构建时机由维护者批准后发起：Build workflow = `testDebugUnitTest` + APK 构建与自动创建 GitHub Release；提供中文选择菜单支持 `release_type`（预发布默认 / 正式发布）、`build_type`（v8a 正式包默认 / debug 调试包）、`version_bump`（patch 默认 / minor / major）及 `dry_run`，语义化版本号由 `.github/workflows/next_version.py` 从 `v1.1.2` 起随构建递增；Quality workflow 为质量门禁，可按需运行）。

## i18n 规范(中文本地化)

1. **新增 UI 文案**:先在 `values/strings.xml` 就近注释组加英文键;同步在
   `values-zh-rCN/strings.xml` 镜像位置(相同注释组、相同顺序)补中文;有歧义的键
   在 zh 文件里加 ctx 注释。
2. **调用点**:Composable 内用 `stringResource(R.string.x)`;非组合上下文
   (ViewModel/Toast)用 `context.getString(...)`。**硬编码的用户可见文案是 bug**,
   发现即清退(上游遗留的俄语硬编码同理)。
3. **缺键回落英文是设计而非错误**:zh 允许暂时落后,rebase 后跑
   `./gradlew :app:lintDebug`,按 `MissingTranslation`/`ExtraTranslation` 报告对账补齐。
4. **占位符**:与默认文件保持一致的 `%s` 写法;站点抓取的内容(FA 标签、注册日期等)
   不进入 i18n 字符串资源体系——其用户侧翻译由在线翻译功能承担(`translate/` 包,
   设置 → 翻译),而非字符串本地化。
5. **不变量**:不要往 `MainActivity` 的 `android:configChanges` 里加 `locale`——
   那会静默打断语言切换(界面残留旧语言)。
6. 语言选择器里的语言名(English/Русский/Українська/中文)是视觉锚点,恒显母语名,
   不参与翻译。

## 提交规范

- Conventional Commits(`feat:`/`fix:`/`build:`/`docs:`),与仓库现有风格一致。
- 本地化改动与触碰上游源文件的改动(如硬编码清退)分开成独立 commit,便于 rebase
  整块重放。
