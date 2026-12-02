package cn.minerealms.assimploader.collision;

import cn.minerealms.assimploader.core.AssimpModelLoader;
import cn.minerealms.assimploader.core.ModelImportMode;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

class MeshCollisionFitterTest {
    static final String CUBE = "o cube\n"
            + "v 0 0 0\nv 1 0 0\nv 1 1 0\nv 0 1 0\nv 0 0 1\nv 1 0 1\nv 1 1 1\nv 0 1 1\n"
            + "f 1 4 3 2\nf 5 6 7 8\nf 1 2 6 5\nf 2 3 7 6\nf 3 4 8 7\nf 4 1 5 8\n";

    @Test void closedCubeFillsInteriorAndProducesBoundedBoxes() {
        var scene = scene(CUBE);
        var profile = new MeshCollisionDefinition(List.of(), List.of(), List.of(), List.of(), .25f,
                128, 100, 100_000, MeshCollisionDefinition.Fill.SOLID);
        var result = MeshCollisionFitter.fit(scene, profile);
        assertFalse(result.boxes().isEmpty());
        assertTrue(result.sampledVertices() >= 8);
        assertTrue(result.occupiedVoxels() >= 64);
        assertTrue(result.boxes().size() <= 128);
        for (var box : result.boxes()) {
            assertTrue(box.minX() >= 0);
            assertTrue(box.maxX() <= 1.001f);
            assertTrue(box.minY() >= 0);
            assertTrue(box.maxY() <= 1.001f);
            assertTrue(box.minZ() >= -1.001f);
            assertTrue(box.maxZ() <= .001f);
        }
    }

    @Test void surfaceModeKeepsInteriorOpenAndExclusionsOverrideIncludes() {
        var scene = scene(CUBE);
        var surface = new MeshCollisionDefinition(List.of("*"), List.of("ignored*"), List.of(), List.of(), .25f,
                128, 100, 100_000, MeshCollisionDefinition.Fill.SURFACE);
        var result = MeshCollisionFitter.fit(scene, surface);
        int center = 2;
        boolean centerOccupied = result.boxes().stream().anyMatch(box ->
                center * .25f >= box.minX() && center * .25f < box.maxX()
                        && center * .25f >= box.minY() && center * .25f < box.maxY()
                        && -center * .25f >= box.minZ() && -center * .25f < box.maxZ());
        assertFalse(centerOccupied);

        var excluded = new MeshCollisionDefinition(List.of("*"), List.of("cube"), List.of(), List.of(), .25f,
                128, 100, 100_000, MeshCollisionDefinition.Fill.SOLID);
        assertThrows(IllegalArgumentException.class, () -> MeshCollisionFitter.fit(scene, excluded));
    }

    @Test void dynamicNodeTransformsAndNodeFiltersAreAppliedBeforeFitting() {
        var scene = new AssimpModelLoader().loadModelFromMemory("collision.obj", CUBE.getBytes(StandardCharsets.UTF_8), ModelImportMode.DYNAMIC);
        scene.getRootNode().getTransformation().translate(2, 3, 4);
        var selected = new MeshCollisionDefinition(List.of(), List.of(), List.of("cube"), List.of(), .25f,
                128, 100, 100_000, MeshCollisionDefinition.Fill.SOLID);
        var boxes = MeshCollisionFitter.fit(scene, selected).boxes();
        assertEquals(2, boxes.stream().mapToDouble(MeshCollisionBoxes.Box::minX).min().orElseThrow(), 1e-5);
        assertEquals(4, boxes.stream().mapToDouble(MeshCollisionBoxes.Box::maxY).max().orElseThrow(), 1e-5);
        assertEquals(3, boxes.stream().mapToDouble(MeshCollisionBoxes.Box::minZ).min().orElseThrow(), 1e-5);
        var excluded = new MeshCollisionDefinition(List.of(), List.of(), List.of("cube"), List.of("cube"), .25f,
                128, 100, 100_000, MeshCollisionDefinition.Fill.SOLID);
        assertThrows(IllegalArgumentException.class, () -> MeshCollisionFitter.fit(scene, excluded));
    }

    @Test void fittingRejectsWorkAboveConfiguredBudgets() {
        var scene = scene(CUBE);
        assertThrows(IllegalArgumentException.class, () -> MeshCollisionFitter.fit(scene,
                new MeshCollisionDefinition(List.of(), List.of(), List.of(), List.of(), .25f,
                        128, 3, 100_000, MeshCollisionDefinition.Fill.SOLID)));
        assertThrows(IllegalArgumentException.class, () -> MeshCollisionFitter.fit(scene,
                new MeshCollisionDefinition(List.of(), List.of(), List.of(), List.of(), .125f,
                        128, 100, 64, MeshCollisionDefinition.Fill.SOLID)));
    }

