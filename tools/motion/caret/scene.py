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
scene.cycles.samples = 12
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
key.data.energy = 1.55
key.data.angle = .30
bounce = link(bpy.data.lights.new('Waterline', 'SUN'))
bounce.rotation_euler = (-1.1, .2, -.4)
bounce.data.energy = .62
bounce.data.angle = .46

metal = bpy.data.materials.new('Hot enamel')
metal.use_nodes = True
nodes = metal.node_tree.nodes
shader = nodes.get('Principled BSDF')
colors = nodes.new('ShaderNodeVertexColor')
colors.layer_name = 'Glaze'
for socket in ('Base Color', 'Emission Color'):
    metal.node_tree.links.new(colors.outputs['Color'], shader.inputs[socket])
shader.inputs['Emission Strength'].default_value = .66
shader.inputs['Metallic'].default_value = .38
shader.inputs['Roughness'].default_value = .33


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
    'classic': [(0, 0, 0, .24), (1, .48, .44, .29), (2, .74, .55, .31), (3, .88, .43, .28),
                (5, .971, .19, .21), (8, .996, .05, .11), (12, 1, 0, 0)],
    'motion_blur': [(0, 0, 0, .43), (1, .72, .92, .83), (2, .905, .85, .72), (3, .958, .6, .58),
                    (5, .994, .27, .38), (7, 1, .09, .18), (10, 1, 0, 0)],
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

    def ribbon(self, profile):
        hem = ((-1, -.18, .38), (-.68, -.06, .58), (.12, .23, .95),
               (.62, .28, 1.16), (.84, .19, 1.68), (1, 0, .78))
        spine = [Vector(row[:3]) for row in profile]
        for i, (p, (_, _, _, width, roll, dye)) in enumerate(zip(spine, profile)):
            tangent = spine[min(i+1, len(spine)-1)] - spine[max(0, i-1)]
            n = Vector((-tangent.y, tangent.x, 0)).normalized()
            c, s = cos(roll), sin(roll)
            for k, (v, z, value) in enumerate(hem):
                a = len(self.vertices)
                self.vertex(p + width*((c*v-s*z)*n + Vector((0, 0, s*v+c*z))), dye*value)
                if i and k:
                    b = a-len(hem)
                    self.faces.append((b-1, a-1, a, b))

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
    for i in range(49):
        u = i/48
        x = -.965 + 1.915*u
        h = .19 + .51*u**.56
        ink = Vector((1, 1, 1)) * (.024 + .48*u**2 + .76*u**9)
        mesh.fibre([(x + .035*(1-u)*v*v, h*v, i*.003, .032*min(1, (1-abs(v))*12),
                     ink*(.24 + .38*u**6 + .67*v**4)) for v in (k/12 for k in range(-12, 13))])
    mesh.render('shutter', 1, 1)


def blaze(mesh, age):
    red, hot, gold, white = map(rgb, ('ed2030', 'ff5912', 'ffb415', 'fff3a1'))
    lift = .19*age + .26*age*age
    for j, (width, length, height, depth) in enumerate((
        (.096, 1.73, .33, -.11), (.068, 1.18, .44, .01),
        (.057, 1.54, -.33, .04), (.042, .94, .24, .12),
    )):
        profile = []
        for i in range(41):
            u = i/40
            wave = sin(8*u - age*9 + j*1.6)
            x = .95 - .64*age - u*length*(1 - age*.42) + u*.054*wave
            y = lift + height*(1-(1-u)**5) + u*(.09*wave + .08*age)
            width_at = width * sin(pi*u)**.6 * (1.45-u) * (1-age)**.58 * (1+.29*wave)
            color = (white if j == 3 else gold).lerp(hot if j == 3 else red, u**.65)
            profile.append((x, y, depth, width_at, wave*.92, color))
        mesh.ribbon(profile)
    r = Random(832)
    for i in range(8):
        x = r.uniform(-.63, .49) - age*r.uniform(.22, .81)
        y = r.choice((-.31, .3)) + r.uniform(-.085, .085) + age*r.uniform(.14, .77)
        size = r.uniform(.016, .038) * (1-age*.66)
        mesh.pearl(x, y, size*(2.5-age), size, gold.lerp(white, i % 3 / 3), 2.8-age)


def lightning(mesh, age):
    cobalt, ice, lilac = map(rgb, ('396cff', 'd4faff', '8965ff'))
    strike = sin(pi*min(1, age*1.85))
    path = [(.95, -.04), (.74, -.33), (.51, -.18), (.38, -.395), (.03, -.20),
            (.12, -.407), (-.44, -.25), (-.38, -.39), (-.94, -.235)]
    path = [(x-.15*age, y + sin(j*3.4)*strike*.074) for j, (x, y) in enumerate(path)]
    x, y = path[2]
    fork = [(x, y), (x-.19, .36), (x-.39, .21), (x-.34, .38), (x-1.09, .27+.10*strike)]
    for points, size, dye in ((path, 1, cobalt), (fork, .86, lilac)):
        for depth, radius, color in ((0, .072, dye), (.08, .036, ice)):
            profile = []
            for i, (x, y) in enumerate(points):
                u = i / (len(points)-1)
                w = radius * size * (1-u)**.56 * (1-age*.52)
                profile.append((x, y, depth, w, color))
            mesh.fibre(profile)
            for x, y, z, w, c in profile[1:-1]:
                mesh.pearl(x, y, w, w, c, z=z)


