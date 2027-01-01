"""Verify the compatibility identities against the local JAR and candidate packs."""
import argparse
import csv
import hashlib
import json
import re
from collections import Counter
from pathlib import Path
from zipfile import ZipFile

from build_packs import CELESTIAL, MENU_FOLDER, NAMESPACE, ROOT, compatibility_blocks, compatibility_items, variants


def source_id(symbol):
    separated = re.sub(r"([A-Z]+)([A-Z][a-z])", r"\1_\2", symbol)
    separated = re.sub(r"([a-z0-9])([A-Z])", r"\1_\2", separated)
    return re.sub(r"[^a-zA-Z0-9]+", "_", separated).strip("_").lower()


def verify_model(java, node):
    if node["type"] == "minecraft:select":
        verify_model(java, node["fallback"])
        for case in node["cases"]:
            verify_model(java, case["model"])
    elif node["type"] == "minecraft:composite":
        assert node["models"]
        for part in node["models"]:
            verify_model(java, part)
    else:
        assert node["type"] in {"minecraft:model", "minecraft:special"}
        key = "base" if node["type"] == "minecraft:special" else "model"
        namespace, model = node[key].split(":", 1)
        if namespace == NAMESPACE:
            json.loads(java.read(f"assets/{NAMESPACE}/models/{model}.json"))


