# Changes

This changelog covers the SSHAutoConnect fork of JediTermFX, based on upstream `1.1.0`.

## 2026-12-03 · `2.0.0-SNAPSHOT`

- Bumped the Maven reactor and its artifacts to `2.0.0-SNAPSHOT`.
- Switched the standard clipboard to JavaFX Clipboard. The Linux primary selection still uses AWT when available and falls back to the standard clipboard otherwise.
- Moved scrollback matching to a background task. The search takes a snapshot of the terminal buffer and discards results for superseded queries before they reach the UI.
- Positioned the input method at the canvas caret in JavaFX screen coordinates and ignored typed events with no text.
- Retried scrollback searches whose snapshots became stale before publication and guarded navigation against stale match coordinates.
- Restricted the native PTY dependencies to the standalone demo application.
- Deferred canvas redraws when a writer owns the terminal buffer, keeping the previous frame visible until the next redraw.

## 2026-12-03 · `1.1.2-SNAPSHOT`

- Published the parent POM, core, and UI snapshots to the Gitea Maven registry.
- Configured Maven deployment to target Gitea and kept the demo archive local.
- Raised the compiler target to Java 25 LTS and upgraded the UI and demo to JavaFX 27.0.1.1.
- Added JavaFX widget tests for search, canvas rendering, and forwarding keyboard input and resize events to a test connector. Replaced the OSC parser timing loop with deterministic checks for long and unterminated sequences.
- Made session shutdown close the connector once and reset the session state before notifying listeners, including when a queued session is cancelled before the emulator starts.
- Added a self-contained demo app image to the normal Maven package build. The install build also produces the launcher archive.
- Separated canvas rendering from keyboard, mouse, clipboard, and IME handling in `TerminalPanel`. Added regression tests for mouse selection and committed IME text.
- Moved search markers into a mouse-transparent overlay that follows the scrollbar's bounds and works with custom skins.

## 2026-12-03 · `1.1.1-SNAPSHOT` (local development)

- Fixed the stray prefix when attaching to tmux by correcting the secondary device-attribute response.
- Fixed Ctrl+Up so it preserves the plain Up-arrow sequence in application cursor mode.
- Changed the Maven group to `de.neitzel.jediterm` while retaining the existing Java packages and module names.
- Removed upstream-specific repository and publishing configuration. Updated the README with upstream attribution.
- Fixed the demo archive to include native JavaFX libraries for Apple Silicon.
