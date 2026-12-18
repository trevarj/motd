from functools import lru_cache
from math import cos, exp, pi, sin
from os import environ
import subprocess

from PIL import Image, ImageChops, ImageColor, ImageDraw, ImageFont

W, H, S = 360, 284, 3
GRIP = H - 34
BG, PANEL, FIELD, ON, MUTED = '#0b1114', '#273436', '#10191c', '#f6f9fa', '#a1b3b7'
PRIMARY, ERROR, SECONDARY = '#94d4df', '#ffb4ad', '#6a8186'
PEAKS = [2, 8, 16, 25, 28, 12, 4, 3, 5, 23, 14, 17, 26, 18, 30, 21, 12, 9, 3, 2, 4, 16, 8, 29, 22, 24, 21, 17, 4, 2, 3, 7, 11, 12, 22, 31, 16, 20, 2, 3, 5]
STAGES = {
    0: 'Hold  /  microphone live', 54: 'Switch  /  listening', 114: 'Dictation  /  partial',
    156: 'Switch  /  recording', 204: 'Stop  /  staged review', 260: 'Review  /  play', 302: 'Review  /  scrub',
    334: 'Review  /  pause', 370: 'Send  /  uploading', 416: 'Upload error  /  retry available',
    460: 'Retry  /  uploading', 500: 'Accepted  /  release', 528: 'Mini player  /  play',
    558: 'Mini player  /  scrub', 587: 'Mini player  /  pause',
}


def px(*coords):
    return tuple(round(x*S) for x in coords)


@lru_cache(maxsize=32)
def font(size, bold):
    return ImageFont.truetype(f"{environ['MOTD_MOTION_FONT_DIR']}/DejaVuSans{'-Bold' if bold else ''}.ttf", round(S*size))


