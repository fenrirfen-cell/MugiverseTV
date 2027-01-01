# MugiVerse TV: handoff for the next Claude session (Dec 21, 2026)

Plan: the owner's "MugiVerse TV: feature map and work plan" (Dec 20). Phases 0–2 are built, Phase 3 is half done.
Every change to Nuvio's own files is listed in `MUGIVERSE_CHANGES.md` (keep adding to it).

## Owner rules (important)
- **Show a polished mockup before any new or changed UI** (rich 16:9 TV frames with artwork, glass, focus glow — not
  wireframes). Build only after the owner approves it.
- He tests on the TV with **GitHub test builds**, not PC builds. Keys live only in GitHub secrets.
- **Phone builds must reach him through the app's own updater** (Dec 21): main line + a `.github/beta-request.txt` line.
  Never hand him a `friends-beta-N` APK; those are never offered in the app.
- `fenrir-tv` is the release branch: a push there publishes a real release that installed TVs update to. The owner
  OK'd releasing from it (Dec 20, r13 = MugiVerse TV 1.2.0-beta.9). Ask before pushing there again.
- Phone main line (`fenrirfen-cell/mugiverse`, `feature/atlas-4`): pushing + a line in `.github/beta-request.txt` makes a
  beta build that phones with "Get beta builds" get. **Don't run "Promote Fenrir release" (everyone) until the owner says
  so** — he wants to test Friends first (Dec 21).
- Keep usage low; leave clear notes when stopping.

## Repos and branches
| What | Repo / branch |
|---|---|
| TV app (this repo) | `fenrirfen-cell/MugiverseTV` (renamed from NuvioTV Dec 21; no longer a GitHub fork of Nuvio TV, still merges official Nuvio TV releases by address), work branch `mugiverse/phase0` (pushes make test pre-releases `test-mugiverse-rN`, workflow `mugiverse-test-build.yml`); release branch `fenrir-tv` |
| Phone app | `fenrirfen-cell/mugiverse`, main line `feature/atlas-4` (just a branch name, Atlas itself is paused; latest beta **r867**, Dec 22) |
| Phone reading module (Tsundoku) | `fenrirfen-cell/tsundoku1.0.0`, branch `friends-reading` (pinned as submodule `tsundoku` in the phone repo; bump with `git update-index --cacheinfo 160000,<sha>,tsundoku`) |
| Friends server (Cloudflare Worker) | phone repo `community-server/`; deploy = push to branch `friends-deploy` (status in branch `friends-deploy-status`). Linked devices and the extensions inbox deployed Dec 21 (104 tests pass: `cd community-server && npm test`, no install needed) |

## Done (all compiled; most NOT yet tested on a TV — the owner's test is the gate)
- Phase 0–1: upstream merge, rename, Spanish-only app, stall switch, Home rows, Surprise me, rating, story memory,
  where to watch, Captain's Log, Release Radar, Sources (health, sections, Play from), Ani-Drama update (Movies & TV
  calendar, reminders, Continue, search, cache), Discover (Browse, genre cards), owner PIN + Safe Browse.
- Phase 2: Amethyst design system (`fenrir/MugiDesign.kt`, theme palette), header alerts bell, glass side menu and
  player island, page light, voice assistant (`fenrir/assistant/`).
