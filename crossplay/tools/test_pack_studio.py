import tempfile, unittest, zipfile
from pathlib import Path
from unittest.mock import patch

import pack_studio as studio


class PackTest(unittest.TestCase):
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
