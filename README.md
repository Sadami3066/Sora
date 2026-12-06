<div align="center">

<img src="docs/media/mascot.webp" width="92" alt="Sora" />

# Sora

### Local-First Cross-Device Personal Super Agent

**Dedicated Bots · Multi-Device Groups · Per-Bot Workbench & Browser · Self-Hosted Relay Mesh**

English · [简体中文](README.cn.md)

<p>
  <a href="https://github.com/Sadami3066/Sora/releases/latest"><img src="https://img.shields.io/github/v/release/Sadami3066/Sora?style=for-the-badge&logo=github&label=Download&color=2563EB" alt="Download latest Sora release" /></a>
  <a href="https://sadami3066.github.io/Sora/"><img src="https://img.shields.io/badge/Docs_%26_Plugin_API-sadami3066.github.io%2FSora-141A24?style=for-the-badge&logo=vitepress&logoColor=white" alt="Sora documentation and plugin API" /></a>
  <a href="https://milous.me/blog/#post/sora-personal-super-agent"><img src="https://img.shields.io/badge/Architecture_Blog-milous.me-0F766E?style=for-the-badge&logo=bookstack&logoColor=white" alt="Sora architecture blog post" /></a>
</p>

<p>
  <img src="https://img.shields.io/badge/Android-10%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 10+" />
  <img src="https://img.shields.io/badge/Desktop-Windows%20%7C%20macOS%20%7C%20Linux-444F63?style=flat-square" alt="Windows, macOS, and Linux" />
  <img src="https://img.shields.io/badge/Relay-Self--Hosted%20v2-6366F1?style=flat-square" alt="Self-Hosted Relay v2" />
  <img src="https://img.shields.io/badge/License-Apache--2.0-2563EB?style=flat-square" alt="Apache-2.0" />
</p>

