---
title: Sora & Groups
description: Sora is the single dispatch entry — it hands tasks straight to local or remote Bots, coordinates groups across devices, and keeps one thread where results land.
outline: deep
---

# Sora & Groups

Sora is the coordinator conversation. It has no separate pool of executors: every task it hands out goes to a real Bot — one that already has its own model, tools, skills, memory scope, and working directory — either on this device or on a device you paired through a Relay. You keep reading one thread, and the work happens inside Bots you can open at any time.

## Bot mode and Sora mode

Use the **Bot / Sora** switch to open the relevant workspace.

- **Bot** — talk to one assistant with its own tools and workspace. This is the everyday mode.
- **Sora** — talk to the coordinator. You describe the goal; it decides which Bots to involve and reports back.

Bot and Sora keep separate conversations. Sora's dispatch state lives next to its thread in `~/.sora/super/dispatches.json`, so work in progress survives restarts and a host handover.

## A Bot is one role and one session

A Bot is not a task or a slot. It is one assistant identity with one continuous session:

| Part | What it owns |
| --- | --- |
| Instructions | Its own `AGENTS.md`, injected into every turn of that Bot |
| Model | Default provider and model, plus thinking level (`off` through `max`) |
| Working directory | Its own workspace folder, or a custom working directory |
| Tools | Its own Skills and MCP allowlist, plus the base-tool switches |
| Memory | Scope `Personal`, `Work only`, or `Off` |
| History | One JSONL session file under `~/.sora/bots/<id>/` |

- A Bot keeps exactly one main session. Everything sent to it — your own message, a Sora dispatch, a group message — lands in that session, in order.
- **Archive and reset** moves the current session into the archive and starts a clean one; the old conversation is preserved.
- Archived sessions stay readable without resuming them: `bot.archives` lists them and `bot.archive_history` returns one. `bot.rewind` is the other direction — it takes the live session back to just before one of your earlier turns.
- Home Bot plus custom Bots: you can add as many identities as your devices can host, each with a different role.

Because a dispatched task runs inside that Bot's session, opening the Bot reads like a normal conversation — and it obeys the same instructions, model, and tool limits as when you type there yourself.

## How a dispatch works

When you hand Sora a goal, it works through its `bot` tool: `list`, `send`, `steer`, `stop`, `inspect`, `compact`, `answer`, `dismiss`. Each send becomes a dispatch record tracked by `BotDispatchTracker` and persisted to `~/.sora/super/dispatches.json`.

| Step | Local Bot | Remote Bot |
| --- | --- | --- |
| Send | `dispatchToBot` on the runtime host | `bot.dispatch` route to the owning device (20 s timeout) |
| Record | Optimistic record, rolled back if the send fails | Record written after `route_ok` returns `{dispatchId, botId, sessionId, queued}` |
| Progress | Tool steps and step text | `dispatch_event` stream on the same route |
| Recovery | Re-open the Bot | `bot.state` reconciles the dispatch, `bot.resume` re-attaches the stream |

A dispatch is always in one of four states: **queued**, **running**, **waiting for input**, or **stalled**. Queued means the Bot was busy; the dispatch waits in that Bot's own queue, not in a queue owned by Sora.

While it runs:

- tool calls, active step text, and presented artifacts stream into the Sora thread, so deliverables appear where you are already reading;
- if the Bot needs an answer (`ask_user_question`), the pending question is attached to the dispatch and you answer it from the Sora thread or in the Bot itself;
- **steer** adds a note to the running turn, **stop** aborts it;
- a stalled dispatch is reported, not killed — the Bot keeps working, you just see that nothing moved.

Sora's own timers cover the edge cases:

| Setting | Default | Range |
| --- | --- | --- |
| Stall timeout | 10 min | up to 60 min |
| Question timeout | 3 min | up to 180 min |
| Progress coalescing window | 1.5 s | up to 10 s |
| Receipt length | 1500 chars | 500 – 10000 |

Dispatch is a direct hand-off, so there is no third layer to inspect: the record points at a Bot and a session, and that is the whole chain.

## Groups

A **Group** (群组) is a project that several Bots work on together, even when they live on different devices.

| Part | How it works |
| --- | --- |
| Membership | Bots from this device and from paired devices; a Bot belongs to one group at a time, and the Home Bot stays out of groups |
| Shared folder | One working directory plus optional project notes (the group brief) that every member reads |
| Targeting | `@` a member to send to it; leave the target empty to broadcast. Broadcast is derived from "no target chosen", not a separate switch |
| Parallel output | Each member answers in its own session and its reply lands in the group thread, streamed and throttled (200 ms to disk, 500 ms to the Relay) |
| Ordering | Per session a FIFO tracker: one active turn plus a queue; the next queued turn starts when the running one finishes |
| Control | `group.stop`, `group.queue.cancel`, `group.queue.promote`, and steering a queued message |
| Attachments and artifacts | Files move across devices with progress; presented artifacts render in the group thread |
| Timers | A timer can target `group:<id>`, either broadcast or a subset of members |
| Offline members | Their reply slot is created as offline instead of blocking the message |

