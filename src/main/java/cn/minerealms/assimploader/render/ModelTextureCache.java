package cn.minerealms.assimploader.render;

import cn.minerealms.assimploader.AssimpLoader;
import cn.minerealms.assimploader.compat.OculusPBRSupport;
import cn.minerealms.assimploader.material.LabPbrPacker;
import cn.minerealms.assimploader.model.AssimpMaterial;
import cn.minerealms.assimploader.model.AssimpMesh;
import cn.minerealms.assimploader.model.AssimpScene;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import cn.minerealms.assimploader.util.ResourceLocations;
/** Material texture ownership shared by world, item and preview renderers, scoped to one resource generation. */
public final class ModelTextureCache {
    public static final ResourceLocation WHITE = ResourceLocations.of("minecraft", "textures/block/white_concrete.png");
    private static final Map<AssimpScene, SceneTextures> CACHE = new IdentityHashMap<>();
    private static final Map<Entry, Long> RESIDENT = new LinkedHashMap<>(16, .75f, true);
    private static final TextureImageCache<ImageKey> IMAGES = new TextureImageCache<>();
    private static long residentBytes;
    private static final AtomicInteger WORKER_ID = new AtomicInteger();
    // Count completed preparations until their render callback uploads or retires them.
    private static final Semaphore PREPARATIONS = new Semaphore(2);
    private static final ThreadPoolExecutor WORKERS = new ThreadPoolExecutor(1, 2, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(64), task -> {
                Thread worker = new Thread(task, "AssimpLoader-textures-" + WORKER_ID.incrementAndGet());
                worker.setDaemon(true);
                return worker;
            }, new ThreadPoolExecutor.AbortPolicy());
    private static long nextTexture, nextScene;

    private ModelTextureCache() {}

    private record ImageKey(long scene, String path, Path source, boolean authored, int dimension) {}

    private static long budget() {
        return (long) cn.minerealms.assimploader.config.AssimpLoaderConfig.getIntOrDefault(
                cn.minerealms.assimploader.config.AssimpLoaderConfig.CLIENT.textureCacheSizeMB, 512) * 1024 * 1024;
    }

    private static void reserve(Entry entry, long bytes) {
        Long previous = RESIDENT.remove(entry);
        if (previous != null) residentBytes -= previous;
        long limit = budget() * 3 / 4;
        var iterator = RESIDENT.entrySet().iterator();
        while (iterator.hasNext() && residentBytes + bytes > limit) {
            var retired = iterator.next();
            Entry old = retired.getKey();
            residentBytes -= retired.getValue();
            iterator.remove();
            old.owner.materials.values().removeIf(value -> value == old);
            old.owner.embedded.values().removeIf(value -> value == old);
            old.close(Minecraft.getInstance().getTextureManager());
            if (old.owner.materials.isEmpty() && old.owner.embedded.isEmpty()) {
                old.owner.closed = true;
                CACHE.remove(old.owner.scene);
            }
        }
        RESIDENT.put(entry, bytes);
        residentBytes += bytes;
    }

    public static ResourceLocation getTexture(AssimpScene scene, AssimpMesh mesh) {
        return getTexture(scene, material(scene, mesh));
    }

    public static ResourceLocation getTexture(AssimpScene scene, AssimpMaterial material) {
        if (material == null) return WHITE;
        RenderSystem.assertOnRenderThread();
        SceneTextures textures = CACHE.computeIfAbsent(scene, SceneTextures::new);
        Entry entry = textures.materials.computeIfAbsent(material,
                ignored -> textures.create(material, material.getDiffuseTexture()));
        RESIDENT.get(entry);
        entry.schedule();
        var view=cn.minerealms.assimploader.debug.MaterialDebugViews.current();
        if(view!=cn.minerealms.assimploader.config.AssimpLoaderConfig.MaterialView.DEFAULT) return entry.debug(view);
        OculusPBRSupport.prepareTexture(entry.location);
        return entry.location;
    }

    public static AssimpMaterial material(AssimpScene scene, AssimpMesh mesh) {
        int index = mesh.getMaterialIndex();
        AssimpMaterial override=cn.minerealms.assimploader.workbench.client.WorkbenchRuntime.material(scene,index);
        if(override!=null)return override;
        return index >= 0 && index < scene.getMaterials().size() ? scene.getMaterials().get(index) : null;
    }

