---
layout: home
title: Sora · Put an agent on every device you own
titleTemplate: false
description: One memory, one entry point, a group of Bots with their own jobs. Your phone, desktop and server become one network, and every task lands on the device that fits it.

hero:
  name: Sora
  text: Put an agent on every device you own
  tagline: One memory, one entry point, a group of Bots with their own jobs. Your phone, desktop and server become one network.
  image:
    src: /mascot.webp
    alt: Sora mascot
  actions:
    - theme: brand
      text: Download
      link: https://github.com/Sadami3066/Sora/releases/latest
    - theme: alt
      text: Get started in five minutes
      link: /guide/getting-started
    - theme: alt
      text: Architecture overview
      link: /architecture/overview
---

<div class="sora-landing-cards">

<div class="sora-landing-card">
  <span class="sora-landing-kicker">Memory v3</span>
  <h3>One memory</h3>
  <p>Conversations, people, dates and open threads sit in one local SQLite database: full-text searchable, linked by entity relations, tidied up in the background. Read it, edit it, roll it back. Same memory on every device.</p>

[Explore Memory v3 →](/guide/memory)

</div>

<div class="sora-landing-card">
  <span class="sora-landing-kicker">Main conversation</span>
  <h3>One entry point</h3>
  <p>You talk to Sora. It works out which Bot on which device should take the job and hands the task over directly — no layer to configure in between, nothing to click through before it starts.</p>

[How dispatch works →](/guide/orchestration)

</div>

<div class="sora-landing-card">
  <span class="sora-landing-kicker">Bots &amp; Groups</span>
  <h3>A group of Bots</h3>
  <p>Each Bot keeps one continuous session with its own AGENTS.md, model, thinking level, working directory and Skills allow-list. Pull a few into a Group and they share a folder and answer in parallel.</p>

[Bots and workbench →](/guide/desktop)

</div>

</div>

## What it does for you

Six places the same idea shows up: say what you want, and the work runs on whatever is closest to the problem.

<div class="sora-landing-scenes">

<div class="sora-landing-scene">
  <h3>On your phone</h3>
  <p>You speak or type the outcome; it drives the apps for you, in the background.</p>
  <ul>
    <li>“Open the delivery app on the virtual screen and order my usual lunch to the office.”</li>
    <li>“Take the receipt my colleague posted in the group and file it into this month's folder.”</li>
  </ul>
</div>

<div class="sora-landing-scene">
  <h3>On your desktop</h3>
  <p>The right sidebar is the workbench: file tree, code and diffs, terminal tabs, a browser it can drive or hand back to you.</p>
  <ul>
    <li>“Clone this repo, run the tests, and tell me why the build fails.”</li>
    <li>“Open this page and copy the price table into the sheet I have open.”</li>
  </ul>
</div>

<div class="sora-landing-scene">
  <h3>On your server</h3>
  <p>A Bot stays on the machine, so long jobs finish while nobody is watching.</p>
  <ul>
    <li>“Every night at two, sort the logs by error type; send me the summary at eight.”</li>
    <li>“When the disk passes 80%, clear build caches older than 30 days and tell me what you deleted.”</li>
  </ul>
</div>

<div class="sora-landing-scene">
  <h3>One task across devices</h3>
  <p>Ask from the phone, run wherever it fits, and get the result back on the screen you are actually looking at.</p>
  <ul>
    <li>“From my phone: have the server build the APK.” The file lands in the chat on the phone.</li>
    <li>“Start it on the desktop.” On the way out, follow the same output and files from the phone.</li>
  </ul>
</div>

<div class="sora-landing-scene">
  <h3>A Group for the project</h3>
  <p>Several Bots, one shared working directory, @ to pick who answers. Replies stream in parallel and keep their order.</p>
  <ul>
    <li>“Frontend Bot redoes the settings page, test Bot runs acceptance, Sora gives me one summary of the diff.”</li>
    <li>“@server deploy it, @phone tap through it on a real device — both report back in this thread.”</li>
  </ul>
</div>

<div class="sora-landing-scene">
  <h3>Timers and long-running goals</h3>
  <p>Schedule the work and let it keep moving on its own; come back to a result, not a to-do list.</p>
  <ul>
    <li>“Every Monday at nine, turn last week's commits into a one-page update.”</li>
    <li>“Log one line of progress a day this quarter; at month end, give me the timeline.”</li>
  </ul>
</div>

</div>

## Three devices, one task

<figure class="sora-landing-shot sora-landing-shot-hero">

![Sora desktop workbench with the device roster, a Bot conversation and the per-Bot sidebar](/screenshots/desktop-hero.webp)

