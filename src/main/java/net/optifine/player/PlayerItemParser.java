package net.optifine.player;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class PlayerItemParser {
    private static final Logger LOGGER = LogManager.getLogger("Client/PlayerItems");

    private PlayerItemParser() {
    }

    public static PlayerItemModel parseItemModel(JsonObject object) {
        return parseItemModel(object, "body");
    }

    public static PlayerItemModel parseItemModel(JsonObject object, String defaultAttachTo) {
        if (!"PlayerItem".equals(string(object, "type", null))) {
            throw new IllegalArgumentException("Expected PlayerItem model type");
        }

        int[] textureSize = intArray(object.get("textureSize"), 2, null);
        if (textureSize == null || textureSize[0] <= 0 || textureSize[1] <= 0) {
            throw new IllegalArgumentException("PlayerItem requires a valid textureSize[width, height]");
        }

        boolean usePlayerTexture = bool(object, "usePlayerTexture", false);
        JsonElement modelsElement = object.get("models");
        if (modelsElement == null || !modelsElement.isJsonArray()) {
            throw new IllegalArgumentException("PlayerItem model is missing models[]");
        }

        Map<String, JsonObject> bases = new HashMap<>();
        List<ModelNode> roots = new ArrayList<>();
        JsonArray models = modelsElement.getAsJsonArray();

        for (JsonElement element : models) {
            if (element == null || !element.isJsonObject()) {
                continue;
            }

            JsonObject source = element.getAsJsonObject();
            JsonObject model = mergeBase(source, bases);
            if (model == null) {
                continue;
            }

            String id = string(model, "id", null);
            if (id != null && !id.isBlank() && !bases.containsKey(id)) {
                bases.put(id, copy(model));
            }

            ModelNode root = parseItemRenderer(model, defaultAttachTo);
            if (root != null) {
                roots.add(root);
            }
        }

        return new PlayerItemModel(textureSize[0], textureSize[1], usePlayerTexture, roots);
    }

    /**
     * Parses an OptiFine CEM entity model and adapts its entity parts to player
     * model anchors. CEM models are rendered additively because this code runs
     * as a player feature layer, not as a replacement entity renderer.
     */
    static CemModel parseCemModel(JsonObject object, boolean usePlayerTexture,
                                  String defaultPart, CemPartResolver resolver) throws Exception {
        int[] textureSize = intArray(object.get("textureSize"), 2, null);
        boolean hasRootTextureSize = textureSize != null;
        if (textureSize == null) {
            textureSize = new int[]{64, 32};
        }
        if (textureSize[0] <= 0 || textureSize[1] <= 0) {
            throw new IllegalArgumentException("CEM textureSize must contain positive dimensions");
        }

        JsonElement modelsElement = object.get("models");
        if (modelsElement == null || !modelsElement.isJsonArray()) {
            throw new IllegalArgumentException("CEM JEM is missing models[]");
        }

        Map<String, JsonObject> bases = new HashMap<>();
        List<ModelNode> roots = new ArrayList<>();
        String texture = string(object, "texture", null);

        for (JsonElement element : modelsElement.getAsJsonArray()) {
            if (element == null || !element.isJsonObject()) {
                throw new IllegalArgumentException("Invalid CEM model entry");
            }

            JsonObject model = mergeCemModel(element.getAsJsonObject(), bases, resolver);
            if (model == null) {
                continue;
            }

            if (!hasRootTextureSize) {
                int[] partTextureSize = intArray(model.get("textureSize"), 2, null);
                if (partTextureSize != null) {
                    if (partTextureSize[0] <= 0 || partTextureSize[1] <= 0) {
                        throw new IllegalArgumentException("CEM part textureSize must be positive");
                    }
                    textureSize = partTextureSize;
                    hasRootTextureSize = true;
                }
            }

            if (texture == null) {
                texture = string(model, "texture", null);
            }

            String id = string(model, "id", null);
            if (id != null && !id.isBlank() && !bases.containsKey(id)) {
                bases.put(id, copy(model));
            }

            String part = string(model, "part", defaultPart);
            int attachTo = "root".equalsIgnoreCase(part)
                    ? parseCemPart(defaultPart)
                    : parseCemPart(part);
            if (attachTo < 0) {
                throw new IllegalArgumentException("Unsupported CEM player part: " + part);
            }

            ModelNode root = parseModelRenderer(model);
            root.attachTo = attachTo;
            root.scaleFactor = number(model, "scale", 1.0F);

            if (!bool(model, "attach", true)) {
                LOGGER.warn("CEM part '{}' uses attach=false; it will be rendered as an additive cosmetic", part);
            }

            JsonElement animations = model.get("animations");
            if (animations != null && animations.isJsonArray() && animations.getAsJsonArray().size() > 0) {
                LOGGER.warn("CEM animations are not supported yet; static geometry will be rendered for part '{}'", part);
            }

            roots.add(root);
        }

        return new CemModel(
                new PlayerItemModel(textureSize[0], textureSize[1], usePlayerTexture, roots),
                texture
        );
    }

    private static JsonObject mergeCemModel(JsonObject source, Map<String, JsonObject> bases,
                                            CemPartResolver resolver) throws Exception {
        JsonObject merged = new JsonObject();

        String baseId = string(source, "baseId", null);
        if (baseId != null) {
            JsonObject base = bases.get(baseId);
            if (base == null) {
                LOGGER.warn("CEM baseId not found: {}", baseId);
                return null;
            }
            for (Map.Entry<String, JsonElement> entry : base.entrySet()) {
                merged.add(entry.getKey(), copy(entry.getValue()));
            }
        }

        String modelPath = string(source, "model", null);
        if (modelPath != null) {
            if (resolver == null) {
                throw new IllegalArgumentException("CEM model references a JPM file but no resolver is available");
            }
            JsonObject partModel = resolver.load(modelPath);
            if (partModel == null) {
                throw new IllegalArgumentException("Could not load CEM part model: " + modelPath);
            }
            for (Map.Entry<String, JsonElement> entry : partModel.entrySet()) {
                merged.add(entry.getKey(), copy(entry.getValue()));
            }
        }

        for (Map.Entry<String, JsonElement> entry : source.entrySet()) {
            if (!"baseId".equals(entry.getKey()) && !"model".equals(entry.getKey())) {
                merged.add(entry.getKey(), copy(entry.getValue()));
            }
        }

        return merged;
    }

    private static ModelNode parseItemRenderer(JsonObject object, String defaultAttachTo) {
        String type = string(object, "type", null);
        if (!"ModelBox".equals(type)) {
            LOGGER.warn("Ignoring unsupported Player Items model type: {}", type);
            return null;
        }

        ModelNode root = parseModelRenderer(object);
        root.attachTo = parseAttach(string(object, "attachTo", defaultAttachTo));
        root.scaleFactor = number(object, "scale", 1.0F);
        if (!Float.isFinite(root.scaleFactor)) {
            throw new IllegalArgumentException("Invalid Player Items model scale: " + root.scaleFactor);
        }
        return root;
    }

    private static JsonObject mergeBase(JsonObject source, Map<String, JsonObject> bases) {
        String baseId = string(source, "baseId", null);
        JsonObject merged = new JsonObject();

        if (baseId != null) {
            JsonObject base = bases.get(baseId);
            if (base == null) {
                LOGGER.warn("Player Items baseId not found: {}", baseId);
                return null;
            }

            for (Map.Entry<String, JsonElement> entry : base.entrySet()) {
                if (!source.has(entry.getKey())) {
                    merged.add(entry.getKey(), copy(entry.getValue()));
                }
            }
        }

        for (Map.Entry<String, JsonElement> entry : source.entrySet()) {
            if (!"baseId".equals(entry.getKey())) {
                merged.add(entry.getKey(), copy(entry.getValue()));
            }
        }

        return merged;
    }

    private static JsonElement copy(JsonElement element) {
        return new JsonParser().parse(element.toString());
    }

    private static JsonObject copy(JsonObject object) {
        return copy((JsonElement) object).getAsJsonObject();
    }

    private static ModelNode parseModelRenderer(JsonObject object) {
        ModelNode node = new ModelNode();

        String invertAxis = string(object, "invertAxis", "").toLowerCase(Locale.ROOT);
        boolean invertX = invertAxis.contains("x");
        boolean invertY = invertAxis.contains("y");
        boolean invertZ = invertAxis.contains("z");

        node.pivot = floatArray(object.get("translate"), 3, new float[]{0.0F, 0.0F, 0.0F});
        node.rotation = floatArray(object.get("rotate"), 3, new float[]{0.0F, 0.0F, 0.0F});

        if (invertX) {
            node.pivot[0] = -node.pivot[0];
            node.rotation[0] = -node.rotation[0];
        }
        if (invertY) {
            node.pivot[1] = -node.pivot[1];
            node.rotation[1] = -node.rotation[1];
        }
        if (invertZ) {
            node.pivot[2] = -node.pivot[2];
            node.rotation[2] = -node.rotation[2];
        }

        for (int i = 0; i < 3; i++) {
            node.rotation[i] = (float) Math.toRadians(node.rotation[i]);
        }

        String mirror = string(object, "mirrorTexture", "").toLowerCase(Locale.ROOT);
        node.mirrorU = mirror.contains("u");
        node.mirrorV = mirror.contains("v");

        JsonElement boxesElement = object.get("boxes");
        if (boxesElement != null && !boxesElement.isJsonNull()) {
            if (!boxesElement.isJsonArray()) {
                throw new IllegalArgumentException("ModelBox boxes must be an array");
            }
            for (JsonElement element : boxesElement.getAsJsonArray()) {
                if (element == null || !element.isJsonObject()) {
                    throw new IllegalArgumentException("Invalid ModelBox entry");
                }
                node.boxes.add(parseBox(element.getAsJsonObject(), invertX, invertY, invertZ));
            }
        }

        JsonElement spritesElement = object.get("sprites");
        if (spritesElement != null && !spritesElement.isJsonNull()) {
            if (!spritesElement.isJsonArray()) {
                throw new IllegalArgumentException("ModelBox sprites must be an array");
            }
            for (JsonElement element : spritesElement.getAsJsonArray()) {
                if (element == null || !element.isJsonObject()) {
                    throw new IllegalArgumentException("Invalid ModelSprite entry");
                }
                node.sprites.add(parseSprite(element.getAsJsonObject(), invertX, invertY, invertZ));
            }
        }

        JsonElement submodel = object.get("submodel");
        if (submodel != null && !submodel.isJsonNull()) {
            if (!submodel.isJsonObject()) {
                throw new IllegalArgumentException("Model submodel must be an object");
            }
            node.children.add(parseModelRenderer(submodel.getAsJsonObject()));
        }

        JsonElement submodels = object.get("submodels");
        if (submodels != null && !submodels.isJsonNull()) {
            if (!submodels.isJsonArray()) {
                throw new IllegalArgumentException("Model submodels must be an array");
            }
            for (JsonElement child : submodels.getAsJsonArray()) {
                if (child == null || !child.isJsonObject()) {
                    throw new IllegalArgumentException("Invalid nested Player Items model");
                }
                node.children.add(parseModelRenderer(child.getAsJsonObject()));
            }
        }

        return node;
    }

    private static ModelBox parseBox(JsonObject object, boolean invertX, boolean invertY, boolean invertZ) {
        int[] uv = intArray(object.get("textureOffset"), 2, null);

        float[] coordinates = floatArray(object.get("coordinates"), 6, null);
        if (coordinates == null) {
            throw new IllegalArgumentException("ModelBox coordinates must contain six numbers");
        }

        if (invertX) coordinates[0] = -coordinates[0] - coordinates[3];
        if (invertY) coordinates[1] = -coordinates[1] - coordinates[4];
        if (invertZ) coordinates[2] = -coordinates[2] - coordinates[5];

        ModelBox box = new ModelBox();
        box.x = coordinates[0];
        box.y = coordinates[1];
        box.z = coordinates[2];
        // Preserve fractional CEM dimensions instead of truncating them.
        box.width = coordinates[3];
        box.height = coordinates[4];
        box.depth = coordinates[5];
        box.u = uv == null ? 0 : uv[0];
        box.v = uv == null ? 0 : uv[1];
        float sizeAdd = number(object, "sizeAdd", 0.0F);
        float[] sizesAdd = floatArray(object.get("sizesAdd"), 3, null);
        box.sizeAddX = sizesAdd == null ? sizeAdd : sizesAdd[0];
        box.sizeAddY = sizesAdd == null ? sizeAdd : sizesAdd[1];
        box.sizeAddZ = sizesAdd == null ? sizeAdd : sizesAdd[2];

        String[] faceKeys = {"uvDown", "uvUp", "uvNorth", "uvSouth", "uvWest", "uvEast"};
        String[] aliases = {"", "", "uvFront", "uvBack", "uvLeft", "uvRight"};
        for (int i = 0; i < faceKeys.length; i++) {
            JsonElement face = object.get(faceKeys[i]);
            if ((face == null || face.isJsonNull()) && !aliases[i].isEmpty()) {
                face = object.get(aliases[i]);
            }
            if (face != null && !face.isJsonNull()) {
                int[] faceUv = intArray(face, 4, null);
                if (faceUv == null) {
                    throw new IllegalArgumentException("Invalid per-face UV rectangle");
                }
                box.faceUv[i] = faceUv;
            }
        }
        if (uv == null) {
            for (int i = 0; i < box.faceUv.length; i++) {
                if (box.faceUv[i] == null) {
                    throw new IllegalArgumentException(
                            "ModelBox requires textureOffset or all six per-face UV rectangles");
                }
            }
        }
        return box;
    }

    private static ModelSprite parseSprite(JsonObject object, boolean invertX, boolean invertY, boolean invertZ) {
        int[] uv = intArray(object.get("textureOffset"), 2, null);
        if (uv == null) {
            throw new IllegalArgumentException("ModelSprite textureOffset must contain two integers");
        }

        float[] coordinates = floatArray(object.get("coordinates"), 6, null);
        if (coordinates == null) {
            throw new IllegalArgumentException("ModelSprite coordinates must contain six numbers");
        }

        if (invertX) coordinates[0] = -coordinates[0] - coordinates[3];
        if (invertY) coordinates[1] = -coordinates[1] - coordinates[4];
        if (invertZ) coordinates[2] = -coordinates[2] - coordinates[5];

        ModelSprite sprite = new ModelSprite();
        sprite.x = coordinates[0];
        sprite.y = coordinates[1];
        sprite.z = coordinates[2];
        sprite.width = (int) coordinates[3];
        sprite.height = (int) coordinates[4];
        sprite.depth = (int) coordinates[5];
        sprite.u = uv[0];
        sprite.v = uv[1];
        sprite.sizeAdd = number(object, "sizeAdd", 0.0F);

        if (sprite.width <= 0 || sprite.height <= 0) {
            throw new IllegalArgumentException("ModelSprite width and height must be positive");
        }
        return sprite;
    }

    private static int parseCemPart(String part) {
        if (part == null) {
            return -1;
        }

        String name = part.replaceAll("([a-z0-9])([A-Z])", "$1_$2")
                .toLowerCase(Locale.ROOT).replace('-', '_');
        return switch (name) {
            case "body", "torso", "jacket", "bodywear", "arms", "tail", "mane", "hump",
                    "back", "left_wing", "right_wing" -> 0;
            case "head", "headwear", "headwear2", "hat", "ear", "nose", "jaw", "horn",
                    "left_ear", "right_ear", "eyes" -> 1;
            case "left_arm", "left_sleeve" -> 2;
            case "right_arm", "right_sleeve" -> 3;
            case "left_leg", "left_pants", "back_left_leg", "front_left_leg" -> 4;
            case "right_leg", "right_pants", "back_right_leg", "front_right_leg" -> 5;
            case "cloak", "cape" -> 0;
            case "leg1", "leg3" -> 4;
            case "leg2", "leg4" -> 5;
            default -> -1;
        };
    }

    private static int parseAttach(String attach) {
        if (attach == null) {
            return 0;
        }
        return switch (attach) {
            case "body" -> 0;
            case "head" -> 1;
            case "leftArm" -> 2;
            case "rightArm" -> 3;
            case "leftLeg" -> 4;
            case "rightLeg" -> 5;
            case "cape" -> 6;
            default -> {
                LOGGER.warn("Unknown Player Items attachTo '{}', using body", attach);
                yield 0;
            }
        };
    }

    private static String string(JsonObject object, String key, String fallback) {
        JsonElement element = object.get(key);
        if (element == null || element.isJsonNull()) {
            return fallback;
        }
        if (!element.isJsonPrimitive()) {
            throw new IllegalArgumentException("Expected string for '" + key + "'");
        }
        return element.getAsString();
    }

    private static boolean bool(JsonObject object, String key, boolean fallback) {
        JsonElement element = object.get(key);
        if (element == null || element.isJsonNull()) {
            return fallback;
        }
        if (!element.isJsonPrimitive()) {
            throw new IllegalArgumentException("Expected boolean for '" + key + "'");
        }
        return element.getAsBoolean();
    }

    private static float number(JsonObject object, String key, float fallback) {
        JsonElement element = object.get(key);
        if (element == null || element.isJsonNull()) {
            return fallback;
        }
        if (!element.isJsonPrimitive()) {
            throw new IllegalArgumentException("Expected number for '" + key + "'");
        }
        float value = element.getAsFloat();
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException("Non-finite number in '" + key + "'");
        }
        return value;
    }

    private static int[] intArray(JsonElement element, int length, int[] fallback) {
        if (element == null || element.isJsonNull()) {
            return fallback;
        }
        if (!element.isJsonArray() || element.getAsJsonArray().size() != length) {
            return fallback;
        }
        int[] result = new int[length];
        for (int i = 0; i < length; i++) {
            result[i] = element.getAsJsonArray().get(i).getAsInt();
        }
        return result;
    }

    private static float[] floatArray(JsonElement element, int length, float[] fallback) {
        if (element == null || element.isJsonNull()) {
            return fallback;
        }
        if (!element.isJsonArray() || element.getAsJsonArray().size() != length) {
            return fallback;
        }
        float[] result = new float[length];
        for (int i = 0; i < length; i++) {
            result[i] = element.getAsJsonArray().get(i).getAsFloat();
            if (!Float.isFinite(result[i])) {
                throw new IllegalArgumentException("Non-finite coordinate or rotation value");
            }
        }
        return result;
    }

    @FunctionalInterface
    interface CemPartResolver {
        JsonObject load(String path) throws Exception;
    }

    static final class CemModel {
        final PlayerItemModel model;
        final String texture;

        CemModel(PlayerItemModel model, String texture) {
            this.model = model;
            this.texture = texture;
        }
    }

    static final class ModelNode {
        int attachTo;
        float scaleFactor = 1.0F;
        float[] pivot = new float[3];
        float[] rotation = new float[3];
        boolean mirrorU;
        boolean mirrorV;
        final List<ModelBox> boxes = new ArrayList<>();
        final List<ModelSprite> sprites = new ArrayList<>();
        final List<ModelNode> children = new ArrayList<>();
    }

    static final class ModelBox {
        float x;
        float y;
        float z;
        float width;
        float height;
        float depth;
        float sizeAddX;
        float sizeAddY;
        float sizeAddZ;
        int u;
        int v;
        final int[][] faceUv = new int[6][];
    }

    static final class ModelSprite {
        float x;
        float y;
        float z;
        int width;
        int height;
        int depth;
        float sizeAdd;
        int u;
        int v;
    }
}