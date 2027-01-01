# MugiVerse TV: changes to Nuvio TV's own files

Kept so upstream merges stay easy (work plan, "Before we start"). MugiVerse code lives in
`com.nuvio.tv.fenrir`; Nuvio files are only touched through small hooks. Regenerate with:

```
git diff --name-status upstream/dev...HEAD -- . ":(exclude)app/src/main/java/com/nuvio/tv/fenrir"
```

Merge routine: after each stable Nuvio TV release (the build workflow checks daily).

## Nuvio files changed (M) — as of the Nuvio 1.2.0-beta.9 merge

- `app/build.gradle.kts`
- `app/src/debug/res/values/strings.xml`
- `app/src/full/java/com/nuvio/tv/core/plugin/cloudstream/ExternalExtensionLoader.kt`
- `app/src/full/java/com/nuvio/tv/di/PluginModule.kt`
- `app/src/full/java/com/nuvio/tv/updater/UpdateRepository.kt`
- `app/src/main/AndroidManifest.xml`
- `app/src/main/java/com/nuvio/tv/MainActivity.kt`
- `app/src/main/java/com/nuvio/tv/NuvioApplication.kt`
- `app/src/main/java/com/nuvio/tv/core/party/PartyRepository.kt`
- `app/src/main/java/com/nuvio/tv/data/repository/StreamRepositoryImpl.kt`
- `app/src/main/java/com/nuvio/tv/domain/model/AppTheme.kt`
- `app/src/main/java/com/nuvio/tv/domain/model/ThemeAccess.kt`
- `app/src/main/java/com/nuvio/tv/ui/components/BrandWordmark.kt`
- `app/src/main/java/com/nuvio/tv/ui/components/CatalogRowSection.kt`
- `app/src/main/java/com/nuvio/tv/ui/components/HeroCarousel.kt`
- `app/src/main/java/com/nuvio/tv/ui/components/StartupSplashScreen.kt`
- `app/src/main/java/com/nuvio/tv/ui/navigation/NuvioNavHost.kt`
- `app/src/main/java/com/nuvio/tv/ui/navigation/Screen.kt`
- `app/src/main/java/com/nuvio/tv/ui/screens/detail/HeroSection.kt`
- `app/src/main/java/com/nuvio/tv/ui/screens/detail/MetaDetailsScreen.kt`
- `app/src/main/java/com/nuvio/tv/ui/screens/home/HomeViewModelCatalogPipeline.kt`
- `app/src/main/java/com/nuvio/tv/ui/screens/home/ModernHomeRows.kt`
- `app/src/main/java/com/nuvio/tv/ui/screens/player/PlayerRuntimeController.kt`
- `app/src/main/java/com/nuvio/tv/ui/screens/player/PlayerRuntimeControllerSourceFallback.kt`
- `app/src/main/java/com/nuvio/tv/ui/screens/player/PlayerScreen.kt`
- `app/src/main/java/com/nuvio/tv/ui/screens/player/PlayerViewModel.kt`
- `app/src/main/java/com/nuvio/tv/ui/screens/profile/ProfileSelectionViewModel.kt`
- `app/src/main/java/com/nuvio/tv/ui/screens/settings/LayoutHomeSettings.kt`
- `app/src/main/java/com/nuvio/tv/ui/screens/settings/PlaybackAutoPlaySettings.kt`
- `app/src/main/java/com/nuvio/tv/ui/screens/settings/ThemeSettingsScreen.kt`
- `app/src/main/java/com/nuvio/tv/ui/screens/settings/ThemeSettingsViewModel.kt`
- `app/src/main/java/com/nuvio/tv/ui/theme/Theme.kt`
- `app/src/main/java/com/nuvio/tv/ui/theme/ThemeColors.kt`
- `app/src/main/java/com/nuvio/tv/updater/VersionUtils.kt`
- `app/src/main/res/mipmap-hdpi/ic_launcher.png`
- `app/src/main/res/mipmap-hdpi/ic_launcher_arctic_blue.png`
- `app/src/main/res/mipmap-hdpi/ic_launcher_copper.png`
- `app/src/main/res/mipmap-hdpi/ic_launcher_emerald.png`
- `app/src/main/res/mipmap-hdpi/ic_launcher_graphite.png`
- `app/src/main/res/mipmap-hdpi/ic_launcher_rose_gold.png`
- `app/src/main/res/mipmap-mdpi/ic_launcher.png`
- `app/src/main/res/mipmap-mdpi/ic_launcher_arctic_blue.png`
- `app/src/main/res/mipmap-mdpi/ic_launcher_copper.png`
- `app/src/main/res/mipmap-mdpi/ic_launcher_emerald.png`
- `app/src/main/res/mipmap-mdpi/ic_launcher_graphite.png`
- `app/src/main/res/mipmap-mdpi/ic_launcher_rose_gold.png`
- `app/src/main/res/mipmap-xhdpi/banner.png`
- `app/src/main/res/mipmap-xhdpi/banner_arctic_blue.png`
- `app/src/main/res/mipmap-xhdpi/banner_copper.png`
- `app/src/main/res/mipmap-xhdpi/banner_emerald.png`
- `app/src/main/res/mipmap-xhdpi/banner_graphite.png`
- `app/src/main/res/mipmap-xhdpi/banner_rose_gold.png`
- `app/src/main/res/mipmap-xhdpi/ic_launcher.png`
- `app/src/main/res/mipmap-xhdpi/ic_launcher_arctic_blue.png`
- `app/src/main/res/mipmap-xhdpi/ic_launcher_copper.png`
- `app/src/main/res/mipmap-xhdpi/ic_launcher_emerald.png`
- `app/src/main/res/mipmap-xhdpi/ic_launcher_graphite.png`
- `app/src/main/res/mipmap-xhdpi/ic_launcher_rose_gold.png`
- `app/src/main/res/mipmap-xxhdpi/ic_launcher.png`
- `app/src/main/res/mipmap-xxhdpi/ic_launcher_arctic_blue.png`
- `app/src/main/res/mipmap-xxhdpi/ic_launcher_copper.png`
- `app/src/main/res/mipmap-xxhdpi/ic_launcher_emerald.png`
- `app/src/main/res/mipmap-xxhdpi/ic_launcher_graphite.png`
- `app/src/main/res/mipmap-xxhdpi/ic_launcher_rose_gold.png`
- `app/src/main/res/mipmap-xxxhdpi/ic_launcher.png`
- `app/src/main/res/mipmap-xxxhdpi/ic_launcher_arctic_blue.png`
- `app/src/main/res/mipmap-xxxhdpi/ic_launcher_copper.png`
- `app/src/main/res/mipmap-xxxhdpi/ic_launcher_emerald.png`
- `app/src/main/res/mipmap-xxxhdpi/ic_launcher_graphite.png`
- `app/src/main/res/mipmap-xxxhdpi/ic_launcher_rose_gold.png`
- `app/src/main/res/values-ar/strings.xml`
- `app/src/main/res/values-b+es+419/strings.xml`
- `app/src/main/res/values-b+sr+Latn/strings.xml`
- `app/src/main/res/values-bg/strings.xml`
- `app/src/main/res/values-bn/strings.xml`
- `app/src/main/res/values-bs/strings.xml`
- `app/src/main/res/values-cs/strings.xml`
- `app/src/main/res/values-da/strings.xml`
- `app/src/main/res/values-de/strings.xml`
- `app/src/main/res/values-el/strings.xml`
- `app/src/main/res/values-es/strings.xml`
- `app/src/main/res/values-fr/strings.xml`
- `app/src/main/res/values-hi/strings.xml`
- `app/src/main/res/values-hr/strings.xml`
- `app/src/main/res/values-hu/strings.xml`
- `app/src/main/res/values-in/strings.xml`
- `app/src/main/res/values-it/strings.xml`
- `app/src/main/res/values-iw/strings.xml`
- `app/src/main/res/values-ja/strings.xml`
- `app/src/main/res/values-lt/strings.xml`
- `app/src/main/res/values-nl/strings.xml`
- `app/src/main/res/values-no/strings.xml`
- `app/src/main/res/values-pl/strings.xml`
- `app/src/main/res/values-pt-rBR/strings.xml`
- `app/src/main/res/values-pt-rPT/strings.xml`
- `app/src/main/res/values-ro/strings.xml`
- `app/src/main/res/values-ru/strings.xml`
- `app/src/main/res/values-sk/strings.xml`
- `app/src/main/res/values-sl/strings.xml`
- `app/src/main/res/values-sq/strings.xml`
- `app/src/main/res/values-sv/strings.xml`
- `app/src/main/res/values-ta/strings.xml`
- `app/src/main/res/values-tr/strings.xml`
- `app/src/main/res/values-uk/strings.xml`
- `app/src/main/res/values-vi/strings.xml`
- `app/src/main/res/values-zh-rCN/strings.xml`
- `app/src/main/res/values-zh-rTW/strings.xml`
- `app/src/main/res/values/strings.xml`
- `app/src/playstore/java/com/nuvio/tv/di/PluginModule.kt`
- `app/src/test/java/com/nuvio/tv/domain/model/ThemeAccessTest.kt`

