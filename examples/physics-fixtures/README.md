# Physics fixtures

Source: `physics-fixtures.blend`. Generated in Blender through its MCP service by
`tools/generate_physics_fixtures.py`; `manifest.json` records metric dimensions and
closed-solid checks. `preview.png` shows all five fixtures.

Showcase blocks: `assimpshowcase:showcase_physics_wood_column`,
`showcase_physics_concrete_column`, `showcase_physics_steel_plate`,
`showcase_physics_can`, and `showcase_physics_window` (same namespace).

Client GLBs and identical server GLBs are shipped separately. Mesh collision
profiles select MESH physics and retain cube fitting for player collision. The
window has separate glass and steel meshes. Physics material keys require an
optional consumer such as PhyWorks; AssimpLoader does not own a rigid-body solver.

The generator creates a separate scene and preserves the original Blender scene.
Run it using the standard MCP client helper, with Blender and its addon running:

```powershell
uvx --offline --from mcp-for-blender python tools/blender_mcp_client.py --code tools/generate_physics_fixtures.py
```
