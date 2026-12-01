---
title: 桌面端指南
description: 使用 Sora 桌面工作台 —— 对话与 Bot、文件、终端、Git Worktree，以及智能体可操控的内置浏览器。
outline: deep
---

# 桌面端指南

桌面端由 Electron 外壳、本地 JVM 宿主服务与 React 工作台组成。桌面工作台把对话、文件、改动、终端与浏览器放在一起。配对之后，你也可以从 Android 端向电脑分派任务。

## 各层的分工

| 层 | 职责 |
| --- | --- |
| **Electron 外壳**（`apps/desktop`） | 窗口生命周期、原生菜单与托盘、`sora://` 深链、IPC 桥接与内置浏览器宿主。 |
| **工作台**（`apps/web`） | React 界面：对话、Bot、文件、预览与 Diff、终端、Git、浏览器面板与管理中心。 |
| **宿主服务**（`apps/host`） | 由应用自动管理的 Kotlin/JVM 常驻服务：会话引擎、工具、Memory v3、定时任务、中继客户端，以及本机回环的 HTTP/SSE 接口。 |

外壳会自动启动和停止宿主服务。如果你单独运行界面，请先启动宿主服务：

```bash
sora serve --port 18789
sora web
```

`sora serve` 会打印本机回环地址，并把访问令牌保存在 `~/.sora` 下；`sora web` 会直接打开已认证的工作台。

## 安装

