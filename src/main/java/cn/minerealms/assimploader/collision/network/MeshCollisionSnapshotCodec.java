package cn.minerealms.assimploader.collision.network;

import cn.minerealms.assimploader.collision.MeshCollisionBoxes;
import cn.minerealms.assimploader.util.ResourceLocations;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;

final class MeshCollisionSnapshotCodec {
    private static final int MAX_PROFILES = 256;
    private static final int MAX_BOXES = MeshCollisionBoxes.MAX_SNAPSHOT_BOXES;
    private MeshCollisionSnapshotCodec() {}

    static Map<ResourceLocation, MeshCollisionBoxes> validate(Map<ResourceLocation, MeshCollisionBoxes> boxes) {
        Map<ResourceLocation, MeshCollisionBoxes> copy = Map.copyOf(boxes);
        if (copy.size() > MAX_PROFILES || copy.values().stream().mapToLong(fit -> fit.boxes().size()).sum() > MAX_BOXES)
            throw new IllegalArgumentException("Mesh collision snapshot exceeds packet limits");
        return copy;
    }

    static void write(Map<ResourceLocation, MeshCollisionBoxes> boxes, FriendlyByteBuf buffer) {
        buffer.writeVarInt(boxes.size());
        boxes.entrySet().stream().sorted(Map.Entry.comparingByKey(Comparator.comparing(ResourceLocation::toString)))
                .forEach(entry -> {
                    buffer.writeUtf(entry.getKey().toString(), 256);
                    var fit = entry.getValue();
                    buffer.writeVarInt(fit.sampledMeshes()); buffer.writeVarInt(fit.sampledVertices());
                    buffer.writeVarInt(fit.occupiedVoxels());
                    buffer.writeVarInt(fit.resolutionCellsX()); buffer.writeVarInt(fit.resolutionCellsY());
                    buffer.writeVarInt(fit.resolutionCellsZ());
                    buffer.writeVarInt(fit.sampledGridCells());
                    buffer.writeVarInt(fit.boxes().size());
                    for (var box : fit.boxes()) {
                        buffer.writeFloat(box.minX()); buffer.writeFloat(box.minY()); buffer.writeFloat(box.minZ());
                        buffer.writeFloat(box.maxX()); buffer.writeFloat(box.maxY()); buffer.writeFloat(box.maxZ());
                    }
                });
    }

    static Map<ResourceLocation, MeshCollisionBoxes> read(FriendlyByteBuf buffer) {
        int count = buffer.readVarInt();
        if (count < 0 || count > MAX_PROFILES) throw new IllegalArgumentException("Invalid mesh collision profile count");
        Map<ResourceLocation, MeshCollisionBoxes> result = new LinkedHashMap<>();
        int totalBoxes = 0;
        for (int i = 0; i < count; i++) {
            ResourceLocation id = ResourceLocations.parse(buffer.readUtf(256));
            int meshes = buffer.readVarInt(), vertices = buffer.readVarInt(), voxels = buffer.readVarInt();
            int nx = buffer.readVarInt(), ny = buffer.readVarInt(), nz = buffer.readVarInt();
            int gridCells = buffer.readVarInt();
            int boxCount = buffer.readVarInt();
            totalBoxes += boxCount;
            if (boxCount < 1 || boxCount > MeshCollisionBoxes.MAX_BOXES_PER_PROFILE || totalBoxes > MAX_BOXES)
                throw new IllegalArgumentException("Invalid mesh collision box count");
            var boxes = new ArrayList<MeshCollisionBoxes.Box>(boxCount);
            for (int box = 0; box < boxCount; box++) boxes.add(new MeshCollisionBoxes.Box(
                    buffer.readFloat(), buffer.readFloat(), buffer.readFloat(),
                    buffer.readFloat(), buffer.readFloat(), buffer.readFloat()));
            if (result.put(id, new MeshCollisionBoxes(boxes, meshes, vertices, voxels, nx, ny, nz, gridCells)) != null)
                throw new IllegalArgumentException("Duplicate mesh collision profile: " + id);
        }
        return Map.copyOf(result);
    }
}
