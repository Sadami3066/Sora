---
layout: home
title: Sora · 把 Agent 装进你所有的设备
titleTemplate: false
description: 一个记忆，一个入口，一群各司其职的 Bot。手机、电脑、服务器连成一张网，任务落到最合适的那台设备上。

hero:
  name: Sora
  text: 把 Agent 装进你所有的设备
  tagline: 一个记忆，一个入口，一群各司其职的 Bot。手机、电脑、服务器连成一张网。
  image:
    src: /mascot.webp
    alt: Sora 吉祥物
  actions:
    - theme: brand
      text: 下载
      link: https://github.com/Sadami3066/Sora/releases/latest
    - theme: alt
      text: 五分钟上手
      link: /zh/guide/getting-started
    - theme: alt
      text: 架构总览
      link: /zh/architecture/overview
---

<div class="sora-landing-cards">

<div class="sora-landing-card">
  <span class="sora-landing-kicker">Memory v3</span>
  <h3>一个记忆</h3>
  <p>对话、人物、时间线和还没做完的事，都在一个本地 SQLite 里：能全文检索，按实体关系串起来，后台自己整理。你可以翻看、修改、回退，换设备还是同一份。</p>

[了解 Memory v3 →](/zh/guide/memory)

</div>

<div class="sora-landing-card">
  <span class="sora-landing-kicker">Sora 主对话</span>
  <h3>一个入口</h3>
  <p>你只跟 Sora 说话。它判断这件事该哪台设备上的哪个 Bot 做，直接派过去——中间没有要配置的层，开始之前也没有要点的确认。</p>

[看任务怎么派发 →](/zh/guide/orchestration)

</div>

<div class="sora-landing-card">
  <span class="sora-landing-kicker">Bot 与群组</span>
  <h3>一群 Bot</h3>
  <p>每个 Bot 一条连续主会话，有自己的 AGENTS.md、默认模型与思考等级、工作目录、Skills/MCP 白名单和记忆范围。把几个拉进同一个群组，它们共用目录、同时回话。</p>

[看 Bot 与工作台 →](/zh/guide/desktop)

</div>

</div>

## 它替你做什么

同一种玩法，落在六个地方：你说要什么，活儿交给离问题最近的那台设备。

<div class="sora-landing-scenes">

<div class="sora-landing-scene">
  <h3>在手机上</h3>
  <p>你说话，它替你操作 App，而且是在后台做，不占你的屏幕。</p>
  <ul>
    <li>「在虚拟屏上打开外卖 App，把常点的那份下到公司地址。」</li>
    <li>「把同事刚发在群里的报销单据存进这个月的文件夹。」</li>
  </ul>
</div>

<div class="sora-landing-scene">
  <h3>在电脑上</h3>
  <p>右边栏就是它的工作现场：文件树、代码与 Diff、终端页、能接管也能还给你的浏览器。</p>
  <ul>
    <li>「把这个仓库拉下来跑一遍测试，告诉我构建为什么挂。」</li>
    <li>「打开这个页面，把价格表抄进我已经打开的表格里。」</li>
  </ul>
</div>

<div class="sora-landing-scene">
  <h3>在服务器上</h3>
  <p>Bot 常驻在机器上，没人看着的时候也把长活干完。</p>
  <ul>
    <li>「每天凌晨两点把日志按错误类型归类，八点把汇总发我。」</li>
    <li>「磁盘过 80% 就清掉 30 天前的构建缓存，告诉我删了什么。」</li>
  </ul>
</div>

<div class="sora-landing-scene">
  <h3>跨端一条任务</h3>
  <p>在手机上开口，活落给合适的那台设备，结果回到你正在看的那块屏幕。</p>
  <ul>
    <li>「让服务器把这个 APK 编出来。」编好的文件直接出现在手机这个对话里。</li>
    <li>「先在电脑上起个头。」出门后用手机接着看同一段输出和同一批文件。</li>
  </ul>
</div>

