---
title: 清单与打包
description: 完整的 plugin.json 结构、.ddp 包格式、Ed25519 签名规范、版本规则与校验错误码。
outline: deep
---

# 清单与打包

宿主会校验插件随身携带的两样东西：`assets/plugin.json`（插件是什么、使用哪些宿主服务）与 `META-INF/plugin-signature.json`（谁发布的、包是否被修改）。本页同时覆盖二者，以及承载它们的 `.ddp` 压缩包。

## 清单位置

清单始终位于 `.ddp` 内的 `assets/plugin.json`，在插件工程中对应 `src/main/assets/plugin.json`。宿主在安装前解析、校验，并把结果显示在确认页。

未知字段会被忽略；类型错误的字段会先回落到默认值，再由校验报告问题。

## 字段

字段与宿主的 `PluginManifest` 接口一一对应：

| 字段 | 类型 | 必需 | 说明 |
|---|---|---|---|
| `id` | string | 是 | 小写反向域名身份，正则 `^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$`，最长 128 字符，例如 `io.github.sadami3066.sora.plugin.hello`。同时作为安装目录与插件唯一身份 |
| `version` | string | 是 | `major.minor.patch`，可带 `-suffix` 或 `+build`；宿主记录该版本并据此判断升级。当前插件套件使用 `0.1.0` |
| `apiLevel` | int | 否 | 契约级别；默认 `BASELINE_API_LEVEL`（`7`）。宿主只接受 `7`，其他值以 `API_LEVEL_UNSUPPORTED` 拒绝 |
| `minHostVersion` | string | 否 | 支持该插件的最低宿主版本，例如 `"0.1.0"`。只比较 `major.minor.patch`，后缀被忽略 |
| `ui` | object | 否 | Compose UI 声明：`{ "apiLevel": 3, "kotlin": "2.4", "compose": "1.x" }` |
| `name` | LocalizedText | 是 | 插件名称；必须包含 `default` |
| `summary` | LocalizedText | 是 | 一句话描述；必须包含 `default` |
| `description` | LocalizedText | 否 | 更长的描述 |
| `homepage` | string | 否 | 必须是 `http(s)://` 链接 |
| `changelog` | string | 否 | 更新说明文本 |
| `icon` | string | 否 | 资源引用：`asset:<包内路径>`，例如 `asset:icon.png`。缺失或无法读取时回落到占位图 |
| `entryClass` | string | 是 | 实现 `SoraPlugin` 的完整类名；合法类名、最长 256 字符，且带公开无参构造器 |
| `publisher` | object | 否 | `{ "name": "发布者名称", "keyId": "..." }`。`name` 用于导入页显示；缺失时回落到签名 `keyId` 的前 12 个字符。这里的 `keyId` 仅作描述，发布者身份以签名为准 |
| `provides` | object | 否 | 安装前的贡献声明：`{ tools, skills, uiSlots, pages }` |
| `capabilities` | string[] | 是 | 插件使用的宿主服务。必须存在（空数组合法，但插件几乎无法工作） |
| `permissions` | string[] | 否 | 插件会请求的 Android 运行时权限与特殊授权 |
| `components` | object | 否 | 插件需要的宿主代理平台组件 |
| `defaultEnabled` | bool | 否 | 首次安装后是否立即启用，默认 `true` |

清单示例：

```json
{
  "id": "io.github.sadami3066.sora.plugin.hello",
  "version": "0.1.0",
  "apiLevel": 7,
  "minHostVersion": "0.1.0",
  "ui": { "apiLevel": 3 },
  "entryClass": "io.github.sadami3066.sora.plugin.hello.HelloPlugin",
  "name": { "default": "Hello", "zh": "你好", "en": "Hello" },
  "summary": {
    "default": "A minimal Sora plugin.",
    "zh": "一个最小的 Sora 插件。",
    "en": "A minimal Sora plugin."
  },
  "icon": "asset:icon.png",
  "publisher": { "name": "Your Name" },
  "capabilities": ["logs", "settings", "device"],
  "provides": { "tools": ["hello"], "skills": [], "uiSlots": [], "pages": [] },
  "defaultEnabled": true
}
```

### 本地化文本

每个文本字段都是 `LocalizedText`。对象形式必须包含 `default`，并接受语言标签；应用语言会选择 `zh` 或 `en`，缺失时回落到 `default`：

```json
"name": { "default": "Hello", "zh": "你好", "en": "Hello" }
```

也接受普通字符串，此时只等于 `default`。运行时插件通过 `host.text(source, *args)` 读取这些值，并支持 `String.format` 占位符（`%s`、`%d`）；只传字符串与数字。

