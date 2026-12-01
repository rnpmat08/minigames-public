package io.github.rnpmat08.minigames.client.poker;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import io.github.rnpmat08.minigames.block.ModBlocks;
import io.github.rnpmat08.minigames.game.poker.PokerSeating;
import io.github.rnpmat08.minigames.menu.PokerPresentation;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;

/** Cosmetic render submissions only. Vanilla interaction, pathing and table occupancy are untouched. */
public final class PokerWorldScene {
    static final float AVATAR_SCALE = 0.82f;
    static final float CUSHION_TOP = 0.59f;
    // Vanilla legs pivot at 12 model units and their outer layer extends 2.25 units below that when seated.
    static final float AVATAR_ORIGIN = CUSHION_TOP + (12f + 2.25f) * AVATAR_SCALE / 16f + 0.005f;
    private static final RenderStateDataKey<List<Table>> TABLES = RenderStateDataKey.create();
    private static final Identifier DECOR = Identifier.withDefaultNamespace("textures/block/white_concrete.png");
    private static final int WOOD = 0xff754735, TRIM = 0xffad7650, CUSHION = 0xff662c38,
            CREAM = 0xffefe3ca, BLUE = 0xff293857, RED = 0xffb93649, GOLD = 0xffd99a3c;
    private static List<PokerPresentation.Scene> nearby = List.of();
    private static List<PokerPresentation.Scene> relayNearby = List.of();
    private static ClientLevel sceneLevel;
    private static int lastUpdate;
    private static int lastRelayUpdate;
    private static final ModelPart CLASSIC = seatedModel(false);
    private static final ModelPart SLIM = seatedModel(true);

    private record Person(PokerSeating.Seat seat, SkinLibrary.Appearance appearance, String label) { }
    private record Table(double x, double y, double z, float yaw, int light, List<Person> people, boolean poker) { }

    private PokerWorldScene() { }

    public static void receive(Minecraft client, PokerPresentation.Scenes scenes) {
        if (client.level == null || !client.level.dimension().identifier().equals(scenes.dimension())) return;
        if (sceneLevel != client.level) clear();
        sceneLevel = client.level;
        nearby = scenes.tables();
        lastUpdate = 0;
    }

    public static void receiveRelay(Minecraft client, PokerPresentation.Scenes scenes) {
        if (client.level == null || !client.level.dimension().identifier().equals(scenes.dimension())) return;
        if (sceneLevel != client.level) clear();
        sceneLevel = client.level;
        relayNearby = scenes.tables();
        lastRelayUpdate = 0;
    }

    public static void tick(Minecraft client) {
        if (sceneLevel != client.level) clear();
        if (++lastUpdate > 40) nearby = List.of();
        if (++lastRelayUpdate > 40) relayNearby = List.of();
    }

    public static void clear() {
        nearby = List.of();
        relayNearby = List.of();
        sceneLevel = null;
        lastUpdate = 0;
        lastRelayUpdate = 0;
    }

    public static void extract(LevelExtractionContext context) {
        var level = context.level();
        if (level != sceneLevel || (nearby.isEmpty() && relayNearby.isEmpty())) {
            context.levelState().setData(TABLES, List.of());
            return;
        }
        var client = Minecraft.getInstance();
        var tables = new ArrayList<Table>();
        extractTables(tables, client, level, nearby, true);
        extractTables(tables, client, level, relayNearby, false);
        context.levelState().setData(TABLES, List.copyOf(tables));
    }

