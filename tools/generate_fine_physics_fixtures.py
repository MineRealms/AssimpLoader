"""Metric, closed material volumes for small-prop physics tests in Blender 5.x.

Run with Blender --background --python, or execute this file through Blender MCP.
The live file, its original scene and its selection are preserved.
"""
import bpy
import bmesh
import json
import math
import shutil
import sys
from pathlib import Path
from mathutils import Vector

ROOT = Path(__file__).resolve().parents[1]
AUTHORING = ROOT / "examples/fine-physics-fixtures"
MODELS = ROOT / "src/showcase/resources/assets/assimploader/models/showcase"
DATA = ROOT / "src/showcase/resources/data/assimpshowcase/assimp_collision_models/showcase"
PROFILES = DATA.parent.parent / "assimp_mesh_collisions/showcase"
for directory in (AUTHORING, MODELS, DATA, PROFILES):
    directory.mkdir(parents=True, exist_ok=True)

old_scene = bpy.context.window.scene
old_active = bpy.context.view_layer.objects.active
old_selection = list(bpy.context.selected_objects)
scene = bpy.data.scenes.new("PhyWorks Fine Metric Props")
bpy.context.window.scene = scene
scene.unit_settings.system = "METRIC"
scene.unit_settings.scale_length = 1
scene.render.engine = "CYCLES"
scene.cycles.samples = 24
scene.render.resolution_x = 1600
scene.render.resolution_y = 1000
scene.render.resolution_percentage = 100
scene.world = bpy.data.worlds.new("Fine props studio")
scene.world.use_nodes = True
scene.world.node_tree.nodes["Background"].inputs["Color"].default_value = (.24, .27, .3, 1)
scene.world.node_tree.nodes["Background"].inputs["Strength"].default_value = .45


def material(name, color, roughness=.5, metallic=0, grain=False, label=False):
    value = bpy.data.materials.new(name)
    value.use_nodes = True
    nodes = value.node_tree.nodes
    shader = nodes.get("Principled BSDF")
    shader.inputs["Base Color"].default_value = (*color, 1)
    shader.inputs["Roughness"].default_value = roughness
    shader.inputs["Metallic"].default_value = metallic
    image = bpy.data.images.new(name + "_basecolor", width=128, height=128)
    pixels = []
    for y in range(128):
        for x in range(128):
            noise = ((x * 7349 + y * 4237 + x * y * 67) % 997) / 997
            shade = .9 + noise * .1
            rgb = color
            if grain:
                shade = .75 + .16 * math.sin(x * .6 + math.sin(y * .035)) + noise * .09
            if label and (y % 64 < 6 or 27 <= x % 64 < 35):
                rgb = (.88, .91, .86)
            pixels.extend([min(1, c * shade) for c in rgb] + [1])
    image.pixels = pixels
    image.filepath_raw = str(AUTHORING / (name + "_basecolor.png"))
    image.file_format = "PNG"
    image.save()
    image.pack()
    texture = nodes.new("ShaderNodeTexImage")
    texture.image = image
    value.node_tree.links.new(texture.outputs["Color"], shader.inputs["Base Color"])
    return value


steel = material("Fine_SteelPaint", (.12, .2, .23), .34, .7)
plain_steel = material("Fine_GalvanizedSteel", (.55, .61, .62), .3, .93)
aluminum = material("Fine_AluminumPrint", (.035, .38, .22), .32, .65, label=True)
pine = material("Fine_Pine", (.67, .46, .23), .7, grain=True)
glass = material("Fine_Glass", (.43, .7, .75), .12)
glass.node_tree.nodes["Principled BSDF"].inputs["Transmission Weight"].default_value = .45
glass.node_tree.nodes["Principled BSDF"].inputs["Alpha"].default_value = .4
glass.surface_render_method = "DITHERED"
bottle_glass = material("Fine_BottleGlass", (.1, .35, .22), .14)
bottle_glass.node_tree.nodes["Principled BSDF"].inputs["Transmission Weight"].default_value = .4
bottle_glass.node_tree.nodes["Principled BSDF"].inputs["Alpha"].default_value = .65
bottle_glass.surface_render_method = "DITHERED"
lens = material("Fine_LampGlass", (.9, .82, .6), .18)
lens.node_tree.nodes["Principled BSDF"].inputs["Emission Color"].default_value = (.9, .75, .4, 1)
lens.node_tree.nodes["Principled BSDF"].inputs["Emission Strength"].default_value = .15


def activate(obj):
    bpy.ops.object.select_all(action="DESELECT")
    obj.select_set(True)
    bpy.context.view_layer.objects.active = obj


