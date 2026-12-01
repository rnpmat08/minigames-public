package io.github.rnpmat08.minigames.menu;

import io.github.rnpmat08.minigames.Minigames;
import io.github.rnpmat08.minigames.block.ModBlocks;
import io.github.rnpmat08.minigames.game.relay.ColorRelay;
import io.netty.buffer.Unpooled;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.TagParser;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.SavedDataStorage;
import net.minecraft.world.phys.Vec3;

import static io.github.rnpmat08.minigames.menu.RelayNetwork.Action.*;

public final class RelayGameTest {
    private static final BlockPos TABLE = new BlockPos(1, 2, 1);

    @GameTest
    public void tableSetupOwnershipNetworkAndRemoval(GameTestHelper test) {
        var player = player(test);
        try {
            test.placeAt(player, new ItemStack(ModBlocks.RELAY_TABLE.asItem()), TABLE.below(), Direction.UP);
            test.assertBlockPresent(ModBlocks.RELAY_TABLE, TABLE);
            var recipe = ResourceKey.<Recipe<?>>create(Registries.RECIPE, Minigames.id("color_relay_table"));
            test.assertTrue(test.getLevel().getServer().getRecipeManager().byKey(recipe).isPresent(), "Table recipe missing");
            var menu = open(test, player);
            var setup = menu.frame(player);
            test.assertTrue(!setup.occupied() && setup.game() == null, "New table has an empty setup");
            test.assertFalse(menu.accept(player, command(setup, BOTS, 4, null)), "Out-of-range count accepted");
            test.assertFalse(menu.accept(player, command(setup, DECLARE, 0, UUID.randomUUID())), "Prefire accepted");
            test.assertTrue(menu.accept(player, command(setup, BOTS, 3, null)), "Could not choose three bots");
            test.assertFalse(menu.accept(player, command(setup, START, 0, null)), "Stale setup revision accepted");
            var start = command(menu.frame(player), START, 0, null);
            test.assertTrue(start.equals(roundTrip(RelayNetwork.Command.CODEC, start)), "Command codec round-trip");
            test.assertTrue(menu.accept(player, start), "Start rejected");
            var state = menu.frame(player);
            test.assertTrue(state.equals(roundTrip(RelayNetwork.State.CODEC, state)), "View codec round-trip");
            test.assertTrue(state.game().counts().equals(List.of(7, 7, 7, 7))
                    && state.game().hand().size() == 7, "The client receives a seven-card hand and public counts");
            test.assertFalse(menu.accept(player, start), "Duplicate start accepted");
            test.assertFalse(menu.accept(player, command(state, PLAY, Integer.MAX_VALUE, null)), "Bad card index accepted");
            test.assertFalse(menu.accept(player, command(state, COLOR, -1, null)), "Bad color accepted");
            test.assertFalse(menu.accept(player, command(state, SETUP, 0, UUID.randomUUID())), "Extra event accepted");

            var anchor = test.absolutePos(TABLE);
            var sessions = RelayTableSessions.get(test.getLevel());
            var original = sessions.at(anchor);
            var foreign = new RelayTableSessions.Session(anchor, UUID.randomUUID(), original.game());
            sessions.put(foreign);
            var occupied = menu.frame(player);
            test.assertTrue(occupied.occupied() && occupied.game() == null, "Another owner's cards leaked");
            test.assertFalse(menu.accept(player, command(occupied, SETUP, 0, null)), "Non-owner removed a session");
            test.assertFalse(player.gameMode.destroyBlock(anchor), "Non-owner Creative mining removed the saved table");
            player.setGameMode(GameType.SURVIVAL);
            test.assertFalse(player.gameMode.destroyBlock(anchor), "Non-owner Survival mining removed the saved table");
            test.assertBlockPresent(ModBlocks.RELAY_TABLE, TABLE);
            test.assertTrue(sessions.at(anchor) == foreign, "Denied mining changed the saved round");
            player.setGameMode(GameType.CREATIVE);
            sessions.put(original);

            test.assertFalse(player.gameMode.destroyBlock(anchor), "Creative mining bypassed Color Relay confirmation");
            test.assertFalse(player.gameMode.destroyBlock(anchor), "Repeated creative mining bypassed confirmation");
            test.assertTrue(sessions.at(anchor) == original, "Creative click cleared Color Relay's saved session");
            player.setGameMode(GameType.SURVIVAL);
            test.assertTrue(player.gameMode.destroyBlock(anchor), "Color Relay table did not break");
            test.assertBlockNotPresent(ModBlocks.RELAY_TABLE, TABLE);
            test.assertItemEntityCountIs(ModBlocks.RELAY_TABLE.asItem(), TABLE, 2, 1);
            test.assertTrue(sessions.at(anchor) == null && !(player.containerMenu instanceof RelayMenu)
                    && !menu.accept(player, command(state, SETUP, 0, null)), "Removed table left a live session or menu");
            test.succeed();
        } finally {
            test.getLevel().getServer().getPlayerList().remove(player);
        }
    }

