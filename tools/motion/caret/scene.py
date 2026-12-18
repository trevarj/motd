from math import cos, pi, sin, tau
from pathlib import Path
from random import Random
import sys

import bpy
from mathutils import Vector


out = Path(sys.argv[-1])
bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene


def link(data):
    obj = bpy.data.objects.new(data.name, data)
    scene.collection.objects.link(obj)
    return obj


scene.camera = link(bpy.data.cameras.new('Type measure'))
scene.camera.data.type = 'ORTHO'
scene.camera.location.z = 8
scene.render.engine = 'CYCLES'
scene.cycles.device = 'CPU'
scene.cycles.samples = 8
scene.cycles.seed = 89
scene.cycles.max_bounces = 1
scene.cycles.use_adaptive_sampling = False
scene.cycles.use_denoising = False
scene.render.film_transparent = True
scene.render.image_settings.file_format = 'PNG'
scene.render.image_settings.color_mode = 'RGBA'
scene.render.resolution_percentage = 100
scene.render.fps = 60
scene.view_settings.view_transform = 'Standard'

key = link(bpy.data.lights.new('High silk', 'SUN'))
key.rotation_euler = (.82, -.25, .6)
key.data.energy = 1.1
key.data.angle = .22

metal = bpy.data.materials.new('Hot enamel')
metal.use_nodes = True
nodes = metal.node_tree.nodes
shader = nodes.get('Principled BSDF')
colors = nodes.new('ShaderNodeVertexColor')
colors.layer_name = 'Glaze'
for socket in ('Base Color', 'Emission Color'):
    metal.node_tree.links.new(colors.outputs['Color'], shader.inputs[socket])
shader.inputs['Emission Strength'].default_value = .86
shader.inputs['Metallic'].default_value = .44
shader.inputs['Roughness'].default_value = .24


def rgb(code):
    return Vector(tuple((v / 255) ** 2.2 for v in bytes.fromhex(code)))


