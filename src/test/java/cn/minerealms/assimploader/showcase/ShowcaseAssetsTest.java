package cn.minerealms.assimploader.showcase;

import cn.minerealms.assimpshowcase.showcase.ShowcaseModel;

import cn.minerealms.assimploader.render.ModelVisibility;

import cn.minerealms.assimploader.core.AssimpModelLoader;
import cn.minerealms.assimploader.core.ModelImportMode;
import cn.minerealms.assimploader.collision.MeshCollisionDefinition;
import cn.minerealms.assimploader.collision.MeshCollisionFitter;
import cn.minerealms.assimploader.collision.MeshCollisionProfile;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ShowcaseAssetsTest {
    @Test
    void everyRegisteredExhibitHasACompleteModelResourceChain() throws Exception {
        for (ShowcaseModel model : ShowcaseModel.values()) {
            JsonObject state = json("blockstates/" + model.registryName() + ".json");
            JsonObject item = json("models/item/" + model.registryName() + ".json");
            String reference = "assimploader:showcase/" + model.modelName();
            assertEquals(reference, state.getAsJsonObject("variants").getAsJsonObject("").get("model").getAsString());
            assertEquals(reference, item.get("parent").getAsString());
            JsonObject geometry = json("models/showcase/" + model.modelName() + ".json");
            assertEquals("assimploader:assimp", geometry.get("loader").getAsString());
            assertEquals(model==ShowcaseModel.HIGHBONE_PROBE?"assimploader:models/validation/highbone_probe.glb":
                    "assimploader:models/showcase/" + model.modelName() + (model.modelName().startsWith("physics_")?".glb":".fbx"), geometry.get("model").getAsString());
            assertEquals(model.modelName().startsWith("ciws") || model==ShowcaseModel.HIGHBONE_PROBE ? "dynamic" : "static", geometry.get("mode").getAsString());
        }
    }

    @Test
    void allAssetsImportWithTheirIntendedTextureAndPivotContracts() throws Exception {
        AssimpModelLoader loader = new AssimpModelLoader();
        for (ShowcaseModel model : ShowcaseModel.values()) {
            var geometry=json("models/showcase/"+model.modelName()+".json");
            String resource=geometry.get("model").getAsString();
            String path="/assets/"+resource.replace(':','/');
            try (var stream = getClass().getResourceAsStream(path)) {
                assertNotNull(stream, model.modelName());
                boolean ciws = model.modelName().startsWith("ciws");
                var scene = loader.loadModelFromMemory(resource, stream.readAllBytes(),
                        geometry.get("mode").getAsString().equals("dynamic") ? ModelImportMode.DYNAMIC : ModelImportMode.STATIC);
                assertNotNull(scene, model.modelName());
                assertFalse(scene.getMeshes().isEmpty(), model.modelName());
                assertEquals(model.modelName().endsWith("textured") || model == ShowcaseModel.PBR_PROBE
                                || model == ShowcaseModel.PORTAL_PBR || model==ShowcaseModel.HIGHBONE_PROBE
                                || model==ShowcaseModel.PHYSICS_WOOD_COLUMN || model==ShowcaseModel.PHYSICS_CONCRETE_COLUMN
                                || model.modelName().startsWith("physics_fine_"),
                        scene.hasEmbeddedTextures(), model.modelName());
                if (scene.hasEmbeddedTextures()) {
                    for (var mesh : scene.getMeshes()) {
                        var material = scene.getMaterials().get(mesh.getMaterialIndex());
                        assertTrue(scene.findEmbeddedTextureIndex(material.getDiffuseTexture()) >= 0,
                                model.modelName() + ": embedded material reference " + material.getDiffuseTexture());
                    }
                }
                if (model == ShowcaseModel.PROBE_NO_UV) {
                    assertTrue(scene.getMeshes().stream().allMatch(mesh -> mesh.getTexCoords() == null));
                }
                if (ciws) {
                    String prefix = model == ShowcaseModel.CIWS_MATERIAL ? "CIWS_Material" : "CIWS_Textured";
                    assertNotNull(scene.findNodeByName(prefix + "_Yaw"));
                    assertNotNull(scene.findNodeByName(prefix + "_Pitch"));
                    assertNotNull(scene.findNodeByName(prefix + "_Rotor"));
                }
                for (var mesh : scene.getMeshes()) {
                    for (float value : mesh.getVertices()) assertTrue(Float.isFinite(value), model.modelName());
                }
            }
        }
    }

    @Test
    void bundledRocketFallbackHasANozzleAtTheWorldAnchor() throws Exception {
        try (var stream = getClass().getResourceAsStream("/assets/assimploader/models/showcase/rocket_engine.fbx")) {
            assertNotNull(stream);
            var scene = new AssimpModelLoader().loadModelFromMemory("rocket_engine.fbx", stream.readAllBytes(),
                    ModelImportMode.STATIC);
            assertNotNull(scene);
            var bounds = ModelVisibility.modelBounds(scene);
            assertEquals(0, bounds.minY, 0.01);
            assertEquals(4.6, bounds.maxY, 0.01);
            assertEquals(2.1485, bounds.getXsize(), 0.01);
            assertEquals(2.1485, bounds.getZsize(), 0.01);
            assertEquals(4976, scene.getMeshes().stream().mapToInt(mesh -> mesh.getIndices().length / 3).sum());
            assertFalse(ShowcaseModel.ROCKET_ENGINE.isGalleryExhibit());
        }
    }

    @Test
    void knifeDatapackProfileFitsServerMeshAndHonorsExclusions() throws Exception {
        String source = "/data/assimpshowcase/assimp_collision_models/showcase/knife_material.fbx";
        try (var stream = getClass().getResourceAsStream(source)) {
            assertNotNull(stream, source);
            var scene = new AssimpModelLoader().loadModelFromMemory(source, stream.readAllBytes(), ModelImportMode.DYNAMIC);
            assertNotNull(scene);
            JsonObject json;
            try (var profileStream = getClass().getResourceAsStream(
                    "/data/assimpshowcase/assimp_mesh_collisions/showcase/knife_material.json")) {
                assertNotNull(profileStream);
                json = JsonParser.parseReader(new InputStreamReader(profileStream, StandardCharsets.UTF_8)).getAsJsonObject();
            }
            var profile = MeshCollisionProfile.fromJson(
                    cn.minerealms.assimploader.util.ResourceLocations.of("assimpshowcase", "showcase/knife_material"), json);
            assertTrue(scene.getMeshes().stream().allMatch(mesh -> profile.definition().includes(scene, mesh)));
            var fit = MeshCollisionFitter.fit(scene, profile.definition());
            assertFalse(fit.boxes().isEmpty());
            assertEquals(scene.getMeshes().size(), fit.sampledMeshes());
            assertTrue(fit.boxes().size() > 128);
            assertEquals(fit.boxes().size(), fit.occupiedVoxels());
            assertTrue(fit.boxes().stream().allMatch(box -> Math.abs((box.maxX() - box.minX()) - (box.maxY() - box.minY())) < 1e-6));
            assertTrue(fit.boxes().stream().allMatch(box -> box.minY() >= -0.125f && box.maxY() <= 1.875f));

            var excludesEverything = new MeshCollisionDefinition(List.of("*"), List.of("*"), List.of(), List.of(),
                    .125f, 128, 250_000, 1_000_000, MeshCollisionDefinition.Fill.SURFACE);
            assertTrue(scene.getMeshes().stream().noneMatch(mesh -> excludesEverything.includes(scene, mesh)));
        }
    }

    @Test
    void sphereShowcaseUsesThreeConfiguredCubeSizesAndFilledCenters() throws Exception {
        try (var model = getClass().getResourceAsStream("/data/assimpshowcase/assimp_collision_models/showcase/pbr_probe.fbx");
             var stream = getClass().getResourceAsStream("/data/assimpshowcase/assimp_mesh_collisions/showcase/pbr_probe.json")) {
            assertNotNull(model);
            assertNotNull(stream);
            var profile = MeshCollisionProfile.fromJson(cn.minerealms.assimploader.util.ResourceLocations.of("assimpshowcase", "showcase/pbr_probe"),
                    JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject());
            var scene = new AssimpModelLoader().loadModelFromMemory("pbr_probe.fbx", model.readAllBytes(), ModelImportMode.DYNAMIC);
            var fit = MeshCollisionFitter.fit(scene, profile.definition());
            assertEquals(3, fit.sampledMeshes(), "Slope helper must be excluded; three spheres must remain");
            var sizes = fit.boxes().stream().map(box -> box.maxX() - box.minX()).collect(java.util.stream.Collectors.toSet());
            assertEquals(java.util.Set.of(.0625f, .125f, .25f), sizes,
                    scene.getMeshes().stream().map(mesh -> mesh.getName() + " @ " + scene.getNodeNameForMesh(mesh)).toList().toString());
            for (var box : fit.boxes()) {
                assertEquals(box.maxX() - box.minX(), box.maxY() - box.minY(), 1e-6);
                assertEquals(box.maxX() - box.minX(), box.maxZ() - box.minZ(), 1e-6);
            }
            assertEquals(fit.boxes().size(), fit.occupiedVoxels());
            for (float x : new float[]{-.84f, 0, .84f}) {
                assertTrue(fit.boxes().stream().anyMatch(box -> x >= box.minX() && x < box.maxX()
                        && .4f >= box.minY() && .4f < box.maxY() && 0 >= box.minZ() && 0 < box.maxZ()), "Unfilled sphere center " + x);
            }
        }
    }

    private JsonObject json(String path) throws Exception {
        try (var stream = getClass().getResourceAsStream("/assets/assimploader/" + path)) {
            assertNotNull(stream, path);
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
