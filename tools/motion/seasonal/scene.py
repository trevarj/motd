from math import cos, pi, radians, sin
from pathlib import Path
import sys

import bpy
from mathutils import Vector

sys.path.insert(0, str(Path(__file__).parent))
from plates import PLATES


def link(data):
    obj = bpy.data.objects.new(data.name, data)
    scene.collection.objects.link(obj)
    return obj


def joint(name, parent=None, location=(0, 0, 0)):
    obj = bpy.data.objects.new(name, None)
    scene.collection.objects.link(obj)
    obj.parent, obj.location = parent, location
    return obj


def key(obj, f, **props):
    for name, value in props.items():
        setattr(obj, name, value)
        obj.keyframe_insert(name, frame=f)


def material(name, rgb, rough=.32, metal=0, emission=0, *, nap=0, coat=0):
    color = (*(pow(int(rgb[i:i+2], 16)/255, 2.2) for i in (0, 2, 4)), 1)
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    inputs = m.node_tree.nodes.get('Principled BSDF').inputs
    inputs['Base Color'].default_value = inputs['Emission Color'].default_value = color
    inputs['Emission Strength'].default_value = emission
    inputs['Roughness'].default_value = rough
    inputs['Metallic'].default_value = metal
    inputs['Coat Weight'].default_value = coat
    inputs['Coat Roughness'].default_value = .23
    if nap:
        inputs['Sheen Weight'].default_value = .22
        nodes = m.node_tree.nodes
        grain = nodes.new('ShaderNodeTexNoise')
        grain.inputs['Scale'].default_value = nap
        grain.inputs['Detail'].default_value = 2
        bump = nodes.new('ShaderNodeBump')
        bump.inputs['Strength'].default_value = .32
        bump.inputs['Distance'].default_value = .21
        m.node_tree.links.new(grain.outputs['Fac'], bump.inputs['Height'])
        m.node_tree.links.new(bump.outputs['Normal'], inputs['Normal'])
    return m


def mesh(name, parent, vertices, faces, mat, bevel=0):
    data = bpy.data.meshes.new(name)
    data.from_pydata(vertices, [], faces)
    data.materials.append(mat)
    obj = link(data)
    obj.parent = parent
    if bevel:
        mod = obj.modifiers.new('Rolled edge', 'BEVEL')
        mod.width, mod.segments = bevel, 3
    return obj


def medallion(parent, points, z, thickness, mat, edge):
    n = len(points)
    vertices = [(x, y, z + d) for d in (0, thickness) for x, y in points]
    faces = [list(reversed(range(n))), list(range(n, 2*n))]
    faces += [(i, (i+1) % n, n+(i+1) % n, n+i) for i in range(n)]
    return mesh('Enamel', parent, vertices, faces, mat, edge)


def oval(parent, pos, radius, mat, tilt=0):
    bpy.ops.mesh.primitive_uv_sphere_add(segments=24, ring_count=14)
    obj = bpy.context.object
    obj.location, obj.parent, obj.scale = pos, parent, radius
    obj.data.materials.append(mat)
    obj.rotation_euler.z = radians(tilt)
    for face in obj.data.polygons:
        face.use_smooth = True
    return obj


def wire(parent, points, radius, mat):
    curve = bpy.data.curves.new('Piping', 'CURVE')
    curve.dimensions = '3D'
    curve.bevel_depth, curve.bevel_resolution = radius, 3
    curve.use_fill_caps = True
    line = curve.splines.new('POLY')
    line.points.add(len(points)-1)
    for point, xyz in zip(line.points, points):
        point.co = (*xyz, 1)
    curve.materials.append(mat)
    obj = link(curve)
    obj.parent = parent
    return line.points


def star(parent, x, y, z, radius, mat, rays=4):
    points = []
    for i in range(2*rays):
        a, r = pi*i/rays + pi/2, radius * (.39 if i % 2 else 1)
        points.append((r*cos(a), r*sin(a)))
    obj = medallion(parent, points, z, .45, mat, .16)
    obj.location = (x, y, 0)
    return obj