### provides

`provides` 是安装前的声明，用于冲突检查与确认页，必须与插件实际从 `contributions()` 和 `ui()` 返回的内容一致。

| 键 | 内容 | 标识符规则 |
|---|---|---|
| `tools` | 工具名 | `^[a-z][a-z0-9_]*$`，唯一，不能与宿主保留名冲突 |
| `skills` | 技能 id | `^[a-z][A-Za-z0-9_-]*$`，唯一；不允许点号 |
| `uiSlots` | 注册的插槽 id | 必须通过 `SlotIds.matches`：`tool.card.content:<tool>` 或 `chat.message:<customType>` |
| `pages` | 插件页面 id | `^[a-z][a-z0-9_.-]*$`，唯一 |
| `themes` | 主题包 id | `^[a-z][a-z0-9_-]*$`，唯一；存在时必须与 `assets/themes.json` 中的 id 一致 |

## 能力

`capabilities` 必需。每一项命名一组宿主服务；宿主只注入已声明的服务，调用未声明的访问器会抛出 `PluginServiceUnavailable`。能力共 39 项：18 项基础能力与 21 项设备/系统能力。

### 基础能力

| 线名 | 访问器 | 启用的能力 |
|---|---|---|
| `linux` | `host.linux()` | Linux 环境命令执行与流式输出 |
| `screen` | `host.screen()` | 屏幕观察、截图、点击、手势、虚拟屏幕 |
| `notifications` | `host.notifications()` | 发送与更新通知、通知监听与动作 |
| `secrets` | `host.secrets()` | 按插件 id 隔离的加密键值存储 |
| `network` | `host.network()` | HTTP 请求与下载 |
| `files` | `host.files()` | 插件数据与工作区文件访问 |
| `sessions` | `host.sessions()` | 会话列表、历史、提示、创建、重命名、归档 |
| `jobs` | `host.jobs()` | 后台任务启动、读取、终止 |
| `timers` | `host.timers()` | 一次性与 cron 提醒 |
| `goals` | `host.goals()` | 目标创建、编辑、暂停、恢复、完成 |
| `miniapp` | `host.miniapp()` | 小程序扫描、加载、创建、编辑、运行、删除 |
| `mcp` | `host.mcp()` | MCP 服务器探测、工具列表与调用 |
| `ui` | `host.ui()` | 打开链接、分享、页面、选择器、对话框、Snackbar、主题状态 |
| `app` | `host.app()` | 只读的应用与设备元信息 |
| `bus` | `host.bus()` | 插件之间的轻量事件总线 |
| `logs` | `host.logs()` | 宿主日志输出 |
| `chat` | `host.chat()` | 向会话投递消息、卡片与附件 |
| `prompt` | — | 允许 `PromptOverridePlugin` 覆盖提示词前言与规则 |

`app` 与 `logs` 始终可用；`chat` 与 `images` 带有默认实现，宿主未接线时抛出 `PluginServiceUnavailable`。

### 设备与系统能力

| 线名 | 访问器 | 启用的能力 |
|---|---|---|
| `settings` | `host.settings()` | 插件键值与 JSON 设置及变更流 |
| `device` | `host.device()` | 设备信息、电量/网络/屏幕状态、震动、系统设置快捷入口 |
| `clipboard` | `host.clipboard()` | 剪贴板文本与 URI |
| `permissions` | `host.permissions()` | 运行时权限请求、特殊授权状态、设置入口 |
| `packages` | `host.packages()` | 已安装应用列表、安装/卸载、启动、应用信息、图标 |
| `privilege` | `host.privilege()` | 当前执行层级、Root/ADB 状态、按层级执行命令、ADB 配对 |
| `intents` | `host.intents()` | 启动 Activity/Service、发送广播、解析 Intent |
| `components` | `host.components()` | 宿主代理的插件窗口与动态广播接收器（实验性） |
| `background` | `host.background()` | 后台任务、启动回调、前台服务、电池优化 |
| `location` | `host.location()` | 最后位置、单次定位、位置更新流、地理编码 |
| `contacts` | `host.contacts()` | 联系人查询、搜索、创建、更新、删除 |
| `sms` | `host.sms()` | 短信会话与消息、发送、标记已读、删除 |
| `calendar` | `host.calendar()` | 日历与事件读写 |
| `media` | `host.media()` | 保存到下载/相册、扫描、打开、分享、预览、图片读取、URI 导入 |
| `speech` | `host.speech()` | 语音合成与语音识别 |
| `web` | `host.web()` | 宿主网页搜索与页面抓取 |
| `images` | `host.images()` | 把远程图片加载到内存供卡片使用 |
| `credentials` | `host.credentials()` | 读取已配置的宿主服务与 MCP 凭据（实验性，只读） |
| `accessibility` | `host.accessibility()` | 无障碍事件流与全局动作（实验性） |
| `share` | — | 通过 `shareReceived` 接收系统分享 |
| `deeplink` | — | 通过 `deepLinkReceived` 接收深链路径 |

