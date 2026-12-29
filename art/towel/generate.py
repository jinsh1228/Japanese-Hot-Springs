"""Textures, models, block states and names of the towel: a folded onsen towel with indigo bands and a red hot spring mark, and the same towel wet,
slumped, with one end hanging and dripping. Set down as a block, the wet one's end lies flat.

Run from the repository root: python3 art/towel/generate.py (needs Pillow).
"""
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path[:0] = [str(HERE.parents[1] / 'tools')]
from block_art import ASSETS, TURN, NS, Art, Tile, box, build, translate, write  # noqa: E402

art = Art(HERE)

# Columns of the two indigo bands, counted from the west end of the towel: a broad one and a thin one beside it.
BANDS = {3: 0, 4: 0, 6: 1}
# The hot spring mark as it is read: wisps of steam over a bowl. Two wisps, for three would merge into a check at this size.
MARK = ('..r..r.',
        '.r..r..',
        '.r..r..',
        '..r..r.',
        'r.....r',
        'r.....r',
        '.rrrrr.')

DRY = dict(cloth='eceae4', hollow='d8d6d2', seam='b4b2b4', bands=('35619f', '4d7cb8'), mark='bd3f36')
WET = dict(cloth='a3b4c8', hollow='8ea0b8', seam='6c7d98', bands=('27477a', '36598f'), mark='8d3b4a')


def cloth(colors, column):
    """A canvas of the towel's cloth; column(u) tells which column of the towel (west to east) the pixel column u of this face shows."""
    t = Tile(colors['cloth'])
    for u in range(16):
        band = BANDS.get(column(u))
        if band is not None:
            t.rect(u, 0, u, 15, colors['bands'][band])
    return t


def textures(prefix, colors):
    top = cloth(colors, lambda u: u)
    # The mark sits in the plain part, east of the bands, and is read from the fold's side: half a turn on the texture.
    top.draw(7, 4, [row[::-1] for row in MARK[::-1]], {'r': colors['mark']})
    art.texture(f'{prefix}_top', top)
    # The fold seen from the front: the north face runs from east to west, and the cloth turns under in a shadow.
    fold = cloth(colors, lambda u: 15 - u)
    for u in range(16):
        if BANDS.get(15 - u) is None:
            fold[u, 15] = colors['hollow']
            fold[u, 14] = colors['hollow']
    art.texture(f'{prefix}_fold', fold)
    # The open edges show the layers: a line of shadow where one lies on the other (the face's rows count down from 16 - y).
    for name, column in (('edge_south', lambda u: u), ('edge_end', lambda u: -1)):
        edge = cloth(colors, column)
        for u in range(16):
            for v, color in ((14, colors['seam']), (15, colors['hollow'])):
                if BANDS.get(column(u)) is None:
                    edge[u, v] = color
        art.texture(f'{prefix}_{name}', edge)


def faces(prefix, **more):
    return dict(up=f'{prefix}_top', down=f'{prefix}_top', north=f'{prefix}_fold', south=f'{prefix}_edge_south',
                west=f'{prefix}_edge_end', east=f'{prefix}_edge_end', **more)


def display(lift, frame=-3, head=1):
    """A towel lies low in its block, so every view lifts it back to the middle. lift: how far its middle lies under the block's;
    frame: how far it stands out of an item frame, more for a thinner towel so that the frame does not swallow it;
    head: how wide it is on a head, so that a hanging end clears the hair."""
    def view(rotation, scale, x=0, y=0, z=0):
        return {'rotation': list(rotation), 'translation': [x, round(y + lift * scale[1], 2), z], 'scale': list(scale[0])}

    def even(s):
        return ([s, s, s], s)

    return {
        # On top of a head: the head view is .625 of a block's size and centred on the head, whose top is 6.4 of its units up.
        'head': {'rotation': [0, 0, 0], 'translation': [0, 15.2, 0], 'scale': [head, 1, head]},
        'gui': view((30, 225, 0), even(.95), y=-.5 if lift > 6 else 0),
        'ground': view((0, 0, 0), even(.4), y=1),
        # Flat against the frame, its top towards the viewer.
        'fixed': {'rotation': [-90, 0, 0], 'translation': [0, 0, frame], 'scale': [.8, .8, .8]},
        'thirdperson_righthand': view((75, 45, 0), even(.45)),
        'thirdperson_lefthand': view((75, 45, 0), even(.45)),
        'firstperson_righthand': view((10, 45, 0), even(.5), y=1),
        'firstperson_lefthand': view((10, 225, 0), even(.5), y=1),
    }


def item(name, obj):
    write(HERE / 'models/item' / (name + '.json'), obj)
    write(ASSETS / 'models/item' / (name + '.json'), obj)


def block(name, boxes):
    """The towel set down: its model, turned to each facing."""
    art.model(name, boxes)
    write(ASSETS / 'blockstates' / (name + '.json'), {'variants': {
        f'facing={facing}': {'model': f'{NS}:block/{name}', **({'y': y} if y else {})} for facing, y in TURN.items()}})


