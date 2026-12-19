import argparse
import os
import subprocess
import tempfile
from functools import lru_cache
from math import ceil, sin, pi
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFont

from plates import PLATES

SOURCE = Path(__file__).resolve().parent
OUT = SOURCE.parents[2] / 'build' / 'motion-studies' / 'seasonal'
SHOTS = {
    'bat': ('Halloween', 58, [0, 6, 14, 32, 46, 57]),
    'hat': ('Christmas', 99, [0, 6, 16, 29, 47, 98]),
    'sparkler': ('New Year', 109, [0, 14, 25, 36, 50, 108]),
    'pascha': ('Pascha', 75, [0, 10, 18, 30, 52, 74]),
}


def export(frames, out, selection=PLATES):
    sheets = {}
    for shot in selection:
        _, _, w, h, scale, count, cols = PLATES[shot]
        width, height = w*scale, h*scale
        atlas = Image.new('RGBA', (width*cols, height*ceil(count/cols)))
        for f in range(count):
            with Image.open(frames/f'{shot}-{f}.png') as src:
                left, top, right, bottom = src.getbbox()
                if min(left, top, src.width-right, src.height-bottom) < 1:
                    raise ValueError(f'Clipped {shot} frame {f}: {left, top, right, bottom}')
                tile = src.resize((width, height), Image.Resampling.LANCZOS)
                atlas.paste(tile, (f%cols*width, f//cols*height))
        path = out/f'seasonal_{shot}.webp'
        atlas.putalpha(atlas.getchannel('A').point(lambda a: min(255, round(a/8)*8)))
        atlas.save(path, lossless=shot in ('sparkler', 'crystal'), quality=85, method=5)
        print(shot, path.stat().st_size, 'bytes;', atlas.width*atlas.height*4, 'decoded')
        with Image.open(path) as src:
            sheets[shot] = src.convert('RGBA')
    return sheets


@lru_cache(maxsize=12)
def font(size, bold=False):
    file = 'DejaVuSans-Bold.ttf' if bold else 'DejaVuSans.ttf'
    return ImageFont.truetype(str(Path(os.environ['MOTD_MOTION_FONT_DIR'])/file), size)


def snow(index, width, ax, ay, unit):
    ms = index*1000/60
    for i, spread in enumerate((59, 23, 40, 12, 51)):
        t = (ms-209-i*32)/(1080-i*47)
        if 0 < t < 1:
            x = ax+18*unit+spread*(2*t-t*t)
            y = ay-9*unit+(32-ay+9*unit)*t*t-(8, 2, -3, -5, 1)[i]*sin(pi*t)
            yield x, y, .98-.09*i, t, i, .88
    for i in range(4):
        t = (ms-318-i*71)/(946+i*52)
        if 0 < t < 1:
            inset = 11+25*(i%2)+4*sin(2*pi*t)
            yield inset if i < 2 else width-inset, 72*t-4, .49 if i%2 else .65, t, i, .55


def toolbar(sheets, shot, frame, scale, light, compact=False, paired=False):
    base, ink = ('#f7fafb', '#182125') if light else ('#10191c', '#f6f9fa')
    image = Image.new('RGB', (360*scale, 64*scale), base)
    draw = ImageDraw.Draw(image)
    fs = 16 if compact else 22
    title = font(scale*fs, True)
    baseline = 26 if compact else 40
    width = title.getlength('motd')/scale
    anchor = 56+width-.09*fs, baseline-fs*.72
    unit = .833 if compact or shot == 'hat' else .95
    if compact:
        unit = min(unit, (baseline-8-.72*fs+7)/22)
    def tile(name, index, xy, sx, sy, opacity=1, angle=0):
        left, bottom, w, h, res, count, cols = PLATES[name]
        if index >= count-1:
            index = 0
        x, y = index%cols*w*res, index//cols*h*res
        cel = sheets[name].crop((x, y, x+w*res, y+h*res))
        if light:
            color = '#3a6074' if name == 'crystal' else '#d3d5d5'
            cel = ImageChops.multiply(cel, Image.new('RGBA', cel.size, color))
        if opacity < 1:
            cel.putalpha(cel.getchannel('A').point(lambda a: a*opacity))
        if angle:
            cel = cel.rotate(angle, resample=Image.Resampling.BICUBIC)
        cel = cel.resize((round(w*sx*scale), round(h*sy*scale)), Image.Resampling.LANCZOS)
        image.paste(cel, (round((xy[0]+left*sx)*scale), round((xy[1]-(bottom+h)*sy)*scale)), cel)
    if shot == 'hat':
        for x, y, size, t, i, opacity in snow(frame, 360, *anchor, unit):
            tile('crystal', 0, (x, y), size, size, min(8*t, opacity, 4*(1-t)), (78 if i%2 else -62)*t)
    for y in (26, 32, 38):
        draw.line((16*scale, y*scale, 34*scale, y*scale), ink, 2*scale)
        draw.ellipse((333*scale, (y-1.6)*scale, 336*scale, (y+1.6)*scale), ink)
    draw.ellipse((279*scale, 22*scale, 295*scale, 38*scale), outline=ink, width=2*scale)
    draw.line((293*scale, 36*scale, 300*scale, 43*scale), ink, 2*scale)
    if compact:
        draw.arc((56*scale, 37*scale, 68*scale, 49*scale), -90, 180, '#396d77' if light else '#94d4df', 2*scale)
        draw.text((72*scale, 48*scale), 'Syncing 75%', font=font(12*scale), fill=ink, anchor='ls')
    if shot == 'pascha':
        draw.text((56*scale, baseline*scale), 'mo', font=title, fill=ink, anchor='ls')
        draw.text((56*scale+title.getlength('mot'), baseline*scale), 'd', font=title, fill=ink, anchor='ls')
        letter = title.getlength('t')/scale
        tile(shot, frame, (56+title.getlength('mo')/scale+letter/2, baseline), min(.44*fs, letter+.06*fs)/11, fs*.86/22)
    else:
        draw.text((56*scale, baseline*scale), 'motd', font=title, fill=ink, anchor='ls')
        if paired:
            tile('hat', 0, anchor, unit, unit)
        origin = anchor[0]+(28*unit if paired else 0), anchor[1]
        tile(shot, frame, origin, unit, unit)
    if shot == 'sparkler':
        ms = frame*1000/60
        opacity = max(0, min((ms-468)/216, (1800-ms)/216, 1))
        color = '#824410' if light else '#ffd386'
        layer = image.copy()
        ImageDraw.Draw(layer).text(((56+width+(18*unit if paired else 8))*scale, (baseline-.32*fs)*scale), '2027', fill=color, font=font(12*scale, True), anchor='lm')
        image = Image.blend(image, layer, opacity)
    return image


def proof(sheets, out):
    cmd = ['ffmpeg', '-v', 'error', '-y', '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-s', '1080x620', '-r', '60', '-i', '-',
           '-c:v', 'libx264', '-threads', '4', '-crf', '13', '-preset', 'fast', '-pix_fmt', 'yuv420p', '-movflags', '+faststart', str(out/'study.mp4')]
    captures = []
    tick = 0
    with subprocess.Popen(cmd, stdin=subprocess.PIPE) as encoder:
        for shot, (name, count, poses) in SHOTS.items():
            for i in range(count):
                image = Image.new('RGB', (1080, 620), '#0b1114')
                d = ImageDraw.Draw(image)
                d.text((24, 22), name, '#94d4df', font=font(24, True), anchor='lm')
                d.text((1056, 22), f'Blender   /   Synthetic toolbar   /   360 dp   /   {round(i*1000/60):4} ms', '#bdd0d3', font=font(19), anchor='rm')
                paired = shot == 'sparkler'
                image.paste(toolbar(sheets, shot, i, 3, False), (0, 44))
                image.paste(toolbar(sheets, shot, i, 3, True, True, paired), (0, 236))
                for panel in (0, 1):
                    compact = panel == 1
                    bar = toolbar(sheets, shot, i, 3, not compact, compact, compact and paired)
                    image.paste(bar.crop((120, 0, 660, 192)), (540*panel, 428))
                if i in poses:
                    captures.append(tick)
                repeat = 24 if not i or i == count-1 else 1
                pixels = image.tobytes()
                for _ in range(repeat):
                    encoder.stdin.write(pixels)
                tick += repeat
        encoder.stdin.close()
        if encoder.wait():
            raise RuntimeError('Cannot encode seasonal study')
    select = '+'.join(f'eq(n\\,{n})' for n in captures)
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-i', str(out/'study.mp4'), '-vf',
                    f'select={select},crop=396:192:136:44,scale=240:-1:flags=lanczos,tile=6x4:padding=4',
                    '-frames:v', '1', str(out/'strip.png')], check=True)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description='Render seasonal Blender plates and export their atlases.')
    parser.add_argument('--plate', choices=PLATES, help='Export only this plate, without the combined study.')
    parser.add_argument('--out', type=Path, default=OUT, help='Write output to this directory.')
    args = parser.parse_args()
    selection = [args.plate] if args.plate else []
    args.out.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=args.out) as frames:
        subprocess.run(['blender', '--background', '--factory-startup', '--disable-autoexec', '--offline-mode',
                        '--threads', '4', '--python-exit-code', '1', '--python', str(SOURCE/'scene.py'), '--', frames, '20', *selection], check=True)
        sheets = export(Path(frames), args.out, selection or PLATES)
        if not selection:
            proof(sheets, args.out)
