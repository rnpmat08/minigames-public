package io.github.rnpmat08.minigames.menu;

import io.github.rnpmat08.minigames.block.ModBlocks;
import io.github.rnpmat08.minigames.block.PokerTableBlock;
import io.github.rnpmat08.minigames.game.poker.PokerSession;
import io.github.rnpmat08.minigames.game.relay.ColorRelay;
import java.util.Random;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.phys.Vec3;

/**
 * Real explosions next to saved Poker and Color Relay tables. The default structure is enclosed by barriers,
 * and the extra padding keeps the blasts away from neighbouring tests.
 */
public final class TableBlastGameTest {
    private static final BlockPos BLAST = new BlockPos(4, 2, 4);
    // The far half sits beside the blast; the anchor holds the Poker session.
    private static final BlockPos POKER_ANCHOR = BLAST.west(2);
    private static final BlockPos POKER_FAR = BLAST.west();
    private static final BlockPos RELAY = BLAST.north(2);
    // Controls at the same distance as the Relay table show that the blast damaged ordinary blocks.
    private static final BlockPos GAME_TABLE_CONTROL = BLAST.east(2);
    private static final BlockPos PLANKS_CONTROL = BLAST.south(2);

    @GameTest(maxTicks = 40, padding = 8)
    public void savedTablesSurviveTntAndWitherStrengthExplosions(GameTestHelper test) {
        var level = test.getLevel();
        var poker = ModBlocks.POKER_TABLE.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.EAST);
        test.setBlock(POKER_ANCHOR, poker.setValue(PokerTableBlock.FAR_HALF, false));
        test.setBlock(POKER_FAR, poker.setValue(PokerTableBlock.FAR_HALF, true));
        test.setBlock(RELAY, ModBlocks.RELAY_TABLE);
        test.setBlock(GAME_TABLE_CONTROL, ModBlocks.GAME_TABLE);
        test.setBlock(PLANKS_CONTROL, Blocks.OAK_PLANKS);

        var pokerAnchor = test.absolutePos(POKER_ANCHOR);
        var relayPos = test.absolutePos(RELAY);
        var pokerSessions = PokerTableSessions.get(level);
        var relaySessions = RelayTableSessions.get(level);
        var pokerGame = new PokerSession(1, 1_000, new Random(41), new Random(42));
        pokerGame.startHand();
        var pokerSession = new PokerTableSessions.Session(pokerAnchor, UUID.randomUUID(), pokerGame);
        var relaySession = new RelayTableSessions.Session(relayPos, UUID.randomUUID(),
                ColorRelay.start(1, new Random(43), ColorRelay.Timing.DEFAULT, ColorRelay.Mode.QUICK));
        pokerSessions.put(pokerSession);
        relaySessions.put(relaySession);
        test.assertTrue(ModBlocks.POKER_TABLE.isComplete(level, pokerAnchor), "Poker table fixture is incomplete");

        // Ordinary TNT, primed to explode on its first tick.
        var tnt = test.spawn(EntityType.TNT, Vec3.atCenterOf(BLAST));
        tnt.setFuse(1);

        test.runAfterDelay(5, () -> {
            test.assertTrue(tnt.isRemoved(), "Primed TNT did not explode");
            test.assertBlockNotPresent(ModBlocks.GAME_TABLE, GAME_TABLE_CONTROL);
            test.assertBlockNotPresent(Blocks.OAK_PLANKS, PLANKS_CONTROL);
            assertSaved(test, pokerSessions, pokerSession, relaySessions, relaySession, "TNT");

            // A Wither's spawn explosion is the strongest ordinary mob blast (power 7, mob griefing).
            var center = Vec3.atCenterOf(test.absolutePos(BLAST));
            level.explode(null, center.x, center.y, center.z, 7.0F, Level.ExplosionInteraction.MOB);
            assertSaved(test, pokerSessions, pokerSession, relaySessions, relaySession, "a power 7 explosion");
            test.succeed();
        });
    }

    private static void assertSaved(GameTestHelper test, PokerTableSessions pokerSessions,
                                    PokerTableSessions.Session pokerSession, RelayTableSessions relaySessions,
                                    RelayTableSessions.Session relaySession, String cause) {
        test.assertTrue(ModBlocks.POKER_TABLE.isComplete(test.getLevel(), test.absolutePos(POKER_ANCHOR)),
                "Poker table halves were separated by " + cause);
        test.assertTrue(test.getLevel().getBlockState(relaySession.pos()).is(ModBlocks.RELAY_TABLE),
                "Color Relay table was removed by " + cause);
        test.assertTrue(pokerSessions.get(pokerSession.anchor()) == pokerSession,
                "Saved Poker session was cleared by " + cause);
        test.assertTrue(relaySessions.at(relaySession.pos()) == relaySession,
                "Saved Color Relay round was cleared by " + cause);
    }
}
