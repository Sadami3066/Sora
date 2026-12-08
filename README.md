<div align="center">

<img src="docs/media/mascot.webp" width="92" alt="Sora" />

# Sora

### 把 Agent 装进你所有的设备

一个记忆，一个入口，一群各司其职的 Bot。<br />
手机、电脑、服务器连成一张网，任务落到最合适的那台设备上。

简体中文 · [English](README.en.md)

<p>
  <a href="https://github.com/Sadami3066/Sora/releases/latest"><img src="https://img.shields.io/github/v/release/Sadami3066/Sora?style=for-the-badge&logo=github&label=%E4%B8%8B%E8%BD%BD&color=2563EB" alt="下载最新版本" /></a>
  <a href="https://sadami3066.github.io/Sora/zh/"><img src="https://img.shields.io/badge/%E6%96%87%E6%A1%A3%E4%B8%8E%E6%8F%92%E4%BB%B6%20API-%E5%9C%A8%E7%BA%BF%E9%98%85%E8%AF%BB-141A24?style=for-the-badge&logo=vitepress&logoColor=white" alt="文档与插件 API" /></a>
  <a href="https://github.com/Sadami3066/Sora/stargazers"><img src="https://img.shields.io/github/stars/Sadami3066/Sora?style=for-the-badge&logo=github&label=Star&color=F59E0B" alt="Star 数" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache--2.0-2563EB?style=for-the-badge" alt="Apache-2.0" /></a>
</p>

<p>
  <img src="https://img.shields.io/badge/Android-10%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 10+" />
  <img src="https://img.shields.io/badge/%E6%A1%8C%E9%9D%A2-Windows%20%7C%20macOS%20%7C%20Linux-444F63?style=flat-square" alt="Windows、macOS、Linux" />
  <img src="https://img.shields.io/badge/%E4%B8%AD%E7%BB%A7-%E5%8F%AF%E8%87%AA%E6%89%98%E7%AE%A1-6366F1?style=flat-square" alt="中继可自托管" />
  <img src="https://img.shields.io/badge/%E6%95%B0%E6%8D%AE-%E6%9C%AC%E5%9C%B0%E4%BC%98%E5%85%88-0F766E?style=flat-square" alt="本地优先" />
</p>

