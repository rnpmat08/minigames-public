package io.github.rnpmat08.minigames.menu;

import io.github.rnpmat08.minigames.block.ModBlocks;
import io.github.rnpmat08.minigames.block.PokerTableBlock;
import io.github.rnpmat08.minigames.gametest.PokerBreakTestPlayer;
import io.github.rnpmat08.minigames.game.poker.Holdem;
import io.github.rnpmat08.minigames.game.poker.PokerSession;
import io.github.rnpmat08.minigames.game.poker.PokerIdentity;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.server.players.NameAndId;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.SavedDataStorage;
import net.minecraft.world.phys.Vec3;

public final class PokerSaveGameTest {
    @GameTest
    public void savesAnActiveHandAndClearsRemovedSessions(GameTestHelper test) throws IOException {
        Path directory = Files.createTempDirectory(Files.createDirectories(Path.of("poker-save-tests")), "round-trip-");
        verifyRoundTrip(directory, test.getLevel().registryAccess());
        test.succeed();
    }

    @GameTest
    public void checksCurrentSavedTableOwnerOnBothHalves(GameTestHelper test) {
        var level = test.getLevel();
        var anchor = test.absolutePos(new BlockPos(1, 2, 1));
        var far = anchor.east();
        var state = ModBlocks.POKER_TABLE.defaultBlockState().setValue(PokerTableBlock.FACING, Direction.EAST);
        level.setBlockAndUpdate(anchor, state);
        level.setBlockAndUpdate(far, state.setValue(PokerTableBlock.FAR_HALF, true));

        var player = PokerBreakTestPlayer.join(level);
        var players = level.getServer().getPlayerList();
        var identity = new NameAndId(player.getGameProfile());
        try {
            player.snapTo(Vec3.atBottomCenterOf(anchor.south()), 180, 0);
            var sessions = PokerTableSessions.get(level);
            var poker = new PokerSession(1, 1_000, new Random(55), new Random(62));
            poker.startHand();
            var session = new PokerTableSessions.Session(anchor, player.getUUID(), poker);
            var foreign = new PokerTableSessions.Session(anchor, UUID.randomUUID(), poker);
            sessions.put(foreign);
            for (var mode : List.of(GameType.SURVIVAL, GameType.CREATIVE)) {
                player.setGameMode(mode);
                test.assertFalse(player.gameMode.destroyBlock(anchor), "Non-owner could mine the anchor in " + mode);
                test.assertFalse(player.gameMode.destroyBlock(far), "Non-owner could mine the far half in " + mode);
            }
            test.assertTrue(ModBlocks.POKER_TABLE.isComplete(level, anchor) && sessions.get(anchor) == foreign,
                    "Denied mining changed the table or its save");

            player.setGameMode(GameType.SURVIVAL);
            sessions.put(session);
            test.assertFalse(player.gameMode.destroyBlock(anchor), "Owner mining should ask for confirmation");
            String request = player.takeConfirmation();
            test.assertTrue(request != null, "Owner chat did not contain a confirmation");
            sessions.put(foreign);
            var commands = level.getServer().getCommands();
            var source = player.createCommandSourceStack();
            commands.performPrefixedCommand(source, "minigames-table confirm " + request);
            test.assertTrue(ModBlocks.POKER_TABLE.isComplete(level, anchor) && sessions.get(anchor) == foreign,
                    "A confirmation issued to a former owner removed the saved table");

            players.op(identity);
            test.assertFalse(player.gameMode.destroyBlock(anchor), "Operator mining should still ask for confirmation");
            String operatorRequest = player.takeConfirmation();
            test.assertTrue(operatorRequest != null, "Operator chat did not contain a confirmation");
            commands.performPrefixedCommand(source, "minigames-table confirm " + operatorRequest);
            test.assertTrue(level.isEmptyBlock(anchor) && level.isEmptyBlock(far) && sessions.get(anchor) == null,
                    "Authorized operator removal did not clear both halves and the save");
            test.succeed();
        } finally {
            if (players.getOps().get(identity) != null) players.deop(identity);
            players.remove(player);
        }
    }

    static void verifyRoundTrip(Path directory, HolderLookup.Provider registries) {
        var anchor = new BlockPos(3, 64, -12);
        var owner = UUID.fromString("d88e37cc-e891-488b-a259-c6ed4279c70a");
        var poker = new PokerSession(1, 1_000_000, new Random(55), new Random(62));
        var identities = List.of(new PokerIdentity("River Quinn", "a".repeat(64), true));
        poker.startHand();
        var snapshot = poker.game().snapshot();

        try (var storage = openStorage(directory, registries)) {
            var data = storage.computeIfAbsent(PokerTableSessions.TYPE);
            data.put(new PokerTableSessions.Session(anchor, owner, poker, identities));
            var priorFormat = (CompoundTag) PokerTableSessions.CODEC.encodeStart(NbtOps.INSTANCE, data).getOrThrow();
            priorFormat.getListOrEmpty("tables").getCompoundOrEmpty(0).remove("identities");
            var migrated = PokerTableSessions.CODEC.parse(NbtOps.INSTANCE, priorFormat).getOrThrow().get(anchor);
            if (!migrated.identities().equals(PokerIdentity.seats(1, List.of()))
                    || !migrated.poker().game().snapshot().equals(snapshot)) {
                throw new AssertionError("Pre-identity session did not load with the default profile and original hand");
            }
            storage.saveAndJoin();
        }
        try (var storage = openStorage(directory, registries)) {
            var data = storage.get(PokerTableSessions.TYPE);
            var session = data.get(anchor);
            if (!session.owner().equals(owner) || !session.identities().equals(identities)
                    || !session.poker().game().snapshot().equals(snapshot)) {
                throw new AssertionError("Owner, identity or active hand changed after reloading");
            }
            session.poker().act(Holdem.Action.FOLD, 0);
            session.poker().startHand();
            var continued = session.poker().game();
            if (continued.handNumber() != 2 || continued.dealer() != 1) {
                throw new AssertionError("Could not continue the saved game");
            }
            data.remove(anchor);
            storage.saveAndJoin();
        }
        try (var storage = openStorage(directory, registries)) {
            if (storage.get(PokerTableSessions.TYPE).get(anchor) != null) {
                throw new AssertionError("Removed table reappeared after reloading");
            }
        }
    }

    private static SavedDataStorage openStorage(Path directory, HolderLookup.Provider registries) {
        return new SavedDataStorage(directory, DataFixers.getDataFixer(), registries);
    }
}
