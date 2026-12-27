"""Rebuild the bath spout (湯口): the rim block and the copper mouth in its two places, their textures and the block state."""
import copy
import random
import sys
from pathlib import Path

here = Path(__file__).resolve().parent
sys.path.insert(0, str(here.parents[1] / 'tools'))
from fittings import ASSETS, BRASS, COPPER, DARK, MOD, PATINA, STONE, CREDIT, Canvas, Model, flat, metal, preview, rivets, save, sheen, then, write  # noqa: E402
from PIL import Image  # noqa: E402


def rim(seed, top=False):
    """Honed stone: a clean chamfer round a smooth field, with a few long, faint strokes of the hone and no specks."""
    image = Image.new('RGBA', (16, 16))
    c = Canvas(image, 0, 0, 16, 16)
    rng = random.Random(seed)
    strokes = set()
    for y in rng.sample(range(3, 13), 5):
        length = rng.randint(4, 8)
        start = rng.randint(2, 14 - length)
        strokes.update((x, y) for x in range(start, start + length))
    for y in range(16):
        for x in range(16):
            border = min(x, y, 15 - x, 15 - y)
            if border == 0:
                color = STONE[4] if y == 0 or x == 0 and not top else STONE[1] if y == 15 or x == 15 else STONE[3]
            elif border == 1:
                color = STONE[1] if y == 1 or x == 1 else STONE[3]
            else:
                color = sheen(STONE, 2.5 if (x, y) in strokes else 2)
            c.put(x, y, color)
    return image


def trough(model, floor, front, back, wall):
    """An open copper channel six pixels wide, running out over the bath."""
    copper = metal(COPPER)
    model.box([5, floor - 1, front], [11, floor, back], copper, name='channel floor', up=metal(PATINA, .5))
    for x in (5, 10):
        inside = 'east' if x == 5 else 'west'
        model.box([x, floor, front], [x + 1, floor + wall, back], copper, name='channel side', **{inside: metal(PATINA, .5)})


def raised():
    """On top of the rim: a box the water wells up in, open above, and the channel out of it."""
    m = Model()
    copper = metal(COPPER)
    m.box([3, 16, 4], [13, 17, 14], copper, name='foot', up=then(metal(COPPER), rivets(COPPER, 0)))
    m.box([4, 17, 5], [12, 18, 13], copper, name='box floor', up=flat(PATINA[1]))
    well = metal(PATINA, .5)
    m.box([4, 18, 12], [12, 22, 13], copper, name='box back', north=well)
    m.box([4, 18, 5], [5, 22, 12], copper, name='box west', east=well)
    m.box([11, 18, 5], [12, 22, 12], copper, name='box east', west=well)
    for x in (5, 10):
        m.box([x, 18, 5], [x + 1, 22, 6], copper, name='box front', south=well)
    m.box([6, 20.5, 5], [10, 22, 6], copper, name='box lintel', south=well)
    rim_ = metal(BRASS)
    m.box([3.5, 21, 12.5], [12.5, 22.5, 13.5], rim_, name='band back')
    m.box([3.5, 21, 4.5], [12.5, 22.5, 5.5], rim_, name='band front')
    m.box([3.5, 21, 5.5], [4.5, 22.5, 12.5], rim_, name='band west')
    m.box([11.5, 21, 5.5], [12.5, 22.5, 12.5], rim_, name='band east')
    trough(m, 18, -4, 5, 2)
    return m


def low():
    """In the front of the rim, for a spout with something on top."""
    m = Model()

    def hole(c):
        c.rect(2, 1, 6, 5, DARK)
        c.rect(1, 1, 2, 5, COPPER[1])
        c.rect(6, 1, 7, 5, COPPER[1])
        c.rect(1, 0, 7, 1, COPPER[4])
    m.box([4, 9, -1], [12, 15, 0], metal(COPPER), name='plate', north=then(metal(COPPER), hole))
    trough(m, 11.5, -4, -1, 1.5)
    return m


if __name__ == '__main__':
    art_models = {}
    for name, image in (('bath_spout_side', rim(11)), ('bath_spout_front', rim(12)), ('bath_spout_top', rim(13, True))):
        save(image, here, name)
    parts = {'bath_spout_mouth': raised(), 'bath_spout_mouth_low': low()}
    for name, model in parts.items():
        save(model.image, here, name)
        art_models[name] = model.json(f'{MOD}:block/{name}')
    block = {'credit': CREDIT, 'parent': 'minecraft:block/orientable', 'textures': {
        'top': f'{MOD}:block/bath_spout_top', 'front': f'{MOD}:block/bath_spout_front', 'side': f'{MOD}:block/bath_spout_side'}}
    art_models['bath_spout'] = block
    # In the hand the mouth stands on its rim.
    item = copy.deepcopy(parts['bath_spout_mouth'].json(f'{MOD}:block/bath_spout_mouth'))
    item['textures'].update({'side': block['textures']['side'], 'top': block['textures']['top'], 'particle': block['textures']['side']})
    item['elements'].insert(0, {'from': [0, 0, 0], 'to': [16, 16, 16], 'faces': {
        side: {'uv': [0, 0, 16, 16], 'texture': '#top' if side == 'up' else '#side'} for side in ('north', 'south', 'west', 'east', 'up', 'down')}})
    item['display'] = {'gui': {'rotation': [30, 225, 0], 'translation': [0, -1.5, 0], 'scale': [.54, .54, .54]}}
    write(ASSETS / 'models/item/bath_spout.json', item)
    for name, model in art_models.items():
        write(ASSETS / f'models/block/{name}.json', model)
        write(here / f'{name}.model.json', model)
    write(ASSETS / 'blockstates/bath_spout.json', {'variants': {
        f'facing={side}': {'model': f'{MOD}:block/bath_spout', **({'y': y} if y else {})}
        for side, y in (('north', 0), ('east', 90), ('south', 180), ('west', 270))}})
    if len(sys.argv) > 1:
        cube = Model()
        cube.box([0, 0, 0], [16, 16, 16], metal(STONE))
        sheets = []
        for part in parts.values():
            # Both on one sheet for the picture.
            both = Image.new('RGBA', (128, 64))
            both.paste(cube.image, (0, 0))
            both.paste(part.image, (64, 0))
            shown = []
            for shift, model in ((0, cube), (8, part)):
                for e in copy.deepcopy(model.elements):
                    for f in e['faces'].values():
                        f['uv'] = [f['uv'][0] / 2 + shift, f['uv'][1], f['uv'][2] / 2 + shift, f['uv'][3]]
                    shown.append(e)
            sheets.append((shown, both))
        preview(sheets, sys.argv[1])
