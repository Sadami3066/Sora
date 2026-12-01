---
title: Orch Orchestration
description: Turn one conversation into a multi-device orchestrator — teams, persistent workers, queued follow-ups, and live host handover.
outline: deep
---

# Orch Orchestration

Orch mode turns a single conversation into a coordinator that plans a multi-step goal, splits it into tasks, and runs those tasks on persistent workers across your devices. You keep talking to one thread; the work happens in parallel behind it.

## Bot mode and Orch mode

Use the **Bot / Orch** switch to open the relevant workspace.

- **Bot** — talk to one assistant with its own tools and workspace.
- **Orch** — talk to the coordinator. You describe the goal; it decides what to delegate and keeps you informed.

Bot and Orch keep their own conversation histories. Open Orch and describe a goal. Delegated work appears in the task list.

## Set up a team

Open **Team** in an Orch conversation to choose who can execute work.

- **This device** — local bots that can serve as workers.
- **Paired devices** — bots on phones and desktops connected through the same Relay.
- Each member exposes its capabilities: skills, plugins, MCP connectors, screen control, mini apps, and browser access. Use them to decide who should get which kind of task.
- **Team Rules** hold persistent instructions for the coordinator — how aggressively to split work, what to check with you first, and what to avoid.
- **Concurrency** controls capacity and reporting.

A team can be as small as one bot. Every member keeps its own sessions, so a task you inspect reads like a normal conversation with that bot.

## Workers and tasks

When you hand over a goal, the coordinator creates workers:

- Each worker is a **persistent task** with its own session, model, and tool policy.
- Status is always visible: **Queued**, **Running**, **Needs confirmation**, **No recent progress**, **Completed**, **Failed**, or **Stopped**.
- Progress cards, tool calls, and artifacts stream back into the Orch thread as they happen, so deliverables appear where you are already reading.

Open a worker to:

- follow its live steps and tool activity,
- approve or deny tool prompts once or for the rest of the task,
- send a follow-up note while it runs or waits,
- change its model for subsequent turns,
- stop it, or remove its record when it is finished.

Limits keep a long-running team predictable:

| Setting | Meaning |
| --- | --- |
| Max concurrent tasks | How many workers may run at once. |
| Max tasks per bot | Saved task slots per team member (default 5). |
| Idle cleanup | Minutes before an idle member session sleeps; its history is kept. |
| Stall alert | Notify when a worker reports no progress, without interrupting it. |
| Background wake | Wake a member when its background jobs finish. |
| Compaction threshold | Per-member context compaction, or the global threshold. |

## Host handover (`mesh-v2`)

Orch is hosted by one device at a time — the **Primary Host**. All linked devices talk to that host, so the coordinator sees the same team, tasks, and timers.

- Open **Primary Host** in Orch settings to see the active host and switch it.
- Switching moves the conversation and settings to the new device; if the current host is replying, Sora asks before stopping that reply.
- The new host must be online and running a compatible Sora version.
- If the previous host goes offline, you can **take over from the most recently synced state** and continue on this device.
- If the previous host's model is not configured on the new device, Sora falls back to that device's default model and says so.

After switching hosts, check task status and timers in Orch on the new host. A remote worker runs on its assigned device.

## What workers need

- **Relay pairing** for any remote member. Without a Relay, Orch still works with local bots on one device.
- **Trust** for local bots, because workers can run tools on your hardware. Keep destructive tools at `ask` unless you know the bot's policy.
- **Stable presence.** On Android, exempt Sora from battery optimization so the Relay WebSocket stays up; otherwise remote workers show as offline.

## Good patterns

- **One goal per Orch thread.** Archive and reset when the goal is done; the old conversation is preserved in the archive.
- **Give each member a clear role.** A worker with a focused bot instruction produces fewer surprises than a generalist with access to everything.
- **Use Team Rules for cross-cutting constraints** ("never push to main", "ask before sending mail") instead of repeating them per task.
- **Keep an eye on needs-confirmation cards.** A blocked worker sits idle until you answer, and its slot stays occupied.

## Related

- [Desktop guide](/guide/desktop) — using remote bots and the browser from a desktop worker.
- [Memory v3](/guide/memory) — memory scopes and what workers can remember.
- [Self-Hosting Relay](/guide/self-hosting-relay) — pairing devices so they can form a team.