    /** Release only an editor-owned variant, including an obsolete pending texture upload. */
    public static void releaseMaterial(AssimpScene scene, AssimpMaterial material) {
        RenderSystem.assertOnRenderThread();
        SceneTextures textures = CACHE.get(scene);
        Entry entry = textures == null ? null : textures.materials.remove(material);
        if (entry != null) {
            Long bytes = RESIDENT.remove(entry);
            if (bytes != null) residentBytes -= bytes;
            entry.close(Minecraft.getInstance().getTextureManager());
        }
    }

    public static ResourceLocation getEmbeddedTexture(AssimpScene scene, int index) {
        if (index < 0 || index >= scene.getTextureCount()) return null;
        RenderSystem.assertOnRenderThread();
        SceneTextures textures = CACHE.computeIfAbsent(scene, SceneTextures::new);
        Entry entry = textures.embedded.computeIfAbsent(index, ignored -> textures.create(null, "*" + index));
        RESIDENT.get(entry);
        entry.schedule();
        return entry.location;
    }

    /** Diagnostics distinguish prepared image channels from actual non-default Oculus bindings. */
    public static TextureStatus status(AssimpScene scene, AssimpMaterial material) {
        SceneTextures textures = CACHE.get(scene);
        Entry entry = textures == null ? null : textures.materials.get(material);
        if (entry == null || entry.texture == null) return new TextureStatus(WHITE, false, false, false, 0, 0, "none", "none", entry != null && entry.failed);
        AssimpPbrTexture texture = entry.texture;
        return new TextureStatus(entry.location, texture.isReady(), texture.hasNormalMap(), texture.hasSpecularMap(),
                texture.normalTextureId(), texture.specularTextureId(), entry.normalSource, entry.specularSource, entry.failed);
    }

    public record TextureStatus(ResourceLocation albedo, boolean ready, boolean normalImage, boolean specularImage,
                                int normalTextureId, int specularTextureId, String normalSource,
                                String specularSource, boolean failed) {}

    /** Immutable prepared images also serve previews that do not use the Oculus pipeline. */
    public static cn.minerealms.assimploader.material.LabPbrPacker.PackedTextures packedTextures(AssimpScene scene,AssimpMaterial material) {
        RenderSystem.assertOnRenderThread();
        SceneTextures textures=CACHE.get(scene);
        Entry entry=textures==null?null:textures.materials.get(material);
        return entry==null||entry.texture==null?null:entry.texture.maps();
    }

    public static ResourceLocation resolveResource(ResourceLocation source, String texturePath) {
        if (texturePath == null || texturePath.isBlank() || texturePath.startsWith("*")) return null;
        String path = texturePath.replace('\\', '/');
        if (path.startsWith("/") || path.matches("^[A-Za-z]:.*")) return null;
        // Embedded image labels can contain capitals; optional pack siblings must use legal pack paths.
        if (!path.matches("[a-z0-9_./:-]+")) return null;
        if (path.contains(":")) return ResourceLocation.tryParse(path);
        if (source == null) return ResourceLocation.tryParse(path);
        String parent = source.getPath().substring(0, source.getPath().lastIndexOf('/') + 1);
        Path resolved = Path.of(parent).resolve(path).normalize();
        if (resolved.isAbsolute() || resolved.startsWith("..")) return null;
        return ResourceLocation.tryParse(source.getNamespace() + ":" + resolved.toString().replace('\\', '/'));
    }

