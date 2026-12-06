# Architecture

**Sora** is a multi-surface, local-first monorepo sharing one Kotlin Multiplatform runtime core across Android and Desktop, alongside a React/Electron workbench and an optional TypeScript/Node 24 self-hosted Relay.

```text
Sora/
├── core/
│   ├── runtime-api/    # Pure JVM contracts decoupling runtime engines from hosts
│   ├── runtime/        # KMP agent runtime: JSONL sessions, Sora, Memory v3, timers, MCP
│   └── relay/          # KMP relay client, remote bot/group gateway, Sora live failover
├── apps/
│   ├── android/        # Gradle Android app (:app) + :shell + :design + :plugin-api
│   ├── host/           # JVM desktop host daemon & CLI (Ktor HTTP/SSE + Browser bridge)
│   ├── web/            # React 19 + Vite UI workbench & built-in Browser panel
│   ├── desktop/        # Electron shell (tray, sora:// deep links, WebContentsView host)
│   └── relay/          # Node 24 HTTPS/WSS relay server + SQLite Memory v3 store
├── packages/
│   └── protocol/       # Canonical wire frames, validation schemas, JSON test vectors
└── plugins/
    ├── official/       # Nine official .ddp modules + :cli-common
    ├── template/       # Standalone third-party plugin starter
    └── sample/         # Deterministic host E2E & binary compat fixture
```

## Module Dependency Architecture

Module boundaries are enforced at build time on CI via Gradle `:verifyModuleBoundaries` and `:verifyPackageBoundaries`:

```mermaid
flowchart TD
    APP[":apps:android:app (Compose Client)"]
    HOST[":apps:host (JVM Host & Ktor API)"]
    SHELL[":apps:android:shell (Alpine proot & Root)"]
    PAPI[":apps:android:plugin-api (SDK 2.0.2)"]
    DSN[":apps:android:design (Design System 1.1.0)"]
    RLYC[":core:relay (Relay Client & Mesh v2)"]
    RTM[":core:runtime (Agent Runtime & Memory v3)"]
    RAPI[":core:runtime-api (Pure Contracts)"]

    APP --> RLYC
    APP --> RTM
    APP --> RAPI
    APP --> SHELL
    APP --> DSN
    APP --> PAPI

    HOST --> RLYC
    HOST --> RTM
    HOST --> RAPI

    RLYC --> RTM
    RLYC --> RAPI
    RTM --> RAPI
    PAPI --> DSN
```

| Module | Target | Responsibility |
|---|---|---|
| `:core:runtime-api` | Kotlin JVM | Pure interfaces for sessions, approvals, timers, memory scopes, and structured payloads |
| `:core:runtime` | KMP (`JvmCommon` + `Android`) | Agent loop, JSONL history ops, Sora coordination, Memory v3 SQLite/FTS5, skills, MCP, compaction |
| `:core:relay` | KMP (`JvmCommon` + `Android`) | CA-pinned Relay WSS transport, remote bot/session hosting, remote dispatch & groups (`GroupCoordinator`), `UnifiedSuperRuntime` |
| `:apps:host` | Kotlin JVM · Ktor · Clikt | Local HTTP/SSE server for Desktop/Web UI, `sora` CLI, local device FS, `DesktopBrowserTools` |
| `:apps:android:app` | Android (`io.github.sadami3066.sora`) | Jetpack Compose client, Fluid Nebula Aura overlay, ADB/virtual screen engine, mini-apps, `.ddp` loader |
| `:apps:android:shell` | Android Library | Bundled Alpine Linux / `proot` execution environment and Root chroot support |
| `:apps:android:design` | Android / Published (`1.1.0`) | Shared typography, light/dark themes, icons, and components (`Design` & Sora palette) |
| `:apps:android:plugin-api` | Android / Published (`2.0.2`) | Binary-stable host-to-plugin ABI (API level 7, host UI API level 3) |

## Cross-Device Sora & Desktop Browser Flow

```mermaid
sequenceDiagram
    participant UI as "Web / Electron UI"
    participant Host as "JVM Host (apps/host)"
    participant Sora as "UnifiedSuperRuntime (core/relay)"
    participant Relay as "Sora Relay (apps/relay)"
    participant Phone as "Android Phone (apps/android)"

    UI->>Host: "POST /api/v1/super/prompt (Sora command)"
    Host->>Sora: "Dispatch local & remote workers"
    Sora->>Host: "DesktopBrowserTools RPC (browser.navigate / click / type)"
    Host->>UI: "Electron WebContentsView action + live take-over banner"
    Sora->>Relay: "bot.* / group.* / mesh-v2 frames over WSS"
    Relay->>Phone: "Route task to paired Android bot"
    Phone-->>UI: "Stream dispatch progress, approvals & artifacts"
```

## Runtime Invariants

