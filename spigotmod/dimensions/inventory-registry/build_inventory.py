#!/usr/bin/env python3
"""Extract Galacticraft 1.7 registry keys from the local CFR reference tree.

The input is intentionally external/private. This script emits only symbolic
registry identifiers and source locations; it never copies Java source, assets,
or binary content into the inventory directory.
"""
from __future__ import annotations

import argparse
import csv
import re
from collections import Counter
from pathlib import Path


HERE = Path(__file__).resolve().parent
SPIGOTMOD = HERE.parent.parent
REFERENCE = SPIGOTMOD / "build" / "bytecode-reference-1.7.10" / "micdoodle8" / "mods" / "galacticraft"
PLUGIN = SPIGOTMOD / "dimensions"

# These links identify an existing server-side part analog, not feature parity.
# Keep aliases with capacity/style metadata marked partial because the current
# part identity does not preserve every historic variant's behavior.
ITEM_PART_CROSSWALK = {
    "rocketNoseCone": ("nose", "RELATED_PART_ONLY"),
    "rocketFins": ("fin", "RELATED_PART_ONLY"),
    "rocketEngineTier1": ("engine", "RELATED_PART_ONLY"),
    "rocketTier1": ("rocket", "RELATED_PART_ONLY"),
    "rocketTier1_18cargo": ("rocket", "RELATED_PART_ONLY"),
    "rocketTier1_36cargo": ("rocket", "RELATED_PART_ONLY"),
    "rocketTier1_54cargo": ("rocket", "RELATED_PART_ONLY"),
    "rocketTier1_prefueled": ("rocket", "RELATED_PART_ONLY"),
    "fuelCanisterFull": ("fuel", "RELATED_PART_ONLY"),
    "oxygenTankLightFull": ("light_tank", "RELATED_PART_ONLY"),
    "oxygenTankMediumFull": ("medium_tank", "RELATED_PART_ONLY"),
    "oxygenTankHeavyFull": ("heavy_tank", "RELATED_PART_ONLY"),
    "oxygenMask": ("mask", "RELATED_PART_ONLY"),
    "oxygenGear": ("gear", "RELATED_PART_ONLY"),
}
ITEM_SYMBOL_CROSSWALK = {
    "spaceship": ("rocket_t2", "RELATED_PART_ONLY"),
    "tier3Rocket": ("rocket_t3", "RELATED_PART_ONLY"),
}


def text(path: Path) -> str:
    return path.read_text(encoding="utf-8-sig")


def component(path: Path) -> str:
    rel = path.relative_to(REFERENCE).as_posix()
    if rel.startswith("core/"):
        return "Core"
    if rel.startswith("planets/mars/"):
        return "Mars"
    if rel.startswith("planets/asteroids/"):
        return "Asteroids"
    return "Other"


def block_statuses() -> dict[tuple[str, str], str]:
    source = text(PLUGIN / "src/main/java/top/luotiany1/dimensions/LunarBlockCatalog.java")
    result: dict[tuple[str, str], str] = {}
    # Each source entry starts on one line in the catalog. Helpers encode current
    # implementation state; extracting only module + source symbol is deliberate.
    for line in source.splitlines():
        m = re.search(r"\b(planned|adapted|decorative|mapped|scoped)\(\s*(CORE|MARS|ASTEROIDS)\s*,\s*\"([^\"]+)\"", line)
        if m:
            helper, module, symbol = m.groups()
            result[(module.title(), symbol.split(".")[-1])] = {
                "adapted": "ADAPTED_PARTIAL",
                "decorative": "CARRIER_ONLY",
                "mapped": "CARRIER_ONLY",
                "planned": "PLANNED",
                "scoped": "PLANNED_OR_OPTIONAL",
            }[helper]
    return result


def named_aliases() -> list[dict[str, str]]:
    rows: list[dict[str, str]] = []
    patterns = [
        re.compile(r'registerGalacticraft(Item|Block)\s*\(\s*"([^"]+)"\s*,\s*([\w.]+)(?:\s*,\s*([^\)]+))?\)'),
    ]
    for path in REFERENCE.rglob("*.java"):
        src = text(path)
        for pattern in patterns:
            for match in pattern.finditer(src):
                kind, key, symbol, meta = match.groups()
                if kind not in ("Item", "Block"):
                    continue
                value = (meta or "0").strip()
                rows.append({
                    "kind": kind.upper(), "component": component(path), "registry_key": key,
                    "source_symbol": symbol.split(".")[-1],
                    "metadata": value if value.isdecimal() else "dynamic",
                    "registration": "named_alias",
                    "source_file": path.relative_to(REFERENCE).as_posix(),
                })
    return rows


