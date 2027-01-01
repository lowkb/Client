package me.adam.client.mixins;

import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.entity.feature.CapeFeatureRenderer;
import net.optifine.player.PlayerCapeManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(CapeFeatureRenderer.class)
abstract class CapeFeatureRendererMixin {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void client$replaceVanillaCape(AbstractClientPlayerEntity player,
                                           float limbAngle, float limbDistance, float tickDelta,
                                           float age, float headYaw, float headPitch, float scale,
                                           CallbackInfo ci) {
        if (PlayerCapeManager.shouldOverrideVanilla(player)) {
            ci.cancel();
        }
    }
}