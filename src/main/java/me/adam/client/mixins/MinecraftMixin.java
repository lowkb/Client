package me.adam.client.mixins;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import me.adam.client.Client;
import net.minecraft.client.MinecraftClient;

@Mixin(MinecraftClient.class)
abstract class MinecraftMixin {

     @Inject(method = "initializeGame", at = @At("TAIL"))
     @SuppressWarnings("unused")
    private void Client$start(CallbackInfo ci) {
        Client.start((MinecraftClient) (Object) this);
    }
}