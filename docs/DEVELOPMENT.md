# Minigames developer guide

[README.md](../README.md) covers player controls, rules, and installation.

## Source and responsibilities

Java packages are rooted at `io.github.rnpmat08.minigames`.

| Area | Location and responsibility |
| --- | --- |
| Common entry point | `src/main/java` contains `Minigames`, `block/ModBlocks`, and `menu/ModMenuTypes`. It registers blocks, menus, payloads, and lifecycle hooks. Keep client imports out of common code so the dedicated server can load it. |
| Rules | `src/main/java/.../game` contains Minecraft-independent RPS, Hold'em, and Color Relay logic. Gameplay state, decisions, and validation belong on the server. |
| Minecraft integration | `block/` opens tables and handles removal. `menu/` binds actions to the player and menu, projects state, owns session storage, and handles chair and scene integration. |
| Client | `src/client/java` starts at `MinigamesClient`. `client/screen` handles input, layout and observed state. `client/poker` contains Poker presentation and shared skin and scene services. `client/music` holds the music library, player and MP3 playback. Client mixins apply Relay's rider presentation and hold Minecraft's background music. |
| Resources | `src/main/resources` contains metadata, table models, recipes, loot, and language strings. `src/client/resources` contains client mixin configuration and client assets, including Relay's 54 card faces. |
| Verification | `src/pokerTest`, `src/pokerUiTest`, `src/relayTest`, `src/musicCatalogTest`, and `src/audioTest` contain standalone Java checks. `src/gametest` adds Fabric server and graphical client tests with disposable fixtures. |

## Game paths and design decisions

