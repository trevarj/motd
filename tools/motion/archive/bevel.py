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


profile = [(-.1, -1.15), (.11, -.62), (.32, -.28), (.55, -.024), (.74, .109), (.95, .165),
           (1.15, .18), (1.45, .13), (1.9, .063), (2.24, .025), (2.66, .004), (3, 0), (4.6, 0), (9, 0)]
vertices, faces = [], []
n = len(profile)
for x in range(-176, 177, 2):
    lift = .72 * (abs(x)/172)**8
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
inputs['Roughness'].default_value = .46
inputs['Coat Weight'].default_value = .3
inputs['Coat Roughness'].default_value = .25
mesh.materials.append(material)

scene.world = bpy.data.worlds.new('Diffusion tent')
scene.world.color = (.15, .15, .15)
softbox('Strip', (-48, 32, 82), 122, 18, 30000)
softbox('Silk', (0, 98, 110), 406, 70, 107000)
softbox('Return', (100, -58, 60), 230, 52, 11800)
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
