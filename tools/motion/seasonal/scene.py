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


def material(name, rgb, rough=.32, metal=.05, emission=.16):
    color = (*(pow(int(rgb[i:i+2], 16)/255, 2.2) for i in (0, 2, 4)), 1)
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    inputs = m.node_tree.nodes.get('Principled BSDF').inputs
    inputs['Base Color'].default_value = inputs['Emission Color'].default_value = color
    inputs['Emission Strength'].default_value = emission
    inputs['Roughness'].default_value = rough
    inputs['Metallic'].default_value = metal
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
    grape = material('Mulberry', '543379', .4)
    silk = material('Shot silk', 'A566CE', .37, .13, .27)
    piping = material('Orchid', 'E3A0E9', .34, .05, .32)
    fur = material('Wisteria', '9672B5', .48)
    ink = material('Indigo', '1A1036')
    pumpkin = material('Lantern', 'FF9F29', .26, .06, .42)
    petal = material('Petal', 'FF8993')
    root = joint('Pipistrelle')
    for f, x, y, tilt, turn in [(0, 0, 8, 0, 0), (6, -.8, 6.8, 5, 6), (16, 7, 11.4, -8, 21),
                               (24, 19, 9.5, -6, 25), (32, 24, 12, 4, -4), (40, 16, 9.4, 9, -26),
                               (46, 5, 11.1, 6, -17), (52, 0, 7.1, -4, 0), (55, 0, 8.3, 1, 0), (57, 0, 8, 0, 0)]:
        key(root, f, location=(x, y, 0), rotation_euler=(0, radians(turn), radians(tilt)))
    oval(root, (0, -3.4, .1), (3.9, 4.1, 2.8), grape)
    oval(root, (0, -4.5, 1.8), (2.8, 2.4, 1.4), fur)
    oval(root, (0, .6, 1), (6.2, 5.2, 3.9), grape)
    for side in (-1, 1):
        ear = [(1.2*side, 4), (5.4*side, 8.7), (6.2*side, 5), (5.9*side, 2), (3.7*side, 2.6)]
        medallion(root, ear[::-side], .8, .76, grape, .32)
        oval(root, (4.1*side, 4.6, 2), (1.05, 2.14, .7), petal, -23*side)
        eye = joint('Lid', root, (2.45*side, .6, 4.16))
        oval(eye, (0, 0, 0), (2.18, 2.48, 1.24), pumpkin)
        oval(eye, (-.1*side, -.04, 1), (1.15, 1.59, .66), ink)
        oval(eye, (-.46, .74, 1.59), (.48, .54, .24), ivory)
        for f, h in [(0, 1), (2, 1), (5, .08), (9, 1), (48, 1), (52, .33), (56, 1)]:
            key(eye, f, scale=(1, h, 1))
        oval(root, (1.34*side, -7.37, .7), (.86, .86, 1.1), gold)
        medallion(root, [(side*.62, -2.35), (side*1.83, -2.32), (side*1.45, -3.85)][::int(-side)], 4.12, .36, ivory, .13)
        wing = joint('Spar', root, (3.4*side, -1.7, -.75))
        for f, fold, stroke in [(0, 56, -8), (6, 64, -15), (11, 29, 17), (17, 4, -22),
                                (24, 40, 18), (31, 4, -20), (38, 42, 18), (45, 8, -20),
                                (50, 36, 14), (53, 60, -13), (57, 56, -8)]:
            key(wing, f, rotation_euler=(0, radians(side*fold), radians(side*stroke)))
        ridge = [(0, 0), (2, 3.7), (5.3, 6.9), (8.5, 8), (11.4, 7), (14.2, 4.4), (16.6, .3)]
        tips = [(16.6, .3), (12, -1.5), (7.5, -3), (3, -4), (0, -3.6)]
        border = ridge.copy()
        for (x0, y0), (x1, y1) in zip(tips, tips[1:]):
            for i in range(1, 9):
                t = i/8
                border.append((x0+(x1-x0)*t, y0+(y1-y0)*t+7.5*t*(1-t)))
        medallion(wing, [(side*x, y) for x, y in border][::int(-side)], -.7, .72, silk, .2)
        wire(wing, [(side*x, y, 0) for x, y in ridge], .54, grape)
        wire(wing, [(side*x, y, .49) for x, y in ridge[1:-1]], .23, piping)
        for x, y in tips[1:-1]:
            wire(wing, [(side*8.5, 7.8, .03), (side*(x+8.5)/2, 3.6, .32), (side*x, y, 0)], .29, grape)
    oval(root, (0, -1.76, 4.79), (.9, .54, .44), petal)


