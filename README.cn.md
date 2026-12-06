<div align="center">

<img src="docs/media/mascot.webp" width="92" alt="Sora" />

# Sora

### 开源、本地优先的跨设备 Personal Super Agent

**专职 Bot · 跨端群组协作 · Per-Bot 独立工作台与远程终端 · 自托管 Relay Mesh**

[English](README.md) · 简体中文

<p>
  <a href="https://github.com/Sadami3066/Sora/releases/latest"><img src="https://img.shields.io/github/v/release/Sadami3066/Sora?style=for-the-badge&logo=github&label=%E4%B8%8B%E8%BD%BD&color=2563EB" alt="下载 Sora 最新版本" /></a>
  <a href="https://sadami3066.github.io/Sora/zh/"><img src="https://img.shields.io/badge/%E6%96%87%E6%A1%A3%E4%B8%8E%E6%8F%92%E4%BB%B6_API-sadami3066.github.io%2FSora-141A24?style=for-the-badge&logo=vitepress&logoColor=white" alt="Sora 文档与插件 API" /></a>
  <a href="https://milous.me/blog/#post/sora-personal-super-agent"><img src="https://img.shields.io/badge/%E6%9E%B6%E6%9E%84%E6%8A%80%E6%9C%AF%E5%8D%9A%E5%AE%A2-milous.me-0F766E?style=for-the-badge&logo=bookstack&logoColor=white" alt="Sora 技术架构博客" /></a>
</p>

<p>
  <img src="https://img.shields.io/badge/Android-10%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 10+" />
  <img src="https://img.shields.io/badge/%E6%A1%8C%E9%9D%A2%E7%AB%AF-Windows%20%7C%20macOS%20%7C%20Linux-444F63?style=flat-square" alt="Windows、macOS 和 Linux" />
  <img src="https://img.shields.io/badge/Relay-Self--Hosted%20v2-6366F1?style=flat-square" alt="自托管 Relay v2" />
  <img src="https://img.shields.io/badge/License-Apache--2.0-2563EB?style=flat-square" alt="Apache-2.0" />
</p>