<div class="sora-landing-scene">
  <h3>群组做项目</h3>
  <p>几个 Bot 进同一个项目，共享工作目录，@ 谁谁上。回话并行流式，顺序按队列来。</p>
  <ul>
    <li>「前端 Bot 重做设置页，测试 Bot 跑验收，Sora 给我一份差异汇总。」</li>
    <li>「@服务器Bot 部署，@手机Bot 在真机上点一遍，两个都在这个群里报结果。」</li>
  </ul>
</div>

<div class="sora-landing-scene">
  <h3>定时与长期目标</h3>
  <p>把活排进日程，让它自己往前走；你要的是结果，不是一张待办清单。</p>
  <ul>
    <li>「每周一早上九点，把上周的提交整理成一页周报。」</li>
    <li>「这个季度每天记一句进展，月底给我一条时间线。」</li>
  </ul>
</div>

</div>

## 三台设备，一条任务

<figure class="sora-landing-shot sora-landing-shot-hero">

![Sora 桌面端：左侧设备列表、中间 Bot 对话、右侧该 Bot 的独立边栏](/screenshots/desktop-hero.webp)

<figcaption>一个窗口：左边是你的群组与 Bot，中间是对话，右边是这个 Bot 自己的文件、Diff、终端和浏览器。</figcaption>

</figure>

- **同一件事，换台机器做。** 在手机上开口，让服务器跑，文件回到手机上——不管从哪台设备发起，派发和产物回填都走同一条路。
- **同一个记忆跟着你走。** 一个 Bot 只有一条连续会话：手机、电脑、服务器看到的是同一份上下文，通过你自己的 Relay 增量同步。
- **每台设备只拿到它该有的。** 手机上是 App 和你开的那一档 ADB，电脑上是文件、Diff 和终端，服务器上是常驻的长任务。

<div class="sora-landing-phones">

<figure class="sora-landing-shot">

![Sora Android 主界面上的 Bot 列表](/screenshots/android-home.jpg)

<figcaption>打开就是你的 Bot——Home Bot，加上你自己建的那些。</figcaption>

</figure>

<figure class="sora-landing-shot">

![Sora Android 上的群组，多个 Bot 同时回话](/screenshots/android-group.jpg)

<figcaption>同一个群组在手机上：几个 Bot 一起，@ 指定谁答，回话并行。</figcaption>

</figure>

<figure class="sora-landing-shot">

![Sora Android 在后台虚拟屏上操作 App](/screenshots/android-virtual-screen.jpg)

<figcaption>它在后台虚拟屏上操作 App，你的前台还是你的。</figcaption>

</figure>

</div>

## Sora、Bot、群组

