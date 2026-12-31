package me.adam.client.mixins;

import net.minecraft.client.model.ModelPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ModelPart.class)
public interface ModelPartAccessor {
    @Accessor("field_3932") float client$getPivotX();
    @Accessor("field_3933") float client$getPivotY();
    @Accessor("field_3934") float client$getPivotZ();
    @Accessor("field_3935") float client$getPitch();
    @Accessor("field_3936") float client$getYaw();
    @Accessor("field_3937") float client$getRoll();
}