def railgun(mesh, age):
    rose, cyan, flash = map(rgb, ('fb52df', '51daff', 'ffe7fa'))
    mesh.fibre([(.94-1.82*u, 0, 0, .018*(1-u)*sin(pi*u)**.3, flash.lerp(rose, u))
                for u in (i/20 for i in range(21))])
    for j, color in enumerate((rose, cyan)):
        profile = []
        for i in range(65):
            u = i/64
            theta = tau*(1.12*u - .75*age) + pi*j
            depth = cos(theta)
            amp = .408*(1-(1-u)**10)*(1-.17*u+.12*age)
            x = .95 - 1.87*u - .29*age
            w = (.071 + .016*depth)*(1 - .38*u)*sin(pi*u)**.29
            glint = max(0, 1 - abs(u-.16-.29*j-.53*age)/.075)
            dye = color.lerp(flash, glint*.74)*(1.02+.31*depth)
            profile.append((x, amp*sin(theta), amp*depth, w, .84*depth, dye))
        mesh.ribbon(profile)


def torpedo(mesh, age):
    deep, sea, foam = map(rgb, ('0872c9', '00cdda', 'a6fff0'))
    for side in (-1, 1):
        for echo in (False, True):
            profile = []
            for i in range(41):
                u = i/40
                wave = sin(7*u - 5.2*age + .43*side - .86*echo)
                x = .95 - (.42 if echo else .65)*age - u*(1.28 if echo else 1.83)
                spread = (1-(1-u)**7) * (1-.79*u**3)
                y = side*(.035 + spread*((.17 if echo else .337) + .09*age + .058*wave))
                w = (.032 if echo else .058)*sin(pi*u)**.55*(1.55-u)*(1-.68*age)
                dye = foam.lerp(sea, u) if echo else sea.lerp(deep, u**1.25)
                profile.append((x, y, .06 if echo else 0, w, side*wave, dye))
            mesh.ribbon(profile)
    mesh.pearl(.83-.53*age, 0, .125*(1-age), .048*(1-age), foam)
    r = Random(101)
    for j in range(9):
        u = r.random()
        x = .52 - 1.26*u - age*r.uniform(.29, 1.1)
        y = (-1)**j * (r.uniform(.24, .39) + age*r.uniform(.08, .27))
        radius = r.uniform(.013, .031)*(1-age*.58)
        mesh.pearl(x, y, radius*(2.7-1.7*age), radius, sea.lerp(foam, r.random()))


def pixiedust(mesh, age):
    pink, gold, moon = map(rgb, ('ff5fb8', 'ffad38', 'fff4bd'))
    r = Random(490)
    for j, (x, y, radius) in enumerate(((.72, -.28, .14), (.39, .27, .158), (-.09, -.32, .109),
                                       (-.44, .24, .122), (-.68, -.14, .076))):
        blink = .5 + .5*cos(age*10-j*1.46)
        x -= (2-age)*age*r.uniform(.13, .47)
        y += age*r.uniform(.02, .25) + .054*sin(age*7+j)
        size = radius*(.56 + .93*blink)
        hue = pink if j % 2 == 0 else gold
        for k in (0, 1):
            a = pi*k/2 + .30*sin(j+age*7)
            mesh.fibre([(x + size*u*cos(a), y + size*u*sin(a), .17 + k*.004,
                         size*.4*(1-abs(u))**2.25, hue.lerp(moon, (1-abs(u))**3))
                        for u in (i/12 for i in range(-12, 13))])
    for i in range(15):
        u = r.random()
        x = .88 - u*1.68 - (2-age)*age*r.uniform(.04, .54)
        y = .31*sin(9*u + age*3) + r.uniform(-.09, .09) + age*r.uniform(.05, .3)
        size = r.uniform(.025, .049)*(.74 + .26*sin(age*13 + i))
        mesh.pearl(x, y, size*(1.7-.7*age), size, pink.lerp(gold, u))


shutter()
for design, count in ((blaze, 20), (lightning, 10), (railgun, 22), (torpedo, 18), (pixiedust, 30)):
    mesh = Enamel()
    for i in range(count):
        mesh.origin = Vector((2*(i%2) - 1, (count/4 - i//2 - .5)*1.5, 0))
        design(mesh, i/count)
    mesh.render(design.__name__, 2, count//2)