## Files MugiVerse added outside the fenrir package (A)

- `.github/workflows/fenrir-tv-build.yml`
- `MUGIVERSE_CHANGES.md`
- `app/src/full/java/com/nuvio/tv/core/plugin/cloudstream/FenrirCloudStreamBrowserImpl.kt`
- `app/src/main/java/com/nuvio/tv/ui/screens/anidrama/AniDramaCalendar.kt`
- `app/src/main/java/com/nuvio/tv/ui/screens/anidrama/AniDramaComponents.kt`
- `app/src/main/java/com/nuvio/tv/ui/screens/anidrama/AniDramaHttp.kt`
- `app/src/main/java/com/nuvio/tv/ui/screens/anidrama/AniDramaMeta.kt`
- `app/src/main/java/com/nuvio/tv/ui/screens/anidrama/AniDramaModels.kt`
- `app/src/main/java/com/nuvio/tv/ui/screens/anidrama/AniDramaPaging.kt`
- `app/src/main/java/com/nuvio/tv/ui/screens/anidrama/AniDramaRows.kt`
- `app/src/main/java/com/nuvio/tv/ui/screens/anidrama/AniDramaScreen.kt`
- `app/src/main/java/com/nuvio/tv/ui/screens/anidrama/AniDramaSections.kt`
- `app/src/main/java/com/nuvio/tv/ui/screens/anidrama/AniDramaTime.kt`
- `app/src/main/java/com/nuvio/tv/ui/screens/anidrama/AniDramaViewModel.kt`
- `app/src/main/java/com/nuvio/tv/ui/screens/anidrama/AniListClient.kt`
- `app/src/main/java/com/nuvio/tv/ui/screens/anidrama/AnimeRepository.kt`
- `app/src/main/java/com/nuvio/tv/ui/screens/anidrama/DramaRepository.kt`
- `app/src/main/java/com/nuvio/tv/ui/screens/detail/FenrirFoundIn.kt`
- `app/src/main/java/com/nuvio/tv/ui/screens/home/MugiHomeRows.kt`
- `app/src/main/java/com/nuvio/tv/ui/screens/player/FenrirPlayerBackChoices.kt`
- `app/src/main/java/com/nuvio/tv/ui/screens/player/FenrirSourceFallback.kt`
- `app/src/main/java/com/nuvio/tv/ui/screens/player/FenrirStallWatch.kt`

