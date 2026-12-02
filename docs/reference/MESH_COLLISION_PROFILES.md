# Mesh-Fitted Collision Profiles

Status: implemented for static showcase blocks, with configurable per-mesh cube
grids and solid filling. Unit tests cover both Forge 1.20.1 and NeoForge 1.21.1.
Dedicated-server acceptance covers actual entity contact, empty mesh regions,
pathfinding views, KubeJS authoring, disk cache reuse, and immutable resource
reloads. Both current server runs also checked solid sphere cubes at independent
sizes. Live client delivery on both loaders was verified before this extension;
the extended protocol has bounded codec tests. That earlier NeoForge login had
Iris/Sodium loaded, without an active shader pack. See
../guides/MESH_COLLISION_PROFILES.md for the format and limits.

AssimpLoader owns the reusable mesh sampling, fitting, cache, and query APIs.
AssimpShowcase is a separate example mod. It demonstrates how Java code consumes
the library API and connects fitted boxes to Minecraft collision shapes.

Profiles also offer an optional `physicsMode`: CUBE exposes fitted boxes to a
physics engine; MESH retains selected original static submeshes and per-part
surface keys. Player collision uses fitted boxes in both modes. AssimpLoader
provides immutable geometry and a loaded-instance registry without depending on
PhyWorks. Its optional PhyWorks adapter owns native bodies, material response,
and cooking caches. See the guide for material selectors, budgets, and static
mesh limits. This does not add ballistic damage or dynamic mesh fracture.

Collision profiles select mesh parts by name and/or scene node. Include patterns
restrict sampling when present; exclude patterns always win. A profile can come
from a data pack JSON resource, Java registration, or KubeJS server scripts.
Inputs from all three sources are resolved before a world collision snapshot is
built. Precedence is a Java-registered default, replaced by a data-pack
definition, then an explicit KubeJS override. All use the same validated schema
and selectors. A host can also construct a definition directly in Java.

The server builds one immutable collision snapshot when a world server starts.
The compiled boxes and their source fingerprint live in that world's
`SavedData`. `/reload`, client resource reloads, and KubeJS script reloads do not
change an active snapshot. A later integrated-server start (re-entering a
single-player world) or multiplayer server restart checks the inputs again and
rebuilds only changed profiles. The resulting snapshot is sent to clients and
is independent of their later texture or visual-model reloads.

Profile JSON is data-pack behavior under
`data/<namespace>/assimp_mesh_collisions/`. Sampling geometry must also be
available to the server under `data/<namespace>/assimp_collision_models/`.
It must not depend on a connected client's resource pack or render-model cache.
Visual geometry and textures remain under `assets/<namespace>/`. A distribution
can ship both data and assets, but a client resource pack alone cannot install
authoritative collision behavior on a multiplayer server.

Use the overworld's `DimensionDataStorage` for a server-wide `SavedData` entry,
at `<world>/data/assimploader_mesh_collisions.dat`. Each record contains
the profile identity, schema/fitter versions, a digest of effective sampling
rules and all consumed geometry dependencies, compiled local-space boxes, and
diagnostic counts. Instances reference profiles; they do not duplicate the mesh
or the complete profile in every chunk. Let Minecraft's normal save lifecycle
write dirty cache data.

At startup, unchanged digests reuse persisted boxes. Changed or incompatible
records are rebuilt before publishing the new snapshot. A corrupt record is
validated and regenerated; a generation failure must be logged and must not
silently replace a detailed model with a giant solid box.

Runtime resource and script reloads may affect visual behavior or future inputs,
but cannot mutate the active collision definitions or boxes. A profile first
instantiated after a reload still uses this session's frozen inputs/result.
Chunk unload/reload and player reconnect do not resample profiles. New or changed
profiles take effect only at the next world-server start.

Clients receive bounded, versioned snapshot data from the server before using
model collision prediction. Each server start has a distinct snapshot identity;
reconnects use the current server snapshot and disconnect clears active client
ownership. Client reloads cannot clear or rebuild this cache, and clients never
upload authoritative fitted boxes. Collision data is separate from mutable
instance position/orientation: moving an instance does not refit its profile.

Each profile supplies a default cubeSize and ordered meshRules overriding it
by mesh and optional node glob. Exclusions take precedence. Surface-intersecting
cells cover the mesh; solid fill adds enclosed interior cells. Default output
keeps every cube individually. Optional mergeBoxes compresses only the exact
occupied union. A round mesh therefore becomes a round stepped volume rather
than one enclosing cuboid. Different-size grids have shared profile work/box
budgets, and the compiled cube lists follow the same SavedData lifetime.

The initial fitting adapter targets static showcase geometry. Skinned meshes
are rejected; animated pose fitting is outside this cache. The geometry fitter has finite limits on source
vertices, occupied voxels, box count, and model-space bounds. It produces a
conservative union of axis-aligned boxes; it is an approximation, not triangle
collision.

The showcase block adapter is opt-in per model. It uses Minecraft `VoxelShape`
collision and keeps its fit in the model's local coordinate system. Cross-block
models need a spatial index or another explicit broad-phase adapter because
vanilla block collision enumerates candidate blocks only around the moving
entity's bounds. Collision, selection/use, and projectile queries must account
for those overhangs. Minecraft's default single entity AABB is not by itself a
multi-box movement implementation.

Acceptance must cover fitting holes/thin surfaces, include/exclude precedence,
node transforms, work limits, cache reuse, changed inputs on restart, immutable
results through all reload paths, late instantiation, chunk reload, reconnect,
single-player world switching, dedicated-server startup, and client/server
agreement. Keep bounded fitting/cache diagnostics in the game logger and provide
an optional collision wireframe. Compilation alone does not verify gameplay.
