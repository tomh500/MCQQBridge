import io, json, tempfile, unittest, zipfile
from pathlib import Path
from unittest.mock import patch

import pack_studio as studio


class PackTest(unittest.TestCase):
    def test_modern_format_range_keeps_assets_and_classic_metadata(self):
        with tempfile.TemporaryDirectory() as tmp:
            core = Path(tmp)/'menu.zip'
            extra = Path(tmp)/'modern.zip'
            for maximum in ([97, 1], [105, 0]):
                metadata = {'pack': {'min_format': [88, 0], 'max_format': maximum}}
                with zipfile.ZipFile(core, 'w') as z:
                    z.writestr('pack.mcmeta', json.dumps(metadata))
                    z.writestr('assets/hub/a.png', b'original-menu')
                with zipfile.ZipFile(extra, 'w') as z:
                    z.writestr('pack.mcmeta', json.dumps(metadata))
                    z.writestr('assets/galthirst/textures/gui/sprites/hud/full.png', b'original-water')
                with patch.object(studio, 'BUILTIN', [('menu', core, 'all'), ('unused', None, 'disabled')]), \
                        patch.object(studio, 'INPUT', {}):
                    for mode in ('classic', 'modern'):
                        data, count = studio.compose(mode, {str(extra): ['modern', True]})
                        with zipfile.ZipFile(io.BytesIO(data)) as z:
                            pack = json.loads(z.read('pack.mcmeta'))['pack']
                            self.assertEqual(pack['min_format'], [88, 0])
                            self.assertEqual(pack['max_format'], max(maximum, [104, 0]) if mode == 'modern' else maximum)
                            self.assertEqual(z.read('assets/hub/a.png'), b'original-menu')
                            if mode == 'modern':
                                self.assertEqual(count, 3)
                                self.assertEqual(z.read('assets/galthirst/textures/gui/sprites/hud/full.png'), b'original-water')

    def test_registry_assets(self):
        files = {
            'assets/demo/items/ore.json': b'{"model":{"type":"minecraft:model","model":"demo:block/ore"}}',
            'assets/demo/blockstates/ore.json': b'{"variants":{"":{"model":"demo:block/ore"}}}',
            'assets/demo/models/block/ore.json': b'{"parent":"demo:block/base","textures":{"all":"demo:block/ore"}}',
            'assets/demo/models/block/base.json': b'{"parent":"minecraft:block/cube_all"}',
            'assets/demo/textures/block/ore.png': b'png',
            'assets/demo/items/rock.json': b'{"model":{"type":"minecraft:model","model":"minecraft:item/flint"}}',
        }
        with tempfile.TemporaryDirectory() as tmp:
            manifest = Path(tmp)/'registry.tsv'
            manifest.write_text('BLOCK\tdemo:ore\tminecraft:stone\nITEM\tdemo:rock\tminecraft:flint\n'
                                'ENTITY\tdemo:display\tminecraft:item_display\n', encoding='ascii')
            studio.check_registry_assets(files, manifest)
            for path in files:
                with self.subTest(path=path), self.assertRaisesRegex(ValueError, path):
                    studio.check_registry_assets({k:v for k,v in files.items() if k != path}, manifest)
            with self.assertRaisesRegex(ValueError, '循环'):
                studio.check_registry_assets(files | {
                    'assets/demo/models/block/base.json': b'{"parent":"demo:block/ore"}'}, manifest)
            with self.assertRaisesRegex(ValueError, '默认状态'):
                studio.check_registry_assets(files | {
                    'assets/demo/blockstates/ore.json': b'{"variants":{}}'}, manifest)

    def test_composition(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            core, addon = root/'menu.zip', root/'addon.zip'
            with zipfile.ZipFile(core,'w') as z:
                z.writestr('pack.mcmeta','{"pack":{}}')
                z.writestr('assets/hub/a.png',b'A')
            with patch.object(studio,'BUILTIN',[('menu',core,'all'),('other',None,'modern')]):
                for name in ('assets/../bad', 'assets/hub/a.png','assets/HUB/A.png','data/password'):
                    with zipfile.ZipFile(addon,'w') as z:
                        z.writestr(name,b'B')
                    with self.assertRaises(ValueError):
                        studio.compose('classic',{str(addon):['all', True]})
                with zipfile.ZipFile(addon,'w') as z:
                    z.writestr('assets/new/b.png',b'B')
                for mode, enabled, expected in [('all',True,3),('classic',True,3),('modern',True,2),('all',False,2)]:
                    rows = {str(addon):[mode, enabled]}
                    data,n = studio.compose('classic',rows)
                    self.assertEqual(n,expected)
                    self.assertEqual(data,studio.compose('classic',rows)[0])


if __name__ == '__main__':
    unittest.main()
