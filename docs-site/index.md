---
layout: home
title: Sora · A personal agent across your phone, desktop, and servers
titleTemplate: false
description: Shared local memory, one entry point, and dedicated Bots for different jobs. Link your devices so every task runs where it fits best.

hero:
  name: Sora
  text: A personal agent across your phone, desktop, and servers
  tagline: Shared local memory, one entry point, and dedicated Bots for different jobs—working together across the devices you already use.
  image:
    src: /mascot.webp
    alt: Sora mascot
  actions:
    - theme: brand
      text: Download
      link: https://github.com/Sadami3066/Sora/releases/latest
    - theme: alt
      text: Quick start
      link: /guide/getting-started
    - theme: alt
      text: Architecture overview
      link: /architecture/overview
---

<div class="sora-landing-cards">

<div class="sora-landing-card">
  <span class="sora-landing-kicker">Memory v3</span>
  <h3>Shared local memory</h3>
  <p>Conversations, contacts, timelines, and open tasks live in a local SQLite database with full-text search, entity links, and background cleanup. Browse, edit, or roll it back anytime—and see the same memory across devices.</p>

[Explore Memory v3 →](/guide/memory)

</div>

<div class="sora-landing-card">
  <span class="sora-landing-kicker">Main thread</span>
  <h3>One entry point</h3>
  <p>Tell Sora what you need in the main chat. It figures out which Bot on which device should handle the task and dispatches it directly, with no manual routing setup in between.</p>

[How dispatch works →](/guide/orchestration)

</div>

<div class="sora-landing-card">
  <span class="sora-landing-kicker">Bots &amp; Groups</span>
  <h3>Dedicated Bots</h3>
  <p>Each Bot keeps one continuous session with its own AGENTS.md, model, reasoning level, working directory, Skills/MCP allow-list, and memory scope. Add several to a Group to share a folder and work in parallel.</p>

[Bots and workbench →](/guide/desktop)

</div>

</div>

## Common workflows

Phone, desktop, or server—the pattern stays the same: describe the outcome you want, and let the right machine handle it.

<div class="sora-landing-scenes">

<div class="sora-landing-scene">
  <h3>On Android</h3>
  <p>Automates apps inside a background virtual display without interrupting what you're doing in the foreground.</p>
  <ul>
    <li>“Open the delivery app on the virtual screen and order my usual lunch to the office.”</li>
    <li>“Save the expense receipt my colleague just posted in the group into this month's folder.”</li>
  </ul>
</div>

<div class="sora-landing-scene">
  <h3>On desktop</h3>
  <p>The right sidebar gives you a live view of the Bot's workspace: file tree, diffs, terminal, and a browser you can take over anytime.</p>
  <ul>
    <li>“Clone this repo, run the tests, and tell me why the build is failing.”</li>
    <li>“Open this page and copy the pricing table into the spreadsheet I have open.”</li>
  </ul>
</div>

<div class="sora-landing-scene">
  <h3>On servers</h3>
  <p>Keep a Bot running on a headless machine so long-running and scheduled jobs finish even when your laptop is closed.</p>
  <ul>
    <li>“Every night at 2 AM, group the error logs by type and send me a summary at 8 AM.”</li>
    <li>“When disk usage passes 80%, clear build caches older than 30 days and list what was removed.”</li>
  </ul>
</div>

<div class="sora-landing-scene">
  <h3>Cross-device handoffs</h3>
  <p>Kick off a task from your phone, let your desktop or server do the heavy lifting, and get the output right back where you're looking.</p>
  <ul>
    <li>“Have the server build the APK.” The finished build drops straight into your mobile chat.</li>
    <li>“Start the run on my desktop.” Step out and keep following the same logs and files on your phone.</li>
  </ul>
</div>

<div class="sora-landing-scene">
  <h3>Group projects</h3>
  <p>Put multiple Bots in a shared project directory and use @ mentions to route work. Replies stream in parallel and stay ordered.</p>
  <ul>
    <li>“Have the frontend Bot update the settings page, the QA Bot run acceptance checks, and Sora summarize the diff.”</li>
    <li>“@server deploy the build, @phone test it on a real device—report both results here.”</li>
  </ul>
</div>

<div class="sora-landing-scene">
  <h3>Timers &amp; long-term goals</h3>
  <p>Schedule recurring work or set a multi-step goal so Sora keeps making progress and reports back on cadence.</p>
  <ul>
    <li>“Every Monday at 9 AM, turn last week's commits into a one-page update.”</li>
    <li>“Log a daily progress note this quarter and compile a timeline at the end of each month.”</li>
  </ul>
</div>

</div>

## Connected across devices

<figure class="sora-landing-shot sora-landing-shot-hero">

