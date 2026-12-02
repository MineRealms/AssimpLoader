package cn.minerealms.assimploader.collision;

import cn.minerealms.assimploader.util.ResourceLocations;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class MeshCollisionWorldDataTest {
    private static final ResourceLocation ID = ResourceLocations.of("test", "cube");
    private static final ResourceLocation MODEL = ResourceLocations.of("test", "assimp_collision_models/cube.obj");
    private static final ResourceLocation JSON = ResourceLocations.of("test", "assimp_mesh_collisions/cube.json");
    private static final MeshCollisionProfile PROFILE = new MeshCollisionProfile(ID, MODEL, MeshCollisionDefinition.defaults());

    @Test void physicsModeAndMeshMaterialsOnlyChangeWhenWorldSessionRestarts() {
        var resources = new Resources();
        resources.put(MODEL, MeshCollisionFitterTest.CUBE);
        var cube = new MeshCollisionWorldData();
        cube.start(resources, Map.of(ID, PROFILE), Map.of());
        assertEquals(MeshCollisionDefinition.PhysicsMode.CUBE, cube.asset(ID).physicsMode());
        assertTrue(cube.asset(ID).physicsMeshes().isEmpty());
        var meshProfile = MeshCollisionProfile.fromJson(ID, MODEL,
                "{\"physicsMode\":\"MESH\",\"materialRules\":[{\"mesh\":\"cube\",\"surface\":\"phyworks:steel\"}]}");
        cube.start(resources, Map.of(ID, meshProfile), Map.of());
        assertEquals(MeshCollisionDefinition.PhysicsMode.CUBE, cube.asset(ID).physicsMode());
        var mesh = MeshCollisionWorldData.load(cube.saveData(new CompoundTag()));
        mesh.start(resources, Map.of(ID, meshProfile), Map.of());
        assertEquals(MeshCollisionDefinition.PhysicsMode.MESH, mesh.asset(ID).physicsMode());
        assertEquals(1, mesh.asset(ID).physicsMeshes().size());
        assertEquals("phyworks:steel", mesh.asset(ID).physicsMeshes().get(0).surface());
        assertFalse(mesh.asset(ID).playerBoxes().boxes().isEmpty());
        var persisted = MeshCollisionWorldData.load(mesh.saveData(new CompoundTag()));
        var cachedBoxes = persisted.get(ID);
        persisted.start(resources, Map.of(ID, meshProfile), Map.of());
        assertSame(cachedBoxes, persisted.asset(ID).playerBoxes());
        assertFalse(persisted.asset(ID).physicsMeshes().isEmpty());
    }

    @Test void liveSnapshotIsFrozenAndChangedGeometryOnlyRebuildsAfterRestart() {
        var resources = new Resources();
        resources.put(MODEL, MeshCollisionFitterTest.CUBE);
        var first = new MeshCollisionWorldData();
        first.start(resources, Map.of(ID, PROFILE), Map.of());
        var original = first.get(ID);
        assertNotNull(original);
        var session = first.session();

        resources.put(MODEL, MeshCollisionFitterTest.CUBE.replace("v 1 ", "v 2 "));
        first.start(resources, Map.of(), Map.of());
        assertSame(original, first.get(ID));
        assertEquals(session, first.session());

        var next = MeshCollisionWorldData.load(first.saveData(new CompoundTag()));
        next.start(resources, Map.of(ID, PROFILE), Map.of());
        assertNotEquals(original.boxes(), next.get(ID).boxes());
        assertNotEquals(session, next.session());
        assertEquals(2, next.get(ID).boxes().stream().mapToDouble(MeshCollisionBoxes.Box::maxX).max().orElseThrow(), 1e-5);
    }

    @Test void unchangedInputsReusePersistedBoxesAndInvalidReplacementRetainsThem() {
        var resources = new Resources();
        resources.put(MODEL, MeshCollisionFitterTest.CUBE);
        var first = new MeshCollisionWorldData();
        first.start(resources, Map.of(ID, PROFILE), Map.of());
        var cached = MeshCollisionWorldData.load(first.saveData(new CompoundTag()));
        var persisted = cached.get(ID);
        cached.start(resources, Map.of(ID, PROFILE), Map.of());
        assertSame(persisted, cached.get(ID));

        resources.put(MODEL, "invalid mesh");
        var broken = MeshCollisionWorldData.load(cached.saveData(new CompoundTag()));
        var fallback = broken.get(ID);
        broken.start(resources, Map.of(ID, PROFILE), Map.of());
        assertSame(fallback, broken.get(ID));
    }

    @Test void changedMeshGridRuleOnlyReplacesCubesAtTheNextWorldStart() {
        var resources = new Resources();
        resources.put(MODEL, MeshCollisionFitterTest.CUBE);
        var first = new MeshCollisionWorldData();
        first.start(resources, Map.of(ID, PROFILE), Map.of());
        var original = first.get(ID);
        var changed = MeshCollisionProfile.fromJson(ID, MODEL,
                "{\"meshRules\":[{\"mesh\":\"cube\",\"cubeSize\":0.25}]}");
        first.start(resources, Map.of(ID, changed), Map.of());
        assertSame(original, first.get(ID));
        var next = MeshCollisionWorldData.load(first.saveData(new CompoundTag()));
        next.start(resources, Map.of(ID, changed), Map.of());
        assertEquals(512, original.boxes().size());
        assertEquals(64, next.get(ID).boxes().size());
        var saved = MeshCollisionWorldData.load(next.saveData(new CompoundTag()));
        assertEquals(next.get(ID), saved.get(ID));
    }

    @Test void datapackAndKubeJsOverridesRespectPrecedenceWithoutMutatingLiveSnapshot() {
        var resources = new Resources();
        resources.put(MODEL, MeshCollisionFitterTest.CUBE);
        resources.put(JSON, "{\"model\":\"test:assimp_collision_models/cube.obj\",\"enabled\":false}");
        var disabled = new MeshCollisionWorldData();
        disabled.start(resources, Map.of(ID, PROFILE), Map.of());
        assertNull(disabled.get(ID));

        var overridden = new MeshCollisionWorldData();
        overridden.start(resources, Map.of(ID, PROFILE), Map.of(ID, PROFILE));
        assertNotNull(overridden.get(ID));
        var boxes = overridden.get(ID);
        overridden.start(resources, Map.of(), Map.of());
        assertSame(boxes, overridden.get(ID));

        var next = MeshCollisionWorldData.load(overridden.saveData(new CompoundTag()));
        next.start(resources, Map.of(ID, PROFILE), Map.of());
        assertTrue(next.snapshot().isEmpty());
    }

    @Test void clientCacheKeepsSessionStableAndClearsOnDisconnect() {
        try {
            var resources = new Resources();
            resources.put(MODEL, MeshCollisionFitterTest.CUBE);
            var server = new MeshCollisionWorldData();
            server.start(resources, Map.of(ID, PROFILE), Map.of());
            MeshCollisionClientCache.install(server.session(), server.snapshot());
            var boxes = MeshCollisionClientCache.get(ID);
            MeshCollisionClientCache.install(server.session(), Map.of());
            assertSame(boxes, MeshCollisionClientCache.get(ID));
            MeshCollisionClientCache.clear();
            assertNull(MeshCollisionClientCache.session());
            assertNull(MeshCollisionClientCache.get(ID));
            MeshCollisionClientCache.install(server.session(), server.snapshot());
            assertSame(boxes, MeshCollisionClientCache.get(ID));
        } finally {
            MeshCollisionClientCache.clear();
        }
    }

    private static final class Resources implements ResourceManager {
        private final Map<ResourceLocation, Resource> values = new HashMap<>();
        void put(ResourceLocation location, String text) {
            byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
            values.put(location, new Resource(null, () -> new ByteArrayInputStream(bytes)));
        }
        @Override public Optional<Resource> getResource(ResourceLocation location) { return Optional.ofNullable(values.get(location)); }
        @Override public Set<String> getNamespaces() { return Set.of("test"); }
        @Override public List<Resource> getResourceStack(ResourceLocation location) { return getResource(location).stream().toList(); }
        @Override public Map<ResourceLocation, Resource> listResources(String path, Predicate<ResourceLocation> filter) {
            return values.entrySet().stream().filter(entry -> entry.getKey().getPath().startsWith(path + "/") && filter.test(entry.getKey()))
                    .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        }
        @Override public Map<ResourceLocation, List<Resource>> listResourceStacks(String path, Predicate<ResourceLocation> filter) {
            return listResources(path, filter).entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, entry -> List.of(entry.getValue())));
        }
        @Override public Stream<PackResources> listPacks() { return Stream.empty(); }
    }
}
