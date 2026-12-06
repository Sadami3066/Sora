---
layout: home
title: Sora · 开源、本地优先的跨设备 Personal Super Agent
titleTemplate: false
description: 专职单会话 Bot、跨设备多端群组、Per-Bot 独立桌面工作台与远程流式终端，以及原生 Android 自动化生态。

hero:
  name: Sora
  text: 开源、本地优先的跨设备 Personal Super Agent
  tagline: 专职 Bot · 跨端群组协作 · Per-Bot 独立工作台与远程终端 · 原生 Android 虚拟屏与插件生态
  image:
    src: /mascot.webp
    alt: Sora 吉祥物
  actions:
    - theme: brand
      text: 下载 v0.1.3
      link: https://github.com/Sadami3066/Sora/releases/latest
    - theme: alt
      text: 快速开始
      link: /zh/guide/getting-started
    - theme: alt
      text: 架构博客
      link: https://milous.me/blog/#post/sora-personal-super-agent

features:
  - title: Personal · Memory v3 与单会话 Bot
    details: 对话以 JSONL 保存于本地，Memory v3 基于 SQLite + FTS5 并保留可撤回活动日志。每个 Bot 维护一条连续主会话，支持快照归档回溯与自定义工作目录。
    link: /zh/guide/memory
    linkText: 了解 Memory v3
  - title: Super · 跨端群组与 Relay v2 互联
    details: 将手机、PC 与 Linux 服务器 Bot 拉入同一群组以 @ 定向协作，支持目标定时汇报、跨端文件产物统一交付（present）与 mesh-v2 单活切主。
    link: /zh/guide/orchestration
    linkText: 了解多端协同
  - title: Agent · 独立工作台与原生 Android
    details: 桌面端按会话完全隔离右边栏文件树、Diff、可接管浏览器标签与本地/远程流式终端。Android 端提供星云浮层、Alpine proot、后台虚拟屏、Miniapp 与签名插件。
    link: /zh/guide/desktop
    linkText: 了解桌面与移动端
---

## 界面全景

<div class="sora-showcase-hero">
  <figure class="sora-shot">
    <img src="/screenshots/hero-desktop-browser.jpg" alt="Sora 桌面端多端侧边栏与内置可接管浏览器" loading="lazy" />
    <figcaption>多端统一设备列表 + Per-Bot 桌面工作台与实时可接管内置浏览器</figcaption>
  </figure>
</div>

<div class="sora-showcase-desktop">
  <figure class="sora-shot">
    <img src="/screenshots/desktop-group-dark.jpg" alt="Sora 桌面端跨设备群组协作" loading="lazy" />
    <figcaption>跨设备多 Bot 群组——同一对话内联动手机端与 PC 端并行响应</figcaption>
  </figure>
  <figure class="sora-shot">
    <img src="/screenshots/desktop-bot-dark.jpg" alt="Sora 桌面端专职远端服务器 Bot 视图" loading="lazy" />
    <figcaption>Per-Bot 作用域隔离——每个 Bot 拥有独立的文件树、浏览器与本地/远程终端</figcaption>
  </figure>
</div>

### Android 原生端截图

<div class="sora-showcase-mobile">
  <figure class="sora-shot">
    <img src="/screenshots/android-drawer.jpg" alt="Sora Android 多设备侧边抽屉" loading="lazy" />
    <figcaption>多设备抽屉——在线状态一目了然</figcaption>
  </figure>
  <figure class="sora-shot">
    <img src="/screenshots/android-group.jpg" alt="Sora Android 跨端群组协作" loading="lazy" />
    <figcaption>移动端群聊——@ 指定端并行处理</figcaption>
  </figure>
  <figure class="sora-shot">
    <img src="/screenshots/android-home.jpg" alt="Sora Android 主界面" loading="lazy" />
    <figcaption>极简主界面与自定义头像</figcaption>
  </figure>
  <figure class="sora-shot">
    <img src="/screenshots/android-virtual-screen.jpg" alt="Sora Android 后台虚拟屏自动化" loading="lazy" />
    <figcaption>后台虚拟屏——离屏操作 App</figcaption>
  </figure>
</div>

