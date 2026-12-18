import os
from functools import lru_cache
from math import sin
from pathlib import Path
from random import Random
import subprocess
import sys
import tempfile


OUT = Path(__file__).resolve().parents[3] / 'build/motion-studies/seam'
LENGTH, HEIGHT, SCALE = 96, 8, 4
POSES = (1, .71, .31, .076, 0)


def sculpt(folder):
    import bpy
    from mathutils import Vector

    bpy.ops.wm.read_factory_settings(use_empty=True)
    scene = bpy.context.scene

    def link(data, location):
        obj = bpy.data.objects.new(data.name, data)
        scene.collection.objects.link(obj)
        obj.location = location
        return obj

    scene.camera = link(bpy.data.cameras.new('Paper'), (LENGTH / 2, 0, 100))
    scene.camera.data.type = 'ORTHO'
    scene.camera.data.ortho_scale = LENGTH
    scene.render.engine = 'CYCLES'
    scene.cycles.device = 'CPU'
    scene.cycles.samples = 24
    scene.cycles.seed = 13
    scene.cycles.use_denoising = False
    scene.cycles.use_adaptive_sampling = False
    scene.cycles.max_bounces = 2
    scene.render.use_persistent_data = True
    scene.render.film_transparent = True
    scene.render.image_settings.file_format = 'PNG'
    scene.render.image_settings.color_mode = 'RGBA'
    scene.render.resolution_percentage = 100
    scene.render.resolution_x = LENGTH * 10
    scene.render.resolution_y = HEIGHT * 10
    scene.render.fps = 60
    scene.view_settings.view_transform = 'Standard'
    scene.world = bpy.data.worlds.new('Bounce')
    scene.world.color = (.19,) * 3
    for name, pos, watts, width, height in [('Window', (42, 43, 62), 19500, 93, 34), ('Strip', (81, -18, 18), 2050, 32, 9)]:
        lamp = link(bpy.data.lights.new(name, 'AREA'), pos)
        lamp.rotation_euler = (Vector((pos[0], 0, 0)) - lamp.location).to_track_quat('-Z', 'Y').to_euler()
        lamp.data.shape = 'RECTANGLE'
        lamp.data.energy = watts
        lamp.data.size, lamp.data.size_y = width, height
    paper = bpy.data.materials.new('Cotton rag')
    paper.use_nodes = True
    sockets = paper.node_tree.nodes['Principled BSDF'].inputs
    sockets['Roughness'].default_value = .61
    sockets['Base Color'].default_value = (.69, .69, .69, 1)

    def edge(side, profile):
        rand = Random(23 + side)
        sections = []
        for (x0, gap0, w0), (x1, gap1, w1) in zip(profile, profile[1:]):
            count = round((x1 - x0) * 2.8)
            for i in range(count):
                t = i / count
                x = x0 + (x1 - x0) * t
                sections.append((x, gap0 + t * (gap1 - gap0), w0 + t * (w1 - w0), rand.uniform(-1, 1)))
        sections.append((*profile[-1], 0))

        shoulder = ((0, 0), (.13, .12), (.34, .18), (.64, .13), (.87, .04), (1, -.09))

        def surface(lift):
            for x, gap, width, rough in sections:
                opening = lift * min(1, max(0, (x - 46) / 32))
                y = .04 * sin(x * .31) + side * opening * gap
                thick = width * lift + (1 - lift) * .43
                for u, z in shoulder:
                    fiber = rough * opening * (.095 if u in (0, 1) else .035)
                    yield (x + .16 * rough * opening * u, y + side * u * thick + fiber,
                           z * thick + opening * (.46 * gap + .055 * rough - .45 * u) + .04 * side)

        mesh = bpy.data.meshes.new('Deckle')
        stride = len(shoulder)
        faces = [(i, i+stride, i+stride+1, i+1)[::side] for i in range(stride * (len(sections)-1)) if (i+1) % stride]
        mesh.from_pydata(list(surface(0)), [], faces)
        for face in mesh.polygons:
            face.use_smooth = True
        mesh.materials.append(paper)
        lip = link(mesh, (0, 0, 0))
        lip.shape_key_add(name='Pressed')
        key = lip.shape_key_add(name='Torn')
        key.data.foreach_set('co', [n for xyz in surface(1) for n in xyz])
        for frame, amount in enumerate(POSES):
            key.value = amount
            key.keyframe_insert('value', frame=frame)

    edge(1, [(-1, 0, .42), (45, 0, .45), (61, .04, .54), (68, .14, .72), (75, .31, .87),
             (80, .62, .83), (83, .78, 1.03), (86, 1.15, 1.16), (88, 1.17, .85),
             (90, 1.32, .94), (92, 1.48, .46), (95, 1.74, .03)])
    edge(-1, [(-1, 0, .42), (45, 0, .48), (61, .03, .57), (68, .12, .68), (75, .33, .71),
              (79, .41, 1.03), (83, .84, .93), (85, .95, .74), (88, 1.24, .8), (92, 1.52, .03)])
    for frame in range(len(POSES)):
        scene.frame_set(frame)
        scene.render.filepath = str(folder / f'{frame}.png')
        bpy.ops.render.render(write_still=True)


