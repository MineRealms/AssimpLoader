package cn.minerealms.assimploader.showcase;

import cn.minerealms.assimploader.collision.MeshCollisionDefinition;
import cn.minerealms.assimploader.collision.MeshCollisionFitter;
import cn.minerealms.assimploader.collision.MeshCollisionPhysicsMesh;
import cn.minerealms.assimploader.collision.MeshCollisionProfile;
import cn.minerealms.assimploader.core.AssimpModelLoader;
import cn.minerealms.assimploader.core.ModelImportMode;
import cn.minerealms.assimploader.model.AssimpScene;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class FinePhysicsAssetsTest {
    private record Expected(String name,double width,double height,double depth,double volume,int meshes){}
    private static final List<Expected> ASSETS=List.of(
            new Expected("street_lamp",.63,2.9675,.135,.00154086755,2),
            new Expected("drink_can",.066,.122,.066,5.16863152e-6,1),
            new Expected("pine_slat",.04,1,.02,.0008,1),
            new Expected("glass_pane",.28,.35,.003,.000294,1),
            new Expected("steel_plate",.25,.25,.001,.0000625,1),
            new Expected("glass_bottle",.055,.19,.055,.0000620511069,1));

    @Test void importedPropsKeepMetricBoundsClosedWallsAndMaterialVolume() throws Exception {
        for(var expected:ASSETS){
            var scene=scene(expected.name());var meshes=MeshCollisionFitter.physicsMeshes(scene,profile(expected.name()).definition());
            assertEquals(expected.meshes(),meshes.size(),expected.name());
            double[] bounds={Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY,
                    Double.NEGATIVE_INFINITY,Double.NEGATIVE_INFINITY,Double.NEGATIVE_INFINITY};
            double volume=0;
            for(var mesh:meshes){
                float[] vertices=mesh.vertices();for(int i=0;i<vertices.length;i+=3)for(int a=0;a<3;a++){
                    bounds[a]=Math.min(bounds[a],vertices[i+a]);bounds[a+3]=Math.max(bounds[a+3],vertices[i+a]);
                }
                double partVolume=signedVolume(mesh);assertTrue(partVolume>0,mesh.mesh()+" winding");volume+=partVolume;
                assertClosed(mesh);
                assertEquals(mesh.vertexCount()*2,mesh.texCoords().length,mesh.mesh());
                assertEquals(mesh.vertexCount()*3,mesh.normals().length,mesh.mesh());
                assertTrue(mesh.triangleCount()<4096,mesh.mesh());
            }
            assertEquals(0,bounds[1],2e-6,expected.name()+" base");
            assertEquals(expected.width(),bounds[3]-bounds[0],2e-6,expected.name()+" width");
            assertEquals(expected.height(),bounds[4]-bounds[1],2e-6,expected.name()+" height");
            assertEquals(expected.depth(),bounds[5]-bounds[2],2e-6,expected.name()+" depth");
            assertEquals(expected.volume(),volume,expected.volume()*.002,expected.name()+" material volume, excluding air");
            if(expected.name().equals("drink_can")){
                assertTrue(volume*2700>.012&&volume*2700<.016,"Empty can must weigh grams, not kilograms");
                assertTrue(volume<expected.width()*expected.depth()*expected.height()*.02,"Can air is not aluminum");
            }
            System.out.printf("Fine fixture %s: %.8f m3, %d meshes%n",expected.name(),volume,meshes.size());
        }
    }

    @Test void profilesFitSmallPlayerCubesAndPreserveIndependentMaterials() throws Exception {
        for(var expected:ASSETS){
            var scene=scene(expected.name());var profile=profile(expected.name());
            assertEquals(MeshCollisionDefinition.PhysicsMode.MESH,profile.definition().physicsMode());
            var fit=MeshCollisionFitter.fit(scene,profile.definition());
            assertEquals(expected.meshes(),fit.sampledMeshes(),expected.name());
            assertFalse(fit.boxes().isEmpty(),expected.name());
            assertTrue(fit.boxes().size()<=4096,expected.name());
            assertTrue(scene.hasEmbeddedTextures(),expected.name());
            for(var mesh:scene.getMeshes()){
                var material=scene.getMaterials().get(mesh.getMaterialIndex());
                assertTrue(scene.findEmbeddedTextureIndex(material.getDiffuseTexture())>=0,expected.name()+": "+material.getName());
            }
            if(expected.name().equals("street_lamp")){
                var surfaces=MeshCollisionFitter.physicsMeshes(scene,profile.definition()).stream().map(MeshCollisionPhysicsMesh::surface).collect(java.util.stream.Collectors.toSet());
                assertEquals(java.util.Set.of("phyworks:steel","phyworks:glass"),surfaces);
            }
            String base="physics_fine_"+expected.name()+".glb";
            try(var visual=getClass().getResourceAsStream("/assets/assimploader/models/showcase/"+base);
                var physical=getClass().getResourceAsStream("/data/assimpshowcase/assimp_collision_models/showcase/"+base)){
                assertNotNull(visual);assertNotNull(physical);assertArrayEquals(visual.readAllBytes(),physical.readAllBytes());
            }
        }
    }

    private AssimpScene scene(String name)throws Exception{
        String path="/assets/assimploader/models/showcase/physics_fine_"+name+".glb";
        try(var stream=getClass().getResourceAsStream(path)){
            assertNotNull(stream,path);return new AssimpModelLoader().loadModelFromMemory(path,stream.readAllBytes(),ModelImportMode.DYNAMIC);
        }
    }
    private MeshCollisionProfile profile(String name)throws Exception{
        String path="/data/assimpshowcase/assimp_mesh_collisions/showcase/physics_fine_"+name+".json";
        try(var stream=getClass().getResourceAsStream(path)){
            assertNotNull(stream,path);return MeshCollisionProfile.fromJson(cn.minerealms.assimploader.util.ResourceLocations.of("assimpshowcase","showcase/physics_fine_"+name),
                    JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonObject());
        }
    }
    private static double signedVolume(MeshCollisionPhysicsMesh mesh){
        float[] v=mesh.vertices();int[] triangles=mesh.triangles();double volume=0;
        for(int i=0;i<triangles.length;i+=3){int a=triangles[i]*3,b=triangles[i+1]*3,c=triangles[i+2]*3;
            volume+=(double)v[a]*(v[b+1]*(double)v[c+2]-v[b+2]*(double)v[c+1])
                    +(double)v[a+1]*(v[b+2]*(double)v[c]-v[b]*(double)v[c+2])
                    +(double)v[a+2]*(v[b]*(double)v[c+1]-v[b+1]*(double)v[c]);
        }return volume/6;
    }
    private static void assertClosed(MeshCollisionPhysicsMesh mesh){
        float[] vertices=mesh.vertices();int[] triangles=mesh.triangles();Map<String,Integer> welded=new HashMap<>();int[] ids=new int[vertices.length/3];
        for(int i=0;i<ids.length;i++){
            String key=Math.round(vertices[i*3]*1e7)+":"+Math.round(vertices[i*3+1]*1e7)+":"+Math.round(vertices[i*3+2]*1e7);
            ids[i]=welded.computeIfAbsent(key,ignored->welded.size());
        }
        Map<Long,Integer> edges=new HashMap<>();for(int i=0;i<triangles.length;i+=3)for(int side=0;side<3;side++){
            int a=ids[triangles[i+side]],b=ids[triangles[i+(side+1)%3]];assertNotEquals(a,b,mesh.mesh()+" degenerate edge");
            long key=((long)Math.min(a,b)<<32)|(Math.max(a,b)&0xffffffffL);edges.merge(key,1,Integer::sum);
        }
        assertTrue(edges.values().stream().allMatch(count->count==2),mesh.mesh()+" must be a closed material boundary");
    }
}
