package cn.minerealms.assimploader.collision;

import cn.minerealms.assimploader.model.AssimpMesh;
import cn.minerealms.assimploader.model.AssimpScene;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/** Bounded, data-driven selection and voxel settings for fitting a model's mesh into boxes. */
public final class MeshCollisionDefinition {
    public enum Fill { SURFACE, SOLID }

    private static final int MAX_PATTERNS = 256;
    private static final int MAX_PATTERN_LENGTH = 256;

    private final List<Pattern> includeMeshes, excludeMeshes, includeNodes, excludeNodes;
    private final float resolution;
    private final int maxBoxes, maxVertices, maxVoxels;
    private final Fill fill;

    public MeshCollisionDefinition(List<String> includeMeshes, List<String> excludeMeshes,
                                   List<String> includeNodes, List<String> excludeNodes,
                                   float resolution, int maxBoxes, int maxVertices, int maxVoxels, Fill fill) {
        this.includeMeshes = patterns(includeMeshes, "mesh include");
        this.excludeMeshes = patterns(excludeMeshes, "mesh exclude");
        this.includeNodes = patterns(includeNodes, "node include");
        this.excludeNodes = patterns(excludeNodes, "node exclude");
        if (!Float.isFinite(resolution) || resolution < 1.0f / 64 || resolution > 1.0f)
            throw new IllegalArgumentException("mesh collision resolution must be finite and in [1/64, 1]");
        if (maxBoxes < 1 || maxBoxes > 1024) throw new IllegalArgumentException("maxBoxes must be in [1, 1024]");
        if (maxVertices < 3 || maxVertices > 2_000_000) throw new IllegalArgumentException("maxVertices must be in [3, 2000000]");
        if (maxVoxels < 64 || maxVoxels > 4_000_000) throw new IllegalArgumentException("maxVoxels must be in [64, 4000000]");
        this.resolution = resolution;
        this.maxBoxes = maxBoxes;
        this.maxVertices = maxVertices;
        this.maxVoxels = maxVoxels;
        this.fill = Objects.requireNonNull(fill, "fill");
    }

    public static MeshCollisionDefinition defaults() {
        return new MeshCollisionDefinition(List.of(), List.of(), List.of(), List.of(), .125f, 128,
                250_000, 1_000_000, Fill.SURFACE);
    }

    public static MeshCollisionDefinition fromJson(JsonObject json) {
        Objects.requireNonNull(json, "json");
        for (String key : json.keySet()) {
            if (!List.of("version", "meshIncludes", "meshExcludes", "nodeIncludes", "nodeExcludes",
                    "resolution", "maxBoxes", "maxVertices", "maxVoxels", "fill").contains(key))
                throw new IllegalArgumentException("Unknown mesh collision field: " + key);
        }
        if (integer(json, "version", 1) != 1)
            throw new IllegalArgumentException("Unsupported mesh collision profile version");
        MeshCollisionDefinition defaults = defaults();
        String fill = json.has("fill") ? json.get("fill").getAsString().toUpperCase(Locale.ROOT) : defaults.fill.name();
        return new MeshCollisionDefinition(strings(json, "meshIncludes"), strings(json, "meshExcludes"),
                strings(json, "nodeIncludes"), strings(json, "nodeExcludes"),
                number(json, "resolution", defaults.resolution), integer(json, "maxBoxes", defaults.maxBoxes),
                integer(json, "maxVertices", defaults.maxVertices), integer(json, "maxVoxels", defaults.maxVoxels),
                Fill.valueOf(fill));
    }

    private static List<String> strings(JsonObject json, String key) {
        if (!json.has(key)) return List.of();
        JsonElement element = json.get(key);
        if (!element.isJsonArray()) throw new IllegalArgumentException(key + " must be an array of glob strings");
        JsonArray array = element.getAsJsonArray();
        if (array.size() > MAX_PATTERNS) throw new IllegalArgumentException(key + " exceeds " + MAX_PATTERNS + " entries");
        java.util.ArrayList<String> values = new java.util.ArrayList<>(array.size());
        for (JsonElement value : array) {
            if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString())
                throw new IllegalArgumentException(key + " must contain only strings");
            values.add(value.getAsString());
        }
        return List.copyOf(values);
    }

    private static float number(JsonObject json, String key, float fallback) {
        if (!json.has(key)) return fallback;
        if (!json.get(key).isJsonPrimitive() || !json.getAsJsonPrimitive(key).isNumber())
            throw new IllegalArgumentException(key + " must be numeric");
        return json.get(key).getAsFloat();
    }

    private static int integer(JsonObject json, String key, int fallback) {
        if (!json.has(key)) return fallback;
        if (!json.get(key).isJsonPrimitive() || !json.getAsJsonPrimitive(key).isNumber())
            throw new IllegalArgumentException(key + " must be an integer");
        double value = json.get(key).getAsDouble();
        if (!Double.isFinite(value) || value != Math.rint(value) || value < Integer.MIN_VALUE || value > Integer.MAX_VALUE)
            throw new IllegalArgumentException(key + " must be an integer");
        return (int) value;
    }

    private static List<Pattern> patterns(List<String> values, String label) {
        Objects.requireNonNull(values, label + " patterns");
        if (values.size() > MAX_PATTERNS) throw new IllegalArgumentException(label + " exceeds " + MAX_PATTERNS + " entries");
        return values.stream().map(value -> {
            if (value == null || value.isBlank() || value.length() > MAX_PATTERN_LENGTH)
                throw new IllegalArgumentException("Invalid " + label + " pattern");
            StringBuilder regex = new StringBuilder("^");
            for (char c : value.toCharArray()) {
                if (c == '*') regex.append(".*");
                else if (c == '?') regex.append('.');
                else {
                    if ("\\.[]{}()+-^$|".indexOf(c) >= 0) regex.append('\\');
                    regex.append(c);
                }
            }
            return Pattern.compile(regex.append('$').toString());
        }).toList();
    }

    private static boolean matches(List<Pattern> patterns, String value) {
        return value != null && patterns.stream().anyMatch(pattern -> pattern.matcher(value).matches());
    }

    public boolean includes(AssimpScene scene, AssimpMesh mesh) {
        return includes(mesh.getName(), scene.getNodeNameForMesh(mesh));
    }

    public boolean includes(String mesh, String node) {
        if (matches(excludeMeshes, mesh) || matches(excludeNodes, node)) return false;
        if (!includeMeshes.isEmpty() && !matches(includeMeshes, mesh)) return false;
        return includeNodes.isEmpty() || matches(includeNodes, node);
    }

    public float resolution() { return resolution; }
    public int maxBoxes() { return maxBoxes; }
    public int maxVertices() { return maxVertices; }
    public int maxVoxels() { return maxVoxels; }
    public Fill fill() { return fill; }

    public String canonical() {
        JsonObject json = new JsonObject();
        json.add("meshIncludes", canonical(includeMeshes)); json.add("meshExcludes", canonical(excludeMeshes));
        json.add("nodeIncludes", canonical(includeNodes)); json.add("nodeExcludes", canonical(excludeNodes));
        json.addProperty("resolution", resolution); json.addProperty("maxBoxes", maxBoxes);
        json.addProperty("maxVertices", maxVertices); json.addProperty("maxVoxels", maxVoxels);
        json.addProperty("fill", fill.name());
        return json.toString();
    }

    private static JsonArray canonical(List<Pattern> patterns) {
        JsonArray values = new JsonArray();
        patterns.forEach(pattern -> values.add(pattern.pattern()));
        return values;
    }
}
