package cn.minerealms.assimploader.collision;

import cn.minerealms.assimploader.core.AssimpModelLoader;
import cn.minerealms.assimploader.core.ModelImportMode;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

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

    private static cn.minerealms.assimploader.model.AssimpScene scene(String obj) {
        return new AssimpModelLoader().loadModelFromMemory("collision.obj", obj.getBytes(StandardCharsets.UTF_8), ModelImportMode.STATIC);
    }
}
