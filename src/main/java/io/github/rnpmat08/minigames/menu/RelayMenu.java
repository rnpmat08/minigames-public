package io.github.rnpmat08.minigames.menu;

import io.github.rnpmat08.minigames.block.ModBlocks;
import io.github.rnpmat08.minigames.game.relay.ColorRelay;
import io.github.rnpmat08.minigames.game.relay.RelayCard;
import java.security.SecureRandom;
import java.util.UUID;
import java.util.List;
import io.github.rnpmat08.minigames.game.poker.PokerIdentity;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.ItemStack;

/** One open menu. Rounds and their clocks belong to the server-side table store. */
public final class RelayMenu extends AbstractContainerMenu {
    private final ServerLevel level;
    private final BlockPos pos;
    private final ContainerLevelAccess access;
    private final UUID binding;
    private int bots = 1;
    private ColorRelay.Mode mode = ColorRelay.Mode.QUICK;
    private boolean setupLoaded;
    private int lastCatchSequence;
    private long catchTimerRevision;
    private List<PokerIdentity> draftProfiles = List.of();
    private long revision;
    private RelayTableSessions.Session observed;
    private RelayNetwork.State synced;

    public RelayMenu(int id, Inventory inventory) {
        this(id, inventory, null, null);
    }

    public RelayMenu(int id, Inventory inventory, ServerLevel level, BlockPos pos) {
        super(ModMenuTypes.RELAY_TABLE, id);
        this.level = level;
        this.pos = pos == null ? null : pos.immutable();
        access = level == null ? ContainerLevelAccess.NULL : ContainerLevelAccess.create(level, pos);
        binding = level == null ? null : UUID.randomUUID();
    }

    public RelayNetwork.State state() { return synced; }

    public void setState(RelayNetwork.State state) {
        if (level == null && state.menu() == containerId && (synced == null
                || (synced.binding().equals(state.binding()) && state.revision() >= synced.revision()))) {
            synced = state;
        }
    }

    @Override
    public boolean stillValid(Player player) {
        return (level == null || player.level() == level) && stillValid(access, player, ModBlocks.RELAY_TABLE);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int slot) { return ItemStack.EMPTY; }

