# Minigames

Minigames is a Fabric mod for Minecraft 26.1 that adds three tabletop games played against computer opponents: a quick first-to-three **Rock Paper Scissors** match, saved games of **Texas Hold'em Poker**, and **Color Relay**, a color-matching card game with draw stacking and LAST CARD calls. Poker and Color Relay games save with the world, show seated bots with custom skins, and are protected from explosions and other players. An optional **Music Manager** lets each player import their own MP3s and listen to them at any table.

**Requirements:** Minecraft 26.1, Fabric Loader 0.20.1 or later, Fabric API, and Java 25. Use the same mod build on the server and every client.

![Color Relay table during a round in a disposable development world](docs/images/color-relay.png)

## Project status

This is a preliminary source release for Minecraft 26.1. This repository is a public source snapshot of the ongoing Minigames project. The three games are currently solo against computer opponents. Poker and Color Relay save progress per table. Music libraries and custom skins stay on each player's client.

The mod uses Java 25, Fabric Loader, Fabric API, and Gradle with Fabric Loom. The game rules run on the server, with separate client code for screens, table scenes, and local audio. Near-term work focuses on playback and platform verification, along with gameplay and interface refinements.

## Build and run

Install JDK 25 and run `./gradlew build` (Windows `.\gradlew.bat build`) for the build and standalone checks. Run `./gradlew runClient` (Windows `.\gradlew.bat runClient`) to try the mod in a development instance. For a regular Minecraft instance, install Fabric Loader and Fabric API for Minecraft 26.1 and place the locally built Minigames JAR in `mods/`. Use matching mod builds on client and server. The [developer guide](docs/DEVELOPMENT.md) covers the test suites and project structure.

## Rock Paper Scissors

Find **Game Table** in Creative's Functional Blocks or use `/give @s minigames:game_table`. Place and right-click it, then choose **Rock Paper Scissors**. Click a move or press **1**, **2**, or **3** on the number row or keypad for Rock, Paper, or Scissors. The server picks its move before you submit yours and reveals it with the result. The first side to win three rounds takes the match, and ties count for neither side. Choose **Next round** to continue and **New match** after a match ends. The score lasts while the menu is open. Quitting or closing the menu ends this solo session and its score.

## Texas Hold'em Poker

In a Creative world, find **Poker Table** under Functional Blocks or use `/give @s minigames:poker_table`. Place it where the two horizontal block spaces are free and right-click either half. Choose one to three bots, enter 100 to 1,000,000 starting chips per player, and select **Start game**. The blinds are 10/20.

Choose **Bet...** or **Raise...** to open the amount panel. **Raise By** is the default: enter the increase above the current highest street wager. **Raise To** enters your final street total. With 20 to match, By 20 and To 40 both mean a total of 40; the extra cost is 20 if you already committed 20, or 30 if you committed 10. The selected mode shows its full minimum and maximum, plus the resulting total and additional cost before **Confirm**. Switching modes preserves a valid intended total. With no current wager, both modes enter the opening bet. Invalid amounts disable Confirm; legal short all-ins remain available. **Cancel** or Esc changes nothing. Enter does not submit, and new server revisions or resizing discard drafts. Your mode choice persists through the open screen's rounds and hands; reopening defaults to By.

The amount panel starts at the lowest legal wager, including a short all-in when it is the only legal raise. Drag the slider or type the exact amount. Both inputs update the same draft before confirmation.

**To match** is the current street's total wager; **Call adds** is the extra cost to call, capped at your stack. **Outright win** excludes ties; **Equity** credits tied best hands with their fraction of one shared pot. The estimate treats live opponents' hands as uniformly unknown and uses only your cards and the public board. Heads-up on the river it checks every possible opposing hand; other situations use sampling. Actual side-pot awards are settled separately. Click **i** for explanations of wagers, limits, equity, pots, positions, and results.

Cards use separated ranks (including **10**) and original red/dark suit icons. You sit at the bottom, bots around the center board. Seat panels group each player's chips, street wager, roles, status, and legitimate hole cards. All players and all five board positions remain visible, including four-seat showdowns at a scaled 320×240 window. Gold outlines mark the turn during play and every pot recipient after settlement. Hand descriptions and full awards appear at each seat; uncalled returns are separate beside the board, with additional full-size details on seat hover. No table or showdown scrolling is needed. Only longer help and betting instructions scroll; action controls remain fixed.