def bat():
    grape = material('Mulberry glaze', '60378B', .36, coat=.28)
    silk = material('Folded mica', 'BA78EB', .31, .21, coat=.16)
    piping = material('Orchid', 'FAC2FF', .34, .12)
    fur = material('Wisteria', 'B692DC', .54, nap=10)
    ink = material('Indigo', '180D2B', .24, coat=.35)
    pumpkin = material('Lantern', 'FFB638', .27, .08, .28, coat=.22)
    petal = material('Petal', 'FF8993')
    root = joint('Pipistrelle')
    for f, x, y, tilt, turn in [(0, 0, 8, 0, 0), (5, -.5, 6.9, 3, 4), (15, 7, 11.3, -6, 18),
                               (22, 18, 10.1, -5, 19), (27, 21, 11.9, 2, 1), (34, 21, 11.9, 2, 1),
                               (41, 15, 10.1, 7, -21), (47, 5, 10.7, 4, -15), (52, 0, 7.25, -2, 0),
                               (57, 0, 8, 0, 0)]:
        key(root, f, location=(x, y, 0), rotation_euler=(0, radians(turn), radians(tilt)))
    oval(root, (0, -3.4, .1), (3.9, 4.1, 2.8), grape)
    oval(root, (0, -4.5, 1.8), (2.8, 2.4, 1.4), fur)
    oval(root, (0, .6, 1), (6.2, 5.2, 3.9), grape)
    for side in (-1, 1):
        ear = [(1.2*side, 4), (5.4*side, 8.7), (6.2*side, 5), (5.9*side, 2), (3.7*side, 2.6)]
        medallion(root, ear[::-side], .8, .76, grape, .32)
        oval(root, (4.1*side, 4.6, 2), (1.05, 2.14, .7), petal, -23*side)
        eye = joint('Lid', root, (2.45*side, .6, 4.16))
        oval(eye, (0, 0, 0), (2.24, 2.51, 1.24), pumpkin)
        oval(eye, (-.1*side, -.04, 1), (1.36, 1.74, .66), ink)
        oval(eye, (-.46, .74, 1.59), (.57, .59, .24), ivory)
        for f, h in [(0, 1), (2, 1), (5, .08), (9, 1)]:
            key(eye, f, scale=(1, h, 1))
        oval(root, (1.34*side, -7.37, .7), (.86, .86, 1.1), gold)
        medallion(root, [(side*.62, -2.35), (side*1.83, -2.32), (side*1.45, -3.85)][::int(-side)], 4.12, .36, ivory, .13)
        wing = joint('Spar', root, (3.4*side, -1.7, -.75))
        for f, fold, stroke in [(0, 53, -7), (5, 61, -13), (10, 28, 16), (16, 6, -17),
                                (22, 39, 13), (27, 10, 2), (34, 10, 2), (39, 33, 14),
                                (45, 10, -16), (49, 35, 10), (53, 56, -10), (57, 53, -7)]:
            key(wing, f, rotation_euler=(0, radians(side*fold), radians(side*stroke)))
        tips = [(0, -3.1), (5.8, -4), (11.4, -2.7), (16.15, .55)]
        top, bottom, faces = [], [], []
        for (x0, y0), (x1, y1) in zip(tips, tips[1:]):
            for i in range(13):
                if i == 0 and top:
                    continue
                t = i/12
                x = x0+(x1-x0)*t
                top.append((side*x, 8.0-.115*(x-8.1)**2, .4))
                bottom.append((side*x, y0+(y1-y0)*t+8*t*(1-t), -.3-.9*sin(pi*t)))
        vertices = []
        for j, (high, low) in enumerate(zip(top, bottom)):
            for k in range(7):
                t = k/6
                x, y, z = Vector(high).lerp(Vector(low), t)
                a = len(vertices)
                vertices.append((x, y, z+.85*sin(pi*t)))
                if k and j:
                    faces.append((a-8, a-7, a, a-1)[::side])
        membrane = mesh('Pleated wing', wing, vertices, faces, silk)
        for face in membrane.data.polygons:
            face.use_smooth = True
        wire(wing, top, .57, grape)
        wire(wing, [(x, y, z+.5) for x, y, z in top[3:-3]], .27, piping)
        wire(wing, bottom, .31, grape)
        for j in (12, 24):
            wire(wing, vertices[7*j:7*j+7], .31, grape)
    oval(root, (0, -1.76, 4.79), (.9, .54, .44), petal)


