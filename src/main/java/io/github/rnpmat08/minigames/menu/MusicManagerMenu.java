package io.github.rnpmat08.minigames.menu;

import io.github.rnpmat08.minigames.block.ModBlocks;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.ItemStack;

/**
 * Establishes that a player is using a Music Manager in range. It has no slots, data or commands: all
 * library work happens in the client's local catalog, and the menu's lifetime only scopes preview playback.
 */
public class MusicManagerMenu extends AbstractContainerMenu {
	private final ContainerLevelAccess access;

	/** Minecraft calls this on the client after receiving the open-menu packet. */
	public MusicManagerMenu(int containerId, Inventory inventory) {
		this(containerId, inventory, ContainerLevelAccess.NULL);
	}

	public MusicManagerMenu(int containerId, Inventory inventory, ContainerLevelAccess access) {
		super(ModMenuTypes.MUSIC_MANAGER, containerId);
		this.access = access;
	}

	@Override
	public boolean stillValid(Player player) {
		// Vanilla checks the 8-block reach distance and that the block is still a Music Manager.
		return stillValid(access, player, ModBlocks.MUSIC_MANAGER);
	}

	@Override
	public ItemStack quickMoveStack(Player player, int slotIndex) {
		return ItemStack.EMPTY;
	}
}
