"""Run in Blender 5.x through MCP; exports metrically sized, watertight test assets."""
import bpy
import bmesh
import json
import math
import shutil
from pathlib import Path
from mathutils import Vector

ROOT = Path("H:/MinecraftMods/AssimpLoader")
AUTHORING = ROOT / "examples/physics-fixtures"
MODELS = ROOT / "src/showcase/resources/assets/assimploader/models/showcase"
DATA = ROOT / "src/showcase/resources/data/assimpshowcase/assimp_collision_models/showcase"
PROFILES = DATA.parent.parent / "assimp_mesh_collisions/showcase"
for path in (AUTHORING, MODELS, DATA, PROFILES):
    path.mkdir(parents=True, exist_ok=True)

previous=bpy.data.scenes.get("PhyWorks Test Assets")
if previous:
    for obj in list(previous.objects):
        bpy.data.objects.remove(obj,do_unlink=True)
    bpy.data.scenes.remove(previous)
scene = bpy.data.scenes.new("PhyWorks Test Assets")
bpy.context.window.scene = scene
scene.unit_settings.system = "METRIC"
scene.unit_settings.scale_length = 1
scene.render.engine = "CYCLES"
scene.cycles.samples = 24
scene.render.resolution_x = 1440
scene.render.resolution_y = 900
scene.render.resolution_percentage = 100
scene.world = bpy.data.worlds.new("Fixture studio")
scene.world.use_nodes = True
scene.world.node_tree.nodes["Background"].inputs[0].default_value = (.18, .2, .22, 1)
scene.world.node_tree.nodes["Background"].inputs[1].default_value = .5


def material(name, color, roughness=.6, metallic=0, texture=None):
    value = bpy.data.materials.new(name)
    value.use_nodes = True
    shader = value.node_tree.nodes.get("Principled BSDF")
    shader.inputs["Base Color"].default_value = (*color, 1)
    shader.inputs["Roughness"].default_value = roughness
    shader.inputs["Metallic"].default_value = metallic
    if texture:
        image = bpy.data.images.new(name + "_basecolor", width=128, height=128)
        pixels = []
        for y in range(128):
            for x in range(128):
                noise = ((x * 7349 + y * 4237 + x * y * 67) % 997) / 997
                if texture == "wood":
                    shade = .73 + .19 * math.sin(x * .33 + math.sin(y * .046) * 2) + noise * .08
                else:
                    shade = .65 + noise * .45
                pixels.extend([min(1, channel * shade) for channel in color] + [1])
        image.pixels = pixels
        image.filepath_raw = str(AUTHORING / (name + ".png"))
        image.file_format = "PNG"
        image.save()
        image.pack()
        node = value.node_tree.nodes.new("ShaderNodeTexImage")
        node.image = image
        value.node_tree.links.new(node.outputs["Color"], shader.inputs["Base Color"])
    return value


wood = material("Wood_Oak", (.52, .27, .10), texture="wood")
concrete = material("Concrete", (.49, .52, .54), texture="concrete")
steel = material("Steel", (.28, .34, .38), .24, .95)
aluminum = material("Aluminum", (.72, .77, .80), .25, .85)
paint = material("Can_Paint", (.04, .38, .31), .35, .2)
glass = material("Glass", (.38, .72, .82), .12)
glass.node_tree.nodes["Principled BSDF"].inputs["Transmission Weight"].default_value = .72


def finish(obj, name, mat):
    obj.name = name
    stale=bpy.data.meshes.get(name)
    if stale and stale!=obj.data and stale.users==0:
        bpy.data.meshes.remove(stale)
    obj.data.name = name
    obj.data.materials.append(mat)
    bpy.ops.object.transform_apply(location=True, rotation=True, scale=True)
    bm = bmesh.new()
    bm.from_mesh(obj.data)
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces[:])
    boundary = sum(not edge.is_manifold for edge in bm.edges)
    volume = bm.calc_volume(signed=True)
    bm.to_mesh(obj.data)
    bm.free()
    if boundary or volume <= 0:
        raise RuntimeError(f"Invalid fixture {name}: non-manifold={boundary}, volume={volume}")
    obj["physics_volume_m3"] = volume
    obj["physics_surface"] = mat.name
    return obj


def box(name, size, center, mat):
    bpy.ops.mesh.primitive_cube_add(size=1, location=center)
    obj = bpy.context.object
    obj.scale = size
    return finish(obj, name, mat)


def cylinder(name, radius, height, mat):
    bpy.ops.mesh.primitive_cylinder_add(vertices=48, radius=radius, depth=height,
                                      end_fill_type="NGON", location=(0, 0, height / 2))
    return finish(bpy.context.object, name, mat)


