"""Build Java and Bedrock packs, optionally with verified Galacticraft Legacy art."""

import argparse
import csv
import hashlib
import json
import struct
import zlib
from io import BytesIO
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo


ROOT = Path(__file__).resolve().parent
DIST = ROOT / "dist"
NAMESPACE = "shenggaladimensions"
PACK_NAME = "圣旮旯月面材料"
BEDROCK_VERSION = [0, 2, 17]
MENU_FOLDER = f"textures/ui/{NAMESPACE}"
CELESTIAL = {
    "moon": "C5CAD4", "earth": "419DCC", "space_station": "CED9E7", "sun": "FFB946",
    "mercury": "9B938E", "venus": "EDC381", "mars": "DC7354", "asteroid": "988B85",
    "jupiter": "DEAA8E", "saturn": "DBC38B", "uranus": "7AD2DA", "neptune": "5988EA",
    "io": "E4CB66", "europa": "DBD2C7", "ganymede": "A49F96", "callisto": "807977",
}
UPSTREAM_NOTICE = "licenses/galacticraft-legacy-mit.txt"
PNG_SIGNATURE = b"\x89PNG\r\n\x1a\n"


def json_bytes(value):
    return (json.dumps(value, ensure_ascii=False, indent=2) + "\n").encode("utf-8")


def png_chunk(kind, data):
    return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))


def render_sprite(item_id, sprite):
    rows = sprite["pixels"]
    if len(rows) != 16 or any(len(row) != 16 for row in rows):
        raise ValueError(f"{item_id} must have exactly 16 rows and 16 columns")
    palette = {symbol: bytes.fromhex(rgb) + b"\xff" for symbol, rgb in sprite["palette"].items()}
    palette["."] = b"\x00\x00\x00\x00"
    raw = b"".join(b"\x00" + b"".join(palette[symbol] for symbol in row) for row in rows)
    return b"".join((
        PNG_SIGNATURE,
        png_chunk(b"IHDR", struct.pack(">IIBBBBB", 16, 16, 8, 6, 0, 0, 0)),
        png_chunk(b"IDAT", zlib.compress(raw, level=9)),
        png_chunk(b"IEND", b""),
    ))


def write_pack(path, entries):
    with ZipFile(path, "w") as archive:
        for name, content in sorted(entries.items()):
            archive.writestr(ZipInfo(name), content, compress_type=ZIP_DEFLATED, compresslevel=9)


def java_metadata(description):
    return json_bytes({"pack": {
        "description": description,
        "min_format": [88, 0],
        "max_format": [97, 1],
    }})


def block_models(upstream):
    block_art = json.loads((ROOT / "blocks.json").read_text(encoding="utf-8"))
    entries = {}
    for block_id, ore in block_art["ores"].items():
        rows = [
            "".join(base if mineral == "." else mineral for base, mineral in zip(base_row, ore_row, strict=True))
            for base_row, ore_row in zip(block_art["pixels"], ore["pixels"], strict=True)
        ]
        texture = upstream.get(block_id) or render_sprite(
            block_id, {"palette": block_art["palette"] | ore["palette"], "pixels": rows})
        entries[f"assets/{NAMESPACE}/textures/block/{block_id}.png"] = texture
        entries[f"assets/{NAMESPACE}/models/block/{block_id}.json"] = json_bytes({
            "parent": "minecraft:block/cube_all",
            "textures": {"all": f"{NAMESPACE}:block/{block_id}"},
        })
    return entries


def write_block_models(output, entries):
    entries = {**entries, "pack.mcmeta": java_metadata("圣旮旯月面矿脉模型"),
               "pack.png": entries[f"assets/{NAMESPACE}/textures/block/lunar_crystal_ore.png"]}
    path = output / "shenggala-lunar-block-models-java.zip"
    write_pack(path, entries)
    sha1 = hashlib.sha1(path.read_bytes(), usedforsecurity=False).hexdigest()
    (output / "block-models.sha1").write_bytes(f"{sha1}\n".encode("ascii"))
    print(f"{path.name} SHA-1 {sha1}")