![Sora desktop workbench: devices and Bots on the left, the conversation in the middle, the Bot workbench on the right](/screenshots/desktop-hero.webp)




<figcaption>Desktop workbench: Groups and Bots across your devices on the left, the active thread in the middle, and that Bot's files, diffs, terminal, and browser on the right.</figcaption>

</figure>

- **Run on the right machine**: Trigger a job from your phone, run it on a server, and receive the output back on your phone—dispatch and artifact delivery follow the same path from any device.
- **One continuous context**: Each Bot keeps a single ongoing session, synced incrementally across your phone, desktop, and servers through your self-hosted Relay.
- **Scoped per device**: Your phone handles apps and the ADB tier you grant; your desktop handles files, diffs, and terminals; your server handles background jobs.

<div class="sora-landing-phones">

<figure class="sora-landing-shot">

![Sora on Android: home screen with your Bots](/screenshots/android-home.jpg)




<figcaption>Android home screen with the built-in Home Bot and your custom Bots.</figcaption>

</figure>

<figure class="sora-landing-shot">

![Sora on Android: a Group with several Bots replying](/screenshots/android-group.jpg)




<figcaption>Mobile Groups: multiple Bots working in parallel with @ routing.</figcaption>

</figure>

<figure class="sora-landing-shot">

![Sora on Android driving apps on a background virtual display](/screenshots/android-virtual-screen.jpg)




<figcaption>Background virtual display automates apps without taking over your screen.</figcaption>

</figure>

</div>

## Sora, Bots, and Groups

<figure class="sora-landing-diagram-wrap">
<svg class="sora-landing-diagram" viewBox="0 0 1080 330" role="img" aria-label="Sora dispatches tasks to Bots directly, or coordinates multiple Bots inside a Group">
  <rect class="sora-landing-diagram-tier-1" x="330" y="8" width="240" height="58" rx="14" />
  <text class="sora-landing-diagram-label" x="450" y="34" text-anchor="middle">Sora</text>
  <text class="sora-landing-diagram-sub" x="450" y="52" text-anchor="middle">main thread · dispatch</text>

  <path class="sora-landing-diagram-line" d="M450 66 L450 104" />
  <path class="sora-landing-diagram-arrow" d="M445 100 L450 108 L455 100" />

  <rect class="sora-landing-diagram-tier-2" x="250" y="112" width="400" height="58" rx="14" />
  <text class="sora-landing-diagram-label" x="450" y="138" text-anchor="middle">Group</text>
  <text class="sora-landing-diagram-sub" x="450" y="156" text-anchor="middle">shared workspace · @ routing · parallel replies</text>

  <path class="sora-landing-diagram-line" d="M450 170 L450 200" />
  <path class="sora-landing-diagram-line" d="M160 200 L740 200" />
  <path class="sora-landing-diagram-line" d="M160 200 L160 230" />
  <path class="sora-landing-diagram-line" d="M450 200 L450 230" />
  <path class="sora-landing-diagram-line" d="M740 200 L740 230" />
  <path class="sora-landing-diagram-arrow" d="M155 226 L160 234 L165 226" />
  <path class="sora-landing-diagram-arrow" d="M445 226 L450 234 L455 226" />
  <path class="sora-landing-diagram-arrow" d="M735 226 L740 234 L745 226" />

  <rect class="sora-landing-diagram-tier-3" x="40" y="240" width="240" height="72" rx="14" />
  <text class="sora-landing-diagram-label" x="160" y="268" text-anchor="middle">Bot · Phone</text>
  <text class="sora-landing-diagram-sub" x="160" y="286" text-anchor="middle">apps, ADB tier, miniapps</text>
  <text class="sora-landing-diagram-sub" x="160" y="302" text-anchor="middle">own session &amp; skills</text>

  <rect class="sora-landing-diagram-tier-3" x="330" y="240" width="240" height="72" rx="14" />
  <text class="sora-landing-diagram-label" x="450" y="268" text-anchor="middle">Bot · Desktop</text>
  <text class="sora-landing-diagram-sub" x="450" y="286" text-anchor="middle">files, diff, terminal, browser</text>
  <text class="sora-landing-diagram-sub" x="450" y="302" text-anchor="middle">own session &amp; skills</text>

  <rect class="sora-landing-diagram-tier-3" x="620" y="240" width="240" height="72" rx="14" />
  <text class="sora-landing-diagram-label" x="740" y="268" text-anchor="middle">Bot · Server</text>
  <text class="sora-landing-diagram-sub" x="740" y="286" text-anchor="middle">long jobs, timers, CLI</text>
  <text class="sora-landing-diagram-sub" x="740" y="302" text-anchor="middle">own session &amp; skills</text>

  <g class="sora-landing-direct-rail">
    <rect class="sora-landing-diagram-user" x="900" y="116" width="158" height="90" rx="16" />
    <text class="sora-landing-diagram-label" x="979" y="150" text-anchor="middle">You</text>
    <text class="sora-landing-diagram-sub" x="979" y="172" text-anchor="middle">message directly</text>
    <text class="sora-landing-diagram-sub" x="979" y="190" text-anchor="middle">Sora / Group / any Bot</text>
  </g>
  <path class="sora-landing-diagram-direct" d="M900 142 C 800 130, 690 62, 576 40" />
  <path class="sora-landing-diagram-direct" d="M900 168 C 800 168, 720 152, 656 144" />
  <path class="sora-landing-diagram-direct" d="M900 194 C 884 236, 872 262, 864 272" />
