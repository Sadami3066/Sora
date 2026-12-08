<div align="center">

<img src="docs/media/mascot.webp" width="92" alt="Sora" />

# Sora

### Put an agent on every device you own

One memory, one entry point, a set of Bots that each know their job.<br />
Phone, desktop, and server link into one net, and every task lands on the device that suits it best.

English · [简体中文](README.md)

<p>
  <a href="https://github.com/Sadami3066/Sora/releases/latest"><img src="https://img.shields.io/github/v/release/Sadami3066/Sora?style=for-the-badge&logo=github&label=Download&color=2563EB" alt="Download the latest release" /></a>
  <a href="https://sadami3066.github.io/Sora/"><img src="https://img.shields.io/badge/Docs_%26_Plugin_API-Read_online-141A24?style=for-the-badge&logo=vitepress&logoColor=white" alt="Docs and plugin API" /></a>
  <a href="https://github.com/Sadami3066/Sora/stargazers"><img src="https://img.shields.io/github/stars/Sadami3066/Sora?style=for-the-badge&logo=github&label=Star&color=F59E0B" alt="Stars" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache--2.0-2563EB?style=for-the-badge" alt="Apache-2.0" /></a>
</p>

<p>
  <img src="https://img.shields.io/badge/Android-10%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 10+" />
  <img src="https://img.shields.io/badge/Desktop-Windows%20%7C%20macOS%20%7C%20Linux-444F63?style=flat-square" alt="Windows, macOS, Linux" />
  <img src="https://img.shields.io/badge/Relay-Self--hostable-6366F1?style=flat-square" alt="Relay can be self-hosted" />
  <img src="https://img.shields.io/badge/Data-Local--first-0F766E?style=flat-square" alt="Local-first data" />
</p>

