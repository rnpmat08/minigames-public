package io.github.rnpmat08.minigames.client.poker;

import net.minecraft.client.model.geom.ModelPart;

public final class PokerAvatarPoseChecks {
    private PokerAvatarPoseChecks() { }

    public static void verify() {
        for (boolean slim : new boolean[] {false, true}) {
            ModelPart avatar = PokerWorldScene.seatedModel(slim);
            checkClothing(avatar.getChild("left_arm"), "left_sleeve");
            checkClothing(avatar.getChild("right_arm"), "right_sleeve");
            checkClothing(avatar.getChild("left_leg"), "left_pants");
            checkClothing(avatar.getChild("right_leg"), "right_pants");
            var leg = avatar.getChild("left_leg");
            var rightLeg = avatar.getChild("right_leg");
            if (leg.yRot >= 0 || rightLeg.yRot <= 0 || Math.abs(leg.yRot + rightLeg.yRot) > 0.0001
                    || leg.zRot != 0 || rightLeg.zRot != 0) {
                throw new AssertionError("Seated legs must spread outward symmetrically");
            }
            double lowest = PokerWorldScene.AVATAR_ORIGIN - PokerWorldScene.AVATAR_SCALE / 16
                    * (leg.y + 12.25 * Math.abs(Math.cos(leg.xRot)) + 2.25 * Math.abs(Math.sin(leg.xRot)));
            if (lowest < PokerWorldScene.CUSHION_TOP || lowest - PokerWorldScene.CUSHION_TOP > 0.015) {
                throw new AssertionError("The seated legs should rest just above the cushion");
            }
        }
    }

    private static void checkClothing(ModelPart limb, String layerName) {
        ModelPart layer = limb.getChild(layerName);
        if (limb.xRot == 0 || !layer.storePose().equals(layer.getInitialPose())) {
            throw new AssertionError(layerName + " must inherit the limb pose without a second transform");
        }
    }
}
