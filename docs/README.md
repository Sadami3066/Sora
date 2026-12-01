# Sora Documentation

Docs are organized by role so users, plugin authors, and core contributors each have one clear entry point.

## For Users

- [Getting Started](https://sadami3066.github.io/Sora/guide/getting-started) · [快速开始](https://sadami3066.github.io/Sora/zh/guide/getting-started) — Android and desktop installation, model setup, and device pairing.
- [Self-Hosting Relay](user/self-hosting-relay.md) — Deploying `apps/relay` with Docker, Node.js 24, or systemd (`sora-relay.service`), TLS certificates, pairing links, and multi-device sync.

## For Plugin Authors

- [Plugin Overview](plugins/README.md) — How `.ddp` plugins work, starter template, and official reference plugins.
- [Quick Start](plugins/quickstart.md) — Set up the template, declare dependencies from `Sora-Maven`, build and debug.
- [Manifest & `.ddp` Packaging](plugins/manifest-and-packaging.md) — `plugin.json` schema, capabilities, permissions, themes, and Ed25519 signing spec (`ddp-1`).
- [Runtime API & Host Services](plugins/runtime-api.md) — Lifecycle, tools, skills, hooks, host capabilities, ABI rules, and compatibility.
- [UI Extensions & Design System](plugins/ui-extensions.md) — Compose slots, tool result cards, plugin pages, and shared `:design` tokens.
- [Marketplace Policy](plugins/market-policy.md) & [PR Review Checklist](plugins/pr-review.md) — Canonical rules for publishing to `Sora-Market`.

## For Contributors & Maintainers

- [Architecture](contributing/architecture.md) — Monorepo layout, shared KMP core, Android modules, Desktop/Host/Browser stack, Orch multi-device orchestration, Memory v3, Relay/Protocol, plugins, and update contract.
- [Developer Guide](contributing/development.md) — Toolchains, Gradle locking, `sora.hostOnly` / `sora.localSdk`, E2E scripts, and conventions.
- [Release Engineering](contributing/release.md) — Unified app releases, signed plugins, and Maven publishing.
- [Prompt & Context Reference](contributing/context/README.md) — Internal reference map of system prompts, tools, memory, and compaction formatting.
