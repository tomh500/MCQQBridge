import tempfile, unittest, zipfile
from pathlib import Path
from unittest.mock import patch

import pack_studio as studio


class PackTest(unittest.TestCase):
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
