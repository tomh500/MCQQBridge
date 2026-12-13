"""Build one Java pack for the local crossplay server. Refuse conflicting assets."""
import argparse
import hashlib
from pathlib import Path
from zipfile import ZipFile
from build_packs import java_metadata, write_pack

def bundle(packs, destination):
    entries = {"pack.mcmeta": java_metadata("圣旮旯 · 月面、饮水与对立酱")}
    for pack in packs:
        with ZipFile(pack) as archive:
            for name in archive.namelist():
                if name.startswith("assets/") and not name.endswith("/"):
                    data = archive.read(name)
                    if entries.setdefault(name, data) != data:
                        raise ValueError(f"Conflicting asset {name} in {pack}")
    write_pack(destination, entries)
    print(hashlib.sha1(destination.read_bytes()).hexdigest())

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("destination", type=Path)
    parser.add_argument("packs", type=Path, nargs="+")
    args = parser.parse_args()
    bundle(args.packs, args.destination)
