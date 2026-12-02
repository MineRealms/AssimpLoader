package cn.minerealms.assimploader.collision;

import cn.minerealms.assimploader.util.ResourceLocations;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;

import java.util.Objects;

/** Server-owned profile tying a datapack model source to an immutable mesh selector/fitter definition. */
public record MeshCollisionProfile(ResourceLocation id, ResourceLocation model, MeshCollisionDefinition definition, boolean enabled) {
    public MeshCollisionProfile(ResourceLocation id, ResourceLocation model, MeshCollisionDefinition definition) {
        this(id, model, definition, true);
    }
    public MeshCollisionProfile {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(definition, "definition");
        if (!model.getPath().startsWith("assimp_collision_models/"))
            throw new IllegalArgumentException("Collision model must live under data/<namespace>/assimp_collision_models/");
    }

    public static MeshCollisionProfile fromJson(ResourceLocation id, JsonObject json) {
        JsonObject definition = json.deepCopy();
        JsonElement modelElement = definition.remove("model");
        if (modelElement == null || !modelElement.isJsonPrimitive() || !modelElement.getAsJsonPrimitive().isString())
            throw new IllegalArgumentException("Mesh collision profile requires a model resource string");
        boolean enabled = true;
        if (definition.has("enabled")) {
            JsonElement value = definition.remove("enabled");
            if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean())
                throw new IllegalArgumentException("enabled must be boolean");
            enabled = value.getAsBoolean();
        }
        String source = modelElement.getAsString();
        ResourceLocation model = source.contains(":") ? ResourceLocations.parse(source)
                : ResourceLocations.of(id.getNamespace(), source.startsWith("assimp_collision_models/")
                        ? source : "assimp_collision_models/" + source);
        return new MeshCollisionProfile(id, model, MeshCollisionDefinition.fromJson(definition), enabled);
    }

    public static MeshCollisionProfile fromJson(ResourceLocation id, ResourceLocation model, String definitionJson) {
        JsonObject json = JsonParser.parseString(Objects.requireNonNull(definitionJson)).getAsJsonObject();
        json.addProperty("model", model.toString());
        return fromJson(id, json);
    }

    public String canonical() { return "fitter-3|" + id + "|" + model + "|" + enabled + "|" + definition.canonical(); }
}