def surface_rock(upstream):
    art = json.loads((ROOT / "blocks.json").read_text(encoding="utf-8"))
    model = f"{NAMESPACE}:block/lunar_breccia"
    state = {"down": "true", "east": "false", "north": "true", "south": "false", "up": "false", "west": "true"}
    normal = {"OR": [{face: "false" if value == "true" else "true"} for face, value in state.items()]}
    directions = {"north": {}, "east": {"y": 90}, "south": {"y": 180}, "west": {"y": 270},
                  "up": {"x": 270}, "down": {"x": 90}}
    multipart = [{"when": state, "apply": {"model": model}}]
    for face, rotation in directions.items():
        for outside, vanilla in (("true", "brown_mushroom_block"), ("false", "mushroom_block_inside")):
            applied = {"model": f"minecraft:block/{vanilla}", **rotation}
            if outside == "true" and rotation:
                applied["uvlock"] = True
            multipart.append({"when": {"AND": [{face: outside}, normal]}, "apply": applied})
    texture_dir = f"assets/{NAMESPACE}/textures/block"
    textures = {f"{texture_dir}/lunar_breccia.png": upstream.get("lunar_breccia") or
                render_sprite("lunar_breccia", art)}
    block_model = {"parent": "minecraft:block/cube_all", "textures": {"all": model}}
    if "lunar_breccia" in upstream:
        textures[f"{texture_dir}/lunar_breccia_side.png"] = upstream["lunar_breccia_side"]
        textures[f"{texture_dir}/lunar_breccia_bottom.png"] = upstream["lunar_breccia_bottom"]
        block_model = {"parent": "minecraft:block/cube_bottom_top", "textures": {
            "top": model, "side": model + "_side", "bottom": model + "_bottom"}}
    return {
        **textures,
        f"assets/{NAMESPACE}/models/block/lunar_breccia.json": json_bytes(block_model),
        f"assets/{NAMESPACE}/items/lunar_breccia.json": json_bytes({"model": {"type": "minecraft:model", "model": model}}),
        "assets/minecraft/blockstates/brown_mushroom_block.json": json_bytes({"multipart": multipart}),
    }


def load_upstream(source):
    manifest = json.loads((ROOT / "legacy-textures.json").read_text(encoding="utf-8"))
    source = source.resolve(strict=True)
    art = {}
    def checked(entry):
        path = source / "src/main/resources" / entry["source"]
        content = path.read_bytes()
        if hashlib.sha256(content).hexdigest() != entry["sha256"]:
            raise ValueError(f"Unexpected bytes in upstream texture {entry['source']}")
        return content

    from PIL import Image
    from render_inventory import block_mesh, render
    art.update({key: checked(entry) for key, entry in manifest["assets"].items()})
    for model in manifest["inventory_models"].values():
        icon = render(model, checked)
        elements, atlas = block_mesh(model, checked)
        for item_id in model["ids"]:
            if item_id in art:
                raise ValueError(f"Duplicate texture {item_id}")
            art[item_id] = icon
            art[item_id + "_mesh"] = (elements, atlas)
    for key, strip in manifest["fluid_strips"].items():
        with Image.open(BytesIO(checked(strip))) as image:
            frame = BytesIO()
            image.crop((0, 0, image.width, image.width)).save(frame, "PNG")
            art[key] = frame.getvalue()
    notice = (source / "LICENSE").read_bytes().replace(b"\r\n", b"\n")
    if hashlib.sha256(notice).hexdigest() != manifest["license_sha256"]:
        raise ValueError("Unexpected Galacticraft Legacy license")
    return art, notice


def prepare_upstream_ui(art):
    from PIL import Image

    def png(image):
        output = BytesIO()
        image.save(output, format="PNG")
        return output.getvalue()

    with Image.open(BytesIO(art["oxygen_sheet"])) as sheet:
        empty = sheet.convert("RGBA").crop((85, 0, 104, 47))
        fill = sheet.convert("RGBA").crop((105, 1, 122, 46))
    for state, height in (("empty", 0), ("half", 22), ("full", 45)):
        tank = empty.copy()
        if height:
            tank.alpha_composite(fill.crop((0, 45 - height, 17, 45)), (1, 46 - height))
        icon = Image.new("RGBA", (16, 16))
        icon.alpha_composite(tank.resize((6, 16), Image.Resampling.NEAREST), (5, 0))
        art[f"oxygen_{state}"] = png(icon)


def variants(kind):
    with (ROOT / f"{kind}-variants.csv").open(encoding="utf-8-sig", newline="") as handle:
        return list(csv.DictReader(handle))


