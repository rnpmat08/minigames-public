package io.github.rnpmat08.minigames.client.screen;

import io.github.rnpmat08.minigames.menu.GameTableMenu;
import io.github.rnpmat08.minigames.game.RockPaperScissors.Move;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import org.lwjgl.glfw.GLFW;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** The client-only layout and drawing code for the table's menu. */
public class GameTableScreen extends MusicTableScreen<GameTableMenu> {
	// GUI coordinates are screen pixels at the chosen GUI scale, not the model's 0-16 coordinates.
	// Colors below are hexadecimal 0xAARRGGBB; FF means fully opaque.
	private static final int PANEL_WIDTH = 248;
	private static final int PANEL_HEIGHT = 184;
	private static final int PANEL_COLOR = 0xFF202020;
	private static final int BORDER_COLOR = 0xFF70543B;
	private static final int TEXT_COLOR = 0xFFFFFFFF;
	private boolean showRules = false;
	private boolean playingView;
	private final Set<Integer> heldMoveKeys = new HashSet<>();
	private final Button[] moveButtons = new Button[3];
	private Button nextRoundButton;
	private boolean showingNewMatch;

	public GameTableScreen(GameTableMenu menu, Inventory inventory, Component title) {
		super(menu, inventory, title, PANEL_WIDTH, PANEL_HEIGHT);
	}

	@Override
	protected void init() {
		super.init();
		// leftPos/topPos are the centered panel's top-left corner, calculated by super.init().
		int buttonX = leftPos + 16;
		int buttonWidth = imageWidth - 32;
		mountMusic(leftPos + imageWidth - 48, topPos + 8, leftPos + imageWidth, topPos, true);
		playingView = menu.isRockPaperScissorsSelected();
		nextRoundButton = null;
		showingNewMatch = false;

		// Build only the buttons for the current view. Hidden buttons therefore
		// cannot accidentally receive mouse clicks or keyboard focus.
		if (showRules) {
			addRenderableWidget(Button.builder(
					Component.translatable("screen.minigames.game_table.back"),
					button -> setShowingRules(false))
					.bounds(buttonX, topPos + 120, buttonWidth, 20).build());
		} else if (playingView) {
			int moveWidth = (buttonWidth - 8) / 3;
			for (Move move : Move.values()) {
				int index = move.id() - 1;
				moveButtons[index] = addRenderableWidget(Button.builder(
						Component.translatable("screen.minigames.rps.move_button", move.id(), moveName(move)),
						button -> submitMove(move))
						.bounds(buttonX + index * (moveWidth + 4), topPos + 62, moveWidth, 20).build());
			}
			// After the final round, the same button starts a new match instead of the next round.
			nextRoundButton = addRenderableWidget(Button.builder(
					Component.translatable("screen.minigames.rps.next_round"),
					button -> sendAction(menu.isMatchOver() ? GameTableMenu.NEW_MATCH : GameTableMenu.NEXT_ROUND))
					.bounds(buttonX, topPos + 120, buttonWidth, 20).build());
			updateRoundButtons();

			int footerWidth = (buttonWidth - 12) / 3;
			addRenderableWidget(Button.builder(
					Component.translatable("screen.minigames.game_table.how_to_play"),
					button -> setShowingRules(true))
					.bounds(buttonX, topPos + 148, footerWidth, 20).build());
			addRenderableWidget(Button.builder(
					Component.translatable("screen.minigames.rps.quit"),
					button -> sendAction(GameTableMenu.QUIT_GAME))
					.bounds(buttonX + footerWidth + 6, topPos + 148, footerWidth, 20).build());
			addRenderableWidget(Button.builder(
					Component.translatable("screen.minigames.game_table.close"), button -> onClose())
					.bounds(buttonX + 2 * (footerWidth + 6), topPos + 148, footerWidth, 20).build());
			return;
		} else {
			addRenderableWidget(Button.builder(
					Component.translatable("screen.minigames.game_table.rock_paper_scissors"),
					button -> selectRockPaperScissors())
					.bounds(buttonX, topPos + 48, buttonWidth, 20).build());

			addRenderableWidget(Button.builder(
					Component.translatable("screen.minigames.game_table.how_to_play"),
					button -> setShowingRules(true))
					.bounds(buttonX, topPos + 82, buttonWidth, 20).build());
		}

		addRenderableWidget(Button.builder(
				Component.translatable("screen.minigames.game_table.close"), button -> onClose())
				.bounds(buttonX, topPos + 148, buttonWidth, 20).build());
	}

	private void setShowingRules(boolean showingRules) {
		showRules = showingRules;
		// Changing a boolean alone doesn't remove widgets already added in init().
		// This clears the old widgets, calls init() again, and resets keyboard focus.
		rebuildWidgets();
	}

	private void selectRockPaperScissors() {
		sendAction(GameTableMenu.SELECT_ROCK_PAPER_SCISSORS);
	}

	private void sendAction(int action) {
		// Use Minecraft's menu-button packet so the server handles the selection.
		// Do not set the menu's DataSlot directly here: the server owns that state.
		if (minecraft.gameMode != null) {
			minecraft.gameMode.handleInventoryButtonClick(
					menu.containerId, action);
		}
	}

	private void submitMove(Move move) {
		if (menu.isRockPaperScissorsSelected() && !showRules && !menu.hasRoundResult()) {
			sendAction(move.id());
		}
	}

	private static Component moveName(Move move) {
		return Component.translatable("screen.minigames.rps.move." + move.name().toLowerCase(Locale.ROOT));
	}

	@Override
	protected void containerTick() {
		super.containerTick();
		// Server DataSlots arrive asynchronously. Rebuild when the selected game changes,
		// not just when the local button is clicked. This also preserves the view on resize.
		if (playingView != menu.isRockPaperScissorsSelected()) {
			showRules = false;
			rebuildWidgets();
		}
		updateRoundButtons();
	}