    /** Filesystem sources remain confined to the model's actual parent directory, including symlink resolution. */
    static Path resolveFile(Path source, String texturePath) throws IOException {
        return resolveFile(source,texturePath,false);
    }
    /** Only explicit editor material variants may use author-selected absolute files. */
    static Path resolveFile(Path source,String texturePath,boolean authored) throws IOException {
        if(authored&&texturePath!=null&&!texturePath.isBlank()){
            try{Path explicit=Path.of(texturePath.replace('\\','/'));if(explicit.isAbsolute())return Files.isRegularFile(explicit)?explicit.toAbsolutePath().normalize():null;}
            catch(java.nio.file.InvalidPathException invalid){return null;}
        }
        if (source == null || texturePath == null || texturePath.isBlank() || texturePath.startsWith("*")) return null;
        if(Files.isRegularFile(cn.minerealms.assimploader.resource.LocalModelResources.indexPath(source))){
            var resources=cn.minerealms.assimploader.resource.LocalModelResources.open(source);
            Path candidate=resources.resolve(texturePath,source);
            return Files.isRegularFile(candidate)?candidate:null;
        }
        String path = texturePath.replace('\\', '/');
        if (path.startsWith("/") || path.contains(":")) return null;
        // Keep the lexical path for callers (important on Windows where the
        // input may use an 8.3 alias), while using canonical paths only for
        // the containment check so symlinks cannot escape the model folder.
        Path directory = source.toAbsolutePath().normalize().getParent();
        if (directory == null || !directory.startsWith(directory.getRoot())) return null;
        Path realDirectory = directory.toRealPath();
        Path candidate = directory.resolve(path).normalize();
        if (!candidate.startsWith(directory) || !Files.isRegularFile(candidate)) return null;
        return candidate.toRealPath().startsWith(realDirectory) ? candidate : null;
    }

    public static void clear() {
        if (!RenderSystem.isOnRenderThread()) {
            RenderSystem.recordRenderCall(ModelTextureCache::clear);
            return;
        }
        var manager = Minecraft.getInstance().getTextureManager();
        for (SceneTextures textures : CACHE.values()) {
            textures.closed = true;
            for (Entry entry : textures.materials.values()) entry.close(manager);
            for (Entry entry : textures.embedded.values()) entry.close(manager);
        }
        CACHE.clear();
        RESIDENT.clear();
        residentBytes = 0;
        IMAGES.clear();
        WORKERS.purge();
        OculusPBRSupport.reset();
    }

    private static final class SceneTextures {
        private final AssimpScene scene;
        private final long imageId = nextScene++;
        private final ResourceManager resources;
        private final Map<AssimpMaterial, Entry> materials = new IdentityHashMap<>();
        private final Map<Integer, Entry> embedded = new HashMap<>();
        private final int dimension;
        private volatile boolean closed;

        private SceneTextures(AssimpScene scene) {
            this.scene = scene;
            resources = Minecraft.getInstance().getResourceManager();
            dimension = TextureMemoryPolicy.dimension(scene.getMaterialCount() + scene.getTextureCount(), budget());
            AssimpLoader.LOGGER.info("Model texture budget: source={} materials={} embedded={} maxDimension={} preparedBudgetMiB={}",
                    scene.getSourcePath() == null ? scene.getSourceResource() : scene.getSourcePath(),
                    scene.getMaterialCount(), scene.getTextureCount(), dimension, budget() * 3 / 4 / 1024 / 1024);
        }

        private Entry create(AssimpMaterial material, String path) {
            OculusPBRSupport.ensureLoaderRegistered();
            ResourceLocation location = ResourceLocations.of("assimploader", "runtime/material_" + nextTexture++);
            AssimpPbrTexture texture = null;
            try {
                texture = new AssimpPbrTexture();
                Minecraft.getInstance().getTextureManager().register(location, texture);
                return new Entry(this, material, path, location, texture);
            } catch (RuntimeException | LinkageError exception) {
                if (texture != null) { texture.close(); texture.releaseId(); }
                AssimpLoader.LOGGER.warn("Could not create model texture {}; using neutral albedo", path, exception);
                return new Entry(this, material, path, WHITE, null);
            }
        }

        private PbrTexturePreparation.Prepared prepare(AssimpMaterial material, String path, Path source) {
            String siblingBase = path;
            int embeddedIndex = scene.findEmbeddedTextureIndex(path);
            if (embeddedIndex >= 0) {
                String name = scene.getTextures().get(embeddedIndex).getFilename();
                if (name != null && !name.isBlank()) siblingBase = name.replace('\\', '/');
            }
            if (material != null && material.getPbrInputs().hasUnsupportedUv()) {
                AssimpLoader.LOGGER.warn("Model material {} references unsupported PBR UV sets; only UV0 channels will be used", material.getName());
            }
            return PbrTexturePreparation.prepare(path, siblingBase, material == null ? null : material.getPbrInputs(),
                    material == null ? cn.minerealms.assimploader.material.MaterialAlpha.SOURCE : material.getAlphaPolicy(),
                    reference -> image(reference,source,material!=null&&material.isDetached()));
        }

