package cn.minerealms.assimploader.collision;

import cn.minerealms.assimploader.AssimpLoader;
import cn.minerealms.assimploader.util.ResourceLocations;
import cn.minerealms.assimpshowcase.showcase.ShowcaseModel;
import cn.minerealms.assimpshowcase.showcase.ShowcaseRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Dedicated-server acceptance. Run only in a disposable world with serverMeshCollisionSmoke. */
@Mod.EventBusSubscriber(modid = "assimploader")
public final class MeshCollisionServerSmokeTest {
    private static volatile MinecraftServer awaitingClient;
    private MeshCollisionServerSmokeTest() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void started(ServerStartedEvent event) {
        if (!Boolean.getBoolean("assimp.meshCollisionSmoke")) return;
        var server = event.getServer();
        try {
            var level = server.overworld();
            var profile = ResourceLocations.of("assimpshowcase", "showcase/knife_material");
            var data = MeshCollisionWorldData.get(level);
            var boxes = data.get(profile);
            require(boxes != null, "missing server startup profile");
            if (Boolean.getBoolean("assimp.meshCollisionSmokeKubeJS"))
                require(data.get(ResourceLocations.of("smoke", "kubejs_knife")) != null, "KubeJS did not register server collision profile");
            var session = data.session();
            var pos = new BlockPos(0, 100, 0);
            for (BlockPos clear : BlockPos.betweenClosed(pos.offset(-2, -2, -2), pos.offset(2, 4, 2)))
                level.setBlock(clear, Blocks.AIR.defaultBlockState(), 3);
            var state = ShowcaseRegistry.block(ShowcaseModel.KNIFE_MATERIAL).defaultBlockState();
            level.setBlock(pos, state, 3);
            var expected = MeshCollisionVoxelShapes.get(boxes, .5, 0, .5);
            var actual = state.getCollisionShape(level, pos, CollisionContext.empty());
            require(actual == expected && !actual.isEmpty(), "host did not return cached fitted shape");
            var navigation = new net.minecraft.world.level.PathNavigationRegion(level, pos.offset(-1, -1, -1), pos.offset(1, 2, 1));
            require(state.getCollisionShape(navigation, pos, CollisionContext.empty()) == actual, "pathfinding view lost server collision snapshot");

            // Find an open sample within the original anchor cube, then test actual world collision.
            boolean gap = false;
            for (int x = 1; x < 10 && !gap; x++) for (int z = 1; z < 10 && !gap; z++) {
                var sample = new AABB(x * .1 - .02, .2, z * .1 - .02, x * .1 + .02, .3, z * .1 + .02);
                if (actual.toAabbs().stream().noneMatch(sample::intersects)) {
                    require(level.noCollision(sample.move(pos)), "empty mesh region blocked by anchor cube");
                    gap = true;
                }
            }
            require(gap, "knife fixture has no empty anchor region");

            var top = actual.toAabbs().stream().max(java.util.Comparator.comparingDouble(box -> box.maxY)).orElseThrow();
            double x = (top.minX + top.maxX) / 2 + pos.getX(), z = (top.minZ + top.maxZ) / 2 + pos.getZ();
            double y = top.maxY + pos.getY();
            var probe = new ItemEntity(level, x, y + .5, z, new ItemStack(Items.STICK));
            probe.setBoundingBox(new AABB(x - .005, y + .5, z - .005, x + .005, y + .6, z + .005));
            probe.move(MoverType.SELF, new Vec3(0, -1, 0));
            require(Math.abs(probe.getBoundingBox().minY - y) < 1e-5, "entity did not land on sampled mesh surface");
            probe.discard();

            var sphereProfile = ResourceLocations.of("assimpshowcase", "showcase/pbr_probe");
            var sphereBoxes = data.get(sphereProfile);
            require(sphereBoxes != null, "missing per-mesh sphere profile");
            var sphereSizes = sphereBoxes.boxes().stream().map(box -> box.maxX() - box.minX()).collect(java.util.stream.Collectors.toSet());
            require(sphereSizes.equals(java.util.Set.of(.0625f, .125f, .25f)), "sphere rules lost independent cube sizes");
            var spherePos = pos.offset(4, 0, 0);
            var sphereState = ShowcaseRegistry.block(ShowcaseModel.PBR_PROBE).defaultBlockState();
            level.setBlock(spherePos, sphereState, 3);
            var sphereShape = sphereState.getCollisionShape(level, spherePos, CollisionContext.empty());
            for (double centerX : new double[]{-.84, 0, .84}) {
                var sample = new AABB(centerX - .01, .39, -.01, centerX + .01, .41, .01)
                        .move(spherePos.getX() + .5, spherePos.getY(), spherePos.getZ() + .5);
                require(!level.noCollision(sample), "sphere solid center or cross-anchor collision missing: " + centerX);
            }

            AssimpLoader.LOGGER.info("[MeshCollisionSmoke] Entity contact and empty anchor verified; reloading server resources");
            server.reloadResources(server.getPackRepository().getSelectedIds()).whenComplete((ignored, failure) -> server.execute(() -> {
                if (failure != null) { fail(server, failure); return; }
                try {
                    MeshCollisionWorldData.bootstrap(server);
                    require(data == MeshCollisionWorldData.get(level), "reload replaced world cache");
                    require(session.equals(data.session()) && boxes == data.get(profile), "reload mutated active snapshot");
                    require(state.getCollisionShape(level, pos, CollisionContext.empty()) == actual, "reload replaced collision shape");
                    require(sphereBoxes == data.get(sphereProfile)
                            && sphereState.getCollisionShape(level, spherePos, CollisionContext.empty()) == sphereShape,
                            "reload replaced per-mesh sphere cubes");
                    if (Boolean.getBoolean("assimp.meshCollisionSmokeWaitForClient")) {
                        awaitingClient = server;
                        AssimpLoader.LOGGER.info("[MeshCollisionSmoke] Waiting for client snapshot acceptance");
                        java.util.concurrent.CompletableFuture.delayedExecutor(300, java.util.concurrent.TimeUnit.SECONDS).execute(() -> {
                            if (awaitingClient == server) server.execute(() -> fail(server, new IllegalStateException("Client acceptance timed out")));
                        });
                    } else success(server, data);
                } catch (Throwable error) { fail(server, error); }
            }));
        } catch (Throwable error) { fail(server, error); }
    }

    @SubscribeEvent
    public static void clientLoggedIn(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player)) return;
        var server = awaitingClient;
        if (server == null || player.getServer() != server) return;
        awaitingClient = null;
        java.util.concurrent.CompletableFuture.delayedExecutor(15, java.util.concurrent.TimeUnit.SECONDS)
                .execute(() -> server.execute(() -> success(server, MeshCollisionWorldData.get(server.overworld()))));
    }

    private static void success(MinecraftServer server, MeshCollisionWorldData data) {
        AssimpLoader.LOGGER.info("[MeshCollisionSmoke] SUCCESS profiles={} session={} collision/reload/cache verified", data.snapshot().size(), data.session());
        server.halt(false);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private static void fail(MinecraftServer server, Throwable error) {
        AssimpLoader.LOGGER.error("[MeshCollisionSmoke] FAILED", error);
        server.halt(false);
    }
}
