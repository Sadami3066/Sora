<div align="center">

<img src="docs/media/mascot.webp" width="88" alt="Sora" />

# Sora

### 开源、本地优先的跨设备 Personal Super Agent

运行在你自己的 Android 手机与电脑上，把专职 Bot 与多端总控收进同一套体验。

[English](README.md) · 简体中文

<p>
  <a href="https://github.com/Sadami3066/Sora/releases/latest"><img src="https://img.shields.io/github/v/release/Sadami3066/Sora?style=for-the-badge&logo=github&label=%E4%B8%8B%E8%BD%BD&color=2563EB" alt="下载 Sora 最新版本" /></a>
  <a href="https://sadami3066.github.io/Sora/zh/"><img src="https://img.shields.io/badge/%E6%96%87%E6%A1%A3%E4%B8%8E%E6%8F%92%E4%BB%B6_API-sadami3066.github.io%2FSora-141A24?style=for-the-badge&logo=vitepress&logoColor=white" alt="Sora 文档与插件 API" /></a>
</p>

<p>
  <img src="https://img.shields.io/badge/Android-10%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 10+" />
  <img src="https://img.shields.io/badge/%E6%A1%8C%E9%9D%A2%E7%AB%AF-Windows%20%7C%20macOS%20%7C%20Linux-444F63?style=flat-square" alt="Windows、macOS 和 Linux" />
  <img src="https://img.shields.io/badge/License-Apache--2.0-2563EB?style=flat-square" alt="Apache-2.0" />
</p>

<br />

<img src="docs/media/screenshots/desktop-workbench-light.png" width="100%" alt="Sora 桌面端工作台" />

</div>

Sora 是一个面向个人的跨设备 Personal Super Agent 项目，提供原生 Android 客户端、桌面工作台（Windows、macOS 和 Linux），以及可在无图形界面的服务器上运行的 Host 守护进程。

现在已经有很多优秀的 Agent 形态。有的在云端虚拟电脑里帮你处理日常事务，有的通过聊天软件连接你的电脑，也有的专注于终端里的开发工作。

Sora 想把三种能力结合起来。**Personal Agent** 在你每天使用的设备上积累对你的了解，**Coding Agent** 能用工具写代码、处理文件和办公任务，**Super Agent** 借鉴 DeepSeek 的协调与执行分工，把复杂任务交给合适的 Bot 和设备。

你的对话历史、API 密钥和长期记忆默认都保存在本地。**Sora 本身不内置日活统计或遥测上报。** 数据会流向哪里，取决于你选择的模型和启用的外部服务。使用本地模型时，推理也可以留在你自己的设备上。

模型服务商可以自由切换。单台设备配置模型后即可使用，能否离线推理取决于所用模型。多台设备可以通过可选的自托管中继（Relay）配对，手机和电脑之间、手机与手机之间、电脑与电脑之间都可以相互分派任务。

> **项目现状说明**：Sora 仍处于持续开发阶段。目前 Android 端与桌面端的本地 Agent 能力、多 Bot 独立配置与会话、可查看和编辑的个人记忆、桌面内置可接管浏览器、Android 虚拟屏与插件生态，以及初版的跨设备总控（Orch）均已可用；多角色项目协作（Team）以及面向主动服务的收件箱/工单机制仍在规划中，详见下方路线图。

