---
layout: home
title: Sora · An open-source, local-first Personal Super Agent
titleTemplate: false
description: Sora brings together Personal Agent, Coding Agent, and Super Agent capabilities on your Android phone, computer, and standalone Host.

hero:
  name: Sora
  text: An open-source, local-first Personal Super Agent
  tagline: Run Sora on your Android phone and computer, with dedicated Bots and one place to coordinate work across devices.
  image:
    src: /mascot.webp
    alt: Sora mascot
  actions:
    - theme: brand
      text: Download Sora
      link: https://github.com/Sadami3066/Sora/releases/latest
    - theme: alt
      text: Get Started
      link: /guide/getting-started

features:
  - title: Personal · Knows your context
    details: Conversations, workspaces, and long-term memory are stored locally by default. Review and edit memories and choose what each Bot can access.
    link: /guide/memory
    linkText: Explore local memory
  - title: Super · Delegate from one conversation
    details: Orch can answer simple questions or hand work to Workers on this device or paired devices. Add instructions as they work and get progress and results back in the conversation.
    link: /guide/orchestration
    linkText: Explore Orch
  - title: Agent · Works on your devices
    details: Handle files, code, commands, and webpages on desktop. On Android, use the system assistant, Linux environment, virtual display, and plugins you choose to install.
---

## See Sora in action

Use a dedicated Bot to work in a project or on a file. For work that needs coordination, open Orch. It can delegate to Workers on the same device, or use a self-hosted Relay to reach another online device you have paired.

<div class="sora-showcase-desktop">
  <figure class="sora-shot">
    <img src="/screenshots/desktop-workbench-light.png" alt="Sora Desktop workbench in Cumulus Light" loading="lazy" />
    <figcaption>Desktop Workbench — Cumulus Light, task checklist &amp; ongoing goals</figcaption>
  </figure>
  <figure class="sora-shot">
    <img src="/screenshots/desktop-orch-dark.png" alt="Sora Desktop Orch multi-device orchestration in Starfield Dark" loading="lazy" />
    <figcaption>Orch Multi-Device Orchestration — Starfield Dark across desktop &amp; phone</figcaption>
  </figure>
</div>

<div class="sora-showcase-mobile">
  <figure class="sora-shot">
    <img src="/screenshots/android-home-light.png" alt="Sora Android home screen" loading="lazy" />
    <figcaption>Android Home — calm, focused entry</figcaption>
  </figure>
  <figure class="sora-shot">
    <img src="/screenshots/android-market-light.png" alt="Sora Plugin Market on Android" loading="lazy" />
    <figcaption>Sora Market — signed plugins on demand</figcaption>
  </figure>
  <figure class="sora-shot">
    <img src="/screenshots/android-basetools-light.png" alt="Per-bot Base tools configuration on Android" loading="lazy" />
    <figcaption>Per-Bot Boundaries — granular base tool control</figcaption>
  </figure>
</div>

## One assistant, three surfaces

| Surface | What it gives you | Read more |
| --- | --- | --- |
| **Android** | A system-wide assistant overlay, a bundled Alpine Linux workspace, ADB and Root automation, mini apps, and signed plugins. | [Android guide](/guide/android) |
| **Desktop** | Multi-bot chats, code and diff editing, a terminal, git worktrees, and a built-in browser the agent can drive while you watch. | [Desktop guide](/guide/desktop) |
| **Relay** | Optional self-hosted sync: presence, cross-device bot and worker routing, file transfer, and shared Memory v3. | [Self-hosting Relay](/guide/self-hosting-relay) |

## Start from where you are

- **New to Sora** — install the app, connect a model provider, and send your first task: [Getting Started](/guide/getting-started).
- **Running several devices** — pair a phone and a desktop, then let one conversation orchestrate both: [Orch orchestration](/guide/orchestration).
- **Building on Sora** — ship a signed plugin to the market: [Plugin development](/plugins/overview).
- **Reading the internals** — sessions, tool harness, wire protocol: [Architecture](/architecture/overview).

## Project status

Bot and Orch are available today. The roadmap includes project collaboration through **Team**, an **Inbox / Ticket** workflow for incoming work, and **live status integrations**. In the planned wearable scenario, Sora would ask whether you need emergency medical help if the device flags a possible problem, then assist with contacting emergency services after you confirm.

## Requirements

| Component | Requirement |
| --- | --- |
| Android app | Android 10 or newer, `arm64-v8a` for the bundled Linux environment |
| Desktop app | Windows 10/11 (x64), macOS 12+ (Apple silicon or Intel), or Linux x86-64 |
| Standalone Host | A release bundle for your OS and architecture, with a bundled JVM |
| Source development | JDK 21, Node.js 24+, and the pnpm version pinned by the repository. Android and plugin builds also need Android SDK 36. |
| Optional Relay | Linux x86-64 container image or Node.js 24+, persistent storage, and TLS for internet-facing use |
| Model access | An API key, OAuth account, or custom OpenAI-compatible endpoint |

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

Release installers for Android and desktop are published on [GitHub Releases](https://github.com/Sadami3066/Sora/releases/latest).
