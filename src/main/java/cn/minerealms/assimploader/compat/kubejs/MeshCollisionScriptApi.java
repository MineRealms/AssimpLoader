package cn.minerealms.assimploader.compat.kubejs;

import cn.minerealms.assimploader.collision.MeshCollisionProfile;
import cn.minerealms.assimploader.collision.MeshCollisionRegistry;
import cn.minerealms.assimploader.util.ResourceLocations;

/** Pending authoring rules only; no operation mutates an active world's collision snapshot. */
public final class MeshCollisionScriptApi {
    public void register(String profile, String model, String definitionJson) {
        if (definitionJson == null || definitionJson.length() > 65536)
            throw new IllegalArgumentException("Collision profile JSON exceeds 64 KiB");
        MeshCollisionRegistry.registerKubeJS(MeshCollisionProfile.fromJson(ResourceLocations.parse(profile),
                ResourceLocations.parse(model), definitionJson));
    }

    public void remove(String profile) { MeshCollisionRegistry.unregisterKubeJS(ResourceLocations.parse(profile)); }
}