[What it is](#what-it-is) · [What it does for you](#what-it-does-for-you) · [Four ways in](#four-ways-in) · [Groups](#groups) · [Memory & privacy](#memory-and-privacy) · [Install](#install) · [Plugins & ecosystem](#plugins-and-ecosystem) · [FAQ](#faq)

<br />

<img src="docs/media/hero-cover.webp" width="100%" alt="The Sora workbench: Bots on the left, the conversation in the middle, and this Bot's own files and terminal on the right" />
<br />
<sub>One workbench, connected to your phone, desktop, and server. Bots on the left; the files, browser, and terminal it is working with on the right.</sub>

</div>

---

## What it is

Sora is not another web chat box. It is an **assistant installed on your devices**:

- Put it on your phone and it can drive apps for you, keep your calendar, and handle files.
- Put it on your desktop and it can read and write code, open a browser, and run commands.
- Put it on a server and it sits there running long jobs around the clock.

Pair them and they share one memory. You can talk to **Sora** and let it work out which **Bot**, on which device, should take the job — or open a Bot and talk to it directly.

| Role | What it is | Think of it as |
| --- | --- | --- |
| **You** | Say what you want; make the occasional call | The boss |
| **Sora** | Your only main conversation: knows you, and dispatches every Bot | The chief of staff |
| **Bot** | A long-lived "person" with its own specialty, temperament, and tools | A dedicated colleague |
| **Group** | Several Bots pulled into one project with a shared directory and context | A project crew |

What it is not:

- Not "yet another AI chat app" — it really does move files, open browsers, and tap around in apps.
- Not a cloud service — no account, no cloud database, your own model keys.
- It will not decide for you — when a call is yours to make, it brings the question back into the conversation.

**One Bot, one continuous session.** It remembers where you left off and what it already did. Archive it and start over whenever you like; the old conversation becomes read-only history.

---

## When you will reach for it

**Seven in the morning.** Your phone buzzes on the nightstand. Today's schedule, three emails that need a reply, and the highlights of the article you never finished — Sora has already merged them into one card. You reply "move the afternoon meeting to four." It fixes the calendar and reminds you to tell the people involved.

**Ten in the morning.** At your desk you say: "Fix the login bug in this repo, run the tests, tell me when it's done." Sora hands the job to the "code buddy" on your desktop. It reads the code, edits files, runs the tests. You watch from your phone and add: "While you're in there, make the error message clearer."

**Nine at night.** You snap a photo and say "Make three covers in this style and post them to Xiaohongshu." The phone sends the image to your desktop, where the "Xiaohongshu operator" retouches it, writes the copy, and lays it out. It comes back to your phone, and one glance is all it takes to publish.

Same errand, three devices, and still only one conversation.

---

## What it does for you

### A pocket assistant on your phone

- **Drives apps for you.** Opens the app on a background virtual screen, finds the entry, taps the buttons, fills the form — while you get on with your day.
- **Keeps the calendar and the small stuff.** Schedule, to-dos, reminders: say it once, get reminded on time. Notification triage comes from plugins.
- **Deals with what's on the phone.** Screenshots, recordings, downloads — sorted, renamed, filed.
- **Builds a small tool on the spot.** Say "make me a page that logs my spending today" and it drops it straight onto your home screen.
- **Speak it, share it.** Microphone, the system share sheet, or long-press the power button for the floating assistant.

### An engineering partner on your desktop

- **Write code, change code, run tests.** Read the repo, edit files, run commands. Long jobs go to the background and report back when they finish.
- **Do business in a browser.** Look things up, fill forms, scrape data, sign into a back office. When a captcha or a payment shows up, take over that tab yourself and hand it back afterwards.
- **Make documents and spreadsheets.** Turn scattered material into docs, sheets, and a report outline.
- **Drive your command line.** Your own scripts, CLIs, and build tools run right there in the terminal.

### A resident workhorse on a server

- **Long jobs, around the clock.** Scraping, batch processing, training, backups — it reconnects after a drop and picks up where it stopped.
- **Timers and long-term goals.** "Send me a briefing at eight every morning." "Push this through by the end of the month." It reports on schedule and advances in rounds.

### One sentence, split across devices

- Photo on the phone → retouched on the desktop → posted from the phone.
- Voice memo on the phone → transcribed and tidied on the desktop → back to the phone.
- A file made on the desktop → previewed and forwarded straight from the phone.

### Groups: split one job across several Bots

- **A dev project.** One Bot on frontend, one on backend, one on tests, sharing one project directory.
- **A launch.** The copywriter, the image maker, the scheduler — each on their own piece.
- `@` someone and they answer; nobody talks over them. Every reply and every file shows who made it; no `@` means everyone gets it.
- **Per-member schedules.** Who checks what at what time, and who they report to, set one by one.

### It learns you as you go

- Remembers your preferences, the people you deal with, what you're pushing forward, and what you promised whom.
- Memory can be inspected, edited, and rolled back — not a black box.
- Memory scope is set per Bot: full / work only / off.

### Bringing outside services in

- **Plugins.** Amap, Feishu, China Railway 12306, DiDi, hotel booking, email, WeCom, Xiaomi Cloud.
- **Skills.** Save a way of doing something as a skill and reuse it next time in one sentence.
- **MCP.** Connect your own tool services, with Streamable HTTP and OAuth.
- **42 built-in providers**, plus any OpenAI-compatible endpoint (Ollama, LM Studio, vLLM…).

---

## Four ways in

| | What you install | Best at | Use it when |
| --- | --- | --- | --- |
| **Phone** | Sora for Android (Android 10+) | Your eyes and hands: apps, notifications, camera, microphone, location | Out and about, in bed, quick notes |
| **Desktop** | Sora for desktop (Windows / macOS / Linux) | Big screen, keyboard and mouse, dev environment, browser | Writing code, making documents, watching progress |
| **Command line** | the `sora` CLI | Scripting, driving it over SSH, wiring into CI | On servers, in automation pipelines |
| **Server** | `sora` Host (headless) | Running without interruption, raw compute | Long jobs, scheduled jobs, data |

Install one and it works. To let them see each other, link them with the self-hostable **Relay** — pair by QR code, start the service with one command.

On desktop, every Bot has its own workbench: switch to a Bot and the right sidebar becomes its files, browser, and terminal. Nothing bleeds across.

---

## How Sora, Bots, and Groups fit together

```mermaid
flowchart LR
    U["You"] --> S["Sora main conversation"]
    S --> B1["Bot on the phone"]
    S --> B2["Bot on the desktop"]
    S --> G["Group"]
    G --> B2
    G --> B3["Bot on the server"]
    B1 --> R["Results return to the same conversation"]
    B2 --> R
    B3 --> R
```

- **Sora is the single dispatch point.** It takes what you said, works out who should do it, and sends the task **straight** to that Bot on that device.
- **A Bot is a long-lived role.** One Bot, one continuous session, with its own model, tools, skills, memory scope, and working directory.
- **A Group is a parallel track.** Several Bots work in the same project directory, each publishing its own output, with results collected in the group.
- Whichever path it takes, progress and artifacts land back in the conversation you were speaking in.

---

## Five minutes to start

**1. Install one Sora.**
APK on your phone, desktop build on your computer. A single device is enough.

**2. Set up a model.**
Put an API key in settings or sign in with OAuth. Local models work too. Once that is filled in, you can start talking.

**3. Create your first Bot.**
Three ready-made directions; adjust and go:

- **Research helper**: read files, pull out the key points, produce notes and quizzes.
- **Code buddy**: read the repo, change code, run tests.
- **Xiaohongshu operator**: write copy, retouch images, lay out and publish.

**4. Want a second device?**
Start Relay on either one (Docker will do), pair the other by QR code. After pairing, you can hand work from your phone to your desktop.

**5. Want it to run on its own?**
Give it a timer or a long-term goal. It reports on schedule and advances in rounds.

The details are in [Getting started](https://sadami3066.github.io/Sora/guide/getting-started).

---

## Screens

### Desktop

<table>
<tr>
<td width="33%" valign="top">
<img src="docs/media/screenshots/desktop-bot.webp" width="100%" alt="A single Bot conversation with tool calls and artifacts" />
<br />
<sub><b>Every Bot has its own conversation</b><br />What the tools did and where the artifact is, all laid out</sub>
</td>
<td width="33%" valign="top">
<img src="docs/media/screenshots/desktop-group.webp" width="100%" alt="Several Bots replying in parallel inside a group" />
<br />
<sub><b>One @ in a group and someone picks it up</b><br />Several Bots on one project, replies queued in order</sub>
</td>
<td width="34%" valign="top">
<img src="docs/media/screenshots/desktop-terminal.webp" width="100%" alt="A remote terminal in the right sidebar" />
<br />
<sub><b>Remote terminal</b><br />Open another device's shell right here on the desktop</sub>
</td>
</tr>
</table>

### Android

<table>
<tr>
<td align="center" width="25%">
<img src="docs/media/screenshots/android-group.jpg" width="100%" alt="Groups on mobile" />
<br />
<sub><b>Groups work on the phone too</b><br />@ a Bot on any device and they work side by side</sub>
</td>
<td align="center" width="25%">
<img src="docs/media/screenshots/android-virtual-screen.jpg" width="100%" alt="Driving an app on the background virtual screen" />
<br />
<sub><b>It drives the apps for you</b><br />Tap, fill, and swipe on a background virtual screen</sub>
</td>
<td align="center" width="25%">
<img src="docs/media/screenshots/android-plugins.jpg" width="100%" alt="The signed plugin market" />
<br />
<sub><b>Signed plugins</b><br />Amap, Feishu, 12306, DiDi, hotels, email</sub>
</td>
<td align="center" width="25%">
<img src="docs/media/screenshots/android-home.jpg" width="100%" alt="Sora for Android home screen" />
<br />
<sub><b>Talk to it any time</b><br />Home screen, floating assistant, long-press power</sub>
</td>
</tr>
</table>

---

## Groups

One project, several Bots: a group is a shared working directory plus the set of Bots from different devices working inside it.

- **Shared directory.** Bots in the group read and write the same project directory, so handoffs no longer mean sending files back and forth.
- **Targeted `@`.** `@frontend` and frontend answers; nobody jumps in. With no name called, everyone in the group gets it and each replies.
- **Parallel output.** Several Bots work at once, each streaming its own progress back.
- **Attachments and artifacts.** Images, documents, generated reports — preview and download right in the group.
- **Per-member schedules.** Set "check once at nine every day" for one member and it reports on its own.
- **Hand the whole thing to Sora.** Drop the project on Sora and it assigns roles, chases progress, and sums up the results.

---

## Memory and privacy

### What it remembers

- Your preferences and habits: how you talk, the tools you reach for, the approaches you dislike.
- The people who matter — family, colleagues, partners — and how you relate to them.
- What is in flight and what you have promised.
- Past conclusions: what was done, how it turned out, which pitfall not to step in again.

Memory lives in a local SQLite database and gets tidied in the background (merging duplicates, archiving what has gone stale, filling the gaps). Open it, change it, or step back a revision whenever you like.

### Where the data lives

| Content | Location |
| --- | --- |
| Each Bot's workspace | `~/.sora/bots/<id>/workspace` |
| Conversation logs | One JSONL session per Bot, kept on this machine |
| Long-term memory | `~/.sora/memory/memory.db` |
| Groups, timers, skills, MCP | `~/.sora/groups`, `timers`, `skills`, `mcp.json` |

### What leaves your device

- Conversation context and tool results sent to **the model provider you configured**.
- Whatever the **plugins and MCP servers you turned on** fetch on their own.
- With Relay, the relay only forwards encrypted traffic. It does not store what you said.

No accounts, no daily-active numbers, no telemetry.

### The limits, stated plainly

- Model inference needs a network. For a fully offline setup, wire up a local model yourself.
- The Alpine environment on the phone is a user-space container, **not a sandbox**. The Root tier does call system root.
- Plugins are signature-checked, but install only from the market or sources you trust.
- A remote terminal hands a shell to anyone who can reach your device. **Pairing is trust.**
- File reads and deliverables go through a path sandbox that blocks directories such as `.ssh` and `.git`.

---

## Install

Get the official build for your platform from [GitHub Releases](https://github.com/Sadami3066/Sora/releases/latest). The same page carries `SHA256SUMS.txt`.

| Platform | Artifact | Requirements |
| --- | --- | --- |
| Android | Official signed universal `.apk` | Android 10+ (the bundled Alpine needs `arm64-v8a`) |
| Windows | `*-setup.exe` / `*-portable.exe` | Windows 10/11 (`x64`) |
| macOS | `.dmg` / `.zip` (`arm64` / `x64`) | macOS 12+ |
| Linux | `AppImage` / `.deb` / `.rpm` / `.tar.gz` | Linux `x86-64` |
| Command-line Host | `sora-host-<version>-<platform>.tar.gz` / `.zip` | Bundled slim JVM |
| Self-hosted relay | `ghcr.io/sadami3066/sora-relay:latest` or the source archive | Container needs `x86-64`; source needs Node.js 24+ |

<details>
<summary>Expand: running your own Relay and upgrading from older builds</summary>

1. Start a relay with Docker (for a public deployment, configure TLS as described in the [self-hosting guide](https://sadami3066.github.io/Sora/guide/self-hosting-relay)):

```bash
docker run -d --name sora-relay \
  -p 8443:8443 -v sora-relay-data:/data \
  ghcr.io/sadami3066/sora-relay:latest
```

2. Or run it from source (it issues a LAN certificate automatically and prints the pairing QR code):

```bash
pnpm install
./apps/relay/scripts/dev-relay.sh
```

- Upgrading from an early Android build? See the [install and upgrade notes](https://sadami3066.github.io/Sora/guide/getting-started#install-on-android).

</details>

---

## Plugins and ecosystem

Sora keeps growing new capabilities:

- **`.ddp` plugins.** Small program packages that add tools, skills, and interface cards to the app. Ed25519 signature-checked; the market catalog is ECDSA-signed.
- **Official plugins.** Amap, Feishu, 12306, DiDi, hotels, email, WeCom, Xiaomi Cloud — nine in all.
- **Skills.** A prompt, a set of tools, and a procedure, packaged so any Bot can reuse it.
- **MCP.** Your own services, authorized per Bot.
- **Models.** Swap among 42 built-in providers at any time; local models work as well.

To write your own plugin, start with the [plugin development docs](https://sadami3066.github.io/Sora/plugins/overview).

Companion repos: [Sora-KotlinSDK](https://github.com/Sadami3066/Sora-KotlinSDK) (agent core SDK) · [Sora-Market](https://github.com/Sadami3066/Sora-Market) (signed market catalog) · [Sora-Maven](https://github.com/Sadami3066/Sora-Maven) (Maven artifacts).

---

## On the road

These are directions, **not built yet**. Written down here so you do not mistake them for shipped features:

- **Find it in your messengers.** Message Sora directly in WeChat, Feishu, or Telegram without opening the app.
- **Knowing what state you are in.** Phone notifications, movement and sleep from your watch, the app in front of you — deciding when it should speak up and when it should wait.
- **It speaks first.** Notice a promise coming due or a server going wrong, and come to you on its own.

---

## FAQ

**Do I need an account?**
No. Install it, put in your own model key, and start.

**Do I need a server or a relay?**
No. One device is the complete feature set. Relay is only for crossing devices, and you can start one with a single command.

**Are my conversations uploaded?**
They stay on your machine. Only the context sent to your model provider leaves the device, and you decide who that is.

**Which model should I use?**
Pick from 42 built-in providers, or connect a local model. Each Bot can have its own default model and thinking effort.

**What can the phone actually do?**
Drive apps, manage the calendar, handle files, build small tools, hold a voice conversation. Notification triage comes from plugins. No root needed; turn on the Root tier for deeper access.

**Is iOS supported?**
Android, Windows, macOS, and Linux, plus a command line. Not iOS yet.

**Are plugins safe?**
Plugins are signature-checked at install time, but install only from the market or sources you trust. Plugins run inside the app process.

**Will it mess with my things?**
Permissions come in tiers and sensitive directories are blocked. You can take over the browser, the terminal, or the phone interface at any moment.

**How do I connect several devices?**
Start Relay on one, pair the other by QR code. Once paired, devices see each other: send work across, browse files, open a terminal.

**Where does the data live, and how do I back it up?**
All under `~/.sora`. Copy that directory and you have a complete backup.

---

## Community

<table>
<tr>
<td width="200" align="center">
<img src="docs/media/wechat-group-qr.jpg" width="168" alt="QR code for the Sora WeChat group" />
<br />
<sub><b>WeChat group</b></sub>
</td>
<td valign="middle">

- **WeChat group.** Scan in to swap setups, report problems, and file requests.
- **LINUX DO.** The development and outreach of this project drew its inspiration from the [LINUX DO](https://linux.do) community; discussion is welcome there.
- **Docs.** [Documentation](https://sadami3066.github.io/Sora/) · [Plugin API](https://sadami3066.github.io/Sora/plugins/overview) · [Architecture overview](https://sadami3066.github.io/Sora/architecture/overview)

</td>
</tr>
</table>

<p align="center">
  <img src="docs/media/star-history.svg" alt="Sora star growth" width="720" />
</p>

---

## Contributing and license

- For the contribution flow see [CONTRIBUTING.md](CONTRIBUTING.md); report security issues privately as described in [SECURITY.md](SECURITY.md).
- Version changes live in [CHANGELOG.md](CHANGELOG.md) and [plugins/CHANGELOG.md](plugins/CHANGELOG.md).
- Open source under the [Apache License 2.0](LICENSE); third-party notices are in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

---

<details>
<summary>Technical details: architecture, modules, and building from source</summary>

### Runtime topology

```mermaid
flowchart LR
    subgraph Client["Clients"]
        AND["Android (Compose)"]
        DESK["Desktop (Electron + React)"]
        CLI["sora CLI"]
    end

    subgraph Host["JVM host (apps/host · Ktor)"]
        API["HTTP / SSE · Bots / groups / terminal"]
    end

    subgraph Core["Shared KMP runtime"]
        RT["core/runtime · sessions / memory / timers / groups"]
        RELAYC["core/relay · cross-device dispatch / fs / terminal"]
    end

    subgraph Relay["Optional self-hosted relay"]
        RLY["@sora/relay (Node 24 · SQLite)"]
        PROTO["@sora/protocol · 89 methods"]
    end

    AND --> RT
    DESK <--> API
    CLI --> API
    API --> RT
    RT --> RELAYC
    AND <-->|"WSS · CA pinning"| RLY
    RELAYC <-->|"WSS · bot.dispatch / group.* / fs.* / terminal.*"| RLY
    RLY --- PROTO
```

### Repository modules

| Path | Stack | Responsibility |
| --- | --- | --- |
| `core/runtime-api/` | Kotlin JVM | Pure contracts: tools, memory, runtime interfaces |
| `core/runtime/` | Kotlin Multiplatform | JSONL session engine, Sora/group dispatch, Memory v3, `goal`/`job`, timers, Skills, MCP |
| `core/relay/` | Kotlin Multiplatform | Relay client, cross-device Bot/group routing, remote terminal streams, artifact transfer, failover |
| `apps/android/` | Kotlin · Compose | Android client, floating assistant, Alpine/proot, wireless ADB, virtual screen, `:design`, `:plugin-api` |
| `apps/host/` | Kotlin · Ktor · Clikt | JVM host, `sora` CLI, REST/SSE API, PTY and browser bridging |
| `apps/web/` | React 19 · TypeScript · Vite | Desktop and web workbench, per-Bot side panels, group views |
| `apps/desktop/` | Electron · TypeScript | Native window shell, tray, `sora://` deep links, multi-scope browser host |
| `apps/relay/` | Node.js 24 · TypeScript · SQLite | Self-hosted relay: pairing, routing, failover, memory sync |
| `packages/protocol/` | TypeScript | Relay wire protocol and cross-language test vectors (89 methods, `PROTOCOL_VERSION=2`) |
| `plugins/` | Kotlin · `.ddp` | Official plugins, the `mcpui-demo` sample and templates |
| `docs-site/` | VitePress | Bilingual docs and the plugin API |

### Running from source

You need **JDK 21** (**Android SDK 36** as well to build Android or plugins), **Node.js 24+**, and the **pnpm** version pinned in the root `package.json`.

```bash
# Desktop workbench (host + web + Electron)
pnpm install
pnpm build:web
./scripts/gradlew-locked -Psora.hostOnly=true :apps:host:installDist --no-daemon
pnpm dev:desktop

# TypeScript type check and tests
pnpm check:ts

# Shared core and host tests (no Android SDK needed)
./scripts/gradlew-locked -Psora.hostOnly=true \
  :verifyModuleBoundaries :core:runtime:jvmTest :core:relay:jvmTest :apps:host:check

# Preview the docs site locally
pnpm dev:docs
```

To develop against a sibling `../Sora-KotlinSDK`, pass `-Psora.localSdk=true` or set `SORA_LOCAL_SDK=1`.

</details>
