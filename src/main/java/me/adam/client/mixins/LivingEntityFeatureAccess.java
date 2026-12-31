package me.adam.client.mixins;

import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.entity.feature.FeatureRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(LivingEntityRenderer.class)
public interface LivingEntityFeatureAccess {
    @Invoker("addFeature")
    @SuppressWarnings("rawtypes")
    boolean client$addFeature(FeatureRenderer feature);
}
