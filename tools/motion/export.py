from math import floor
from struct import pack

from studies import STUDIES


COLUMNS, ROWS = 68, 8
WIDTH, HEIGHT = 112, 14
LID_ANGLES = (0, 6, 13, 27, 46, 68, 87, 100, 104, 107, 108, 110)
LID_OPEN = (0, 0, 6, 13, 27, 46, 68, 87, 100, 107, 110, 108)
LID_CLOSE = (100, 87, 68, 46, 27, 6, 0, 6, 0, 0)


def sheet(rand):
    w, h = WIDTH / (2 * COLUMNS), HEIGHT / (2 * ROWS)
    for row in range(ROWS):
        y = HEIGHT - (2 * row + 1) * h
        for col in range(COLUMNS):
            x = (2 * col + 1) * w
            a, b, c, d = (x-w, y-h), (x+w, y-h), (x+w, y+h), (x-w, y+h)
            if rand(0, 1) < .5:
                a, b, c, d = b, c, d, a
            yield (a, b, c), False
            yield (a, c, d), False
            u, v, r = rand(x-w, x+w), rand(y-h, y+h), rand(.3, .81)
            yield ((u-r, v-r*.23), (u+r, v-r*.47), (u, v+r*.7)), True


def write_ink(frames, fold, release, flight):
    vertices = []
    for row in range(ROWS + 1):
        for col in range(COLUMNS + 1):
            x, y = WIDTH * col / COLUMNS, HEIGHT * (1 - row / ROWS)
            vertices.append((x, y, release(x, y)))
    lid = LID_OPEN + (104,) * (len(frames) - len(LID_OPEN) - len(LID_CLOSE)) + LID_CLOSE
    last_split = max(split for x, y, split in vertices)
    with open('ink_shear.motion', 'wb') as file:
        file.write(pack('>3H', COLUMNS, ROWS, len(frames)))
        for frame, angle in zip(frames, lid):
            scale = (.72, .78, .87, .96, 1.02, 1.04, 1.03, 1.01)[frame] if frame < 8 else 1
            if frame >= 37:
                scale = (1, .94, .94, .78, .54)[frame-37]
            alpha = (255, 215, 117, 0)[frame-38] if frame >= 38 else 255
            attached = frame < last_split + 2/3
            file.write(pack('>4H', LID_ANGLES.index(angle), round(scale*1024), alpha, attached))
            if attached:
                for x, y, split in vertices:
                    u, v, _ = fold(x, y, frame)
                    opacity = round(255 * min(1, max(0, .5 + (split - frame) * .75)))
                    file.write(pack('>hhH', round((u-x)*128), round((y-v)*128), opacity))
            stream = bytearray()
            for material, x, y, rx, ry, triangle in flight(frame):
                col = min(127, floor(128 * x / WIDTH))
                row = min(127, max(0, floor(128 * (1 - y / HEIGHT))))
                uv = material << 14 | row << 7 | col
                ox, oy = WIDTH * (col + .5) / 128, HEIGHT * (1 - (row + .5) / 128)
                stream.extend(pack('>3H6h', uv, round(rx*32767), round(ry*32767),
                                   *(round(n*128) for u, v in triangle for n in (u+(x-ox)*rx, (oy-y)*ry-v))))
            file.write(pack('>H', len(stream) // 18))
            file.write(stream)


def bin_atlas():
    from PIL import Image

    edge = 44*4
    out = Image.new("LA", (edge*4, edge*3))
    for index in range(len(LID_ANGLES)):
        with Image.open(f"/tmp/{index}.png") as source:
            tile = source.convert("LA").resize((edge, edge), Image.Resampling.LANCZOS)
            out.paste(tile, (index % 4 * edge, index // 4 * edge))
    out.convert("RGBA").save("discard_bin.webp", lossless=True, method=6)
    return out


def shadow(alpha, scale):
    from PIL import ImageFilter

    return alpha.filter(ImageFilter.GaussianBlur(.54*scale)).point(lambda i: i*.36)


def atlas(shot, frames):
    from PIL import Image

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
            mask = shadow(tile.getchannel('A'), scale)
            result = Image.new('RGBA', (edge, edge))
            result.paste('#030505', (0, scale//2, edge, scale//2+edge), mask)
            result.alpha_composite(tile)
            out.paste(result, (frame % columns * edge, frame // columns * edge))
    out.save(f'{name}.webp', lossless=True, method=6)
