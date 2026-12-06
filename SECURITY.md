# Security Policy

Sora `v0.1.2` is local-first by default: conversations, memory, workspaces, provider credentials, and plugin state stay on your own devices. The only network peers are the model endpoints you configure and, optionally, a self-hosted Relay.

## Supported Versions

Security fixes land on the latest `0.1.x` release line and on `main`. Older builds, debug builds, and locally rebuilt APKs are not supported.

## Trust Model

### Data at rest

- User data lives under `~/.sora` on Desktop and in the app-private data directory on Android: session JSONL logs, `memory.db` (SQLite, WAL + FTS5), job logs, workspaces, and caches. Session JSONL files are the source of truth; indexes and lists are derived.
- Provider API keys and OAuth credentials are stored locally through a platform secret store:
  - Android: AES/GCM encryption with a non-exportable Android Keystore key before values are written to app-private storage.
  - Desktop/Host: an encrypted vault file plus a `0600` master-key file; environment variables can supply credentials as a fallback.
- Secrets never leave the device except toward the model endpoint or Relay you configured. Relay servers never receive provider API keys.

### Plugin integrity (`plugins/`)

- Every `.ddp` is a signed Ed25519 bundle. The signature covers a canonical entry digest: sorted entries, `sha256` of uncompressed contents, `size`, and entry name, excluding `META-INF/`.
- The publisher identity is `keyId = "ed25519:" + sha256(SPKI DER)`, recomputed by the host at install and load time. A mismatched `keyId` or signature rejects the package.
- Trust is pinned on first install (trust-on-first-use). Updates for the same plugin id must be signed with the same key; a different key is rejected as a publisher mismatch.
- The install record pins the whole-package SHA-256 and re-checks it before every load. Version directories are kept per version so the last usable version survives a failed upgrade.
- This is integrity, not a sandbox. Plugins run in the Sora process with the host UID and the app's permissions; `capabilities`, `permissions`, and `components` are declarations shown at install time, not a privilege boundary. Install only plugins from publishers you trust.

### Self-hosted Relay (`apps/relay`)

- HTTPS/WSS only. Pairing links are pinned by the server CA's SHA-256 fingerprint (`#fp=...`), and the client pins the CA it fetched from `GET /v1/ca` instead of trusting the system store alone.
- Each paired device receives its own bearer token; the Relay stores only token hashes and supports revocation per device. The one-time account login secret is used once, then additional devices pair with short-lived codes (10-minute TTL, limited attempts).
- Enrollment failures are rate-limited. WebSocket payloads, route results, and HTTP bodies are explicitly bounded.
- The Relay routes opaque frames, presence, and Memory v3 sync records. It does not run models, execute tools, or accept provider credentials.

### Shell, root, and tool permissions

- **Normal** mode: the bundled Alpine environment runs under `proot` in user space. It is an isolation convenience, not a security boundary.
- **Wireless debugging (ADB)** mode: the app talks to a shell daemon over an HMAC-SHA256 challenge-response handshake with per-restart keys; the plaintext key is never sent in request headers.
- **Root** mode: commands run in a native `chroot` / root shell with full device privileges. Treat Root mode as fully trusted local execution.
- Tool execution is gated by four permission modes: `read_only`, `ask_commands`, `workspace_auto`, and `full_auto`. Destructive command patterns, writes outside the workspace root, and (when the mode requires it) shell execution are surfaced to the user for explicit approval; session grants never auto-approve destructive commands.
- File tools, workspace transfer handlers, and mini-app viewers enforce canonical path boundaries, including symlink resolution that rejects escapes from the workspace root.
- Android release builds are minified with R8; shrinking and keep rules are reviewed as part of the release gate, and debug builds are never distributed.

### Desktop and Web

- The Host daemon listens on loopback and requires a Bearer token written to `~/.sora/cache/serve.lock` (rotatable); every `/api` request is checked. The Electron renderer uses `contextIsolation: true`, `nodeIntegration: false`, and `sandbox: true`; embedded browser views use the same isolation and are restricted to a controlled CDP gate.
- `/api/v1/events` (SSE) uses short-lived, single-use tickets instead of long-lived tokens in URLs. App pages ship a strict CSP. Navigation outside the app origin is refused.
- The Host validates `Host` and `Origin` headers to block DNS-rebinding and cross-site requests.

### Updates

- The Android updater polls the public `Sadami3066/Sora` releases, selects `Sora-<version>.apk`, and verifies its SHA-256 digest before installing. Unified app releases (`vX.Y.Z`) are promoted to "Latest" with Android APKs alongside Desktop, Host, and Relay packages; standalone `plugin-api` and plugin releases are published separately without replacing the app "Latest" release.
- Plugin updates are accepted only after the same signature, `keyId`, and package-hash checks as a fresh install.

## Reporting a Vulnerability

Do not open a public GitHub issue for a security problem.

Report privately through GitHub Security Advisories on the repository:

**<https://github.com/Sadami3066/Sora/security/advisories/new>**

Please include:

- Sora version or commit, platform (Android, Desktop, Relay), and the affected component;
- reproduction steps or a minimal proof of concept;
- the impact you believe the issue has, and whether it requires local access, a malicious plugin, or a hostile network peer.

Do not attach private signing keys, keystores, model API keys, relay tokens, or personal session transcripts. If a proof of concept needs data, use a scratch profile. Maintainers will triage the report privately, confirm the affected versions, and coordinate a fix and disclosure through the advisory.

For non-security bugs and feature requests, use the public GitHub issue tracker. For plugin listings or marketplace disputes, follow the [marketplace policy](docs/plugins/market-policy.md).