从 [GitHub Releases](https://github.com/Sadami3066/Sora/releases/latest) 下载对应平台的安装包。

| 平台 | 安装包 |
| --- | --- |
| Linux | `AppImage`、`deb`、`rpm`、`tar.gz`（x86-64） |
| macOS | `dmg`、`zip`。选择 Apple 芯片（`arm64`）或 Intel（`x64`）对应的文件。 |
| Windows | `*-setup.exe` 安装程序、`*-portable.exe` 便携版（x64） |

用户数据位于 `~/.sora`，所有 Bot 与会话共享同一数据目录。维护者密钥从 `~/.config/sora/secrets` 读取。

### 从源码运行

```bash
pnpm install
./gradlew :apps:host:installDist --no-daemon
pnpm --filter @sora/web build
pnpm dev:desktop
```

## 工作台

左侧边栏包含：

- **Bot** —— 本地助手身份，各自拥有头像、指令、工作区目录、工具策略与记忆范围。
- **其他设备** —— 通过中继连接进来的 Bot，可直接使用，也可作为 Orch Worker。
- **对话** —— 按 Bot 分组的会话，支持置顶、归档、复制分支、重命名、导出与删除。
- **功能** —— 技能、MCP 连接器与定时任务。
- **设置** —— 外观、服务商与模型、远程配对、已归档对话、记忆、定时任务、技能、MCP 与诊断。

右侧工作台由若干面板组成：

| 面板 | 作用 |
| --- | --- |
| **文件** | 浏览、搜索、上传、重命名、删除工作区文件，并可把路径插入对话。 |
| **预览** | 查看或编辑文本、代码、图片与 PDF，支持源码/预览模式，并可把文件引用到对话。 |
| **终端** | 工作区内真实的 Shell，支持重启与清屏。远程 Bot 会提示本机终端不可用。 |
| **Git** | 改动、分支与 Worktree、会话检查点 —— 可暂存、还原、查看 Diff，或同时恢复文件与对话状态。 |
| **浏览器** | 下文介绍的内置桌面浏览器。 |

智能体的工具调用会以实时过程卡片的形式出现在对话里，命令、编辑与浏览器操作都能随时跟进。

## 内置浏览器

打开**浏览器**面板，可以在对话旁边浏览本地开发服务器、文档或任意网页。

- 地址栏支持输入 URL 或搜索词，提供标签页、历史、下载、书签、页内查找与缩放。
- **智能体操控** —— 当 Sora 正在操作页面（`navigate`、`click`、`type`、`scroll`、`screenshot`）时，顶部会显示「Sora 正在控制此页面」。
- **接管 / 恢复** —— 点击**接管**可立即暂停自动化，自己操作页面；准备好后再点击**恢复 Sora** 交还控制权。
- **元素截取** —— 开启元素选择器，点击页面任意元素，可附加评论与截图，直接发送到 Bot 对话或 Orch Worker。
- **权限模式** —— 站点级规则支持 `allow`、`ask`、`deny`。在 *Workspace Auto* 或 *Full Auto* 模式下，常规浏览无需反复确认，而显式 `deny` 的站点始终被阻止。
- **引用页面到对话** —— 把当前页面上下文发送进对话。

因此它适合重复填表、检查刚部署完的服务、收集视觉参考等场景 —— 而且人和智能体可以随时切换控制权。

## 会话与上下文

- 磁盘上的会话日志是唯一事实来源；会话列表、置顶、归档与未读数都由它派生。
- `/compact` 压缩过长的会话；上下文环显示每轮的 token 与费用明细。
- 检查点会记录文件与对话状态，因此可以复制分支，或把文件与对话一起恢复到之前的某个时间点。
- 单条消息最多可附加 20 个文件。

## 命令行

宿主服务同时提供命令行：

| 命令 | 用途 |
| --- | --- |
| `sora init` | 初始化 `~/.sora`，选择默认服务商与模型、保存密钥，可选立即配对中继。 |
| `sora serve` | 运行后台宿主服务（中继、定时任务、记忆同步、本机回环控制接口）。 |
| `sora web` | 打开由本地宿主服务支撑的 Web 工作台。 |
| `sora status` | 查看宿主服务状态或本地配置摘要。 |
| `sora doctor [--json]` | 运行环境、凭据、记忆、Bot、中继与 MCP 诊断。 |
| `sora bot add / list / rm / config` | 管理 Bot。 |
| `sora provider list / set-key / rm-key / default` | 查看服务商、保存密钥、设置默认值。 |
| `sora session list / rename / delete / export` | 管理会话。 |
| `sora relay pair / login / status / logout` | 配对并管理中继账号。 |
| `sora relay devices list / rename / revoke` | 管理已配对设备。 |
| `sora mcp list / add / rm / test` | 管理 MCP 连接器。 |
| `sora memory status / sync` | 查看并同步 Memory v3。 |
| `sora service install / start / stop / status / logs` | 把宿主服务安装为后台服务。 |

通用选项包括 `--home`（数据目录）、`--model provider/model`、`--thinking off|low|medium|high|xhigh|max`、`--bot`、`-p/--print`（单次非交互提问）、`-c`（继续最近的会话）以及 `--super`（直接面向 Orch 调度线程）。

## 通过中继配对

接入自建中继后，桌面端就成为网状网络中的一台设备：

1. 部署中继 —— 见[自部署中继](/zh/guide/self-hosting-relay)。
2. 在应用内打开配对页面，粘贴配对链接；链接中的 CA 指纹会被强制校验。
3. 已配对设备会出现在**其他设备**列表中，可以直接使用它们的 Bot，或指派为 Orch Worker。

在线状态由真实的 WebSocket 连接推导；宿主服务停止时，其它设备只会看到这台设备离线。

## 定时任务、技能与连接器

- **定时任务**按节奏对某个会话运行提示：一次、每天、工作日、周末或每周。
- **技能**是打包好的能力说明 —— 内置、导入或由插件提供 —— Bot 可以用 `/skill:<名称>` 调用。
- **MCP** 服务器通过 Model Context Protocol 提供外部工具；诊断页面可以逐个测试连接。

## 常见问题

- **工作台连不上本地服务** —— 先用 `sora status` 确认宿主服务正在运行；若访问令牌已更换，用 `sora serve --rotate-token` 重启后重新打开工作台。
- **工具提示远程 Bot 没有终端** —— 本机 Shell 只存在于托管该 Bot 的电脑上。
- **浏览器操作被暂停** —— 检查接管提示与站点权限规则；`deny` 规则会完全阻止自动化。
- **端口被占用** —— 给 `sora serve` 传 `--port 0` 让它自动选择空闲端口。
