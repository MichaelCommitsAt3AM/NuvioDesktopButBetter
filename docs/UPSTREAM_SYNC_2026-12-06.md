# Upstream 0.1.41-alpha integration

- Previous upstream: `04c94b54334c6ad2a1b18f48393d2a31e0dda2fc` (0.1.39-alpha)
- Target: `ba5fa773593395ea17485427c656dfc0e2538ac2` (the `0.1.41-alpha` tag, upstream's latest release). This batch also covers 0.1.40-alpha (`4fd00da5b`). `upstream/Dev` (`61ffbf9fe`) has more first-parent commits after the tag (Still Watching prompt, ClearKey DRM, next-episode card dismiss, Linux loading fade, desktop startup crash fixes and an unreleased version bump). They are left for the next batch.
- Rewrite base: `ede345353f300114ef661954ebcc38a882408a51` (`feature/react-tauri-desktop-rewrite`)
- Merge checkpoint: `3b69fb09a6bcfd53162a5cf770cc92e8f946ed26`, adaptation `0f9718d74`, on `codex/sync-upstream-0.1.41-alpha`

The range is 419 files (about 50k insertions). Most of it is the mobile `cmp-rewrite` merge: Usenet playback, audio-based subtitle sync (sherpa-onnx), ExoPlayer night mode, P2P memory-only cache, and translations. The desktop part is the 12 PRs the 0.1.39 report left out (Linux screensaver inhibit, Linux deb/rpm icons, home layout display-name spacing, pause overlay scale, scroll stutter, Discord rejected activity, ASS styling and sizing, HTTP/2 poster loading, drag-scroll parity, mpv end-file errors on macOS and Windows), plus the Home banner trailer, Windows hover trailers, and the two 0.1.41 fixes (animated collection cards, wide-card long-press preview).

## Conflicts (25 files)

- `DesktopVersion.properties`: kept the fork's `0.1.39.2` / `56`. This sync bumps no version.
- `HomeRepository.kt`: kept the fork's pipeline (kids filter, section cache kept while manifests resolve, fresh-cache refetch skip). Added upstream's optional `definitions` parameter, which `MainAppContent` uses to pass definitions it already built. Definitions passed in come from the unfiltered addon list, so they are filtered to the manifests the kids policy allows. Otherwise a kids profile could get catalogs from blocked addons.
- `ShelfComponents.kt`: kept the fork's hover page controls (`NuvioAnimatedShelfPageControl`, `animateShelfPage`) and cache-bucket poster request. Took upstream's rewritten `nuvioDesktopDragScroll`. It is now one composable over `ScrollableState` with an orientation, velocity tracking and nested-scroll dispatch, and replaces both of the fork's old overloads (`LazyListState`, `ScrollState`).
- `PersonDetailScreen.kt`, `TmdbEntityBrowseScreen.kt`, `CommentDetailSheet.kt`, `LibraryScreen.kt`, `SearchDiscoverContent.kt`: upstream's new `nuvioDesktopDragScroll(...)` and the fork's `rememberNuvioFlingBehavior()` together on the same scroll state. Drag-to-scroll and the fork's wheel/trackpad glide both work there.
- `HomeHeroSection.kt`: upstream's file (banner trailer layer, `key(page)` per backdrop) with the fork's `HeroBackdrop` cache-bucket request added back.
- `AsyncImage.desktop.kt`: both sides had removed the old `ScaledBitmapPainter`. Took upstream's decode-size caps (`Card` 640px, `Auto` 2048px, `Disabled` unbounded, all `Scale.FIT`/`INEXACT`). They work with the fork's bucketed requests because `rememberNuvioImageRequest` sets no size.
- `PlatformImageLoader.desktop.kt`: kept the fork's bounded fetch and decode pools, event listener, RAM-sized memory cache and app-owned disk cache, which survives temp cleaners. Upstream's equivalent puts its disk cache under the OS temp directory. Added upstream's HTTP/2 OkHttp `NetworkFetcher` and the loader-wide `crossfade(false)`. Requests that set their own crossfade still override it. Upstream's `HighQualitySkiaImageDecoder` is **not registered**. The fork's `NuvioSkiaImageDecoder` does the same mipmapped downscale, with bounded reads and the low-priority decode pool. Registering both would let whichever comes first claim every raster image. The file stays as upstream reference.
- `NuvioImageRequest.kt` (no conflict, aligned): `memoryCacheKeyExtras(map)` → `memoryCacheKeyExtra(key, value)`, as upstream changed in `ShelfComponents`.
- `CollectionCardRemoteImage.desktop.kt`, `App.kt`, `StreamAutoPlaySelector.kt`: both import sets.
- `StreamDestination.kt`: the fork's stream-load timeline line, then upstream's Usenet preparation branch ahead of the server-preparation branch.
- `StreamsRepository.kt`: the fork's presentation log line plus upstream's `UsenetPlayback.arrangeOutcomes`.
- `PlayerStreamsRepository.kt`: both new parameters (`contentTitle` from the fork, `parentMetaId` from upstream) on `loadSources`, `loadEpisodeStreams` and the shared helper.
- `PlayerScreenRuntimeState.kt`: the fork's `errorClipCheckedSourceUrl` and upstream's Usenet fallback session and job.
- `PlayerScreenRuntimeUi.kt`: the fork's `effectiveSubtitleLanguageKey`/`OptionId` (respects an explicit "None") with upstream's auto-sync status (`syncState`, `syncStateLabel`). Addon rows keep the fork's numbered language titles and `formatLabel`, add upstream's `formatBadge`, and use `syncState == SYNCED` for the auto-synced chip.
- `NativePlayerBridge.kt`: kept the fork's `findAppResourcesLibrary` (flattened Windows layout) and recorded upstream's new `nativeLibraryDirectory` there too.
- `controls.js`: the subtitle format chip shows `formatLabel || formatBadge`, so one chip appears, not two. The state push keeps the fork's plain `render()`, because the fork changed `modalOpened` to mean "just opened". Upstream's `render(preventModalAutoScrolling)` would recenter Episodes on every push under the fork's meaning. Added upstream's custom-ASS-style pending reset before it.
- `controls.css`: kept the fork's format-chip style.
- `values-vi/strings.xml`: upstream's content, stored with LF. The fork's only change from the base was line endings.
- `values-hu/strings_party.xml`: upstream's wording.

Audited automatic merges:
- **Native player.** Upstream adds a `codec` field to the track JSON on Windows, macOS and Linux. The desktop compile then failed on a duplicate `formatBadge` argument in `NativePlayerController.getSubtitleTracks`. The fork's per-track `subtitleCodecsById()` JNI lookup is removed in favor of upstream's `track.codec`. That was the only compile error. `eventSinkFor(pending)` routes `mpvEndFileError` to the pending source's `onError` (source fallback), and the fork's error-clip fallback is untouched. `applySubtitleStyle` now uses libass unless `customizeAss` is on (desktop ASS customization). The fork's extra `create` parameters (preferred audio/subtitle languages, subtitles-off at startup) and its PiP, task-switcher and `refreshLayout` JNI are untouched. The Windows native delta (codec field, ASS override handling, end-file error event) does not touch the cross-DPI WebView2, presentation acknowledgement or sizing code.
- **`PlayerEngine.desktop.kt`.** `DesktopAutoSyncMpvPlatform` is now an object, and the auto-sync message moved into the controls state as `subtitleSyncState`.
- **`AppFeaturePolicy.desktop.kt`.** `usenetEnabled = false`. Trailers are `IN_APP` on Windows too, and `heroTrailerPlaybackSupported = true`.
- **`build.gradle.kts`.** sherpa-onnx download task (Android classpath only), `re2j`, `mockk` in tests, a Compose launcher heap of `-Xms256m` with new G1 free ratios, and the Linux jpackage icon resources.

## Behavior decisions

- **Implemented in this sync:**
  - The kids catalog filter now also applies to caller-built Home definitions (see `HomeRepository.kt` above).
  - The native player panels test fixture (`NativePlayerPanels.test.js`) runs the production `window.playerControls` handler with stubbed dependencies. It now stubs `pendingCustomSubtitleStyling`/`clearPendingCustomSubtitleStyling`, which upstream's ASS toggle reset added.
- **Implemented through shared runtime** (Kotlin and the native overlay, no bridge or React change):
  - The **Customize ASS/SSA styling** toggle and its separate ASS style in the native subtitle panel.
  - The auto-sync status line under the subtitle list.
  - Subtitle format badges from the mpv codec.
  - Larger maximum subtitle size (mpv font size up to 120).
  - mpv end-file errors move on to the next source.
  - Linux screensaver inhibit through D-Bus during playback (`PlayerPlatformEffects`, which the rewrite's native player uses).
  - Discord rejected-activity handling.
  - Usenet result arrangement hooks (inactive on desktop).
  - **Windows hover trailers.** `AppearanceBridge` reports `trailerPlaybackMode = in_app` on Windows now, so React's poster hover preview plays trailers there when the setting is on. It uses the same `<video>` path that already plays the details-page trailer on Windows.
- **Already covered:** the Home banner trailer (`homeHeroTrailerEnabled`). The React Home has the fork's own hero trailer and setting (`desktopHeroTrailerAutoplay`). Upstream's flag drives only the Compose Home.
- **Reference (Compose only):** drag-scroll parity, scroll stutter, the poster hover-scale rework, HTTP/2 Coil fetching and decode caps (React loads images in WebView2), home layout display-name spacing, the Compose pause overlay on desktop, wide-card long-press preview, animated collection card disposal, the profile switch launch screen, `HighQualitySkiaImageDecoder`, and the Linux jpackage DEB/RPM icon (the fork packages with Tauri).
- **Mobile-only:**
  - **Usenet.** `AppFeaturePolicy.usenetEnabled = false` on desktop, and `UsenetPlatform.desktop.kt` is a stub.
  - **Audio-based subtitle sync.** The sherpa-onnx speech runtime is Android only.
  - **Night mode.** ExoPlayer only, `supportsNightMode` is false for mpv.
  - **P2P memory-only cache.** Only the Android engine has memory storage. On desktop, `MEMORY_ONLY` would act like `NONE`, so React's cache-size list does not offer it. (Compose lists every enum entry on every platform.)
- **Deferred:** none new. The 0.1.39 deferrals (JDK 25 private runtime, bridge heap flags) still stand. Upstream raised the Compose launcher's `-Xms` to 256m, which does not reach the bridge either.
- **Locales:** regenerated (31 locales, none added). en, el, fr, hu, pl, pt, pt-BR and vi changed. This includes strings the fork added since the last regeneration, such as `player_error_source_error_clip` and the download-filter release-type copy.

## Validation

- Desktop Kotlin compile: passed after the codec fix above.
- Supabase RPC contract tests and scanner: passed (42 client RPCs, 50 migration functions). The batch adds no client RPC.
- Method sync, contract, locale and UI inventory generators plus `--check`: passed. No new bridge methods. Only line endings changed on `schema.json`, `main.rs` and `contract.ts`. The inventory records the new and changed Compose sources. Regenerating it acknowledges the review above, not parity.
- Windows desktop suite (`stageBridgeRuntime` + `desktopTest`): the first run had 2,502 tests, 13 skipped and 1 failure. The failure was `ServerSyncTest.localChangesAreQueuedWithTheirTokens`, with an `AccessDeniedException` on a storage file while Vitest ran alongside. Upstream did not touch the test, and it passed alone (8/8). A full rerun (`--rerun-tasks`, nothing running alongside) passed: 2,502 tests, 13 skipped, 0 failures, including the real JNI/mpv/WebView2 `WindowsPlayerPresentationTest` (2/2).
- Frontend: the full Vitest run (116 files, 733 tests) found the `NativePlayerPanels` fixture failure above. That file passes after the stub (7/7). The other 115 files passed in the full run, and the full suite was not rerun after the one-line fixture change. `contract:check` and the production build passed. The lockfile is unchanged.
- Rust: `cargo fmt --check`, 12 tests and the embedded shell build (`cargo build --locked --features custom-protocol`) passed. No Rust changed in this batch.
- Launcher/release tests: 10 passed, 1 explicit host skip.

Not run: Android host tests, CI (Supabase database tests and the all-platform build-only matrix) until the branch is pushed, live playback with the ASS toggle or auto-sync status, a Windows hover trailer, Linux screensaver inhibit, macOS/Linux playback, installed upgrade and visual acceptance. No release was published and no version was bumped.
