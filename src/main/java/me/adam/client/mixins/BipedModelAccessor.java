package me.adam.client.mixins;

import net.minecraft.client.model.ModelPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "net.minecraft.class_866")
public interface BipedModelAccessor {
    @Accessor("field_3781") ModelPart client$getHead();
    @Accessor("field_3783") ModelPart client$getBody();
    @Accessor("field_3784") ModelPart client$getRightArm();
    @Accessor("field_3785") ModelPart client$getLeftArm();
    @Accessor("field_3786") ModelPart client$getRightLeg();
    @Accessor("field_3787") ModelPart client$getLeftLeg();
}
