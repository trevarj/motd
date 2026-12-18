from math import cos, pi, sin
from pathlib import Path
import subprocess
import sys

OUT = Path('build/motion-studies/voice').resolve()
FRAMES = 20
SIDE = 96


def bake():
    import bpy
    from mathutils import Vector

    bpy.ops.wm.read_factory_settings(use_empty=True)
    scene = bpy.context.scene
    scene.world = bpy.data.worlds.new('Frost')
    scene.world.color = (.58,) * 3
    scene.render.engine = 'CYCLES'
    scene.cycles.device = 'CPU'
    scene.cycles.samples = 32
    scene.cycles.seed = 34
    scene.cycles.use_denoising = False
    scene.cycles.use_adaptive_sampling = False
    scene.cycles.max_bounces = 2
    scene.view_settings.view_transform = 'Standard'
    scene.render.use_persistent_data = True
    scene.render.film_transparent = True
    scene.render.image_settings.file_format = 'PNG'
    scene.render.image_settings.color_mode = 'RGBA'
    scene.render.resolution_percentage = 100
    scene.render.resolution_x = scene.render.resolution_y = SIDE * 2
    scene.render.fps = 60

    def link(name, data=None):
        obj = bpy.data.objects.new(name, data)
        scene.collection.objects.link(obj)
        return obj

    scene.camera = link('Overhead', bpy.data.cameras.new('Overhead'))
    scene.camera.location = (0, 0, 80)
    scene.camera.data.type = 'ORTHO'
    scene.camera.data.ortho_scale = 42

    for pos, power, size in [((-20, 12, 24), 9200, 15), ((30, -16, 5), 12000, 13), ((0, 0, -22), 11000, 28)]:
        lamp = link('Silver', bpy.data.lights.new('Softbox', 'AREA'))
        lamp.location = pos
        lamp.rotation_euler = (-Vector(pos)).to_track_quat('-Z', 'Y').to_euler()
        lamp.data.energy = power
        lamp.data.size = size

    glaze = bpy.data.materials.new('Pearl')
    glaze.use_nodes = True
    sockets = glaze.node_tree.nodes['Principled BSDF'].inputs
    sockets['Base Color'].default_value = (.58, .58, .58, 1)
    sockets['Roughness'].default_value = .34
    sockets['Metallic'].default_value = .32
    sockets['Coat Weight'].default_value = .28
    sockets['Alpha'].default_value = .49
    echo_glaze = glaze.copy()
    echo_glaze.node_tree.nodes['Principled BSDF'].inputs['Alpha'].default_value = .18

    def controller(name, keys):
        obj = link(name)
        for f, x, y, z in keys:
            obj.location = (x, y, z)
            obj.keyframe_insert('location', frame=f)
        return obj

    flight = controller('Sweep, focus, rebound', [
        (0, 0, 0, 0), (5, .047, .38, .6), (11, .17, .51, .87), (20, .38, .68, .47),
        (32, .63, .48, -.12), (43, .83, .39, .035), (54, .967, .18, 0), (60, 1, 0, 0),
    ])
    motion = bytearray()
    for frame in range(61):
        scene.frame_set(frame)
        x, y, z = flight.location
        motion.extend((round(x * 255), round(y * 255), round(z * 127) % 256))
    (OUT / 'voice_flight.motion').write_bytes(motion)

    carrier = controller('Pressure front', [
        (0, 12.5, .07, 0), (3, 14.4, .53, .72), (6, 16.2, .79, 1),
        (9, 16.7, .9, .87), (14, 16.1, .61, .44), (18, 15.9, .29, 0),
    ])
    reflection = controller('Return', [
        (0, 15, .14, 0), (2, 16, .27, 0), (6, 18.1, .38, .63),
        (10, 18.9, .67, 1), (15, 18.6, .54, .61), (19, 18.2, .3, 0),
    ])
    waves = []
    for side in (-1, 1):
        for echo in (False, True):
            tube = bpy.data.curves.new('Lenticular edge', 'CURVE')
            tube.dimensions = '3D'
            tube.bevel_depth = 1
            tube.bevel_resolution = 4
            tube.use_fill_caps = True
            tube.materials.append(echo_glaze if echo else glaze)
            spline = tube.splines.new('POLY')
            spline.points.add(48)
            link('Echo' if echo else 'Wave', tube)
            waves.append((side, echo, spline.points))

    for frame in range(FRAMES):
        scene.frame_set(frame)
        for side, echo, points in waves:
            radius, arc, pressure = (reflection if echo else carrier).location
            for i, p in enumerate(points):
                t = i / (len(points) - 1)
                phi = .065 + (.16 if echo else 0) + (2*t-1)*arc
                ripple = sin(2*pi*t - .28*frame + side*.38)
                r = radius + .46*ripple - .24*sin(pi*t)
                p.co = side*r*cos(phi), r*sin(phi), .67*ripple, 1
                p.radius = pressure * (.51 if echo else .81) * sin(pi*t)**.72 * (1+.21*ripple)
        scene.render.filepath = str(OUT / f'{frame}.png')
        bpy.ops.render.render(write_still=True)


def export():
    from PIL import Image

    OUT.mkdir(parents=True, exist_ok=True)
    subprocess.run(['blender', '--background', '--factory-startup', '--disable-autoexec', '--threads', '2',
                    '--python-exit-code', '1', '--python', __file__, '--', 'bake'], check=True, stdout=subprocess.DEVNULL)
    sheet = Image.new('RGBA', (SIDE*5, SIDE*4))
    for f in range(FRAMES):
        with Image.open(OUT / f'{f}.png') as image:
            tile = image.resize((SIDE, SIDE), Image.Resampling.LANCZOS)
            sheet.paste(tile, (f % 5 * SIDE, f // 5 * SIDE))
    sheet.save(OUT / 'voice_signal.webp', lossless=True, method=6)
    print('Voice signal:', (OUT / 'voice_signal.webp').stat().st_size, 'bytes;', sheet.width * sheet.height * 4,
          'decoded;', (OUT / 'voice_flight.motion').stat().st_size, 'bytes of curves')


if __name__ == '__main__':
    if sys.argv[-1] == 'bake':
        bake()
    else:
        export()
        from proof import render
        render(OUT)