</svg>

<p class="sora-landing-diagram-note">Sora routes tasks directly to individual Bots or coordinates several inside a Group. <strong>When you already know who should handle it, you can skip Sora and message any Group or Bot directly.</strong></p>

</figure>

<div class="sora-landing-tiers">

<div class="sora-landing-tier sora-landing-tier-top">
  <strong>Sora</strong>
  <span>main thread · dispatch</span>
</div>

<div class="sora-landing-tier">
  <strong>Group</strong>
  <span>shared workspace · @ routing · parallel replies</span>
</div>

<div class="sora-landing-tier-bots">

<div class="sora-landing-tier">
  <strong>Bot · Phone</strong>
  <span>apps, ADB tier, miniapps</span>
</div>

<div class="sora-landing-tier">
  <strong>Bot · Desktop</strong>
  <span>files, diff, terminal, browser</span>
</div>

<div class="sora-landing-tier">
  <strong>Bot · Server</strong>
  <span>long jobs, timers, CLI</span>
</div>

</div>

</div>

**How responsibilities split**

| Role | In the UI | Responsibilities | When to use |
| --- | --- | --- | --- |
| **Sora** | Your default main thread | Understands requests, picks the right Bot or Group, dispatches work, and collects results | You know the goal and don't want to pick a machine manually |
| **Bot** | A dedicated continuous chat | Owns its session, AGENTS.md, model and reasoning level, working directory, Skills/MCP allow-list, and memory scope | Ongoing work tied to a specific machine or role |
| **Group** | A shared thread with multiple Bots | Shared working directory, cross-device members, @ routing, ordered parallel replies, per-member scheduled reports | A project that needs multiple devices or specialized roles |

## Screenshots

<div class="sora-landing-gallery">

<figure class="sora-landing-shot">

![A single Bot conversation and the files it delivered](/screenshots/desktop-bot.webp)




<figcaption>A Bot thread on desktop: tool calls and generated files stay inline in the conversation history.</figcaption>

</figure>

<figure class="sora-landing-shot">

![A Group where three Bots reply in turn](/screenshots/desktop-group.webp)




<figcaption>A desktop Group with three Bots: route with @ mentions and read parallel replies in order.</figcaption>

</figure>

<figure class="sora-landing-shot">

![A terminal in the Bot sidebar, rooted in its own workspace](/screenshots/desktop-terminal.webp)




<figcaption>Each Bot's sidebar terminal opens in its own workspace—whether local or connected remotely through Relay.</figcaption>

</figure>


</div>

<div class="sora-landing-gallery sora-landing-gallery-phones">

<figure class="sora-landing-shot">

![A miniapp generated inside an Android conversation](/screenshots/android-miniapp.jpg)




<figcaption>Generate quick miniapps right inside chat—calculators, checklists, or weekly charts.</figcaption>

</figure>

<figure class="sora-landing-shot">

![The skill market on Android](/screenshots/android-skills.jpg)




<figcaption>Skill market: install a reusable workflow once and invoke it from any Bot.</figcaption>

</figure>

<figure class="sora-landing-shot">

![Signed plugin market on Android](/screenshots/android-plugins.jpg)




<figcaption>Plugin market: maps, Feishu, 12306, ride hailing, hotels, email, and more—signature-checked with declared permissions.</figcaption>

</figure>

</div>

## Under the hood

Want to dig into how Sora is built or write your own extensions? Jump into the docs below:

<div class="sora-landing-depth">

<div class="sora-landing-depth-card">
  <h3>Architecture overview</h3>
  <p>How all clients share a single runtime, and how a task moves from dispatch to delivered artifacts.</p>

[Read docs →](/architecture/overview)
</div>

<div class="sora-landing-depth-card">
  <h3>Wire protocol</h3>
  <p>Frame format, <code>PROTOCOL_VERSION=2</code>, 17 capabilities, and the 89 route methods organized by area.</p>