Use **Next hand** to continue with the same stacks. **Close** lets you return to the same session, including after a normal world save and reload. **End game** asks for confirmation before clearing the saved session. Choose **Cancel** or press Esc to keep it. Breaking either half also clears the save.

When you mine either half of a Poker Table, open chat and select **Break table** to confirm or **Keep table** to cancel. Confirm while the table is in reach. The prompt expires after 30 seconds of world time. If you cancel and try again, use the new message in chat.

If the development client changes your player profile between launches, reopen the table in your private single-player world and select **Resume saved game**. This transfers the saved seat to your current profile and keeps the current hand, chip stacks, and bots. Shared worlds keep another player's session locked.

### Bot names and the shared skin library

Choose a bot count in setup. Leave a name field blank to use the skin's name, or type a name of your own. Bots using the same default name receive numbered suffixes. Names accept up to 16 characters using letters, digits, spaces, hyphens, underscores, and apostrophes. Names and skin selections are saved with the table's session. The portrait next to **You** uses your current Minecraft skin when available.

1. Choose **Import PNG…** to open your operating system's file picker and select a PNG. To target a specific bot, open **Choose skin…** in that bot's row first. After importing, click the highlighted skin to assign it.
2. Scroll the library or search by filename, custom name, or tag. Click a skin's name to apply it. Use the pencil button to edit its name and comma-separated tags, or the trash button to remove it after confirmation. Deletion affects matching PNGs in the shared library. Choose **Classic** or **Slim** for a 64×64 skin. Legacy 64×32 skins are Classic. The **Steve** button restores the default.
3. Start the game to save the selections. The client accepts up to 48 valid skin files, each at most 128 KiB. Damaged images and linked files are skipped. The saved selection identifies a skin by its content, so moving or renaming a file within the folder preserves the selection. If a file is missing or replaced, the portrait and model use Steve until the original skin is available again.

Poker and Color Relay use the same mod-wide library. It keeps the original `poker-skins` folder and skin IDs, so existing files, names, tags, and bot assignments carry over without copying or importing them again. To add files in bulk, copy them into that folder in the game's instance directory. In the default Windows installation this is `%APPDATA%\.minecraft\poker-skins`. The Gradle development client normally uses `run/poker-skins`.

To skip downloading the file yourself, choose **Skin link…** in setup, paste a public HTTPS link, select the bot, and choose **Import skin**. NameMC skin page links and direct PNG links work. Other public skin pages can work when they expose a downloadable PNG in the page. If a site blocks automatic requests or only serves a rendered preview, copy the direct PNG link from its download button or use **Import PNG…** with the downloaded file.

Link import saves the validated PNG to your local library and selects it for the chosen bot. Skin URLs and files stay on your client. Other players see Steve unless they already have the same PNG in their own library. No account or upload is needed, and local PNG imports work offline.

### Table scene and bot dialogue

Walk around a table with a saved game to see the configured seats, seated players, and static decorative card backs and chips. These are client-side visuals. The existing two-block footprint, collision, and interactions still apply. A blocked chair position is skipped to keep nearby builds clear. Ending the game or breaking the table clears the scene.

**Dialogue** is off by default and remembers your choice across client restarts. When enabled, a red badge on **Log** counts unread remarks. Opening the log clears the badge. Remarks are grouped by hand, with the newest hand at the top. The log docks beside the table when space permits. At smaller sizes, it opens as a separate page with **Back to table** and Esc. Remarks are paced and based on public moves and showdown results. The latest remarks survive closing and reopening the same game's screen while the world is loaded.

## Color Relay

Craft a **Color Relay Table** with planks, green wool and a stick. Place planks on either side of the wool in the top row, the stick in the middle slot, and three planks across the bottom. You can also find it under Creative's Functional Blocks or use `/give @s minigames:color_relay_table`.

Place and right-click the table, choose one to three bots, and select **Deal cards**. Each player starts with seven cards. New rounds use a 108-card deck, with one 0, two each of 1–9, two Skips, two Reverses, and two +2s per color, plus four Wilds and four Wild +4s. Saved 96-card rounds keep their original decks until you deal again. Click a card to select it, then click **Play**. Playable cards have a light border. The table uses shadow-free text. Use the arrow buttons or scroll over the hand. Scroll up to move left and down to move right.