        private LabPbrPacker.Image image(String path,Path source,boolean authored) {
            if (closed || path == null || path.isBlank()) return null;
            int embedded=authoredAbsolute(path,authored)?-1:scene.findEmbeddedTextureIndex(path);
            String key=embedded>=0?"embedded:"+embedded:path;
            return IMAGES.get(new ImageKey(imageId,key,source,authored,dimension), budget() / 4,
                    () -> loadImage(path,source,authored)).orElse(null);
        }

        private static boolean authoredAbsolute(String path,boolean authored){
            if(!authored)return false;
            try{return Path.of(path.replace('\\','/')).isAbsolute();}catch(java.nio.file.InvalidPathException invalid){return false;}
        }

        private Optional<LabPbrPacker.Image> loadImage(String path,Path source,boolean authored) {
            try {
                if(authoredAbsolute(path,authored)) {
                    Path selected=resolveFile(source,path,true);if(selected==null)return Optional.empty();
                    try(InputStream stream=Files.newInputStream(selected)){return Optional.of(decode(stream));}
                }
                int embeddedIndex = scene.findEmbeddedTextureIndex(path);
                if (embeddedIndex >= 0) {
                    return Optional.of(scene.getTextures().get(embeddedIndex).decodeBounded(dimension));
                }
                if(source!=null&&!java.util.Objects.equals(source,scene.getSourcePath())) {
                    Path local=resolveFile(source,path,authored);
                    if(local!=null)try(InputStream stream=Files.newInputStream(local)){return Optional.of(decode(stream));}
                }
                ResourceLocation resource = resolveResource(scene.getSourceResource(), path);
                if (resource != null) {
                    var found = resources.getResource(resource);
                    if (found.isPresent()) {
                        try (InputStream stream = found.get().open()) {
                            return Optional.of(decode(stream));
                        }
                    }
                }
                Path file = resolveFile(source, path,authored);
                if (file != null) {
                    try (InputStream stream = Files.newInputStream(file)) {
                        return Optional.of(decode(stream));
                    }
                }
            } catch (IOException | RuntimeException exception) {
                AssimpLoader.LOGGER.warn("Could not decode model image {}", path, exception);
            }
            return Optional.empty();
        }

        private LabPbrPacker.Image decode(InputStream stream) throws IOException {
            return cn.minerealms.assimploader.material.MaterialImageDecoder.read(stream, dimension);
        }
    }

    private static final class Entry {
        private final SceneTextures owner;
        private final AssimpMaterial material;
        private final String path;
        private final Path source;
        private final ResourceLocation location;
        private final AssimpPbrTexture texture;
        private CompletableFuture<PbrTexturePreparation.Prepared> pending;
        private PbrTexturePreparation.Prepared prepared;
        private final Map<cn.minerealms.assimploader.config.AssimpLoaderConfig.MaterialView,ResourceLocation> debugTextures=new java.util.EnumMap<>(cn.minerealms.assimploader.config.AssimpLoaderConfig.MaterialView.class);
        private final java.util.Set<cn.minerealms.assimploader.config.AssimpLoaderConfig.MaterialView> debugPending=java.util.EnumSet.noneOf(cn.minerealms.assimploader.config.AssimpLoaderConfig.MaterialView.class);
        private boolean failed;
        private boolean complete;
        private volatile boolean closed;
        private String normalSource = "pending";
        private String specularSource = "pending";

        private Entry(SceneTextures owner, AssimpMaterial material, String path, ResourceLocation location, AssimpPbrTexture texture) {
            this.owner = owner;
            this.material = material;
            this.path = path;
            this.source = cn.minerealms.assimploader.workbench.client.WorkbenchRuntime.textureSource(owner.scene);
            this.location = location;
            this.texture = texture;
            failed = texture == null;
        }