## Ani-Drama update (Phase 1)
- New: `ui/screens/anidrama/MugiAniDrama.kt` (cache, Movies & TV calendar, reminders, Continue row, search).
- Hooks: AniDramaModels (`MoviesTv` region, `Tmdb.isMovie`), AniDramaMeta (movie target), AniDramaHttp (cache wrapper),
  DramaRepository (region maps), AniDramaViewModel (continue items, cache init), AniDramaScreen (search, Continue, tab),
  AniDramaCalendar (reminder bell beside rows).

## Source sections + Play from (Phase 1)
- New: `fenrir/MugiPlayFrom.kt` (per-title source, remembered on play; chip on the title page).
- MugiSources: `Section` (Cinema/Anime/Asian Drama, guessed from plugin types, moved with the gear).
- Hooks: FenrirHomeSource.kinds, FenrirCloudStreamBrowserImpl (kinds), FenrirSourceHomeUi (section headers),
  MugiSourcesUi.Panel (section pills), StreamProviderGrouping (preferred source first),
  StreamScreenViewModel (current title, remember on play), HeroSection (Play from button).

## Discover extras (Phase 1)
- New: `ui/screens/anidrama/MugiDiscover.kt` (Browse ▾ bar, genre cards with art, TMDB/AniList grids, top of season).
- Hook: search/DiscoverScreen.kt (Browse bar above; "Add-ons" shows Nuvio's own Discover).

## Owner profile + Safe Browse (Phase 1)
- New: `fenrir/MugiOwner.kt` (owner = profile 1, TV-only salted PIN, Safe Browse Off/Teen/Kids, Gate, guard, PIN pad, crown),
  `ui/screens/settings/MugiOwnerSettings.kt` (Settings > Profiles).
- Hooks: NuvioNavHost (AddonManager, Plugins, MugiSources gated), AboutScreen (updates owner-only),
  FenrirSourceHomeUi (gear/Manage guarded), MugiSources.forHomeMenu + ExternalExtensionRunner (adult-only sources hidden),
  ProfileSelectionScreen (crown), ProfileSettingsContent, NuvioApplication (init).

## Phase 2: design system (Amethyst)
- New: `fenrir/MugiDesign.kt` (colours, glass, rim, page light, player source chip), `fenrir/MugiAlerts.kt` (header bell).
- Theme: ThemeColors.Fenrir is now the Amethyst palette (lavender accent, purple surfaces, lavender focus).
- Hooks: ModernHomeContent / ClassicHomeContent (page light), NuvioNavHost (alerts bell), PlayerScreen (source chip).
- MugiVerse components use MugiDesign tokens and glass buttons; Top 10 numerals are outlined lavender.
- Restyle: page light on Discover, Library, Ani-Drama, Settings; glass side menu (ModernSidebarBlurPanel, collapsed pill
  in MainActivity); player controls on a glass island with Amethyst-ink gradients (PlayerScreen.PlayerControlsOverlay).

## Phase 2: voice assistant
- New: `fenrir/assistant/MugiAssistantParser.kt` (phone's rule parser, ported), `MugiAssistant.kt` (resolve via Continue
  watching, add-on episode lists and TMDB; link ranking), `MugiAssistantUi.kt` (mic button, listening bar, ready card with
  countdown, "which one", failed card).
- Hooks: NuvioNavHost (host + header mic), MainActivity.dispatchKeyEvent (SEARCH / VOICE_ASSIST keys),
  StreamScreenViewModel (assistant request → auto-pick with ranked links).
- Joining a Watch Together party picks your link by itself (Dec 22): new `fenrir/social/MugiPartyJoin.kt`; hooks in StreamScreen (overlay, short pause
  before it starts), StreamScreenViewModel (`mugiPartyJoin`, `mugiPickMyself`), NuvioNavHost (Social can open the link list).

## Phase 3: Social (Friends on TV)
- Server (phone repo, `friends/linked-devices`, deployed): linked devices — TV code/QR, phone confirms, TV signs in
  with its own key; unlink; 5 TVs max; TVs can't link or step up.
- Phone (phone repo, `feature/friends-linked-tv`): Friends → Your TVs (scan/type code, list, unlink).
- TV: `com/mugiverse/community/**` copied from the phone's Friends module (non-UI; QR expect/actual made plain,
  passkeys removed, `startLink`/`linkStatus` added to the controller). Build: ktor-client-websockets,
  BuildConfig.MUGI_FRIENDS_SERVER_URL.