Use **Auto-sort** to group the displayed hand by red, yellow, green, and blue, with ascending numbers before Skip, Reverse, and +2 within each color. Color-choice and +4 cards sit at the far right. Turning sorting off restores normal hand order. The setting survives closing and reopening within the same Minecraft client session.

On your turn, use **←** and **→** to move the blue keyboard cursor through your hand. The hand scrolls as you move. Press **S** to select or deselect the card under the cursor. Use **Tab** or **Shift+Tab** to focus buttons and **Enter** to activate them, including **Play**, **Draw**, **Pass**, and Wild color choices. Press **L** while your **LAST CARD!** prompt is visible to declare.

Color Relay setup shows a compact row for every bot. Click **Bots** to cycle from one to three and click the round-mode button to switch between **Quick Game** and **Full Ranking**. Search the shared skin library by name or tag. Use **Import PNG…** to open the native file picker, or **Skin link…** to import from a public HTTPS link. Choose a library row to stage the skin. New bots can use Steve immediately.

Selecting or importing a skin previews it. Custom names are optional. The name field shows the automatic name based on the selected skin or Steve. **Apply profiles** saves the names and appearances to this table without starting a round. **Revert** restores the last applied profiles. **Deal cards** saves the draft and starts a round. The screen confirms when the server saves changes. Text fields accept the inventory key as text while focused, including when that key has been remapped.

Once cards are dealt, use **Sit** to take the owner's chair if it is clear. Closing the menu keeps you seated. Reopen the table while seated, or dismount using **Stand** or your configured dismount key (Left Shift by default). Nearby players see the configured bots in their chairs, with custom skins if they have the same files. Color Relay shares Poker's seated bot models and uses evenly spaced, inward-facing chairs around its square table. Poker's chairs and avatars are cosmetic.

**NEXT** highlights the scheduled successor. On your turn, selecting a legal Skip or Reverse batch previews its server-calculated successor. During LAST CARD, the label identifies who resumes play when the window ends.

**Quick Game** ends when the first player empties their hand. **Full Ranking** keeps playing so everyone can place. Players who go out watch the rest of the round and take no further turns or penalties. The last player still holding cards receives last place. Final standings show every player's name and skin.

LAST CARD declarations, catches, ties, and false catches show distinct banners and play short chimes. A penalty highlights the affected player and shows how many cards were drawn. The banner stays visible as play continues.

### Rules

- Match the **active color**, the top card's number, or the top card's action symbol. Playing blue 5 on red 5 makes blue active. The next player can match blue or 5.
- To play several cards of the same number in one turn, click the legal first card and then add matching numbers in the order you want to play them. The numbered badges show that order. Click a selected card again to remove it. **Play** submits the selection together, and the last card becomes the discard and sets the active color. After an ordinary draw, a playable drawn number can lead a batch of matching numbers. The drawn card must come first.
- **Skip** batches skip one active turn per card with three or more active players. With two active players, any Skip batch keeps the turn with its original player if they remain in play. The last Skip sets the active color. Before drawing, a legal Reverse can lead a batch of Reverses of any color. An odd batch acts like one Reverse. An even batch keeps direction and passes normally. The last Reverse sets the active color. **Reverse** flips the direction, and in a two-player round it also skips the other player. **Color choice** and **+4** let you select the active color. You can play a **+4** only when you hold no cards of the currently active color, including during a +4 stack.
- **Draw** takes one card. You can play that card if it is legal or select **Pass**. The header shows both pile counts, including the top discard. When a draw needs more cards, the table shuffles the discards below the top.
- The human starts clockwise with a numbered opening discard. Its printed color becomes active. If an action card or Wild is revealed during setup, the table returns it to the draw pile and reshuffles that pile. Everyone keeps the same starting hand.
- The first player to empty their hand wins. In Quick Game, a final draw card makes the next player take the whole stack before the round ends. In Full Ranking, the next active player can still stack or draw unless they are the only player left. In that case they take the remaining stack and place last.

### Draw stacking and LAST CARD

