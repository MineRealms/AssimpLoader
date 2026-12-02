package cn.minerealms.assimploader.render;

/** Bounds retained material planes before any worker allocates or packs them. */
final class TextureMemoryPolicy {
    private TextureMemoryPolicy() {}

    static int dimension(int materials, long budget) {
        long sceneBudget = Math.min(128L * 1024 * 1024, budget * 3 / 4);
        return Math.max(1, Math.min(2048, (int) Math.sqrt(sceneBudget / (12L * Math.max(1, materials)))));
    }

    static long bytes(cn.minerealms.assimploader.material.LabPbrPacker.Image image) {
        return image == null ? 0 : (long) image.width() * image.height() * Integer.BYTES;
    }
}