<figure class="sora-landing-diagram-wrap">
<svg class="sora-landing-diagram" viewBox="0 0 1080 330" role="img" aria-label="Sora 直接派发任务给 Bot，或通过群组把几个 Bot 放进同一个项目">
  <rect class="sora-landing-diagram-tier-1" x="330" y="8" width="240" height="58" rx="14" />
  <text class="sora-landing-diagram-label" x="450" y="34" text-anchor="middle">Sora</text>
  <text class="sora-landing-diagram-sub" x="450" y="52" text-anchor="middle">主对话 · 派发任务</text>

  <path class="sora-landing-diagram-line" d="M450 66 L450 104" />
  <path class="sora-landing-diagram-arrow" d="M445 100 L450 108 L455 100" />

  <rect class="sora-landing-diagram-tier-2" x="250" y="112" width="400" height="58" rx="14" />
  <text class="sora-landing-diagram-label" x="450" y="138" text-anchor="middle">群组 Group</text>
  <text class="sora-landing-diagram-sub" x="450" y="156" text-anchor="middle">共享工作目录 · @ 定向 · 并行输出</text>

  <path class="sora-landing-diagram-line" d="M450 170 L450 200" />
  <path class="sora-landing-diagram-line" d="M160 200 L740 200" />
  <path class="sora-landing-diagram-line" d="M160 200 L160 230" />
  <path class="sora-landing-diagram-line" d="M450 200 L450 230" />
  <path class="sora-landing-diagram-line" d="M740 200 L740 230" />
  <path class="sora-landing-diagram-arrow" d="M155 226 L160 234 L165 226" />
  <path class="sora-landing-diagram-arrow" d="M445 226 L450 234 L455 226" />
  <path class="sora-landing-diagram-arrow" d="M735 226 L740 234 L745 226" />

  <rect class="sora-landing-diagram-tier-3" x="40" y="240" width="240" height="72" rx="14" />
  <text class="sora-landing-diagram-label" x="160" y="268" text-anchor="middle">Bot · 手机</text>
  <text class="sora-landing-diagram-sub" x="160" y="286" text-anchor="middle">App、ADB 分档、Miniapp</text>
  <text class="sora-landing-diagram-sub" x="160" y="302" text-anchor="middle">各自的会话与技能</text>

  <rect class="sora-landing-diagram-tier-3" x="330" y="240" width="240" height="72" rx="14" />
  <text class="sora-landing-diagram-label" x="450" y="268" text-anchor="middle">Bot · 电脑</text>
  <text class="sora-landing-diagram-sub" x="450" y="286" text-anchor="middle">文件、Diff、终端、浏览器</text>
  <text class="sora-landing-diagram-sub" x="450" y="302" text-anchor="middle">各自的会话与技能</text>

  <rect class="sora-landing-diagram-tier-3" x="620" y="240" width="240" height="72" rx="14" />
  <text class="sora-landing-diagram-label" x="740" y="268" text-anchor="middle">Bot · 服务器</text>
  <text class="sora-landing-diagram-sub" x="740" y="286" text-anchor="middle">长任务、定时器、CLI</text>
  <text class="sora-landing-diagram-sub" x="740" y="302" text-anchor="middle">各自的会话与技能</text>

  <g class="sora-landing-direct-rail">
    <rect class="sora-landing-diagram-user" x="900" y="116" width="158" height="90" rx="16" />
    <text class="sora-landing-diagram-label" x="979" y="150" text-anchor="middle">你</text>
    <text class="sora-landing-diagram-sub" x="979" y="172" text-anchor="middle">随时直接开口</text>
    <text class="sora-landing-diagram-sub" x="979" y="190" text-anchor="middle">Sora / 群组 / 任意 Bot</text>
  </g>
  <path class="sora-landing-diagram-direct" d="M900 142 C 800 130, 690 62, 576 40" />
  <path class="sora-landing-diagram-direct" d="M900 168 C 800 168, 720 152, 656 144" />
  <path class="sora-landing-diagram-direct" d="M900 194 C 884 236, 872 262, 864 272" />
</svg>

<p class="sora-landing-diagram-note">Sora 把任务直接交给某个 Bot；需要一起做时，就把它们放进同一个群组。<strong>你也可以跳过 Sora，直接找某个群组或某个 Bot 说话。</strong></p>

</figure>

<div class="sora-landing-tiers">

<div class="sora-landing-tier sora-landing-tier-top">
  <strong>Sora</strong>
  <span>主对话 · 派发任务</span>
</div>

<div class="sora-landing-tier">
  <strong>群组 Group</strong>
  <span>共享工作目录 · @ 定向 · 并行输出</span>
</div>

<div class="sora-landing-tier-bots">

<div class="sora-landing-tier">
  <strong>Bot · 手机</strong>
  <span>App、ADB 分档、Miniapp</span>
</div>

<div class="sora-landing-tier">
  <strong>Bot · 电脑</strong>
  <span>文件、Diff、终端、浏览器</span>
</div>

<div class="sora-landing-tier">
  <strong>Bot · 服务器</strong>
  <span>长任务、定时器、CLI</span>
</div>

</div>

</div>

**谁负责什么**

