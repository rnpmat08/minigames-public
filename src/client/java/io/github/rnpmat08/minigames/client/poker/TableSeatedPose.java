package io.github.rnpmat08.minigames.client.poker;

import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.model.player.PlayerModel;

public final class TableSeatedPose {
    public static final RenderStateDataKey<Boolean> RELAY_RIDER = RenderStateDataKey.create();

    private TableSeatedPose() { }

    public static void legs(PlayerModel model) {
        float spread = (float) (Math.PI / 20);
        model.rightLeg.xRot = model.leftLeg.xRot = -(float) (Math.PI / 2);
        model.rightLeg.yRot = spread;
        model.leftLeg.yRot = -spread;
        model.rightLeg.zRot = model.leftLeg.zRot = 0;
    }
}
