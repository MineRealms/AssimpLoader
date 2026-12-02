package cn.minerealms.assimploader.collision;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Java/KubeJS defaults for server-start profile construction. Active world snapshots never consult this registry. */
public final class MeshCollisionRegistry {
    private static final Map<ResourceLocation, MeshCollisionProfile> JAVA = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, MeshCollisionProfile> KUBEJS = new ConcurrentHashMap<>();

    private MeshCollisionRegistry() {}

    public static void registerJava(MeshCollisionProfile profile) { JAVA.put(profile.id(), profile); }
    public static void unregisterJava(ResourceLocation id) { JAVA.remove(id); }
    public static void registerKubeJS(MeshCollisionProfile profile) { KUBEJS.put(profile.id(), profile); }
    public static void unregisterKubeJS(ResourceLocation id) { KUBEJS.remove(id); }
    public static void clearKubeJS() { KUBEJS.clear(); }
    public static Map<ResourceLocation, MeshCollisionProfile> javaDefaults() { return Map.copyOf(JAVA); }
    public static Map<ResourceLocation, MeshCollisionProfile> kubeJsOverrides() { return Map.copyOf(KUBEJS); }
    public static MeshCollisionBoxes worldBoxes(ServerLevel level, ResourceLocation profile) {
        return MeshCollisionWorldData.get(level).get(profile);
    }

    /** Also handles server-thread pathfinding views that wrap a level behind BlockGetter. */
    public static MeshCollisionBoxes worldBoxes(BlockGetter level, ResourceLocation profile) {
        if (level instanceof ServerLevel serverLevel) return worldBoxes(serverLevel, profile);
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server != null && server.isSameThread() && server.overworld() != null)
            return worldBoxes(server.overworld(), profile);
        return MeshCollisionClientCache.get(profile);
    }
}
