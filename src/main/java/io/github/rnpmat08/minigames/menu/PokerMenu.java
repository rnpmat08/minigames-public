package io.github.rnpmat08.minigames.menu;

import io.github.rnpmat08.minigames.block.ModBlocks;
import io.github.rnpmat08.minigames.game.poker.Card;
import io.github.rnpmat08.minigames.game.poker.Holdem;
import io.github.rnpmat08.minigames.game.poker.PokerIdentity;
import io.github.rnpmat08.minigames.game.poker.PokerSession;
import io.github.rnpmat08.minigames.menu.PokerTableSessions.Session;
import java.util.Random;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.item.ItemStack;

public final class PokerMenu extends AbstractContainerMenu {
    public enum Rejection { NONE, STALE, SETUP, UNAVAILABLE, ACTION }

    public static final int START = 0, NEXT = 3, END = 4, ACTION = 5;
    public static final int RESUME_LOCAL = 11;
    public static final int LOCKED = -1, RECOVERABLE = -2;
    public static final int HAND = 0, PHASE = 1, ACTOR = 2, DEALER = 3, SMALL = 4, BIG = 5,
            POT = 6, BET = 7, CALL = 8, MIN = 9, MAX = 10, RAISE = 11, NEXT_ALLOWED = 12,
            COUNT = 13, BOARD = 14, HOLE = 19, SEATS = 21, SEAT_RANK = 7, SEAT_ACTION = 8, SEAT_SIZE = 9,
            ERROR = SEATS + 4 * SEAT_SIZE, SIDE_POTS = ERROR + 1, REVISION = SIDE_POTS + 1;
    private static final int VALUE_BITS = 22;
    private static final int VALUE_MASK = (1 << VALUE_BITS) - 1;
    // Chips never exceed 4 × Holdem.MAX_STACK, which fits below VALUE_BITS.
    static { if (4L * Holdem.MAX_STACK > VALUE_MASK) throw new AssertionError("Chip amounts exceed the action field"); }

    /** Packs a seat's last public action into one field: 0 for none, else the action code above the chips. */
    public static int encodeAction(PokerSession.LastAction last) {
        return last == null ? 0 : ((last.action().ordinal() + 1) << VALUE_BITS) | last.amount();
    }

    /** The action in a {@link #SEAT_ACTION} value, or null when the seat has not acted this hand. */
    public static Holdem.Action decodeAction(int value) {
        int code = value >>> VALUE_BITS;
        return code < 1 || code > Holdem.Action.values().length ? null : Holdem.Action.values()[code - 1];
    }

    public static int decodeActionAmount(int value) {
        return value & VALUE_MASK;
    }
    private final DataSlot[][] data = new DataSlot[REVISION + 1][2];
    private final int[] clientView;
    private final ServerLevel level;
    private final BlockPos anchor;
    private final ContainerLevelAccess access;
    private final PokerTableSessions sessions;
    private final ServerPlayer viewer;
    private int revision;
    private int sentPresentation = -1;
    private List<PokerIdentity> pendingBots = List.of();
    private PokerPresentation.MenuState presentation;

    public PokerMenu(int id, Inventory inventory) {
        this(id, inventory, null, null);
    }

    public PokerMenu(int id, Inventory inventory, ServerLevel level, BlockPos anchor) {
        super(ModMenuTypes.POKER_TABLE, id);
        this.level = level;
        this.anchor = anchor;
        this.access = level == null ? ContainerLevelAccess.NULL : ContainerLevelAccess.create(level, anchor);
        this.sessions = level == null ? null : PokerTableSessions.get(level);
        this.viewer = level != null && inventory.player instanceof ServerPlayer player ? player : null;
        this.clientView = level == null ? new int[data.length] : null;
        for (DataSlot[] pair : data) {
            for (int i = 0; i < pair.length; i++) {
                pair[i] = DataSlot.standalone();
                addDataSlot(pair[i]);
            }
        }
        if (sessions != null) {
            Session session = sessions.get(anchor);
            if (session == null || session.owner().equals(inventory.player.getUUID())) {
                publish(session);
            } else {
                set(COUNT, viewer != null && canResumeLocal(viewer) ? RECOVERABLE : LOCKED);
            }
        }
    }