`share` 与 `deeplink` 没有访问器：它们为对应钩子把关，并需要在 `components` 中声明。

## 权限

`permissions` 列出插件使用的 Android 权限与特殊授权，取值来自 `PluginPermission` 常量。安装时会校验：所属能力未声明的权限以 `PERMISSION_WITHOUT_CAPABILITY` 失败；未知或重复的值以 `INVALID_PERMISSION` 失败。

### 运行时权限

| 线名 | Android 权限 | 所需能力 |
|---|---|---|
| `location.coarse` | `ACCESS_COARSE_LOCATION` | `location` |
| `location.fine` | `ACCESS_FINE_LOCATION` + `ACCESS_COARSE_LOCATION` | `location` |
| `contacts.read` | `READ_CONTACTS` | `contacts` |
| `contacts.write` | `READ_CONTACTS` + `WRITE_CONTACTS` | `contacts` |
| `sms.read` | `READ_SMS` | `sms` |
| `sms.send` | `SEND_SMS` | `sms` |
| `calendar.read` | `READ_CALENDAR` | `calendar` |
| `calendar.write` | `READ_CALENDAR` + `WRITE_CALENDAR` | `calendar` |
| `camera` | `CAMERA` | `ui` |
| `microphone` | `RECORD_AUDIO` | `ui` |
| `notifications.post` | `POST_NOTIFICATIONS` | `notifications` |

运行时权限通过 `host.permissions().request(...)` 请求，系统对话框由宿主弹出。

### 特殊授权

特殊授权没有运行时对话框。用户需要在系统设置中开启；用 `host.permissions().special(...)` 查询状态，用 `openSettings(...)` 引导跳转。

| 线名 | 设置项 | 所需能力 |
|---|---|---|
| `notifications.listen` | 通知使用权 | `notifications` |
| `accessibility` | 无障碍服务 | `accessibility` |
| `overlay` | 显示在其他应用上层 | `permissions` |
| `usage-stats` | 使用情况访问 | `permissions` |
| `battery-optimization` | 忽略电池优化 | `permissions` |
| `install-packages` | 安装未知应用 | `packages` |
| `manage-storage` | 所有文件访问 | `media` |

## 组件

`components` 声明由宿主代理的平台组件。插件不能自己在清单中注册 Activity、Service 或 Receiver。

| 字段 | 类型 | 用途 | 所需能力 |
|---|---|---|---|
| `background` | bool | 后台任务与启动回调 | `background` |
| `foregroundService` | bool | 带持续进度的宿主前台服务代理 | `background` |
| `notificationListener` | bool | 通知监听：`notificationReceived`、`recent`、`received`、`removed` | `notifications` |
| `accessibility` | bool | 无障碍事件与全局动作 | `accessibility` |
| `share` | bool | 通过 `shareReceived` 接收系统分享 | `share` |
| `deeplinks` | string[] | 接收的深链路径；匹配相同路径或以「声明路径 + `/`」开头的路径 | `deeplink` |

深链路径使用 `^[a-z0-9][a-z0-9/._-]*$`，最长 128 字符，且不能重复。每个启用的组件都需要对应能力，否则安装以 `COMPONENT_WITHOUT_CAPABILITY` 失败。

```json
{
  "capabilities": ["notifications", "background", "share", "deeplink"],
  "permissions": ["notifications.listen"],
  "components": {
    "notificationListener": true,
    "foregroundService": true,
    "share": true,
    "deeplinks": ["sync", "sync/start"]
  }
}
```

## UI 声明

```json
"ui": { "apiLevel": 3 }
```

| 字段 | 规则 |
|---|---|
| `ui.apiLevel` | Compose UI 级别。可接受范围为 `1..HOST_UI_API_LEVEL`（`3`）。超出范围只是**警告**：仅停用 Compose 插槽与页面，插件仍会加载 |
| `ui.kotlin` | 可选。必须匹配宿主 Kotlin 主/次版本（例如 `"2.4"`）。不匹配会停用插件 UI |
| `ui.compose` | 可选。必须与宿主 Compose 运行时版本完全一致（不是 Compose BOM 版本）。不匹配会停用插件 UI |

