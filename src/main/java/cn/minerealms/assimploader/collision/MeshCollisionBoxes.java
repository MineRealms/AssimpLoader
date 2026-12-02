package cn.minerealms.assimploader.collision;

import java.util.List;

/** Immutable model-local collision boxes and deterministic fit statistics. */
public record MeshCollisionBoxes(List<Box> boxes, int sampledMeshes, int sampledVertices, int occupiedVoxels,
                                 int resolutionCellsX, int resolutionCellsY, int resolutionCellsZ) {
    public MeshCollisionBoxes {
        boxes = List.copyOf(boxes);
        if (boxes.isEmpty() || boxes.size() > 1024 || sampledMeshes < 1 || sampledMeshes > 4096
                || sampledVertices < 3 || sampledVertices > 2_000_000 || occupiedVoxels < 1 || occupiedVoxels > 4_000_000
                || resolutionCellsX < 1 || resolutionCellsX > 512 || resolutionCellsY < 1 || resolutionCellsY > 512
                || resolutionCellsZ < 1 || resolutionCellsZ > 512
                || (long) resolutionCellsX * resolutionCellsY * resolutionCellsZ > 4_000_000
                || occupiedVoxels > (long) resolutionCellsX * resolutionCellsY * resolutionCellsZ)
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