<div class="sora-showcase-mobile">
  <figure class="sora-shot">
    <img src="/screenshots/android-miniapp.jpg" alt="Sora Android 对话即时生成小程序" loading="lazy" />
    <figcaption>Miniapp——对话现场生成小工具</figcaption>
  </figure>
  <figure class="sora-shot">
    <img src="/screenshots/android-skills.jpg" alt="Sora Android Skills 市场" loading="lazy" />
    <figcaption>Skills 技能市场与按 Bot 授权</figcaption>
  </figure>
  <figure class="sora-shot">
    <img src="/screenshots/android-plugins.jpg" alt="Sora Android 签名插件市场" loading="lazy" />
    <figcaption>签名 .ddp 插件——地图、飞书、铁路、打车等</figcaption>
  </figure>
  <figure class="sora-shot">
    <img src="/screenshots/android-mesh.jpg" alt="Sora Android Relay v2 多端互联" loading="lazy" />
    <figcaption>Relay v2 网格——扫码配对与记忆同步</figcaption>
  </figure>
</div>

## 一套系统，三端协同

- **Android 原生端**：系统助手唤出星云浮层（Nebula Aura），内置 Alpine Linux（`proot`）工作区，支持无线调试与 Root 权限、后台虚拟屏操作 App、现场制作桌面 Miniapp 及 Ed25519 签名插件，详见 [Android 指南](/zh/guide/android)。
- **桌面端与 CLI**：按会话完全隔离的右边栏（文件树与代码 Diff、Git Worktree、本地与远程流式 PTY 终端、可随时接管的内置浏览器），独立 Host 发布包自带 JVM，详见[桌面端指南](/zh/guide/desktop)。
- **自托管 Relay v2**：可选自托管中继支持稳定设备身份（`installId`）、`mesh-v2` 无感切主、Memory v3 增量同步及统一远程 `present` 交付传输，详见[自部署中继](/zh/guide/self-hosting-relay)。

## 数据与隐私

单机配置任意 42+ 支持的模型服务后即可开箱使用。会话与 Memory v3 默认全部保存在本地，Sora 不内置日活统计或遥测上报；外部模型仅接收推理必需上下文，Relay 仅转发配对设备间的加密帧、附件分片与记忆同步。

## 环境要求

| 组件 | 要求 |
| --- | --- |
| Android 客户端 | Android 10 或更新版本（内置 Alpine Linux 需 `arm64-v8a`） |
| 桌面客户端 | Windows 10/11（`x64`）、macOS 12+（Apple 芯片或 Intel）或 Linux `x86-64` |
| 独立 Host CLI | 对应系统与架构的发布包，内置 JVM |
| 模型访问 | 42+ 内置服务商 API Key、OAuth 账号，或兼容 OpenAI API 的自定义 / 本地端点 |
| 自托管中继（可选） | Linux `x86-64` 容器镜像或 Node.js 24+，需要持久化目录与公网 TLS |
| 源码开发 | JDK 21、Node.js 24+ 与根目录 `package.json` 指定的 pnpm（Android/插件还需 Android SDK 36） |

安装包与 `SHA256SUMS.txt` 见 [GitHub Releases](https://github.com/Sadami3066/Sora/releases/latest)。技术底层设计也可参考[架构总览](/zh/architecture/overview)与 [Milous 技术架构博客](https://milous.me/blog/#post/sora-personal-super-agent)。

## 从源码运行

```bash
# 本地桌面工作台
pnpm install
pnpm build:web
./scripts/gradlew-locked -Psora.hostOnly=true :apps:host:installDist --no-daemon
pnpm dev:desktop
```

```bash
# 可选的局域网中继，输出配对二维码链接
pnpm install
./apps/relay/scripts/dev-relay.sh
```

## 社区与致谢

<div style="display:flex;align-items:center;gap:20px;flex-wrap:wrap;margin:16px 0;">
  <img src="/wechat-group-qr.jpg" alt="Sora 微信交流群二维码" width="140" style="border-radius:12px;border:1px solid var(--vp-c-divider);" />
  <div>
    <p>欢迎扫码加入 <strong>Sora 微信交流群</strong>，一起交流多端互联玩法、插件开发与使用反馈。</p>
    <p>本项目的开发与推广灵感离不开 <a href="https://linux.do">LINUX DO</a> 社区的支持与启发。</p>
  </div>
</div>
