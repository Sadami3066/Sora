# Contributing to Sora

Sora `v0.1.2` is a local-first personal AI agent ecosystem: an Android app, a Desktop client, a self-hosted Relay, a shared Kotlin Multiplatform runtime, a TypeScript wire protocol, and a signed plugin platform. Contributions are welcome under the [Apache-2.0](LICENSE) license.

## Project Layout

| Path | Stack | Responsibility |
|---|---|---|
| `core/runtime-api/` | Kotlin JVM | Pure contracts for sessions, approvals, tools, memory, and models |
| `core/runtime/` | Kotlin Multiplatform (`JvmCommon` + `Android`) | Agent loop, JSONL sessions, Memory v3, skills, MCP, jobs, timers, compaction |
| `core/relay/` | Kotlin Multiplatform (`JvmCommon` + `Android`) | CA-pinned Relay client, remote bot/group gateway, Sora host handover |
| `apps/android/` | Kotlin · Jetpack Compose | Android client (`:app`), Alpine/`proot` shell (`:shell`), design system (`:design`), plugin SDK (`:plugin-api`) |
| `apps/host/` | Kotlin JVM · Ktor · Clikt | `sora` Host daemon and CLI, local HTTP/SSE API, desktop browser bridge |
| `apps/web/` | React 19 · TypeScript · Vite | Desktop and browser workbench UI |
| `apps/desktop/` | Electron · TypeScript · esbuild | Native window shell, tray, `sora://` deep links, sidecar lifecycle |
| `apps/relay/` | Node 24 · TypeScript · SQLite | Self-hosted Relay: pairing, presence, routing, Memory v3 & group sync, Sora handover |
| `packages/protocol/` | TypeScript | Canonical wire frames, validators, Memory v3 schemas, JSON test vectors (`@sora/protocol`) |
| `plugins/official/` | Kotlin · `.ddp` | Official plugin modules, built with the shared bundle/sign scripts |
| `plugins/template/` | Kotlin · Gradle | Standalone third-party plugin starter |
| `plugins/sample/` | Kotlin · `.ddp` | Host E2E and binary-compatibility fixture |
| `docs/` · `docs-site/` | Markdown · VitePress | Repository docs and the bilingual public documentation site |

Dependency direction inside the Gradle graph: apps depend on `core/*`; `core:relay` depends on `core:runtime`, which depends on `core:runtime-api`; `:apps:android:plugin-api` depends on `:apps:android:design`. `:verifyModuleBoundaries` and `:verifyPackageBoundaries` enforce this on CI. The TypeScript packages are a pnpm workspace: `@sora/relay` imports `@sora/protocol`; `@sora/web` and `@sora/desktop` stay independent of the Node server.

## Prerequisites

| Area | Requirements |
|---|---|
| Android, shared core, Host | JDK 21 (`JAVA_HOME`), Android SDK Platform 36 and Build-Tools `36.0.0` (Android builds only), 8 GB+ RAM, `bash` and `flock` (Linux, macOS, or WSL2) |
| Desktop, Web, Relay, Protocol | Node.js 24+, `pnpm` 12+ |
| Docs site | Node.js 24+ with the VitePress dependency from `docs-site/package.json` |
| Plugins | JDK 21; Android SDK 36 for building plugin modules |

Run Gradle through `./scripts/gradlew-locked` (or `./apps/android/scripts/build.sh`) so concurrent daemons serialize on a file lock. Do not run a second Gradle build while a release or device check is in flight.

## Build & Test

### TypeScript workspace

```bash
pnpm install
pnpm typecheck
pnpm test
pnpm build:web
pnpm build:desktop
```

### Shared core and JVM Host (no Android SDK required)

```bash
./scripts/gradlew-locked -Psora.hostOnly=true :verifyModuleBoundaries
./scripts/gradlew-locked -Psora.hostOnly=true :core:runtime:jvmTest :core:relay:jvmTest :apps:host:check
./scripts/gradlew-locked -Psora.hostOnly=true :apps:host:installDist
```

The runnable CLI lands at `apps/host/build/install/sora/bin/sora`.

### Android app and full Gradle graph

```bash
cd apps/android
./scripts/dev-setup.sh          # verify JDK 21 and Android SDK 36, build a debug APK
./scripts/build.sh quick        # compile :apps:android:app
./scripts/build.sh test         # unit tests
./scripts/check.sh              # compile, unit tests, lint, module/package boundaries, APK
./scripts/check.sh --full       # full gate plus plugin-api and design ABI compatibility
./scripts/api-compat.sh         # ABI check against the checked-in baselines
```

### Official plugins and E2E

