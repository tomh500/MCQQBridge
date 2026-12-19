"""Build data-only Geyser resources from a MasterGAL startup registry."""

import json
from contextlib import nullcontext
from pathlib import Path
import re
from zipfile import ZipFile


def json_bytes(value):
    return json.dumps(value, ensure_ascii=False, separators=(",", ":"), sort_keys=True,
                      allow_nan=False).encode("utf-8")


def read_registry(path):
    if path.stat().st_size > 512 * 1024:
        raise ValueError("registry exceeds 512 KiB")
    records = {}
    for number, line in enumerate(re.split(r"\r?\n", path.read_bytes().decode("utf-8")), 1):
        if not line or line.startswith("#"):
            continue
        parts = line.split("\t")
        if len(parts) != 3:
            raise ValueError(f"expected three fields at line {number}")
        kind, key, carrier = parts
        if (kind not in {"BLOCK", "ITEM", "ENTITY"} or key in records
                or not re.fullmatch("[a-z0-9_]{1,64}:[a-z0-9_]{1,64}", key)
                or key.startswith("minecraft:") or not re.fullmatch("minecraft:[a-z0-9_]{1,64}", carrier)):
            raise ValueError(f"invalid or duplicate registry entry at line {number}")
        if len(records) >= 4096:
            raise ValueError("registry exceeds 4096 entries")
        records[key] = (kind, carrier)
    if sum(len(key) + len(kind) + len(carrier) + 3 for key, (kind, carrier) in records.items()) > 512 * 1024:
        raise ValueError("canonical registry exceeds 512 KiB")
    return records


def read_asset(source, path):
    if isinstance(source, Path):
        file = (source / path).resolve(strict=True)
        if source not in file.parents:
            raise ValueError(f"asset escapes resource root: {path}")
        size = file.stat().st_size
    else:
        size = source.getinfo(path).file_size
    if size > 4 * 1024 * 1024:
        raise ValueError(f"asset exceeds 4 MiB: {path}")
    data = file.read_bytes() if isinstance(source, Path) else source.read(path)
    if path.endswith(".png") and not data.startswith(b"\x89PNG\r\n\x1a\n\0\0\0\rIHDR"):
        raise ValueError(f"not a PNG: {path}")
    return data


def resource_path(reference, folder, suffix):
    if not isinstance(reference, str) or not re.fullmatch(
            r"(?:[a-z0-9_.-]+:)?[a-z0-9_.-]+(?:/[a-z0-9_.-]+)*", reference):
        raise ValueError(f"invalid resource reference: {reference}")
    domain, _, path = reference.rpartition(":")
    if any(part in {".", ".."} for part in [domain, *path.split("/")]):
        raise ValueError(f"unsafe resource reference: {reference}")
    return f"assets/{domain or 'minecraft'}/{folder}/{path}.{suffix}"


def optional_json(source, path):
    try:
        data = read_asset(source, path)
    except (FileNotFoundError, KeyError):
        return None
    value = json.loads(data)
    if not isinstance(value, dict):
        raise ValueError(f"expected JSON object: {path}")
    return value


def inventory_model(node, key, depth=0):
    """Pick one static inventory layer. Dynamic renderers never run during conversion."""
    if depth > 16 or not isinstance(node, dict) or not isinstance(node.get("type"), str):
        raise ValueError(f"invalid or deeply nested item model for {key}")
    kind = node["type"].removeprefix("minecraft:")
    if kind == "model":
        reference = node.get("model")
        if not isinstance(reference, str):
            raise ValueError(f"missing static model for {key}")
        return reference
    if kind == "select" and node.get("property") in ("display_context", "minecraft:display_context"):
        cases = node.get("cases")
        if not isinstance(cases, list):
            raise ValueError(f"invalid display cases for {key}")
        for case in cases:
            if not isinstance(case, dict):
                raise ValueError(f"invalid display case for {key}")
            when = case.get("when")
            if when == "gui" or isinstance(when, list) and "gui" in when:
                selected = inventory_model(case.get("model"), key, depth + 1)
                if selected is not None:
                    return selected
                break
        if "fallback" in node:
            return inventory_model(node["fallback"], key, depth + 1)
    elif kind == "composite":
        layers = node.get("models")
        if not isinstance(layers, list):
            raise ValueError(f"invalid composite layers for {key}")
        for layer in layers:
            selected = inventory_model(layer, key, depth + 1)
            if selected is not None:
                return selected
    return None


