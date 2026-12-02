package cn.minerealms.assimploader.collision;

import java.util.Objects;

/** Immutable, bind-pose submesh geometry exported for server-side physics backends. */
public final class MeshCollisionPhysicsMesh {
    private final String mesh;
    private final String node;
    private final String sourceMaterial;
    private final String surface;
    private final float[] vertices;
    private final int[] triangles;
    private final float[] normals;
    private final float[] texCoords;
    private final float[] colors;

    public MeshCollisionPhysicsMesh(String mesh, String node, String sourceMaterial, String surface,
                                    float[] vertices, int[] triangles) {
        this(mesh, node, sourceMaterial, surface, vertices, triangles, null, null, null);
    }

    public MeshCollisionPhysicsMesh(String mesh, String node, String sourceMaterial, String surface,
                                    float[] vertices, int[] triangles, float[] normals, float[] texCoords, float[] colors) {
        this.mesh = bounded(mesh, "mesh");
        this.node = bounded(node, "node");
        this.sourceMaterial = bounded(sourceMaterial, "sourceMaterial");
        this.surface = bounded(surface, "surface");
        Objects.requireNonNull(vertices, "vertices");
        Objects.requireNonNull(triangles, "triangles");
        if (vertices.length < 9 || vertices.length % 3 != 0 || vertices.length > 6_000_000
                || triangles.length < 3 || triangles.length % 3 != 0 || triangles.length > 18_000_000)
            throw new IllegalArgumentException("Physics mesh exceeds its vertex or triangle limits");
        this.vertices = vertices.clone();
        this.triangles = triangles.clone();
        for (int i = 0; i < this.vertices.length; i++) {
            float value = this.vertices[i];
            if (!Float.isFinite(value) || Math.abs(value) > 64)
                throw new IllegalArgumentException("Physics mesh vertices must be finite and within 64 model units");
        }
        int vertexCount = this.vertices.length / 3;
        for (int index : this.triangles) if (index < 0 || index >= vertexCount)
            throw new IllegalArgumentException("Physics mesh contains an out-of-range triangle index");
        this.normals = attribute(normals, vertexCount * 3, "normals");
        this.texCoords = attribute(texCoords, vertexCount * 2, "texCoords");
        this.colors = attribute(colors, vertexCount * 4, "colors");
    }

    private static float[] attribute(float[] values, int expected, String name) {
        if (values == null || values.length == 0) return new float[0];
        if (values.length != expected) throw new IllegalArgumentException("Invalid " + name + " length");
        float[] copy = values.clone();
        for (float value : copy) if (!Float.isFinite(value)) throw new IllegalArgumentException("Nonfinite " + name);
        return copy;
    }

    private static String bounded(String value, String name) {
        if (value == null || value.length() > 256) throw new IllegalArgumentException(name + " must be at most 256 characters");
        return value;
    }

    public String mesh() { return mesh; }
    public String node() { return node; }
    public String sourceMaterial() { return sourceMaterial; }
    public String surface() { return surface; }
    public float[] vertices() { return vertices.clone(); }
    public int[] triangles() { return triangles.clone(); }
    public float[] normals() { return normals.clone(); }
    public float[] texCoords() { return texCoords.clone(); }
    public float[] colors() { return colors.clone(); }
    public long byteSize() { return 4L * (vertices.length + triangles.length + normals.length + texCoords.length + colors.length); }
    public int vertexCount() { return vertices.length / 3; }
    public int triangleCount() { return triangles.length / 3; }
}