- **Rock Paper Scissors.** The Game Table opens `GameTableMenu` and `GameTableScreen`. The server chooses a uniformly random computer move at round setup and keeps it private until the human submits Rock, Paper, or Scissors. It rejects repeat or out-of-phase moves and syncs the result through vanilla menu data slots. Each open menu owns its own solo first-to-three match. The server keeps the wins, losses and ties; ties count for neither side. Next round resets choices, and New match resets the score after a match ends. Closing or quitting discards the match, which is never saved. Tests cover menu lifecycle, round and match play, and number-row and keypad shortcuts.
- **Texas Hold'em.** `Holdem`, `HandRank`, and `PokerSession` manage one human and one to three bots, 10/20 blinds, betting streets, stack and pot accounting, short all-ins, side pots, split awards, uncalled returns, and successive hands. `PokerBot` uses preflop opening strength, then estimated equity and pot odds, with randomized decisions. It sees its own hole cards and public information. `PokerEquity` enumerates heads-up river opposing hands and samples other situations. Its equity credits ties with a fraction of one shared pot. Keep the estimate independent of actual hidden cards, deck order, and side-pot payouts.
- **Poker integration.** Read `PokerTableBlock`, `PokerMenu`, `PokerTableSessions`, and `PokerPresentation` for the two-block table, revision-checked commands, owner-bound world saves, and public scene and profile payloads. Private single-player recovery can resume an existing seat under a changed local development profile. `PokerScreen` and `PokerUi` own raise drafts, table layout, help, and showdown presentation. Raise By/To input converts to the same server wager target. Dialogue uses public actions and showdown events without consuming gameplay randomness. Poker chairs and tabletop props are cosmetic.
- **Color Relay.** `RelayCard`, `ColorRelay`, and `RelayBot` own rules and strategy. New decks have 108 cards and older 96-card rounds retain their deck. New deals reshuffle the remaining stock after each rejected special opener until a numbered card sets the active color. The human opens clockwise. Quick Game ends on the first empty hand after final effects. Full Ranking continues through remaining active seats. The engine handles ordered number, Skip and Reverse batches, draw-led number batches, same-kind draw stacking, stock recycling, and LAST CARD arbitration. Bot decisions use their own hand and public facts. They score remaining-hand options, batch effects, and finishing plays. Reactions are independently scheduled, and a caught bot can adapt within that round.
- **Relay integration.** `RelayMenu` validates owner, menu binding, revisions, and ordered hand positions. `RelayNetwork` sends the owner's legal actions and hand plus public table information. Keep other hands, stock order, reaction schedules and pending catches private. Catch revisions and contexts protect timing-sensitive inputs without invalidating ordinary gameplay selection. Current versioned payloads are `relay_command_v5` and `relay_state_v7`. `RelayTableSessions` saves setup preferences, profiles and validated snapshots. Closing the owner's menu pauses the round clock. New opening rules apply at deal time, and existing saves retain their round state.
- **Relay presentation.** `RelayScreen`, `RelayHand`, and `RelayLayout` own selection, previews, auto-sort, pile counts, NEXT, and reaction displays. Sorting preserves physical indexes and click order. Drawing and hit testing share card bounds. `RelayChair` owns an ephemeral server carrier independent of the menu. Closing can leave the player mounted. Stand, the dismount binding, or an invalid seat releases the rider. `AvatarRendererMixin`, `PlayerModelMixin`, and `TableSeatedPose` keep the lower body chair-aligned, bound head yaw smoothly, and preserve outward legs while leaving camera input and ordinary riding alone.
- **Music library and player.** Music is client-only apart from the block and its slot-free menu (`MusicManagerBlock`, `MusicManagerMenu`), so each player hears only their own library and no audio crosses the network. `MusicLibrary` runs catalog work on one worker and publishes committed snapshots to the client thread. `MusicCatalog` keeps managed MP3 copies and the manifest in the instance's `minigames-music` directory under a single-writer lock, with a backup for recovery. Preferences are in `minigames-music.properties`. The manifest is written as version 2 only while a playlist trim exists and as version 1 otherwise. `MusicPlayer` owns the one output, playback order, Up next and manager previews. It observes the active menu and stops when that menu ends or changes. Up next and playback position are never saved.
- **Music playback and screens.** `LocalAudioTransport` is the player's playback contract. `client/music/audio` indexes and decodes MP3s with the bundled JLayer, streams them through Minecraft's audio on the Music category, and cuts trims at exact samples. Keep file and decoding work off the render and server threads. `MusicManagerMixin` holds background music while an imported song loads or plays. `MusicManagerScreen` edits the library. `MusicTableScreen` hosts the shared `TableMusicPanel` for all three games, keeping the container menu active.

## Shared change surfaces

| Change | Dependencies to trace |
| --- | --- |
| Profiles, naming, text entry | `PokerIdentity`, `PokerPresentation`, both session stores, both setup screens, and `TableTextInput`. Empty skin ID is a valid Steve assignment. Blank fields use shared automatic names. Compare equivalent screens at the same window size and GUI scale. |
| Skins | `SkinLibrary`, `SkinFilePicker`, `PokerSkinBrowser`, `PokerSkinLinks`, `PokerSkinFiles`, and `PokerSkinDetails`. Both games use the original instance-local `poker-skins` directory. SHA-256 of original PNG bytes preserves identity across renames. Keep `minigames-poker-skin-details.properties`, names, tags, IDs and variants. The native picker uses Minecraft's bundled LWJGL TinyFileDialogs. The library supports modern 64×64 Classic/Slim and legacy 64×32 Classic and caps the catalog at 48 skins and each file at 128 KiB. PNGs, metadata and URLs stay local. Missing skins render as Steve while the assignment retains its ID. |
| Seats and scenes | `PokerSeating` and `PokerWorldScene` support both games' cosmetic scenes and bot models. Check geometry, orientation, scene lifetime and shared poses. Verify Relay's actual mount occupancy, reopen, dismount and cleanup separately. RPS has no scene or mount path. |
| Music | `ClientMusic`, `MusicPlayer`, `MusicTableScreen` and all three table screens. Check menu close, table switching, resize, Poker wager drafts and Relay reactions with the panel open. Preserve managed songs, song and playlist IDs, trims, and manifest versions 1 and 2. Never touch a player's original MP3s. |
| Block removal | `TableBreaks` handles Creative confirmation for all three tables and retains Poker's Survival chat confirmation. Trace each block's normal removal path, both Poker halves, Relay's sessions and chair, menu validity, and item drops. |
| Rules, persistence or protocol | Follow screen input through server validation, engine mutation, saved snapshot, and filtered client view. Check old saves, stale inputs and private state. Test matching client/server builds when the protocol changes. |

