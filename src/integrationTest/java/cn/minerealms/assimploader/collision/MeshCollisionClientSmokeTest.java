package cn.minerealms.assimploader.collision;

import cn.minerealms.assimploader.AssimpLoader;
import cn.minerealms.assimploader.util.ResourceLocations;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = "assimploader", value = Dist.CLIENT)
public final class MeshCollisionClientSmokeTest {
    private static boolean done;
    private static final long START = System.currentTimeMillis();
    private MeshCollisionClientSmokeTest() {}

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (done || !Boolean.getBoolean("assimp.meshCollisionClientSmoke") || event.phase != TickEvent.Phase.END) return;
        var client = Minecraft.getInstance();
        if (System.currentTimeMillis() - START > 300_000) {
            done = true;
            AssimpLoader.LOGGER.error("[MeshCollisionClientSmoke] FAILED: server snapshot timed out");
            client.stop();
            return;
        }
        if (client.level == null || client.player == null) return;
        var snapshot = MeshCollisionClientCache.get(ResourceLocations.of("assimpshowcase", "showcase/knife_material"));
        var scriptSnapshot = MeshCollisionClientCache.get(ResourceLocations.of("smoke", "kubejs_knife"));
        if (snapshot == null || scriptSnapshot == null || MeshCollisionClientCache.session() == null) return;
        if (MeshCollisionVoxelShapes.get(snapshot, .5, 0, .5).isEmpty())
            throw new IllegalStateException("Server snapshot arrived with an empty showcase shape");
        done = true;
        AssimpLoader.LOGGER.info("[MeshCollisionClientSmoke] SUCCESS session={} showcaseBoxes={} kubeJsBoxes={}",
                MeshCollisionClientCache.session(), snapshot.boxes().size(), scriptSnapshot.boxes().size());
        client.stop();
    }
}