def render(out):
    data = (out / 'voice_flight.motion').read_bytes()
    sheet = Image.open(out / 'voice_signal.webp').convert('RGBA')
    edge = sheet.width // 5

    def flight(t):
        frame = min(1, max(t, 0))*60
        i = min(int(frame), 59)
        def sample(j):
            x, y, z = data[j*3:j*3+3]
            return x/255, y/255, (z if z < 128 else z - 256)/127
        return tuple(a + (b-a)*(frame-i) for a, b in zip(sample(i), sample(i+1)))

    def mix(a, b, weight):
        return tuple(round(u+(v-u)*weight) for u, v in zip(ImageColor.getrgb(a), ImageColor.getrgb(b)))

    @lru_cache(maxsize=192)
    def tile(f, width, height, ink):
        x, y = f % 5 * edge, f // 5 * edge
        raw = sheet.crop((x, y, x + edge, y + edge)).resize(px(width, height), Image.Resampling.LANCZOS)
        return ImageChops.multiply(raw, Image.new('RGBA', raw.size, ink))

    def frame(n):
        start = max(s for s in STAGES if s <= n)
        age = n - start
        image = Image.new('RGB', (W*S, H*S), BG)
        d = ImageDraw.Draw(image)

        def box(x, y, w, h, r, color):
            d.rounded_rectangle(px(x, y, x+w, y+h), r*S, color)

        def dot(x, y, r, color):
            d.ellipse(px(x-r, y-r, x+r, y+r), color)

        def line(points, color, width=1.6):
            d.line([px(x, y) for x, y in points], color, round(width*S), joint='curve')

        def label(x, y, value, size=12, color=ON, bold=False, anchor='lm'):
            d.text(px(x, y), value, fill=color, font=font(size, bold), anchor=anchor)

        def signal(x, y, ink, phase, width=40, height=40, alpha=.8, clip=None):
            if not 0 < phase < 1:
                return
            wave = tile(round(phase*19), width, height, ink)
            x, y = px(x-width/2, y-height/2)
            if clip:
                lo, hi = px(*clip)
                wave = wave.crop((max(0, lo-x), 0, min(wave.width, hi-x), wave.height))
                x = max(x, lo)
            image.paste(wave, (x, y), wave.getchannel('A').point(lambda a: a*alpha))

        def mic(x, y, color):
            box(x-3, y-9, 6, 12, 3, color)
            d.arc(px(x-6, y-6, x+6, y+6), 0, 180, color, S*2)
            line([(x, y+5), (x, y+9)], color)

        def trash(x, y):
            box(x-6, y-5, 12, 14, 2, ERROR)
            box(x-8, y-8, 16, 2, 1, ERROR)
            box(x-3, y-10, 6, 2, 1, ERROR)

        def capture():
            dictating = start in (54, 114)
            held = start == 0
            x, y = 326, GRIP
            left = 34 if dictating else x-160
            box(left-26, y-26, x-left+52, 52, 26, PANEL)
            for i in range(95):
                dot(x-i, y-i, 26, PANEL)
            box(x-26, y-120, 52, 146, 26, PANEL)
            dot(x-94, y-94, 21, '#31494c')
            mic(x-94, y-94, PRIMARY)
            dot(x, y-94, 21, '#453a3a' if not held else '#374447')
            color = MUTED if held else ERROR
            d.arc(px(x-5, y-103, x+5, y-90), 180, 335 if held else 360, color, 2*S)
            d.rounded_rectangle(px(x-7, y-96, x+7, y-85), S, outline=color, width=2*S)
            if dictating:
                t, alpha, _ = flight((n-54)/75.6)
                d.rounded_rectangle(px(9.5, y-24.5, 350.5, y+24.5), 24.5*S, outline='#55777b', width=round(S*1.25))
                edge_points = []
                for cx, cy, angle in ((326, y, -90), (326, y, 0), (34, y, 90), (34, y, 180)):
                    for j in range(40):
                        a = (angle + 90*j/39)*pi/180
                        edge_points.append((cx+24.5*cos(a), cy+24.5*sin(a)))
                    if angle in (0, 180):
                        direction = -1 if angle == 0 else 1
                        edge_points.extend((cx+i*direction, cy-24.5*direction) for i in range(1, 293))
                for i in range(-65, 66):
                    point = edge_points[(round(t*len(edge_points))+i) % len(edge_points)]
                    intensity = alpha*(1-abs(i)/65)
                    dot(*point, .6 + .75*intensity, mix('#55777b', ON, intensity))
                text = 'Listening…' if start == 54 else 'See you tonight'
                label(70, y, text, 15, PRIMARY)
                progress = flight(age / (52 if start == 54 else 38))[0]
                shine = image.copy()
                ImageDraw.Draw(shine).text(px(70, y), text, fill=ON, font=font(15, False), anchor='lm')
                center = round((46 + 170*progress)*S)
                mask = Image.new('L', image.size)
                md = ImageDraw.Draw(mask)
                for i in range(-24*S, 24*S):
                    md.line([(center+i, (y-26)*S), (center+i, (y+26)*S)], fill=round(255*(1-abs(i)/(24*S))))
                image.paste(shine, mask=mask)
            else:
                label(x-80, y-10, '00:00', 16, ON, True, 'mm')
                line([(left+26, y+26), (x-26, y+26)], ERROR)
                t, alpha, _ = flight(age/24)
                points = [(x-30-(i+age%3/3)*4.32, y+26-14*PEAKS[(age//3-i) % len(PEAKS)]/31) for i in range(min(25, age//3+1))]
                crest = [px(x-26, y+26), *(px(*p) for p in points), px(points[-1][0]-4, y+26)]
                d.polygon(crest, ERROR)
                if alpha > 0:
                    mask = Image.new('L', image.size)
                    ImageDraw.Draw(mask).polygon(crest, 255)
                    glaze = Image.new('RGB', image.size, ERROR)
                    gd = ImageDraw.Draw(glaze)
                    for i in range(-19, 20):
                        pos = x-26-28*t+i
                        gd.line([px(pos, y+11), px(pos, y+26)], mix(ERROR, ON, .78*alpha*(1-abs(i)/19)), S)
                    image.paste(glaze, mask=mask)
            dot(left, y, 21, '#453a3a')
            trash(left, y)
            dot(x, y, 22, PRIMARY if held else ERROR)
            if start != 114:
                signal(x, y, FIELD, age/20)
            if held:
                mic(x, y, FIELD)
            else:
                box(x-7, y-7, 14, 14, 1, FIELD)

        def player(mini):
            playing = start in (260, 302, 528, 558)
            scrub = start in (302, 558)
            y = H/2 if mini else 171 + (12 if start in (370, 460) else 0)
            x = 22 if mini else 38
            box(4 if mini else 12, y-(18 if mini else 26), 352 if mini else 336, 36 if mini else 52, 26, PANEL)
            dot(x, y, 18 if mini else 22, '#344c4f')
            if playing:
                for dx in (-4, 4):
                    box(x+dx-2, y-7, 4, 14, .6, PRIMARY)
            else:
                d.polygon([px(x-4, y-8), px(x+8, y), px(x-4, y+8)], PRIMARY)
            if mini:
                label(54, y, 'Ada', 13, bold=True)
                label(282, y, '1×', 12, MUTED, True, 'mm')
                line([(333, y-5), (343, y+5)], ON)
                line([(333, y+5), (343, y-5)], ON)
            begin, end = (105, 213) if mini else (70, 247)
            t, alpha, spring = flight((n-211)/24)
            reported = .74
            if start == 204:
                reported = 0
            if playing:
                reported = (n-528)/600 + .15 if mini else (n-260)/600
            position = reported
            if scrub:
                position = (.2 if mini else .07) + (.54 if mini else .67)*flight(age/26)[0]
            cursor = begin+(end-begin)*position
            count = int((end-begin)/4)
            for i in range(count):
                lo, hi = i*len(PEAKS)//count, (i+1)*len(PEAKS)//count
                v = max(PEAKS[lo:max(hi, lo+1)])
                u = begin+(end-begin)*i/(count-1)
                reach = min(.18*(end-begin), 34)
                intensity = max(0, 1 - abs(u - begin - (1-t)*(end-begin))/reach)*alpha
                color = PRIMARY if u < cursor else mix(SECONDARY, PRIMARY, intensity*.78)
                h = (1+10*v/31)*(1+spring*.09*intensity)
                box(u-1.25, y-h-1.25, 2.5, h*2+2.5, 1.25, color)
            if start in (260, 302, 334, 528, 558, 587):
                phase = .38 if scrub else age/14 if playing else 1-age/14
                signal(cursor, y, PRIMARY, phase, 24, 34, 1 if scrub else .9, (begin-2, end+2))
                box(cursor-1.25, y-14, 2.5, 28, 1.25, PRIMARY)
            label(220 if mini else 257, y, f'0:0{int(10*position)}' + ('' if mini else ' / 0:10'), 11, PRIMARY, True)

        def review():
            pending = start in (370, 460)
            accepted = start == 500
            failed = start == 416
            disabled = pending or accepted
            y = 107
            dot(38, y, 26, PANEL)
            trash(38, y)
            box(72, y-26, 276, 52+(12 if pending else 0), 26, PANEL)
            label(90, y-6, 'Soju', 12, ON, True)
            label(90, y+9, 'Encrypted upload', 11, MUTED)
            box(224, y-21, 120, 42, 21, '#34484b' if disabled else PRIMARY)
            ink = MUTED if disabled else FIELD
            label(266, y, 'Send voice', 11, ink, True)
            t, alpha, lift = flight(age/(12 if accepted else 20))
            cy = y - (9*t if accepted else lift*3 if pending else -lift*3 if failed else 0)
            if pending or accepted or failed:
                signal(249, cy, PRIMARY if disabled else FIELD, 1-age/20 if failed else age/(12 if accepted else 20), 28, 28)
            dot(245, cy+1, 4, ink)
            dot(250, cy-1, 6, ink)
            dot(254, cy+2, 3, ink)
            line([(249, cy+6), (249, cy-3)], PANEL if disabled else PRIMARY)
            line([(246, cy), (249, cy-3), (252, cy)], PANEL if disabled else PRIMARY)
            if pending:
                box(96, y+24, 228, 4, 2, SECONDARY)
                box(96, y+24, 228*min(1, age/33), 4, 2, PRIMARY)
            if failed:
                box(12, 201, 336, 31, 14, '#59272b')
                label(28, 216, 'Upload failed', 12, ERROR)
                label(313, 216, 'OK', 12, ERROR, True)
            player(False)
            clip = alpha = 1
            if start == 204 or accepted:
                seconds = age/60
                p = (1 + 18.4*seconds)*exp(-18.4*seconds)
                clip = (1 - p) if not accepted else p
                alpha = min(age/8, 1) if not accepted else max(0, 1-age/12.6)
            height = round(S * (153 if failed else 130 if pending else 118) * clip)
            layer = image.crop((0, 80*S, W*S, 80*S+height))
            d.rectangle(px(0, 80, W, H), fill=BG)
            if height > 0 and alpha > 0:
                image.paste(Image.blend(Image.new('RGB', layer.size, BG), layer, alpha), (0, (GRIP-34)*S-height))
            box(8, GRIP-26, 344, 52, 26, PANEL)
            label(27, GRIP, 'Message', 15, MUTED)
            dot(326, GRIP, 22, PRIMARY)
            mic(326, GRIP, FIELD)
            if start == 204 and age < 13:
                phase = age/12.6
                orbit = max(0, 1-phase/.78)
                settle = min((phase-.48)/.2, (1-phase)/.32)
                for sx, sy in ((1, 1), (-1, 1), (1, -1), (-1, -1)):
                    cx, cy = 326+sx*13.5, GRIP+sy*13.5
                    if orbit > 0:
                        light = mix(PANEL, PRIMARY, min(1, .4+phase*2.4, orbit*3))
                        head = (cx+(sx*10-sy*4*orbit)*orbit, cy+(sy*10+sx*4*orbit)*orbit)
                        tail = (cx+(sx*13.5-sy*6.8*orbit)*orbit, cy+(sy*13.5+sx*6.8*orbit)*orbit)
                        line([head, tail], light, 2.2)
                    if settle > 0:
                        line([(cx-4.5*sx, cy), (cx, cy), (cx, cy-4.5*sy)], mix(FIELD, PRIMARY, settle))

        label(12, 17, 'VOICE    /    SYNTHETIC COMPOSER', 9, SECONDARY, True)
        label(348, 17, '60 FPS', 9, SECONDARY, True, 'rm')
        label(12, 37, STAGES[start], 14, ON, True)
        if start < 204:
            capture()
        elif start < 528:
            review()
        else:
            player(True)
        return image.resize((W*2, H*2), Image.Resampling.LANCZOS)

    clip = out / 'study.mp4'
    with subprocess.Popen(['ffmpeg', '-loglevel', 'error', '-y', '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-s', f'{W*2}x{H*2}',
                           '-framerate', '60', '-i', '-', '-vcodec', 'libx264', '-threads', '2', '-crf', '15', '-pix_fmt', 'yuv420p',
                           '-movflags', '+faststart', str(clip)], stdin=subprocess.PIPE) as video:
        for n in range(620):
            video.stdin.write(frame(n).tobytes())
    if video.returncode:
        raise subprocess.CalledProcessError(video.returncode, video.args)
    select = '+'.join(f'eq(n\\,{n})' for n in (10, 62, 128, 168, 221, 266, 318, 342, 378, 429, 504, 574))
    subprocess.run(['ffmpeg', '-loglevel', 'error', '-y', '-i', str(clip), '-vf',
                    f'select={select},scale=420:-2,tile=3x4:padding=4:color=0x19262b', '-frames:v', '1', str(out / 'strip.png')], check=True)
