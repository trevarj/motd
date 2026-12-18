from functools import lru_cache
from pathlib import Path
import os
import shutil
import subprocess
import sys

from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageFont, ImageOps


root = Path(__file__).resolve().parents[3]
out = root / 'build/motion-studies/caret'
out.mkdir(parents=True, exist_ok=True)
styles = ('Classic', 'Motion Blur', 'Blaze', 'Lightning', 'Railgun', 'Torpedo', 'Pixiedust')
width, height = 1080, 1800
em = 64
caret = 6
field = 676


def filename(name):
    return name.lower().replace(' ', '_')


def finish_atlas(name):
    src = Image.open(out / (name + '.png'))
    atlas = Image.new('RGBA', (src.width//2, src.height//2))
    count = src.height//96
    def coverage(x, y):
        r = abs(y-47.5)
        strength = .32 + .68*min(1, max(0, (r-12)/8))
        feather = min(1, x/12, (127-x)/6, max(0, (35-r)/7))
        return round(255*strength*feather)

    field_mask = Image.new('L', (128, 96))
    field_mask.putdata([coverage(x, y) for y in range(96) for x in range(128)])
    for i in range(count):
        x = i%2*256
        y = i//2*192
        tile = src.crop((x, y, x+256, y+192)).resize((128, 96), Image.Resampling.LANCZOS)
        speed = max(0, 1-3*i/count)
        if speed:
            ink = tile.convert('RGBa')
            shutter = Image.new('RGBa', tile.size)
            shutter.paste(ink, (-4, 0))
            for offset, weight in ((-2, .58), (-1, .46)):
                sample = Image.new('RGBa', tile.size)
                sample.paste(ink, (offset, 0))
                shutter = Image.blend(shutter, sample, weight)
            tile = Image.blend(ink, shutter, .44*speed).convert('RGBA')
        strength = .82 + .18*min(1, i/2)
        if name == 'lightning':
            strength = (.86, 1, .93, .67, .72, 1, .94, .86, .74, .62)[i]
        alpha = ImageChops.multiply(tile.getchannel('A'), field_mask)
        tile.putalpha(alpha.point(lambda c: round(c*strength)))
        atlas.paste(tile, (x//2, y//2))
    atlas.save(out / (name + '.webp'), lossless=True, method=6)


def export():
    assets = root / 'app/src/main/resources/caret'
    assets.mkdir(parents=True, exist_ok=True)
    for title in styles:
        name = filename(title)
        if title in styles[:2]:
            shutil.copyfile(out / (name + '.bin'), assets / (name + '.bin'))
        if title == 'Classic':
            continue
        if title == 'Motion Blur':
            shutter = Image.open(out / 'shutter.png')
            mask = ImageChops.multiply(shutter.getchannel('A'), shutter.convert('L'))
            mask = mask.filter(ImageFilter.GaussianBlur(3)).resize((96, 96), Image.Resampling.LANCZOS)
            image = Image.new('RGBA', mask.size, 'white')
            image.putalpha(mask)
            image.save(out / (name + '.webp'), lossless=True, method=6)
        else:
            finish_atlas(name)
        shutil.copyfile(out / (name + '.webp'), assets / (name + '.webp'))


@lru_cache(maxsize=12)
def font(size, variant=''):
    return ImageFont.truetype(f"{os.environ['MOTD_MOTION_FONT_DIR']}/DejaVuSans{variant}.ttf", size)


@lru_cache(maxsize=32)
def lines(text):
    first = text
    second = ''
    if font(46).getlength(first) > field-caret:
        first, second = first.rsplit(' ', 1)
    x = round(font(46).getlength(second or first)) + caret//2
    y = em//2 + (em if second else 0)
    return first, second, x, y


def edits():
    text = 'Meet me by'
    yield -60, text
    for frame, c in zip((10, 17, 20, 25, 30, 34, 39, 43, 46), ' the lake'):
        text += c
        yield frame, text
    text = text[:-5]
    yield 60, text
    for frame, c in zip((74, 81, 86, 89, 94, 98, 102, 109, 113, 119, 124, 129, 133, 139, 143, 149),
                        ' river at sunset'):
        text += c
        yield frame, text
    yield 156, text + '?'
    yield 161, text
    yield 165, text + '!'


moves = []
for i, (frame, text) in enumerate(edits()):
    first, second, x, y = lines(text)
    if i == 0:
        px, py = x, y
    moves.append((frame, text, x, y, px, py))
    px, py = x, y


@lru_cache(maxsize=7)
def sheet(title):
    return Image.open(out / (filename(title) + '.webp'))


@lru_cache(maxsize=2)
def curve(title):
    return (out / (filename(title) + '.bin')).read_bytes()


def sample(title, age):
    data = curve(title)
    index = min(age*4*3, len(data)-3)
    return tuple(c/255 for c in data[index:index+3])


def follower(trail, title, frame, history, tint):
    _, _, _, _, px, py = history[0]
    for k, (born, _, x, y, _, source_y) in enumerate(history):
        if source_y != y:
            if k == len(history)-1:
                return
            px, py = x, y
            continue
        age = (history[k+1][0] if k+1 < len(history) else frame) - born
        progress, stretch, opacity = sample(title, age)
        dx, dy = x-px, y-py
        px += dx*progress
        py += dy*progress
    if opacity == 0:
        return
    if title == 'Classic':
        root = x + (caret/2 if dx < 0 else -caret/2)
        reach = -max(-.82*em, min(.82*em, dx)) * (1-progress + .32*stretch)
        half = em*(.28 + .12*stretch)
        tip = min(abs(reach)*.35, em*.09)
        points = []
        for a, b, c in (((0, -half), (.25, -tip), (.85, -tip)),
                        ((.85, -tip), (1.15, 0), (.85, tip)),
                        ((.85, tip), (.25, tip), (0, half))):
            for i in range(9):
                t = i/8
                u, v = ((1-t)**2*lo + 2*t*(1-t)*mid + t*t*hi for lo, mid, hi in zip(a, b, c))
                points.append((root + reach*u, y + v))
        ImageDraw.Draw(trail).polygon(points, tint + f'{round(255*opacity):02x}')
    else:
        length = caret + min(abs(dx), 1.25*em)*stretch
        h = em + min(abs(dy), .5*em)*stretch
        mask = sheet(title).getchannel('A').resize((round(length), round(h)), Image.Resampling.BILINEAR)
        if dx < 0:
            mask = ImageOps.mirror(mask)
        ribbon = Image.new('RGBA', mask.size, tint)
        ribbon.putalpha(mask.point(lambda a: round(a*opacity)))
        trail.alpha_composite(ribbon, (round(px - (length-caret/2 if dx >= 0 else caret/2)), round(py-h/2)))


def bursts(trail, title, frame, history):
    atlas = sheet(title)
    active = history[-4:]
    for i in range(len(active)-1, 0, -1):
        _, _, x, y, px, py = active[i]
        _, _, _, _, ox, oy = active[i-1]
        if (x-px)*(px-ox) + (y-py)*(py-oy) < 0:
            active = active[i:]
            break
    for i, (born, _, x, y, px, py) in enumerate(active):
        ordinal = len(active) - 1 - i
        age = frame - born
        if age >= atlas.height//48:
            continue
        u, v = age%2*128, age//2*96
        pose = atlas.crop((u, v, u+128, v+96))
        dx, dy = x-px, y-py
        length = (dx*dx + dy*dy)**.5
        if length == 0:
            continue
        width = max(1.05*em, min(2.95*em, length + .62*em))
        shift = width/2
        center = (x - dx/length*shift, y - dy/length*shift)
        pose = pose.resize((round(width), round(em*1.5)), Image.Resampling.BILINEAR)
        if dx < 0:
            pose = ImageOps.mirror(pose)
        if dy:
            from math import atan, degrees
            pose = pose.rotate(-degrees(atan(dy/dx)), expand=True, resample=Image.Resampling.BILINEAR)
        elapsed = age/(atlas.height//48)
        alpha = .9*.68**ordinal*(1-elapsed)*(1-.3*elapsed)
        pose.putalpha(pose.getchannel('A').point(lambda a: round(a*alpha)))
        trail.alpha_composite(pose, (round(center[0]-pose.width/2), round(center[1]-pose.height/2)))


def plate(frame, slow=False):
    history = [move for move in moves if move[0] <= frame]
    _, text, x, y, _, _ = history[-1]
    first, second, _, _ = lines(text)
    if second:
        history = [move for move in history if lines(move[1])[1]]
    phase = 'Type'
    for start, label in ((60, 'Delete'), (74, 'Retype'), (143, 'Wrap'), (156, 'Correct'), (195, 'Hold')):
        if frame >= start:
            phase = label
    base, dock, ink, tint = '#0c1416', '#283638', '#edf5f5', '#93d4df'
    image = Image.new('RGB', (width, height), base)
    d = ImageDraw.Draw(image)
    d.text((32, 54), 'Typing trails', fill=ink, font=font(48, '-Bold'), anchor='lm')
    d.text((1048, 54), f'{phase}   /   {"0.25" if slow else "1"}×', fill=tint, font=font(36), anchor='rm')
    d.text((32, 112), 'Blender   /   synthetic composer   /   60 fps', fill='#a0b7bc', font=font(28), anchor='lm')
    for i, title in enumerate(styles):
        top = 160 + i*232
        center = top + 134
        d.text((43, top+15), title, fill=tint, font=font(32, '-Bold'), anchor='lm')
        side = 84 if second else 71
        d.rounded_rectangle((24, center-side, 1056, center+side), 70, fill=dock)
        d.line((72, center, 108, center), ink, 5)
        d.line((90, center-18, 90, center+18), ink, 5)
        d.ellipse((914, center-61, 1036, center+61), tint)
        d.polygon([(947, center-26), (1006, center), (947, center+26), (947, center+6),
                   (983, center), (947, center-6)], fill=base)
        d.rounded_rectangle((853, center-28, 877, center+9), 12, fill=ink)
        d.arc((844, center-21, 886, center+21), 0, 180, ink, 5)
        d.line((865, center+21, 865, center+31), ink, 5)
        h = em*(2 if second else 1)
        line_top = center - h//2
        d.text((145, line_top + em//2), first, fill=ink, font=font(46), anchor='lm')
        if second:
            d.text((145, line_top + 3*em//2), second, fill=ink, font=font(46), anchor='lm')
        trail = Image.new('RGBA', (field, h))
        if title in styles[:2]:
            follower(trail, title, frame, history, tint)
        else:
            bursts(trail, title, frame, history)
        image.paste(trail, (145, line_top), trail)
        d.rectangle((145+x-3, line_top+y-32, 145+x+2, line_top+y+31), tint)
    return image


def reel():
    movie = out / 'caret.mp4'
    ff = ['ffmpeg', '-y', '-v', 'error']
    with subprocess.Popen([*ff, '-f', 'rawvideo', '-pixel_format', 'rgb24', '-video_size', f'{width}x{height}',
                           '-framerate', '60', '-i', '-', '-c:v', 'libx264', '-threads', '4', '-crf', '14',
                           '-preset', 'veryfast', '-pix_fmt', 'yuv420p', '-movflags', '+faststart', movie],
                          stdin=subprocess.PIPE) as encoder:
        for start, end, repeat in ((0, 219, 1), (54, 80, 4), (139, 170, 4)):
            for i in range(start, end):
                frame = plate(i, repeat > 1).tobytes()
                for _ in range(repeat):
                    encoder.stdin.write(frame)
    if encoder.returncode:
        raise SystemExit(encoder.returncode)
    selected = (27, 61, 144)
    pick = '+'.join(f'eq(n\\,{n})' for n in selected)
    subprocess.run([*ff, '-i', movie, '-vf', f'select={pick},scale=540:900:flags=lanczos,tile=3x1',
                    '-frames:v', '1', '-update', '1', out / 'contact.png'], check=True)


if '--reuse-render' not in sys.argv:
    subprocess.run(['blender', '--background', '--factory-startup', '--disable-autoexec', '-t', '4',
                    '--python-exit-code', '1', '--python', Path(__file__).with_name('scene.py'), '--', out], check=True)
    export()
reel()