def finish(obj, name, mat, surface):
    activate(obj)
    obj.name = name
    obj.data.name = name
    obj.data.materials.clear()
    obj.data.materials.append(mat)
    bpy.ops.object.transform_apply(location=True, rotation=True, scale=True)
    bm = bmesh.new()
    bm.from_mesh(obj.data)
    # Preserve the inward winding of closed cavities; orienting each disconnected
    # shell outward would count air as material in sealed cans and lamp housings.
    bm.normal_update()
    boundary = sum(not edge.is_manifold for edge in bm.edges)
    volume = bm.calc_volume(signed=True)
    bm.to_mesh(obj.data)
    bm.free()
    if boundary or volume <= 1e-9:
        raise RuntimeError(f"Invalid fine solid {name}: boundary={boundary}, volume={volume}")
    obj["physics_volume_m3"] = volume
    obj["physics_surface"] = surface
    bpy.ops.object.mode_set(mode="EDIT")
    bpy.ops.mesh.select_all(action="SELECT")
    bpy.ops.uv.smart_project(island_margin=.02)
    bpy.ops.object.mode_set(mode="OBJECT")
    return obj


def mesh_object(name, vertices, faces):
    mesh = bpy.data.meshes.new(name)
    mesh.from_pydata(vertices, [], faces)
    mesh.update()
    obj = bpy.data.objects.new(name, mesh)
    scene.collection.objects.link(obj)
    return obj


def box_raw(name, size, center):
    bpy.ops.mesh.primitive_cube_add(size=1, location=center)
    obj = bpy.context.object
    obj.name = name
    obj.scale = size
    activate(obj)
    bpy.ops.object.transform_apply(location=True, rotation=True, scale=True)
    return obj


def box(name, size, center, mat, surface):
    return finish(box_raw(name, size, center), name, mat, surface)


def boolean(target, other, operation):
    activate(target)
    modifier = target.modifiers.new("Closed material volume", "BOOLEAN")
    modifier.operation = operation
    modifier.solver = "EXACT"
    modifier.object = other
    bpy.ops.object.modifier_apply(modifier=modifier.name)
    bpy.data.objects.remove(other, do_unlink=True)
    return target


def tube(name, path, outer_radii, wall, segments=32):
    vertices = []
    frames = []
    for i, point in enumerate(path):
        tangent = Vector(path[min(i + 1, len(path) - 1)]) - Vector(path[max(0, i - 1)])
        tangent.normalize()
        right = tangent.cross(Vector((0, 1, 0))).normalized()
        forward = tangent.cross(right).normalized()
        frames.append((right, forward))
    for inner in (False, True):
        for point, radius, (right, forward) in zip(path, outer_radii, frames):
            r = radius - wall if inner else radius
            for j in range(segments):
                value = Vector(point) + r * (math.cos(j * math.tau / segments) * right + math.sin(j * math.tau / segments) * forward)
                vertices.append(tuple(value))
    faces = []
    ring_count = len(path)
    inner_start = ring_count * segments
    for inner in (False, True):
        start = inner_start if inner else 0
        for i in range(ring_count - 1):
            for j in range(segments):
                k = (j + 1) % segments
                face = (start + i * segments + j, start + i * segments + k, start + (i + 1) * segments + k, start + (i + 1) * segments + j)
                faces.append(tuple(reversed(face)) if inner else face)
    for i in (0, ring_count - 1):
        for j in range(segments):
            k = (j + 1) % segments
            face = (i * segments + j, inner_start + i * segments + j, inner_start + i * segments + k, i * segments + k)
            faces.append(tuple(reversed(face)) if i else face)
    return mesh_object(name, vertices, faces)


def lathe_shell(name, outer, inner, closed_top=False, segments=48):
    vertices = []
    for radius, height in outer + inner:
        vertices.extend((radius * math.cos(i * math.tau / segments), radius * math.sin(i * math.tau / segments), height) for i in range(segments))
    faces = []
    count_outer = len(outer)
    count_inner = len(inner)
    for start, count, invert in ((0, count_outer, False), (count_outer, count_inner, True)):
        for ring in range(count - 1):
            for i in range(segments):
                j = (i + 1) % segments
                face = ((start + ring) * segments + i, (start + ring) * segments + j, (start + ring + 1) * segments + j, (start + ring + 1) * segments + i)
                faces.append(tuple(reversed(face)) if invert else face)
    # Bottoms and a sealed roof represent metal/glass material, never the air volume.
    faces.append(tuple(reversed(range(segments))))
    faces.append(tuple(count_outer * segments + i for i in range(segments)))
    if closed_top:
        faces.append(tuple((count_outer - 1) * segments + i for i in range(segments)))
        faces.append(tuple(reversed([(count_outer + count_inner - 1) * segments + i for i in range(segments)])))
    else:
        a, b = (count_outer - 1) * segments, (count_outer + count_inner - 1) * segments
        for i in range(segments):
            j = (i + 1) % segments
            faces.append((a + i, a + j, b + j, b + i))
    return mesh_object(name, vertices, faces)


