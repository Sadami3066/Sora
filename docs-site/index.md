---
layout: home
title: Sora · Local-First Cross-Device Personal Super Agent
titleTemplate: false
description: Dedicated Bots, cross-device Groups, Per-Bot Desktop workbench & remote streaming terminal, and native Android automation over self-hosted Relay v2.

hero:
  name: Sora
  text: Local-First Cross-Device Personal Super Agent
  tagline: Run dedicated Bots, Multi-Device Groups, Per-Bot Desktop Workbench & Remote Terminals, and Native Android automation across your own devices.
  image:
    src: /mascot.webp
    alt: Sora mascot
  actions:
    - theme: brand
      text: Download v0.1.3
      link: https://github.com/Sadami3066/Sora/releases/latest
    - theme: alt
      text: Get Started
      link: /guide/getting-started
    - theme: alt
      text: Architecture Blog
      link: https://milous.me/blog/#post/sora-personal-super-agent

features:
  - title: Personal · Memory v3 & Single-Session Bots
    details: Conversations live in local JSONL and Memory v3 uses local SQLite + FTS5 with undoable history logs. Each Bot keeps one continuous session with Snapshot Archives and custom working directories.
    link: /guide/memory
    linkText: Explore Memory v3
  - title: Super · Multi-Device Groups & Relay v2 Mesh
    details: Put Bots from phone, PC, and Linux servers into one Group with @ mentions, parallel replies, target timers, unified present file delivery, and mesh-v2 coordinator handover.
    link: /guide/orchestration
    linkText: Explore Orchestration
  - title: Agent · Per-Bot Workbench & Native Android
    details: Desktop isolates workspace files, code diffs, take-over browser tabs, and local or remote streaming PTY terminals per conversation. Android adds Nebula Aura overlay, Alpine proot, Virtual Display, Miniapps, and signed .ddp plugins.
    link: /guide/desktop
    linkText: Explore Desktop & Android
---

## See Sora in action

<div class="sora-showcase-hero">
  <figure class="sora-shot">
    <img src="/screenshots/hero-desktop-browser.jpg" alt="Sora Desktop workbench with multi-device sidebar and built-in take-over browser" loading="lazy" />
    <figcaption>Unified Multi-Device Roster &amp; Per-Bot Desktop Workbench with Live Built-in Take-Over Browser</figcaption>
  </figure>
</div>

<div class="sora-showcase-desktop">
  <figure class="sora-shot">
    <img src="/screenshots/desktop-group-dark.jpg" alt="Cross-device group collaboration on Sora Desktop" loading="lazy" />
    <figcaption>Cross-Device Groups — Phone &amp; PC Bots collaborating with @ routing in one thread</figcaption>
  </figure>
  <figure class="sora-shot">
    <img src="/screenshots/desktop-bot-dark.jpg" alt="Sora Desktop dedicated remote Server Bot view in Starfield Dark" loading="lazy" />
    <figcaption>Per-Bot Scope Isolation — Independent files, browser, and local/remote PTY terminals per Bot</figcaption>
  </figure>
</div>

### Native Android Client

<div class="sora-showcase-mobile">
  <figure class="sora-shot">
    <img src="/screenshots/android-drawer.jpg" alt="Android multi-device navigation drawer" loading="lazy" />
    <figcaption>Multi-Device Drawer — Live phone, root, PC &amp; server status</figcaption>
  </figure>
  <figure class="sora-shot">
    <img src="/screenshots/android-group.jpg" alt="Android cross-device group chat" loading="lazy" />
    <figcaption>Group Chat — Parallel streaming replies &amp; @ mentions</figcaption>
  </figure>
  <figure class="sora-shot">
    <img src="/screenshots/android-home.jpg" alt="Android minimal home screen" loading="lazy" />
    <figcaption>Calm Home — Custom avatars &amp; Nebula Aura toggle</figcaption>
  </figure>
  <figure class="sora-shot">
    <img src="/screenshots/android-virtual-screen.jpg" alt="Android background virtual display automation" loading="lazy" />
    <figcaption>Virtual Display — Off-screen mobile app automation</figcaption>
  </figure>
</div>

