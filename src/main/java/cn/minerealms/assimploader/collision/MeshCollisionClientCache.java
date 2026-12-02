package cn.minerealms.assimploader.collision;

import net.minecraft.resources.ResourceLocation;

import java.util.Map;
import java.util.UUID;

/** Last authoritative server snapshot received by this client connection. */
public final class MeshCollisionClientCache {
    private static volatile UUID session;
    private static volatile Map<ResourceLocation, MeshCollisionBoxes> boxes = Map.of();

    private MeshCollisionClientCache() {}

    public static synchronized void install(UUID sessionId, Map<ResourceLocation, MeshCollisionBoxes> snapshot) {
        if (sessionId == null) throw new IllegalArgumentException("Collision session is required");
        if (sessionId.equals(session)) return;
        if (snapshot.size() > 256) throw new IllegalArgumentException("Too many server mesh collision profiles");
        long total = snapshot.values().stream().mapToLong(value -> value.boxes().size()).sum();
        if (total > MeshCollisionBoxes.MAX_SNAPSHOT_BOXES) throw new IllegalArgumentException("Server mesh collision snapshot exceeds box limit");
        boxes = Map.copyOf(snapshot);
        session = sessionId;
        org.slf4j.LoggerFactory.getLogger("AssimpLoader").info(
                "[ASSIMPLOADER][COLLISION] Received world snapshot {}: {} profiles, {} boxes", sessionId, boxes.size(), total);
    }

    public static MeshCollisionBoxes get(ResourceLocation profile) { return boxes.get(profile); }
    public static UUID session() { return session; }
    public static synchronized void clear() { boxes = Map.of(); session = null; }
}
