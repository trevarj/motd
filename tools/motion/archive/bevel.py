from pathlib import Path
import sys

import bpy
from mathutils import Vector

bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene


def link(data, location):
    obj = bpy.data.objects.new(data.name, data)
    scene.collection.objects.link(obj)
    obj.location = location
    return obj


def softbox(name, xyz, width, height, power):
    light = link(bpy.data.lights.new(name, 'AREA'), xyz)
    light.rotation_euler = (Vector((xyz[0], 2, 0)) - light.location).to_track_quat('-Z', 'Y').to_euler()
    light.data.shape = 'RECTANGLE'
    light.data.size = width
    light.data.size_y = height
    light.data.energy = power


profile = [(0, -1.9), (.32, -1), (.68, -.42), (1, -.06), (1.4, .11), (1.75, .13),
           (2.2, .06), (2.95, -.26), (3.6, -.38), (4.1, -.33), (4.8, -.12), (5.5, 0), (9, 0)]
vertices, faces = [], []
n = len(profile)
for x in range(-176, 177, 2):
    lift = 1.5 * (abs(x)/172)**10
    for j, (y, z) in enumerate(profile):
        i = len(vertices)
        vertices.append((x, y + lift, z))
        if i >= n and j:
            faces.append((i-n-1, i-1, i, i-n))
mesh = bpy.data.meshes.new('Rolled shelf edge')
mesh.from_pydata(vertices, [], faces)
mesh.update()
for face in mesh.polygons:
    face.use_smooth = True
shelf = link(mesh, (0, 0, 0))
material = bpy.data.materials.new('Satin ceramic')
material.use_nodes = True
inputs = material.node_tree.nodes['Principled BSDF'].inputs
inputs['Base Color'].default_value = (.31, .31, .31, 1)
inputs['Roughness'].default_value = .38
inputs['Metallic'].default_value = .26
mesh.materials.append(material)

scene.world = bpy.data.worlds.new('Diffusion tent')
scene.world.color = (.15, .15, .15)
softbox('Key', (-56, 72, 64), 176, 42, 54500)
softbox('Bounce', (0, 14, 122), 440, 84, 59000)
softbox('Fill', (116, 84, 68), 140, 50, 18000)
scene.camera = link(bpy.data.cameras.new('Card'), (0, 3, 80))
scene.camera.data.type = 'ORTHO'
scene.camera.data.ortho_scale = 344
scene.render.engine = 'CYCLES'
scene.cycles.device = 'CPU'
scene.cycles.seed = 13
scene.cycles.samples = 48
scene.cycles.use_denoising = False
scene.cycles.use_adaptive_sampling = False
scene.cycles.max_bounces = 2
scene.render.resolution_percentage = 100
scene.render.resolution_x = 344 * 6
scene.render.resolution_y = 6 * 6
scene.render.image_settings.file_format = 'PNG'
scene.render.image_settings.color_mode = 'RGB'
scene.view_settings.view_transform = 'Standard'
scene.render.filepath = str(Path(sys.argv[-1]).resolve())
bpy.ops.render.render(write_still=True)
