---
title: Getting Started
description: Install Sora on Android or Desktop, connect a model provider, and set up your first bot.
outline: deep
---

# Getting Started

Sora is a local-first personal AI agent. Android and desktop share an agent runtime and provide their own device tools. The optional self-hosted Relay connects paired devices.

## Before you begin

| You need | Details |
| --- | --- |
| Android device | Android 10 or newer, for the mobile app (`io.github.sadami3066.sora`). |
| Desktop | Windows, macOS, or Linux, for the Electron workbench. |
| Model access | An API key or OAuth account for a supported provider, or a custom OpenAI-compatible endpoint. |
| Optional Relay | A Linux host or container platform with Node.js 24+ if you want devices to pair with each other. |

Sora does not require a hosted account. Keys, chats, and workspaces are stored locally by default. Your model provider receives the context needed for inference. Online tools, plugins, and MCP connectors send their requests to the services you connect. Paired devices route tasks and can sync memory through your Relay.

## Install on Android

1. Download the latest `Sora-<version>.apk` from [GitHub Releases](https://github.com/Sadami3066/Sora/releases/latest).
2. Open the APK and allow installation from your browser or file manager when Android asks.
3. Launch Sora and complete onboarding.

Onboarding is a short sequence:

- **Your name** — how Sora should address you.
- **Your bot** — name and avatar for the default bot. You can rename it later.
- **Appearance** — theme and reading preferences.
- **Model provider** — add an API key, sign in with OAuth for a supported provider, or point Sora at a custom OpenAI-compatible endpoint.
- **Web search (optional)** — add a search provider key if you want live results.
- **Workspace mode** — start in **Bot** mode for normal conversations; **Sora** mode is for multi-step, multi-device work.

Every onboarding step can be skipped and configured later in **Settings**.

### Make Sora your assistant

To summon the overlay from anywhere:

- Set Sora as your default digital assistant app in Android settings, or
- Keep the floating bubble enabled and tap it over any app.

The overlay includes a composer, voice input, and a switch to pick which bot or chat it should talk to.

Earlier Android builds with a different application ID install separately and keep their original app data. If you installed a test APK with the same application ID and a higher version code, Android will reject an in-place downgrade.

## Install on Desktop

Download the installer for your platform from [GitHub Releases](https://github.com/Sadami3066/Sora/releases/latest).

| Platform | Packages |
| --- | --- |
| Linux | `AppImage`, `deb`, `rpm`, or `tar.gz` (x86-64) |
| macOS | `dmg` or `zip` for Apple silicon (`arm64`) or Intel (`x64`) |
| Windows | `*-setup.exe` installer or `*-portable.exe` (x64) |

The desktop app manages its own JVM host sidecar, registers the `sora://` deep link scheme, and stores user data in `~/.sora`.

### Run the desktop app from source

```bash
pnpm install
./gradlew :apps:host:installDist --no-daemon
pnpm --filter @sora/web build
pnpm dev:desktop
```

Once running, the workbench talks to the local host daemon over a loopback HTTP/SSE API. See the [Desktop guide](/guide/desktop) for the workbench layout and the built-in browser.

## Add a model and start chatting

- Pick a provider and model per session, then raise **thinking effort** only when a task needs it (`off` through `max`).
- Slash commands are available in the composer: `/compact` compresses the session context, `/goal` records a persistent goal, and `/skill:<name>` runs an installed skill.
- Attach up to 20 files to a message; the context ring shows token and cost breakdowns.
- Conversations are stored as session logs on-device and can be resumed, archived, or exported.

## Choose how much access to grant

Sora runs tools inside an execution tier. Start with **Standard** and upgrade only if you need device automation.

| Tier | What it enables | Permission |
| --- | --- | --- |
| **Standard** | Bundled Alpine Linux workspace, files, mini apps, plugins | No ADB or Root required. Grant permissions such as shared storage access as needed. |
| **Wireless debugging (ADB)** | Screen inspection, tap/scroll/type automation, background virtual display | Pair once in **Settings → System access** |
| **Root** | System-level Linux snapshot shared with Standard files | Root authorization on the device |

The app shows the effective tier at all times and falls back automatically when a higher tier is unavailable. Details and limitations are in the [Android guide](/guide/android).

## Organize your work with bots

Each bot is a separate assistant identity with its own:

- avatar, description, and system instructions,
- workspace folder,
- tool policy — skills, plugins, MCP connectors, screen/browser tools, mini apps,
- memory scope: **Personal**, **Work only**, or **Off**.

A single Sora install can host several Bots, and Bots on paired devices are usable directly — open one, put it in a group, or let Sora dispatch to it.

## Connect devices (optional)

If you run several Sora devices and want them to share Bots, memory, and coordination state, deploy a Relay and pair the devices:

1. Follow [Self-Hosting Relay](/guide/self-hosting-relay) to start a relay and get a pairing link.
2. On each device open **Settings → Connect devices**, paste the link, and enter the login secret (first device) or a short-lived pairing code.
3. The pairing link contains the CA fingerprint (`#fp=…`); Sora refuses to connect if the server does not match it.

## First things to try

- Ask for a multi-step task in **Sora** mode and watch dispatched tasks appear as progress cards.
- Create a **mini app** from a chat ("build me a small tracker") and add it to your home screen.
- Install a signed plugin from **Sora-Market**, then enable it for one bot.
- Schedule a **timer** — once, daily, weekdays, weekends, or weekly — that sends a prompt to a specific conversation.

## Updates

Android and desktop check for updates through GitHub Releases. See the [Android guide](/guide/android#updates) for APK download and verification. On desktop, download the new installer to update.

## Next steps

- [Android guide](/guide/android) — overlay, Linux, ADB, Root, mini apps.
- [Desktop guide](/guide/desktop) — workbench, built-in browser, CLI.
- [Sora coordination](/guide/orchestration) — dispatch to Bots, groups, host handover.
- [Memory v3](/guide/memory) — what Sora remembers and how to control it.
- [Self-Hosting Relay](/guide/self-hosting-relay) — Docker, systemd, TLS.
