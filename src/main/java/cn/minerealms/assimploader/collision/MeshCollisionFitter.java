package cn.minerealms.assimploader.collision;

import cn.minerealms.assimploader.model.AssimpMesh;
import cn.minerealms.assimploader.model.AssimpNode;
import cn.minerealms.assimploader.model.AssimpScene;
import cn.minerealms.assimploader.util.CoordinateSystemConverter;
import org.joml.Matrix4f;
import org.joml.Matrix3f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Bounded triangle-to-voxel fitting. Call off render/tick hot paths and cache the immutable result. */
public final class MeshCollisionFitter {
    private static final long MAX_TRIANGLE_CELL_TESTS = 24_000_000;
    private MeshCollisionFitter() {}

    public static MeshCollisionBoxes fit(AssimpScene scene, MeshCollisionDefinition definition) {
        if (scene == null || definition == null) throw new IllegalArgumentException("scene and definition are required");
        List<Part> parts = collectParts(scene, definition);
        int vertexCount = 0;
        for (Part part : parts) {
            if (part.mesh.hasBones()) throw new IllegalArgumentException("Mesh collision bind-pose fitting does not support skinned mesh: " + part.mesh.getName());
            int count = part.mesh.getVertexCount();
            if (count < 3) continue;
            if ((long) vertexCount + count > definition.maxVertices())
                throw new IllegalArgumentException("Mesh collision vertex budget exceeded: " + ((long) vertexCount + count));
            vertexCount += count;
            part.vertices = transformed(part.mesh.getVertices(), part.transform);
            part.indices = part.mesh.getIndices();
            if (part.indices.length % 3 != 0 || part.indices.length > 6_000_000)
                throw new IllegalArgumentException("Invalid or excessive triangle indices");
            if (part.indices.length < 3) continue;
            for (int index : part.indices) if (index < 0 || index * 3L + 2 >= part.vertices.length)
                throw new IllegalArgumentException("Invalid mesh index in " + part.mesh.getName());
        }
        parts.removeIf(part -> part.vertices == null || part.indices.length < 3);
        if (parts.isEmpty() || vertexCount < 3) throw new IllegalArgumentException("No indexed triangle meshes selected for collision");

        // Parts sharing a cell size share a grid. Separate grids preserve each mesh rule's exact cube dimensions.
        Map<Float, List<Part>> grids = new LinkedHashMap<>();
        for (Part part : parts) grids.computeIfAbsent(part.cubeSize, ignored -> new ArrayList<>()).add(part);
        List<MeshCollisionBoxes.Box> boxes = new ArrayList<>();
        Budget budget = new Budget();
        int occupied = 0, nx = 0, ny = 0, nz = 0;
        for (var grid : grids.entrySet()) {
            GridFit fit = fitGrid(grid.getValue(), grid.getKey(), definition, budget, definition.maxBoxes() - boxes.size());
            boxes.addAll(fit.boxes);
            occupied += fit.occupied;
            nx = Math.max(nx, fit.nx); ny = Math.max(ny, fit.ny); nz = Math.max(nz, fit.nz);
        }
        return new MeshCollisionBoxes(boxes, parts.size(), vertexCount, occupied, nx, ny, nz, budget.gridCells);
    }

