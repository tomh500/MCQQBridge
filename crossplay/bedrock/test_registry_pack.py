import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from zipfile import ZipFile

from registry_pack import add_state, build_registry, icon_source, inventory_model, read_registry


class RegistryPackTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.output = self.root / "out"
        self.pack = self.output / "BedrockMaster.mcpack"
        self.registry = self.root / "registry.tsv"
        self.assets = self.root / "pack"
        self.states = self.root / "states.json"

    def build(self, *args):
        subprocess.run([sys.executable, str(Path(__file__).with_name("build-pack.py")),
                        "--output", self.output, *args], check=True, capture_output=True)

    def test_inherited_icons(self):
        folder = self.assets / "assets/demo/models/item"
        folder.mkdir(parents=True)
        child = folder / "part.json"
        parent = folder / "base.json"
        child.write_text('{"parent":"demo:item/base"}')
        parent.write_text('{"parent":"minecraft:item/generated","textures":{"layer0":"#color","color":"demo:item/blue"}}')
        def icon():
            return icon_source(self.assets.resolve(), "demo:part", "ITEM")
        self.assertEqual(icon(), "assets/demo/textures/item/blue.png")
        child.write_text('{"parent":"demo:item/base","textures":{"color":"demo:item/red"}}')
        self.assertEqual(icon(), "assets/demo/textures/item/red.png")
        parent.write_text('{"parent":"demo:item/part"}')
        with self.assertRaisesRegex(ValueError, "cyclic"):
            icon()
        parent.write_text('{"parent":"demo:item/missing"}')
        with self.assertRaises(FileNotFoundError):
            icon()

    def test_base_and_registry(self):
        self.build()
        with ZipFile(self.pack) as pack:
            self.assertIn("ui/bedrockmaster.json", pack.namelist())
            self.assertEqual(json.loads(pack.read("ui/_ui_defs.json"))["ui_defs"], [])
            for name in pack.namelist():
                if name.startswith("ui/") and name.endswith(".json"):
                    self.assertNotEqual(json.loads(pack.read(name)).get("namespace"), "server_form")
            probe = pack.read("textures/ui/mastergal/probe.png")
            self.assertEqual(json.loads(pack.read("manifest.json"))["header"]["version"], [0, 2, 6])
        self.registry.write_text("# sample\n\nBLOCK\tdemo:rock\tminecraft:brown_mushroom_block\n"
                                 "ITEM\tdemo:part\tminecraft:paper\nENTITY\tdemo:robot\tminecraft:armor_stand\n",
                                 encoding="utf-8")
        state = "down=true,east=false,north=true,south=false,up=false,west=true"
        self.states.write_text(json.dumps({"demo:rock": state}), encoding="utf-8")
        domain = self.assets / "assets/demo"
        for key in ("item/part", "block/rock", "entity/robot"):
            file = domain / f"textures/{key}.png"
            file.parent.mkdir(parents=True)
            file.write_bytes(probe)
        geometry = domain / "bedrock/models/entity/robot.geo.json"
        geometry.parent.mkdir(parents=True)
        geometry.write_text(json.dumps({
            "format_version": "1.12.0",
            "minecraft:geometry": [{"description": {"identifier": "geometry.test"}, "bones": [{"name": "root"}]}],
        }), encoding="utf-8")
        files = {}
        default = build_registry(self.registry, self.assets, None, files)
        self.assertEqual(default["bedrockmaster-blocks.json"]["blocks"], {})
        flags = ["--registry", self.registry, "--block-states", self.states, "--version", "0", "2", "4"]
        self.build(*flags, "--assets", self.assets)
        expected = self.pack.read_bytes()
        bundle = self.root / "java.zip"
        with ZipFile(bundle, "w") as archive:
            for file in domain.rglob("*"):
                if file.is_file():
                    archive.write(file, file.relative_to(self.assets))
            archive.writestr("ignored.class", b"never include arbitrary files")
        self.build(*flags, "--assets", bundle)
        self.assertEqual(self.pack.read_bytes(), expected)
        mappings = self.output / "custom_mappings"
        items = json.loads((mappings / "bedrockmaster-items.json").read_bytes())["items"]
        blocks = json.loads((mappings / "bedrockmaster-blocks.json").read_bytes())["blocks"]
        block = blocks["minecraft:brown_mushroom_block"]
        self.assertTrue(block["only_override_states"])
        self.assertEqual(list(block["state_overrides"]), [state])
        self.assertEqual(items["minecraft:paper"][0]["model"], "demo:part")
        with ZipFile(self.pack) as pack:
            self.assertIsNone(pack.testzip())
            self.assertNotIn("ignored.class", pack.namelist())
            manifest = json.loads(pack.read("manifest.json"))
            self.assertEqual(manifest["header"]["version"], [0, 2, 4])
            self.assertEqual(manifest["header"]["version"], manifest["modules"][0]["version"])
            for group in items.values():
                icon = group[0]["bedrock_options"]["icon"]
                atlas = json.loads(pack.read("textures/item_texture.json"))
                self.assertEqual(pack.read(atlas["texture_data"][icon]["textures"] + ".png"), probe)
            terrain = json.loads(pack.read("textures/terrain_texture.json"))
            self.assertIn(block["state_overrides"][state]["material_instances"]["*"]["texture"],
                          terrain["texture_data"])
            entity = json.loads(pack.read("entity/mastergal.demo.robot.entity.json"))
            model = json.loads(pack.read("models/entity/mastergal.demo.robot.geo.json"))
            description = entity["minecraft:client_entity"]["description"]
            self.assertEqual(description["identifier"], "demo:robot")
            self.assertEqual(description["geometry"]["default"],
                             model["minecraft:geometry"][0]["description"]["identifier"])

    def test_static_item_display(self):
        self.build()
        with ZipFile(self.pack) as pack:
            probe = pack.read("textures/ui/mastergal/probe.png")
        self.registry.write_text("ENTITY\tdemo:display\tminecraft:item_display\n"
                                 "ITEM\tdemo:sprite\tminecraft:paper\n"
                                 "ENTITY\tdemo:other\tminecraft:armor_stand\n", encoding="utf-8")
        bindings = self.root / "bindings.json"
        for entity, item in (("other", "sprite"), ("display", "other"), ("display", "unknown")):
            bindings.write_text(json.dumps({"demo:" + entity: "demo:" + item}), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "invalid item display"):
                build_registry(self.registry, self.assets, None, {}, bindings)
        self.registry.write_text("ENTITY\tdemo:display\tminecraft:item_display\n"
                                 "ITEM\tdemo:sprite\tminecraft:paper\n", encoding="utf-8")
        bindings.write_text('{"demo:display":"demo:sprite"}', encoding="utf-8")
        sprite = self.assets / "assets/demo/textures/item/sprite.png"
        sprite.parent.mkdir(parents=True)
        with self.assertRaises(FileNotFoundError):
            build_registry(self.registry, self.assets, None, {}, bindings)
        sprite.write_bytes(probe)
        self.build("--registry", self.registry, "--assets", self.assets, "--item-displays", bindings)
        with ZipFile(self.pack) as pack:
            entity = json.loads(pack.read("entity/mastergal.demo.display.entity.json"))
            desc = entity["minecraft:client_entity"]["description"]
            self.assertEqual(pack.read(desc["textures"]["default"] + ".png"), probe)
            geometry = json.loads(pack.read("models/entity/mastergal.demo.display.geo.json"))["minecraft:geometry"][0]
            self.assertEqual(desc["geometry"]["default"], geometry["description"]["identifier"])
            self.assertEqual(set(geometry["bones"][0]["cubes"][0]["uv"]), {"north", "south"})

    def test_invalid_or_oversize_registry(self):
        for value in ("ITEM\ta:part\tminecraft:paper\nBLOCK\ta:part\tminecraft:stone",
                      "ITEM\ta:../foo\tminecraft:paper", "ITEM\tminecraft:foo\tminecraft:paper",
                      "CLASS\ta:code\tminecraft:paper", "ITEM\ta:foo\tb:bar", "# " + "x" * 524288,
                      " #bad comment", " ", "ITEM\ta:part\tminecraft:paper\r",
                      "".join(f"ITEM\ta:item{i}\tminecraft:paper\n" for i in range(4097))):
            self.registry.write_bytes(value.encode("utf-8"))
            with self.assertRaises(ValueError):
                read_registry(self.registry)

    def test_static_model_references(self):
        self.build()
        with ZipFile(self.pack) as pack:
            probe = pack.read("textures/ui/mastergal/probe.png")
        self.registry.write_bytes(b"BLOCK\tdemo:panel\tminecraft:stone\nITEM\tdemo:clear\tminecraft:paper\n")
        bundle = self.root / "java.zip"
        with ZipFile(bundle, "w") as archive:
            for key, model in (("panel", "shared:block/frame"), ("clear", "minecraft:block/glass")):
                archive.writestr(f"assets/demo/items/{key}.json", json.dumps({
                    "model": {"type": "minecraft:model", "model": model}}))
            archive.writestr("assets/shared/models/block/frame.json", json.dumps({
                "textures": {"particle": "shared:block/back", "north": "#front",
                             "front": "shared:block/legacy/front"}}))
            archive.writestr("assets/shared/textures/block/legacy/front.png", probe)
        files = {}
        build_registry(self.registry, bundle, None, files)
        atlas = json.loads(files["textures/item_texture.json"])["texture_data"]
        self.assertEqual(files[atlas["mastergal.demo.panel"]["textures"] + ".png"], probe)
        self.assertEqual(atlas["mastergal.demo.clear"]["textures"], "textures/blocks/glass")

    def test_display_context_and_composite_inventory_layer(self):
        self.registry.write_bytes(b"ITEM\tdemo:part\tminecraft:paper\n")
        static = {"type": "minecraft:model", "model": "demo:item/icon"}
        overlay = {"type": "minecraft:special", "model": {"type": "minecraft:chest"}}
        fallback = {"type": "model", "model": "minecraft:block/glass"}
        node = {"type": "minecraft:select", "property": "minecraft:display_context",
                "cases": [{"when": "ground", "model": fallback},
                          {"when": ["gui", "fixed"], "model": {
                              "type": "minecraft:composite", "models": [static, overlay]}}],
                "fallback": fallback}
        self.build()
        with ZipFile(self.pack) as pack:
            probe = pack.read("textures/ui/mastergal/probe.png")
        bundle = self.root / "java.zip"
        with ZipFile(bundle, "w") as archive:
            archive.writestr("assets/demo/items/part.json", json.dumps({"model": node}))
            archive.writestr("assets/demo/models/item/icon.json", json.dumps({"textures": {"layer0": "demo:item/image"}}))
            archive.writestr("assets/demo/textures/item/image.png", probe)
        files = {}
        build_registry(self.registry, bundle, None, files)
        self.assertEqual(files["textures/items/mastergal/demo/part.png"], probe)
        node["cases"][1]["when"] = "gui"
        self.assertEqual(inventory_model(node, "demo:part"), "demo:item/icon")
        node["cases"][1]["model"] = overlay
        self.assertEqual(inventory_model(node, "demo:part"), "minecraft:block/glass")
        node["cases"].pop()
        self.assertEqual(inventory_model(node, "demo:part"), "minecraft:block/glass")

    def test_malformed_inventory_models(self):
        deep = {"type": "model", "model": "demo:item/icon"}
        for _ in range(18):
            deep = {"type": "composite", "models": [deep]}
        for node in (deep, {"type": "select", "property": "display_context", "cases": {}},
                     {"type": "composite", "models": [None]}, {"type": "model", "model": []}):
            with self.assertRaises(ValueError):
                inventory_model(node, "demo:part")

    def test_bad_texture_references(self):
        self.registry.write_bytes(b"ITEM\tdemo:part\tminecraft:paper\n")
        model = self.assets / "assets/demo/models/item/part.json"
        model.parent.mkdir(parents=True)
        for ref in ("#layer0", "#missing", "demo:../escape", "../outside:tex", "demo:/absolute"):
            model.write_text(json.dumps({"textures": {"layer0": ref}}), encoding="utf-8")
            with self.subTest(ref=ref), self.assertRaises(ValueError):
                build_registry(self.registry, self.assets, None, {})

    def test_missing_asset(self):
        self.assets.mkdir()
        self.registry.write_text("ITEM\ta:part\tminecraft:paper", encoding="utf-8")
        with self.assertRaises(FileNotFoundError):
            build_registry(self.registry, self.assets, None, {})

    def test_state_collision(self):
        overrides = {}
        add_state(overrides, "minecraft:note_block", "instrument=banjo,note=1", "a")
        for invalid in ("note=1,instrument=banjo", "note=2,note=3", "", "*"):
            with self.assertRaises(ValueError):
                add_state(overrides, "minecraft:note_block", invalid, "b")


if __name__ == "__main__":
    unittest.main()
