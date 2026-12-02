package cn.minerealms.assimploader.collision.network;

import cn.minerealms.assimploader.collision.MeshCollisionBoxes;
import cn.minerealms.assimploader.util.ResourceLocations;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class MeshCollisionSnapshotCodecTest {
    @Test void authoritativeSnapshotRoundTripsWithItsDiagnosticCounts() {
        var fit = new MeshCollisionBoxes(List.of(new MeshCollisionBoxes.Box(0, 0, 0, 1, 1, 1)), 2, 24, 72, 4, 4, 4, 72);
        var expected = Map.of(ResourceLocations.of("test", "cube"), fit);
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            MeshCollisionSnapshotCodec.write(expected, buffer);
            assertEquals(expected, MeshCollisionSnapshotCodec.read(buffer));
            assertEquals(0, buffer.readableBytes());
        } finally { buffer.release(); }
    }

    @Test void decoderRejectsProfileCountsBeforeAllocating() {
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buffer.writeVarInt(257);
            assertThrows(IllegalArgumentException.class, () -> MeshCollisionSnapshotCodec.read(buffer));
            buffer.clear();
            buffer.writeVarInt(-1);
            assertThrows(IllegalArgumentException.class, () -> MeshCollisionSnapshotCodec.read(buffer));
        } finally { buffer.release(); }
    }

    @Test void maximumCubeSnapshotRemainsWithinTheVanillaPayloadBudget() {
        var box = new MeshCollisionBoxes.Box(0, 0, 0, .125f, .125f, .125f);
        var fit = new MeshCollisionBoxes(java.util.Collections.nCopies(128, box), 1, 24, 128, 8, 8, 8);
        var profiles = new java.util.LinkedHashMap<net.minecraft.resources.ResourceLocation, MeshCollisionBoxes>();
        for (int i = 0; i < 256; i++) profiles.put(ResourceLocations.of("test", "p".repeat(240) + i), fit);
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            MeshCollisionSnapshotCodec.write(MeshCollisionSnapshotCodec.validate(profiles), buffer);
            assertTrue(buffer.readableBytes() + 16 < 1_048_576, "Snapshot exceeds the play payload limit");
            assertEquals(profiles, MeshCollisionSnapshotCodec.read(buffer));
            profiles.put(ResourceLocations.of("test", "extra"), fit);
            assertThrows(IllegalArgumentException.class, () -> MeshCollisionSnapshotCodec.validate(profiles));
        } finally { buffer.release(); }
    }
}
