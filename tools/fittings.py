"""Shared by art/bath_spout, art/bath_filter and art/bath_heater: builds a model out of boxes and paints every face of it on one sheet.

Each face gets its own place on the sheet, at one pixel of the sheet to a pixel of the block, so the edges of every part can be shaded.
"""
import json
import math
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
MOD = 'japanese_hot_springs'
RES = ROOT / 'src/main/resources'
ASSETS = RES / 'assets' / MOD
DATA = RES / 'data' / MOD
CREDIT = 'Japanese Hot Springs'

# Five tones each: deepest, shade, body, light, highlight. They lie close together, as in Create's own copper and brass.
COPPER = [(128, 64, 46), (162, 86, 61), (190, 105, 75), (209, 121, 90), (226, 133, 106)]
PATINA = [(92, 48, 40), (118, 62, 47), (138, 74, 54), (154, 85, 62), (170, 96, 71)]
BRASS = [(138, 94, 60), (182, 134, 80), (210, 165, 92), (232, 189, 103), (250, 218, 124)]
STEEL = [(84, 88, 94), (108, 113, 120), (130, 136, 143), (152, 158, 165), (176, 182, 188)]
IRON = [(42, 42, 46), (54, 55, 60), (66, 68, 74), (80, 82, 88), (96, 98, 104)]
BLUE = [(26, 44, 74), (42, 74, 116), (62, 108, 158), (92, 142, 190), (146, 188, 220)]
RED = [(104, 34, 30), (136, 46, 38), (160, 57, 46), (180, 70, 56), (198, 88, 72)]
STONE = [(92, 92, 95), (120, 120, 123), (148, 148, 151), (168, 168, 171), (192, 192, 195)]
DARK = (22, 18, 18)

SIDES = ('north', 'south', 'west', 'east', 'up', 'down')
NORMAL = {'north': (2, 0), 'south': (2, 1), 'west': (0, 0), 'east': (0, 1), 'down': (1, 0), 'up': (1, 1)}