def hat():
    root = joint('Brim', location=(0, -.72, 0))
    root.rotation_euler.z = radians(-15)
    velvet = material('Brushed felt', 'F3113C', .63, nap=17)
    welt = material('Welt', 'FF625F', .52)
    wool = material('Wool', 'FFF8EE', .69, nap=14)
    # Cool camera-only fill balances the warm studio key without lighting the felt.
    wool.cycles.emission_sampling = 'NONE'
    nodes, links = wool.node_tree.nodes, wool.node_tree.links
    bsdf = nodes.get('Principled BSDF')
    bsdf.inputs['Emission Color'].default_value = (.82, .95, 1, 1)
    camera = nodes.new('ShaderNodeLightPath')
    fill = nodes.new('ShaderNodeMath')
    fill.operation = 'MULTIPLY'
    fill.inputs[1].default_value = .38
    links.new(camera.outputs['Is Camera Ray'], fill.inputs[0])
    links.new(fill.outputs[0], bsdf.inputs['Emission Strength'])
    cuff = oval(root, (0, .22, 0), (9.1, 2.74, 5.9), wool)
    for v in cuff.data.vertices:
        x = v.co.x
        v.co.x *= 1.38-.38*x*x
        v.co.y *= 1+.08*cos(28*x)
        v.co.z *= 1+.06*sin(28*x)
    pom = oval(root, (0, 0, 0), (3.91, 3.91, 3.91), wool)
    for v in pom.data.vertices:
        x, y, z = v.co
        v.co *= 1+.06*sin(12*x+3*y)*cos(10*y+4*z)+.045*sin(10*z-7*y)
    motion = joint('Elasticity')
    for f, height, reach, tip in [(0, 16.4, 12, 8.3), (6, 12.2, 12.4, 5.5), (12, 19.8, 14.8, 12.9),
                                  (16, 17.1, 15.3, 15.7), (24, 14.8, 12.4, 6.45), (31, 16.8, 11.8, 8.9),
                                  (41, 16.4, 12, 8.3)]:
        key(motion, f, location=(height, reach, tip))
    rows, cols = 30, 32
    faces = []
    for j in range(rows):
        for i in range(cols):
            a = j*cols+i
            b = j*cols+(i+1) % cols
            faces.append((a, a+cols, b+cols, b))
    crown = mesh('Stockinette', root, [(0, 0, 0)]*((rows+1)*cols), faces, velvet)
    for face in crown.data.polygons:
        face.use_smooth = True
    stitch = wire(root, [(0, 0, 0)]*rows, .23, welt)
    def pose():
        height, reach, tip = motion.location
        pom.location = (reach, tip, 2.8)
        def spine(t):
            s = 1-t
            return Vector((reach*(1-s*s*(1+1.6*t)), .8*s*s*s + 3*t*s*height*1.25 + t**3*tip, .95*t))
        for j in range(rows+1):
            t = j/rows
            center = spine(t)
            delta = (spine(t+.01)-spine(t-.01)).normalized()
            normal = Vector((delta.y, -delta.x, 0))
            r = 6.95*(1-t)**1.48 + .52
            for i in range(cols):
                a = 2*pi*i/cols
                fold = 1+.086*sin(5*a+3*t)+.024*cos(11*a-4*t)
                p = center + r*fold * (cos(a)*normal + Vector((0, 0, .77*sin(a))))
                crown.data.vertices[j*cols+i].co = p
                if i == 11 and j < rows:
                    stitch[j].co = (*p, 1)
        crown.data.update()
    return pose


def crystal():
    ice = material('Frost', 'A6DCFF', .24, .2, .24, coat=.38)
    for i in range(6):
        branch = joint('Fern')
        branch.rotation_euler.z = pi*i/3
        wire(branch, [(0, 0, 0), (0, 4.43, 0)], .53, ice)
        for s in (-1, 1):
            wire(branch, [(0, 1.9, 0), (s*1.35, 3.22, 0)], .42, ice)
    star(None, 0, 0, .45, 1.84, ivory, 6)