def hat():
    root = joint('Brim', location=(0, -.72, 0))
    root.rotation_euler.z = radians(-15)
    velvet = material('Velvet', 'EE1444', .49, .03, .27)
    welt = material('Welt', 'FF6353', .4)
    wool = material('Wool', 'FAF9FF', .62, .05, .26)
    oval(root, (0, .3, 0), (8.9, 2.8, 5.6), wool)
    for i in range(12):
        x = (i-5.5)*1.44
        oval(root, (x, .4 + .05*cos(i), 4.3 - .04*x*x), (1.51, 2.48-.007*x*x, 1.64), ivory, -12)
    pom = joint('Pom', root)
    oval(pom, (0, 0, 0), (3.64, 3.64, 3.64), wool)
    for i in range(11):
        angle = 2*pi*i/11
        oval(pom, (cos(angle)*2.6, sin(angle)*2.6, 1.25), (1.29, 1.22, 1.5), ivory)
    motion = joint('Elasticity')
    for f, height, reach, tip in [(0, 15.7, 12, 7.7), (6, 11.3, 12.3, 5.4), (13, 18.9, 15, 14.7),
                                  (17, 16.6, 16, 17.1), (25, 14, 11.7, 5.9), (31, 16.1, 12.5, 8.9),
                                  (36, 15.4, 11.9, 7), (41, 15.7, 12, 7.7)]:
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
    stitch = wire(root, [(0, 0, 0)]*rows, .32, welt)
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
                p = center + (r*(1+.06*sin(5*a+3*t))) * (cos(a)*normal + Vector((0, 0, .77*sin(a))))
                crown.data.vertices[j*cols+i].co = p
                if i == 11 and j < rows:
                    stitch[j].co = (*p, 1)
        crown.data.update()
    return pose


def crystal():
    ice = material('Frost', 'AFDFFF', .24, .12, .55)
    for i in range(6):
        branch = joint('Fern')
        branch.rotation_euler.z = pi*i/3
        wire(branch, [(0, 0, 0), (0, 4.36, 0)], .49, ice)
        for s in (-1, 1):
            wire(branch, [(0, 2.09, 0), (s*1.23, 3.22, 0)], .41, ice)
    oval(None, (0, 0, 0), (1.15, 1.15, 1.15), ivory)