除非确实需要固定编译器版本，否则只写 `ui.apiLevel`。UI 被停用时，插件的工具、技能、提示词与钩子仍然工作。

## 版本规则

| 字段 | 规则 | 当前值 |
|---|---|---|
| `version` | `major.minor.patch` 加可选后缀。更新必须严格高于已安装版本；同版本但内容不同会被视为冲突 | `0.1.0` |
| `minHostVersion` | 支持该插件的最低宿主版本。只比较 `major.minor.patch`，因此 `0.1.0-dev` 视为 `0.1.0` | `"0.1.0"` |
| `apiLevel` | 契约级别；宿主只接受 `7` | `7` |
| `ui.apiLevel` | Compose UI 级别；宿主接受至 `3` | `3` |

宿主版本来自 Android 应用的 `BuildConfig.VERSION_NAME`。`minHostVersion` 填插件实际支持的最低 Sora 应用版本。针对 Sora 0.1.0 验证通过的插件可填 `"0.1.0"`。应用版本低于该值时以 `HOST_VERSION_UNSUPPORTED` 拒绝。`apiLevel` 描述插件契约，Maven 上的 `plugin-api` 和 `design` 各自使用独立版本。

发布者身份与版本相互独立：同一 `id` 的更新必须由同一把 Ed25519 密钥签名。换了密钥就是换了发布者，已安装用户无法升级到新密钥签名的版本。

## `.ddp` 包

`.ddp` 是一个 ZIP 压缩包，结构固定：

```
my-plugin.ddp
├── classes.dex                      # 必需，至少一个
├── classes2.dex                     # 可选，按序号顺序加载
├── assets/
│   ├── plugin.json                  # 必需，且只能在此路径
│   ├── icon.png                     # 清单 icon 引用的图片
│   └── skills/...                   # 技能 Markdown 与附件
├── lib/<abi>/*.so                   # 可选，进入摘要但不被宿主加载
└── META-INF/plugin-signature.json   # 安装必需
```

宿主强制执行的规则：

