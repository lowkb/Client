package net.optifine.player;

import me.adam.client.mixins.LivingEntityFeatureAccess;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.render.entity.feature.FeatureRenderer;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import org.lwjgl.opengl.GL11;

public final class PlayerItemsLayer implements FeatureRenderer<AbstractClientPlayerEntity> {
    private final PlayerEntityRenderer renderer;

    private PlayerItemsLayer(PlayerEntityRenderer renderer) {
        this.renderer = renderer;
    }

    public static void register(PlayerEntityRenderer renderer) {
        boolean added = ((LivingEntityFeatureAccess) (Object) renderer)
                .client$addFeature(new PlayerItemsLayer(renderer));
        if (!added) {
            throw new IllegalStateException("Could not register OptiFine Player Items feature on PlayerEntityRenderer");
        }
    }

    @Override
    public void render(AbstractClientPlayerEntity player, float limbAngle, float limbDistance, float tickDelta,
                       float age, float headYaw, float headPitch, float scale) {
        if (player.isInvisible()) return;
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        PlayerEntityModel model = renderer.getModel();
        PlayerConfigurations.renderPlayerItems(model, player, scale);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    @Override
    public boolean combineTextures() {
        return false;
    }
}
