# Fork changes vs. upstream

A detailed reference of everything this fork (`MichaelCommitsAt3AM/NuvioDesktopButBetter`) changes
compared to upstream [`NuvioMedia/NuvioDesktop`](https://github.com/NuvioMedia/NuvioDesktop).
It's meant for maintainers. The user-facing summary belongs in `README.md`.

### Buffering diagnostics in nuvio-player.log — 2026-12-12

Added to investigate streams that stall mid-playback or take a long time to start. Everything goes to the local `nuvio-player.log`; only the stream host is logged, never the full URL.

- **`PlaybackStallDiagnostics.kt`** (desktopMain), driven from `NativePlayerController.snapshot()` and `attachSource`. It reads mpv properties through the existing `stringProperty` JNI call, so no native rebuild is needed. It writes `player_source` (scheme, host, loopback, extension) when a stream attaches, and `player_net` every 10 s while playing. That line has the position, `demuxer-cache-duration`, `cache-speed`, the `demuxer-cache-state` node (`fw-bytes`, `raw-input-rate`, `eof`, `underrun`, `idle`), `stream-pos`/`file-size`, bitrates and dropped frames. After the first frame, a cache wait writes `player_stall_begin`, then `player_stall_progress` every 2 s and `player_stall_end` with the wait time. Position jumps over 3 s write `player_seek`.
- **mpv messages** at info level and above are also written as `mpv_log` lines (`mpvPersistedLogLine`, URL-sanitized like `mpvDiagnosticLogLine`). That includes ffmpeg HTTP reconnects and TLS errors, which used to reach only the console logger.
- **Known gap:** a wait that starts while mpv is still seeking, such as a hung byte-range request after skipping outside the buffer, is not counted as a stall. `player_net` still records it (`streamPos=-`, `fw-bytes` 0).
- **First findings (TorBox through torrentio, Comet, MediaFusion and StremThru):** the stalls and slow starts were the debrid side going silent, not the player. Normal starts resolved the addon redirect in 1.8–4.9 s. Slow ones missed the 5 s warm-up budget, and mpv then re-requested the addon URL from scratch: 13–62 s to the first frame. A skip outside the buffer hung for 60 s until ffmpeg timed out, and the reconnect hung too.

### Faster Home hero after a profile switch, Add Profile opens the picker, Kotlin-style sync tolerance — 2026-12-11

- **Home hero.** `HomeRepository.refresh` used to keep the hero empty until every hero-source catalog had finished its full fetch. On desktop that means all of `DESKTOP_HOME_CATALOG_PREVIEW_MAX_PAGES`, so the banner showed a skeleton long after the rows had painted (about 20 s on the Kids profile, against 3 s for the first row). A hero source now also counts as resolved once its first page has items. `publishCurrentState(keepPublishedHero = true)` keeps the chosen hero items for the rest of that request (tracked by `publishedHeroRequestKey`), so later pages don't reshuffle the banner. Settings changes still recompute it through `applyCurrentSettings`. Hero titles are now drawn from the first pages already loaded, not from every page. This is a change to the shared runtime, so the Compose app behaves the same way.
- **Add Profile.** The Add Profile tile in the React top-bar profile popup now opens the profile picker (`/profiles/choose`), where Manage Profiles adds a profile, as the Kotlin build does. It used to go straight to `/profiles/new`.
- **Subtitle sync tolerance.** The React setting is no longer a native dropdown. Like Compose's `SettingsNavigationRow`, it is an "Auto Sync Tolerance: 300 ms" row, and each click steps to the next value: Off, 100, 200, 300, 400, 500 ms, then back to Off.
- **Settings pop-ups match Compose `DialogSurface`/`DialogOption`/`DialogButtons`.** `choiceDialog.css`, loaded by `SettingsLayout`, applies Kotlin's values at the settings screen's 1.08 scale to every settings dialog: 460dp width, 20dp padding, 28dp corners, 12dp gaps and equal-width 48dp buttons. Choice lists are rounded 6% tiles 8dp apart; the selected one has an accent tint, semibold text and a check mark, replacing the radio circles and "Selected" labels. This covers the playback choice dialogs, the app language, navigation, badge, Continue Watching On Select and Sort Order dialogs, and the profile editor pickers. Automatic Skipping and the tracking pickers use the same tile colors. Stream wait timeout is now a stepped slider (Instant…Unlimited), as in Kotlin, using a new `format` prop on `SteppedSlider`.
- **Settings and Collections cards.** Settings cards and the reorder lists use Kotlin's 24dp corners (25.92px), a hairline border and the elevated surface (`--settings-surface`, #1A1A1A on the default theme) instead of the lighter card color. Collection cards use the same surface.
- **Reorder lists keep dragging.** `usePointerSettingsReorder` follows the pointer with window listeners and no longer cancels on `lostpointercapture`. Chromium drops capture when React re-inserts the dragged row, which ended a drag after one swap. Handles that use the pointer reorder are no longer `draggable`, because a native HTML drag fired `pointercancel`. This affects the Details page Sections and Home Layout lists.
- **Licenses & Attribution** rows use Kotlin's spacing, 46dp logos, an accent single-line link and a 0.5dp divider.
- **Posters** only stay enlarged for keyboard focus (`:focus-visible`) or gamepad focus. They used to stay enlarged after the card-options pop-up returned focus to them.
- **Fusion badge URLs** is a Badges row that opens Kotlin's `BadgeUrlManagerDialog`, as in `StreamsSettingsPage.kt`. It replaces the separate "Custom badge rules" card. The dialog has the URL field, the "n/3 imported" count with Import, and import rows with an active choice, Preview and delete.
- **Collection editor** uses the Collections page scaffold: a 1.08 zoom, a sticky header that covers the top gap, and Kotlin values for the inputs, cards, filter chips, the "Folders" label, the folder cards and the bottom save bar. A legacy `.editor-folder-row` rule in `parity.css` centered the folder cards' contents; it is now overridden.
- **Collections header** extends through the scroller's top padding, so scrolled cards no longer show above it.

### Resuming no longer shows "No streams found" when two searches overlap — 2026-12-06

Resuming an episode sometimes showed "No streams found", while Play Manually listed streams for the same episode. The logs showed two forced searches for the same title 1–5 ms apart: the stream page's load effect depended on the episode's season/episode, which are undefined until the details arrive, and React StrictMode doubles effects in dev builds.

- **Race** (`StreamSearchSessions.acquire`): `Mutex.withLock` does not check for cancellation when the lock is free. The first request, already cancelled by the second, could still take the lock, drop the second request's session as a forced refresh and start its own. The second request's viewer then saw its session marked complete with no results, reported success in about 2 ms with zero streams, and the page showed "No streams found". A cancelled caller now stops inside the lock (`ensureActive`) before changing anything.
- **Follow the replacement** (`StreamSearchSessions.search`): a viewer whose session is replaced before it reports any result now joins the replacing session instead of ending empty.
- **One request** (`desktop-ui` `StreamsPage.tsx`): the load effect uses the route's `seasonNumber`/`episodeNumber` until the details arrive, so resuming an episode sends one search, not two.
- Tests: `StreamSearchSessionsRaceTest` (desktopTest) covers the cancelled caller and the replaced session.

### Error videos from dead links play the next stream — 2026-12-06

Some debrid services answer a link that no longer works with a short "Something went wrong" video (StremThru's is about 30 s) instead of an HTTP error. The player opens it successfully, so neither the error fallback nor the startup timeout ever fired, and the clip just played.

- **Detection** (`looksLikeErrorClip` in `PlayerScreenRuntimeSourceFallback.kt`): the first duration the player reports is under the real-content length already used for watch progress (`isShortPlaceholderDuration`, 121 s), on a remote `http(s)` source. Sources advertising less than 100 MB (`behaviorHints.videoSize`), YouTube sources, loopback hosts (torrent streaming, local servers) and `file:` sources are left alone, as is an unknown (zero) duration. Each source is checked once (`errorClipCheckedSourceUrl`), from `onSnapshot` right after `updatePlaybackSnapshot`.
- **Fallback** (`tryFallbackAfterErrorClip`): the clip is paused and the next source auto source selection would pick is played, through the same loop as the failure fallback (now shared as `startSourceFallback`). Unlike that fallback it applies even when *fall back on failure* is off and when the user picked the source: an error clip is never what the user wanted. It counts toward `stream_auto_play_fallback_max_sources`; with auto-play mode `MANUAL` the next source is searched as `FIRST_STREAM`. The title's resume position is kept rather than the clip's position. Later sources count as auto-selected, so one that fails to start falls back as usual when that setting is on.
- When no further source is allowed or found, playback stops and a new message is shown (`player_error_source_error_clip`, English only), and the reuse-last-link entry is removed.
- Logged with the add-on name, clip length, the URL's host only (`sourceHostForLog`) and the advertised size, so caught clips can be checked without exposing tokens.
- Covered by `PlayerErrorClipFallbackTest` (desktopTest): detection rules, host-only logging, a picked source with fallback off, a real-length source, and waiting for a known duration.

### Faster stream start-up: warm the stream before mpv opens it — 2026-12-06

Measured first (scripts and data under `scripts/bench/` and `docs/benchmarks/torbox-resolve/`, the latter Git-ignored). Real plays took 7.3–13.5 s (mean 9.0 s) from the stream search to the first frame. Only about 1–2 s of that is the addon/debrid resolve. The rest is mpv opening a remote Matroska file with several sequential HTTP requests: the header, then a seek to the end for the index, back, then to the resume position. TorBox's storage (`*.tb-cdn.io`) answers a part of a file it hasn't served recently in about 1.2 s and a recently served part in about 0.5 s, and parallel requests work. The network round trip is about 65 ms, so the latency is server-side.

- **Warm-up** (`StreamStartupWarmup.kt`, desktopMain): started from `NativePlayback.start`'s resolve step (`desktop-bridge`) once the playable direct URL is known. It runs while the player window is prepared. It follows redirects with one-byte `Range` requests (at most 8 hops, 5 s budget), then, for resumes only, fetches in parallel the first 4 MB, the last 4 MB and an 8 MB window around the estimated resume offset (watch-progress fraction × size). Plays from the start only resolve: there the fetches compete with mpv's own reads of the head. The prototype measured no gain from the start, and the first app test was slower (11.0 s). Each fetch reads at most its range length, even from a server that ignores `Range`, and the data is discarded.
- **Player source** (`NativePlayerController.createPlayer`): the create worker (off the EDT) asks `StreamStartupWarmup.sourceForPlayer` for the URL to open. That returns the final URL if it was resolved within the budget, else the original. It is single use and expires after 2 minutes. Only the URL mpv opens changes: `PlayerScreen`, subtitles, link reuse and progress keep the addon URL.
- **Skipped**: streams with request headers, non-HTTP(S) sources, loopback hosts (local servers, torrent proxy), and torrents. If playback start fails, the warm-up is cancelled.
- **Windows mpv** (`player_bridge.cpp`): `multiple_requests=1` added to `stream-lavf-o`, so the start-up requests reuse one connection.
- **Prototype result** (app libmpv and options, AIOStreams Stable, titles not played before): resume at 30% went from a mean of 13.7 s to 9.8 s, median 9.2 s. Plays from the start went from 7.5 s to 6.8 s, within noise. Starting mpv on the addon URL while warming in parallel was worse (11.0 s), so mpv waits for the final URL.
- **In the app** (dev preview, AIOStreams Stable; time from the stream search to the first frame):
  - Resumes with the warm-up: 4.1 s, 6.4 s and 8.6 s, mean 6.3 s. Before the change: 7.3–13.5 s, mean 9.3 s over 5 plays. The 4.1 s play was a title played earlier the same day.
  - Plays from the start, resolve only: 2.7–11.7 s, mean 8.3 s over 4 plays. These are dominated by the addon resolve (1.4–3.3 s) and how each file opens. There is no reliable before figure for plays from the start.
  - The final URL was used on every play; there was no fallback.
- Covered by `StreamStartupWarmupTest`: redirects, warm ranges, single use, budget fallback, header/loopback/non-HTTP skip, range-ignoring server, plays from the start fetching nothing, cancel and range maths.

### Working OpenSubtitles Pro default and simpler subtitle rows, ported from mobile — 2026-12-05

Ported from NuvioMobileButBetter `906373737` ("Default profiles to a configured OpenSubtitles Pro") and `262877b05` ("Show only language and source in subtitle rows").

- **OpenSubtitles Pro default** (`ManagedProfileAddons.kt`): the add-on declares `configurationRequired`, and its bare manifest URL answers every subtitle request with HTTP 500, so profiles given the managed default got no add-on subtitles. `RECOMMENDED_SUBTITLES_URL` now carries an English configuration (base64 of `{"langs":["english"],"source":"all","aiTranslated":false,"autoAdjustment":false}`). The bare Pro URL is treated as legacy alongside OpenSubtitles v3: replaced in place (position and enabled state kept), or dropped when a configured Pro row already exists. A Pro URL the user configured themselves (other languages) is kept and counts as the profile's subtitles add-on. `isManagedSubtitlesUrl` replaces the exact-URL checks in `AddonRepository.seedDefaultAddonsIfEmpty` and `ProfilesBridge`'s `recommended` flag (which hides the row from the profile editor's copy list). Covered by `ManagedProfileAddonsTest`.
- **Subtitle rows** (`PlayerScreenRuntimeUi.buildPlayerControlSubtitleSelection`, which feeds the native player panel, and the legacy Compose `SubtitleModal`): each row shows only its source chip and the language. Release names, add-on ids and built-in track labels such as `application/x-media3-cues` are no longer shown; built-in tracks fall back to their label only when the language is unknown. Rows that would read identically (same source and language) are numbered in list order by `subtitleOptionOrdinals` ("English 1", "English 2"); forced built-in tracks still show Forced. Covered by `SubtitleSelectionModelTest`.
- **Format chip** (added 2026-12-06): a small chip beside the language shows the subtitle format when known (PGS, ASS, VobSub, DVB). Built-in tracks on desktop had no format: `NativePlayerController.getSubtitleTracks` now reads each subtitle track's mpv `codec` (`track-list/N/codec`, matched by track id, so the native libraries are unchanged) into `SubtitleTrack.formatBadge`, and add-on subtitles keep their `.ass`/`.ssa` detection. `PlayerControlSubtitleOptionItem.formatLabel` carries it to `player-ui/controls.js`. Desktop does not render ASS natively, so the badge does not switch subtitle styles.
- **Not ported**: mobile's `d0786ad6e` ("Stop auto aspect sampling after a minute of no bars") changes `PlayerBarDetection`, the Android player's letterbox detector; the desktop player has no automatic aspect-ratio detection.

### Download filter release-type card, ported from mobile — 2026-12-04

Ported from NuvioMobileButBetter `fc6359c7e` ("Redesign the download filter's data use card"). Desktop's copies of the shared Kotlin files matched mobile's parent commit, so they were applied as is; the mobile-only download quality sheet change has a React equivalent instead.

- **Levels** (`DataUsePreset.kt`, `BitrateQualityCards.kt`): renamed Data Saver / Balanced / High Quality / Custom, and High raised from ×1.4 to ×2 of the defaults, on both the Download filter and Data Saver. Limits saved at the old ×1.4 High load as the new High (`isLegacyHigh`, in both repositories' `parse`). Covered by `DataUsePresetHighTest`.
- **Release types** (`ReleaseTypeBands.kt`, `ReleaseTypeScale.kt`, `DownloadBitrateItems.kt`): the Download filter's scale became a bar of compact / streaming / Blu-ray encode / remux bands with a solid H.264 marker, a hollow HEVC / AV1 marker and a sentence of what is kept and skipped, previewed for 1080p or 4K (display only; the 4K preview describes the HEVC limit while the allowance is on). Level tiles gained taglines. Covered by `ReleaseTypeBandsTest`.
- **Netflix**: the scale's "Netflix HD" mark is now "HD", and the bitrate description no longer names Netflix.
- **Bridge**: extra filter snapshot fields `previewLevelKbps`, `releaseBandsKbps` and `hevcBitrateFactor`, through the new public `DownloadFilterDesktopAccess`.
- **React**: `BitrateControls.tsx` (renamed levels, taglines, `ReleaseTypeScale`, `releaseTypeSummary`, compact `ResolutionSegments`), `DownloadFilters.tsx` (the preview toggle and summary), and `QualityDownloadButton.tsx`, whose sheet now names the selected level ("Balanced selected", or "No bitrate limit") and has a gear that opens the Download filter (Back returns to the page it came from).

### Library Watched tab, ported from mobile — 2026-11-29

Ported from NuvioMobileButBetter `4c0fe4fe7` ("Add a Watched tab to the library"). Desktop's copies of the shared files matched mobile's parent commit (line endings aside, plus small unrelated differences in `CatalogRepository`, `CatalogScreen` and `AppShellComponents` imports, resolved by hand), so the shared logic was applied as is:

- **Shared Kotlin** (`LibraryWatched.kt`, `features/catalog/WatchedCatalogState.kt`): `buildLibraryWatchedRows` builds the tab from the full watch history (`WatchedRepository` items, completed `WatchProgressRepository` entries, saved items for artwork), saved to the library or not: one card per movie and per series, split into Movies and Series rows. `LibraryWatchedSortOption` (Recently Watched, Oldest Watched, Title A–Z, ignoring a leading The/A/An) is remembered with the other library display settings (`watched_sort_option` in `LibraryDisplaySettings`). `CatalogTarget.Watched` and `CatalogRepository.observeWatched` list a whole row for the full-screen catalog, fetching the meta of titles whose history entry has no poster (four at a time). Covered by `LibraryWatchedTest` and `WatchedCatalogStateTest`.
- **Differences from mobile**: desktop has no `KidsProfileRepository` or `visibleUiState` in the shared code, so the kids checks were dropped and the plain `uiState` flows are used. The bridge's `KidsBridge` still filters every watched snapshot and catalog reply, as it does for every other topic.
- **Artwork for poster-less titles**: many history entries (often synced from another device) have no poster. They are looked up with the new `MetaDetailsRepository.fetchCardArtwork` (the add-on's meta only, no TMDB/MDBList enrichment, not cached as the details meta), only for cards on screen: React's `Poster` reports poster-less cards as they come into view (`onVisible`), `watchedArtwork.ts` batches them into one `watched.artwork` request, and `WatchedBridge` fetches those (8 at a time, a failed lookup retried after a minute) and saves what it finds in `nuvio_watched_artwork`, so later launches show them at once. The full-screen list uses the same path (`CatalogRepository.watchedArtworkLookups` is off on desktop). Covered by `watchedArtwork.test.ts` and `LibraryWatched.test.tsx`.
- **Legacy Compose app**: also gets the tab (`LibraryWatchedContent.kt`, `LibraryScreen`, `MainAppContent`, `CatalogScreen` ticks every card of a watched list), unchanged from mobile.
- **Bridge**: new `WatchedBridge` (`watched.snapshot`, `watched.setSort`, topic `watched`, in the initial snapshot) sends each row's first 18 titles plus its total and `hasMore`; `watched.loadMore` adds 18 more to a row, which React requests as the row scrolls within a screen of its end (`HorizontalRail`'s `onNearEnd`), until every title is shown, and re-emits when the history, progress, saved items, display settings or fetched artwork change. `catalog.open` accepts source `watched` with key `watched:movie` / `watched:series` and the UI's localized title/subtitle (`CatalogBridge.openWatched`).
- **React** (`LibraryPage.tsx`, `Shelf.tsx`, `Poster.tsx`, `CatalogPage.tsx`, `libraryLabels.ts`): Saved · Watched · Cloud tabs; the Watched tab shows the sort chip and the Movies and Series rows with the row arrow, every poster ticked (`Poster`'s new `watched` prop, `Shelf`'s `allWatched`); the arrow opens the full list in the catalog page, also all ticked. The layout toggle stays a Saved-only control, as in Kotlin. New strings are generated into the locale tables from `strings.xml`. Covered by `LibraryWatched.test.tsx`.

### Torrentio streams in Data Saver, stuck auto-play and slow add-ons — 2026-11-27

- **Torrentio sizes** (`StreamQualityClassifier.sizeOf` in `DownloadFilterModels.kt`, shared with mobile): Torrentio sends no structured size (`behaviorHints.videoSize`); it prints it in the title ("👤 4 💾 24.3 GB ⚙️ EXT"). Every Torrentio stream therefore counted as size-less, so Data Saver's list (and the download filter) hid all of them, since "Include files with no size" is off by default. `sizeOf` now falls back to the size in the stream's text (the 💾 value first, then the first plain "N GB/MB"). Covered by `StreamTextSizeTest`. Mobile has the same gap.
- **Stuck "Finding streams…"** (`DesktopBridgeRuntime.streamsJson`): in Data Saver mode the bridge registered only the streams its list shows, but auto-play picks from every add-on. When the pick was hidden, React got no stream id while the overlay stayed visible, forever. The pick and its fallbacks are now registered too (not listed), via `streamRecordId`.
- **Slow add-ons** (`StreamsRepository`): once any add-on has returned a playable stream while another is still loading, auto-play waits `AUTO_PLAY_STRAGGLER_GRACE_MS` (10 s) and then continues with the best stream available, whatever the auto-play timeout (including unlimited, which otherwise waited 60 s, and pending debrid candidates, which otherwise waited for every add-on).
- **Isolated desktop tests** (`composeApp/build.gradle.kts`): `desktopTest` now points `APPDATA`, `LOCALAPPDATA`, `XDG_CONFIG_HOME` and `XDG_CACHE_HOME` at a fresh `build/desktop-test-home`. Tests had been reading and writing the developer's real Nuvio settings, and Data Saver being on there broke `StreamAutoPlaySelectorTest`.

### Data Saver and the reworked Download filter, ported from mobile — 2026-11-27

Ported from NuvioMobileButBetter `03331c200` ("Add Data Saver, simpler download limits and Dolby Vision fallbacks"). Desktop's copies of the shared files matched mobile's parent commit exactly (line endings aside), so the shared logic was applied as is:

- **Download filter** (`DownloadFilterModels.kt`, `DownloadFilterSettingsRepository.kt`, `DataUsePreset.kt`): Low / Balanced / High / Custom data use levels (×0.67 / ×1 / ×1.4 of the defaults), a limit per resolution (4K, 1080p, 720p) under Custom, size cap 3–20 GB (default 15 GB), and a saved 480p maximum moves to 720p. The filter now only governs the Download button's quality options. The repository became `FilterConfigStore`, shared with Data Saver.
- **Data Saver** (`features/datasaver/`): its own switch and per-resolution target bitrates (`DataSaverPlaybackRepository`), and its own streams-list rules (`DataSaverSettingsRepository`, which copies the old shared rules on first load). While on, auto-pick ranks by closeness to each resolution's target (`DataSaverStreamRanking`, via `StreamAutoPlaySelector`, with the runtime from `StreamsRepository`), the streams list opens in Data Saver mode using `listFilter`, and trailers don't autoplay. New desktop storage actual `DataSaverSettingsStorage.desktop.kt` (`nuvio_data_saver_settings`, profile-scoped), Android/iOS actuals copied from mobile.
- **Dolby Vision**: not ported in behaviour. `StreamDolbyVision.kt` is kept so `StreamAutoPlaySelector` matches mobile, but the desktop actual reports Dolby Vision as decodable (mpv renders it), so nothing is reordered or probed. Mobile's download preparation/DV alternatives and the player DV fallback were left out.
- **Not ported**: mobile-only Compose screens (details hero trailer, player, Compose streams/settings/downloads navigation and `StreamDestination`). The legacy Compose streams screen does use the new Data Saver rules; its settings navigation does not show a Data Saver page.
- **Bridge**: new `DataSaverBridge` (`dataSaver.*`, topic `dataSaver`, in the initial snapshot), `downloads.filter.setDataUse` / `setTierBitrateKbps`, and extra filter snapshot fields (`dataUse`, `tierLimitsKbps`, `levelKbps`, `choicesKbps`). The bridge's Data Saver streams list uses `DataSaverDesktopAccess.streamListRules()` (a public desktop wrapper, since the bridge module cannot see the shared module's internals). Covered by `DataSaverBridgeTest`.
- **React**: rebuilt `DownloadFilters.tsx` and a new `DataSaverPage.tsx` (`/settings/data-saver`, linked from Settings, Playback and the streams Data Saver menu), sharing `BitrateControls.tsx` and `FilterSettingsShared.tsx`. `useDataSaverEnabled` turns off the details hero trailer and hover-preview trailers while Data Saver is on.

### Player font picker, Library sort, settings back buttons and profile avatar fixes — 2026-11-27

- **Font picker** (`player-ui/controls.html`, `controls.css`, `controls.js`): upstream's native-overlay Font popup used the overlay's track-panel look (centred labels, solid accent selection, centred compact buttons, hint text outside the padding). It now copies the Compose `SubtitleFontPicker` dialog built on `core/ui/Dialog.kt`: 460px max width, 28px radius, 20px padding, gradient edge, 12px-radius rows tinted 6% (accent 15% when selected, SemiBold label, accent check), the import hint inside the padded column in muted 12px, two equal 48px secondary buttons, and a 48px trash icon button for imported fonts. All rules are scoped to `.font-picker-panel`. Expect a conflict here if upstream restyles this popup.
- **Library sort** (`LibraryPage.tsx`, `Shelf.tsx`, `HorizontalRail.tsx`): changing the sort kept each horizontal row at its old scroll position. Shelves now take a `scrollResetKey` (the sort), and `HorizontalRail` scrolls back to the first item when it changes. Covered by `HorizontalRail.test.tsx`.
- **Settings back buttons** (`IntegrationSettings.tsx`, `MediaServersSettings.tsx`): the Integrations page and the Media servers list were the only settings pages without the top-left back arrow. Integrations now links to `/settings` (like the other General pages), and the Media servers list links to `/settings/integrations`; an opened server keeps its existing arrow back to the list.
- **Profile switch avatar flash** (`bridge.ts`): choosing a profile cleared every feature snapshot, including `profiles` (the avatar URLs), while the chooser was still on screen, so the chosen card briefly showed its initial letter. `changeProfileEpoch` now takes `keepFeatures`; `selectProfile` keeps `profiles` through the switch (as does the epoch reset in `reconcile` while a profile transition is active) and refreshes it once the new session lands. Covered in `bridge.test.tsx`.
- **Round avatar picker** (`profileEditorParity.css`): the editor's avatar tiles inherited the older `.avatar-choice` `min-height` (100px × UI scale) from `features.css`, which stretched the narrow grid tiles into ovals. The parity rule now resets `min-height`/`height`, so `aspect-ratio: 1` keeps them circular.

### Upstream 0.1.42-alpha integration — 2026-12-11

The sync branch `codex/sync-upstream-0.1.42-alpha` merges upstream 0.1.42-alpha. The desktop pieces are:
- ClearKey DRM streams play in the native player (never handed to an external player).
- "Are you still watching?" after a configurable number of auto-played episodes, and a dismiss button on the next-episode card.
- Clearer mpv error messages, and a retry with another User-Agent when a host refuses the first one.
- Desktop audio-based subtitle sync (sherpa-onnx JVM runtime), and the P2P memory-only cache on desktop.
- Start-up crash fixes: off-screen or minimized window geometry is ignored, native player state is read off the UI thread.
- Linux: MPRIS media controls, dbus-java screensaver inhibit, a fading loading screen.
- A Controller & Keyboard Sounds setting, Follow addons order on the Home layout, download resume range validation.

Rewrite adaptation: Still Watching settings under Next episode, the Follow addons order toggle (catalog rows locked while on), and the sounds toggle under Advanced, which React's own sound player honours. The private Java runtime adds `jdk.net` and `jdk.security.auth` for dbus-java.

Fork behavior kept through the merge:
- The native player keeps its startup audio/subtitle language arguments beside upstream's `lavfOptions` on every JNI layer, its attach diagnostics and heartbeat.
- Window geometry keeps the fork's debounced writer and 400×300 plausibility floor, adding upstream's off-screen check.
- The native episode panel keeps the fork's deferred alignment, now with upstream's direct container scrolling.
- Desktop defaults stay: AMOLED on, libass off. Add-on moves keep the fork's per-profile allowlist instead of upstream's secondary-profile guard.
- Addon subtitle rows keep the fork's numbered language titles.

See [the batch report](UPSTREAM_SYNC_2026-12-11.md).

### Upstream 0.1.41-alpha integration — 2026-12-06

The sync branch `codex/sync-upstream-0.1.41-alpha` merges upstream 0.1.41-alpha, which includes 0.1.40-alpha. The desktop pieces are:
- Customize ASS/SSA styling and an auto-sync status line in the native subtitle panel.
- Subtitle format badges from the mpv codec, and larger maximum subtitle size.
- mpv end-file errors move on to the next source.
- Linux screensaver inhibit, and the Discord rejected-activity fix.
- In-app trailers on Windows, so React's poster hover trailers play there.
- The Compose drag-scroll, scroll-stutter and HTTP/2 poster-loading work.

Usenet, audio-based subtitle sync, night mode and the P2P memory-only cache arrive with the mobile merge but stay mobile-only on desktop.

Fork behavior kept through the merge:
- Home keeps the kids filter and section cache, and caller-built definitions are kids-filtered too.
- Shelves keep the hover page controls and adopt upstream's new drag scroll. Detail, library and search scrollers keep the fork's fling and add drag scroll.
- The image loader keeps the fork's bounded pools, app-owned disk cache and `NuvioSkiaImageDecoder`, adding upstream's OkHttp HTTP/2 fetcher, `crossfade(false)` and decode-size caps. Upstream's `HighQualitySkiaImageDecoder` is not registered.
- The fork's explicit subtitle-off state and `formatLabel` chip win over upstream's equivalent badge. The overlay shows one chip.
- The native player panel keeps the fork's "just opened" render semantics.

Fork code replaced: the per-track mpv codec lookup in `NativePlayerController` (upstream's track JSON now carries `codec`).

See [the batch report](UPSTREAM_SYNC_2026-12-06.md).

### Upstream 0.1.39-alpha integration — 2026-11-27

The sync branch `codex/sync-upstream-0.1.39-alpha` merges upstream 0.1.39-alpha. The new pieces are subtitle shadow blur, RTX HDR for SDR sources only, mouse-wheel volume in the player, foreground-only controller input, once-per-second download progress, a registered-session guard on addon pushes, Traditional Chinese and the desktop source-fallback unlock.

Home loading keeps the fork's pipeline (TTL cache, progressive previews, sliding window) instead of upstream's equivalent row-continuation rework. From upstream it takes the sorted request key and addon renames on publish; `DesktopHomeRows.kt` is reference only. The release workflow keeps the fork's Tauri matrix, and upstream's JDK 25 packaging is deferred for the private runtime.

Bridge and React changes:
- The playback snapshot no longer locks source fallback behind the Android-only engine switch.
- `generate-locales.mjs` maps `values-b+zh+Hant` to `zh-Hant` (the code `AppLanguage` saves) and treats `iw` as RTL.

See [the batch report](UPSTREAM_SYNC_2026-11-27.md).

### Gamepad navigation in the React shell and the player — 2026-11-26

Upstream 0.1.38's controller support is built on Compose focus, so the rewrite had no gamepad input. The React shell now reads controllers with the browser Gamepad API (`desktop-ui/src/gamepad/`), tuned like upstream's `DesktopControllerInput`: Xbox layout (W3C standard mapping), D-pad and left stick with 320 ms first repeat then 105 ms, stick hysteresis 0.50/0.32, triggers as buttons past 0.55, right stick scrolling past 0.28. Polling runs only while a pad is connected and the window is focused and visible.

- **Spatial focus** (`spatialNavigation.ts`): from the focused element the D-pad picks the nearest focusable element in that direction, preferring the same row or column. It stays inside the topmost open dialog or menu. The first press only wakes controller mode and selects the top-left item, as in Kotlin. Widgets that handle arrows themselves (hero carousel, sliders, menus) get a synthetic arrow key first and keep it if they call `preventDefault`.
- **Buttons** (`GamepadNavigation.tsx`, mounted in `AppContent` so it also works on the profile and sign-in screens): A clicks (opens a `<select>` picker, focuses text fields), B closes the dialog or menu, exits a text field, otherwise sends Escape and then goes back (on a main tab it moves to the navigation). X opens the focused item's context menu, Y focuses the visible search field or opens Search with its field focused (`GAMEPAD_SEARCH_EVENT`). LB/RB switch the nearest `[role=tablist]` / `[data-gamepad-tabs]` group (season chips carry it), else the main tabs (`MAIN_TAB_EVENT`, handled by `AppNavigation`). LT/RT scroll a page, Menu/View jump between navigation and content.
- **Feedback:** `html[data-input="gamepad"]` hides the pointer and draws an accent focus ring; real mouse, wheel, touch or key input leaves the mode (180 ms guard, Kotlin `notifyMouseOrKeyboardInput`). The Kotlin hint toolbar is reproduced bottom right (`ControllerHintToolbar.tsx`: per-route labels plus dialog, navigation and text-field variants). With a PlayStation pad (Sony vendor `054c` or a DualShock/DualSense name in `Gamepad.id`, `padLayout`) the hint bar draws ○ □ △ in their PlayStation colours, L1/R1 and Options instead of B/X/Y, LB/RB and Menu; the labels follow whichever pad was used last. Upstream's Kotlin toolbar always shows Xbox letters. Upstream's navigate/select/back sounds are copied to `desktop-ui/public/sounds/controller/` and play at about -15 dB.
- **Player:** the native player overlay gets `player-ui/gamepad.js` (registered in `NativePlayerBridge`, loaded after `controls.js`). It translates buttons into the overlay's existing shortcuts: D-pad arrows, A play/pause or picks the focused row, B Escape, LB/RB seek, X audio, Y subtitles, Menu episodes, View sources. The legacy Compose app already polls the controller natively, so the overlay stays off when the new `nativeControllerInput` field (`DesktopControllerInput.isPolling`) is true. The React handler ignores `/playback`.

Follow-up after first use: a "Controller detected" toast appears when a pad connects. Cards get the ring on their artwork (`.poster-frame`), so it follows the rounded card instead of boxing the title too; option-sheet rows get an inset highlight because their rounded list clips outlines. Row titles, row-end arrows and the card ⋯ button are skipped (`GAMEPAD_SKIP`). Moving from content only reaches the top bar or sidebar when no content lies that way, so Up reaches the top bar only at the top of the page, and focused cards scroll clear of the floating top bar (`scroll-margin`). B never leaves fullscreen: in the shell it no longer sends Escape outside dialogs, and in the player it sends `back` directly when fullscreen (Escape on the keyboard still exits fullscreen). Second round: card and row rings are drawn inside the artwork or row (negative offset), so scrolling rows and sheets no longer clip them, and they follow each card's shape (poster frames, round cast photos, trailer thumbnails, Continue Watching art, download qualities, the card options list with a 6px inset for its 24px corners). A sheet whose options load after it opens selects its first option. Collapsed, faded-out controls (`checkVisibility` with opacity) are skipped, which fixes Right from Play skipping the details ⋯ button. The navigation bar loses to page content in the same direction, but floating page buttons (details mute and fullscreen) compete normally, so they are reachable. Search keeps its recent-search list open while focus is in the field or the list, and picking an entry returns focus to the field. LB/RB use a page's own tab row (Library Saved/Cloud) only while focus is inside it; season chips (`data-gamepad-tabs`) keep them, otherwise they move through the main tabs. Poster images sit above their frame (`z-index: 1`), so the inset ring is drawn on the image itself as well as the frame (the frame ring shows for cards without an image); the card-depth effect already uses the frame's `::before`/`::after`. Profile cards ring the round avatar, and the Home hero's title logo and carousel wrapper are skipped so View Details is the hero's target. Movie cards draw the controller ring with a dedicated `.poster-focus-ring` layer inside the poster frame (Poster.tsx), sharing the frame's corners and sitting above the image; the options sheet's lifted card copy hides it. In the top bar layout, Right past the last top-bar item reaches the top-right buttons (watch party, fullscreen, `TOP_ACTIONS`) and Left from the first returns. A is a tap on release and a long press after 500 ms (`HOLD_MS`, the app's pointer long press): holding it sends `contextmenu`, which opens the Settings item's profile menu or a card's options. Native inputs styled invisible inside a visible control (switch checkboxes, the settings range sliders) count as that control, so switches are reachable again. Arrows are not forwarded inside the top bar (ArrowDown on the Settings item opens the profile menu; holding A still does). Sliders use an adjust mode: A grabs one (`data-gamepad-adjusting`, accent ring and glow, hint "B Done"), Left/Right step it (`adjustSlider`: native value set, `input`/`change`, then the key-up that saves, like the keyboard), Up/Down are ignored, and B or A lets go without leaving the page. Upstream syncs: `controls.html` (one script tag), `NativePlayerBridge` (resource entry), `NativePlayerController.toControlsJson` (`nativeControllerInput`) and `DesktopControllerInput.isPolling` carry fork lines. Not verified with a physical controller yet; WebKitGTK builds without gamepad support on Linux get no input.

### Your own ratings, Continue Watching "On Select", release badges and Hover Preview — 2026-11-26

Closes four gaps from the 2026-11-26 Kotlin-vs-rewrite comparison.

- **Your own ratings (upstream 0.1.37):** `details.rating.snapshot` / `details.rating.set` in `DetailsExtrasBridge` wrap Kotlin `TrackingRatings` with `MetaDetails.ratingReference` (title, or an episode by `videoId`/season+episode). The React details page shows Kotlin's `RatingChip` at the end of the ratings row ("Rate", then a filled star and the score) and opens the `RatingSheet` equivalent (`UserRating.tsx`): score out of 10, five stars where each half-star is one point (press or drag, arrow/Home/End keys), "Syncs to <service>", Remove and Save, with "Rating saved" / "Rating removed" / "Couldn't update your rating on …" toasts. The episode actions sheet gains "Rate episode" with the current score; it only appears when the provider supports episodes (MDBList, not Simkl). Tracking settings show the **Ratings** source row (Off / Simkl / MDBList, `trackingSettings.set` key `ratingSource`) once Simkl or MDBList is connected, with Kotlin's fallback note when the saved source is disconnected. The chip refetches when the effective ratings source changes. Rating copy is English: `strings_ratings.xml` is not part of the generated locale catalog.
- **Continue Watching "On Select":** `continueWatching.setClickAction` and `clickAction` in both the Continue Watching and Home extras snapshots expose `ContinueWatchingClickAction`. Settings → Continue Watching has the "On Select" row (Open Stream / Open Details / Details for Upcoming Only), and Home cards follow it through `continueClickOpensDetails` (Kotlin `opensDetails`); cloud library items always resume.
- **"New Episode" / "New Season" badges:** `HomeBridge` Up Next rows now run Kotlin `calculateReleaseAlertState` (episode aired after the seed was watched, within 60 days) instead of hard-coding `isReleaseAlert = false`. Alerts sort by their release time, as in Kotlin, and the card badge reads New Episode or New Season. The shuffle placeholder and shuffled rows are never alerts.
- **Hover Preview settings:** the page is reachable again from Appearance (after Poster Card Style, as in Kotlin's Layout list) and from settings search; it had been hidden on 2026-10-25. It now follows `HoverPreviewSettingsPage`: BEHAVIOR (Enable Hover Preview, Open Delay slider 0.5–5 s) and TRAILER (Preview Trailers, Play with Sound, Trailer Start Time 0–5 s), with Kotlin's disabled states. "Animated artwork" moved to Poster Card Style, where Kotlin has it.

### Upstream 0.1.38-alpha integration — 2026-11-22

The sync branch merges upstream 0.1.38-alpha: Plex and Silo media servers, NVIDIA RTX Video HDR, exact desktop seeks and resume, a downloads redesign, keyboard/gamepad navigation for the Compose app, Windows touch scrolling, the hand cursor and episode-rating alignment. The native player's JNI `create` carries both the fork's language/subtitles-off startup arguments and upstream's RTX HDR flag. A new `ServerSignInBridge` hosts upstream's Plex/Silo sign-in state machines for a guided React dialog; tokens, device codes and sign-in URLs stay in Kotlin, and `servers.connect` refuses those providers so no password is sent for them. Playback settings expose RTX Video HDR. The downloads snapshot adds speed, watch status and the Library custom poster, with `downloads.pauseAll`/`resumeAll`, and the React Downloads page follows the redesigned layout. Compose-only controller navigation is reference; the React shell got its own gamepad support on 2026-11-26 (see that entry). See [the batch report](UPSTREAM_SYNC_2026-11-22.md).

### Placeholder clips no longer count as finished downloads — 2026-11-22

Debrid proxies such as StremThru answer an uncached or failed link with a short placeholder video and a matching `Content-Length`, so the download used to finish as "Completed" at a few KB. `DownloadItem.expectedBytes` (fork-only, from `behaviorHints.videoSize`) is now compared on completion: when at least 100 MB was advertised but under 1% and under 20 MB arrived, the file is deleted and the download fails with `download_failed_placeholder`. `isPlaceholderDownload` in `DownloadsRepository.kt`; tests in `PlaceholderDownloadTest`.

### Details production chips and company pages use light logo backgrounds — 2026-11-22

The Details Production section follows Kotlin `DetailProductionSection`: series show their networks (or companies when there are none) under "Networks", and movies their companies (or networks) under "Production", preferring entries with a logo. Up to six chips wrap instead of scrolling, each a #F5F5F5 (90%) chip with 12px corners showing just the logo (72x26, fit), or the name in 12px semibold #333 when there is no logo. The company/network page puts its logo in a white 184x104 box with 18px corners, as the Kotlin desktop `TmdbEntityBrowseScreen` does. TMDB logos are drawn for light backgrounds, so dark ones such as Apple TV's were nearly invisible on the old dark cards.

The company/network page (`EntityPage`) follows the Kotlin desktop `TmdbEntityBrowseScreen` wide layout, built on the actor page's two-column structure (`person.css`): a 392px identity pane with the accent kind label (PRODUCTION COMPANY / NETWORK), the white logo box (or an initials tile), name with type/country line, Country / Type / Catalogue facts and an About section clamped to 12 lines, then a divider and independently scrolling rails titled like Kotlin ("Movies • Popular"). The first rail poster shows behind the page at 10% under the Kotlin background gradient. Rails keep their Home-style hover arrows inside the column (they used to overflow the window) and load the next page when scrolled near the end instead of using a Load more button. The back button sits at the top left as on the actor page, and posters drop the three-dot menu button.

### Playback settings, window geometry and Continue Watching shuffle parity — 2026-11-22

Closes three gaps from the 2026-11-22 parity audit.

- **Playback settings:** `PlaybackSettingsBridge` exposes the desktop-visible Kotlin rows that were missing, and the React Playback page shows them: Show Chapter Title (Decoder card, enabled only with chapters on), Remember Audio Delay per Device (Subtitle and audio), and Fallback to next matching source on failure, with Sources to try (1-10) and Time for a source to start (5-45 s in 5 s steps) under Stream auto-play when a mode other than manual is chosen. As in Kotlin, the fallback switch is locked while the Android-only engine switch on error is on (`streamAutoPlayFallbackBlockedByEngineSwitch`). All are in settings search. Audio downmix is left out on purpose: only the Android player engine reads it, so on desktop it would be a switch with no effect. Covered by `PlaybackParitySettingsBridgeTest`.
- **Window size and position:** the Tauri shell uses `tauri-plugin-window-state` (size, position and maximized state; fullscreen stays with the app's own fullscreen control). The main window starts hidden (`"visible": false`) and setup shows it once the saved geometry is applied, so it no longer opens centred and then jumps.
- **Continue Watching shuffle:** `HomeBridge.applyEpisodeShuffle` mirrors Kotlin `applyHomeShuffle`. For a series with episode shuffle on, Home keeps only its most recent in-progress episode, or else replaces its Up Next row with an episode picked by `EpisodeShuffle.select` (`ShuffleSurface.HOME`, respecting Include watched). Each `home.extras.refresh` (Home activation) is a new visit, so a fresh episode is picked, as Kotlin does on re-activation. Finished series with shuffle on keep a Home row (Kotlin's completed-series seeds). Shuffled cards show the Kotlin shuffle badge (`.home-cw-shuffle`).

Collection folder page follow-ups: poster rails use the Home row arrows (round 60px buttons that appear on hover), posters drop the three-dot menu button (`Poster` hides it on `/collections` routes), and the back button is fixed at the top left like Details/Catalog, so it no longer scrolls away.

### Collection folders load unlisted add-on catalogs and match the Kotlin screen — 2026-11-22

`findCollectionCatalog` (`collection/CollectionCatalogResolver.kt`) now falls back to the source's declared add-on when that add-on is installed and enabled but its manifest doesn't list the catalog (for example a collection built against another AIOMetadata configuration pointing at `streaming.nfx` or `tmdb.discover.*`). AIOMetadata still serves those catalogs, so folder tabs and Home collection heroes request them from the declared add-on with a synthesized `AddonCatalog` instead of failing with "Addon not found"; pagination is detected from the first page size. A missing or disabled add-on still resolves to nothing. This only gives real results for catalogs every AIOMetadata install knows by ID (such as `streaming.*`): a custom discover catalog keeps its filters in its creator's configuration, and AIOMetadata answers an unknown ID with its default list (see `KNOWN_ISSUES.md`). Such catalogs have no manifest name, so `readableCatalogName` derives one from the ID: AIOMetadata `streaming.<code>` services map to their names (`streaming.nfx` → Netflix, `streaming.dnp` → Disney+), and other IDs drop type, numeric and provider segments and are title-cased (`tmdb.discover.movie.action_movies.28` → Action Movies, `flixpatrol.netflix.world.movie` → FlixPatrol Netflix World). AIOMetadata's random suffix on custom discover catalogs (an 8-character lowercase code, or any segment of 6+ characters that switches between letters and digits at least twice) is dropped too, so `tmdb.discover.movie.dreamworks.mp42jyh6` is "Dreamworks" rather than "Dreamworks Mp42jyh6" (2026-11-22). Folder tabs/rows and the Kotlin collection editor use it whenever the manifest doesn't name a catalog. Covered by `CollectionCatalogResolverTest`.

The rewrite's folder page (`CollectionFolderPage`) follows the Kotlin desktop `FolderDetailScreen`: a back arrow beside the folder title (the shared `BackButton` used on Details), the floating fullscreen button, Material-style underlined text tabs ("All" tab localized), the fixed-width poster grid, centred loading / error / "No items found" / "Folder not found" states, infinite scroll with a footer spinner, and the folder cover as a blurred, gradient-dimmed backdrop. The subtitle and the Edit collection / Refresh / Load more buttons, which the Kotlin screen doesn't have, are gone.

### Details enrichment pushes content down — 2026-11-19

When progressive TMDB enrichment fills in the details page, new content now pushes what's below it down instead of scrolling the page. `DetailsExtras` previously held the topmost *visible* section at a fixed viewport position, so at the top of the page a growing hero or newly inserted section made the page scroll itself. `captureAnchors` now anchors only the section whose box spans the viewport's top edge (the reader has scrolled into it); otherwise no scroll correction happens. Chromium's native scroll anchoring is off for the details content (`overflow-anchor:none` on `.detail-content-arrive`) so it can't reintroduce the shift. Sections whose content arrives after first render expand open via `ArrivingSection` (`.details-section-arrive`: a 340ms height/opacity expand using `interpolate-size:allow-keywords`, disabled for reduced motion); a section arriving above the reader appears instantly, since the scroll anchor already absorbed it.

Fix (2026-11-22): the expansion never actually ran, because empty sections are filtered out of the configured list, so an `ArrivingSection` only ever mounted with its content already there and counted as "present on first render". `DetailsExtras` now records which sections had content on the title's first render (`initialSections`), and any other section starts expanding from its first paint (`arriveOnMount`), unless the reader is scrolled into a section (`allowArrive`). The Production/Networks section also has no loading placeholder any more: many titles never return companies, so it stays absent and expands in only when companies arrive. Covered by two `DetailsExtras.test.tsx` cases.

### Release state beside the details age rating — 2026-11-19

The details hero's age-rating box matches the mobile hero's `DetailHeroMetaBadge`: the age rating on the left, a 1px divider, and UNRELEASED, IN CINEMAS or RELEASED on the right, inside one outlined box (`.detail-age-rating`, `.detail-age-rating-divider`, `.detail-release-state` in `details.css`; near-white text and a 65% white border so it reads against artwork). `details.extras` returns `releaseState` (`unreleased`, `in_cinemas`, `released` or `null`) from `MetaDetails.releaseState()` (`details/MetaDetailsReleaseStatus.kt`).

The state appears only when TMDB details enrichment ran; without it the box shows just the age rating. The movie `release_dates` request TMDB enrichment already made for the age rating now also keeps each entry's `type` and `release_date`: `selectReleaseWindow` picks the earliest cinema date (types 2-3) from the first preferred region that has one (the age-rating regions: language region, then US, then GB), else the earliest anywhere, and the earliest at-home date (digital, physical or TV, types 4-6) from any region, since a digital release anywhere means the film is out for streaming even when the user's own region lists only a cinema release (e.g. The Mongoose: US cinema-only, Prime Video in Germany and Brazil). It stores them as `MetaDetails.tmdbReleaseWindow` (series get an empty window so the gate still opens). For movies: a past at-home date means RELEASED; a past cinema date with a future at-home date means IN CINEMAS; a past cinema date with no at-home date recorded means IN CINEMAS for 120 days (`CINEMA_ONLY_WINDOW_MS`) and RELEASED after that, since TMDB's community-entered digital dates are often missing for older films; a future cinema date means UNRELEASED. Series, and movies without TMDB dates, fall back to `isUnreleased()`: the add-on's exact `released` date (now parsed into `MetaDetails.released`), any already-aired episode, the TMDB status (Planned, Rumored, In Production, Post Production, Pilot vs. Released, Returning Series, Ended, Canceled), then the `releaseInfo` year; a bare current year is unknown. Movie cards carry no release state: catalog items usually send only a year, and checking them would need a details/TMDB fetch per card.

### Trailer resolving no longer floods YouTube — 2026-11-15

Browsing many titles made trailers stop playing or drop to 360p: each resolve costs about four YouTube requests from one IP, and bursts trigger bot checks that leave only the combined 360p stream (or nothing). The details page remembers failed titles for 3 minutes (an earlier 600ms pre-resolve delay was removed again; it was not needed). On the Kotlin side `TrailerPlaybackResolver.resolveWebPlayableFromYouTubeUrl` runs at most two extractions at once and uses `TrailerResolveGuard`: a failed title is not retried for 3 minutes, and three failed or degraded results in a row pause all extraction for 90 seconds. A degraded result (no separate audio, i.e. the 360p fallback) still plays but is cached for 2 minutes instead of 10, so quality recovers once YouTube relaxes. `HoverTrailer` now drops the `src` of its video and audio elements on unmount (`removeAttribute('src')` plus `load()`), since pausing or removing an element leaves its download connection open until garbage collection. The details title no longer shows a shimmering placeholder while the logo loads: it holds blank space, then the logo or text title fades in. A trailer that has played to the end is not replayed when the user returns from the streams page, the player, or any other page opened from the details page (`finished` set in `DetailsHeroTrailer.tsx`); it is cleared by the app shell once the user navigates outside the details flow (`isDetailsFlowPath`: details, streams, playback, person and entity routes), so entering the title again from Home or Search plays it again. To diagnose resolve problems, run with `NUVIO_TRAILER_DEBUG=1`.

### Details hero trailer autoplay — 2026-11-14

The React details page plays the title's trailer behind the backdrop (a fixed layer above `detail-viewport-backdrop`, same left-column shade and scroll darkening), Netflix-style. `DetailsHeroTrailer` mounts on route entry and calls `trailers.resolveHover` right away so the slow YouTube extraction overlaps the metadata load; there is no fixed delay, the video fades in the moment it can play. Resolved sources are shared per title and reused for 20 minutes (expiring URLs), so returning from the streams page does not re-extract. It reuses `HoverTrailer`, which gained `prefetched` and `paused` props and now mutes its separate audio track correctly when sound is switched off. Playback holds once the season picker (`.series-season-selector`, else the first section below the hero) scrolls above 60% of the viewport and resumes when it comes back. A mute button next to the fullscreen button persists in `localStorage` (`nuvio.details.trailerMuted`); playback starts unmuted, falling back to muted if the webview refuses sound. A failure or the trailer ending fades the video layer back to the backdrop artwork (700ms, then the player unmounts) and returns the page text and buttons. Autoplay shows only when the background mode shows the backdrop.

`trailers.resolveHover` now returns a source Chromium can play: the shared extractor's default pick is a 2160p HLS manifest (or AV1), which a webview `<video>` rejects, so `InAppYouTubeExtractor.extractWebPlayableSource` (via `TrailerPlaybackResolver.resolveWebPlayableFromYouTubeUrl`, cached separately) skips HLS and AV1 and picks H.264 up to 1080p plus AAC audio, falling back to the combined progressive stream. Mobile/Compose selection is unchanged. The method also runs outside the bridge's global `rpcMutex` (`unserializedMethods`): extraction takes several seconds and was otherwise holding details loading behind it.

The trailer that plays is the original one: `selectOriginalTrailer` keeps `selectHeroTrailer`'s candidate set and type/official priority but then prefers trailers whose name reads like a real trailer ("Official Trailer" over plain "Trailer", and either over promos TMDB also tags as trailers, such as "Comic-Con First Look", teasers, IMAX/Blitz cuts or soundtrack remixes), and only then lets the earliest-published trailer win ties (the shared selector prefers the newest, which tends to pick "Trailer 2" or international cuts; mobile and Compose still use it). Undated trailers sort last. The Trailers rail on the React details page uses the same oldest-first order (`originalTrailerFirst`, applied in `DetailsExtrasBridge`). `HoverTrailer` gained `holdWhenHidden` so the hero pauses rather than ends when the window is hidden.

While the trailer is actually playing (ready, not scrolled away, window focused) `useTrailerImmersion` fades the year/runtime/age/time-left line, description, ratings row, genres, Play and action buttons and the sections below the hero after 3 seconds without input (`data-trailer-ui="faded"` on `.detail-page`; the trailer layer's readability shade fades out with them and returns with the text); mouse movement, clicks, wheel/scroll or keys bring them back. The title or logo stays: the in-flow one fades with the rest while `DockedTitle`, a fixed 38px-high copy, fades in at the top left beside the back button. (An earlier attempt transformed the in-flow title upward, but the hero's `overflow:hidden` clipped it.) A manual pause button (to the left of the mute button) exists in `DetailsHeroTrailer.tsx` but is currently commented out; it freezes the current frame in place (no fade) until pressed again, and its test is skipped until it is restored. Losing window focus (or minimizing) pauses the trailer and fades the layer back to the backdrop artwork like the scroll pause does, then returns on focus. Sound eases in over 900ms each time playback starts or resumes (`VOLUME_FADE_IN_MS` in `HoverTrailer`, so poster hover previews get it too). The video is never zoomed: `object-fit: contain` always shows the whole frame, keeping the trailer's own black bezels, in windowed and fullscreen alike (`cover` cropped the sides when windowed and the top and bottom in fullscreen). Windows or displays with a different shape than the video get black bars on the leftover sides. On wide screens the trailer's shade now covers only the text column plus a soft bottom edge, leaving the right two-thirds bright.

`HoverTrailer` starts its separate audio track only once the video has real data (`readyState >= 3`, not just `!paused`, which turns false the instant `play()` is called). Previously the audio could begin while the video was still buffering, then jump back to the start when the first frames arrived, replaying its opening moment.

The details hero's remaining time is no longer inside the Play button; it is a `ResumeBadge` (the same pill as the streams screen's "Resume from…") next to the age rating.

The existing Details page "Hero trailer playback" switch now controls it. It is backed by a new fork-only `desktop_hero_trailer_autoplay` field in the meta-screen settings payload (default **on**), kept separate from the Compose/mobile `hero_trailer_playback` flag, which defaults off and would otherwise have forced off every synced profile. Older clients ignore the unknown key.

### Upstream 0.1.35-alpha integration — 2026-11-12

The sync branch merges upstream 0.1.35-alpha: subtitle add-on file extras (filename, size and video hash), subtitle hiding through mpv `sub-visibility`, desktop ASS/background styling fixes, Continue Watching "mark as watched", the current-stream marker for reused links, GIF codec lifetime and locale updates. The rewrite's player launch now passes the same subtitle extras as upstream's stream screen (stream hints for torrents, URL filename fallback for direct links). Continue Watching and Up Next cards gain a "Mark as watched" action through the new `home.continueWatching.markWatched` bridge method; snapshots carry Kotlin's `canMarkWatched` so unreleased episodes and cloud items don't offer it. Upstream's in-player "Use custom styling" toggle is gone; the rewrite's libass setting still maps to the retained Kotlin preference. See [the batch report](UPSTREAM_SYNC_2026-11-12.md).

### Upstream 0.1.34-alpha integration — 2026-11-02

The sync branch merges upstream subtitle appearance, track selection and auto-sync, native player and settings changes, and watch-progress persistence. The rewrite exposes built-in subtitle fonts, background roundness and shadow settings; imported fonts remain available through the native player. Subtitle selection rechecks late embedded and add-on tracks while preserving manual choices. Watch-progress persistence ordering is scoped per profile. See [the batch report](UPSTREAM_SYNC_2026-11-02.md) for validation and real-playback limits.

### Visible skip-button timeout progress — 2026-10-31

The rewrite's native player now renders the skip progress fill as a block so its animated width and track height apply. The shared prompt covers intro/opening, recap, outro/ending, movie credits, post-credits and generic skip labels. Existing ten-second timeout behavior and controls-visible handling are preserved; the reference Compose button is unchanged.

Compiling Kotlin alone does not update the debug rewrite: its shell reads the staged JARs from `desktop-ui/src-tauri/resources/backend/`. Re-stage with `./gradlew :composeApp:stageBridgeRuntime` after player resource changes and restart the debug app. The previous staged JAR was dated October 30 and did not contain the fix. `desktop-ui/scripts/skip-progress-browser-check.mjs` loads the real player HTML/CSS/JavaScript, checks nonzero three-pixel track/fill geometry for six labels, verifies advancing width and ten-second dismissal, and saves a screenshot and measurements. Set `NUVIO_PLAYWRIGHT_MODULE` to Playwright when needed, optionally `NUVIO_BROWSER_CHANNEL=msedge` and `NUVIO_PLAYER_UI_DIR` to an extracted staged `player-ui` directory, then run the script from `desktop-ui`. Edge checks passed against both source assets and assets extracted from the staged runtime JAR. The user also confirmed the line works in the debug rewrite during playback and supplied a screenshot on October 31.

### Consistent stream-loading actions — 2026-10-30

The rewrite stream-opening overlay always uses the existing two-button Player actions layout: fullscreen/windowed followed by Close player. Finding streams and resolving a source now match the building-player and buffering stages. The existing cancellation handler, loading labels and playback initialization order are preserved; no speculative player preparation or bridge API changes are included. Frontend regression coverage checks the two controls during discovery, resolution and player preparation.

### Top-bar animation concurrent with screen navigation — 2026-10-30

Top-bar clicks, keyboard activation and drag release select the bubble directly through a local `LiquidNavigation` controller. The original spring timing is restored: there is no accelerated playback or wait for the bubble to arrive. The spring is sampled at 120Hz into Web Animations transform keyframes. A rounded overflow clip and a counter-transformed content layer keep the moving pill and its labels on browser-owned transform animations, replacing per-frame JavaScript path updates for committed selections. Free dragging retains the original live gesture physics. Avatar scaling, press scale and surface glow release are sampled with the selection.

Navigation starts after the first animation paint (two animation-frame callbacks), concurrently with the remaining bubble travel. Its route commit does not restart matching browser playback. Rapid selections before that commit replace the pending destination; retargets sample the running animation's current time, and resizing rebuilds from that sampled state. External/history route changes and unmounts cancel obsolete work. Reduced motion and reselecting an already settled tab navigate immediately. Modified clicks, profile holds, sidebar links and Search double-click focus retain their behavior. Environments without Web Animations use the live JavaScript animation fallback; off-thread playback was verified in Edge, not every platform WebView.

Validation: all 574 frontend tests and the production build passed. Coverage includes independent spring copies, original-speed sampling, overlapping route commitment, matching-route continuation, retargeting from the visible position, history/unmount cancellation and reduced motion. The isolated Edge check (`desktop-ui/scripts/topbar-intent-browser-check.mjs`, with the Playwright/channel environment options documented below) measured 11.1ms from input to route commitment while its destination deliberately blocked JavaScript for 150ms. DevTools reported an active accelerated transform animation on the pill layer. Its compositor filmstrip captured 13 frames during that block; an earlier run's pixel inspection showed the pill's left edge advancing from 23px to 127px during the blocked interval. The runner saves PNG frames and timestamps with the results for inspection. These results replace the earlier ~250ms completion gate and ~139ms accelerated completion gate. Full Tauri visual acceptance with live content remains pending.

### Retained-tab activation work — 2026-10-30

Compared Compose `RootTabHost` with the rewrite's existing `RetainedMainTabs`: both retain visited main tabs, but Compose also suspends hidden lifecycle-aware collection. The rewrite now gives each retained tab a stable paused store with one upstream subscription while active and none while hidden. It retains the last visible snapshot, reconciles the latest state in a layout effect on activation, and disposes with the profile-keyed host. Local component state and the existing scroll/route isolation remain in place. Tests cover hidden rendering, activation catch-up, the activation/subscription gap, StrictMode cleanup and profile disposal.

Validated presentation snapshots use recursive structural sharing so equal RPC/event payloads preserve references and no-op publications do not notify subscribers. Unchanged nested items retain identity during enrichment. Details/Streams request-marker identities and epoch/revision guards remain intact. Search consumes the snapshot already returned by `discover.refresh`, removing its redundant follow-up snapshot RPC. Library and Continue Watching placement measurements run on item-order/layout changes and ResizeObserver notifications instead of every component commit; Library deactivation clears placement history so returning does not animate stale positions. Loading/grid remounts and responsive layout changes remain measurement triggers.

Validation: all 561 frontend tests passed, the frontend production build and bridge contract check passed. The isolated Edge browser fixture (`desktop-ui/scripts/navigation-performance-check.mjs`) uses the production snapshot-sharing, paused-store and placement hooks with 500 synthetic cards. Six identical updates went from six list renders/6,012 offset-top reads to zero; six unrelated updates went from 7,014 reads to zero; six hidden updates went from six list renders to zero. Synchronous fixture costs were 11.7→1.3ms, 9.3→1.6ms and 2.4→1.4ms respectively in one run; these are illustrative, not native latency guarantees. The fixture saves raw results and a DevTools-compatible timeline to a temporary directory. Set `NUVIO_PLAYWRIGHT_MODULE` to an available Playwright module path if needed, and optionally `NUVIO_BROWSER_CHANNEL=msedge` to use installed Edge, then run `node scripts/navigation-performance-check.mjs` from `desktop-ui`.

Acceptance limit: this verifies reduced redundant work, not elimination of the reported hitch in a running Tauri build. Native repeated-switch frame timings with real artwork/backend activity remain to be measured. Large-grid/shelf viewport virtualization is deferred until that trace demonstrates remaining layout/paint cost; the current change preserves existing DOM, scroll restoration, keyboard navigation and removal animations.

### Hero catalog falls back to the first catalog — 2026-11-22

`HomeCatalogSettingsRepository.syncCatalogs` now ends with `selectFirstHeroSourceIfNone()`. When an add-on change leaves no catalog selected as a hero source, it enables the first catalog in Home order. Previously, removing the selected sources left the Hero Catalogs setting at "0 of 2" and the featured carousel had nothing to show. It does nothing when no Home catalogs exist. It runs only on add-on catalog sync, so collection syncs and the user's own toggles are unaffected until the next add-on change. Newly added catalogs were already hero-enabled by default (up to the limit of 2), so this only matters when catalogs are removed. The same change is in NuvioMobileButBetter. Tests: `HomePreferencesBridgeTest` (desktop) and `HomeCatalogSettingsRepositoryTest` (mobile).

### Faster KidsScreen checks and kids playback verification — 2026-11-22

Kids-profile playback, stream resolution and downloads now re-check the title id that was approved when its streams loaded, instead of the id in the addon's returned metadata. When an addon rewrote that id, a PG title could fail at play time with "could not be verified for this kids profile".

`KidsBridge` saves decided rating verdicts to `kidsscreen_verdicts` (keyed by a SHA-256 of the policy, so the configuration id is not written there): allowed for 12 hours, denied for 10 minutes. Previously verdicts were memory-only (allowed 5 minutes, denied 15 seconds), so every launch and profile switch re-checked every visible title. A failed `/check` request, or an item the service marks `unavailable`, is kept for 5 seconds as "unavailable" and never saved. Title operations then report `KIDSSCREEN_UNAVAILABLE` instead of a block. Check batches of 200 run in parallel. Details events show the verified title first and add related titles once their check returns; unchecked titles are still never shown.

The matching KidsScreen service change (separate repository) raises its TMDB concurrency from 5/4 to 12/10 and retries one 429. It caches decided verdicts in Upstash Redis for 24 hours by rating policy and title, so cold serverless instances no longer start empty. TMDB outages are returned as `unavailable` rather than denials. On Vercel, rate limiting now uses `x-real-ip`. Tests: 3 new `KidsBridgeTest` cases (all 79 bridge tests pass) and 4 new KidsScreen tests (34/34 pass). Not yet measured in a running build or against the deployed service.

### KidsScreen setup key in TMDB settings — 2026-10-30

The rewrite TMDB settings page recognizes either a local API key or an active KidsScreen proxy configuration as a saved key. Proxy-backed kids profiles show the shared “Key saved” card and setup-specific description. Replace key opens the active profile editor so the server-held setup key is replaced through KidsScreen, rather than offering a local override that the proxy transport would ignore. Default/built-in TMDB access still does not count as a saved personal key. A regression test covers a proxy-enabled profile with no local key and its replacement route.

### Saved credentials, details transitions and profile loading follow-up — 2026-10-30

Desktop TMDB/MDBList, connected debrid providers, AnimeSkip and IntroDB share the existing kids-profile “Key saved” card design with a replacement action. Editors retain stored values on cancellation/failure, offer explicit clearing, and discard drafts on profile changes. The mobile fork applies the same card to these integration settings. Account/default-provider access alone is not presented as a personally saved TMDB/MDBList key.

The duplicate IMDb percentage is removed: details display one labeled IMDb score. Remaining providers use Kotlin’s source labels, icons, colors and number formats (percent only for Rotten Tomatoes/audience). Season selector modes use Kotlin’s 280ms crossfade plus size tween; outgoing visual copies are inert, rapid toggles cancel obsolete animations, and reduced motion skips the transition. Additional season-row padding contains the complete selected-poster outline.

Actor Back navigation now occurs before the shared portrait travels. An overlay survives route unmount, restores the cast row’s horizontal offset, waits for the matching avatar’s live bounds to settle after page scroll restoration, and lands there rather than at a stale screenshot rectangle. The matching target stays hidden until completion; missing targets use cleanup rather than moving to unrelated artwork. The person page retains the clicked cast URL/crop. Disabled actor rail arrows are explicitly hidden.

Further TMDB investigation found stale remote responses could commit during profile reloads or after leaving and returning to the same profile. A shared local settings guard serializes snapshots, credential application, integration mutations and profile reloads without holding a network request. Tokens invalidate old responses across A→B→A switches. Durable pending-edit markers protect integration choices (including individual TMDB modules) from older cloud pulls, clear only after the corresponding upload succeeds, and retain newer edits made during an upload. Boolean module setters read the current value after ensuring the correct profile is loaded.

The rewrite’s event lock also covered initial snapshots and network-backed KidsScreen verification. Clients now register before initial snapshots; sanitization happens outside the delivery lock, and per-topic source versions prevent stale results overwriting newer events. Home emissions are conflated and publish already-verified titles immediately, then check the first 24 unseen titles before larger remaining batches. Unverified titles remain hidden, pending checks retain the loading state, and obsolete profile/snapshot checks cannot publish. Home RPC snapshots use cached verdicts while the event worker verifies the rest. HTTP cancellation can interrupt verification. Cached add-on/catalog reuse remains in Kotlin; no rating checks are bypassed.

Validation includes saved-card replace/cancel/failure/profile tests, single-IMDb/provider-scale tests, live-bound portrait return, Kotlin-timed season transitions, profile generation guards, independent configured TMDB keys/modules after reload, and progressive fail-closed Home publication. Browser fixtures measured 7.31px above the selected poster for a 4px outline extent and observed the mode crossfade/height animations. Real-service latency and side-by-side native animation acceptance still depend on live testing.

Final checks: 70 frontend tests and 40 targeted desktop/shared Kotlin tests passed; frontend production build and bridge contract check passed; the mobile fork's Android main compilation passed. The final desktop bridge runtime was staged for the rewrite debug launch.

### Actor page parity and integration preference persistence — 2026-10-30

The rewrite person route follows `PersonDetailScreen.kt`: a 900px breakpoint, 392px identity column, 162px portrait halo/148px circular portrait, labeled birth/place/credit facts, a 12-line expandable biography, accent gradient and independently scrolling identity/filmography panes. Narrow layouts use the centered portrait and 220px scroll-collapse range. Popular, Latest and Upcoming credits are deduplicated and ordered in the Kotlin bridge using the original screen's rules; custom detail posters are applied there and person cards use the Details poster preference. Shared poster components retain watched/library actions and horizontal arrow paging. Loading placeholders preserve the layout; route-provided cast artwork appears immediately, portrait bounds follow a critically damped medium-low spring on entry/back, content fades in, biography expansion animates and reduced-motion preferences are respected. Person pane offsets are retained independently when returning from a title. The Kotlin screen's hardcoded age date is replaced with the current date for display.

`ProfileSettingsSync` formerly awaited a platform settings upload and then read the globally active TMDB snapshot for its second upload. Switching profiles in between could publish the second profile's disabled preference into the first profile's shared TMDB record. Both payloads are now captured before suspension, and shared-payload deduplication includes profile identity. TMDB, MDBList and player settings ensure their loaded snapshot belongs to the active profile, including reads before explicit reload hooks. Integration keys and main/module switches are persisted before notifying observers. Applying older synced integration/player settings preserves local fields the remote record omits while honoring explicit remote false values; credential sync remains separate.

Desktop preference writes use a temporary file and atomic replacement (with a replacement fallback where atomic moves are unsupported). TMDB, MDBList, debrid and player settings replacements commit as one transaction, preserving the prior file on an interrupted or failed replacement. The stable application data location and updater identity are unchanged. Regression coverage exercises switching during an upload, configured/unconfigured profile round trips with repository reloads, saved keys and enabled/disabled choices across fresh disk readers, missing versus explicit remote settings, and transactional rollback. These checks model restart/update persistence; they do not install an upgrade package.

Validation: 54 frontend tests and 27 targeted desktop/shared Kotlin tests passed, along with the frontend production build and contract check. The bridge runtime was staged. A browser fixture measured a 392px identity column and 148px portrait at 1440px, verified independent pane scrolling and biography expansion, and found equal client/scroll widths at 1440px and 760px. Live comparison with the Kotlin app's animation rendering remains a visual acceptance limit.

### Details age certification badge — 2026-10-30

The React/Tauri details hero displays the existing Kotlin-provided age certification beside the release year and runtime, using the mobile-style muted text, rounded outline and no fill. It prefers the matching title's enriched details certification, falls back to the main media snapshot, trims whitespace and omits the badge when neither provides a value. The badge has an accessible age-certification label. No bridge or metadata-provider changes are needed.

### Scroll through expanded poster previews — 2026-10-29

Expanded poster previews are body portals and therefore have no native scroll ancestry back to their shelf or page. A non-passive wheel listener forwards each input axis to the nearest scrollable ancestor of the actual source poster, then dismisses the preview through its existing close behavior. Vertical input scrolls the page; horizontal and Shift-wheel input scroll the originating row. Pixel-mode touchpad deltas retain their magnitude and use instant movement so CSS smooth scrolling cannot amplify or queue gestures. Line/page wheel units are converted for the target container, and Ctrl-wheel remains available for browser zoom. Regression tests cover vertical, horizontal, diagonal, Shift-wheel, line/page units and Ctrl-wheel.

Validation: all 11 preview tests and the frontend production build passed. The existing debug preview serves the updated component through Vite hot reload; live touchpad acceptance remains for user testing.

### Details navigation, native scrolling, pause timing and TMDB sync — 2026-10-29

The bridge store retains each details request's route identity independently of the returned media identity. When a TMDB recommendation resolves to an add-on's IMDb identity, Details replaces its route with that canonical title while keeping its ongoing enrichment alive; old request events cannot redirect the current title. A late loading RPC response cannot overwrite a newer details event. Details keeps Back available and presents an error for completed empty responses.

Season selectors remain bounded by their container and use native automatic horizontal overflow. Selecting an offscreen season scrolls only its own track; fitting rows stay still. The old `scrollIntoView` could move ancestor scrollers while season metadata arrived. Details enrichment anchoring now compares content coordinates, preserving any touchpad movement between anchor capture and React commit. The React UI has no touchpad wheel-speed multiplier; native wheel deltas remain untouched.

Fullscreen controls now use the same 3.5-second inactivity timeout as windowed controls. The paused metadata timer starts once controls hide, waits two seconds, and resets when controls reappear or playback resumes. Reduced-motion timing retains its immediate behavior.

TMDB preference sharing now covers all profiles using the compatible `shared_tmdb_v1` bucket. Pulls consult it even without a local-platform or primary settings record, preserving other device settings in that case. Legacy migration fills missing preferences from the other platform; explicit shared opt-outs remain authoritative. Unset kids enrichment defaults on, with credits/production/network details off. API keys continue through the existing provider credential sync; kids use their existing authenticated KidsScreen TMDB proxy. No credentials are added to preference records.

Validation: all 524 frontend tests passed, followed by the final 69 bridge tests after adding late-response protection. The frontend production build, contract check, targeted Kotlin desktop TMDB preference/credential/proxy tests and `stageBridgeRuntime` passed. Regression coverage includes canonical title navigation with continued enrichment, stale events, fitting/overflowing season rows, user scrolling during enrichment, pause timing and fresh-platform preference migration. Installed second-device sign-in/sync and live touchpad/player acceptance remain to be exercised.

### Enable desktop custom subtitle styling by default — 2026-10-25

Desktop's unset `useLibass` preference now defaults to false, enabling the player's inverse “Use custom styling” option. The initial UI state, repository initial/reset state and missing-storage fallback agree. Explicit stored true/false values remain authoritative, including synced preferences. Other platform defaults retain their upstream value. Kotlin desktop compilation and bridge runtime staging passed.

### Consistent IMDb rating logos — 2026-10-25

Home featured metadata and shared movie/series hover previews replace the plain IMDb label with the existing `/images/ratings/imdb.png` asset used by Details. A shared inline rating component keeps the logo and score aligned and sizes the logo relative to each metadata row's font. Existing Home and hover-preview tests verify the reused asset and score.

### Readable updater release notes — 2026-10-25

The update banner renders release notes as separate list items with hyphen markers, spacing and wrapped continuation lines. Older feeds have leading commit hashes and trailing author attribution removed at presentation. Desktop CI requests plain subject-only bullets from the shared release-note generator and uses `docs/releases/<version>.md` when present, so curated concise notes reach both GitHub and the updater feed. Other generator callers retain their existing format. The current release has a concise curated note file covering the shipped user-facing changes.

Validation: all 16 updater tests and the frontend production build passed; the plain generator was checked against the actual 0.1.32.1 commit range. The published 0.1.32.1 feed and GitHub notes were updated from the curated file, with only the feed's checksum entry recalculated. Installer URLs, signatures and package checksum entries were preserved.

### Details title artwork loading — 2026-10-25

Details shows a logo-sized shimmer while title artwork loads and decodes, then fades in the ready image instead of briefly displaying a large text title. It also waits while metadata is still loading before choosing a no-logo fallback. Missing artwork, download/decode failures and a failed image paint retain a readable text title. The retained-image hook exposes pending/failure state without changing existing URL-only consumers; an already decoded logo remains visible during enrichment and failed replacements. The placeholder reserves the normal responsive logo dimensions, announces loading accessibly and disables animation for reduced-motion users. Twenty targeted title-artwork, retained-image and Details navigation tests passed.

### Restore Kotlin-style top-bar drag selection — 2026-10-25

The React top bar prevents native browser link/image dragging from cancelling its pointer gesture. It uses the existing port of `JellyMotion.kt` for spring movement, press/stretch feedback, rubber banding, clamping and nearest-tab release selection, and now feeds the final pointer-up coordinates into that motion just like `detectJellyTabGestures`. Screens change only on release; the following synthetic click is consumed. Claimed drags clear the Settings profile-hold timer, while opening the profile menu cancels a pending gesture. Cancellation restores the active tab. Reduced-motion users see the bubble track the pointer directly without spring animation. Regression coverage exercises real route links, avatar drag suppression, scaled coordinates, release rounding, both drag directions, cancellation, ordinary clicks and profile-menu interruption.

Validation: all 18 targeted navigation/physics tests and the frontend production build passed. The embedded Windows debug build passed and was relaunched with a fresh backend ready handshake. Live mouse/touch acceptance remains for review in the running app.

### Fullscreen icon stays stable during navigation — 2026-10-25

The shared fullscreen button initializes from the last confirmed native window mode instead of resetting to windowed on each screen mount. The initial application query waits to display a mode icon until the state is known; subsequent screens keep the confirmed icon while refreshing it. Native resize events and successful toggles update the retained state. Regression tests cover delayed initial queries, navigation in both modes, navigation after toggling, external changes and failed toggles. All 12 fullscreen tests, the frontend production build and the embedded Windows debug build passed; the debug app was relaunched for visual review.

### Details action confirmations and unclipped hover buttons — 2026-10-25

Watched/unwatched and library add/remove actions now show a top-center confirmation toast in the native network-toast style, with a 2.5-second lifetime and reduced-motion support. Messages follow successful backend responses; failed operations keep their inline errors. Title/profile changes suppress stale confirmations. Watched and library buttons retain their circular shape on hover by using color feedback without enlarging beyond their animation slots. Regression coverage exercises all four confirmations, automatic dismissal and rejected requests. Library shelf tracks regain top hover clearance without shifting their resting card positions. Downloads removes the inherited centered maximum width and uses Library's compact outer gutters for its title, filters and content. The same fullscreen/restore control already used by Library is now available in Search, Downloads and every Settings page, sharing its top-right placement, resize-state tracking and native toggle behavior. Validation: all 451 frontend tests passed across 76 suites; the production frontend build and embedded Windows debug build passed. The updated debug app was relaunched successfully and received populated Home/Details state.

### Settings search, navigation polish and Details artwork — 2026-10-25

Clicking a settings search result now centers its highlighted control after the destination pane completes its initial scroll reset/restoration. The target still waits for asynchronously loaded controls, receives keyboard focus without activating the setting, and cancels pending scrolling on navigation. Selecting the same result again also repeats the jump. Connected Services, Details page and their shared settings subpages use the same icon-only back-link markup as other settings pages, retaining an accessible label while removing hidden text that introduced an extra flex gap and offset the arrow inside its hover background. The Hover Preview navigation card and its settings-search entries are commented out at the user's request; the underlying implementation and saved preferences are retained. Settings scroll initialization now runs before passive search targeting so it cannot overwrite the destination position. Regression tests exercise the real settings layout together with search targeting, delayed controls, repeated selection and cleanup. All 64 settings tests passed. On wide Details pages, the backdrop shade now fades horizontally from the protected left content column to a much lighter right edge; compact layouts retain uniform contrast and stream-selection shading is unchanged.

### Upstream 0.1.32 and current desktop follow-ups — 2026-10-25

Syncs the React/Tauri rewrite with pinned upstream `5e18596aa919a6a4e7b6cdee7f90dfaabbf71b00`, preserving upstream merge ancestry and fork version `0.1.31.4`/44. Adds native audio/video badge settings, mpv language/title matching, release-aware next-episode selection, richer featured metadata and optional MDBList Home ratings, animated-artwork playback preferences, embedded-image SVG support and localized library status titles. Retains bounded image work, kids policies, source identity/episode-scroll fixes and signed Tauri update packaging. Watch-party chat/companion stays disabled pending its absent backend. Full decisions and candidate validation: `UPSTREAM_SYNC_2026-10-25.md`.

### Preserve episode browsing during playback updates — 2026-10-24

Native Episodes rows no longer recenter the playing episode whenever progress or watched-state updates change their contents. Row rebuilds retain scrollTop; alignment happens once when opening the panel or choosing a season, including when the initial episodes arrive asynchronously. Routine updates no longer scroll the season strip. Choosing a season no longer passes the panel-open flag that reset it to the playing season. Six native panel DOM tests passed, including progress updates, reopening, delayed loading and explicit season selection.

Follow-up: the native playerControls transport was still passing true to render for every Sources/Episodes state push, which the Episodes renderer interpreted as a fresh opening. State pushes now use the normal update path; only explicit opening requests signal panel-open alignment. Sources filter alignment now follows the same opening semantics. All seven panel tests passed, including a regression executing the production native state-push handler repeatedly while scrolling both directions and browsing a different season. Live playback scroll acceptance remains pending.

### Identify the playing stream in native Sources — 2026-10-24

The React/Tauri playback bridge passes the original selected StreamItem into the native player. Startup derives its active identity using the same source identity function as the Sources list instead of relying on the resolved playback URL. This preserves the existing native Playing chip and accent border/background for debrid, hashed direct and prepared server streams. Credential-refresh retries update the active identity too. Source rows expose aria-current for the playing item. Same-name sources remain distinguished by source identity.

Validation: all three targeted Kotlin identity tests and four native panel DOM tests passed, covering resolved URLs, same-name alternatives and legacy URL/torrent fallbacks. Bridge staging and the Windows debug shell build succeeded; the updated app was relaunched and responds. Live playback acceptance remains pending.

### Kids setup enables TMDB metadata with the same key — 2026-10-24

Kids profile setup now explains that its validated TMDB key is also saved in that profile’s device-local TMDB credentials. A newly enabled kids profile starts with TMDB enrichment on, including its existing trailer module; users can disable enrichment normally. Key replacements and ordinary kids/rating edits preserve an opt-out. Setup targets the child’s storage while the parent remains selected and updates only the child’s TMDB enable preference in the cloud settings blob, retaining other preferences and excluding the key. Failed KidsScreen validation does not save the key locally. Existing kids configurations require re-entering the key once on each device because KidsScreen cannot return its server-held key. The separate trailer fallback was removed, so turning enrichment off also stops TMDB trailer fetching. Localized video lookup still tries English when needed.

### Use the profile chooser for profile management — 2026-10-24

Removed the redundant standalone Profiles list. Existing `/profiles` links redirect to `/profiles/choose`, where Manage Profiles opens the existing editors for creating, editing and deleting profiles. Profile switching and PIN prompts remain in the chooser and avatar menu; Remember the last profile remains in Settings → Advanced. The account settings description explains the management entry point.

### First available featured titles during cold startup — 2026-10-22

The earlier settled-list guard hid usable Kotlin hero previews until HomeRepository completed every catalog and preview page. On an empty cache, the featured skeleton therefore waited for the slowest request, in adult and kids profiles alike. React now displays the first nonempty Kotlin hero preview immediately, holds it during subsequent loading updates, and retains that first title in the completed selection if it is still eligible. Profile changes reset the selection; an empty completed Kotlin selection still removes it. Kotlin source/rating policies and catalog fetching remain authoritative and unchanged.

Validation: all 17 targeted Home regression tests and the frontend production build passed. The user confirmed the fix works in the debug shell with an isolated copy of existing profiles/settings, empty content/artwork/webview caches and cached add-on manifests removed. Exact startup timings and a completely new account/install remain unmeasured; this removes a confirmed UI wait and does not guarantee a particular startup duration.

### Flatpak CI dependency download recovery — 2026-10-22

Previous successful Flatpak jobs installed Linux dependencies in 62–74 seconds and completed in roughly 13 minutes. Release 0.1.31.3's first attempt spent over 35 minutes fetching Ubuntu packages from the Azure archive, and its retry again remained in dependency installation for over 15 minutes. Flatpak CI now substitutes Ubuntu's main HTTPS archive for the Azure regional mirror and configures 30-second APT connection/inactivity timeouts with three retries. Other platform dependency setup is unchanged. A Flatpak-only build can be attached through `publish-ready` using `flatpak_run`; CI checks that the separate Flatpak job succeeded with identical application/version sources before downloading its artifact. The published packages/updater feed remain unchanged.

### Publish completed packages while Flatpak finishes — 2026-10-22

At the user's explicit request for release 0.1.31.3, the desktop CI workflow adds `publish-ready` with an existing source run ID. It requires successful Windows, both macOS and all three signed Linux updater-package jobs, identical application/version sources and nonempty signed updater targets. Only Flatpak may be absent. It publishes the original CI artifacts, checksums and full signed updater feed without rebuilding or local packaging. The same CI mode can append a subsequently completed Flatpak and refresh checksums while preserving the published updater feed/packages. Ordinary draft/publish runs still require all platforms. This is an explicit exception to the usual all-platform release sequence; Flatpak delivery remains pending until its artifact succeeds.

### Release notes survive GitHub API failures — 2026-10-22

The desktop release workflow falls back to offline repository-history notes when GitHub PR lookup fails, replacing any partial online output. Its empty-note fallback also runs offline. This addresses the repeated invalid-JSON failures in release run 39802032418 before platform builds started. Version/tag checks, platform tests, package validation and publication gates remain unchanged.

### Kotlin-style Media servers presentation — 2026-10-22

The rewrite Media servers overview follows `MediaServersSettingsPage.kt`: SERVERS and ADD SERVER groups, the original empty-state copy, connected-server navigation and individual provider rows using the original Jellyfin bitmap and an SVG transcription of the Emby vector. The generic inline provider selector/credential form is replaced with provider-specific sign-in dialogs matching the Kotlin labels, help text, outlined fields, password visibility control and full-width Connect action. Connections open a separate Server view with identity, options, libraries, refresh, sign-in-again and removal actions. Disabled servers disable dependent switches and refresh. Kotlin remains responsible for connecting, library selection and persistence through the existing bridge methods. Credential clearing and profile-generation guards are retained.

Validation: targeted connection, library/removal, profile-switch and provider-dialog regression tests and TypeScript compilation passed. Pixel-for-pixel comparison in a running native window and live Jellyfin/Emby sign-in remain pending; the existing bridge exposes fewer provider capability/failure details than the original Kotlin UI. No backend/schema or installed-app update is included.

### Stable featured artwork during Home startup — 2026-10-22

React Home publishes settled Kotlin hero lists to its carousel, rather than rendering each partially loaded catalog preview (whose shuffled first item changes as catalogs arrive). Initial loading retains the existing shimmer; background refreshes retain the last settled list. Snapshots are scoped to the active profile. Image decoding/preloading and normal carousel navigation remain unchanged. Regression coverage checks intermediate reordered lists, the final first title and background refresh retention. Live startup visual acceptance remains pending.

### Fullscreen player controls respond to mouse movement — 2026-10-22

The native player controls used by the rewrite now reveal idle fullscreen chrome on pointer movement before resetting the inactivity timer. Previously the fullscreen hover policy left controls hidden and the activity handler ignored hidden controls, requiring a click to recover them. Locked controls and playback-error visibility remain governed by their existing policies. Regression coverage executes the production pointer handler for repeated hide/reveal cycles and locked, error and windowed states. Live native playback acceptance remains pending; this source change does not update the installed app.

### Shared floating fullscreen controls — 2026-10-20

All six existing fullscreen/windowed controls (Home, Library, title details, Collections, profile editing and stream loading) now share `components/FullscreenButton.tsx`. They float at a fixed top-right viewport position and portal outside their scrolling/animated screen trees so scroll offsets, clipping and transforms cannot move them away. Home also exposes its control with an empty, loading or disabled hero, and cached Home removes it while another route is visible. Stream loading's close-player action is offset to avoid overlapping the floating control. Targeted Home and Library tests cover portal placement and Home hide/restore behavior. Visual scrolling/fullscreen acceptance across the screens remains user-led.

The shared button reads the actual Tauri window state on mount and resize, switches between expand/contract icons and labels the next action as Enter/Exit fullscreen. This also follows fullscreen changes made elsewhere, including Escape. Toggle failures retain the current state and report through screen error displays where provided; the resize listener is released on unmount. Component regression tests exercise an initially fullscreen window, both toggle directions, external changes and failed transitions. Validation: all 421 frontend tests across 71 suites passed, as did generated-contract checks, the production frontend build and the embedded Windows debug-shell build. The updated debug app was reopened for visual acceptance.

### Kids profiles have full feature access with content filtering — 2026-10-20

The user explicitly requested removing feature restrictions while retaining KidsScreen's content/rating filters. Removed React's route allowlist/parent-profile placeholder, the hidden Add Profile tile, the offline-download route exclusion and the kids-only download-notification exclusion. The Kotlin bridge no longer rejects feature operations through a default `PARENT_REQUIRED` gate; kids profiles can manage profiles, settings, collections, addons and downloads, including editing Kids settings. Ordinary account authorization, destination profile PINs, profile limits and addon isolation still apply.

KidsScreen remains the kids browsing source; catalog restrictions, rating checks, reply/event filtering and native playback validation remain authoritative in Kotlin. Download snapshots now expose individually verified titles rather than being unconditionally emptied. Download enqueue, playback and mutations validate their repository-backed movie/series identity, and notification hosts reset when profiles change. Unidentified cloud files and free-text search history remain filtered because they lack a verifiable title identity; direct cloud playback fails the title check rather than bypassing it. Cloud/history RPC replies use the same filtering as their events. Supporting cloud files requires a trustworthy metadata mapping, which is outside this change.

Validation: all 17 targeted Kotlin kids-policy/configuration/addon-copy tests passed and the runtime was staged. The profile/menu/editor/bridge/download-notification frontend suites passed (103 tests), followed by the updated Home/bridge/menu/notification suites (89 tests). Tests cover unrestricted profile/download routes and profile creation while retaining destination PIN entry, backend feature access without a title check, blocked title operations and filtering download entries by parent title. Generated contracts, the production frontend build, embedded Windows debug-shell build and Supabase RPC contract checks passed (42 client RPCs/50 migration functions). No database or protocol shape changed. The updated debug app was relaunched with both this change and the floating Home fullscreen control. Live feature, rating-filter and scrolled-fullscreen acceptance remain user-led.

### Featured carousel waits for its background — 2026-10-20

React Home starts each featured title's eight-second automatic rotation interval only after `HeroBackdrop` reports that the background bitmap has loaded and decoded. Missing or failed artwork settles normally so automatic rotation remains available. Readiness is scoped to the profile, title and background URL; replacing a title during loading resets its interval even when the hero count stays unchanged. Manual swipe, keyboard and dot navigation remain available while artwork loads, and the existing visibility/drag/reduced-motion pauses remain in place.

Validation: all 19 Home/carousel and backdrop tests passed, including slow image loading, delayed decoding, subsequent slides, replacement titles, cached images, obsolete completions and decode failures. Generated contracts, production frontend and the embedded Windows debug-shell build passed, and the updated debug app was reopened. The user confirmed that the preceding cold-local-cache profile-loading change now feels good; visual acceptance of this independent carousel timing change remains user-led.

### Progressive Home cards after profile switching — 2026-10-20

Desktop Home previously fetched up to four catalog pages (64 titles per shelf) before publishing any cards. This amplified the wait when switching to KidsScreen, whose catalog pages require server-side rating lookups. The Kotlin Home repository now publishes each accumulated page immediately, while the remaining preview pages load with the existing four-worker concurrency limit. Every ready shelf update is published rather than waiting for an eight-result threshold. The React/Tauri Home already renders partial shelves and uses this without a protocol change. Catalog sizes, pagination offsets, custom posters, release filters and bridge kids-policy verification remain in place. Only finished previews receive a fresh cache timestamp; cancelled or failed continuations leave their usable first page visible and retryable.

Validation: all 20 targeted Kotlin loading, bridge Home lifecycle/loading and kids-policy tests passed, along with 70 frontend Home/bridge tests, generated-contract checks, the frontend production build, Kotlin runtime staging and the embedded Windows debug shell build. Regression coverage exercises a first page arriving while continuation is blocked, cancellation, deduplication, item/page limits, nonpaginated catalogs and bounded concurrent loading. The Supabase RPC contract check passed (42 client RPCs/50 migration functions); no schema or RPC shape changed. The rebuilt debug window was launched and responded. Live hosted KidsScreen latency and the installed release's profile-switch journey still require acceptance; the initial manifest/catalog request, rating verification and artwork remain dependent on the external services. This source change does not update the installed release or change the separate KidsScreen service.

The user reported fast loading in the debug build, then requested a cold-cache rerun. The debug app was closed, the persisted addon-manifest payload and backend/WebView content caches were cleared (with a temporary recovery backup), and the final staged debug runtime was reopened. Account/profile/addon/settings data were retained; process-local catalog and kids-verdict caches reset with the worker. Cold local-load feedback remains pending, and hosted KidsScreen/TMDB server caches were not cleared.

### One-time settings copy when creating a profile — 2026-10-19

The rewrite profile editor's creation flow now has a **Settings** card next to the add-on card. It mirrors the add-on card's toggle and profile picker but has no checkable listing, because only profile-level settings are copied. Turning it on requires choosing a source profile; the copy is one-time and does not link future changes. The card is creation-only and does not appear while editing an existing profile. The existing default — a new profile starting from the active profile's settings and Home layout — is unchanged when the option is off.

Kotlin now exposes `ProfileSettingsSync.seedProfileFrom(sourceProfileId, profileId)` and `HomeCatalogSettingsSyncService.seedProfileFrom(sourceProfileId, profileId)`. The active source is exported from local state, including changes not pushed yet; any other source is read from its latest cloud blob, with the primary profile's blob as the same fallback a profile with no row would inherit. The target blob is written before the new profile can be selected, so its defaults are never observed as the first upload. The copied settings cover the settings-page areas already in the sync blob (appearance, posters, Home layout, playback, streams, p2p, integrations, continue watching, tracking and notifications). Add-on inventories, add-on settings and saved provider credentials remain separate. `profiles.create` accepts `settingsCopyProfileId`; a failure after creation returns `PROFILE_CREATED_SETTINGS_COPY_FAILED` so the editor keeps the created profile and blocks a duplicate retry. Guest sessions, which have no cloud settings rows, skip the copy.

Validation: all 30 profile-editor frontend tests passed (including new coverage for selecting a settings source without an add-on list, omitting the option when off or editing, and blocking duplicate creation after a copy failure); Kotlin desktop compilation and the targeted bridge/Home sync tests passed. The cloud-to-cloud copy itself needs a signed-in account and two profiles, so it was not exercised against the hosted backend in this change; the existing profile-settings and home-catalog blob RPCs are unchanged. No database migration or RPC signature changed.

### Kids rating edits reuse the configured key — 2026-10-19

Changing a configured kids profile's maximum age rating no longer asks for its TMDB key again. The React editor accepts the blank replacement-key field for existing configurations and preserves the saved KidsScreen service address during cosmetic/rating edits. Its helper text now accurately describes key reuse. New enrollments and deliberate key replacements still take a personal key.

Kotlin uses the locally saved management token to request an authenticated replacement configuration from KidsScreen's new `POST /v1/configurations/:id/clone` endpoint. The service reuses its encrypted key and language server-side and returns only a new configuration ID/management token. Possessing a manifest ID alone cannot edit/reuse the key. The old configuration remains intact until Nuvio saves its addon/profile policy; failed saves retain the original and attempt to revoke the unused replacement. Successful saves retain the new management token and revoke the old configuration. No API key is downloaded into React or Kotlin for rating-only edits. A device missing the management token must reconnect once to restore management access, reported with a distinct safe error instead of pretending that the configured key is absent.

The matching service source changes are in the separate `C:/projects/kidsscreen` repository (`src/server.ts`, `src/store.ts`, `test/addon.test.ts`, README). They were deployed to the existing production alias `https://kids-screen.vercel.app` as deployment `dpl_7zhBP8s6iHqdKgKzgK29z4CvLfAJ`. Hosted verification used the existing profile's management capability to clone a temporary different-rating configuration without providing/retrieving the TMDB key, verified the new manifest and unchanged original, checked unauthenticated rejection and deleted the temporary configuration. The actual profile policy and existing configuration were not changed by verification.

Validation: all 9 KidsScreen tests/type checks, all 26 profile-editor tests, the frontend build/contracts, and 11 targeted Kotlin configuration/policy tests passed. Tests cover key reuse, no-op saves, replacement keys, missing management authorization, first enrollment, server moves, remote failures, encrypted persistence, distinct configuration ownership and preserving the old rating for rollback. Rust formatting, all 9 Rust tests and the refreshed embedded debug shell build passed. The updated debug app was reopened for user testing. The Supabase RPC contract check also passed. No database schema or RPC signature changed.

### Profile add-on checklist simplification — 2026-10-19

Removed the redundant “Sync all add-ons” toggle from the rewrite profile editor. Selecting a source profile now loads the checklist immediately, selects all available add-ons by default and copies only those left checked. Kids-mode exclusions still apply. New profiles use independent copies; existing live links are retained on unrelated edits. This supersedes the earlier creation UI's all-add-on live-sharing option. Validation: all 23 profile-editor tests and the frontend production build passed. The embedded Windows debug shell was rebuilt and reopened with the updated checklist.

### Profile credentials, recommended subtitles and kids add-on selection (2026-10-19)

Desktop debrid storage no longer pins every profile to profile 1. TorBox, Premiumize, Real-Debrid, provider preferences and pending device authorization now use the active profile's storage namespace. Switching profiles reloads debrid settings before credential sync captures its baseline. Desktop credential pulls preserve locally saved keys when a cloud row does not yet exist and upsert only those missing nonempty credentials; explicit empty-value disconnect tombstones still clear keys. A pull that observes a local edit while waiting for the server is discarded. Device authorization captures the starting profile and rejects delayed start/poll responses after a switch. Existing TMDB, MDBList, AnimeSkip/IntroDB, tracking and media-server storage already uses profile namespaces; account-wide Nuvio authentication remains account-wide. The rewrite removes local credential/settings slots after successful profile deletion so reusing its index cannot recover the previous profile's secrets.

The old shared debrid slot is retained as profile 1's slot. It cannot safely be attributed or copied to other profiles: those users may need to reconnect once, and already overwritten keys cannot be recovered locally. This change enforces profile isolation within the app; it does not introduce an OS credential vault or encrypt the existing desktop preferences format. Explicitly syncing add-ons still shares their configured URLs/settings, including any credentials embedded in those URLs, by design.

Kotlin reconciles the OpenSubtitles Pro manifest (originally the bare `https://opensubtitlesv3-pro.dexter21767.com/manifest.json`; an English-configured URL since 2026-12-05, see above) into every profile's local/cloud add-on inventory when missing, replacing any legacy OpenSubtitles v3 row in place (position and enabled state kept). An existing disabled row stays disabled. There is no profile-editor option for it any more; users can still toggle it in the add-on list. New profiles that are independent (not kids, not syncing add-ons) also get the Nuvio catalog add-on seeded once after their first add-on load.

The add-on sync/import card now sits immediately below Kids profile settings. Cinemeta/AIOMetadata rows are visibly disabled and unchecked while Kids mode is on, even when selected before toggling Kids mode. Kotlin also removes these providers from requested kids copies and from the independent inventory when configuring KidsScreen; source-profile inventories are preserved. Other stream/subtitle providers remain available, and KidsScreen continues to own catalog/search policy.

Validation: 35 targeted Kotlin tests passed across storage restart/disconnect isolation, deleted-slot removal, credential sync, delayed device-auth scope, subtitle reconciliation/disabled state and kids-copy policy. All 404 frontend tests passed; the final editor refinement passed all 23 profile-editor tests again. Generated contracts, frontend production build, Rust formatting, all 9 Rust tests, embedded debug shell build and Kotlin runtime staging passed. The Supabase RPC contract check passed (42 client RPCs/50 migration functions), as did its 3 checker tests. No database migration/RPC shape changed; fresh/upgrade database runs remain CI checks because Docker is unavailable on this Windows host. Live TorBox/Premiumize account authorization, subtitle availability and hosted KidsScreen creation still require external-service acceptance. Automated regression tests use temporary stores and fake provider credentials. The rebuilt embedded Windows debug rewrite was launched successfully: its window responds and the frontend accepted the signed-in session with three existing profiles. Provider-login and subtitle/playback acceptance remain user-led.


### Supabase upgrade-test database isolation — 2026-10-18

GitHub run `39150021770` failed before migrations ran: Docker could not bind the upgrade database to host port 54322 (`address already in use`). RPC-contract and fresh-database checks passed. ECR throttling preceded the failure but the fallback image download succeeded, so it was not the final failure. The log does not identify the port owner; an ephemeral outbound connection is one possible cause.

The disposable upgrade project now uses a unique project/container name and an available port from 15432–15531, below Linux's usual ephemeral connection range. Only its temporary configuration changes; repository/deployed configuration and database migrations are untouched. The helper rejects occupied ports and validates the resulting TOML. Two isolation/occupied-port tests, RPC checker tests and the RPC contract check pass locally, as does Bash syntax validation. Docker is unavailable on this Windows host, so the actual migration run remains a GitHub CI acceptance check.

### Card action popup spring motion — 2026-10-18

Popup image fitting: the shared poster image fills its actual artwork slot with `object-fit: contain`, preserving the entire image on every screen. The previous fixed 390 px image (capped at 45vh) could exceed the parent's 44vh height and be clipped, including poster lettering. The outer card's spring motion is retained; Continue Watching continues to scale its source layout without adding another image crop.

The popup frame now follows the poster's image aspect ratio (source bounds until image dimensions are available) within its width/viewport-height limits, so letterboxing cannot leave square image corners inside a wider rounded frame. Its corner radius scales from the source poster frame's actual radius/width, retaining the user's card rounding instead of imposing a separate popup shape. Regression coverage checks source rounding and image proportions. These image-fitting/rounding follow-ups remain local at the user's request.

All shared `Poster` cards now use this popup unconditionally, including Search/Discover, search results, related titles, people/entity pages and collection pages. The alternate `View details / Manage lists / Toggle watched / Close` popup and its unused styling/imports are removed. All title cards share the artwork preview, library/watched actions, instance-specific source anchors and spring entrance/return. Artwork customization still follows each screen's existing settings. Route coverage includes Search, query results, details, collections and person pages alongside Home, Library and categories. Validation: all 400 frontend tests and the production frontend build pass; live visual confirmation remains pending.

Expanded Home categories (`/catalog/...`) now use this same `HomeActionDialog` and its shared animations, artwork anchoring, add/remove-library and watched-state actions. Poster customization still uses the existing search/catalog artwork settings; the change is limited to the action menu. The popup imports its own styles so direct catalog entry does not depend on visiting Home first.

Category closing follow-up: source keys now include React's stable per-card instance ID for posters and Continue Watching. Cached Home remains mounted behind a category page, so content-only keys could select its hidden copy of the same title; zero bounds then triggered the shrink/fade fallback rather than the return spring. Repeated titles on different shelves had the same ambiguity. Instance keys bind opening, snapshots and return geometry to the actual pressed artwork. A regression includes a hidden cached Home title before the visible category copy. All 30 affected poster/Home/dismissal/geometry tests and the production frontend build pass; live confirmation remains pending.

Landing follow-up: poster anchors now identify the `.poster-frame`, and Continue Watching anchors identify the artwork button, rather than their outer wrappers containing labels and controls. Opening and closing therefore measure the same artwork rectangle. Continue Watching's lifted preview freezes a clone of the source card's computed typography/layout once and scales it as a whole (matching Kotlin's `drawLiftedPoster`), rather than switching between independently styled shelf and popup text. A ResizeObserver fits the frozen layout to the preview slot without frame-by-frame style reads. Regression coverage checks artwork-only target bounds and preservation of source font sizes; live landing verification remains with the user.

Follow-up validation: the full 393-test suite passed after the landing/font fixes; the final catalog route addition passes all 13 targeted action/artwork/dismissal tests and the production frontend build. `git diff --check` passes. Rebuilding the embedded shell was blocked by Windows locking the running `target/debug/nuvio-desktop-shell.exe`; no running app was terminated.

The poster and Continue Watching action popups now follow `core/ui/PosterZoomActionOverlay.kt`: non-bouncy expansion/collapse springs (stiffness 340/460, damping 1, threshold 0.0005), the menu spring (420, damping 0.8, threshold 0.01) delayed 60 ms, title translation, menu scaling from 0.62 around its top edge and row staggering at 0.07 increments. The scrim uses Kotlin's 260 ms standard easing, 45% dimming and 36 px blur, with an 80 ms exit delay and 140 ms menu fade. Browser spring keyframes are sampled once and played through Web Animations; there are no per-frame React updates or layout reads.

The opening animation is installed before paint against untransformed destination bounds, uses top-left geometry and opaque artwork, and no longer competes with a CSS scale/fade. The dialog temporarily allows the travelling artwork outside its scroll box, avoiding clipped flights. The inherited generic dialog blur is explicitly disabled so only one fullscreen blur remains. Outside/Escape dismissal uses the collapse spring, including an interrupted entrance's current bounds; missing source cards shrink/fade in place, and reduced motion skips the animation.

Validation: all 391 frontend tests, the production frontend build, `cargo build --features custom-protocol --locked`, and `git diff --check` pass. Visual smoothness on the user's release host remains unmeasured. This ports the popup entrance/dismissal; existing action execution and destructive card-removal effects are retained.

### Player pause overlay uses the title synopsis — 2026-10-18

The rewrite's `NativePlayback` launch now passes `pauseDescription` into the existing Kotlin player, matching `MetaDetailsScreen`: `meta.description` for movies and the selected video's `overview` for episodes. Previously the omitted argument made the player show the stream's technical description. Missing descriptions are passed as empty text so stream details do not reappear. Artwork, provider/episode labels, description layout and pause timing continue to use the existing Kotlin/native controls.

Validation: `:composeApp:stageBridgeRuntime` and `git diff --check` pass. Live paused-playback acceptance remains pending.

### Release builds hide the startup placeholders — 2026-10-18

The plain "Starting Nuvio…" text in `desktop-ui/index.html` (shown before the React bundle mounts) and the top-right "Connecting to Nuvio…" pill are development diagnostics. They now appear only in dev: a small `transformIndexHtml` plugin in `desktop-ui/vite.config.ts` clears the body placeholder for `vite build`, and `App.tsx` renders the *starting* connection notice only when `import.meta.env.DEV`. The genuine "Connection unavailable" notice still shows in release builds.

### Library layout toggle and Kotlin filter chips — 2026-10-18

The Saved Library header restores the Kotlin layout toggle (horizontal shelves ↔ vertical grid) that the rewrite had dropped, wired to the existing but previously unused `library.setLayout` RPC. It reports the target layout through the Kotlin icon labels (`library_layout_show_vertical`/`_horizontal`) and fades the icon on switch.

The Saved controls row is now a port of `LibrarySavedControls`: Type and List dropdown chips in grid mode (List only for tracker/remote sources) plus the Sort chip in both layouts, each a compact rounded trigger with an anchored menu whose selected row carries an accent check (`NuvioDropdownChip`). The previous native `<select>`s are gone, and labels come from the generated Kotlin string catalog. Grid rendering uses Kotlin's `PosterGridSizing` breakpoints (3–7 columns plus the ultrawide adjustment) instead of `auto-fill`, and the vertical projection mirrors `buildLibraryVerticalProjection` (section selection, type filter, dedupe, provider order).

Validation: `tsc -b`, the frontend production build, and the full 387-test frontend suite pass (new coverage: layout-toggle persistence, sort/list/type chip behavior, the grid breakpoint port and the vertical projection). Visual confirmation on a running build is still with the user.

The Saved shelves also regain their hover scroll arrows (`Scroll <shelf> left/right`), matching the Kotlin `NuvioShelfSection` control and the existing Home arrows; the library no longer hides them. They are sized against the library content's 1.22 zoom so they match Home's physical size (Home itself cancels that zoom).

### Player: paused metadata overlay reverted to the controls — 2026-10-18

With the pause overlay enabled, pausing hid the chrome on the usual idle timeout, but the metadata overlay only flashed before the normal controls came back. The fork's pointer policy (`syncChromeWithPointerPolicy` in `composeApp/src/desktopMain/resources/player-ui/controls.js`) forced the chrome visible whenever playback was paused, and it runs on every native state push — the player poll every 200–500 ms plus the `hideChrome`↔`keepChromeVisible` round trip through Kotlin — so the idle auto-hide that reveals the overlay was undone almost immediately. The desktop runtime likewise keeps `controlsVisible = true` while paused. Because the overlay only shows while the controls are hidden, the two never coexisted.

The policy now yields while a pause is eligible for the overlay (the same rule as `syncPauseMetadataTimer`): in fullscreen, visibility is left entirely to the idle auto-hide timer and to user activity; in windowed mode it still follows the pointer, which is what hides the chrome (and so reveals the overlay) once the pointer leaves the player. Pointer/keyboard activity continues to bring the controls back and hide the overlay. No Kotlin change is needed: the existing `controlsVisible = true` on the pause transition is a one-shot that shows the controls as the pause begins.

Validation: `node --check` on `controls.js` passes. No automated harness covers the embedded player page (`player-ui/`), so live playback verification of the overlay timing is still pending.

### Cold manifest scheduling and stuck KidsScreen refresh — 2026-10-18

Follow-up screenshots and source tracing identified the unresolved cause of KidsScreen staying “Refreshing” across restarts: `toPendingAddon` intentionally seeds uncached enabled sources with `isRefreshing=true`, while initialization and cloud inventory application only launched HTTP work when `!isRefreshing`. A brand-new managed catalog therefore had no fetch job at all; restarting reconstructed the same stuck state. The earlier missing-source repair alone did not resolve this scheduling bug, and the earlier bounded probe's pending state was not evidence of service slowness.

Initialization, cloud reloads, independent snapshot application and enabling unresolved sources now schedule missing manifests regardless of the presentation flag. The existing job registry under `stateLock` remains the authority for suppressing concurrent duplicate requests. Pending-seeding regressions cover both newly constructed and reloaded pending sources, disabled sources and resolved manifests. This applies to any uncached addon, including the KidsScreen source added when converting a profile while importing a playback provider. Existing catalog-only Kids filtering and independent title checks remain in place.

Validation: 19 targeted Kotlin pending-seeding/import/managed-source/Home lifecycle/loading tests passed. A real staged-backend probe of the affected profile (profile 2, now configured as Kids) resolved its previously uncached source and produced six Home shelves/eight featured titles, zero refreshing add-ons and zero add-on errors. Those counts remained stable through profile snapshot inspection, repeated current-profile selection and a fresh backend restart, which reused all eight cached manifests. The prior probe's normal-profile acceptance predates its conversion to Kids. No test profile edits or provider credentials were required for this verification.

The staged fixed backend was launched through the debug rewrite for user testing. At the user's request, the follow-up local installer rebuild was stopped before producing a package; the existing root MSI does not contain this final scheduling fix. No installer rebuild or release is implied by committing these changes.

### Loading after profile editing or cancellation — 2026-10-18

The affected Kids profile's cloud inventory contained only a stream provider and had lost its configured KidsScreen catalog. Kotlin now reconciles the required enabled managed source from the authoritative Kids policy on local initialization and cloud inventory loads, retaining all other providers. This also repairs profiles affected by earlier replacement-style copies without requiring another TMDB key or relaxing parental filtering. Three regression tests cover recovery, idempotence, enabled state/order and ordinary/unconfigured profiles. A live backend probe confirmed restoration of the missing source and a pending loading state through editor inspection and repeated selection; provider networking was still pending during that bounded probe, so this is not a completed catalog-download acceptance test.

Reselecting the current profile now avoids resetting its profile-scoped repositories, including when returning from the editor without saving. An editor regression changes draft fields/import selection then goes back and verifies no mutating RPC or profile-state changes. The other normal profile retained seven Home shelves through inspection and repeated same-profile selection in a local probe. Targeted frontend profile/bridge checks passed 77 tests before the final Kotlin-only recovery changes; six addon import/recovery tests plus nine Home lifecycle/loading tests passed afterward. The original cancellation-triggered failure was not independently reproduced on the normal profile.

### Profile editor layout and additive add-on import — 2026-10-18

Compared the running Compose editor with the rewrite and matched its standalone back/title/fullscreen header, spacing, large identity avatar, rounded elevated cards, name input, circular avatar choices and PIN controls. Retained the fork's Kids configuration, accent color, custom avatar/background and background selection. The edit footer deliberately follows the user's requested arrangement: Delete profile on the left and Save changes on the right on the same row. The import toggle lives in its own Import add-ons card, which remains visible while import is off. Creation retains its existing sync option and full-width primary action.

Editing now offers a one-time import instead of creating/replacing a live add-on link. Kotlin normalizes URLs, preserves the target's existing order, enabled states and custom names, skips duplicate URLs and appends new selected source add-ons. Ordinary edits preserve existing live links; importing explicitly detaches the target while preserving its current list. Source-profile inspection is read-only. Creation retains live all-add-on sharing or independent selected copies; Kids profiles remain independent. Three Kotlin merge tests and nineteen profile-editor tests cover duplicate/configured URLs, order, repeated imports, creation, link preservation, selection and cancellation. The full frontend suite passed 375 tests before the final layout refinements; the targeted nineteen passed again afterward. Visual comparison covered the local Windows Compose/debug app; unavailable remote avatar catalogs were not claimed as live visual acceptance.

### Settings search coverage and result navigation — 2026-10-18

The user could not find **Size range** under Connected Services → Result management because that entire area was absent from the manually maintained index. Added size limits, result counts, per-resolution/quality limits, preferred/required/excluded filters, resolver/cloud/formatting controls, Jellyfin/Emby, P2P/downloads, hover trailers, navigation and additional playback controls. Corrected Addons/Plugins destinations. Search now ranks title matches above descriptions/page matches, normalizes add-on/auto-play spelling and accents/punctuation, handles common synonyms and a single character typo, and ignores common filler in natural queries while still requiring all meaningful words. Breadcrumbs show where results live. Result links carry a setting key; the destination waits for async controls, scrolls to and focuses/highlights the matching row without activating it. Tests cover Size range/file-size queries, aliases/typos/ranking, unique entry keys and end-to-end result navigation without mutations.

### Packaged cast/trailer rows use external styles — 2026-10-18

Cast and trailers appeared vertically on an installed build. Their shared flex/overflow styles lived only in a runtime-created React `<style>` element. Tauri's packaged CSP adds a style nonce to the initial HTML's startup style, so that dynamic element has no matching nonce and is blocked even though `unsafe-inline` appears in the original configuration. Moved both existing static details style blocks into `details-extras.css`, imported by the component, preserving the security policy and cinematic overrides. A headless Edge check with the corresponding nonce-bearing CSP and the actual styles reproduced both rows as block/vertical before the move and flex/horizontal after it. This is a browser layout check, not acceptance on the user's other laptop. Also removed the scroll-revealed condensed title from movie/show details at the user's request; the hero title and navigation controls remain.

### Cold-start Next Up must not block bridge requests — 2026-10-18

A user tested the local MSI on another laptop with no cache and reported delayed cards and “The desktop bridge could not be reached.” Source review found `home.extras.refresh` awaiting up to 16 sequential metadata lookups under the runtime's global RPC mutex. Home addon observers and other requests share that mutex; cold metadata can therefore delay catalog startup and exceed the shell's 30-second request timeout. That error also covers transport failures, so the screenshot alone does not establish the precise failing request on the other laptop.

Home enrichment now returns the local snapshot immediately and resolves Next Up in a cancellable background job, publishing its result through the existing `homeExtras` event. Reset/newer requests invalidate old results, and runtime shutdown cancels outstanding enrichment. Regression tests use suspended metadata and a shared request mutex to check responsiveness, profile reset, latest-result precedence and failure fallback. Kotlin's original `HomeScreen` resolves enrichment in separate coroutine effects with bounded concurrency and uses persisted Continue Watching enrichment; neither original nor rewrite ships movie lists/artwork for offline first launch.

“Bundled defaults” in the earlier entry means bundled URLs/automatic installation, not bundled addon manifest JSON or catalog responses. `DEFAULT_ADDON_URLS` includes Cinemeta and the fork's configured AIOMetadata endpoint. `seedDefaultAddonsIfEmpty` fetches them sequentially only for an empty main profile after inventory settles; an existing account first retrieves its own addon list. `AddonManifestCache` is populated at runtime, uses a 12-hour freshness window, and reuses stale entries while revalidating. No cached user configuration was added to the installer.

Validation for this combined follow-up: 13 targeted desktop tests passed (background enrichment, Home preferences/catalog lifecycle/loading); full frontend suite passed 374 tests, followed by 14 focused Settings search/details navigation tests after final edits; TypeScript/Vite and the optimized local Tauri MSI build passed. Headless Edge reproduced/fixed both row layouts under nonce-bearing CSP. The rebuilt `Nuvio-Setup.msi` in the repo root passed MSI identity, upgrade-version and bundled-runtime verification. All installer builds were local; the earlier GitHub Actions build request was cancelled. A true first-run test on the other laptop remains user acceptance; local checks did not clear account caches or pretend provider downloads work offline.

### Upstream 0.1.31-alpha integration — 2026-10-18

Follow-up live testing found Home stuck on its skeleton despite a successful bridge handshake. A controlled staged-backend probe loaded ten shelves/eight hero items; reopening the rebuilt shell displayed them, so the original stall's exact trigger remains unconfirmed. React now polls the authoritative Home snapshot every five seconds while signed-in Home is empty/loading, preserves profile/revision guards, and offers Retry after sixty seconds. Retry consumes a fresh snapshot and surfaces failures. Three regression tests cover missed events, the loading deadline/retry, and disposal. Home diagnostics contain only epoch/revision/loading/counts. Startup handshake alone is no longer recorded as content acceptance.

Integrated upstream `e808a584e937d3ce148f5e023180586bc3545002` from previous baseline `d4bdf2588d46a4db7131e105efe6bd7576944a1b` on a short-lived rewrite sync branch, preserving the upstream merge. Kotlin/native fixes include buffering/reconnect and Windows renderer/shader changes, player panels/stream information, custom-poster resolution, TorBox large-library loading, restored continue-watching items and P2P engine 0.1.5. Fork DPI/presentation/PiP, subtitle intent, profile policies, image budgets and Tauri release configuration remain intact; the fork release version/build code is unchanged.

The rewrite adds profile-scoped Jellyfin/Emby connection/library settings, backend-driven Home refresh on server changes, native-server playback preparation and YouTube-only stream resolution. Playback settings expose hold-to-speed. MDBList dynamic/liked/external lists use upstream repositories; React gains list visibility and Kotlin sort options, with provider order observation for sections. Credentials remain outside ordinary snapshots. Watch parties and server cloud sync are explicitly deferred/gated because this fork does not host their backend RPCs.

Further parity review adds individual library-list selection and preserves backend section ordering, extracts namespaced poster IDs correctly and carries original poster URLs through the bridge for failed-custom-artwork fallback. The rewrite remains explicitly incomplete and discovered implementation gaps are fixed during sync review. Native episode/source lists also reset comparison caches on empty states so identical results reappear after reload; production-renderer DOM regressions cover this transition and unchanged-node stability. Validation found and repaired an automatically merged native-constructor signature mismatch, Windows file/JAR handle leaks in upstream resource stamping/extraction, and Linux installer assertions that assumed POSIX paths on every host. Static RPC scanning now covers named arguments and watch-party wrapper calls. Database CI covers rewrite/sync branches and bridge source changes. Generated bridge contracts/locales are updated; the UI inventory reads the tracked upstream baseline. Local full desktop tests: 1712 total, zero failures, one skip; frontend: 368 passed; TypeScript/Vite production build, Rust formatting/nine tests/embedded build, RPC scanner regression/contract checks passed. Packaging checks: ten passed, one host-specific skip. All three database CI jobs and all seven platform package jobs passed on application candidate `e922ed5d`; the embedded Windows debug shell was launched afterward with a fresh backend-ready handshake. Cross-platform/provider acceptance evidence and limits are recorded in the [batch report](UPSTREAM_SYNC_2026-10-18.md); the reusable procedure is [UPSTREAM_SYNC.md](UPSTREAM_SYNC.md).

### Agreed upstream integration workflow — 2026-10-18

`AGENTS.md` now records the approved upstream sync procedure directly: start each short-lived sync branch from the latest rewrite, preserve upstream merge ancestry, adapt bridge/React behavior in separate commits, validate the complete rewrite and record implemented/deferred decisions before integrating. The rewrite guide now identifies this as the agreed workflow rather than a proposal. No upstream sync or branch/default-branch change is performed by this documentation update.

### Permanent React/Tauri desktop direction — 2026-10-18

The rewrite is permanently the primary desktop application. React/TypeScript and Tauri own the interface and shell; the existing Kotlin backend and native player remain authoritative. The original Compose application remains available as an upstream reference and development comparison tool. `AGENTS.md`, `CLAUDE.md`, the README and rewrite guidance record this direction without treating outstanding acceptance checks as a reason to return to the old frontend. The rewrite guide proposes short-lived upstream sync branches based on the current rewrite, preserving upstream merge ancestry and adapting bridge/React behavior before integration. No branch/default-branch changes or upstream merge are performed by this documentation update.

### Result management: size filter uses min/max dropdowns — 2026-10-17

The Connected Services → Result management → **Size range** filter previously offered a fixed list of preset ranges. It now opens a dialog with two dropdowns, **Minimum size** and **Maximum size**, each offering Any, 500 MB, 1 GB, 2 GB, 5 GB, 10 GB, 20 GB, 50 GB, 100 GB and **Custom…**. Choosing Custom reveals a GB text field under that dropdown. Save validates the bounds (a custom value must be greater than 0 GB and the maximum must be at least the minimum); Clear resets both to Any. The row summary now reads like `Any`, `Up to 10 GB`, `5 GB+` or `5 GB – 20 GB`.

Covered by `DebridSizeRangeDialog.test.tsx`.

### Player: subtitles stay off after choosing "None" — 2026-10-17

Selecting **None** in the player's subtitle panel turned the subtitle off, but reopening the panel re-selected the previous language (for example English), so the choice looked lost. The panel derived the selected language from the engine's `track-list` `selected` flag, which can still report the old track right after mpv's `sid=no`.

- `PlayerScreenRuntime.refreshTracks` no longer re-derives `selectedSubtitleIndex` from `isSelected` once the user explicitly chose "None" (`subtitleSelectionExplicitlyOff`).
- The subtitle panel and the player-controls subtitle state now use `effectiveSubtitleLanguageKey`/`effectiveSubtitleOptionId`, which force the off language and clear the option when the user explicitly turned subtitles off, instead of falling back to the engine's stale selection.
- The controls-message handlers (`selectBuiltInSubtitleTrack`, `selectAddonSubtitle`) now mark the selection as explicit so automatic selection cannot override it.

Covered by new `SubtitleSelectionModelTest` cases: explicit off beats a stale selected track, and the effective helpers match the engine when not explicitly off.

### Home hero: loading placeholder, no arrows — 2026-10-17

Two featured-hero tweaks in the rewrite Home screen (`desktop-ui/src/features/home`):

- A profile switch can stream shelves in before the featured hero resolves, which left the hero area blank for a moment. `HomePage` now renders the hero-sized shimmer (`.home-loading-hero`, same `--home-hero-height`) whenever the hero is enabled but not resolved while Home is still loading, and removes it once loading settles without a hero. Covered by `HomePage.test.tsx` (shimmer present while shelves show and loading; gone after settling).
- Removed the previous/next arrow buttons from the featured hero. The indicator dots remain, and keyboard arrows, drag/swipe and auto-rotation are unchanged. The unused `.home-hero-arrow` CSS was dropped and the arrow-click test now drives the dots.

### Bundled default add-ons and first-launch add-on warm-up — 2026-10-17

A fresh account used to land on an empty Home until the user added add-ons manually, and the first switch to another profile was slow because that profile's manifests were not cached yet. Both are now handled automatically.

- **Bundled defaults.** `AddonRepository.seedDefaultAddonsIfEmpty` installs `DEFAULT_ADDON_URLS` for a brand-new **main profile** (index 1) that has no add-ons and is not a kids profile: the Nuvio catalog add-on (`https://catalog.nuvio.tv/manifest.json`), which supplies the app's bundled content. It replaces the former Cinemeta + AIOMetadata defaults and requires no user input. It is treated as kids-conflicting (`isKidsConflictingAddon`), so kids profiles never copy it; they use their managed KidsScreen add-on.
- **Seeded once.** `AddonStorage.isAddonDefaultsSeeded`/`markAddonDefaultsSeeded` (desktop, Android, iOS) record that a profile has been considered, so deliberately removing every add-on is not undone on the next launch. Seeding only runs once the add-on list is settled (`profileLoadPending` false and, for signed-in accounts, no `profileLoadError`), so a slow or failed cloud pull is never mistaken for an empty account.
- **Parallel first-launch warm-up.** `AddonRepository.prefetchManifests` now gathers every *other* profile's add-on list — from the cloud (`readProfileAddonSnapshot`, cached back into local storage) for signed-in accounts, or local storage otherwise — and fetches the missing/stale manifests with a bounded concurrency (`MANIFEST_PREFETCH_CONCURRENCY = 4`). `DesktopBridgeRuntime` starts it ~2 s after the active profile settles (down from 8 s), so the first switch to another profile no longer needs a manifest round-trip. The active profile is skipped because its own load already fetches those manifests.

Verification: `:composeApp:compileKotlinDesktop` compiles; add-on/Home/desktop-bridge suites pass under `:composeApp:desktopTest`. First-launch and first-switch behaviour verified by the rewrite preview.

### Faster profile switching: add-on manifest cache and Home catalog reuse — 2026-10-17

Switching profiles used to re-download every add-on manifest and then every Home catalog over the network, so a profile with different catalog add-ons could sit on the Home shimmer for seconds. Manifests are now cached by URL (in memory and persisted) and Home reuses matching cached catalogs, so a profile whose add-ons were fetched earlier in the session — or in a previous run — renders Home immediately.

- `AddonManifestCache` (new) stores the raw manifest response per URL with a 12-hour TTL, a 200-entry cap and a debounced persisted blob (new `AddonStorage.loadCachedManifests`/`saveCachedManifests` on desktop, Android and iOS). Manifests are descriptor-only, so one URL-keyed cache is shared by every profile.
- `AddonRepository` seeds rebuilt pending add-ons from the cache (`toPendingAddon`), re-fetches only missing or stale manifests, revalidates resolved manifests silently (without flipping `isRefreshing`), records successful fetches, logs cache hit/miss counts and fetch durations, and clears the cache when account data is wiped. `initialize()` no longer leaves `profileLoadPending` set for signed-in users once local add-ons are loaded, and `prefetchManifests` warms every profile's add-ons after the active profile settles.
- `DesktopBridgeRuntime` pulls the selected profile's add-ons from the cloud in the background on `profiles.select` instead of making the switch wait, and schedules the warm-up after sign-in.
- The Home catalog descriptor signature (`HomeCatalogDefinitions`) now covers identity only (enabled flag, manifest URL, manifest and catalog content). Transient refresh state and the display name no longer change cache keys, so a background revalidation cannot discard cached sections. `HomeRepository.refresh` keeps its in-memory section cache while a profile's manifests are still resolving, so catalogs shared with a previously visited profile are reused instead of re-fetched.

Verification: new `AddonManifestCacheTest` and `AddonPendingSeedingTest`, plus an updated `HomeCatalogDefinitionTest`; the add-on, Home and desktop-bridge suites pass under `:composeApp:desktopTest`.

### Kids-profile settings are editable — 2026-10-17

Kids profiles can now change their settings. `SettingsLayout` no longer wraps the settings pane in the kids-only `ReadOnlyBoundary`, so every category (Layout, Content & Discovery, Playback, Integrations, About, Advanced and their sub-pages) renders editable controls with no restriction notice. The read-only boundary, its context and the `InlineError` duplicate-message suppression that existed only for it are removed; `InlineNotice` had no other consumer and is gone with the styling it shared.

The bridge no longer rejects settings mutations for kids profiles. `KidsBridge.authorize` still gates content management — profile create/update/delete and kids setup, downloads, cloud, collections, add-on-independent library membership and the media-gated `streams.load`/`details.*`/`library.*` paths are unchanged — but it now admits settings namespaces (`settings`, `appearance`, `posters`, `homePreferences`, `home`, `continueWatching`, `search`, `metadataSettings`, `playbackSettings`, `p2p`, `about`, `advanced`, `downloads.filter`, stream badge/filter settings, `tmdb`, `mdblist`, `debrid`, `simkl`, `trackingSettings`, `integrations`, `plugins`, `addons`, `profiles.rememberLast`) plus `session.signOut` and `app.openExternal`. The allowed/blocked policy is covered by a `KidsBridgeTest` case, and the bridge UI test now asserts a kids profile can toggle settings and dispatch the corresponding requests.

### Windows video sizing and PiP DPI compatibility — 2026-10-17

The previous layout repair checked only the outer native container. mpv creates a separate child HWND; that child can remain small while the container and WebView2 controls already fill the host. The native layout pass now checks the actual mpv child bounds and origin, and asynchronously repairs a mismatch even when the outer layout cache matches. The 500 ms layout timer also catches children created after presentation and repairs paused video without a fullscreen toggle.

The real-video regression also reproduced Windows rejecting an in-process SetParent from the Tauri-compatible player container into a DPI-unaware PiP host. Windows PiP now creates an independent, always-on-top window on the native player's UI thread, using the container's DPI mode. It retains the native drag/resize/aspect handling and existing controls. Close requests restore through the Kotlin coordinator; successful restoration destroys the native PiP host, failed restoration retains it, and player shutdown destroys remaining native windows. Failed SetParent calls preserve the previous layout host and report the Windows error. Resizing a native PiP root no longer moves/resizes that root as though it were an embedded AWT panel. macOS retains its AWT PiP window.

Regression coverage uses generated Y4M video with software decoding rather than only a silent WAV. It checks the actual mpv HWND, independent child shrink recovery, ERROR_INVALID_STATE (5023) from a mismatched-DPI host without changing the active parent, native PiP geometry and resize position, close-to-restore signaling, repeated entry, restoration/disposal and shutdown cleanup. Both real-native tests and all three Kotlin restore tests pass; the Windows DLL and bridge runtime were rebuilt/staged. The local run used the existing temporary init script to exclude the unrelated unfinished DesktopDownloadProgressTest compilation failure. Installed-app visual acceptance remains pending.

### Rewrite player layout diagnostics — 2026-10-17

Temporary-style, privacy-safe layout breadcrumbs for one debugging round: the native bridge emits packed host/container sizes at creation, on every applied layout, on each desync correction (desired + actual), at presentation-show and after reparenting (`bridgeControlsLayout*` events recorded into `%APPDATA%\Nuvio\logs\nuvio-player.log` via the existing presentation-event line). Kotlin records the embedded Tauri HWND, layout-refresh requests and PiP reparent outcomes in the same file; the React playback surface reports webview CSS size on mount and after settling into the shell `bridge-diagnostics.log`. Sizes decode as width = floor(value / 100000), height = value % 100000. Remove or keep once the launch-sizing issue is root-caused.

### Rewrite player surface sizing and PiP reparenting — 2026-10-17

The embedded Windows player now re-asserts its native container size when the controls are presented and whenever the surface is reparented, instead of trusting the cached creation size. The 500 ms layout poller also compares the container's actual size against the host size, so any drift heals without requiring a fullscreen toggle. A `bridgeControlsLayoutCorrected` breadcrumb records each correction. Native reparenting reports real success (verified parent after the move, with late tasks re-validating a possibly disposed PiP host), so Picture-in-Picture only enters its placeholder state when the surface actually moved and otherwise aborts cleanly; restores force a layout refresh in the same way. Kotlin refreshes the native layout on presentation, and the Tauri shell's one-shot fullscreen-toggle flag is no longer retained in frontend playback state. Regression coverage: a real-JNI resize test requires the container to track host resizes after presentation, plus Kotlin reparent-failure and frontend state-hygiene tests.

### Full local-work release replacement — 2026-10-17

The replacement 0.1.27.6 release includes all pending project source, tests, assets, packaging and documentation changes, with desktop build 39 so Windows Installer and the updater can upgrade from the original build 38. It includes KidsScreen profile policies and optional PIN migrations, selective profile add-on copying, read-only kids settings, Home loading and desktop defaults, the branded Windows backend launcher, and the player handoff fix. Temporary chat attachment copies are ignored alongside other local caches.

Completed the pending performance helpers' runtime integration: desktop download progress is coalesced to 250 ms with exact start/final byte counts, Home consumes catalog results with bounded concurrency instead of batch barriers, static image reads enforce their encoded-byte budget before allocation, GIF decode resources close deterministically, and collection animation prefetch waits until playback is needed. Existing targeted tests cover these paths. The original release remains available while replacement CI builds and database checks are validated.

### Rewrite playback event handoff — 2026-10-17

Added `WindowsPlayerPresentationTest` to the bridge suite used by desktop release CI. It uses actual JNI/mpv/WebView2 with a temporary silent WAV, holds warm-up open in the JVM DPI mode, creates an offscreen native host with a different DPI mode, and requires initial controls state, presentation acknowledgement and a visible native container. Restoring a shared browser profile makes this test fail with the original `0x8007139F`; restoring the fix passes. Windows desktop tests now depend on the native build and track the DLL as an input to prevent stale/cached binaries from hiding regressions. Six Kotlin host lifecycle tests also pass. Local execution excluded only the existing unrelated unfinished download test via a temporary Gradle init script; no repository test was disabled.

Live diagnostics identified WebView2 controller creation failing with `0x8007139F` before controls navigation. The JVM warm-up browser uses DPI awareness 0 while the Tauri window uses mode 2. Windows player threads now inherit the host HWND's DPI awareness and WebView2 profiles are partitioned by DPI awareness, keeping those contexts from sharing an incompatible browser process. Native environment/controller failures pause mpv immediately and fail Kotlin's pending presentation acknowledgement, so the existing prepared-host cleanup releases the player without waiting for the presentation timeout. Privacy-safe breadcrumbs cover environment/controller/navigation, controls script errors (line numbers only), initial state, artwork/frame readiness, presentation acknowledgement and React event receipt. Native/Kotlin compilation and runtime staging succeeded. Live logs confirm successful controller creation, state application, presentation acknowledgement and the playing event with the Tauri host; the user confirmed playback works. The standard targeted desktop test command is blocked by the unrelated unfinished `DesktopDownloadProgressTest.kt` referencing a missing `copyDesktopDownload`.

The stream opening screen now accepts the completed playing snapshot for its selected stream even when an earlier native snapshot already reported playing without host/stream details. NativePlayback and the start handler publish these details in separate events; requiring a new transition into playing could leave the opening artwork covering an active player. The selected-stream check and one-time handoff guard remain in place. Regression coverage delivers the native state and host details in separate renders, rejects a different stream's event, and checks that navigation preserves playback. All 56 bridge UI tests, the frontend production build and the embedded Tauri debug build pass. Live playback verification remains pending.

### Profile-switch Home loading and profile actions — 2026-10-16

Home loading now includes the active profile's unresolved add-on inventory and every pending enabled catalog manifest, in addition to catalog requests. Addon state changes publish Home snapshots even when the catalog definition signature is unchanged, so a genuinely empty cloud result can settle promptly. Profile-scoped inventory failures settle with a retryable error and stale responses cannot clear another account/profile's pending state. The old 600ms frontend empty-state timer is removed; existing Home shimmer cards remain visible until source/catalog loading settles. Source manifest failures also report an error when no Home content is available.

The profile list adds spacing between Remember the last profile and Add a profile. The profile editor removes its Profile N footer label and places Delete profile on the left of Save changes in the same flex row, retaining confirmation and primary-profile protection. Validation passed: 70 targeted frontend tests, eight Kotlin Home loading/catalog lifecycle tests, the frontend production build and backend runtime staging.

### Reusable read-only settings and saved-key indicator — 2026-10-16

`ReadOnlyBoundary` supplies a neutral status notice, disabled fieldset, capture guards for control changes/dragging, and shared muted card styling. SettingsLayout activates it for every kids-profile settings screen, covering Layout, Content & Discovery and the other categories without per-page copies. Links remain available for navigation. The shared InlineError component uses the boundary context to suppress a duplicate restriction error (including the BridgeError prefix); unrelated errors keep their normal alert treatment. Backend authorization continues to reject prohibited mutations.

Editing an existing kids profile shows masked placeholder dots and an explicit configured-key hint. The entered value remains empty until the user types a replacement, so cosmetic saves retain the existing service configuration and never submit the dots as credentials. Regression coverage checks disabled interactions, preserved links, neutral permission messaging, genuine errors, returning to editable mode, both settings screens, retaining an untouched key and submitting only a replacement. All 71 targeted component/bridge/profile-editor tests, the frontend production build and embedded Tauri debug build pass. The updated debug rewrite was launched for testing.

### KidsScreen excludes Horror movies — 2026-10-16

KidsScreen 0.1.1 always rejects movies whose TMDB genre list includes Horror (ID 27), including G/PG/PG-13 titles and mixed genres. Movies missing genre metadata are withheld. A shared title-policy predicate enforces this in catalogs, search, metadata and batched eligibility checks used by featured titles, direct details and playback. Movie discover requests also exclude genre 27 upstream; detail verification remains authoritative for search and direct IDs. This follows TMDB's genre classification, with no change to the existing TV rating policy. Eight addon tests pass, including a PG-13 Horror movie returned by upstream search/discovery that is absent from catalog/search results, has null metadata and receives a denied eligibility verdict. The update was deployed to the hosted Vercel service. Automatic approval review blocked restarting the debug rewrite, so cached results need a manual restart or refresh after their expiry.

### Compact profile editor card spacing — 2026-10-16

Create/Edit Profile cards use the form grid's scaled 14px gap without the additional shared settings-section bottom margin. This reduces inter-card spacing from 39px to 14px before UI scaling, while preserving card contents and padding.

### Settings navigation and hosted KidsScreen setup — 2026-10-16

A normal Settings click now opens Settings while a kids profile is active. The previous kids-only click override opened the profile menu, and the route guard also prevented Settings from rendering; both navigation restrictions are removed for Settings routes. Hold/right-click/keyboard profile switching stays available, and existing backend restrictions on content-management mutations still apply. A navigation regression test checks normal Settings entry and right-click profile switching from a kids profile. All 66 targeted bridge/profile-editor tests, the frontend production build, Kotlin runtime staging and the embedded Tauri debug build pass.

The profile editor removes the expandable KidsScreen connection and server-address field. It always sends `https://kids-screen.vercel.app` for setup while retaining the masked TMDB key and age-limit fields; the backend's omitted-address default uses the same hosted service. Existing configured profiles keep their stored endpoint for browsing until reconfigured. Moving an old local configuration through the editor requires the TMDB key so the hosted service can create its own configuration.

### Optional profile PINs for kids setup — 2026-10-16

Kids setup no longer requires creating or entering a main-profile PIN. `20261016170000_optional_kids_profile_pin.sql` replaces the kids-policy RPC and guard function while preserving installed migration history, existing rating settings, authentication/ownership checks and independent add-on restrictions. Its legacy guardian-PIN argument remains accepted for older callers but is unused. Ordinary profile PINs remain optional and protect only the destination profile when switching; the bridge no longer marks every profile locked while kids mode is active. Kids-mode editing restrictions and rating enforcement remain in place.

The editor removes the mandatory PIN field and setup warning. The native shell now recognizes KidsScreen setup/connection/persistence/title errors and returns useful fixed messages instead of the generic operation failure, without forwarding raw backend messages or credentials. Validation covers no-PIN enable/disable, removing an optional main PIN without losing kids policy, preserved account isolation, 25 profile UI tests, targeted Kotlin policy tests, and the shell's error-boundary regression test. The database behavior test passed in a rollback-only transaction before deployment. The follow-up migration was applied to the linked backend and verified remotely: mandatory-PIN checks are absent and optional PIN removal is allowed. The frontend production build, staged Kotlin runtime and embedded Tauri debug build passed, and the updated debug rewrite was launched for user testing.

### Profile sharing layout and kids setup — 2026-10-16

The rewrite profile editor uses the shared settings-row card and typography for the source-profile picker. The selective-copy list uses compact horizontal rows with the checkbox at the right, scaled spacing and scoped label styles that override the generic form grid rule. Enabling kids mode forces ongoing add-on sync off; existing kids profiles also initialize in independent-copy mode. The editor explains that copied providers can support playback while Cinemeta, AIOMetadata and other copied catalogs are excluded from kids browsing. Existing backend policy continues to select only the managed KidsScreen catalog and verify titles independently before playback. UI behavior tests (16 profile-editor cases), the frontend production build and the embedded Tauri debug build pass. The running rewrite was closed for rebuilding; automatic approval review blocked the subsequent restart command, so this rebuilt executable has not been launched.

The separate KidsScreen project now includes a Vercel Node function adapter, route rewrites and encrypted persistent Upstash Redis configuration storage. File storage remains the local default, and Vercel refuses to fall back to ephemeral files when Redis settings are absent. Its deployment guide documents importing the independent GitHub repository, required private environment variables, production-domain access, persistence/revocation checks and changing Nuvio's configurable server address. Seven addon tests pass, including the real adapter with fake Redis/TMDB transports. KidsScreen was subsequently deployed through the authenticated Vercel CLI to `https://kids-screen.vercel.app` on 2026-10-16. The deployment accepts the integration's `KV_REST_API_URL`/`KV_REST_API_TOKEN` names, has a private production encryption key, and its public setup/health routes return HTTP 200. Existing local Nuvio profiles can change the server address in the editor; real-TMDB enrollment and playback acceptance still require the user's key.

### KidsScreen integration and kids profiles — 2026-10-16

The independent KidsScreen project lives at `C:\projects\kidsscreen`. It implements the Stremio HTTP catalog/meta protocol and a batched rating-verification endpoint, backed by a user-supplied TMDB API key. The local default is `http://127.0.0.1:7879`; production connections require HTTPS. Its keys are encrypted server-side, and configured manifest URLs contain an opaque ID instead of the key. Its own repository, Node build/test scripts, Dockerfile, setup page and CI are independent of this repository. Nuvio communicates only over HTTP.

The desktop profile editor exposes Kids account, Maximum Age Rating (G/PG/PG-13), masked TMDB API key, parent PIN and an expandable server-address setting. Enrolling a secondary profile installs the managed catalog, detaches its outgoing add-on link and preserves independent stream providers. Profiles with incoming add-on dependents must unlink them first. The main profile remains the parent profile and must have a PIN. Enabling/disabling/changing restrictions requires that PIN; switching out of a kids profile verifies the parent PIN, including switches to other kids profiles. Kids mode blocks profile edits, installation/settings changes, external URLs, person/entity browsing, comments and cloud/download browsing, and hides download notifications. Offline launch waits for profile identity before opening Downloads.

Home/Search/Discover catalog inputs use the managed KidsScreen manifest. Featured artwork comes from the allowed catalog metadata. The desktop bridge filters media-bearing response/event trees, including featured, library, related and Continue Watching objects; checks direct detail/stream requests; and rechecks the registered title before native playback. Unknown or unverified titles are denied. Policy changes clear the previous media state, stop playback and advance the session epoch. Parent-to-child switches also clear details/stream state. Successful verdicts cache for five minutes, failures for fifteen seconds, scoped by account/server/configuration/rating. Missing service connectivity grants no new access. TV mappings are conservative: TV-14 and TV-MA never qualify; unrated, adult-flagged and conflicting higher classifications are excluded. TMDB series ratings are show-level rather than episode guarantees. Old clients and standalone Stremio installs do not gain these Nuvio enforcement controls.

`20261016120000_kids_profiles.sql` adds profile policy columns and a dedicated parent-PIN-authorized RPC, extends profile pulls, preserves policy across ordinary/older cosmetic pushes, prevents live add-on links to/from kids profiles and protects the main PIN while kids profiles exist. It also adds `extensions` to existing PIN RPC search paths so pgcrypto resolves on hosted Supabase as well as fresh databases. The migration has a database behavior test covering authorization, attempts, persistence, account isolation and guardian protection. RPC contract scanning now includes desktop bridge sources. The migration was applied to the linked hosted backend on 2026-10-16 after explicit user approval. A private, Git-ignored backup of the eight existing profile rows and five affected functions was verified first. Remote verification confirms the recorded migration, all four new fields, the guardian trigger, signed-in RPC access and denial of public execution; the existing eight profile rows remain. Validation passed: six add-on tests using a fake TMDB transport and real local HTTP server, 71 frontend tests, targeted Kotlin policy/catalog tests, both TypeScript builds, the production frontend build, local PostgreSQL migration/behavior assertions, and the RPC contract check. The running local setup page and health endpoint return HTTP 200. After migration approval, the embedded React/Tauri debug executable was rebuilt with the staged Kotlin backend and launched. Diagnostics confirm the backend ready handshake and restoration of the signed-in session with three profiles. A personal API key and a migrated backend are needed for real-TMDB acceptance. No release, installer or remote GitHub repository is published by this work.

### Profile switching, desktop defaults and selective add-on copying — 2026-10-16

Successful switches from the navigation popup and profile management open Home with route replacement, including PIN-protected profiles. Failed switches keep the current page. Desktop theme settings default AMOLED Black to enabled on initialization, reset and missing stored preferences; explicit saved false values remain respected. Episode cards default to List on desktop, including missing fields in older settings payloads and the React loading fallback, while saved Horizontal choices and mobile defaults remain intact.

The profile editor replaces its native source dropdown with the existing themed settings-choice dialog. “Sync all add-ons” starts enabled and retains the live link behavior. Turning it off loads the chosen source's add-ons with every checkbox selected. Saving sends only the checked URLs, removes the outgoing link and writes an independent ordered snapshot, preserving configured manifest URLs and enabled states. This replaces the target's current add-ons; an empty selection means no add-ons. Source load errors block saving and support retry, obsolete source responses are ignored, and removed/unknown selected URLs are rejected by Kotlin. Existing profiles with dependent linked profiles must unlink those dependents before replacing their add-ons, so the copy cannot change another profile's list. Cloud persistence reuses `sync_push_addons`; no migration is required. If a newly created profile's copy fails, the editor directs the user to finish from All profiles and prevents duplicate creation. The new read method is included in the bridge schema and Tauri allowlist. Validation: 39 frontend tests, TypeScript/production build, and targeted desktop Kotlin copy/layout tests pass. Live visual/cloud-copy acceptance remains unverified. Kids-profile enforcement, the independent add-on and personal-key setup are implemented in the KidsScreen integration described above.

### Branded Windows backend launcher — 2026-10-16

Windows runtime staging now builds a native `runtime/bin/Nuvio.exe` with the Nuvio icon, product name and file description. It loads the private `server/jvm.dll` directly using JNI rather than spawning `java.exe`; the shell and backend remain separate processes, both named Nuvio. The supervisor retains its JVM options, token/handshake pipes, restart and shutdown behavior. Release builds require the bundled launcher; development retains the explicit Java override and system-Java fallback when it has not been staged. macOS/Linux continue using their existing launchers. The executable opts into UTF-8 for JNI options on supported Windows versions, resolves JVM dependencies from the private runtime, and runs without a console window. Java bundling smoke-tests the real bridge through the new executable, and MSI validation requires both Nuvio executables. This changes process branding; Windows Task Manager's visual grouping and WebView2 grouping are not guaranteed. No installer or release is produced by this change.

### Debug-only update banner preview — 2026-10-16

The rewrite's About page shows the “Test update banner” row only when Vite's development flag is enabled. Production builds also reject preview activation in the test-banner driver. The regular update check and signed release banner remain available. Frontend coverage checks both development preview activation and production hiding/activation prevention.

### Rewrite parity review corrections — 2026-10-16

Placement animations now measure card layout offsets relative to the rail/grid rather than viewport rectangles. Page scrolling, horizontal scrolling, zoom and existing transforms no longer become false card-reordering deltas on a subsequent render. Hidden/replaced containers reset their measurements, and running animations are cancelled when their cards or container disappear. Actual removal/reordering retains its placement animation.

The collection editor's loading path keeps hook order stable. Drafts are scoped to each editor/profile, commit in order, retain failed text, and must successfully flush before save or completion actions; saving no longer proceeds after a one-second wait or a rejected update. Late company pages and person retries are isolated from later routes. Back restores a saved zero offset, and Catalog restores a real item/offset measured from card coordinates, including header spacing, grid gaps, responsive columns and matching catalog context.

Removal effects retain the original card slot through the last item, target the actual artwork, and discard stale work on profile changes. Sheet drag transforms own the surface after entry, with dismissal continuing from the dragged position. Theme tokens also reach body portals. Card depth uses Kotlin's border coverage and sheen formulas on artwork frames. Supported-platform hover trailers consume separate audio sources, synchronize their position/lifecycle with video, and stay clipped to the preview artwork. These corrections have automated coverage; native visual acceptance and macOS/Linux playback remain separate checks.

### Decode featured artwork before revealing it — 2026-10-16

The Home hero keeps its backdrop off screen until the full image has loaded and decoded, then starts its fade-in. This applies to the first feature on launch and later features, preventing partially decoded artwork from appearing. Obsolete image completions are ignored; failed artwork leaves the hero's text and actions available. Reduced motion reveals the decoded image without the entrance animation.

The same decoded-image gate now covers the title/clearlogo artwork on the left. Its layout space remains reserved while loading, then the complete logo fades in. A failed logo falls back to the plain title, and late completions from a previous feature cannot reveal the wrong logo. Episode rating stars remain unchanged: IMDb's current public linking guidelines require express permission or a commercial content licence for logo use, and this checkout does not establish such permission.

### Rewrite inline trailers and parity handoff — 2026-10-16

Hover trailers play in-app on supported desktop platforms through a new scoped `trailers.resolveHover` bridge method that reuses Kotlin's meta peek, hero-trailer selection, and platform YouTube resolution (no new scraping). Playback honors the `trailerPlaybackMode` capability (`in_app` on macOS/Linux, `external` on Windows), the saved hover-preview trailer/sound/start settings, and autoplay policy (muted start, sound only when permitted). A single-owner policy guarantees one preview player at a time with teardown on takeover, route/profile change, hidden window, unmount, errors, or ending; the poster artwork is always the fallback. CSP `media-src` gains `https:` (matching the existing `img-src` level) so backend-resolved streams can play; no frames, scripts, or connectors change. Hero trailer playback stays behind the bridge's unsupported flag. Native macOS/Linux playback validation is explicitly pending.

Parity handoff: the checklist in `DESKTOP_UI_PARITY.md` moves implemented areas to `built`; nothing is marked user-accepted. Frontend evidence: 51 test files / 293 tests green, `tsc` + Vite production build green, contract and locale `--check` green, `:composeApp:compileKotlinDesktop` green. Locales ship as on-demand chunks (App ~854KB JS; English inlined). Remaining runtime acceptance — paired captures/recordings across themes, viewports, DPI, inputs, and platforms; large-list measurements; installed migration and second-update journeys; macOS/Linux trailer and package checks — requires the native app and is listed as pending, not claimed.

### Rewrite details depth, secondary screens, and localization — 2026-10-16

Details gains a CORS-safe dominant-color service (`details/dominantColor.ts`) keyed by artwork with stale-request discard and negative caching; the DominantColor mode washes the backdrop with a 42% blend instead of the flat fallback. A rAF-throttled scroll listener drives a condensed header title and backdrop dimming through CSS variables with no per-pixel React state. Tabbed sections crossfade with interruption-safe keyed panels. Person (`/person/:tmdbId`) and entity (`/entity/:kind/:entityId`) are dedicated repository-backed routes with loading/error/retry, biography/credits and paginated company/network rails, origin-carrying Back, avatar shared motion with fallback, and generation-guarded fetches; the old inline panels and their stale-overwrite risk are removed. Gated comments gain a detail sheet with review badges, spoiler reveal, position, and previous/next navigation.

Collection folders reorder by pointer drag (single `moveFolder` commit, elevation feedback, drop highlight) alongside the existing keyboard buttons. PIN dots pop with a bouncy spring approximation that never changes verification or lockout behavior and never retains digits; grid↔PIN crossfades match the reference timings. Auth modes crossfade. Downloads opens the backend-managed folder through a new scoped `downloads.openFolder` bridge method (`DownloadsPlatformDownloader.openDownloadsDirectory`, no arbitrary paths) with honest platform-failure errors; the method is registered in the contract schema and Tauri allowlist via `sync-methods.mjs`. Downloaded-show drill-down stays as inline expandable groups with search/offline behavior unchanged.

Localization runs on generated catalogs (`scripts/desktop-ui/generate-locales.mjs`, 26 locales from canonical `strings.xml`, `--check` supported): typed `t`/`tp` with English fallback, `%1$s` interpolation, `Intl`-based plurals/numbers/sizes/dates, RTL detection, device-language first launch, and saved-language rendering with document lang/dir. The hand-maintained tracking copy is scoped to 25 fork-only MDBList keys (verified zero drift on the 87 shared keys); navigation, auth, Back, Downloads, and the language row render translated. Provider content is never translated. Remaining hardcoded surfaces (Home shelves/CW, Search/Discover, Catalog, Library/cloud, details sections, collections, streams, profiles/PIN labels, updater/progress copy, settings bodies) are inventoried below and stay English until migrated key by key.

### Rewrite scroll restoration, hero/hover motion, and removal effects — 2026-10-16

Scroll ownership is explicit: `.main-area` for page routes, `.settings-pane` for settings children; rails and sheets are never saved. A shared `navigation/scrollStore.ts` namespaces numeric offsets by profile, route, and list context (filters/sort/catalog/tab/query) with stale-response guards, bounded cancellable restores, and user-scroll interruption. The shell resets only on forward navigation; Back/Forward restores. Catalog measures its live grid instead of guessing columns/rows. Library, Downloads, collection folders, details, and settings children restore through the same store; Discover/Home keep their existing semantics. Only offsets are retained.

The hero pager tracks pointer drags with 1:1 layer motion, fling/distance settle, snap-back, click-arrow buttons, keyboard support, click-after-drag suppression, reduced-motion and hidden-window autoplay pauses, adjacent artwork preload, and a stable starting item. Hover previews match `HomePosterHoverPreview.kt`: 420dp width, centered placement with 24dp overlap and 16px clamping, 260ms enter (fade/scale/slide), 120ms close delay with 170ms exit, wheel-over-preview dismissal, cross-card interruption, and Escape dismissal.

The Home/Library action overlay lifts from the captured source card and returns to its live bounds, with a fade fallback when virtualization, data, route, or profile changes removed the source. Neighbor placement animates via FLIP on moved keys only. Destructive Continue Watching/Library removal arms a bounded ash effect (transform/opacity DOM particles, no canvas reads), calls the repository exactly once, and restores the card with an error on failure.

### Rewrite card depth, streams, details backgrounds, sheets, sidebar, lists — 2026-10-16

Card depth now follows `CardDepthStyleRepository`/`CardDepthEffect.kt` on all five surfaces (posters, Continue Watching, episode cards, cast, trailers): global enable plus per-surface toggles gate rendering, and edge strength, sheen strength, and edge coverage drive a gradient-only overlay clipped to the card shape. No per-card blur is introduced, and overlays sit on the artwork frame so action buttons stay clickable. The old static poster shadow is removed. Poster hover `will-change` is scoped to hover/focus instead of every card.

Stream badge position (top/bottom) and stream background mode (normal/cinematic) from `StreamBadgeSettingsRepository` are consumed in `StreamsPage`: top placement renders the badge row above the title, cinematic applies a blurred dimmed backdrop. Badge rows scroll horizontally like `StreamCard.kt`. Provider chips use the active accent with on-accent text, carry `aria-pressed`, and have a focus ring.

Details background modes from `MetaScreenSettingsRepository` are plumbed: Normal shows no backdrop, Cinematic the artwork backdrop, DominantColor a dimmed fallback wash until Phase 8 delivers real dominant-color extraction with stale-result handling.

Bottom sheets gain pointer drag-to-dismiss with M3-style distance (quarter height) and velocity thresholds, snap-back, content-scroll arbitration, control-gesture exclusion, and interruption; reduced motion keeps instant behavior. Sheet exit timing moves 220ms → 250ms to match `sheetExitMillis`. The sidebar animates width over 200ms and expands on hover/focus for adaptive, or while the profile stack is open for compact; expanded/classic stay open. The hold-to-open profile gesture is unchanged. Menus gain arrow/Home/End keyboard navigation; dialog actions share an equal-width responsive rule; destructive buttons use the palette danger; dialog fields add hover/focus/disabled/error states; detail/stream skeletons respect reduced motion.

Lists use duplicate-safe logical-ID keys (no index suffixes) across shelves, grids, catalog, and episodes. Library added-date sorting builds one lookup map instead of searching per comparison, and progressive fill restarts on sort/mode/layout changes. The rail observes only its container. Catalog drops the guessed six-column/260px math: it measures the live grid, saves anchors on the real `.main-area` scroller, and restores with bounded cancellable retries. The collection editor types into local drafts committing after a 500ms pause, on blur/Enter, or on unmount; save and navigation wait for in-flight commits. `heightDp` needs no bridge change: it is derived from width (3:2) in `PosterCardStyleRepository`. Hover-trailer flags and the poster transition stay disabled by platform/capability gates; tooltips and native-select restyling are deferred.

### Rewrite derived theme palette — 2026-10-16

The settings bridge now projects Kotlin's full derived `ThemeColorPalette` per theme (accent variant, on-accent colors, focus ring/background, accent gradient, native accent) instead of only background/accent/surface. The React shell resolves the active entry — including the custom theme — from that canonical list, so custom themes use the same lerped surfaces as Kotlin rather than mapping the three raw editor slots directly onto background/accent/surface. AMOLED still overrides only the page background, matching `buildColorScheme`. Shared focus outlines use the palette focus ring.

Shared color tokens follow `defaultNuvioThemeTokens`: sheet/dialog resolve to the elevated surface, popover to the card surface; primary buttons use on-accent content with accent-38% disabled state; settings switches use accent track with on-accent thumb (unchecked: border-default track, muted thumb); dialog scrims use black-56%; form errors use the palette danger. Motion durations tokenize `NuvioTokens.Motion` (sheet enter 300ms / exit 250ms); jelly/spring curves stay with existing navigation motion since springs have no CSS equivalent. Raw custom colors remain only as a fallback for backends predating the projection.

### Automatic installation after update download — 2026-10-16

The rewrite's Update action downloads and verifies the signed package, then immediately starts installation and restart without a separate confirmation button. The banner explains this before downloading and moves directly into installation afterward. A failed download never installs. An installation error keeps the verified download and offers Retry update, avoiding another download or an automatic retry loop. About's isolated banner preview remains a simulation.

### Rewrite welcome and release acceptance — 2026-10-16

The rewrite welcome is now deferred until Home is actually visible after profile selection/loading. It no longer covers sign-in, the profile chooser, other routes or offline Downloads; its existing device-local acknowledgement remains unchanged. A double-click on the navigation Search item opens Search and focuses its field without changing the query or scrolling Discover. The focus request is consumed so returning from details does not repeat it.

New and upgrading installations see a one-time welcome explaining the faster rewritten desktop interface and touchscreen support. A device-local acknowledgement is independent of account/profile and future app versions. The dialog appears on Home after startup and profile readiness, and defers the Continue Watching prompt until dismissed. Offline Downloads remains available without dismissing the welcome first. Failed browser storage still allows dismissal for the current session.

Release CI verifies both macOS DMGs by mounting them read-only on their matching GitHub runner, checking production bundle identity and executable architecture, and running the packaged Java/backend token-guard smoke check. These package checks do not claim interactive macOS migration or playback acceptance. Linux packages retain runner identity, runtime and signing checks; installation/migration testing remains a separate user test on Linux.

### Rewrite Discover and search navigation — 2026-10-15

Back navigation restores the previously rendered poster count in the first grid commit, rather than replacing shorter placeholders above the saved viewport over successive frames. Discover disables browser scroll anchoring, and restoration stops immediately once the saved offset is reachable. This prevents the grid rebuild from shifting the page farther down after returning from details.

Discover saves scroll positions by profile, browser-history entry and selected type/catalog/genre. Returning with Back restores the matching offset, with bounded retries while the poster grid fills. User scrolling interrupts restoration. Fresh navigation, filter changes and entering a search start at the top. Search owns its scroll handling so the shared shell reset no longer overrides restoration. Scroll is saved before opening a card and during scrolling, rather than on unmount after another route may have clamped the shared viewport.

Typing a nonempty search or selecting a recent query resets the shared main scroller immediately, before debounce or returned results. Clearing through the button, Escape or input deletion clears the shared search snapshot synchronously and changes its request identity before asking Kotlin to cancel. Late results from the previous request are discarded, so returning from a Discover title restores Discover. Returning from a title opened in actual search results still retains the query and cached results.

### Rewrite offline downloads and playback sync — 2026-10-15

Downloads reuses the details screen's circular BackButton, returning to Library even after a direct launch. Local search matches movie/show titles and episode titles case-insensitively, ignores surrounding whitespace and combines with status/type filters. Startup starts the existing native internet probe and exposes its condition in session snapshots/events. A confirmed NoInternet result (or the browser's offline-at-launch signal) opens local Downloads without waiting for online authentication or profile selection; the online resume prompt stays suppressed there. Unknown/Checking holds the startup loader, while ServersUnreachable follows normal startup. This is a one-time routing decision; subsequent connectivity loss does not navigate away. The native probe retries every 15 seconds while offline or servers are unreachable.

Playback already persists partial positions, completion and dirty sync keys to the existing profile files. The rewrite now uploads those pending progress entries and watched marks when signed-in connectivity returns, also on an online restart, and retries failures every 30 seconds. It visits every cached account profile without switching the active profile. Progress and watched uploads fail independently; only successful acknowledgements clear dirty keys, and newer local changes remain pending. Account/profile context changes cancel in-flight retry work, and uploads require the authenticated account to own the loaded profile cache. Anonymous sessions do not upload to the cloud. Completion uses the existing player threshold; halfway progress does not mark a title watched. The existing sync RPCs and schema are reused.

### Rewrite Library card actions — 2026-10-15

Saved Library cards reuse Home's poster action dialog for right-click, long-press and the card action button, including the same artwork, library membership and watched actions. Both grid and horizontal shelves share the Poster implementation. The extra per-card “Manage lists” button and the hover ⋯ action button have been removed from the saved Library (actions stay available through right-click, long-press and the keyboard context-menu key). Other screens retain their existing menus.

The Library header restores Kotlin's layout toggle (horizontal shelves ↔ vertical grid) and the Saved controls row uses Kotlin's Type/List/Sort dropdown chips. Fullscreen uses a separate circular control at the top-right of the content viewport, matching Home's 35 px top inset, 52 px button and 24 px icon. Downloads is a labeled link with an icon instead of an icon-only action.

### Download start and completion notifications — 2026-10-15

The rewrite shows a temporary top-center toast, styled after Kotlin's “Back online” toast, after a download enqueue succeeds (including confirmed replacements). Errors and replacement-confirmation prompts do not announce a start. An app-level host follows the existing Kotlin download snapshots and announces transitions into completed with the title and episode, even away from the downloads screen. Initial completed downloads and repeated completed snapshots stay quiet. Messages queue, dismiss automatically, respect reduced motion and use a polite live region. Download progress and completion remain owned by Kotlin.

### Download size filter markers — 2026-10-15

The rewrite's maximum download size control reuses the Settings stepped slider, showing a dot at every selectable 1 GB position and the current size beside its label. Dragging previews the selected step locally and saves on release, keyboard completion or blur instead of disabling the slider for a backend save on every movement. The control retains the backend's size bounds and disables while a save is pending.

### Rewrite Picture-in-Picture restoration — 2026-10-15

The rewrite reuses Kotlin's existing always-on-top PiP window, native video surface and controls. Its main player page now mirrors Kotlin's “Video playing in Picture-in-Picture” placeholder and “Restore to Main Player” button, with Escape also restoring from that page. PiP changes are published through playback snapshots and an allowlisted restore command calls the existing Kotlin coordinator. Previously the placeholder lived only in the invisible Compose helper window, and leaving PiP reparented video and controls into that helper's Canvas. Restore now resolves the same parent as initial playback attachment, returning embedded Windows playback to the Tauri HWND while retaining the Canvas path for the original Kotlin app. A failed native restore keeps PiP available instead of disposing its window. Regression tests cover parent selection, unavailable/failed restores, the placeholder, Escape and bridge-error retry. Installed-app playback acceptance remains to be verified.

Validation: the four selected Kotlin PiP/embedded-host tests, three frontend PiP tests, all nine Rust shell tests, TypeScript/Vite production build and generated-contract check passed. No installer was rebuilt.

### Rewrite screen navigation scheduling

The liquid top bar starts its highlight on pointer-down, while BrowserRouter previously queued route changes through React's lower-priority `startTransition`. Poster mounting and bridge snapshot updates could delay the route commit after the bubble moved. The app now sets `useTransitions={false}` on BrowserRouter so navigation commits at input priority; screens continue to show cached data or loading placeholders while their asynchronous work finishes. Bubble physics and timings are unchanged. A regression test failed with the old configuration because Search remained absent after urgent work was flushed; it now verifies immediate Home, Search, Library and Settings commits and retained Home DOM. This isolates the scheduling issue in tests; installed Windows app latency still needs runtime verification.

### Rewrite shared movie-card sizing and Settings search

Movie cards now derive width, aspect ratio and corners from Home’s rendered metrics, including poster customization and landscape mode. The shared component cancels surrounding page zoom so Search, Library, Catalog, Collections and Details rows retain the same physical size as Home. Grids, rails, labels and loading placeholders use shared spacing and typography; expanded hover previews use the Home component everywhere. An isolated browser fixture measured matching 190.07 × 285.10 poster rectangles across Home, Search, Library and Catalog at the default preset. Continue Watching retains its separate card-style choices.

Settings search ports Kotlin SettingsSearch.kt’s whitespace-separated, case-insensitive all-word matching across title, description, page, section and category, preserving index order and description/context fallback. The field has leading search and trailing clear icons, outlined focus styling and reveal motion; it is available through the visible search button, Ctrl+F and upward scrolling at the top. Clearing returns to category navigation. Search rows use unique index keys, open their concrete settings pages, and dispatch profile/collections/privacy/update targets through existing functionality. Unsupported desktop controls remain excluded. Regression tests cover matching, clear/focus, repeated page targets and the update action.

### Home-return hiccup follow-up

The Windows comparison recorded Home frame gaps of 73–97 ms versus 12–30 ms on Library/Settings, with 636 retained Home poster cards and four snapshot requests on every Home return. Disabling the featured hero did not remove the lag. The Activity cache is replaced by a stable, memoized Home route kept outside the active page's layout while hidden, so poster effects and Home snapshot requests do not restart on return. The Home visibility context pauses carousel rotation and scopes scroll tracking to active Home; scroll positions are recorded on scroll before route hiding can clamp the shared viewport. Memoized collection rows avoid rebuilding the shelf tree just to change Home visibility. Rail edge state updates bail out when unchanged, and poster saved-state subscriptions update only when that card's membership changes; scroll-dismiss listeners attach only for active previews. Bubble physics, visuals and timings are unchanged. Regression coverage verifies retained effects/DOM, profile isolation and restoring scroll without tracking another screen or repeating snapshot requests. The follow-up Windows recording had zero refresh RPCs on Home return and a 55 ms maximum frame gap; the user confirmed improved responsiveness. The temporary diagnostics were removed afterward. The result is an improvement, not a claim of eliminating every dropped frame.

### Rewrite account dialogs and Home return performance

Torbox and Premiumize account dialogs now render through a body portal so scrolling/transformed settings containers cannot trap the popup. Their layout, copy, code panel, manual-key alternative and actions follow Kotlin `DebridDeviceAuthDialog` and `DialogSurface`. Opening an unconnected account starts sign-in automatically; approval polls at the provider interval and closes the dialog after the credential is saved. Open link uses the real verification URL, tapping the code copies it, pasted keys use the existing provider validator, and connected accounts show the disconnect confirmation. Pending authorization uses the same Kotlin storage as Compose and survives dialog dismissal/reopen and app restart. Transient redeem failures retain the pending session with Kotlin's 15-minute watchdog; expiry/denial clears it and retry creates a new code. Private device codes and access tokens stay in Kotlin. Missing Premiumize client configuration has a fixed public error code/message. Tests cover portal placement, StrictMode startup, polling, browser/copy actions, manual validation/save, expiry/retry, disconnection, dismissal, persisted sessions and network failure handling. Live provider authorization requires acceptance testing with the user's accounts.

Home now retains its poster DOM through a React Activity when another screen is active. Hidden effects/subscriptions are suspended, the Home route context stays scoped to Home, and changing profiles discards the cache. Returning no longer recreates every poster card. The navigation caches its width, height and density from resize observations instead of reading computed styles and layout on each spring frame. The SVG path, spring equations, timings and visual styles are unchanged. Regression tests verify retained DOM/state, paused effects, profile isolation, selection animation and the absence of per-frame computed-style reads. Runtime smoothness still needs assessment in the Windows debug app.

Home navigation links and drag selection no longer send `resetHomeScroll` on every return. The existing per-profile Home view state can restore the previous position instead of explicitly jumping to the top. This change is being tested in the Windows debug app; the reported Home-return bubble lag still needs runtime assessment.

### Retained Home, Search, Library and Settings tabs

The remaining main tabs now follow Home's lazy-retention model. Each tab mounts on its first visit and stays mounted for later visits, keyed by the active profile so profile/account changes dispose the whole set. Only the selected tab is laid out (`display: contents`); hidden tabs are `display: none`, marked `aria-hidden`, and cannot take focus. Detail, catalog, downloads, streams and playback routes remain keyed and unretained.

Retention required making the shared-scroll and global-overlay assumptions explicit. Hidden tabs no longer save another tab's `.main-area` offset into their own scroll key, no longer page Discover on unrelated scrolls, and stop Search debounce/paging, Settings Ctrl+F/scroll targeting, carousel rotation and cloud-file picker work until visible. Dialogs, dropdown menus, hover previews and fullscreen portals close or disappear when their tab is hidden. Navigation scroll-frosting reads `.settings-pane` only on Settings routes, since a hidden retained Settings tree now keeps that element in the DOM. Stylesheet `:has()` rules that sized `.main-area` or global dialogs from retained page roots now require an active-tab marker, so hidden Search/Library/Settings trees cannot change another tab's padding, overflow or dialog styling. Page stylesheet imports remain in their original App.tsx positions.

Search keeps its query/results and Library keeps mode, filters and layout. Settings keeps its current sub-route while it is open, but opening Settings from the nav returns to the root; transient dialogs and menus are not restored. Data invalidation stays intentional: Search history and discovery, Library extras/cloud, and Settings metadata refresh on re-entry as they did on remount, while the retained trees themselves do not mount again.

Poster filling now cancels its pending animation frame while a retained tab is hidden and resumes from the existing count when shown. Fully populated shelves stop subscribing to tab visibility, avoiding unnecessary shelf updates. Discover also restores the correct saved offset on Back/Forward between Search history entries while Search remains active. Regression tests cover both paths; all 502 frontend tests and the production build pass. Temporary navigation timing instrumentation was removed after testing; the reported Home-return stutter remains unresolved.

Regression coverage verifies lazy first mount, DOM/effect/state identity across returns and Back/Forward, hidden-tab inaccessibility, profile isolation, Discover and Library scroll restoration without cross-tab saves, and the retained Settings sub-route. All 499 frontend tests and `npm run build` pass. Retention reduces repeat-visit setup but does not remove first-visit work; it is not a separate animation thread and measured smoothness on the user's Windows host remains pending.

### Rewrite episode scrolling and trailer capability

Horizontal episode collections reuse Home's `HorizontalRail`, including circular hover/focus arrows, 85%-width paging, reduced-motion behavior and disabled edges. List episodes retain their vertical layout. Hero trailer previews are now explicitly unavailable in rewrite metadata snapshots: the React details hero has no trailer renderer, and Windows also disables this feature in the original desktop policy. Settings disables the switch with an explanation and directs users to the title's Trailers section. The bridge rejects attempts to enable the missing renderer without changing the saved preference; Rust maps `CAPABILITY_UNAVAILABLE` to a clear fixed message while continuing to redact backend messages. Frontend tests cover episode paging/edges, list mode and the disabled setting; Kotlin and Rust regression tests cover the capability rejection and public error text. The installed executable has not been rebuilt.

### Rewrite resume prompt on launch

The Continue Watching launch toggle previously persisted without any rewrite player tracking, launch consumer or popup. The native rewrite host now records the entered video, clears it on ordinary player exit, and retains it while app shutdown releases the player. After profile selection, the React shell consumes the existing Kotlin resume repository through an allowlisted bridge method and offers Resume or Dismiss with title artwork and progress. Resume opens fresh stream selection with the saved episode, position and artwork; the shared repository supplies the next released episode after completed playback. Disabling the setting discards the saved launch marker. The frontend reuses its consuming request across StrictMode effect restarts and ignores late results from another profile. Regression coverage includes those startup, navigation, dismissal and player shutdown cases. Installed-app close/reopen acceptance remains to be verified; no release installer was rebuilt.

### Rewrite right-click behavior

The React app suppresses the browser context menu on ordinary backgrounds, artwork and navigation. Existing poster, Continue Watching, episode, stream and Settings profile menus keep their own right-click handlers. Inputs, textareas and editable content retain native text-editing menus. The app-level bubbling handler prevents the default menu without stopping custom menu events.

### Rewrite shared fullscreen

The Windows embedded player inherits Tauri's fullscreen mode and requests toggles through the shell. Tauri owns both fullscreen and windowed restore bounds; the player no longer changes the same HWND through a separate JNI fullscreen controller. Shell acknowledgements and resize events update the Kotlin controls. Closing playback preserves the current shell mode, including fullscreen entered in the player after starting from a windowed UI. This applies to stream, cloud and downloaded playback. Regression tests cover inherited fullscreen, acknowledged exit, and preserving fullscreen on close/reopen.

### Rewrite startup from cached profiles

After authentication is restored, the bridge publishes the matching account's cached profiles before pulling cloud profiles and add-ons. A sign-in without cached profiles waits for the first profile pull. The frontend decides whether to show the chooser from session profiles, without waiting for cosmetic catalogs. Profile snapshots hydrate cached avatar choices and schedule remote loading in the background; profile, avatar and background events keep the chooser/editor current. Cloud profile changes also update the session used by the chooser. Late add-on responses are discarded after an account or profile change. Remote login validation remains part of startup.

### Stream search failure recovery and diagnostics

The rewrite's stream metadata truncation preserves UTF-16 surrogate pairs. Previously a description ending at the first half of an emoji produced invalid Unicode, preventing delivery of the stream results (reproduced with Unabomber and Spider-Man: Brand New Day). Optional missing descriptions are projected as empty strings to match the bridge contract.

Stream source tasks and desktop HTTP exchanges have a 60-second deadline. Navigating away cancels HTTP requests. Each source keeps its shimmer until optional debrid availability enrichment and presentation finish, then publishes its settled labels and ordering once. This prevents a temporary P2P list from flashing before TB Instant results. Availability enrichment has a 20-second deadline and falls back to unknown availability; other sources can finish independently. Processing failures settle loading state without allowing cancelled searches to overwrite newer requests. The rewrite stream-event subscription survives serialization failures and returns a visible error. Search phases, elapsed times, counts, and event delivery are recorded in `%APPDATA%/com.nuvio.media.desktop.preview/logs/bridge-diagnostics.log`; diagnostics exclude request URLs, response payloads, and credentials. Searches still fetch fresh sources on every entry.

## Baseline and how to regenerate

- **Upstream branch:** `NuvioMedia/NuvioDesktop` → `Dev`
- **Last shared commit (merge base) when this was written:** `b1e00724` (2026-09-28, "fix(windows): bundle
  jdk.accessibility so Access Bridge doesn't break launch (#747)")
- **Fork-only commits:** 39 non-merge commits (plus 12 upstream-sync merges). About 10 are `bump version` and
  several are CI/docs only.
- **Net diff vs. upstream:** 172 files, +9.9k / −0.8k lines. About 45% of that is the Supabase backend
  (migrations, tests, config).

To check what has changed since this document was last updated:

```bash
git remote add upstream https://github.com/NuvioMedia/NuvioDesktop.git   # once
git fetch upstream Dev
git log --no-merges --oneline upstream/Dev..HEAD          # fork-only commits
git diff --stat $(git merge-base HEAD upstream/Dev) HEAD  # full fork diff vs. upstream
```

Keep this file current: when a fork-only feature or fix lands, add it to the matching section below.

## React/Tauri desktop preview

### Signed rewrite updates and CI delivery — 2026-10-14

The release updater now runs in Rust through Tauri's updater plugin. It checks the stable signed feed at startup and from Settings, downloads with progress, verifies both the artifact signature and its signed installer version, and keeps the verified bytes for explicit Install and restart. The Kotlin backend stops before installation and restarts if installation fails. Concurrent update operations are rejected; a failed download cannot reach installation. The About banner test remains isolated from release actions. AppImage, DEB and RPM update targets select their own package format; Flatpak retains external update ownership.

`desktop-release.yml` now builds the rewrite on Windows x64, macOS arm64/x86_64 and Linux x86_64, including MSI, DMG, AppImage, DEB, RPM and Flatpak artifacts. It stages the real Kotlin bridge and native resources, bundles Java, runs frontend/Rust/bridge tests, signs updater artifacts and publishes a complete `latest.json` plus checksums after all seven builds succeed. MSI verification checks the old UpgradeCode, ProductVersion, executable name and essential bundled runtime files. Release mode/tag/version-bump guards are retained. Generated release configuration uses `com.nuvio.media.desktop`, `Nuvio.exe` and installer/updater version `1.0.<VERSION_CODE>` from the existing desktop version file; GitHub tags, About and the banner retain the marketing version. Staged classpaths are relative. AppImage explicitly includes the native player library/libmpv for dependency deployment; Linux system packages declare their dependencies. Local Windows test packaging now defaults to the migration MSI, not the separate NSIS preview installer.

Release assets no longer include the detached `.sig` files (2026-12-08). CI still signs every updater target and `release-manifest.mjs` still reads each `.sig` into `latest.json`, which is the only place the updater reads signatures from; the files are then deleted before checksums are written and assets uploaded, so `SHA256SUMS.txt` no longer lists them either. Releases up to 0.1.41.1 keep their uploaded `.sig` files.

The `desktop-release` environment has `NUVIO_UPDATER_PRIVATE_KEY` and `NUVIO_UPDATER_PRIVATE_KEY_PASSWORD` secrets and a `NUVIO_UPDATER_PUBLIC_KEY` variable. The encrypted key and DPAPI password backup are protected under the current Windows user's `.codex/keys/nuvio-desktop-updater` directory. These keys sign updater packages, independently of OS code signing. No release has been published or installer applied by this change. The real Kotlin-to-rewrite upgrade, custom install locations, next rewrite update, rollback, and macOS/Linux runtime acceptance still need installation testing. The existing version has not been bumped.

Validation: all 144 frontend tests, nine Rust tests, six release packaging/schema tests, 20 Kotlin bridge adapter tests, the production frontend build, native Rust compile, staged Kotlin runtime, Java/native staging checks, PowerShell/Bash syntax and Actionlint pass locally. The full Kotlin desktop suite has eight failures in unchanged image/hero/progress areas and Linux path assertions on Windows (1469 tests, one skipped); release CI deliberately runs the bridge adapter suite rather than unrelated Compose UI tests. Hosted multi-platform package builds and installation acceptance have not yet run.

### Nuvio branding — 2026-10-14

The rewrite's product name, window title and Windows Start Menu folder now use `Nuvio`; the packaging script exports `Nuvio-Setup.exe`. The existing Tauri identifier remains unchanged. This is a display-name change; migration from the Kotlin MSI installation and update delivery still require implementation and installed-app testing. Configuration JSON and PowerShell syntax were checked; no installer was rebuilt.

### Top bar selection animation lifecycle — 2026-10-14

The rewrite's liquid navigation now cancels and clears its animation frame in the selection layout effect's cleanup. Previously, React StrictMode's effect restart cancelled the frame without clearing its stored ID, so subsequent route changes could leave the highlight stuck on Home. A regression test exercises animated Home → Search → Library → Settings → Home selection under StrictMode and checks that unmount cancels all pending frames; reduced-motion coverage remains in place. All 139 frontend tests and the TypeScript/Vite production build pass. The packaged Tauri executable was not rebuilt for this change.

### Combined rewrite verification — 2026-10-14

The TypeScript/Vite production build and all 123 frontend tests pass, including 11 Home Layout tests and nine Collections management tests. Verification adds explicit coverage for catalog visibility and Home switch writes, repository-backed reset, hero selection below the limit, opening an existing editor, cancelling deletion and retaining input/data on failed import. The Kotlin desktop bridge JAR builds and all 13 Home catalog tests plus five desktop navigation tests pass. `git diff --check` is clean. The existing Android-host `HomeCatalogSettingsRepositoryTest` could not execute because `compileAndroidMain` fails on desktop-only `PointerButton`/`button` usages in `MainAppContent.kt` and `PlayerScreenContent.kt`, and `onPointerEvent` in `HomePosterHoverPreview.kt`; these files are unchanged in this work. Visual UI verification remains with the user.


Home Layout mirrors the Kotlin summary, grouped toggles, expandable hero sources, and scrollable catalog rows, including addon subtitles and outlined display-name fields. Drag handles and keyboard arrow controls reorder catalogs through Kotlin with stable keys; pinned collections stay locked and show the same explanation. Hero selection respects the repository limit, collection rows stay read-only, catalog loading/failure/empty states match Kotlin, and successive rename edits are serialized. The appearance snapshot includes addon names, pin state, the selection limit, and manifest status.

Home Layout catalogs and Detail Page Sections now use one reusable row component with Kotlin tablet spacing, typography, visibility switches, Menu drag handles, inset dividers, and bounded scrolling. Detail tab-group chips sit below the summary and preserve the three-member limit, selected-group removal, and non-tabbable/hidden section rules. The bridge observes addon manifests and collections together, synchronizes Home settings before refreshing content, skips unresolved first manifests, and resynchronizes on profile epochs. Saved Home preferences load before manifests arrive. Home renders only Kotlin's selected hero items, including its collection fallback; it no longer substitutes unselected shelf titles.

Playback sliders show discrete tick positions, a segmented track, and a vertical handle while retaining native range keyboard/pointer interaction and the same saved intervals. Skip Segments ports Kotlin's separate Skip Intro detection toggle and Automatic Skipping navigation row, selected-type summary, four-option checkbox dialog with descriptions/checkmarks, and conditional AnimeSkip/IntroDB credential dialogs. Individual automatic types update the shared Kotlin repository without replacing other selections. Changed nonempty IntroDB keys run the same verifier before saving; unchanged keys and clearing skip verification. Credential fields support prefilled editing, explicit Save/Cancel, and the IntroDB visibility toggle. Frontend and bridge tests cover these flows without calling live services.

### Glass top-bar navigation and default layout

Top Bar is now the shared desktop default when no layout preference is stored; existing Sidebar selections remain explicit preferences. The rewrite top bar ports `DesktopNavigationBar.kt` and the `core/ui/jelly` spring equations: equal-width tabs, a 4dp-inset accent selection pill, clipped active/inactive text and icons, press stretching, drag velocity deformation, rubber-band movement, pointer glow and spring return. Kotlin Home/Search/Library icon paths, desktop density breakpoints, 320ms label/surface/sheen transitions and 420ms glow-strength transitions are retained. Hover, keyboard focus, profile popup and the Home/Settings scroll thresholds control frosting; the frosted surface uses a 14dp browser backdrop blur with the original tint and vertical sheen. Adaptive/expanded/compact settings, Settings hold/context-menu behavior and reduced motion are supported. Six physics regression tests pass; the combined frontend suite now passes 123 tests, and the TypeScript/Vite build passes after the final refinements. The isolated browser check confirmed compact geometry and active/inactive clipping; concurrent development overlays interrupted the expanded visual check. The shared Kotlin desktop bridge build and 18 selected Home catalog/navigation tests passed during combined verification. Backend staging and debug-app restart are separate from these checks. Exact rendered comparison against the running Kotlin app remains pending; Chromium backdrop blur and Haze are different renderers.


Collections management now follows Kotlin `CollectionManagementScreen`: a standalone sticky header with Back, fullscreen, Copy JSON and Import actions; collection/folder count card; full-width New Collection button; compact folder-count/pinned cards with drag handles, edit and delete actions; and the original empty state. Import validates through `CollectionRepository` before replacing the active profile’s collections, with inline errors and a single Import action. Export writes the repository JSON directly to the clipboard, with a failure modal. Pointer dragging and keyboard Arrow Up/Down on the reorder handle use the existing persisted move action; deletion retains confirmation. Editor and folder-browsing routes continue to use the existing Kotlin bridge. Focused regression coverage checks navigation, empty/populated screens, clipboard failure, invalid/valid imports, reordering and deletion failures.


Every rewrite stream entry, including autoplay and Continue Watching, calls `StreamsRepository.reload` to cancel the old search and fetch fresh source results. Add-on requests send `Cache-Control: no-cache, no-store`; desktop HTTP has no local disk response cache. Request-scoped RPC snapshots and explicit post-activation events prevent stuck loading, while newer events/requests take precedence over late replies. Starting a request clears stale selection state; explicit manual selection ignores autoplay candidates. Regression coverage includes repeated manual entry and autoplay starts for the same title. Expanded Home catalogs replace header Back/Refresh buttons with a reusable top-left circular `BackButton`, also used by title details; failed catalog loads retain their inline retry action.

Details and stream selection share the same 65% → 72% black backdrop gradient. Stream artwork brightness matches the details backdrop's 90% compositing strength; the playback loading screen retains its existing shading.

The edit profile screen includes a bottom Delete profile button for secondary profiles, using the existing `profiles.delete` bridge operation. Confirmation supports cancellation, prevents duplicate submissions and remains open on failures; successful deletion returns to Profiles. The primary profile remains protected. Editor tests cover cancellation, success, errors and primary-profile protection.

Profile PINs use a shared Kotlin-style four-dot numeric keypad in the chooser, profile menu and editor, with automatic submission after four digits, visible failures and a server lockout countdown. Failed setup/removal now throws a bridge error instead of appearing successful. Successful mutations update cached lock flags immediately; account-password recovery reports errors explicitly. `20261012130000_profile_pin_repairs.sql` qualifies bcrypt calls using pgcrypto's installed schema, enforces four-digit PINs, retains account isolation and five failures → five-minute lockout, denies changes/removal during lockout, and broadcasts successful PIN changes to other devices. The repair was applied to NuvioSync on 2026-10-12 with user approval. SQL behavioral assertions passed in an isolated database with pgcrypto installed in both `extensions` and `public`; nine profile UI tests, TypeScript checking and the Kotlin backend build passed. Deployed database lint is clean, resolving the four PIN errors noted in the earlier add-on migration check. No release build was made; live cross-device and visual testing remain separate user checks.

The profile editor replaces the primary-profile one-time add-on copy toggle with “Sync add-ons with another profile” and a required profile selector. `addon_sync_profile_id` is persisted in account-scoped profile caches and the cloud profile pull; existing profile/cosmetic pushes leave this field untouched. Local add-on mutations update every linked member's cache, and supersede older pending pushes from that group. `20261012120000_profile_addon_links.sql` serializes account add-on writes, atomically replicates the full list to group members through the existing `sync_push_addons` RPC (including Kotlin clients), and adds an explicit link RPC returning the authoritative source snapshot. Empty lists, enabled states, names and ordering are preserved; source deletion detaches followers without erasing their lists. Cycles, self-links and cross-account sources are rejected. The old Kotlin editor retains its one-time copy option; the rewrite uses the new persistent link. Signed-in linking preflights server support before profile creation. Tests cover the editor flow, group membership/cache decoding, and database replacement, two-way updates, empty lists, isolation, unlinking, deletion and slot reuse. The migration was applied to the linked NuvioSync backend on 2026-10-12 after user approval. Validation includes five Kotlin group tests, four editor tests (17 frontend regression tests including playback), TypeScript checking, SQL behavioral assertions on an isolated PostgreSQL instance, and the Supabase RPC contract check. The development backend was staged; no release installer was produced. Remote migration history confirms installation. Remote SQL lint reports no new add-on-link function errors; it also reports existing `crypt(text,text)` resolution errors in four PIN RPCs, outside this change. Live two-device interaction remains a user verification step.

Profile selection now displays an isolated React loading overlay matching AppLoadingContent: a 44dp wordmark, 24dp gap and 40dp indicator over the selected profile backdrop. The SVG arc reproduces the Kotlin two-second easing and rotation. The overlay persists through profile reconciliation and Home loading, then fades out over 400ms; failed selection restores the prior session/content. This applies to both the full-screen picker and Settings profile switching. Two regression tests cover Home readiness and failure recovery (five frontend tests total). The supplied Kotlin recording was used as the visual reference. The rebuilt desktop preview was checked by selecting Michael: the logo/arc overlay appeared and loading completed into populated Home. Production frontend and embedded Tauri debug builds pass. Catalog backgrounds retain the previously documented limitation.

The React profile chooser follows `ProfileSelectionScreen` sizing, centered branding, colored circular initials, mesh-style background, staggered entry and press motion. Manage Profiles toggles edit badges and the Add Profile tile on the same screen. Startup respects `rememberLastProfileEnabled`, and `/profiles/choose` is accessible from the Settings profile menu. Selection still uses the Kotlin bridge, with errors and PIN handling retained. Newer authentication-session events now trigger reconciliation instead of being discarded against the loading snapshot epoch; a regression test covers startup without reloading. Custom URL backgrounds and avatars are rendered when supplied; catalog background image loading and exact color-interpolation parity remain migration work. Both installed Kotlin and rebuilt preview pickers were inspected on desktop; preview startup without reload, selection of Michael into Home, reopening from Settings and Manage/Done behavior were verified. Production frontend and embedded Tauri debug builds pass, as do all three frontend workflow tests. PIN entry and saving/deleting profiles were not exercised in this visual pass.

Home-only parity overrides live in `desktop-ui/src/features/home/homeParity.css`, using the Compose hero/gutter/card formulas. The Home action dialog and hover preview now mirror their original layouts; card holds support touch, horizontal rails hide scrollbars and expose hover arrows, and Home restores vertical position and hero selection after Details. Continue Watching merges progress/next-up by recency, splits future episodes only for SPLIT_UPCOMING and supports manual selection and restart without clearing saved progress. `DesktopPlayback.start` gains an optional restart flag in the isolated Kotlin bridge. Home remains partial: detailed motion, artwork/cache differences, collection variants and resume/release-alert behavior still require parity work. See [the comparison record](DESKTOP_HOME_COMPARISON.md).

Continue Watching readiness is based on the initial local snapshot rather than successful remote synchronization. Saved progress appears while sync and Next Up metadata continue in the background; empty snapshots collapse the section. Loading cards reuse Search's `PosterLoadingCard` shimmer, with artwork ratios matching the selected Continue Watching layout. Regression tests cover pending, locally available, empty, failed and profile-switch states.

The shared expanded title preview in Home, Search and Library remains mounted for a 160ms closing fade with a 2% shrink. Closing cards are inert; reopening cancels removal, and reduced-motion settings skip the movement. A regression test checks exit retention, reopening and eventual removal.

Right-click/hold title action dialogs dismiss with a coordinated 160ms fade, 2% shrink and 4px downward movement of the artwork and menu together. The blurred scrim fades independently without animating blur. This replaces competing CSS/Web Animations fades, makes closing controls inert, cleans up dismissal timers, and respects reduced motion. Poster and Continue Watching dialogs share the behavior.

Search renders incremental addon sections while the repository still reports loading, keeping returned shelves mounted and one shimmer row below them until outstanding requests finish. Query changes hide old results during debounce. A bridge/UI regression test covers partial and additive results, completion and query replacement. Downloads has scoped 1.08 content scaling, compact headings, 40–42px controls, smaller artwork and tighter spacing; touch controls retain 44px targets. Its empty-state instructions reflect the stream context-menu download action.

The release-mode Tauri shell launches Kotlin with the packaged backend directory as its working directory rather than the compiler's source checkout. Portable Windows builds include embedded production frontend assets, relative backend classpaths, native resources and a private Java runtime. Generated root executable/backend resources are ignored by Git. These are portable preview builds, not installers; WebView2 remains a Windows prerequisite.

On Windows the Kotlin backend subprocess uses `CREATE_NO_WINDOW`, so bundled `java.exe` does not open a console window at app startup. Its piped ready handshake and diagnostic logging remain available to the shell.

Details extras and watched snapshots now expose the primary playback action using the existing Kotlin series continuity resolver and saved movie progress. The rewrite displays `Resume` / `Resume Sx Ex` (or the resolver's play label), targets the resolved episode, and carries its progress and artwork into stream selection. Completed movies keep `Play`. Details and stream pages ignore cached details for another content id/type; Continue Watching route metadata provides the loading artwork immediately. Artwork elements are keyed by content and image URL so a previous decoded image cannot linger across title changes. Regression tests cover resumed movies, unstarted movies, resumed series routing, and unrelated cached title/episode artwork.

The series episode selector also defaults to the resolved playback action's season, including when progress arrives after episode metadata. Manual season choices take precedence for the current title. A title-specific component key resets the choice when navigating to another series; unavailable seasons fall back to the first regular season (or Specials when that is all the metadata contains).

The bridge restores MainAppContent's cloud-sync lifecycle: authenticated account/profile activation starts `WatchProgressSourceCoordinator` and `SyncManager.pullAllForProfile`, and foreground/background changes start or stop the shared periodic pull and request the shared throttled foreground refresh. Previously only focus changes triggered pulls, so focus before authentication or a later profile selection could leave Continue Watching local-only. The shared coordinator preserves Nuvio Sync/Trakt/Simkl source selection and the existing cloud merge rules; repository updates already publish Home and Home Extras events. Profile activation remains nonblocking. Lifecycle tests cover focus before sign-in, account/profile changes, background polling, guest sessions, and shutdown.

The earlier optional `desktop-ui/src-tauri/tauri.windows-installer.conf.json` configuration produces a separate current-user NSIS preview installation. It has been superseded for migration/release use by the MSI path: `scripts/desktop-ui/package-windows-setup.ps1` validates a prepared backend's relative classpath and bundled Java, stages it, builds the production frontend and shell with the original MSI upgrade identity, and copies the installer to `Nuvio-Setup.msi`. Pass `-BackendDirectory` to use a prepared runtime elsewhere; the default is the portable build's `resources/backend`. Generated installers are ignored by Git. Local packaging is for installed-upgrade testing and does not publish a GitHub release.

Navigation follows the original Kotlin layout: Downloads is reached through Library, and Settings displays the selected avatar with a profile picker on hold (also accessible by right-click or Arrow Down). Content uses independent 1.22 scaling without enlarging the top bar. Discover uses an adaptive poster grid, virtualized grids account for actual card widths, and catalog/Continue Watching/Up Next/collection rows have scroll arrows at both ends. These changes stay inside the isolated React presentation layer.

Continue Watching’s Poster Card Style selector in the rewrite now draws the Kotlin preview diagrams at their original dimensions: a 100×56 landscape Card with bottom shading and a 55% progress bar, a 100×60 Wide card with a 40-wide artwork panel and 60% progress, and a 60×90 Poster with a 45% progress pill and metadata below it. Rounded corners, placeholder opacities, selected checkmarks and accent-colored labels follow the Compose reference. The preview row reserves room for the full Poster diagram so its metadata is not clipped. No build was run for this change because another agent is working in the same checkout.

Settings parity now uses the Kotlin four-category sidebar, nested routes, centered content pane and original-scale row/card spacing. It implements the General subpages for layout, discovery, addons, playback, integrations, Home, posters and Continue Watching; Account, About and Advanced pages; and dialogs for selection, addon/provider configuration, and confirmations. Kotlin bridge additions expose the corresponding preferences, addon metadata/actions, integration state, playback settings and About details. The pages were compared against the installed Windows app, including Account, About, Advanced, Content & Discovery, Playback, Addons and TMDB; the exhaustive checklist remains partial until all nested states and visual states are verified. This migration remains opt-in and does not change the Compose UI or release pipeline.

An opt-in desktop UI migration adds `desktop-ui/` (React/TypeScript presentation and Tauri supervision), `desktop-bridge/` (Kotlin repository adapters and protocol schema), `scripts/desktop-ui/generate-contract.mjs`, and `gradle/fork-desktop-ui.gradle`. The only existing application build edit applies this fork script from `composeApp/build.gradle.kts`. Upstream repositories, storage, sync and native playback are reused. The original Compose launcher and release pipeline are retained during migration. Playback still uses a separate native Compose player window, and the preview does not yet implement every original screen. See [DESKTOP_UI_REWRITE.md](DESKTOP_UI_REWRITE.md) for architecture, coverage, local preview build and upstream merge procedure.

The installed Windows migration test exposed Java class-loading failures when Rust supplied canonical `\\?\` paths. The supervisor now resolves safe, ordinary Win32 paths for the classpath and native resources while retaining containment checks. A Windows regression assertion and CI smoke check of the staged bridge entry point protect this startup path. The first MSI upgrade replaced Kotlin build 33 with rewrite build 34 and preserved all 30 existing app-data files byte-for-byte, but failed backend startup; that build is not suitable for release.

The corrected CI-built rewrite `0.1.27.3` (build 35) then upgraded a restored Kotlin build 33 successfully at the original installation path. The installer preserved all 30 data files byte-for-byte; the installed app connected to Kotlin, retained the signed-in account and three profiles, and loaded Continue Watching and the saved library. Navigation highlights were verified on Home, Library, Search and Settings. The public feed/download/restart cycle and installed macOS/Linux migration remain acceptance work; see the installed-test record in [DESKTOP_UI_REWRITE.md](DESKTOP_UI_REWRITE.md).

Flatpak packaging retains the upstream uchardet archive checksum and adds Debian's byte-identical source mirror after an intermittent HTTP 418 download failure. CI supports a Flatpak-only build target for focused retries; draft/publish still require every platform. The build 35 Flatpak rerun passed packaging and sandbox runtime linkage checks.

The React stream-selection screen now mirrors the Kotlin desktop loading state: it shows active scraper names and four shimmer skeleton stream cards instead of a centered spinner in an otherwise empty results panel.

Preview sign-out is local-authoritative: the bridge reports `session.signOut` as success once local state is cleared even when remote sign-out fails (e.g. offline), and the UI resyncs to backend truth so logout always lands on the login screen instead of stranding the client on a stale epoch with a session-restore error. Wheel input over the portaled poster hover preview is forwarded to the page scroller, so the page keeps scrolling normally while an expanded card is open. The details screen now tolerates dead addon artwork per title (e.g. Cinemeta returning 404 fanart/logo while catalog art still works): a failed logo falls back to the title text and an unloadable backdrop is dropped, matching the original UI, instead of showing a broken image over an empty hero. Episode thumbnails and season posters use the same tolerance via a shared image component that walks thumbnail, series artwork, then nothing, since the original build degrades these silently through its image pipeline. The home hero shelf fallback is capped to the backend's 8-hero limit so its dot indicators cannot explode into dozens when no backend heroes are available. Poster card title/meta typography is unified through the single shared rule (matching Library) after removing Home and Search overrides that drifted in size, weight, and color; the original uses one shared card component everywhere. Returning from a title restores the previous search query and results instead of resetting to Discover. The preview adds an About test hook that shows a fake update banner (tag 9.9.9 with simulated download progress and release notes), mirroring the original debug banner, so the banner UI can be reviewed without a real release. The preview shell targets the Windows GUI subsystem in all builds, so launching the debug app never pops a console window; shell diagnostics remain in bridge-diagnostics.log.

The expanded preview includes profile CRUD/PINs, auth-server/device options, catalog/discovery/history, rich details/entities/watched/shuffle, saved/cloud libraries, collection editing/import/export, downloads, stream filtering/autoplay/P2P, and nested preference/integration/community pages. Colors, sign-in contrast, app scaling, adaptive grids and full-width rails address the initial visual feedback. These features reuse Kotlin repositories; build success is recorded separately from user acceptance. `docs/DESKTOP_UI_PARITY.md` retains incomplete motion, localization, lifecycle, update-installation and delivery work. A 155-file UI fingerprint inventory flags upstream changes; RPC allowlist/type/validator generation lives under `scripts/desktop-ui/`. One existing UI source declaration is changed from private to internal (`SupportersContributorsRepository`) to reuse its community service. No release version or CI release pipeline is changed.

---

## 1. Own Supabase backend (version-controlled in `supabase/`)

Upstream's client talks to upstream's hosted Supabase project, and upstream keeps that schema private.
Its `.gitignore` even excludes `supabase/migrations/`. This fork runs its own Supabase project, and the
whole backend lives in this repo.

**Schema (`supabase/migrations/`)**, reverse-engineered from the RPCs the client calls:

| Migration | What it provides |
|---|---|
| `20260716050345_sync_foundation` | `set_updated_at` trigger helper, `sync_invalidations` table + `log_sync_invalidation` (feeds Realtime sync invalidation) |
| `20260716050346_watch_progress` | `watch_progress` + event log; full pull, delta pull with cursor, push, delete RPCs |
| `20260716050347_watched_items` | `watched_items` + event log; same full/delta/push/delete RPC set |
| `20260716050349_avatar_catalog` | `avatar_catalog` (readable by anon + authenticated), `get_avatar_catalog` |
| `20260716052538_profiles_and_pins` | `profiles` table and profile PIN locks: bcrypt-hashed PINs (pgcrypto), 5 wrong attempts → 5-minute lockout. RLS is on with **no** policies, so `pin_hash` can't leak through the REST API; all access goes through `SECURITY DEFINER` RPCs |
| `20260716052540_library` | `library_items`, `sync_pull_library` / `sync_push_library` |
| `20260716052541_collections` | User folders/lists (`collections`) |
| `20260716052543_home_catalog_settings` | Per-profile home-screen catalog layout |
| `20260716052544_profile_settings_blob` | Per-profile, per-platform settings blob |
| `20260716052545_provider_credentials` | OAuth/provider tokens sync (pull/push/delete) |
| `20260716052547_addons`, `…48_plugins` | Installed addons/plugins per profile |
| `20260716052549_profile_data_deletion` | `sync_delete_profile_data`: deleting a profile also deletes its data in every table |
| `20260731090000_registered_devices` | `registered_devices` + `register_current_device` (upstream client feature, backend added here) |
| `20260731090001_library_delta_sync` | `library_items_events`, delta cursor + `sync_pull_library_delta`, incremental `sync_push_library_items` / `sync_delete_library_items`. Library primary key becomes `(…, type)` so a movie and a series can share an id. Legacy `sync_push_library` keeps working for older clients |
| `20260814120000_profile_primary_addons_allowlist` | `primary_addons_allowlist` column on profiles (see §3) |
| `20260828120000_membership_and_cosmetic_catalogs` | `member_grants`, member avatar/background catalogs, `get_my_member_access`, `get_my_membership_overview`, `get_member_profile_avatar_catalog`, `get_member_profile_background_catalog`. Upstream 0.1.21 added client calls to these; without them, supporter features failed with `PGRST202`. This fork has no billing provider: membership is granted by hand in `member_grants` (service role only), and non-members get empty results |

**Edge function:** `supabase/functions/delete-account/` deletes the caller's own auth user (JWT verified). Every
table cascades from `auth.users`, so nothing needs per-table cleanup.

**Other backend files:** `supabase/config.toml` (local stack config) and `supabase/README.md` (local verification,
self-hosted deploy, smoke checks and rollback guidance).

**Tests and CI for the backend:**
- `supabase/tests/database/device_and_library_delta.test.sql`: pgTAP suite.
- `scripts/check_supabase_rpc_contracts.py`: static check that every RPC the Kotlin client calls exists in the
  migrations. It excludes the TV-login RPCs (see §10).
- `scripts/test-supabase-rpc-api.sh` / `test_supabase_rpc_api.py`: checks real PostgREST response shapes.
- `scripts/test-supabase-migration-upgrade.sh`: upgrade path from the pre-device/pre-delta schema with existing
  data. The held-back baseline is derived automatically, not hard-coded.
- `.github/workflows/supabase-database-tests.yml`: jobs `rpc-contract`, `fresh-database`, `upgrade-database`. Runs
  on pushes touching `composeApp/src/**/*.kt` or `supabase/**`. The Supabase CLI is pinned to `2.115.0`, because
  newer Postgres images grant anon `EXECUTE` by default and break the "anonymous clients cannot …" assertions.
- `.gitignore`: upstream's `supabase/migrations/` and blanket `scripts/*` ignores are deliberately **not** carried
  over. Re-drop them if an upstream sync brings them back.

Commits: `2e2059c5`, `a9d38dad`, `4602eddb`, `31d82522`, `fb4d0cef`, `329be165`, `b01f6b45`.

---

## 2. Updates come from this fork

- The desktop in-app updater (`AppUpdaterPlatform.desktop.kt`) checks `MichaelCommitsAt3AM/NuvioDesktopButBetter`
  releases instead of upstream's. The Android full flavor and iOS updater configs point here too, with
  pre-releases included.
- **Silent Windows MSI upgrade:** for an `.msi` update, the app writes a small detached script and exits. The
  script waits for the process to release its file locks, runs `msiexec` silently and relaunches the app.
  Previously the app force-exited and left the interactive installer wizard to be finished (or abandoned) by
  hand. If the app can't find its own executable path, it falls back to the old interactive flow.
- A truncated download now reports "download incomplete" instead of a generic failure.
- **MSI versioning:** `desktopReleasePackageVersion` is pinned to `1.0.<VERSION_CODE>`. The fork's MSI
  `UpgradeCode` is fixed, so `ProductVersion` must strictly increase every release. A value derived from the
  marketing version can't guarantee that across upstream syncs. `set-version.sh` now rejects a non-increasing
  version code.

Commits: `eee2644f`, `9d6f9407`, `5f320e3e`.

---

## 3. Profiles

- **"Use primary profile's addons" is now a one-time copy, not a live link.** In upstream, a secondary profile
  with `usesPrimaryAddons` read profile 1's addon list directly, and couldn't add, remove, reorder or toggle
  addons. In the fork, that option **copies** the primary profile's addons into the profile's own list (merged,
  never replacing). After that the profile manages its addons independently. The edit-locks in
  `AddonRepository` are removed.
- **Choose which addons to copy:** when creating or editing a profile, a new "shared addons" card offers
  *Share all* or *Choose specific addons*, with a checklist of the primary profile's addons
  (`PrimaryAddonsPickerCard` in `ProfileEditScreen.kt`). The selection is stored as `primary_addons_allowlist`
  and synced (§1).
- **New profiles inherit settings and home layout:** creating a profile seeds it with the active profile's full
  settings blob (`ProfileSettingsSync.seedProfileFromCurrent`) and home-catalog layout
  (`HomeCatalogSettingsSyncService.seedProfileFromCurrent`) *before* it is first selected. Otherwise its
  defaults could be uploaded first. A secondary profile that still has no remote settings or layout row
  inherits the primary profile's on first pull and saves it as its own. This also covers profiles created
  before the change.
- **P2P settings now sync** as part of the per-profile settings blob (enabled, upload, hide torrent stats).
- **Deleted-profile cleanup:** a profile slot reused after deletion no longer briefly shows the deleted
  profile's addons (`AddonRepository.clearLocalDataForDeletedProfile`).
- **Historical shared debrid connection (superseded on desktop, 2026-10-19):** the original fork pinned provider storage to the primary profile. Desktop now isolates provider accounts, preferences and pending sign-ins per profile; see the profile-credentials entry above. Mobile targets are outside this desktop change.

Commits: `2e2059c5`, `4602eddb`, `93678608`.

---

## 4. Debrid and stream ranking

- **Prefer matching release titles** (`StreamTitlePreference.kt`): the default-on toggle under
  Settings → Streams moves clear title mismatches below matching releases without hiding them.
  Ranking uses parsed release titles, torrent names, filenames, or folder descriptions; it ignores
  punctuation, years and release metadata, and leaves missing or ambiguous titles neutral. A matching
  alternative is required before a mismatch is demoted. Existing ordering is preserved within each tier.
  This applies to stream lists, automatic selection (including next episodes and binge-group choices),
  and debrid result limits before truncation. It works with playable-link resolution on or off and
  adds no network requests or waiting period. `StreamTitlePreferenceTest` covers normalization, fallback,
  setting defaults/persistence, limits and automatic selection.

- **Manual API key entry:** the debrid connect dialog accepts a pasted API key (e.g. Torbox) as an
  alternative to the browser device-code flow. The app validates the key before saving it
  (`DebridSettingsPage.kt`).
- **Language-aware ranking** (`DebridStreamLanguageDetector.kt`, `DebridStreamPresentation.kt`):
  - Detects audio languages from filenames, descriptions and flag/globe emoji. It handles full names, 3-letter
    codes, short uppercase codes that collide with title words ("DE", "CHI"), glued dub/sub tags ("HebDub",
    "PLDUB", "ESub") and camel-cased words ("SubsPlease").
  - A language next to a subtitle marker counts as a subtitle, not audio. Sizes like "14.4 GB" and "DTS-ES"
    are ignored.
  - A stream with no language tag is assumed English, unless it only has a bare subtitle marker or an unlisted
    language. Multi/dual audio counts as including English. This fixes upstream, where untagged English
    releases sank to the bottom and "Required = English" hid them.
  - Once any "Preferred …" rule is customized, results sort automatically. Foreign-only streams go last, then
    the order is resolution, quality, HDR, audio, channels and encode, with an explicit preferred-language tag
    breaking ties before size. The manual "Sort results" setting is hidden.
  - Unit tests: `DebridStreamLanguageDetectorTest`, `DebridStreamPresentationTest`.
- **20 more languages** in the debrid language pickers and formatter labels: Hungarian, Hebrew, Russian,
  Ukrainian, Arabic, Turkish, Tamil, Telugu, Malayalam, Kannada, Dutch, Swedish, Norwegian, Danish, Finnish,
  Greek, Romanian, Thai, Vietnamese, Indonesian.

Commits: `eee2644f`, `6ecbf8c7`.

---

## 5. Streams screen: "Data saver" download filter

- **Downloads type filter label:** the rewrite's combined movies-and-series option now reads “All”; its filter value and behavior are unchanged.
The rewrite's stream-selection bridge now reads string fields from the RPC parameter object instead of treating that object as a JSON primitive. This fixes the `BridgeError` when choosing Data saver (and the same reader used by other stream actions). Invalid or missing fields return `INVALID_ARGUMENT` without mutating the filter. Mode switching continues to use `StreamsRepository` and `DownloadStreamFilter.apply`, matching Kotlin's resolution/source/size rules. Successful switching clears previous action errors. Bridge regression tests cover both modes, malformed arguments, and the All providers filter.

New feature on every platform (`features/downloads/DownloadFilter*.kt`, `StreamsScreen.kt`,
`StreamsTabletLayout.kt`):

- A **Best quality / Data saver** chip next to the addon filter row on the streams list.
- *Data saver* hides streams above user-set limits. A tiny hint shows how many streams were hidden, and an
  empty state appears when everything was filtered out. The limits are:
  - max resolution (default 1080p)
  - allowed source types (default WEB-DL + WEBRIP; also REMUX, BluRay, HDTV, DVD, CAM)
  - max file size (1–20 GB, default 8 GB), a hard cap that always applies
  - max bitrate (1–20 Mbps for 1080p, default 6 Mbps, roughly Netflix's 1080p average), see below
  - whether streams of unknown size are shown (default: hidden)
- **Bitrate limit.** File size alone can't tell a lean encode from a bloated one, since a 3-hour film needs more bytes
  than a 90-minute one. The filter now also compares each stream's average bitrate (size ÷ runtime) with a ceiling:
  - The setting is the ceiling for 1080p H.264. 720p gets 40% of it, SD 35% and 4K 4.5× (raised from 2.5×; see "Large-file fallback" below).
  - HEVC/x265 gets 60% and AV1 50% of the ceiling, because they match H.264 quality at a lower bitrate
    (switch: *Allow less for HEVC / AV1*). Codec is read from the title/filename like resolution and source.
  - The runtime comes from the episode's runtime when the addon gives one, else the title's runtime
    (`DownloadRuntimeResolver`). With no runtime, or no size, the bitrate check is skipped and only the size cap applies.
  - On by default, so existing profiles pick it up (stored configs without the new fields decode to the defaults).
    *Reset to defaults* restores the Netflix-like settings. Rewrite bridge methods:
    `downloads.filter.setBitrateLimitEnabled`, `setMaxBitrateKbps`, `setScaleBitrateByCodec`.
  - `StreamsUiState.contentVideoId` carries the requested video id so the Compose streams list can look up the runtime.
  - Covered by `DownloadFilterBitrateTest`. Not yet done: showing each stream's bitrate in the list, a minimum
    bitrate band, and ranking survivors by closeness to the target.
- **One-tap Download button (movie details).** For people who find the streams list complicated, the rewrite's movie
  details page has a **Download** button next to Play. It searches the title's streams, then offers only the
  qualities that exist (4K, 1080p, 720p) and starts the download straight away, without opening the streams page.
  - The shared logic lives in `commonMain` so mobile can reuse it: `DownloadQualityOptionsLoader` (search + pick) and
    `DownloadQualityPicker` (the choice). Per quality it keeps streams of exactly that resolution that pass the user's
    bitrate budget (a lower bitrate is always fine, which suits old or low-detail titles) and takes the best
    codec-adjusted bitrate, so an efficient HEVC encode beats a bloated H.264 one.
  - Sources: everything except cam/telesync is allowed (the bitrate ceiling already removes remuxes), and the size cap
    scales with the tier so 4K is not blocked by a 1080p cap. With no runtime, 100 minutes is assumed.
  - Bridge: `downloads.qualityOptions` (search and pick) and `downloads.startQuality` (enqueue the chosen option, with
    the same replace-existing confirmation as the streams page). If nothing fits the limits, the dialog offers
    *Browse all streams*.
  - The 4K option reads **4K HDR** when that particular file is HDR (HDR10, HDR10+, HLG or Dolby Vision, from the
    title/filename); a standard-range 4K file stays plain **4K**. HDR is not called out on 1080p/720p.
  - The details-page button is movies only. Covered by `DownloadQualityPickerTest` and `QualityDownloadButton.test.tsx`.
    Mobile has the same flow as a bottom sheet (`QualityDownloadSheet`, opened from an icon after the "more" button in
    `DetailActions`) with the same labels (4K Ultra HD / 1080p Full HD / 720p HD), order and size-only subtitle.
- **Large-file fallback and a realistic 4K allowance (one-tap Download).** 4K web releases were never offered: 4K
  got 2.5x the 1080p ceiling, then HEVC's 60%, so a 4K HEVC file was held to 9 Mbps while real ones run 15-30 Mbps
  (Apple TV 4K episodes about 27 Mbps).
  - `resolutionBitrateFactor` for 4K is now 4.5x (6 Mbps x 4.5 x 0.6 = about 16 Mbps, Netflix's 4K level). This also
    applies to the streams-list data saver. The picker's 4K size cap keeps its old 2.5x (`resolutionSizeFactor`, 20 GB
    at the default 8 GB), so the larger bitrate allowance does not let 36 GB remuxes through.
  - When every stream of a quality is over the bitrate budget, `DownloadQualityPicker` offers the smallest one anyway,
    flagged `overBudget` (it must still have a known size, fit the size cap and not be a cam rip). The sheet labels
    it *Large file* in amber, e.g. "4K HDR · Ultra HD · Large file · 8.2 GB". Bridge field: `overBudget` on each
    `downloads.qualityOptions` option. Mobile shows the same label (`download_quality_large_file`).
  - **4K is picked by plausibility, not bitrate** (`pick4k`). With a ceiling, the only 4K files "within budget" were
    fake or starved ones (a 1.6 GB "2160p" episode beside 9.5 GB Apple TV copies, smaller than the 1080p option).
    4K now has no bitrate ceiling (the 20 GB size cap still applies) and skips files that are under 8 Mbps
    (`MIN_4K_HEVC_KBPS`, scaled by the file's own codec, untagged counts as HEVC), or, among 3+ sized copies, under
    half the median size. Files without a size are skipped. The leanest remaining copy is offered, and a 4K option
    smaller than the 1080p option is dropped. So the *Large file* fallback now only appears for 1080p and 720p.
  - The desktop download sheet now animates like mobile's `AnimatedContent` when the options arrive: the sheet grows
    to the new height (300ms) and the options fade in (220ms after 90ms) instead of snapping (`AnimatedPhase`).
- **480p smaller-file option (one-tap Download).** When 1080p is the best quality on offer (no 4K option, including
  when a fake 4K file was dropped), the picker also offers **480p · SD** as a smaller download. With 4K available
  the sheet keeps exactly 4K / 1080p / 720p.
  - `DownloadQualityPicker.TIERS` now includes `StreamResolutionTier.SD`; `withoutSurplusSd` drops it unless 1080p
    is the top option, and drops it when it is not smaller than every higher option of known size.
  - The SD tier tries line counts in order: 480p, then the closest lower (360p, 240p), then files tagged only
    "SD"/"DVDRip", then 540p/576p (`StreamQualityClassifier.sdHeightOf`). Every group is tried within the bitrate
    budget (SD gets 35% of the 1080p ceiling, 2.1 Mbps by default) before the *Large file* fallback, so a lean 360p
    beats a bloated 480p. With no SD stream the option is absent.
  - Bridge tier id `sd`; the desktop sheet labels it 480p / SD (`QualityDownloadButton`). Mobile's
    `QualityDownloadSheet` shows the same (`download_quality_tier_sd`). Covered by `DownloadQualityPickerTest` and
    `QualityDownloadButton.test.tsx`.
- **Episode downloads and download progress rings.** The same quality sheet downloads a single episode, and the
  Download buttons show progress:
  - The episode actions sheet (right-click or hold an episode) has a **Download** row, shown for released, available
    episodes. It opens the quality sheet with the episode's video id (`downloads.qualityOptions` already accepted
    `videoId`), titled with the episode code and name. It reads *Download again* for a downloaded episode and *View in
    Downloads* while one is running. `QualityDownloadSheet` is a standalone export; `QualityDownloadButton` wraps it.
  - The movie Download button doubles as the download indicator (`useTitleDownload`, `downloadStateView`): a ring
    fills around it while downloading (dimmed when paused), it turns white once downloaded and red if it failed.
  - An episode with a download gets the same ringed download button on the right of its card (bottom-right on
    horizontal cards); the downloads snapshot is matched on parent title + `videoId` (`useDownloadsByVideoId`).
  - While a download is running (downloading or paused), clicking its ringed button, or the menu row, opens the
    Downloads page (`/library/downloads`) instead of the quality sheet; otherwise it opens the sheet (to download, or
    to replace a finished or failed download).
  - Mobile (NuvioMobileButBetter) matches it: the Download row in `EpisodeWatchedActionSheet` and the zoomed episode
    overlay, the ring on the movie button (`DetailIconAction`), `EpisodeDownloadButton` on list and horizontal
    episode cards, and `MetaDetailsScreen(onOpenDownloads)` routing to `DownloadsRoute`
    (`features/downloads/DownloadProgressBadge.kt`).
  - Not done: downloading a whole season, and a Download button for the series' next episode on the details page.
- **Downloads page matches the Kotlin app.** The rewrite's Downloads page (`DownloadsPage.tsx`) now has the Kotlin
  `DownloadsScreen` layout instead of its own tabs, search box, type dropdown, posters and collapsible groups:
  - Header icon buttons for the download filter (`/settings/downloads`) and the downloads folder.
  - **Active** (downloading, paused and failed), **Movies** and **Shows** sections of compact rows: title, episode line
    (`S1 E2 • episode • show`), status text (`Downloading • 1.2 GB / 3 GB`, `Completed • 2 GB`, or the error) and icon
    actions (pause / resume / retry / play, delete), with a thin progress bar while downloading. Clicking a finished
    row plays it.
  - A show row (with its downloaded-episode count) opens `/library/downloads/show/:showId`, which lists that show's
    finished episodes by season; Back returns to Downloads.
  - Delete asks the Kotlin "Delete?" / Yes / No question. Sizes are truncated to one decimal like Kotlin.
    Unlike desktop it replaces an existing download without asking, as mobile's streams screen already does, and
    when nothing fits it points to long-pressing Play instead of offering a button.
- Resolution and source are classified from the stream title/filename/metadata. Size comes from addon hints or
  debrid cache info. Streams with an undetected resolution or source are never hidden for that reason.
- Settings live on a new **Download filter settings** page. You open it from the Downloads screen (tune icon),
  or by long-pressing / right-clicking the chip. Settings are stored per profile.

Commit: `93678608`.

---

## 6. Desktop player

- **Bottom sheet entrance direction:** sheets remain opaque while rising from below the window to their resting position. The backdrop no longer fades the entering sheet, and dialog focus uses `preventScroll` with a non-scrolling clipped backdrop so focusing an offscreen action cannot move the animation's starting position.
- **Bottom sheet motion in the rewrite:** episode action sheets enter from below the window in 300 ms and dismiss downwards in 220 ms, with a fading scrim. Shared presence handling retains the sheet and its data through action, Escape and backdrop dismissal; closing content is inert and focus returns after the exit. Manual stream navigation waits for dismissal. Tracking preference pickers use the same motion when their existing narrow-window bottom-sheet layout applies; centered dialogs keep their current behavior. The native player's bottom-anchored audio, subtitle and speed panels now travel fully from/to below the screen, retaining the existing 220 ms transition and 240 ms removal delay. Reduced-motion settings skip movement and dismissal waits.
- **Rewrite player loading handoff (Windows):** the native player container stays hidden until its controls receive the initial player state, render the opening UI and allow artwork decoding (bounded to 1.5 seconds) and two animation frames (with a 100 ms fallback for hidden WebViews). A presentation acknowledgement reveals the native container and completes the bridge start request; React keeps the existing stream loading screen mounted until then. Native controls readiness alone no longer triggers the visual handoff. Cancellation and the 20-second presentation timeout dispose the partially attached session through the existing prepared-host cleanup. Compose's standalone player retains its immediate visibility.
- **Player preparation during resolution:** opening a stream builds a reusable Compose window alongside URL resolution. On Windows/Tauri its transparent, offscreen, non-focusable host starts the Compose renderer with a themed empty surface; media and native children attach only after resolution succeeds. Existing stream loading artwork, labels, controls and navigation remain unchanged. Cancelling or failing resolution disposes the prepared host, and `playback.stop` can interrupt a start without waiting for the bridge RPC mutex. The stream screen cancels pending starts on Back/Close or unmount, while successful navigation preserves playback. The native controls' existing app-launch warmup remains in use; mpv itself still needs the resolved source.
- **Rewrite keyboard focus:** Tauri's foreground events now reach the existing native-player focus handler. The transparent Compose lifecycle window cannot take keyboard focus, and focus restoration skips its offscreen Canvas. Windows controls restore native and DOM focus when their page finishes loading; delayed focus requests only apply while the player's visible root window is foreground. This covers first playback and Alt-Tab without requiring a click on the video.
- **Rewrite focus after navigation:** the native player also checks the foreground thread's actual focused HWND every 50 ms, independently of bridge RPCs. If Tauri's browsing WebView takes focus after handoff, focus returns to the controls WebView. Cross-thread input queues are temporarily attached when needed for the transfer. Native menus and controls already focused inside the player are preserved, and DOM restoration leaves text fields/panels focused. The existing 500 ms playback-state timer is unchanged.
- ~~Hold Space for 2× speed~~: added by the fork in `9d6f9407`, then **superseded by upstream's own
  hold-to-speed gesture** (`6406c2f8`, `945869a8`), which replaced the fork's `controls.js` code in a sync. The
  fork's `KeyboardHoldSpeedStart/End` actions remain in Kotlin but nothing sends them any more (see
  Housekeeping).
- **Subtitles resolved before playback starts** (fixes a freeze/spinner on the first subtitle switch):
  - Addon subtitle files are downloaded to a local cache on a background thread before mpv sees them
    (`DesktopSubtitleFileCache.kt`). mpv's `sub-add` no longer blocks its core thread on an HTTP fetch.
  - Preferred audio (`alang`) and subtitle (`slang`) languages, or "subtitles off", are passed to mpv at load
    time in all three native bridges (Windows, macOS, Linux). A simple preference then resolves in the same
    demuxer pass instead of a mid-playback track switch. Language codes are expanded to ISO-639 aliases, and
    `gb`/`en-gb` map to English.
  - Initial playback waits until audio/subtitle selection is applied, with a bounded retry so it can never
    hang.
  - Fixed the Linux bridge's JNI `create()` signature. It was missing `preferredAudioLanguages`, which
    silently misaligned every parameter after it.
- **Controls behaviour (`controls.js`):**
  - In windowed mode the controls show while the pointer is over the player; in fullscreen they auto-hide
    after 2.5 s. While paused (with the pause overlay enabled) the idle auto-hide stays in charge of
    visibility so the metadata overlay can appear, instead of the controls immediately covering it again.
  - Clicking a control button no longer stops auto-hide forever. Only keyboard (`:focus-visible`) focus counts
    as interacting.
  - `F` toggles fullscreen. `Esc` exits fullscreen, debounced so one press doesn't toggle twice.
  - The play/pause button follows the user's intent immediately, instead of the engine snapshot that lags by a
    poll interval.
  - Episode panel: rows are no longer rebuilt on every mouse move (fixes thumbnail flicker). It scrolls to the
    current season and episode, and a "Specials" (season 0) entry no longer breaks season selection.
  - Fullscreen toggles send only the fullscreen flag, not the whole controls payload.
- **Keyboard focus after alt-tab:** when the window regains focus, keyboard focus goes back to the Compose
  surface and to the embedded player. Shortcuts like Space work without clicking first (`DesktopWindowFocus.kt`,
  `Main.kt`).
- **Stability (Windows native bridge):**
  - Live-handle registry guarding the JNI boundary against use-after-free and double-dispose.
  - mpv is stopped before its window is destroyed.
  - The player host releases native resources before its HWND goes away.
  - A duplicate Back from the native controls is ignored.
  - Native layout refreshes only when the size actually changes (`refreshLayout`).
- **Skip intro API** now authenticates with an `X-API-Key` header instead of `Authorization: Bearer`.

Commits: `2e2059c5`, `a858b642`, `9d6f9407`, `4e0cd7aa`, `02178f06`.

---

## 7. Desktop window and fullscreen

- **Fullscreen restore no longer collapses the window:** restoring fullscreen at launch now waits until the
  window is really on screen, then re-asserts the fullscreen rect once. Before, it could capture Windows'
  132×37 minimum rect as the restore point and persist it, so every later launch opened as a sliver.
- Fullscreen uses per-monitor DPI-correct bounds resolved natively. This fixes the wrong rect on mixed-DPI
  multi-monitor setups.
- An implausible window geometry (<400×300, NaN) is never saved or loaded. The window has a 400×300 minimum
  size.
- Window state writes are debounced and moved off the UI thread, then flushed on close
  (`DesktopWindowModeStorage.kt`).
- `Esc` exits app fullscreen.

Commits: `2e2059c5`, `7b11ff6a`.

---

## 8. Performance and smoothness

**Startup (desktop):**
- `Desktop.getDesktop()` URI-handler setup (can take seconds on Windows) and the native player library preload
  now run on background threads, so they don't delay the window appearing.
- **Windows:** the native player bridge and its runtime DLLs ship as jpackage *app resources* in the install
  directory. They used to be embedded in the jar and extracted to `%TEMP%` at runtime, a write-then-load
  pattern that antivirus heuristics flag (`prepareWindowsAppResources` in `build.gradle.kts`,
  `NativePlayerBridge.findAppResourcesLibrary`).

**Images (desktop):**
- `NuvioSkiaImageDecoder` decodes artwork straight to layout size with mipmapped linear filtering. It enforces
  payload/dimension limits for untrusted addon artwork and checks for cancellation. This replaces the old
  draw-time `desktopImageScaling` path, which is removed.
- Coil memory/disk caches are sized from physical RAM (memory 128–320 MB, disk 300 MB). The disk cache lives in
  a proper OS cache directory (`%LOCALAPPDATA%\Nuvio\Cache`, `~/Library/Caches/Nuvio`, `$XDG_CACHE_HOME/nuvio`)
  instead of Coil's `%TEMP%` default (`DesktopCachePaths.kt`, `DesktopImageCacheConfig.kt`).
- Memory cache keys are bucketed by role (`NuvioImageCacheBucket`: shelf poster/landscape/logo, hero
  backdrop/logo, collection), so the same URL used as a hero backdrop and a shelf card no longer evicts itself.
  The fallback-poster interceptor re-keys correctly.
- No crossfade and low filter quality on dense shelves to cut render cost during catalog loads.

**Home screen:**
- `HomeRepository` reuses unchanged catalog section instances across publishes, so shelves don't all
  recompose on every batch.
- Poster card style is computed once per shelf instead of once per card.

**Details screen:**
- Details show addon metadata immediately. TMDB enrichment, MDBList enrichment and per-season episode
  metadata then load in the background in stages, instead of blocking the screen. Navigating away cancels
  stale loads.
- TMDB requests are capped at 3 concurrent.
- "More like this" tops up TMDB recommendations with TMDB "similar" titles when there are fewer than 12. If
  Trakt returns nothing, the TMDB recommendations are kept instead of clearing the section.

**Scrolling:**
- Custom desktop fling (`DesktopFlingBehavior.kt`): a lower-friction exponential decay keeps the real release
  velocity, so trackpads glide naturally. Velocity is clamped so a single mouse-wheel notch can't fling to the
  end of a list. Applied to most scrollable screens and panels.
- **Shelf page arrows:** hovering a shelf on desktop shows animated ◀ ▶ buttons that page the row smoothly.

Commits: `2e2059c5`, `a858b642`, `6fe8671e`, `93678608`.

---

## 9. Reliability

- **Addon manifests retry:** a failed manifest fetch retries with exponential backoff (2 s → 30 s, 6
  attempts). This covers cold-start network hiccups that used to leave an addon and its home catalogs empty
  for the whole session.
- `AddonRepository` state is now thread-safe (lock around init/profile/refresh bookkeeping; no duplicate
  concurrent fetches).
- **Continue Watching metadata retry:** entries still missing metadata after a resolution pass are retried
  with bounded backoff, instead of showing a raw id.
- The home screen doesn't re-fire "first catalog rendered" when returning from details.
- Recent searches are capped at 5 displayed entries.

Commits: `2e2059c5`, `a858b642`.

---

## 10. Upstream features gated off on this fork

| Feature | Why | How |
|---|---|---|
| Trakt sync UI | No Trakt credentials are shipped | The Trakt provider card, the Trakt-only "Viewing & discovery" section, the Trakt options in library/watch-progress source pickers, and their settings-search entries are commented out. Client code is kept to ease merges. Release workflows no longer require `TRAKT_CLIENT_ID/SECRET` |
| TV/device-link login ("six-character codes") | Backend RPCs (`start_device_login_session`, `poll_tv_login_session`) and the `tv-logins-exchange` function don't exist here | `ServerConfiguration` sets `tvLogin = false`. The RPCs are excluded from the contract check. Client code is kept |

Commits: `aa65e2a1`, `e50b2d73`.

---

## 11. Diagnostics (desktop)

- `DesktopDiagnostics`: synchronous breadcrumb log at `<data dir>/logs/nuvio-player.log`. It rotates at 8 MB
  to `.previous.log`, catches uncaught exceptions, and copies JVM `hs_err_pid*.log` crash reports into
  `logs/crashes/`. It records startup phase timings, player attach/dispose lifecycle and a 60 s playback
  heartbeat. It never logs URLs, headers or user data.
- `KermitFileLogWriter`: mirrors Info+ app logs into the same file until playback starts, so startup bugs can be
  reported with one file.
- Opt-in image/frame telemetry (`-Pnuvio.desktop.imageTelemetry` / `frameTelemetry`, or the
  `NUVIO_DESKTOP_IMAGE_TELEMETRY` / `NUVIO_DESKTOP_FRAME_TELEMETRY` env vars). Off by default.
- **`StreamLoadTimeline`** (temporary): writes per-playback stream-load timings to `logs/stream-timing.log`.
  It's marked `STREAM-LOAD-TIMELINE` throughout and meant to be removed after testing.
- Extra logging around home catalog settings and empty home publishes.

Commits: `2e2059c5`, `a858b642`, `93678608`, `d18426ff`.

---

## 12. Build, release and CI

- **Versioning:** desktop `VERSION_NAME` is `Major.Minor.Patch.Fork`. See `CLAUDE.md` → Versioning / Desktop
  release process. `set-version.sh` enforces strictly increasing version codes.
- **`desktop-release.yml` adapted for the fork:**
  - Sentry secrets are optional; source-bundle upload is skipped without a token.
  - The AppImage website points here.
  - Release titles are `<base> - Fork update <n>` / `<base> - sync with upstream`, published as Latest.
  - Windows MSI verification looks for native DLLs in app resources.
  - The DEB check accepts file names without the release segment.
  - Markdown-only changes after the bump commit don't block a release.
  - Upstream-sync-only releases get a release note instead of failing on empty notes.
- `pr-template-check.yml` (upstream's PR-template/contribution-policy gate) is disabled on this fork with an
  `if: github.repository == 'NuvioMedia/NuvioDesktop'` guard, so it's skipped here but unchanged for upstream.
- `update-store-source.yml` no longer runs on desktop releases: it always failed looking for an `.ipa`.
- `scripts/linux/configure-desktop-runtime.sh` no longer requires Sentry/Trakt secrets.
- `buildWindowsPlayerBridge` is a typed, configuration-cache-compatible task that rebuilds when its inputs
  change. Upstream used a plain `Exec` that only ran if the DLL was missing.
- `jdk.management` is added to the bundled runtime modules (needed for physical-RAM cache sizing and startup
  timing).
- `gradle.properties`: daemon heaps are reduced to fit a 16 GB machine, and parallel builds are on.
  `gradle/gradle-daemon-jvm.properties` pins the daemon JVM to 21.
- `CLAUDE.md` documents the project and the fork's release process.

Commits: `ebfe83f5`…`010ad2a2` (bumps), `679f78e2`, `5f320e3e`, `9b67e4e3`, `823b3580`, `835f946c`,
`9de1f8f0`, `d28a5791`, `7a2ba793`, `c3776eec`, `c2d15ed2`.

---

## Housekeeping notes

The React rewrite's Settings hold popup follows Kotlin `ProfilePopupContent`: responsive avatar grid (two columns for four tiles), active check badge, Add Profile tile, inline PIN verification and hold/drag selection. It uses the Kotlin 0.96-to-1 scale and fade timing (180 ms enter; 140 ms fade/160 ms scale exit), retaining the popup until dismissal completes. Positioning chooses above/below the Settings trigger with viewport clamping. Episode thumbnails show white progress bars using `WatchProgressRepository.progressForVideo`, excluding completed/watched entries, in both list and horizontal layouts. Stream discovery and debrid resolution use parent-title artwork rather than episode thumbnails, consistent with the native player's opening artwork.

- `scratch_debrid.diff` at the repo root is a leftover working diff (committed in `eee2644f`), not part of
  the app. Safe to delete.
- `StreamLoadTimeline` / `StreamLoadTimelineFile` and the `// STREAM-LOAD-TIMELINE` call sites are temporary
  instrumentation (§11).
- `PlayerControlsAction.KeyboardHoldSpeedStart/End` (and their mapping in `NativePlayerController`) are dead code
  since upstream's hold-to-speed replaced the fork's (§6). Remove them, or keep them to reduce merge friction.
- Several fork changes deliberately comment code out instead of deleting it (Trakt UI, debrid "Sort results",
  TV login) to keep upstream merges simple.

### Rewrite Downloads header controls

The Downloads header groups a compact **Open folder** button and an adjacent sliders icon for **Data saver preferences** at the right edge. The icon keeps an accessible label and hover title, and both controls retain their existing actions and touch targets.

### Rewrite fullscreen Escape shortcut

A root-level keyboard listener exits the Tauri window from fullscreen on Escape across all rewrite screens, including startup, profile selection, and dialogs. It checks the native window state before setting windowed mode and leaves existing control dismissal and Kotlin player shortcuts intact.

### Decoded stream artwork entrance

Stream selection and player-opening backgrounds and title logos now wait for image load and bitmap decode before rendering and fading in. Logo space stays reserved while loading, failed logos fall back to the title, obsolete requests are ignored, and reduced-motion mode skips the fade and title pulse.

### Premiumize connection without an OAuth client

The Kotlin Premiumize integration uses a generated `PremiumizeConfig.CLIENT_ID` from `PREMIUMIZE_CLIENT_ID` in `local.properties`; the fork now defaults to its registered public client ID `350574336`, including when an override is blank. This applies to Kotlin and rewrite builds, locally and in CI. The rewrite now keeps its password-masked API-key field and validated Kotlin save path available after device authorization fails, including missing-client builds. A **Find my API key** button opens the official Premiumize account page. No user credentials or borrowed application IDs are bundled.

Premiumize documents API-key Bearer authentication and device-code OAuth at https://www.premiumize.me/api. Other forks can register an app at https://www.premiumize.me/registerclient and override its client ID through `PREMIUMIZE_CLIENT_ID` in their local/CI properties. This fork’s public client ID is bundled by default; no CI secret update is required. An OAuth client secret is not needed for the existing device-code flow. Real account connection still requires user approval or a valid account API key.

The registered fork client was verified against Premiumize’s live device authorization endpoint: HTTP 200 with a device/user code pair, a five-second polling interval, and a ten-minute lifetime. Full account approval remains a user-driven test.

### Release notes after merging feature branches

Desktop CI falls back to the full commit range when first-parent release notes contain no eligible entries. This lets a release proceed after feature work arrives entirely through merges; the generated draft is still rewritten into user-facing notes before publishing.


## Desktop details cards and trailer categories (2026-10-24)

The React details collection and related-title rows reuse Home’s `HorizontalRail` and circular hover/focus arrows, hide horizontal scrollbars and omit poster three-dot buttons. Right-click and hold actions remain available. Poster frames explicitly clip to their configured rounded shape during hover transforms. The trailer category selector reuses `DropdownChip` with the `DetailTrailersSection.kt` trigger and `Menu.kt` popup styling, selected accent/checkmark and category video counts. This change targets the React/Tauri desktop app only.

Kids setup also disables TMDB cast enrichment (`tmdb_use_credits`) by default after copying another profile’s settings, writing the same preference to local profile storage and its synced settings. Later profile edits and key replacements preserve explicit cast choices. Android storage and common sync policy regression checks cover copied cast-on settings, parent isolation and preserving a later opt-in.

Validation: 72 focused desktop UI tests, 51 desktop Kotlin kids/TMDB/credential tests and 53 Android host tests passed. The React production assets, embedded Windows debug shell, staged Kotlin bridge and Android full debug APK built successfully.


## First-visit metadata enrichment and details overflow (2026-10-24)

Cold TMDB enrichment had a five-second budget, which could discard the result before all requests completed. The mobile details repository now follows the desktop progressive-load lifecycle: publish add-on metadata immediately, enrich in a cancellable per-title job, publish core TMDB data before MDBList/related-title processing, and fetch series episode enrichment afterward. Both clients allow 30 seconds for enrichment, leave expired attempts retryable, cancel obsolete work on title/profile changes, retain original add-on metadata for re-enrichment, and include module switches in the details cache fingerprint. The previously unused `includeEpisodes` switch now actually prevents season requests from blocking core details. Mobile's TMDB payload cache also distinguishes trailer, collection and recommendation switches.

React DetailsExtras previously fetched a one-time snapshot even though the Kotlin repository emits later enrichment updates. It now refreshes on details events without clearing the visible title or resetting the user's trailer category, and ignores late responses belonging to a previous title. Regression tests exercise all three behaviors.

Details rails now inherit their actual 27px content gutter (24px/20px at narrower widths), rather than Home's wider viewport gutter. This keeps both circular arrows inside the visible row and removes the cause of page-wide horizontal overflow. The vertical page scroller additionally clips horizontal overflow. Heading/subtitle and bottom padding are reduced; horizontal scrolling remains available inside each rail. A browser fixture using the built production CSS at 1280px confirmed equal page client/scroll widths, a fully visible 60px round arrow, working track scrolling and a 3.66px heading/subtitle gap.

Credential handling is unchanged. KidsScreen receives the personal TMDB key during provisioning; synced profiles carry its configuration ID, while direct TMDB enrichment reads device-local credentials. A server-side, account-authorized enrichment proxy on KidsScreen is the recommended follow-up for seamless new-device enrichment. No key was added to synced preference blobs, manifest URLs or shipped binaries.

Validation: 73 focused frontend tests (including three first-visit refresh/category/stale-response regressions), 69 desktop Kotlin tests and 75 Android host tests passed. Frontend assets, the staged Kotlin bridge, embedded Windows debug executable and Android full debug APK built successfully. The layout fixture is a geometry check; live TMDB/KidsScreen availability and credential provisioning on a second device remain external dependencies.


## Stable details during progressive enrichment (2026-10-24)

Desktop details retain the current title's decoded backdrop and logo while replacement TMDB artwork loads and decodes, including when a replacement fails. Title/profile changes cannot reuse another title's artwork. The details page and its backdrop remain mounted across metadata updates; skeletons and existing enrichment section ordering are retained. Frontend regressions cover pending decoding, failures, obsolete image completions, identity changes and keeping the page mounted.

The mobile kids visibility projection previously emitted an empty/loading state before every filtering pass, tearing down and recreating the details layout during each enrichment update. Details now opt into retaining only the last sanitized version of the same title while its update is verified. New titles, profiles, policies and denied/error states still clear before publishing verified data; other kids-visible consumers retain their existing behavior. The settings-refresh effect no longer keys itself to metadata arrival/loading, which had repeatedly re-requested the title and reset the layout. Phone/tablet artwork keeps its last loaded painter while enriched replacements load. Mobile flow regressions cover verified-content retention, policy/profile/title boundaries, cancelled responses and unchanged default consumer behavior.

The desktop Trailers section shows one loading card while its videos are pending. Other section skeleton counts are unchanged.

### Independent enrichment sections (2026-10-24)

Both apps publish core metadata while trailers, related titles and collection items load independently. Updates accumulate rather than replacing earlier successful sections, failed optional requests complete their loading state, and navigation cancellation prevents late updates. Disabled cast, artwork and details skip their dedicated requests; cache keys distinguish those options. Existing kids admission and related-title filtering remain in place. Regression tests cover delayed optional responses, empty selections, optional failures and cancellation.

The desktop player preparation overlay now places fullscreen to the left of close in one shared row, matching the player.

### Kids production defaults and duplicate certifications (2026-10-24)

Kids setup initializes both production-company and network enrichment off and synchronizes those choices without inheriting the parent's enabled options. Later explicit choices remain intact. Missing production preferences default off in kids profiles; existing saved preferences are preserved. Both apps normalize repeated slash-separated add-on certifications (such as `PG / PG / PG`) to unique labels at metadata parsing, without changing admission checks or discarding distinct ratings. Parser, shared-policy and Android profile-storage regressions cover the behavior.

### Saved kids key editor (2026-10-24)

Both profile editors display a Key saved row with a green check and Replace key action for configured kids profiles. The masked input is only displayed for new setup or explicit replacement; cancelling clears the draft without altering the saved key. Mobile saves only reconfigure KidsScreen when the kids toggle, rating or key changes, and use the current saved profile as the baseline. Tests cover ordinary edits without a local key, replacement/cancellation and changed policies.

Second-device rating edits now use the trusted KidsScreen `clone-owned` route when the original management token is absent. The service verifies the signed-in account references the enabled kids configuration before cloning its encrypted key, never returns that key, and keeps the original configuration for rollback. Custom endpoints never receive Nuvio session tokens. Client routing/allowlist tests and service owner/expired/unrelated/disabled-account tests cover this path.


## Upstream 0.1.33-alpha integration (2026-10-28)

Upstream `5f99fb4dba1ee43258977abacde7703a27e941fa` adds native player chapters, stream information, badge delivery and external subtitle autosync. The React/Tauri app uses the shared Kotlin/native player, with React Playback settings for chapters and profile-scoped autosync enablement, search mode and tolerance. The bridge initializes and observes autosync preferences and drops the removed eager server-matching warmup. Server title lookup and TMDB original-title caching remain Kotlin-owned. Debrid title removal is combined with the fork's language detector and ranking; module-aware metadata cache keys, native presentation-aware startup, subtitle-off intent and release identity remain intact. See `docs/UPSTREAM_SYNC_2026-10-28.md` for the behavior review, exact history and validation evidence. Desktop version/build remains `0.1.32.1` / `45` until a separately requested release.


## Continue Watching Kotlin removal motion (2026-10-28)

Continue Watching and Upcoming destructive actions now keep the enlarged artwork in place rather than dismissing the popup and shrinking the shelf card. The React ash renderer ports `core/ui/DisintegrationEffect.kt`: 1,500 ms FastOutSlowIn progress, 130 columns capped to the desktop 26,000-grain budget, sampled artwork colors/shading, the same diagonal wavy front, per-grain delays, upward drift, swirl, scale and alpha curves. Copy/menu fade in 160 ms and the backdrop fades for 300 ms after the ash completes. Snapshot capture preserves the lifted source card's actual text, badges, gradient and progress bar; opaque provider images use a precomputed canvas palette without reading cross-origin pixels. No new backend/Rust business logic or image-upload service is involved.

The overlay is hosted outside individual shelf cards so repository-driven removal cannot unmount it before its final backdrop fade. Continue Watching retains the removed slot for the Kotlin effect duration and neighbors settle with Compose's critically damped 400-stiffness placement spring. Library removal keeps its existing behavior. Failed operations restore the same popup for retry, duplicate selection is blocked, profile/route changes cancel the overlay, and reduced motion uses a short fade.

Validation: all 517 frontend tests across 84 files passed, the frontend production build passed, and the embedded Windows debug shell rebuilt successfully in 25 seconds. Focused animation/placement/host/error-path checks and real Chromium canvas/React fixtures also passed. The fixtures exercise ordinary and deliberately non-CORS artwork, cancellation, source removal before popup completion, text/gradient capture and cleanup; the full popup sequence completed in approximately 1.85 seconds with no remaining canvas/dialog. Synthetic captured frames were visually inspected. The rebuilt embedded Windows debug app is the user acceptance target; pixel-identical font rasterization or macOS/Linux interactive acceptance is not inferred from those fixtures. This frontend follow-up is separate from the upstream `0.1.33-alpha` CI candidate recorded in `UPSTREAM_SYNC_2026-10-28.md`.


### Continue Watching intact-card visibility fix (2026-10-28)

The user's recording exposed an intact enlarged card underneath the ash and during the final backdrop fade. `LiftedCardArtwork` freezes `visibility: visible` on every cloned descendant, so the ash renderer's `visibility: hidden` wrapper did not hide that clone. The renderer now hides the original composited subtree with wrapper opacity and restores its exact previous opacity when cancelled or rolled back. The canvas remains a visible sibling; no repository/removal behavior changed.

Validation: 16 focused renderer/motion/dialog/host tests passed, including a new final-frame regression with explicitly visible descendants. A real Chromium fixture deliberately kept the repository operation pending beyond the last particle frame: the canvas was fully transparent, the lifted wrapper remained at opacity zero, the dialog remained mounted without an intact card, and releasing the operation cleaned up both dialog and canvas. The production frontend and embedded Windows debug shell were rebuilt for user testing.


### Smoother Continue Watching particle rendering (2026-10-28)

The ash effect now uploads its immutable field and artwork texture once and uses WebGL2 instancing: one draw for the intact wave-clipped image and one for every particle. Per-frame JavaScript updates only eased progress and submits those draws; positions, shade, swirl, drift, alpha and scale are computed on the GPU using the existing Kotlin equations. The 130-column density, 26,000-grain ceiling, 1500 ms easing, 300 ms backdrop fade and opacity-based intact-card hiding are retained. Pixel comparisons use the same seeded field against the original Canvas renderer, including the Kotlin 28-segment clipping boundary.

Snapshots are prepared while the action menu is open and consumed once, so retries capture current artwork. When an already-displayed HTTPS image blocks browser pixel reads, a presentation-only Tauri command prepares an origin-clean image copy for GPU upload. It accepts no user/account headers or cookies, rejects URL credentials and unsupported content types, permits at most three HTTPS redirects, enforces a two-second timeout and a 4 MiB limit including streamed bodies, and emits errors without provider URLs. Base64 reuses the version already present in the lockfile. Kotlin repositories and business behavior are unchanged. Browser-only use, unavailable image preparation and absent WebGL retain the existing Canvas fallback; graphics-context loss switches to that fallback without resetting the animation clock. Cancellation disposes GPU buffers, programs, textures and context, and restores the original card opacity.

Foreground Windows WebView2 comparison used the user's first Continue Watching card (Henry Danger), with its actual artwork and no watch-history mutation. Three 1.5-second runs per variant at 700 CSS-pixel card width produced:

| Measurement | Original Canvas | GPU batch |
| --- | --- | --- |
| Frames across three runs | 151 | 240 |
| Median of per-run p95 renderer submission time | 10.6 ms | 0.1 ms |
| Median of per-run p95 frame interval | 127.6 ms | 24.3 ms |
| Worst observed frame gap | 363.7 ms | 48.5 ms |

The artwork was tainted in the original path and origin-clean after local preparation; all optimized runs selected WebGL2. The display reports 165 Hz, but this foreground WebView2 session delivered approximately 55 FPS even when idle. These measurements demonstrate fewer dropped frames and lower renderer cost, not verified 165 FPS presentation. No browser frame-limit, throttling or security overrides are shipped. A profiling command containing browser-throttling overrides was rejected by automatic approval review; measurements above use normal settings with only a temporary local DevTools port.

Validation: all 520 frontend tests across 84 files passed, the production frontend build passed, Rust formatting and all 11 Rust tests passed, plus `desktop-ui/scripts/ash-renderer-browser-check.mjs`. The real-browser check compares six GPU/Canvas frames (maximum mean premultiplied-channel error 2.22/255; both final frames fully transparent), exercises non-CORS Canvas fallback, real WebGL context loss, and cancellation before preparation finishes. The final embedded Windows debug shell is rebuilt and opened for user testing. macOS/Linux GPU presentation and sustained 165 Hz acceptance are not inferred from Windows tests.

### Player startup controls and actor portrait framing (2026-10-30)

The rewrite startup overlay matches native playback fullscreen/exit icons, responsive button/icon sizes, spacing, background and press animation. Actor portraits remain the clicked cast photo and now fill an explicitly positioned square image box with centered cover cropping, avoiding intrinsic portrait sizing in the avatar grid and matching the movie details cast card.

Validation: production frontend build and 86 focused fullscreen, people, avatar-motion and bridge tests passed. A headless Chromium layout check confirmed both cast and actor images have square bounds, cover fitting and centered positioning.

### Actor filmography left scroll boundary (2026-10-30)

Person rails override the shared shelf’s negative horizontal margins and leading gutter padding. The identity/credits layout already supplies that gutter; keeping shelf padding with zero leading scroll-padding made the first poster snap to scrollLeft 40 (20 on narrow windows), enabling a phantom previous page. The first poster now snaps at the actual zero scroll boundary, so the existing edge detection disables and hides the left arrow. Trailing padding and right-arrow behavior are retained.

Validation: reproduced the old 40px first-card snap in Chromium. Checked the actual HorizontalRail component with person CSS at 1280px and 700px: returning left settles at scrollLeft zero with the previous arrow disabled/hidden; at the right edge next is disabled and previous remains enabled. Production frontend build and git diff checks pass.

### Consistent fullscreen controls across the rewrite (2026-10-30)

FullscreenButton now always uses the native player artwork for both fullscreen states, responsive 38/42/44px buttons and 22/24/26px icons, translucent circular backgrounds, hover styling and press animation. This applies to Home, Search, Library, Downloads, details, collection management, profile editing, settings and player startup through the existing shared component. The startup-only player variant was removed; route positioning and native state synchronization are retained.

Validation: all 40 focused fullscreen, Home and poster-action tests passed; the production frontend build passed.

### Fullscreen transition resize work (2026-10-30)

Implemented the first three performance recommendations while retaining the existing density formula and responsive appearance. The Windows shell serializes fullscreen synchronization and skips an already acknowledged mode in the same backend generation; failed sends remain retryable and a restarted backend receives its initial state. A shared animation-frame dispatcher coalesces viewport resize events for desktop density, navigation measurement, library column calculations and Home viewport metrics. Unchanged scale values are not rewritten to root CSS; constant font/content scales are initialized once.

Home viewport handling is isolated in a small layout controller rather than HomePage state. It unsubscribes while Home is hidden, catches up on activation before paint, and updates the existing hero CSS variables without rendering the retained catalog/content tree. Observer-driven element measurements remain in place for non-window layout changes. Global scaling behavior has not been redesigned.

Validation: all 44 targeted viewport batching, hidden-tab lifecycle, Home retention, navigation and library tests passed; Rust formatting and all 11 Rust tests passed; production frontend build passed. Five new viewport tests cover event bursts/latest dimensions, cancellation, hidden-tab catch-up, queued update disposal and unchanged density writes. Native visual smoothness remains for user testing; no before/after frame-time claim is made.

### Stop completed poster loading animations (2026-10-30)

Loaded Poster cards previously retained PosterLoadingCard behind the opaque artwork, leaving its infinite pseudo-element shimmer active. Home can retain hundreds of these cards across tab switches. The placeholder now exists only until the current image loads; the remembered successful URL also skips it on remount. Image errors clear the remembered load state and restore the fallback, and missing artwork retains its existing placeholder. This affects shared posters, without changing artwork selection, layout, hover previews or card actions.

Validation: 37 focused poster-action, artwork and Home tests passed, including load/remount/error/missing-artwork cases. A headless Chromium fixture with 20 rows of 24 completed posters and the actual poster/loading CSS reported 480 poster-loading-sweep animations before removing completed placeholders and zero afterward. The production frontend build passed. This verifies removal of wasted animation work; it is not a measurement of native Home navigation frame times or proof that all Home stutter is resolved.

### Defer offscreen Home rows (2026-10-30)

A one-row versus many-row user comparison exposed row-count-dependent activation and resize work. HomeCollections now wraps each catalog/collection row in a stable keyed HomeRow: cards mount when their row approaches within 600px of the main scroller, then stay mounted to preserve horizontal scroll and card state. Unvisited rows reserve estimated space based on configured poster size/orientation/labels; content-visibility:auto and an auto remembered intrinsic block size let the browser skip far-away visited row layout/paint without unmounting it. The existing hero, Continue Watching, row order, catalog data and visible card sizes are unchanged. Browsers without IntersectionObserver retain eager rendering.

HorizontalRail avoids scrollWidth/clientWidth reads for far-offscreen HomeRow content and measures on approach, preventing its ResizeObserver from forcing skipped content to lay out. Other screens retain their existing rail behavior. Keyboard traversal can reach nearby mounted rows; scrolling brings subsequent rows into range. Poster hover previews and action dialogs continue to use their existing body portals outside the contained row.

Validation: all 564 frontend tests across 93 files and the production build passed. Three new HomeRow tests cover deferred mounting, retained lifecycle, hidden-tab mounting and gated rail measurements. scripts/home-rows-browser-check.mjs exercises production HomeRow/HorizontalRail in a synthetic 30-row/24-card fixture in headless Edge: initial mounted rows fell from 30 to 4 (720 to 96 cards); after visiting all rows, resize rail width reads fell from 30 to 4. Every row revealed, a 500px horizontal position survived, and vertical scroll was unchanged after hiding, resizing and restoring the page. These are work-count/behavior checks, not native Tauri frame-time measurements.

### Initialize featured Home layout on first attachment (2026-10-30)

The isolated HomeViewportMetrics child layout effect could run before the parent home-page ref was attached, leaving --home-hero-height unset and the absolute-positioned featured contents collapsed on initial launch. A later tab activation reran the effect and masked the problem. The home-page callback ref now applies the same shared viewport metrics immediately when the container attaches; the existing isolated controller continues handling batched resize/activation updates without rerendering Home content.

Validation: a new regression test reproduced missing initial metrics before the fix, then passed with featured metadata arriving after mount without a resize or tab switch. All 28 focused Home, row and viewport tests and the production frontend build passed.

### Kotlin-style hover clipping and profile background fade (2026-10-30)

DesktopNavigationBar/JellyNavigationBar clip the background and glow with RoundedCornerShape(50) outside the haze layer. The rewrite now has an explicit capsule clip wrapper around its frosted surface and background glow, using inset(0 round 999px). The selected-pill path, navigation targets and profile-menu portal remain outside that surface clip, retaining spring motion and menu placement.

ProfileMeshBackground animates the target profile color with tween(520) and the default FastOutSlowIn easing. The chooser now registers --profile-color as a CSS color and transitions it over 520ms with cubic-bezier(.4,0,.2,1); all existing mesh gradients follow the interpolated color, including interrupted hovers and focus changes. Reduced motion disables the transition; custom profile backgrounds retain their existing selection.

Validation: 57 focused navigation/profile tests and the production frontend build passed. An isolated headless Edge check rendered the actual LiquidNavigation with the application styles and visually confirmed rounded hover edges, with an outer capsule clip and blur on its child. The real chooser CSS interpolated blue rgb(30,136,229) through rgb(194,148,62) to orange rgb(255,152,0), and reduced motion settled immediately.

### Paint the stretched navigation pill beyond the row bounds (2026-10-30)

The follow-up user screenshot exposed a selected-pill paint cutoff, which the previous frosted-surface clip change did not address. JellyDrawing.drawJellyPill draws a rectangle from (-48dp,-16dp) through (width+48dp,height+16dp), then clips it to the spring pill path. The rewrite put the fill on the selected row's own background; when the pill path extended beyond the row, there was no fill outside the rectangular border box, producing the visible straight edge. The fill now lives on an oversized pseudo-element with the same 48/16 density-scaled overscan, beneath the existing glow/content and within the existing animated path. Pill geometry and spring behavior are retained.

Validation: a browser reproduction showed the original flat edge and the corrected rounded end. Pixel checks confirmed fill outside the row boundary and transparency outside the capsule corner. All 28 navigation/jelly tests and the production frontend build passed. The earlier resting hover fixture did not exercise this stretched-pill state.

- Desktop provider credential edits remain pending until account synchronization succeeds, so older account values cannot erase unsynced changes after restart.

## Parity and sync fixes (2026-11-12)

- Auto-play next episode and the binge-group settings now mark a pending local settings edit, so a cloud pull can no longer restore an older value after the user turned the setting off.
- Home refreshes Up Next whenever the retained Home tab becomes visible again, so a series whose episode just finished (including during the next-episode prompt) shows its next episode in Continue Watching without a restart.
- Continue Watching cards without artwork show their title once.
- Search rows use Home's row styling and round hover arrows, and the sticky header covers the padding strip above it so results no longer show through.
- Home collection folder tiles follow Kotlin's shape rules: case-insensitive tile shape with `wide` meaning landscape, the global Landscape Posters setting, and widths derived from the poster-card width (landscape is 180/110 of it). The "Edit collection" link on Home rows is temporarily hidden.
- The collection editor follows `CollectionEditorScreen`: back header, plain inputs, Pin Above Catalogs / View Mode / Show "All" Tab cards, folder cards with drag, edit and delete, and a bottom Save Changes / Create Collection button. Keyboard move up/down remain available on focus.
- Addons: the install confirmation names the addon ("Addon Installed"), and the configure button uses a settings icon.
- The stream quality menu separates Filter settings from the quality options with a divider.
- Profile avatars: `supabase/migrations/20261112120000_seed_avatar_catalog.sql` seeds the 41 built-in avatars and the public `avatars` bucket; the artwork is in `supabase/assets/avatars` (copied from the Nuvio self-hosted distribution, Apache-2.0) and `scripts/upload_avatars.sh` uploads it to a project's Storage.

### Watch party enabled (2026-11-13)

The watch-party backend now lives in the separate `nuvio_backend` repository (migration `20261113100000_watch_party.sql`: five closed tables, the 14 `watch_party_*` RPCs, server-sent Realtime events, a member-only Realtime policy, a `pg_cron` sweep and the `watch_party_set_enabled` kill switch). Parties hold three people, end when empty or after ten minutes of silence (12-hour cap) and are deleted after 24 hours with their chat. Desktop `officialConfiguration()` now sets `watchParty = true`; the React Watch Party screen and invite flow are still to do (see `KNOWN_ISSUES.md`).

### Watch party outside the player (2026-11-13)

- Desktop React: `PartyButton` on Home opens a join-by-code / party-status dialog backed by a new `PartyBridge` (`party.snapshot|join|rejoin|leave|end`, topic `party`). The last party is saved (`nuvio_party_last_session`) so a restart shows "still in this watch party" with Rejoin/Leave. The Tauri shell's event topic list (`supervisor.rs`) must include `party`, otherwise live updates are dropped.
- Joining opens the party's streams page; a guest's stream list leads with the host's shared link and auto-plays it (desktop via `streamsJson`/`streamSelectionJson`, mobile via `StreamDestination`). Host stream sharing is on by default.
- The in-player "Join with a code" option was removed from both apps; joining lives on the Home button (mobile: round icon over the Home hero opening a bottom sheet).
- The invite text now carries only the code (no link).

## Upstream 0.1.37-alpha integration (2026-11-17)

Synced with upstream `65061186d` (0.1.37-alpha plus two commits); see `UPSTREAM_SYNC_2026-11-17.md` for conflict decisions.

- Stream searches are shared per title and episode (`StreamSearchSessions`), so the stream screen, the player's sources panel and next-episode search reuse one search. The fork's 60 s per-source timeout, generic error text and 20 s debrid-availability timeout are kept inside it.
- Installing a tracking add-on now needs consent. The bridge's `addons.install` returns `trackingConsent` and the Settings → Addons page shows a consent dialog before repeating the call with `acceptTracking`. Default add-ons that need consent are skipped.
- Home waits for every hero source's full fetch before replacing the featured titles, on top of the fork's progressive catalog loading.
- Picture-in-picture keeps the video at Fit on the Windows-native and Swing paths; downloads retry dropped connections and reject truncated files while keeping the fork's throttled progress.
- Post-credits chapters are skip targets again (`ChapterSkipIntervals.kt` was restored to upstream).
- Forced subtitles are on by default (upstream); the built-in subtitle selection test sets it off explicitly.
- Deferred: user ratings (rating chip and sheet), audio amplification/delay/center mix controls in the native overlay, and a review of mpv subtitle auto-sync settings.

## Rewrite fixes and shared UI (2026-11-17)

- **Top-bar profile photo.** Choosing a profile resets the client's feature snapshots (a session epoch change), which cleared the `profiles` snapshot the avatar photo comes from, so the top bar showed the profile's first letter instead of its picture. `AppNavigation` now reloads that snapshot when the active profile has no snapshot yet.
- **Reusable `BottomSheet` (`desktop-ui/src/components/BottomSheet.tsx`).** The desktop counterpart of mobile's `NuvioModalBottomSheet`: bottom-aligned with a drag handle, enter/exit motion, drag-to-dismiss, scrim and Escape. It supplies the shared look (22px title, 14px body, 16px rounded rows, error line) through `nuvio-bottom-sheet-*` classes in `bottomSheet.css`. The movie Download dialog uses it; other sheets (such as the episode actions sheet) still use their own markup and can move over later.
- **Mobile download notifications.** Android downloads already run as user-initiated jobs (Android 14+) or a foreground worker with a progress notification, but nothing ever asked for the notification permission, so on Android 13+ the notification was hidden. Starting a download now requests it when it is not granted (`DownloadsPlatformDownloader.android.kt`, via the existing `EpisodeReleaseNotificationPlatform` request flow).

## Auto-play without loaded title details (2026-11-24)

- **Details fetch keeps add-on metadata when TMDB enrichment is slow.** `MetaDetailsRepository.fetch()` used to run the add-on request and TMDB enrichment under one 5-second `FETCH_TIMEOUT_MS`. Enriching a long series (every season's episodes) could outlast it, and the whole fetch then returned `null`, discarding metadata the add-on had already returned. Opening streams straight from Continue Watching (no details page) depends on this fetch in the bridge's `streams.load`, so every stream was registered without title details. Now only the add-on request is bounded by `FETCH_TIMEOUT_MS`; enrichment has its own `FETCH_TMDB_ENRICH_TIMEOUT_MS` (8 s) and falls back to the add-on metadata when it times out or fails.
- **Playback-time details retry and a specific error.** `playback.start` retries the details lookup (`peek`, then `fetch`) for a stream registered without details. If they are still missing, `NativePlayback.start` throws `DETAILS_UNAVAILABLE` instead of a generic error; the shell allows that code with its own message, rather than "The operation could not be completed."
- **Auto-play stops on title-level failures.** On any playback failure, `StreamsPage` used to skip auto-play to the next stream, so one title-level problem failed all candidates in turn (27 attempts in under half a second). Failures that do not depend on the stream (`DETAILS_UNAVAILABLE`, `CAPABILITY_UNAVAILABLE`, `KIDS_TITLE_BLOCKED`, auth/PIN/forbidden codes) now end auto-play and show the error on the stream list. Stream-specific failures still skip. Covered by `StreamsAutoplay.test.tsx` and the shell's error-code test.
- **Failed bridge calls are logged.** The bridge writes `[BridgeRpc] <method> failed: <exception class> code=<code>` to stderr, which reaches `bridge-diagnostics.log`. Messages are left out because they can contain add-on URLs.

## Player episode long press and streams provider chips (2026-11-24)

- **Long press an episode in the player for its streams.** In the player's episodes panel, a tap plays the episode through auto-select when auto-select is on (Manual mode opens the stream list, as before). Holding an episode row for 500 ms now always opens that episode's stream list. `player-ui/controls.js` sends a new `openEpisodeStreams` control event (a pointer that moves more than 10 px cancels it), and `PlayerScreenRuntimeUi` handles it with `requestEpisodeStreamsForPlayerControls`. NuvioMobileButBetter received the same behaviour in its Compose `PlayerEpisodesPanel`, together with a port of this fork's picked-episode auto-play (`playSelectedEpisode`).
- **Streams header keeps every provider.** The provider chips on the streams screen were built from the already-filtered groups, so choosing one provider hid every other chip until All was picked. The chips are now built from all groups; only the stream list is filtered. Covered by `StreamsAutoplay.test.tsx`.
