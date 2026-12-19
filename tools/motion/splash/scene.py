"""Spark Cut (study A). One world unit is one pixel of the 800px ceramic master."""

from math import cos, pi, sin
from pathlib import Path
import sys

import bpy


out, master, intact, frames = sys.argv[-4:]
out = Path(out)
bpy.ops.wm.read_factory_settings(use_empty=True)
bpy.context.preferences.filepaths.save_version = 0
scene = bpy.context.scene


def link(data):
    obj = bpy.data.objects.new(data.name, data)
    scene.collection.objects.link(obj)
    return obj


def key(obj, frame, **props):
    for prop, value in props.items():
        setattr(obj, prop, value)
        obj.keyframe_insert(prop, frame=frame)


def smooth(x):
    x = max(0, min(1, x))
    return x*x*(3-2*x)


cam = link(bpy.data.cameras.new('Android • 4 px/dp'))
scene.camera = cam
cam.location = (0, 0, 1100)
cam.data.type = 'ORTHO'
cam.data.ortho_scale = 880
cam.data.clip_end = 2000
scene.world = bpy.data.worlds.new('OLED black')
scene.world.color = (0, 0, 0)
scene.world.use_nodes = True
scene.world.node_tree.nodes.get('Background').inputs['Strength'].default_value = 0
scene.render.engine = 'CYCLES'
scene.cycles.device = 'CPU'
scene.cycles.seed = 13
scene.cycles.samples = 5
scene.cycles.use_denoising = False
scene.cycles.use_adaptive_sampling = False
scene.cycles.max_bounces = 0
scene.cycles.transparent_max_bounces = 32
scene.render.use_persistent_data = True
scene.render.image_settings.file_format = 'PNG'
scene.render.image_settings.color_mode = 'RGB'
scene.render.resolution_percentage = 100
scene.render.resolution_x = scene.render.resolution_y = 528
scene.render.fps = 60
scene.render.dither_intensity = 0
scene.view_settings.view_transform = 'Standard'
scene.frame_start = 0
scene.frame_end = int(frames)


def material(name):
    global graph
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    graph = m.node_tree
    graph.nodes.clear()
    return m


def node(name, *args):
    n = graph.nodes.new('ShaderNode'+name)
    for arg, slot in zip(args, n.inputs):
        if isinstance(arg, bpy.types.NodeSocket):
            graph.links.new(arg, slot)
        else:
            slot.default_value = arg
    return n


def texture(image):
    n = node('TexImage')
    n.image = image
    n.extension = 'CLIP'
    return n.outputs[0], n.outputs[1]


def surface(shader, alpha):
    transparent = node('BsdfTransparent').outputs[0]
    if alpha is None:
        shader = node('AddShader', transparent, shader).outputs[0]
    else:
        shader = node('MixShader', alpha, transparent, shader).outputs[0]
    node('OutputMaterial', shader)


def plate(mat, z, width):
    h = width/2
    data = bpy.data.meshes.new(mat.name)
    data.from_pydata([(-h,-h,0), (h,-h,0), (h,h,0), (-h,h,0)], [], [(0,1,2,3)])
    data.materials.append(mat)
    uv = data.uv_layers.new()
    for loop, co in zip(uv.data, [(0,0), (1,0), (1,1), (0,1)]):
        loop.uv = co
    p = link(data)
    p.location.z = z
    return p


face = material('A • Ceramic / moving cut')
color, alpha = texture(bpy.data.images.load(master))
fill, full = texture(bpy.data.images.load(intact))
# UV +V is world +Y. Project the moving knife onto the exact aperture axis.
uv = node('TexCoord').outputs['UV']
along = node('VectorMath', uv, (.446, .895, 0))
along.operation = 'DOT_PRODUCT'
height = node('Value').outputs[0]
gate = node('Math', along.outputs['Value'], height)
gate.operation = 'LESS_THAN'
amount = gate.outputs[0]
body = node('MixRGB', amount, fill, color).outputs[0]
coverage = node('MixRGB', amount, full, alpha).outputs[0]
surface(node('Emission', body, 1).outputs[0], coverage)
plate(face, 0, 800)

core = material('Kiln • core')
energy = node('Value').outputs[0]
light, _ = texture(bpy.data.images.load(str(out/'ember.png')))
surface(node('Emission', light, energy).outputs[0], None)
spark = plate(core, 2, 320)
mote_img = bpy.data.images.load(str(out/'mote.png'))
motes = []
for i in range(13):
    mat = material('Kiln • fleck %02d' % i)
    visibility = node('Value').outputs[0]
    color, mask = texture(mote_img)
    opacity = node('Math', mask, visibility)
    opacity.operation = 'MULTIPLY'
    surface(node('Emission', color, 1).outputs[0], opacity.outputs[0])
    motes.append((plate(mat, 3+i*.2, 39), visibility))

for f in range(scene.frame_end+1):
    t = f*740/scene.frame_end
    q = smooth(t/580)
    x, y = -61 + 137*q, -127 + 275*q
    key(height, f, default_value=1 if f == scene.frame_end else (.446*(400+x)+.895*(400+y))/800)
    vigor = 1-smooth((t-510)/230)
    pulse = .9+.09*sin(.065*t)+.06*cos(.036*t)
    key(spark, f, location=(x,y,2), scale=(pulse,pulse,1), rotation_euler=(0,0,.24+.1*sin(.015*t)))
    key(energy, f, default_value=2.1*vigor)
    for i, (ob, power) in enumerate(motes):
        a = -.46365 + .9*sin(2.37*i) + (0 if i%2 == 0 else pi)
        life = (t/(165+7*i)+.382*i)%1
        r = 17 + (72+38*cos(4.3*i))*life*sin(pi*min(1,t/580))
        s = (1-.6*life)*(.68+.21*cos(i*4.9))
        key(ob, f, location=(x+r*cos(a),y+r*sin(a)-6*life,3+i*.2), rotation_euler=(0,0,a), scale=(s,s,1))
        key(power, f, default_value=sin(pi*life)*vigor*smooth(t/95)*(1-smooth((t-445)/135)))

bpy.ops.file.pack_all()
scene.frame_set(20)
bpy.ops.wm.save_as_mainfile(filepath=str(out/'spark-cut.blend'))
for f in range(scene.frame_end+1):
    scene.frame_set(f)
    scene.render.filepath = str(out/f'{f:03}.png')
    bpy.ops.render.render(write_still=True)