    boolean accept(ServerPlayer player, RelayNetwork.Command command) {
        if (!hasAccess(player) || command.menu() != containerId || !binding.equals(command.binding())) return false;
        var sessions = RelayTableSessions.get(level);
        loadSetup(sessions, player);
        var session = observe(sessions.at(pos));
        if (session != null && !session.owner().equals(player.getUUID())) return false;

        boolean reactionAction = command.action() == RelayNetwork.Action.DECLARE || command.action() == RelayNetwork.Action.CATCH;
        if (reactionAction != (command.event() != null)) return false;
        if ((command.action() == RelayNetwork.Action.BATCH) != !command.batch().isEmpty()) return false;
        ColorRelay game = session == null ? null : session.game();
        if (command.action() == RelayNetwork.Action.CATCH) {
            if (game == null || !command.profiles().isEmpty() || command.argument() <= lastCatchSequence) return false;
            lastCatchSequence = command.argument();
            // An older view can still make a legitimate call. It cannot incur a new false-call penalty.
            long catchRevision = revision + catchTimerRevision;
            if (command.revision() < 0 || command.revision() > catchRevision
                    || (command.revision() != catchRevision && !game.catchCanArbitrate(ColorRelay.HUMAN))) return false;
            var previous = game.view().round().notice();
            if (!game.react(ColorRelay.HUMAN, command.event(), ColorRelay.ReactionAction.CATCH)) return false;
            sessions.setDirty();
            var current = game.view().round().notice();
            if (previous != current) {
                if (current.outcome() != ColorRelay.CallOutcome.SIMULTANEOUS) revision++;
                sync(player);
            }
            return true;
        }
        if (command.action() == RelayNetwork.Action.DECLARE) {
            // The current event ID and role remain valid across intervening feedback updates.
            if (command.revision() < 0 || command.revision() > revision) return false;
        } else if (command.revision() != revision) return false;
        if (!command.profiles().isEmpty() && (command.action() != RelayNetwork.Action.START
                && command.action() != RelayNetwork.Action.PROFILES
                || game != null || command.profiles().size() != bots)) return false;
        int argument = command.argument();
        if (argument != 0 && command.action() != RelayNetwork.Action.BOTS && command.action() != RelayNetwork.Action.PLAY
                && command.action() != RelayNetwork.Action.COLOR && command.action() != RelayNetwork.Action.MODE) return false;
        boolean changed = switch (command.action()) {
            case BOTS -> game == null && bots(argument);
            case MODE -> game == null && mode(argument);
            case PROFILES -> game == null && saveProfiles(command.profiles());
            case START -> (game == null || game.phase() == ColorRelay.Phase.FINISHED)
                    && start(sessions, player, game == null ? bots : game.botCount(),
                            session == null ? command.profiles().isEmpty() ? draftProfiles : command.profiles() : session.profiles(),
                            game == null ? mode : game.mode());
            case SETUP -> game != null && reset(sessions, session, player);
            case PLAY -> game != null && game.play(ColorRelay.HUMAN, argument);
            case BATCH -> game != null && game.playBatch(ColorRelay.HUMAN, command.batch());
            case SEAT -> game != null && game.phase() != ColorRelay.Phase.REACTION
                    && toggleSeat(player, game.botCount() + 1);
            case DRAW -> game != null && game.draw(ColorRelay.HUMAN);
            case PASS -> game != null && game.pass(ColorRelay.HUMAN);
            case COLOR -> game != null && argument >= 0 && argument < RelayCard.Color.values().length
                    && game.chooseColor(ColorRelay.HUMAN, RelayCard.Color.values()[argument]);
            case CANCEL_COLOR -> game != null && game.cancelColor(ColorRelay.HUMAN);
            case DECLARE -> game != null && game.react(ColorRelay.HUMAN, command.event(), ColorRelay.ReactionAction.DECLARE);
            case CATCH -> false;
        };
        if (changed) {
            observed = sessions.at(pos);
            if (command.action() == RelayNetwork.Action.BOTS || command.action() == RelayNetwork.Action.MODE
                    || command.action() == RelayNetwork.Action.PROFILES || command.action() == RelayNetwork.Action.SETUP
                    || command.action() == RelayNetwork.Action.START) {
                if (observed != null) updateDraftProfiles(observed.profiles());
                sessions.putSetup(new RelayTableSessions.Setup(pos, player.getUUID(), bots, mode, draftProfiles));
            }
            revision++;
            sessions.setDirty();
            sync(player);
        }
        return changed;
    }

    private boolean bots(int count) {
        if (count < 1 || count > 3 || bots == count) return false;
        bots = count;
        return true;
    }

    private boolean mode(int index) {
        if (index < 0 || index >= ColorRelay.Mode.values().length || mode.ordinal() == index) return false;
        mode = ColorRelay.Mode.values()[index];
        return true;
    }

    private boolean saveProfiles(List<PokerIdentity> profiles) {
        if (profiles.size() != bots) return false;
        updateDraftProfiles(PokerIdentity.seats(bots, profiles));
        return true;
    }

    private void updateDraftProfiles(List<PokerIdentity> profiles) {
        var updated = new java.util.ArrayList<>(profiles);
        updated.addAll(draftProfiles.subList(Math.min(profiles.size(), draftProfiles.size()), draftProfiles.size()));
        draftProfiles = List.copyOf(updated);
    }

    private void loadSetup(RelayTableSessions sessions, ServerPlayer player) {
        if (setupLoaded) return;
        setupLoaded = true;
        var setup = sessions.setup(pos, player.getUUID());
        if (setup != null) {
            bots = setup.bots();
            mode = setup.mode();
            draftProfiles = setup.profiles();
        }
    }

