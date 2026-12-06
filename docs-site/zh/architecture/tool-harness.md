---
title: 工具执行层
description: Sora 如何注册、分发、审批与观测 Agent 工具调用——覆盖 Android、桌面端、插件、MCP、Worker 与 Shell 档位。
outline: deep
---

# 工具执行层

Agent 能使用的每一种能力——文件编辑、Shell 执行、插件、MCP 服务、浏览器控制、记忆、Worker——都经过同一套工具执行层。它决定会话里有哪些工具、谁可以调用、哪些必须审批，以及调用过程如何呈现。

## 执行链路

```mermaid
flowchart LR
    A["会话输入"] --> B["SessionEngine + Agent 循环"]
    B --> C["工具列表组装"]
    C --> D["模型选择工具"]
    D --> E["beforeToolCall Hooks"]
    E --> F["权限守卫 + 审批中心"]
    F -->|通过| G["Tool execute(参数, signal, onUpdate)"]
    G --> H["afterToolCall / 结果后处理"]
    H --> I["会话事件 + JSONL"]
    F -->|拒绝| I
```

运行时按会话构建工具列表，流式处理模型轮次，并按 SDK 的工具执行模式串行或并行执行调用，同时发出 `ToolExecutionStart`、`ToolExecutionUpdate`、`ToolExecutionEnd` 事件。每次调用都携带 `RunSignal`；取消会沿 Shell 执行器与工具本身传播，被取消的运行不会自动重试。

## 工具目录

`core/runtime-api` 在 `BaseToolCatalog` 中定义目录。每个工具都有 id、分组、层级、类型、风险、平台与可用性标记。

| 层级 | 含义 |
|---|---|
| `CORE_LOCKED` | 始终启用，不能按 Bot 关闭：`read`、`write`、`edit`、`ls`、`grep`、`find`、`bash`、`ask_user_question` |
| `CONFIGURABLE` | 可按 Bot 开关：`web_search`、`web_fetch`、`todo_write`、`goal`、`job`、`timer`、`present`、`calendar`（Android）、`system_shell`（Android，需要系统 Shell） |

分组为 `web`、`planning`、`delivery`、`platform`；类型为 `read`、`write`、`execute`、`network`、`planning`、`interaction`、`platform`；风险为 `safe`、`mutating`、`privileged`，权限守卫据此决定是否需要弹窗确认。

除内置工具外，会话中还可能包含：

- **插件工具**——由 `.ddp` 插件的 `contributionsFor(host, session)` 返回。`DIRECT` 工具常驻列表；`DEFERRED` 工具可被搜索但不能直接调用。
- **MCP 工具**——来自已配置的 MCP 服务，命名为 `mcp__<server>__<tool>`。
- **延迟工具**——不进入常驻列表的 MCP/插件工具。模型先调用 `tool_search` 查看参数，再用 `tool_execute` 按名执行。
- **平台工具**——屏幕控制、小程序工具、浏览器工具与记忆派发，由各自的 Bot 设置启用。

工具组装位于 `AppTools.kt`（`AppToolContext`、`appTools`）以及宿主/会话装配处，由它们追加内置工具、插件工具、延迟工具与平台工具工厂。

## 工具契约

工具是 SDK 的 `CodingTool`（对 Agent 暴露为 `AgentTool`），包含：

| 字段 | 用途 |
|---|---|
| `name` | 稳定的 snake_case 标识 |
| `description` | 做什么、何时使用、边界在哪 |
| `parameters` | 作为 JSON Schema 原样传给模型 |
| `label`、`promptSnippet`、`promptGuidelines` | UI 标题与系统提示中的使用提示 |
| `execute` | `suspend` 函数，接收 call id、已解析参数、`RunSignal` 与可选的局部更新回调 |

运行时依赖以下约定：

