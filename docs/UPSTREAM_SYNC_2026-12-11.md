# Upstream 0.1.42-alpha integration

- Previous upstream: `ba5fa773593395ea17485427c656dfc0e2538ac2` (0.1.41-alpha)
- Target: `61ffbf9fe212bd64c37b58e6b60d891076bd3d21` (the `0.1.42-alpha` tag, also `upstream/Dev`'s first-parent tip when the batch was pinned). 30 first-parent commits.
- Rewrite base: `1783c9f1e62835689913b6a3808cc261e7b610eb` (`feature/react-tauri-desktop-rewrite`, after committing the pending "no detached `.sig` release assets" workflow change that was in the worktree)
- Merge checkpoint: `8167126e84f6390b4ef71def9f6a4f3bf803f82c` on `codex/sync-upstream-0.1.42-alpha`

The range is 226 files (about 9.7k insertions). Desktop-relevant upstream work: ClearKey DRM (#1288), the "Are you still watching?" prompt (#862), next-episode card dismiss (#1345), desktop audio/subtitle sync with a sherpa-onnx JVM runtime (#1320), the desktop P2P memory cache (#1319), detailed mpv error messages and a User-Agent retry for HTTP 403/406-style refusals (#1355), desktop startup crash fixes (#1358: off-screen/minimized window geometry, native state reads off the UI thread, Linux loading fade), Linux MPRIS and dbus-java screensaver inhibitors, the controller/keyboard sound setting (#1363), the player picker viewport shift (#1360), download resume Content-Range validation (#1336), collection GIF fetch recovery (#1338), the hero scroll fix (#1314), the Linux degenerate window size fix (#1342), Follow addons order on the Home layout, per-profile theme application at profile selection, a gold app icon, and Compose/Material 3 1.13.0 stable. The rest is mobile.

## Conflicts (23 files)

- `DesktopVersion.properties`: kept the fork's `0.1.41.1` / `57`. This sync bumps no version.
- `values-vi/strings.xml`: upstream's content. The fork's only change from the base was line endings.
- `build.gradle.kts`: both sides — upstream's `jdk.net`/`jdk.security.auth` jpackage modules (dbus-java Unix sockets) in the legacy Compose distribution.
- `StreamDestination.kt` (2): the fork's stream-load timeline line plus upstream's "no external player for ClearKey streams" condition.
- `Components.kt`: upstream's `NuvioReorderableLazyColumn` with the fork's `rememberNuvioFlingBehavior()`. `NuvioReorderableLazyColumn` gained a `flingBehavior` parameter for that.
- `AddonRepository.kt`: upstream's `moveAddon(): Boolean`, without upstream's secondary-profile guard. The fork replaced that guard with its per-profile add-on allowlist (`isUsingPrimaryAddonsFromSecondaryProfile` does not exist on the fork).
- `HomescreenSettingsPage.kt`: upstream's file. Upstream removed the nested `LazyColumn` the fork had given a fling behavior; Compose is reference only.
- `ThemeSettingsRepository.kt`: upstream's `applyProfileTheme(activeProfileId)` in `loadFromDisk`, with the fork's desktop AMOLED default (`?: isDesktop`).
- `PlayerSettingsRepository.kt` (4): upstream's Still Watching fields and the fork's desktop libass default (`!isDesktop`).
- `PlayerScreenRuntimeUi.kt` (4): the fork's auto-play episode override for the next-episode card plus upstream's `stillWatchingCountdown` condition; the fork's explicit-off subtitle selection plus upstream's `preferredLanguages`; addon subtitle rows keep the fork's numbered language titles and empty metadata (upstream's title/label metadata not taken).
- `PlayerScreenRuntimeStateTest.kt`, `SettingsNavigationTest.kt`: both imports; the fork's explicit `desktop =` buffer-section assertions.
- `DownloadsPlatformDownloader.desktop.kt`: the fork's extracted `copyDesktopDownload` with upstream's Content-Range bound added as an `endExclusive` parameter.
- `DesktopAppFullscreen.kt`: the fork's safe HWND resolution and zero-rect native fullscreen, plus upstream's failure log.
- `DesktopWindowModeStorage.kt`: the fork's debounced writer and 400×300 plausibility, plus upstream's `hasUsableSize` and the off-screen check on load.
- `NativePlayerBridge.kt`, `player_bridge.cpp` (Windows, Linux), `player_bridge.mm` (6): `create()` is now `headerLines, lavfOptions, preferredAudioLanguages, preferredSubtitleLanguages, subtitlesDisabledAtStartup, playWhenReady, …` on every layer. The Objective-C initializer selectors use the same order in the declaration, implementation and call.
- `NativePlayerController.kt` (10): upstream's `attachSource`, User-Agent retry, `stateReadLock`/`readState`, `awaitStateReads` before dispose and external-subtitle filtering, with the fork's startup language fields in `PendingSource` and `retry()`, its `player_attach_requested` diagnostics and its heartbeat. `readState` gained an `onFailure` hook so `player_snapshot_failed` is still recorded.
- `PlayerEngine.desktop.kt` (6): `clearKeys` and the fork's language parameters side by side. The snapshot loop keeps the fork's `break` on release and stream-load timeline, and takes upstream's IO-dispatcher read plus MPRIS playing state.
- `NativePlayerControllerTeardownTest.kt`: the 14-argument `NativePlayerCreate`.
- `controls.js` (3): the fork's deferred episode alignment kept (no per-render season-chip scroll), `scrollEpisodeSelectionIntoView` ported to upstream's `scrollChildIntoContainer` so it no longer shifts the WebView viewport, and the skip prompt stays lifted when controls are hidden but not in PiP.

Audited automatic merges:
- **Native player.** `NativePlayerEventSink` is now a plain interface with `onPlayerLog`; every native bridge looks up `onPlayerLog` and stores `lavfOptions`. The Windows delta does not touch cross-DPI WebView2, presentation acknowledgement or sizing. The engine binaries (`nuvio_engine.dll`, `.so`, `.dylib`) and `nuvio-engine-jvm-0.1.7.jar` are upstream's; the fork had not changed them.
- **Desktop audio sync.** `sherpa-onnx` JVM and host native jars are downloaded per host and are on the desktop runtime classpath, so `stageBridgeRuntime` stages them for the rewrite.
- **Linux.** dbus-java 5.2.2 replaces the hand-rolled screensaver D-Bus code; MPRIS is new. The Flatpak manifest the rewrite packages with (`scripts/linux/nuvio-flatpak.yml`) gains the MPRIS/session-manager permissions upstream added.

## Behavior decisions

- **Implemented in this sync (bridge/React):**
  - **Are you still watching?** `stillWatchingEnabled` and `stillWatchingEpisodeThreshold` (2–6) in `playbackSettings`, shown under Next episode when auto-play is on.
  - **Follow addons order.** `homePreferences.setFollowAddonsOrder` and `followAddonsOrder`/`canReorder`/`addonKey` in the snapshot. With it on, catalog rows are locked to the add-on order and only collections move; a locked handle explains how to unlock.
  - **Controller & Keyboard Sounds.** `advanced.setControllerSounds` with `controllerSoundsSupported`/`controllerSoundsEnabled` in the `advanced` snapshot. React's own sound player reads the preference at startup and when toggled.
  - **Private Java runtime.** `bundle-java.mjs` adds `jdk.net` and `jdk.security.auth`, which dbus-java needs for MPRIS and the screensaver inhibitor on Linux.
  - `WindowsPlayerPresentationTest` (real JNI) passes the new `lavfOptions` argument and adapts to the two-method event sink.
  - `NativePlayerPanels.test.js` stubs `scrollChildIntoContainer` by recording each alignment through the existing `scrollIntoView` spy, so the "aligns twice on open, never on pushes" assertions keep their meaning.
- **Implemented through shared runtime** (Kotlin and the native overlay, no bridge change): ClearKey DRM (the bridge passes the full `StreamItem` to `PlayerScreen`), the Still Watching prompt and countdown, next-episode card dismiss, detailed mpv error messages and the User-Agent retry, desktop audio sync fallback, P2P memory cache, skip prompt progress colours, Linux MPRIS and screensaver inhibit, Linux loading fade, native state reads off the UI thread, download resume range checks, external subtitles hidden from the embedded track list.
- **Already covered:** per-profile theme at profile selection (the bridge's `profiles.select` goes through `ProfileRepository.switchToProfile`, which calls `ThemeSettingsRepository.onProfileChanged`).
- **Reference (Compose only):** the reorderable settings lists, Homescreen addon blocks, hero scroll, Compose window geometry restore, collection GIF fetch, gold app icon picker, the Compose fullscreen path.
- **Mobile-only:** ClearKey for ExoPlayer, Android/iOS plugin runtime changes.
- **Deferred:** none.
- **Locales:** regenerated (31 locales, none added).

## Validation

- Desktop Kotlin compile after the merge: passed with no errors.
- Supabase RPC contract tests and scanner: passed (42 client RPCs, 50 migration functions).
- Method sync, contract, locale and UI inventory generators plus `--check`: passed. Two new bridge methods (`advanced.setControllerSounds`, `homePreferences.setFollowAddonsOrder`) in the schema, contract and Rust allowlist. The inventory records the changed Compose sources; regenerating it acknowledges the review above, not parity.
- Windows desktop suite (`stageBridgeRuntime` + `desktopTest`): the first run failed to compile `WindowsPlayerPresentationTest` (old `create` arity and SAM event sink). After the fix: 2,570 tests, 15 skipped, 0 failures, including the real JNI/mpv/WebView2 `WindowsPlayerPresentationTest` (2/2), `NativePlayerControllerTeardownTest` (23), `DesktopDownloadResumeTest` and `DesktopPlaybackUserAgentTest`.
- Frontend: `tsc --noEmit` passed. The affected suites first found the `NativePlayerPanels` fixture failure above. After the stub, the full Vitest run passed (116 files, 732 tests, 1 skipped). `contract:check` and the production build passed. The lockfile is unchanged.
- Rust: `cargo fmt --check`, 12 tests and the embedded shell build (`cargo build --locked --features custom-protocol`) passed.
- Launcher/release tests: 10 passed, 1 explicit host skip.

Not run: the macOS and Linux native bridges were not compiled locally (the `player_bridge.mm` selector reorder and the Linux JNI signature are only checked by CI), Android host tests, CI (Supabase database tests and the all-platform build-only matrix) until the branch is pushed, live ClearKey playback, the Still Watching prompt, Linux MPRIS, macOS/Linux playback, installed upgrade and visual acceptance. No release was published and no version was bumped.