<div class="sora-showcase-mobile">
  <figure class="sora-shot">
    <img src="/screenshots/android-miniapp.jpg" alt="Android on-device miniapps" loading="lazy" />
    <figcaption>Miniapps — Interactive tools created in chat</figcaption>
  </figure>
  <figure class="sora-shot">
    <img src="/screenshots/android-skills.jpg" alt="Android skills market" loading="lazy" />
    <figcaption>Skills Market — Instant search &amp; per-Bot scoping</figcaption>
  </figure>
  <figure class="sora-shot">
    <img src="/screenshots/android-plugins.jpg" alt="Android signed .ddp plugin market" loading="lazy" />
    <figcaption>Signed Plugins — Maps, Feishu, Rail, Ride, Mail &amp; more</figcaption>
  </figure>
  <figure class="sora-shot">
    <img src="/screenshots/android-mesh.jpg" alt="Android Relay v2 mesh connection" loading="lazy" />
    <figcaption>Relay v2 Mesh — QR pairing, devices &amp; Memory sync</figcaption>
  </figure>
</div>

## One assistant, three surfaces

| Surface | What it gives you | Read more |
| --- | --- | --- |
| **Android** | Nebula Aura system overlay, bundled Alpine Linux workspace, Wireless ADB & Root access, Virtual Display automation, Miniapps, and Ed25519-signed `.ddp` plugins. | [Android guide](/guide/android) |
| **Desktop** | Per-Bot isolated workbench with files, diffs, Git worktrees, embedded take-over browser, and local or Relay-streamed remote PTY terminals. | [Desktop guide](/guide/desktop) |
| **Relay v2** | Optional self-hosted HTTPS/WSS mesh with `installId` stable device identity, `mesh-v2` host handover, Memory v3 sync, and unified `present` deliverable transfers. | [Self-hosting Relay](/guide/self-hosting-relay) |

## Start from where you are

- **New to Sora** — install the app, connect any of 42+ providers, and send your first task: [Getting Started](/guide/getting-started).
- **Running several devices** — pair phones, desktops, and servers in Groups or via Sora: [Orchestration guide](/guide/orchestration).
- **Building on Sora** — ship a signed `.ddp` plugin to the market: [Plugin development](/plugins/overview).
- **Reading the internals** — shared KMP runtime, wire protocol, and tool harness: [Architecture](/architecture/overview) or [Milous Architecture Blog](https://milous.me/blog/#post/sora-personal-super-agent).

## Requirements

| Component | Requirement |
| --- | --- |
| Android app | Android 10 or newer, `arm64-v8a` for the bundled Alpine Linux environment |
| Desktop app | Windows 10/11 (x64), macOS 12+ (Apple silicon or Intel), or Linux x86-64 |
| Standalone Host | A release bundle for your OS and architecture, with a bundled JVM |
| Source development | JDK 21, Node.js 24+, and the pnpm version pinned by the repository. Android and plugin builds also need Android SDK 36. |
| Optional Relay | Linux x86-64 container image or Node.js 24+, persistent storage, and TLS for internet-facing use |
| Model access | An API key, OAuth account, or custom OpenAI-compatible / local endpoint |

## Install from source

```bash
# Desktop workbench (Kotlin host sidecar + Electron shell)
pnpm install
pnpm build:web
./scripts/gradlew-locked -Psora.hostOnly=true :apps:host:installDist --no-daemon
pnpm dev:desktop
```

```bash
# Optional Relay, from source with automatic LAN TLS and a pairing link
pnpm install
./apps/relay/scripts/dev-relay.sh
```

Release installers for Android, Desktop, Standalone Host, and Relay are published on [GitHub Releases](https://github.com/Sadami3066/Sora/releases/latest).

## Community

<div style="display:flex;align-items:center;gap:20px;flex-wrap:wrap;margin:16px 0;">
  <img src="/wechat-group-qr.jpg" alt="Sora WeChat Community Group QR Code" width="140" style="border-radius:12px;border:1px solid var(--vp-c-divider);" />
  <div>
    <p>Scan to join the <strong>WeChat Community Group</strong> for tips, Relay hosting, and plugin development.</p>
    <p>Inspired and supported by the <a href="https://linux.do">LINUX DO</a> community.</p>
  </div>
</div>
