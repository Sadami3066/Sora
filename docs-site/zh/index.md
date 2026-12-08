---
layout: home
title: Sora · 把个人 Agent 装进你的手机、电脑和服务器
titleTemplate: false
description: 一套本地记忆，一个统一入口，多个各管一摊的 Bot。把你手头的设备连起来，不同场景的任务交给最顺手的那台去跑。

hero:
  name: Sora
  text: 把个人 Agent 装进你的手机、电脑和服务器
  tagline: 一套本地记忆，一个统一入口，多个各管一摊的 Bot。把你手头的设备连起来，协同干活。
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
  <h3>一套本地记忆</h3>
  <p>对话记录、人物关系、时间线和待办事项都存在本地 SQLite 里，支持全文检索、实体关联和后台自动整理。你可以随时查看、修改或回退，换一台设备看到的还是同一份。</p>

[了解 Memory v3 →](/zh/guide/memory)

</div>

<div class="sora-landing-card">
  <span class="sora-landing-kicker">Sora 主对话</span>
  <h3>一个统一入口</h3>
  <p>平时只需要在 Sora 主对话里说明需求，它会自动判断该交给哪台设备上的哪个 Bot 去处理并直接派发，不用每次手动切换配置。</p>

[看任务怎么派发 →](/zh/guide/orchestration)

</div>

<div class="sora-landing-card">
  <span class="sora-landing-kicker">Bot 与群组</span>
  <h3>多个专职 Bot</h3>
  <p>每个 Bot 维护一条连续主会话，拥有独立的 AGENTS.md、默认模型、思考等级、工作目录、Skills/MCP 白名单和记忆范围。把几个 Bot 拉进群组，就能共用目录并行协作。</p>

[看 Bot 与工作台 →](/zh/guide/desktop)

</div>

</div>

## 常见使用场景

不管是手机、电脑还是服务器，用法都是一样的：说明想要的结果，任务交给最适合处理它的那台设备。

<div class="sora-landing-scenes">

<div class="sora-landing-scene">
  <h3>手机端</h3>
  <p>在后台虚拟屏里帮你操作 App，不打断你前台正常使用手机。</p>
  <ul>
    <li>「在虚拟屏打开外卖 App，把常点的那份下到公司地址。」</li>
    <li>「把同事刚发在群里的报销单存进这个月的文件夹。」</li>
  </ul>
</div>

<div class="sora-landing-scene">
  <h3>桌面端</h3>
  <p>右侧边栏直接展示它的工作环境：文件树、代码 Diff、终端，以及可随时手动接管的浏览器。</p>
  <ul>
    <li>「把这个仓库拉下来跑一遍测试，看看构建为什么挂了。」</li>
    <li>「打开这个网页，把里面的价格表整理进我正开着的表格。」</li>
  </ul>
</div>

<div class="sora-landing-scene">
  <h3>服务器端</h3>
  <p>Bot 常驻在服务器上，离线或离开电脑时也能继续跑完耗时任务。</p>
  <ul>
    <li>「每天凌晨两点把日志按错误类型归类，早上八点把汇总发给我。」</li>
    <li>「磁盘占用超过 80% 就清掉 30 天前的构建缓存，清理完告诉我删了什么。」</li>
  </ul>
</div>

<div class="sora-landing-scene">
  <h3>跨设备接力</h3>
  <p>在手机上发起需求，交给电脑或服务器去执行，成品自动回到你正在看的界面。</p>
  <ul>
    <li>「让服务器把这个 APK 编出来。」编好后安装包直接回到手机对话里。</li>
    <li>「先在电脑上跑起来。」出门后在手机上接着看同一段输出和文件。</li>
  </ul>
</div>

<div class="sora-landing-scene">
  <h3>群组协作</h3>
  <p>几个 Bot 共用同一个项目目录，@ 谁就由谁接手。多个 Bot 可以并行流式回复，按顺序展示。</p>
  <ul>
    <li>「前端 Bot 改一下设置页，测试 Bot 跑一遍验收，最后让 Sora 总结差异。」</li>
    <li>「@服务器Bot 部署，@手机Bot 在真机上点一遍，两个都在群里报结果。」</li>
  </ul>
</div>

