"""Orthographic Cycles plates. One world unit is one dp, +Y points up."""

import json
from math import cos, exp, pi, sin, sqrt
from random import Random
import sys
from typing import NamedTuple

import bpy
from mathutils import Vector

sys.path.insert(0, "/studio")
from export import HEIGHT, WIDTH, LID_ANGLES, sheet, write_ink
from studies import STUDIES, pop

request = json.loads(sys.argv[-1])
study = STUDIES[request["shot"]]
frames = study.frames(request["variant"])
if request.get("asset"):
    frames = frames[1:]
bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene


def link(data):
    obj = bpy.data.objects.new(data.name, data)
    scene.collection.objects.link(obj)
    return obj


def mesh(name, vertices, faces, material):
    data = bpy.data.meshes.new(name)
    data.from_pydata(vertices, [], faces)
    data.materials.append(material)
    return link(data)


def stroke(points, radius, material, *, closed=False, fill=False):
    curve = bpy.data.curves.new("Profile", "CURVE")
    curve.dimensions = "2D" if fill else "3D"
    if fill:
        curve.fill_mode = "BOTH"
        curve.extrude = .35
    curve.bevel_depth = radius
    curve.bevel_resolution = 4
    curve.use_fill_caps = True
    line = curve.splines.new("POLY")
    line.points.add(len(points) - 1)
    for point, (x, y) in zip(line.points, points):
        point.co = x, y, 0, 1
    line.use_cyclic_u = closed
    curve.materials.append(material)
    return link(curve)


def ceramic(name, color, roughness=.28, metal=.16, glow=.2):
    material = bpy.data.materials.new(name)
    material.use_nodes = True
    sockets = material.node_tree.nodes["Principled BSDF"].inputs
    sockets["Base Color"].default_value = (*color, 1)
    sockets["Roughness"].default_value = roughness
    sockets["Metallic"].default_value = metal
    sockets["Coat Weight"].default_value = .25
    sockets["Emission Color"].default_value = (*color, 1)
    sockets["Emission Strength"].default_value = glow
    return material


def key(obj, frame, **values):
    for attr, value in values.items():
        setattr(obj, attr, value)
        obj.keyframe_insert(attr, frame=frame)


def light(name, xyz, power, color, size):
    lamp = link(bpy.data.lights.new(name, "AREA"))
    lamp.location = xyz
    lamp.rotation_euler = (target - Vector(xyz)).to_track_quat("-Z", "Y").to_euler()
    lamp.data.energy = power
    lamp.data.color = color
    lamp.data.size = size
    return lamp


def positive_lock():
    rim = ceramic("Satin copper", (1, .34, .27), .31, .33, .57)
    bow = ceramic("Rose steel", (1, .52, .43), .2, .54, .52)
    arch = [(0, -3)] + [(4*cos(a)-4, 4*sin(a)) for a in (pi*i/36 for i in range(37))] + [(-8, -.1)]
    shackle = stroke(arch, 1.07, bow)
    ends = shackle.data.splines[0].points
    outline = [(sx + 1.18*cos(a), sy + 1.18*sin(a))
               for j, (sx, sy) in enumerate(((5.82, 1.82), (-5.82, 1.82), (-5.82, -7.82), (5.82, -7.82)))
               for a in (j*pi/2 + i*pi/24 for i in range(13))]
    body = stroke(outline, 1.09, rim, closed=True)
    pin = stroke([(1.6*cos(i*pi/16), 1.6*sin(i*pi/16)) for i in range(32)],
                 .4, bow, closed=True, fill=True)
    pin.parent = body
    pin.location = (0, -3, 0)
    for f, turn, height, gap, squash in [
        (-1, 0, 6, 2.92, 1), (0, 0, 6, 2.92, 1), (1, .4, 7.15, 3.65, 1),
        (2, .68, 8.08, 4.12, 1.02), (3, .22, 6.72, 2.5, 1.01),
        (4, 0, 3.23, 0, .86), (5, 0, 4.15, 0, .92), (6, 0, 5.84, 0, 1.016),
        (7, 0, 6.38, 0, 1.03), (9, 0, 5.94, 0, .997), (11, 0, 6, 0, 1),
    ]:
        seat = 12*squash - 9
        key(shackle, f, location=(4, height, -.62), rotation_euler=(0, -turn, 0))
        key(ends[0], f, co=(0, seat-height, 0, 1))
        key(ends[-1], f, co=(-8, seat+gap-height, 0, 1))
        key(body, f, scale=(1/sqrt(squash), squash, 1), location=(0, seat-3*squash, 0))

    sweep = light("Latch strip", (-4, 3, 5), 0, (1, .81, .61), 2.6)
    sweep.data.shape = "RECTANGLE"
    sweep.data.size_y = .9
    for f, x, y, watts in [(3, -5, 5, 0), (4, -4, 2.3, 530), (5, -3.2, 3.1, 325),
                          (7, .85, 4.4, 178), (9, 6.3, 4, 56), (10, 8, 4, 0)]:
        key(sweep, f, location=(x, y, 4.3))
        key(sweep.data, f, energy=watts)


