package cn.minerealms.assimploader.render;

import cn.minerealms.assimploader.model.AssimpScene;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Client-only extension point. Providers return cached model-local instances, or null when not applicable. */
public final class ModelInstanceRenderHooks {
    @FunctionalInterface public interface Provider {
        List<SceneTransforms.Instance> instances(Level level, BlockPos position, AssimpScene source);
    }
    private static final Map<ResourceLocation, Provider> PROVIDERS = new LinkedHashMap<>();

    public static void register(ResourceLocation id, Provider provider) {
        if (id == null || provider == null || PROVIDERS.containsKey(id) || PROVIDERS.size() >= 16)
            throw new IllegalArgumentException("Invalid or duplicate model instance render provider");
        PROVIDERS.put(id, provider);
    }

    public static List<SceneTransforms.Instance> instances(Level level, BlockPos position, AssimpScene source) {
        var iterator = PROVIDERS.entrySet().iterator();
        while (iterator.hasNext()) {
            var provider = iterator.next();
            try {
                var result = provider.getValue().instances(level, position, source);
                if (result != null) return result;
            } catch (RuntimeException | LinkageError failure) {
                iterator.remove();
                cn.minerealms.assimploader.AssimpLoader.LOGGER.error("Disabled model render extension {} after failure", provider.getKey(), failure);
            }
        }
        return null;
    }
    private ModelInstanceRenderHooks() { }
}
