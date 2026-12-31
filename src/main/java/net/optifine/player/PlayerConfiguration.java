package net.optifine.player;

import java.util.List;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.network.AbstractClientPlayerEntity;

public final class PlayerConfiguration {
    private volatile List<PlayerItemModel> models = List.of();
    private volatile boolean initialized;

    public void setModels(List<PlayerItemModel> models) {
        this.models = List.copyOf(models);
        this.initialized = true;
    }

    List<PlayerItemModel> getModels() {
        return models;
    }

    public boolean isInitialized() {
        return initialized;
    }

    public void render(PlayerEntityModel model, AbstractClientPlayerEntity player, float scale) {
        if (!initialized) return;
        for (PlayerItemModel item : models) item.render(model, player, scale);
    }
}