<figcaption>Your Groups and Bots on the left, the conversation in the middle, and this Bot's own sidebar — files, diff, terminal, browser — on the right.</figcaption>

</figure>

- **Same task, different machine.** Say it on the phone, let the server run it, receive the file back on the phone — dispatch and the returned artifact use the same path whichever device you started from.
- **The same memory follows you.** One Bot, one continuous session: the phone, the desktop and the server see the same context, incrementally synced through your own Relay.
- **Each device only gets what it should.** The phone has the apps and the ADB tier you granted, the desktop has files, diffs and terminals, the server has the long-running jobs.

<div class="sora-landing-phones">

<figure class="sora-landing-shot">

![Sora on Android: home screen with your Bots](/screenshots/android-home.jpg)

<figcaption>Open the app and your Bots are there — Home Bot plus the ones you made.</figcaption>

</figure>

<figure class="sora-landing-shot">

![Sora on Android: a Group with several Bots replying](/screenshots/android-group.jpg)

<figcaption>Same Group on the phone: several Bots, @ to pick one, parallel replies.</figcaption>

</figure>

<figure class="sora-landing-shot">

![Sora on Android driving apps on a background virtual display](/screenshots/android-virtual-screen.jpg)

<figcaption>It works the apps on a background virtual screen, so your foreground stays yours.</figcaption>

</figure>

</div>

## Sora, Bots, Groups

<figure class="sora-landing-diagram-wrap">
<svg class="sora-landing-diagram" viewBox="0 0 1080 330" role="img" aria-label="Sora dispatches to Bots directly, or through a Group that holds several Bots">
  <rect class="sora-landing-diagram-tier-1" x="330" y="8" width="240" height="58" rx="14" />
  <text class="sora-landing-diagram-label" x="450" y="34" text-anchor="middle">Sora</text>
  <text class="sora-landing-diagram-sub" x="450" y="52" text-anchor="middle">main conversation · dispatch</text>

  <path class="sora-landing-diagram-line" d="M450 66 L450 104" />
  <path class="sora-landing-diagram-arrow" d="M445 100 L450 108 L455 100" />

  <rect class="sora-landing-diagram-tier-2" x="250" y="112" width="400" height="58" rx="14" />
  <text class="sora-landing-diagram-label" x="450" y="138" text-anchor="middle">Group</text>
  <text class="sora-landing-diagram-sub" x="450" y="156" text-anchor="middle">shared working directory · @ routing · parallel output</text>

  <path class="sora-landing-diagram-line" d="M450 170 L450 200" />
  <path class="sora-landing-diagram-line" d="M160 200 L740 200" />
  <path class="sora-landing-diagram-line" d="M160 200 L160 230" />
  <path class="sora-landing-diagram-line" d="M450 200 L450 230" />
  <path class="sora-landing-diagram-line" d="M740 200 L740 230" />
  <path class="sora-landing-diagram-arrow" d="M155 226 L160 234 L165 226" />
  <path class="sora-landing-diagram-arrow" d="M445 226 L450 234 L455 226" />
  <path class="sora-landing-diagram-arrow" d="M735 226 L740 234 L745 226" />

  <rect class="sora-landing-diagram-tier-3" x="40" y="240" width="240" height="72" rx="14" />
  <text class="sora-landing-diagram-label" x="160" y="268" text-anchor="middle">Bot · phone</text>
  <text class="sora-landing-diagram-sub" x="160" y="286" text-anchor="middle">apps, ADB tier, miniapps</text>
  <text class="sora-landing-diagram-sub" x="160" y="302" text-anchor="middle">own session &amp; skills</text>

  <rect class="sora-landing-diagram-tier-3" x="330" y="240" width="240" height="72" rx="14" />
  <text class="sora-landing-diagram-label" x="450" y="268" text-anchor="middle">Bot · desktop</text>
  <text class="sora-landing-diagram-sub" x="450" y="286" text-anchor="middle">files, diff, terminal, browser</text>
  <text class="sora-landing-diagram-sub" x="450" y="302" text-anchor="middle">own session &amp; skills</text>

  <rect class="sora-landing-diagram-tier-3" x="620" y="240" width="240" height="72" rx="14" />
  <text class="sora-landing-diagram-label" x="740" y="268" text-anchor="middle">Bot · server</text>
  <text class="sora-landing-diagram-sub" x="740" y="286" text-anchor="middle">long jobs, timers, CLI</text>
  <text class="sora-landing-diagram-sub" x="740" y="302" text-anchor="middle">own session &amp; skills</text>

  <g class="sora-landing-direct-rail">
    <rect class="sora-landing-diagram-user" x="900" y="116" width="158" height="90" rx="16" />
    <text class="sora-landing-diagram-label" x="979" y="150" text-anchor="middle">You</text>
    <text class="sora-landing-diagram-sub" x="979" y="172" text-anchor="middle">talk to any of them</text>
    <text class="sora-landing-diagram-sub" x="979" y="190" text-anchor="middle">Sora / a group / any Bot</text>
  </g>
  <path class="sora-landing-diagram-direct" d="M900 142 C 800 130, 690 62, 576 40" />
  <path class="sora-landing-diagram-direct" d="M900 168 C 800 168, 720 152, 656 144" />
  <path class="sora-landing-diagram-direct" d="M900 194 C 884 236, 872 262, 864 272" />