def accents():
    honey = ceramic("Honey glass", (1, .44, .092), .24, .26, .65)
    ivory = ceramic("Porcelain", (1, .83, .51), .21, .17, .87)
    mint = ceramic("Celadon", (.18, .89, .93), .21, .23, .79)

    def cut(name, material, poses, star=False):
        vertices = [(0, 0, .54)]
        faces = []
        for i in range(32):
            a = i*pi/16
            u, v = cos(a), sin(a)
            if star:
                vertices.append((u**3, v**3, 0))
            else:
                vertices.append((u*abs(u)**.32, v*abs(v)**.45*(.98+.2*u), 0))
            faces.append((0, i+1, 1+(i+1)%32))
        chip = mesh(name, vertices, faces, material)
        chip.data.materials.append(ivory)
        for i, face in enumerate(chip.data.polygons):
            if (star and 8 <= i < 16) or (not star and 2 <= i < 9):
                face.material_index = 1
            face.use_smooth = not star
        for f, x, y, width, height, angle in poses:
            key(chip, f, location=(x, y, 4), scale=(width, height, .5*width),
                rotation_euler=(0, 0, angle))

    cut("Catch", honey, [
        (0, -1.6, 3.6, 0, 0, -.33), (2, -1.2, 4.2, 1.86, 2.5, -.28),
        (5, -.25, 6.53, 2.83, 3.66, -.14), (7, .35, 7.7, 2.56, 3.17, .04),
        (11, 1.44, 9.24, 1.75, 2.11, .38), (15, 2.6, 9.58, .86, 1.1, .72),
        (19, 3.2, 9.2, 0, 0, 1.01),
    ], star=True)
    cut("Upper fleck", mint, [
        (2, 1.5, 5.32, 0, 0, .93), (5, 4.53, 7.12, 1.7, 1.18, .77),
        (8, 6.25, 8.12, 2.24, 1.37, .44), (12, 7.61, 8.5, 1.53, 1.21, -.18),
        (16, 8.23, 8.01, .68, .68, -.76), (20, 8.52, 7.5, 0, 0, -1.19),
    ])
    cut("Echo", honey, [
        (4, -2.7, 6, 0, 0, 2.14), (8, -3.94, 8.58, .98, .86, 1.88),
        (11, -4.23, 9.32, 1.16, 1.08, 1.57), (16, -3.95, 9.69, .84, .82, 1),
        (22, -3, 8.84, 0, 0, .24),
    ])
    cut("Counterweight", mint, [
        (1, -.95, -2.36, 0, 0, -1.08), (4, -.4, -4.42, 1.35, 1.02, -1.13),
        (7, .95, -6.68, 1.87, 1.27, -.89), (11, 2.7, -8.16, 1.27, 1.08, -.4),
        (14, 3.54, -8.51, .82, .76, .35), (18, 4, -8.22, 0, 0, .96),
    ])


def reaction():
    accents()
    if request.get("asset"):
        return
    coral = ceramic("Fired cherry", (1, .054, .063), .18, .03, .38)
    vertices, faces = [(0, 0, 2.45)], []
    for ring in range(1, 13):
        r = sin(ring*pi/24)
        for i in range(96):
            a = -i*pi/48
            x = 6.42*r*sin(a)**3
            y = .4*r*(13*cos(a) - 5*cos(2*a) - 2*cos(3*a) - cos(4*a) + 2.1)
            z = (2.45 - .62*exp(-x*x*.6)*max(y, 0)/4) * sqrt(1 - r*r)
            current = len(vertices)
            nxt = current+1 if i < 95 else current-95
            vertices.append((x, y, z))
            faces.append((0, current, nxt) if ring == 1 else (current-96, current, nxt, nxt-96))
    heart = mesh("Glazed heart", vertices, faces, coral)
    for face in heart.data.polygons:
        face.use_smooth = True
    for frame in frames:
        scale = pop(frame)
        key(heart, frame, scale=(scale, scale, scale), location=(-5.8 * scale, 0, 0))


