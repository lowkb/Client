package net.optifine.player;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public final class PlayerConfigurationParser {
    private static final Logger LOGGER = LogManager.getLogger("Client/PlayerItems");
    private static final Pattern VALID_TYPE = Pattern.compile("[A-Za-z0-9_.-]{1,128}");

    private PlayerConfigurationParser() {
    }

    public static PlayerConfiguration parse(String playerName, String source) {
        JsonElement parsed = new JsonParser().parse(source);
        if (!parsed.isJsonObject()) {
            throw new IllegalArgumentException("Player configuration must be a JSON object");
        }

        JsonElement itemsElement = parsed.getAsJsonObject().get("items");
        List<PlayerItemModel> models = new ArrayList<>();
        if (itemsElement != null && !itemsElement.isJsonNull()) {
            if (!itemsElement.isJsonArray()) {
                throw new IllegalArgumentException("Player configuration items must be an array");
            }

            JsonArray items = itemsElement.getAsJsonArray();
            for (JsonElement element : items) {
                if (element == null || !element.isJsonObject()) {
                    continue;
                }

                try {
                    parseItem(playerName, element.getAsJsonObject(), models);
                } catch (Exception exception) {
                    // A broken cosmetic must not prevent the player's other items loading.
                    LOGGER.warn("Skipping invalid Player Item for {}: {}", playerName, exception.toString());
                }
            }
        }

        PlayerConfiguration configuration = new PlayerConfiguration();
        configuration.setModels(models);
        return configuration;
    }

    static List<PlayerItemModel> models(PlayerConfiguration configuration) {
        return configuration.getModels();
    }

    private static void parseItem(String playerName, JsonObject item, List<PlayerItemModel> models) throws Exception {
        if (!bool(item, "active", true)) {
            return;
        }

        String type = string(item, "type", null);
        if (type == null || !VALID_TYPE.matcher(type).matches() || type.equals(".") || type.equals("..")) {
            LOGGER.warn("Ignoring Player Item with invalid type for {}", playerName);
            return;
        }

        String modelPath = string(item, "model", "items/" + type + "/model.cfg");
        if (!PlayerConfigurations.isValidRelativePath(modelPath)) {
            throw new IllegalArgumentException("Invalid model path: " + modelPath);
        }

        byte[] modelBytes = PlayerConfigurations.download(modelPath);
        JsonElement modelJson = new JsonParser().parse(new String(modelBytes, StandardCharsets.UTF_8));
        if (!modelJson.isJsonObject()) {
            throw new IllegalArgumentException("Player Item model must be a JSON object: " + modelPath);
        }

        String attachTo = string(item, "attachTo", "body");
        PlayerItemModel model = PlayerItemParser.parseItemModel(modelJson.getAsJsonObject(), attachTo);
        if (!model.isUsePlayerTexture()) {
            String texturePath = string(item, "texture", "cosmetics/" + attachTo + "/" + type + "/texture.png");
            if (!PlayerConfigurations.isValidRelativePath(texturePath)) {
                throw new IllegalArgumentException("Invalid texture path: " + texturePath);
            }

            try {
                byte[] imageBytes = PlayerConfigurations.download(texturePath);
                BufferedImage image = ImageIO.read(new ByteArrayInputStream(imageBytes));
                if (image != null) {
                    model.setTextureImage(image);
                } else {
                    LOGGER.warn("Unsupported Player Items texture {}, using red wool fallback", texturePath);
                }
            } catch (Exception exception) {
                // OptiFine uses its missing-texture wool when the item's texture is unavailable.
                LOGGER.warn("Could not load Player Items texture {}, using red wool fallback: {}",
                        texturePath, exception.toString());
            }
        }

        models.add(model);
    }

    private static String string(JsonObject object, String key, String fallback) {
        JsonElement value = object.get(key);
        return value == null || value.isJsonNull() ? fallback : value.getAsString();
    }

    private static boolean bool(JsonObject object, String key, boolean fallback) {
        JsonElement value = object.get(key);
        return value == null || value.isJsonNull() ? fallback : value.getAsBoolean();
    }
}