def path(name, poses, subdivisions=1):
    rig = bpy.data.objects.new(name, None)
    scene.collection.objects.link(rig)
    for frame, x, y, z in poses:
        rig.location = (x, y, z)
        rig.keyframe_insert('location', frame=frame)
    for i in range(poses[-1][0] * subdivisions + 1):
        scene.frame_set(i // subdivisions, subframe=(i % subdivisions) / subdivisions)
        yield rig.location.copy()


for name, poses in {
    'classic': [(0, 0, 0, .94), (1, .4, .57, .72), (2, .64, .93, .59), (3, .79, 1, .52),
                (5, .955, .54, .45), (8, .994, .15, .29), (12, 1, 0, 0)],
    'motion_blur': [(0, 0, 0, .86), (1, .64, 1, .98), (2, .86, .98, .86), (3, .94, .72, .79),
                    (5, .99, .38, .55), (7, 1, .15, .29), (10, 1, 0, 0)],
}.items():
    samples = bytes(round(255 * v) for pose in path(name, poses, 4) for v in pose)
    (out / f'{name}.bin').write_bytes(samples)


class Enamel:
    def __init__(self):
        self.vertices = []
        self.colors = []
        self.faces = []
        self.origin = Vector((0, 0, 0))

    def vertex(self, point, color):
        point.x = min(.99, max(-.99, point.x))
        point.y = min(.74, max(-.74, point.y))
        self.vertices.append(self.origin + point)
        self.colors.append((*color, 1))

    def fibre(self, profile, segments=10):
        spine = [Vector((x, y, z)) for x, y, z, _, _ in profile]
        for i, (p, (_, _, _, radius, color)) in enumerate(zip(spine, profile)):
            tangent = spine[min(i+1, len(spine)-1)] - spine[max(0, i-1)]
            normal = Vector((-tangent.y, tangent.x, 0)).normalized()
            start = len(self.vertices)
            for k in range(segments):
                angle = tau * k / segments
                self.vertex(p + radius * (cos(angle) * normal + Vector((0, 0, sin(angle)))), color)
                if i:
                    a, b = start + k, start + (k+1) % segments
                    self.faces.append((a-segments, b-segments, b, a))

    def pearl(self, x, y, w, h, color, angle=0, z=.18):
        self.fibre([(x + w*cos(angle)*cos(a), y + w*sin(angle)*cos(a), z, h*sin(a), color)
                    for a in (pi*i/10 for i in range(11))], 8)

    def render(self, name, columns, rows):
        data = bpy.data.meshes.new(name)
        data.from_pydata(self.vertices, [], self.faces)
        data.materials.append(metal)
        data.polygons.foreach_set('use_smooth', [True] * len(data.polygons))
        glaze = data.color_attributes.new(name='Glaze', type='FLOAT_COLOR', domain='POINT')
        glaze.data.foreach_set('color', [v for color in self.colors for v in color])
        obj = link(data)
        scene.camera.data.ortho_scale = max(2 * columns, 1.5 * rows)
        scene.render.resolution_x = 256 * columns
        scene.render.resolution_y = 192 * rows
        scene.render.filepath = str(out / f'{name}.png')
        bpy.ops.render.render(write_still=True)
        bpy.data.objects.remove(obj, do_unlink=True)
        bpy.data.meshes.remove(data)


def shutter():
    mesh = Enamel()
    for i in range(32):
        u = i/31
        x = -.96 + 1.88 * u
        mesh.fibre([(x, y, i*.005, w, Vector((u, u, u)) * (.10 + .9 * u**4))
                    for y, w in [(-.72, 0), (-.68, .052), (.68, .052), (.72, 0)]])
    mesh.render('shutter', 1, 1)


def blaze(mesh, age):
    red, hot, gold, white = map(rgb, ('e4222b', 'ff5912', 'ffba18', 'fff5b2'))
    for j, (width, length, lift, depth) in enumerate(((.153, 1.59, .26, -.12), (.073, 1.12, .53, .02),
                                                    (.095, 1.76, -.04, .07), (.067, .85, .19, .14))):
        profile = []
        for i in range(37):
            u = i / 36
            wave = sin(8*u - age*6 + j*1.7)
            x = .97 - .47*age - u*length*(1 - age*.42) + u*.063*wave
            y = .4*age + u*(lift + .116*wave) - .07*(j == 2)
            radius = width * sin(pi * u)**.65 * (1.45 - u) * (1 - age)**.64 * (1 + .26*wave)
            color = (white if j == 3 else gold).lerp(hot if j == 3 else red, u)
            profile.append((x, y, depth, radius, color))
        mesh.fibre(profile)
    r = Random(832)
    for i in range(11):
        x = r.uniform(-.45, .73) - age*r.uniform(.2, .77)
        y = r.uniform(-.17, .24) + age*r.uniform(.29, 1.1)
        size = r.uniform(.022, .049) * (1 - age*.58)
        mesh.pearl(x, y, size*1.7, size, gold.lerp(white, i % 3 / 3), 2.3)


def lightning(mesh, age):
    cobalt, ice, lilac = map(rgb, ('447bff', 'd4faff', '917aff'))
    epoch = int(age*3.1)
    r = Random(611 + epoch)
    path = [(.969, 0)]
    for j in range(1, 9):
        path.append((.99 - j*.229 + r.uniform(-.09, .09), (-1)**j*r.uniform(.038, .184)))
    path.append((-.976, .04))
    for j in (0, 2, 5):
        points = path
        if j:
            x, y = path[j]
            s = 1 if y > 0 else -1
            points = [path[j], (x-.24, y+.108*s), (x-.17, y+.21*s), (x-.65, y+r.uniform(.33, .47)*s)]
        for k, (radius, color) in enumerate(((.081, cobalt if j == 0 else lilac), (.037, ice))):
            profile = []
            for i, (x, y) in enumerate(points):
                u = i / (len(points)-1)
                w = radius * (1-u)**.64 * (1 if j == 0 else .7) * (1 - age*.47)
                profile.append((x, y*(1 + age*.24), k*.09, w, color))
            mesh.fibre(profile)
            for x, y, z, w, c in profile[1:-1]:
                mesh.pearl(x, y, w, w, c, z=z)


def railgun(mesh, age):
    rose, cyan, flash = map(rgb, ('ef61ff', '5aeaff', 'fff6ff'))
    mesh.fibre([(.97-1.89*u, 0, 0, .024*(1-u)*sin(pi*u)**.3, flash.lerp(rose, u))
                for u in (i/20 for i in range(21))])
    for j, color in enumerate((rose, cyan)):
        profile = []
        for i in range(73):
            u = i/72
            theta = tau*(1.58*u - .87*age) + pi*j
            depth = .5 + .5*cos(theta)
            amp = (.05 + .29*u**.56)*(1 + .37*age)
            x = .98 - 1.88*u - .30*age
            w = (.022 + .048*depth)*(1 - .5*u)*sin(pi*u)**.29
            profile.append((x, amp*sin(theta), amp*cos(theta), w, color*(.5 + .5*depth)))
        mesh.fibre(profile)
        u = .13 + j*.33 + .3*age
        theta = tau*(1.58*u - .87*age) + pi*j
        amp = (.05 + .29*u**.56)*(1+.37*age)
        mesh.pearl(.98-1.88*u-.30*age, amp*sin(theta), .095, .048, color.lerp(flash, .57), z=amp*cos(theta)+.025)


def torpedo(mesh, age):
    deep, sea, foam = map(rgb, ('008cc8', '18ddee', '98fff2'))
    for j in (-1, 0, 1):
        profile = []
        for i in range(43):
            u = i/42
            swell = sin(pi*u)**.74
            x = .98 - u*(1.78 if j else 1.53) - age*(.76 if j else .32)
            y = j*swell*(.146 + age*.245 + .058*sin(tau*u - age*5))
            w = (.038 if j else .129)*swell*(1.5 - u)*(1 - .67*age)
            dye = sea.lerp(deep, u) if j else sea.lerp(foam, .23 + u*.5)
            profile.append((x, y, -.12 if j else 0, w, dye))
        mesh.fibre(profile)
    mesh.fibre([(.93-.55*u-age*.32, .025*(1-u), .15, .039*sin(pi*u), sea.lerp(foam, u))
                for u in (i/16 for i in range(17))])
    r = Random(101)
    for j in range(16):
        u = r.random()
        x = .71 - 1.49*u - age*r.uniform(.29, 1.26)
        y = (-1)**j * r.uniform(.103, .34) * (.44+u+age*.64)
        radius = r.uniform(.012, .038)*(1-age*.5)
        mesh.pearl(x, y, radius*r.uniform(1, 3.2), radius, sea.lerp(foam, r.random()))


def pixiedust(mesh, age):
    pink, gold, moon = map(rgb, ('ff85d0', 'ffbe63', 'fff5cc'))
    r = Random(490)
    for j, (x, y, radius) in enumerate(((.72, -.05, .16), (.32, .27, .186), (-.31, -.19, .134),
                                      (-.57, .15, .112), (.22, -.31, .092), (.01, .03, .097))):
        blink = .5 + .5*cos(age*11 + j*2)
        x -= age*r.uniform(.06, .48)
        y += age*r.uniform(.07, .46)
        size = radius*(.78 + .86*blink)
        hue = pink if j % 2 == 0 else gold
        for k in (0, 1):
            a = pi*k/2 + .24*sin(j+age*7)
            mesh.fibre([(x + size*u*cos(a), y + size*u*sin(a), .17 + k*.004,
                         size*.42*(1-abs(u))**2.5, hue.lerp(moon, 1-abs(u)))
                        for u in (i/12 for i in range(-12, 13))])
    for i in range(19):
        u = r.random()
        x = .88 - u*1.78 - age*r.uniform(-.04, .46)
        y = r.uniform(-.33, .28) + age*r.uniform(-.18, .51)
        size = r.uniform(.026, .052)*(.75 + .25*sin(age*16 + i))
        mesh.pearl(x, y, size, size, pink.lerp(moon, r.random()))


shutter()
for design, count in ((blaze, 20), (lightning, 10), (railgun, 22), (torpedo, 18), (pixiedust, 30)):
    mesh = Enamel()
    for i in range(count):
        mesh.origin = Vector((2*(i%2) - 1, (count/4 - i//2 - .5)*1.5, 0))
        design(mesh, i/count)
    mesh.render(design.__name__, 2, count//2)
