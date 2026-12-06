---
title: 自部署中继
description: 用 Docker 或 systemd 部署 Sora 中继，签发 TLS 证书，并通过 CA 指纹固定配对 Android 与桌面设备。
outline: deep
---

# 自部署中继

中继（`apps/relay`）是一个可选的 Node.js 服务，让多台 Sora 设备像一个助手一样协同：维护在线状态、路由 Bot 会话与多端群组协作、支持 Sora 宿主热切换、传输工作区与设备文件、同步定时任务，并保存共享的 Memory v3 状态。

模型和工具由客户端调用。中继会处理配对、任务转发、附件传输与已配置的记忆同步，部署的数据目录因此需要持久化。模型服务商的 API Key 由客户端保存。

## 能力概览

| 能力 | 说明 |
| --- | --- |
| **账号与设备** | 一个部署对应一个账号，设备 token 可吊销，支持短时效配对码与扫码/链接入网。 |
| **在线状态** | 在线状态完全由 WebSocket 活跃连接推导，不采信客户端自报。 |
| **路由** | 远程 Bot 操作、多端群组协作（`groups-v1`）、工作区与设备文件传输（`device-fs`）、产物分块与 Sora 宿主热切换。 |
| **共享记忆** | Memory v3 增量同步（档案、实体、事件、关系与建议），最后写入优先合并，并带整理租约。 |
| **传输安全** | HTTPS 与 WSS，使用 CA SHA-256 指纹固定。 |

## 运行要求

- Node.js 24 或更高版本（服务端直接运行 TypeScript）。
- 一台可访问的 Linux 主机或容器平台。
- 一对 TLS 证书/私钥 —— 自签名即可，因为客户端固定的是 CA 指纹。
- 一个可持久化的数据目录。

## 用 Docker 运行

统一发布会在 GitHub Container Registry 提供版本镜像。当前发布镜像面向 Linux x86-64。

```bash
docker run -d \
  --name sora-relay \
  --restart unless-stopped \
  -p 8443:8443 \
  -v sora-relay-data:/data \
  ghcr.io/sadami3066/sora-relay:latest
```

首次启动时容器会创建账号并打印一次性的登录密钥：

```bash
docker logs sora-relay
```

请保存好这个密钥 —— 它只显示一次，用于授权第一台设备。容器本身以非 root 用户运行，数据目录就是 `/data`，因此上面的数据卷足以完成备份。

如需 TLS，把证书文件挂载进容器并设置 `SORA_CERT`、`SORA_KEY` 与 `SORA_CA`。面向公网的部署也可以在容器前面用反向代理（Caddy、Nginx）终止 TLS，再转发到 8443 端口。

## 从源码运行

```bash
git clone https://github.com/Sadami3066/Sora.git
cd Sora
pnpm install

# 自动签发自签名 TLS 证书、启动中继并打印配对链接
./apps/relay/scripts/dev-relay.sh
```

`dev-relay.sh` 会检测局域网地址、按需创建 `certs/`、打印配对链接与 CA 指纹，然后启动服务。这是在家庭网络中体验多端同步最快的方式。

也可以直接启动服务：

```bash
SORA_HOST=0.0.0.0 \
SORA_PORT=8443 \
SORA_DATA_DIR=/opt/sora-relay/data \
SORA_CERT=/opt/sora-relay/certs/server.crt \
SORA_KEY=/opt/sora-relay/certs/server.key \
SORA_CA=/opt/sora-relay/certs/ca.crt \
pnpm --filter @sora/relay start
```

## TLS 证书与 CA 指纹固定

为你的地址生成自签名 CA 与服务端证书：

```bash
SORA_CERT_IPS="192.168.1.50" ./apps/relay/scripts/gen-cert.sh ./certs
```

脚本会生成：

| 文件 | 用途 |
| --- | --- |
| `ca.crt` | CA 证书，由 `GET /v1/ca` 返回，客户端据此固定指纹。 |
| `server.crt`、`server.key` | 服务端证书与私钥。 |
| `fingerprint.txt` | 写入配对链接（`#fp=…`）的 CA SHA-256 指纹。 |

证书默认包含 `127.0.0.1`、`localhost`，以及通过 `SORA_CERT_IPS` 传入的所有 IP。可用 `SORA_CERT_DAYS` 调整有效期。

配对链接把指纹放在 URL 片段中：`https://<主机>:8443/#fp=<sha256>`。当服务器出示的 CA 与指纹不一致时，Sora 客户端会直接拒绝连接，因此被污染的 DNS 或中间人代理无法悄悄冒充中继。由于客户端自行校验 CA，证书并不需要由公共机构签发。

## systemd 单元示例

```ini
[Unit]
Description=Sora Relay Service
After=network-online.target
Wants=network-online.target

[Service]
Type=simple
WorkingDirectory=/opt/sora-relay/apps/relay
Environment=SORA_HOST=0.0.0.0
Environment=SORA_PORT=443
Environment=SORA_DATA_DIR=/opt/sora-relay/data
Environment=SORA_CERT=/opt/sora-relay/certs/server.crt
Environment=SORA_KEY=/opt/sora-relay/certs/server.key
Environment=SORA_CA=/opt/sora-relay/certs/ca.crt
ExecStart=/usr/bin/node src/server/index.ts
Restart=always
RestartSec=3

[Install]
WantedBy=multi-user.target
```