[Personal](#personal--sora-如何了解你) · [Super](#super--sora-如何统筹你的注意力) · [Agent](#agent--sora-如何为你解决问题) · [下载安装](#下载安装) · [开发](#写给开发者架构与工程实现)

## Personal · Sora 如何了解你

Sora 将对话、工作区文件和记忆默认保存在本机，并从对话中整理出以后还用得上的信息。

* **透明、可回滚的个人长期记忆**：Sora 会从对话中整理你的个人偏好、人物关系、正在跟进的承诺与近期事件，并将记忆保存在本机。你可以在记忆面板中查看和编辑，也可以从活动记录撤回部分变更。

* **贴近日常的插件生态**。按需接入邮箱、学校教务系统或知识库，也可以通过已授权的插件查车票、订酒店或叫车。配置 Android 屏幕工具后，还可以在手机 App 中处理微信消息或外卖订单。你可以选择让 Sora 从这些任务中整理记忆。

* **实时状态服务（规划中）**。我们希望让你自定义状态插件，在获得授权后接收手环或手表提供的状态。比如起床时送来早报，或在运动结束后帮你查找附近的自动售卖机。如果设备发出异常信号，Sora 会先询问你是否需要联系急救服务，并在你确认后协助联系。

## Super · Sora 如何统筹你的注意力

在 Orch 模式下，Sora 可以直接回答简单问题，也可以作为协调者（Router），把复杂工作交给按 Bot 配置运行的 Worker。任务执行期间，你可以继续补充要求，进展、结果和待确认事项会回到对话。

后续的 Inbox 计划接入邮件、即时消息、GitHub Issues 和群聊，把需要跟进的事项交给 Orch 处理。

在单台设备上就可以用 Orch 分派工作。如果你有多台设备，自托管中继可以把运行 Sora 的手机、电脑和 Host 配对，让任务分派到合适的设备上执行。

### 已配对设备间的双向互联（通过可选自托管 Relay）

在自己的服务器或局域网里跑起一个轻量 Relay 后，已配对且在线的 Sora 设备可以互相调用。

* **电脑 ↔ 电脑**：用日常轻薄本直接调度家里的台式机、高性能 GPU 工作站或无界面 Linux 服务器跑编译、训练和耗时脚本。

* **电脑 ↔ 手机**：出门时可以在手机上向家里的电脑派发任务，查看进展并接收结果和文件。在电脑前也可以把任务派给 Android 手机，通过它已配置的虚拟屏或移动端插件查询 App 或查看工作消息。

* **手机 ↔ 手机**：主力手机可以把后台任务派给已配置相应权限的备用机或专用 Android 设备，例如已有 Root 权限的备用机。

* **跨端文件与记忆同步**：支持远程浏览、读取和传输另一台设备工作区里的文件；已配对设备可以增量同步记忆。单机使用无需部署 Relay。

### Bot、Orch 与计划中的 Team

Sora 借鉴 [DeepSeek Super-agent](https://github.com/deepseek-ai/dsh-superagent-prototype) 对协调和执行的分工。目前通过 Bot 和 Orch 提供两种工作方式，面向单个项目的 Team 是后续方向。

* **Bot（专职角色，已可用）**

  一个 Bot 是一套独立的能力画像：包含专属的规则说明（`AGENTS.md`）、默认模型、基础工具开关、可用插件/Skills/MCP 白名单，以及记忆范围。你可以把写代码、查资料、日常办公或手机自动化拆给不同的 Bot，各自独立保存会话。

* **Orch（统一总控，初版可用）**

  Orch 提供一个独立的协调对话。简单问题可以直接处理；需要分工的任务会按 Bot 配置派给本机或已配对且在线的设备，交由独立 Worker 执行。你可以在 Orch 对话里看进展、接收产物和待确认事项，也可以打开任务查看详情或补充要求。

* **Team（项目协作，规划中）**

  面向单个项目的多 Bot 协作模式。多个不同角色的 Bot 共享同一个项目目录与分工文档（`TEAM.md`），计划支持手动 `@` 指定成员，或由一个主控 Bot 拆解任务、协调成员和汇总结果。

<div align="center">
<img src="docs/media/screenshots/desktop-orch-dark.png" width="100%" alt="Sora 桌面端 Orch 多端协同" />
<br />
<sub>桌面端 Orch 界面示例，同一个对话里查看本机和已配对 Android 手机的任务。</sub>
</div>

## Agent · Sora 如何为你解决问题

桌面端适合处理项目文件、终端和网页，Android 端可以操作手机上已有的文件和 App。

### 桌面端与 CLI（Windows、macOS 和 Linux）

* **本地工作台、代码与终端**：对话与项目文件树、实时 Diff、Git Worktree 和内置 PTY 终端并排；支持文件读写、工作区检索（`ls` / `grep` / `find`）和终端命令执行，对写文件、改代码、跑命令等高危操作支持弹窗审批。

* **内置可随时接管的浏览器**：执行网页任务时在侧边实时展示浏览器画面；遇到登录、扫码或最终确认，点**接管（Take over）**自己操作，完成后点**恢复操控（Resume Sora）**交还给助手。

* **无界面守护与 `sora` CLI**：除桌面客户端外，还提供独立命令行工具，支持交互式终端（REPL）、单轮脚本模式（`sora -p`）、后台守护与本地 Web 界面（`sora serve` / `sora web`）以及 JSON-RPC 模式（`sora --mode rpc`），方便部署在开发机或服务器上。

### Android 原生客户端

* **系统助手与浮层交互**：可设为系统默认助手，从系统助手入口唤出星云浮层（Nebula Aura），进行语音或文字交互。若手机支持用电源键唤起默认助手，也可以从该入口使用。

* **手机内置轻量 Linux 环境**：无需服务器、无需电脑常开，手机本地自带 Alpine Linux 工作区，可安装 Python、Node 与常用命令行工具，直接处理手机本地文件（找图片、整理文件、写代码、跑脚本）。

* **三档系统权限与虚拟屏幕操作 App**：系统访问分普通、无线调试和 Root 三档。无线调试支持在通知栏填写配对码。开启相应访问能力后，可以用屏幕工具操作 App，支持的任务可以放到**后台虚拟屏（VirtualDisplay）**，让当前前台应用继续使用。

* **帮我盯（长期目标与定时任务）**：可以给多轮任务设置验收条件，也可以定时让指定会话重新检查一条信息并回报。Android 的后台运行受系统设置影响。开启通知后，可以从支持的通知操作处理审批、回答提问或停止任务。

* **现场生成小程序（Miniapp）**：在对话里让 Sora 直接为你制作轻量实用小工具，还能添加到手机桌面，随手点开就用。

* **签名插件市场与统一扫码**：可以从 Sora Market 安装高德地图、飞书、企业微信、酒店、铁路、打车、小米云、邮件等官方插件，也支持导入第三方签名 `.ddp`。扫码可用于设备配对和识别部分二维码。

> **安装插件前请核对来源。** 插件与 Sora 在同一进程中运行，第三方插件可能访问应用有权读取的数据或执行操作。建议优先从 Sora Market 安装。市场之外的插件，仅安装你确认可信或自行构建的版本。

<div align="center">
<table>
<tr>
<td align="center" width="33%">
<img src="docs/media/screenshots/android-home-light.png" width="100%" alt="Sora Android 主界面" />
<br />
<sub>Android 主界面</sub>
</td>
<td align="center" width="33%">
<img src="docs/media/screenshots/android-market-light.png" width="100%" alt="Sora Android 插件市场" />
<br />
<sub>签名插件市场</sub>
</td>
<td align="center" width="33%">
<img src="docs/media/screenshots/android-basetools-light.png" width="100%" alt="Sora Bot 工具权限" />
<br />
<sub>Bot 工具权限设置</sub>
</td>
</tr>
</table>
</div>

### 通用工具与扩展生态

* **Skills 与 MCP 扩展**：支持挂载自定义 Skills 与外部 MCP 服务（如 Notion、各类开放工具服务等），按 Bot 按需启用。

* **内置常用工具链**：提供联网搜索、网页抓取、文件产物呈现、任务清单（Todo）、后台长任务（Job）、定时任务（Timer）与带验收条件的长期目标（Goal）。

## 路线图

- [ ] **解耦 Bot 画像与工作目录**：解除当前“一个目录只能绑定一个 Bot”的限制，允许多个不同角色的 Bot 挂载到同一个项目目录。

- [ ] **Team 多角色协作模式**：基于共享项目目录与 `TEAM.md` 实现多 Bot 协作，支持手动 `@` 分工与主控 Bot 统筹。

- [ ] **Inbox（收件箱）与 Ticket（工单）**：接入邮件、即时消息、GitHub Issue/PR、系统通知与定时触发源，经过滤、合批后转为工单驱动 Orch 异步处理。

- [ ] **主动提醒机制**：将后台任务执行与消息提醒解耦，按优先级区分静默落盘、定时简报与即时提醒。

## 下载安装

各平台安装包均发布在 [GitHub Releases](https://github.com/Sadami3066/Sora/releases/latest)（附 `SHA256SUMS.txt` 校验）：

| 平台 | 制品 | 环境要求 |
| ----- | ----- | ----- |
| Android | 正式签名通用 `.apk` | Android 10+（内置 Alpine Linux 需 `arm64-v8a`） |
| Windows | `*-setup.exe` / `*-portable.exe` | Windows 10/11（x64） |
| macOS | `.dmg` / `.zip`（`arm64` / `x64`） | macOS 12+ |
| Linux | `AppImage` / `.deb` / `.rpm` / `.tar.gz`（`x64`） | Linux x86-64 |
| 独立 Host CLI | `sora-host-<version>-<platform>.tar.gz` / `.zip` | 发布包内置 JVM |
| 自托管中继 | `ghcr.io/sadami3066/sora-relay:latest` 或发布页上的中继压缩包 | 容器镜像为 Linux x86-64，压缩包使用 Node.js 24+ |

### 首次使用

1. 下载并打开对应平台的 Sora。
2. 按引导连接模型服务，填写 API Key、使用支持的 OAuth，或配置自定义端点。
3. 进入 Bot，分享一份资料或选择工作区，交给它一项具体任务。要在 Android 上跑命令，再到「设置 → 系统访问」准备 Linux 环境。

从旧 Android 应用换到 Sora 时，请先查看[安装与升级说明](https://sadami3066.github.io/Sora/zh/guide/getting-started#在-android-上安装)。

### 可选：部署自托管中继（Relay）

要让设备互通或同步记忆，再部署中继并配对。下面的 Docker 命令默认监听 HTTP，公网部署请参考[中继指南](https://sadami3066.github.io/Sora/zh/guide/self-hosting-relay)配置 TLS。

```bash
# Docker（推荐）
docker run -d --name sora-relay \
  -p 8443:8443 -v sora-relay-data:/data \
  ghcr.io/sadami3066/sora-relay:latest

# 或从源码启动（自动签发局域网 TLS 证书并输出扫码配对链接）
pnpm install
./apps/relay/scripts/dev-relay.sh
```

## 隐私与安全边界

| 项目 | 说明 |
| ----- | ----- |
| **本机与外部服务** | 单机使用无需 Sora 托管账号。外部模型会收到推理所需的上下文；联网工具、插件和 MCP 会向相应服务发出请求。 |
| **自托管中继边界** | Relay 处理设备配对、任务路由、附件传输与记忆同步，并保存设备与共享记忆等状态。模型由设备调用，模型密钥由设备保存。 |
| **Android 隔离边界** | 普通/无线调试档的 Alpine 运行在 proot 用户空间，非强安全沙箱；Root 档直接使用系统 root 权限；插件与 App 同进程运行，请仅安装信任来源的签名插件 |
| **需要本人操作的步骤** | 登录、密码和付款等环节可以暂停任务，由自己在手机或桌面浏览器中完成。Android 受保护页面可能无法截图。 |

## 写给开发者：架构与工程实现

如果你想读源码、自己构建、写插件或参与贡献，以下是底层的核心技术设计。

### 关键技术取舍

* **共享 KMP 运行时**：Android（`apps/android`）与桌面端 JVM 宿主（`apps/host`）编译同一套 Kotlin Multiplatform 核心（`core/runtime`、`core/relay`、`core/runtime-api`）。两端共用会话、Memory v3、工具策略、任务与 Orch 调度等运行时逻辑。设备间的消息契约通过 `packages/protocol` 中的跨语言 JSON 测试向量对齐。

* **JSONL + SQLite 本地权威**：会话以 JSONL 保存在本地（桌面端位于 `~/.sora`）；Memory v3 基于本地 SQLite（WAL + FTS5 + 实体关系图 + 可回滚审计日志），由 Fast Pass（HOT）和 Deep Dream（COLD）两档整理流程维护，开启 Relay 后以 LWW 与 `consolidation-lease` 租约做多端增量同步。

* **无中心算力的单活 Orch（mesh-v2）**：Relay（`@sora/relay`，Node 24 + SQLite）负责配对、路由与共享状态。在同一组已配对设备内，一台设备托管 Orch。远程任务经 `RemoteWorkerGateway` 交给目标设备的 Worker，在独立会话中运行。切换宿主会移交协调会话和设置，任务执行位置仍由所属设备决定。

* **签名插件与通信安全**：插件是以 Kotlin 编写的 `.ddp` 包，基于受 ABI 门禁约束的 `plugin-api` 编译，插件包使用 Ed25519 验签，市场索引使用 ECDSA 验签。中继配对支持 CA 证书指纹固定。

* **当前待重构约束**：目前 `WorkspaceToolPolicyStore` 与 `AGENTS.md` 仍以目录路径（`cwd`）为主键，暂不允许多个 Bot 绑定同一目录；后续会将画像主键迁至 `botId`，把 `cwd` 降级为工作挂载点以支撑 Team 模式。

### 系统架构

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
        WEB["React 19 工作台与内置浏览器 (apps/web)"]
        HOST["JVM 宿主守护与 CLI (apps/host · Ktor)"]
        EL <--> WEB
        WEB <-->|"HTTP / SSE"| HOST
    end

    subgraph Core["共享 KMP 运行时"]
        RT["core/runtime · core/relay · core/runtime-api"]
        DATA["JSONL 会话 · Memory v3 (SQLite/FTS5) · Orch/Worker"]
        RT --- DATA
    end

    subgraph Relay["可选自托管中继"]
        RLY["@sora/relay (Node 24 · SQLite)"]
        PRT["@sora/protocol (跨语言线协议与测试向量)"]
        RLY --- PRT
    end

    AND --> Core
    HOST --> Core
    AND <-->|"WSS / HTTPS · CA 指纹固定"| Relay
    HOST <-->|"WSS / HTTPS · mesh-v2 单活切主"| Relay
```

### 仓库模块一览

| 路径 | 技术栈 | 职责 |
| ----- | ----- | ----- |
| [core/runtime-api/](core/runtime-api/) | Kotlin JVM | 纯契约层，隔离工具、审批、记忆与运行态接口 |
| [core/runtime/](core/runtime/) | Kotlin Multiplatform | JSONL 会话引擎、Orch 编排、Memory v3、`goal`/`job`、定时器、Skills、MCP |
| [core/relay/](core/relay/) | Kotlin Multiplatform | Relay 客户端、跨端 Bot/Worker 路由、Orch 角色机与快照切主 |
| [apps/android/](apps/android/) | Kotlin · Compose | Android 客户端、星云浮层、Alpine/proot、无线 ADB、虚拟屏、`:design`、`:plugin-api` |
| [apps/host/](apps/host/) | Kotlin · Ktor · Clikt | 桌面端 JVM 宿主守护、独立 `sora` CLI、本地 REST/SSE API 与浏览器桥接 |
| [apps/web/](apps/web/) | React 19 · TypeScript · Vite | 桌面与浏览器工作台界面、内置浏览器面板、Orch 视图与管理中心 |
| [apps/desktop/](apps/desktop/) | Electron · TypeScript | 桌面端原生窗口壳、托盘、`sora://` 深链与内置浏览器宿主 |
| [apps/relay/](apps/relay/) | Node 24 · TypeScript · SQLite | 自托管中继服务（`@sora/relay`），负责配对、路由转发、切主协调与记忆同步 |
| [packages/protocol/](packages/protocol/) | TypeScript · JSON | 线协议结构定义与跨语言 JSON 测试向量（`@sora/protocol`） |
| [plugins/](plugins/) | Kotlin · `.ddp` | 官方插件、`mcpui-demo` 示例与开发模板 |
| [docs-site/](docs-site/) | VitePress | 中英双语产品与插件 API 文档站 |

### 配套生态仓库

| 仓库 | 说明 |
| ----- | ----- |
| [Sadami3066/Sora-KotlinSDK](https://github.com/Sadami3066/Sora-KotlinSDK) | KMP 智能体核心 SDK（模型传输、Agent 循环、会话持久化与压缩） |
| [Sadami3066/Sora-Market](https://github.com/Sadami3066/Sora-Market) | ECDSA 签名的插件、技能与远程 MCP 市场目录 |
| [Sadami3066/Sora-Maven](https://github.com/Sadami3066/Sora-Maven) | 静态 Maven 制品库，承载 SDK、`plugin-api` 与 `design` |
| [Sadami3066/sora-website](https://github.com/Sadami3066/sora-website) | 产品展示站源码 |
| [Sora-Purge](https://github.com/Sadami3066/Sora-Purge) · [sysu-materials-sora](https://github.com/Sadami3066/sysu-materials-sora) | 基于 `Sora-Maven` 独立构建的第三方插件示例 |

### 在线文档与从源码构建

完整指南与插件 API 参考见 [Sora 中文文档](https://sadami3066.github.io/Sora/zh/)。

* **用户指南**：[快速开始](https://sadami3066.github.io/Sora/zh/guide/getting-started) · [Android 指南](https://sadami3066.github.io/Sora/zh/guide/android) · [桌面端指南](https://sadami3066.github.io/Sora/zh/guide/desktop) · [Orch 多端协同](https://sadami3066.github.io/Sora/zh/guide/orchestration) · [Memory v3](https://sadami3066.github.io/Sora/zh/guide/memory) · [自部署中继](https://sadami3066.github.io/Sora/zh/guide/self-hosting-relay)

* **插件开发**：[插件总览](https://sadami3066.github.io/Sora/zh/plugins/overview) · [快速上手](https://sadami3066.github.io/Sora/zh/plugins/quickstart) · [Runtime API](https://sadami3066.github.io/Sora/zh/plugins/runtime-api) · [UI 扩展](https://sadami3066.github.io/Sora/zh/plugins/ui-extensions) · [发布到市场](https://sadami3066.github.io/Sora/zh/plugins/publishing)

* **架构与开发**：[架构总览](https://sadami3066.github.io/Sora/zh/architecture/overview) · [工具执行层](https://sadami3066.github.io/Sora/zh/architecture/tool-harness) · [线协议](https://sadami3066.github.io/Sora/zh/architecture/protocol) · [参与贡献](https://sadami3066.github.io/Sora/zh/architecture/contributing)

源码开发使用 **JDK 21**、**Node.js 24+**，pnpm 版本以根目录 `package.json` 为准。构建 Android 或插件时还需要 **Android SDK 36**。

```bash
# 本地运行桌面工作台（Host + Web + Electron）
pnpm install
pnpm build:web
./scripts/gradlew-locked -Psora.hostOnly=true :apps:host:installDist --no-daemon
pnpm dev:desktop

# 运行 TypeScript 检查与测试（web / desktop / relay / protocol）
pnpm check:ts

# 本地预览文档站
pnpm dev:docs

# 运行共享核心与 Host JVM 测试（无需 Android SDK）
./scripts/gradlew-locked -Psora.hostOnly=true \
  :verifyModuleBoundaries :core:runtime:jvmTest :core:relay:jvmTest :apps:host:check
```

如需本地联调同级目录下的 `../Sora-KotlinSDK`，传入 `-Psora.localSdk=true` 或设置 `SORA_LOCAL_SDK=1`。

## 参与贡献与开源协议

* 贡献流程见 [CONTRIBUTING.md](CONTRIBUTING.md)，安全漏洞请按 [SECURITY.md](SECURITY.md) 私下报告。

* 版本变更记录见 [CHANGELOG.md](CHANGELOG.md) 与 [plugins/CHANGELOG.md](plugins/CHANGELOG.md)。

* 本仓库代码遵循 [Apache License 2.0](LICENSE) 开源，第三方组件声明见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
