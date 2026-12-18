from functools import lru_cache
from math import cos, pi, sin
from pathlib import Path
import os
import subprocess
import sys

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[3]
OUT = ROOT / 'build/motion-studies/archive'
OUT.mkdir(parents=True, exist_ok=True)
S = 3
W, H = 360*S, 148*S
ARM = 100
LATCH = ARM + 72
DARK = ('#0b0e14', '#f5f5f5', '#8e959e', '#e6b450', '#121418', '#242e1d')
LIGHT = ('#f8f9fa', '#171717', '#6e757c', '#ff8f40', '#f8f5f4', '#e7eed8')


def bake():
    plate = OUT / 'bevel.png'
    subprocess.run(['blender', '--background', '--factory-startup', '--disable-autoexec', '--offline-mode',
                    '--threads', '3', '--python-exit-code', '1', '--python', Path(__file__).with_name('bevel.py'),
                    '--', plate], check=True)
    width, height = 172, 24
    gray = Image.open(plate).convert('L').resize((width, height), Image.Resampling.BOX)
    mask = Image.new('RGBA', (width, height))
    for x in range(width):
        fade = max(0, min(1, (min(x, width-1-x)-2) / 15))
        weight = 255 * fade**2 * (3 - 2*fade)
        flat = sum(gray.getpixel((x, y)) for y in range(8))/8
        for y in range(8, height):
            value = gray.getpixel((x, y)) - flat
            span = 40 if value > 0 else 76
            alpha = round(weight * min(1, max(0, abs(value)-2)/span))
            tone = 255 if value > 0 else 0
            mask.putpixel((x, y), (tone, tone, tone, alpha))
    target = ROOT / 'app/src/main/res/drawable-nodpi/archive_shelf.webp' if '--export' in sys.argv else OUT / 'archive_shelf.webp'
    mask.save(target, lossless=True, method=6)
    return Image.open(target)


@lru_cache(maxsize=24)
def font(size, style=''):
    return ImageFont.truetype(f"{os.environ['MOTD_MOTION_FONT_DIR']}/DejaVuSans{style}.ttf", size)


def text(d, x, y, label, size, ink, anchor='lm', style=''):
    d.text((round(x), round(y)), label, fill=ink, font=font(round(size), style), anchor=anchor)


def mix(a, b, t):
    return Image.blend(Image.new('RGB', (1, 1), a), Image.new('RGB', (1, 1), b), t).getpixel((0, 0))


def bounds(x, y, w, h):
    return x*S, y*S, (x+w)*S-1, (y+h)*S-1


@lru_cache
def chats(palette):
    bg, ink, quiet, primary, unread, _ = palette
    image = Image.new('RGB', (W, H), bg)
    d = ImageDraw.Draw(image)
    for i, (name, preview, stamp, hue) in enumerate([('Iris', 'Meet by the lake?', '6:21', '#346675'),
                                                   ('Aster', 'On my way', '6:12', '#696291')]):
        y = 2+72*i
        d.rounded_rectangle(bounds(8, y, 344, 68), 16*S, bg if i else unread)
        d.ellipse(bounds(20, y+10, 48, 48), hue)
        text(d, 44*S, (y+34)*S, name[0], 20*S, '#f5f5f5', 'mm', '-Bold')
        text(d, 80*S, (y+23)*S, name, 16*S, ink, style='' if i else '-Bold')
        text(d, 80*S, (y+46)*S, preview, 14*S, quiet)
        text(d, 340*S, (y+23)*S, stamp, 11*S, quiet, 'rm')
        if not i:
            d.ellipse(bounds(320, y+36, 20, 20), primary)
            text(d, 330*S, (y+46)*S, '2', 12*S, '#251600', 'mm', '-Bold')
    return image


