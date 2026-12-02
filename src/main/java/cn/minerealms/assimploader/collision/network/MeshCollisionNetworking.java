package cn.minerealms.assimploader.collision.network;

import cn.minerealms.assimploader.AssimpLoader;
import cn.minerealms.assimploader.collision.MeshCollisionWorldData;
import cn.minerealms.assimploader.util.ResourceLocations;
import net.minecraft.server.level.ServerPlayer;

//? if forge {
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

public final class MeshCollisionNetworking {
    private static final String PROTOCOL = "2";
    private static final SimpleChannel CHANNEL = NetworkRegistry.ChannelBuilder
            .named(ResourceLocations.of(AssimpLoader.MODID, "mesh_collision"))
            .networkProtocolVersion(() -> PROTOCOL).clientAcceptedVersions(NetworkRegistry.acceptMissingOr(PROTOCOL::equals))
            .serverAcceptedVersions(NetworkRegistry.acceptMissingOr(PROTOCOL::equals)).simpleChannel();
    private static boolean registered;
    public static synchronized void register() {
        if (registered) return;
        CHANNEL.messageBuilder(MeshCollisionSnapshotPacket.class, 0, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(MeshCollisionSnapshotPacket::encode).decoder(MeshCollisionSnapshotPacket::decode)
                .consumerMainThread(MeshCollisionSnapshotPacket::handle).add();
        registered = true;
    }
    public static void send(ServerPlayer player, MeshCollisionWorldData data) {
        if (!CHANNEL.isRemotePresent(player.connection.connection)) return;
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new MeshCollisionSnapshotPacket(data.session(), data.snapshot()));
    }
    private MeshCollisionNetworking() {}
}
//?}
    //? if neoforge {
    /*
    import net.neoforged.neoforge.network.PacketDistributor;
    import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
    import net.neoforged.neoforge.network.registration.PayloadRegistrar;

    public final class MeshCollisionNetworking {
        private static boolean registered;
        public static synchronized void registerPayloads(RegisterPayloadHandlersEvent event) {
            if (registered) return;
            PayloadRegistrar registrar = event.registrar("2").optional();
            registrar.playToClient(MeshCollisionSnapshotPacket.TYPE, MeshCollisionSnapshotPacket.STREAM_CODEC,
                    MeshCollisionSnapshotPacket::handle);
            registered = true;
        }
        public static void send(ServerPlayer player, MeshCollisionWorldData data) {
            if (!player.connection.hasChannel(MeshCollisionSnapshotPacket.TYPE)) return;
            PacketDistributor.sendToPlayer(player, new MeshCollisionSnapshotPacket(data.session(), data.snapshot()));
        }
        private MeshCollisionNetworking() {}
    }
    *///?}
