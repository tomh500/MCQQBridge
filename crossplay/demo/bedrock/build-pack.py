"""Build the Expedition Guide Bedrock resource pack with standard Python."""
from pathlib import Path
from struct import pack
from zipfile import ZIP_STORED, ZipFile, ZipInfo
from zlib import compress, crc32


PALETTE = {
    ".": bytes((0, 0, 0, 0)),
    "#": bytes((28, 37, 55, 255)),
    "b": bytes((64, 83, 106, 255)),
    "w": bytes((221, 234, 223, 255)),
    "r": bytes((247, 108, 110, 255)),
    "g": bytes((68, 147, 133, 255)),
    "l": bytes((130, 226, 176, 255)),
}
ICONS = {
    "check_in": (
        "................",
        "......####......",
        "....##bbbb##....",
        "...#bwwwwwwb#...",
        "..#bwwwrwwwbb#..",
        "..#bwwrrwwwwb#..",
        ".#bwwwrrgwwwbb#.",
        ".#bwwrrggwwwwb#.",
        ".#bwwggggwwwwb#.",
        ".#bwwwggwwwwbb#.",
        "..#bwwgwwwwwb#..",
        "..#bbwwwwwwbb#..",
        "...#bbbbbbbb#...",
        "....##bbbb##....",
        "......####......",
        "................",
    ),
    "connection": (
        "................",
        "................",
        ".........####...",
        ".........#ll#...",
        ".........#lg#...",
        ".....#####lg#...",
        ".....#ll##lg#...",
        ".....#lg##lg#...",
        ".#####lg##lg#...",
        ".#ll##lg##lg#...",
        ".#lg##lg##lg#...",
        ".#lg##lg##lg#...",
        ".############...",
        "................",
        "................",
        "................",
    ),
}


def chunk(name, data):
    return pack(">I", len(data)) + name + data + pack(">I", crc32(name + data))


def png(rows):
    width = len(rows[0])
    if any(len(row) != width for row in rows):
        raise ValueError("Icon rows must all have the same width")
    pixels = b"".join(b"\0" + b"".join(PALETTE[symbol] for symbol in row) for row in rows)
    header = pack(">IIBBBBB", width, len(rows), 8, 6, 0, 0, 0)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", header) + chunk(b"IDAT", compress(pixels)) + chunk(b"IEND", b"")


def main():
    source = Path(__file__).resolve().parent
    output = source.parent / "build" / "GALExpeditionGuide-Bedrock-1.0.0.mcpack"
    output.parent.mkdir(parents=True, exist_ok=True)
    with ZipFile(output, "w") as archive:
        archive.writestr(ZipInfo("manifest.json"), (source / "manifest.json").read_bytes(), compress_type=ZIP_STORED)
        for icon, rows in ICONS.items():
            name = f"textures/ui/gal_expedition/{icon}.png"
            archive.writestr(ZipInfo(name), png(rows), compress_type=ZIP_STORED)
    print(output)


if __name__ == "__main__":
    main()
