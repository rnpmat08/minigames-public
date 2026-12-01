package io.github.rnpmat08.minigames.menu;

import io.github.rnpmat08.minigames.game.poker.PokerSeating;
import io.github.rnpmat08.minigames.block.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** A temporary vanilla riding carrier at the rendered owner's chair. */
public final class RelayChair extends ArmorStand {
    private static final String CARRIER_NAME = "minigames:relay_chair";
    private final BlockPos table;

    private RelayChair(ServerLevel level, BlockPos table, Vec3 position) {
        super(level, position.x, position.y, position.z);
        this.table = table.immutable();
        getEntityData().set(DATA_CLIENT_FLAGS, (byte) (getEntityData().get(DATA_CLIENT_FLAGS) | CLIENT_FLAG_MARKER));
        setInvisible(true);
        setCustomName(net.minecraft.network.chat.Component.literal(CARRIER_NAME));
        setInvulnerable(true);
        setNoGravity(true);
    }

    public static boolean isCarrier(Entity entity) {
        return entity instanceof ArmorStand stand && stand.isMarker() && stand.isInvisible()
                && stand.getCustomName() != null && CARRIER_NAME.equals(stand.getCustomName().getString());
    }

    static RelayChair sit(ServerLevel level, BlockPos table, ServerPlayer player, int seats) {
        if (player.isPassenger() || player.isSleeping()) return null;
        var seat = PokerSeating.squareSeat(0, seats);
        // Vanilla subtracts the rider's attachment offset when it places the passenger.
        var floor = Vec3.atBottomCenterOf(table).add(seat.x(), 0.02, seat.z());
        var carrier = new RelayChair(level, table, floor);
        var position = floor.add(player.getVehicleAttachmentPoint(carrier));
        carrier.setPos(position);
        var space = player.getBoundingBox().move(floor.subtract(player.position()));
        if (!level.noCollision(player, space)
                || !level.getEntitiesOfClass(Player.class, space, other -> other != player && !other.isSpectator()).isEmpty()) return null;
        // Cosmetic seats use model-space rotations, while carriers use Minecraft entity yaw.
        carrier.setYRot(180.0F - seat.yaw());
        if (!level.addFreshEntity(carrier) || !player.startRiding(carrier, true, false)) {
            carrier.discard();
            return null;
        }
        return carrier;
    }

    static RelayChair mountedAt(ServerPlayer player, ServerLevel level, BlockPos table) {
        return player.getVehicle() instanceof RelayChair chair && !chair.isRemoved()
                && chair.level() == level && chair.table.equals(table) ? chair : null;
    }

    void release() {
        ejectPassengers();
        discard();
    }

    @Override
    public void tick() {
        super.tick();
        if (!(getFirstPassenger() instanceof ServerPlayer player) || !player.isAlive()
                || player.level() != level() || !level().getBlockState(table).is(ModBlocks.RELAY_TABLE)
                || !level().noCollision(player, player.getBoundingBox())) {
            release();
        }
    }

    @Override public boolean shouldBeSaved() { return false; }
    @Override public boolean isPickable() { return false; }
    @Override protected boolean canAddPassenger(Entity passenger) { return getPassengers().isEmpty(); }

    @Override
    protected Vec3 getPassengerAttachmentPoint(Entity passenger, EntityDimensions dimensions, float scale) {
        return Vec3.ZERO;
    }
}