        private void schedule() {
            if (pending != null || complete || failed || closed) return;
            if (!PREPARATIONS.tryAcquire()) return;
            try {
                reserve(this, 12L * owner.dimension * owner.dimension);
                pending = CompletableFuture.supplyAsync(() -> closed || owner.closed ? null : owner.prepare(material, path, source), WORKERS);
                pending.whenComplete((prepared, error) -> RenderSystem.recordRenderCall(() -> {
                    try {
                        pending = null;
                        if (closed || owner.closed) return;
                        if (error != null) {
                            failed = true;
                            reserve(this, 4);
                            AssimpLoader.LOGGER.warn("Could not prepare model material {}", path, error);
                            return;
                        }
                        OculusPBRSupport.invalidateTexture(texture);
                        texture.publish(prepared.albedo(), prepared.maps());
                        this.prepared=prepared;
                        complete = true;
                        normalSource = prepared.normalSource();
                        specularSource = prepared.specularSource();
                        reserve(this, TextureMemoryPolicy.bytes(prepared.albedo())
                                + TextureMemoryPolicy.bytes(prepared.maps().normal()) + TextureMemoryPolicy.bytes(prepared.maps().specular()));
                        AssimpLoader.LOGGER.debug("Model material ready: name={} albedo={} size={}x{} normal={} specular={} residentMiB={} sourceCacheMiB={}",
                                material == null ? "embedded" : material.getName(), path,
                                prepared.albedo().width(), prepared.albedo().height(), normalSource, specularSource,
                                residentBytes / 1024 / 1024, IMAGES.bytes() / 1024 / 1024);
                    } catch (RuntimeException | LinkageError exception) {
                        failed = true;
                        reserve(this, 4);
                        AssimpLoader.LOGGER.warn("Could not upload model material {}", path, exception);
                    } finally {
                        PREPARATIONS.release();
                    }
                }));
            } catch (RejectedExecutionException busy) {
                // Queue capacity is bounded; retry scheduling on a later frame without doing work on the render thread.
                pending = null;
                reserve(this, 4);
                PREPARATIONS.release();
            } catch (RuntimeException | Error failure) {
                PREPARATIONS.release();
                throw failure;
            }
        }

        private ResourceLocation debug(cn.minerealms.assimploader.config.AssimpLoaderConfig.MaterialView view) {
            ResourceLocation ready=debugTextures.get(view);
            if(ready!=null)return ready;
            if(prepared==null || debugPending.contains(view) || closed)return WHITE;
            var data=prepared;
            debugPending.add(view);
            try {
                CompletableFuture.supplyAsync(()->cn.minerealms.assimploader.debug.MaterialDebugViews.image(view,data.albedo(),data.maps()),WORKERS)
                    .whenComplete((image,error)->RenderSystem.recordRenderCall(()->{
                        debugPending.remove(view);
                        if(closed || owner.closed || error!=null)return;
                        var location=ResourceLocations.of("assimploader", "runtime/debug_"+nextTexture++);
                        var texture=new net.minecraft.client.renderer.texture.DynamicTexture(AssimpPbrTexture.nativeImage(image));
                        try {
                            Minecraft.getInstance().getTextureManager().register(location,texture);
                            texture.setFilter(false,false);debugTextures.put(view,location);
                            reserve(this, RESIDENT.getOrDefault(this, 0L) + TextureMemoryPolicy.bytes(image));
                        } catch(RuntimeException | Error failure) {texture.close();texture.releaseId();throw failure;}
                    }));
            } catch(RejectedExecutionException busy){debugPending.remove(view);}
            return WHITE;
        }

        private void close(net.minecraft.client.renderer.texture.TextureManager manager) {
            if (closed) return;
            closed = true;
            if (pending != null) pending.cancel(false);
            var retired = new java.util.ArrayList<>(debugTextures.values());
            if (texture != null) retired.add(location);
            debugTextures.clear();
            debugPending.clear();
            prepared = null;
            // Iris can still hold this location in a queued translucent/outline batch this frame.
            if (!retired.isEmpty()) ClientRenderResources.releaseAfterFrame(() -> retired.forEach(manager::release));
        }
    }
}
