package cn.minerealms.assimploader.collision;

import cn.minerealms.assimploader.core.AssimpModelLoader;
import cn.minerealms.assimploader.core.ModelImportMode;
import cn.minerealms.assimploader.model.AssimpScene;
import cn.minerealms.assimploader.util.ResourceLocations;
import com.google.gson.JsonParser;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Per-world persisted mesh boxes. Inputs are sampled only while bootstrapping a server session. */
public final class MeshCollisionWorldData extends SavedData {
    public static final String DATA_KEY = "assimploader_mesh_collisions";
    private static final Logger LOGGER = LoggerFactory.getLogger("AssimpLoader");
    private static final int DATA_VERSION = 1;
    private static final int MAX_PROFILES = 256;
    private static final int MAX_WORLD_BOXES = MeshCollisionBoxes.MAX_SNAPSHOT_BOXES;
    private static final int MAX_DEPENDENCIES = 256;
    private static final long MAX_RESOURCE_BYTES = 64L * 1024 * 1024;
    private static final long MAX_PHYSICS_BYTES = 128L * 1024 * 1024;

    private final Map<ResourceLocation, Entry> entries = new LinkedHashMap<>();
    private UUID session = UUID.randomUUID();
    private boolean frozen;

    public MeshCollisionWorldData() {}

    public static MeshCollisionWorldData get(ServerLevel level) {
        DimensionDataStorage storage = level.getServer().overworld().getDataStorage();
        //? if forge {
        return storage.computeIfAbsent(MeshCollisionWorldData::load, MeshCollisionWorldData::new, DATA_KEY);
        //?}
        //? if neoforge {
        /*
        return storage.computeIfAbsent(new SavedData.Factory<>(MeshCollisionWorldData::new,
                (tag, registries) -> load(tag), null), DATA_KEY);
        *///?}
    }

    public static MeshCollisionWorldData load(CompoundTag root) {
        MeshCollisionWorldData data = new MeshCollisionWorldData();
        if (root.getInt("version") != DATA_VERSION) return data;
        ListTag profiles = root.getList("profiles", Tag.TAG_COMPOUND);
        if (profiles.size() > MAX_PROFILES) return data;
        for (Tag item : profiles) {
            try {
                CompoundTag tag = (CompoundTag) item;
                ResourceLocation id = ResourceLocations.parse(tag.getString("id"));
                int count = tag.getInt("boxesCount");
                if (count < 1 || count > MeshCollisionBoxes.MAX_BOXES_PER_PROFILE) throw new IllegalArgumentException("Invalid cached box count for " + id);
                ListTag boxesTag = tag.getList("boxes", Tag.TAG_COMPOUND);
                if (boxesTag.size() != count) throw new IllegalArgumentException("Corrupt cached collision boxes for " + id);
                List<MeshCollisionBoxes.Box> boxes = new ArrayList<>(count);
                for (Tag boxItem : boxesTag) {
                    CompoundTag box = (CompoundTag) boxItem;
                    boxes.add(new MeshCollisionBoxes.Box(box.getFloat("x0"), box.getFloat("y0"), box.getFloat("z0"),
                            box.getFloat("x1"), box.getFloat("y1"), box.getFloat("z1")));
                }
                int nx = tag.getInt("nx"), ny = tag.getInt("ny"), nz = tag.getInt("nz");
                int gridCells = tag.contains("gridCells") ? tag.getInt("gridCells") : Math.toIntExact((long) nx * ny * nz);
                MeshCollisionBoxes fit = new MeshCollisionBoxes(boxes, tag.getInt("meshes"), tag.getInt("vertices"),
                        tag.getInt("voxels"), nx, ny, nz, gridCells);
                Map<ResourceLocation, String> dependencies = new LinkedHashMap<>();
                ListTag deps = tag.getList("dependencies", Tag.TAG_COMPOUND);
                if (deps.size() > MAX_DEPENDENCIES) throw new IllegalArgumentException("Too many cached mesh dependencies");
                for (Tag depItem : deps) {
                    CompoundTag dep = (CompoundTag) depItem;
                    dependencies.put(ResourceLocations.parse(dep.getString("path")), dep.getString("hash"));
                }
                MeshCollisionDefinition.PhysicsMode mode = tag.contains("physicsMode")
                        ? MeshCollisionDefinition.PhysicsMode.valueOf(tag.getString("physicsMode"))
                        : MeshCollisionDefinition.PhysicsMode.CUBE;
                data.entries.put(id, new Entry(tag.getString("fingerprint"), tag.getString("definition"),
                        Map.copyOf(dependencies), fit, mode, List.of()));
            } catch (RuntimeException invalid) {
                LOGGER.warn("[ASSIMPLOADER][COLLISION] Discarding corrupt cached profile; it will be regenerated at startup", invalid);
            }
        }
        return data;
    }