</svg>

<p class="sora-landing-diagram-note">Sora hands a task to one Bot directly, or puts several in one Group when they need to work together. <strong>You can also skip Sora and talk to a Group or a Bot directly.</strong></p>

</figure>

<div class="sora-landing-tiers">

<div class="sora-landing-tier sora-landing-tier-top">
  <strong>Sora</strong>
  <span>main conversation · dispatch</span>
</div>

<div class="sora-landing-tier">
  <strong>Group</strong>
  <span>shared directory · @ routing · parallel output</span>
</div>

<div class="sora-landing-tier-bots">

<div class="sora-landing-tier">
  <strong>Bot · phone</strong>
  <span>apps, ADB tier, miniapps</span>
</div>

<div class="sora-landing-tier">
  <strong>Bot · desktop</strong>
  <span>files, diff, terminal, browser</span>
</div>

<div class="sora-landing-tier">
  <strong>Bot · server</strong>
  <span>long jobs, timers, CLI</span>
</div>

</div>

</div>

**Who does what**

| | What you see | What it is responsible for | Reach for it when |
| --- | --- | --- | --- |
| **Sora** | The conversation you open first | Reading the request, choosing the Bot or Group, handing the task over and collecting the result | You know the outcome, not the machine |
| **Bot** | A chat with one continuous history | Its own session, AGENTS.md, model and thinking level, working directory, Skills and MCP allow-list, memory scope | The work stays in one place, with one owner |
| **Group** | A shared thread with several Bots | Shared working directory, cross-device membership, @ routing, parallel replies in order, per-member scheduled reports | The job needs more than one machine or one pair of hands |

## The interface

<div class="sora-landing-gallery">

<figure class="sora-landing-shot">

![A Bot conversation on the desktop with the files it produced](/screenshots/desktop-bot.webp)

<figcaption>One Bot, one thread. What it produced comes back into the same conversation — the files it wrote are right here.</figcaption>

</figure>

<figure class="sora-landing-shot">

![A Group thread on the desktop with three Bots answering](/screenshots/desktop-group.webp)

<figcaption>A Group in one thread: three Bots, @ to pick who answers, and a queue that keeps the replies in order.</figcaption>

</figure>

<figure class="sora-landing-shot">