def bin_and_lid():
    shell = ceramic("Enamel", (.52, .52, .52), .32, .19, .5)
    edge = ceramic("Folded rim", (.8, .8, .8), .24, .33, .64)
    groove = ceramic("Flutes", (.105, .105, .105), .35, .3, .23)
    inside = ceramic("Interior", (.012, .012, .012), .6, .05, .25)
    body = link_empty("Bin")
    body.rotation_euler.x = .355
    hinge = link_empty("Hinge")
    hinge.parent = body
    hinge.location = (-9.3, 6.8, 0)

    def shell_mesh(name, parent, material, rings, bevel=.25):
        vertices = []
        for y, w, d, radius in rings:
            for i, (sx, sz) in enumerate(((1, 1), (-1, 1), (-1, -1), (1, -1))):
                for j in range(6):
                    a = (i+j/5)*pi/2
                    vertices.append((sx*(w-radius)+radius*cos(a), y, sz*(d-radius)+radius*sin(a)))
        n = len(vertices)-24
        faces = [(i+j, i+j+24, i+(j+1)%24+24, i+(j+1)%24) for i in range(0, n, 24) for j in range(24)]
        faces.extend([tuple(range(24)), tuple(reversed(range(n, n+24)))])
        obj = mesh(name, vertices, faces, material)
        obj.parent = parent
        modifier = obj.modifiers.new("Hem", "BEVEL")
        modifier.width = bevel
        modifier.segments = 4
        return obj

    shell_mesh("Tapered can", body, shell, [(-10, 7.5, 5, 2), (6.5, 9.2, 6.2, 2)], .78)
    shell_mesh("Rolled lip", body, edge, [(5.2, 9.55, 6.55, 2.4), (6.8, 9.55, 6.55, 2.4)], .52)
    shell_mesh("Mouth", body, inside, [(6.7, 8.3, 5.3, 1.7), (6.84, 8.3, 5.3, 1.7)], .04)
    for i in (-1, 0, 1):
        flute = shell_mesh("Pressed flute", body, groove, [(-5, .76, .27, .25), (5, .76, .27, .25)], .24)
        flute.location = (4.4*i, -1.9, 5.57)
        flute.rotation_euler = (.073, 0, -.046*i)
    lid = shell_mesh("Lid", hinge, shell, [(0, 10.1, 7, 2.6), (2.1, 10.1, 7, 2.6)], .68)
    lid.location.x = 9.3
    lip = shell_mesh("Skirt", hinge, edge, [(.14, 10.2, 7.1, 2.7), (.85, 10.2, 7.1, 2.7)], .29)
    lip.location.x = 9.3
    for x in (6.2, 12.4):
        post = shell_mesh("Post", hinge, shell, [(2, .8, 1.35, .65), (4.3, .8, 1.35, .65)], .36)
        post.location.x = x
    handle = shell_mesh("Pull", hinge, edge, [(3.9, 3.9, 1.35, .77), (5.4, 3.9, 1.35, .77)], .6)
    handle.location.x = 9.3
    for frame, angle in enumerate(LID_ANGLES):
        key(hinge, frame, rotation_euler=(0, 0, angle*pi/180))


def link_empty(name):
    obj = bpy.data.objects.new(name, None)
    scene.collection.objects.link(obj)
    return obj


class Flake(NamedTuple):
    x: float
    y: float
    split: float
    life: float
    phase: float
    reach: float
    loft: float
    slot: float
    spin: float
    pitch: float
    pigment: int
    origin: tuple
    offsets: tuple