[Read docs →](/architecture/protocol)
</div>

<div class="sora-landing-depth-card">
  <h3>Tool execution</h3>
  <p>Where tools actually execute, how arguments are validated, and how artifacts return to the caller.</p>

[Read docs →](/architecture/tool-harness)
</div>

<div class="sora-landing-depth-card">
  <h3>Memory v3</h3>
  <p>SQLite WAL and FTS5, entity relations, Profile and timeline, Fast Pass and Deep Dream maintenance, and rollbacks.</p>

[Read docs →](/guide/memory)
</div>

<div class="sora-landing-depth-card">
  <h3>Plugin API</h3>
  <p>Plugin API 2.0.2 with 39 capabilities, MCP over Streamable HTTP with OAuth, and how Skills are packaged.</p>

[Read docs →](/plugins/runtime-api)
</div>

<div class="sora-landing-depth-card">
  <h3>Self-hosted Relay</h3>
  <p>Minimal Node 24 + SQLite setup, pinned CA fingerprints, device pairing, and which frames Relay forwards.</p>

[Read docs →](/guide/self-hosting-relay)
</div>

</div>

## Privacy and security

<div class="sora-landing-facts">

<div class="sora-landing-fact">
  <h3>Everything stays local</h3>
  <p>Bots, Groups, memory, timers, skills, and MCP configs are stored under <code>~/.sora</code>, with each conversation saved as a JSONL file. No accounts, no telemetry, and no cloud database.</p>
</div>

<div class="sora-landing-fact">
  <h3>Clear boundaries for model traffic</h3>
  <p>Only your messages, the file snippets actually read, and tool outputs are sent to your model provider. API keys stay local and connect directly; traffic only passes through Relay when you opt in.</p>
</div>

<div class="sora-landing-fact">
  <h3>Signed plugins</h3>
  <p>The market catalog is ECDSA-signed, plugin packages are Ed25519-signed, and required Android permissions are declared in the manifest and verified on install.</p>
</div>

<div class="sora-landing-fact">
  <h3>Tiered Android permissions</h3>
  <p>Choose between standard access, wireless ADB, or Root. Sora stays strictly within the tier you enable.</p>
</div>

</div>

## Download

| Platform | Requirements | What's included |
| --- | --- | --- |
| Android | Android 10+ (`arm64-v8a` for bundled Alpine) | Android app with floating assistant, virtual display, and plugins |
| Windows | Windows 10 / 11 (`x64`) | Desktop workbench (Electron shell + JVM Host) |
| macOS | macOS 12+ (Apple silicon / Intel) | Desktop workbench |
| Linux | `x86-64` | Desktop workbench |
| Host CLI | OS/arch release archive (JVM included) | `sora` CLI: interactive REPL, `-p` single turn, `serve`, `web`, `doctor`, `bot`, `provider`, `relay`, `mcp`, `memory`, `service` |
| Self-hosted Relay (optional) | Node 24 + SQLite or Docker image; TLS for public hosts | Cross-device pairing and encrypted frame forwarding |

<div class="sora-landing-cta">
  <a class="sora-landing-button" href="https://github.com/Sadami3066/Sora/releases/latest">Download latest</a>
  <p>Installers and <code>SHA256SUMS.txt</code> are published on GitHub Releases, all built from the same tag.</p>
</div>

## Roadmap

Planned features currently in design or development—**not shipped yet**:

<div class="sora-landing-notes">

<div class="sora-landing-note">
  <span class="sora-landing-tag">Planned</span>
  <h3>Messenger integrations</h3>
  <p>Message Sora directly from WeChat, Feishu, or Telegram without switching apps.</p>
</div>

<div class="sora-landing-note">
  <span class="sora-landing-tag">Planned</span>
  <h3>Context awareness</h3>
  <p>Use phone notifications, wearable activity/sleep signals, and the active app to decide when to speak up and when to wait.</p>
</div>

<div class="sora-landing-note">
  <span class="sora-landing-tag">Planned</span>
  <h3>Proactive check-ins</h3>
  <p>Surface upcoming commitments or server issues automatically instead of waiting for you to open the app.</p>
</div>

</div>

## Community

<div class="sora-landing-community">

<div class="sora-landing-stars">

![Sora star history](/star-history.svg)




</div>

<figure class="sora-landing-qr">

![WeChat group QR code](/wechat-group-qr.jpg)




<figcaption>Scan to join the WeChat group for setup help, Relay hosting, and plugin development.</figcaption>

</figure>

</div>

Sora is built in the open, with early bug reports, Relay hosting tips, and plugin ideas shaped heavily by the [LINUX DO](https://linux.do) community.
