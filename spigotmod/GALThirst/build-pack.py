"""Build the original GALThirst item sprites and the optional Java resource pack."""

import json
import struct
import zlib
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

QUALITY = {
    "dirty": (113, 81, 61),
    "slightly_dirty": (141, 134, 76),
    "acceptable": (61, 150, 187),
    "purified": (91, 220, 248),
}

# Each row describes one pixel per character, centered on the item canvas.
SHAPES = {
    "water_bottle": ("###", "#g#", "#g#", "#####", "#ggg#", "#gll#",
                     "#lllll#", "#hllll#", "#hllll#", "#lllll#", "#####"),
    "clay_bowl": ("###########", "#ooooooooo#", "#ohhhhooo#",
                 "#oooooooo#", "#oooooo#", "######"),
    "terracotta_bowl": ("###########", "#lllllllll#", "#hlllllll#",
                         "#oooooooo#", "#oooooo#", "######"),
    "canteen": ("#####", "#ooo#", "#ooo#", "#######", "#ooooo#",
                "#olloolo#", "#ollllo#", "#ollllo#", "#ooooo#", "#######"),
    "sand_filter": ("#######", "#hhhhh#", "#ooooo#", "#hhhhh#", "#ooooo#",
                    "#hhhhh#", "#####", "#o#", "###"),
}


def png(shape, liquid, size=16, colors=None):
    palette = colors or {
        "#": (47, 38, 48), "g": (209, 235, 238), "o": (171, 101, 71),
        "h": (238, 181, 117), "l": liquid or (106, 67, 59),
    }
    pixels = [[bytes(4) for _ in range(size)] for _ in range(size)]
    top = (size - len(shape)) // 2
    for y, row in enumerate(shape, top):
        left = (size - len(row)) // 2
        for x, symbol in enumerate(row, left):
            if symbol != ".":
                pixels[y][x] = bytes((*palette[symbol], 255))

    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))

    scanlines = b"".join(b"\0" + b"".join(row) for row in pixels)
    header = struct.pack(">IIBBBBB", size, size, 8, 6, 0, 0, 0)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", header) + chunk(b"IDAT", zlib.compress(scanlines)) + chunk(b"IEND", b"")


def write(pack, path, data):
    entry = ZipInfo(path, (2000, 1, 1, 0, 0, 0))
    pack.writestr(entry, data if isinstance(data, bytes) else json.dumps(data, ensure_ascii=False), ZIP_DEFLATED)


def main():
    output = Path(__file__).resolve().parent / "build" / "GALThirst-resource-pack.zip"
    output.parent.mkdir(exist_ok=True)
    with ZipFile(output, "w") as pack:
        write(pack, "pack.mcmeta", {"pack": {
            "description": "GALThirst", "min_format": [88, 0], "max_format": [97, 1],
        }})
        inks = {"#": (16, 24, 42), "h": (206, 246, 255), "c": (91, 209, 249),
                "l": (34, 106, 187), "e": (53, 62, 79), "r": (109, 182, 255)}
        hud = {
            "full": ("#", "#h#", "#hhc#", "#hccl#", "#cclll#", "#cllll#", "#lll#", "###"),
            "half": ("#", "#e#", "#eee#", "#eeee#", "#hccll#", "#cllll#", "#lll#", "###"),
            "empty": ("#", "#e#", "#eee#", "#eeee#", "#eeeee#", "#eeeee#", "#eee#", "###"),
            "reserve": (".........", ".........", "......r..", "......r..", ".......r.",
                        ".......r.", "......r..", ".....r...", "........."),
        }
        for name, silhouette in hud.items():
            write(pack, f"assets/galthirst/textures/gui/sprites/hud/{name}.png", png(silhouette, None, 9, inks))
        for kind, shape in SHAPES.items():
            variants = dict(QUALITY) if kind == "water_bottle" else {None: None}
            if kind in {"terracotta_bowl", "canteen"}:
                variants.update(QUALITY)
            for quality, liquid in variants.items():
                name = f"{kind}_{quality}" if quality else kind
                root = "assets/galthirst"
                write(pack, f"{root}/textures/item/{name}.png", png(shape, liquid))
                write(pack, f"{root}/models/item/{name}.json",
                      {"parent": "minecraft:item/generated", "textures": {"layer0": f"galthirst:item/{name}"}})
                write(pack, f"{root}/items/{name}.json",
                      {"model": {"type": "minecraft:model", "model": f"galthirst:item/{name}"}})
    bedrock = output.with_name("GALThirst.mcpack")
    mappings, atlas = {}, {}
    with ZipFile(output) as source, ZipFile(bedrock, "w") as pack:
        version = [0, 1, 5]
        write(pack, "manifest.json", {"format_version": 2, "header": {
            "name": "圣旮旯 · 饮水", "description": "陶碗、水壶与水质",
            "uuid": "e0200af2-fc78-4ad5-a000-5c3631d7ef84", "version": version,
            "min_engine_version": [1, 21, 0]}, "modules": [{"type": "resources",
            "uuid": "82bf61de-030e-43a8-8a8e-ff979c740a73", "version": version}]})
        for path in sorted(source.namelist()):
            if not path.startswith("assets/galthirst/textures/item/"):
                continue
            key = Path(path).stem
            kind = next(k for k in SHAPES if key == k or key.startswith(k + "_"))
            name = {"water_bottle": "", "clay_bowl": "生陶碗", "terracotta_bowl": "陶碗",
                    "canteen": "水壶", "sand_filter": "沙滤器"}[kind]
            quality = dict(zip(QUALITY, ("污水", "微浊水", "可饮用水", "净化水"))).get(key[len(kind)+1:])
            if quality:
                name = (name + " · " if name else "") + quality
            texture = f"textures/items/galthirst/{key}"
            write(pack, texture + ".png", source.read(path))
            icon = "galthirst." + key
            atlas[icon] = {"textures": texture}
            carrier = "minecraft:potion" if kind == "water_bottle" else "minecraft:brick"
            mappings.setdefault(carrier, []).append({"type": "definition", "model": "galthirst:" + key,
                "bedrock_identifier": "galthirst:" + key, "display_name": name, "bedrock_options": {"icon": icon}})
        write(pack, "textures/item_texture.json", {"resource_pack_name": "galthirst",
            "texture_name": "atlas.items", "texture_data": atlas})
    output.with_name("GALThirst.json").write_text(json.dumps({"format_version": 2, "items": mappings},
            ensure_ascii=False, indent=2), encoding="utf-8")
    print(output, bedrock, len(atlas))


if __name__ == "__main__":
    main()
