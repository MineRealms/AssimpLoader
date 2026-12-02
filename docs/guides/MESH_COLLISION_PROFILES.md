# Mesh-Fitted Collision Profiles

AssimpLoader contains the reusable profile, selector, voxel fitter, world cache,
and Minecraft shape conversion. AssimpShowcase is a separate example mod that
connects a fitted model to a real block shape.

## Data-Pack Profile

Put profiles under data/<namespace>/assimp_mesh_collisions/<id>.json.
The server-side source model and any side files must be in the data pack under
data/<namespace>/assimp_collision_models/. Server collision never reads a
connected client's texture or render resources.

    {
      "version": 1,
      "model": "example:assimp_collision_models/props/chair.fbx",
      "meshIncludes": ["Chair_*"],
      "meshExcludes": ["*_collision_ignore*", "*_glass*"],
      "nodeIncludes": [],
      "nodeExcludes": ["Decoration_*"],
      "resolution": 0.125,
      "maxBoxes": 128,
      "maxVertices": 250000,
      "maxVoxels": 1000000,
      "fill": "surface"
    }

Mesh and node selectors are case-sensitive glob patterns. * matches any
sequence and ? matches one character. Nonempty include lists restrict which
parts are sampled; any matching mesh or node exclusion wins. Unlisted fields,
invalid paths, unsupported profile versions, and work-budget violations fail
the profile and are written to the server logger. The fill value is surface or
solid; surface is suitable for open meshes and preserves hollow objects.

Defaults are 1/8-block resolution, 128 boxes, 250,000 vertices, and 1,000,000
grid cells. Hard limits reject excessive assets instead of stalling world load.
Skinned meshes are currently rejected. Fit animated models from their static
source/bind-pose meshes, or exclude them. Rotation/scale imported in the node
tree is baked into each mesh before fitting.

## World Lifetime

At world-server startup the mod reads JSON profiles, registered Java defaults,
and KubeJS overrides, then builds a snapshot. Compiled data is written by
Minecraft's SavedData system to
<world>/data/assimploader_mesh_collisions.dat.

When a world starts again, the fitter compares the selected profile and every
model side-file digest against the saved entry. Unchanged entries reuse their
stored boxes; changed entries are rebuilt. /reload, client resource reload,
KubeJS reload, chunk unload/reload, and reconnect do not resample or replace an
active world snapshot. Re-entering a single-player world or restarting a
multiplayer server is the update boundary.

Clients receive the server's bounded collision snapshot on login. It is
independent of client textures and mesh import caches. The showcase adapter
uses that snapshot on both client and server to return a cached Minecraft
VoxelShape. Client resources cannot author or override multiplayer collision.

## KubeJS

AssimpLoader binds AssimpCollision in server_scripts. Registering an override
affects the next world-server startup; hot reload only changes the pending
definition.

    AssimpCollision.register(
      'assimpshowcase:showcase/knife_material',
      'assimpshowcase:assimp_collision_models/showcase/knife_material.fbx',
      JSON.stringify({
        meshIncludes: ['*'],
        meshExcludes: ['*collision_ignore*'],
        resolution: 0.125,
        maxBoxes: 128,
        fill: 'surface'
      })
    )

AssimpCollision.remove(id) removes the KubeJS override for the next
server start. KubeJS overrides matching data-pack profiles; data-pack profiles
override Java defaults.

Use `enabled: false` in a profile (with its model field) to disable that profile.
Removing an override exposes the data-pack or Java default again. Removing a
mesh via an exclusion omits it from sampling entirely. Profiles are opt-in;
registering a profile does not replace every entity's vanilla hitbox.

## Java

Mods can register a default before the world starts. The same validated profile
type is used by all authoring paths:

    var id = ResourceLocations.of("example", "props/chair");
    var model = ResourceLocations.of("example", "assimp_collision_models/props/chair.fbx");
    var selection = new MeshCollisionDefinition(
            List.of("Chair_*"), List.of("*_collision_ignore*"),
            List.of(), List.of("Decoration_*"), .125f, 128,
            250_000, 1_000_000, MeshCollisionDefinition.Fill.SURFACE);
    MeshCollisionRegistry.registerJava(new MeshCollisionProfile(id, model, selection));

The showcase sample fits a packaged knife mesh and returns its generated
multi-box shape from the showcase_knife_material block. Cross-block block
collision uses vanilla's large-shape scan; host adapters for models extending
more than one block beyond their anchor need an additional spatial broad phase.
The current work fits static block models and does not add arbitrary entity
movement, attack, or projectile hooks.

The block adapter uses dynamicShape() so Minecraft does not retain an initial
full-cube shape before the server snapshot arrives. Its getShape method obtains
the frozen profile using MeshCollisionRegistry.worldBoxes(blockGetter, id),
which handles server levels, server-thread pathfinding views, and the synced
client cache, then calls
MeshCollisionVoxelShapes.get(boxes, .5, 0, .5). The offset matches the renderer's
block-local origin. Returning this shape also supplies vanilla block collision
and selection raycasts. See
[ShowcaseBlock.java](../../src/showcase/java/cn/minerealms/assimpshowcase/showcase/ShowcaseBlock.java) for the full
adapter. Each query reuses its VoxelShape; no import or sampling runs per tick.

## Verification Boundary

Fitter tests validate selector precedence, face rasterization, solid fill,
limits, node transforms, and the bundled knife. Lifecycle tests cover persisted
reuse, changed geometry at the next start, failed replacement fallback,
JSON/KubeJS precedence, frozen live snapshots, and client cache ownership.
Shape tests exercise entity movement through a gap and into a sampled post.

The dedicated-server acceptance places the knife, checks actual entity contact
and empty regions, reloads server resources, and verifies the same snapshot and
shape are still used. Run it in a disposable server directory with an accepted
Minecraft EULA:

    ./gradlew :1.21.1-neoforge:runServer -PserverGameDir=run-collision-test -PserverMeshCollisionSmoke

The server exits after acceptance; the Gradle task fails without a SUCCESS log.
Adding -PwithKubeJS installs the bundled server script fixture for that run and
cleans it up afterwards. It must register smoke:kubejs_knife successfully before
the startup and reload assertions pass.
Repeat with the same world to verify disk cache reuse (0 fitted, 1 cached), or
use :1.20.1-forge:runServer for Forge.

For live snapshot synchronization, configure the disposable server's port, add
-PserverMeshCollisionSmokeWaitForClient -PwithKubeJS to its run, and start a
client using '-PclientServer=127.0.0.1:<port>' -PclientMeshCollisionSmoke
-PclientUsername=CollisionSmoke. The client
must receive both server profiles and build the fitted shape before it logs
SUCCESS and exits. Reconnect, world switching, and visual debug rendering are
separate acceptance work. Dedicated-server contact/reload/cache acceptance has
passed on Forge 1.20.1 and NeoForge 1.21.1. Live login on both loaders received
the matching server snapshot. NeoForge also had Iris/Sodium loaded (no shader
pack enabled); Forge's network run did not load Oculus.