def reference_art(path, upstream):
    if hashlib.sha256(path.read_bytes()).hexdigest() != "07309d8d7070b3431b94050c7065844d02b93459954707d0d06619e97042576f":
        raise ValueError("Expected Galacticraft 1.7 build 3.0.12.504")
    art = {}
    with ZipFile(path) as archive:
        for key in CELESTIAL:
            original = "spaceStation" if key == "space_station" else key
            art["star_" + key] = archive.read(
                f"assets/galacticraftcore/textures/gui/celestialbodies/{original}.png")
        for row in variants("block") + variants("item"):
            key, source = row["id"], row["texture"]
            if key in art:
                raise ValueError(f"Duplicate reference texture: {key}")
            art[key] = upstream[source[1:]] if source.startswith("@") else archive.read(source)
    return art


def star_map(upstream, textures):
    # The client looks beside the first menu icon for these four optional skins.
    for name, edge, face in (("panel", "152F45", "091929"), ("banner", "164254", "102639"),
                             ("card", "385A73", "193549"), ("hover", "58DCC3", "195055")):
        rows = ["#" * 16] + ["#++++++++++++++#"] * 14 + ["#" * 16]
        if name == "banner":
            rows[3], rows[11] = "#+*++++++++++*+#", "#++*++++++++*++#"
        yield name, render_sprite(name, {"palette": {"#": edge, "+": face, "*": "5798AF"}, "pixels": rows})
    fallback = {"space_station": textures["circuit"], "moon": upstream.get("menu_moon"),
                "earth": upstream.get("menu_return")}
    for name, color in CELESTIAL.items():
        icon = upstream.get("star_" + name) or fallback.get(name)
        if not icon:
            rows = ["................", "......####......", "....########....", "...##########...",
                    "..###++#######..", "..##++########..", ".###++#########.", ".##############."]
            icon = render_sprite(name, {"palette": {"#": color, "+": "F4F8FF"},
                                        "pixels": rows + [row.replace("+", "#") for row in reversed(rows)]})
        yield name, icon


def reference_faces(java, path):
    prefix = f"{NAMESPACE}:block/"
    with ZipFile(path) as archive:
        for key, source in (("tin_top", "core/textures/blocks/deco_aluminium_2"),
                            ("moon_side", "moon/textures/blocks/top_side")):
            java[f"assets/{NAMESPACE}/textures/block/{key}.png"] = archive.read(f"assets/galacticraft{source}.png")
    for key, shape, top, side, bottom in (
            ("moon_grass", "cube_bottom_top", "moon_grass", "moon_side", "moon_dirt"),
            ("tin_decoration_1", "cube_bottom_top", "tin_top", "tin_decoration_1", "tin_decoration_2"),
            ("tin_trim_slab", "slab", "tin_top", "tin_decoration_1", "tin_decoration_2")):
        java[f"assets/{NAMESPACE}/models/block/{key}.json"] = json_bytes({
            "parent": "minecraft:block/" + shape,
            "textures": {"top": prefix + top, "side": prefix + side, "bottom": prefix + bottom}})
    java[f"assets/{NAMESPACE}/models/block/tin_trim_wall.json"] = json_bytes({
        "parent": "minecraft:block/block",
        "textures": {"top": prefix + "tin_top", "side": prefix + "tin_decoration_1",
                     "bottom": prefix + "tin_decoration_2", "particle": "#side"},
        "elements": [{"from": start, "to": end, "faces": {
            face: {"texture": {"up": "#top", "down": "#bottom"}.get(face, "#side")}
            for face in ("up", "down", "north", "south", "east", "west")}}
            for start, end in [([4, 0, 4], [12, 16, 12]), ([0, 0, 5], [4, 13, 11]), ([12, 0, 5], [16, 13, 11])]]})


def compatibility_blocks():
    inventory = ROOT.parent / "inventory-registry/registry-entries.csv"
    with inventory.open(encoding="utf-8-sig", newline="") as handle:
        blocks = {row["current_mapping"]: row["current_label"] for row in csv.DictReader(handle)
                if row["kind"] == "BLOCK" and row["registration"] == "GameRegistry_object"}
    for row in variants("block"):
        if row["id"] in blocks:
            raise ValueError(f"Duplicate block: {row['id']}")
        blocks[row["id"]] = row["label"]
    return blocks


def compatibility_items():
    catalog = ROOT.parent / "src/main/resources/compatibility-items.csv"
    with catalog.open(encoding="utf-8-sig", newline="") as handle:
        return list(csv.DictReader(handle))


