package cn.minerealms.assimploader.collision.network;

import cn.minerealms.assimploader.collision.MeshCollisionWorldData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = "assimploader")
public final class MeshCollisionServerEvents {
    @SubscribeEvent
    public static void serverStarted(ServerStartedEvent event) {
        MeshCollisionWorldData.bootstrap(event.getServer());
    }

    @SubscribeEvent
    public static void playerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && player.serverLevel().getServer().overworld() != null) {
            var data = MeshCollisionWorldData.get(player.serverLevel());
            MeshCollisionNetworking.send(player, data);
        }
    }

    @SubscribeEvent
    public static void serverStopped(ServerStoppedEvent event) {
        // KubeJS can create more binding scopes after script execution; those must not erase registrations.
        cn.minerealms.assimploader.collision.MeshCollisionRegistry.clearKubeJS();
    }

    @SubscribeEvent
    public static void levelUnloaded(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level)
            cn.minerealms.assimploader.collision.MeshCollisionInstanceRegistry.clear(level);
    }

    private MeshCollisionServerEvents() {}
}