def fireworks():
    mint = material('Verdigris', '0DD6B8', .28, .42, .62)
    pink = material('Peony', 'FC3D84', .28, .28, .53)
    iris = material('Iris', 'A678FF', .28, .44, .54)
    fuse = (2.9, 5, 0)
    wire(None, [(0, -.4, 0), fuse], .87, gold)
    spark = joint('Sparkler', location=fuse)
    star(spark, 0, 0, 1.1, 4.5, gold, 5)
    oval(spark, (0, 0, 1.7), (1.44, 1.44, 1.1), ivory)
    for i in range(5):
        a = i*2*pi/5+pi/2
        wire(spark, [(r*cos(a), r*sin(a), .1) for r in (4.6, 6.25)], .49, gold)
    for f, turn, scale in [(0, 0, 1), (4, -.21, .85), (10, .45, 1.34), (19, .13, 1),
                           (30, .32, 1.19), (41, .05, .96), (53, 0, 1)]:
        key(spark, f, rotation_euler=(0, 0, turn), scale=(scale, scale, 1))
    trails = []
    def projectile(delay, life, path, mat, radius):
        points = wire(None, [(0, 0, 0)]*7, radius, mat)
        bead = oval(None, (0, 0, 0), (1, 1, 1), mat)
        trails.append((delay, life, path, points, bead, radius))
    for i, (start, x, y, r, color) in enumerate([(6, 14, 11.8, 9.5, mint), (25, 30, 10.7, 8.5, pink)]):
        def rocket(t, x=x, y=y):
            return (fuse[0]+(x-fuse[0])*t, fuse[1]+(y-fuse[1])*t+3*sin(pi*t), 0)
        projectile(start, 16, rocket, gold, .83)
        for j in range(12):
            a = pi*j/6+i*.25+.1
            length = r*(1 if j % 2 else .72)
            def fire(t, x=x, y=y, length=length, a=a):
                dist = length*(1-(1-t)**2.32)
                return (x+cos(a)*dist, y+sin(a)*dist-4.9*t*t, 1.4*cos(a))
            projectile(start+13+j%3, 42+4*(j%4), fire, [color, gold, color, iris][j%4], .69)
        flash = star(None, x, y, 2, 4.6, gold)
        for f, s in [(start+12, 0), (start+16, 1), (start+22, .58), (start+27, 0)]:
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
    scarlet = material('Lacquer', 'AB0D2B', .23)
    enamel = material('Honey', 'FFB537', .29, .45)
    setting = joint('Setting', location=(0, 11, 0))
    cross = joint('Three bars', setting)
    profile = [(-1.36, -11), (1.36, -11), (1.36, -7.16), (3.52, -8.16), (3.52, -5.67),
               (1.36, -4.67), (1.36, .12), (5.48, .12), (5.48, 3), (1.36, 3), (1.36, 6),
               (3.65, 6), (3.65, 8.46), (1.36, 8.46), (1.36, 11), (-1.36, 11), (-1.36, 8.46),
               (-3.65, 8.46), (-3.65, 6), (-1.36, 6), (-1.36, 3), (-5.48, 3), (-5.48, .12),
               (-1.36, .12), (-1.36, -3.4), (-3.52, -2.4), (-3.52, -4.9), (-1.36, -5.9)]
    medallion(cross, profile, -.93, 1.86, gold, .41)
    oval(cross, (0, 1.56, 1), (1.13, 1.13, .52), scarlet)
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
    for f, angle, egg_size, scale in [(0, 0, 0, 1), (7, -.12, 0, .92), (15, .31, .75, .85),
                                     (23, -.09, 1, .61), (30, .02, .97, .68), (43, 0, .97, .68),
                                     (52, -.22, .98, .73), (62, .08, .42, 1.02), (68, -.04, 0, .98), (74, 0, 0, 1)]:
        key(setting, f, rotation_euler=(0, 0, -angle*.53))
        key(egg, f, scale=(egg_size,)*3, rotation_euler=(0, f*.03, 0), location=(0, 0, -6*egg_size-.92))
        key(cross, f, scale=(scale,)*3, rotation_euler=(0, angle, 0))
    flash = star(setting, 0, 0, 1.75, 2.87, ivory)
    for f, x, y, size in [(9, 0, -8, 0), (18, 0, 1, 1.1), (27, .5, 4.8, .65), (34, 0, 8.1, 0),
                         (44, -3, 1, 0), (52, 1.4, 1.08, .86), (60, 5, 1.5, 0)]:
        key(flash, f, location=(x, y, 0), scale=(size, size, 1))


def lamp(name, position, power, color, size):
    light = link(bpy.data.lights.new(name, 'AREA'))
    light.location = position
    light.rotation_euler = (-Vector(position)).to_track_quat('-Z', 'Y').to_euler()
    light.data.energy, light.data.color, light.data.size = power, color, size


out, samples = sys.argv[-2:]
for shot, create in zip(PLATES, (bat, hat, fireworks, pascha, crystal), strict=True):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    scene = bpy.context.scene
    left, bottom, w, h, _, count, _ = PLATES[shot]
    scene.camera = link(bpy.data.cameras.new('Miniature'))
    scene.camera.location = (left+w/2, bottom+h/2, 120)
    scene.camera.data.type = 'ORTHO'
    scene.camera.data.ortho_scale = max(w, h)
    scene.world = bpy.data.worlds.new('Studio')
    scene.world.color = (.29, .31, .42)
    lamp('Softbox', (-24, 48, 72), 17450, (1, .91, .86), 52)
    lamp('Bounce', (53, 15, 45), 9700, (.72, .85, 1), 35)
    lamp('Rim', (-3, 35, -27), 8200, (1, .64, .45), 26)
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
    gold = material('Gilt', 'FFB637', .25, .42, .43)
    ivory = material('Porcelain', 'FFFBF3', .33, .05, .29)
    update = create()
    for frame in range(count):
        scene.frame_set(frame)
        if update:
            update()
        scene.render.filepath = str(Path(out) / f'{shot}-{frame}.png')
        bpy.ops.render.render(write_still=True)