## Toolchain and verification

Use Java 25 and the checked-in wrapper. The checkout targets Minecraft 26.1, Fabric Loader 0.20.1, Fabric API 0.145.1+26.1, Loom 1.19-SNAPSHOT, and Gradle 9.8.2. The latest recorded run resolved Loom 1.19.4. Check `gradle.properties`, `gradle/wrapper/gradle-wrapper.properties`, `build.gradle`, and the mod metadata for current pins. The default development client uses `run/`. The build produces `build/libs/minigames-1.0.0.jar`.

Run from the assigned worktree in PowerShell.

```powershell
java -version
.\gradlew.bat --version
.\gradlew.bat test build --console=plain
.\gradlew.bat runClient
.\gradlew.bat -PminigameGameTests runGameTest --console=plain
.\gradlew.bat -PminigameClientTests runClientGameTest --console=plain
.\gradlew.bat --offline --no-parallel -PminigameGameTests -PminigameClientTests test build runGameTest runClientGameTest --console=plain
```

Use `./gradlew` on Unix and add `--offline` when dependencies and assets are cached. A sandbox may need permission to use the existing Gradle cache outside the checkout. The standalone JavaExec tasks run as dependencies of `test`, so Gradle can report `test NO-SOURCE` after those checks pass. Focused checks are `pokerChecks`, `pokerUiChecks`, `relayChecks`, `musicCatalogChecks`, `musicPlayerChecks`, and `audioChecks`. `audioFixtureChecks` is optional and reads encoded MP3s from `-PaudioFixtureDir=<directory>`, which are not in the repository. The client suites need a desktop, mute master volume, and use generated fixtures. Screenshots go under `build/run/clientGameTest/screenshots`. Reserve one desktop slot at a time for graphical automation. Use disposable worlds and libraries and keep test worktrees away from the live game directory.

### Assemble the music release archive

Run `./gradlew musicRelease` (PowerShell `.\gradlew.bat musicRelease`). The ZIP in `build/distributions/` includes the mod JAR, the pinned JLayer source archive and the decoder notices and replacement instructions. The task checks the source archive SHA-256. For an offline build, pass `-PjlayerSourceArchive=<path to the verified source JAR>`.

Use the complete ZIP when distributing the bundled music build. The ordinary `build` task produces its JAR under `build/libs/`. [Decoder notices and replacement instructions](../licenses/JLayer.md)

### Test suites

- **Standalone checks** run with the ordinary build: Poker rules and UI layout, Color Relay rules, LAST CARD timing boundaries, the music catalog, player and MP3 playback, and 180 seeded balancing rounds across both Color Relay modes. Bots won 136 of those rounds, including 51 after the winning bot had been caught.
- **Fabric server tests** (`-PminigameGameTests runGameTest`) exercise table placement and drops, session ownership and saves, explosion resistance, Music Manager placement, menu, drops and recipe, menu action validation, pending catch reload, Poker turns and action labels, and Rock Paper Scissors matches.
- **Graphical client tests** (`-PminigameClientTests runClientGameTest`) need a desktop. The Color Relay test covers setup, ordered selection and auto-sort, keyboard play, active color changes, stacked draws, reaction clicks, long-name feedback at the narrowest layout, close and resume, and round completion. The Poker tests cover play, wager controls, End game confirmation, action labels, settings and rendering. The Rock Paper Scissors test plays a full match with number-row and keypad keys. The music tests import generated MP3s and cover the Music Manager, trims, the background-music hold, and the table controls, song list and Up next. Tests also exercise native picker result handling in both menus, default Steve naming, and closing, reopening and dismounting after seating. The suites run with Minecraft muted.

