<div align="center">

  <img src="composeApp/src/commonMain/composeResources/drawable/app_logo_wordmark.png" alt="Nuvio" width="300" />
  <br />
  <br />

  [![Contributors][contributors-shield]][contributors-url]
  [![Forks][forks-shield]][forks-url]
  [![Stargazers][stars-shield]][stars-url]
  [![Issues][issues-shield]][issues-url]
  [![License][license-shield]][license-url]

  <p>
    A fork of Nuvio Desktop with extra features and fixes.
    <br />
    A desktop media app for Windows, macOS, and Linux: browse, organize, and play media from sources you add.
  </p>

</div>

## About this fork

**Nuvio Desktop But Better** is a personal fork of [Nuvio Desktop](https://github.com/NuvioMedia/NuvioDesktop). It follows upstream closely and merges new upstream releases regularly, and adds its own improvements, fixes and changes on top.

Nuvio Desktop is a media client for browsing metadata, managing collections and watch progress, downloading media, and playing streams from user-installed extensions or user-provided sources.

## What's different from upstream

- Subtitle rows show the format beside the language when it's known, such as PGS or ASS.
- Resuming a show no longer sometimes says "No streams found" when streams are available.
- When a stream link is dead and the service sends a short "Something went wrong" video instead, the app notices and plays the next stream for you.
- Streams start playing sooner, especially when you resume something part-way through: while the player opens, the app gets the stream ready in the background.
- New Watched tab in the Library, between Saved and Cloud: everything you've watched, saved to your library or not, in a Movies row and a Series row (one card per show), each with the watched tick. Sort by Recently Watched, Oldest Watched or Title A–Z, and open a row's arrow to see all of it. Same as the mobile app.
- New Data Saver (Settings → Data Saver, or Playback): one switch that auto-picks a good-sized stream for each resolution, opens the streams list in Data Saver mode with its own rules, and stops trailers playing on their own. The Download filter offers Data Saver, Balanced, High Quality or Custom limits per resolution, from 3 to 20 GB, and shows which kinds of release (compact, streaming, Blu-ray encode, remux) your limit keeps or skips, with a 1080p / 4K preview. The download sheet shows your selected level and has a shortcut to the filter. Same as the mobile app.
- Use a game controller to browse the app and control the player: the D-pad moves between items, A selects, B goes back, LB/RB switch tabs or seasons, and a hint bar shows what each button does (with PlayStation symbols when you use a PlayStation controller).
- Rate movies, shows and episodes from their details page, saved to Simkl or MDBList (choose under Settings → Tracking → Ratings). Continue Watching shows "New Episode" and "New Season" when something new has aired, and can open the title page instead of the stream (Settings → Continue Watching → On Select). Hover Preview settings are back under Appearance.
- In the player's Episodes sidebar, press and hold an episode to choose its stream yourself, even with automatic stream selection on. On the streams screen, picking one provider no longer hides the others.
- Episodes opened from Continue Watching no longer fail with "The operation could not be completed" when title details load slowly, and automatic stream selection stops after a problem that isn't caused by the stream instead of trying every stream.
- The desktop window now reopens at the size and position you left it. Shuffled series show a random episode in Continue Watching, and Playback settings gained chapter titles, per-device audio delay and fallback to the next source.
- Collection folders (like Streaming Services or Genres) now load catalogs that your metadata add-on serves but doesn't list, instead of showing "Addon not found", give them readable names like "Netflix" instead of IDs like streaming.nfx, and the folder page has a back button.
- Title pages no longer jump while extra details load: new information smoothly pushes the rest of the page down.

- With TMDB enrichment on, title pages show UNRELEASED, IN CINEMAS or RELEASED next to the age rating (for example "PG-13 | IN CINEMAS"), like the mobile app. RELEASED means it is out for streaming or at home in at least one country.

- Title pages play the trailer behind the artwork as soon as it loads, with a mute button. It pauses when you scroll down to the seasons and can be turned off under Settings → Details page → Hero trailer playback.

- Synced with upstream 0.1.35: Continue Watching and Up Next cards can be marked as watched from their menu, and subtitle add-ons receive the playing file's name, size and hash for better matches.

- A download that a debrid source swaps for a short placeholder clip now shows as failed with an explanation, instead of finishing at a few KB.

- Synced with upstream 0.1.42: protected (ClearKey) streams play, the player can ask "Are you still watching?" after several auto-played episodes, the next-episode card can be dismissed, playback errors explain what went wrong, and a host that refuses playback is retried automatically. Home can follow your add-on order, controller and keyboard sounds can be turned off, and Linux gets media keys and MPRIS controls.

- Synced with upstream 0.1.41: the player's subtitle panel can turn on your own styling for ASS/SSA subtitles, shows whether auto-sync worked, and labels each subtitle's format. A source whose file errors out moves on to the next one. Poster hover trailers now play on Windows too. On Linux the screen no longer blanks during playback.

- Synced with upstream 0.1.39: Traditional Chinese is available as an app language, subtitle shadows look softer, RTX Video HDR only kicks in for non-HDR videos, the mouse wheel changes volume in the player, a controller no longer steers the app while it's in the background, and "Fallback to next matching source" can be turned on again.

- Synced with upstream 0.1.38: Plex and Silo servers can be added under Media servers, NVIDIA RTX Video HDR can be turned on for Windows, seeking and resuming land on the exact second, and Downloads shows speed, artwork and what you've already watched, with Pause all/Resume all.

- Synced with upstream 0.1.37: stream searches are shared between the stream list, the player and next-episode search, tracking add-ons ask for your consent before installing, and post-credits scenes can be skipped to again.

- Preferred subtitles are rechecked when embedded tracks or add-on results appear late, while manual subtitle choices remain in effect.

- API key changes are retained until they can be synced to your account.

- Skip Intro, Recap, Outro and credits buttons show a visible bottom progress bar for their on-screen timeout.
- Custom subtitle styling is enabled by default on desktop; saved choices are preserved.
- Home featured ratings and movie-card hover previews use the same IMDb logo as Details.
- In-app release notes use spaced, hyphenated statements without commit hashes or author names.
- Details title artwork shows a loading shimmer until the logo is ready, with a text fallback for missing or failed images.
- Details watched/library actions show confirmation toasts and keep their circular buttons intact on hover. Library card tops have hover clearance, and Downloads uses the available screen width. The fullscreen control is available across Search, Library, Downloads and Settings, and keeps the correct icon when switching screens.

- Details artwork has lighter dimming on the right, with stronger contrast behind the text and controls.

- Settings search scrolls directly to the highlighted control. Connected Services and Details settings back buttons are centered in their hover background, and Hover Preview is hidden from settings navigation and search.

- Synced with upstream 0.1.32 and newer desktop improvements, with richer featured metadata, optional Home ratings, player badge controls and animated-artwork preferences in the React/Tauri app.

- The player's Sources sidebar highlights the playing stream and shows a Playing badge, including when its playback URL was resolved by a debrid service.
- The Episodes sidebar keeps your scroll position during playback updates and lets you browse another season without jumping back to the playing episode.

- Media servers uses the Kotlin app’s server list, Jellyfin/Emby provider rows and separate sign-in and server settings views.

- Home shows the first available featured titles while other catalogs load, keeping the initial poster stable during startup.

- Moving the mouse reveals hidden player controls in fullscreen without needing a click. Controls stay visible for 3.5 seconds, with paused title details appearing two seconds after the controls hide.
- Seasons scroll horizontally only when they overflow, and selecting a season keeps the page in place. Details updates preserve touchpad scrolling, and TMDB recommendations open their resolved title correctly.
- Scrolling over an expanded poster card moves its original row horizontally or the page vertically, without needing to move the cursor away first.
- TMDB enrichment preferences follow profiles across devices and platforms, including fresh installations. Kids profiles default to enrichment on, using their existing KidsScreen configuration; explicit opt-outs are preserved.

- Provider accounts and API keys stay separate for each profile, including TorBox and Premiumize. Switching profiles reloads the correct credentials.
- Every profile automatically includes the OpenSubtitles Pro add-on, set up for English subtitles (no option when creating a profile; it can still be switched off in the add-on list). Profiles that had the add-on without its required setup, which returned no subtitles, are fixed automatically, and a copy you set up with other languages is kept. New independent, non-kids profiles also get the Nuvio catalog add-on. Kids-profile add-on selection disables Cinemeta, AIOMetadata and the Nuvio catalog add-on; the add-on sync card follows Kids settings.

- Settings search finds file size limits and other result filters, handles common wording and small typos, and jumps to the matching control.
- Cast and trailers stay in horizontal rows in the installed rewrite. Details poster rows use Home’s scroll arrows and rounded hover cards without three-dot buttons; trailer categories use the Kotlin-style menu with video counts.
- Movie and show details keep the top-left area clear when you scroll down. TMDB enrichment updates the open page as it finishes and keeps existing artwork visible until its replacement is decoded; details rows keep their scroll arrows fully visible without scrolling the whole page sideways.

- Home checks again if loading updates are missed and offers Retry when content takes too long, instead of leaving an endless loading screen.

- Jellyfin and Emby libraries can be connected in Media servers settings, with connections saved per profile on this device. Media-server cloud sync and upstream watch parties remain unavailable on this fork.
- Playback includes upstream buffering and renderer improvements; hold-to-speed is configurable in Playback settings. MDBList includes dynamic/liked lists, list visibility settings and release-date sorting. Library can show individual lists in their saved order; custom posters fall back to original artwork when loading fails.
- This fork permanently uses a React and Tauri desktop interface, backed by the existing Kotlin app logic and native player. Upstream improvements continue to be integrated and adapted to this interface.
- Kids profiles can use the separate KidsScreen add-on, a personal TMDB API key. Profile PINs are optional. Home, featured titles, search, library, related titles and playback follow the chosen US rating limit. KidsScreen also excludes Horror movies regardless of rating. Setup uses the hosted KidsScreen service automatically and keeps the personal TMDB key field. This needs the kids-profile database migrations.

- Home keeps shimmering placeholders while a switched profile’s add-ons and catalogs load, showing the empty state only once loading settles.
- New accounts automatically add the Nuvio catalog add-on (not for kids profiles). Their manifests, movie lists and artwork still need an internet connection on first launch; cached manifests speed up later launches and profile switches. Home shows the first page of cards as soon as it arrives, including in kids profiles, while the rest of each shelf loads in the background. Next Up metadata loads in the background so it cannot hold up Home and navigation.
- Featured titles get a full eight seconds after their background artwork loads before automatically moving to the next title.
- Fullscreen/windowed buttons stay in the top-right corner as you scroll on Home, Library, title details, Collections, profile editing and stream loading. Their icon and tooltip show whether they will enter or exit fullscreen.
- Switching profiles returns to Home. AMOLED Black and List episode cards are the desktop defaults; saved choices are kept.
- Kids profiles can access all features and settings, including profile management, collections and downloads; KidsScreen's content and rating filters still apply. Previously configured TMDB keys show masked dots, and changing the age limit reuses the saved key without entering it again.
- Profile creation and editing follow the Kotlin app’s layout, retaining Kids settings, accent colors and backgrounds. Creating a profile can also copy the same synced settings from another profile once; this is separate from add-on copying and never keeps the profiles linked. Editing offers a one-time add-on import that keeps existing add-ons, settings and order. New profiles show all source add-ons selected by default so you can uncheck any before copying; Kids profiles keep independent add-ons and use KidsScreen for browsing.
- Returning from profile editing keeps unsaved drafts local. Reselecting the current profile preserves loaded content, and Kids profiles recover a missing configured KidsScreen catalog when loading their add-ons.
- Newly added or uncached add-ons start their manifest requests correctly, including KidsScreen after converting a profile; a pending badge no longer leaves them stuck refreshing across restarts.

- Premiumize supports browser sign-in with this fork’s registered app, plus an API-key alternative.
- Stream-loading backgrounds and title artwork fade in after the images finish loading.
- Escape exits fullscreen throughout the rewrite interface, including while a menu or dialog is open.
- Stream loading keeps the same fullscreen/windowed and close buttons while finding streams, resolving a source, building the player and buffering.
- Visited main tabs keep their state, pause background screen updates while hidden, and avoid repeated work when refreshed data has not changed.
- The top-bar bubble keeps its original movement speed while the screen switches concurrently. Its browser-run animation can continue through screen-rendering pauses.

- Home Layout and Detail Page sections share Kotlin-style rows with visibility switches and drag reordering. Home catalogs follow addon and collection updates, with catalog renaming, locked pinned collections, and hero source selection.
- If changing add-ons leaves no hero catalog selected (0 of 2), the first Home catalog is selected automatically so the featured carousel keeps working. Nothing is selected when there are no catalogs.
- Playback sliders show their selectable stops. Skip Segments follows Kotlin's separate detection switch, automatic-skipping dialog, and AnimeSkip/IntroDB credential dialogs, including IntroDB key verification.

**React/Tauri desktop interface**
- Saved integration credentials show a “Key saved” card with a replacement action. Cancel keeps the saved key.
- Kids profiles also show “Key saved” for the TMDB key stored during KidsScreen setup; replacement opens that profile’s setup editor.
- Kids profiles load faster: rating checks are remembered between launches, and a title's page appears before its related titles finish checking. Allowed titles no longer fail at play time with "could not be verified", and a KidsScreen outage now says to try again instead of blocking the title.
- Details display IMDb once, with the correct labels and score formats for other ratings. Season text/poster modes crossfade and resize smoothly, with room for the selected poster’s full outline.
- Actor portraits retain the clicked cast photo and return to its restored position; horizontal arrows hide at their scroll edges.
- Home publishes verified titles progressively, and slow content checks no longer hold the bridge’s event-delivery lock. Pending integration edits survive restarts and cannot be overwritten by an older profile sync.
- Title details show an outlined age certification badge beside the year and runtime when one is available.
- Actor pages use the Kotlin layout: circular portraits, personal facts and expandable biographies beside Popular, Latest and Upcoming shelves, with independent scrolling and portrait transitions.
- Integration keys and switches remain separate for each profile. Profile switches cannot upload another profile's TMDB choice, and older synced settings retain saved options they omit. Preference files are replaced atomically for safer restarts and updates.
- Playback includes embedded chapters and stream information, with optional automatic alignment for external subtitles and per-profile controls in Playback settings.
- Holding a title or Continue Watching card opens its action popup with the original Kotlin spring motion and cascading menu, with duplicate blur and competing animations removed.
- Closing card popups returns to the artwork bounds, and Continue Watching keeps the original card's text proportions throughout the zoom.
- Removing a Continue Watching title dissolves the enlarged artwork into image-colored ash with the Kotlin app’s timing and particle motion, fully hides the original card, then fades the backdrop and settles the remaining cards.
- Continue Watching removal uses GPU acceleration for smoother particle fading while preserving the original density and motion.
- Expanded Home categories use the same poster action popup and animations as Home.
- All title cards, including Search and Discover, use Home's artwork popup and opening/closing animations; the older button-only popup is removed.
- Poster popups show the complete image without cropping its edges or lettering.
- Poster popups preserve the image proportions and rounded-corner styling of their source card.
- Category popups return to the card you opened, even when Home keeps another copy of that title cached in the background.
- The paused player overlay shows the movie synopsis or episode overview from the details screen instead of technical stream details.
- Playback opens the player reliably when startup events arrive separately, avoiding a loading screen with audio playing behind it.
- The rewrite's native player handles Windows display-scaling differences so its controls and video appear after loading.
- Windows playback repairs stuck video sizing without a fullscreen toggle, and Picture-in-Picture uses a window that matches the player's display scaling.
- Turning subtitles off in the player keeps them off: the subtitle panel no longer re-selects the previous language when it is reopened.
- The subtitle panel lists each subtitle by its language and source only, numbering several from the same source (English 1, English 2) instead of showing release names and technical labels.
- The Connected Services result size filter uses separate minimum and maximum dropdowns with presets and a custom GB value.
- Downloads publish progress less often, Home shows ready catalogs sooner, and artwork loading uses less background work.
- Switching profiles shows Home content faster: add-on manifests and unchanged Home catalogs are cached and reused instead of re-downloaded.
- The Windows backend appears as Nuvio in Task Manager instead of OpenJDK.
- The About page's test update banner is available only in debug builds.
- Selecting Update downloads and verifies the update, then automatically installs it and restarts Nuvio.
- Custom themes use the same derived colors as Kotlin instead of mapping the three editor slots directly.
- A one-time welcome introduces the faster rewritten interface and touchscreen support for both new and upgrading users.
- Starting a search resets Discover's scroll immediately, and returning from a Discover title keeps Discover instead of reopening an old search.
- Discover remembers your scroll position when you open a title and go back, including Back/Forward between Search visits. Hidden tabs pause loading additional poster cards until you return.
- Offline launches open Downloads directly. Downloads has the details-style back arrow and local title/episode search; offline watch progress and completed viewing sync to Nuvio Sync after reconnection.
- Library cards use Home's right-click action menu; the extra “Manage lists” buttons below cards and the per-card ⋯ button have been removed there.
- Library has a labeled Downloads button, a fullscreen control in the top-right corner, and a header toggle between horizontal shelves and the vertical grid. Saved titles also get sort, list and type filters whose menus match the original app, and each shelf scrolls with the same hover arrows as Home.
- The Downloads content filter labels its combined movies-and-series option “All”.
- Featured Home backgrounds and title artwork wait until fully loaded and decoded before fading in, including on first launch.
- Collection edits wait for successful saves, browsing restores the correct position, and dialogs follow the selected theme. Card-removal and sheet-drag animations have been corrected.
- Continue Watching cards stay anchored while scrolling; placement animations only follow real layout movement.
- The rewrite welcome waits for Home after profile selection. Double-click Search in the navigation bar to start typing immediately.
- Bottom sheets slide up when opened and down when dismissed, including episode actions, narrow-window tracking pickers and the player's audio, subtitle and speed panels. A downward drag also closes them; short drags snap back.
- Card depth settings light up posters, Continue Watching, episodes, cast, and trailers. Stream badge position and cinematic background settings take effect.
- Details can show a full backdrop, no backdrop, or a dimmed wash from its background-mode setting. Catalog keeps its place when you open a title and go back.
- The sidebar widens on hover or keyboard focus; the collection editor saves typing without a round trip per keystroke.
- Library, Downloads, folders, details, and settings pages keep their scroll when you go back; the hero pager drags with snap-back and arrows, and poster previews match the original timing and placement.
- Opening Home or Library actions lifts from the tapped card and returns to it; removing Continue Watching or Library titles plays a short ash effect with smooth neighbor motion.
- Details can extract the artwork's dominant color, show person and company pages with back navigation, and open comment details with previous/next.
- Downloads groups a compact Open folder button and a data saver settings icon at the right of its header; collection folders reorder by drag; PIN dots bounce.
- App language now translates navigation, sign-in, back, downloads, and tracking settings using the original translations, with right-to-left support.
- Hover trailers can play inside poster previews on supported systems; Windows keeps external playback.
- On Windows, stream loading stays visible while the native player prepares its loading screen, avoiding the blank handoff before buffering.
- Torbox and Premiumize use Kotlin-style account dialogs with browser approval, automatic status checks, API-key entry and disconnect actions.
- Returning Home reuses its rendered cards and saved scroll position, and the top-bar bubble avoids repeated layout measurements during its animation.
- Horizontal episode rows use the same circular scrolling arrows as Home. Unsupported hero trailer previews are clearly marked in Settings.
- The rewrite offers to resume playback on launch when you close the app from the player; the Continue Watching setting controls the prompt.
- The rewrite has a signed desktop updater with download progress, installation and restart. Release CI builds Windows MSI, macOS DMG, and Linux AppImage/DEB/RPM/Flatpak packages with bundled Java; Flatpak updates stay with the system installation.
- Rewrite releases use the existing desktop build-number sequence and Windows MSI upgrade identity. Testing the actual Kotlin-to-rewrite upgrade remains a release gate.
- The rewrite's window, installer and Start Menu branding use Nuvio, matching the original desktop app.
- Top Bar is the default desktop layout. The rewrite includes Kotlin-style glass tint, hover blur, adaptive labels and a stretchy selection bubble you can drag across tabs, then release to switch screens.
- The rewrite's top bar highlight follows Home, Search, Library and Settings after navigation, including when development effects restart.
- Rewrite screen changes now take input priority so the destination can appear promptly alongside the top bar selection.
- The rewrite’s Collections settings follow the Kotlin screen, with drag reordering, JSON clipboard export, and validated import.
- An opt-in React/Tauri desktop UI is being developed while keeping the existing Kotlin backend and native player. See [the migration notes](docs/DESKTOP_UI_REWRITE.md) for build instructions and remaining feature work.
- The preview now includes profiles/PINs, catalog discovery, rich details, cloud library, collections, downloads and expanded settings. Full animation, language and release-delivery parity is still in progress; [the coverage checklist](docs/DESKTOP_UI_PARITY.md) tracks what remains.
- Profile PINs use a four-dot keypad with automatic submission, visible errors and lockout feedback. Cloud PIN setup, verification, removal and account-password recovery have been repaired.
- Kids profile setup enables TMDB metadata enrichment, including trailers, using the same TMDB key, with cast enrichment off by default. Both switches remain editable and sync with the profile.
- Manage profiles directly from the profile chooser. The edit screen includes confirmed deletion for secondary profiles; the redundant standalone Profiles list has been removed.
- The streams selection screen uses the same background dimming as title details.
- Holding Settings opens Kotlin-style profile avatar tiles with opening/closing transitions. Unfinished episodes show saved progress on their thumbnails; stream loading keeps the title background throughout.
- Stream selection and autoplay fetch fresh sources on every entry, without reusing local stream results. Expanded Home catalogs use the same circular back arrow as title details.
- Emoji in stream descriptions no longer break search results. Sources appear with settled debrid labels and ordering; requests time out and diagnostic logs record search failures.
- Settings now follows the Kotlin category/sidebar and nested-page structure, with connected controls for appearance, playback, Home, posters, Continue Watching, addons, integrations, plugins, account, About and Advanced. Detailed screen-by-screen parity and remaining differences are tracked in [the Settings comparison notes](docs/DESKTOP_UI_PARITY.md).
- Movie cards share Home’s sizes, label typography, corners, spacing, loading placeholders and expanded previews across screens.
- Settings search follows Kotlin’s word matching across setting names, descriptions and categories, with clearable results and working page/action targets.
- Continue Watching’s card style previews match the original Kotlin diagrams, including the poster progress pill and selection checkmark.
- Settings → Tracking now follows the Kotlin account cards and source pickers, with Simkl sign-in, approval codes, syncing, disconnect confirmation and anime preferences. The MDBList login card is temporarily hidden until its build credentials are configured.
- The profile chooser now follows the original centered logo, gradient backdrop, circular avatars and in-place Manage Profiles mode. It opens on launch when Remember Last Profile is off, and is available through the profile menu.
- After profile selection, the preview shows the original-style centered Nuvio logo and animated loading arc over the profile backdrop until Home is ready, then fades into the app.
- Downloads opens from Library. Hold the Settings navigation item to switch profiles; its icon shows the current avatar. Content is enlarged independently of the top bar, and horizontal card rows have scroll arrows.
- While streams load, the stream-selection screen shows active scraper names and shimmer cards like the Kotlin desktop build.
- Continue Watching shows saved progress immediately, updates as synchronization finishes, and uses the same shimmer placeholders as Search while its initial snapshot loads.
- Expanded title previews close with a short fade and subtle shrink across Home, Search and Library.
- Title action menus and Continue Watching action menus close with a coordinated fade and subtle movement.
- Search displays each addon's results as they arrive; Downloads uses a more compact layout and controls.
- Portable rewrite builds use bundled backend resources and Java without depending on the source checkout; Windows WebView2 is required.
- The rewrite's Windows MSI includes bundled Java, backend resources, Start Menu shortcuts, automatic WebView2 installation when needed, and the original app's upgrade identity.
- The rewrite's Windows backend starts in the background without opening a terminal window.
- Player keyboard shortcuts work when the rewrite window is focused, including after Alt-Tab, without clicking the video first.
- Fullscreen is shared between the rewrite UI and its embedded Windows player; closing playback keeps the selected mode, and the player can exit fullscreen entered from the UI.
- Picture-in-Picture in the rewrite shows a restore button in the main window; exiting PiP returns video and controls to the app.
- The download size filter shows a marker at every selectable GB step, matching the other stepped sliders.
- In-app notifications confirm when a download starts and finishes, including while browsing other screens.
- Right-click menus appear on designed action areas and text fields; ordinary rewrite backgrounds and navigation no longer open the browser menu.
- Startup shows cached profiles as soon as login is restored, while cloud profiles, add-ons and avatar choices refresh in the background.
- Opening a stream prepares the Kotlin player host while its URL resolves, keeping the existing loading screen and controls.
- Details playback buttons use the Kotlin resume and episode-selection logic, and playback loading artwork follows the selected title when resuming from Continue Watching.
  Series episodes open on the season containing the resolved playback episode, while allowing manual season changes.
  Continue Watching starts the shared Kotlin cloud sync on sign-in and profile selection, so progress from other devices can populate Home without a window focus change.
- The preview profile editor can sync add-ons with any other profile. Linked profiles share additions, removals, ordering and enabled states; unlinking keeps the current list. The cloud migration is installed on the linked backend.

- Home is being aligned against the installed Compose app: full-width hero, in-card Continue Watching details, poster actions/previews and hover arrows. See [the Home comparison](docs/DESKTOP_HOME_COMPARISON.md) for verified behavior and remaining differences.

**Your account and sync**
- This build is mainly optimized for syncing through NuvioSync.
- Sign-in and sync run on this fork's own server, separate from the official Nuvio service.
- Library changes sync between your devices faster and more reliably.

**Profiles**
- When you create a profile, you can copy all of the main profile's addons or just the ones you pick. After that, each profile manages its own addons.
- New profiles start with the same settings and home screen layout as the profile you're using, or another profile you choose on the Create Profile screen, not a blank default.
- Connect your debrid service once and every profile can use it.

**Finding the right stream**
- Releases whose titles match the movie or series are preferred over clear mismatches, including during automatic playback. This defaults to on and can be switched off under **Settings → Streams**.
- Debrid results are sorted by your preferred language first, then by quality, so the version you want is near the top.
- English releases without a language label are no longer pushed to the bottom or hidden.
- 20 more languages to choose from in debrid language preferences.
- You can paste a debrid API key (for example Torbox) instead of signing in through the browser.
- New **Data saver** mode on the streams list hides very large files (like 4K remuxes). You set the maximum quality, source type and file size.
  The rewrite’s quality switch uses the same Kotlin filter and correctly handles switching to Data saver and back.
  Movie pages also get a one-tap **Download** button that offers only the qualities available (4K, 1080p, 720p, plus a smaller 480p choice when 1080p is the best there is) and starts the download without opening the streams list.
  Episodes can be downloaded the same way from their right-click / hold menu. While something downloads, its Download button (on the movie page, or on the right of the episode card) fills with a progress ring and opens the Downloads page when clicked.
  It also limits each file's bitrate (size divided by runtime, about Netflix's 1080p level by default), so very large 1080p encodes are hidden while long films with sensible encodes still show.
  If every 1080p or 720p version is above that limit, the smallest one is still offered, marked as a large file. 4K skips suspiciously small "4K" files and offers the leanest genuine one.

