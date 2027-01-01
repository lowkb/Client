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
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

public final class PlayerConfigurationParser {
    private static final Logger LOGGER = LogManager.getLogger("Client/PlayerItems");
    private static final Pattern VALID_TYPE = Pattern.compile("[A-Za-z0-9_.-]{1,128}");
    private static final String COSMETIC_CATALOG = "cosmetics/catalog.json";

    private PlayerConfigurationParser() {
    }

    public static PlayerConfiguration parse(String playerName, String source) {
        JsonElement parsed = new JsonParser().parse(source);
        if (!parsed.isJsonObject()) {
            throw new IllegalArgumentException("Player configuration must be a JSON object");
        }

        JsonObject configurationJson = parsed.getAsJsonObject();
        List<PlayerItemModel> models = new ArrayList<>();
        parseLegacyItems(playerName, configurationJson.get("items"), models);

        JsonElement cosmeticsElement = configurationJson.get("cosmetics");
        if (cosmeticsElement != null && !cosmeticsElement.isJsonNull()) {
            if (!cosmeticsElement.isJsonArray()) {
                throw new IllegalArgumentException("Player configuration cosmetics must be an array");
            }

            Map<String, Map<String, CosmeticDefinition>> catalog = loadCosmeticCatalog(playerName);
            for (JsonElement element : cosmeticsElement.getAsJsonArray()) {
                if (element == null || !element.isJsonObject()) {
                    continue;
                }

                try {
                    parseCosmetic(playerName, element.getAsJsonObject(), catalog, models);
                } catch (Exception exception) {
                    LOGGER.warn("Skipping invalid cosmetic for {}: {}", playerName, exception.toString());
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

    private static void parseLegacyItems(String playerName, JsonElement itemsElement,
                                         List<PlayerItemModel> models) {
        if (itemsElement == null || itemsElement.isJsonNull()) {
            return;
        }
        if (!itemsElement.isJsonArray()) {
            throw new IllegalArgumentException("Player configuration items must be an array");
        }

        for (JsonElement element : itemsElement.getAsJsonArray()) {
            if (element == null || !element.isJsonObject()) {
                continue;
            }

            try {
                parseItem(playerName, element.getAsJsonObject(), models);
            } catch (Exception exception) {
                // A broken legacy cosmetic must not prevent other cosmetics loading.
                LOGGER.warn("Skipping invalid Player Item for {}: {}", playerName, exception.toString());
            }
        }
    }

    private static Map<String, Map<String, CosmeticDefinition>> loadCosmeticCatalog(String playerName) {
        Map<String, Map<String, CosmeticDefinition>> catalog = new HashMap<>();
        try {
            byte[] data = PlayerConfigurations.download(COSMETIC_CATALOG);
            JsonElement root = new JsonParser().parse(new String(data, StandardCharsets.UTF_8));
            if (!root.isJsonObject()) {
                throw new IllegalArgumentException("Cosmetic catalog must be a JSON object");
            }

            JsonElement categoriesElement = root.getAsJsonObject().get("categories");
            if (categoriesElement == null || !categoriesElement.isJsonArray()) {
                throw new IllegalArgumentException("Cosmetic catalog is missing categories[]");
            }

            for (JsonElement categoryElement : categoriesElement.getAsJsonArray()) {
                if (categoryElement == null || !categoryElement.isJsonObject()) {
                    continue;
                }

                JsonObject categoryObject = categoryElement.getAsJsonObject();
                String categoryId = string(categoryObject, "id", null);
                if (!validId(categoryId)) {
                    LOGGER.warn("Ignoring invalid cosmetic category in catalog");
                    continue;
                }

                JsonElement cosmeticsElement = categoryObject.get("cosmetics");
                if (cosmeticsElement == null || !cosmeticsElement.isJsonArray()) {
                    continue;
                }

                Map<String, CosmeticDefinition> definitions = catalog.computeIfAbsent(
                        categoryId, ignored -> new HashMap<>());

                for (JsonElement cosmeticElement : cosmeticsElement.getAsJsonArray()) {
                    if (cosmeticElement == null || !cosmeticElement.isJsonObject()) {
                        continue;
                    }

                    JsonObject cosmeticObject = cosmeticElement.getAsJsonObject();
                    String type = string(cosmeticObject, "id", null);
                    String modelPath = string(cosmeticObject, "model", null);
                    String texturePath = string(cosmeticObject, "texture", null);
                    if (!validId(type) || modelPath == null
                            || !PlayerConfigurations.isValidRelativePath(modelPath)) {
                        LOGGER.warn("Ignoring invalid cosmetic definition in category '{}'", categoryId);
                        continue;
                    }
                    if (texturePath != null && !PlayerConfigurations.isValidRelativePath(texturePath)) {
                        LOGGER.warn("Ignoring cosmetic '{}' with an invalid texture path", type);
                        continue;
                    }

                    definitions.put(type, new CosmeticDefinition(modelPath, texturePath));
                }
            }
        } catch (Exception exception) {
            LOGGER.warn("Could not load cosmetic catalog for {}: {}", playerName, exception.toString());
        }
        return catalog;
    }

    private static void parseCosmetic(String playerName, JsonObject item,
                                      Map<String, Map<String, CosmeticDefinition>> catalog,
                                      List<PlayerItemModel> models) throws Exception {
        if (!bool(item, "active", true)) {
            return;
        }

        String category = string(item, "category", null);
        String type = string(item, "type", null);
        if (!validId(category) || !validId(type)) {
            throw new IllegalArgumentException("Cosmetic requires valid category and type identifiers");
        }
        if (!isPlayerSlot(category)) {
            throw new IllegalArgumentException("Unsupported cosmetic category: " + category);
        }

        Map<String, CosmeticDefinition> categoryDefinitions = catalog.get(category);
        CosmeticDefinition definition = categoryDefinitions == null ? null : categoryDefinitions.get(type);

        // Explicit paths are supported for development; production cosmetics should use catalog.json.
        String modelPath = string(item, "model", definition == null ? null : definition.modelPath);
        String texturePath = string(item, "texture", definition == null ? null : definition.texturePath);
        if (modelPath == null || !PlayerConfigurations.isValidRelativePath(modelPath)) {
            throw new IllegalArgumentException("Cosmetic '" + category + "/" + type
                    + "' is not registered in " + COSMETIC_CATALOG);
        }

        byte[] modelBytes = PlayerConfigurations.download(modelPath);
        JsonElement modelJson = new JsonParser().parse(new String(modelBytes, StandardCharsets.UTF_8));
        if (!modelJson.isJsonObject()) {
            throw new IllegalArgumentException("CEM model must be a JSON object: " + modelPath);
        }

        String parentPart = category;
        PlayerItemParser.CemModel cemModel = PlayerItemParser.parseCemModel(
                modelJson.getAsJsonObject(),
                false,
                parentPart,
                reference -> {
                    String partPath = resolveCemReference(modelPath, reference, ".jpm");
                    byte[] partBytes = PlayerConfigurations.download(partPath);
                    JsonElement partJson = new JsonParser().parse(new String(partBytes, StandardCharsets.UTF_8));
                    if (!partJson.isJsonObject()) {
                        throw new IllegalArgumentException("CEM part model must be a JSON object: " + partPath);
                    }
                    return partJson.getAsJsonObject();
                }
        );

        if (texturePath == null && cemModel.texture != null && !cemModel.texture.isBlank()) {
            texturePath = resolveCemReference(modelPath, cemModel.texture, ".png");
        }

        if (texturePath != null) {
            if (!PlayerConfigurations.isValidRelativePath(texturePath)) {
                throw new IllegalArgumentException("Invalid cosmetic texture path: " + texturePath);
            }

            byte[] imageBytes = PlayerConfigurations.download(texturePath);
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(imageBytes));
            if (image == null) {
                throw new IllegalArgumentException("Unsupported cosmetic texture: " + texturePath);
            }
            cemModel.model.setTextureImage(image);
        } else {
            LOGGER.warn("Cosmetic '{} / {}' has no texture configured; using missing-texture fallback",
                    category, type);
        }

        models.add(cemModel.model);
    }

    private static String resolveCemReference(String modelPath, String reference, String defaultExtension) {
        if (reference == null || reference.isBlank()) {
            throw new IllegalArgumentException("Empty CEM resource reference");
        }

        String value = reference.trim().replace('\\', '/');
        if (value.startsWith("~/") || value.contains(":") || value.startsWith("/")) {
            throw new IllegalArgumentException("Unsupported absolute CEM resource reference: " + reference);
        }
        while (value.startsWith("./")) {
            value = value.substring(2);
        }

        int dot = value.lastIndexOf('.');
        int slash = value.lastIndexOf('/');
        if (dot <= slash) {
            value += defaultExtension;
        }

        String resolved;
        if (value.startsWith("cosmetics/") || value.startsWith("items/")) {
            resolved = value;
        } else {
            int parent = modelPath.lastIndexOf('/');
            String directory = parent < 0 ? "" : modelPath.substring(0, parent + 1);
            resolved = directory + value;
        }

        if (!PlayerConfigurations.isValidRelativePath(resolved)) {
            throw new IllegalArgumentException("Invalid relative CEM resource path: " + reference);
        }
        return resolved;
    }

    private static boolean isPlayerSlot(String category) {
        return switch (category) {
            case "head", "body", "leftArm", "rightArm", "leftLeg", "rightLeg", "cape" -> true;
            default -> false;
        };
    }

    private static boolean validId(String value) {
        return value != null && VALID_TYPE.matcher(value).matches()
                && !value.equals(".") && !value.equals("..");
    }

    private static void parseItem(String playerName, JsonObject item, List<PlayerItemModel> models) throws Exception {
        if (!bool(item, "active", true)) {
            return;
        }

        String type = string(item, "type", null);
        if (!validId(type)) {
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
                // Preserve the previous Player Items behavior for missing legacy textures.
                LOGGER.warn("Could not load Player Items texture {}, using red wool fallback: {}",
                        texturePath, exception.toString());
            }
        }

        models.add(model);
    }

    private static String string(JsonObject object, String key, String fallback) {
        JsonElement value = object.get(key);
        if (value == null || value.isJsonNull()) {
            return fallback;
        }
        if (!value.isJsonPrimitive()) {
            throw new IllegalArgumentException("Expected string for '" + key + "'");
        }
        return value.getAsString();
    }

    private static boolean bool(JsonObject object, String key, boolean fallback) {
        JsonElement value = object.get(key);
        if (value == null || value.isJsonNull()) {
            return fallback;
        }
        if (!value.isJsonPrimitive()) {
            throw new IllegalArgumentException("Expected boolean for '" + key + "'");
        }
        return value.getAsBoolean();
    }

    private static final class CosmeticDefinition {
        final String modelPath;
        final String texturePath;

        CosmeticDefinition(String modelPath, String texturePath) {
            this.modelPath = modelPath;
            this.texturePath = texturePath;
        }
    }
}
