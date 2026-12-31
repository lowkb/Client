package me.adam.client.mixins;

import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.optifine.player.PlayerItemsLayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerEntityRenderer.class)
abstract class PlayerEntityRendererMixin {
    @Inject(method = "<init>", at = @At("TAIL"))
    private void client$registerPlayerItemsLayer(CallbackInfo ci) {
        PlayerItemsLayer.register((PlayerEntityRenderer) (Object) this);
    }
}
