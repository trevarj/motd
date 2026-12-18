from math import floor
from struct import pack

from studies import STUDIES


COLUMNS, ROWS = 78, 8
WIDTH, HEIGHT = 112, 14


def sheet(shard, rand):
    for row in range(ROWS):
        y = HEIGHT * (1 - (row + .5) / ROWS)
        for col in range(COLUMNS):
            x = WIDTH * (col + .5) / COLUMNS
            w, h = WIDTH / (2 * COLUMNS), HEIGHT / (2 * ROWS)
            shard(((x-w, y-h), (x+w, y-h), (x+w, y+h)))
            shard(((x-w, y-h), (x+w, y+h), (x-w, y+h)))
            for _ in range(3):
                u, v, r = rand(x-w, x+w), rand(y-h, y+h), rand(.08, .52)
                shard(((u-r, v), (u+r, v-r*.4), (u, v+r)), True)


def write_ink(frames, fold, pose, fragments, materials):
    vertices = []
    for row in range(ROWS + 1):
        for col in range(COLUMNS + 1):
            x, y = WIDTH * col / COLUMNS, HEIGHT * (1 - row / ROWS)
            cell = min(row, ROWS-1) * COLUMNS + min(col, COLUMNS-1)
            _, _, _, start, split, *_ = fragments[5 * cell]
            vertices.append((x, y, start + split))
    with open('ink_shear.bin', 'wb') as file:
        file.write(pack('>3H', COLUMNS, ROWS, len(frames)))
        for frame in frames:
            for x, y, split in vertices:
                u, v, _ = fold(x, y, frame)
                alpha = round(255 * min(1, max(0, split + .5 - frame)))
                file.write(pack('>hhH', round((u-x)*128), round((y-v)*128), alpha))
            points = iter(pose(frame))
            flight = bytearray()
            for frag, material in zip(fragments, materials):
                triangle = next(points), next(points), next(points)
                _, x, y, start, split, life, *_ = frag
                if not 0 < frame-start-split < life:
                    continue
                col = min(127, floor(128 * x / WIDTH))
                row = min(127, max(0, floor(128 * (1 - y / HEIGHT))))
                uv = material << 14 | row << 7 | col
                ox, oy = WIDTH * (col + .5) / 128, HEIGHT * (1 - (row + .5) / 128)
                flight.extend(pack('>H6h', uv, *(round(n*128) for u, v, _ in triangle for n in (u-ox, oy-v))))
            file.write(pack('>H', len(flight) // 14))
            file.write(flight)


def atlas(shot, frames):
    from PIL import Image, ImageFilter

    name, columns, side = {'lock': ('positive_lock', 4, 32), 'reaction': ('ceramic_reaction', 6, 28)}[shot]
    scale = 4
    edge = side * scale
    out = Image.new('RGBA', (columns * edge, ((len(frames) + columns - 1) // columns) * edge))
    _, _, width, height, resolution = STUDIES[shot].camera
    left, top = (width-side)*resolution//2, (height-side)*resolution//2
    for frame in frames:
        with Image.open(f'/tmp/{frame}.png') as source:
            tile = source.crop((left, top, left+side*resolution, top+side*resolution))
            tile = tile.resize((edge, edge), Image.Resampling.LANCZOS)
            shadow = tile.getchannel('A').filter(ImageFilter.GaussianBlur(.8*scale)).point(lambda i: i*.52)
            result = Image.new('RGBA', (edge, edge))
            result.paste('#030505', (0, scale, edge, scale+edge), shadow)
            result.alpha_composite(tile)
            out.paste(result, (frame % columns * edge, frame // columns * edge))
    out.save(f'{name}.webp', lossless=True, method=6)