    @GameTest
    public void closesResumesAndRejectsReplayDuringAReaction(GameTestHelper test) {
        var player = player(test);
        BlockPos pos = test.absolutePos(TABLE);
        test.setBlock(TABLE, ModBlocks.RELAY_TABLE);
        RelayFixtures.installRelay(test.getLevel(), pos, player.getUUID());
        var sessions = RelayTableSessions.get(test.getLevel());
        var game = sessions.at(pos).game();
        var menu = open(test, player);
        test.assertTrue(menu.accept(player, command(menu.frame(player), PLAY, 0, null)), "Fixture number play failed");
        for (int tick = 0; tick < RelayFixtures.TIMING.botMoveTicks(); tick++) menu.tick(player);
        test.assertTrue(menu.accept(player, command(menu.frame(player), PLAY, 0, null)), "Fixture +2 play failed");
        var frame = menu.frame(player);
        var prompt = frame.game().prompt();
        test.assertTrue(prompt != null, "Fixture did not start a reaction");
        test.assertTrue(frame.equals(roundTrip(RelayNetwork.State.CODEC, frame)), "Reaction codec round-trip");
        var declare = command(frame, DECLARE, 0, prompt.id());
        test.assertTrue(declare.equals(roundTrip(RelayNetwork.Command.CODEC, declare)), "Reaction command codec round-trip");
        test.assertFalse(menu.accept(player, command(frame, CATCH, 1, prompt.id())), "Wrong reaction role accepted");
        test.assertFalse(menu.accept(player, command(frame, DRAW, 0, null)), "Game action accepted during reaction");
        player.closeContainer();
        test.assertFalse(menu.accept(player, declare), "Closed menu accepted a reaction");

        test.runAfterDelay(10, () -> {
            try {
                test.assertTrue(game.view().prompt().equals(prompt), "Closing the screen did not pause the event");
                var reopened = open(test, player);
                var fresh = reopened.frame(player);
                var stale = new RelayNetwork.Command(fresh.menu(), frame.binding(), fresh.revision(), DECLARE, 0, prompt.id());
                test.assertFalse(reopened.accept(player, stale), "Old binding accepted on a current menu ID");
                test.assertFalse(reopened.accept(player, command(fresh, DECLARE, 0, UUID.randomUUID())),
                        "Unknown reaction event accepted");
                for (int tick = 0; tick < RelayFixtures.TIMING.reactionTicks() - 1; tick++) reopened.tick(player);
                test.assertTrue(game.react(1, prompt.id(), ColorRelay.ReactionAction.CATCH), "Last-tick catch was rejected");
                reopened.tick(player);
                test.assertTrue(reopened.accept(player, command(fresh, DECLARE, 0, prompt.id())),
                        "Valid declaration from before the cutoff was rejected in transit");
                test.assertFalse(reopened.accept(player, command(reopened.frame(player), DECLARE, 0, prompt.id())),
                        "Duplicate event accepted with a current revision");
                test.assertTrue(game.view().hand().size() == 1 && game.view().penalty() == 2, "Declare changed hand or stack");
                for (int tick = 0; tick < RelayFixtures.TIMING.botMoveTicks(); tick++) reopened.tick(player);
                var eligible = reopened.frame(player);
                test.assertTrue(game.catchCanArbitrate(0), "Bot did not open a catch opportunity");
                for (int tick = 0; tick < RelayFixtures.TIMING.reactionTicks(); tick++) reopened.tick(player);
                var closed = reopened.frame(player);
                test.assertTrue(closed.revision() == eligible.revision() && closed.catchRevision() > eligible.catchRevision(),
                        "Catch cutoff should advance only the catch revision");
                test.assertFalse(reopened.accept(player, command(eligible, CATCH, 1, eligible.game().catchContext())),
                        "Queued eligible catch was treated as false after the cutoff");
                var beforeDisconnect = game.snapshot();
                test.getLevel().getServer().getPlayerList().remove(player);
                test.runAfterDelay(10, () -> {
                    test.assertTrue(sessions.at(pos).game().snapshot().equals(beforeDisconnect), "Disconnected game advanced");
                    test.succeed();
                });
            } catch (RuntimeException | AssertionError failure) {
                if (!player.isRemoved()) test.getLevel().getServer().getPlayerList().remove(player);
                throw failure;
            }
        });
    }