Group data is written twice: a local copy in `~/.sora/groups/groups.json` and the authoritative copy in the Relay's `groups` table, so every device sees the same members, messages, and replies. Conflicts resolve by request status first (a final reply is never overwritten by a pending one) and then by `updatedAt`.

Members read and write the shared folder through five sandboxed tools — `group_dir_list`, `group_dir_search`, `group_dir_read`, `group_dir_pull`, `group_dir_push`. Pull copies a remote file into the member's own workspace; push writes back with a SHA-256 optimistic lock, so two members editing the same file get a conflict instead of a silent overwrite.

Sora can run a group as well: its `group` tool lists groups, sends a task (broadcast or with `@` mentions), inspects recent messages and replies, and stops running turns. Each group carries a switch that decides whether Sora may dispatch to it, so you can keep a project out of Sora's reach.

## Across devices

Pairing is the only prerequisite. Without a Relay, Sora still coordinates the Bots on this device.

- **Pairing** — the pairing link carries the Relay's CA SHA-256 fingerprint (`#fp=…`); a server that does not match it is refused.
- **Remote dispatch** — `bot.dispatch` reaches the device that owns the Bot, and the work runs there, with that device's files and environment.
- **Device files** — `fs.*` lists roots, browses, and transfers files on a paired device: absolute device paths, 256 KiB chunks, 50 MiB per file, optional `scopeRoot` confinement, protected system and home roots.
- **Remote terminal** — `terminal.*` (list, open, subscribe, unsubscribe, input, resize, close) opens a real PTY on a paired device, scoped to a Bot and its working directory.
- **Artifacts** — any Bot, group, archive, or remote Sora can present a file; the preview and download path falls back `artifact.read_chunk` → `fs.read_chunk` → `file.read_chunk` until one succeeds.
- **Workbench scope** — on desktop the right-hand workbench is per Bot (and per group, per Sora): tabs, file browser, drafts, browser tabs, and terminal sessions are isolated, so switching Bots never mixes two projects.

## Primary host handover (`mesh-v2`)

Sora coordination is hosted by one device at a time — the **Primary Host**. Every paired device talks to that host, so the coordinator sees the same Bots, groups, and timers.

| Role | When |
| --- | --- |
| Local host | This device owns Sora; it pulls the latest snapshot before going active |
| Remote client | Another device owns Sora and is online; this device subscribes to it |
| Remote offline | The owner is offline; this device shows cached history and refuses writes |
| Standalone | No Relay, or the Relay does not advertise `super-host`; Sora runs locally |

Switching hosts:

1. The target device must be online, run a compatible version, and advertise `super-host`.
2. The old host is asked to prepare; if it is replying, Sora asks before stopping that reply.
3. The old host pauses Sora, exports a snapshot (gzip, 6 MiB codec limit, 8 MiB body limit at the Relay), and pushes it.
4. `PUT /v1/super/host` compares the expected epoch, increments it, and broadcasts the change; the new host imports the snapshot and becomes the local host.
5. If switching aborts, `super.cancel_handover` restores the previous host.

Revoking the host device triggers failover: the Relay picks the earliest-registered eligible device, increments the epoch, and broadcasts `failover_revoke`. The snapshot carries active dispatches, pending Bot questions, Bot blueprints, and the thread state — there is no separate ledger of executors to migrate.

## Boundaries you can verify

| Boundary | Behaviour |
| --- | --- |
| Protocol version | A `hello` with a different `protocolVersion` is rejected with `protocol_mismatch` and the socket closes; an unknown route method is rejected explicitly, never ignored |
| Remote terminal | A device only advertises `remote-terminal` and `device-fs` while remote access is on; asking an unsupported device for a terminal returns `remote_terminal_unsupported` |
| Group membership | A Bot can join one group; adding a Bot that already belongs to another group is rejected, and the Home Bot cannot join at all |
| Two separate file scopes | `group_dir_*` only accepts relative paths inside the group folder; `fs.*` works on absolute device paths with `scopeRoot` confinement. A member with one does not thereby get the other |
| Offline means error | Dispatching to a Bot whose device is offline fails immediately instead of queuing; queued dispatches are the Bot's own queue |
| Route limits | A pending route is dropped after 30 minutes without activity and never lives past two hours; a result over 4 MiB is rejected with `payload_too_large` without dropping the connection |

## Good patterns

- **One goal per Sora thread.** Archive and reset when the goal is done; the old conversation stays in the archive.
- **Give each Bot a role.** A Bot with a focused instruction produces fewer surprises than a generalist with every tool enabled.
- **Put standing constraints in the Bot's own instructions** ("never push to main", "ask before sending mail"), so they apply whether you or Sora starts the turn.
- **Use a group when the work is a project**, not for a single question — groups shine when several Bots contribute files to one folder.

## Related

- [Desktop guide](/guide/desktop) — the workbench, remote terminals, and the built-in browser.
- [Memory v3](/guide/memory) — memory scopes and what a Bot can recall.
- [Self-Hosting Relay](/guide/self-hosting-relay) — pairing devices so tasks can reach them.