- New: `fenrir/social/MugiSocial.kt` (TV host), `fenrir/social/MugiSocialUi.kt` (Link this TV, Social home, chats,
  friends, settings). Hooks: Screen.MugiSocial, NuvioNavHost route, MainActivity side menu item.
- Watch Together: `fenrir/social/MugiWatchTogether.kt` (join/leave, public catalog id via TMDB, player status pill),
  `ui/screens/player/MugiWatchTogetherPlayer.kt` (adapter: attach on matching title/episode, on-device source check,
  commands straight to the engine). Hooks: PlayerRuntimeController (mugiLastPaused, unbind in onCleared),
  PlayerViewModel (bind), PlayerRuntimeControllerParty.publishPartyPlayback (own play/pause/seek), PlayerScreen (pill),
  MugiSocialUi (Join → Watch Together, Leave card).
- Send my extensions phone → TV (Dec 21, mockup approved): server `device_inbox` (one waiting pack per linked TV;
  `POST /v1/devices/{id}/extensions` phone only, `GET`/`DELETE /v1/devices/inbox` TV only; 7-day expiry; dropped on
  unlink). Phone: Friends → Your TVs → "Send extensions". TV: `fenrir/social/MugiExtensionsInbox.kt` (checks every
  45 s while open and not on a Kids profile; review → add CloudStream repos via PluginManager with the phone's plugins
  on and the rest off in newly added repos; reading/Aniyomi repos stay on the phone). Hook: NuvioNavHost (beside the
  assistant host). Community copy: `DeviceInbox` + 3 calls in CommunityApi (same in the phone's `community/`).
- Watch Together full party screens (Dec 21, mockup approved: Design "MugiVerse TV: Watch Together"):
  `fenrir/social/MugiPartyUi.kt` — player layer (status pill, reactions with who sent them, ready-check card, party
  panel: people, timing ±1/±5 s up to ±60 s, Resync/Rejoin, 8 reactions, latest party chat read-only, host page:
  everyone controls, lock, ready check, next episode, make host/remove, end) and the title page "Watch together"
  start sheet (when, invite up to 7 friends, mature party). Hooks: PlayerScreen (MugiPartyLayer replaces
  MugiPartyStatusPill; Up with controls hidden opens the panel while in a party), HeroSection (button after Follow),
  MugiWatchTogetherPlayer (host's first episode sets the party episode for parties started from a title page).
- Shared screen, player voice commands, Ani-Drama banner, Social privacy (Dec 21, mockups approved): hooks in Nuvio's files —
  NuvioApplication (init), HomeViewModel.uiState (personal rows filtered), MainActivity (menu items), NuvioNavHost (header button,
  Ani-Drama onPlay), PlayerRuntimeControllerPlaybackEvents, TrackingScrobbleCoordinator, ExternalPlaybackTracker and ServerPlayback
  (`MugiSharedScreen.noSave()`), PlayerViewModel (onPlaybackStarting, bindMugiWatching), PlayerScreen (MugiPlayerVoice, MugiAskButton).
- Party invitations and shared phone screens in TV chats (Dec 22, mockup approved): new `fenrir/social/MugiChatCards.kt` and
  `MugiScreenWatchActivity.kt` (watch only; the TV never shares), Community copy `share/` (`ScreenShare.kt` and `Rtc.kt` same as the
  phone, `WatchSession.kt` from the phone's `ScreenWatchActivity.kt`). Hooks: AndroidManifest (activity), `app/build.gradle.kts`
  (`io.github.webrtc-sdk:android`), `proguard-rules.pro`.
- Easy install and self-updating test builds (Dec 22): `updater/MugiTestBuilds.kt`, `UpdateRepository.kt` (`MUGIVERSE_TEST`), `app/build.gradle.kts`
  (`-PmugiverseTest=true`), test workflow (fixed `tv` release with the newest APKs).
- Personal Audio timing test (Dec 22, test builds only): `ui/screens/player/MugiListen.kt` (server, code card, button), Community copy
  `audio/ListenSync.kt`, and for iPhones `MugiListenWeb.kt` + `assets/mugi_listen.html` (QR page). Hooks: PlayerScreen (button after Ask, card), PlayerRuntimeController.onCleared.

## MugiVerse Home: the app plus its own home screen (Jan 1, 2027; branch `launcher` only)
- A separate app, `com.fenrirread.tv.home`, built with `-PmugiverseLauncher=true`. All its code, manifest and pictures are in
  `app/src/launcher/`, which every other build ignores. Page: release `mugiverse-home` (workflow `mugiverse-home-build.yml`).
- `HomeActivity` (the home screen, apart from MainActivity), `HomeUi` (approved boards, 1280 x 720 units), `HomeApps` (apps, last
  watched, HDMI), `HomeMugi` (reads Continue Watching and the library; never writes), `HomeSwitch` (become / leave home screen, and
  the optional accessibility helper for TVs that keep their own Home button).
- Hooks in shared files, all off in the regular app: `app/build.gradle.kts` (`MUGIVERSE_LAUNCHER`, app id, source folder),
  `AppFeaturePolicy` and `UpdateRepository` (MugiVerse Home never updates itself).
