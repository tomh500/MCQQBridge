"""Build the Bedrock resource pack using Python's standard library."""

import argparse
import json
from pathlib import Path
from struct import pack
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo
from zlib import compress, crc32

from registry_pack import build_registry, json_bytes


PROBE_ICON = (
    "................",
    "...##########...",
    "..#..........#..",
    ".#...oooo.....#.",
    ".#..o....o....#.",
    ".#.o......o...#.",
    ".#.o......o...#.",
    ".#.o......o...#.",
    ".#.o......o...#.",
    ".#..o....oo...#.",
    ".#...oooo.oo..#.",
    ".#.........oo.#.",
    ".#..........o.#.",
    "..#..........#..",
    "...##########...",
    "................",
)
PALETTE = {
    ".": bytes((0, 0, 0, 0)),
    "#": bytes((44, 75, 108, 255)),
    "o": bytes((95, 213, 183, 255)),
}


def png_chunk(name, payload):
    return pack(">I", len(payload)) + name + payload + pack(">I", crc32(name + payload))


def create_icon():
    width = len(PROBE_ICON[0])
    height = len(PROBE_ICON)
    pixels = b"".join(b"\0" + b"".join(PALETTE[pixel] for pixel in row) for row in PROBE_ICON)
    header = pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
    return (
        b"\x89PNG\r\n\x1a\n"
        + png_chunk(b"IHDR", header)
        + png_chunk(b"IDAT", compress(pixels))
        + png_chunk(b"IEND", b"")
    )


def main():
    source = Path(__file__).resolve().parent
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--registry", type=Path, help="Shared registry.tsv")
    parser.add_argument("--assets", type=Path, help="Java pack directory or ZIP")
    parser.add_argument("--block-states", type=Path, help="Explicit ID to reserved Java state JSON")
    parser.add_argument("--item-displays", type=Path, help="Static item_display entity ID to registered item ID JSON")
    parser.add_argument("--output", type=Path, default=source.parent / "build")
    parser.add_argument("--version", nargs=3, type=int, help="Pack version: major minor patch")
    args = parser.parse_args()
    if bool(args.registry) != bool(args.assets) or ((args.block_states or args.item_displays) and not args.registry):
        parser.error("--registry and --assets are required together for custom content")
    manifest = json.loads((source / "manifest.json").read_bytes())
    if args.version:
        if not all(0 <= value <= 65535 for value in args.version):
            parser.error("version fields must be in 0..65535")
        manifest["header"]["version"] = manifest["modules"][0]["version"] = args.version
    files = {"manifest.json": json_bytes(manifest), "textures/ui/mastergal/probe.png": create_icon()}
    for item in (source / "ui").glob("*.json"):
        files["ui/" + item.name] = item.read_bytes()
    if args.registry:
        mappings = build_registry(args.registry, args.assets, args.block_states, files, args.item_displays)
    output = args.output / "BedrockMaster.mcpack"
    output.parent.mkdir(parents=True, exist_ok=True)
    with ZipFile(output, "w") as archive:
        for name, data in sorted(files.items()):
            archive.writestr(ZipInfo(name), data, compress_type=ZIP_DEFLATED)
    print(output)
    if args.registry:
        destination = args.output / "custom_mappings"
        destination.mkdir(exist_ok=True)
        for name, data in mappings.items():
            path = destination / name
            path.write_bytes(json_bytes(data))
            print(path)


if __name__ == "__main__":
    main()
