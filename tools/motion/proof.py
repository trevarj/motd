"""Synthetic compact composer, phone-scale review cards and H.264 proof assembly."""

from functools import lru_cache
import json
from math import cos, pi, sin
import os
from pathlib import Path
import resource
from struct import unpack
import subprocess
import sys

from PIL import Image, ImageDraw, ImageFont

from export import HEIGHT, WIDTH, bin_atlas, shadow
from studies import LEVELS, STUDIES, pop

for kind, cap in ((resource.RLIMIT_AS, 8 << 30), (resource.RLIMIT_CPU, 640), (resource.RLIMIT_FSIZE, 32 << 20)):
    resource.setrlimit(kind, (cap, cap))


def encode(lines, output, options):
    Path("/tmp/list").write_text("\n".join(lines) + "\n")
    subprocess.run(["ffmpeg", "-nostdin", "-v", "error", "-f", "concat", "-safe", "0", "-i", "/tmp/list",
                    *options, "-movflags", "+faststart", output], check=True)


if sys.argv[1] == "reel":
    encode([f"file /clips/{name}.mp4" for name in STUDIES], "reel.mp4", ["-c", "copy"])
    sys.exit()

request = json.loads(sys.argv[1])
shot = request["shot"]
study = STUDIES[shot]
frames = study.frames(request["variant"])
letter = "ABC"[list(STUDIES).index(shot)]

ink, quiet, primary, error = "#f6f9fa", "#a1b3b7", "#94d4df", "#ffb4ad"
bg, dock, base = "#0b1114", "#273436", "#10191c"
accent = primary if shot == "reaction" else error
S = 8


@lru_cache(maxsize=32)
def font(size, style):
    return ImageFont.truetype(f"{os.environ['FONTS']}/DejaVuSans{style}.ttf", size)


def text(draw, x, y, label, size, color=ink, style="", anchor="lm"):
    draw.text((x, y), label, fill=color, font=font(round(size), style), anchor=anchor)