    private boolean start(RelayTableSessions sessions, ServerPlayer player, int count, List<PokerIdentity> profiles,
                          ColorRelay.Mode mode) {
        sessions.put(new RelayTableSessions.Session(pos, player.getUUID(),
                ColorRelay.start(count, new SecureRandom(), ColorRelay.Timing.DEFAULT, mode), profiles));
        bots = count;
        this.mode = mode;
        return true;
    }

    private boolean reset(RelayTableSessions sessions, RelayTableSessions.Session session, ServerPlayer player) {
        var seat = RelayChair.mountedAt(player, level, pos);
        if (seat != null) seat.release();
        bots = session.game().botCount();
        mode = session.game().mode();
        updateDraftProfiles(session.profiles());
        sessions.remove(pos);
        return true;
    }

    private boolean toggleSeat(ServerPlayer player, int seats) {
        var seat = RelayChair.mountedAt(player, level, pos);
        if (seat != null) {
            seat.release();
            return true;
        }
        return RelayChair.sit(level, pos, player, seats) != null;
    }

    private RelayTableSessions.Session observe(RelayTableSessions.Session session) {
        if (observed != session) {
            observed = session;
            revision++;
        }
        return session;
    }

    private boolean hasAccess(ServerPlayer player) {
        return level != null && player.containerMenu == this && !player.isSpectator() && stillValid(player);
    }

    void tick(ServerPlayer player) {
        if (!hasAccess(player)) {
            player.closeContainer();
            return;
        }
        var sessions = RelayTableSessions.get(level);
        var session = observe(sessions.at(pos));
        if (session != null && session.owner().equals(player.getUUID())) {
            var game = session.game();
            if (game.clockRunning()) {
                sessions.setDirty();
                boolean couldCatch = game.catchCanArbitrate(ColorRelay.HUMAN);
                if (game.tick()) revision++;
                // Keep a queued catch from becoming a false call without invalidating ordinary card actions.
                if (couldCatch && !game.catchCanArbitrate(ColorRelay.HUMAN)) catchTimerRevision++;
            }
        }
        sync(player);
    }

    RelayNetwork.State frame(ServerPlayer player) {
        var sessions = RelayTableSessions.get(level);
        loadSetup(sessions, player);
        var session = observe(sessions.at(pos));
        boolean occupied = session != null && !session.owner().equals(player.getUUID());
        ColorRelay.View view = session == null || occupied ? null : session.game().view();
        return new RelayNetwork.State(containerId, binding, revision, revision + catchTimerRevision,
                view == null ? bots : session.game().botCount(), occupied, view,
                occupied ? List.of() : session == null ? draftProfiles : session.profiles(),
                RelayChair.mountedAt(player, level, pos) != null,
                view == null ? mode : view.round().mode());
    }

    private void sync(ServerPlayer player) {
        if (!ServerPlayNetworking.canSend(player, RelayNetwork.State.TYPE)) return;
        var state = frame(player);
        if (!state.equals(synced)) {
            synced = state;
            ServerPlayNetworking.send(player, state);
        }
    }

    public static UUID savedOwner(ServerLevel level, BlockPos pos) {
        var data = level.getDataStorage().get(RelayTableSessions.TYPE);
        var session = data == null ? null : data.at(pos);
        return session == null ? null : session.owner();
    }

    public static void removeTable(ServerLevel level, BlockPos pos) {
        RelayTableSessions data = level.getDataStorage().get(RelayTableSessions.TYPE);
        if (data != null) data.removeTable(pos);
        for (var player : level.players()) {
            var seat = RelayChair.mountedAt(player, level, pos);
            if (seat != null) seat.release();
            if (player.containerMenu instanceof RelayMenu menu && pos.equals(menu.pos)) player.closeContainer();
        }
    }
}
