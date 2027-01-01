package me.adam.client.mixins;

import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.optifine.player.PlayerItemsLayer;
import net.optifine.player.PlayerCapeLayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerEntityRenderer.class)
abstract class PlayerEntityRendererMixin {
    @Inject(
            method = "<init>(Lnet/minecraft/client/render/entity/EntityRenderDispatcher;Z)V",
            at = @At("RETURN")
    )
    private void client$registerPlayerItemsLayer(EntityRenderDispatcher dispatcher, boolean slim, CallbackInfo ci) {
        PlayerItemsLayer.register((PlayerEntityRenderer) (Object) this);
        PlayerCapeLayer.register((PlayerEntityRenderer) (Object) this);
    }
}