	private void updateRoundButtons() {
		if (playingView && !showRules && nextRoundButton != null) {
			for (Button button : moveButtons) {
				button.active = !menu.hasRoundResult();
			}
			nextRoundButton.active = menu.hasRoundResult();
			boolean matchOver = menu.isMatchOver();
			if (matchOver != showingNewMatch) {
				showingNewMatch = matchOver;
				nextRoundButton.setMessage(Component.translatable(matchOver
						? "screen.minigames.rps.new_match" : "screen.minigames.rps.next_round"));
			}
		}
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (musicOpen()) return super.keyPressed(event);
		if (menu.isRockPaperScissorsSelected()) {
			Move move = switch (event.key()) {
				case GLFW.GLFW_KEY_1, GLFW.GLFW_KEY_KP_1 -> Move.ROCK;
				case GLFW.GLFW_KEY_2, GLFW.GLFW_KEY_KP_2 -> Move.PAPER;
				case GLFW.GLFW_KEY_3, GLFW.GLFW_KEY_KP_3 -> Move.SCISSORS;
				default -> null;
			};
			if (move != null) {
				// Only the initial press counts. Holding a key must not play again after Next round.
				if (heldMoveKeys.add(event.key())) {
					submitMove(move);
				}
				return true; // Consume it before the parent can treat it as a hotbar shortcut.
			}
			if (minecraft.options.keyInventory.matches(event)) {
				return true; // During a game, use Quit game, Close, or Esc instead of the inventory key.
			}
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean keyReleased(KeyEvent event) {
		if (heldMoveKeys.remove(event.key())) {
			return true;
		}
		return super.keyReleased(event);
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		super.extractBackground(graphics, mouseX, mouseY, delta);
		graphics.fill(leftPos, topPos, leftPos + imageWidth, topPos + imageHeight, BORDER_COLOR);
		graphics.fill(leftPos + 2, topPos + 2,
				leftPos + imageWidth - 2, topPos + imageHeight - 2, PANEL_COLOR);
	}

	@Override
	protected void extractLabels(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		// This method uses coordinates relative to the panel; don't add leftPos/topPos.
		// We intentionally replace the default labels because there are no inventory slots.
		graphics.centeredText(font, title, imageWidth / 2, 16, TEXT_COLOR);
		if (showRules) {
			graphics.centeredText(font, Component.translatable("screen.minigames.game_table.how_to_play"),
					imageWidth / 2, 32, 0xFFCCCCCC);
			graphics.textWithWordWrap(font, Component.translatable("screen.minigames.game_table.rules"),
					16, 50, imageWidth - 32, TEXT_COLOR);
			// Keep the rules in en_us.json to about six wrapped lines so they fit between Y=50 and Back at Y=120.
			return; // The rules view doesn't draw the normal prompt or selected-game status.
		}

		if (menu.isRockPaperScissorsSelected()) {
			graphics.centeredText(font, Component.translatable("screen.minigames.rps.solo", GameTableMenu.MATCH_WINS),
					imageWidth / 2, 32, 0xFFCCCCCC);
			graphics.centeredText(font, Component.translatable("screen.minigames.rps.keys"),
					imageWidth / 2, 48, TEXT_COLOR);
			graphics.centeredText(font, Component.translatable("screen.minigames.rps.score",
					menu.getWins(), menu.getLosses(), menu.getDraws()), imageWidth / 2, 87, 0xFFCCCCCC);
			if (menu.hasRoundResult()) {
				graphics.text(font, Component.translatable("screen.minigames.rps.you", moveName(menu.getPlayerMove())),
						16, 98, TEXT_COLOR);
				Component computer = Component.translatable("screen.minigames.rps.computer", moveName(menu.getComputerMove()));
				graphics.text(font, computer, imageWidth - 16 - font.width(computer), 98, TEXT_COLOR);
				Component result;
				if (menu.isMatchOver()) {
					boolean won = menu.getWins() >= GameTableMenu.MATCH_WINS;
					result = Component.translatable(won ? "screen.minigames.rps.match.win" : "screen.minigames.rps.match.loss",
							menu.getWins(), menu.getLosses());
				} else {
					result = Component.translatable("screen.minigames.rps.result."
							+ menu.getRoundOutcome().name().toLowerCase(Locale.ROOT));
				}
				graphics.centeredText(font, result, imageWidth / 2, 109, TEXT_COLOR);
			} else {
				graphics.centeredText(font, Component.translatable("screen.minigames.rps.choose_move"),
						imageWidth / 2, 102, TEXT_COLOR);
			}
			return;
		}

		graphics.centeredText(font, Component.translatable("screen.minigames.game_table.choose_game"),
				imageWidth / 2, 32, 0xFFCCCCCC);
		graphics.textWithWordWrap(font, Component.translatable("screen.minigames.game_table.prompt"),
				16, 112, imageWidth - 32, TEXT_COLOR);
		// Each result message in en_us.json must fit on one line.
	}

	// Manual check after restarting the dev client:
	// 1. Open RPS. Try 1/2/3, numpad keys, and the matching mouse buttons.
	// 2. Hold a number key: one round only. Next round unlocks the move buttons.
	//    At three wins for either side, the result names the match winner and New match resets the score.
	// 3. Open Help during a round/result: only Back/Close remain; number keys do nothing.
	// 4. Back restores the game. Quit game returns to selection; Close/Esc closes the table.
	// 5. The inventory key is ignored during play; hotbar selection should stay unchanged.
	// 6. Resize/change GUI scale on each view. In multiplayer, breaking the table closes it.
}
