package cn.minerealms.assimploader.model;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GeneratedMeshTest {
    @Test void generatedOutwardMeshConvertsRenderWindingAndOwnsItsArrays() {
        float[] points={0,0,0,1,0,0,0,1,0}, normals={0,0,1,0,0,1,0,0,1}, uv={0,0,1,0,0,1};
        int[] indices={0,1,2};
        var mesh=AssimpMesh.fromOutwardTriangles("generated",2,points,indices,normals,uv,null);
        assertArrayEquals(new int[]{0,2,1},mesh.getIndices());
        assertEquals(2,mesh.getMaterialIndex());assertEquals(3,mesh.getVertexCount());assertFalse(mesh.hasBones());
        points[0]=99;indices[0]=99;normals[2]=99;uv[0]=99;
        assertEquals(0,mesh.getVertices()[0]);assertEquals(1,mesh.getNormals()[2]);assertEquals(0,mesh.getTexCoords()[0]);
        assertThrows(IllegalArgumentException.class,()->AssimpMesh.fromOutwardTriangles("bad",0,mesh.getVertices(),new int[]{0,1,999},null,null,null));
    }
}