```bash
(cd plugins/official && ./scripts/check.sh)        # test + assemble + sign + verify
(cd plugins/sample && ./gradlew verifyPlugin --no-daemon)

./apps/android/scripts/plugin-e2e.sh               # device E2E with plugins/sample
./apps/android/scripts/plugin-bundles-e2e.sh       # install/update official .ddp bundles
```

### Everything at once

```bash
./scripts/check-all.sh                             # root monorepo verification
```

### Documentation site

```bash
cd docs-site && pnpm install && pnpm build        # VitePress build, output in docs-site/.vitepress/dist
```

## Code Standards

- Keep module and package boundaries clean. Boundary verification is a CI gate, not an optional check.
- Kotlin: follow the prevailing style in the module you touch; keep comments out of code unless they explain a non-obvious constraint. User-facing Android strings live in `apps/android/app/src/main/res/values*/strings_*.xml` (`values` for Chinese, `values-en` for English); Web UI strings live in `apps/web/src/i18n/{zh-CN,en}.ts`.
- TypeScript: strict types; no `any` when a real type exists; keep the Host HTTP/SSE contract in sync with `apps/web/src/__tests__/apiContract.test.ts`.
- Plugins: depend on `plugin-api` and `design` with `compileOnly`, keep manifests at API level 7, and never bundle host libraries.
- Keep `THIRD_PARTY_NOTICES.md` byte-identical to `apps/android/app/src/main/assets/licenses/THIRD_PARTY_NOTICES.md`; `verifyDocFacts` enforces this.
- ABI changes require an API-level bump, updated compatibility baselines, and changelog entries.

## Commits and Pull Requests

1. Keep each PR focused on one concern; do not mix refactors, behavior changes, and formatting.
2. Use conventional commit subjects: `type(scope): summary` (for example `fix(host): reject stale SSE tickets`).
3. Add or update tests with every behavior change. If a change has no reasonable test, say why in the PR description.
4. Run the checks for the areas you touched before pushing:
   - Protocol, Relay, Web, Desktop: `pnpm typecheck && pnpm test`
   - Shared core, Host: host-only Gradle check above
   - Android: `./apps/android/scripts/check.sh --full`
   - Plugins: `cd plugins/official && ./scripts/check.sh`
5. Update documentation when a contract, CLI command, or user-visible workflow changes: `docs/` for repository docs, `docs-site/` for public pages.
6. Never commit API keys, keystores, `.pem` signing keys, personal sessions, or `.sora/` caches.

## Plugin Contributions

Sora ships no plugin compiled into the app. Every plugin is built as a separate Android module, packaged into a signed `.ddp` bundle, and published through the market:

1. Start from [`plugins/template/`](plugins/template/) and read the [Plugin Developer Docs](docs/plugins/README.md) and the public [plugin documentation](docs-site/plugins/overview.md).
2. Build against `io.github.sadami3066.sora:plugin-api:2.0.2` from `https://sadami3066.github.io/Sora-Maven`; `api()` also brings the matching `design` artifact.
3. Produce a signed `.ddp` with `assemblePlugin`, `signPlugin`, and `verifyPlugin`. Publisher identity is the signing key; losing the key means losing upgrade rights under the same plugin id.
4. Publish through [`Sadami3066/Sora-Market`](https://github.com/Sadami3066/Sora-Market): add an entry manifest under `entries/plugin/`, attach the artifact checksums, validate locally, and open a PR. The [market policy](docs/plugins/market-policy.md) and [PR checklist](docs/plugins/pr-review.md) apply.
5. First-party plugins live in `plugins/official/`; personal or campus-specific plugins live in `Sora-Personal-Plugins`.

## Security and Secrets

- Maintainer secrets live outside the repository, by default under `~/.config/sora/secrets/` (override with `SORA_SECRETS_DIR`): Android release keystore, official Ed25519 plugin signing key, and the Sora-Market ECDSA private key.
- `keystore.properties` absent means local release builds fall back to debug signing. Never distribute debug-signed release APKs.
- CI release workflows read signing material from repository secrets; never echo, log, or attach it.
- Report vulnerabilities privately as described in [SECURITY.md](SECURITY.md); do not open a public issue.

## Where Documentation Lives

| Destination | Content |
|---|---|
| [`docs/user/`](docs/user/) | Install, desktop, Relay self-hosting, memory, orchestration |
| [`docs/plugins/`](docs/plugins/) | Plugin manifest, runtime API, UI extensions, market policy |
| [`docs/contributing/`](docs/contributing/) | Architecture, developer guide, release engineering, prompt/context reference |
| [`docs-site/`](docs-site/) | Public bilingual VitePress site (English and Chinese) |
| [`README.md`](README.md) · [`README.en.md`](README.en.md) | Product overview and quick start (Chinese and English) |

## License

By submitting a contribution you agree that it is licensed under [Apache-2.0](LICENSE).