- Phase 3 so far: linked devices (server + phone "Your TVs" + TV "Link this TV"), Social screen
  (`fenrir/social/MugiSocialUi.kt`), Friends core copied from the phone (`app/src/main/java/com/mugiverse/community/**`,
  non-UI, keep it in step with the phone's `community/` module), Watch Together in the TV player
  (`fenrir/social/MugiWatchTogether.kt`, `ui/screens/player/MugiWatchTogetherPlayer.kt`, status pill).
- Latest TV test build: **r29** (iPhone page by QR code; r28: Personal Audio timing test; r27: easy install + self-update; r26: party invites + shared phone screens in chats; r24: joining a party picks your link by itself; r23: host leads; before it r22: the six approved screens; before it r19: extensions from phone, Watch Together party screens, anime check, library versions).

## Next, in order
1. **Phone:** beta **r855** (Dec 21) has the Friends redesign (mockup approved: Design "MugiVerse phone: Friends
   redesign", blue) and Friends → Your TVs → Send extensions. The owner said it's all good. Not in any beta yet: the
   anime adult check (`feature/anime-adult-check`); ask before sending. Don't promote to everyone until he says so.
2. **TV Phase 3**
   - Send my extensions phone → TV: **built and live on all three sides (Dec 21): TV r14+, server deployed, phone
     r853+.** Not confirmed on a TV yet. Only from a linked phone (QR import not built).
   - Full Watch Together party screens on TV: **built Dec 21 (mockup approved), not yet tested on a TV.** Chat is read-only on the TV
     (reply from the phone); the "When" choices match the phone (Now, 1 h, 3 h, Tomorrow, 3 days).
   - Anime adult check (anilist / mal via AniList isAdult, kitsu via Kitsu nsfw; unreachable or hidden = unverified):
     **done Dec 21** — TV on this branch (r17+); phone on branch `feature/anime-adult-check` (not merged, needs a beta OK).
   - **OWNER, Dec 21 late evening: TV work is on again** ("Ok keep going on the TV app").
   - **PHONE PARTY BUTTONS IN THE PLAYER: approved and built Dec 21 (14th beta request, r861, published).**
     `PartyOverlay.kt`; shown with the player's controls through `RenderFriends(controlsVisible)`; chat opens the party's chat.
   - **PHONE, 13th beta request (Dec 21, r860, published):** `Refresh.kt` (pull to refresh, reads again when the app
     comes back on screen), refresh button back in chats, dead live connections are dropped after 60 s of silence, chats re-read
     every 25 s, and a notice when an invitation card can't be posted.
   - **SCREEN SHARING + ONE-TAP PLUGIN UPDATES: approved and built Dec 21 (15th beta request, r862, published). Never tried on real
     phones by Claude: ask the owner how it went.** No relay key (owner declined the credit card): phones connect directly.
     Server (live, `friends-deploy` at `e2937db`, 107 tests pass): `community-server/src/share.ts` (`ShareHub` inside `CommunityRoom`),
     `GET/POST/DELETE /v1/rooms/<conv>/share`, WebSocket `/v1/rooms/<conv>/share/live`, card kind "screen" (minutes once over).
     To add a relay later: return TURN entries from `ICE_SERVERS` in `share.ts` (`TURN_KEY_ID`, `TURN_KEY_API_TOKEN` as secrets, with a
     monthly limit under the free 1,000 GB); the app already uses whatever the server sends.
     Phone, `community/`: `share/ScreenShare.kt` (link, quality, `SoundBuffer`), `ui/ShareParts.kt` (sheet, banner, card, viewer bar);
     androidMain `share/`: `ScreenSource.kt` (capture; `PhoneSound` overwrites the microphone with playback sound), `Rtc.kt`,
     `AndroidScreenShare.kt` (+ `ScreenShareService`), `ScreenWatchActivity.kt` (floating window). Library `io.github.webrtc-sdk:android`.
     DM and group chats only; 1 share per chat, 3 viewers.
     Plugins: Alerts row runs `FenrirPluginUpdates.updateEverything()` (app scope, progress, failures named, tap to retry).
   - **PHONE, 12th beta request (Dec 21, r859, published):** a show opened by IMDb id found nothing on a phone without a metadata add-on, and TMDB
     pages had no episodes. Fixed in `TmdbMetadataService.fetchStandaloneMeta` / `buildEpisodeVideos`.
     Check the TV (Nuvio base) for the same gap when a party is joined there.
   - **PHONE WATCH PARTY + INVITE IN CHAT: approved and built Dec 21 (11th beta request, r858, published).**
     Phone: `PartyParts.kt` (tab, start sheet, invite dialog, chat card), `CommunityController.sendInviteCards`,
     `FriendsTitles.kt` (Continue watching, TMDB search, posters), party reminders in `MugiFriendsNews.remind`.
     Server (live, `friends-deploy` at `1def234`, 105 tests pass): card kind "party" (host only), `GET /v1/parties/status`,
     and `mediaType` "series" is accepted as "tv" (parties for shows were always refused before).
   - **PHONE, 10th beta request (Dec 21, r857, published):** "Add all" was cancelled when its question box
     closed; it now runs on Friends' own scope, reports what was added or failed, and messages draw above Friends
     (`MugiFriendsAndroid.addExtensions`, `FriendsToast`, `FriendsWiring.apply`). Background notifications:
     `MugiFriendsNews.kt`, WorkManager about every 15 min, counts only, no Firebase, no server change. Limit: a second message
     in a chat that is already unread isn't announced (the server only counts unread chats). Instant alerts would need push.
   - **PHONE CHAT SCREEN: approved, built and pushed to `feature/atlas-4` Dec 21 (9th beta request, r856, run
     green).** `ChatParts.kt` (header, bubbles, press and hold, typing box), `RoomScreen.kt`, `ChatCache.kt` (memory-only copy of
     chats, friends and the newest 50 messages, so chats open and close at once), `ChatTime`. Back now steps inside Friends
     (`phoneBack` in `CommunityRoot`). Quick check without an APK: `gh workflow run community-checks.yml --ref <branch>` (3 min).
     Its `FriendsTest.friendCodesFromQrTypedOrPasted` fails and isn't from this change: the test refuses 10-character codes, the app takes them.
   - **THE SIX APPROVED SCREENS ARE BUILT (Dec 21 night), none tried on a real TV yet.** Design "MugiVerse TV: Shared screen and
     privacy" (https://claude.ai/artifact/6otUHTQ4yd4uX7s8ZmWviM).
     Shared screen: `fenrir/MugiSharedScreen.kt` (sofa button in the Home header; it was not in the mockup, tell the owner). "Don't save"
     (`noSave()`) is checked in the player's progress/scrobble/add-on events, `TrackingScrobbleCoordinator`, `ExternalPlaybackTracker` and
     `ServerPlayback`; a playback started in Shared screen stays unsaved to its end. Android TV's own launcher row isn't touched.
     Player voice: `fenrir/assistant/MugiPlayerCommand.kt` (parser, unit-tested), `ui/screens/player/MugiPlayerVoice.kt` ("Ask" button).
     Ani-Drama banner: `ui/screens/anidrama/MugiBanner.kt`; the Continue row now sits under it on the first chip only.
     Privacy tab: `fenrir/social/MugiPrivacyUi.kt`, reporting in `bindMugiWatching`. **Its server part is live since Dec 22 (owner said yes; branch `friends/privacy`, 111 tests).**
     The Privacy Policy text should mention shared titles.
   - The test workflow has a second job that runs only MugiVerse's own unit tests.
   - **PHONE, 16th beta request (r863, published Dec 22):** Play was locked ("Playback unavailable") with only CloudStream/Aniyomi installed;
     `PlaybackAvailability.kt` now counts `FenrirPlugins` hosts.
   - **PHONE, 17th beta request (r864, Dec 22), not yet tried on real phones:**
     - Watch Party: the owner said the host lagged behind. The host now leads: `SyncDriver.step(leads = true)` never moves a host who is
       a bit off, `alignTo` re-publishes the host's place, and everyone else waits (20 s at most, `waitingForHost`) while the host's
       video loads. Same `party/` files in the TV (r23). Works best when both people have the new version.
     - Friends > Privacy (mockup approved): `ui/PrivacyScreen.kt`; reporting is `shareWatching` in `PlayerScreenRuntimeFriends.kt`
       (only TMDB's own title, never a file or source name; not for kids' profiles).
   - **Server, live since Dec 22 (owner said yes):** branch `friends/party-host-leads` (`7c3148a`, 112 tests): changing "everyone controls" or the host no longer
     throws people back to where the video last started.
   - **Joining a party picks your own best source by itself** (mockup approved Dec 22, boards PickFinding / PickFound / PickNone): PHONE r865 (18th beta
     request), TV r24. Both use the assistant's "arm, then open the link list" path with the host's quality first. Phone: `friends/PartyJoin.kt`,
     `joinWithOwnSource` in `MugiFriendsAndroid.kt`, `StreamDestination.kt`, `community/ui/PartyJoin.kt`, `tryAnotherLength` (switches up to 3
     times when the server says the length differs). TV: `fenrir/social/MugiPartyJoin.kt`. Anime tracker ids still open the title page.
     Not tried on real devices.
   - **Server, live since Dec 22 (owner said yes):** `friends/party-quality` (`80a6906`, 113 tests) passes on the host's quality label
     ("1080p"), so joining looks for the same quality.
   - **TV chat cards: party invite + shared phone screen (mockup approved and built Dec 22, TV r26), not tried on a real TV:** `MugiChatCards.kt`,
     `MugiScreenWatchActivity.kt`, `community/share/` (watch only). The invite card shows who is in the party but not the exact minute (the server
     doesn't tell people outside the party). The TV's chats now also reconnect when a connection dies silently (same fix as the phone).
   - **Easy TV install (Dec 22; the owner had not installed any TV build yet: "too long to type"):** newest test build always at
     https://github.com/fenrirfen-cell/MugiverseTV/releases/download/tv/MugiVerseTV.apk (also `MugiVerseTV-Espanol.apk`, `MugiVerseTV-universal.apk`).
     From r27 test builds update themselves to newer test builds (`MUGIVERSE_TEST`, `MugiTestBuilds.kt`). **Downloader code: 4314625**
     (aftv.news/4314625, made by the owner Dec 22 for that link; never rename the `tv` release or its files, or the code stops working).
     When releasing for real: test builds have higher version codes (r27+) than the release line (r13), so a TV with a test build can't take
     a release until the release workflow's numbers pass it.
   - **Personal Audio (Phase 4), plain timing test built Dec 22, not tried yet (he tests at home):** TV r28 (player button "Listen on phone", test builds
     only, `ui/screens/player/MugiListen.kt`), phone Settings > Advanced > "Personal Audio test" (`features/personalaudio/`, 19th beta request).
     Shared rules `community/audio/ListenSync.kt` (unit-tested). The phone opens the TV's own link and plays its sound early for Bluetooth; slider
     remembered per headphones. No torrents (served inside the TV only). The link travels unencrypted on the home Wi-Fi: fix before the real version.
     Real screens need a mockup first.
   - **Personal Audio for iPhones (they can't install the app): he picked the Safari page (Dec 22).** Plain test in the TV: `MugiListenWeb.kt` (the TV reads
     the sound itself, torrents too) + `assets/mugi_listen.html`; QR code in the "Listen on phone" card. Page tested against a stand-in TV
     (`tools/mugi-listen/`): within about 10 ms. Not tried on a real iPhone.
   - **DEBRID AT HOME (owner-approved mockup, Dec 22; he OK'd changing the TV and the Friends server for it):** links of a debrid service
     that's playing on another of his devices are greyed out, auto-play skips them. TV `fenrir/MugiDebridTurns.kt` (same rules and test
     values as the phone's `features/debrid/DebridTurns.kt`; change both together). Notes: phone repo `docs/DEBRID_AT_HOME.md`. Server live:
     branch `friends/debrid-in-use` (`6171058`, 117 tests), `POST /v1/debrid/check | playing | stopped`. Off until switched on in Settings >
     Debrid on each device. Household only, on purpose: the services don't allow sharing with friends. Not tried on real devices by Claude.
   - **Two sessions at once (owner asked, Dec 22):** one does the TV repo, the other the phone app. The phone session works on
     `feature/friends-redesign` (same as `feature/atlas-4`), pulls first, doesn't push to the TV repo or `friends-deploy`, and asks him before new UI.
     Only one phone session at a time.
   - Then: shared watchlists, recommendations, movie nights, profiles; phone as remote and keyboard.
3. **Phase 4 Personal Audio** (the app's main idea): prototype one extra language to one phone on wired headphones
   and measure sync. A standalone sync PoC exists from the first session (owner has the zip + HANDOFF.md).
4. Small leftovers: mic button in the player and Ani-Drama banner (both in the mockup above), version alignment: Ktor 3.4.1, Supabase 3.4.1, kotlinx-serialization 1.10.0 now match the phone (Dec 21, r18).
   AGP/Kotlin deliberately stay on Nuvio TV's versions (AGP 9 / Kotlin 2.4 would clash with every upstream merge).

## Gotchas
- The PC (J:\MugiVerse\MugiVerseTV) has `build-mugiverse.bat` (Desktop launcher "Build MugiVerse TV.bat") for compile
  checks; computer-use access expires after 2 h idle.
- Phone builds can fail on Maven Central "429 Too Many Requests" when two run at once: rerun the failed job.
- Friends test builds (`friends-beta-N`) are never offered by the phone's updater; use the main line instead.
- **Never push `friends-deploy` from a sparse/partial checkout**: on Dec 21 that deleted every other file on the branch
  (restored at once, nothing live broke). Check `git show --stat` before pushing it.
- Pushes that only touch `.md` files don't start a TV test build.

## MugiVerse Home (Jan 1, 2027; branch `launcher` only)
- Two apps, owner's choice: **MugiVerse TV** stays exactly as it is; **MugiVerse Home** is the same app plus the launcher
  (`com.fenrirread.tv.home`, page `mugiverse-home`). Don't merge `launcher` into `mugiverse/**` or `fenrir-tv` without asking.
- Every push to `launcher` builds it, posts it, and opens it on two virtual TVs (Android 11 and 14) with sample shows; small
  pictures are in the job log ("PIC" lines).
- Found on the virtual TVs: Google's home screen keeps the Home button even after MugiVerse is chosen. The accessibility helper
  ("MugiVerse Home button") is what makes Home and turning on land in MugiVerse there.
- Not built yet: Look settings, Kids mode, screensaver, Spanish MugiVerse Home, "New today" row, updating itself.