    /** Exports selected submeshes with node transforms and per-part surface keys. */
    public static List<MeshCollisionPhysicsMesh> physicsMeshes(AssimpScene scene, MeshCollisionDefinition definition) {
        if (scene == null || definition == null) throw new IllegalArgumentException("scene and definition are required");
        if (scene.hasAnimations())
            throw new IllegalArgumentException("Static PhysX triangle meshes do not support animated scenes");
        List<Part> parts = collectParts(scene, definition);
        List<MeshCollisionPhysicsMesh> result = new ArrayList<>(parts.size());
        int vertexCount = 0;
        long triangleCount = 0;
        for (Part part : parts) {
            if (part.mesh.hasBones())
                throw new IllegalArgumentException("Static physics meshes do not support skinned mesh: " + part.mesh.getName());
            int count = part.mesh.getVertexCount();
            if (count < 3) continue;
            vertexCount = Math.addExact(vertexCount, count);
            if (vertexCount > definition.maxVertices())
                throw new IllegalArgumentException("Physics mesh vertex budget exceeded: " + vertexCount);
            float[] vertices = transformed(part.mesh.getVertices(), part.transform);
            int[] indices = part.mesh.getIndices();
            triangleCount += indices.length / 3;
            if (indices.length < 3 || indices.length % 3 != 0 || indices.length > 18_000_000)
                throw new IllegalArgumentException("Invalid or excessive physics triangles: " + part.mesh.getName());
            if (triangleCount > 2_000_000) throw new IllegalArgumentException("Physics mesh triangle budget exceeded");
            String node = part.node;
            int materialIndex = part.mesh.getMaterialIndex();
            String sourceMaterial = materialIndex >= 0 && materialIndex < scene.getMaterials().size()
                    ? scene.getMaterials().get(materialIndex).getName() : "default";
            // PhysX uses geometric triangle winding; coordinate reflections must preserve the outside surface.
            float basisDeterminant = CoordinateSystemConverter.getConversionMatrix(part.mesh.getSourceCoordinateSystem(),
                    CoordinateSystemConverter.CoordinateSystem.MINECRAFT_LEFT_HANDED).determinant3x3();
            if (basisDeterminant * part.transform.determinant3x3() < 0) {
                indices = indices.clone();
                for (int i = 0; i < indices.length; i += 3) {
                    int second = indices[i + 1]; indices[i + 1] = indices[i + 2]; indices[i + 2] = second;
                }
            }
            result.add(new MeshCollisionPhysicsMesh(part.mesh.getName(), node == null ? "" : node, sourceMaterial,
                    definition.surface(part.mesh.getName(), node, sourceMaterial), vertices, indices,
                    transformedNormals(part.mesh.getNormals(), part.transform), part.mesh.getTexCoords(), part.mesh.getVertexColors()));
        }
        if (result.isEmpty()) throw new IllegalArgumentException("No indexed triangle meshes selected for physics");
        return List.copyOf(result);
    }

    private static float[] transformedNormals(float[] source, Matrix4f transform) {
        if (source == null) return null;
        if (Math.abs(transform.determinant3x3()) < 1e-12f)
            throw new IllegalArgumentException("Physics mesh has a singular node transform");
        Matrix3f matrix = new Matrix3f(transform).invert().transpose();
        float[] result = new float[source.length];
        Vector3f normal = new Vector3f();
        for (int i = 0; i < source.length; i += 3) {
            matrix.transform(normal.set(source[i], source[i + 1], source[i + 2]));
            if (normal.lengthSquared() > 1e-20f) normal.normalize();
            result[i] = normal.x; result[i + 1] = normal.y; result[i + 2] = normal.z;
        }
        return result;
    }

    private static List<Part> collectParts(AssimpScene scene, MeshCollisionDefinition definition) {
        List<Part> parts = new ArrayList<>();
        if (scene.isDynamic() && scene.getRootNode() != null) {
            collect(scene.getRootNode(), new Matrix4f(), scene, definition, parts, 0);
        } else {
            for (AssimpMesh mesh : scene.getMeshes()) if (definition.includes(scene, mesh))
                parts.add(new Part(mesh, new Matrix4f(), definition.cubeSize(mesh.getName(), scene.getNodeNameForMesh(mesh)),
                        scene.getNodeNameForMesh(mesh)));
        }
        if (parts.size() > 4096) throw new IllegalArgumentException("Mesh collision part budget exceeded");
        return parts;
    }

