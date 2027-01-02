"""Build flat world equipment models from the checked-in card and button textures."""
import json
from pathlib import Path

PACK = Path(__file__).resolve().parent / 'pack'


def write(path, value):
    target = PACK / path
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(json.dumps(value, ensure_ascii=False, separators=(',', ':')), encoding='utf-8')


entries, overrides = [], []
# Font textures live outside item/ and block/, so the block atlas must include them.
write('assets/minecraft/atlases/blocks.json', {
    'sources': [{'type': 'minecraft:directory', 'source': 'ddz', 'prefix': 'ddz/'}]
})
for kind, count, base in [('card', 45, 600000), ('button', 7, 600100)]:
    for i in range(count):
        texture = f'minecraft:ddz/{"c" if kind == "card" else "b"}{i}'
        assert (PACK / ('assets/minecraft/textures/' + texture.split(':')[1] + '.png')).is_file()
        x, y, scale = (2.286, 0, .86) if kind == 'card' else (0, 5.85, 1.25)
        model = f'galddz:item/{kind}{i}'
        write(f'assets/galddz/models/item/{kind}{i}.json', {
            'ambientocclusion': False,
            'textures': {'card': texture, 'particle': texture},
            'elements': [{'from': [x, y, 7.99], 'to': [16-x, 16-y, 8.01], 'light_emission': 15,
                          'faces': {'north': {'uv': [16, 0, 0, 16], 'texture': '#card'},
                                    'south': {'uv': [0, 0, 16, 16], 'texture': '#card'}}}],
            'display': {'head': {'rotation': [0, 0, 0], 'translation': [0, 0, 0], 'scale': [scale*.5]*3}}
        })
        entries.append({'threshold': base+i, 'model': {'type': 'minecraft:model', 'model': model}})
        overrides.append({'predicate': {'custom_model_data': base+i}, 'model': model})
    entries.append({'threshold': base+count, 'model': {'type': 'minecraft:model', 'model': 'galddz:item/paper_base'}})
    overrides.append({'predicate': {'custom_model_data': base+count}, 'model': 'galddz:item/paper_base'})
write('assets/galddz/models/item/paper_base.json', {
    'parent': 'minecraft:item/generated', 'textures': {'layer0': 'minecraft:item/paper'}
})
write('assets/minecraft/items/paper.json', {
    'model': {'type': 'minecraft:range_dispatch', 'property': 'minecraft:custom_model_data', 'index': 0,
              'entries': entries, 'fallback': {'type': 'minecraft:model', 'model': 'galddz:item/paper_base'}}
})
write('assets/minecraft/models/item/paper.json', {
    'parent': 'minecraft:item/generated', 'textures': {'layer0': 'minecraft:item/paper'}, 'overrides': overrides
})
print('52 flat card/button world models OK')
