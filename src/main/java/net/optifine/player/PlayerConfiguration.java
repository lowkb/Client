package net.optifine.player;

import java.util.List;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.network.AbstractClientPlayerEntity;

public final class PlayerConfiguration {
    private volatile List<PlayerItemModel> models = List.of();
    private volatile boolean initialized;

    public void setModels(List<PlayerItemModel> models) {
        List<PlayerItemModel> replacement = List.copyOf(models);
        List<PlayerItemModel> previous = this.models;
        this.models = replacement;
        this.initialized = true;
        for (PlayerItemModel model : previous) {
            model.dispose();
        }
    }

    List<PlayerItemModel> getModels() {
        return models;
    }

    public boolean isInitialized() {
        return initialized;
    }

    void dispose() {
        for (PlayerItemModel model : models) {
            model.dispose();
        }
        models = List.of();
    }

    public void render(PlayerEntityModel model, AbstractClientPlayerEntity player, float scale) {
        if (!initialized) {
            return;
        }
        for (PlayerItemModel item : models) {
            item.render(model, player, scale);
        }
    }
}