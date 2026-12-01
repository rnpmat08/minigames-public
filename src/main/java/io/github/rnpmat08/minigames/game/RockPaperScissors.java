package io.github.rnpmat08.minigames.game;

/** Game rules without Minecraft dependencies, so all nine pairings can be tested directly. */
public final class RockPaperScissors {
	private RockPaperScissors() {
	}

	public enum Move {
		ROCK(1), PAPER(2), SCISSORS(3);

		private final int id;

		Move(int id) {
			this.id = id;
		}

		public int id() {
			return id;
		}

		public static Move fromId(int id) {
			return switch (id) {
				case 1 -> ROCK;
				case 2 -> PAPER;
				case 3 -> SCISSORS;
				default -> throw new IllegalArgumentException("Unknown move: " + id);
			};
		}
	}

	public enum Outcome {
		WIN, LOSS, DRAW
	}

	/** Returns the outcome from the player's perspective. */
	public static Outcome outcome(Move player, Move computer) {
		if (player == computer) {
			return Outcome.DRAW;
		}
		boolean wins = switch (player) {
			case ROCK -> computer == Move.SCISSORS;
			case PAPER -> computer == Move.ROCK;
			case SCISSORS -> computer == Move.PAPER;
		};
		return wins ? Outcome.WIN : Outcome.LOSS;
	}
}