def worn(name, colors):
    """The towel around a body (64x64, laid out for TowelWrap). Its end lies on top at the wearer's right, with the bands beside it, and the mark
    is on the back."""
    sheet = Tile(None, 64, 64)
    # Soft folds down the cloth, at uneven distances around the 24 columns of a body: wearer's right side, front, left side, back.
    folds = (1, 11, 13, 17, 21)

    def wrap(u, v, w, h, d, start, flap=(), low=0):
        """The four sides of a box and its ends. start: the column of the body its sides begin at; flap: where on the box the towel's end is;
        low: the row of the towel the box begins at."""
        for x in range(2 * (w + d)):
            column = (start(x)) % 24
            for y in range(h):
                sheet[u + x, v + d + y] = colors['cloth']
                if column in folds and (low + y) % 11 > 1:
                    sheet.tint(u + x, v + d + y, .94)
        for x in flap:
            sheet.rect(u + x, v + d, u + x, v + d + h - 1, colors['seam'])
            for band, shade in ((2, 0), (3, 0), (5, 1)):
                sheet.rect(u + x + band, v + d, u + x + band, v + d + h - 1, colors['bands'][shade])
        sheet.rect(u + d, v, u + d + w - 1, v + d - 1, colors['cloth'])
        sheet.rect(u + d + w, v, u + d + 2 * w - 1, v + d - 1, colors['hollow'])

    def hem(u, v, w, h, d):
        sheet.rect(u, v + d + h - 1, u + 2 * (w + d) - 1, v + d + h - 1, colors['hollow'])

    def cap(u, v, w, d):
        # The skirt stands out a hair under the body: its upper end is in the shade, or it would be a bright line across the hip.
        for x in range(u + d, u + d + w):
            for y in range(v, v + d):
                sheet[x, y] = colors['seam']
                sheet.tint(x, y, .75)

    def half(front):
        # Sides of two pixels: the front half has the front parts of the body's sides, the back half the back parts.
        starts = [2, 3, *range(4, 12), 12, 13] if front else [14, 15, *[0] * 8, 0, 1, *range(16, 24)]
        return lambda x: starts[x] if x < len(starts) else 0

    whole = lambda x: x  # noqa: E731
    # Around the chest, with its rolled edge.
    wrap(0, 0, 8, 10, 4, whole, flap=(2,))
    wrap(24, 0, 8, 1, 4, whole)
    wrap(24, 5, 8, 4, 2, half(True), flap=(0,), low=10)
    wrap(44, 5, 8, 4, 2, half(False), low=10)
    wrap(24, 11, 4, 4, 4, whole)
    # Around the waist.
    wrap(0, 24, 8, 3, 4, whole, flap=(2,))
    wrap(24, 24, 8, 1, 4, whole)
    wrap(0, 32, 8, 8, 2, half(True), flap=(0,), low=3)
    wrap(20, 32, 8, 8, 2, half(False), low=3)
    wrap(40, 32, 4, 8, 4, whole)
    for box_ in ((24, 5, 8, 4, 2), (44, 5, 8, 4, 2), (24, 11, 4, 4, 4), (0, 32, 8, 8, 2), (20, 32, 8, 8, 2), (40, 32, 4, 8, 4)):
        hem(*box_)
        cap(*box_[:3], box_[4])
    # The rolled edge throws a line of shadow on the cloth under it; the end is tucked in there.
    for u, v in ((0, 5), (0, 29)):
        sheet.rect(u, v, u + 23, v, colors['hollow'])
    for u, v in ((24, 4), (24, 28)):
        sheet.rect(u + 5, v, u + 6, v, colors['seam'])
    sheet.draw(16, 6, MARK, {'r': colors['mark']})
    sheet.draw(32, 34, MARK, {'r': colors['mark']})
    for path in (HERE / (name + '_worn.png'), ASSETS / 'textures/entity/clothing' / (name + '.png')):
        sheet.im.save(path)


worn('towel', DRY)
worn('wet_towel', WET)
textures('towel', DRY)
textures('wet_towel', WET)

# Dry: two thick layers, joined at the front by a rounded fold.
P = faces('towel')
T = P['up']
block('towel', [
    box(T, 2, 0, 3, 14, 2, 13, faces=P),
    box(T, 2, 2, 3, 14, 4, 12.5, faces=P),
    box(T, 2, .5, 2, 14, 3.5, 3, faces=P, skip=('south',)),
])
item('towel', {'parent': f'{NS}:block/towel', 'display': display(lift=6)})

# Wet: thinner and heavy, sunk at the east end.
W = faces('wet_towel')
T = W['up']
heap = [
    box(T, 2, 0, 3, 14, 1.5, 13, faces=W),
    box(T, 2, 1.5, 3, 8, 3, 12.5, faces=W),
    box(T, 8, 1.5, 3, 14, 2.5, 12.5, faces=W),
    box(T, 2, .25, 2, 14, 2.5, 3, faces=W, skip=('south',)),
]
block('wet_towel', heap + [box(T, 14, 0, 4, 15.5, .5, 12, faces=W)])

# In the hand, that end hangs over and drips.
drop = Tile('78b4ec')
drop.rect(0, 0, 0, 0, 'cfeaff')
art.texture('wet_towel_drop', drop)
dot = {f: (0, 0, 2, 2) for f in ('down', 'up', 'north', 'south', 'west', 'east')}
item('wet_towel', build(heap + [
    box(T, 14, -3, 4, 15, 1.5, 12, faces=W, uv={f: (0, 0, 8, 5) for f in ('north', 'south', 'west', 'east')}),
    box('wet_towel_drop', 14, -5.5, 5, 15, -4, 6, uv=dot),
    box('wet_towel_drop', 14, -4.75, 9.5, 15, -3.75, 10.5, uv=dot),
], display=display(lift=6.5, frame=-4.2, head=1.2)))

translate({'towel': ('タオル', 'Towel'), 'wet_towel': ('濡れたタオル', 'Wet Towel')})
