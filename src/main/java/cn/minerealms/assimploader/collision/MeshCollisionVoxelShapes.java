package cn.minerealms.assimploader.collision;

import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.phys.shapes.BooleanOp;

import java.util.LinkedHashMap;
import java.util.Map;

/** Converts immutable model-local fits to bounded, shared Minecraft voxel shapes. */
public final class MeshCollisionVoxelShapes {
    private static final int CACHE_LIMIT = 128;
    private static final Map<Key, VoxelShape> CACHE = new LinkedHashMap<>(16, .75f, true);

    private MeshCollisionVoxelShapes() {}

    public static VoxelShape get(MeshCollisionBoxes boxes, double offsetX, double offsetY, double offsetZ) {
        if (boxes == null || !Double.isFinite(offsetX) || !Double.isFinite(offsetY) || !Double.isFinite(offsetZ)
                || Math.abs(offsetX) > 64 || Math.abs(offsetY) > 64 || Math.abs(offsetZ) > 64)
            throw new IllegalArgumentException("Collision fit and finite local translation within 64 units are required");
        Key key = new Key(boxes, offsetX, offsetY, offsetZ);
        synchronized (CACHE) {
            VoxelShape cached = CACHE.get(key);
            if (cached != null) return cached;
        }
        VoxelShape result = Shapes.empty();
        for (MeshCollisionBoxes.Box box : boxes.boxes()) {
            double x0 = box.minX() + offsetX, y0 = box.minY() + offsetY, z0 = box.minZ() + offsetZ;
            double x1 = box.maxX() + offsetX, y1 = box.maxY() + offsetY, z1 = box.maxZ() + offsetZ;
            result = Shapes.joinUnoptimized(result, Shapes.box(x0, y0, z0, x1, y1, z1), BooleanOp.OR);
        }
        result = result.optimize();
        synchronized (CACHE) {
            CACHE.put(key, result);
            while (CACHE.size() > CACHE_LIMIT) CACHE.remove(CACHE.keySet().iterator().next());
        }
        return result;
    }

    private record Key(MeshCollisionBoxes boxes, double x, double y, double z) {
        // A world snapshot owns stable immutable fits; do not hash every constituent box on each query.
        @Override public boolean equals(Object other) {
            return other instanceof Key key && boxes == key.boxes && x == key.x && y == key.y && z == key.z;
        }
        @Override public int hashCode() {
            int value = System.identityHashCode(boxes);
            value = 31 * value + Double.hashCode(x == 0 ? 0 : x);
            value = 31 * value + Double.hashCode(y == 0 ? 0 : y);
            return 31 * value + Double.hashCode(z == 0 ? 0 : z);
        }
    }
}
