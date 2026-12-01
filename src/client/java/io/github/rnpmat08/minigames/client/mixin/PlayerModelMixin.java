package io.github.rnpmat08.minigames.client.mixin;

import io.github.rnpmat08.minigames.client.poker.TableSeatedPose;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerModel.class)
abstract class PlayerModelMixin {
    @Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;)V", at = @At("RETURN"))
    private void minigames$poseRelayRider(AvatarRenderState state, CallbackInfo ci) {
        if (Boolean.TRUE.equals(state.getData(TableSeatedPose.RELAY_RIDER))) {
            TableSeatedPose.legs((PlayerModel) (Object) this);
        }
    }
}