def import_block_models(java, source):
    manifest = json.loads((ROOT / "legacy-textures.json").read_bytes())
    dependencies = manifest["block_dependencies"]

    def checked(path):
        data = (source / "src/main/resources" / path).read_bytes()
        if path.endswith(".json"):
            data = data.replace(b"\r\n", b"\n")
        if hashlib.sha256(data).hexdigest() != dependencies[path]:
            raise ValueError(f"Unexpected Legacy block dependency: {path}")
        return data

    def resolve(path):
        model = json.loads(checked(path))
        parent = model.get("parent", "block/block")
        if parent.startswith("galacticraft"):
            domain, name = parent.split(":")
            base = resolve(f"assets/{domain}/models/{name}.json")
            base["textures"].update(model.get("textures", {}))
            return base
        model["parent"] = {"block/half_slab": "block/slab", "block/thin_block": "block/block"}.get(parent, parent)
        return model

    for key, path in manifest["block_models"].items():
        model = resolve(path)
        if model["parent"] == "block/cube_all" and "all" not in model["textures"]:
            model["parent"] = "block/cube"
        for slot, value in model["textures"].items():
            if not value.startswith("galacticraft"):
                continue
            if key == "volatile_gas_duct" or (key == "power_station" and value.endswith("module_16")):
                model["textures"][slot] = f"{NAMESPACE}:block/{key}"
                continue
            domain, name = value.split(":")
            target = f"block/legacy/{domain}/{name}"
            java[f"assets/{NAMESPACE}/textures/{target}.png"] = checked(f"assets/{domain}/textures/{name}.png")
            model["textures"][slot] = f"{NAMESPACE}:{target}"
        java[f"assets/{NAMESPACE}/models/block/{key}.json"] = json_bytes(model)


def compatible_block_model(java, item_id, texture, fallback):
    identifier = fallback
    if item_id in {"pressurized_air", "illuminated_void", "illuminated_pressure_cell", "assembly_cell"}:
        # These states have no geometry. Keep a visible inventory proxy.
        java[f"assets/{NAMESPACE}/models/block/{item_id}.json"] = json_bytes({
            "parent": "minecraft:block/block", "textures": {"particle": "minecraft:block/glass"}, "elements": []})
        identifier = "minecraft:block/glass"
    elif texture is not None:
        identifier = f"{NAMESPACE}:block/{item_id}"
        java[f"assets/{NAMESPACE}/textures/block/{item_id}.png"] = texture
        if item_id.endswith(("_stairs", "_slab")):
            shape = item_id.rsplit("_", 1)[1]
            surface = {"parent": "minecraft:block/" + shape, "textures": dict.fromkeys(("bottom", "top", "side"), identifier)}
        elif item_id.endswith("_wall"):
            surface = {"parent": "minecraft:block/wall_inventory", "textures": {"wall": identifier}}
        else:
            surface = {"parent": "minecraft:block/cube_all", "textures": {"all": identifier}}
        java[f"assets/{NAMESPACE}/models/block/{item_id}.json"] = json_bytes(surface)
    java[f"assets/{NAMESPACE}/items/{item_id}.json"] = json_bytes({
        "model": {"type": "minecraft:model", "model": identifier}})


def add_mapping(bedrock, mappings, atlas, item_id, display_name, carrier, texture, default_icon):
    model = f"{NAMESPACE}:{item_id}"
    icon = default_icon
    if texture is not None:
        icon = f"{NAMESPACE}.{item_id}"
        asset = f"textures/items/{NAMESPACE}/{item_id}"
        bedrock[f"{asset}.png"] = texture
        atlas[icon] = {"textures": asset}
    mappings.setdefault(carrier, []).append({
        "type": "definition", "model": model, "bedrock_identifier": model,
        "display_name": display_name, "bedrock_options": {"icon": icon},
    })


def bedrock_mappings(mappings, registry):
    carriers = {
        "flight_platform_parts": "minecraft:iron_trapdoor",
        "buggy_fueling_pad": "minecraft:iron_trapdoor",
        "cargo_pad": "minecraft:iron_trapdoor",
        "pressure_torch_cold": "minecraft:torch",
        "pressure_torch_warm": "minecraft:torch",
        "oxygen_independent_torch": "minecraft:soul_torch",
    }
    result = {}
    actual = {}
    for fallback, entries in mappings.items():
        for entry in entries:
            model = entry["model"]
            if model == NAMESPACE + ":earth_copper_ore":
                continue
            if model in actual or model != entry["bedrock_identifier"]:
                raise ValueError(f"Invalid or duplicate mapping: {model}")
            carrier = carriers.get(model.split(":", 1)[1], fallback)
            actual[model] = carrier
            result.setdefault(carrier, []).append(entry)
    if registry:
        with registry.open(encoding="utf-8-sig", newline="") as handle:
            expected = {row[1]: row[2] for row in csv.reader(handle, delimiter="\t")
                        if row and row[0] in {"BLOCK", "ITEM"} and row[1].startswith(NAMESPACE + ":")}
        if expected != actual:
            raise ValueError(f"Bedrock registry mismatch: {expected.items() ^ actual.items()}")
    return result