![A terminal tab in a Bot's sidebar, running in its workspace](/screenshots/desktop-terminal.webp)

<figcaption>The terminal belongs to this Bot's workspace — the same view whether it runs on this machine or one reached through the Relay.</figcaption>

</figure>


</div>

<div class="sora-landing-gallery sora-landing-gallery-phones">

<figure class="sora-landing-shot">

![A miniapp generated inside an Android conversation](/screenshots/android-miniapp.jpg)

<figcaption>Ask for a small tool and it is built in the conversation — a split-the-bill calculator, a checklist, a chart of your week.</figcaption>

</figure>

<figure class="sora-landing-shot">

![The skill market on Android](/screenshots/android-skills.jpg)

<figcaption>Install a way of working once, then call it by name in any Bot.</figcaption>

</figure>

<figure class="sora-landing-shot">

![Signed plugin market on Android](/screenshots/android-plugins.jpg)

<figcaption>The plugin market: maps, Feishu, rail, ride hailing, hotels, mail. Signed packages, permissions listed in the manifest.</figcaption>

</figure>

</div>

## Go deeper

This is a working product; the internals are documented too. Pick the layer you care about.

<div class="sora-landing-depth">

<div class="sora-landing-depth-card">
  <h3>Architecture overview</h3>
  <p>How three clients share one runtime, and how a task travels from an entry point to a delivered file.</p>

[Read this page →](/architecture/overview)
</div>

<div class="sora-landing-depth-card">
  <h3>Wire protocol</h3>
  <p>Frame format, <code>PROTOCOL_VERSION=2</code>, 17 capabilities and the 89 route methods, grouped by area.</p>

[Read this page →](/architecture/protocol)
</div>

<div class="sora-landing-depth-card">
  <h3>Tool execution</h3>
  <p>Where a tool actually runs, how arguments are validated, and how artifacts get back to the caller.</p>

[Read this page →](/architecture/tool-harness)
</div>

<div class="sora-landing-depth-card">
  <h3>Memory v3</h3>
  <p>SQLite with WAL and FTS5, entity relations, Profile and timeline, Fast Pass and Deep Dream, and how to undo it.</p>

[Read this page →](/guide/memory)
</div>

<div class="sora-landing-depth-card">
  <h3>Plugin API</h3>
  <p>Plugin API 2.0.2 with 39 capabilities, MCP over Streamable HTTP with OAuth, and how Skills are installed.</p>

[Read this page →](/plugins/runtime-api)
</div>

<div class="sora-landing-depth-card">
  <h3>Self-hosted Relay</h3>
  <p>Node 24 plus SQLite, pinned CA fingerprints, pairing, and exactly which frames the Relay forwards.</p>

[Read this page →](/guide/self-hosting-relay)
</div>

</div>

## Privacy and boundaries

<div class="sora-landing-facts">

<div class="sora-landing-fact">
  <h3>Your data stays on your disk</h3>
  <p>Bots, Groups, memory, timers, skills and MCP config live under <code>~/.sora</code>, and each session is a JSONL file. No account, no telemetry, no cloud database.</p>
</div>

<div class="sora-landing-fact">
  <h3>What gets sent to the model</h3>
  <p>Your message, the file fragments it actually read, and the tool results. Your API key stays on the machine and goes straight to the provider — traffic only touches your Relay when you choose to route it there.</p>
</div>

<div class="sora-landing-fact">
  <h3>Plugins are signed</h3>
  <p>The market catalog is signed with ECDSA, plugin packages are Ed25519-signed, and the manifest declares the Android permissions it needs — checked when you install, not after.</p>
</div>

<div class="sora-landing-fact">
  <h3>Android permissions are tiered</h3>
  <p>Plain access, wireless ADB, or Root. Whatever tier you grant is the ceiling: no prompt appears asking for more, and nothing runs above it.</p>
</div>

</div>

## Download

| Platform | Requirement | What you get |
| --- | --- | --- |
| Android | 10 or newer; `arm64-v8a` for the bundled Alpine environment | The app, with the assistant overlay, virtual screen and plugins |
| Windows | 10 / 11, x64 | Desktop workbench (Electron shell plus the JVM Host) |
| macOS | 12 or newer, Apple silicon or Intel | Same workbench |
| Linux | `x86-64` | Same workbench |
| Host CLI | A release bundle for your OS and architecture, JVM included | `sora` in your shell: interactive REPL, `-p` single turn, `serve`, `web`, `doctor`, `bot`, `provider`, `relay`, `mcp`, `memory`, `service` |
| Self-hosted Relay (optional) | Node 24 with SQLite, or the container image; TLS if it faces the internet | Pairing and forwarding between your devices |

<div class="sora-landing-cta">
  <a class="sora-landing-button" href="https://github.com/Sadami3066/Sora/releases/latest">Download latest</a>
  <p>Installers and <code>SHA256SUMS.txt</code> are on GitHub Releases — every platform builds from the same tag.</p>
</div>

## On the way

Still being built. Nothing here is shipped yet.

<div class="sora-landing-notes">

<div class="sora-landing-note">
  <span class="sora-landing-tag">Planned</span>
  <h3>Reach it from your IM</h3>
  <p>Talk to it from WeChat, Feishu or Telegram without opening the app.</p>
</div>

<div class="sora-landing-note">
  <span class="sora-landing-tag">Planned</span>
  <h3>It knows what you are doing</h3>
  <p>Phone notifications, watch activity and sleep, the app in front of you — so it can decide when to speak and when to stay quiet.</p>
</div>

<div class="sora-landing-note">
  <span class="sora-landing-tag">Planned</span>
  <h3>It speaks first</h3>
  <p>A promise you made is due, a server is in trouble: it comes to find you instead of waiting to be asked.</p>
</div>

</div>

## Community

<div class="sora-landing-community">

<div class="sora-landing-stars">

![Sora star history](/star-history.svg)

</div>

<figure class="sora-landing-qr">

![Sora WeChat group QR code](/wechat-group-qr.jpg)

<figcaption>Scan for the WeChat group: setup help, Relay hosting, plugin building.</figcaption>

</figure>

</div>

Built in the open, and shaped a lot by the [LINUX DO](https://linux.do) community — bug reports, Relay hosting notes and plugin ideas come from there first.