package net.optifine.player;

import me.adam.client.mixins.LivingEntityFeatureAccess;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.render.entity.feature.FeatureRenderer;

public final class PlayerCapeLayer implements FeatureRenderer<AbstractClientPlayerEntity> {
    private PlayerCapeLayer() {
    }

    public static void register(PlayerEntityRenderer renderer) {
        boolean added = ((LivingEntityFeatureAccess) (Object) renderer)
                .client$addFeature(new PlayerCapeLayer());
        if (!added) {
            throw new IllegalStateException("Could not register custom Player Cape feature");
        }
    }

    @Override
    public void render(AbstractClientPlayerEntity player, float limbAngle, float limbDistance,
                       float tickDelta, float age, float headYaw, float headPitch, float scale) {
        PlayerCapeManager.render(player, tickDelta, scale);
    }

    @Override
    public boolean combineTextures() {
        return false;
    }
}