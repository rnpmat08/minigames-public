package io.github.rnpmat08.minigames.gametest;

import io.github.rnpmat08.minigames.Minigames;
import io.github.rnpmat08.minigames.block.ModBlocks;
import io.github.rnpmat08.minigames.menu.MusicManagerMenu;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/** The Music Manager block: placement, menu range and removal, drops, recipe, and no table side effects. */
public final class MusicManagerGameTest {
    private static final BlockPos ANCHOR = new BlockPos(3, 2, 3);

    @GameTest
    public void musicManagerPlacesOpensAndDrops(GameTestHelper test) {
        ServerPlayer player = createPlayer(test);
        try {
            test.placeAt(player, new ItemStack(ModBlocks.MUSIC_MANAGER.asItem()), ANCHOR.below(), Direction.UP);
            test.assertBlockPresent(ModBlocks.MUSIC_MANAGER, ANCHOR);

            test.useBlock(ANCHOR, player);
            test.assertTrue(player.containerMenu instanceof MusicManagerMenu, "Music Manager did not open its menu");
            var menu = (MusicManagerMenu) player.containerMenu;
            test.assertTrue(menu.stillValid(player), "A player beside the manager should keep its menu");
            test.assertTrue(menu.slots.isEmpty(), "The manager menu must not expose inventory slots");
            test.assertTrue(menu.quickMoveStack(player, 0).isEmpty(), "Quick move has nothing to move");
            test.assertFalse(menu.clickMenuButton(player, 0), "The manager menu accepts no server commands");

            Vec3 home = player.position();
            player.snapTo(home.add(0, 0, 12), player.getYRot(), player.getXRot());
            test.assertFalse(menu.stillValid(player), "Leaving reach must invalidate the manager menu");
            player.snapTo(home, player.getYRot(), player.getXRot());
            test.assertTrue(menu.stillValid(player), "Returning within reach keeps the same menu valid");

            // Creative players break it immediately; there is no saved game to confirm.
            test.assertTrue(player.gameMode.destroyBlock(test.absolutePos(ANCHOR)), "Creative could not break the manager");
            test.assertBlockNotPresent(ModBlocks.MUSIC_MANAGER, ANCHOR);
            test.assertFalse(menu.stillValid(player), "A removed manager must invalidate its menu");

            test.setBlock(ANCHOR, ModBlocks.MUSIC_MANAGER);
            player.setGameMode(GameType.SURVIVAL);
            test.assertTrue(player.gameMode.destroyBlock(test.absolutePos(ANCHOR)), "Survival could not break the manager");
            test.assertItemEntityCountIs(ModBlocks.MUSIC_MANAGER.asItem(), ANCHOR, 2, 1);
            test.succeed();
        } finally {
            test.getLevel().getServer().getPlayerList().remove(player);
        }
    }

    @GameTest
    public void musicManagerHasASurvivalRecipe(GameTestHelper test) {
        var planks = new ItemStack(Items.OAK_PLANKS);
        var grid = new ArrayList<ItemStack>(List.of(planks, planks, planks, planks, new ItemStack(Items.NOTE_BLOCK), planks,
                planks, planks, planks));
        var input = CraftingInput.of(3, 3, grid.stream().map(ItemStack::copy).toList());
        var recipes = test.getLevel().getServer().getRecipeManager();
        var match = recipes.getRecipeFor(RecipeType.CRAFTING, input, test.getLevel());
        var expected = ResourceKey.create(Registries.RECIPE, Minigames.id("music_manager"));
        test.assertTrue(match.isPresent() && match.get().id().equals(expected),
                "Eight planks around a note block should craft a Music Manager");
        test.assertTrue(recipes.byKey(expected).isPresent(), "The Music Manager recipe is not loaded");
        test.succeed();
    }

    @SuppressWarnings("removal")
    private static ServerPlayer createPlayer(GameTestHelper test) {
        ServerPlayer player = test.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.CREATIVE);
        player.snapTo(Vec3.atBottomCenterOf(test.absolutePos(ANCHOR.south(2))), 180, 0);
        return player;
    }
}