def verify(jar_path, pack_dir):
    items = compatibility_items()
    blocks = compatibility_blocks()
    bases = [row for row in items if row["record_type"] == "BASE"]
    aliases = [row for row in items if row["record_type"] == "ALIAS"]
    item_ids = {row["id"] for row in items}
    base_ids = {row["id"] for row in bases}
    assert len(bases) == len(base_ids) == 83
    assert len(aliases) == 152 and len(item_ids) == len(items) == 235
    assert len(blocks) == 73 + len(variants("block")) and not item_ids.intersection(blocks)
    carriers = {row["id"]: row["carrier"] for row in bases}
    assert all(row["carrier"] == carriers[row["object_id"]] for row in items)
    assert Counter(carriers.values()) == Counter(PAPER=67, DIAMOND_PICKAXE=4, DIAMOND_AXE=3,
                                                 DIAMOND_SWORD=3, DIAMOND_HOE=3, DIAMOND_SHOVEL=3)
    assert {"asteroids_astro_miner", "core_basic_item", "asteroids_canister_lox"} <= base_ids
    assert all(re.fullmatch("[a-z0-9_]+", item_id) for item_id in item_ids | blocks.keys())
    assert all(row["id"] == row["component"].lower() + "_" + source_id(row["source_symbol"].split(":", 1)[1])
               for row in bases)
    alias_counts = Counter(row["legacy_alias"] for row in aliases)
    for row in aliases:
        key = row["legacy_alias"]
        expected = "legacy_" + source_id(key)
        if alias_counts[key] > 1:
            expected += "_meta_" + source_id(row["metadata"])
        assert row["id"] == expected, key
    with (ROOT.parent / "inventory-registry/registry-entries.csv").open(encoding="utf-8-sig", newline="") as handle:
        source = list(csv.DictReader(handle))
    assert Counter(row["source_symbol"] for row in bases) == Counter(
        ["Core:bucketOil", "Core:bucketFuel", "Mars:bucketSludge"]) + Counter(
        f"{row['component']}:{row['source_symbol']}" for row in source if row["registration"] == "component_item_singleton")
    # GCItems uses tier * 90 for named aliases, ItemOxygenTank uses tier * 900 for empty stacks.
    empty = {"oxygenTankLightEmpty": "90", "oxygenTankMediumEmpty": "180", "oxygenTankHeavyEmpty": "270"}
    assert {row["registry_key"]: row["metadata"] for row in source if row["registry_key"] in empty} == empty
    assert Counter((row["legacy_alias"], row["metadata"]) for row in aliases) >= Counter(
        (row["registry_key"], row["metadata"] + ("0" if row["registry_key"] in empty else "")) for row in source
        if row["kind"] == "ITEM" and row["registration"] == "named_alias")

    with ZipFile(jar_path) as jar:
        descriptor = jar.read("plugin.yml").decode("utf-8")
        version = re.search(r"^version: '([^']+)'$", descriptor, re.MULTILINE)
        assert version and jar_path.name == f"ShengGalaDimensions-{version[1]}.jar"
        assert jar.testzip() is None
        table = jar.read("compatibility-items.csv")
        assert all(line.count(b",") == 8 for line in table.splitlines())
        assert table == (ROOT.parent / "src/main/resources/compatibility-items.csv").read_bytes()
        assert not any(member.endswith(".png") or "bytecode-reference" in member for member in jar.namelist())

    java_path = pack_dir / "shenggala-lunar-java.zip"
    checksum = (pack_dir / "resource-pack.sha1").read_text(encoding="ascii").strip()
    assert hashlib.sha1(java_path.read_bytes(), usedforsecurity=False).hexdigest() == checksum
    manifest = json.loads((ROOT / "legacy-textures.json").read_bytes())
    registered = json.loads((pack_dir / "shenggala-lunar.json").read_bytes())["items"]
    bedrock_counts = Counter(mapping["model"] for group in registered.values() for mapping in group)
    with ZipFile(java_path) as java, ZipFile(pack_dir / "shenggala-lunar.mcpack") as bedrock:
        for archive in (java, bedrock):
            assert archive.testzip() is None
            notice = archive.read("licenses/galacticraft-legacy-mit.txt")
            assert hashlib.sha256(notice).hexdigest() == manifest["license_sha256"]
        local = {row["id"] for kind in ("item", "block") for row in variants(kind)}
        assert local <= item_ids | blocks.keys() | manifest["assets"].keys()
        local_pack = f"assets/{NAMESPACE}/textures/item/core_oil_extractor.png" in java.namelist()
        assert len(CELESTIAL) == 16
        stars = hashlib.sha256()
        for key in sorted(CELESTIAL) + ["panel", "banner", "card", "hover"]:
            path = f"{MENU_FOLDER}/starmap/{key}.png"
            image = java.read(f"assets/minecraft/{path}")
            assert image == bedrock.read(path), key
            if key in CELESTIAL:
                stars.update(image)
        # Original 3.0.12.504 celestial images in filename order, excluding overlays.
        if local_pack:
            assert stars.hexdigest() == "0e45792ac7b7e5fcf33a8b940e5927407ebce08a5b2ec96119640358863f5464"
        for item_id in item_ids | blocks.keys():
            definition = json.loads(java.read(f"assets/{NAMESPACE}/items/{item_id}.json"))
            verify_model(java, definition["model"])
            assert bedrock_counts[f"{NAMESPACE}:{item_id}"] == int(item_id != "earth_copper_ore"), item_id
            if local_pack and item_id in local:
                category = "item" if item_id in item_ids else "block"
                assert java.read(f"assets/{NAMESPACE}/textures/{category}/{item_id}.png") == bedrock.read(
                    f"textures/items/{NAMESPACE}/{item_id}.png"), item_id
            elif item_id in manifest["assets"]:
                category = "item" if item_id in item_ids else "block"
                texture = java.read(f"assets/{NAMESPACE}/textures/{category}/{item_id}.png")
                assert hashlib.sha256(texture).hexdigest() == manifest["assets"][item_id]["sha256"], item_id
        selected = set(manifest["assets"])
        if local_pack:
            selected.update(local)
        for mesh in manifest["inventory_models"].values():
            for key in mesh["ids"]:
                path = f"assets/{NAMESPACE}/textures/item/{key}.png"
                image = java.read(path)
                assert image == bedrock.read(f"textures/items/{NAMESPACE}/{key}.png")
                assert image[16:24] == bytes.fromhex("0000004000000040"), key
                selected.add(key)
        assert len({java.read(f"assets/{NAMESPACE}/textures/item/{key}.png")
                    for key in ("rocket", "rocket_t2", "rocket_t3", "cargo_rocket")}) == 4
        for key in manifest["fluid_strips"]:
            assert java.read(f"assets/{NAMESPACE}/textures/block/{key}.png") == bedrock.read(
                f"textures/items/{NAMESPACE}/{key}.png")
            selected.add(key)
        for key in ("core_oil_extractor", "legacy_oil_extractor"):
            path = f"assets/{NAMESPACE}/textures/item/{key}.png"
            if path in java.namelist():
                image = java.read(path)
                assert hashlib.sha256(image).hexdigest() == manifest["local_extractor"]["sha256"]
                assert image == bedrock.read(f"textures/items/{NAMESPACE}/{key}.png")
                selected.add(key)
    print(f"PASS {len(bases)} item objects, {len(aliases)} item alias rows, {len(blocks)} block objects")
    print(f"Selected Legacy art: {len(item_ids & selected)} item IDs and "
          f"{len(blocks.keys() & selected)} block IDs; {len(bedrock_counts)} pack mappings")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("jar", type=Path)
    parser.add_argument("pack_dir", type=Path)
    args = parser.parse_args()
    verify(args.jar, args.pack_dir)