def write(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')


class Canvas:
    """The place of one face on the sheet."""

    def __init__(self, image, x, y, w, h):
        self.image, self.x, self.y, self.w, self.h = image, x, y, w, h

    def put(self, x, y, color):
        if 0 <= x < self.w and 0 <= y < self.h:
            self.image.putpixel((self.x + x, self.y + y), tuple(color) + (255,))

    def rect(self, x0, y0, x1, y1, color):
        for y in range(y0, y1):
            for x in range(x0, x1):
                self.put(x, y, color)


def sheen(tones, value):
    """The colour at a brightness from 0 (outline) to 4 (highlight), in half steps, so a gradient stays a few clean bands."""
    value = max(0, min(4, round(value * 2) / 2))
    low = int(value)
    if value == low:
        return tones[low]
    return tuple((p + q) // 2 for p, q in zip(tones[low], tones[low + 1]))


def lit(at, length, row=0):
    """The light along a strip of metal as Create's copper has it: brightest about the middle and falling off gently to both ends. The edge
    of a tone steps a pixel to one side every few rows, so it reads as metal and not as stripes."""
    if length < 3:
        return 2.5
    off = abs(at + (row // 3 % 2) - (length - 1) / 2) / (length / 2)
    return 3.5 if off < .25 else 3 if off < .5 else 2.5 if off < .75 else 2


def metal(tones, dull=0.):
    """Copper or brass sheet after Create's: close tones, no grain, and no dark line along any edge. Upright faces and narrow strips are
    brightest about the middle; a broad level face has light edges round a field of soft slanting bands. {@code dull} evens it out."""
    def paint(c, side):
        broad = side in ('up', 'down') and c.w > 4 and c.h > 4
        for y in range(c.h):
            for x in range(c.w):
                if broad:
                    if min(x, y, c.w - 1 - x, c.h - 1 - y) == 0:
                        value = lit(x, c.w) if y in (0, c.h - 1) else lit(y, c.h)
                    else:
                        value = (2, 2.5, 3, 2.5)[(x + y) // 2 % 4]
                elif c.h > 2 * c.w and c.w < 3 or side in ('up', 'down') and c.h > c.w:
                    value = lit(y, c.h, x)
                else:
                    value = lit(x, c.w, y)
                    if y == 0 and c.h > 2:
                        value += .5
                c.put(x, y, sheen(tones, 2.5 + (value - 2.5) * (1 - dull)))
    return paint


def facet(tones, tone, axis, bands=()):
    """One side of a round vessel lying along an axis: a tone that turns with the side, a little brighter about the middle of its length.
    Bands are raised hoops round it, lighter than the rest."""
    def paint(c, side):
        for y in range(c.h):
            for x in range(c.w):
                k, n, row = (y, c.h, x) if axis == 1 else (x, c.w, y)
                value = tone + (lit(k, n, row) - 2.75) / 2
                if axis == 1 and y in bands:
                    value = tone + 1
                c.put(x, y, sheen(tones, value))
    return paint


def flat(color):
    def paint(c, side):
        c.rect(0, 0, c.w, c.h, color)
    return paint


def then(first, *more):
    """Paints one thing over another; what follows takes the canvas alone."""
    def paint(c, side):
        first(c, side)
        for step in more:
            step(c)
    return paint


def rivets(tones, inset=1):
    def paint(c):
        for x in (inset, c.w - 1 - inset):
            for y in (inset, c.h - 1 - inset):
                c.put(x, y, tones[4])
    return paint


def port(tones):
    """The open end of a pipe, eight pixels wide with a ring round it, as Create's own pipes end."""
    def paint(c, side):
        metal(tones)(c, side)
        x0, y0 = (c.w - 4) // 2, (c.h - 4) // 2
        c.rect(x0 - 1, y0 - 1, x0 + 5, y0 + 5, tones[1])
        c.rect(x0, y0, x0 + 4, y0 + 4, DARK)
        c.rect(x0, y0 + 3, x0 + 4, y0 + 4, (44, 34, 32))
    return paint


class Model:
    def __init__(self, size=64):
        self.size = size
        self.image = Image.new('RGBA', (size, size), (0, 0, 0, 0))
        self.at = [0, 0, 0]
        self.elements = []

    def place(self, w, h):
        x, y, row = self.at
        if x + w > self.size:
            x, y, row = 0, y + row, 0
        if y + h > self.size:
            raise ValueError('The sheet is full')
        self.at = [x + w, y, max(row, h)]
        return x, y

    def box(self, a, b, paint, rotation=None, faces=SIDES, name=None, **own):
        """A box from a to b. {@code own} gives a single face a painter of its own."""
        size = [b[i] - a[i] for i in range(3)]
        out = {}
        for side in faces:
            axis, far = NORMAL[side]
            u, v = {0: (2, 1), 1: (0, 2), 2: (0, 1)}[axis]
            w, h = max(1, math.ceil(size[u] - .01)), max(1, math.ceil(size[v] - .01))
            x, y = self.place(w, h)
            own.get(side, paint)(Canvas(self.image, x, y, w, h), side)
            k = 16 / self.size
            out[side] = {'uv': [round(x * k, 4), round(y * k, 4), round((x + size[u]) * k, 4), round((y + size[v]) * k, 4)], 'texture': '#sheet'}
            if b[axis] == 16 and far or a[axis] == 0 and not far:
                out[side]['cullface'] = side
        element = {'from': list(a), 'to': list(b), 'faces': out}
        if name:
            element['name'] = name
        if rotation:
            element['rotation'] = rotation
            for face in out.values():
                face.pop('cullface', None)
        self.elements.append(element)
        return element

    def round(self, axis, center, width, start, end, tones, bands=(), caps=None):
        """An eight-sided vessel along an axis (0 x, 1 y), {@code width} across. Its ends are closed with {@code caps}."""
        s = width * math.tan(math.pi / 8)
        lo, hi = width / 2, s / 2
        # Lit from above (or, standing upright, from the north and west).
        across = [i for i in range(3) if i != axis]
        shade = {0: {'up': 3, 'down': 1.5, 'north': 2.5, 'south': 2.5}, 1: {'north': 3, 'west': 2.5, 'east': 2.5, 'south': 2.5}}[axis]
        for wide in across:
            thin = across[1 - across.index(wide)]
            for turned in (False, True):
                a, b = [0, 0, 0], [0, 0, 0]
                a[axis], b[axis] = start, end
                a[wide], b[wide] = center[wide] - lo, center[wide] + lo
                a[thin], b[thin] = center[thin] - hi, center[thin] + hi
                ends = [side for side in SIDES if NORMAL[side][0] == wide]
                own = {}
                for side in ends:
                    tone = shade[side] - (.5 if turned and side in ('down', 'south') else 0)
                    own[side] = facet(tones, tone, axis, bands)
                shown = list(ends)
                if caps:
                    shown += [side for side in SIDES if NORMAL[side][0] == axis]
                    # The four slabs of an end lie a hair apart, so none flickers through another.
                    shift = .004 * (2 * across.index(wide) + turned)
                    a[axis] -= shift
                    b[axis] += shift
                a, b = [round(v, 4) for v in a], [round(v, 4) for v in b]
                rotation = {'origin': [float(v) for v in center], 'axis': 'xyz'[axis], 'angle': 45} if turned else None
                self.box(a, b, caps or facet(tones, 2, axis), rotation, shown, **own)

    def json(self, texture, parent='minecraft:block/block', **extra):
        return {'credit': CREDIT, 'parent': parent, 'textures': {'sheet': texture, 'particle': texture}, 'elements': self.elements, **extra}


def turned(elements):
    """The elements turned a quarter about the upright axis: what was east is south (as y=90 in a block state)."""
    side = {'north': 'east', 'east': 'south', 'south': 'west', 'west': 'north', 'up': 'up', 'down': 'down'}
    out = []
    for element in elements:
        a, b = element['from'], element['to']
        new = {'from': [round(16 - b[2], 4), a[1], a[0]], 'to': [round(16 - a[2], 4), b[1], b[0]], 'faces': {}}
        for face, value in element['faces'].items():
            value = dict(value)
            if face in ('up', 'down'):
                value['rotation'] = (value.get('rotation', 0) + (90 if face == 'up' else 270)) % 360
                if value['rotation'] == 0:
                    value.pop('rotation')
            if 'cullface' in value:
                value['cullface'] = side[value['cullface']]
            new['faces'][side[face]] = value
        if 'rotation' in element:
            r = element['rotation']
            o = r['origin']
            axis = {'x': 'z', 'z': 'x', 'y': 'y'}[r['axis']]
            # x turns onto z, z onto -x.
            new['rotation'] = {'origin': [16 - o[2], o[1], o[0]], 'axis': axis, 'angle': -r['angle'] if r['axis'] == 'z' else r['angle']}
        out.append(new)
    return out


def save(image, art, name):
    path = ASSETS / f'textures/block/{name}.png'
    image.save(path)
    image.save(art / f'{name}.png')


def preview(models, path, yaw=35, pitch=28, scale=14, back=(150, 170, 160)):
    """A rough picture of the models side by side, to look at while drawing them. Not part of what is delivered."""
    pictures = []
    for elements, sheets in models:
        pictures.append(_picture(elements, sheets, yaw, pitch, scale, back))
    w = sum(p.width for p in pictures)
    h = max(p.height for p in pictures)
    out = Image.new('RGB', (w, h), back)
    x = 0
    for p in pictures:
        out.paste(p, (x, 0))
        x += p.width
    out.save(path)


def _picture(elements, sheet, yaw, pitch, scale, back):
    import numpy as np
    size = 30 * scale
    color = np.zeros((size, size, 3), np.uint8)
    color[:] = back
    depth = np.full((size, size), -1e9)
    cy, sy = math.cos(math.radians(yaw)), math.sin(math.radians(yaw))
    cp, sp = math.cos(math.radians(pitch)), math.sin(math.radians(pitch))

    def view(p):
        x, y, z = p[0] - 8, p[1] - 9, p[2] - 8
        # Looking from the north-west down.
        x, z = -x, -z
        x, z = x * cy + z * sy, -x * sy + z * cy
        y, z = y * cp - z * sp, y * sp + z * cp
        return x, y, z
    pixels = sheet.convert('RGBA').load()
    for e in elements:
        a, b = e['from'], e['to']
        for side, face in e['faces'].items():
            axis, far = NORMAL[side]
            k = b[axis] if far else a[axis]
            corners = {
                'north': [(b[0], b[1], k), (a[0], b[1], k), (a[0], a[1], k)], 'south': [(a[0], b[1], k), (b[0], b[1], k), (b[0], a[1], k)],
                'west': [(k, b[1], a[2]), (k, b[1], b[2]), (k, a[1], b[2])], 'east': [(k, b[1], b[2]), (k, b[1], a[2]), (k, a[1], a[2])],
                'up': [(a[0], k, a[2]), (b[0], k, a[2]), (b[0], k, b[2])], 'down': [(a[0], k, b[2]), (b[0], k, b[2]), (b[0], k, a[2])]}[side]
            if 'rotation' in e:
                r = e['rotation']
                t = math.radians(r['angle'])
                o = r['origin']

                def spin(p):
                    d = [p[i] - o[i] for i in range(3)]
                    c, s = math.cos(t), math.sin(t)
                    if r['axis'] == 'x':
                        d = [d[0], d[1] * c - d[2] * s, d[1] * s + d[2] * c]
                    elif r['axis'] == 'y':
                        d = [d[0] * c + d[2] * s, d[1], -d[0] * s + d[2] * c]
                    else:
                        d = [d[0] * c - d[1] * s, d[0] * s + d[1] * c, d[2]]
                    return tuple(d[i] + o[i] for i in range(3))
                corners = [spin(p) for p in corners]
            p0, p1, p2 = (np.array(view(p)) for p in corners)
            du, dv = p1 - p0, p2 - p1
            normal = np.cross(dv, du)
            if normal[2] <= 0:
                continue
            n = normal / np.linalg.norm(normal)
            light = .62 + .38 * max(0, n[1]) + .12 * n[0]
            steps_u = max(2, int(np.hypot(*du[:2]) * scale * 1.5))
            steps_v = max(2, int(np.hypot(*dv[:2]) * scale * 1.5))
            u0, v0, u1, v1 = face['uv']
            rot = face.get('rotation', 0)
            for i in range(steps_u):
                for j in range(steps_v):
                    fu, fv = (i + .5) / steps_u, (j + .5) / steps_v
                    p = p0 + du * fu + dv * fv
                    X, Y = int(size / 2 + p[0] * scale), int(size / 2 - p[1] * scale)
                    if not (0 <= X < size and 0 <= Y < size) or p[2] <= depth[Y, X]:
                        continue
                    tu, tv = {0: (fu, fv), 90: (fv, 1 - fu), 180: (1 - fu, 1 - fv), 270: (1 - fv, fu)}[rot]
                    q = pixels[min(sheet.width - 1, int((u0 + (u1 - u0) * tu) / 16 * sheet.width)), min(sheet.height - 1, int((v0 + (v1 - v0) * tv) / 16 * sheet.height))]
                    if q[3] < 128:
                        continue
                    depth[Y, X] = p[2]
                    color[Y, X] = [min(255, int(q[c] * light)) for c in range(3)]
    return Image.fromarray(color)