    @GameTest
    public void validatesOrderedBatchPackets(GameTestHelper test) {
        var player = player(test);
        var pos = test.absolutePos(TABLE);
        test.setBlock(TABLE, ModBlocks.RELAY_TABLE);
        RelayFixtures.installBatch(test.getLevel(), pos, player.getUUID());
        try {
            var menu = open(test, player);
            var before = menu.frame(player);
            for (var indexes : List.of(List.of(2, 2), List.of(0, 2), List.of(2, 1), List.of(2, 500))) {
                var invalid = new RelayNetwork.Command(before.menu(), before.binding(), before.revision(), BATCH, 0, null, indexes);
                test.assertFalse(menu.accept(player, roundTrip(RelayNetwork.Command.CODEC, invalid)), "Invalid batch accepted");
                test.assertTrue(before.equals(menu.frame(player)), "Invalid batch changed the menu");
            }
            var valid = new RelayNetwork.Command(before.menu(), before.binding(), before.revision(), BATCH, 0, null, List.of(2, 3, 0));
            test.assertTrue(menu.accept(player, roundTrip(RelayNetwork.Command.CODEC, valid)), "Ordered batch rejected");
            var after = menu.frame(player).game();
            test.assertTrue(after.stockCount() == before.game().stockCount() && after.discardCount() == 4
                    && menu.frame(player).equals(roundTrip(RelayNetwork.State.CODEC, menu.frame(player))),
                    "Public pile counts or state packet round trip are wrong");
            test.assertTrue(after.hand().size() == 1 && after.prompt() != null && after.actor() == 1
                    && after.top().equals(before.game().hand().getFirst()), "Batch order, turn or reaction is wrong");
            test.assertFalse(menu.accept(player, valid), "Batch replay accepted");
            test.succeed();
        } finally {
            test.getLevel().getServer().getPlayerList().remove(player);
        }
    }