[Highlights](#why-sora) · [Desktop Workbench](#desktop-workbench--remote-terminal) · [Android Client](#native-android-showcase) · [Relay Mesh](#cross-device-relay-v2-mesh) · [Install](#installation) · [Architecture](#architecture-and-development) · [Community](#community--acknowledgements)

<br />

<img src="docs/media/screenshots/hero-desktop-browser.jpg" width="100%" alt="Sora Desktop workbench with multi-device sidebar and built-in take-over browser" />
<br />
<sub>Unified multi-device roster (Main Phone, Root Phone, PC, and Server) alongside the per-bot Desktop workbench and built-in agent browser with instant human take-over.</sub>

</div>

---

## Why Sora

Sora brings **Personal Memory**, **Coding & Workspace Execution**, and **Cross-Device Orchestration** into one local-first system shared across your Android phone, desktop computers, and headless Linux servers:

- **Single-Session Direct Bots with Snapshot Archives.** Each Bot keeps one continuous conversation with its own `AGENTS.md`, default model/thinking level, custom working directory, tool approvals, skills, MCP servers, and memory scope — plus instant archive-and-reset with full read-only history browsing.
- **Multi-Device Groups & Team Orchestration.** Put Bots from your phone, desktop, and GPU/Linux server into one shared Group thread, address specific members with `@`, stream replies and deliverables in parallel, set per-member scheduled timers, and optionally let Sora orchestrate the group.
- **Per-Bot Desktop Workbench + Take-Over Browser + Remote Terminal.** Every Bot, Group, and Sora conversation owns an isolated right sidebar on Desktop/Web: Workspace Files & Code/Diff preview, an Embedded Browser you can **Take over** / **Resume**, and interactive local or **Relay-streamed Remote PTY Terminals**.
- **Native Android Super Agent.** System default assistant trigger with the **Nebula Aura** floating overlay, an on-device **Alpine Linux (`proot`)** workspace, **Standard / Wireless ADB / Root** access tiers, **Background Virtual Display** app automation, AI-generated **Miniapps**, and **Ed25519-signed `.ddp` plugins**.
- **Local-First Authority, Zero Telemetry.** Conversations stay in local JSONL files and **Memory v3** lives in local SQLite (`WAL + FTS5 + relationship graph`) with undoable activity history. **No telemetry or DAU tracking is built in.**

---

## Cross-Device Groups & Dedicated Bots

<table>
<tr>
<td width="58%" valign="top">
<img src="docs/media/screenshots/desktop-group-dark.jpg" width="100%" alt="Cross-device group collaboration in Sora Desktop" />
</td>
<td width="42%" valign="middle">

### One Group, Multiple Paired Devices

- **Cross-device `@` routing.** Invite local and remote Bots into a single Group; dispatch prompts to all members or `@` specific roles across phone and PC.
- **Unified `present` deliverables.** Images, videos, HTML previews, and workspace files produced on any phone, desktop, or remote server preview inline and download reliably over `artifact.read_chunk → fs.read_chunk → file.read_chunk`.
- **Target-specific Group Timers.** Schedule recurring or one-shot checks aimed directly at selected Group members with automatic cleanup if membership changes.

</td>
</tr>
<tr>
<td width="42%" valign="middle">

### Per-Bot Scope Isolation

- **Per-bot right workbench.** Switching between Bots, Groups, or Sora switches open workbench tabs, current file path, unsaved editor drafts, embedded browser tabs, and terminal sessions cleanly.
- **Remote Terminal streaming.** Connect straight from your Desktop terminal panel into paired online devices over Relay v2 streaming PTY routes (`terminal.list` / `open` / `subscribe` / `input` / `resize` / `close`).
- **Focused aesthetics.** Custom Sora and Bot avatars follow your selection consistently across app icons, headers, empty states, and floating overlays.

</td>
<td width="58%" valign="top">
<img src="docs/media/screenshots/desktop-bot-dark.jpg" width="100%" alt="Dedicated remote server Bot workspace in Starfield Dark" />
</td>
</tr>
</table>

---

## Native Android Showcase

<div align="center">

<table>
<tr>
<td align="center" width="25%">
<img src="docs/media/screenshots/android-drawer.jpg" width="100%" alt="Android multi-device navigation drawer" />
<br />
<sub><b>Multi-Device Drawer</b><br />Live status across phone, root device, PC & server</sub>
</td>
<td align="center" width="25%">
<img src="docs/media/screenshots/android-group.jpg" width="100%" alt="Android cross-device group chat" />
<br />
<sub><b>Cross-Device Groups</b><br />Collaborate with @ mentions & parallel replies</sub>
</td>
<td align="center" width="25%">
<img src="docs/media/screenshots/android-home.jpg" width="100%" alt="Android calm home workspace" />
<br />
<sub><b>Custom Identity & Themes</b><br />Minimal Light / Starfield Dark + Nebula Aura</sub>
</td>
<td align="center" width="25%">
<img src="docs/media/screenshots/android-virtual-screen.jpg" width="100%" alt="Android background virtual display automation" />
<br />
<sub><b>Virtual Display</b><br />Run mobile UI tasks off-screen with live preview</sub>
</td>
</tr>
<tr>
<td align="center" width="25%">
<img src="docs/media/screenshots/android-miniapp.jpg" width="100%" alt="Android on-device miniapps" />
<br />
<sub><b>Miniapps</b><br />Generate interactive tools directly in chat</sub>
</td>
<td align="center" width="25%">
<img src="docs/media/screenshots/android-skills.jpg" width="100%" alt="Android skills market" />
<br />
<sub><b>Skills Market</b><br />Search, install, and scope per-Bot skills</sub>
</td>
<td align="center" width="25%">
<img src="docs/media/screenshots/android-plugins.jpg" width="100%" alt="Android signed plugin ecosystem" />
<br />
<sub><b>Signed .ddp Plugins</b><br />Maps, Feishu, WeCom, Rail, Ride, Mail & more</sub>
</td>
<td align="center" width="25%">
<img src="docs/media/screenshots/android-mesh.jpg" width="100%" alt="Android Relay v2 mesh connection" />
<br />
<sub><b>Relay v2 Mesh</b><br />QR pairing, device availability & Memory sync</sub>
</td>
</tr>
</table>

</div>

---

## Cross-Device Relay v2 Mesh

Use Sora standalone on a single device with zero server dependencies, or run the lightweight self-hosted **Relay** (`@sora/relay`, Node.js 24 + SQLite) to bridge your own fleet over **HTTPS / WSS with CA-fingerprint pinning**:

- **Stable Device Identity (`installId`).** Rejoining or re-pairing a device cleanly replaces its prior record without leaving duplicate offline Bots.
- **Mesh Host Handover (`mesh-v2`).** Exactly one active device hosts the Sora coordinator thread at a time, with atomic snapshots and recoverable host handovers (`super.cancel_handover`).
- **Incremental Memory v3 Sync.** Four-budget structured memory (living profile, people & relations, timeline & to-dos, deep FTS5 index) consolidated via Fast Pass / Deep Dream and synced incrementally across paired devices under consolidation leases.
- **Scope-Confined Transfers.** Strict SHA-256 verification and path-safety confinement for remote workspace browsing, device filesystem reads, and `present` deliverables.

---

## Desktop Workbench & CLI

- **Desktop client (Windows, macOS, Linux).** Electron shell + React 19 Vite workbench + bundled JVM `sora` host sidecar, deep-link pairing (`sora://`), Git worktrees & checkpoints, and side-by-side code/diff previews.
- **Standalone Host & CLI.** Run `sora` interactively, single-turn with `sora -p`, serve a local Web workbench with `sora serve` / `sora web`, or embed via JSON-RPC (`sora --mode rpc`).
- **42+ Model Providers.** Built-in API key and OAuth flows plus custom OpenAI-compatible and local model endpoints, with per-session model & thinking levels (`off` to `max`) and automatic context compaction.

---

## Installation

Download release builds and verify checksums (`SHA256SUMS.txt`) from [GitHub Releases](https://github.com/Sadami3066/Sora/releases/latest):

| Platform | Artifact | Requirements |
| --- | --- | --- |
| Android | Signed universal `.apk` | Android 10+ (`arm64-v8a` for bundled Alpine Linux) |
| Windows | `*-setup.exe` / `*-portable.exe` | Windows 10/11 (`x64`) |
| macOS | `.dmg` / `.zip` (`arm64` / `x64`) | macOS 12+ |
| Linux | `AppImage`, `.deb`, `.rpm`, `.tar.gz` | Linux `x86-64` |
| Standalone Host CLI | `sora-host-<version>-<platform>.tar.gz` / `.zip` | Bundled JVM |
| Self-hosted Relay | `ghcr.io/sadami3066/sora-relay:latest` or `.tar.gz` | Linux `x86-64` Docker or Node.js 24+ |

<details>
<summary>Quick Self-Hosted Relay Setup & Upgrading from Earlier Versions</summary>

1. Deploy a self-hosted Relay (for internet-facing TLS setup, see the [Relay guide](https://sadami3066.github.io/Sora/guide/self-hosting-relay)):

```bash
docker run -d --name sora-relay \
  -p 8443:8443 -v sora-relay-data:/data \
  ghcr.io/sadami3066/sora-relay:latest
```

2. Or launch locally from source with an automatic LAN TLS certificate and QR pairing link:

```bash
pnpm install
./apps/relay/scripts/dev-relay.sh
```

- Upgrading from an earlier Android package? See the [Android install & upgrade notes](https://sadami3066.github.io/Sora/guide/getting-started#install-on-android).

</details>

---

## Privacy and Security Boundaries

| Area | Security Model |
| --- | --- |
| **Local Data & Models** | Standalone use requires no Sora account. Prompts and tool payloads are sent only to the model providers, plugins, and MCP servers you explicitly enable. |
| **Self-Hosted Relay** | Relay handles device pairing, encrypted transport routing, artifact chunk streaming, and incremental memory sync. Model API keys remain on each owning device. |
| **Android Isolation** | Standard & Wireless ADB modes run Alpine inside `proot` user space; Root mode uses system root access directly. Signed `.ddp` plugins are Ed25519-verified before load and run inside the app process — install only from Sora Market or trusted publishers. |
| **Path & Secret Safety** | Workspace/device file transfers validate canonical paths and block `.git`, `.ssh`, `.gnupg`, `.aws`, `.kube`, and credential files. Embedded browser sessions support instant human **Take over** for logins and payments. |

---

## Architecture and Development

- **Documentation Portal:** [sadami3066.github.io/Sora](https://sadami3066.github.io/Sora/) ([Getting Started](https://sadami3066.github.io/Sora/guide/getting-started) · [Android](https://sadami3066.github.io/Sora/guide/android) · [Desktop](https://sadami3066.github.io/Sora/guide/desktop) · [Orchestration](https://sadami3066.github.io/Sora/guide/orchestration) · [Memory v3](https://sadami3066.github.io/Sora/guide/memory) · [Plugin SDK](https://sadami3066.github.io/Sora/plugins/overview) · [Architecture](https://sadami3066.github.io/Sora/architecture/overview))
- **Deep-Dive Architecture Article:** [Sora — Building a Personal Super Agent](https://milous.me/blog/#post/sora-personal-super-agent) *(covers foundational KMP & Super Agent design prior to `0.1.x` Groups and Remote Terminal additions)*

```mermaid
flowchart LR
    subgraph Mobile["Android · apps/android"]
        AND["Sora Android (Compose)"]
        OVL["Nebula Aura · Alpine proot · ADB / Virtual Display"]
        PLUG["Ed25519-signed .ddp plugins"]
        AND --- OVL
        AND <--> PLUG
    end

    subgraph Desktop["Desktop · Windows / macOS / Linux"]
        EL["Electron Shell (apps/desktop)"]
        WEB["React 19 Workbench & Per-Bot Browser (apps/web)"]
        HOST["JVM Host Daemon & CLI (apps/host · Ktor)"]
        EL <--> WEB
        WEB <-->|"HTTP / SSE"| HOST
    end

    subgraph Core["Shared KMP Runtime"]
        RT["core/runtime · core/relay · core/runtime-api"]
        DATA["JSONL Sessions · Memory v3 (SQLite/FTS5) · Groups & Sora"]
        RT --- DATA
    end

    subgraph Relay["Optional Self-Hosted Relay v2"]
        RLY["@sora/relay (Node 24 · SQLite)"]
        PRT["@sora/protocol (Wire Contract & Test Vectors)"]
        RLY --- PRT
    end

    AND --> Core
    HOST --> Core
    AND <-->|"WSS / HTTPS · CA Pinning"| Relay
    HOST <-->|"WSS / HTTPS · mesh-v2 & PTY Stream"| Relay
```

<details>
<summary>Repository Modules, Companion Repositories & Source Build Commands</summary>

### Repository Modules

| Path | Stack | Responsibility |
| --- | --- | --- |
| [core/runtime-api/](core/runtime-api/) | Kotlin JVM | Pure contracts for tools, approvals, memory, and runtime state |
| [core/runtime/](core/runtime/) | Kotlin Multiplatform | JSONL session engine, Sora/Group coordination, Memory v3, goals, jobs, timers, skills, MCP |
| [core/relay/](core/relay/) | Kotlin Multiplatform | Relay client, cross-device Bot/Group routing, remote terminal streaming, artifact transfers, `mesh-v2` handover |
| [apps/android/](apps/android/) | Kotlin · Compose | Android app, Nebula Aura overlay, Alpine/`proot`, Wireless ADB, Virtual Display, `:design`, `:plugin-api` |
| [apps/host/](apps/host/) | Kotlin · Ktor · Clikt | Host daemon, standalone `sora` CLI, local REST/SSE API, PTY & browser bridge |
| [apps/web/](apps/web/) | React 19 · TypeScript · Vite | Desktop & web workbench, per-bot sidebar panels, group views, settings |
| [apps/desktop/](apps/desktop/) | Electron · TypeScript | Desktop shell, tray, `sora://` deep links, multi-scope embedded browser |
| [apps/relay/](apps/relay/) | Node.js 24 · TypeScript · SQLite | Self-hosted Relay for pairing, routing, host election, and memory sync |
| [packages/protocol/](packages/protocol/) | TypeScript · JSON | Canonical Relay v2 frame validators and cross-language test vectors |
| [plugins/](plugins/) | Kotlin · `.ddp` | Official plugins, `mcpui-demo` sample, and starter template |
| [docs-site/](docs-site/) | VitePress | Bilingual documentation site |

### Companion Repositories

| Repository | Purpose |
| --- | --- |
| [Sadami3066/Sora-KotlinSDK](https://github.com/Sadami3066/Sora-KotlinSDK) | KMP agent SDK for model transport, agent loops, session persistence, and compaction |
| [Sadami3066/Sora-Market](https://github.com/Sadami3066/Sora-Market) | ECDSA-signed catalog of plugins, skills, and remote MCP services |
| [Sadami3066/Sora-Maven](https://github.com/Sadami3066/Sora-Maven) | Static Maven repository for the SDK, `plugin-api`, and `design` |
| [Sadami3066/sora-website](https://github.com/Sadami3066/sora-website) | Product showcase website source |
| [Sora-Purge](https://github.com/Sadami3066/Sora-Purge) · [sysu-materials-sora](https://github.com/Sadami3066/sysu-materials-sora) | Third-party `.ddp` plugin examples built against `Sora-Maven` |

### Build from Source

Requires **JDK 21** (and **Android SDK 36** for Android/plugin builds), **Node.js 24+**, and the **pnpm** version in `package.json`:

```bash
# Desktop workbench locally (Host + Web + Electron)
pnpm install
pnpm build:web
./scripts/gradlew-locked -Psora.hostOnly=true :apps:host:installDist --no-daemon
pnpm dev:desktop

# TypeScript checks & tests
pnpm check:ts

# Shared core & Host JVM tests (without Android SDK)
./scripts/gradlew-locked -Psora.hostOnly=true \
  :verifyModuleBoundaries :core:runtime:jvmTest :core:relay:jvmTest :apps:host:check

# Docs site preview
pnpm dev:docs
```

To develop against a sibling `../Sora-KotlinSDK` checkout, pass `-Psora.localSdk=true` or set `SORA_LOCAL_SDK=1`.

</details>

---

## Community & Acknowledgements

<table>
<tr>
<td width="180" align="center">
<img src="docs/media/wechat-group-qr.jpg" width="156" alt="Sora WeChat Community Group QR Code" />
<br />
<sub><b>WeChat Community Group</b></sub>
</td>
<td valign="middle">

- **WeChat User Group:** Scan the QR code to join discussions, relay tips, and plugin development feedback.
- **LINUX DO Community:** The development and promotion of this project are inspired and supported by the [LINUX DO](https://linux.do) community. Feel free to join the community for discussions and feedback.
- **Documentation & Releases:** [Documentation Site](https://sadami3066.github.io/Sora/) · [GitHub Releases](https://github.com/Sadami3066/Sora/releases/latest) · [Architecture Blog](https://milous.me/blog/#post/sora-personal-super-agent)

</td>
</tr>
</table>

## Contributing & License

- Contribution guidelines: [CONTRIBUTING.md](CONTRIBUTING.md) · Security reports: [SECURITY.md](SECURITY.md)
- Release history: [CHANGELOG.md](CHANGELOG.md) · Plugin changes: [plugins/CHANGELOG.md](plugins/CHANGELOG.md)
- Licensed under [Apache License 2.0](LICENSE) · Third-party notices: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)
