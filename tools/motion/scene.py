"""Orthographic Cycles plates. One world unit is one dp, +Y points up."""

import json
from math import cos, exp, pi, sin, sqrt
from random import Random
import sys

import bpy
from mathutils import Vector

sys.path.insert(0, "/studio")
from studies import LEVELS, STUDIES, pop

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


def flash(poses):
    points = [(cos(i * pi / 4) ** 3, sin(i * pi / 4) ** 3) for i in range(8)]
    star = stroke(points, .018, ceramic("Incandescence", (1, .83, .61), glow=4), closed=True, fill=True)
    for frame, x, y, length, height in poses:
        key(star, frame, location=(x, y, 4), scale=(length, height, .1))


def positive_lock():
    rim = ceramic("Copper", (1, .37, .31), .23, .39, .55)
    bow = ceramic("Rose steel", (1, .6, .5), .18, .48, .55)
    inset = ceramic("Recess", (.058, .042, .046), .5)
    arch = [(0, -6)] + [(4.8 * cos(a) - 4.8, 2.6 + 4.8 * sin(a))
                        for a in (pi * i / 36 for i in range(37))] + [(-9.6, -.15)]
    shackle = stroke(arch, 1.16, bow)
    outline = [(sx + 1.45 * cos(a), sy + 1.45 * sin(a))
               for j, (sx, sy) in enumerate(((6.05, .45), (-6.05, .45), (-6.05, -8), (6.05, -8)))
               for a in (j * pi / 2 + i * pi / 24 for i in range(13))]
    body = stroke(outline, 1.26, rim, closed=True)
    panel = stroke(outline, .36, inset, closed=True, fill=True)
    panel.parent = body
    pin = stroke([(1.65 * cos(i * pi / 16), 1.65 * sin(i * pi / 16)) for i in range(32)],
                 .19, bow, closed=True, fill=True)
    pin.parent = body
    pin.location = (0, -3.8, .83)
    for f, turn, height, squash in [(-1, .92, 6, 1), (0, .92, 6, 1), (2, .38, 6.4, 1),
                                    (3, .04, 5.2, 1), (4, 0, .65, .87), (6, 0, 2.46, 1.035),
                                    (9, 0, 1.9, 1), (12, 0, 1.9, 1)]:
        key(shackle, f, location=(4.8, height, -1.7), rotation_euler=(0, -turn, 0))
        key(body, f, scale=(1 / sqrt(squash), squash, 1), location=(0, (squash - 1) * 7, 0))
    flash([(3, -5, 1, 0, 0), (4, -5, .9, 3.4, 2.2), (5, -4.4, 1.9, 2, 1.3),
           (7, 1.5, 1.9, 2.6, .55), (9, 7, 1.6, 0, 0)])
    sweep = light("Traveling softbox", (-9, 3, 5), 0, (1, .75, .52), 3)
    for f, x, watts in [(3, -8, 0), (4, -5, 360), (7, 1, 265), (9, 8, 105), (10, 11, 0)]:
        key(sweep, f, location=(x, 2, 4))
        key(sweep.data, f, energy=watts)


def reaction():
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
    heart.hide_render = request.get("asset", False)
    for face in heart.data.polygons:
        face.use_smooth = True
    for frame in frames:
        scale = pop(frame)
        key(heart, frame, scale=(scale, scale, scale), location=(-5.8 * scale, 0, 0))
    flash([(0, -.7, 3, 0, 0), (2, -.8, 3.4, 3.7, 5), (3, -.9, 3.7, 2.7, 2.6),
           (6, -1, 3.9, 0, 0)])
    ivory = ceramic("Porcelain", (1, .88, .66), .18, .12, .79)
    glaze = ceramic("Celadon", (.36, .86, 1), .22, .3, .84)
    for delay, cx, cy, dx, dy, length, width, end in [
        (0, 1, 10.6, 9.5, 7.8, 4.1, 1.48, 17), (1, -4.4, 10, .7, 12.35, 2.98, 1.2, 20),
        (3, 5.7, 6.5, 11, 6, 2.7, 1, 16), (4, -1, 9, -7, 10.3, 2.35, .9, 22),
        (2, .2, -7, 8, -9.45, 3.2, 1.25, 19), (5, 2.9, -6.5, -.8, -12.4, 1.8, .78, 23),
    ]:
        chip = mesh("Sliver", [(-1, 0, 0), (.42, -.85, 0), (1, .2, 0), (.14, .7, 0), (.21, -.02, .62)],
                    [(0, 1, 4), (1, 2, 4), (2, 3, 4), (3, 0, 4), (0, 3, 2, 1)], ivory)
        chip.data.materials.append(glaze)
        for index in ((0, 3, 4) if delay % 2 else (1, 4)):
            chip.data.polygons[index].material_index = 1
        for f in frames:
            t = max(0, min(1, (f - delay) / (end - delay)))
            u = 1 - (1 - t) ** 2.6
            v = 1 - u
            sy = 3 if dy > 0 else -.8
            x = 2*u*v*cx + u*u*dx
            y = v*v*sy + 2*u*v*cy + u*u*dy
            size = min(min(1, t*5) * (1 - t**1.45), (12.98 - sqrt(x*x+y*y)) / length)
            angle = Vector((v*cx + u*(dx-cx), v*(cy-sy) + u*(dy-cy))).angle_signed(Vector((1, 0)))
            key(chip, f, location=(x, y, 2 + sin(t*pi)), scale=(size*length, size*width, size*width),
                rotation_euler=(1.45*pi*t - .95 + delay*.16, 0, angle))