- **JSONL authority**: session JSONL files under `~/.sora` are the single source of truth; session lists, pins, archives, and unread counts are derived projections.
- **Dynamic environment resolution**: `HostEnvironmentProvider` resolves Android execution tiers (`Normal` / `Wireless ADB` / `Root`) per tool call via `DynamicShellExecutor` / `DynamicFileSystem` rather than caching a fixed snapshot at session creation.
- **Process steps vs Answer cards**: tool calls stream execution status/arguments/output inline, while rich structured deliverables from plugins (`present` / cards) render as clean cards in the response surface.
- **Desktop Browser safety & live take-over**: `DesktopBrowserTools` strips model-supplied `"approved"` bypass flags, enforces per-site policies (`allow` / `ask` / `deny`) and user pause/take-over state (`userPaused`), and automatically allows routine browsing in `WORKSPACE_AUTO` / `FULL_AUTO` permission modes while still blocking `deny` sites.
- **Sora isolation & Host Handover (`mesh-v2`)**: the coordinator conversation (`super/router/session.jsonl`) dispatches directly to single-session bots (`BotDispatchTracker` + `RemoteBotDispatchClient`). `UnifiedSuperRuntime` coordinates active Sora host ownership, `super.cancel_handover` recovery, and safe snapshot export/rollback across paired devices.
- **In-app Android updater contract**: [`UpdatePolicy.kt`](../../apps/android/app/src/main/kotlin/io/github/sadami3066/sora/data/update/UpdatePolicy.kt) polls `/releases/latest` on `Sadami3066/Sora`, prefers `Sora-<version>.apk` and compares its GitHub asset SHA-256 digest when available. When there is no digest, it checks the advertised size if available. It also checks the APK application ID and version code before installation. The unified `vX.Y.Z` release is the latest app release. It includes the Android APK alongside desktop, Host, and Relay packages.

## Desktop Stack (`apps/desktop` & `apps/web`)

- **Electron Shell (`apps/desktop`)**: manages window lifecycle, native menus/tray, `sora://` deep links, IPC bridge (`sora:*`), sidecar process lifecycle for `:apps:host:installDist`, and `EmbeddedBrowserManager` (`WebContentsView` tabs, persistent/ephemeral partitions, element picker screenshots, CDP gate).
- **Web Workbench (`apps/web`)**: React 19 + Tailwind + Zustand client consuming the Host HTTP/SSE API (`/api/v1/events` stream + REST routes verified by `apiContract.test.ts`), providing split preview editors, git diffs, terminal, management console, and embedded browser controls.

## Memory v3 (`core/runtime` & `core/relay`)

- Stored locally in SQLite (`memory.db`, WAL + FTS5) across four budgets: `memory_blocks` (living profile), `entities` / `entity_relations` (people & topics), `memory_events` / `event_entities` (timeline & to-dos), plus proposals, audit history, and sync cursors.
- `MemoryContextRenderer` injects bounded per-turn context; `MemoryAgentService` schedules fast/deep consolidation with cross-device mutual exclusion via Relay leases (`/v3/memory/consolidation-lease`).
- `MemorySyncStorage` synchronizes incrementally over `/v3/memory/push` and `/v3/memory/pull` with per-bot scoping (`PERSONAL` / `WORK_ONLY` / `OFF`).

## Relay & Protocol (`apps/relay`, `packages/protocol`)

- **`@sora/protocol`**: canonical TypeScript definitions, runtime frame validators, `bot.*` / `group.*` / `file.*` / `fs.*` / `artifact.*` / `super.*` / `mesh-v2` methods (Protocol v2), Memory v3 schemas, and shared JSON test vectors under `vectors/`.
- **`@sora/relay`**: Node 24 HTTPS/WSS service with `node:sqlite`. Connection-derived device presence, CA fingerprint pinning (`#fp=...`), max 8 MiB WebSocket frames, 4 MiB route results (`payload_too_large` structured errors), 64 KiB JSON HTTP limit (4 MiB for Memory v3 push), 30 s body timeout. Configured via `SORA_*` environment variables.

## External Companion Repositories

- **`Sora-KotlinSDK`**: KMP agent runtime (`pi-ai`, `pi-agent`, `pi-mcp`, `pi-coding-agent`, group `io.github.sadami3066.sora.sdk`) consumed via `Sora-Maven` (or `-Psora.localSdk=true`).
- **`Sora-Market`**: ECDSA-signed `registry.json` + `.sig` deployed via GitHub Pages for community plugins, skills, and MCP servers.
- **`Sora-Maven`**: Static GitHub Pages Maven repository at `https://sadami3066.github.io/Sora-Maven` hosting `Sora-KotlinSDK`, `plugin-api`, and `design`.
- **`sora-website`**, **`Sora-Purge`**, **`sysu-materials-sora`**: Web showcase and ecosystem plugin repositories built against `Sora-Maven`.