def fireworks():
    mint = material('Verdigris', '4FE8DD', .28, .21, .63)
    ember = material('Ember', 'FFAC3A', .3, .15, .84)
    hot = material('Magnesium', 'FFF6D6', .32, emission=1.6)
    fuse = (3.1, 5.4, 0)
    wire(None, [(0, -.4, 0), fuse], .94, gold)
    spark = joint('Sparkler', location=fuse)
    facets = [(0, 0, 2.4)]
    for i in range(10):
        a = i*pi/5+pi/2
        radius = 2.56 if i % 2 else 6.05
        facets.append((radius*cos(a), radius*sin(a), .26 if i % 2 else .65))
    mesh('Star foil', spark, facets, [(0, i+1, 1+(i+1)%10) for i in range(10)], gold)
    oval(spark, (0, 0, 2.28), (1.22, 1.22, .89), ivory)
    for f, turn, scale in [(0, 0, 1), (5, -.18, .86), (10, .34, 1.26), (18, -.07, .96), (26, 0, 1)]:
        key(spark, f, rotation_euler=(0, 0, turn), scale=(scale, scale, 1))
    trails = []
    def projectile(delay, life, path, mat, radius):
        points = wire(None, [(0, 0, 0)]*7, radius, mat)
        bead = oval(None, (0, 0, 0), (1, 1, 1), mat)
        trails.append((delay, life, path, points, bead, radius))
    x, y = 21.3, 12.5
    def rocket(t):
        return (fuse[0]+(x-fuse[0])*t, fuse[1]+(y-fuse[1])*t+3*sin(pi*t), 1.5)
    projectile(9, 16, rocket, ember, .84)
    for i, length in enumerate((12, 8.4, 9, 7.1, 10.3, 6.6, 8.1, 7.2, 11.1)):
        a = i*2*pi/9+.16
        def fire(t, length=length, a=a):
            dist = length*(1-(1-t)**2.4)
            return (x+cos(a)*dist, y+sin(a)*dist-3.1*t*t, 1.4*cos(a))
        projectile(23+i%3, 30+5*(i%3), fire, (ember, mint, hot)[i%3], .71 if i%2 else .85)
    flash = star(None, x, y, 2, 5.22, hot)
    for f, s in [(21, 0), (25, 1), (31, .48), (35, 0)]:
        key(flash, f, scale=(s, s, 1))
    def pose():
        for delay, life, path, points, bead, radius in trails:
            time = (scene.frame_current-delay)/life
            size = max(0, min(time*9, 1, (1-time)*2.3))
            bead.scale = (radius*1.68*size,)*3
            bead.location = path(time) if size else (0, 0, 0)
            for j, p in enumerate(points):
                p.co = (*path(max(0, time - .28*(1-j/6))), 1) if size else (0, 0, 0, 1)
                p.radius = size*(.15+.85*j/6)
    return pose


