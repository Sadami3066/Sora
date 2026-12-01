---
layout: home
title: Sora · 开源、本地优先的跨设备 Personal Super Agent
titleTemplate: false
description: Sora 将 Personal Agent、Coding Agent 与 Super Agent 结合起来，运行在你自己的 Android 手机、电脑和独立 Host 上。

hero:
  name: Sora
  text: 开源、本地优先的跨设备 Personal Super Agent
  tagline: 运行在你自己的 Android 手机与电脑上，把专职 Bot 与多端总控收进同一套体验。
  image:
    src: /mascot.webp
    alt: Sora 吉祥物
  actions:
    - theme: brand
      text: 下载 Sora
      link: https://github.com/Sadami3066/Sora/releases/latest
    - theme: alt
      text: 快速开始
      link: /zh/guide/getting-started

features:
  - title: Personal · 从本地上下文了解你
    details: 对话、工作区和长期记忆默认保存在设备上。你可以查看和编辑记忆，也可以单独设置每个 Bot 的记忆范围。
    link: /zh/guide/memory
    linkText: 了解本地记忆
  - title: Super · 在一个对话里分派任务
    details: Orch 可以直接回答简单问题，也能把工作交给本机或已配对设备上的 Worker。任务运行时可以补充要求，进展和结果会回到对话。
    link: /zh/guide/orchestration
    linkText: 了解 Orch
  - title: Agent · 在自己的设备上做事
    details: 在桌面处理文件、代码、终端和网页。在 Android 上用系统助手、Linux 环境、虚拟屏和按需安装的插件处理手边的事。
---

## 界面一览

<div class="sora-showcase-desktop">
  <figure class="sora-shot">
    <img src="/screenshots/desktop-workbench-light.png" alt="Sora 桌面端 Bot 的对话和任务清单" loading="lazy" />
    <figcaption>桌面工作台里的 Bot 对话与任务进展</figcaption>
  </figure>
  <figure class="sora-shot">
    <img src="/screenshots/desktop-orch-dark.png" alt="Sora 的 Orch 对话和跨设备任务列表" loading="lazy" />
    <figcaption>Orch 对话与本机、远程任务列表</figcaption>
  </figure>
</div>

### Android 截图

<div class="sora-showcase-mobile">
  <figure class="sora-shot">
    <img src="/screenshots/android-home-light.png" alt="Sora Android 主界面" loading="lazy" />
    <figcaption>Android 主界面</figcaption>
  </figure>
  <figure class="sora-shot">
    <img src="/screenshots/android-market-light.png" alt="Sora Android 插件市场" loading="lazy" />
    <figcaption>Android 插件市场</figcaption>
  </figure>
  <figure class="sora-shot">
    <img src="/screenshots/android-basetools-light.png" alt="Sora Android 的 Bot 工具权限设置" loading="lazy" />
    <figcaption>Bot 的基础工具权限</figcaption>
  </figure>
</div>

## 从 Bot 到 Orch

**Bot** 是一个可以反复使用的专职助手，有自己的指令、工具、工作区和会话。你可以在手机上用资料 Bot 整理分享来的文件，也可以在电脑上用项目 Bot 查看改动。

**Orch** 是独立的协调入口，可以在本机分派任务。需要跨端时，先[部署中继并配对设备](/zh/guide/self-hosting-relay)。例如，出门后从手机上的 Orch 把核对项目改动的任务交给在线电脑，工作在电脑上执行，摘要回到手机。

已配对且在线的设备可以双向分派。你也可以在电脑上把查 App 的任务派给 Android 手机，或把编译和长时间运行的脚本派给另一台电脑。

## 各端能做什么

- **Android** 支持从系统助手唤起浮层、接收分享、使用内置 Alpine Linux 工作区。配对无线调试后，可以用屏幕工具操作应用，也可以把支持的任务放到后台虚拟屏。已有 Root 权限的设备可启用 Root 环境。还可以安装签名插件，在对话里制作小程序。详见 [Android 指南](/zh/guide/android)。
- **桌面端与 CLI** 可以在对话旁看项目文件和 Diff、管理 Git 工作树、打开终端或接管内置浏览器。独立 Host 发布包自带 JVM，可以从命令行运行或提供本地 Web 界面。详见[桌面端指南](/zh/guide/desktop)。

## 数据与权限

单台设备配置模型后就能使用。个人记忆默认保存在本机，可以在记忆面板中查看和编辑。Sora 本身不内置日活统计或遥测上报。外部模型会收到推理所需的上下文，联网工具向所连接的服务发出请求。配对设备可以通过自托管中继转发任务、传输附件和同步记忆。访问共享存储或操作其他 App 时，需要授予相应权限。

## 项目进展

当前版本提供 **Bot** 和 **Orch**。下面是计划中的能力。

- **Team** 让不同角色的 Bot 在同一个项目中分工。
- **Inbox / Ticket** 接收邮件、即时消息或项目动态，把需要跟进的事项交给 Orch。
- **实时状态服务** 在授权后读取可穿戴设备的状态，用于早报和活动后提醒。设备发出异常信号时，Sora 会先问你是否需要联系急救服务，并在你确认后协助联系。

## 环境要求

| 组件 | 要求 |
| --- | --- |
| Android 客户端 | Android 10 或更新版本。内置 Alpine Linux 环境需要 `arm64-v8a`。 |
| 桌面客户端 | Windows 10/11（x64）、macOS 12+（Apple 芯片或 Intel）或 Linux x86-64。 |
| 独立 Host | 对应系统与架构的发布包，内置 JVM。 |
| 模型访问 | 支持的服务商 API Key、OAuth 账号，或兼容 OpenAI API 的自定义端点。 |
| 自托管中继（可选） | Linux x86-64 容器镜像，或 Node.js 24+。需要持久化数据目录，公网部署需配置 TLS。 |
| 源码开发 | JDK 21、Node.js 24+。pnpm 以仓库 `package.json` 为准。构建 Android 或插件时需要 Android SDK 36。 |

安装包及 SHA-256 校验文件见 [GitHub Releases](https://github.com/Sadami3066/Sora/releases/latest)。装好后按[快速开始](/zh/guide/getting-started)连接模型，发出第一个任务。

## 从源码运行

```bash
# 本地桌面工作台
pnpm install
pnpm build:web
./scripts/gradlew-locked -Psora.hostOnly=true :apps:host:installDist --no-daemon
pnpm dev:desktop
```

```bash
# 可选的局域网中继，输出配对链接
pnpm install
./apps/relay/scripts/dev-relay.sh
```

## 开发与扩展

- [插件开发](/zh/plugins/overview)介绍 Android 签名插件的开发与分发。
- [架构总览](/zh/architecture/overview)介绍共享运行时、设备如何互联，以及 Orch 的协调和执行分工。
