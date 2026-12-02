package cn.minerealms.assimploader.collision.client;

import cn.minerealms.assimploader.collision.MeshCollisionClientCache;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = "assimploader", value = Dist.CLIENT)
public final class MeshCollisionClientEvents {
    private MeshCollisionClientEvents() {}

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        MeshCollisionClientCache.clear();
    }
}