<div class="sora-landing-scene">
  <h3>定时与长期目标</h3>
  <p>把周期性工作排进定时任务，或者设定一个长期目标，让它按节奏自动推进并汇报。</p>
  <ul>
    <li>「每周一早上九点，把上周的提交整理成一页周报。」</li>
    <li>「这个季度每天记一句进展，月底给我生成一条时间线。」</li>
  </ul>
</div>

</div>

## 多端联动，统一体验

<figure class="sora-landing-shot sora-landing-shot-hero">

![Sora 桌面端工作台：左侧设备与 Bot 列表、中间对话、右侧该 Bot 的独立边栏](/screenshots/desktop-hero.webp)




<figcaption>桌面端工作台：左侧切换群组与不同设备上的 Bot，中间对话，右侧直接查看该 Bot 的文件、Diff、终端和浏览器。</figcaption>

</figure>

- **任务跨端流转**：在手机上发起、服务器执行、成品回到手机对话，无论从哪台设备开口，派发和回传走的都是同一套链路。
- **记忆同步跟随**：每个 Bot 维护一条连续会话，手机、电脑和服务器通过你自托管的 Relay 增量同步同一份上下文。
- **权限按端隔离**：手机端负责 App 操作和你授权的那一档 ADB，电脑端管文件、Diff 和终端，服务器端专注常驻任务。

<div class="sora-landing-phones">

<figure class="sora-landing-shot">

![Sora Android 主界面上的 Bot 列表](/screenshots/android-home.jpg)




<figcaption>Android 主界面：内置的 Home Bot 和你自己创建的各个 Bot。</figcaption>

</figure>

<figure class="sora-landing-shot">

![Sora Android 上的群组，多个 Bot 同时回话](/screenshots/android-group.jpg)




<figcaption>手机端群组：多个 Bot 并行协作，@ 指定成员响应。</figcaption>

</figure>

<figure class="sora-landing-shot">

![Sora Android 在后台虚拟屏上操作 App](/screenshots/android-virtual-screen.jpg)




<figcaption>通过后台虚拟屏操作 App，不影响前台正常用手机。</figcaption>

</figure>

</div>

## Sora、Bot 与群组

<figure class="sora-landing-diagram-wrap">
<svg class="sora-landing-diagram" viewBox="0 0 1080 330" role="img" aria-label="Sora 直接派发任务给 Bot，或通过群组让多个 Bot 协同完成项目">
  <rect class="sora-landing-diagram-tier-1" x="330" y="8" width="240" height="58" rx="14" />
  <text class="sora-landing-diagram-label" x="450" y="34" text-anchor="middle">Sora</text>
  <text class="sora-landing-diagram-sub" x="450" y="52" text-anchor="middle">主对话 · 任务调度</text>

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
  <text class="sora-landing-diagram-sub" x="160" y="302" text-anchor="middle">独立会话与技能</text>

  <rect class="sora-landing-diagram-tier-3" x="330" y="240" width="240" height="72" rx="14" />
  <text class="sora-landing-diagram-label" x="450" y="268" text-anchor="middle">Bot · 电脑</text>
  <text class="sora-landing-diagram-sub" x="450" y="286" text-anchor="middle">文件、Diff、终端、浏览器</text>
  <text class="sora-landing-diagram-sub" x="450" y="302" text-anchor="middle">独立会话与技能</text>

  <rect class="sora-landing-diagram-tier-3" x="620" y="240" width="240" height="72" rx="14" />
  <text class="sora-landing-diagram-label" x="740" y="268" text-anchor="middle">Bot · 服务器</text>
  <text class="sora-landing-diagram-sub" x="740" y="286" text-anchor="middle">长任务、定时器、CLI</text>
  <text class="sora-landing-diagram-sub" x="740" y="302" text-anchor="middle">独立会话与技能</text>

  <g class="sora-landing-direct-rail">
    <rect class="sora-landing-diagram-user" x="900" y="116" width="158" height="90" rx="16" />
    <text class="sora-landing-diagram-label" x="979" y="150" text-anchor="middle">你</text>
    <text class="sora-landing-diagram-sub" x="979" y="172" text-anchor="middle">随时直接沟通</text>
    <text class="sora-landing-diagram-sub" x="979" y="190" text-anchor="middle">Sora / 群组 / 任意 Bot</text>
  </g>
  <path class="sora-landing-diagram-direct" d="M900 142 C 800 130, 690 62, 576 40" />
  <path class="sora-landing-diagram-direct" d="M900 168 C 800 168, 720 152, 656 144" />
  <path class="sora-landing-diagram-direct" d="M900 194 C 884 236, 872 262, 864 272" />