[它是什么](#它是什么) · [能做什么](#能替你做什么) · [四种设备](#一个入口四种设备) · [群组](#群组把一件事拆给几个-bot) · [记忆与隐私](#记忆与隐私) · [下载](#下载安装) · [插件](#插件与生态) · [常见问题](#常见问题)

<br />

<img src="docs/media/hero-cover.webp" width="100%" alt="Sora 工作台：左边是各个 Bot，中间是对话，右边是这个 Bot 自己的文件与终端" />
<br />
<sub>同一个工作台连着你的手机、电脑和服务器。左边是各个 Bot，右边是它正在用的文件、浏览器和终端。</sub>

</div>

---

## 它是什么

Sora 不是一个网页聊天框，而是一个**装在你设备上的助手**：

- 手机上装一份，它能替你操作 App、管日程、处理文件；
- 电脑上装一份，它能读写代码、开浏览器、跑命令；
- 服务器上装一份，它就在那里 7×24 地跑长任务。

配对之后，它们共享同一份记忆。你可以直接跟 **Sora** 说话，让它判断这件事该交给哪台设备上的哪个 **Bot**；也可以直接找某个 Bot 单聊。

| 角色 | 是什么 | 打个比方 |
| --- | --- | --- |
| **你** | 说清楚要什么，偶尔拍个板 | 老板 |
| **Sora** | 你唯一的主对话：记得你，也调度所有 Bot | 秘书 |
| **Bot** | 长期存在的一个"人"，有自己的专长、脾气和工具 | 专职同事 |
| **群组** | 把几个 Bot 拉进同一个项目，共享目录和上下文 | 项目组 |

它不是什么：

- 不是"又一个 AI 聊天软件"——它真的会去动文件、开浏览器、点 App。
- 不是云端服务——没有账号，没有云端数据库，用你自己的模型 key。
- 不会替你做决定——需要你拍板时，它会把问题递回对话里。

**一个 Bot 一条连续会话**：它记得上次聊到哪、做过什么；可以随时归档重开，旧对话变成只读历史。

---

## 你会在什么时候用到它

**早上七点。** 手机在床头震了一下：今天的日程、三封需要回的邮件、昨晚没看完那篇文章的重点，已经被 Sora 合成一张卡片。你回了一句"下午的会挪到四点"，它改好日程，并提醒你别忘了告诉同事。

**上午十点。** 你在电脑前说"把这个仓库的登录 bug 修了，跑完测试告诉我"。Sora 把活派给电脑上的"代码搭子"，它读代码、改文件、跑测试；你在手机上看着进度，顺手补一句"顺便把错误提示改清楚"。

**晚上九点。** 你拍了张照片说"按这个风格做三张封面，发到小红书"。手机把图传给电脑，电脑上的"小红书运营"修图、写文案、排版；做好之后回到手机上，你确认一眼就能发。

同一件事横跨三台设备，但始终只有一个对话。

---

## 能替你做什么

### 手机上的随身助理

- **替你操作 App**：在后台虚拟屏里打开应用、找到入口、点按钮、填表单，你该干嘛干嘛。
- **管日程和琐事**：日程、待办、提醒，一句话记下来，到点提醒你；通知整理交给插件。
- **处理手机里的东西**：截图、录音、下载的文件，整理、改名、归档。
- **现场做个小工具**：说"做个每天记账的小页面"，它写完直接放到桌面。
- **开口说、随手分享**：麦克风、系统分享、长按电源唤起悬浮助手。

### 电脑上的工程搭档

- **写代码、改代码、跑测试**：读仓库、改文件、执行命令；长任务丢后台，跑完回来告诉你。
- **开浏览器办事**：查资料、填表、抓数据、登录后台；遇到验证码或付款，你可以直接接管那个浏览器标签，办完再交还给它。
- **做文档和表格**：把散落的资料整理成文档、表格、汇报大纲。
- **调度命令行工具**：你自己的脚本、CLI、构建工具，都能在终端里直接跑。

### 服务器上的常驻劳力

- **7×24 跑长任务**：数据抓取、批处理、训练、备份，断线重连后接着跑。
- **定时与长期目标**："每天早上八点发我一份简报"、"这个月把这件事推进完"，它按点回报、按轮次推进。

### 一句话，跨端分工

- 手机拍的照片 → 电脑修图 → 手机发布。
- 手机录的音 → 电脑转写整理 → 结果回到手机。
- 电脑上做好的文件 → 手机直接预览、转发。

### 群组做项目

- **开发项目**：前端、后端、测试各一个 Bot，共享同一个项目目录。
- **宣发项目**：写文案的、做图的、排期的，各干各的。
- `@` 谁谁接话，其他人不抢；每条回复、每个文件都看得到是谁做的。
- **按成员定时汇报**：谁在几点检查什么、回报给谁，可以单独设。

### 越用越懂你

- 记住你的偏好、常用的人、正在推进的事、答应过谁什么。
- 记忆可以查看、修改、回退——不是一团黑箱。
- 每个 Bot 的记忆范围可以单独设：共享记忆 / 独立记忆 / 关闭。

### 把外部服务接进来

- **插件**：高德地图、飞书、铁路 12306、滴滴、酒店预订、邮件、企业微信、小米云。
- **Skills**：把一套做法存成技能，下次一句话复用。
- **MCP**：接你自己的工具服务，支持 Streamable HTTP 与 OAuth。
- **42 家模型服务**，也可以接本地模型（Ollama / LM Studio / vLLM 等任意 OpenAI 兼容端点）。

---

## 一个入口，四种设备

| | 装什么 | 它擅长 | 什么时候用 |
| --- | --- | --- | --- |
| **手机** | Sora Android（Android 10+） | 你的眼睛和手：App、通知、相机、麦克风、定位 | 出门在外、睡前、随手记 |
| **桌面** | Sora 桌面端（Windows / macOS / Linux） | 大屏、键鼠、工程环境、浏览器 | 写代码、做文档、盯进度 |
| **命令行** | `sora` CLI | 脚本化、SSH 里直接用、接 CI | 服务器上、自动化流水线 |
| **服务器** | `sora` Host（无界面） | 不间断运行、算力 | 长任务、定时任务、数据 |

装一台就能用。想让它们互相看见，用自托管中继 **Relay** 把它们连起来——扫码配对，一条命令起服务。

桌面端每个 Bot 都有自己的一套工作台：切到哪个 Bot，右边栏就换成它的文件、浏览器和终端，不会串台。

---

## Sora、Bot、群组怎么配合

```mermaid
flowchart LR
    U["你"] --> S["Sora 主对话"]
    S --> B1["手机上的 Bot"]
    S --> B2["电脑上的 Bot"]
    S --> G["群组"]
    G --> B2
    G --> B3["服务器上的 Bot"]
    B1 --> R["结果回到同一个对话"]
    B2 --> R
    B3 --> R
```

- **Sora 是唯一的调度口**。它接你的话，判断该谁做，然后**直接**把任务发给那台设备上的那个 Bot。
- **Bot 是长期角色**。一个 Bot 一条连续会话，有自己的模型、工具、技能、记忆范围和工作目录。
- **群组是并行的线**。几个 Bot 在同一个项目目录里干活，各自输出，结果汇总在群里。
- 不管走哪条路，进展和产物都回到你说话的那个对话里。

---

## 五分钟开始

**1. 装一个 Sora**
手机装 APK；电脑装桌面端。只有一个设备也能用。

**2. 配一个模型**
设置里填 API Key 或走 OAuth；也可以用本地模型。填完就能开始聊。

**3. 建第一个 Bot**
给三个现成方向，照着改就行：

- **资料整理**：读文件、提炼要点、出笔记和小测。
- **代码搭子**：读仓库、改代码、跑测试。
- **小红书运营**：写文案、改图、排版发布。

**4. 想连第二台设备？**
在任意一台起 Relay（或用 Docker），另一台扫码配对。配对之后，你在手机上就能把活派给电脑。

**5. 想让它自己跑？**
给它一个定时任务或长期目标，它会按点回报、按轮次推进。

细节看[快速开始](https://sadami3066.github.io/Sora/zh/guide/getting-started)。

---

## 界面

### 桌面端

<table>
<tr>
<td width="33%" valign="top">
<img src="docs/media/screenshots/desktop-bot.webp" width="100%" alt="一个 Bot 的对话：工具调用与产物" />
<br />
<sub><b>每个 Bot 有自己的对话</b><br />工具做了什么、产物在哪，都摊开给你看</sub>
</td>
<td width="33%" valign="top">
<img src="docs/media/screenshots/desktop-group.webp" width="100%" alt="群组里多个 Bot 并行回复" />
<br />
<sub><b>群组里 @ 一下就有人接</b><br />几个 Bot 在同一个项目里协作，回话按队列排</sub>
</td>
<td width="34%" valign="top">
<img src="docs/media/screenshots/desktop-terminal.webp" width="100%" alt="右侧栏里的远程终端" />
<br />
<sub><b>远程终端</b><br />在电脑上直接开另一台设备的 shell</sub>
</td>
</tr>
</table>

### Android

<table>
<tr>
<td align="center" width="25%">
<img src="docs/media/screenshots/android-group.jpg" width="100%" alt="移动端群组" />
<br />
<sub><b>手机上也能开群组</b><br />@ 指定端 Bot 并行干活</sub>
</td>
<td align="center" width="25%">
<img src="docs/media/screenshots/android-virtual-screen.jpg" width="100%" alt="后台虚拟屏操作 App" />
<br />
<sub><b>替你操作 App</b><br />后台虚拟屏里点、填、滑</sub>
</td>
<td align="center" width="25%">
<img src="docs/media/screenshots/android-plugins.jpg" width="100%" alt="签名插件市场" />
<br />
<sub><b>签名插件</b><br />高德、飞书、12306、滴滴、酒店、邮件</sub>
</td>
<td align="center" width="25%">
<img src="docs/media/screenshots/android-home.jpg" width="100%" alt="Android 主界面" />
<br />
<sub><b>随时能说话</b><br />主界面、悬浮助手、长按电源</sub>
</td>
</tr>
</table>

---

## 群组：把一件事拆给几个 Bot

一个群组就是一个项目：一个共享工作目录，一群来自不同设备的 Bot。

- **共享目录**：群里的 Bot 读写同一个项目目录，交接不用来回发文件。
- **`@` 定向**：`@前端` 就前端接，其他人不抢话；不点名时全组都收到，各自回。
- **并行输出**：几个 Bot 同时干活，进度各自流式回传。
- **附件与产物**：图片、文档、生成的报告，群里直接预览和下载。
- **按成员定时**：给某个成员设"每天九点检查一次"，它自己汇报。
- **交给 Sora 统筹**：把整件事丢给 Sora，它按角色分工、催进度、汇总结果。

---

## 记忆与隐私

### 它记住什么

- 你的偏好和习惯（说话方式、常用工具、不喜欢的做法）；
- 重要的人：家人、同事、合作方，以及你和他们的关系；
- 正在推进的事和答应过的承诺；
- 过去的结论：做过什么、结果如何、下次别再踩哪个坑。

记忆存在本地的 SQLite 里，后台会定期整理（合并重复、归档过期、补上遗漏）。你可以随时打开看、改、退回上一步。

### 数据在哪里

| 内容 | 位置 |
| --- | --- |
| 每个 Bot 的工作区 | `~/.sora/bots/<id>/workspace` |
| 对话记录 | 每个 Bot 一条 JSONL 会话，本机保存 |
| 长期记忆 | `~/.sora/memory/memory.db` |
| 群组、定时、技能、MCP | `~/.sora/groups`、`timers`、`skills`、`mcp.json` |

### 什么会离开你的设备

- 发给**你自己配置的模型服务商**的对话上下文与工具结果；
- 你主动启用的**插件与 MCP** 自己请求的内容；
- 走 Relay 时，中继只做加密转发，不保存你的对话内容。

没有账号体系，没有日活统计，没有遥测上报。

### 边界（说清楚，不粉饰）

- 模型推理需要联网；想完全离线，得自己接本地模型。
- 手机上的 Alpine 环境是用户态容器，不是安全沙箱；Root 档会调用系统 root。
- 插件经过签名校验，但请只装市场或你信任的来源。
- 远程终端等于把 shell 交给能连上你设备的人，配对要谨慎。
- 文件读取和交付有路径沙箱，会拦住 `.ssh`、`.git` 这类目录。

---

## 下载安装

前往 [GitHub Releases](https://github.com/Sadami3066/Sora/releases/latest) 下载对应平台的正式制品，同页附带 `SHA256SUMS.txt` 校验文件。

| 平台 | 制品 | 要求 |
| --- | --- | --- |
| Android | 官方签名通用 `.apk` | Android 10+（内置 Alpine 需 `arm64-v8a`） |
| Windows | `*-setup.exe` / `*-portable.exe` | Windows 10/11（`x64`） |
| macOS | `.dmg` / `.zip`（`arm64` / `x64`） | macOS 12+ |
| Linux | `AppImage` / `.deb` / `.rpm` / `.tar.gz` | Linux `x86-64` |
| 命令行 Host | `sora-host-<version>-<platform>.tar.gz` / `.zip` | 内置精简 JVM |
| 自托管中继 | `ghcr.io/sadami3066/sora-relay:latest` 或源码包 | 容器需 `x86-64`；源码需 Node.js 24+ |

<details>
<summary>展开：自建中继（Relay）与旧版本升级</summary>

1. Docker 起一个中继（公网部署请按[自部署指南](https://sadami3066.github.io/Sora/zh/guide/self-hosting-relay)配 TLS）：

```bash
docker run -d --name sora-relay \
  -p 8443:8443 -v sora-relay-data:/data \
  ghcr.io/sadami3066/sora-relay:latest
```

2. 或者从源码起（自动签发局域网证书并输出配对二维码）：

```bash
pnpm install
./apps/relay/scripts/dev-relay.sh
```

- 从早期 Android 包升级，请看[安装与升级说明](https://sadami3066.github.io/Sora/zh/guide/getting-started#在-android-上安装)。

</details>

---

## 插件与生态

Sora 的能力可以继续长：

- **`.ddp` 插件**：装进 App 的小程序包，能加工具、加技能、加界面卡片。经过 Ed25519 签名校验，市场目录用 ECDSA 签名。
- **官方插件**：高德、飞书、12306、滴滴、酒店、邮件、企业微信、小米云，共 9 个。
- **Skills**：一套提示词 + 工具 + 流程，打包成技能，跨 Bot 复用。
- **MCP**：接你自己的服务，按 Bot 授权。
- **模型**：42 家内置服务商，随时换；也能接本地模型。

想自己写插件，从[插件开发文档](https://sadami3066.github.io/Sora/zh/plugins/overview)开始。

配套仓库：[Sora-KotlinSDK](https://github.com/Sadami3066/Sora-KotlinSDK)（智能体核心 SDK）· [Sora-Market](https://github.com/Sadami3066/Sora-Market)（签名市场目录）· [Sora-Maven](https://github.com/Sadami3066/Sora-Maven)（Maven 制品库）。

---

## 正在路上

以下是方向，**还没做**，先写在这里免得你以为是现成功能：

- **在 IM 里找它**：微信、飞书、Telegram 里直接给 Sora 发消息，不用打开 App。
- **知道你现在什么状态**：手机通知、手表的运动和睡眠、设备上正在用的应用，决定它什么时候该出声、什么时候该等着。
- **它先开口**：发现你答应的事要到期了、服务器出问题了，主动来找你。

---

## 常见问题

**要注册账号吗？**
不用。装好、填自己的模型 key 就能用。

**一定要有服务器或中继吗？**
不用。单机就是完整功能；要跨设备才需要 Relay，可以自己一条命令起。

**我的对话会被上传吗？**
对话存在本机。只有发给模型服务商的上下文会离开设备，发给谁由你决定。

**用哪个模型？**
42 家内置服务商任选，也可以接本地模型。每个 Bot 可以有自己的默认模型和思考强度。

**手机上到底能干什么？**
操作 App、管日程、处理文件、做小工具、语音对话。不需要 root；要更深的能力可以开 Root 档。

**支持 iOS 吗？**
目前是 Android、Windows、macOS、Linux，加命令行。iOS 还没有。

**插件安全吗？**
插件有签名校验，安装时会验证；但请只装市场或你信任的来源。插件跑在 App 进程内。

**它会不会乱动我的东西？**
权限按档位给，敏感目录有拦截；浏览器、终端、手机界面都可以随时由你接管。

**多台设备怎么连？**
一台起 Relay，另一台扫码配对。配对后设备互相可见，可以互相派活、浏览文件、开终端。

**数据存在哪，怎么备份？**
都在 `~/.sora`，拷走这个目录就是完整备份。

---

## 社区

<table>
<tr>
<td width="200" align="center">
<img src="docs/media/wechat-group-qr.jpg" width="168" alt="Sora 微信交流群二维码" />
<br />
<sub><b>微信交流群</b></sub>
</td>
<td valign="middle">

- **微信交流群**：扫码进来聊玩法、报问题、提需求。
- **LINUX DO**：项目的开发与推广灵感来自 [LINUX DO](https://linux.do) 社区，欢迎去那边讨论。
- **文档**：[中文文档站](https://sadami3066.github.io/Sora/zh/) · [插件 API](https://sadami3066.github.io/Sora/zh/plugins/overview) · [架构总览](https://sadami3066.github.io/Sora/zh/architecture/overview)

</td>
</tr>
</table>

<p align="center">
  <img src="docs/media/star-history.svg" alt="Sora Star 增长曲线" width="720" />
</p>

---

## 参与贡献与开源协议

- 贡献流程见 [CONTRIBUTING.md](CONTRIBUTING.md)；安全问题请按 [SECURITY.md](SECURITY.md) 私下报告。
- 版本变更见 [CHANGELOG.md](CHANGELOG.md) 与 [plugins/CHANGELOG.md](plugins/CHANGELOG.md)。
- 基于 [Apache License 2.0](LICENSE) 开源，第三方组件声明见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

---

<details>
<summary>技术细节：架构、模块与从源码构建</summary>

### 运行时拓扑

```mermaid
flowchart LR
    subgraph Client["客户端"]
        AND["Android (Compose)"]
        DESK["桌面端 (Electron + React)"]
        CLI["sora CLI"]
    end

    subgraph Host["JVM 宿主 (apps/host · Ktor)"]
        API["HTTP / SSE · Bot / 群组 / 终端"]
    end

    subgraph Core["共享 KMP 运行时"]
        RT["core/runtime · 会话 / 记忆 / 定时 / 群组"]
        RELAYC["core/relay · 跨端派发 / fs / 终端"]
    end

    subgraph Relay["可选自托管中继"]
        RLY["@sora/relay (Node 24 · SQLite)"]
        PROTO["@sora/protocol · 89 个方法"]
    end

    AND --> RT
    DESK <--> API
    CLI --> API
    API --> RT
    RT --> RELAYC
    AND <-->|"WSS · CA 指纹固定"| RLY
    RELAYC <-->|"WSS · bot.dispatch / group.* / fs.* / terminal.*"| RLY
    RLY --- PROTO
```

### 仓库模块

| 路径 | 技术栈 | 职责 |
| --- | --- | --- |
| `core/runtime-api/` | Kotlin JVM | 纯契约层：工具、记忆、运行态接口 |
| `core/runtime/` | Kotlin Multiplatform | JSONL 会话引擎、Sora/群组编排、Memory v3、`goal`/`job`、定时器、Skills、MCP |
| `core/relay/` | Kotlin Multiplatform | Relay 客户端、跨端 Bot/群组路由、远程终端流、产物传输与切主 |
| `apps/android/` | Kotlin · Compose | Android 客户端、悬浮助手、Alpine/proot、无线 ADB、虚拟屏、`:design`、`:plugin-api` |
| `apps/host/` | Kotlin · Ktor · Clikt | JVM 宿主、`sora` CLI、REST/SSE API、PTY 与浏览器桥接 |
| `apps/web/` | React 19 · TypeScript · Vite | 桌面与 Web 工作台、per-Bot 侧边面板、群组视图 |
| `apps/desktop/` | Electron · TypeScript | 原生窗口壳、托盘、`sora://` 深链、多作用域浏览器宿主 |
| `apps/relay/` | Node.js 24 · TypeScript · SQLite | 自托管中继：配对、路由、切主、记忆同步 |
| `packages/protocol/` | TypeScript | Relay 线协议与跨语言测试向量（89 方法，`PROTOCOL_VERSION=2`） |
| `plugins/` | Kotlin · `.ddp` | 官方插件、`mcpui-demo` 示例与模板 |
| `docs-site/` | VitePress | 中英双语文档与插件 API |

### 从源码运行

需要 **JDK 21**（构建 Android 或插件还要 **Android SDK 36**）、**Node.js 24+** 和根目录 `package.json` 指定的 **pnpm**。

```bash
# 桌面端工作台（Host + Web + Electron）
pnpm install
pnpm build:web
./scripts/gradlew-locked -Psora.hostOnly=true :apps:host:installDist --no-daemon
pnpm dev:desktop

# TypeScript 类型检查与测试
pnpm check:ts

# 共享核心与 Host 测试（无需 Android SDK）
./scripts/gradlew-locked -Psora.hostOnly=true \
  :verifyModuleBoundaries :core:runtime:jvmTest :core:relay:jvmTest :apps:host:check

# 本地预览文档站
pnpm dev:docs
```

联调同级目录的 `../Sora-KotlinSDK` 时，传 `-Psora.localSdk=true` 或设 `SORA_LOCAL_SDK=1`。

</details>
