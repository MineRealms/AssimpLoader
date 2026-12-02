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
        var fit = new MeshCollisionBoxes(List.of(new MeshCollisionBoxes.Box(0, 0, 0, 1, 1, 1)), 2, 24, 64, 4, 4, 4);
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
}
