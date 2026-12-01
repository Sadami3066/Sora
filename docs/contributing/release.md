# Release Engineering

## Unified release

A stable `vX.Y.Z` tag triggers [`release.yml`](../../.github/workflows/release.yml). The release contains a signed Android APK, desktop packages and standalone Host bundles for Windows x64, Linux x64, macOS arm64 and macOS x64, the Relay tarball, and `SHA256SUMS.txt`. The Relay image is published to `ghcr.io/sadami3066/sora-relay`. Both clients use the unified GitHub `Latest` release for update checks.

1. Set the same app version in Android, Host, the root package, Web, Desktop, Relay, and Protocol. Increase the Android `versionCode` for each Android release in the Sora application line. Keep SDK and plugin API versions on their own release lines.
2. Write `release-notes/vX.Y.Z.md` and update the changelog. Refresh the bundled Market catalog and signature when the catalog changes.
3. Verify the signed APK and desktop packages, tag the intended commit, and push the tag. The publish job collects the platform artifacts and generates the unified checksum file.

### Resuming a failed publish

For the same tag, use **Run workflow** on the unified workflow and supply `reuse_run_id` for the completed build run. Before resuming, confirm that the run built the commit pointed to by the tag and contains all six platform artifact groups. Reuse skips the build jobs and collects the existing artifacts. For missing or expired artifacts, run without `reuse_run_id` to rebuild.

### Android signing

Keep the release keystore and certificate for `io.github.sadami3066.sora` consistent across Sora updates. The release workflow uses `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD`. Earlier Android builds with another application ID install separately.

## Maven Artifact Publishing (`Sora-Maven`)

Both `Sora` (`release-plugin-api.yml`) and `Sora-KotlinSDK` (`release-maven.yml`) push artifacts (`io.github.sadami3066.sora:*` and `io.github.sadami3066.sora.sdk:*`) over SSH using a dedicated write-scoped deploy key (`MAVEN_DEPLOY_KEY` paired with `Sora-Maven`).

## Official Plugins (`release-plugin.yml`)

- Uses `PLUGIN_SIGNING_KEY` (Ed25519 PKCS#8 PEM).
- Tagging `plugin-feishu-v2.8.0` builds, tests, signs, and attaches `feishu-<version>.ddp` + SHA-256 summary.
- `workflow_dispatch` with `module: all` bundles official plugins into `plugins-YYYYMMDD`.
- When `MARKET_PUSH_TOKEN` is configured, uploads `.ddp` assets to `Sora-Market` Releases and opens a catalog update PR.

## Local Release Smoke Commands

```bash
# Local signed release APK (reads ~/.config/sora/secrets/keystore.properties)
cd apps/android && ./scripts/build.sh release

# Local signed plugin verification
cd plugins/official && ./scripts/gradlew-locked :feishu:verifyPlugin --no-daemon
```