| | 你看到什么 | 它负责什么 | 什么时候用它 |
| --- | --- | --- | --- |
| **Sora** | 你最先打开的那个对话 | 听懂要什么，挑 Bot 还是群组，把任务派出去，再把结果收回来 | 你知道要什么结果，但不在乎哪台机器做 |
| **Bot** | 一个连续的历史记录 | 自己的会话、AGENTS.md、模型与思考等级、工作目录、Skills/MCP 白名单、记忆范围 | 这件事固定在一个地方、一个负责人手上 |
| **群组** | 几个 Bot 共用的一个话题 | 共享工作目录、跨设备成员、@ 定向、按顺序的并行输出、按成员子集定时汇报 | 一件事需要不止一台机器，或不止一双手 |

## 界面

<div class="sora-landing-gallery">

<figure class="sora-landing-shot">

![桌面端一个 Bot 的对话，以及它在对话里交付的文件](/screenshots/desktop-bot.webp)

<figcaption>一个 Bot 一条线。它做出来的东西回到同一个对话——写好的文件就在这段历史里。</figcaption>

</figure>

<figure class="sora-landing-shot">

![桌面端的群组，三个 Bot 依次回话](/screenshots/desktop-group.webp)

<figcaption>群组就是一条线：三个 Bot，@ 指定谁答，回话按队列顺序排好。</figcaption>

</figure>

<figure class="sora-landing-shot">

![Bot 边栏里的终端，跑在它自己的工作目录](/screenshots/desktop-terminal.webp)

<figcaption>终端属于这个 Bot 自己的工作目录；换台机器跑，界面还是这一个。</figcaption>

</figure>


</div>

<div class="sora-landing-gallery sora-landing-gallery-phones">

<figure class="sora-landing-shot">

![Android 上现场生成的小工具](/screenshots/android-miniapp.jpg)

<figcaption>要个小工具，它就在对话里做出来——计算器、清单、一周数据的小图表。</figcaption>

</figure>

<figure class="sora-landing-shot">

![Android 上的技能市场](/screenshots/android-skills.jpg)

<figcaption>技能市场：装一套做法，下次在任何 Bot 里直接用。</figcaption>

</figure>

<figure class="sora-landing-shot">

![Android 上带签名的插件市场](/screenshots/android-plugins.jpg)

<figcaption>插件市场：地图、飞书、12306、打车、酒店、邮件。包是签过名的，要哪些权限写在清单里。</figcaption>

</figure>

</div>

## 深入技术

产品是能用的，内部也有文档。挑你想看的那一层。

<div class="sora-landing-depth">

<div class="sora-landing-depth-card">
  <h3>架构总览</h3>
  <p>三端怎么共用一套运行时，一个任务从入口到产物经过了哪些环节。</p>

[看这一篇 →](/zh/architecture/overview)
</div>

<div class="sora-landing-depth-card">
  <h3>线协议</h3>
  <p>帧格式、<code>PROTOCOL_VERSION=2</code>、17 个 capability，以及 89 个 route 方法怎么分组。</p>

[看这一篇 →](/zh/architecture/protocol)
</div>

<div class="sora-landing-depth-card">
  <h3>工具执行层</h3>
  <p>工具在哪个设备上真的被执行，参数怎么校验，产物怎么回填到发起方。</p>

[看这一篇 →](/zh/architecture/tool-harness)
</div>

<div class="sora-landing-depth-card">
  <h3>Memory v3</h3>
  <p>SQLite 的 WAL 与 FTS5、实体关系、Profile 与时间线、Fast Pass 与 Deep Dream 怎么整理，以及怎么回退。</p>

[看这一篇 →](/zh/guide/memory)
</div>

<div class="sora-landing-depth-card">
  <h3>插件 API</h3>
  <p>plugin-api 2.0.2 的 39 个 capability，Streamable HTTP 与 OAuth 的 MCP，技能包怎么装。</p>

[看这一篇 →](/zh/plugins/runtime-api)
</div>

<div class="sora-landing-depth-card">
  <h3>自托管 Relay</h3>
  <p>Node 24 加 SQLite 的最小部署、CA 指纹怎么固定、配对流程，以及 Relay 到底转发哪些帧。</p>

