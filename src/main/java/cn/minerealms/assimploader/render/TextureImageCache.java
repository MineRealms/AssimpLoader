package cn.minerealms.assimploader.render;

import cn.minerealms.assimploader.material.LabPbrPacker;

import java.util.LinkedHashMap;
import java.util.Optional;
import java.util.function.Supplier;

/** Small decoded-source LRU; material variants retain only their published planes. */
final class TextureImageCache<K> {
    private final LinkedHashMap<K, Optional<LabPbrPacker.Image>> images = new LinkedHashMap<>(16, .75f, true);
    private long bytes;

    Optional<LabPbrPacker.Image> get(K key, long budget, Supplier<Optional<LabPbrPacker.Image>> loader) {
        synchronized (this) {
            var existing = images.get(key);
            if (existing != null) return existing;
        }
        var loaded = loader.get();
        synchronized (this) {
            var existing = images.get(key);
            if (existing != null) return existing;
            long cost = TextureMemoryPolicy.bytes(loaded.orElse(null));
            if (cost > budget) return loaded;
            var iterator = images.entrySet().iterator();
            while (iterator.hasNext() && (bytes + cost > budget || images.size() >= 4096)) {
                bytes -= TextureMemoryPolicy.bytes(iterator.next().getValue().orElse(null));
                iterator.remove();
            }
            images.put(key, loaded);
            bytes += cost;
        }
        return loaded;
    }

    synchronized void clear() { images.clear(); bytes = 0; }
    synchronized long bytes() { return bytes; }
}
