package io.github.rnpmat08.minigames.menu;

import io.github.rnpmat08.minigames.block.ModBlocks;
import io.github.rnpmat08.minigames.game.RockPaperScissors;
import io.github.rnpmat08.minigames.game.RockPaperScissors.Move;
import io.github.rnpmat08.minigames.game.RockPaperScissors.Outcome;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.item.ItemStack;

/** The server-side menu logic; the visual screen lives in src/client. */
public class GameTableMenu extends AbstractContainerMenu {
	public static final int SELECT_ROCK_PAPER_SCISSORS = 0;
	// Button IDs 1, 2, and 3 are the move IDs in RockPaperScissors.Move.
	public static final int NEXT_ROUND = 4;
	public static final int QUIT_GAME = 5;
	public static final int NEW_MATCH = 6;
	/** A match ends when either side wins this many rounds. Draws count for neither side. */
	public static final int MATCH_WINS = 3;
	private final ContainerLevelAccess access;
	private final DataSlot selectedGame = DataSlot.standalone();
	private final DataSlot playerMove = DataSlot.standalone();
	private final DataSlot computerMove = DataSlot.standalone();
	// The match score lives only in this open menu. Draws are unbounded, so they stop at a
	// display cap well below vanilla's signed 16-bit menu data limit.
	private static final int MAX_DRAWS = 999;
	private final DataSlot wins = DataSlot.standalone();
	private final DataSlot losses = DataSlot.standalone();
	private final DataSlot draws = DataSlot.standalone();
	private Move pendingComputerMove; // Server-only; never sent to the client before a move is submitted.

	// Minecraft calls this constructor on the client after receiving the open-menu packet.
	public GameTableMenu(int containerId, Inventory inventory) {
		this(containerId, inventory, ContainerLevelAccess.NULL);
	}

	// The server supplies the table's location so we can check that it still exists.
	public GameTableMenu(int containerId, Inventory inventory, ContainerLevelAccess access) {
		super(ModMenuTypes.GAME_TABLE, containerId);
		this.access = access;
		addDataSlot(selectedGame); // Minecraft automatically syncs this integer to the client.
		addDataSlot(playerMove);
		addDataSlot(computerMove);
		addDataSlot(wins);
		addDataSlot(losses);
		addDataSlot(draws);
	}

	public boolean isRockPaperScissorsSelected() {
		return selectedGame.get() == 1;
	}

	public boolean hasRoundResult() {
		return playerMove.get() != 0 && computerMove.get() != 0;
	}

	/** The computer's move reaches the client only together with the player's submitted move. */
	public boolean isComputerMoveRevealed() {
		return computerMove.get() != 0;
	}

	public Move getPlayerMove() {
		return Move.fromId(playerMove.get());
	}

	public Move getComputerMove() {
		return Move.fromId(computerMove.get());
	}

	public Outcome getRoundOutcome() {
		return RockPaperScissors.outcome(getPlayerMove(), getComputerMove());
	}

	public int getWins() {
		return wins.get();
	}

	public int getLosses() {
		return losses.get();
	}

	public int getDraws() {
		return draws.get();
	}

	/** True once either side has won {@link #MATCH_WINS} rounds; only New match continues play. */
	public boolean isMatchOver() {
		return wins.get() >= MATCH_WINS || losses.get() >= MATCH_WINS;
	}

	@Override
	public boolean clickMenuButton(Player player, int buttonId) {
		// Never trust a client packet to declare the result or bypass the round state.
		if (!(player instanceof ServerPlayer) || !stillValid(player)) {
			return false;
		}
		if (buttonId == SELECT_ROCK_PAPER_SCISSORS && !isRockPaperScissorsSelected()) {
			selectedGame.set(1);
			resetScore();
			startRound(player);
			return true;
		}
		if (!isRockPaperScissorsSelected()) {
			return false;
		}
		if (buttonId == QUIT_GAME) {
			selectedGame.set(0);
			playerMove.set(0);
			computerMove.set(0);
			resetScore();
			pendingComputerMove = null;
			return true;
		}
		if (buttonId == NEXT_ROUND && hasRoundResult() && !isMatchOver()) {
			startRound(player);
			return true;
		}
		if (buttonId == NEW_MATCH && isMatchOver()) {
			resetScore();
			startRound(player);
			return true;
		}
		if (buttonId >= 1 && buttonId <= 3 && pendingComputerMove != null && !hasRoundResult()) {
			playerMove.set(buttonId);
			computerMove.set(pendingComputerMove.id());
			pendingComputerMove = null; // Locks the result until Next round or New match is requested.
			switch (getRoundOutcome()) {
				case WIN -> wins.set(wins.get() + 1);
				case LOSS -> losses.set(losses.get() + 1);
				case DRAW -> draws.set(Math.min(MAX_DRAWS, draws.get() + 1));
			}
			return true;
		}
		return false;
	}

	private void resetScore() {
		wins.set(0);
		losses.set(0);
		draws.set(0);
	}

	private void startRound(Player player) {
		playerMove.set(0);
		computerMove.set(0);
		// Choose fairly BEFORE receiving the player's move, and reveal it only afterwards.
		pendingComputerMove = Move.fromId(1 + player.getRandom().nextInt(3));
	}

	@Override
	public boolean stillValid(Player player) {
		// Vanilla checks both distance (8 blocks) and whether this is still a game table.
		return stillValid(access, player, ModBlocks.GAME_TABLE);
	}

	@Override
	public ItemStack quickMoveStack(Player player, int slotIndex) {
		return ItemStack.EMPTY; // This menu has buttons only, so there are no inventory slots.
	}

	// Solo rounds and the match score belong to this player's open menu. Quit or closing discards them.
	// Other players at the same table have their own computer opponent for now.
}