def pascha():
    scarlet = material('Oxide glaze', 'CC0F42', .25, coat=.52)
    enamel = material('Honey', 'FFD579', .25, .48)
    setting = joint('Setting', location=(0, 11, 0))
    cross = joint('Three bars', setting)
    profile = [(-1.36, -11), (1.36, -11), (1.36, -7.16), (3.52, -8.16), (3.52, -5.67),
               (1.36, -4.67), (1.36, .12), (5.48, .12), (5.48, 3), (1.36, 3), (1.36, 6),
               (3.65, 6), (3.65, 8.46), (1.36, 8.46), (1.36, 11), (-1.36, 11), (-1.36, 8.46),
               (-3.65, 8.46), (-3.65, 6), (-1.36, 6), (-1.36, 3), (-5.48, 3), (-5.48, .12),
               (-1.36, .12), (-1.36, -3.4), (-3.52, -2.4), (-3.52, -4.9), (-1.36, -5.9)]
    medallion(cross, profile, -.93, 1.86, gold, .53)
    oval(cross, (0, 1.56, 1), (.96, .96, .52), scarlet)
    egg = joint('Kokkino avgo', setting)
    shell = oval(egg, (0, 0, 0), (5.72, 9.44, 5.72), scarlet)
    for v in shell.data.vertices:
        v.co.x *= 1-.17*v.co.y
        v.co.z *= 1-.17*v.co.y
    for y, r in [(5.9, 3.99), (-6.2, 4.8)]:
        wire(egg, [(r*cos(i*pi/20), y, r*sin(i*pi/20)) for i in range(41)], .29, enamel)
    for j in range(8):
        a = pi*j/4
        oval(egg, (5.72*cos(a), -.44, 5.72*sin(a)), (.42, .7, .42), enamel)
    for f, angle, egg_size, scale in [(0, 0, 0, 1), (7, -.12, 0, .95), (15, .26, .75, .86),
                                     (23, -.06, 1, .69), (30, 0, .98, .72), (46, 0, .98, .72),
                                     (55, -.17, .9, .8), (65, .05, .19, 1.015), (70, 0, 0, 1), (74, 0, 0, 1)]:
        key(setting, f, rotation_euler=(0, 0, -angle*.53))
        key(egg, f, scale=(egg_size,)*3, rotation_euler=(0, f*.03, 0), location=(0, 0, -6*egg_size-.92))
        key(cross, f, scale=(scale,)*3, rotation_euler=(0, angle, 0))
    flash = star(setting, 0, 0, 1.75, 2.6, ivory)
    for f, x, y, size in [(12, -3, 1, 0), (18, -1.6, 1.4, 1.1), (24, 0, 4.8, .55), (29, 0, 7, 0)]:
        key(flash, f, location=(x, y, 0), scale=(size, size, 1))


def lamp(name, position, power, color, width, height):
    light = link(bpy.data.lights.new(name, 'AREA'))
    light.location = position
    light.rotation_euler = (Vector((0, 8, 0))-light.location).to_track_quat('-Z', 'Y').to_euler()
    light.data.energy, light.data.color = power, color
    light.data.shape = 'RECTANGLE'
    light.data.size, light.data.size_y = width, height


out, samples, *selection = sys.argv[sys.argv.index('--')+1:]
for shot, create in zip(PLATES, (bat, hat, fireworks, pascha, crystal), strict=True):
    if selection and shot not in selection:
        continue
    bpy.ops.wm.read_factory_settings(use_empty=True)
    scene = bpy.context.scene
    left, bottom, w, h, _, count, _ = PLATES[shot]
    scene.camera = link(bpy.data.cameras.new('Miniature'))
    scene.camera.location = (left+w/2, bottom+h/2, 120)
    scene.camera.data.type = 'ORTHO'
    scene.camera.data.ortho_scale = max(w, h)
    scene.world = bpy.data.worlds.new('Studio')
    scene.world.color = (.18, .2, .29)
    lamp('Silk', (-32, 50, 64), 32000, (1, .9, .8), 49, 33)
    lamp('Bounce', (42, -7, 51), 11100, (.69, .81, 1), 43, 54)
    lamp('Strip', (19, 44, -14), 13300, (.82, .92, 1), 64, 10)
    if shot == 'hat':
        lamp('Fleece return', (-3, -24, 21), 2450, (1, .96, .92), 50, 25)
    scene.render.engine = 'CYCLES'
    scene.cycles.device = 'CPU'
    scene.cycles.samples = int(samples)
    scene.cycles.seed = 35
    scene.cycles.use_denoising = False
    scene.cycles.use_adaptive_sampling = False
    scene.cycles.max_bounces = 2
    scene.render.use_persistent_data = True
    scene.render.film_transparent = True
    scene.render.image_settings.file_format = 'PNG'
    scene.render.image_settings.color_mode = 'RGBA'
    scene.render.resolution_percentage = 100
    scene.render.resolution_x = w*5
    scene.render.resolution_y = h*5
    scene.render.fps = 60
    scene.view_settings.view_transform = 'Standard'
    gold = material('Satin gilt', 'FFC044', .34, .38, .11, coat=.14)
    ivory = material('Porcelain', 'FFFAF1', .29, coat=.34)
    update = create()
    for frame in range(count):
        scene.frame_set(frame)
        if update:
            update()
        scene.render.filepath = str(Path(out) / f'{shot}-{frame}.png')
        bpy.ops.render.render(write_still=True)
