package net.optifine.player;

import me.adam.client.mixins.MobEntityRendererAccessor;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.render.entity.feature.FeatureRenderer;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.entity.LivingEntity;

import java.lang.reflect.Method;
import java.util.List;

public final class PlayerItemsLayer implements FeatureRenderer<AbstractClientPlayerEntity> {
    private final PlayerEntityRenderer renderer;
    private final Method modelGetter;

    private PlayerItemsLayer(PlayerEntityRenderer renderer) {
        this.renderer = renderer;
        this.modelGetter = findModelGetter(renderer.getClass());
    }

    public static void register(PlayerEntityRenderer renderer) {
        @SuppressWarnings("unchecked")
        List<Object> features = ((MobEntityRendererAccessor) (Object) renderer).client$getFeatures();
        for (Object feature : features) {
            if (feature instanceof PlayerItemsLayer) return;
        }
        features.add(new PlayerItemsLayer(renderer));
    }

    @Override
    public void method_4105(LivingEntity entity, float limbSwing, float limbSwingAmount,
                            float tickDelta, float age, float headYaw, float headPitch, float scale) {
        if (!(entity instanceof AbstractClientPlayerEntity player) || player.isInvisible() || modelGetter == null) return;
        try {
            Object value = modelGetter.invoke(renderer);
            if (value instanceof PlayerEntityModel model) {
                org.lwjgl.opengl.GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
                PlayerConfigurations.renderPlayerItems(model, player, scale);
            }
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Could not obtain PlayerEntityModel for Player Items rendering", exception);
        }
    }

    @Override
    public boolean method_4106() {
        return false;
    }

    private static Method findModelGetter(Class<?> type) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            for (Method method : current.getDeclaredMethods()) {
                if (method.getParameterCount() == 0
                        && PlayerEntityModel.class.isAssignableFrom(method.getReturnType())) {
                    try {
                        method.setAccessible(true);
                        return method;
                    } catch (RuntimeException ignored) {
                        // Try another matching accessor.
                    }
                }
            }
        }
        return null;
    }
}