    @GameTest
    public void profileSetupAndOccupiedChairLifecycle(GameTestHelper test) {
        var player = player(test);
        var blocker = player(test);
        var pos = test.absolutePos(TABLE);
        test.setBlock(TABLE, ModBlocks.RELAY_TABLE);
        try {
            var menu = open(test, player);
            test.assertTrue(menu.accept(player, command(menu.frame(player), BOTS, 3, null)), "Choose three opponents");
            var frame = menu.frame(player);
            var profiles = List.of(new io.github.rnpmat08.minigames.game.poker.PokerIdentity("Maple", "a".repeat(64), true),
                    new io.github.rnpmat08.minigames.game.poker.PokerIdentity("Maple", "b".repeat(64), false),
                    new io.github.rnpmat08.minigames.game.poker.PokerIdentity("Ember", "", true));
            var start = new RelayNetwork.Command(frame.menu(), frame.binding(), frame.revision(), START, 0, null,
                    List.of(), profiles);
            test.assertTrue(menu.accept(player, roundTrip(RelayNetwork.Command.CODEC, start)), "Custom setup rejected");
            var saved = menu.frame(player);
            test.assertTrue(saved.profiles().getFirst().equals(profiles.getFirst())
                    && saved.profiles().get(1).name().equals("Bot 2") && !saved.profiles().getLast().slim(),
                    "Profile limits and duplicate name fallback");
            blocker.snapTo(Vec3.atBottomCenterOf(pos).add(0, 0.59, 1.57));
            test.assertFalse(menu.accept(player, command(saved, SEAT, 0, null)), "Occupied chair accepted");
            blocker.snapTo(Vec3.atBottomCenterOf(pos.east(2)));
            test.assertTrue(menu.accept(player, command(saved, SEAT, 0, null)), "Empty chair did not seat its owner");
            var carrier = player.getVehicle();
            test.assertTrue(carrier instanceof RelayChair && !carrier.shouldBeSaved() && menu.frame(player).seated(),
                    "Seat was not a temporary riding entity");
            player.closeContainer();
            test.assertTrue(player.getVehicle() == carrier && !carrier.isRemoved(), "Closing dismounted the player");
            var reopened = open(test, player);
            test.assertTrue(reopened.frame(player).seated() && reopened.frame(player).profiles().equals(saved.profiles()),
                    "Reopening lost the seat or configuration");
            player.stopRiding();
            carrier.tick();
            test.assertTrue(carrier.isRemoved() && !reopened.frame(player).seated(), "Dismount left a stale seat");
            test.assertTrue(reopened.accept(player, command(reopened.frame(player), SETUP, 0, null))
                    && reopened.accept(player, command(reopened.frame(player), BOTS, 1, null))
                    && reopened.accept(player, command(reopened.frame(player), START, 0, null)),
                    "Could not deal a smaller lineup");
            test.assertTrue(reopened.accept(player, command(reopened.frame(player), SETUP, 0, null))
                    && reopened.accept(player, command(reopened.frame(player), BOTS, 3, null))
                    && reopened.frame(player).profiles().equals(saved.profiles()),
                    "Dealing fewer bots discarded saved assignments");
            test.assertTrue(reopened.accept(player, command(reopened.frame(player), START, 0, null)),
                    "Could not restore full lineup");
            test.assertTrue(reopened.accept(player, command(reopened.frame(player), SEAT, 0, null)), "Could not reseat");
            var deadRiderSeat = player.getVehicle();
            player.closeContainer();
            player.setHealth(0);
            deadRiderSeat.tick();
            test.assertTrue(!player.isPassenger() && deadRiderSeat.isRemoved(),
                    "Carrier retained a dead rider after closing the menu");
            player.setHealth(player.getMaxHealth());
            var afterDeath = open(test, player);
            test.assertTrue(afterDeath.accept(player, command(afterDeath.frame(player), SEAT, 0, null)),
                    "Dead rider cleanup blocked the next sit");
            var second = player.getVehicle();
            player.closeContainer();
            test.setBlock(TABLE, net.minecraft.world.level.block.Blocks.AIR);
            test.assertTrue(!player.isPassenger() && second.isRemoved(), "Table removal did not clear the seat");
            test.succeed();
        } finally {
            test.getLevel().getServer().getPlayerList().remove(blocker);
            test.getLevel().getServer().getPlayerList().remove(player);
        }
    }

