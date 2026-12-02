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

Verification: both Stonecutter targets passed their test tasks, including export,
optional attributes, invalid values and defensive-copy checks (2026-12-03).
