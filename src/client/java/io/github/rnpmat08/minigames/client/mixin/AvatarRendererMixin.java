package io.github.rnpmat08.minigames.client.mixin;

import io.github.rnpmat08.minigames.client.poker.TableSeatedPose;
import io.github.rnpmat08.minigames.menu.RelayChair;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AvatarRenderer.class)
abstract class AvatarRendererMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V",
            at = @At("RETURN"))
    private void minigames$extractRelaySeat(Avatar avatar, AvatarRenderState state, float partialTick, CallbackInfo ci) {
        var chair = avatar.getVehicle();
        boolean seated = RelayChair.isCarrier(chair);
        state.setData(TableSeatedPose.RELAY_RIDER, seated);
        if (seated) {
            state.bodyRot = chair.getYRot();
            // A periodic response keeps the head continuous when the view crosses behind the chair.
            float headYaw = net.minecraft.util.Mth.rotLerp(partialTick, avatar.yHeadRotO, avatar.yHeadRot);
            state.yRot = 75.0F * (float) Math.sin(Math.toRadians(headYaw - state.bodyRot));
        }
    }
}
