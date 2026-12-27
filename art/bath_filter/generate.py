"""Rebuild the circulation filter (循環ろ過器): an upright copper sand filter on legs, seen at four stages of clogging."""
import random
import sys
from pathlib import Path

here = Path(__file__).resolve().parent
sys.path.insert(0, str(here.parents[1] / 'tools'))
from fittings import ASSETS, BRASS, COPPER, DATA, IRON, MOD, RED, STEEL, Model, flat, metal, port, preview, save, then, write  # noqa: E402

# The sand behind the glass, from clean to choked, and the water over it.
SAND = [[(222, 200, 150), (206, 182, 130), (236, 218, 174)], [(206, 180, 126), (184, 156, 104), (218, 194, 142)],
        [(168, 138, 88), (142, 112, 68), (186, 156, 106)], [(106, 84, 56), (84, 64, 42), (126, 102, 70)]]
WATER = [(140, 196, 208), (142, 184, 184), (138, 160, 142), (118, 124, 96)]


def glass(stage):
    """A tall sight glass in a brass frame. Dirt lies on the sand and grows down into it."""
    def paint(c, side):
        metal(BRASS, 9)(c, side)
        rng = random.Random(f'sand{side}')
        top = 3
        for y in range(1, c.h - 1):
            for x in range(1, c.w - 1):
                if y < top:
                    c.put(x, y, WATER[stage])
                else:
                    dirty = SAND[min(3, stage + (1 if stage and y == top else 0))]
                    c.put(x, y, dirty[rng.randrange(3)])
        c.put(1, 1, (226, 240, 242))
    return paint


def dial(stage):
    """A pressure gauge: the needle climbs from green to red as the sand clogs."""
    def paint(c, side):
        metal(BRASS, 5)(c, side)
        face = (240, 236, 222)
        c.rect(1, 1, 5, 5, face)
        c.put(1, 1, (126, 166, 98))
        c.put(4, 1, (198, 70, 54))
        needle = [((2, 3), (1, 2)), ((2, 3), (2, 2)), ((2, 3), (3, 2)), ((2, 3), (3, 3), (4, 2))][stage]
        for x, y in needle:
            c.put(x, y, (52, 40, 40))
    return paint


def arrow(tones):
    def step(c):
        for x, y in ((3, 0), (4, 0), (3, 7), (4, 7)):
            c.put(x, y, tones[4])
    return step


def filter_model(stage):
    m = Model(128)
    for x in (3, 11):
        for z in (3, 11):
            m.box([x, 0, z], [x + 2, 3, z + 2], metal(IRON, 1), name='leg')
    m.round(1, [8, 7, 8], 11, 2, 11.5, COPPER, 'vessel', bands=(1, 7), caps=flat(COPPER[3]))
    m.round(1, [8, 12, 8], 12, 11, 12.5, BRASS, 'ring', caps=flat(BRASS[2]))
    m.round(1, [8, 13, 8], 9.5, 12.5, 13.8, COPPER, 'dome', caps=flat(COPPER[3]))
    m.round(1, [8, 14, 8], 5.5, 13.8, 14.8, COPPER, 'crown', caps=flat(COPPER[3]))
    # The backwash valve.
    m.box([7.5, 14.8, 7.5], [8.5, 15.4, 8.5], metal(STEEL, 1), name='stem')
    m.box([5.5, 15.2, 7.5], [10.5, 16, 8.5], metal(RED, 1), name='wheel')
    m.box([7.5, 15.2, 5.5], [8.5, 15.99, 10.5], metal(RED, 2), name='wheel')
    for side, x in (('west', 1.8), ('east', 13.2)):
        a, b = ([x, 3.5, 6], [x + 1, 10.5, 10])
        m.box(a, b, metal(BRASS, 6), name='sight glass', **{side: glass(stage)})
    # Water comes in at the back through a steel flange and leaves at the front through a brass one.
    for near, tones, name in ((True, BRASS, 'outlet'), (False, STEEL, 'inlet')):
        z = (1, 3) if near else (13, 15)
        m.box([5, 5, z[0]], [11, 11, z[1]], metal(COPPER, 7), name=f'{name} pipe')
        z = (0, 1.5) if near else (14.5, 16)
        m.box([4, 4, z[0]], [12, 12, z[1]], metal(tones, 8), name=f'{name} flange', **{'north' if near else 'south': then(port(tones), arrow(tones))})
    m.box([5, 12, 1.6], [11, 16, 2.6], metal(BRASS, 5), name='gauge', faces=('south', 'west', 'east', 'up', 'down', 'north'), north=dial(stage))
    m.box([7, 13, 2.6], [9, 14, 5], metal(BRASS, 6), name='gauge pipe')
    return m


if __name__ == '__main__':
    models = [filter_model(stage) for stage in range(4)]
    for stage, model in enumerate(models):
        name = f'bath_filter_{stage}'
        save(model.image, here, name)
        if stage == 0:
            base = model.json(f'{MOD}:block/{name}')
            write(ASSETS / 'models/block/bath_filter.json', base)
            write(here / 'bath_filter.model.json', base)
        else:
            write(ASSETS / f'models/block/bath_filter_{stage}.json', {'parent': f'{MOD}:block/bath_filter',
                  'textures': {'sheet': f'{MOD}:block/{name}', 'particle': f'{MOD}:block/{name}'}})
    write(ASSETS / 'models/item/bath_filter.json', {'parent': f'{MOD}:block/bath_filter'})
    write(ASSETS / 'blockstates/bath_filter.json', {'variants': {
        f'clog={stage},facing={side}': {'model': f'{MOD}:block/bath_filter' + (f'_{stage}' if stage else ''), **({'y': y} if y else {})}
        for side, y in (('north', 0), ('east', 90), ('south', 180), ('west', 270)) for stage in range(4)}})
    write(DATA / 'recipe/bath_filter.json', {
        'neoforge:conditions': [{'type': 'neoforge:mod_loaded', 'modid': 'create'}],
        'type': 'minecraft:crafting_shaped', 'category': 'misc', 'pattern': [' V ', 'PTP', 'SSS'],
        'key': {'V': {'item': 'create:fluid_valve'}, 'P': {'item': 'create:fluid_pipe'}, 'T': {'item': 'create:fluid_tank'}, 'S': {'tag': 'minecraft:sand'}},
        'result': {'id': f'{MOD}:bath_filter', 'count': 1}})
    if len(sys.argv) > 1:
        preview([(models[0].elements, models[0].image), (models[3].elements, models[3].image)], sys.argv[1])