[看这一篇 →](/zh/guide/self-hosting-relay)
</div>

</div>

## 隐私与边界

<div class="sora-landing-facts">

<div class="sora-landing-fact">
  <h3>数据在你自己的盘上</h3>
  <p>Bot、群组、记忆、定时器、技能和 MCP 配置都在 <code>~/.sora</code> 下，每段对话是一个 JSONL 文件。没有账号，没有遥测，没有云端数据库。</p>
</div>

<div class="sora-landing-fact">
  <h3>发给模型的是什么</h3>
  <p>你的那句话、它真正读到的文件片段、工具执行的结果。API Key 存在本机，直连服务商；只有你自己选择走 Relay 时，流量才经过你的服务器。</p>
</div>

<div class="sora-landing-fact">
  <h3>插件是签过名的</h3>
  <p>市场目录用 ECDSA 签名，插件包用 Ed25519 签名，清单里写明它要哪些 Android 权限——安装时就校验，不是装完再说。</p>
</div>

<div class="sora-landing-fact">
  <h3>Android 权限分档</h3>
  <p>普通、无线 ADB、Root。你给到哪一档，它就只有那一档的能力，不会再弹一个窗问你要更多。</p>
</div>

</div>

## 下载

| 平台 | 要求 | 你能拿到什么 |
| --- | --- | --- |
| Android | 10 或更新；内置 Alpine 环境需要 `arm64-v8a` | 客户端：系统助手浮层、后台虚拟屏、插件 |
| Windows | 10 / 11，`x64` | 桌面工作台（Electron 外壳 + JVM Host） |
| macOS | 12 或更新，Apple 芯片或 Intel | 同一套工作台 |
| Linux | `x86-64` | 同一套工作台 |
| Host CLI | 对应系统与架构的发布包，自带 JVM | shell 里的 `sora`：交互 REPL、`-p` 单轮、`serve`、`web`、`doctor`、`bot`、`provider`、`relay`、`mcp`、`memory`、`service` |
| 自托管 Relay（可选） | Node 24 + SQLite，或用容器镜像；对外服务请配 TLS | 设备之间配对与转发 |

<div class="sora-landing-cta">
  <a class="sora-landing-button" href="https://github.com/Sadami3066/Sora/releases/latest">下载最新版</a>
  <p>安装包和 <code>SHA256SUMS.txt</code> 都在 GitHub Releases，各平台从同一个 tag 构建。</p>
</div>

## 正在路上

还在做，下面这些一个都还没发布。

<div class="sora-landing-notes">

<div class="sora-landing-note">
  <span class="sora-landing-tag">规划中</span>
  <h3>在 IM 里直接找它</h3>
  <p>微信、飞书、Telegram 里就能说话，不用打开 App。</p>
</div>

<div class="sora-landing-note">
  <span class="sora-landing-tag">规划中</span>
  <h3>知道你现在什么状态</h3>
  <p>手机通知、手表上的运动和睡眠、设备上正在用的应用——以此决定什么时候出声、什么时候别打扰。</p>
</div>

<div class="sora-landing-note">
  <span class="sora-landing-tag">规划中</span>
  <h3>它先开口</h3>
  <p>你答应过的事到期了、服务器出问题了，它主动来找你，而不是等你想起它。</p>
</div>

</div>

## 社区

<div class="sora-landing-community">

<div class="sora-landing-stars">

![Sora Star 增长曲线](/star-history.svg)

</div>

<figure class="sora-landing-qr">

![Sora 微信交流群二维码](/wechat-group-qr.jpg)

<figcaption>扫码进微信群：安装配置、Relay 自托管、插件开发都在里面聊。</figcaption>

</figure>

</div>

项目在公开的地方做，也很大程度上被 [LINUX DO](https://linux.do) 社区推着走——bug 反馈、Relay 部署经验、插件想法，最早都来自那里。