    public static void bootstrap(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        if (overworld == null) return;
        MeshCollisionWorldData data = get(overworld);
        data.start(server.getResourceManager(), MeshCollisionRegistry.javaDefaults(), MeshCollisionRegistry.kubeJsOverrides());
    }

    /** Host startup entry point. Calling again after any reload cannot mutate this session. */
    public synchronized void start(ResourceManager manager, Map<ResourceLocation, MeshCollisionProfile> defaults,
                                   Map<ResourceLocation, MeshCollisionProfile> overrides) {
        if (frozen) return;
        Map<ResourceLocation, MeshCollisionProfile> profiles = new LinkedHashMap<>(defaults);
        manager.listResources("assimp_mesh_collisions", id -> id.getPath().endsWith(".json"))
                .entrySet().stream().sorted(Map.Entry.comparingByKey(Comparator.comparing(ResourceLocation::toString)))
                .forEach(resource -> {
                    ResourceLocation file = resource.getKey();
                    String path = file.getPath().substring("assimp_mesh_collisions/".length(), file.getPath().length() - 5);
                    ResourceLocation id = ResourceLocations.of(file.getNamespace(), path);
                    try {
                        byte[] json = read(manager, file);
                        MeshCollisionProfile profile = MeshCollisionProfile.fromJson(id,
                                JsonParser.parseString(new String(json, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject());
                        profiles.put(id, profile);
                    } catch (Exception failure) {
                        LOGGER.error("[ASSIMPLOADER][COLLISION] Invalid mesh collision profile {}", file, failure);
                    }
                });
        profiles.putAll(overrides);
        var enabled = profiles.entrySet().stream().filter(item -> item.getValue().enabled())
                .sorted(Map.Entry.comparingByKey(Comparator.comparing(ResourceLocation::toString))).toList();
        if (enabled.size() > MAX_PROFILES)
            LOGGER.error("[ASSIMPLOADER][COLLISION] {} enabled profiles exceed limit {}; skipping excess profiles in ID order",
                    enabled.size(), MAX_PROFILES);

        Map<ResourceLocation, Entry> next = new LinkedHashMap<>();
        int reused = 0, fitted = 0, failed = 0;
        long start = System.nanoTime();
        int totalBoxes = 0;
        long totalPhysicsBytes = 0;
        for (var item : enabled.stream().limit(MAX_PROFILES).toList()) {
            ResourceLocation id = item.getKey();
            MeshCollisionProfile profile = item.getValue();
            Entry old = entries.get(id);
            try {
                String definition = profile.canonical();
                boolean unchanged = old != null && old.definition.equals(definition) && old.dependenciesMatch(manager);
                if (unchanged && profile.definition().physicsMode() == MeshCollisionDefinition.PhysicsMode.CUBE) {
                    if (totalBoxes + old.boxes.boxes().size() > MAX_WORLD_BOXES)
                        throw new IllegalArgumentException("World mesh collision snapshot exceeds " + MAX_WORLD_BOXES + " boxes");
                    next.put(id, old);
                    totalBoxes += old.boxes.boxes().size();
                    totalPhysicsBytes += old.physicsBytes();
                    reused++;
                    continue;
                }
                Map<ResourceLocation, String> hashes = new LinkedHashMap<>();
                long[] consumedBytes = {0};
                AssimpScene scene = new AssimpModelLoader().loadModelFromResources(profile.model(), dependency -> {
                    if (hashes.size() >= MAX_DEPENDENCIES && !hashes.containsKey(dependency))
                        throw new IOException("Mesh collision dependency limit exceeded");
                    if (!dependency.getPath().startsWith("assimp_collision_models/"))
                        throw new IOException("Collision dependency escapes assimp_collision_models: " + dependency);
                    if (manager.getResource(dependency).isEmpty()) {
                        hashes.put(dependency, "missing");
                        throw new IOException("Missing collision dependency: " + dependency);
                    }
                    byte[] value = read(manager, dependency);
                    consumedBytes[0] += value.length;
                    if (consumedBytes[0] > MAX_RESOURCE_BYTES) throw new IOException("Mesh collision dependency byte budget exceeded");
                    hashes.put(dependency, sha256(value));
                    return value;
                }, ModelImportMode.DYNAMIC);
                List<MeshCollisionPhysicsMesh> physicsMeshes = profile.definition().physicsMode() == MeshCollisionDefinition.PhysicsMode.MESH
                        ? MeshCollisionFitter.physicsMeshes(scene, profile.definition()) : List.of();
                long physicsBytes = physicsMeshes.stream().mapToLong(mesh ->
                        12L * (mesh.vertexCount() + mesh.triangleCount())).sum();
                if (totalPhysicsBytes + physicsBytes > MAX_PHYSICS_BYTES)
                    throw new IllegalArgumentException("World physics mesh byte budget exceeded");
                MeshCollisionBoxes boxes = unchanged ? old.boxes : MeshCollisionFitter.fit(scene, profile.definition());
                if (totalBoxes + boxes.boxes().size() > MAX_WORLD_BOXES)
                    throw new IllegalArgumentException("World mesh collision snapshot exceeds " + MAX_WORLD_BOXES + " boxes");
                String fingerprint = fingerprint(definition, hashes);
                next.put(id, new Entry(fingerprint, definition, Map.copyOf(hashes), boxes,
                        profile.definition().physicsMode(), physicsMeshes));
                totalBoxes += boxes.boxes().size();
                totalPhysicsBytes += physicsBytes;
                fitted++;
                LOGGER.info("[ASSIMPLOADER][COLLISION] Fitted {}: {} meshes, {} vertices, {}/{} occupied/grid cells, {} boxes, cubeSize={}, meshRules={}, mergeBoxes={}",
                        id, boxes.sampledMeshes(), boxes.sampledVertices(), boxes.occupiedVoxels(), boxes.sampledGridCells(),
                        boxes.boxes().size(), profile.definition().cubeSize(), profile.definition().meshRules().size(), profile.definition().mergeBoxes());
            } catch (Exception | LinkageError failure) {
                failed++;
                if (old != null && totalBoxes + old.boxes.boxes().size() <= MAX_WORLD_BOXES
                        && totalPhysicsBytes + old.physicsBytes() <= MAX_PHYSICS_BYTES) {
                    next.put(id, old);
                    totalBoxes += old.boxes.boxes().size();
                    totalPhysicsBytes += old.physicsBytes();
                }
                LOGGER.error("[ASSIMPLOADER][COLLISION] Failed to build {}; retaining previous cached boxes when available", id, failure);
            }
        }
        entries.clear();
        entries.putAll(next);
        session = UUID.randomUUID();
        frozen = true;
        setDirty();
        LOGGER.info("[ASSIMPLOADER][COLLISION] World snapshot {} profiles: {} fitted, {} cached, {} failed in {} ms",
                entries.size(), fitted, reused, failed, (System.nanoTime() - start) / 1_000_000L);
    }

    private static byte[] read(ResourceManager manager, ResourceLocation location) throws IOException {
        var resource = manager.getResource(location).orElseThrow(() -> new IOException("Missing server collision resource: " + location));
        try (var input = resource.open(); var output = new java.io.ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            long total = 0;
            int count;
            while ((count = input.read(buffer)) >= 0) {
                total += count;
                if (total > MAX_RESOURCE_BYTES) throw new IOException("Collision resource exceeds byte limit: " + location);
                output.write(buffer, 0, count);
            }
            return output.toByteArray();
        }
    }

    private static String sha256(byte[] value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value)); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    private static String fingerprint(String definition, Map<ResourceLocation, String> dependencies) {
        StringBuilder value = new StringBuilder(definition);
        dependencies.entrySet().stream().sorted(Map.Entry.comparingByKey(Comparator.comparing(ResourceLocation::toString)))
                .forEach(entry -> value.append('|').append(entry.getKey()).append('=').append(entry.getValue()));
        return sha256(value.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    public Map<ResourceLocation, MeshCollisionBoxes> snapshot() {
        Map<ResourceLocation, MeshCollisionBoxes> result = new LinkedHashMap<>();
        entries.forEach((id, entry) -> result.put(id, entry.boxes));
        return Map.copyOf(result);
    }

    public UUID session() { return session; }
    public MeshCollisionBoxes get(ResourceLocation id) { Entry value = entries.get(id); return value == null ? null : value.boxes; }
    public MeshCollisionAsset asset(ResourceLocation id) {
        Entry value = entries.get(id);
        return value == null ? null : new MeshCollisionAsset(session, id, value.fingerprint, value.physicsMode,
                value.boxes, value.physicsMeshes);
    }

    public CompoundTag saveData(CompoundTag root) {
        root.putInt("version", DATA_VERSION);
        root.putString("session", session.toString());
        ListTag profiles = new ListTag();
        entries.forEach((id, entry) -> {
            CompoundTag tag = new CompoundTag();
            tag.putString("id", id.toString());
            tag.putString("fingerprint", entry.fingerprint);
            tag.putString("definition", entry.definition);
            tag.putString("physicsMode", entry.physicsMode.name());
            tag.putInt("meshes", entry.boxes.sampledMeshes());
            tag.putInt("vertices", entry.boxes.sampledVertices());
            tag.putInt("voxels", entry.boxes.occupiedVoxels());
            tag.putInt("gridCells", entry.boxes.sampledGridCells());
            tag.putInt("nx", entry.boxes.resolutionCellsX()); tag.putInt("ny", entry.boxes.resolutionCellsY()); tag.putInt("nz", entry.boxes.resolutionCellsZ());
            tag.putInt("boxesCount", entry.boxes.boxes().size());
            ListTag boxes = new ListTag();
            for (var box : entry.boxes.boxes()) {
                CompoundTag item = new CompoundTag();
                item.putFloat("x0", box.minX()); item.putFloat("y0", box.minY()); item.putFloat("z0", box.minZ());
                item.putFloat("x1", box.maxX()); item.putFloat("y1", box.maxY()); item.putFloat("z1", box.maxZ());
                boxes.add(item);
            }
            tag.put("boxes", boxes);
            ListTag dependencies = new ListTag();
            entry.dependencies.forEach((path, hash) -> {
                CompoundTag dependency = new CompoundTag(); dependency.putString("path", path.toString()); dependency.putString("hash", hash);
                dependencies.add(dependency);
            });
            if (entry.dependencies.size() > MAX_DEPENDENCIES)
                throw new IllegalStateException("Mesh collision profile has too many dependencies: " + id);
            tag.put("dependencies", dependencies);
            profiles.add(tag);
        });
        root.put("profiles", profiles);
        return root;
    }

    //? if forge {
    @Override public CompoundTag save(CompoundTag root) { return saveData(root); }
    //?}
    //? if neoforge {
    /*
    @Override public CompoundTag save(CompoundTag root, net.minecraft.core.HolderLookup.Provider registries) {
        return saveData(root);
    }
    *///?}

    private record Entry(String fingerprint, String definition, Map<ResourceLocation, String> dependencies,
                         MeshCollisionBoxes boxes, MeshCollisionDefinition.PhysicsMode physicsMode,
                         List<MeshCollisionPhysicsMesh> physicsMeshes) {
        long physicsBytes() {
            return physicsMeshes.stream().mapToLong(mesh -> 12L * (mesh.vertexCount() + mesh.triangleCount())).sum();
        }
        boolean dependenciesMatch(ResourceManager manager) {
            try {
                for (var dependency : dependencies.entrySet())
                    if (dependency.getValue().equals("missing")) {
                        if (manager.getResource(dependency.getKey()).isPresent()) return false;
                    } else if (!dependency.getValue().equals(sha256(read(manager, dependency.getKey())))) return false;
                return !dependencies.isEmpty();
            } catch (IOException | RuntimeException invalid) { return false; }
        }
    }
}
