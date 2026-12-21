# MugiVerse TV: handoff for the next Claude session (Dec 21, 2026)

Plan: the owner's "MugiVerse TV: feature map and work plan" (Dec 20). Phases 0–2 are built, Phase 3 is half done.
Every change to Nuvio's own files is listed in `MUGIVERSE_CHANGES.md` (keep adding to it).

## Owner rules (important)
- **Show a polished mockup before any new or changed UI** (rich 16:9 TV frames with artwork, glass, focus glow — not
  wireframes). Build only after the owner approves it.
- He tests on the TV with **GitHub test builds**, not PC builds. Keys live only in GitHub secrets.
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
| Phone app | `fenrirfen-cell/mugiverse`, main line `feature/atlas-4` (beta r850 requested Dec 21) |
| Phone reading module (Tsundoku) | `fenrirfen-cell/tsundoku1.0.0`, branch `friends-reading` (pinned as submodule `tsundoku` in the phone repo; bump with `git update-index --cacheinfo 160000,<sha>,tsundoku`) |
| Friends server (Cloudflare Worker) | phone repo `community-server/`; deploy = push to branch `friends-deploy` (status in branch `friends-deploy-status`). Linked devices deployed Dec 21 (103 tests pass: `cd community-server && npm test`, no install needed) |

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
- Latest TV test build: **r18** (extensions from phone, Watch Together party screens, anime check, library versions).

## Next, in order
1. **Phone: done Dec 21 (beta r852, not yet tested by the owner).** Books without a backup list in Library tools,
   new-source offer banner in the Library (tsundoku ce23663), plus 848–850 backup work. Nothing left here
   unless the owner reports problems. Still: don't promote to everyone until the owner has tested Friends.
2. **TV Phase 3**
   - Send my extensions phone → TV: **built Dec 21; server deployed, phone beta requested (7th Dec 21); not yet tested** (mockup approved: Design
     artifact "MugiVerse TV: Send my extensions"). TV code on this branch; server change on phone repo branch
     `friends/extensions-to-tv` (104 tests pass), phone button on `feature/extensions-to-tv`. Server deploy and phone
     beta wait for the owner's OK. Only from a linked phone for now (QR import not built).
   - Full Watch Together party screens on TV: **built Dec 21 (mockup approved), not yet tested on a TV.** Chat is read-only on the TV
     (reply from the phone); the "When" choices match the phone (Now, 1 h, 3 h, Tomorrow, 3 days).
   - Anime adult check (anilist / mal via AniList isAdult, kitsu via Kitsu nsfw; unreachable or hidden = unverified):
     **done Dec 21** — TV on this branch (r17+); phone on branch `feature/anime-adult-check` (not merged, needs a beta OK).
   - Then: privacy controls + shared-screen mode; shared watchlists, recommendations, movie nights, profiles;
     phone as remote and keyboard.
3. **Phase 4 Personal Audio** (the app's main idea): prototype one extra language to one phone on wired headphones
   and measure sync. A standalone sync PoC exists from the first session (owner has the zip + HANDOFF.md).
4. Small leftovers: mic button in the player, Ani-Drama featured banner, version alignment: Ktor 3.4.1, Supabase 3.4.1, kotlinx-serialization 1.10.0 now match the phone (Dec 21, r18).
   AGP/Kotlin deliberately stay on Nuvio TV's versions (AGP 9 / Kotlin 2.4 would clash with every upstream merge).

## Gotchas
- The PC (J:\MugiVerse\MugiVerseTV) has `build-mugiverse.bat` (Desktop launcher "Build MugiVerse TV.bat") for compile
  checks; computer-use access expires after 2 h idle.
- Phone builds can fail on Maven Central "429 Too Many Requests" when two run at once: rerun the failed job.
- Friends test builds (`friends-beta-N`) are never offered by the phone's updater; use the main line instead.
