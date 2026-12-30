## 变更类型

<!-- 选一项;对应 Conventional Commits 的 type -->
- [ ] `feat` 新功能
- [ ] `fix` 缺陷修复
- [ ] `refactor` 重构(行为不变)
- [ ] `perf` 性能优化
- [ ] `docs` 文档
- [ ] `test` 测试
- [ ] `build` / `ci` 构建与工作流

## 说明

<!-- 做了什么、为什么。关联 GitHub Issue 请写 Closes #编号 或 Refs #编号 -->

## 自检清单

- [ ] 已阅读 `AGENTS.md`（本地验证、i18n 规范、提交规范与关键不变量）
- [ ] PR 标题符合 Conventional Commits（`<type>[scope]: <描述>`）
- [ ] 推送前已在本地通过 `./gradlew :app:lintDebug :app:testDebugUnitTest`
- [ ] 新增/修改的**用户可见文案**已同步至 `values/strings.xml` 与 `values-zh-rCN/strings.xml`
- [ ] 未往 `MainActivity` 的 `android:configChanges` 添加 `locale`
- [ ] 核心逻辑变更已补充 JVM 单元测试

## 行为变化

<!-- 无则填「无」。有则列出用户可感知的变更（含 UI 顺序、默认态、下载/渲染行为等） -->

- 无

## 验证方式

<!-- 如何在装机后验证：进入哪个页面、做什么操作、期望看到什么 -->

## 截图 / 录屏

<!-- UI 变更请附截图或录屏 -->