@lru_cache(maxsize=16)
def archive_badge(pop):
    unit = S * 3
    c = 30 * unit
    badge = Image.new('L', (2*c, 2*c))
    d = ImageDraw.Draw(badge)
    r = 24 * unit * (1 + .14*pop)
    d.ellipse((c-r, c-r, c+r-1, c+r-1), round(255 * (.14 + .1*max(0, pop))))
    scale = unit * (1 + .3*pop)

    def xy(x, y):
        return c + x*scale, c + y*scale

    stroke = round(2*scale)
    d.rounded_rectangle([xy(-9, -9), xy(9, 9)], stroke, outline=255, width=stroke)
    d.line([xy(-8, -5), xy(8, -5)], 255, stroke)
    d.line([xy(0, -2), xy(0, 4)], 255, stroke)
    d.polygon([xy(-4, 2), xy(4, 2), xy(0, 6)], 255)
    return badge.resize((60*S, 60*S), Image.Resampling.LANCZOS)


@lru_cache(maxsize=32)
def card(palette, active, committed, pop):
    _, ink, _, _, base, armed = palette
    fill = mix(base, armed, active)
    image = Image.new('RGB', (344*S, 68*S), fill)
    d = ImageDraw.Draw(image)
    if committed:
        image.paste(ink, (6*S, 4*S, 66*S, 64*S), archive_badge(pop))
        text(d, 72*S, 34*S, 'Archived Chats (3)', 16*S, ink)
    else:
        d.ellipse(bounds(12, 10, 48, 48), mix(fill, ink, .14))
        c, s = cos(pi*active), sin(pi*active)
        d.line([((36+c*x-s*y)*S, (34+s*x+c*y)*S) for x, y in [(-4.5, -2), (0, 2.5), (4.5, -2)]], ink, 5)
        for progress, dy, lines in [(1-active, -8*active, ['Keep pulling to reveal', 'archived chats']),
                                    (active, 8*(1-active), ['Keep holding…'])]:
            if (progress <= .5 and dy <= 0) or (progress < .5 and dy > 0):
                continue
            scale = .9+.1*progress
            for i, line in enumerate(lines):
                y = 34+dy+(i-(len(lines)-1)/2)*24*scale
                text(d, (72+100*(1-scale))*S, y*S, line, 16*S*scale, mix(fill, ink, progress))
    return image


clip = Image.new('L', (344*S, 68*S))
ImageDraw.Draw(clip).rounded_rectangle(bounds(0, 0, 344, 68), 16*S, 255)


def plate(palette, exposure, active, committed, enabled, pop):
    bg, ink, _, primary, _, _ = palette
    image = Image.new('RGB', (W, H), bg)
    y = round(exposure * 72*S)
    image.paste(chats(palette), (0, y))
    if y == 0:
        return image
    row = card(palette, active, committed, pop).copy()
    if enabled:
        f = min(1, exposure)
        height = round(f*6*S)
        if height:
            strip = mask.resize((row.width, height), Image.Resampling.BILINEAR)
            opacity = (.34 if palette == DARK else .16) * (1 + max(0, pop))
            tint = mix(primary, 'white', .5)
            color = Image.new('RGB', strip.size, tint)
            color.paste('black', (0, 0, *strip.size), strip.getchannel('R').point(lambda a: 255-a))
            row.paste(color, (0, row.height-height), strip.getchannel('A').point(lambda a: a*opacity*f))
    alpha = 1 if committed or exposure >= .85 else max(0, (exposure-16/56) / (.85-16/56))
    image.paste(row, (8*S, y-70*S), clip if alpha == 1 else clip.point(lambda a: a*alpha))
    return image


def arm_easing(t):
    a, b = 0, 1
    for _ in range(16):
        p = (a+b)/2
        if 1.2*p*(1-p)**2 + 3*p*p*(1-p) + p**3 < t:
            a = p
        else:
            b = p
    return 3*p**2-2*p**3


def drag(t):
    return .5-.5*cos(pi * max(0, min(1, t)))


def residual(distance, frames):
    duration = int(200 + 100*abs(distance))
    return distance * max(0, 1-frames*1000/(60*duration))**5


