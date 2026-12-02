package cn.minerealms.assimploader.collision;

import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MeshCollisionVoxelShapesTest {
    @Test void entitiesPassThroughGapButCollideWithSampledPostsAndShapesAreCached() {
        var boxes = new MeshCollisionBoxes(List.of(
                new MeshCollisionBoxes.Box(0, 0, 0, .25f, 2, 1),
                new MeshCollisionBoxes.Box(.75f, 0, 0, 1, 2, 1)), 1, 8, 16, 8, 16, 8);
        var shape = MeshCollisionVoxelShapes.get(boxes, 0, 0, 0);
        assertSame(shape, MeshCollisionVoxelShapes.get(boxes, 0, 0, 0));
        assertEquals(2, shape.collide(Direction.Axis.Z, new AABB(.4, .25, -.5, .6, .75, -.25), 2), 1e-5);
        assertEquals(.25, shape.collide(Direction.Axis.Z, new AABB(-.1, .25, -.5, .1, .75, -.25), 2), 1e-5);
    }
}
