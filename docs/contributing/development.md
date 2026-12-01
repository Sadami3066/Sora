# Developer Guide

For contributors modifying the shared KMP core, Host daemon, Web/Desktop workbench, Android app, Relay server, Wire Protocol, or Official Plugins. Plugin-only authors should start at [Plugin Developer Docs](../plugins/README.md).

## Toolchains

| Area | Requirements |
|---|---|
| **Android, Core & Host** | JDK 21 (`JAVA_HOME`), Android SDK Platform 36 & Build-Tools `36.0.0` (only needed when building `:apps:android:*`), ≥ 8 GB RAM, bash + `flock` (Linux, macOS, or WSL2) |
| **Desktop / Web / Relay / Protocol** | Node.js ≥ 24 and the pnpm version pinned in the root `package.json` |

## Quick Commands

### TypeScript Workspace (Repo Root)

```bash
pnpm install                  # install workspace deps and link @sora/* packages
pnpm typecheck                # tsc across @sora/protocol, @sora/relay, @sora/web, @sora/desktop
pnpm test                     # run vitest suites (protocol vectors, relay, web contracts, desktop main)
pnpm build:web                # bundle React renderer (apps/web/dist)
pnpm build:desktop            # bundle Electron main/preload (esbuild) and renderer
pnpm dev:relay                # run relay in watch mode
pnpm dev:desktop              # launch built Electron shell
```

### Shared Core & JVM Host (`core/*`, `apps/host`)

When no Android SDK is configured — or to iterate fast on PC — enable host-only mode (`-Psora.hostOnly=true` or `SORA_HOST_ONLY=1`):

```bash
./scripts/gradlew-locked -Psora.hostOnly=true :verifyModuleBoundaries
./scripts/gradlew-locked -Psora.hostOnly=true :core:runtime:jvmTest :core:relay:jvmTest :apps:host:check
./scripts/gradlew-locked -Psora.hostOnly=true :apps:host:installDist
```

`:apps:host:installDist` syncs `apps/web/dist` (when built) and writes the runnable `sora` launcher into `apps/host/build/install/sora/bin/sora`.

### Android App & Full Gradle Graph (`apps/android/`)

Always run Gradle via `./scripts/gradlew-locked` or `./apps/android/scripts/build.sh` so concurrent daemons are serialized with `flock`:

```bash
cd apps/android
./scripts/dev-setup.sh            # verify JDK & Android SDK 36, build debug APK
./scripts/build.sh quick          # :apps:android:app:compileDebugKotlin
./scripts/build.sh test           # :apps:android:app:testDebugUnitTest
./scripts/check.sh                # compile + unit tests + lint + module/package boundaries + APK
./scripts/check.sh --full         # full delivery gate + plugin-api & design ABI compatibility
./scripts/check.sh --device       # full check + install & launch on ADB device
./scripts/api-compat.sh           # verify plugin SDK ABI (--update regenerates baselines)
./scripts/build.sh stop           # stop Gradle/Kotlin daemons to reclaim RAM
```

### Local Co-Development with `Sora-KotlinSDK`

If `Sora-KotlinSDK` is checked out at `../Sora-KotlinSDK`, link source changes directly via Gradle composite build:

```bash
./scripts/gradlew-locked -Psora.localSdk=true :core:runtime:jvmTest
# or export SORA_LOCAL_SDK=1
```

### Plugins (`plugins/`)

```bash
cd plugins/official
./scripts/check.sh                # unit tests + assemblePlugin + signPlugin + verifyPlugin (all 10 modules)

cd ../../plugins/sample
./gradlew verifyPlugin --no-daemon
```

Device E2E suites (with an ADB device attached):

```bash
./apps/android/scripts/plugin-e2e.sh          # uses plugins/sample/build/plugin/sample.ddp
./apps/android/scripts/plugin-bundles-e2e.sh  # installs & updates official .ddp bundles
```

### All-in-One Monorepo Verification

From repo root:

```bash
./scripts/check-all.sh
```

## Signing Keys & Local Secrets

Private signing keys and keystore credentials NEVER belong in git. Store maintainer secrets at `~/.config/sora/secrets/` (or override with `SORA_SECRETS_DIR`):

- `keystore.properties` & `android-release.keystore` — Android APK release signing
- `plugin-signing.pem` & `.pub` — Official Ed25519 `.ddp` signing (override with `-PpluginSigningKey=...` or `SORA_PLUGIN_SIGNING_KEY`)
- `market-private.pem` — ECDSA key for signing `Sora-Market` `registry.json` locally

If `keystore.properties` is absent, local `assembleRelease` falls back to debug signing; never distribute debug-signed release APKs.

## Runtime Data & Compatibility Paths

- **Home data directory**: `~/.sora`
- **Secrets directory**: `~/.config/sora/secrets`
- **Environment variables**: `SORA_*`

## Conventions

- Keep module and package boundaries clean (`:verifyModuleBoundaries`, `:verifyPackageBoundaries`).
- Update `apps/web/src/__tests__/apiContract.test.ts` expectations cleanly whenever adding Host HTTP/SSE endpoints (`hostClient.ts` SSE subscriptions must cover every event in `SessionRoutes.kt`).
- User-facing Android strings live in `apps/android/app/src/main/res/values*/strings_*.xml` (`values` zh + `values-en` en); Web strings live in `apps/web/src/i18n/{zh-CN,en}.ts`.
- Keep `THIRD_PARTY_NOTICES.md` at repo root and `apps/android/app/src/main/assets/licenses/THIRD_PARTY_NOTICES.md` byte-identical (`verifyDocFacts` enforces this).
- Prompt & context engineering map lives in [Prompt & Context Reference](context/README.md).
