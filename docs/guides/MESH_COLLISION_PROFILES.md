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
      "cubeSize": 0.125,
      "meshRules": [
        { "mesh": "Chair_Cushion*", "cubeSize": 0.0625 },
        { "mesh": "Chair_Leg*", "cubeSize": 0.03125 }
      ],
      "mergeBoxes": false,
      "maxBoxes": 4096,
      "maxVertices": 250000,
      "maxVoxels": 1000000,
      "fill": "solid"
    }

Mesh and node selectors are case-sensitive glob patterns. * matches any
sequence and ? matches one character. Nonempty include lists restrict which
parts are sampled; any matching mesh or node exclusion wins. Unlisted fields,
invalid paths, unsupported profile versions, and work-budget violations fail
the profile and are written to the server logger. The fill value is surface or
solid; surface is suitable for open meshes and preserves hollow objects.

cubeSize is the side length of each sampled cube in model units (one unit is
one Minecraft block). A sphere is covered with a staircase of cubes intersecting
its triangles, and solid fills its enclosed interior with cubes too. Empty
outside corners remain empty; the result is not the sphere's enclosing AABB.
The conservative surface cover may extend by up to one cell per axis.

meshRules override cubeSize for individual meshes. Each entry requires a mesh
glob and cubeSize; an optional node glob restricts the scene-node instance.
Both must match, and the last matching rule wins. Include/exclude rules are
applied first, so a size rule cannot restore an excluded mesh. Different sizes
use separate grids after node transforms. Meshes with equal sizes share a grid;
solid filling requires a closed surface within that grid. Open/leaking meshes
can only provide a surface cover.

By default mergeBoxes is false: saved and synchronized boxes are individual,
equal-sided cubes at each mesh's configured size. Setting it to true allows
adjacent occupied cells to be compressed into cuboids with exactly the same
occupied union. Minecraft may also optimize its runtime VoxelShape without
changing that collision volume. The legacy resolution field aliases cubeSize;
do not specify both.

Defaults are 1/8-block cubes, solid fill, no merging, 4096 cubes/boxes, 250,000
vertices, and 1,000,000 grid cells summed across all size grids. Sizes range from
1/64 to 1 block. Each profile permits at most 4096 boxes, and a server snapshot
at most 32768 boxes. Hard limits reject excessive assets instead of stalling world load.
Exceeding maxBoxes never silently changes cubeSize or substitutes a giant box;
startup logs the error and keeps the previous valid world fit when available.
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

## Optional PhyWorks Modes

Each profile may set `physicsMode` to `CUBE` (the default) or `MESH`. Both modes
still generate the same fitted cubes for Minecraft player collision. The mode
selects the geometry offered to an optional server physics adapter:

| Mode | Native geometry | Surface assignment |
|---|---|---|
| CUBE | Compound static body made from the cached cube union | Default body contact material |
| MESH | Original selected static triangle submeshes | Per mesh/node/source-material rule |

For example, add these fields to a profile:

```json
{
  "physicsMode": "MESH",
  "materialRules": [
    { "mesh": "Glass_*", "surface": "phyworks:glass" },
    { "mesh": "Plate_*", "surface": "phyworks:steel" },
    { "sourceMaterial": "Wood*", "surface": "phyworks:wood" }
  ]
}
```

All specified selectors on a material rule must match. Missing selectors default
to `*`; matching is case-sensitive and the last matching rule wins. Each entry
requires `surface`, a resource-style key or `default`. These are adapter-neutral
keys: AssimpLoader does not depend on PhyWorks or interpret their physical
parameters. Excluded meshes never reach the cube fitter or mesh exporter.
`cubeSize`, `meshRules`, `fill`, and `mergeBoxes` only affect fitted cubes;
they do not simplify or fill the triangle geometry in MESH mode.