```bash
sudo systemctl daemon-reload
sudo systemctl enable --now sora-relay
sudo journalctl -u sora-relay -f
```

一次性登录密钥只会出现在日志里；如果在第一台设备配对前丢失，只能清空数据目录后重新开始。

## 环境变量

| 变量 | 默认值 | 作用 |
| --- | --- | --- |
| `SORA_HOST` | `0.0.0.0` | 监听地址。 |
| `SORA_PORT` | `8443` | 监听端口（`0` 用于测试时随机分配端口）。 |
| `SORA_DATA_DIR` | `apps/relay/data` | SQLite（`relay.db`）存储目录。 |
| `SORA_CERT` | 未设置 | 服务端 TLS 证书 PEM 路径。 |
| `SORA_KEY` | 未设置 | 服务端 TLS 私钥 PEM 路径，必须与 `SORA_CERT` 一起设置。 |
| `SORA_CA` | 未设置 | CA 证书 PEM 路径，由 `GET /v1/ca` 返回供客户端固定指纹。 |
| `SORA_PUBLIC_ORIGIN` | 未设置 | 配对链接中展示的公网 `https://…` 地址。 |
| `SORA_LAN_ORIGIN` | 未设置 | 配对链接中展示的局域网 `https://…` 地址。 |

如果未配置证书对，服务会打印警告并以明文 HTTP 监听 —— 仅建议在可信局域网或 TLS 终止代理之后使用。

## 健康检查与接口

| 接口 | 方法 | 用途 |
| --- | --- | --- |
| `/v1/health` | GET | 返回版本、协议版本、CA 指纹与能力列表。 |
| `/v1/ca` | GET | 返回 CA 证书 PEM，用于指纹固定。 |
| `/v1/pair/enroll` | POST | 使用登录密钥或配对码让设备入网（通过持久化 `installId` 自动替换同安装旧设备）。 |
| `/v1/pair/code` | POST | 生成短时效配对码（需认证）。 |
| `/v1/profile` | GET / PUT | 多设备共享的账号资料。 |
| `/v1/groups*` | GET / POST / PUT / DELETE | 多端共享群组、成员管理与消息/回复同步。 |
| `/v1/devices` | GET | 列出已配对设备、在线状态与 Bot。 |
| `/v1/devices/<id>` | PATCH / DELETE | 重命名或吊销设备（广播 `device_removed`）。 |
| `/v1/super/host` | GET / PUT | 读取或切换 Sora 主宿主。 |
| `/v1/super/snapshot` | POST / GET | 上传或获取 Sora 宿主快照。 |
| `/v3/memory/push` | POST | 推送 Memory v3 增量变更。 |
| `/v3/memory/pull` | GET | 按序号拉取 Memory v3 变更。 |
| `/v3/memory/consolidation-lease` | POST / DELETE | 获取或释放记忆整理租约。 |

WebSocket 走同一来源，用于在线状态、Bot 与 Worker 路由以及实时同步。

### 限制

| 限制项 | 数值 |
| --- | --- |
| WebSocket 单帧 | 8 MiB |
| 单次路由结果 | 4 MiB（超限返回 `payload_too_large`，连接不断开） |
| HTTP JSON 请求体 | 64 KiB（Memory v3 推送为 4 MiB），30 秒读取超时 |
| 配对码有效期 | 短时效，按设备生成 |

## 配对设备

1. 启动中继，从日志中复制**登录密钥**。
2. 在第一台设备上打开**设置 → 连接设备**，粘贴配对链接（`https://<主机>:8443/#fp=…`），输入登录密钥。
3. 在账号页面为每台新设备生成配对码或二维码链接。配对码会过期，且不会暴露主密钥。
4. 确认新设备出现在设备列表中，再开始依赖它。

如果手机托管远程 Bot 时会离线，请把 Sora 加入电池优化白名单，以便 WebSocket 在后台重连。

## 备份、升级与安全

- **备份数据目录**（Docker 中的 `/data` 卷）即可保留账号、设备与共享记忆；SQLite 以 WAL 模式运行。
- **升级**时先备份，再拉取新镜像并重启容器；启动时会执行数据库结构迁移。
- **妥善保管登录密钥。** 同时拿到配对链接与密钥的人可以为自己的设备办理入网。
- **只暴露必要的端口**，及时更新主机；中继本身不需要 root 权限。
- **吊销**丢失的设备：在另一台已配对设备上操作，或通过接口删除。
- 所有 `SORA_*` 配置只从环境变量读取；不要把证书或密钥提交到仓库。

## 相关阅读

- [快速开始](/zh/guide/getting-started) —— 配对前两台设备。
- [Sora 多端协同](/zh/guide/orchestration) —— 在多台配对设备之间协同调度 Bot。
- [Memory v3 记忆](/zh/guide/memory) —— 设备之间同步什么。
