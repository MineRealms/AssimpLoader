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

    /** Ordered per-mesh grid overrides; the last matching rule wins. */
    public record MeshRule(String mesh, String node, float cubeSize) {
        public MeshRule(String mesh, float cubeSize) { this(mesh, "*", cubeSize); }
        public MeshRule {
            patterns(List.of(mesh), "rule mesh");
            patterns(List.of(node), "rule node");
            validateCubeSize(cubeSize);
        }
    }

    private static final int MAX_PATTERNS = 256;
    private static final int MAX_PATTERN_LENGTH = 256;

    private final List<Pattern> includeMeshes, excludeMeshes, includeNodes, excludeNodes;
    private final float resolution;
    private final int maxBoxes, maxVertices, maxVoxels;
    private final Fill fill;
    private final boolean mergeBoxes;
    private final List<MeshRule> meshRules;
    private final List<CompiledRule> compiledRules;

    public MeshCollisionDefinition(List<String> includeMeshes, List<String> excludeMeshes,
                                   List<String> includeNodes, List<String> excludeNodes,
                                   float resolution, int maxBoxes, int maxVertices, int maxVoxels, Fill fill) {
        this(includeMeshes, excludeMeshes, includeNodes, excludeNodes, resolution, maxBoxes, maxVertices, maxVoxels,
                fill, List.of(), false);
    }

    public MeshCollisionDefinition(List<String> includeMeshes, List<String> excludeMeshes,
                                   List<String> includeNodes, List<String> excludeNodes,
                                   float cubeSize, int maxBoxes, int maxVertices, int maxVoxels, Fill fill,
                                   List<MeshRule> meshRules, boolean mergeBoxes) {
        this.includeMeshes = patterns(includeMeshes, "mesh include");
        this.excludeMeshes = patterns(excludeMeshes, "mesh exclude");
        this.includeNodes = patterns(includeNodes, "node include");
        this.excludeNodes = patterns(excludeNodes, "node exclude");
        validateCubeSize(cubeSize);
        if (maxBoxes < 1 || maxBoxes > MeshCollisionBoxes.MAX_BOXES_PER_PROFILE)
            throw new IllegalArgumentException("maxBoxes must be in [1, " + MeshCollisionBoxes.MAX_BOXES_PER_PROFILE + "]");
        if (maxVertices < 3 || maxVertices > 2_000_000) throw new IllegalArgumentException("maxVertices must be in [3, 2000000]");
        if (maxVoxels < 64 || maxVoxels > 4_000_000) throw new IllegalArgumentException("maxVoxels must be in [64, 4000000]");
        this.resolution = cubeSize;
        this.maxBoxes = maxBoxes;
        this.maxVertices = maxVertices;
        this.maxVoxels = maxVoxels;
        this.fill = Objects.requireNonNull(fill, "fill");
        this.meshRules = List.copyOf(meshRules);
        if (meshRules.size() > MAX_PATTERNS) throw new IllegalArgumentException("Too many meshRules");
        this.compiledRules = meshRules.stream().map(rule -> new CompiledRule(
                patterns(List.of(rule.mesh()), "rule mesh").get(0),
                patterns(List.of(rule.node()), "rule node").get(0), rule.cubeSize())).toList();
        this.mergeBoxes = mergeBoxes;
    }

    private static void validateCubeSize(float size) {
        if (!Float.isFinite(size) || size < 1.0f / 64 || size > 1.0f)
            throw new IllegalArgumentException("mesh collision cubeSize must be finite and in [1/64, 1]");
    }

    public static MeshCollisionDefinition defaults() {
        return new MeshCollisionDefinition(List.of(), List.of(), List.of(), List.of(), .125f, 4096,
                250_000, 1_000_000, Fill.SOLID);
    }

    public static MeshCollisionDefinition fromJson(JsonObject json) {
        Objects.requireNonNull(json, "json");
        for (String key : json.keySet()) {
            if (!List.of("version", "meshIncludes", "meshExcludes", "nodeIncludes", "nodeExcludes",
                    "resolution", "cubeSize", "meshRules", "mergeBoxes", "maxBoxes", "maxVertices", "maxVoxels", "fill").contains(key))
                throw new IllegalArgumentException("Unknown mesh collision field: " + key);
        }
        if (integer(json, "version", 1) != 1)
            throw new IllegalArgumentException("Unsupported mesh collision profile version");
        MeshCollisionDefinition defaults = defaults();
        if (json.has("resolution") && json.has("cubeSize"))
            throw new IllegalArgumentException("Use cubeSize or its legacy alias resolution, not both");
        String fill = json.has("fill") ? json.get("fill").getAsString().toUpperCase(Locale.ROOT) : defaults.fill.name();
        return new MeshCollisionDefinition(strings(json, "meshIncludes"), strings(json, "meshExcludes"),
                strings(json, "nodeIncludes"), strings(json, "nodeExcludes"),
                number(json, json.has("cubeSize") ? "cubeSize" : "resolution", defaults.resolution), integer(json, "maxBoxes", defaults.maxBoxes),
                integer(json, "maxVertices", defaults.maxVertices), integer(json, "maxVoxels", defaults.maxVoxels),
                Fill.valueOf(fill), rules(json), bool(json, "mergeBoxes", false));
    }

    private static List<MeshRule> rules(JsonObject json) {
        if (!json.has("meshRules")) return List.of();
        if (!json.get("meshRules").isJsonArray()) throw new IllegalArgumentException("meshRules must be an array");
        JsonArray array = json.getAsJsonArray("meshRules");
        if (array.size() > MAX_PATTERNS) throw new IllegalArgumentException("Too many meshRules");
        java.util.ArrayList<MeshRule> rules = new java.util.ArrayList<>();
        for (JsonElement element : array) {
            if (!element.isJsonObject()) throw new IllegalArgumentException("meshRules entries must be objects");
            JsonObject rule = element.getAsJsonObject();
            for (String key : rule.keySet()) if (!List.of("mesh", "node", "cubeSize").contains(key))
                throw new IllegalArgumentException("Unknown meshRules field: " + key);
            if (!rule.has("mesh") || !rule.has("cubeSize"))
                throw new IllegalArgumentException("meshRules require mesh and cubeSize");
            rules.add(new MeshRule(string(rule, "mesh", "*"), string(rule, "node", "*"), number(rule, "cubeSize", .125f)));
        }
        return rules;
    }

    private static String string(JsonObject json, String key, String fallback) {
        if (!json.has(key)) return fallback;
        if (!json.get(key).isJsonPrimitive() || !json.getAsJsonPrimitive(key).isString())
            throw new IllegalArgumentException(key + " must be a string");
        return json.get(key).getAsString();
    }

    private static boolean bool(JsonObject json, String key, boolean fallback) {
        if (!json.has(key)) return fallback;
        if (!json.get(key).isJsonPrimitive() || !json.getAsJsonPrimitive(key).isBoolean())
            throw new IllegalArgumentException(key + " must be boolean");
        return json.get(key).getAsBoolean();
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
    public float cubeSize() { return resolution; }
    public float cubeSize(String mesh, String node) {
        for (int i = compiledRules.size() - 1; i >= 0; i--) {
            var rule = compiledRules.get(i);
            if (mesh != null && rule.mesh.matcher(mesh).matches() && rule.node.matcher(node == null ? "" : node).matches())
                return rule.cubeSize;
        }
        return resolution;
    }
    public List<MeshRule> meshRules() { return meshRules; }
    public boolean mergeBoxes() { return mergeBoxes; }
    public int maxBoxes() { return maxBoxes; }
    public int maxVertices() { return maxVertices; }
    public int maxVoxels() { return maxVoxels; }
    public Fill fill() { return fill; }

    public String canonical() {
        JsonObject json = new JsonObject();
        json.add("meshIncludes", canonical(includeMeshes)); json.add("meshExcludes", canonical(excludeMeshes));
        json.add("nodeIncludes", canonical(includeNodes)); json.add("nodeExcludes", canonical(excludeNodes));
        json.addProperty("cubeSize", resolution); json.addProperty("maxBoxes", maxBoxes);
        json.addProperty("maxVertices", maxVertices); json.addProperty("maxVoxels", maxVoxels);
        json.addProperty("fill", fill.name());
        json.addProperty("mergeBoxes", mergeBoxes);
        JsonArray rules = new JsonArray();
        for (MeshRule rule : meshRules) {
            JsonObject entry = new JsonObject();
            entry.addProperty("mesh", rule.mesh()); entry.addProperty("node", rule.node());
            entry.addProperty("cubeSize", rule.cubeSize()); rules.add(entry);
        }
        json.add("meshRules", rules);
        return json.toString();
    }

    private static JsonArray canonical(List<Pattern> patterns) {
        JsonArray values = new JsonArray();
        patterns.forEach(pattern -> values.add(pattern.pattern()));
        return values;
    }

    private record CompiledRule(Pattern mesh, Pattern node, float cubeSize) {}
}
