package cn.minerealms.assimploader.collision.network;

import cn.minerealms.assimploader.collision.MeshCollisionBoxes;
import cn.minerealms.assimploader.collision.MeshCollisionClientCache;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.FriendlyByteBuf;
import java.util.Map;
import java.util.UUID;

//? if forge {
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

public record MeshCollisionSnapshotPacket(UUID session, Map<ResourceLocation, MeshCollisionBoxes> boxes) {
    public MeshCollisionSnapshotPacket { boxes = MeshCollisionSnapshotCodec.validate(boxes); }
    public static void encode(MeshCollisionSnapshotPacket packet, FriendlyByteBuf buffer) {
        buffer.writeLong(packet.session.getMostSignificantBits()); buffer.writeLong(packet.session.getLeastSignificantBits());
        MeshCollisionSnapshotCodec.write(packet.boxes, buffer);
    }
    public static MeshCollisionSnapshotPacket decode(FriendlyByteBuf buffer) {
        return new MeshCollisionSnapshotPacket(new UUID(buffer.readLong(), buffer.readLong()), MeshCollisionSnapshotCodec.read(buffer));
    }
    public static void handle(MeshCollisionSnapshotPacket packet, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        MeshCollisionClientCache.install(packet.session, packet.boxes);
        context.setPacketHandled(true);
    }
}
//?}
//? if neoforge {
/*
import cn.minerealms.assimploader.util.ResourceLocations;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record MeshCollisionSnapshotPacket(UUID session, Map<ResourceLocation, MeshCollisionBoxes> boxes)
        implements CustomPacketPayload {
    public static final Type<MeshCollisionSnapshotPacket> TYPE =
            new Type<>(ResourceLocations.of("assimploader", "mesh_collision_snapshot"));
    public static final StreamCodec<FriendlyByteBuf, MeshCollisionSnapshotPacket> STREAM_CODEC =
            CustomPacketPayload.codec(MeshCollisionSnapshotPacket::encode, MeshCollisionSnapshotPacket::decode);
    public MeshCollisionSnapshotPacket { boxes = MeshCollisionSnapshotCodec.validate(boxes); }
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    public static void encode(MeshCollisionSnapshotPacket packet, FriendlyByteBuf buffer) {
        buffer.writeLong(packet.session.getMostSignificantBits()); buffer.writeLong(packet.session.getLeastSignificantBits());
        MeshCollisionSnapshotCodec.write(packet.boxes, buffer);
    }
    public static MeshCollisionSnapshotPacket decode(FriendlyByteBuf buffer) {
        return new MeshCollisionSnapshotPacket(new UUID(buffer.readLong(), buffer.readLong()), MeshCollisionSnapshotCodec.read(buffer));
    }
    public static void handle(MeshCollisionSnapshotPacket packet, IPayloadContext context) {
        context.enqueueWork(() -> MeshCollisionClientCache.install(packet.session, packet.boxes));
    }
}
*///?}