`MeshCollisionWorldData.asset(profile)` exposes an immutable session asset with
player boxes and, in MESH mode, original submeshes, baked node transforms, source
material names, and surface keys. Triangle data is retained once per profile in
server memory. Persisted boxes are reused when inputs match; triangle data is
loaded again at server startup and is not copied into every chunk or sent to
clients. Mesh budgets are 2 million triangles per profile and 128 MiB of source
vertex/index arrays per world snapshot, in addition to the existing fit limits.
Missing/invalid sources can retain old player cubes; the physics adapter rejects
a MESH asset without triangles and logs the reason.

The bundled PhyWorks adapter only creates static mesh bodies. Animated scenes
and skinned selected meshes are rejected. Exact triangle geometry does not
automatically provide dynamic concave bodies, material penetration, holes,
fracture, or Unity component conversion.

Host block entities register their loaded instances on the server thread:

```java
UUID token = MeshCollisionInstanceRegistry.register(level, blockPos, profileId);
// On removal/chunk unload, using the token returned by this registration:
MeshCollisionInstanceRegistry.unregister(level, blockPos, token);
```

The PhyWorks block adapter uses `(blockX + .5, blockY, blockZ + .5)` as its local
origin, matching Showcase. Its instance registry has no per-instance rotation
or scale yet. Other hosts can consume the session asset and create bodies with
their own transform through the PhyWorks Java API. The library registry holds no
native pointers. Stale removal tokens cannot unregister newer instances.

Mode and surface rules follow the same frozen session boundary as player cubes.
They can be supplied by JSON, Java, or `AssimpCollision.register` in KubeJS.
Neither resource reload nor chunk unload/reload changes an active profile.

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
        cubeSize: 0.125,
        meshRules: [{ mesh: '*Blade*', cubeSize: 0.03125 }],
        mergeBoxes: false,
        maxBoxes: 4096,
        fill: 'solid'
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
            List.of(), List.of("Decoration_*"), .125f, 4096,
            250_000, 1_000_000, MeshCollisionDefinition.Fill.SOLID,
            List.of(new MeshCollisionDefinition.MeshRule("Chair_Cushion*", .0625f)), false);
    MeshCollisionRegistry.registerJava(new MeshCollisionProfile(id, model, selection));

The showcase samples fit a packaged knife and three PBR spheres. The spheres
use 1/16, 1/8, and 1/4-block cubes selected by node name; their slope helper is
excluded. See the bundled pbr_probe.json for the full per-mesh example. The
knife uses a uniform 1/16-block grid. Every showcase model queries the
conventional profile assimpshowcase:showcase/<modelName>; adding its data-pack
profile and server source model enables fitting without changing Java. Models
without a configured profile retain the previous full anchor-block shape.
Cross-block block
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

Fitter tests validate selector precedence, face rasterization, filled sphere
interiors, round stepped boundaries, independent mesh sizes, optional merging,
limits, node transforms, and the bundled knife/spheres. Lifecycle tests cover persisted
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
Repeat with the same world to verify disk cache reuse (0 fitted, 2 cached;
3 cached with the KubeJS fixture), or
use :1.20.1-forge:runServer for Forge.

For live snapshot synchronization, configure the disposable server's port, add
-PserverMeshCollisionSmokeWaitForClient -PwithKubeJS to its run, and start a
client using '-PclientServer=127.0.0.1:<port>' -PclientMeshCollisionSmoke
-PclientUsername=CollisionSmoke. The client
must receive all three server profiles and build the fitted shape before it logs
SUCCESS and exits. Reconnect, world switching, and visual debug rendering are
separate acceptance work. The current cube extension passed fitting, lifecycle,
and shape tests on Forge 1.20.1 and NeoForge 1.21.1. Both dedicated-server
acceptance runs also checked the solid sphere centers (including overhangs), knife
contact, and reload immutability. Live login on both loaders had verified matching
server snapshots before this extension; the extended wire format has codec tests.
The earlier NeoForge run had Iris/Sodium loaded (no shader pack enabled);
Forge's network run did not load Oculus.