def ink_shear():
    bin_and_lid()
    rand = Random(request["seed"]).uniform
    lift, curl = request["lift"], request["curl"]

    def release(x, y):
        return 4.2 + .069*x + .07*(HEIGHT-y) + .43*sin(.24*x + .17*y) + .24*sin(.52*x - .27*y)

    def fold(x, y, time):
        age = min(6, max(0, time - .069*x - .03*(HEIGHT-y) - .21*sin(.13*x)))
        pull = age - 1.2*(1-exp(-age/1.2))
        turn = .32 * pull * curl
        drag = (.84*pull + .18*curl*pull**2) * (1 + .4*x/WIDTH)
        rise = 12*(1-x/WIDTH)**3*(1-exp(-age**2/3)) + 1.65*pull + .35*pull**2
        return (x - drag + (y-6)*sin(turn)*.48,
                6 + (y-6)*cos(turn*.71) + lift*rise,
                (y-6)*sin(turn))

    fragments = []
    for points, dust in sheet(rand):
        x = sum(p[0] for p in points) / 3
        y = sum(p[1] for p in points) / 3
        split = release(x, y) - (rand(.35, 2) if dust else 0)
        phase = .126*x + .24*y + .82*sin(.077*x - .19*y)
        landing = 19 + 9*x/WIDTH + 1.4*sin(phase) + rand(-1.3, 1.3) + (2 if dust else 0)
        life = min(31.8, landing)-split
        spread = 8 if dust else 3.2
        reach = 8 + 5.9*sin(phase) + rand(-spread, spread)
        loft = 48 + 8.3*cos(phase) + rand(-spread, spread)
        slot = 2.1*sin(phase) + rand(-2, 2)
        spin = rand(-.51, .51)
        pitch = rand(.09, .26)
        pigment = (1 if rand(0, 1) < .6 else 2) if dust else 0
        origin = fold(x, y, split)
        offsets = tuple(tuple(a-b for a, b in zip(fold(u, v, split), origin)) for u, v in points)
        fragments.append(Flake(x, y, split, life, phase, reach, loft, slot, spin, pitch, pigment, origin, offsets))

    def flight(frame):
        for flake in fragments:
            age = frame - flake.split
            if not 0 < age < flake.life:
                continue
            t = age/flake.life
            s = min(1, t/.85)
            u = 1-s
            rx, ry = u*u*(1+1.48*s), u**3
            arc = 4*s*u
            roll = 2.65*curl*sin(flake.phase+.51*age)
            dx = (flake.origin[0]-flake.x)*u*u + (flake.reach+roll)*arc + flake.slot*(1-rx)
            dy = (flake.origin[1]-flake.y)*u*u + lift*(flake.loft+roll)*arc*(1-.5*s) + 6.6*s*s
            dy -= 4.4*max(0, (t-.85)/.15)
            size = (1.42*min(1, age) if flake.pigment else 1.1) * (1-.43*t*t)
            a, b = size*cos(flake.spin*age), size*sin(flake.spin*age)
            tilt = flake.pitch*age
            triangle = []
            for x, y, z in flake.offsets:
                y = y*cos(tilt) + z*sin(tilt)
                triangle.append((dx + x*a - y*b, dy + x*b + y*a))
            yield flake.pigment, flake.x, flake.y, rx, ry, triangle

    write_ink(range(study.poses[-1]+1), fold, release, flight)


left, bottom, width, height, resolution = study.camera
target = Vector((left + width / 2, bottom + height / 2, 0))
scene.camera = link(bpy.data.cameras.new("Phone"))
scene.camera.location = target + Vector((0, 0, 200))
scene.camera.data.type = "ORTHO"
scene.camera.data.ortho_scale = width
scene.world = bpy.data.worlds.new("Studio")
scene.world.color = (.27, .31, .37)
light("Silk", target + Vector((-64, 86, 155)), 57000, (1, .88, .77), 115)
light("Strip", target + Vector((110, 30, 75)), 24000, (.6, .86, 1), 46)
light("Rim", target + Vector((-30, -85, -30)), 17500, (1, .49, .26), 60)
scene.render.engine = "CYCLES"
scene.cycles.device = "CPU"
scene.cycles.samples = 12 if request["shot"] == "discard" else 24
scene.cycles.seed = 31
scene.cycles.use_denoising = False
scene.cycles.use_adaptive_sampling = False
scene.cycles.max_bounces = 2
scene.render.use_persistent_data = True
scene.render.film_transparent = True
scene.render.image_settings.file_format = "PNG"
scene.render.image_settings.color_mode = "RGBA"
scene.render.resolution_percentage = 100
scene.render.resolution_x = width * resolution
scene.render.resolution_y = height * resolution
scene.render.fps = 60
scene.view_settings.view_transform = "Standard"
{"discard": ink_shear, "lock": positive_lock, "reaction": reaction}[request["shot"]]()
if request["shot"] == "discard":
    frames = range(len(LID_ANGLES))
for frame in frames:
    scene.frame_set(frame)
    scene.render.filepath = f"/tmp/{frame}.png"
    bpy.ops.render.render(write_still=True)
