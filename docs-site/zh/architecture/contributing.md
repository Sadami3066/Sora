---
title: 参与贡献
description: Sora v0.1.2 的工具链、构建与测试命令、模块边界、PR 规范以及插件贡献路径。
outline: deep
---

# 参与贡献

Sora `v0.1.2` 是一个包含多套构建系统的单仓库：Kotlin Multiplatform 核心与 Android 应用使用 Gradle，TypeScript 工作区使用 pnpm，文档使用一个小型 VitePress 站点。本页说明贡献流程；先读[架构总览](/zh/architecture/overview)了解仓库全貌。

## 工具链

| 区域 | 要求 |
|---|---|
| 共享核心、Android 应用、JVM Host | JDK 21（`JAVA_HOME`）、Android SDK Platform 36 + Build-Tools `36.0.0`（仅 Android 构建）、8 GB 以上内存 |
| 桌面端、Web、中继、协议 | Node.js 24+，pnpm 版本以根目录 `package.json` 为准 |
| 文档站 | Node.js 24+（VitePress 由站点自己的 lockfile 安装） |
| 插件 | JDK 21 与 Android SDK 36；干净检出时模板可脱离主仓库单独构建 |
| 所有 Gradle 工作 | `bash` 与 `flock`（Linux、macOS 或 WSL2） |

Gradle 必须通过 `./scripts/gradlew-locked`（或 `./apps/android/scripts/build.sh`）执行。它会用文件锁串行化构建，避免并行守护进程破坏增量状态或耗尽内存。

## 在单仓库中工作

```bash
# TypeScript 工作区
pnpm install
pnpm typecheck
pnpm test
pnpm build:web
pnpm build:desktop

# 共享核心与 JVM Host（无需 Android SDK）
./scripts/gradlew-locked -Psora.hostOnly=true :verifyModuleBoundaries
./scripts/gradlew-locked -Psora.hostOnly=true :core:runtime:jvmTest :core:relay:jvmTest :apps:host:check
./scripts/gradlew-locked -Psora.hostOnly=true :apps:host:installDist

# Android 应用与完整 Gradle 图
cd apps/android
./scripts/dev-setup.sh          # 校验 JDK + SDK 并构建 debug APK
./scripts/check.sh              # 编译、单测、lint、边界检查、APK
./scripts/check.sh --full       # 追加 plugin-api / design ABI 兼容性
./scripts/api-compat.sh         # 只跑 ABI 门禁

# 插件
(cd plugins/official && ./scripts/check.sh)
(cd plugins/sample && ./gradlew verifyPlugin --no-daemon)

# 文档站
cd docs-site && pnpm install && pnpm dev
```

两个常用开关：

- `-Psora.hostOnly=true`（或 `SORA_HOST_ONLY=1`）会从 Gradle 图中去掉 Android 模块，从而在没有 Android SDK 时构建核心与 Host。
- `-Psora.localSdk=true`（或 `SORA_LOCAL_SDK=1`）通过 Gradle 复合构建引用同级 `../Sora-KotlinSDK` 检出，而不是已发布的产物。

一键校验入口是 `./scripts/check-all.sh`。

## 模块与包边界

边界是被强制执行的，不是建议：

- Gradle：`:verifyModuleBoundaries` 与 `:verifyPackageBoundaries`。应用依赖 `core/*`；`core:relay` 依赖 `core:runtime`，后者依赖 `core:runtime-api`；`:apps:android:plugin-api` 依赖 `:apps:android:design`。不要新增反向依赖，也不要让 `core` 模块依赖 Android 专属或 Host 专属代码。
- TypeScript：`@sora/protocol` 没有运行时依赖；`@sora/relay` 引用它；`@sora/web` 与 `@sora/desktop` 通过 HTTP/SSE 与 JVM Host 通信，不导入服务端代码。
- 插件：只能看到 `plugin-api` 与 `design`，且必须 `compileOnly`。宿主是 parent-first，打包宿主库会导致插件加载失败。

## 必须同步修改的内容