**Watching**
- Subtitles are ready when playback starts, so the first subtitle switch no longer freezes the video.
- Player controls appear when you move over the video and get out of the way when you don't.
- Press **F** to toggle fullscreen and **Esc** to leave it.
- Keyboard shortcuts work right after switching back to the app, without clicking the video first.
- Fixed the app sometimes opening as a tiny sliver after being closed in fullscreen. Fullscreen also works properly on multi-monitor setups.
- Fewer player crashes on Windows.

**Speed and smoothness**
- The app window appears faster at startup.
- Posters and artwork load faster and scroll smoothly on the home screen.
- Title pages open right away and fill in extra details as they load.
- Smoother scrolling with a mouse wheel or trackpad.
- Arrow buttons appear when you hover a row, so you can page through it.
- "More like this" shows more related titles.
- Addons that fail to load at startup now retry on their own instead of staying empty.
- Continue Watching no longer gets stuck showing items without their titles or artwork.

**Updates**
- The app updates itself from this fork's releases.
- On Windows, updates install quietly in the background and the app reopens by itself.

**Removed or turned off**
- **Trakt is deprecated in this fork and may be removed in a future release.** Trakt changed its terms so that features which used to be free now require a paid account. I, along with many others, don't agree with that change. Trakt sign-in and sync are already hidden in this fork's builds.
- Signing in with a code from another device is turned off, because this fork's server doesn't support it yet.