    public static UUID savedOwner(ServerLevel level, BlockPos anchor) {
        var data = level.getDataStorage().get(PokerTableSessions.TYPE);
        var session = data == null ? null : data.get(anchor);
        return session == null ? null : session.owner();
    }

    public static void removeSession(ServerLevel level, BlockPos anchor) {
        PokerTableSessions.onTableRemoved(level, anchor);
    }

    private boolean canResumeLocal(ServerPlayer player) {
        var server = level.getServer();
        return player == viewer && !server.isDedicatedServer() && !server.isPublished()
                && server.isSingleplayerOwner(new NameAndId(player.getGameProfile()));
    }

    void stageSetup(ServerPlayer player, PokerPresentation.Setup settings) {
        if (player == viewer && settings.menu() == containerId && settings.revision() == revision
                && stillValid(player) && sessions.get(anchor) == null) pendingBots = settings.bots();
    }

    public void setPresentation(PokerPresentation.MenuState state) {
        if (clientView != null && state.menu() == containerId) presentation = state;
    }

    public PokerPresentation.MenuState presentation() {
        return presentation != null && presentation.revision() == value(REVISION) ? presentation : null;
    }

    public List<PokerIdentity> botIdentities() {
        if (presentation == null || presentation.bots().size() + 1 != value(COUNT)) return List.of();
        return presentation.bots();
    }

    @Override
    public void broadcastChanges() {
        super.broadcastChanges();
        if (viewer == null || viewer.containerMenu != this || sentPresentation == revision
                || !ServerPlayNetworking.canSend(viewer, PokerPresentation.MenuState.TYPE)) return;
        Session session = sessions.get(anchor);
        boolean allowed = session != null && session.owner().equals(viewer.getUUID());
        ServerPlayNetworking.send(viewer, new PokerPresentation.MenuState(containerId, revision,
                allowed ? session.identities() : List.of(), allowed ? session.poker().remarks() : List.of()));
        sentPresentation = revision;
    }

    public int value(int field) {
        // A rejected action can report an error without advancing the game state.
        return clientView == null || field == ERROR ? readSlots(field) : clientView[field];
    }

    private int readSlots(int field) {
        return (data[field][0].get() & 0xffff) | (data[field][1].get() << 16);
    }

    @Override
    public void setData(int slot, int value) {
        super.setData(slot, value);
        // Vanilla sends data slots in order. The final field commits the completed view.
        if (clientView != null && slot == REVISION * 2) {
            for (int field = 0; field < clientView.length; field++) clientView[field] = readSlots(field);
            if (clientView[COUNT] <= 0) presentation = null;
        }
    }

    private void set(int field, int value) {
        data[field][0].set((short) value);
        data[field][1].set((short) (value >>> 16));
    }

    public int command(int action, int value) {
        return ((value(REVISION) & 63) << 26) | (action << VALUE_BITS) | (value & VALUE_MASK);
    }