def icon_source(source, key, kind):
    domain, path = key.split(":")
    default = f"{domain}:{kind.lower()}/{path}"
    if kind == "ENTITY":
        return resource_path(default, "textures", "png")
    definition = optional_json(source, resource_path(key, "items", "json"))
    reference = default
    if definition is not None:
        reference = inventory_model(definition.get("model"), key)
        if reference is None:
            raise ValueError(f"expected a static Java item model for {key}")
    model_path = resource_path(reference, "models", "json")
    model = optional_json(source, model_path)
    if model is None:
        if model_path == "assets/minecraft/models/block/glass.json":
            return resource_path(reference, "textures", "png")
        if definition is not None:
            raise FileNotFoundError(model_path)
        return resource_path(default, "textures", "png")

    # A Bedrock inventory icon uses one representative texture, not Java geometry.
    # Merge before resolving aliases so inherited slots see child overrides.
    textures = {}
    ancestors = set()
    while True:
        if model_path in ancestors or len(ancestors) >= 32:
            raise ValueError(f"cyclic or deep model inheritance for {key}")
        ancestors.add(model_path)
        slots = model.get("textures", {})
        if not isinstance(slots, dict):
            raise ValueError(f"invalid model textures for {key}")
        for slot, value in slots.items():
            textures.setdefault(slot, value)
        if "parent" not in model:
            break
        model_path = resource_path(model["parent"], "models", "json")
        model = optional_json(source, model_path)
        if model is None:
            if model_path.startswith("assets/minecraft/"):
                break
            raise FileNotFoundError(model_path)
    if not textures:
        raise ValueError(f"missing model textures for {key}")
    priorities = ("layer0", "all", "north", "side", "wall", "texture", "particle")
    slot = next((name for name in priorities if name in textures), next(iter(textures)))
    visited = set()
    while True:
        if slot in visited or slot not in textures or not isinstance(textures[slot], str):
            raise ValueError(f"invalid texture alias for {key}")
        visited.add(slot)
        value = textures[slot]
        if not value.startswith("#"):
            return resource_path(value, "textures", "png")
        slot = value[1:]


def add_entity(files, key, name, texture, model):
    geometry = json.loads(model)
    entries = geometry.get("minecraft:geometry")
    if not isinstance(entries, list) or len(entries) != 1 or not entries[0].get("bones"):
        raise ValueError(f"expected one Bedrock geometry with bones for {key}")
    identifier = "geometry." + name
    entries[0]["description"]["identifier"] = identifier
    files[f"models/entity/{name}.geo.json"] = json_bytes(geometry)
    files[f"entity/{name}.entity.json"] = json_bytes({
        "format_version": "1.10.0",
        "minecraft:client_entity": {"description": {
            "identifier": key, "materials": {"default": "entity_alphatest"},
            "textures": {"default": texture}, "geometry": {"default": identifier},
            "render_controllers": ["controller.render.default"],
        }},
    })


def add_state(blocks, carrier, state, name):
    # A shared vanilla carrier must never be replaced for every state.
    if not isinstance(state, str) or not re.fullmatch(r"[a-z0-9_]+=[a-z0-9_-]+(?:,[a-z0-9_]+=[a-z0-9_-]+)*", state):
        raise ValueError(f"invalid state for {name}")
    properties = [pair.split("=")[0] for pair in state.split(",")]
    if len(properties) != len(set(properties)):
        raise ValueError(f"repeated property in {state}")
    block = blocks.setdefault(carrier, {
        "name": "mastergal_" + carrier.split(":")[1], "only_override_states": True,
        "included_in_creative_inventory": False, "state_overrides": {},
    })
    overrides = block["state_overrides"]
    state = ",".join(sorted(state.split(",")))
    if state in overrides:
        raise ValueError(f"duplicate state for {carrier}: {state}")
    overrides[state] = {"material_instances": {"*": {"texture": name, "render_method": "opaque"}}}