    @Test void jsonSchemaRejectsUnknownKeysAndEnforcesBudgets() {
        assertEquals(.125f, MeshCollisionDefinition.fromJson(JsonParser.parseString("{}").getAsJsonObject()).resolution());
        var parsed = MeshCollisionDefinition.fromJson(JsonParser.parseString("{\"meshIncludes\":[\"hair_*\"],\"fill\":\"solid\"}").getAsJsonObject());
        assertEquals(MeshCollisionDefinition.Fill.SOLID, parsed.fill());
        assertThrows(IllegalArgumentException.class, () -> MeshCollisionDefinition.fromJson(
                JsonParser.parseString("{\"resolution\":0.001}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class, () -> MeshCollisionDefinition.fromJson(
                JsonParser.parseString("{\"surprise\":true}").getAsJsonObject()));
    }

    @Test void meshModeExportsTransformedSubmeshesAndMaterialKeysSeparatelyFromPlayerCubes() {
        var scene = new AssimpModelLoader().loadModelFromMemory("collision.obj", CUBE.getBytes(StandardCharsets.UTF_8),
                ModelImportMode.DYNAMIC);
        scene.getRootNode().getTransformation().translate(2, 3, 4);
        var definition = definition("{\"physicsMode\":\"mesh\",\"materialRules\":["
                + "{\"mesh\":\"cube\",\"node\":\"cube\",\"surface\":\"phyworks:steel\"}]}");
        assertEquals(MeshCollisionDefinition.PhysicsMode.MESH, definition.physicsMode());
        assertEquals("phyworks:steel", definition.surface("cube", "cube", "anything"));
        assertEquals("default", definition.surface("other", "cube", "anything"));
        var cubes = MeshCollisionFitter.fit(scene, definition);
        var meshes = MeshCollisionFitter.physicsMeshes(scene, definition);
        assertFalse(cubes.boxes().isEmpty());
        assertEquals(1, meshes.size());
        assertEquals("cube", meshes.get(0).mesh());
        assertEquals("cube", meshes.get(0).node());
        assertEquals("phyworks:steel", meshes.get(0).surface());
        assertEquals(12, meshes.get(0).triangleCount());
        assertEquals(2f, meshes.get(0).vertices()[0], 1e-5f);
        assertEquals(3f, meshes.get(0).vertices()[1], 1e-5f);
        assertEquals(meshes.get(0).vertexCount() * 3, meshes.get(0).normals().length);
        assertTrue(meshes.get(0).byteSize() > 12L * (meshes.get(0).vertexCount() + meshes.get(0).triangleCount()));
        assertNotEquals(MeshCollisionDefinition.defaults().canonical(), definition.canonical());
    }

    @Test void exportedSurfaceAttributesAreOptionalValidatedAndDefensivelyCopied() {
        float[] points = {0,0,0,1,0,0,0,1,0}, uv = {0,0,1,0,0,1};
        var mesh = new MeshCollisionPhysicsMesh("m", "n", "source", "wood", points, new int[]{0,1,2}, null, uv, null);
        uv[0]=99; points[0]=99;
        assertEquals(0,mesh.vertices()[0]); assertEquals(0,mesh.texCoords()[0]);
        var copy=mesh.texCoords();copy[0]=99;assertEquals(0,mesh.texCoords()[0]);
        assertEquals(0,mesh.normals().length);
        assertThrows(IllegalArgumentException.class,()->new MeshCollisionPhysicsMesh("m","n","s","w",
                mesh.vertices(),mesh.triangles(),null,new float[]{Float.NaN,0,0,0,0,0},null));
    }

    @Test void sphereIsFilledWithEqualCubesAndRetainsItsSteppedRoundOutline() {
        var scene = scene(sphere());
        var coarse = MeshCollisionFitter.fit(scene, definition("{\"cubeSize\":0.25}"));
        var fine = MeshCollisionFitter.fit(scene, definition("{\"cubeSize\":0.125}"));
        assertTrue(fine.boxes().size() > coarse.boxes().size() * 4);
        assertTrue(fine.boxes().size() > 128);
        assertEquals(fine.occupiedVoxels(), fine.boxes().size());
        for (var box : fine.boxes()) {
            assertCube(box, .125f);
            double x = (box.minX() + box.maxX()) / 2, y = (box.minY() + box.maxY()) / 2, z = (box.minZ() + box.maxZ()) / 2;
            assertTrue(Math.sqrt(x * x + y * y + z * z) <= 1 + Math.sqrt(3) * .125, "Cube is outside the sphere cover");
        }
        for (float x = -.75f; x <= .75f; x += .125f)
            for (float y = -.75f; y <= .75f; y += .125f)
                for (float z = -.75f; z <= .75f; z += .125f)
                    if (x * x + y * y + z * z < .75f * .75f)
                        assertTrue(contains(fine, x, y, z), "Missing solid sphere interior");
        assertFalse(contains(fine, .9f, .9f, .9f), "Sphere was replaced with its enclosing AABB");
        assertTrue(fine.boxes().stream().anyMatch(box -> box.maxY() == 1));
    }

    @Test void perMeshCubeSizesAndNodeRulesSurviveOneCombinedFit() {
        var scene = new AssimpModelLoader().loadModelFromMemory("meshes.obj",
                (CUBE + CUBE.replace("o cube", "o fine")).getBytes(StandardCharsets.UTF_8), ModelImportMode.DYNAMIC);
        assertNotNull(scene.findNodeByName("fine"));
        scene.findNodeByName("fine").getTransformation().translate(2, 0, 0);
        var rules = definition("{\"cubeSize\":0.5,\"meshRules\":["
                + "{\"mesh\":\"*\",\"cubeSize\":0.5},"
                + "{\"mesh\":\"fine\",\"node\":\"fine\",\"cubeSize\":0.25}]}");
        assertEquals(.25f, rules.cubeSize("fine", "fine"));
        assertEquals(.5f, rules.cubeSize("fine", "other"));
        var result = MeshCollisionFitter.fit(scene, rules);
        assertEquals(2, result.sampledMeshes());
        assertEquals(72, result.boxes().size());
        assertEquals(72, result.sampledGridCells());
        for (var box : result.boxes()) assertCube(box, box.minX() >= 2 ? .25f : .5f);
        assertFalse(contains(result, 1.5f, .5f, -.5f), "Distinct mesh grids must not fill the gap");
        var excluded = definition("{\"meshExcludes\":[\"fine\"],\"cubeSize\":0.5,"
                + "\"meshRules\":[{\"mesh\":\"fine\",\"cubeSize\":0.25}]}");
        assertEquals(1, MeshCollisionFitter.fit(scene, excluded).sampledMeshes());
        assertNotEquals(rules.canonical(), excluded.canonical());
    }

    @Test void cubeModeBudgetFailsWithoutReplacingTheShapeAndMergeIsExplicit() {
        var scene = scene(CUBE);
        assertThrows(IllegalArgumentException.class, () -> MeshCollisionFitter.fit(scene,
                definition("{\"cubeSize\":0.125,\"maxBoxes\":128}")));
        var merged = MeshCollisionFitter.fit(scene,
                definition("{\"cubeSize\":0.125,\"maxBoxes\":128,\"mergeBoxes\":true}"));
        assertEquals(1, merged.boxes().size());
        assertEquals(512, merged.occupiedVoxels());
        assertThrows(IllegalArgumentException.class, () -> definition("{\"cubeSize\":0.125,\"resolution\":0.25}"));
        assertThrows(IllegalArgumentException.class, () -> definition("{\"mergeBoxes\":\"true\"}"));
        assertThrows(IllegalArgumentException.class, () -> definition("{\"meshRules\":[{\"mesh\":\"*\",\"cubeSize\":0.001}]}"));
        assertThrows(IllegalArgumentException.class, () -> definition("{\"meshRules\":[{\"mesh\":\"*\",\"surprise\":1}]}"));
    }

    private static MeshCollisionDefinition definition(String json) {
        return MeshCollisionDefinition.fromJson(JsonParser.parseString(json).getAsJsonObject());
    }

    private static void assertCube(MeshCollisionBoxes.Box box, float size) {
        assertEquals(size, box.maxX() - box.minX(), 1e-6);
        assertEquals(size, box.maxY() - box.minY(), 1e-6);
        assertEquals(size, box.maxZ() - box.minZ(), 1e-6);
    }

    private static boolean contains(MeshCollisionBoxes fit, float x, float y, float z) {
        return fit.boxes().stream().anyMatch(box -> x >= box.minX() && x < box.maxX()
                && y >= box.minY() && y < box.maxY() && z >= box.minZ() && z < box.maxZ());
    }

    private static String sphere() {
        int rings = 12, segments = 24;
        StringBuilder obj = new StringBuilder("o sphere\n");
        for (int y = 0; y <= rings; y++) {
            double latitude = Math.PI * y / rings;
            for (int x = 0; x < segments; x++) {
                double longitude = Math.PI * 2 * x / segments;
                obj.append(String.format(Locale.ROOT, "v %.8f %.8f %.8f%n", Math.sin(latitude) * Math.cos(longitude),
                        Math.cos(latitude), Math.sin(latitude) * Math.sin(longitude)));
            }
        }
        for (int y = 0; y < rings; y++) for (int x = 0; x < segments; x++) {
            int a = y * segments + x + 1, b = y * segments + (x + 1) % segments + 1;
            int c = b + segments, d = a + segments;
            if (y > 0) obj.append("f ").append(a).append(' ').append(d).append(' ').append(b).append('\n');
            if (y + 1 < rings) obj.append("f ").append(b).append(' ').append(d).append(' ').append(c).append('\n');
        }
        return obj.toString();
    }

    private static cn.minerealms.assimploader.model.AssimpScene scene(String obj) {
        return new AssimpModelLoader().loadModelFromMemory("collision.obj", obj.getBytes(StandardCharsets.UTF_8), ModelImportMode.STATIC);
    }
}
