package net.optifine.player;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class PlayerItemParser {
    private PlayerItemParser() {}

    public static PlayerItemModel parseItemModel(JsonObject object) {
        String type = string(object, "type", "");
        if (!"PlayerItem".equals(type)) throw new IllegalArgumentException("Unsupported Player Items model type: " + type);

        int[] textureSize = intArray(object.get("textureSize"), 2, new int[]{64, 32});
        if (textureSize[0] <= 0 || textureSize[1] <= 0) throw new IllegalArgumentException("Invalid textureSize");

        boolean usePlayerTexture = bool(object, "usePlayerTexture", false);
        JsonArray modelArray = object.getAsJsonArray("models");
        if (modelArray == null) throw new IllegalArgumentException("PlayerItem model is missing models[]");

        Map<String, JsonObject> bases = new HashMap<>();
        List<ModelNode> roots = new ArrayList<>();
        for (JsonElement element : modelArray) {
            if (!element.isJsonObject()) continue;
            JsonObject model = mergeBase(element.getAsJsonObject(), bases);
            String id = string(model, "id", null);
            if (id != null && !id.isBlank()) bases.putIfAbsent(id, copy(model));
            roots.add(parseNode(model, true));
        }
        return new PlayerItemModel(textureSize[0], textureSize[1], usePlayerTexture, roots);
    }

    private static JsonObject copy(JsonObject source) {
        return new JsonParser().parse(source.toString()).getAsJsonObject();
    }

    private static JsonObject mergeBase(JsonObject source, Map<String, JsonObject> bases) {
        String baseId = string(source, "baseId", null);
        JsonObject merged = new JsonObject();
        if (baseId != null) {
            JsonObject base = bases.get(baseId);
            if (base != null) {
                for (Map.Entry<String, JsonElement> entry : base.entrySet()) {
                    merged.add(entry.getKey(), new JsonParser().parse(entry.getValue().toString()));
                }
            }
        }
        for (Map.Entry<String, JsonElement> entry : source.entrySet()) {
            if (!"baseId".equals(entry.getKey())) {
                merged.add(entry.getKey(), new JsonParser().parse(entry.getValue().toString()));
            }
        }
        return merged;
    }

    private static ModelNode parseNode(JsonObject object, boolean root) {
        String type = string(object, "type", "ModelBox");
        if (!"ModelBox".equals(type)) throw new IllegalArgumentException("Unknown Player Items model type: " + type);

        ModelNode node = new ModelNode();
        node.attachTo = root ? parseAttach(string(object, "attachTo", "body")) : -1;
        node.pivot = floatArray(object.get("translate"), 3, new float[]{0, 0, 0});
        node.rotation = floatArray(object.get("rotate"), 3, new float[]{0, 0, 0});
        String invert = string(object, "invertAxis", "").toLowerCase();
        if (invert.contains("x")) { node.pivot[0] *= -1; node.rotation[0] *= -1; }
        if (invert.contains("y")) { node.pivot[1] *= -1; node.rotation[1] *= -1; }
        if (invert.contains("z")) { node.pivot[2] *= -1; node.rotation[2] *= -1; }
        for (int i = 0; i < 3; i++) node.rotation[i] = (float) Math.toRadians(node.rotation[i]);

        float scale = number(object, "scale", 1.0F);
        node.scale = new float[]{scale, scale, scale};
        String mirror = string(object, "mirrorTexture", "").toLowerCase();
        node.mirrorU = mirror.contains("u");
        node.mirrorV = mirror.contains("v");

        JsonArray boxes = object.getAsJsonArray("boxes");
        if (boxes != null) {
            for (JsonElement element : boxes) if (element.isJsonObject()) node.boxes.add(parseBox(element.getAsJsonObject(), invert));
        }
        JsonArray sprites = object.getAsJsonArray("sprites");
        if (sprites != null) {
            for (JsonElement element : sprites) if (element.isJsonObject()) node.boxes.add(parseBox(element.getAsJsonObject(), invert));
        }

        JsonElement submodel = object.get("submodel");
        if (submodel != null && submodel.isJsonObject()) node.children.add(parseNode(submodel.getAsJsonObject(), false));
        JsonArray submodels = object.getAsJsonArray("submodels");
        if (submodels != null) {
            for (JsonElement child : submodels) if (child.isJsonObject()) node.children.add(parseNode(child.getAsJsonObject(), false));
        }
        return node;
    }

    private static ModelBox parseBox(JsonObject object, String invert) {
        float[] coordinates = floatArray(object.get("coordinates"), 6, null);
        if (coordinates == null) throw new IllegalArgumentException("ModelBox has no six-value coordinates");
        if (invert.contains("x")) coordinates[0] = -coordinates[0] - coordinates[3];
        if (invert.contains("y")) coordinates[1] = -coordinates[1] - coordinates[4];
        if (invert.contains("z")) coordinates[2] = -coordinates[2] - coordinates[5];

        int[] uv = intArray(object.get("textureOffset"), 2, new int[]{0, 0});
        ModelBox box = new ModelBox();
        box.x = coordinates[0]; box.y = coordinates[1]; box.z = coordinates[2];
        box.width = coordinates[3]; box.height = coordinates[4]; box.depth = coordinates[5];
        box.u = uv[0]; box.v = uv[1];
        box.sizeAdd = number(object, "sizeAdd", 0.0F);

        String[] faceKeys = {"uvDown", "uvUp", "uvNorth", "uvSouth", "uvWest", "uvEast"};
        String[] aliases = {"", "", "uvFront", "uvBack", "uvLeft", "uvRight"};
        for (int i = 0; i < faceKeys.length; i++) {
            JsonElement face = object.get(faceKeys[i]);
            if ((face == null || face.isJsonNull()) && !aliases[i].isEmpty()) face = object.get(aliases[i]);
            if (face != null && !face.isJsonNull()) box.faceUv[i] = intArray(face, 4, null);
        }
        return box;
    }

    private static int parseAttach(String attach) {
        return switch (attach) {
            case "body" -> 0;
            case "head" -> 1;
            case "leftArm" -> 2;
            case "rightArm" -> 3;
            case "leftLeg" -> 4;
            case "rightLeg" -> 5;
            case "cape" -> 6;
            default -> throw new IllegalArgumentException("Unknown Player Items attachTo: " + attach);
        };
    }

    private static String string(JsonObject object, String key, String fallback) {
        JsonElement element = object.get(key);
        return element == null || element.isJsonNull() ? fallback : element.getAsString();
    }

    private static boolean bool(JsonObject object, String key, boolean fallback) {
        JsonElement element = object.get(key);
        return element == null || element.isJsonNull() ? fallback : element.getAsBoolean();
    }

    private static float number(JsonObject object, String key, float fallback) {
        JsonElement element = object.get(key);
        return element == null || element.isJsonNull() ? fallback : element.getAsFloat();
    }

    private static int[] intArray(JsonElement element, int length, int[] fallback) {
        if (element == null || !element.isJsonArray() || element.getAsJsonArray().size() != length) return fallback;
        int[] result = new int[length];
        for (int i = 0; i < length; i++) result[i] = element.getAsJsonArray().get(i).getAsInt();
        return result;
    }

    private static float[] floatArray(JsonElement element, int length, float[] fallback) {
        if (element == null || !element.isJsonArray() || element.getAsJsonArray().size() != length) return fallback;
        float[] result = new float[length];
        for (int i = 0; i < length; i++) result[i] = element.getAsJsonArray().get(i).getAsFloat();
        return result;
    }

    static final class ModelNode {
        int attachTo = -1;
        float[] pivot = new float[3];
        float[] rotation = new float[3];
        float[] scale = new float[]{1, 1, 1};
        boolean mirrorU;
        boolean mirrorV;
        final List<ModelBox> boxes = new ArrayList<>();
        final List<ModelNode> children = new ArrayList<>();
    }

    static final class ModelBox {
        float x, y, z, width, height, depth, sizeAdd;
        int u, v;
        final int[][] faceUv = new int[6][];
    }
}
