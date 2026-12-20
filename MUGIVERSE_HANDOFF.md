# MugiVerse TV: handoff for the next Claude session

Branch `mugiverse/phase0` (from `fenrir-tv`). **Nothing here has been compiled**: it was written
without the Android SDK. Your first job is to get it building, then test on a TV.
Don't merge into `fenrir-tv` until the owner says so: a push there publishes a release that TVs update to.

Plan: the owner's "MugiVerse TV: feature map and work plan" (Dec 20, 2026). Owner preferences:
show a preview/mockup before any new UI; PC's C: drive is full, so put SDK, Gradle caches and
the checkout on **J:** (e.g. `GRADLE_USER_HOME=J:\gradle`).

## Build

```
git checkout mugiverse/phase0
./gradlew :app:assembleFullDebug            # main app
./gradlew :app:assembleFullDebug -PmugiverseSpanish=true   # MugiVerse TV Español
```
`local.properties` needs the TMDB key etc. (the repo secrets `LOCAL_PROPERTIES` hold the real one).

## What's on the branch (commit order)

1. Merge of official Nuvio TV 1.2.0-beta.9 (conflicts hand-resolved: build.gradle.kts, strings,
   StreamRepositoryImpl, NuvioNavHost, StartupSplashScreen, PlayerRuntimeControllerSourceFallback).
2. Rename Fenrir TV → MugiVerse TV (app id stays `com.fenrirread.tv`; release tags keep `fenrirtv-`).
3. Legacy Nuvio Watch Party off (`fenrir/LegacyWatchParty.kt`).
4. MugiVerse TV Español: separate Spanish-only app (`fenrir/SpanishApp.kt`, `-PmugiverseSpanish=true`).
5. Mid-play stall switch, 25 s (`ui/screens/player/FenrirStallWatch.kt`).
6. Home: Top 10, Coming up, For you, Rediscover (`fenrir/Mugi*.kt`, hook `ui/screens/home/MugiHomeRows.kt`),
   with on/off switches (`fenrir/MugiHomeRowSettings.kt`).
7. Header: Surprise me (`fenrir/MugiSurpriseMe.kt`, hook in NuvioNavHost Home route).
8. Title page: rating badge + reviews, Follow, Previously… + Characters, Where to watch
   (`fenrir/MugiRatingBadge.kt`, `MugiFollow.kt`, `MugiStoryMemory.kt`, `MugiWhereToWatch.kt`; hooks in HeroSection).

Every touch of Nuvio's own files is listed in `MUGIVERSE_CHANGES.md` and marked `// MugiVerse` in code.

## Most likely compile problems

- `PlayerRuntimeController.kt`: the stall-watch `init` sits right after `_uiState`; check property order.
- `HomeViewModelCatalogPipeline.kt`: `mugiHomeRows(displayRows)` is a suspend call inside the pipeline.
- Hilt `@EntryPoint` interfaces in `fenrir/` (SpanishApp, MugiFollow, MugiStoryMemory): need kapt/ksp to see them.
- `app/build.gradle.kts` `variant.manifestPlaceholders.put(...)` (manifest label `${mugiverseAppLabel}`).
- Imports in the new `fenrir/Mugi*.kt` files (tv-material3 `Text`/`Surface`, Coil 3 `AsyncImage`).
- `ModernHomeRows.kt`: `MugiTop10.Rank { ModernCatalogRowItem(...) }` wrapper braces.

## Test checklist on a TV

- App name/wordmark say MugiVerse TV; settings theme says MugiVerse; old installs see the update.
- Spanish app installs beside it, is all Spanish, has no language picker or Modo español toggle.
- A link that stalls mid-play switches source after ~25 s and resumes at the same spot.
- Home: Top 10 (numbers beside posters), Coming up, For you, Rediscover; switches hide them.
- Surprise me opens a title page; rating badge dialog scrolls with the remote; Previously… never shows
  episodes past your furthest watched; Where to watch shows the JustWatch credit.
- D-pad focus can reach the header buttons and every new title-page button.

## Not done yet (Phase 1)

Ani-Drama update, CloudStream source sections and link choice, source health and auto-off, plugin
updates and backups, Release Radar and Alerts, Captain's Log, Discover extras, owner profiles with
Safe Browse. Also: Phase 0's Kotlin/AGP/Ktor/Supabase version alignment, and confirming phone and TV
use the same account server.