### Manual smoke test

Run `runClient` and use a disposable Creative world.

1. Place a Poker Table in an open area and try each orientation. Block the second space and confirm placement is rejected. Open the table from each end.
2. Start with one bot and 100 chips. Play through a showdown and check the displayed hand ranks. Start the next hand and confirm button, blind and stack changes. Try a wager below the minimum, a legal raise, and an all-in. Verify the settlement against the pot and any uncalled refund.
3. Repeat setup with two and three bots. Play until an unequal all-in creates a side pot. Toggle Equity before and after moves and check that it follows changes to the board and live opponents without stalling input.
4. Close and reopen during a hand and check that the session resumes. Save and quit, reload the world, and check that the same cards, pot, and action are waiting. In Survival, start breaking either half, choose **Break table** in chat, and check that both halves disappear and one item drops. Repeat from the other half. Replace the table and check that it opens to setup after another save and reload.
5. Open a Game Table and play a first-to-three Rock Paper Scissors match.
6. In Color Relay, with sound on, call LAST CARD, get caught, catch a bot and make a false catch. Check that each chime is audible and distinct and that back-to-back banners do not overlap.
7. Import an MP3 in a Music Manager and play it at each table with sound on. Seek, pause, queue a song and switch audio devices. Check that Minecraft's background music stays quiet while the song plays and can return after a pause.

### Verification by risk

Choose checks by the risk of the change. The combined command covers broad regressions when the change warrants it.

| Change | During implementation | Before integration |
| --- | --- | --- |
| Documentation or other changes with no runtime effect | Check changed text, links, commands against source, and the diff. | Reuse the same checks when the reviewed content is identical. |
| Isolated code, rule or UI behavior | Run the affected build/checks and focused regression. Use the actual client for interaction and layout changes. | Verify the impacted entry point and its dependent behavior. Reuse passing evidence for the identical relevant code and environment. |
| Shared gameplay, save/permission/destructive paths, protocol, cross-game UI or overlapping changes | Run focused checks while developing each slice. | Run the broader applicable checks once on the combined candidate. Include save compatibility, server authority and affected client flows as appropriate. Use the full combined suite when the risk spans those surfaces. |

One owner runs each required check per relevant snapshot and environment. A reviewer checks whether the evidence supports the claims and reruns a check only for an uncovered risk, a meaningful environment difference, or inconsistent results. Retest affected paths after substantive fixes or integration conflict resolution. A hosted run is distinct evidence for Linux and the actual branch being delivered. CI runs the build and server GameTests. Keep Minecraft muted for automated client tests, serialize graphical runs on a shared desktop, and use disposable data.

## Evidence and open work

- **Verified baseline.** GitHub Actions runs the build and all Fabric server tests on every push to `master`; use the latest run for hosted evidence. Graphical client tests run locally.
- **Open verification.** Separate-client seating and dimension transfer/cleanup plus delayed or reordered LAST CARD packets near the cutoff need real multiplayer evidence. Live mouse feel, audible reaction feedback and compact banners, native clipboard paste, public HTTPS import, and macOS/Linux native PNG and MP3 pickers remain open. Audible music mixing and audio device switching also need a manual check. Windows PNG picker open, cancel and valid import, and Windows MP3 import, were user-verified. A pre-v5 active LAST CARD world fixture remains missing.
- **Known limitations and follow-ups.** RPS is solo and menu-local. Poker and Relay are one human against bots. Remote players can see supported cosmetic scenes, with Steve fallback when they lack the PNG. Some Relay strings are English literals. The prior paired bot benchmark used a scripted human and showed a higher Full Ranking median despite improved mean duration.
