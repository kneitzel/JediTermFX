# Changes

This changelog covers the SSHAutoConnect fork of JediTermFX, based on upstream `1.1.0`.

## 2026-12-03 · `1.1.2-SNAPSHOT`

- Published the parent POM, core, and UI snapshots to the Gitea Maven registry.
- Configured Maven deployment to target Gitea and kept the demo archive local.

## 2026-12-03 · `1.1.1-SNAPSHOT` (local development)

- Fixed the stray prefix when attaching to tmux by correcting the secondary device-attribute response.
- Fixed Ctrl+Up so it preserves the plain Up-arrow sequence in application cursor mode.
- Changed the Maven group to `de.neitzel.jediterm` while retaining the existing Java packages and module names.
- Removed upstream-specific repository and publishing configuration. Updated the README with upstream attribution.
- Fixed the demo archive to include native JavaFX libraries for Apple Silicon.