- 参数在执行前按 Schema 校验；校验失败会变成错误结果，而不是崩溃。
- `onUpdate` 把局部进度流式送到 UI（`ToolExecutionUpdate`），不能替代最终结果。
- 取消必须抛出，不能被吞掉。Shell 工具会终止进程；文件工具在安全边界停止。
- 输出有上限。`bash` 保留最后 2000 行或 50 KB，末尾附 `[exit: N]` 标记，超大输出可落完整日志。
- 长时间命令通过 `job` 工具后台运行，返回 job id 与日志路径；`job(list/status/output/kill)` 查看或停止。

## 审批

人工授权集中在 `ToolApprovalCenter`，它与 `QuestionCenter` 刻意分离：权限不会经过普通提问卡片，也不会被转交给另一个模型自行判断。

| 概念 | 取值 |
|---|---|
| 风险级别 | `STANDARD`、`OUTSIDE_WORKSPACE`（写出工作区根目录）、`DESTRUCTIVE` |
| 原因 | `COMMAND_EXECUTION`、`OUTSIDE_WORKSPACE_WRITE`、`DESTRUCTIVE_COMMAND` |
| 决定 | `ALLOW_ONCE`、`ALLOW_SESSION`、`DENY`（超时同样按拒绝处理，并在理由中给出等待时间） |

- 每个待审批项是一个 `PendingToolApproval`（会话 id、可选 Worker id、工具调用 id、工具名、风险、原因、命令/路径、工作区根、详情），由 UI 展示并作出决定。
- 会话级授权会持久化并可安全恢复；`DESTRUCTIVE` 审批永远不会被会话授权自动放行。
- 中断的审批在重启后仍可查看，而不是静默失败。
- 被分派的 Bot 遵循其自身的审批策略（`bot.approval`），将待确认提示回传至 Sora 而不接管该 Bot 会话。
- 宿主 UI 未连接时，受保护调用会返回可读的失败说明，绝不自动放行。

## 权限模式

桌面端与 Host 会话使用 `ToolPermissionGuard.PermissionMode` 的四种模式：

| 模式 | 行为 |
|---|---|
| `read_only` | 拒绝文件修改、Shell/任务执行等变更类工具；允许只读浏览器动作与只读的 timer/goal 查询 |
| `ask_commands` | 允许工作区内编辑；执行 Shell 与写出工作区前弹窗确认 |
| `workspace_auto` | 自动执行工作区内编辑与普通命令；破坏性命令和写出工作区时仍弹窗 |
| `full_auto` | 不弹窗直接执行（工作区不可读等硬性拒绝仍然生效） |

守卫只包裹可能改变状态的工具：`write`、`edit`、`bash`、`job`、`timer`、`goal`、`memory_dispatch`、`browser`、`tool_execute`，以及所有 `mcp__*` 工具。它还会：

- 用 `toRealPath()` 解析工作区根，并以 `NOFOLLOW_LINKS` 逐级检查祖先，符号链接无法逃逸工作区；
- 用显式规则识别破坏性命令（`rm -rf /` 类目标、`sudo`、强制推送、`git reset --hard`、`git clean -f`、磁盘工具、`dd if=`、递归 `chmod 777`、`curl | sh`）；
- 在 Host 上按 Bot 解析模式，本地会话与其 Worker 可以运行在不同策略下。

## Hooks

两层 Hooks 可以观察或改写调用：

- **SDK Hooks**（Agent 的 `ToolCallHooks`）：`beforeToolCall` 与 `afterToolCall` 接收调用上下文与结果；运行时把自己的 `RuntimeHooks` 桥接进去。
- **插件 Hooks**（`PluginHooks.beforeToolCall`、`afterToolExecution`）：插件可继续、按理由阻断、改写参数或替换结果。内置逻辑先执行，插件按注册顺序执行。
  - `beforeToolCall` 是**失败关闭**：超时或异常会阻断本次调用。
  - `afterToolExecution` 在超时或失败时保留上一个结果。
- **Prompt/输入/上下文转换**（`promptTransform`、`inputTransform`、`context`）走同一条分发链路。`context` 会把检索或记忆文本注入系统提示；转换串行执行且有短超时，不得进行网络请求或等待人工输入。
- **先读后改守卫**（`ReadBeforeEditDecorator`）：`edit` 要求本会话内已读过该文件，覆盖式 `write` 也要求先读；磁盘上已变化的文件必须重新读取。