def bake(folder):
    from PIL import Image, ImageChops

    subprocess.run(['blender', '--background', '--factory-startup', '--disable-autoexec', '--offline-mode',
                    '--threads', '4', '--python-exit-code', '1', '--python', __file__, '--', str(folder)],
                   check=True, stdout=subprocess.DEVNULL)
    tile = (LENGTH * SCALE, HEIGHT * SCALE)
    atlas = Image.new('RGBA', (tile[0], tile[1] * len(POSES)), (255, 255, 255, 0))
    for frame in range(len(POSES)):
        with Image.open(folder / f'{frame}.png') as image:
            matte = ImageChops.multiply(image.getchannel('A'), image.convert('L').point(lambda v: 21 + v * 1.47))
            mask = matte.resize(tile, Image.Resampling.LANCZOS)
            atlas.paste('white', (0, tile[1] * frame, tile[0], tile[1] * (frame + 1)), mask)
    atlas.save(OUT / 'history_seam.webp', lossless=True, method=6)


def proof():
    from PIL import Image, ImageDraw, ImageFont

    labels = {'Idle': 'Tap to load older messages', 'Filling': 'Loading missing history…',
              'Failed': 'Couldn’t load missing history — tap to retry', 'Expired': 'Older messages unavailable from the server'}
    atlas = Image.open(OUT / 'history_seam.webp').getchannel('A')
    S = 3
    dark = ('#10191c', '#ecf5f6', '#b9c9cc', '#7cb5bd', '#243338', '#3b494d')
    light = ('#f8fafa', '#192629', '#3b484b', '#396d77', '#e3ecef', '#bdc8ca')

    @lru_cache(maxsize=8)
    def font(size, bold=False):
        face = 'DejaVuSans-Bold.ttf' if bold else 'DejaVuSans.ttf'
        return ImageFont.truetype(str(Path(os.environ['MOTD_MOTION_FONT_DIR']) / face), size * S)

    @lru_cache(maxsize=2)
    def wallpaper(width, colors):
        bg, _, _, _, _, rule = colors
        plate = Image.new('RGB', (width * S, 170 * S), bg)
        draw = ImageDraw.Draw(plate)
        for j in range(7):
            for i in range(-1, width//39 + 1):
                x, y = (39*i + 17*(j%2))*S, (2+27*j)*S
                draw.ellipse((x-8*S, y-8*S, x+8*S, y+8*S), outline=rule, width=S)
                draw.arc((x-13*S, y-4*S, x+13*S, y+5*S), -25, 218, fill=rule, width=S)
                draw.line([(x+dx*S, y+dy*S) for dx, dy in [(13, -7), (21, -7), (18, 0), (25, -2), (15, 10), (18, 3), (12, 4), (13, -7)]], rule, S)
        return plate

    def pane(width, colors, state, f):
        bg, ink, muted, accent, dock, rule = colors
        plate = wallpaper(width, colors).copy()
        d = ImageDraw.Draw(plate)

        def bubble(y, sender, line, stamp):
            d.rounded_rectangle((12*S, y*S, (width-26)*S, (y+46)*S), 12*S, dock)
            d.text((24*S, (y+14)*S), sender, font=font(11, True), fill=accent, anchor='lm')
            d.text((24*S, (y+31)*S), line, font=font(12), fill=ink, anchor='lm')
            d.text(((width-36)*S, (y+14)*S), stamp, font=font(9), fill=muted, anchor='rm')

        resolved = state == 'Repaired'
        loading = state in ('Filling', 'Repaired')
        bubble(12, 'Ada', 'Where shall we meet?', '11:36')
        if resolved:
            bubble(63, 'June', 'By the footbridge.', '11:54')
        bubble(114, 'Kai', 'See you there at noon.', '11:55')
        if resolved and f >= 11:
            return plate
        label = labels['Filling' if loading else state]
        gap = (24 if loading else 0)*S
        w = round(d.textlength(label, font=font(11)))
        usable = (width-48)*S-gap
        y = 86*S
        rail = max(0, (usable-w)//2)
        if not resolved:
            if w > usable:
                split = max(i for i, c in enumerate(label) if c == ' ' and d.textlength(label[:i], font=font(11)) <= usable)
                label = label[:split] + '\n' + label[split+1:]
            x = 24*S + rail
            half = (11+8*label.count('\n'))*S
            d.rounded_rectangle((x-8*S, y-half, (width-16)*S-rail, y+half), radius=10*S, fill=bg)
            if loading:
                d.arc((x+4*S, y-6*S, x+16*S, y+6*S), f*6, f*6+222, fill=muted, width=4)
            d.multiline_text((x+gap, y), label, font=font(11), anchor='lm', fill=muted, spacing=3*S)
        if not rail:
            return plate
        if not resolved:
            for x in (16*S, (width-16)*S-rail):
                d.line((x, y, x+rail, y), bg, width=2*S)
        if state in ('Idle', 'Filling', 'Repaired'):
            index = min(f//2, 4) if resolved else 0
            h = HEIGHT * SCALE
            a = atlas.crop((0, h*index, atlas.width, h*(index+1)))
            a = a.resize((max(rail, 52*S), (5 if resolved else HEIGHT)*S), Image.Resampling.BILINEAR)
            a = a.crop((a.width-rail, 0, a.width, a.height))
            opacity = .84 * (1-(f/11)**1.5 if resolved else 1)
            a = a.point(lambda v: v*opacity)
            top = 109*S if resolved else y-a.height//2
            plate.paste(accent, (16*S, top, 16*S+rail, top+a.height), a)
            x = (width-16)*S
            plate.paste(accent, (x-rail, top, x, top+a.height), a.transpose(Image.Transpose.FLIP_LEFT_RIGHT))
        else:
            d.line((16*S, y, 16*S+rail, y), rule)
            d.line(((width-16)*S-rail, y, (width-16)*S, y), rule)
        return plate

    def frame(state, f):
        card = Image.new('RGB', (624*S, 206*S), '#0a1114')
        d = ImageDraw.Draw(card)
        d.text((8*S, 17*S), f'History Seam Repair    /    {state}', font=font(13, True), fill=dark[1], anchor='lm')
        d.text((616*S, 17*S), 'Synthetic  •  360 / 248 dp    1×', font=font(11), fill=dark[2], anchor='rm')
        card.paste(pane(360, dark, state, f), (0, 36*S))
        card.paste(pane(248, light, state, f), (376*S, 36*S))
        return card

    movie = OUT / 'study.mp4'
    with subprocess.Popen(['ffmpeg', '-y', '-nostdin', '-v', 'error', '-f', 'rawvideo', '-pix_fmt', 'rgb24',
                           '-s', f'{624*S}x{206*S}', '-r', '60', '-i', '-', '-c:v', 'libx264', '-threads', '4',
                           '-preset', 'veryfast', '-crf', '14', '-pix_fmt', 'yuv420p', '-movflags', '+faststart', str(movie)],
                          stdin=subprocess.PIPE) as encoder:
        for label, count in [('Idle', 48), ('Filling', 60), ('Failed', 60), ('Filling', 54), ('Repaired', 156), ('Expired', 60)]:
            pixels = None
            for i in range(count):
                if pixels is None or label == 'Filling' or (label == 'Repaired' and i <= 11):
                    pixels = frame(label, i).tobytes()
                encoder.stdin.write(pixels)
        encoder.stdin.close()
    if encoder.returncode:
        raise SystemExit(encoder.returncode)
    samples = [20, 82, 148, 222, 226, 238, 400]
    choose = '+'.join(f'eq(n\\,{n})' for n in samples)
    subprocess.run(['ffmpeg', '-y', '-nostdin', '-v', 'error', '-i', str(movie), '-vf',
                    f'select={choose},scale=936:309:flags=lanczos,tile=1x{len(samples)}:padding=4',
                    '-frames:v', '1', str(OUT / 'strip.png')], check=True)


if '--' in sys.argv:
    sculpt(Path(sys.argv[-1]))
else:
    OUT.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as work:
        bake(Path(work))
    proof()
