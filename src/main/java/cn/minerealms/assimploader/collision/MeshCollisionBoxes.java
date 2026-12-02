package cn.minerealms.assimploader.collision;

import java.util.List;

/** Immutable model-local collision boxes and deterministic fit statistics. */
public record MeshCollisionBoxes(List<Box> boxes, int sampledMeshes, int sampledVertices, int occupiedVoxels,
                                 int resolutionCellsX, int resolutionCellsY, int resolutionCellsZ, int sampledGridCells) {
    public static final int MAX_BOXES_PER_PROFILE = 4096;
    public static final int MAX_SNAPSHOT_BOXES = 32768;

    public MeshCollisionBoxes(List<Box> boxes, int meshes, int vertices, int voxels, int nx, int ny, int nz) {
        this(boxes, meshes, vertices, voxels, nx, ny, nz, Math.toIntExact((long) nx * ny * nz));
    }

    public MeshCollisionBoxes {
        boxes = List.copyOf(boxes);
        if (boxes.isEmpty() || boxes.size() > MAX_BOXES_PER_PROFILE || sampledMeshes < 1 || sampledMeshes > 4096
                || sampledVertices < 3 || sampledVertices > 2_000_000 || occupiedVoxels < 1 || occupiedVoxels > 4_000_000
                || resolutionCellsX < 1 || resolutionCellsX > 512 || resolutionCellsY < 1 || resolutionCellsY > 512
                || resolutionCellsZ < 1 || resolutionCellsZ > 512
                || sampledGridCells < Math.max(resolutionCellsX, Math.max(resolutionCellsY, resolutionCellsZ))
                || sampledGridCells > 4_000_000 || occupiedVoxels > sampledGridCells)
            throw new IllegalArgumentException("Invalid mesh collision fit statistics");
    }

    public record Box(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        public Box {
            if (!Float.isFinite(minX) || !Float.isFinite(minY) || !Float.isFinite(minZ)
                    || !Float.isFinite(maxX) || !Float.isFinite(maxY) || !Float.isFinite(maxZ)
                    || minX >= maxX || minY >= maxY || minZ >= maxZ
                    || minX < -65 || minY < -65 || minZ < -65 || maxX > 65 || maxY > 65 || maxZ > 65)
                throw new IllegalArgumentException("Invalid mesh collision box");
        }
    }
}
