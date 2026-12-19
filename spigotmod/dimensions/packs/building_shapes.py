"""World-only models for marked stairs, walls and slabs. Inventory models stay unchanged."""

import json


def _parts(kind):
    # Flag order matches BuildingShapes. Item displays rotate 180 degrees around Y.
    if kind == "wall":
        yield (4, 0, 4), (12, 16, 12)
        for x, z, xx, zz in ((5, 0, 11, 8), (8, 5, 16, 11), (5, 8, 11, 16), (0, 5, 8, 11)):
            for height in (14, 16):
                yield (x, 0, z), (xx, height, zz)
    else:
        yield (0, 0, 0), (16, 8, 16)
        yield (0, 8, 0), (16, 16, 16)
        if kind == "stairs":
            for y in (0, 8):
                for x, z in ((0, 0), (8, 0), (8, 8), (0, 8)):
                    yield (x, y, z), (x + 8, y + 8, z + 8)


def _element(start, end):
    x, y, z = start
    xx, yy, zz = end
    # Keep UVs on the original pixel grid while clearing the carrier at internal steps too.
    return {
        "from": [16 - xx - .025, y - .025, 16 - zz - .025],
        "to": [16 - x + .025, yy + .025, 16 - z + .025],
        "faces": {
            "up": {"texture": "#top", "uv": [x, z, xx, zz], "rotation": 180},
            "down": {"texture": "#bottom", "uv": [x, 16 - zz, xx, 16 - z], "rotation": 180},
            "south": {"texture": "#side", "uv": [16 - xx, 16 - yy, 16 - x, 16 - y]},
            "north": {"texture": "#side", "uv": [x, 16 - yy, xx, 16 - y]},
            "west": {"texture": "#side", "uv": [16 - zz, 16 - yy, 16 - z, 16 - y]},
            "east": {"texture": "#side", "uv": [z, 16 - yy, zz, 16 - y]},
        },
    }


def add_building_shapes(java, namespace):
    prefix = f"assets/{namespace}/"

    def write(path, data):
        java[prefix + path + ".json"] = json.dumps(data, separators=(",", ":")).encode()

    for path in sorted(java):
        if not path.startswith(prefix + "items/") or not path.endswith(("_wall.json", "_slab.json", "_stairs.json")):
            continue
        key = path[len(prefix + "items/"):-5]
        if "/" in key:
            continue
        source = java.get(prefix + f"models/block/{key}.json")
        textures = json.loads(source)["textures"] if source else {"side": f"{namespace}:block/lunar_breccia"}
        side = textures.get("side") or textures["wall"]
        surface = {"side": side, "top": textures.get("top", textures.get("wall_top", side)),
                   "bottom": textures.get("bottom", textures.get("wall_bot", side)), "particle": side}
        models = []
        for index, bounds in enumerate(_parts(key.rsplit("_", 1)[1])):
            model = f"block/building/{key}_{index}"
            write("models/" + model, {"textures": surface, "elements": [_element(*bounds)]})
            models.append({"type": "minecraft:condition", "property": "minecraft:custom_model_data",
                           "index": index, "on_false": {"type": "minecraft:empty"},
                           "on_true": {"type": "minecraft:model", "model": f"{namespace}:{model}"}})
        write(f"items/building/{key}", {"model": {"type": "minecraft:composite", "models": models}})
