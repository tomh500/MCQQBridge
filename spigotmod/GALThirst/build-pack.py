"""Build GALThirst packs. Upstream sprites are required and stay in local build output."""

import argparse
from io import BytesIO
import json
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

QUALITY = dict(zip(("dirty", "slightly_dirty", "acceptable", "purified"),
                   ("污水", "微浊水", "可饮用水", "净化水")))
# Java model and Bedrock texture for builds without the supplied local artwork.
ITEMS = {
    "clay_bowl": ("生陶碗", "clay_ball", "clay_ball"),
    "terracotta_bowl": ("陶碗", "flower_pot", "flower_pot"),
    "cup": ("木杯", "bowl", "bowl"),
    "canteen": ("水壶", "leather", "leather"),
    "sand_filter": ("滤网", "string", "string"),
    "charcoal_filter": ("木炭滤网", "charcoal", "charcoal"),
    "dirty_filter": ("脏滤网", "stick", "stick"),
}


def write(pack, path, data):
    entry = ZipInfo(path, (2000, 1, 1, 0, 0, 0))
    pack.writestr(entry, data if isinstance(data, bytes) else json.dumps(data, ensure_ascii=False), ZIP_DEFLATED)


def reference_sprites(root):
    from PIL import Image

    def png_bytes(image):
        result = BytesIO()
        image.save(result, "PNG")
        return result.getvalue()

    def load(path):
        with Image.open(root / path) as image:
            return image.convert("RGBA")

    def asset(path):
        return (root / path).read_bytes()

    sheet = load("gui/thirst_icons.png")
    empty = sheet.crop((0, 0, 9, 9))
    hud = {"empty": png_bytes(empty)}
    for name, x in {"half": 8, "full": 16}.items():
        hud[name] = png_bytes(Image.alpha_composite(empty, sheet.crop((x, 0, x + 9, 9))))
    hud["reserve"] = png_bytes(load("gui/appleskin_icons.png").crop((27, 0, 36, 9)))
    items = {
        "clay_bowl": asset("item/clay_bowl.png"),
        "terracotta_bowl": asset("item/terracotta_bowl.png"),
        "sand_filter": asset("block/sand_filter.png"),
    }
    filled_bowl = asset("item/terracotta_water_bowl.png")
    items.update({f"terracotta_bowl_{quality}": filled_bowl for quality in QUALITY})
    return hud, items


def legacy_items(root):
    def asset(name):
        return (root / f"{name}.png").read_bytes()

    items = {key: asset(name) for key, name in {
        "cup": "cup", "canteen": "canteen", "sand_filter": "filter",
        "charcoal_filter": "coal_filter", "dirty_filter": "dirty_filter",
    }.items()}
    for quality in QUALITY:
        items[f"cup_{quality}"] = asset("filtered_water" if quality == "purified" else "water")
        items[f"canteen_{quality}"] = items["canteen"]
    return items


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--reference-textures", type=Path, metavar="THIRST_TEXTURE_DIRECTORY")
    parser.add_argument("--legacy-items", type=Path, metavar="LEGACY_ITEMS_DIRECTORY")
    options = parser.parse_args()
    references = Path(__file__).resolve().parents[1] / "期望还原" / "饮水"
    modern = options.reference_textures or references / "Thirst-Mod-源码git仓库 三分支/src/main/resources/assets/thirst/textures"
    legacy = options.legacy_items or references / "thirstmod-低版本另行仓库/source/resources/assets/thirstmod/textures/items"
    if not modern.is_dir() or not legacy.is_dir():
        parser.error("Supply the original --reference-textures and --legacy-items directories for local builds.")
    source_hud, source_items = reference_sprites(modern)
    source_items.update(legacy_items(legacy))
    stem = "GALThirst-reference-local"
    output = Path(__file__).resolve().parent / "build" / f"{stem}-resource-pack.zip"
    output.parent.mkdir(exist_ok=True)
    with ZipFile(output, "w") as pack:
        write(pack, "pack.mcmeta", {"pack": {
            "description": "GALThirst", "min_format": [88, 0], "max_format": [97, 1],
        }})
        for name, data in source_hud.items():
            write(pack, f"assets/galthirst/textures/gui/sprites/hud/{name}.png", data)
        for kind, (_, vanilla, _) in ITEMS.items():
            qualities = (None, *QUALITY) if kind in {"terracotta_bowl", "cup", "canteen"} else (None,)
            for quality in qualities:
                name = f"{kind}_{quality}" if quality else kind
                root = "assets/galthirst"
                model = f"minecraft:item/{vanilla}"
                if name in source_items:
                    write(pack, f"{root}/textures/item/{name}.png", source_items[name])
                    write(pack, f"{root}/models/item/{name}.json",
                          {"parent": "minecraft:item/generated", "textures": {"layer0": f"galthirst:item/{name}"}})
                    model = f"galthirst:item/{name}"
                write(pack, f"{root}/items/{name}.json",
                      {"model": {"type": "minecraft:model", "model": model}})
        for quality in QUALITY:
            write(pack, f"assets/galthirst/items/water_bottle_{quality}.json", {
                "model": {"type": "minecraft:model", "model": "minecraft:item/potion",
                          "tints": [{"type": "minecraft:potion", "default": 3694022}]},
            })
    bedrock = output.with_name(f"{stem}.mcpack")
    mappings, atlas = {}, {}
    with ZipFile(bedrock, "w") as pack:
        metadata = (Path(__file__).resolve().parent / "src/main/resources/plugin.yml").read_text(encoding="utf-8")
        version = [int(part) for part in next(line.split()[1] for line in metadata.splitlines()
                                             if line.startswith("version: ")).split(".")]
        write(pack, "manifest.json", {"format_version": 2, "header": {
            "name": "圣旮旯 · 饮水", "description": "陶碗、水壶与水质",
            "uuid": "e0200af2-fc78-4ad5-a000-5c3631d7ef84", "version": version,
            "min_engine_version": [1, 21, 0]}, "modules": [{"type": "resources",
            "uuid": "82bf61de-030e-43a8-8a8e-ff979c740a73", "version": version}]})
        for kind, (name, _, vanilla) in ITEMS.items():
            qualities = (None, *QUALITY) if kind in {"terracotta_bowl", "cup", "canteen"} else (None,)
            for quality in qualities:
                key = f"{kind}_{quality}" if quality else kind
                display = f"{name} · {QUALITY[quality]}" if quality else name
                texture = f"textures/items/{vanilla}"
                if key in source_items:
                    texture = f"textures/items/galthirst/{key}"
                    write(pack, texture + ".png", source_items[key])
                icon = "galthirst." + key
                atlas[icon] = {"textures": texture}
                mappings.setdefault("minecraft:brick", []).append({
                    "type": "definition", "model": "galthirst:" + key, "bedrock_identifier": "galthirst:" + key,
                    "display_name": display, "bedrock_options": {"icon": icon},
                })
        write(pack, "textures/item_texture.json", {"resource_pack_name": "galthirst",
            "texture_name": "atlas.items", "texture_data": atlas})
    output.with_name(f"{stem}.json").write_text(json.dumps({"format_version": 2, "items": mappings},
            ensure_ascii=False, indent=2), encoding="utf-8")
    print(output, bedrock, len(atlas))


if __name__ == "__main__":
    main()
