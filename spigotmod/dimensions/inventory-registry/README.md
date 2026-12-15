# Galacticraft 1.7 symbolic item/block registry inventory

This directory records a source-symbol inventory for compatibility planning. It is generated from the local CFR output at `spigotmod/build/bytecode-reference-1.7.10/micdoodle8/mods/galacticraft` and cross-referenced against the current `dimensions/src/main/java/top/luotiany1/dimensions/LunarBlockCatalog.java`.

The CSV records registry identifiers, numeric metadata, relative source locations and current project status. Private inputs and source expressions stay outside the inventory.

## Machine counts

| Component | Item singleton registration call sites | Named item aliases | Block object registrations | Named block aliases |
| --- | ---: | ---: | ---: | ---: |
| Core | 45 | 109 rows / 108 distinct keys | 50 | 55 |
| Mars | 15 | 0 parsed aliases | 10 | 0 parsed aliases |
| Asteroids | 20 | 3 | 13 | 0 parsed aliases |
| **Total** | **80** | **112 rows / 111 distinct keys** | **73** | **55** |

“Item singleton registration” counts calls to the component registration helpers, which register one item object using its runtime unlocalized name. Mars and most Asteroids items use that form, so their registry keys are not statically repeated in the helper call. The CSV retains each such source symbol. “Named aliases” are the explicit Galacticraft keys registered by `GCCoreUtil`; several keys can point at one item/block object and metadata value. Core has one repeated item key (`parachutePink`), which should be resolved against the source before treating the public key list as a unique set.

The 73 block object registrations split into Core 50, Mars 10, and Asteroids 13. The current block catalog recognizes all of these source symbols: 51 are `PLANNED`, 12 are `CARRIER_ONLY`, 5 are `ADAPTED_PARTIAL`, and 5 are `PLANNED_OR_OPTIONAL` (three liquid providers plus two optional external torch registrations). These are source-object rows, not the 55 additional named Core block aliases. The catalog's `ADAPTED_PARTIAL` and `CARRIER_ONLY` states describe limited server-side behavior or carrier geometry; neither means visual or gameplay parity.

## Variant counts and limits

- Core named item aliases: 109 rows; 70 have a nonzero numeric metadata value and one uses a dynamic value.
- Asteroids named item aliases: three full-canister aliases, each using metadata `1`; the corresponding 20 base item objects are listed separately.
- Core named block aliases: 55 rows; 27 use nonzero metadata. They cover shared block instances such as machine, ore, cargo-loader, cable, and launch-platform variants.
- Mars and Asteroids blocks are registered through `GameRegistry` and use metadata variants inside block classes; those per-class states are not separate registry objects. The CSV lists those 23 source block objects, and the CFR source can be scanned for the metadata enums/sub-block enumerators when implementing a particular family.
- Item metadata variants encoded inside a shared item class (for example basic material stacks, flags, parachutes, and rocket cargo forms) are not equivalent to separate `GameRegistry` objects. The CSV captures explicit named item aliases and their metadata arguments; its object rows identify the remaining shared classes.
- The three standard crewed rocket tiers expose metadata values 0–4, including storage and prefueled variants. The Mars spacecraft item also enumerates cargo metadata 11–14. The 0.2.11 runtime provides separate base recipes and deployment for four vehicle types. Per-variant inventory and prefueling behavior remain pending.

Therefore the counts above distinguish registered objects from public aliases. They should not be added together as if each row represented a different gameplay item.

## Current mapping and implementation status

0.2.12 provisions stable server identities for all 80 item objects, all 112 named item alias rows and all 73 block objects. Item identities and names are shared by the runtime and pack builder in `src/main/resources/compatibility-items.csv`. Block rows provide the runtime mapping and label consumed by the pack builder. The behavior status below tracks active mechanics separately from baseline placement, harvesting and claims. The 55 block aliases remain reference rows pointing to their base block identities.

- Block aliases and physical block objects are matched by module and source symbol against `LunarBlockCatalog`. Every block object has a current mapping status in `registry-entries.csv`.
- Confirmed item links use `RELATED_PART_ONLY` and record the current part ID in `current_mapping`. Unmapped rows use `NO_SOURCE_KEY_CROSSWALK`. Tier-1 cargo and prefueled aliases point to the baseline tier-1 item. The Mars spacecraft object also exposes cargo variants through its metadata. Its row points to `rocket_t2`; the separate Spigot `cargo_rocket` supports platform interactions. Cargo capacities, prefueling, durability and the full flight path remain open. Mask, chest gear and tank use the server's head, chest and off-hand slots.
- The tagged `flight_platform_parts` and derived `vehicle_platform` map to the launch platform. The separate buggy fueling pad and the historic multiblock tile behavior remain open.
- The current block catalog is also moving independently. Rebuild this CSV after source changes so the block mapping status reflects the current catalog, while retaining the source-registration totals as the inventory baseline.
- No source textures, item names/translations, recipes, structures, maps, sounds, or client UI are included or cleared by this registry list. A later implementation should use original server-owned identities and visuals, and separately review the license/source for any code or content it plans to reuse.

## Rebuild

Run from this directory's parent (`dimensions`):

```powershell
python inventory-registry/build_inventory.py
```

The script requires the existing private CFR tree and rewrites `inventory-registry/registry-entries.csv`. A different local CFR directory can be supplied with `--reference <path-to-micdoodle8/mods/galacticraft>`.

Coverage note: the full CFR output contains 902 Java source files. Of these, 899 are under `micdoodle8` and 3 are under the separate `tconstruct` namespace; the scanner deliberately inventories the 891 Java files under `micdoodle8/mods/galacticraft` only. The source summary/JAR remain outside this folder.
