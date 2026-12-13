"""Build Java and Bedrock packs from the hand-drawn, shared pixel grids."""

import hashlib
import json
import struct
import zlib
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo


ROOT = Path(__file__).resolve().parent
DIST = ROOT / "dist"
NAMESPACE = "shenggaladimensions"
PACK_NAME = "圣旮旯月面材料"
BEDROCK_VERSION = [0, 2, 6]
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


def block_models():
    block_art = json.loads((ROOT / "blocks.json").read_text(encoding="utf-8"))
    entries = {}
    for block_id, ore in block_art["ores"].items():
        rows = [
            "".join(base if mineral == "." else mineral for base, mineral in zip(base_row, ore_row, strict=True))
            for base_row, ore_row in zip(block_art["pixels"], ore["pixels"], strict=True)
        ]
        texture = render_sprite(block_id, {"palette": block_art["palette"] | ore["palette"], "pixels": rows})
        entries[f"assets/{NAMESPACE}/textures/block/{block_id}.png"] = texture
        entries[f"assets/{NAMESPACE}/models/block/{block_id}.json"] = json_bytes({
            "parent": "minecraft:block/cube_all",
            "textures": {"all": f"{NAMESPACE}:block/{block_id}"},
        })
    return entries


def write_block_models(entries):
    entries = {**entries, "pack.mcmeta": java_metadata("圣旮旯月面矿脉模型"),
               "pack.png": entries[f"assets/{NAMESPACE}/textures/block/lunar_crystal_ore.png"]}
    path = DIST / "shenggala-lunar-block-models-java.zip"
    write_pack(path, entries)
    sha1 = hashlib.sha1(path.read_bytes(), usedforsecurity=False).hexdigest()
    (DIST / "block-models.sha1").write_bytes(f"{sha1}\n".encode("ascii"))
    print(f"{path.name} SHA-1 {sha1}")


def surface_rock():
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
    return {
        f"assets/{NAMESPACE}/textures/block/lunar_breccia.png": render_sprite("lunar_breccia", art),
        f"assets/{NAMESPACE}/models/block/lunar_breccia.json": json_bytes({
            "parent": "minecraft:block/cube_all", "textures": {"all": model},
        }),
        f"assets/{NAMESPACE}/items/lunar_breccia.json": json_bytes({"model": {"type": "minecraft:model", "model": model}}),
        "assets/minecraft/blockstates/brown_mushroom_block.json": json_bytes({"multipart": multipart}),
    }


def main():
    sprites = json.loads((ROOT / "sprites.json").read_text(encoding="utf-8"))
    textures = {item_id: render_sprite(item_id, sprite) for item_id, sprite in sprites.items()}
    pack_icon = textures["survey_lamp"]
    java = {
        "pack.mcmeta": java_metadata(PACK_NAME),
        "pack.png": pack_icon,
        **surface_rock(),
    }
    java.update(block_models())
    for ore in ("lunar_copper_ore", "lunar_tin_ore", "lunar_crystal_ore"):
        java[f"assets/{NAMESPACE}/items/{ore}.json"] = json_bytes({
            "model": {"type": "minecraft:model", "model": f"{NAMESPACE}:block/{ore}"}})
    for state, level in (("empty", 0), ("half", 5), ("full", 10)):
        cells = ["................", ".....######.....", "....#hhbbbd#....", "...#bbbbbbbd#..."]
        for y in range(10):
            cells.append("...#hggggggd#..." if y >= 10 - level else "...#dddddddd#...")
        cells.extend(["....#bbbbbb#....", ".....######....."])
        java[f"assets/{NAMESPACE}/textures/gui/sprites/oxygen/{state}.png"] = render_sprite(state, {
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
        java[f"assets/{NAMESPACE}/items/{item_id}.json"] = json_bytes({
            "model": {"type": "minecraft:model", "model": "minecraft:" + model}})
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
        bedrock[asset + ".png"] = render_sprite(item_id, {"palette": {"o":"293646","c":color,"w":"CDE5F0"}, "pixels":cells})
        icon = f"{NAMESPACE}.{item_id}"
        atlas[icon] = {"textures": asset}
        mappings.setdefault(f"minecraft:{carrier}", []).append({"type":"definition", "model":f"{NAMESPACE}:{item_id}",
            "bedrock_identifier":f"{NAMESPACE}:{item_id}", "display_name": details["name"], "bedrock_options":{"icon":icon}})
    bedrock["textures/item_texture.json"] = json_bytes({
        "resource_pack_name": NAMESPACE,
        "texture_name": "atlas.items",
        "texture_data": atlas,
    })

    DIST.mkdir(exist_ok=True)
    java_path = DIST / "shenggala-lunar-java.zip"
    write_pack(java_path, java)
    sha1 = hashlib.sha1(java_path.read_bytes(), usedforsecurity=False).hexdigest()
    write_pack(DIST / "shenggala-lunar.mcpack", bedrock)
    (DIST / "shenggala-lunar.json").write_bytes(json_bytes({"format_version": 2, "items": mappings}))
    (DIST / "resource-pack.sha1").write_bytes(f"{sha1}\n".encode("ascii"))
    print(f"{java_path.name} SHA-1 {sha1}")
    write_block_models(block_models())


if __name__ == "__main__":
    main()
