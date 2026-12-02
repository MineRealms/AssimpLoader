package cn.minerealms.assimploader.collision;

import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Frozen server-session collision data shared with optional physics integrations. */
public record MeshCollisionAsset(UUID session, ResourceLocation profile, String fingerprint,
                                MeshCollisionDefinition.PhysicsMode physicsMode,
                                MeshCollisionBoxes playerBoxes,
                                List<MeshCollisionPhysicsMesh> physicsMeshes) {
    public MeshCollisionAsset {
        Objects.requireNonNull(session);
        Objects.requireNonNull(profile);
        Objects.requireNonNull(fingerprint);
        Objects.requireNonNull(physicsMode);
        Objects.requireNonNull(playerBoxes);
        physicsMeshes = List.copyOf(physicsMeshes);
    }
}