[核心特性](#为什么选择-sora) · [跨端群组与工作台](#跨端群组与独立工作台) · [Android 全景展示](#android-原生端全景展示) · [Relay v2 互联](#relay-v2-多端网格互联) · [下载安装](#下载安装) · [架构开发](#架构与源码构建) · [交流社群](#社区与致谢)

<br />

<img src="docs/media/screenshots/hero-desktop-browser.jpg" width="100%" alt="Sora 桌面端多端侧边栏与内置可接管浏览器" />
<br />
<sub>在同一套桌面工作台中串联主力手机、Root 备用机、PC 与 Linux 服务器，并与 Per-Bot 内置可接管浏览器实时协同。</sub>

</div>

---

## 为什么选择 Sora

Sora 将 **个人长期记忆（Personal）**、**编程与办公工具执行（Agent）** 以及 **跨设备总控与群组协同（Super）** 统一进同一套本地优先运行时，横跨 Android 手机、桌面电脑与无界面服务器：

- **单会话专职 Bot 与归档快照**：每个 Bot 维护一条连续主会话，拥有专属 `AGENTS.md`、默认模型与思考深度、自定义工作目录、工具审批策略、Skills/MCP 白名单及记忆范围；支持一键归档重置与只读历史回溯。
- **跨设备多 Bot 群组（Group）与团队统筹**：将来自手机、PC 与服务器的多个 Bot 拉入同一个群组协作，支持 `@` 定向派发、并发流式输出、按成员勾选定时汇报（Timer），并可按需交由 Sora 总控统一调度。
- **Per-Bot 独立右边栏、可接管浏览器与远程终端**：PC/Web 端按会话作用域隔离文件浏览、代码/Diff 预览与未保存草稿、内置可一键**接管（Take over）/ 恢复**的浏览器标签页，以及本地或基于 Relay v2 实时流式传输的**跨端远程 PTY 终端**。
- **Android 原生超级助手**：支持系统默认助手唤出**星云浮层（Nebula Aura）**、手机内置 **Alpine Linux (`proot`)** 工作区、**普通 / 无线调试 / Root** 三档权限体系、**后台虚拟屏（VirtualDisplay）** App 自动化、对话内即时生成桌面 **Miniapp**，以及 Ed25519 签名的 `.ddp` 插件生态。
- **本地优先数据权威、零遥测上报**：会话以 JSONL 落盘，**Memory v3** 基于本地 SQLite（`WAL + FTS5 + 实体关系图 + 可回滚活动记录`）。**不内置任何日活统计或遥测上报。**

---

## 跨端群组与独立工作台

<table>
<tr>
<td width="58%" valign="top">
<img src="docs/media/screenshots/desktop-group-dark.jpg" width="100%" alt="Sora 桌面端跨设备群组协作" />
</td>
<td width="42%" valign="middle">

### 一个群组，联动多台在线设备

- **跨设备 `@` 协同执行**：把不同设备上的专职 Bot 拉进同一个群组，群发指令或 `@` 指定端执行，手机端与桌面端并发响应并实时回传进度。
- **统一跨端产物交付（`present`）**：无论文件或图片产自手机、远端 Bot、历史归档还是远程 Sora 线程，PC 与 Android 端均可直接内联预览与下载，并由 `artifact.read_chunk → fs.read_chunk → file.read_chunk` 统一兜底。
- **精细化群组定时任务**：针对群组内指定成员配置定时检查与回报，成员移出时自动清理关联日程。

</td>
</tr>
<tr>
<td width="42%" valign="middle">

### 每个会话拥有独立的右工作台

- **右边栏全量作用域隔离**：切换不同 Bot、群组或 Sora 时，自动切换对应的标签页状态、文件浏览目录与编辑草稿、嵌入式浏览器标签页以及终端会话，不再互相串台。
- **跨端交互式远程终端**：直接从 PC 端右侧栏连入在线远端设备（PC / 服务器 / 手机终端环境）打开交互式 PTY Shell，支持窗口尺寸同步与实时输出流。
- **统一头像与品牌一致性**：自定义 Sora 与 Bot 头像同步生效于应用图标、悬浮球、聊天头部、空状态引导与桌面托盘。

</td>
<td width="58%" valign="top">
<img src="docs/media/screenshots/desktop-bot-dark.jpg" width="100%" alt="Sora 桌面端深空暗色模式专职 Bot 视图" />
</td>
</tr>
</table>

---

## Android 原生端全景展示

<div align="center">

<table>
<tr>
<td align="center" width="25%">
<img src="docs/media/screenshots/android-drawer.jpg" width="100%" alt="Android 多设备侧边抽屉" />
<br />
<sub><b>多设备统一抽屉</b><br />实时呈现手机、Root 设备、PC 与服务器在线状态</sub>
</td>
<td align="center" width="25%">
<img src="docs/media/screenshots/android-group.jpg" width="100%" alt="Android 跨设备群组对话" />
<br />
<sub><b>移动端多端群聊</b><br />支持 @ 指定端 Bot 并行协作</sub>
</td>
<td align="center" width="25%">
<img src="docs/media/screenshots/android-home.jpg" width="100%" alt="Android 极简主界面" />
<br />
<sub><b>极简主题与自定义头像</b><br />极简浅色 / 深空暗色 + 星云悬浮球</sub>
</td>
<td align="center" width="25%">
<img src="docs/media/screenshots/android-virtual-screen.jpg" width="100%" alt="Android 后台虚拟屏自动化" />
<br />
<sub><b>后台虚拟屏控制</b><br />离屏操作 App 与实时工具/技能过程反馈</sub>
</td>
</tr>
<tr>
<td align="center" width="25%">
<img src="docs/media/screenshots/android-miniapp.jpg" width="100%" alt="Android 现场生成小程序" />
<br />
<sub><b>对话即时 Miniapp</b><br />按需制作实用工具并直达桌面</sub>
</td>
<td align="center" width="25%">
<img src="docs/media/screenshots/android-skills.jpg" width="100%" alt="Android 技能市场" />
<br />
<sub><b>Skills 技能市场</b><br />分类检索、一键安装并按 Bot 授权</sub>
</td>
<td align="center" width="25%">
<img src="docs/media/screenshots/android-plugins.jpg" width="100%" alt="Android 签名插件市场" />
<br />
<sub><b>签名 `.ddp` 插件生态</b><br />高德、飞书、酒店、12306、滴滴、小米云等</sub>
</td>
<td align="center" width="25%">
<img src="docs/media/screenshots/android-mesh.jpg" width="100%" alt="Android Relay v2 多端互联面板" />
<br />
<sub><b>Relay v2 多端互联</b><br />扫码配对、记忆同步与端到端设备管理</sub>
</td>
</tr>
</table>

</div>

---

## Relay v2 多端网格互联

单台设备配置模型即可独立开箱使用；需要多端协同或记忆漫游时，可选部署轻量自托管中继 **Relay**（`@sora/relay`，Node.js 24 + SQLite），通过 **HTTPS / WSS 与 CA 指纹固定** 安全串联你的全部设备：

- **稳定设备身份（`installId`）**：设备退出网络后重新配对或重连时，自动平滑替换旧设备记录，不再在列表中残留重复或僵尸离线 Bot。
- **单活无中心切主（`mesh-v2`）**：配对设备群内由一台设备动态托管 Sora 总控，支持快照无感切主与超时自愈恢复（`super.cancel_handover`）。
- **Memory v3 增量漫游**：涵盖长期画像、人际关系图、时间线待办与 FTS5 深度索引四档预算，由 Fast Pass 与 Deep Dream 后台整理，并基于租约机制增量同步多端。
- **端到端安全传输边界**：所有远程工作区浏览、设备文件读取与 `present` 交付均经规范路径约束与 SHA-256 校验，严格拦截 `.git`、`.ssh` 等敏感凭据目录。

---

## 桌面工作台与 CLI

- **全平台桌面客户端（Windows / macOS / Linux）**：Electron 原生窗口壳 + React 19 工作台 + 内置独立 JVM 宿主（`apps/host`），支持 `sora://` 深度链接配对、Git Worktree 与检查点管理、文件树与实时 Diff 编辑。
- **独立 `sora` CLI 与服务端守护**：支持交互式终端 REPL、单轮脚本执行（`sora -p`）、本地 Web 工作台服务（`sora serve` / `sora web`）以及 JSON-RPC 接口模式（`sora --mode rpc`）。
- **42+ 模型服务与本地推理**：支持主流 API Key、OAuth 认证、自定义 OpenAI 兼容端点及本地部署模型，可按会话调节推理与思考强度（`off` 到 `max`）并支持上下文自动压缩。

---

## 下载安装

前往 [GitHub Releases](https://github.com/Sadami3066/Sora/releases/latest) 获取对应平台正式制品与 `SHA256SUMS.txt` 校验文件：

| 平台 | 发布制品 | 运行要求 |
| --- | --- | --- |
| Android | 官方签名通用 `.apk` | Android 10+（内置 Alpine 环境需 `arm64-v8a`） |
| Windows | `*-setup.exe` / `*-portable.exe` | Windows 10/11（`x64`） |
| macOS | `.dmg` / `.zip`（`arm64` / `x64`） | macOS 12+ |
| Linux | `AppImage` / `.deb` / `.rpm` / `.tar.gz` | Linux `x86-64` |
| 独立 Host CLI | `sora-host-<version>-<platform>.tar.gz` / `.zip` | 内置精简 JVM |
| 自托管中继 | `ghcr.io/sadami3066/sora-relay:latest` 或源码包 | 容器需 Linux `x86-64`，压缩包需 Node.js 24+ |

<details>
<summary>展开：部署可选自托管 Relay 与旧版本升级说明</summary>

1. 使用 Docker 启动自托管 Relay（公网部署请参考[自部署中继指南](https://sadami3066.github.io/Sora/zh/guide/self-hosting-relay)配置 TLS）：

```bash
docker run -d --name sora-relay \
  -p 8443:8443 -v sora-relay-data:/data \
  ghcr.io/sadami3066/sora-relay:latest
```

2. 或从源码启动（自动签发局域网 TLS 证书并输出配对二维码链接）：

```bash
pnpm install
./apps/relay/scripts/dev-relay.sh
```

- 如从早期 Android 包升级迁移，请参阅[安装与升级说明](https://sadami3066.github.io/Sora/zh/guide/getting-started#在-android-上安装)。

</details>

---

## 隐私与安全边界

| 模块 | 边界说明 |
| --- | --- |
| **本地数据与模型请求** | 单机使用无需注册 Sora 云端账号；对话与工具上下文仅发送至你配置的模型端点及主动启用的插件 / MCP。 |
| **自托管 Relay** | 中继仅承担设备发现、加密帧路由、产物分片传输与记忆增量同步，所有模型凭证均由各设备本地保管。 |
| **Android 权限与插件** | 普通/无线调试档的 Alpine 运行在 `proot` 用户态；Root 档调用系统 root；所有 `.ddp` 插件经 Ed25519 验签且运行于 App 进程内，请仅安装市场或信任来源构建的插件。 |
| **敏感路径与人工接管** | 文件读取与交付接口强制路径沙箱隔离并拦截私钥与敏感配置；网页登录、扫码与支付可随时在桌面浏览器或手机界面中手动接管。 |

---

## 架构与源码构建

- **在线中文文档站**：[sadami3066.github.io/Sora/zh/](https://sadami3066.github.io/Sora/zh/)（[快速开始](https://sadami3066.github.io/Sora/zh/guide/getting-started) · [Android 指南](https://sadami3066.github.io/Sora/zh/guide/android) · [桌面端指南](https://sadami3066.github.io/Sora/zh/guide/desktop) · [多端协同](https://sadami3066.github.io/Sora/zh/guide/orchestration) · [Memory v3](https://sadami3066.github.io/Sora/zh/guide/memory) · [插件开发](https://sadami3066.github.io/Sora/zh/plugins/overview) · [架构总览](https://sadami3066.github.io/Sora/zh/architecture/overview)）
- **技术架构演进博客**：[Sora — Personal Super Agent 技术架构拆解](https://milous.me/blog/#post/sora-personal-super-agent) *（记录项目早期 KMP 与 Super Agent 基础架构设计，实际功能演进以本仓库各版本实现与最新文档为准）*

```mermaid
flowchart LR
    subgraph Mobile["Android · apps/android"]
        AND["Sora Android (Compose)"]
        OVL["星云浮层 · Alpine proot · ADB/虚拟屏"]
        PLUG["Ed25519 签名 .ddp 插件"]
        AND --- OVL
        AND <--> PLUG
    end

    subgraph Desktop["桌面端 · Win / macOS / Linux"]
        EL["Electron 壳 (apps/desktop)"]
        WEB["React 19 工作台与 Per-Bot 内置浏览器 (apps/web)"]
        HOST["JVM 宿主守护与 CLI (apps/host · Ktor)"]
        EL <--> WEB
        WEB <-->|"HTTP / SSE"| HOST
    end

    subgraph Core["共享 KMP 运行时"]
        RT["core/runtime · core/relay · core/runtime-api"]
        DATA["JSONL 会话 · Memory v3 (SQLite/FTS5) · 群组与 Sora"]
        RT --- DATA
    end

    subgraph Relay["可选自托管中继 Relay v2"]
        RLY["@sora/relay (Node 24 · SQLite)"]
        PRT["@sora/protocol (线协议与跨语言测试向量)"]
        RLY --- PRT
    end

    AND --> Core
    HOST --> Core
    AND <-->|"WSS / HTTPS · CA 指纹固定"| Relay
    HOST <-->|"WSS / HTTPS · mesh-v2 切主 & 终端流"| Relay
```

<details>
<summary>展开：仓库模块一览、配套生态仓库与本地源码构建</summary>

### 仓库模块

| 路径 | 技术栈 | 职责 |
| --- | --- | --- |
| [core/runtime-api/](core/runtime-api/) | Kotlin JVM | 纯契约层，隔离工具、审批、记忆与运行态接口 |
| [core/runtime/](core/runtime/) | Kotlin Multiplatform | JSONL 会话引擎、Sora/群组编排、Memory v3、`goal`/`job`、定时器、Skills、MCP |
| [core/relay/](core/relay/) | Kotlin Multiplatform | Relay 客户端、跨端 Bot/Group 路由、远程终端流、产物传输与 `mesh-v2` 切主 |
| [apps/android/](apps/android/) | Kotlin · Compose | Android 客户端、星云浮层、Alpine/proot、无线 ADB、虚拟屏、`:design`、`:plugin-api` |
| [apps/host/](apps/host/) | Kotlin · Ktor · Clikt | 桌面端 JVM 宿主守护、独立 `sora` CLI、REST/SSE API、PTY 与浏览器桥接 |
| [apps/web/](apps/web/) | React 19 · TypeScript · Vite | 桌面与 Web 工作台、Per-Bot 侧边面板、群组视图与设置中心 |
| [apps/desktop/](apps/desktop/) | Electron · TypeScript | 桌面端原生窗口壳、托盘、`sora://` 深链与多作用域嵌入式浏览器宿主 |
| [apps/relay/](apps/relay/) | Node.js 24 · TypeScript · SQLite | 自托管中继服务，负责配对、路由、切主与记忆同步 |
| [packages/protocol/](packages/protocol/) | TypeScript · JSON | Relay v2 线协议定义与跨语言 JSON 测试向量 |
| [plugins/](plugins/) | Kotlin · `.ddp` | 官方插件、`mcpui-demo` 示例与 starter 模板 |
| [docs-site/](docs-site/) | VitePress | 中英双语产品与插件 API 文档站 |

### 配套生态仓库

| 仓库 | 说明 |
| --- | --- |
| [Sadami3066/Sora-KotlinSDK](https://github.com/Sadami3066/Sora-KotlinSDK) | KMP 智能体核心 SDK（模型传输、Agent 循环、会话持久化与压缩） |
| [Sadami3066/Sora-Market](https://github.com/Sadami3066/Sora-Market) | ECDSA 签名的插件、技能与远程 MCP 市场目录 |
| [Sadami3066/Sora-Maven](https://github.com/Sadami3066/Sora-Maven) | 静态 Maven 制品库，承载 SDK、`plugin-api` 与 `design` |
| [Sadami3066/sora-website](https://github.com/Sadami3066/sora-website) | 产品展示官网源码 |
| [Sora-Purge](https://github.com/Sadami3066/Sora-Purge) · [sysu-materials-sora](https://github.com/Sadami3066/sysu-materials-sora) | 基于 `Sora-Maven` 独立构建的第三方插件示例 |

### 从源码运行与验证

需准备 **JDK 21**（构建 Android 或插件还需 **Android SDK 36**）、**Node.js 24+** 以及根目录 `package.json` 指定的 **pnpm**：

```bash
# 本地启动桌面端工作台（Host + Web + Electron）
pnpm install
pnpm build:web
./scripts/gradlew-locked -Psora.hostOnly=true :apps:host:installDist --no-daemon
pnpm dev:desktop

# 运行 TypeScript 类型检查与 Vitest 测试
pnpm check:ts

# 运行共享核心与 Host JVM 测试（无需 Android SDK）
./scripts/gradlew-locked -Psora.hostOnly=true \
  :verifyModuleBoundaries :core:runtime:jvmTest :core:relay:jvmTest :apps:host:check

# 本地预览 VitePress 文档站
pnpm dev:docs
```

如需联调同级目录 `../Sora-KotlinSDK`，传入 `-Psora.localSdk=true` 或设置 `SORA_LOCAL_SDK=1`。

</details>

---

## 社区与致谢

<table>
<tr>
<td width="180" align="center">
<img src="docs/media/wechat-group-qr.jpg" width="156" alt="Sora 微信交流群二维码" />
<br />
<sub><b>微信交流群</b></sub>
</td>
<td valign="middle">

- **加入微信交流群**：扫码进群交流多端互联玩法、插件开发与使用反馈。
- **LINUX DO 社区**：本项目的开发与推广灵感离不开 [LINUX DO](https://linux.do) 社区的支持与启发，欢迎前往社区交流讨论与反馈建议。
- **更多阅读**：[中文在线文档](https://sadami3066.github.io/Sora/zh/) · [版本下载页](https://github.com/Sadami3066/Sora/releases/latest) · [技术架构解析博客](https://milous.me/blog/#post/sora-personal-super-agent)

</td>
</tr>
</table>

## 参与贡献与开源协议

- 贡献流程见 [CONTRIBUTING.md](CONTRIBUTING.md)，安全问题请按 [SECURITY.md](SECURITY.md) 私下报告。
- 版本变更记录见 [CHANGELOG.md](CHANGELOG.md) 与 [plugins/CHANGELOG.md](plugins/CHANGELOG.md)。
- 基于 [Apache License 2.0](LICENSE) 开源，第三方组件声明见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
