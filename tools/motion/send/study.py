import json
from math import cos, pi, sin
from pathlib import Path
import sys


WIDTH, HEIGHT, DENSITY = 84, 6, 3
FRAMES, COLUMNS = 12, 4
FPS, TRAVEL_MS = 60, 195
DOWN, UP = 18, 26
PRESS = .90


def scene(output):
    import bpy
    from mathutils import Vector

    bpy.ops.wm.read_factory_settings(use_empty=True)
    stage = bpy.context.scene

    def link(data):
        obj = bpy.data.objects.new(data.name, data)
        stage.collection.objects.link(obj)
        return obj

    stage.camera = link(bpy.data.cameras.new('Lip'))
    stage.camera.location = (0, -HEIGHT / 2, 100)
    stage.camera.data.type = 'ORTHO'
    stage.camera.data.ortho_scale = WIDTH
    stage.world = bpy.data.worlds.new('Black wrap')
    stage.world.node_tree.nodes['Background'].inputs['Strength'].default_value = 0
    stage.render.engine = 'CYCLES'
    stage.cycles.device = 'CPU'
    stage.cycles.seed = 31
    stage.cycles.samples = 32
    stage.cycles.use_denoising = False
    stage.cycles.use_adaptive_sampling = False
    stage.cycles.max_bounces = 2
    stage.render.use_persistent_data = True
    stage.render.film_transparent = True
    stage.render.image_settings.file_format = 'PNG'
    stage.render.image_settings.color_mode = 'RGBA'
    stage.render.resolution_percentage = 100
    stage.render.resolution_x = WIDTH * 8
    stage.render.resolution_y = HEIGHT * 8
    stage.render.fps = FPS
    stage.view_settings.view_transform = 'Standard'

    foil = bpy.data.materials.new('Polished edge')
    inputs = foil.node_tree.nodes['Principled BSDF'].inputs
    inputs['Base Color'].default_value = (.77, .77, .77, 1)
    inputs['Metallic'].default_value = .88
    inputs['Roughness'].default_value = .27
    vertices, faces = [], []
    for i in range(129):
        u = (i - 64) / 64
        r = 1.55 * (1 - u**6)
        for j in range(33):
            a = (j - 16) * pi / 32
            k = len(vertices)
            vertices.append((u * 41, r * (sin(a) - 1), r * cos(a)))
            if i and j:
                faces.append((k-34, k-1, k, k-33))
    lip = bpy.data.meshes.new('Rolled bevel')
    lip.from_pydata(vertices, [], faces)
    lip.materials.append(foil)
    for p in lip.polygons:
        p.use_smooth = True
    link(lip)

    for name, width, height, power, delay, y, z in (
        ('Silk', 26, 13, 920, 1.1, 2, 12), ('Key', 13, 7, 2050, 0, 4, 8), ('Glint', 3, 3, 440, -.55, 8, 6),
    ):
        lamp = link(bpy.data.lights.new(name, 'AREA'))
        lamp.data.shape = 'RECTANGLE'
        lamp.data.size, lamp.data.size_y = width, height
        lamp.rotation_euler = Vector((0, -1.5-y, -z)).to_track_quat('-Z', 'Y').to_euler()
        for frame, x, exposure in ((0, -26, 0), (2, -18, .64), (4, -5, 1), (7, 15, .55), (11, 28, 0)):
            lamp.location = x, y, z
            lamp.data.energy = power * exposure
            t = frame+delay if exposure else frame
            lamp.keyframe_insert('location', frame=t)
            lamp.data.keyframe_insert('energy', frame=t)

    face = bpy.data.objects.new('Native face', None)
    stage.collection.objects.link(face)
    for frame, size in ((DOWN, 1), (DOWN+5, PRESS), (UP, PRESS), (UP+6, 1)):
        face.scale.x = size
        face.keyframe_insert('scale', index=0, frame=frame)
    data = face.animation_data
    curve = data.action.layers[0].strips[0].channelbag(data.action_slot).fcurves[0]
    for a, b in ((0, 1), (2, 3)):
        start, end = curve.keyframe_points[a], curve.keyframe_points[b]
        start.handle_right_type = end.handle_left_type = 'FREE'
        x, y = start.co
        dx, dy = end.co - start.co
        start.handle_right = x+.21*dx, y+.48*dy
        end.handle_left = x+.28*dx, y+dy
    (output / 'press.json').write_text(json.dumps([curve.evaluate(t) for t in range(UP+7)]))
    for frame in range(FRAMES):
        stage.frame_set(frame)
        stage.render.filepath = str(output / f'light-{frame}.png')
        bpy.ops.render.render(write_still=True)


