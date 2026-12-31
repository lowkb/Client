package me.adam.client.mixins;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

/*
 * The feature list is declared on the intermediary superclass class_1154
 * (the 1.8.9 living-entity renderer base), inherited by PlayerEntityRenderer.
 */
@Mixin(targets = "net.minecraft.class_1154")
public interface MobEntityRendererAccessor {
    @Accessor("field_4898")
    List<Object> client$getFeatures();
}