    private static void extractTables(List<Table> tables, Minecraft client, ClientLevel level,
                                      List<PokerPresentation.Scene> scenes, boolean poker) {
        for (var entry : scenes) {
            var anchor = entry.anchor();
            if (poker ? !ModBlocks.POKER_TABLE.isLoadedComplete(level, anchor)
                    : !level.hasChunk(anchor.getX() >> 4, anchor.getZ() >> 4)
                    || !level.getBlockState(anchor).is(ModBlocks.RELAY_TABLE)) continue;
            var facing = poker ? level.getBlockState(anchor).getValue(HorizontalDirectionalBlock.FACING) : Direction.SOUTH;
            double x = anchor.getX() + 0.5 + (poker ? 0.5 * facing.getStepX() : 0);
            double z = anchor.getZ() + 0.5 + (poker ? 0.5 * facing.getStepZ() : 0);
            double y = anchor.getY();
            int count = 1 + entry.bots().size();
            if (count < 2 || count > 4) continue;
            var people = new ArrayList<Person>(count);
            for (int i = 0; i < count; i++) {
                var seat = poker ? PokerSeating.seat(i, count) : PokerSeating.squareSeat(i, count);
                var position = BlockPos.containing(x + seat.x() * facing.getStepZ() + seat.z() * facing.getStepX(), y + 0.5,
                        z - seat.x() * facing.getStepX() + seat.z() * facing.getStepZ());
                if (!level.hasChunk(position.getX() >> 4, position.getZ() >> 4) || level.getBlockState(position).isSolidRender()
                        || level.getBlockState(position.above()).isSolidRender()) continue;
                var appearance = i == 0 ? poker ? SkinLibrary.player(client, entry.owner()) : null
                        : SkinLibrary.bot(client, entry.bots().get(i - 1));
                people.add(new Person(seat, appearance, i == 0 || poker ? "" : entry.bots().get(i - 1).name()));
            }
            tables.add(new Table(x, y, z, -facing.toYRot(), LevelRenderer.getLightCoords(level, anchor.above()), List.copyOf(people), poker));
        }
    }

    public static void submit(LevelRenderContext context) {
        var tables = context.levelState().getData(TABLES);
        if (tables == null || tables.isEmpty()) return;
        var camera = context.levelState().cameraRenderState.pos;
        var pose = context.poseStack();
        var collector = context.submitNodeCollector();
        var decor = RenderTypes.entitySolid(DECOR);
        for (var table : tables) {
            pose.pushPose();
            pose.translate(table.x - camera.x, table.y - camera.y, table.z - camera.z);
            pose.mulPose(Axis.YP.rotationDegrees(table.yaw));
            if (table.poker) collector.submitCustomGeometry(pose, decor, (matrix, out) -> tabletop(matrix, out, table.light));
            for (var person : table.people) {
                pose.pushPose();
                pose.translate(person.seat.x(), 0, person.seat.z());
                pose.mulPose(Axis.YP.rotationDegrees(person.seat.yaw()));
                collector.submitCustomGeometry(pose, decor, (matrix, out) -> chair(matrix, out, table.light));
                if (person.appearance == null) {
                    pose.popPose();
                    continue;
                }
                double distance = camera.distanceToSqr(table.x, table.y, table.z);
                if (!person.label.isEmpty() && distance < 64) {
                    collector.submitNameTag(pose, new Vec3(0, 1.8, 0), 0, Component.literal(person.label),
                            false, table.light, distance, context.levelState().cameraRenderState);
                }
                pose.translate(0, AVATAR_ORIGIN, 0);
                pose.scale(-AVATAR_SCALE, -AVATAR_SCALE, AVATAR_SCALE);
                collector.submitModelPart(person.appearance.slim() ? SLIM : CLASSIC, pose,
                        RenderTypes.entityCutout(person.appearance.texture()), table.light, OverlayTexture.NO_OVERLAY, null);
                pose.popPose();
            }
            pose.popPose();
        }
    }

