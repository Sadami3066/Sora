# Sora Relay

面向 Sora Android 与桌面设备的自托管中继、账号鉴权、在线状态感知、Sora 路由与共享记忆服务。

让你的手机与桌面设备协同为同一个个人助手：维护连接派生在线态、路由跨端 Bot 会话与多端群组（`groups-v1`）、支持 `mesh-v2` Sora 主宿主热切换、传输工作区/设备文件（`device-fs`）、同步定时任务（`bot-timers`）与 `present` 富媒体产物，并保存多端共享的 Memory v3 状态。

## 核心能力

- **账号与设备管理**：单实例单账号，基于持久化 `installId` 在 `/v1/pair/enroll` 自动替换旧设备记录；支持设备重命名与吊销（`PATCH`/`DELETE /v1/devices/:id`）、短时效配对码、扫码/深链入网，以及 `device_removed` 全网广播。
- **连接派生在线态**：在线状态完全由 WebSocket 活跃连接决定，不采信客户端自报。
- **路由与 Sora（`mesh-v2`）**：基于线协议 `v2` 转发远程 Bot 控制（`bot.*`）、群组协作（`group.*`）、工作区与设备文件系统（`file.*`、`fs.*`）、产物分块流（`artifact.read_chunk`）及 Sora 主宿主实时切换（`super.*`，含 `super.cancel_handover`）。
- **共享状态与 Memory v3 记忆**：增量同步（`/v3/memory/push`、`/v3/memory/pull`），含活档案、人物实体、事件待办、LWW 合并与整理互斥租约（`/v3/memory/consolidation-lease`），并提供跨端共享资料（`/v1/profile`）与群组元数据（`/v1/groups*`）。
- **边界与上限**：WebSocket 帧上限 8 MiB；单次路由结果上限 4 MiB（超限返回 `payload_too_large` 且不断开连接）；HTTP JSON 上限 64 KiB（Memory v3 推送 4 MiB），读取超时 30 秒。
- **传输安全**：基于自签 CA 指纹固定（`#fp=...`）的 HTTPS 与 WSS。

中继服务本身不运行大模型、不执行工具，也不解析私密会话内容。

## 目录结构

```text
packages/protocol/   全端共用线协议、校验与 JSON 测试向量（@sora/protocol）
apps/relay/src/      HTTP 与 WebSocket 服务端、配置与 SQLite 存储
apps/relay/test/     服务端与实时路由测试集
apps/relay/scripts/  部署与证书生成脚本
```

## 快速启动

```bash
pnpm install
SORA_PORT=8443 SORA_HOST=0.0.0.0 pnpm --filter @sora/relay start
```

`GET /v1/health` 返回服务版本、协议版本、CA 指纹与支持能力列表。环境变量读取 `SORA_*`（`HOST`、`PORT`、`DATA_DIR`、`CERT`、`KEY`、`CA`、`PUBLIC_ORIGIN`、`LAN_ORIGIN`）。

生产 Docker 与 systemd（`sora-relay.service`）配置见 [中继部署指南](../../docs/user/self-hosting-relay.md)。

## 开发与测试

```bash
pnpm --filter @sora/relay typecheck
pnpm --filter @sora/relay test
pnpm --filter @sora/relay dev
```

## 许可证

Apache-2.0，见 [LICENSE](../../LICENSE)。
