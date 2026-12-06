# Sora Relay

Relay, account, presence, cross-device Sora routing, and shared-memory server for Sora Android and Desktop devices.

A single self-hosted service that lets multiple Sora devices act as one assistant: it tracks live presence, routes bot sessions, multi-device groups (`groups-v1`), `mesh-v2` Sora host handovers, workspace/device files (`device-fs`), bot timers (`bot-timers`), and `present` media chunks, and holds shared Memory v3 state across your devices.

## What It Does

- **Account and devices**: one account per deployment, persistent `installId` deduplication on `/v1/pair/enroll`, revocable per-device tokens (`PATCH`/`DELETE /v1/devices/:id`), short-lived pairing codes, QR/link onboarding, and instant `device_removed` broadcasts.
- **Presence**: online state derived strictly from active WebSocket sessions, never self-reported.
- **Routing & Sora (`mesh-v2`)**: validates and routes remote bot actions (`bot.*`), group coordination (`group.*`), workspace/device files (`file.*`, `fs.*`), artifact streams (`artifact.read_chunk`), and live Sora host failover (`super.*` including `super.cancel_handover`) under Wire Protocol `v2`.
- **Shared memory**: incremental Memory v3 sync (`/v3/memory/push`, `/v3/memory/pull`) for blocks, entities, events, relations, and proposals with LWW merge and consolidation leases (`/v3/memory/consolidation-lease`), plus shared account profile (`/v1/profile`) and group metadata (`/v1/groups*`).
- **Limits**: WebSocket frames up to 8 MiB; single route result up to 4 MiB (`payload_too_large` error without dropping the socket); HTTP JSON bodies up to 64 KiB (4 MiB for Memory v3 push) with 30 s body timeout.
- **Transport**: HTTPS and WSS pinned by CA SHA-256 fingerprint (`#fp=...`).

It never runs models, executes tools, or inspects private chat payloads.

## Repository Layout

```text
packages/protocol/   Wire protocol shared with Sora clients + JSON test vectors
apps/relay/src/      HTTP & WebSocket server, configuration, SQLite persistence
apps/relay/test/     Server & realtime test suite
apps/relay/scripts/  Deployment and certificate helper scripts
```

## Requirements

- Node.js 24 or newer
- Reachable Linux/container host

## Run

```bash
pnpm install
SORA_PORT=8443 SORA_HOST=0.0.0.0 pnpm --filter @sora/relay start
```

`GET /v1/health` returns the active version, wire protocol version, CA fingerprint, and server capabilities. Reads `SORA_*` environment variables (`HOST`, `PORT`, `DATA_DIR`, `CERT`, `KEY`, `CA`, `PUBLIC_ORIGIN`, `LAN_ORIGIN`).

For Docker or systemd (`sora-relay.service`) deployment and TLS setup, see [Self-Hosting Relay](../../docs/user/self-hosting-relay.md).

## Development

```bash
pnpm --filter @sora/relay typecheck
pnpm --filter @sora/relay test
pnpm --filter @sora/relay dev
```

## Protocol

Canonical wire definitions, validation rules, Memory v3 schemas, and cross-language test vectors live in [`packages/protocol`](../../packages/protocol) (`@sora/protocol`).

## License

Apache-2.0. See [LICENSE](../../LICENSE).
