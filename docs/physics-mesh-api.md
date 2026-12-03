# Frozen Mesh Attributes for Physics Extensions

`MeshCollisionFitter.physicsMeshes(scene, definition)` exports selected static
submeshes in model-local coordinates after baking their parent node transforms.
Each `MeshCollisionPhysicsMesh` carries mesh/node/material names, the configured
physical surface key, indexed positions, optional normals, UV0 and vertex colors.
Normals use the inverse-transpose node transform. Reflections reverse triangle
winding. Attribute getters return copies; missing attributes return empty arrays.

The geometry-only constructor remains available. The full constructor validates
attribute lengths and finite values. `byteSize()` includes all arrays and is used
by the existing frozen-world memory budget. Attribute arrays are frozen alongside
the source mesh; client resource reload does not replace server physics data.

AssimpLoader owns this immutable source access. Consumers such as PhyWorks own
damage topology, attribute transfer onto new interior faces, physics simulation,
network replication and damage persistence. This API does not automatically make
a model destructible or change its player collision after a projectile impact.

## Client Instance Replacements

`ModelInstanceIdentity` exposes the persistent UUID of a placed model.
Showcase saves this UUID as `ModelInstanceId` in its ordinary block-entity NBT
and includes it in the block-entity update tag. Register through the four-argument
`MeshCollisionInstanceRegistry.register(level, position, profile, persistentId)`
to associate an ephemeral registration token with that persistent identity.
Chunk unloading preserves the UUID; a newly placed block creates another UUID.
Physics extensions should key saved damage and client snapshots by this identity,
position and source fingerprint, rather than by a transient native body handle.

`AssimpMesh.fromOutwardTriangles` creates static generated meshes from model-local
outward triangles and converts their winding to the existing rendering convention.
`ModelInstanceRenderHooks.register` lets a client extension return cached replacement
`SceneTransforms.Instance` lists for a world position. Return null for no override.
Showcase demonstrates using the hook with shader-pack VBOs, ordinary cached VBOs,
and vanilla submission as fallback. The hook does not run a physics simulation.

Retire generated buffers on replacement/unload through `CachedMeshRenderer.invalidateMesh`
and `OculusEntityBufferCache.invalidateStaticMesh`. Invoke these on the render thread.
Extensions own their snapshot memory, world lifecycle and server synchronization.

Verification: both Stonecutter targets passed their test tasks, including export,
optional attributes, invalid values and defensive-copy checks (2026-12-03).