运行开始时会冻结当次生效的 Hook 集合：运行中启用或禁用插件只影响下一次运行；被冻结的插件仍可能收到本次运行剩余事件。

## 分派 Bot 与子 Agent

Sora 模式通过 `BotDispatchTracker` 与 `RemoteBotDispatchClient` 将协调线程与各地设备上的单会话 Bot 直接相连，并通过 `bot.*` 与 `super.dispatch.*` 中继路由方法实现跨端分派与主宿主切换（`mesh-v2`）。

## Shell 档位与隔离边界

Shell 执行由 `core/runtime` 的 `HostEnvironmentProvider` / `DynamicHostAccess` 在每次调用时按所选访问档位解析：

| 档位 | 执行方式 | 说明 |
|---|---|---|
| `LOCAL` | 通过 `proot` 在应用用户态运行 Alpine Linux | 默认；无 root，无真正内核隔离 |
| `ADB` | 经无线调试连接 Shell 守护进程 | HMAC-SHA256 挑战应答、每次重启轮换密钥；双向 Shell、UI 自动化、虚拟显示 |
| `ROOT` | 原生 `chroot` / root shell | 完整设备权限；仅限已授予 root 的用户 |

回退是显式的：`ADB` 不可用时降到 `LOCAL`；`ROOT` 不可用时降到 `ADB`（或 `LOCAL`），并带上 `ROOT_UNAVAILABLE` 标记。UI 与模型都会被告知当前实际档位；依赖系统 Shell 的工具在缺少该能力时不可用。

重要边界：

- `proot` 只是便利设施，**不是安全沙箱**。它与应用同 UID，无法隔离恶意代码。
- `ROOT` 档位等同于完全信任的本地执行。
- 插件与宿主同进程、同 UID；`.ddp` 签名证明的是完整性与发布者连续性，不是隔离。参见[架构总览](/zh/architecture/overview#需要保持的不变量)与仓库根目录的 `SECURITY.md`。
- JVM Host 上，Linux Shell 后端按平台实现（`LinuxShellBackend`、PTY 会话），所有会话都限定在工作区根内。浏览器工具受站点策略与用户接管状态约束，绝不接受模型自带的审批标记。

## Provider 与模型层

模型通过 `core/runtime` 的 `ProviderCatalog` / `ProviderDirectory` 解析：

- **42 个内置 Provider** 来自 Kotlin SDK 的模型目录（API Key 或 OAuth），外加用户配置的任意 OpenAI 兼容端点。
- `ModelConfig` 携带 `providerId`、`modelId` 与 `thinkingLevel`（`off`、`low`、`medium`、`high`、`xhigh`、`max`）。目录会把请求的配置解析为可用的 Provider/模型，模型下线时安全回退。
- 凭据通过 `CredentialStore` 读取，底层是平台密钥存储（Android 使用 Android Keystore 密钥的 AES/GCM；Host 使用加密保险库）。OAuth 流程与 API Key 分开保存。
- 同一层也服务于记忆整合与标题生成，各有自己的模型路由，辅助调用不会阻塞主轮次。
- Provider 失败会以可重试错误加退避呈现；被放弃的调用会干净中止，不会把运行标记为已完成。

## 编写工具

- 声明精确的 JSON Schema、简短的 `description` 与 `promptSnippet`；常驻工具列表就是 Prompt 预算。
- 返回文本加可选的结构化详情用于卡片；绝不要把密钥、令牌或原始凭据写进结果。
- 用 `onUpdate` 表达进度，最终结果保持简洁且有界。
- 尊重 `signal`：在昂贵操作前检查，并让 `CancellationException` 继续向上传播。
- 低频工具优先走延迟路径：声明 `PluginToolExposure.DEFERRED`，让模型用 `tool_search` 找到它，再用 `tool_execute` 执行。
- 不要在工具内部尝试绕过审批或路径守卫；守卫包裹的是工具本身，而不是反过来。

插件侧工具、Hooks 与宿主服务见[运行时 API](/zh/plugins/runtime-api)。