def atlas(output):
    from PIL import Image, ImageChops, ImageFilter

    w, h = WIDTH*DENSITY, HEIGHT*DENSITY
    alpha = Image.new('L', (w*COLUMNS, h*(FRAMES//COLUMNS)))
    for index in range(FRAMES):
        with Image.open(output / f'light-{index}.png') as image:
            mask = ImageChops.multiply(image.getchannel('R'), image.getchannel('A'))
        mask = mask.resize((w, h), Image.Resampling.LANCZOS)
        veil = mask.filter(ImageFilter.GaussianBlur(1.05*DENSITY))
        exposure = sin(pi/2 * min(1, index/2.5, (FRAMES-1-index)/4))
        light = Image.blend(mask, veil, .26).point(lambda value: round(value*exposure))
        alpha.paste(light, ((index % COLUMNS)*w, (index // COLUMNS)*h))
    sheet = Image.new('RGBA', alpha.size, 'white')
    sheet.putalpha(alpha)
    sheet.save(output / 'send_handoff.webp', lossless=True, method=6)


def travel(t):
    lo, hi = 0., 1.
    for _ in range(20):
        s = (lo+hi)/2
        if (.6*(1-s) + s)*s*s < t:
            lo = s
        else:
            hi = s
    return (3 - 2*s)*s*s


def proof(output):
    from functools import lru_cache
    import os
    import subprocess
    from PIL import Image, ImageDraw, ImageFont, ImageOps

    s = DENSITY
    press = json.loads((output / 'press.json').read_text())
    with Image.open(output / 'send_handoff.webp') as atlas:
        masks = []
        for i in range(FRAMES):
            x, y = (i % COLUMNS)*WIDTH*s, (i // COLUMNS)*HEIGHT*s
            masks.append(atlas.crop((x, y, x+WIDTH*s, y+HEIGHT*s)).getchannel('A'))
    night = '#0b1114', '#283638', '#1d4855', '#f3f7f8', '#b7cace', '#94d4df'
    day = '#eef5f7', '#d7e5ea', '#b3dfe9', '#142729', '#355b65', '#006779'
    bg, _, _, ink, muted, accent = night

    @lru_cache(maxsize=24)
    def font(px, style):
        return ImageFont.truetype(f"{os.environ['MOTD_MOTION_FONT_DIR']}/DejaVuSans{style}.ttf", px)

    def card(frame, rate):
        image = Image.new('RGB', (1080, 1440), bg)
        d = ImageDraw.Draw(image)

        def label(x, y, value, size, color, style='', anchor='lm'):
            d.text((round(x*s), round(y*s)), value, color, font(round(size*s), style), anchor)

        def box(x, y, w, h, r, color):
            d.rounded_rectangle((round(x*s), round(y*s), round((x+w)*s), round((y+h)*s)), round(r*s), color)

        label(12, 14, 'MOTD    /    BLENDER STUDY', 8, muted, 'Mono-Bold')
        label(348, 14, '195 ms   /   60 fps', 8, muted, 'Mono', 'rm')
        label(12, 36, 'Send   /   Fold light', 20, ink, '-Bold')
        label(348, 36, rate, 16, accent, '-Bold', 'rm')
        for n, (heading, start, draft) in enumerate((('LOCAL ACCEPTANCE', UP, 'Meet at six?'),
                                                      ('QUEUED    /    RTL', UP+12, '18:45'),
                                                      ('REJECTED', None, 'Meet at six?'))):
            rtl = n == 1
            base, dock, fill, fg, quiet, primary = day if rtl else night
            y = 55 + n*132
            box(0, y, 360, 132, 0, base)
            label(12, y+12, heading, 8, primary, 'Mono-Bold')
            submitted = frame >= UP and (start is not None or frame < 32)
            arrived = start is not None and frame >= start
            phase = ('Press' if DOWN <= frame < UP else 'Pending' if arrived else 'Submitting' if submitted
                     else 'Draft restored' if frame >= UP else 'Draft')
            label(348, y+12, phase, 8, quiet, 'Mono', 'rm')
            cy = y+99
            box(8, cy-24, 344, 48, 24, dock)
            plus = 328 if rtl else 32
            box(plus-7, cy-1, 14, 2, .5, fg)
            box(plus-1, cy-7, 2, 14, .5, fg)
            t = min(1., (frame-start)*1000/(FPS*TRAVEL_MS)) if arrived else 1.
            f = travel(t)
            w, h = (124 if rtl else 182), 40
            scale = .84 + .16*f
            top = cy - 53*f - h*scale/2
            if not arrived or top+h*scale <= cy-24:
                label(302 if rtl else 58, cy, 'Message' if submitted else draft, 15,
                      quiet if submitted else fg, anchor='rm' if rtl else 'lm')
                if submitted:
                    box(301 if rtl else 57, cy-11, 1.5, 22, .5, primary)
            cx, sign = (32, -1) if rtl else (328, 1)
            size = 1 if submitted or frame >= len(press) else press[frame]
            if not submitted:
                box(cx-22*size, cy-22*size, 44*size, 44*size, 22*size, primary)
            d.polygon([(round((cx+x*sign*size)*s), round((cy+v*size)*s))
                       for x, v in ((-10, -9), (11, 0), (-10, 9), (-10, 2), (5, 0), (-10, -2))],
                      quiet if submitted else base)
            if arrived:
                x = 68 + (348-w-68)*f
                if rtl:
                    x = 360-x-w*scale
                bubble = Image.new('RGBA', (w*s, h*s))
                d = ImageDraw.Draw(bubble)
                box(0, 0, w, h, 16, fill)
                label(w-12 if rtl else 12, 20, draft, 14, fg, anchor='rm' if rtl else 'lm')
                label(10 if rtl else w-10, 23, '6:21', 10, quiet, anchor='lm' if rtl else 'rm')
                status = 45 if rtl else w-45
                d.arc(((status-5)*s, 18*s, (status+5)*s, 28*s), frame*6, frame*6+240, primary, 4)
                if t < 1:
                    mask = masks[int(t*FRAMES)]
                    if rtl:
                        mask = ImageOps.mirror(mask)
                    x0 = (w*s-mask.width)//2
                    bubble.paste(primary, (x0, 0, x0+mask.width, mask.height), mask)
                bubble = bubble.resize((round(w*s*scale), round(h*s*scale)), Image.Resampling.LANCZOS)
                image.paste(bubble, (round(x*s), round(top*s)), bubble)
                d = ImageDraw.Draw(image)
        label(180, 465, 'Synthetic 360 dp plates    /    No delivery signal', 8, muted, anchor='mm')
        return image

    options = ['ffmpeg', '-loglevel', 'error', '-nostdin', '-y']
    with subprocess.Popen([*options, '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-video_size', '1080x1440',
                           '-framerate', str(FPS), '-i', '-', '-c:v', 'libx264', '-threads', '4', '-crf', '14',
                           '-preset', 'fast', '-pix_fmt', 'yuv420p', '-movflags', '+faststart', output/'study.mp4'],
                          stdin=subprocess.PIPE) as encoder:
        for repeats, rate in ((1, '1×'), (4, '¼×')):
            for i in range(82):
                data = card(i, rate).tobytes()
                for _ in range(repeats if DOWN <= i < 53 else 1):
                    encoder.stdin.write(data)
    if encoder.returncode:
        raise RuntimeError('Could not encode send study')
    select = '+'.join(f'eq(n\\,{n})' for n in (10, 24, UP, UP+4, UP+16, 59))
    subprocess.run([*options, '-i', output/'study.mp4', '-vf', f'select={select},scale=360:480,tile=6x1',
                    '-frames:v', '1', output/'strip.png'], check=True)


if __name__ == '__main__':
    if '--' in sys.argv:
        scene(Path(sys.argv[-1]))
    else:
        import subprocess
        from tempfile import TemporaryDirectory

        root = Path(__file__).resolve().parents[3] / 'build' / 'motion-studies' / 'send'
        root.mkdir(exist_ok=True, parents=True)
        with TemporaryDirectory(dir=root) as work:
            output = Path(work)
            subprocess.run(['blender', '--background', '--factory-startup', '--disable-autoexec', '--offline-mode',
                            '--threads', '4', '--python-exit-code', '1', '--python', __file__, '--', output], check=True)
            atlas(output)
            proof(output)
            for name in ('send_handoff.webp', 'study.mp4', 'strip.png', 'press.json'):
                (output / name).replace(root / name)
