package cn.minerealms.assimploader.render;

import cn.minerealms.assimploader.material.LabPbrPacker;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class TextureMemoryPolicyTest {
    @Test void denseAvatarPlanesFitTheSceneShareBeforeAllocation() {
        for (long budget : new long[]{64L << 20, 512L << 20, 2048L << 20}) {
            for (int materials : new int[]{1, 37, 1000}) {
                int dimension = TextureMemoryPolicy.dimension(materials, budget);
                assertTrue(dimension > 0 && dimension <= 2048);
                assertTrue(12L * dimension * dimension * materials <= Math.min(128L << 20, budget * 3 / 4));
            }
        }
    }

    @Test void decodedSourcesEvictLeastRecentlyUsedAndBoundMissingPaths() {
        var cache = new TextureImageCache<String>();
        var reads = new AtomicInteger();
        java.util.function.Supplier<Optional<LabPbrPacker.Image>> load = () -> {
            reads.incrementAndGet();
            return Optional.of(LabPbrPacker.Image.generate(4, 4, (x, y) -> x + y));
        };
        cache.get("a", 128, load);
        cache.get("b", 128, load);
        cache.get("a", 128, load);
        cache.get("c", 128, load);
        cache.get("a", 128, load);
        assertEquals(3, reads.get());
        cache.get("b", 128, load);
        assertEquals(4, reads.get());
        assertEquals(128, cache.bytes());
        for (int i = 0; i < 5000; i++) cache.get("missing" + i, 128, Optional::empty);
        assertEquals(0, cache.bytes());
        cache.clear();
        assertEquals(0, cache.bytes());
    }
}