def plate(frame):
    image = Image.new("RGB", (360*S, 236*S), bg)
    d = ImageDraw.Draw(image)

    def px(*p):
        return tuple(round(v*S) for v in p)

    def box(x, y, w, h, r, color, edge=None):
        d.rounded_rectangle(px(x, y, x+w, y+h), r*S, color, edge, S)

    def disc(x, y, r, color):
        d.ellipse(px(x-r, y-r, x+r, y+r), color)

    def line(points, color, w=1.6):
        d.line([px(x, y) for x, y in points], color, round(w*S), joint="curve")

    def label(x, y, value, size=13, color=ink, style="", anchor="lm"):
        text(d, *px(x, y), value, size*S, color, style, anchor)

    def mic(x, y, color, fill, badge=None):
        box(x-3.1, y-9, 6.2, 12, 3.1, color)
        d.arc(px(x-6, y-6, x+6, y+6), 0, 180, color, 2*S)
        line([(x, y+5), (x, y+9)], color)
        if badge:
            x, y = x+11, y+10
            disc(x, y, 7.6, fill)
            d.ellipse(px(x-6.7, y-6.7, x+6.7, y+6.7), outline=color, width=round(.75*S))
            if badge == "text":
                for i in range(3):
                    line([(x-3, y-2+i*2), (x+3-i, y-2+i*2)], color, .9)
            else:
                for i, h in enumerate((1, 2, 3, 1.8, 1)):
                    line([(x-3.6+1.8*i, y-h), (x-3.6+1.8*i, y+h)], color, .9)

    if shot == "reaction":
        box(12, 6, 181, 33, 15, dock)
        label(23, 22, "Garden or café?")
        label(181, 25, "6:21", 10, quiet, anchor="rm")
        box(134, 46, 216, 64, 17, "#20454d")
        label(147, 63, "The garden, at dusk.", 14)
        label(312, 93, "6:22", 10, "#bad2d5", anchor="rm")
        for x in (318, 322):
            line([(x, 93), (x+4, 97), (x+11, 89)], primary, 1.2)
        s = pop(frame)
        box(168-20*s, 91-12*s, 40*s, 24*s, 12*s, "#154852", primary)
        label(168+7*s, 91, "2" if frame < 0 else "3", 11*s, ink, "-Bold", "mm")
    else:
        box(12, 13, 184, 60, 16, dock)
        label(24, 30, "Iris", 12, primary, "-Bold")
        label(24, 50, "Meet by the lake?")
        label(184, 61, "6:21", 9, quiet, anchor="rm")

    if shot == "lock" or (shot == "discard" and frame < 0):
        path = []
        for x, y, start, end in [(168, 142, 90, 270), (186, 94, 90, 0), (234, 48, 180, 270),
                                 (328, 48, 270, 360), (328, 142, 0, 90)]:
            for i in range(33):
                a = (start + (end-start)*i/32) * pi / 180
                path.append((x + 24*cos(a), y + 24*sin(a)))
        d.polygon([px(x, y) for x, y in path], dock)
        line([*path, path[0]], "#ab8582", 1.3)
        disc(168, 142, 21, "#443f42")
        box(162, 137, 12, 14, 1.5, error)
        line([(161, 135), (175, 135)], error, 2)
        line([(165, 133.6), (171, 133.6)], error, 2)
        label(248, 132, "00:04", 15, ink, "-Bold", "mm")
        disc(234, 48, 21, "#344c51")
        mic(234, 48, primary, "#344c51", "text")
        disc(328, 48, 21, "#423a3d")
        if shot == "lock" and frame < 0:
            d.ellipse(px(306, 26, 350, 70), outline=error, width=round(1.3*S))
            for i in range(4):
                disc(328, 83+8*i, 1.4, ink)
            for i in range(9):
                disc(258+5.7*i, 72+5.7*i, 1.25, "#526264")
            disc(328, 142, 21, primary)
            mic(328, 142, bg, primary, "voice")
        else:
            disc(328, 142, 21, error)
            box(322, 136, 12, 12, 0, "#260507")
        if shot == "lock":
            elapsed = max(0, frame) / 3
            samples = (*LEVELS, 4, 9, 5, 2)
            trace = [(192, 166), *((192+(i+1-elapsed)*112/26, 165-h)
                                   for i, h in enumerate(samples) if elapsed <= i < len(LEVELS)+int(elapsed)),
                     (304, 166)]
            d.polygon([px(x, y) for x, y in trace], error)
        else:
            d.arc(px(323, 38, 333, 49), 180, 360, error, width=2*S)
            d.rounded_rectangle(px(320, 46, 336, 58), 2*S, outline=error, width=2*S)
            disc(328, 52, 1.8, error)
    else:
        box(8, 118, 344, 48, 24, dock)
        line([(26, 142), (38, 142)], ink)
        line([(32, 136), (32, 148)], ink)
        label(58, 142, "Message", 15, quiet)
        mic(328, 142, ink, dock, "voice")

    box(0, 174, 360, 62, 0, "#131d20")
    for i, word in enumerate(("dusk", "dust", "desk") if shot == "discard" else ("The", "I", "We")):
        label(91+89*i, 190, word, 13, ink, anchor="mm")
    for x in (135, 224):
        line([(x, 182), (x, 198)], dock, 1)
    for i in range(4):
        box(13+9*(i % 2), 182+9*(i//2), 7, 7, 2, ink)
    disc(339, 190, 13, dock)
    mic(339, 190, ink, dock)
    for i, char in enumerate("QWERTYUIOP"):
        box(3+36*i, 208, 30, 36, 5, "#283337")
        label(18+36*i, 225, char, 15, anchor="mm")
    return image


def discard_plates(atlas):
    levels = (0, *LEVELS, 0)
    x0, y0 = study.origin
    left, top = x0+24, y0+24-HEIGHT
    pigments = (error, "#ffd6d2", "#e39f99")

    def boundary(x):
        t = x * (len(levels)-1) / WIDTH
        i = min(int(t), len(levels)-2)
        return HEIGHT - 1 - levels[i] - (levels[i+1]-levels[i])*(t-i)

    before = plate(-1)
    ImageDraw.Draw(before).polygon(
        [(left*S, (top+HEIGHT)*S), *[((left+i*WIDTH/26)*S, (top+HEIGHT-1-h)*S) for i, h in enumerate(levels)],
         ((left+WIDTH)*S, (top+HEIGHT)*S)], error)
    yield before
    edge = atlas.width//4
    light, alpha = atlas.split()
    tinted = Image.merge("RGBA", (*[light.point(lambda p: p*c/172) for c in (255, 180, 173)], alpha))
    with open("ink_shear.motion", "rb") as stream:
        cols, rows, count = unpack(">3H", stream.read(6))
        for frame in range(count):
            tile, scale, opacity, attached = unpack(">4H", stream.read(8))
            mesh = [unpack(">hhH", stream.read(6)) for _ in range((cols+1)*(rows+1))] if attached else []
            flakes = unpack(">H", stream.read(2))[0]
            if frame not in frames:
                stream.seek(18*flakes, 1)
                continue
            image = plate(frame)
            if opacity:
                x, y, k = tile%4*edge, tile//4*edge, scale*S/1024
                block = round(44*k)
                can = tinted.resize((block, block), Image.Resampling.LANCZOS, box=(x, y, x+edge, y+edge))
                image.paste(can, (round(x0*S-22*k), round(y0*S-30*k)), can.getchannel("A").point(lambda p: p*opacity/255))
            if attached:
                d = ImageDraw.Draw(image, "RGBA")
                for col in range(cols):
                    for row in range(rows):
                        quad, visible = [], 0
                        for i, j in ((col, row), (col+1, row), (col+1, row+1), (col, row+1)):
                            x = i*WIDTH/cols
                            clip = min(1, max(j-row, boundary(x)*rows/HEIGHT-row))
                            v = i+row*(cols+1)
                            dx, dy, a = (m+(n-m)*clip for m, n in zip(mesh[v], mesh[v+cols+1]))
                            quad.append(((left+x+dx/128)*S, (top+(row+clip)*HEIGHT/rows+dy/128)*S))
                            visible += a*(clip < 1)
                        if visible:
                            d.polygon(quad, (255, 180, 173, round(visible/2)))
            if flakes:
                ink_layer = Image.new("RGBA", image.size)
                d = ImageDraw.Draw(ink_layer)
                for _ in range(flakes):
                    uv, rx, ry, *tri = unpack(">3H6h", stream.read(18))
                    x = ((uv & 127)+.5)*WIDTH/128
                    y = (((uv >> 7) & 127)+.5)*HEIGHT/128
                    if y < boundary(x):
                        continue
                    u = x0+(left+x-x0)*rx/32767
                    v = y0+(top+y-y0)*ry/32767
                    d.polygon([((u+dx/128)*S, (v+dy/128)*S) for dx, dy in zip(tri[::2], tri[1::2])], pigments[uv >> 14])
                d.rectangle(((x0-7)*S, (y0-4.5)*S, (x0+7)*S, (y0+10)*S), 0)
                image.paste(ink_layer, mask=ink_layer)
            yield image


def composite(under, rgba, crop, size):
    x, y, w, h, _ = study.camera
    left, top, right, bottom = crop
    scale = min(size[0]/(right-left), size[1]/(bottom-top))
    out = under.resize((round((right-left)*scale), round((bottom-top)*scale)),
                       Image.Resampling.LANCZOS, box=tuple(i*S for i in crop))
    overlay = rgba.resize((round(w*scale), round(h*scale)), Image.Resampling.LANCZOS)
    a = overlay.getchannel("A")
    dx = round((study.origin[0]+x-left)*scale)
    dy = round((study.origin[1]-y-h-top)*scale)
    out.paste("#030505", (dx, dy+round(scale/2)), shadow(a, scale))
    out.paste(overlay, (dx, dy), a)
    return out


def card(frame, phone, detail):
    image = Image.new("RGB", (1080, 1440), base)
    d = ImageDraw.Draw(image)
    text(d, 44, 44, "MOTD    /    BLENDER STUDY", 25, quiet, "Mono-Bold")
    text(d, 44, 112, f"{letter}   {study.title}", 60, ink, "-Bold")
    text(d, 1035, 44, f"{study.duration_ms} ms   /   60 fps", 24, quiet, "Mono", "rm")
    image.paste(phone, (0, 180))
    text(d, 44, 947, "DETAIL", 26, accent, "Mono-Bold")
    label = "BEFORE" if frame < 0 else f"+{round(frame*1000/60):03d} ms"
    text(d, 1035, 947, label, 26, accent, "Mono-Bold", "rm")
    image.paste(detail, ((1080-detail.width)//2, 1190-detail.height//2))
    text(d, 540, 1398, "Synthetic plate   /   360 dp compact composer", 24, quiet, "", "mm")
    for speed, directory in (("1×", "/out"), ("¼×", "/tmp")):
        if directory == "/tmp" and request["variant"] == "poses":
            continue
        d.rounded_rectangle((878, 79, 1035, 148), 32, accent)
        text(d, 956, 111, speed, 42, bg, "-Bold", "mm")
        image.save(f"{directory}/frame-{frame}.png", compress_level=2)


def render():
    result = subprocess.run(["blender", "--background", "--factory-startup", "--disable-autoexec",
                             "--offline-mode", "--threads", "4", "--python-exit-code", "1",
                             "--python", "/studio/scene.py", "--", sys.argv[1]],
                            stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    if result.returncode:
        sys.stderr.buffer.write(result.stdout[-2400:])
        result.check_returncode()
    if shot == "discard":
        bin_tiles = bin_atlas()
        if request.get("asset"):
            return
        discard = discard_plates(bin_tiles)
    elif request.get("asset"):
        from export import atlas
        atlas(shot, frames[1:])
        return
    strip = Image.new("RGB", (1764, 526), base)
    d = ImageDraw.Draw(strip)
    text(d, 24, 40, f"{letter}    {study.title}", 34, accent, "-Bold")
    text(d, 1740, 40, f"MOTD   /   BLENDER STUDY     •     Synthetic 360 dp plate     /     {study.duration_ms} ms at 60 fps",
         21, quiet, "", "rm")
    for frame in frames:
        if shot == "discard":
            under = next(discard)
            phone = under.resize((1080, 708), Image.Resampling.LANCZOS)
            detail = under.crop(tuple(i*S for i in study.detail))
            detail.thumbnail((1008, 372), Image.Resampling.LANCZOS)
        else:
            under = plate(frame)
            with Image.open(f"/tmp/{frame}.png") as rgba:
                phone = composite(under, rgba, (0, 0, 360, 236), (1080, 708))
                detail = composite(under, rgba, study.detail, (1008, 372))
        card(frame, phone, detail)
        if frame in study.poses:
            i = study.poses.index(frame)
            x = 16 + 349*i
            phone.thumbnail((336, 221), Image.Resampling.LANCZOS)
            detail.thumbnail((336, 166), Image.Resampling.LANCZOS)
            strip.paste(phone, (x, 80))
            strip.paste(detail, (x + (336-detail.width)//2, 393-detail.height//2))
            text(d, x+6, 500, study.labels[i], 20, ink, "-Bold")
            text(d, x+330, 500, "PRE" if frame < 0 else f"{round(frame*1000/60)} ms", 18, quiet, "Mono", "rm")
    strip.save("strip.png")
    if request["variant"] == "proof":
        entries = []
        total = 0
        for directory, repeat in (("/out", 1), ("/tmp", 4)):
            for f in frames:
                ticks = 36 if f < 0 else repeat + (39 if f == frames[-1] else 0)
                total += ticks
                entries.extend([f"file {directory}/frame-{f}.png", "option framerate 60", f"duration {ticks/60:.9f}"])
        entries.extend([f"file /tmp/frame-{frames[-1]}.png", "option framerate 60"])
        encode(entries, "study.mp4", ["-vf", "fps=60", "-frames:v", str(total),
                                      "-c:v", "libx264", "-threads", "4", "-preset", "fast",
                                      "-crf", "14", "-pix_fmt", "yuv420p"])


render()
