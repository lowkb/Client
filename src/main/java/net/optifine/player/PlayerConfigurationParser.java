package net.optifine.player;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public final class PlayerConfigurationParser {
    private PlayerConfigurationParser() {}

    public static PlayerConfiguration parse(String playerName, String source) throws Exception {
        JsonElement parsed = new JsonParser().parse(source);
        if (!parsed.isJsonObject()) throw new IllegalArgumentException("Player config must be a JSON object");

        JsonArray items = parsed.getAsJsonObject().getAsJsonArray("items");
        List<PlayerItemModel> models = new ArrayList<>();
        if (items != null) {
            for (JsonElement element : items) {
                if (!element.isJsonObject()) continue;
                JsonObject item = element.getAsJsonObject();
                if (item.has("active") && !item.get("active").getAsBoolean()) continue;

                String type = string(item, "type", null);
                if (type == null || !type.matches("[A-Za-z0-9_./-]{1,128}")) continue;

                String modelPath = string(item, "model", "items/" + type + "/model.cfg");
                byte[] modelBytes = PlayerConfigurations.download(modelPath);
                JsonElement modelJson = new JsonParser().parse(new String(modelBytes, StandardCharsets.UTF_8));
                if (!modelJson.isJsonObject()) continue;

                PlayerItemModel model = PlayerItemParser.parseItemModel(modelJson.getAsJsonObject());
                if (!model.isUsePlayerTexture()) {
                    String texturePath = string(item, "texture", "items/" + type + "/users/" + playerName + ".png");
                    byte[] imageBytes = PlayerConfigurations.download(texturePath);
                    BufferedImage image = ImageIO.read(new ByteArrayInputStream(imageBytes));
                    if (image == null) throw new IllegalArgumentException("Unsupported Player Items texture: " + texturePath);
                    model.setTextureImage(image);
                }
                models.add(model);
            }
        }

        PlayerConfiguration configuration = new PlayerConfiguration();
        configuration.setModels(models);
        return configuration;
    }

    static List<PlayerItemModel> models(PlayerConfiguration configuration) {
        return configuration.getModels();
    }

    private static String string(JsonObject object, String key, String fallback) {
        JsonElement value = object.get(key);
        return value == null || value.isJsonNull() ? fallback : value.getAsString();
    }
}