def hollow_can():
    n, radius, inner, height = 48, .12, .117, .35
    vertices = []
    for r, z in ((radius, 0), (radius, height), (inner, height), (inner, .003)):
        vertices.extend((r * math.cos(i * math.tau / n), r * math.sin(i * math.tau / n), z) for i in range(n))
    faces = []
    for a, b in ((0, n), (n, 2 * n), (2 * n, 3 * n)):
        for i in range(n):
            j = (i + 1) % n
            faces.append((a + i, a + j, b + j, b + i))
    faces.append(tuple(reversed(range(n))))
    faces.append(tuple(3 * n + i for i in range(n)))
    mesh = bpy.data.meshes.new("Can_Shell")
    mesh.from_pydata(vertices, [], faces)
    obj = bpy.data.objects.new("Can_Shell", mesh)
    scene.collection.objects.link(obj)
    bpy.context.view_layer.objects.active = obj
    obj.select_set(True)
    finish(obj, "Aluminum_Can", paint)
    bpy.ops.object.mode_set(mode="EDIT")
    bpy.ops.mesh.select_all(action="SELECT")
    bpy.ops.uv.smart_project(island_margin=.02)
    bpy.ops.object.mode_set(mode="OBJECT")
    return obj


fixtures = [
    ("physics_wood_column", [cylinder("Wood_Column", .32, 2.4, wood)], "phyworks:wood"),
    ("physics_concrete_column", [box("Concrete_Column", (.46, .46, 2.1), (0, 0, 1.05), concrete)], "phyworks:concrete"),
    ("physics_steel_plate", [box("Steel_Plate", (1.3, .02, 1.6), (0, 0, .8), steel)], "phyworks:steel"),
    ("physics_can", [hollow_can()], "phyworks:aluminum"),
    ("physics_window", [
        box("Glass_Pane", (1.1, .012, 1.4), (0, 0, .8), glass),
        box("Steel_Frame_Left", (.06, .07, 1.55), (-.59, 0, .8), steel),
        box("Steel_Frame_Right", (.06, .07, 1.55), (.59, 0, .8), steel),
        box("Steel_Frame_Top", (1.24, .07, .06), (0, 0, 1.605), steel),
        box("Steel_Frame_Base", (1.24, .07, .06), (0, 0, .0), steel),
    ], "phyworks:glass"),
]
manifest = []
for index, (name, objects, surface) in enumerate(fixtures):
    bpy.ops.object.select_all(action="DESELECT")
    for obj in objects:
        obj.select_set(True)
    bpy.context.view_layer.objects.active = objects[0]
    target = MODELS / (name + ".glb")
    bpy.ops.export_scene.gltf(filepath=str(target), export_format="GLB", use_selection=True,
                              use_active_scene=True,export_yup=True, export_materials="EXPORT", export_animations=False,
                              export_extras=True)
    shutil.copyfile(target, DATA / target.name)
    definition = {"loader": "assimploader:assimp", "model": f"assimploader:models/showcase/{name}.glb", "mode": "static"}
    (MODELS / (name + ".json")).write_text(json.dumps(definition, indent=2) + "\n", encoding="utf-8")
    profile = {"version": 1, "model": f"assimpshowcase:assimp_collision_models/showcase/{name}.glb",
               "physicsMode": "MESH", "cubeSize": .0625, "maxBoxes": 4096, "mergeBoxes": True,
               "fill": "solid", "materialRules": [{"mesh": "*", "surface": surface}]}
    if name == "physics_window":
        profile["materialRules"] = [{"mesh": "Glass*", "surface": "phyworks:glass"},
                                     {"mesh": "Steel*", "surface": "phyworks:steel"}]
    (PROFILES / (name + ".json")).write_text(json.dumps(profile, indent=2) + "\n", encoding="utf-8")
    blockstates = MODELS.parents[1] / "blockstates"
    (blockstates / ("showcase_" + name + ".json")).write_text(json.dumps({"variants": {"": {"model": "assimploader:showcase/" + name}}}, indent=2) + "\n", encoding="utf-8")
    (MODELS.parent / "item" / ("showcase_" + name + ".json")).write_text(json.dumps({"parent": "assimploader:showcase/" + name}, indent=2) + "\n", encoding="utf-8")
    manifest.append({"name": name, "meshes": [{"name": obj.name, "volumeM3": obj["physics_volume_m3"], "vertices": len(obj.data.vertices)} for obj in objects]})
    for obj in objects:
        obj.location.x = (index - 2) * 1.85

floor = box("Studio_floor", (11, 5, .08), (0, 0, -.1), material("Studio", (.16, .19, .2)))
bpy.ops.object.camera_add(location=(8, -13, 7))
camera = bpy.context.object
camera.rotation_euler = (Vector((0, 0, 1.0)) - camera.location).to_track_quat("-Z", "Y").to_euler()
camera.data.type = "ORTHO"
camera.data.ortho_scale = 11.8
scene.camera = camera
for location, power, size in (((0, -4, 7), 1800, 6), ((-5, 2, 5), 1500, 5), ((5, 3, 4), 1200, 4)):
    bpy.ops.object.light_add(type="AREA", location=location)
    light = bpy.context.object
    light.data.energy = power
    light.data.shape = "DISK"
    light.data.size = size
    light.rotation_euler = (Vector((0, 0, 1)) - light.location).to_track_quat("-Z", "Y").to_euler()
for area in bpy.context.screen.areas:
    if area.type == "VIEW_3D":
        area.spaces.active.region_3d.view_perspective = "CAMERA"
        area.spaces.active.shading.type = "MATERIAL"
(AUTHORING / "manifest.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
bpy.ops.wm.save_as_mainfile(filepath=str(AUTHORING / "physics-fixtures.blend"))
print(json.dumps({"fixtures": manifest, "blend": str(AUTHORING / "physics-fixtures.blend")}, indent=2))