</svg>

<p class="sora-landing-diagram-note">Sora 可以直接把任务派给单个 Bot，也可以在需要多人配合时拉进群组。<strong>如果你明确知道找谁，也可以跳过 Sora，直接和某个群组或 Bot 对话。</strong></p>

</figure>

<div class="sora-landing-tiers">

<div class="sora-landing-tier sora-landing-tier-top">
  <strong>Sora</strong>
  <span>主对话 · 任务调度</span>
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

**分工说明**

| 角色 | 界面上是什么 | 负责什么 | 适用情况 |
| --- | --- | --- | --- |
| **Sora** | 打开应用后的主对话 | 理解需求、选择 Bot 或群组、派发任务并汇总结果 | 只关心结果，不想手动选在哪台设备跑 |
| **Bot** | 一条连续的独立会话 | 自己的会话记录、AGENTS.md、模型与思考等级、工作目录、Skills/MCP 白名单、记忆范围 | 任务固定在某台设备、某个角色上完成 |
| **群组** | 多个 Bot 所在的共享话题 | 共享工作目录、跨设备成员、@ 定向触发、按序并行输出、按成员定时汇报 | 一件事需要多台设备或多个角色配合 |

## 界面预览

<div class="sora-landing-gallery">

<figure class="sora-landing-shot">

![桌面端一个 Bot 的对话与它交付的文件](/screenshots/desktop-bot.webp)




<figcaption>单个 Bot 对话：工具调用过程和生成的文件都会直接留在对话历史里。</figcaption>

</figure>

<figure class="sora-landing-shot">

![桌面端的群组，三个 Bot 依次回话](/screenshots/desktop-group.webp)




<figcaption>桌面端群组：三个 Bot 协同，@ 指定谁来接手，回复按队列顺序展示。</figcaption>

</figure>

<figure class="sora-landing-shot">

![Bot 边栏里的终端，跑在它自己的工作目录](/screenshots/desktop-terminal.webp)




<figcaption>右侧边栏里的终端直接绑定在当前 Bot 的工作目录下，连远程机器也是同样的界面。</figcaption>

</figure>


</div>

<div class="sora-landing-gallery sora-landing-gallery-phones">

<figure class="sora-landing-shot">

![Android 上现场生成的小工具](/screenshots/android-miniapp.jpg)




<figcaption>在对话里随手生成的小工具，比如计算器、清单或一周数据图表。</figcaption>

</figure>

<figure class="sora-landing-shot">

![Android 上的技能市场](/screenshots/android-skills.jpg)




<figcaption>技能市场：安装一套常用流程后，可以在任意 Bot 里直接调用。</figcaption>

</figure>

<figure class="sora-landing-shot">

![Android 上带签名的插件市场](/screenshots/android-plugins.jpg)




<figcaption>插件市场：地图、飞书、12306、打车、酒店、邮件等，安装时会校验签名和权限清单。</figcaption>

</figure>

</div>

## 技术文档

如果你想了解内部实现或自己做扩展，可以直接看对应模块的文档：

<div class="sora-landing-depth">

<div class="sora-landing-depth-card">
  <h3>架构总览</h3>
  <p>多端如何共用一套运行时，以及一个任务从发起到交付产物的完整链路。</p>

[阅读文档 →](/zh/architecture/overview)
</div>

<div class="sora-landing-depth-card">
  <h3>线协议</h3>
  <p>帧格式定义、<code>PROTOCOL_VERSION=2</code>、17 个 capability，以及 89 个 route 方法的分组说明。</p>

[阅读文档 →](/zh/architecture/protocol)
</div>

<div class="sora-landing-depth-card">
  <h3>工具执行层</h3>
  <p>工具实际在哪台设备上运行、参数如何校验，以及产物怎么回传到发起端。</p>

[阅读文档 →](/zh/architecture/tool-harness)
</div>

<div class="sora-landing-depth-card">
  <h3>Memory v3</h3>
  <p>SQLite WAL 与 FTS5、实体关系、Profile 与时间线、Fast Pass 与 Deep Dream 整理机制及回退方式。</p>

[阅读文档 →](/zh/guide/memory)
</div>

<div class="sora-landing-depth-card">
  <h3>插件 API</h3>
  <p>plugin-api 2.0.2 的 39 个 capability、支持 Streamable HTTP 与 OAuth 的 MCP，以及技能包安装机制。</p>