def ink_shear():
    rand = Random(request["seed"]).uniform
    lift, curl = request["lift"], request["curl"]
    ink = ceramic("Liquid coral", (1, .38, .32), .25, .16, .64)
    enamel = ceramic("Pearl", (1, .65, .49), .21, .18, .79)
    oxide = ceramic("Fracture", (.95, .15, .11), .25, .24, .53)
    fragments = []
    vertices, faces = [], []

    def shard(points, powder=False):
        x = sum(p[0] for p in points) / 3
        y = sum(p[1] for p in points) / 3
        start = .087*x + .23*sin(.47*y + .4*x)
        split = rand(.4, 5) if powder else 5.6 + 1.1*sin(x*.21) + rand(-1.4, 1.3)
        life = min(19.8 - start - split, rand(7, 13) if powder else rand(3.2, 7.3))
        base = len(vertices)
        faces.append((base, base + 1, base + 2))
        vertices.extend((u, v, 0) for u, v in points)
        fragments.append((points, x, y, start, split, life, powder,
                          rand(-9.2, -2), rand(-1.3, 4.2), rand(-.8, .8), rand(.1, 1.2)))

    if request.get("asset"):
        from export import sheet
        sheet(shard, rand)
    else:
        for i, (low, high) in enumerate(zip((0, *LEVELS), (*LEVELS, 0))):
            segments = 3 + i % 3
            for j in range(segments):
                x0, x1 = [(i + step / segments) * 112 / 26 for step in (j, j+1)]
                h0, h1 = [1.25 + low + (high-low) * step / segments for step in (j, j+1)]
                rows = max(1, round((h0 + h1) / rand(2.1, 5.5)))
                for k in range(rows):
                    a, b = k / rows, (k + 1) / rows
                    shard(((x0, h0*a), (x1, h1*a), (x1, h1*b)))
                    shard(((x0, h0*a), (x1, h1*b), (x0, h0*b)))
                for _ in range(15):
                    x, y, w = rand(x0, x1), rand(0, min(h0, h1)), rand(.08, .52)
                    shard(((x-w, y), (x+w, y-w*.4), (x, y+w)), True)

    foil = mesh("Waveform", vertices, faces, ink)
    foil.data.materials.append(enamel)
    foil.data.materials.append(oxide)
    for face, frag in zip(foil.data.polygons, fragments):
        if frag[6]:
            face.material_index = 1 if rand(0, 1) < .68 else 2
        elif rand(0, 1) < .1:
            face.material_index = 1

    def fold(x, y, time):
        age = max(0, time - .087*x - .23*sin(.47*y + .4*x))
        angle = age * .95
        turn = angle * .72 * curl
        draw_in = .38 * max(x-72, 0) * min(age/2, 1)
        return (x - draw_in - 3.3*age - 22*curl*sin(angle) + (y-5)*.95*sin(turn),
                5 + (y-5)*cos(turn) + lift*(4.1*age + 14*curl*(1-cos(angle))),
                (y-5)*sin(turn) + 6*sin(angle))

    def pose(frame):
        for points, x, y, start, split, life, powder, vx, vy, spin, pitch in fragments:
            elapsed = frame - start - split
            if elapsed <= 0 and not powder:
                for u, v in points:
                    yield fold(u, v, frame)
            elif elapsed <= 0 or elapsed >= life:
                yield from ((0, 0, 0),) * 3
            else:
                t = elapsed / life
                dx, dy, dz = fold(x, y, split + start + .21 * elapsed)
                drift = 5 * (1 - exp(-.2 * elapsed))
                dx += vx * drift
                dy += (vy + 1.6 * sin(x*.14)) * drift + .11 * elapsed**2
                dz += spin * drift
                size = (1 - t**2) * (min(1, elapsed * 1.6) * 1.8 if powder else 1)
                c, s = size * cos(spin * elapsed), size * sin(spin * elapsed)
                for u, v in points:
                    a = u - x
                    b = (v - y) * cos(pitch * elapsed)
                    yield dx + a*c - b*s, dy + a*s + b*c, dz + (v-y)*sin(pitch*elapsed)

    if request.get("asset"):
        from export import write_ink
        write_ink(frames, fold, pose, fragments, [face.material_index for face in foil.data.polygons])
        return

    foil.shape_key_add(name="Source")
    for frame in frames:
        shape = foil.shape_key_add(name=f"Fold {frame}", from_mix=False)
        shape.data.foreach_set("co", [n for point in pose(frame) for n in point])
        for f, weight in ((frame-1, 0), (frame, 1), (frame+1, 0)):
            key(shape, f, value=weight)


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
if request.get("asset") and request["shot"] == "discard":
    frames = ()
for frame in frames:
    scene.frame_set(frame)
    scene.render.filepath = f"/tmp/{frame}.png"
    bpy.ops.render.render(write_still=True)