- **Draw stacking.** Play a +2 onto +2 or an eligible +4 onto +4 to pass the combined penalty to the next player. During a stack, the table shows the type, total, and who must respond. **Take stack** draws the accumulated penalty (or as many cards as remain) and ends your turn.
- **LAST CARD.** A play that leaves exactly one card opens a three-second catch window. If it's your last card, click **LAST CARD!** in its randomized position. **CATCH!** is always available while you're in the round. Use it when you notice an opponent with one card who hasn't called. A valid catch makes the opponent draw two cards. A false call makes you draw two. If nobody notices in time, play resumes without a penalty.
- **Close calls.** The server treats catches within four ticks (about 200 ms at 20 TPS) on either side of a declaration as simultaneous. Neither player draws. A catch made just before the deadline still gets its full arbitration time. Bots vary in how quickly they notice and may miss or falsely call. Getting caught makes a bot more likely to remember and react sooner for the rest of the round.

Close the screen to pause the round, then right-click the same table to resume. The round belongs to the player who started it and saves with the world. After a round, use **Deal again** to keep the same bots or **Setup** to change the lineup. During play, **Setup** asks for confirmation before ending the round. Breaking the table clears its saved game. Use the same mod build on the server and client for multiplayer Color Relay.

## Music

If you downloaded the music release ZIP, extract the Minigames JAR into your Fabric instance’s `mods` folder. The ZIP also includes the decoder source and notices.

Craft a **Music Manager** with a note block surrounded by eight planks, or use `/give @s minigames:music_manager` in Creative. Place it and right-click to open your library.

- Choose **Import MP3** and select a local file. Select a song to preview it or edit its title, artist and tags. On compact screens, use **Details**, then **Save details**.
- In **Playlists**, create a list. Open the list and choose **Add songs…** to pick from your library, or select a song and choose **Add to list**. Use the playlist controls to move or remove entries. Deleting a playlist keeps the songs in **All Songs**. Deleting a song removes its managed copy and entries from every playlist. Your original MP3 stays on disk.
- To play only part of a song, open one of your playlists, select the song and choose **Trim…** in its details. Enter a start and end such as `1:05` or `1:05.250`, try **Preview trim**, then **Save trim**. **Full song** removes it. A trim lasts at least one second and belongs to that playlist, so the same song can play differently in another list and always plays in full from **All Songs**. The MP3 is never changed. Once you save a trim, older versions of the mod cannot open the library until every trim is removed.
- Open **Music** at any game table. Click a song to play it, or press the play symbol to start the list. The button at the top chooses a playlist. Hover over a symbol to see what it does. In the song list, **+** adds a song to the queue and the symbol beside it plays the song next. **Up next** shows the queue, which plays before the list continues and lasts until you leave the table. With the list focused, use the arrow keys, **Enter** to play, **N** to play next, **Q** to queue, and **Delete** in Up next to remove. The close symbol or Esc returns to the table and playback continues while that table menu is open. Closing or switching tables stops playback. Color Relay brings the game back into view when a LAST CARD reaction arrives.

Imported tracks and previews hold Minecraft’s background music while they load or play. Pausing returns Minecraft to its normal music schedule. Imported audio uses Minecraft’s **Master Volume** and **Music** sliders as well as the mod’s volume and mute controls. If a track is silent, check all three volume settings and the mod’s mute button. If a track shows **Missing**, reimport the original MP3 to restore its managed copy.

Your library lives in `minigames-music` in your Minecraft instance, alongside `minigames-music.properties` for playback preferences. It is shared across worlds and servers in that instance and survives breaking the Music Manager block. Each player hears their own library.

## Breaking game tables

Poker and Color Relay tables resist ordinary gameplay explosions. Only the saved game's owner or a server operator can mine a table that holds a saved game. For Poker, this applies to either half.

In Creative mode, an authorized attempt to break the Game Table, either half of the Poker Table, or the Color Relay Table opens a confirmation dialog. Choose **Keep table** or press Esc to cancel. Choose **Break table** to remove the block and clear any saved game at that table. In Survival, the Poker Table still asks for confirmation in chat.

## License

Minigames is released under [CC0 1.0 Universal](LICENSE). The bundled JLayer decoder has its own license and corresponding source. [JLayer notices and replacement instructions](licenses/JLayer.md)