[阅读文档 →](/zh/plugins/runtime-api)
</div>

<div class="sora-landing-depth-card">
  <h3>自托管 Relay</h3>
  <p>Node 24 + SQLite 最小部署、CA 指纹固定、设备配对流程，以及 Relay 实际转发的帧类型。</p>

[阅读文档 →](/zh/guide/self-hosting-relay)
</div>

</div>

## 隐私与安全边界

<div class="sora-landing-facts">

<div class="sora-landing-fact">
  <h3>数据全部留在本地</h3>
  <p>Bot、群组、记忆、定时器、技能和 MCP 配置都保存在 <code>~/.sora</code> 目录下，每段对话对应一个 JSONL 文件。没有账号体系、遥测或云端数据库。</p>
</div>

<div class="sora-landing-fact">
  <h3>发给模型的内容透明</h3>
  <p>只有你发的消息、实际读取到的文件片段和工具返回结果会发往模型。API Key 存在本机并直连服务商；只有在你主动启用 Relay 时，流量才会经过你自己的中继服务器。</p>
</div>

<div class="sora-landing-fact">
  <h3>插件签名与权限校验</h3>
  <p>市场目录使用 ECDSA 签名，插件包使用 Ed25519 签名，所需 Android 权限会在清单里写明并在安装时完成校验。</p>
</div>

<div class="sora-landing-fact">
  <h3>Android 权限分档</h3>
  <p>提供普通、无线 ADB 和 Root 三个档位。你开放到哪一档，Sora 就只在那一档的权限范围内运行。</p>
</div>

</div>

## 下载安装

| 平台 | 系统要求 | 包含内容 |
| --- | --- | --- |
| Android | Android 10+（内置 Alpine 环境需 `arm64-v8a`） | Android 客户端，含悬浮助手、后台虚拟屏和插件支持 |
| Windows | Windows 10 / 11（`x64`） | 桌面工作台（Electron 壳 + JVM Host） |
| macOS | macOS 12+（Apple Silicon / Intel） | 桌面工作台 |
| Linux | `x86-64` | 桌面工作台 |
| Host CLI | 对应系统与架构的发布包，自带 JVM | 终端里的 `sora` 命令：交互 REPL、`-p` 单轮、`serve`、`web`、`doctor`、`bot`、`provider`、`relay`、`mcp`、`memory`、`service` |
| 自托管 Relay（可选） | Node 24 + SQLite 或 Docker 镜像；公网部署需配 TLS | 跨设备配对与加密转发 |

<div class="sora-landing-cta">
  <a class="sora-landing-button" href="https://github.com/Sadami3066/Sora/releases/latest">下载最新版</a>
  <p>各平台安装包和 <code>SHA256SUMS.txt</code> 都在 GitHub Releases 发布，全部基于同一个 tag 构建。</p>
</div>

## 后续计划

下面这些功能还在规划和开发中，**目前尚未发布**：

<div class="sora-landing-notes">

<div class="sora-landing-note">
  <span class="sora-landing-tag">规划中</span>
  <h3>IM 接入</h3>
  <p>直接在微信、飞书或 Telegram 里给 Sora 发消息，不用每次切回 App。</p>
</div>

<div class="sora-landing-note">
  <span class="sora-landing-tag">规划中</span>
  <h3>状态感知</h3>
  <p>结合手机通知、手表运动睡眠数据和当前前台应用，判断什么时候该提醒、什么时候保持安静。</p>
</div>

<div class="sora-landing-note">
  <span class="sora-landing-tag">规划中</span>
  <h3>主动提醒</h3>
  <p>当承诺的事项临近截止或服务器出现异常时，由 Sora 主动来找你，而不是等你打开 App 才发现。</p>
</div>

</div>

## 社区

<div class="sora-landing-community">

<div class="sora-landing-stars">

![Sora Star 增长曲线](/star-history.svg)




</div>

<figure class="sora-landing-qr">

![Sora 微信交流群二维码](/wechat-group-qr.jpg)




<figcaption>扫码进微信交流群：安装配置、Relay 自托管和插件开发都可以一起聊。</figcaption>

</figure>

</div>

项目全程开源开发，很多早期反馈、Relay 部署经验和插件想法都来自 [LINUX DO](https://linux.do) 社区，也欢迎去那边交流。