| 变更 | 同时更新 |
|---|---|
| 新增或修改 Host HTTP/SSE 端点 | `apps/web/src/__tests__/apiContract.test.ts` 与 `hostClient.ts` 中的订阅 |
| Android/Web 用户可见文案 | `values*/strings_*.xml` 或 `apps/web/src/i18n/{zh-CN,en}.ts`（中英双语） |
| `plugin-api` 或 `design` 公共 ABI | `apps/android/plugin-api/compat/level-7.api` / `design/api` 基线、对应 changelog 与 API level 规则 |
| 第三方依赖或内置二进制 | `THIRD_PARTY_NOTICES.md` 以及 `apps/android/app/src/main/assets/licenses/` 下的副本（逐字节一致，`verifyDocFacts` 会校验） |
| 线协议帧、方法或事件 | `packages/protocol` 类型与校验器、Kotlin `RelayFrames.kt`、测试向量 |
| 公开行为或用户流程 | `docs/` 下对应文档；公开文档还需同步更新 `docs-site/` 中英两版 |

## PR 规范

1. **一个 PR 只做一件事**，不要混合重构、格式化与行为变更。
2. **Conventional Commits**：`type(scope): summary`，例如 `feat(relay): bound memory push batches` 或 `fix(android): keep overlay after rotation`。
3. **行为变更必须带测试**；确实无法测试时在描述中说明原因。
4. **运行受影响区域的检查**（见上方命令）。CI 通过是前提，不能替代本地运行。
5. **绝不提交密钥**：API Key、keystore、`.pem` 签名私钥、中继令牌、个人会话与 `.sora/` 缓存都不行。
6. **不提交生成物**：构建输出、`node_modules`、`build/`、`dist/`。
7. **写清完成度**：如果 PR 有意只做一部分，说明剩余内容，不要留下需要后人猜的隐藏 TODO。

## 发布约定

标签驱动 GitHub Actions：

| 组件 | 标签 |
|---|---|
| Android、桌面、独立 Host 和中继 | `vX.Y.Z`，统一发布到 GitHub Release |
| Plugin API / design | `plugin-api-vX.Y.Z` |
| 官方插件 | `plugin-<module>-vX.Y.Z` |
| Kotlin SDK（伴随仓库） | `vX.Y.Z` |

Android 和桌面端的更新检查读取 `/releases/latest`。统一发布工作流汇总制品和校验和，将正式发布设为 Latest。发布说明写在 `release-notes/vX.Y.Z.md`。

## 贡献插件

插件是最常见的外部贡献，路径与主仓库不同：

1. 复制 [`plugins/template/`](https://github.com/Sadami3066/Sora/tree/main/plugins/template)，并阅读[插件总览](/zh/plugins/overview)与[快速上手](/zh/plugins/quickstart)。
2. 从 `https://sadami3066.github.io/Sora-Maven` 声明 `io.github.sadami3066.sora:plugin-api:2.0.2`；`api()` 会自动带入匹配的 `design`。
3. 面向 Sora 0.1.0 使用 `apiLevel: 7`。`minHostVersion` 填你已验证支持的最低 Sora 版本。
4. 构建、签名并校验：`assemblePlugin` → `signPlugin` → `verifyPlugin`。私有签名密钥绝不入库。
5. 通过向 [`Sadami3066/Sora-Market`](https://github.com/Sadami3066/Sora-Market) 提交 PR 发布：在 `entries/plugin/` 下新增清单、附上校验和，可选提供预览图与图标。市场政策与 PR 检查清单同样适用。

第一方插件位于 `plugins/official/`；个人或校园插件位于 `Sora-Personal-Plugins`。

## 文档

- `docs-site/` 是公开的中英双语文档站（英文在根路径，中文在 `zh/` 下）。新增公开页面需要中英两版、`title`/`description`/`outline: deep` frontmatter，以及根相对内部链接（`/architecture/protocol`、`/zh/architecture/protocol`）。
- `docs/` 存放与仓库直接相关的文档：用户安装与中继自部署、插件开发、架构与发布工程。
- 代码与文档不一致时，在同一个 PR 里修正文档。

## 安全

- 签名材料与维护者密钥不进入 git，默认位于 `~/.config/sora/secrets/`（可用 `SORA_SECRETS_DIR` 覆盖）。
- 安全问题按仓库 `SECURITY.md` 私下报告，绝不为安全问题开公开 issue。

## 许可证

贡献按 [Apache-2.0](https://github.com/Sadami3066/Sora/blob/main/LICENSE) 接受。
