---
title: Android Guide
description: Use Sora on Android — Nebula overlay, system access tiers, the bundled Alpine Linux workspace, mini apps, and updates.
outline: deep
---

# Android Guide

The Android app (`io.github.sadami3066.sora`) is a native Jetpack Compose assistant. It runs the same Kotlin Multiplatform runtime as the desktop app, so bots, sessions, memories, timers, and plugins are the same objects across devices.

Sora for Android requires **Android 10 or newer** and is distributed as an APK through [GitHub Releases](https://github.com/Sadami3066/Sora/releases/latest).

## The overlay

Sora can live on top of any app instead of inside its own window.

- **Default assistant** — set Sora as your system digital assistant; long-pressing the power button (or your assistant gesture) opens the overlay.
- **Floating bubble** — enable the floating window and tap the bubble over any app. It shows pending questions, delivered replies, and running tools without opening the full app.
- **Overlay composer** — ask, speak, stop, retry, and switch between bots or chats without leaving what you were doing. A failure is reported in place with a retry action.

Overlay permission is required for the floating window. Both entry points are optional; the full app always works on its own.

## System access tiers

Sora asks for more capability only when a task needs it, and always shows which level is actually in effect. Open **Settings → System access** to change it.

| Tier | What it unlocks | What is required |
| --- | --- | --- |
| **Standard** | Bundled Linux workspace, files, mini apps, plugins, web tools | Default tier. Grant permissions such as shared storage access as needed. |
| **Wireless debugging (ADB)** | Screen inspection, tap / scroll / type, background virtual display automation | One-time wireless debugging pairing |
| **Root** | A system-level Linux environment in its own snapshot, with root-authorized commands | Root on the device |

If a higher tier becomes unavailable, Sora falls back to the next one and tells you in the UI rather than failing silently.

### Wireless debugging (ADB)

Pair once from **Settings → System access → Wireless debugging (ADB)**:

1. Open Android's wireless debugging screen and choose *Pair device with pairing code*.
2. Enter the displayed code in Sora.
3. Connect.

After pairing, Sora can inspect the current screen and perform taps, typing, scrolling, and navigation, and it can drive a **background virtual display** for tasks that should not take over the foreground.

Notes:

- If wireless debugging is disabled or the connection drops, the app reports the exact state and offers reconnect.
- For a wired-first setup, *Local ADB* connects to `127.0.0.1:5555` after you run `adb tcpip 5555` from a computer once.

### Root

Root mode prepares a **Root Linux** snapshot: a system-level Linux environment whose files are shared with Standard mode. Preparation is automatic and can be retried; rebuilding the snapshot deletes the current Root filesystem, so Sora asks for confirmation before doing it. Root is never required for normal use.

## The Linux workspace

Sora runs Linux commands inside a bundled Alpine environment powered by `proot`, without unlocking the bootloader or requiring root.

- The built-in environment is prepared on first use and can be reset from **Settings → System access → Linux environment**. Resetting deletes the environment and preserves bot files.
- **Shared storage** — grant *All files access* to browse phone storage from the workspace.
- **Mounted folders** — mount a folder from shared storage and describe what it is for, so the agent knows which files matter ("my notes live here — help me organize them").
- The Linux environment is available on `arm64-v8a` devices; the app reports when the device is unsupported.

Typical uses: processing documents and spreadsheets, scripting, batch image or file operations, and long-running jobs that keep running while the overlay is closed.

## Mini apps

A mini app is a small interactive HTML app that Sora can generate and host on the device.

- Each mini app has a `manifest.json`, an entry page, and its own isolated SQLite state.
- Ask for one in chat ("build me a reading tracker") and Sora creates it; open it from the mini apps screen, search it, or pin a home-screen shortcut.
- Mini apps can run full screen, send reminders through the miniapp notification channel, and keep their data between launches.
- They are sandboxed from each other and can be deleted from the mini apps screen.

## Bots, tools, and permissions

Every bot on Android has its own instructions, avatar, workspace folder, and tool policy. A bot can be limited to specific skills, plugins, MCP connectors, screen tools, browser tools, and mini apps — and can set its memory scope to **Personal**, **Work only**, or **Off**.

Tool calls stream into the conversation as process cards with their arguments and output. Structured deliverables — cards, tables, media — render as clean result cards instead of raw tool output. When a Bot needs an answer or a decision, the question appears inline and the run waits for you.

## Timers

Timers send a prompt to a chosen conversation on a schedule:

- once, daily, weekdays, weekends, or weekly,
- run now on demand,
- pause, edit, or delete from the timers screen,
- they survive app restarts and, with a Relay, Sora host handover.

## Plugins and the market

Signed `.ddp` plugins extend bots with new tools, UI slots, and integrations. Install them from **Sora-Market** inside the app, then enable them per bot. Plugins are verified against their publisher signature before they load.

- [Plugin overview](/plugins/overview)
- [Manifest and packaging](/plugins/manifest-and-packaging)
- [Testing and signing](/plugins/testing-and-signing)

## Updates

The app checks GitHub Releases for Android updates. After a successful automatic check, it waits 24 hours before checking automatically again. It compares a downloaded APK with the SHA-256 digest when available, or with the advertised file size if supplied without a digest. Before installation, it requires a matching application ID and a higher version code.

## Permissions reference

| Permission | Used for | Required |
| --- | --- | --- |
| Notifications | Timers, background replies, pending questions | Recommended |
| Display over other apps | Floating window and overlay | For the overlay only |
| Microphone | Voice input in the overlay and composer | For voice only |
| Wireless debugging pairing | Screen automation and virtual display | For ADB tier only |
| All files access | Accessing shared phone storage and mounting folders from it | For shared storage access |
| Battery optimization exemption | Reliable Relay presence on Android | For remote device hosting |

## Troubleshooting

- **The overlay does not appear** — confirm Sora is set as the default assistant or that the floating window toggle is on and overlay permission is granted.
- **ADB pairing fails** — open the wireless debugging pairing screen first, then enter the fresh code. Local ADB additionally needs `adb tcpip 5555`.
- **Linux commands are unavailable** — prepare or reset the built-in environment; check that the device is `arm64-v8a`.
- **Remote bots go offline** — exempt Sora from battery optimization so the Relay WebSocket can stay connected.