def add_bedrock_displays(files, atlas, registry):
    import importlib.util
    path = ROOT.parents[2] / "crossplay/bedrock/registry_pack.py"
    spec = importlib.util.spec_from_file_location("registry_pack", path)
    generator = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(generator)
    displays = json.loads((ROOT / "bedrock-item-displays.json").read_bytes())
    if registry:
        records = generator.read_registry(registry)
        expected = {key for key, record in records.items()
                    if key.startswith(NAMESPACE + ":") and record == ("ENTITY", "minecraft:item_display")}
        if expected != set(displays):
            raise ValueError(f"Display registry mismatch: {expected ^ set(displays)}")
    for key, item in displays.items():
        icon = atlas.get(item.replace(":", "."))
        if not icon or icon["textures"] + ".png" not in files:
            raise ValueError(f"Missing display texture for {item}")
        generator.add_entity(files, key, "mastergal." + key.replace(":", "."),
                             icon["textures"], generator.display_geometry())


def add_native_blockstates(java, registry=None):
    blocks = set(compatibility_blocks()) - {"earth_copper_ore"}
    blocks.update({"lunar_breccia", "lunar_copper_ore", "lunar_tin_ore",
                   "lunar_crystal_ore", "survey_lamp", "pressure_hatch_controller"})
    if registry:
        with registry.open(encoding="utf-8-sig", newline="") as handle:
            exported = {row[1].split(":", 1)[1] for row in csv.reader(handle, delimiter="\t")
                        if row and row[0] == "BLOCK" and row[1].startswith(NAMESPACE + ":")}
        if exported != blocks:
            raise ValueError(f"Registry mismatch: pack only {blocks-exported}, server only {exported-blocks}")
    for name in sorted(blocks):
        item = json.loads(java[f"assets/{NAMESPACE}/items/{name}.json"])["model"]
        model = item["model"]
        if model.startswith(f"{NAMESPACE}:item/"):
            model = f"{NAMESPACE}:block/{name}"
        namespace, path = model.split(":", 1)
        if item["type"] != "minecraft:model" or not (
                namespace == "minecraft" or
                namespace == NAMESPACE and f"assets/{namespace}/models/{path}.json" in java):
            raise ValueError(f"Invalid block model for {name}: {model}")
        java[f"assets/{NAMESPACE}/blockstates/{name}.json"] = json_bytes({
            "variants": {"": {"model": model}}})


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--legacy-source", type=Path, help="Local pinned Galacticraft Legacy checkout")
    parser.add_argument("--registry", type=Path, help="Check native block IDs against SpigotMaster registry.tsv")
    parser.add_argument("--output", type=Path, default=DIST, help="Destination for the generated pack files")
    parser.add_argument("--local-reference-jar", type=Path, help="Local-only 1.7 reference art, never distribute")
    args = parser.parse_args()
    if args.local_reference_jar and not args.legacy_source:
        parser.error("Local reference art requires --legacy-source")
    if args.legacy_source and args.output.resolve() == DIST:
        parser.error("--legacy-source requires a separate --output for the local candidate")
    upstream, notice = load_upstream(args.legacy_source) if args.legacy_source else ({}, None)
    if upstream:
        prepare_upstream_ui(upstream)
        if args.local_reference_jar:
            asset = json.loads((ROOT / "legacy-textures.json").read_bytes())["local_extractor"]
            with ZipFile(args.local_reference_jar) as archive:
                data = archive.read(asset["source"])
            if hashlib.sha256(data).hexdigest() != asset["sha256"]:
                raise ValueError("Unexpected 1.7 extractor texture")
            upstream["core_oil_extractor"] = upstream["legacy_oil_extractor"] = data
            upstream.update(reference_art(args.local_reference_jar, upstream))
    sprites = json.loads((ROOT / "sprites.json").read_text(encoding="utf-8"))
    rocket_names = {"rocket_t2": "二级火箭", "rocket_t3": "三级火箭", "cargo_rocket": "货运火箭"}
    for rocket, name in rocket_names.items():
        sprites[rocket] = {**sprites["rocket"], "name": name}
    textures = {item_id: upstream.get(item_id) or render_sprite(item_id, sprite)
                for item_id, sprite in sprites.items()}
    pack_icon = textures["survey_lamp"]
    java = {
        "pack.mcmeta": java_metadata(PACK_NAME),
        "pack.png": pack_icon,
        **surface_rock(upstream),
    }
    ore_models = block_models(upstream)
    java.update(ore_models)
    for ore in ("lunar_copper_ore", "lunar_tin_ore", "lunar_crystal_ore"):
        java[f"assets/{NAMESPACE}/items/{ore}.json"] = json_bytes({
            "model": {"type": "minecraft:model", "model": f"{NAMESPACE}:block/{ore}"}})
    for state, level in (("empty", 0), ("half", 5), ("full", 10)):
        target = f"assets/{NAMESPACE}/textures/gui/sprites/oxygen/{state}.png"
        if upstream:
            java[target] = upstream[f"oxygen_{state}"]
            continue
        cells = ["................", ".....######.....", "....#hhbbbd#....", "...#bbbbbbbd#..."]
        for y in range(10):
            cells.append("...#hggggggd#..." if y >= 10 - level else "...#dddddddd#...")
        cells.extend(["....#bbbbbb#....", ".....######....."])
        java[target] = render_sprite(state, {
            "palette": {"#":"122131","h":"E6FFFA","b":"95B2C2","g":"51EAC5","d":"334453"}, "pixels": cells})
    bedrock = {
        "manifest.json": json_bytes({
            "format_version": 2,
            "header": {
                "name": PACK_NAME,
                "description": "圣旮旯月面材料的基岩版物品贴图",
                "uuid": "59ca27e1-623b-474e-959f-2dd6d64e9512",
                "version": BEDROCK_VERSION,
                "min_engine_version": [1, 21, 0],
            },
            "modules": [{
                "type": "resources",
                "uuid": "fe501e99-d15f-42a8-902e-bc9abcf49371",
                "version": BEDROCK_VERSION,
            }],
        }),
        "pack_icon.png": pack_icon,
    }
    for button, fallback in (("status", "circuit"), ("moon", "rocket"), ("return", "survey_lamp"),
                             ("fuel", "fuel"), ("rocket", "rocket"), ("mask", "mask"), ("gear", "gear"),
                             ("tank", "light_tank")):
        path = f"{MENU_FOLDER}/{button}.png"
        icon = upstream.get("menu_" + button) or textures[fallback]
        java[f"assets/minecraft/{path}"] = icon
        bedrock[path] = icon
    for name, icon in star_map(upstream, textures):
        path = f"{MENU_FOLDER}/starmap/{name}.png"
        java[f"assets/minecraft/{path}"] = icon
        bedrock[path] = icon
    if notice:
        java[UPSTREAM_NOTICE] = notice
        bedrock[UPSTREAM_NOTICE] = notice
        ore_models[UPSTREAM_NOTICE] = notice
    atlas = {}
    mappings = {}
    for item_id, sprite in sprites.items():
        model = f"{NAMESPACE}:{item_id}"
        item_asset = f"{NAMESPACE}:item/{item_id}"
        java[f"assets/{NAMESPACE}/items/{item_id}.json"] = json_bytes({"model": {
            "type": "minecraft:model", "model": item_asset,
        }})
        java[f"assets/{NAMESPACE}/models/item/{item_id}.json"] = json_bytes({
            "parent": "minecraft:item/generated", "textures": {"layer0": item_asset},
        })
        java[f"assets/{NAMESPACE}/textures/item/{item_id}.png"] = textures[item_id]
        if item_id == "survey_lamp":
            # The luminous housing must cover the full collision block, including its corners.
            face = ["oooooooooooooooo", "oabbbbbbbbbbbbao", "obodddddddddodbo",
                    "obdyyyyyyyyyydbo", "obdywwwwwwwwydbo", "obdywhhhhhhwydbo",
                    "obdywhcccchwydbo", "obdywhcccchwydbo"]
            housing = render_sprite(item_id, {"palette": sprite["palette"], "pixels": face + face[::-1]})
            compatible_block_model(java, item_id, housing, "minecraft:block/glowstone")

        icon = f"{NAMESPACE}.{item_id}"
        bedrock_asset = f"textures/items/{NAMESPACE}/{item_id}"
        bedrock[f"{bedrock_asset}.png"] = textures[item_id]
        atlas[icon] = {"textures": bedrock_asset}
        mappings.setdefault(sprite["carrier"], []).append({
            "type": "definition",
            "model": model,
            "bedrock_identifier": model,
            "display_name": sprite["name"],
            "bedrock_options": {"icon": icon},
        })
    for metal, carrier, name in (("copper", "copper_ore", "月面铜矿"), ("tin", "deepslate_iron_ore", "月面锡矿"),
                                  ("crystal", "deepslate_lapis_ore", "辉月晶矿"), ("breccia", "brown_mushroom_block", "月壤角砾岩")):
        item_id = "lunar_breccia" if metal == "breccia" else f"lunar_{metal}_ore"
        asset = f"textures/items/{NAMESPACE}/{item_id}"
        bedrock[asset + ".png"] = java[f"assets/{NAMESPACE}/textures/block/{item_id}.png"]
        icon = f"{NAMESPACE}.{item_id}"
        atlas[icon] = {"textures": asset}
        mappings[f"minecraft:{carrier}"] = [{"type": "definition", "model": f"{NAMESPACE}:{item_id}",
            "bedrock_identifier": f"{NAMESPACE}:{item_id}", "display_name": name, "bedrock_options": {"icon": icon}}]
    # Each functional building block has its own model ID, even when reusing a vanilla shape.
    aliases = json.loads((ROOT / "building-items.json").read_text(encoding="utf8"))
    for item_id, details in aliases.items():
        carrier = details["carrier"]
        model = {"iron_door": "item/iron_door", "polished_tuff_wall": "block/polished_tuff_wall_inventory",
                 "waxed_cut_copper_stairs": "block/cut_copper_stairs",
                 "waxed_exposed_cut_copper_stairs": "block/exposed_cut_copper_stairs"}.get(carrier, "block/" + carrier)
        compatible_block_model(java, item_id, upstream.get(item_id), "minecraft:" + model)
        asset = f"textures/items/{NAMESPACE}/{item_id}"
        # Shared building icon silhouettes with different material colors.
        color = "C27B53" if "red_" in item_id or "copper" in carrier else "83C5D8" if "ice" in item_id else "91A6B8"
        cells = []
        for y in range(16):
            row = ""
            for x in range(16):
                left = 5 if "door" in carrier else 2
                top = 8 if ("slab" in carrier or ("stairs" in carrier and x < 8)) else 2
                row += "." if x < left or x > 13 or y < top or y > 13 else (
                    "o" if x == left or x == 13 or y == top or y == 13 else "w" if y == top + 1 else "c")
            cells.append(row)
        if item_id == "flight_platform_parts":
            bedrock[asset + ".png"] = upstream.get(item_id) or java[f"assets/{NAMESPACE}/textures/block/lunar_breccia.png"]
        else:
            bedrock[asset + ".png"] = upstream.get(item_id) or render_sprite(
                item_id, {"palette": {"o":"293646","c":color,"w":"CDE5F0"}, "pixels":cells})
        icon = f"{NAMESPACE}.{item_id}"
        atlas[icon] = {"textures": asset}
        mappings.setdefault(f"minecraft:{carrier}", []).append({"type":"definition", "model":f"{NAMESPACE}:{item_id}",
            "bedrock_identifier":f"{NAMESPACE}:{item_id}", "display_name": details["name"], "bedrock_options":{"icon":icon}})
    for item_id, label in compatibility_blocks().items():
        if item_id in aliases:
            continue
        texture = upstream.get(item_id)
        if item_id in {"beam_intake", "beam_relay", "relay_platform", "relay_platform_cell", "extractor_dock"} and texture:
            elements, atlas_png = upstream[item_id + "_mesh"]
            surface = f"{NAMESPACE}:block/{item_id}"
            java[f"assets/{NAMESPACE}/textures/block/{item_id}.png"] = atlas_png
            java[f"assets/{NAMESPACE}/models/block/{item_id}.json"] = json_bytes({
                "textures": {"surface": surface, "particle": surface}, "elements": elements})
            model = f"{NAMESPACE}:item/{item_id}"
            java[f"assets/{NAMESPACE}/textures/item/{item_id}.png"] = texture
            java[f"assets/{NAMESPACE}/models/item/{item_id}.json"] = json_bytes({
                "parent": "minecraft:item/generated", "textures": {"layer0": model}})
            java[f"assets/{NAMESPACE}/items/{item_id}.json"] = json_bytes({
                "model": {"type": "minecraft:model", "model": model}})
        else:
            compatible_block_model(java, item_id, texture, "minecraft:block/smooth_stone")
        carrier = "smooth_stone_slab" if item_id.endswith("_slab") else (
            "polished_tuff_wall" if item_id.endswith("_wall") else "smooth_stone")
        add_mapping(bedrock, mappings, atlas, item_id, label, "minecraft:" + carrier, texture, "stone")
    if args.legacy_source:
        import_block_models(java, args.legacy_source)
    if args.local_reference_jar:
        reference_faces(java, args.local_reference_jar)
    for entry in compatibility_items():
        item_id = entry["id"]
        carrier = entry["carrier"].lower()
        model = f"minecraft:item/{carrier}"
        texture = upstream.get(item_id)
        if item_id == "legacy_flag_american" and texture is None:
            texture = render_sprite(item_id, {
                "palette": {"p": "adb6c3", "w": "f5f4ea", "b": "213b76", "r": "c13442"},
                "pixels": ["..p.............", "..pbbbbbbrrrrrr.",
                           "..pbwbwbwwwwwww.", "..pbbbbbbrrrrrr.",
                           "..pbwbwbwwwwwww.", "..pbbbbbbrrrrrr.",
                           "..pwwwwwwwwwwww.", "..prrrrrrrrrrrr.",
                           "..pwwwwwwwwwwww.", "..prrrrrrrrrrrr."] + ["..p............."] * 6,
            })
        if texture is not None:
            model = f"{NAMESPACE}:item/{item_id}"
            java[f"assets/{NAMESPACE}/textures/item/{item_id}.png"] = texture
            java[f"assets/{NAMESPACE}/models/item/{item_id}.json"] = json_bytes({
                "parent": "minecraft:item/handheld" if carrier.startswith("diamond_") else "minecraft:item/generated",
                "textures": {"layer0": model}})
        definition = {"type": "minecraft:model", "model": model}
        if item_id in {"legacy_rocket_tier1_18cargo", "legacy_rocket_tier1_36cargo", "legacy_rocket_tier1_54cargo"}:
            badge = f"{NAMESPACE}:item/rocket_cargo_badge"
            java[f"assets/{NAMESPACE}/models/item/rocket_cargo_badge.json"] = json_bytes({
                "parent": "minecraft:item/chest",
                "display": {"gui": {"rotation": [30, 225, 0], "translation": [4.5, -4.5, 4], "scale": [.27, .27, .27]}}})
            chest = {"type": "minecraft:special", "base": badge,
                     "model": {"type": "minecraft:chest", "texture": "minecraft:normal"}}
            definition = {"type": "minecraft:select", "property": "minecraft:display_context",
                          "cases": [{"when": "gui", "model": {"type": "minecraft:composite",
                                    "models": [definition, chest]}}], "fallback": definition}
        java[f"assets/{NAMESPACE}/items/{item_id}.json"] = json_bytes({"model": definition})
        add_mapping(bedrock, mappings, atlas, item_id, entry["display_name"], "minecraft:" + carrier, texture, carrier)
    bedrock["textures/item_texture.json"] = json_bytes({
        "resource_pack_name": NAMESPACE,
        "texture_name": "atlas.items",
        "texture_data": atlas,
    })

    args.output.mkdir(parents=True, exist_ok=True)
    from building_shapes import add_building_shapes
    add_building_shapes(java, NAMESPACE)
    add_native_blockstates(java, args.registry)
    mappings = bedrock_mappings(mappings, args.registry)
    add_bedrock_displays(bedrock, atlas, args.registry)
    java_path = args.output / "shenggala-lunar-java.zip"
    write_pack(java_path, java)
    sha1 = hashlib.sha1(java_path.read_bytes(), usedforsecurity=False).hexdigest()
    write_pack(args.output / "shenggala-lunar.mcpack", bedrock)
    (args.output / "shenggala-lunar.json").write_bytes(json_bytes({"format_version": 2, "items": mappings}))
    (args.output / "resource-pack.sha1").write_bytes(f"{sha1}\n".encode("ascii"))
    print(f"{java_path.name} SHA-1 {sha1}")
    write_block_models(args.output, ore_models)


if __name__ == "__main__":
    main()