def frame_camera(camera, objects):
    bpy.context.view_layer.update()
    points = [obj.matrix_world @ Vector(corner) for obj in objects for corner in obj.bound_box]
    center = Vector(tuple((min(p[a] for p in points) + max(p[a] for p in points)) * .5 for a in range(3)))
    direction = Vector((4, -6, 2.4)).normalized()
    camera.location = center + direction * 8
    camera.rotation_euler = (-direction).to_track_quat("-Z", "Y").to_euler()
    rotation = camera.rotation_euler.to_quaternion()
    projected = [rotation.inverted() @ (point - center) for point in points]
    min_x, max_x = min(p.x for p in projected), max(p.x for p in projected)
    min_y, max_y = min(p.y for p in projected), max(p.y for p in projected)
    camera.location += rotation @ Vector(((min_x + max_x) * .5, (min_y + max_y) * .5, 0))
    aspect = scene.render.resolution_x / scene.render.resolution_y
    camera.data.ortho_scale = max((max_x - min_x) * 1.12, (max_y - min_y) * aspect * 1.12)


fixtures = []
try:
    path = [(0, 0, 0), (0, 0, 2.65), (.025, 0, 2.77), (.1, 0, 2.86), (.2, 0, 2.91), (.33, 0, 2.93)]
    structure = tube("Steel_LampStructure", path, [.03, .03, .027, .023, .019, .018], .002)
    boolean(structure, box_raw("Lamp footing", (.12, .12, .006), (0, 0, .003)), "UNION")
    housing = box_raw("Lamp shell", (.3, .135, .075), (.42, 0, 2.93))
    boolean(housing, box_raw("Lamp cavity", (.296, .131, .071), (.42, 0, 2.93)), "DIFFERENCE")
    boolean(structure, housing, "UNION")
    finish(structure, "Steel_LampStructure", steel, "phyworks:steel")
    structure["physics_anchor"] = "base"
    cover = box("Glass_LampLens", (.26, .105, .003), (.42, 0, 2.8895), lens, "phyworks:glass")
    fixtures.append(("physics_fine_street_lamp", [structure, cover], "3 m class hollow steel street lamp; 60 mm post, 2 mm wall"))

    outer = [(.0308, 0), (.0322, .002), (.033, .006), (.033, .112), (.031, .119), (.0305, .122)]
    inner = [(radius - .00011, height) for radius, height in outer]
    inner[0] = (.03069, .0004)
    inner[-1] = (.03039, .1216)
    can = lathe_shell("Aluminum_DrinkCan", outer, inner, closed_top=True)
    finish(can, "Aluminum_DrinkCan", aluminum, "phyworks:aluminum")
    can["physics_wall_m"] = .00011
    fixtures.append(("physics_fine_drink_can", [can], "66 mm diameter, 122 mm height, 0.11 mm body wall; closed empty can"))

    slat = box("Wood_PineSlat", (.04, .02, 1), (0, 0, .5), pine, "phyworks:wood")
    slat["physics_grain_axis"] = "Y"
    fixtures.append(("physics_fine_pine_slat", [slat], "40 x 20 mm cross section, 1 m length; solid timber"))

    pane = box("Glass_ThinPane", (.28, .003, .35), (0, 0, .175), glass, "phyworks:glass")
    pane["physics_wall_m"] = .003
    fixtures.append(("physics_fine_glass_pane", [pane], "280 x 350 mm unsupported glass sheet, 3 mm thickness"))

    plate = box("Steel_ThinPlate", (.25, .001, .25), (0, 0, .125), plain_steel, "phyworks:steel")
    plate["physics_wall_m"] = .001
    fixtures.append(("physics_fine_steel_plate", [plate], "250 x 250 mm mild steel coupon, 1 mm thickness"))

    outer = [(.024, 0), (.0275, .006), (.0275, .127), (.026, .139), (.014, .16), (.011, .183), (.0125, .19)]
    inner = [(.022, .003), (.0255, .006), (.0255, .127), (.024, .138), (.012, .159), (.009, .183), (.0105, .19)]
    bottle = lathe_shell("Glass_SmallBottle", outer, inner)
    finish(bottle, "Glass_SmallBottle", bottle_glass, "phyworks:glass")
    bottle["physics_wall_m"] = .002
    fixtures.append(("physics_fine_glass_bottle", [bottle], "55 mm diameter, 190 mm height, 2 mm glass wall with open neck"))

    manifest = []
    density = {"phyworks:steel": 7850, "phyworks:aluminum": 2700, "phyworks:wood": 700, "phyworks:glass": 2500}
    positions = [(-1.15, .35, 0), (-.45, -.8, 0), (-.15, .25, 0), (.2, -.15, 0), (.6, -.1, 0), (.8, -.7, 0)]
    for (name, objects, description), location in zip(fixtures, positions):
        bpy.ops.object.select_all(action="DESELECT")
        for obj in objects:
            obj.select_set(True)
        bpy.context.view_layer.objects.active = objects[0]
        target = MODELS / (name + ".glb")
        bpy.ops.export_scene.gltf(filepath=str(target), export_format="GLB", use_selection=True,
                                  use_active_scene=True, export_yup=True, export_materials="EXPORT",
                                  export_animations=False, export_extras=True)
        shutil.copyfile(target, DATA / target.name)
        (MODELS / (name + ".json")).write_text(json.dumps({"loader": "assimploader:assimp", "model": f"assimploader:models/showcase/{name}.glb", "mode": "static"}, indent=2) + "\n", encoding="utf-8")
        profile = {"version": 1, "model": f"assimpshowcase:assimp_collision_models/showcase/{name}.glb",
                   "physicsMode": "MESH", "cubeSize": .015625, "maxBoxes": 4096,
                   "mergeBoxes": True, "fill": "solid", "materialRules": []}
        if name == "physics_fine_street_lamp":
            profile["cubeSize"] = .03125
        for obj in objects:
            profile["materialRules"].append({"mesh": obj.data.name, "surface": obj["physics_surface"]})
        (PROFILES / (name + ".json")).write_text(json.dumps(profile, indent=2) + "\n", encoding="utf-8")
        (MODELS.parents[1] / "blockstates" / ("showcase_" + name + ".json")).write_text(json.dumps({"variants": {"": {"model": "assimploader:showcase/" + name}}}, indent=2) + "\n", encoding="utf-8")
        (MODELS.parent / "item" / ("showcase_" + name + ".json")).write_text(json.dumps({"parent": "assimploader:showcase/" + name}, indent=2) + "\n", encoding="utf-8")
        entry = {"name": name, "description": description, "units": "meter", "meshes": []}
        for obj in objects:
            bounds = [tuple(obj.matrix_world @ Vector(corner)) for corner in obj.bound_box]
            entry["meshes"].append({"name": obj.data.name, "surface": obj["physics_surface"],
                                    "volumeM3": obj["physics_volume_m3"],
                                    "referenceDensityKgM3": density[obj["physics_surface"]],
                                    "referenceMassKg": density[obj["physics_surface"]] * obj["physics_volume_m3"],
                                    "boundsBlenderZUp": [[min(v[a] for v in bounds) for a in range(3)], [max(v[a] for v in bounds) for a in range(3)]],
                                    "vertices": len(obj.data.vertices)})
            obj.location = location
        manifest.append(entry)

    # Only the authoring .blend includes a studio. Exported assets contain material solids alone.
    floor = box_raw("FineStudioFloor", (4, 3, .02), (0, 0, -.02))
    floor.data.materials.append(material("Fine_Studio", (.27, .3, .31), .75))
    bpy.ops.object.camera_add(location=(4, -6, 3.8))
    camera = bpy.context.object
    camera.data.type = "ORTHO"
    frame_camera(camera, [obj for _, objects, _ in fixtures for obj in objects])
    scene.camera = camera
    for location, energy, size in [((1, -3, 5), 800, 4), ((-3, 1, 3), 700, 3), ((3, 2, 3), 500, 2)]:
        bpy.ops.object.light_add(type="AREA", location=location)
        light = bpy.context.object
        light.data.energy = energy
        light.data.shape = "DISK"
        light.data.size = size
        light.rotation_euler = (Vector((0, 0, 1)) - light.location).to_track_quat("-Z", "Y").to_euler()
    (AUTHORING / "manifest.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    bpy.data.libraries.write(str(AUTHORING / "fine-physics-fixtures.blend"), {scene}, path_remap="RELATIVE_ALL", fake_user=True, compress=True)
    if "--render-fine-fixtures" in sys.argv:
        scene.render.filepath = str(AUTHORING / "overview.png")
        bpy.ops.render.render(write_still=True, scene=scene.name)
        for obj in fixtures[0][1]:
            obj.hide_render = True
        frame_camera(camera, [obj for _, objects, _ in fixtures[1:] for obj in objects])
        scene.render.filepath = str(AUTHORING / "small-props.png")
        bpy.ops.render.render(write_still=True, scene=scene.name)
    print(json.dumps({"fineFixtures": manifest, "authoring": str(AUTHORING / "fine-physics-fixtures.blend")}, indent=2))
finally:
    bpy.context.window.scene = old_scene
    bpy.ops.object.select_all(action="DESELECT")
    for obj in old_selection:
        if obj.name in old_scene.objects:
            obj.select_set(True)
    if old_active and old_active.name in old_scene.objects:
        bpy.context.view_layer.objects.active = old_active
