"""Bake Spark Cut with `nix develop .#motion-authoring -c python3 tools/motion/splash/study.py`."""

from math import exp, hypot
from pathlib import Path
import subprocess

from PIL import Image, ImageChops, ImageFilter


SOURCE = Path(__file__).resolve().parent
ROOT = SOURCE.parents[2]
OUT = ROOT / 'build/motion-studies/splash'
RES = ROOT / 'app/src/main/res'
MASTER = RES / 'drawable-xxxhdpi/ic_splash_logo.png'
FRAMES = 44
COLUMNS = 11
TILE = 180, 225


def textures():
    rgb = bytearray()
    for row in range(320):
        for col in range(320):
            x, y = col-159.5, row-159.5
            star = exp(-abs(y)/3-abs(x)/38)+.95*exp(-abs(x)/4-abs(y)/31)
            r = hypot(x, y)
            b = exp(-(r/11)**2)+star
            halo = exp(-(r/56)**1.5)
            color = 303*b+273*halo, 277*b+116*halo, 235*b+21*halo
            rgb.extend(min(255, round(c)) for c in color)
    Image.frombytes('RGB', (320,320), bytes(rgb)).save(OUT/'ember.png')
    mote = Image.new('RGBA', (64,64))
    for y in range(64):
        for x in range(64):
            g = exp(-(((x-32)/17)**2+((y-32)/6)**2))
            mote.putpixel((x,y), (255,int(93+70*g),15,int(255*min(1,g*1.7))))
    mote.save(OUT/'mote.png')


def frame(index):
    with Image.open(OUT/f'{index:03}.png') as source:
        return source.convert('RGB')


def export():
    # The 528px render includes a 24px border on every side of the 480px mark.
    # Two overlapping crops follow the moving light without storing the black surround.
    width, height = TILE
    sheet = Image.new('RGBA', (COLUMNS*width, FRAMES//COLUMNS*height))
    final = frame(FRAMES).getchannel('R')
    for i in range(FRAMES):
        x, y = (108,156) if i < 16 else (192,60)
        bounds = x, y, x+240, y+300
        tile = frame(i).crop(bounds)
        # Composite over Android's original raster. Keep the warm light and motes,
        # plus the still-uncut ceramic and the saturated white core of the spark.
        # Expand through the bevel, then feather into the untouched native contour.
        red, _, blue = tile.split()
        light = ImageChops.subtract(red, blue).point(lambda v: min(255, max(0, v-2)*24))
        fill = ImageChops.subtract(red, final.crop(bounds)).point(lambda v: 255 if v > 14 else 0)
        mask = ImageChops.lighter(light, fill)
        mask = mask.filter(ImageFilter.MaxFilter(7)).filter(ImageFilter.GaussianBlur(2))
        # Ease out the last of the render's antialiasing into the density-selected ceramic.
        if i > FRAMES-6:
            mask = mask.point(lambda v: round(v*(FRAMES-i)/6))
        tile.putalpha(mask)
        tile = tile.resize(TILE, Image.Resampling.LANCZOS)
        # Bilinear sampling must never touch a nontransparent neighbour.
        left, top, right, bottom = tile.getbbox()
        if min(left, top, width-right, height-bottom) < 2:
            raise ValueError(f'Spark reached the crop edge at frame {i}')
        sheet.paste(tile, (i%COLUMNS*width, i//COLUMNS*height))
    sheet.save(OUT/'splash_spark_cut.webp', quality=95, method=4)


if __name__ == '__main__':
    OUT.mkdir(parents=True, exist_ok=True)
    textures()
    subprocess.run(['blender', '--background', '--factory-startup', '--disable-autoexec', '--offline-mode',
                    '--threads', '4', '--python-exit-code', '1', '--python', SOURCE/'scene.py', '--',
                    OUT, MASTER, SOURCE/'intact.png', str(FRAMES)], check=True)
    export()
