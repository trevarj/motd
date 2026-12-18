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
POSES = (1, .81, .48, .17, 0)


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
    scene.cycles.samples = 12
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
    for name, pos, watts, size in [('Window', (35, 44, 58), 15700, 50), ('Rim', (93, -20, 12), 1600, 19)]:
        lamp = link(bpy.data.lights.new(name, 'AREA'), pos)
        lamp.rotation_euler = (Vector((LENGTH / 2, 0, 0)) - lamp.location).to_track_quat('-Z', 'Y').to_euler()
        lamp.data.energy = watts
        lamp.data.size = size
    paper = bpy.data.materials.new('Cotton rag')
    paper.use_nodes = True
    sockets = paper.node_tree.nodes['Principled BSDF'].inputs
    sockets['Roughness'].default_value = .86
    sockets['Base Color'].default_value = (.77, .77, .77, 1)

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

        def surface(lift):
            for x, gap, width, rough in sections:
                opening = lift * min(1, max(0, (x - 26) / 37))
                y = .095 * sin(x * .36) + side * opening * gap
                thick = width * lift + (1 - lift) * .54
                for u, z in ((0, 0), (.19, .45), (.8, .26), (1, -.16)):
                    fiber = rough * opening * (.16 if u in (0, 1) else .055)
                    yield (x + .22 * rough * opening * u, y + side * u * thick + fiber,
                           z * thick + opening * (.45 * gap + .11 * rough) + .05 * side)

        mesh = bpy.data.meshes.new('Deckle')
        faces = [(i, i + 4, i + 5, i + 1) for i in range(4 * (len(sections) - 1)) if i % 4 != 3]
        mesh.from_pydata(list(surface(0)), [], faces)
        mesh.materials.append(paper)
        lip = link(mesh, (0, 0, 0))
        lip.shape_key_add(name='Pressed')
        key = lip.shape_key_add(name='Torn')
        key.data.foreach_set('co', [n for xyz in surface(1) for n in xyz])
        for frame, amount in enumerate(POSES):
            key.value = amount
            key.keyframe_insert('value', frame=frame)

    edge(1, [(-1, 0, .39), (21, 0, .49), (46, .06, .69), (54, .26, .85), (60, .04, .68),
             (69, .04, .81), (75, .41, 1.3), (77, .22, 1.87), (81, .08, .9), (84, 1.31, 1.84),
             (85, .84, 1.64), (89, .54, 1.6), (90, 1.52, .43), (92, .78, 1.34), (95, 1.69, .03)])
    edge(-1, [(-1, 0, .39), (19, .01, .5), (45, 0, .58), (53, .13, .63), (60, .05, .57),
              (70, .11, 1.17), (74, .6, .95), (79, .33, .77), (83, .39, 1.51),
              (85, .94, 1.77), (88, .45, .71), (92, 1.77, .09)])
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
            matte = ImageChops.multiply(image.getchannel('A'), image.convert('L').point(lambda v: 12 + v * 1.34))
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

    def pane(width, colors, state, f):
        bg, ink, muted, accent, dock, rule = colors
        plate = Image.new('RGB', (width * S, 170 * S), bg)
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
        if not resolved:
            if w > usable:
                split = max(i for i, c in enumerate(label) if c == ' ' and d.textlength(label[:i], font=font(11)) <= usable)
                label = label[:split] + '\n' + label[split+1:]
            x = max(24*S, (width*S-w-gap)//2)
            if loading:
                d.arc((x+4*S, y-6*S, x+16*S, y+6*S), f*6, f*6+222, fill=muted, width=4)
            d.multiline_text((x+gap, y), label, font=font(11), anchor='lm', fill=muted, spacing=3*S)
        rail = max(0, (usable-w)//2)
        if not rail:
            return plate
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

    def frame(state, f, speed):
        card = Image.new('RGB', (624*S, 206*S), '#0a1114')
        d = ImageDraw.Draw(card)
        d.text((8*S, 17*S), f'History Seam Repair    /    {state}', font=font(13, True), fill=dark[1], anchor='lm')
        d.text((616*S, 17*S), f'Synthetic  •  360 / 248 dp    {speed}', font=font(11), fill=dark[2], anchor='rm')
        card.paste(pane(360, dark, state, f), (0, 36*S))
        card.paste(pane(248, light, state, f), (376*S, 36*S))
        return card

    movie = OUT / 'study.mp4'
    with subprocess.Popen(['ffmpeg', '-y', '-nostdin', '-v', 'error', '-f', 'rawvideo', '-pix_fmt', 'rgb24',
                           '-s', f'{624*S}x{206*S}', '-r', '60', '-i', '-', '-c:v', 'libx264', '-threads', '4',
                           '-preset', 'veryfast', '-crf', '14', '-pix_fmt', 'yuv420p', '-movflags', '+faststart', str(movie)],
                          stdin=subprocess.PIPE) as encoder:
        for label, count, repeats in [('Idle', 48, 1), ('Filling', 60, 1), ('Failed', 60, 1), ('Filling', 54, 1),
                                      ('Repaired', 52, 1), ('Filling', 8, 4), ('Repaired', 18, 4), ('Expired', 60, 1)]:
            pixels = None
            for i in range(count):
                if pixels is None or label == 'Filling' or (label == 'Repaired' and i <= 11):
                    pixels = frame(label, i, '1×' if repeats == 1 else '¼×').tobytes()
                for _ in range(repeats):
                    encoder.stdin.write(pixels)
        encoder.stdin.close()
    if encoder.returncode:
        raise SystemExit(encoder.returncode)
    samples = [20, 82, 148, 222, 227, 238, 400]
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
