package me.adam.client.mixins;

import net.minecraft.client.render.entity.MobEntityRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

@Mixin(MobEntityRenderer.class)
public interface MobEntityRendererAccessor {
    @Accessor("features")
    List<Object> client$getFeatures();
}