    @GameTest
    public void rankingAndAppliedSetupSurviveDiskReload(GameTestHelper test) throws IOException {
        var pos = test.absolutePos(TABLE);
        var owner = UUID.randomUUID();
        var rankings = RelayFixtures.rankingRound();
        test.assertTrue(rankings.play(0, 0), "Human can go out first");
        var preset = new RelayTableSessions.Setup(pos, owner, 2, ColorRelay.Mode.RANKING, List.of(
                new io.github.rnpmat08.minigames.game.poker.PokerIdentity("Eve", "a".repeat(64), true)));
        var directory = Files.createTempDirectory(Files.createDirectories(Path.of("relay-save-tests")), "ranking-");
        try (var store = storage(directory, test.getLevel().registryAccess())) {
            var data = store.computeIfAbsent(RelayTableSessions.TYPE);
            data.put(new RelayTableSessions.Session(pos, owner, rankings));
            data.putSetup(preset);
            store.saveAndJoin();
        }
        try (var store = storage(directory, test.getLevel().registryAccess())) {
            var data = store.get(RelayTableSessions.TYPE);
            var loaded = data.at(pos).game();
            test.assertTrue(data.setup(pos, owner).equals(preset) && loaded.snapshot().equals(rankings.snapshot()),
                    "Mode, partial standings or setup failed to reload");
            test.assertTrue(!loaded.draw(0) && loaded.play(1, 0)
                    && loaded.view().round().standings().equals(List.of(0, 1, 2)), "Reloaded spectator round cannot finish");
            data.removeTable(pos);
            test.assertTrue(data.setup(pos, owner) == null, "Breaking table left setup");
        }
        test.succeed();
    }

    @GameTest
    public void rejectsReplayedAndStaleCatchPackets(GameTestHelper test) {
        var player = player(test);
        var pos = test.absolutePos(TABLE);
        test.setBlock(TABLE, ModBlocks.RELAY_TABLE);
        RelayFixtures.installRelay(test.getLevel(), pos, player.getUUID());
        try {
            var menu = open(test, player);
            var before = menu.frame(player);
            var first = command(before, CATCH, 1, before.game().catchContext());
            test.assertTrue(menu.accept(player, roundTrip(RelayNetwork.Command.CODEC, first)), "Current false call was not accepted");
            var after = menu.frame(player);
            test.assertTrue(after.game().hand().size() == before.game().hand().size() + 2
                    && after.game().round().notice().outcome() == ColorRelay.CallOutcome.FALSE_CATCH, "False penalty missing");
            test.assertFalse(menu.accept(player, first), "Identical catch packet charged twice");
            test.assertFalse(menu.accept(player, command(before, CATCH, 2, before.game().catchContext())),
                    "Technical replay from an old revision was treated as a false call");
            test.assertFalse(menu.accept(player, command(after, CATCH, 3, UUID.randomUUID())), "Obsolete event ID accepted");
            test.assertTrue(menu.accept(player, command(after, CATCH, 4, after.game().catchContext()))
                    && menu.frame(player).game().hand().size() == after.game().hand().size() + 2,
                    "A distinct intentional false call escaped its penalty");
            test.succeed();
        } finally {
            test.getLevel().getServer().getPlayerList().remove(player);
        }
    }