    static ModelPart seatedModel(boolean slim) {
        ModelPart root = LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, slim), 64, 64).bakeRoot();
        var model = new PlayerModel(root, slim);
        TableSeatedPose.legs(model);
        model.rightArm.xRot = -0.52f;
        model.leftArm.xRot = -0.81f;
        model.head.xRot = 0.10f;
        // Vanilla's clothing layers are children of the limbs and inherit their pose.
        return root;
    }

    private static void chair(PoseStack.Pose pose, VertexConsumer out, int light) {
        for (float x : new float[] {-0.28f, 0.21f}) {
            box(pose, out, light, WOOD, x, 0, -0.28f, x + 0.07f, 0.51f, -0.21f);
            box(pose, out, light, WOOD, x, 0, 0.21f, x + 0.07f, 1.08f, 0.28f);
        }
        box(pose, out, light, TRIM, -0.30f, 0.46f, -0.30f, 0.30f, 0.53f, 0.29f);
        box(pose, out, light, CUSHION, -0.27f, 0.53f, -0.26f, 0.27f, CUSHION_TOP, 0.23f);
        box(pose, out, light, TRIM, -0.29f, 1.04f, 0.20f, 0.29f, 1.11f, 0.29f);
        box(pose, out, light, CUSHION, -0.23f, 0.75f, 0.21f, 0.23f, 1.04f, 0.28f);
    }

    private static void tabletop(PoseStack.Pose pose, VertexConsumer out, int light) {
        float y = 15f / 16 + 0.002f;
        for (int card = 0; card < 3; card++) {
            float z = -0.29f + card * 0.19f;
            box(pose, out, light, CREAM, -0.17f, y, z, 0.03f, y + 0.009f, z + 0.14f);
            top(pose, out, light, BLUE, -0.155f, y + 0.016f, z + 0.015f, 0.015f, z + 0.125f);
            top(pose, out, light, CREAM, -0.09f, y + 0.022f, z + 0.052f, -0.05f, z + 0.087f);
        }
        for (int pile = 0; pile < 3; pile++) {
            float z = -0.24f + pile * 0.18f;
            for (int chip = 0; chip <= pile + 2; chip++) {
                float bottom = y + 0.022f * chip;
                chip(pose, out, light, chip % 2 == 0 ? pile == 2 ? GOLD : RED : CREAM, 0.22f, bottom, z);
            }
        }
    }

    private static void chip(PoseStack.Pose pose, VertexConsumer out, int light, int color, float x, float y, float z) {
        float radius = 0.058f, height = y + 0.022f;
        for (int side = 0; side < 8; side++) {
            double a = side * Math.PI / 4, b = (side + 1) * Math.PI / 4;
            float dx = (float) Math.cos(a), dz = (float) Math.sin(a);
            float ex = (float) Math.cos(b), ez = (float) Math.sin(b);
            float x0 = x + dx * radius, z0 = z + dz * radius, x1 = x + ex * radius, z1 = z + ez * radius;
            float nx = (float) Math.cos((a + b) / 2), nz = (float) Math.sin((a + b) / 2);
            quad(pose, out, light, color, nx, 0, nz, x1,y,z1, x0,y,z0, x0,height,z0, x1,height,z1);
            quad(pose, out, light, color, 0, 1, 0, x,height,z, x1,height,z1, x0,height,z0, x,height,z);
        }
    }

    private static void top(PoseStack.Pose pose, VertexConsumer out, int light, int color,
                            float x0, float y, float z0, float x1, float z1) {
        quad(pose, out, light, color, 0, 1, 0, x0,y,z1, x1,y,z1, x1,y,z0, x0,y,z0);
    }

    private static void box(PoseStack.Pose pose, VertexConsumer out, int light, int color,
                            float x0, float y0, float z0, float x1, float y1, float z1) {
        quad(pose, out, light, color, 0, 1, 0, x0,y1,z1, x1,y1,z1, x1,y1,z0, x0,y1,z0);
        quad(pose, out, light, color, 0,-1, 0, x0,y0,z0, x1,y0,z0, x1,y0,z1, x0,y0,z1);
        quad(pose, out, light, color, 0, 0, 1, x0,y0,z1, x1,y0,z1, x1,y1,z1, x0,y1,z1);
        quad(pose, out, light, color, 0, 0,-1, x1,y0,z0, x0,y0,z0, x0,y1,z0, x1,y1,z0);
        quad(pose, out, light, color, 1, 0, 0, x1,y0,z1, x1,y0,z0, x1,y1,z0, x1,y1,z1);
        quad(pose, out, light, color,-1, 0, 0, x0,y0,z0, x0,y0,z1, x0,y1,z1, x0,y1,z0);
    }

    private static void quad(PoseStack.Pose pose, VertexConsumer out, int light, int color,
                             float nx, float ny, float nz, float... coordinates) {
        for (int i = 0; i < coordinates.length; i += 3) {
            out.addVertex(pose, coordinates[i], coordinates[i + 1], coordinates[i + 2])
                    .setColor(color).setUv(0.5f, 0.5f).setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(light).setNormal(pose, nx, ny, nz);
        }
    }
}