    @Override
    public boolean clickMenuButton(Player player, int button) {
        if (sessions == null || !(player instanceof ServerPlayer serverPlayer) || !stillValid(player)) return false;
        if ((button >>> 26) != (revision & 63)) {
            set(ERROR, Rejection.STALE.ordinal());
            return false;
        }
        int command = (button >>> VALUE_BITS) & 15;
        int amount = button & VALUE_MASK;
        Session session = sessions.get(anchor);
        try {
            if (command == RESUME_LOCAL) {
                if (session == null || session.owner().equals(player.getUUID()) || !canResumeLocal(serverPlayer)) {
                    throw new IllegalArgumentException("This saved game can only be recovered by the owner of a private world");
                }
                session = new Session(anchor, player.getUUID(), session.poker(), session.identities());
            } else if (session != null && !session.owner().equals(player.getUUID())) {
                throw new IllegalArgumentException("This table has another player's session");
            } else if (command >= START && command < NEXT && session == null) {
                PokerSession poker = new PokerSession(command + 1, amount, new Random(), new Random());
                poker.startHand();
                session = new Session(anchor, player.getUUID(), poker, pendingBots);
                pendingBots = List.of();
            } else if (session == null) {
                throw new IllegalArgumentException("Start a poker game first");
            } else if (command == NEXT) {
                if (!session.poker().game().canStart()) throw new IllegalArgumentException("No next hand is available");
                session.poker().startHand();
            } else if (command == END) {
                sessions.remove(anchor);
                session = null;
            } else if (command >= ACTION && command < ACTION + Holdem.Action.values().length) {
                session.poker().act(Holdem.Action.values()[command - ACTION], amount);
            } else {
                throw new IllegalArgumentException("This poker action is unavailable");
            }
        } catch (IllegalArgumentException exception) {
            Rejection rejection = command < NEXT && session == null ? Rejection.SETUP
                    : command >= ACTION && command < RESUME_LOCAL && session != null ? Rejection.ACTION : Rejection.UNAVAILABLE;
            set(ERROR, rejection.ordinal());
            serverPlayer.sendSystemMessage(Component.literal(exception.getMessage()));
            return false;
        }

        if (session != null) sessions.put(session);
        set(ERROR, Rejection.NONE.ordinal());
        revision = (revision + 1) & 0xffff;
        publish(session);
        return true;
    }

    private void publish(Session session) {
        if (session == null) {
            set(COUNT, 0);
            set(REVISION, revision);
            return;
        }
        Holdem game = session.poker().game();
        var seats = game.publicSeats();
        set(COUNT, seats.size());
        set(HAND, game.handNumber());
        set(PHASE, game.phase().ordinal());
        set(ACTOR, game.actor());
        set(DEALER, game.dealer());
        set(SMALL, game.smallBlind());
        set(BIG, game.bigBlind());
        set(POT, game.pot());
        set(SIDE_POTS, game.sidePotChips());
        set(BET, game.currentBet());
        set(NEXT_ALLOWED, game.canStart() ? 1 : 0);
        var options = game.actor() == 0 ? game.options(0) : null;
        set(CALL, options == null ? 0 : options.toCall());
        set(MIN, options == null ? 0 : options.minTarget());
        set(MAX, options == null ? 0 : options.maxTarget());
        set(RAISE, options != null && options.canRaise() ? 1 : 0);
        cards(BOARD, 5, game.board());
        cards(HOLE, 2, game.hole(0));
        for (int i = 0; i < seats.size(); i++) {
            int field = SEATS + i * SEAT_SIZE;
            var seat = seats.get(i);
            set(field, seat.stack());
            set(field + 1, seat.streetChips());
            var status = game.phase() == Holdem.Phase.COMPLETE && seat.stack() == 0
                    ? Holdem.Status.ELIMINATED : seat.status();
            set(field + 2, status.ordinal());
            set(field + 3, seat.payout());
            set(field + 4, seat.returned());
            cards(field + 5, 2, seat.revealed());
            set(field + SEAT_RANK, seat.showdownRank() == null ? 0 : seat.showdownRank().ordinal() + 1);
            set(field + SEAT_ACTION, encodeAction(session.poker().lastAction(i)));
        }
        set(REVISION, revision);
    }

    private void cards(int field, int count, java.util.List<Card> cards) {
        for (int i = 0; i < count; i++) {
            int code = 0;
            if (i < cards.size()) {
                Card card = cards.get(i);
                code = card.suit().ordinal() * 13 + card.rank() - 1;
            }
            set(field + i, code);
        }
    }

    @Override
    public boolean stillValid(Player player) {
        return stillValid(access, player, ModBlocks.POKER_TABLE)
                && (level == null || player.level() == level && ModBlocks.POKER_TABLE.isComplete(level, anchor));
    }

    @Override
    public ItemStack quickMoveStack(Player player, int slot) {
        return ItemStack.EMPTY;
    }
}