def display_geometry():
    # An explicit static item display uses the entire sprite on both faces.
    face = {"uv": [0, 0], "uv_size": [16, 16]}
    return json_bytes({"format_version": "1.12.0", "minecraft:geometry": [{
        "description": {"identifier": "geometry.display", "texture_width": 16, "texture_height": 16},
        "bones": [{"name": "root", "cubes": [{
            "origin": [-8, 0, -0.25], "size": [16, 16, 0.5], "uv": {"north": face, "south": face},
        }]}],
    }]})


def build_registry(registry, assets, block_states, files, item_displays=None):
    records = read_registry(registry)
    displays = json.loads(item_displays.read_bytes()) if item_displays else {}
    if not isinstance(displays, dict):
        raise ValueError("expected entity to item mapping")
    for entity, item in displays.items():
        if (records.get(entity) != ("ENTITY", "minecraft:item_display")
                or not isinstance(item, str) or item not in records or records[item][0] != "ITEM"):
            raise ValueError(f"invalid item display binding for {entity}")
    states = json.loads(block_states.read_bytes()) if block_states else {}
    if not isinstance(states, dict) or any(key not in records or records[key][0] != "BLOCK" for key in states):
        raise ValueError("state overrides must reference registered blocks")
    items, blocks, icons, terrain = {}, {}, {}, {}
    total = 0
    with (nullcontext(assets.resolve()) if assets.is_dir() else ZipFile(assets)) as source:
        for key, (kind, carrier) in sorted(records.items()):
            domain, path = key.split(":")
            name = f"mastergal.{domain}.{path}"
            root = f"assets/{domain}"
            folder = {"BLOCK": "blocks", "ITEM": "items", "ENTITY": "entity"}[kind]
            texture = f"textures/{folder}/mastergal/{domain}/{path}"
            if key in displays:
                continue
            asset = icon_source(source, key, kind)
            try:
                data = read_asset(source, asset)
            except (FileNotFoundError, KeyError):
                if asset != "assets/minecraft/textures/block/glass.png":
                    raise FileNotFoundError(asset) from None
                texture = "textures/blocks/glass"
                data = None
            if data is not None:
                total += len(data)
                files[texture + ".png"] = data
            if kind == "ENTITY":
                model = read_asset(source, f"{root}/bedrock/models/entity/{path}.geo.json")
                total += len(model)
            if total > 128 * 1024 * 1024:
                raise ValueError("registry assets exceed 128 MiB")
            if kind == "ENTITY":
                add_entity(files, key, name, texture, model)
                continue
            icons[name] = {"textures": texture}
            items.setdefault(carrier, []).append({
                "type": "definition", "model": key, "bedrock_identifier": key,
                "display_name": path.replace("_", " ").title(), "bedrock_options": {"icon": name},
            })
            if kind == "BLOCK":
                terrain[name] = {"textures": texture}
                if key in states:
                    add_state(blocks, carrier, states[key], name)
    for key, item in sorted(displays.items()):
        texture = icons["mastergal." + item.replace(":", ".")]["textures"]
        add_entity(files, key, "mastergal." + key.replace(":", "."), texture, display_geometry())
    for atlas, data, texture in (("item", icons, "atlas.items"), ("terrain", terrain, "atlas.terrain")):
        if data:
            files[f"textures/{atlas}_texture.json"] = json_bytes({
                "resource_pack_name": "BedrockMaster", "texture_name": texture, "texture_data": data,
            })
    return {"bedrockmaster-items.json": {"format_version": 2, "items": items},
            "bedrockmaster-blocks.json": {"format_version": 1, "blocks": blocks}}