    @GameTest
    public void savesAndReloadsAReactionAndTableDeletion(GameTestHelper test) throws IOException {
        Path directory = Files.createTempDirectory(Files.createDirectories(Path.of("relay-save-tests")), "round-trip-");
        var owner = UUID.randomUUID();
        var pos = new BlockPos(12, 64, -3);
        var game = RelayFixtures.playableRound();
        game.play(0, 0);
        for (int tick = 0; tick < RelayFixtures.TIMING.botMoveTicks(); tick++) game.tick();
        game.play(0, 0);
        game.tick();
        test.assertTrue(game.react(1, game.view().catchContext(), ColorRelay.ReactionAction.CATCH),
                "Fixture did not stage a pending catch");
        var snapshot = game.snapshot();
        test.assertTrue(snapshot.reaction() != null, "Test fixture did not create a reaction");
        try (var storage = storage(directory, test.getLevel().registryAccess())) {
            var data = storage.computeIfAbsent(RelayTableSessions.TYPE);
            data.put(new RelayTableSessions.Session(pos, owner, game, List.of(
                    new io.github.rnpmat08.minigames.game.poker.PokerIdentity("Maple", "a".repeat(64), true))));
            storage.saveAndJoin();
        }
        try (var storage = storage(directory, test.getLevel().registryAccess())) {
            var data = storage.get(RelayTableSessions.TYPE);
            var restored = data.at(pos);
            test.assertTrue(restored.owner().equals(owner) && restored.game().snapshot().equals(snapshot),
                    "Snapshot did not survive disk reload");
            test.assertTrue(restored.profiles().getFirst().name().equals("Maple") && restored.profiles().getFirst().slim()
                    && restored.profiles().getFirst().skin().equals("a".repeat(64)), "Bot customization did not survive disk reload");
            test.assertTrue(restored.game().react(0, snapshot.reaction().prompt().id(), ColorRelay.ReactionAction.DECLARE),
                    "Could not resume saved reaction");
            test.assertTrue(restored.game().view().round().notice().outcome() == ColorRelay.CallOutcome.SIMULTANEOUS
                    && restored.game().view().hand().size() == 1, "Saved pending catch did not arbitrate");
            data.remove(pos);
            storage.saveAndJoin();
        }
        try (var storage = storage(directory, test.getLevel().registryAccess())) {
            test.assertTrue(storage.get(RelayTableSessions.TYPE).at(pos) == null, "Removed session reappeared after reload");
        }
        test.succeed();
    }

    @GameTest
    public void restoresLegacyReactionAndSettlesOnce(GameTestHelper test) throws Exception {
        Path directory = Files.createTempDirectory(Files.createDirectories(Path.of("relay-save-tests")), "legacy-reaction-");
        var pos = new BlockPos(12, 64, -3);
        var promptId = new UUID(0, 2);
        // Synthetic save in the format from 2173de3, before saved call state and the tolerance window.
        var data = TagParser.parseCompoundFully("""
                {tables:[{position:[I;12,64,-3],owner:[I;0,0,0,1],game:{
                    hands:[[1,2],[3]],
                    stock:[0,1,2,3,4,5,5,6,6,7,7,8,8,9,9,10,11,11,12,13,13,14,14,15,15,16,16,17,17,18,18,19,19,20,20,21,21,22,23,23,24,25,25,26,26,27,27,28,28,29,29,30,30,31,31,32,32,33,33,34,35,35,36,37,37,38,38,39,39,40,40,41,41,42,42,43,43,44,44,45,45,46,47,47,48,48,48,48,49,49,49,49],
                    discard:[4],
                    turn:{actor:0,direction:1,active:0,phase:3,selected:-1,from_draw:0b,
                          penalty:0L,winner:-1,dry_passes:0,bot_wait:20},
                    reaction:{prompt:{id:[I;0,0,0,2],declarer:1,position:7,remaining:5,duration:60},
                              bot_delays:[-1,-1],bot_positions:[7]},
                    message:"Legacy reaction fixture"
                }}]}
                """);
        var root = new CompoundTag();
        root.put("data", data);
        NbtUtils.addCurrentDataVersion(root);
        var file = RelayTableSessions.TYPE.id().withSuffix(".dat").resolveAgainst(directory);
        Files.createDirectories(file.getParent());
        NbtIo.writeCompressed(root, file);

        try (var storage = storage(directory, test.getLevel().registryAccess())) {
            var loaded = storage.get(RelayTableSessions.TYPE);
            test.assertTrue(loaded != null && loaded.at(pos) != null, "Legacy saved session did not load");
            var session = loaded.at(pos);
            var game = session.game();
            var before = game.snapshot();
            test.assertTrue(session.owner().equals(new UUID(0, 1)) && before.reaction().prompt().id().equals(promptId)
                    && before.reaction().prompt().remaining() == 5 && before.reaction().prompt().duration() == 60
                    && before.reaction().prompt().position() == 7 && game.view().counts().equals(List.of(2, 1)),
                    "Legacy ownership, hand counts or prompt state changed during restore");
            var deck = savedCardIds(before);
            test.assertValueEqual(deck.size(), 96, "Legacy deck size");
            test.assertTrue(game.react(0, promptId, ColorRelay.ReactionAction.CATCH), "Restored catch was rejected");
            for (int tick = 0; tick < 5; tick++) game.tick();
            var notice = game.view().round().notice();
            test.assertTrue(game.view().phase() == ColorRelay.Phase.PLAY && game.view().actor() == 0
                    && game.view().counts().equals(List.of(2, 3))
                    && notice != null && notice.outcome() == ColorRelay.CallOutcome.CAUGHT && notice.drawn() == 2,
                    "Legacy round did not resume after the catch settled");
            var settled = game.snapshot();
            test.assertTrue(!game.react(0, promptId, ColorRelay.ReactionAction.CATCH) && game.snapshot().equals(settled),
                    "A repeated catch changed the settled legacy round");
            test.assertTrue(savedCardIds(settled).equals(deck), "Legacy catch changed the deck multiset");
        }
        try (var storage = storage(directory, test.getLevel().registryAccess())) {
            var game = storage.get(RelayTableSessions.TYPE).at(pos).game();
            test.assertTrue(game.catchCanArbitrate(0), "Restored catch was already closed at five ticks");
            game.tick();
            // The old engine allowed a catch with any positive remaining time.
            test.assertTrue(game.snapshot().reaction().prompt().remaining() == 4 && !game.catchCanArbitrate(0),
                    "Current arbitration no longer reserves four ticks of the stored legacy prompt");
            for (int tick = 0; tick < 4; tick++) game.tick();
            test.assertTrue(game.view().phase() == ColorRelay.Phase.PLAY && game.view().round().notice() == null,
                    "An unclaimed legacy reaction did not expire peacefully");
        }
        test.succeed();
    }