def landing(frame):
    if frame < LATCH:
        return 0
    elapsed = (frame - LATCH) * 1000 / 60
    start, value = 0, -.6
    for end, target in ((83, 1), (183, -.18), (250, 0)):
        if elapsed < end:
            t = (elapsed - start) / (end - start)
            return value + (target - value)*t*t*(3 - 2*t)
        start, value = end, target
    return 0


def pose(frame):
    if frame < 40:
        return 'Pull', .74*drag((frame-12)/28), 0, False
    if frame < 54:
        return 'Reverse', .74-.24*drag((frame-40)/14), 0, False
    if frame < 80:
        return 'Release', residual(.5, frame-54), 0, False
    peak = 1.24
    if frame < LATCH:
        raw = peak*drag((frame-80)/32)
        exposed = min(1, raw) + .2*max(0, raw-1)
        if frame < ARM:
            return 'Pull', exposed, 0, False
        return 'Hold', exposed, arm_easing(min(1, (frame-ARM)/13.8)), False
    if frame < 200:
        elapsed = frame - LATCH
        exposure = 1 + residual(.2*(peak-1), elapsed)
        return 'Latched' if elapsed < 15 else 'Released', exposure, 1-arm_easing(min(1, elapsed/13.8)), True
    if frame < 240:
        return 'Scroll back', 1-drag((frame-200)/28), 0, True
    if frame < 282:
        return 'Accessibility action', 1, 0, True
    return 'Motion off', 1, 0, True


def frame_image(frame):
    label, exposure, active, committed = pose(frame)
    canvas = Image.new('RGB', (W, 1280), '#10191c')
    d = ImageDraw.Draw(canvas)
    text(d, 40, 45, 'ARCHIVE    /    BLENDER STUDY', 23, '#94d4df', style='Mono-Bold')
    text(d, 1040, 45, f'{frame/60:.2f} s   /   60 fps', 22, '#a1b3b7', 'rm', 'Mono')
    text(d, 40, 105, label, 42, '#f6f9fa', style='-Bold')
    text(d, 1040, 105, f'{exposure*72:.1f} dp exposed', 28, '#94d4df', 'rm', 'Mono')
    pop = landing(frame)
    for i, palette in enumerate((DARK, LIGHT)):
        image = plate(palette, exposure, active, committed, frame < 282, pop)
        canvas.paste(image, (0, 155+i*(H+10)))
        bottom = round(exposure*72*S)
        detail = image.crop((116*S, bottom-11*S, 180*S, bottom+5*S)) if bottom >= 11*S else Image.new('RGB', (1, 1), palette[0])
        canvas.paste(detail.resize((480, 120), Image.Resampling.BILINEAR), (40+520*i, 1092))
    text(d, 540, 1246, 'Detail above    /    Synthetic 360 dp list    /    68 dp card, 4 dp gap', 24, '#a1b3b7', 'mm')
    return canvas


def proof():
    video = OUT / 'study.mp4'
    with subprocess.Popen(['ffmpeg', '-v', 'error', '-y', '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-s', f'{W}x1280',
                           '-framerate', '60', '-i', '-', '-c:v', 'libx264', '-threads', '3', '-preset', 'fast',
                           '-crf', '12', '-pix_fmt', 'yuv420p', '-movflags', '+faststart', video], stdin=subprocess.PIPE) as encoder:
        for frame in range(324):
            encoder.stdin.write(frame_image(frame).tobytes())
    if encoder.returncode:
        raise SystemExit(encoder.returncode)
    picks = (32, 158, LATCH, LATCH+5, LATCH+11, 191, 252, 300)
    frames = '+'.join(f'eq(n\\,{n})' for n in picks)
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-i', video, '-vf', f'select={frames},scale=432:512:flags=lanczos,tile=4x2:padding=4',
                    '-frames:v', '1', OUT / 'strip.png'], check=True)


mask = bake()
proof()