For the full technical list of changes, see [`docs/FORK_CHANGES.md`](docs/FORK_CHANGES.md).

## Installation

Download the latest desktop build from [GitHub Releases](https://github.com/MichaelCommitsAt3AM/NuvioDesktopButBetter/releases/latest).

Release packages are provided for supported desktop platforms:

- Windows: MSI installer
- macOS: DMG installer (unsigned)
- Linux: DEB, RPM, FLATPAK and AppImage available.

## Development

```bash
git clone https://github.com/MichaelCommitsAt3AM/NuvioDesktopButBetter.git
cd NuvioDesktopButBetter
```

The React/Tauri rewrite is the primary desktop app. Follow the [rewrite build instructions](docs/DESKTOP_UI_REWRITE.md#build-the-windows-preview) to stage the Kotlin backend and build the React frontend and native shell. Official releases are built by GitHub Actions.

Run the legacy Compose app for development comparisons:

```bash
./gradlew :composeApp:run
```

On Windows PowerShell:

```powershell
.\gradlew.bat :composeApp:run
```

Build a legacy Compose package for the current host for installer comparisons only:

```bash
./gradlew :composeApp:packageReleaseDistributionForCurrentOS
```

Platform-specific packaging:

```bash
# Windows
./gradlew :composeApp:packageReleaseMsi --rerun-tasks

# macOS
./scripts/build-macos-release-dmgs.sh --package-only

# Linux
./gradlew :composeApp:packageReleaseDeb
```

## Project Structure

- `composeApp/` contains the app code.
- `composeApp/src/commonMain/` contains shared UI, features, repositories, and platform-agnostic logic.
- `composeApp/src/desktopMain/` contains desktop-specific integrations.
- `supabase/` contains this fork's backend (database migrations and edge functions). See [`supabase/README.md`](supabase/README.md).
- `composeApp/Configuration/DesktopVersion.properties` contains the desktop release version and build code.

## Versioning

Desktop versions use the format `Major.Minor.Patch.Fork`. The first three numbers match the upstream release this fork last synced with. `Fork` counts this fork's releases since that sync, and resets to `1` on each upstream sync (for example `0.1.14.1` → `0.1.14.2`, then `0.1.15.1` after syncing upstream `0.1.15`).

Versions are set in `composeApp/Configuration/DesktopVersion.properties` using the version helper:

```bash
./scripts/set-version.sh --show
./scripts/set-version.sh --desktop 0.1.15.2 --desktop-code 16
```

The build code must go up with every release.

## Legal & DMCA

Nuvio functions solely as a client-side interface for browsing metadata and playing media provided by user-installed extensions and/or user-provided sources. It is intended for content the user owns or is otherwise authorized to access.

Nuvio is not affiliated with any third-party extensions, catalogs, sources, or content providers. It does not host, store, or distribute any media content.

For comprehensive legal information, including our full disclaimer, third-party extension policy, and DMCA/Copyright information, please visit our [Legal & Disclaimer Page](https://nuvioapp.space/legal).

## Built With

- Kotlin Multiplatform
- Compose Multiplatform
- Kotlin
- Compose Desktop packaging
- Native desktop player integrations

## Credits

This fork is built on [Nuvio Desktop](https://github.com/NuvioMedia/NuvioDesktop) by the NuvioMedia team and its contributors.

## Upstream Star History

<a href="https://www.star-history.com/#NuvioMedia/NuvioDesktop&type=date&legend=top-left">
 <picture>
   <source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/svg?repos=NuvioMedia/NuvioDesktop&type=date&theme=dark&legend=top-left" />
   <source media="(prefers-color-scheme: light)" srcset="https://api.star-history.com/svg?repos=NuvioMedia/NuvioDesktop&type=date&legend=top-left" />
   <img alt="Star History Chart" src="https://api.star-history.com/svg?repos=NuvioMedia/NuvioDesktop&type=date&legend=top-left" />
 </picture>
</a>

<!-- MARKDOWN LINKS & IMAGES -->
[contributors-shield]: https://img.shields.io/github/contributors/MichaelCommitsAt3AM/NuvioDesktopButBetter.svg?style=for-the-badge
[contributors-url]: https://github.com/MichaelCommitsAt3AM/NuvioDesktopButBetter/graphs/contributors
[forks-shield]: https://img.shields.io/github/forks/MichaelCommitsAt3AM/NuvioDesktopButBetter.svg?style=for-the-badge
[forks-url]: https://github.com/MichaelCommitsAt3AM/NuvioDesktopButBetter/network/members
[stars-shield]: https://img.shields.io/github/stars/MichaelCommitsAt3AM/NuvioDesktopButBetter.svg?style=for-the-badge
[stars-url]: https://github.com/MichaelCommitsAt3AM/NuvioDesktopButBetter/stargazers
[issues-shield]: https://img.shields.io/github/issues/MichaelCommitsAt3AM/NuvioDesktopButBetter.svg?style=for-the-badge
[issues-url]: https://github.com/MichaelCommitsAt3AM/NuvioDesktopButBetter/issues
[license-shield]: https://img.shields.io/github/license/MichaelCommitsAt3AM/NuvioDesktopButBetter.svg?style=for-the-badge
[license-url]: https://github.com/MichaelCommitsAt3AM/NuvioDesktopButBetter/blob/Dev/LICENSE

Details enrichment now publishes core metadata before optional trailers, recommendations and collection items finish. Those sections complete independently, disabled cast/artwork/details options skip their dedicated TMDB requests, and a timeout preserves metadata that has already arrived.

Kids profile setup defaults TMDB production companies and networks off, including when starting from copied settings. Explicit later choices sync between platforms and survive profile edits. Add-on age ratings omit repeated certifications before enrichment arrives.

Editing an existing kids profile shows a Key saved status and reveals the TMDB field only when Replace key is selected. Cancelling a replacement keeps the saved key. Mobile cosmetic profile edits preserve KidsScreen configuration without rerunning setup.

Rating edits from another signed-in device can reuse the server-held key through KidsScreen account-ownership verification. Nuvio session credentials are sent only to the trusted KidsScreen service; custom servers retain capability-based management.

- Player loading matches playback fullscreen controls, and actor portraits keep the cast card’s centered crop.

- Actor filmography rows stop cleanly at the first card and hide the left arrow at that edge.

- Fullscreen buttons throughout the rewrite use the player’s icons, sizes and interaction styling.

- Fullscreen/windowed transitions avoid duplicate backend notifications and batch viewport updates; hidden Home keeps its content without resize renders.

- Loaded posters stop their loading shimmer, reducing unnecessary animation work on large Home screens.

- Home loads catalog and collection rows as you approach them and skips far-offscreen row layout, while retaining visited rows and scroll positions.

- Featured Home artwork receives its layout dimensions immediately on startup.

- The top bar clips its frosted hover background to a capsule, and profile hover colors fade smoothly like the Kotlin app.

- The stretched navigation pill keeps rounded ends when it extends beyond the first or last tab.