    private static GridFit fitGrid(List<Part> parts, float resolution, MeshCollisionDefinition definition,
                                   Budget budget, int remainingBoxes) {
        double minX = Double.POSITIVE_INFINITY, minY = minX, minZ = minX;
        double maxX = Double.NEGATIVE_INFINITY, maxY = maxX, maxZ = maxX;
        for (Part part : parts) for (int i = 0; i < part.vertices.length; i += 3) {
            float x = part.vertices[i], y = part.vertices[i + 1], z = part.vertices[i + 2];
            if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z)
                    || Math.abs(x) > 64 || Math.abs(y) > 64 || Math.abs(z) > 64)
                throw new IllegalArgumentException("Mesh vertex must be finite and within 64 model units");
            minX = Math.min(minX, x); minY = Math.min(minY, y); minZ = Math.min(minZ, z);
            maxX = Math.max(maxX, x); maxY = Math.max(maxY, y); maxZ = Math.max(maxZ, z);
        }
        double ox = Math.floor(minX / resolution) * resolution;
        double oy = Math.floor(minY / resolution) * resolution;
        double oz = Math.floor(minZ / resolution) * resolution;
        int nx = cells(maxX, ox, resolution), ny = cells(maxY, oy, resolution), nz = cells(maxZ, oz, resolution);
        long total = (long) nx * ny * nz;
        if (nx > 512 || ny > 512 || nz > 512 || total + budget.gridCells > definition.maxVoxels())
            throw new IllegalArgumentException("Mesh collision voxel budget exceeded: " + nx + "x" + ny + "x" + nz + "=" + total);
        budget.gridCells += (int) total;

        byte[] cells = new byte[(int) total];
        for (Part part : parts) {
            int[] indices = part.indices;
            float[] vertices = part.vertices;
            for (int i = 0; i + 2 < indices.length; i += 3) {
                int a = indices[i] * 3, b = indices[i + 1] * 3, c = indices[i + 2] * 3;
                float ax = vertices[a], ay = vertices[a + 1], az = vertices[a + 2];
                float bx = vertices[b], by = vertices[b + 1], bz = vertices[b + 2];
                float cx = vertices[c], cy = vertices[c + 1], cz = vertices[c + 2];
                int x0 = clamp((int) Math.floor((Math.min(ax, Math.min(bx, cx)) - ox) / resolution - .00001), nx);
                int x1 = clamp((int) Math.floor((Math.max(ax, Math.max(bx, cx)) - ox) / resolution), nx);
                int y0 = clamp((int) Math.floor((Math.min(ay, Math.min(by, cy)) - oy) / resolution - .00001), ny);
                int y1 = clamp((int) Math.floor((Math.max(ay, Math.max(by, cy)) - oy) / resolution), ny);
                int z0 = clamp((int) Math.floor((Math.min(az, Math.min(bz, cz)) - oz) / resolution - .00001), nz);
                int z1 = clamp((int) Math.floor((Math.max(az, Math.max(bz, cz)) - oz) / resolution), nz);
                long candidates = (long) (x1 - x0 + 1) * (y1 - y0 + 1) * (z1 - z0 + 1);
                budget.triangleTests += candidates;
                if (budget.triangleTests > MAX_TRIANGLE_CELL_TESTS) throw new IllegalArgumentException("Mesh collision triangle work budget exceeded");
                for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) for (int x = x0; x <= x1; x++) {
                    float centerX = (float) (ox + (x + .5) * resolution);
                    float centerY = (float) (oy + (y + .5) * resolution);
                    float centerZ = (float) (oz + (z + .5) * resolution);
                    if (triangleBox(ax, ay, az, bx, by, bz, cx, cy, cz, centerX, centerY, centerZ, resolution * .50001f))
                        cells[(y * nz + z) * nx + x] = 1;
                }
            }
        }
        if (definition.fill() == MeshCollisionDefinition.Fill.SOLID) fillInterior(cells, nx, ny, nz);
        int occupied = 0;
        for (byte value : cells) if (value != 0) occupied++;
        if (occupied == 0) throw new IllegalArgumentException("Selected triangles did not occupy any collision voxels");

        List<MeshCollisionBoxes.Box> boxes = definition.mergeBoxes()
                ? merge(cells, nx, ny, nz, ox, oy, oz, resolution, remainingBoxes)
                : cubes(cells, nx, ny, nz, ox, oy, oz, resolution, occupied, remainingBoxes);
        return new GridFit(boxes, occupied, nx, ny, nz);
    }

    private static void collect(AssimpNode node, Matrix4f parent, AssimpScene scene, MeshCollisionDefinition definition, List<Part> parts, int depth) {
        if (depth > 128 || parts.size() > 4096) throw new IllegalArgumentException("Mesh collision node budget exceeded");
        Matrix4f transform = new Matrix4f(parent).mul(node.getTransformation());
        for (int index : node.getMeshIndices()) {
            if (index >= 0 && index < scene.getMeshes().size()) {
                AssimpMesh mesh = scene.getMeshes().get(index);
                if (definition.includes(mesh.getName(), node.getName()))
                    parts.add(new Part(mesh, transform, definition.cubeSize(mesh.getName(), node.getName()), node.getName()));
            }
        }
        for (AssimpNode child : node.getChildren()) collect(child, transform, scene, definition, parts, depth + 1);
    }

    private static float[] transformed(float[] source, Matrix4f transform) {
        float[] out = new float[source.length];
        Vector3f point = new Vector3f();
        for (int i = 0; i < source.length; i += 3) {
            transform.transformPosition(point.set(source[i], source[i + 1], source[i + 2]));
            out[i] = point.x; out[i + 1] = point.y; out[i + 2] = point.z;
        }
        return out;
    }

    private static int cells(double maximum, double origin, float resolution) {
        double count = Math.max(1, Math.ceil((maximum - origin) / resolution));
        if (!Double.isFinite(count) || count < 1 || count > Integer.MAX_VALUE) throw new IllegalArgumentException("Invalid mesh collision bounds");
        return (int) count;
    }

    private static int clamp(int value, int size) { return Math.max(0, Math.min(size - 1, value)); }

    private static boolean triangleBox(float ax, float ay, float az, float bx, float by, float bz,
                                       float cx, float cy, float cz, float x, float y, float z, float half) {
        ax -= x; ay -= y; az -= z; bx -= x; by -= y; bz -= z; cx -= x; cy -= y; cz -= z;
        float e0x = bx - ax, e0y = by - ay, e0z = bz - az;
        float e1x = cx - bx, e1y = cy - by, e1z = cz - bz;
        float e2x = ax - cx, e2y = ay - cy, e2z = az - cz;
        if (separated(ax, bx, cx, half) || separated(ay, by, cy, half) || separated(az, bz, cz, half)) return false;
        if (axis(e0z, e0y, ay, az, by, bz, cy, cz, half) || axis(e0x, e0z, az, ax, bz, bx, cz, cx, half)
                || axis(e0y, e0x, ax, ay, bx, by, cx, cy, half)
                || axis(e1z, e1y, ay, az, by, bz, cy, cz, half) || axis(e1x, e1z, az, ax, bz, bx, cz, cx, half)
                || axis(e1y, e1x, ax, ay, bx, by, cx, cy, half)
                || axis(e2z, e2y, ay, az, by, bz, cy, cz, half) || axis(e2x, e2z, az, ax, bz, bx, cz, cx, half)
                || axis(e2y, e2x, ax, ay, bx, by, cx, cy, half)) return false;
        float nx = e0y * (cz - bz) - e0z * (cy - by);
        float ny = e0z * (cx - bx) - e0x * (cz - bz);
        float nz = e0x * (cy - by) - e0y * (cx - bx);
        float plane = nx * ax + ny * ay + nz * az;
        float radius = half * (Math.abs(nx) + Math.abs(ny) + Math.abs(nz));
        return Math.abs(plane) <= radius + 1e-7f;
    }

    private static boolean separated(float a, float b, float c, float half) {
        return Math.min(a, Math.min(b, c)) > half || Math.max(a, Math.max(b, c)) < -half;
    }

    private static boolean axis(float a, float b, float v0, float v1, float w0, float w1, float u0, float u1, float half) {
        float p0 = a * v0 - b * v1, p1 = a * w0 - b * w1, p2 = a * u0 - b * u1;
        float radius = half * (Math.abs(a) + Math.abs(b));
        return Math.min(p0, Math.min(p1, p2)) > radius || Math.max(p0, Math.max(p1, p2)) < -radius;
    }

    private static void fillInterior(byte[] cells, int nx, int ny, int nz) {
        int[] queue = new int[cells.length];
        int read = 0, write = 0;
        for (int y = 0; y < ny; y++) for (int z = 0; z < nz; z++) {
            write = enqueue(cells, queue, write, (y * nz + z) * nx);
            write = enqueue(cells, queue, write, (y * nz + z) * nx + nx - 1);
        }
        for (int y = 0; y < ny; y++) for (int x = 0; x < nx; x++) {
            write = enqueue(cells, queue, write, (y * nz) * nx + x);
            write = enqueue(cells, queue, write, (y * nz + nz - 1) * nx + x);
        }
        for (int z = 0; z < nz; z++) for (int x = 0; x < nx; x++) {
            write = enqueue(cells, queue, write, z * nx + x);
            write = enqueue(cells, queue, write, ((ny - 1) * nz + z) * nx + x);
        }
        while (read < write) {
            int index = queue[read++];
            int x = index % nx, yz = index / nx, z = yz % nz, y = yz / nz;
            if (x > 0) write = enqueue(cells, queue, write, index - 1);
            if (x + 1 < nx) write = enqueue(cells, queue, write, index + 1);
            if (z > 0) write = enqueue(cells, queue, write, index - nx);
            if (z + 1 < nz) write = enqueue(cells, queue, write, index + nx);
            if (y > 0) write = enqueue(cells, queue, write, index - nx * nz);
            if (y + 1 < ny) write = enqueue(cells, queue, write, index + nx * nz);
        }
        for (int i = 0; i < cells.length; i++) if (cells[i] == 0) cells[i] = 1;
        else if (cells[i] == 2) cells[i] = 0;
    }

    private static int enqueue(byte[] cells, int[] queue, int write, int index) {
        if (cells[index] == 0) { cells[index] = 2; queue[write++] = index; }
        return write;
    }

    private static List<MeshCollisionBoxes.Box> cubes(byte[] cells, int nx, int ny, int nz,
                                                       double ox, double oy, double oz, float size, int occupied, int maximum) {
        if (occupied > maximum)
            throw new IllegalArgumentException("Mesh collision cube budget exceeded; increase cubeSize or maxBoxes");
        List<MeshCollisionBoxes.Box> boxes = new ArrayList<>(occupied);
        for (int y = 0; y < ny; y++) for (int z = 0; z < nz; z++) for (int x = 0; x < nx; x++) {
            if (cells[(y * nz + z) * nx + x] != 1) continue;
            boxes.add(new MeshCollisionBoxes.Box((float) (ox + x * size), (float) (oy + y * size), (float) (oz + z * size),
                    (float) (ox + (x + 1) * size), (float) (oy + (y + 1) * size), (float) (oz + (z + 1) * size)));
        }
        return boxes;
    }

    private static List<MeshCollisionBoxes.Box> merge(byte[] cells, int nx, int ny, int nz,
                                                       double ox, double oy, double oz, float resolution, int maximum) {
        List<MeshCollisionBoxes.Box> boxes = new ArrayList<>();
        for (int y = 0; y < ny; y++) for (int z = 0; z < nz; z++) for (int x = 0; x < nx; x++) {
            int start = (y * nz + z) * nx + x;
            if (cells[start] != 1) continue;
            int endX = x + 1;
            while (endX < nx && cells[start + endX - x] == 1) endX++;
            int endZ = z + 1;
            while (endZ < nz && rowFilled(cells, nx, nz, y, endZ, x, endX)) endZ++;
            int endY = y + 1;
            while (endY < ny && sliceFilled(cells, nx, nz, endY, z, endZ, x, endX)) endY++;
            for (int yy = y; yy < endY; yy++) for (int zz = z; zz < endZ; zz++)
                java.util.Arrays.fill(cells, (yy * nz + zz) * nx + x, (yy * nz + zz) * nx + endX, (byte) 2);
            boxes.add(new MeshCollisionBoxes.Box((float) (ox + x * resolution), (float) (oy + y * resolution),
                    (float) (oz + z * resolution), (float) (ox + endX * resolution),
                    (float) (oy + endY * resolution), (float) (oz + endZ * resolution)));
            if (boxes.size() > maximum) throw new IllegalArgumentException("Mesh collision box budget exceeded: " + boxes.size() + " > " + maximum);
        }
        return List.copyOf(boxes);
    }

    private static boolean rowFilled(byte[] cells, int nx, int nz, int y, int z, int x0, int x1) {
        int base = (y * nz + z) * nx;
        for (int x = x0; x < x1; x++) if (cells[base + x] != 1) return false;
        return true;
    }

    private static boolean sliceFilled(byte[] cells, int nx, int nz, int y, int z0, int z1, int x0, int x1) {
        for (int z = z0; z < z1; z++) if (!rowFilled(cells, nx, nz, y, z, x0, x1)) return false;
        return true;
    }

    private static final class Part {
        private final AssimpMesh mesh;
        private final Matrix4f transform;
        private final float cubeSize;
        private final String node;
        private float[] vertices;
        private int[] indices;
        private Part(AssimpMesh mesh, Matrix4f transform, float cubeSize, String node) {
            this.mesh = mesh; this.transform = transform; this.cubeSize = cubeSize; this.node = node;
        }
    }

    private record GridFit(List<MeshCollisionBoxes.Box> boxes, int occupied, int nx, int ny, int nz) {}
    private static final class Budget {
        private long triangleTests;
        private int gridCells;
    }
}