- 根目录至少需要一个 `classes*.dex`；按序号顺序加载（`classes.dex`、`classes2.dex`……），序号重复会被拒绝。
- `assets/plugin.json` 必须存在于该精确路径。
- 条目名必须是安全的相对路径：不能以 `/` 开头，不能含 `..`、`\`、`:` 或 NUL，最长 512 字符；名称重复会被拒绝。
- 整包不超过 **100 MB**；解包后总大小不超过 **256 MB**。
- `lib/**` 会进入签名摘要并被解包，但宿主不会把它加入类加载器的库搜索路径，因此 `System.loadLibrary` 不可用。请交付纯 Kotlin/JVM 代码。
- 插件 APK 的 Android 清单、资源与 APK 签名都会被忽略，只有 dex 与 assets 参与。

## 签名规范（ddp-1）

安装需要 `META-INF/plugin-signature.json`，由签名任务生成。算法是对压缩包内容规范化摘要的 Ed25519 签名。

### 规范化条目摘要

取出所有非目录、且名称**不**以 `META-INF/` 开头的条目，按条目名的 UTF-8 字节序排序。每个条目输出一行：

```text
<sha256-hex-lowercase><SP><uncompressed-size-decimal><SP><entry-name>\n
```

`sha256` 针对条目解压后的内容计算。各行直接拼接（最后一行也以 `\n` 结尾），再用 UTF-8 编码。这些字节就是待签名消息，宿主校验时会重新计算。

### 签名文件

```json
{
  "algorithm": "Ed25519",
  "keyId": "ed25519:8bfc1ba034dbf5bc113d469ce1f1a6350bc4c104105aa92b104eda3896fad213",
  "publicKey": "<base64(std) of the X.509 SubjectPublicKeyInfo DER>",
  "signature": "<base64(std) of the 64-byte Ed25519 signature over the canonical digest>"
}
```

| 字段 | 值 |
|---|---|
| `algorithm` | 固定为 `"Ed25519"` |
| `keyId` | `ed25519:` + DER 编码公钥的 SHA-256 小写十六进制 |
| `publicKey` | X.509 SubjectPublicKeyInfo DER 的 Base64 |
| `signature` | 对规范化条目摘要字节的 64 字节 Ed25519 签名的 Base64 |

以下情况宿主会拒绝：算法不是 Ed25519、`keyId` 与 `publicKey` 的 SHA-256 不一致、签名校验失败，或签名后条目摘要被改动。整包 SHA-256 会在安装时记录，并在每次加载前重新校验。

## 打包命令

模板与所有官方插件都依赖同样的三个任务：

| 任务 | 输入 | 输出 |
|---|---|---|
| `assemblePlugin` | `build/outputs/apk/debug/<module>-debug.apk` | `build/plugin/<module>.unsigned.ddp` |
| `signPlugin` | `.unsigned.ddp` + Ed25519 密钥对 | `build/plugin/<module>.ddp`，含 `META-INF/plugin-signature.json` |
| `verifyPlugin` | 已签名的 `.ddp` | 输出 `Signature OK` 或失败 |

```bash
./gradlew assemblePlugin signPlugin verifyPlugin
```

`signPlugin` 会输出发布者 `keyId`、整包 SHA-256 与条目摘要——把 `keyId` 记下来用于市场条目。`verifyPlugin` 只证明签名与包内容一致；清单问题仍会在安装时暴露。

签名密钥按无扩展名的基础路径解析（`.pem` 私钥与 `.pub` 公钥与基础路径同目录）。官方插件使用的共享脚本按以下顺序解析：

1. `-PpluginSigningKey=<base>`
2. `SORA_PLUGIN_SIGNING_KEY`
3. `$SORA_SECRETS_DIR/plugin-signing`
4. `~/.config/sora/secrets/plugin-signing`
5. `<rootProject>/keys/plugin-signing`

模板任务支持 `-PpluginSigningKey`，默认 `keys/plugin-signing`。密钥生成、CI 配置与排查见 [测试与签名](/zh/plugins/testing-and-signing)。

## 校验错误码

宿主在安装时校验清单，并在确认页或插件行展示未通过的检查：

| 错误码 | 含义 |
|---|---|
| `INVALID_ID` | `id` 不是小写反向域名，或超过 128 字符 |
| `INVALID_VERSION` | `version` 不是 `major.minor.patch` 加可选后缀 |
| `INVALID_MIN_HOST_VERSION` | `minHostVersion` 无法解析 |
| `HOST_VERSION_UNSUPPORTED` | 宿主版本低于 `minHostVersion` |
| `API_LEVEL_UNSUPPORTED` | `apiLevel` 不在 `MIN_SUPPORTED_API_LEVEL..PLUGIN_API_LEVEL` 范围内 |
| `UI_API_LEVEL_UNSUPPORTED` | `ui.apiLevel` 不在 `1..HOST_UI_API_LEVEL` 范围内；警告，UI 被停用 |
| `ENTRY_CLASS_MISSING` / `INVALID_ENTRY_CLASS` | `entryClass` 缺失、过长或不是合法类名 |
| `MISSING_TEXT` / `INVALID_TEXT` | `name`/`summary` 缺少 `default`，或文本键为空 |
| `INVALID_ICON` | `icon` 不是安全的相对资源路径 |
| `INVALID_URL` | `homepage` 不是 `http(s)` 链接 |
| `INVALID_PROVIDES` | `provides` 条目非法或重复 |
| `MISSING_CAPABILITIES` | 缺少 `capabilities` |
| `INVALID_CAPABILITY` | `capabilities` 含未知线名 |
| `INVALID_UI_SLOT` | `provides.uiSlots` 中的 id 未通过 `SlotIds.matches` |
| `INVALID_SKILL` | 返回的技能 id、Markdown 或文件引用非法 |
| `INVALID_PERMISSION` | `permissions` 含未知或重复值 |
| `PERMISSION_WITHOUT_CAPABILITY` | 权限所需能力未声明 |
| `COMPONENT_WITHOUT_CAPABILITY` | 启用的组件所需能力未声明 |
| `INVALID_DEEPLINK` | 深链路径格式错误或重复 |

校验通过后，安装仍可能失败：

| 失败 | 原因与处理 |
|---|---|
| 签名校验失败 | 包在签名后被修改、密钥对不匹配，或签名条目缺失。从干净的 `assemblePlugin` 输出重新执行 `signPlugin` |
| 发布者不匹配 | 新版本用了不同密钥。更新必须沿用首次安装的密钥 |
| 版本冲突 | 版本不高于已安装版本，或同版本内容不同 |
| 工具名冲突 | `provides.tools` 与宿主保留名或已安装插件冲突 |
| `ClassNotFoundException` / `NoSuchMethodException` | `entryClass` 错误，或类没有公开无参构造器 |
| 运行时 `PluginServiceUnavailable` | 使用了清单未声明能力的服务访问器 |
| 插槽或页面不出现 | 插槽 id 未通过 `SlotIds.matches`、页面不在 `ui()` 中，或 `ui.apiLevel`/`ui.kotlin`/`ui.compose` 与宿主不匹配 |
