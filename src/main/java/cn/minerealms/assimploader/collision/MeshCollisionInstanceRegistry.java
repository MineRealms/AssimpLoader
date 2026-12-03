package cn.minerealms.assimploader.collision;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** Loaded block instances for optional server-side physics bridges; no mesh work occurs here. */
public final class MeshCollisionInstanceRegistry {
    public record Instance(UUID token, BlockPos position, ResourceLocation profile, UUID persistentId) {
        public Instance(UUID token, BlockPos position, ResourceLocation profile) { this(token, position, profile, token); }
    }
    public record Snapshot(long revision, List<Instance> instances) {
        public Snapshot { instances = List.copyOf(instances); }
    }

    private static final Map<ServerLevel, State> LEVELS = new WeakHashMap<>();

    private MeshCollisionInstanceRegistry() { }

    public static UUID register(ServerLevel level, BlockPos position, ResourceLocation profile) {
        return register(level, position, profile, UUID.randomUUID());
    }

    public static UUID register(ServerLevel level, BlockPos position, ResourceLocation profile, UUID persistentId) {
        requireServerThread(level);
        if (position == null || profile == null || persistentId == null) throw new IllegalArgumentException("Incomplete model instance identity");
        State state = LEVELS.computeIfAbsent(level, ignored -> new State());
        UUID token = UUID.randomUUID();
        state.instances.put(position.asLong(), new Instance(token, position.immutable(), profile, persistentId));
        state.revision++;
        return token;
    }

    public static void unregister(ServerLevel level, BlockPos position, UUID token) {
        if (token == null) return;
        requireServerThread(level);
        State state = LEVELS.get(level);
        if (state == null) return;
        Instance current = state.instances.get(position.asLong());
        if (current != null && current.token().equals(token)) {
            state.instances.remove(position.asLong());
            state.revision++;
        }
    }

    public static Snapshot snapshot(ServerLevel level) {
        requireServerThread(level);
        State state = LEVELS.get(level);
        return state == null ? new Snapshot(0, List.of())
                : new Snapshot(state.revision, List.copyOf(state.instances.values()));
    }

    public static long revision(ServerLevel level) {
        requireServerThread(level);
        State state = LEVELS.get(level);
        return state == null ? 0 : state.revision;
    }

    public static void clear(ServerLevel level) {
        LEVELS.remove(level);
    }

    private static void requireServerThread(ServerLevel level) {
        if (level == null || level.getServer() == null || !level.getServer().isSameThread())
            throw new IllegalStateException("Mesh collision instances are server-thread confined");
    }

    private static final class State {
        private long revision;
        private final Map<Long, Instance> instances = new HashMap<>();
    }
}
