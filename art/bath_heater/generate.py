"""Rebuild the bath heater (湯沸かし器): the coil on a Create boiler that warms bath water, with its recipe, drops and tags."""
import copy
import json
import sys
from pathlib import Path

here = Path(__file__).resolve().parent
sys.path.insert(0, str(here.parents[1] / 'tools'))
from fittings import ASSETS, BLUE, BRASS, COPPER, DATA, IRON, MOD, RED, RES, Model, flat, metal, port, preview, rivets, save, then, turned, write  # noqa: E402


def dial(c):
    """The plate the temperature is set on, with a scale from cool to hot along its edge."""
    c.rect(1, 1, c.w - 1, c.h - 1, (62, 50, 46))
    scale = [BLUE[3], BLUE[4], (226, 220, 206), (236, 190, 140), RED[4], RED[3], RED[2]]
    for x, color in enumerate(scale):
        c.put(x + 1, c.h - 2, color)


def heater():
    """Standing on a tank, with the cold side to the west and the hot side to the east."""
    m = Model(128)
    copper = metal(COPPER, 1)
    m.box([2, 0, 2], [14, 1.5, 14], copper, name='foot', up=then(copper, rivets(COPPER)))
    m.box([3, 1.5, 3], [13, 2.5, 13], metal(BRASS, 2), name='gasket')
    # Two risers bring the steam up into the shell.
    for x in (4, 9):
        m.box([x, 2.5, 5], [x + 3, 5, 11], metal(IRON, x), name='riser')
    m.round(0, [8, 8, 8], 9, 2.5, 13.5, COPPER, 'shell', caps=flat(COPPER[2]))
    for x in (4, 10):
        m.round(0, [8, 8, 8], 10, x, x + 2, BRASS, f'band{x}', caps=flat(BRASS[2]))
    # Painted flanges tell the sides apart: blue takes the cold water, red gives the hot.
    for cold, tones in ((True, BLUE), (False, RED)):
        a = 1 if cold else 13
        m.box([a, 5, 5], [a + 2, 11, 11], copper, name='pipe')
        a = 0 if cold else 14.5
        m.box([a, 4, 4], [a + 1.5, 12, 12], metal(tones, 5), name='cold flange' if cold else 'hot flange', **{'west' if cold else 'east': port(tones)})
    m.box([5.5, 12, 5.5], [10.5, 13, 10.5], metal(IRON, 7), name='neck')
    m.box([3.5, 12.8, 3.5], [12.5, 14, 12.5], metal(BRASS, 6), name='dial', up=then(metal(BRASS, 6), dial))
    return m


if __name__ == '__main__':
    model = heater()
    save(model.image, here, 'bath_heater')
    elements = model.elements
    variants = {}
    tilt = {'up': {}, 'down': {'x': 180}, 'north': {'x': 90}, 'east': {'x': 90, 'y': 90}, 'south': {'x': 90, 'y': 180}, 'west': {'x': 90, 'y': 270}}
    for turn in range(4):
        name = 'bath_heater' + (f'_turn{turn}' if turn else '')
        out = model.json(f'{MOD}:block/bath_heater')
        out['elements'] = elements
        write(ASSETS / f'models/block/{name}.json', out)
        if turn == 0:
            write(here / 'bath_heater.model.json', out)
        for facing, turns in tilt.items():
            variants[f'facing={facing},turn={turn}'] = {'model': f'{MOD}:block/{name}', **turns}
        elements = turned(elements)
    write(ASSETS / 'blockstates/bath_heater.json', {'variants': dict(sorted(variants.items()))})
    write(ASSETS / 'models/item/bath_heater.json', {'parent': f'{MOD}:block/bath_heater'})
    create = [{'type': 'neoforge:mod_loaded', 'modid': 'create'}]
    write(DATA / 'recipe/bath_heater.json', {
        'neoforge:conditions': create, 'type': 'minecraft:crafting_shaped', 'category': 'misc', 'pattern': [' G ', 'PCP', ' A '],
        'key': {'G': {'tag': 'c:plates/gold'}, 'P': {'item': 'create:fluid_pipe'}, 'C': {'item': 'minecraft:copper_block'}, 'A': {'item': 'create:andesite_alloy'}},
        'result': {'id': f'{MOD}:bath_heater', 'count': 1}})
    write(DATA / 'loot_table/blocks/bath_heater.json', {
        'neoforge:conditions': create, 'type': 'minecraft:block', 'pools': [{'rolls': 1, 'conditions': [{'condition': 'minecraft:survives_explosion'}],
                                                                           'entries': [{'type': 'minecraft:item', 'name': f'{MOD}:bath_heater'}]}]})
    # The block is registered only with Create, so the tag may not require it.
    tag = RES / 'data/minecraft/tags/block/mineable/pickaxe.json'
    values = json.loads(tag.read_text(encoding='utf-8'))
    entry = {'id': f'{MOD}:bath_heater', 'required': False}
    if entry not in values['values']:
        values['values'].append(entry)
        write(tag, values)
    # Sneaking with a wrench picks up the plumbing of a bath, as it does Create's own.
    write(RES / 'data/create/tags/block/wrench_pickup.json', {'values': [f'{MOD}:{name}' for name in ('bath_spout', 'bath_drain', 'bath_filter')]})
    if len(sys.argv) > 1:
        preview([(model.elements, model.image), (turned(model.elements), model.image)], sys.argv[1])