def direct_registrations() -> list[dict[str, str]]:
    rows: list[dict[str, str]] = []
    pattern = re.compile(r"GameRegistry\.register(Item|Block)\s*\(\s*\((?:Item|Block)\)([\w.]+)")
    for path in REFERENCE.rglob("*.java"):
        src = text(path)
        for match in pattern.finditer(src):
            kind, symbol = match.groups()
            if kind == "Item" and symbol == "item" and path.name in ("GCItems.java", "MarsItems.java", "AsteroidsItems.java"):
                continue  # Common helper bodies are already counted at their concrete call sites.
            rows.append({
                "kind": kind.upper(), "component": component(path), "registry_key": "",
                "source_symbol": symbol.split(".")[-1], "metadata": "",
                "registration": "GameRegistry_object", "source_file": path.relative_to(REFERENCE).as_posix(),
            })
    return rows


def owner_objects() -> list[dict[str, str]]:
    """List component item singleton symbols passed through registerItem helpers."""
    rows: list[dict[str, str]] = []
    pattern = re.compile(r"\b(?:GCItems|MarsItems|AsteroidsItems)\.registerItem\s*\(\s*(\w+)\s*\)")
    for path in REFERENCE.rglob("*Items.java"):
        src = text(path)
        for match in pattern.finditer(src):
            rows.append({
                "kind": "ITEM", "component": component(path), "registry_key": "",
                "source_symbol": match.group(1), "metadata": "",
                "registration": "component_item_singleton", "source_file": path.relative_to(REFERENCE).as_posix(),
            })
    return rows


def main() -> None:
    global REFERENCE
    parser = argparse.ArgumentParser()
    parser.add_argument("--reference", type=Path, default=REFERENCE,
                        help="CFR micdoodle8/mods/galacticraft directory")
    args = parser.parse_args()
    REFERENCE = args.reference.resolve()
    if not REFERENCE.is_dir():
        raise SystemExit(f"CFR reference directory not found: {REFERENCE}")

    rows = named_aliases() + direct_registrations() + owner_objects()
    block_map = block_statuses()
    for row in rows:
        if row["kind"] == "BLOCK":
            row["current_status"] = block_map.get((row["component"], row["source_symbol"]), "NOT_IN_BLOCK_CATALOG")
            if row["source_symbol"] == "landingPadFull":
                row["current_mapping"] = "vehicle_platform"
            elif row["source_symbol"] == "landingPad" and row["registry_key"] != "buggyFuelingPad":
                row["current_mapping"] = "flight_platform_parts"
        else:
            analog = ITEM_PART_CROSSWALK.get(row["registry_key"]) or ITEM_SYMBOL_CROSSWALK.get(row["source_symbol"])
            row["current_mapping"] = analog[0] if analog else ""
            row["current_status"] = analog[1] if analog else "NO_SOURCE_KEY_CROSSWALK"

    fields = ["kind", "component", "registry_key", "source_symbol", "metadata", "registration", "current_mapping", "current_status", "source_file"]
    out = HERE / "registry-entries.csv"
    with out.open("w", encoding="utf-8-sig", newline="") as handle:
        writer = csv.DictWriter(handle, fieldnames=fields, lineterminator="\n")
        writer.writeheader()
        writer.writerows(sorted(rows, key=lambda r: (r["kind"], r["component"], r["registry_key"], r["source_symbol"], r["registration"])))

    java_files = list(REFERENCE.rglob("*.java"))
    counts = Counter((row["kind"], row["component"], row["registration"]) for row in rows)
    alias_rows = [r for r in rows if r["registration"] == "named_alias"]
    distinct_alias = len({(r["kind"], r["component"], r["registry_key"]) for r in alias_rows})
    duplicates = len(alias_rows) - distinct_alias
    print(f"CFR Galacticraft Java files scanned: {len(java_files)}")
    print(f"Named registry aliases: {len(alias_rows)} rows; {distinct_alias} distinct kind/component/key triples; {duplicates} repeated keys")
    for kind, module in (("ITEM", "Core"), ("ITEM", "Mars"), ("ITEM", "Asteroids"), ("BLOCK", "Core"), ("BLOCK", "Mars"), ("BLOCK", "Asteroids")):
        group = [r for r in alias_rows if r["kind"] == kind and r["component"] == module]
        print(f"  {module} {kind.lower()} aliases: {len(group)} rows, {len({r['registry_key'] for r in group})} distinct keys")
    print(f"Direct GameRegistry object registrations: {sum(counts[(k, m, 'GameRegistry_object')] for k in ('ITEM','BLOCK') for m in ('Core','Mars','Asteroids'))}")
    print(f"Component item singleton registration call sites: {counts[('ITEM','Core','component_item_singleton')]} Core, {counts[('ITEM','Mars','component_item_singleton')]} Mars, {counts[('ITEM','Asteroids','component_item_singleton')]} Asteroids")
    item_rows = [r for r in rows if r["kind"] == "ITEM"]
    print(f"Item rows linked to existing part analogs (not feature parity): {sum(r.get('current_status') == 'RELATED_PART_ONLY' for r in item_rows)}")
    print(f"Wrote {out}")


if __name__ == "__main__":
    main()