    private static List<Integer> savedCardIds(ColorRelay.Snapshot snapshot) {
        return java.util.stream.Stream.concat(snapshot.hands().stream().flatMap(List::stream),
                java.util.stream.Stream.concat(snapshot.stock().stream(), snapshot.discard().stream()))
                .map(io.github.rnpmat08.minigames.game.relay.RelayCard::id).sorted().toList();
    }

    private static ServerPlayer player(GameTestHelper test) {
        var player = io.github.rnpmat08.minigames.gametest.TestPlayers.create(test);
        player.setGameMode(GameType.CREATIVE);
        player.snapTo(Vec3.atBottomCenterOf(test.absolutePos(TABLE.south(2))), 180, 0);
        return player;
    }

    private static RelayMenu open(GameTestHelper test, ServerPlayer player) {
        test.useBlock(TABLE, player);
        test.assertTrue(player.containerMenu instanceof RelayMenu, "Table did not open Color Relay");
        return (RelayMenu) player.containerMenu;
    }

    private static RelayNetwork.Command command(RelayNetwork.State frame, RelayNetwork.Action action, int argument, UUID event) {
        long revision = action == CATCH ? frame.catchRevision() : frame.revision();
        return new RelayNetwork.Command(frame.menu(), frame.binding(), revision, action, argument, event);
    }

    private static SavedDataStorage storage(Path directory, HolderLookup.Provider registries) {
        return new SavedDataStorage(directory, DataFixers.getDataFixer(), registries);
    }

    private static <T> T roundTrip(StreamCodec<FriendlyByteBuf, T> codec, T message) {
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            codec.encode(buffer, message);
            T read = codec.decode(buffer);
            if (buffer.isReadable()) throw new AssertionError("Unexpected unread data after codec round trip");
            return read;
        } finally {
            buffer.release();
        }
    }
}
