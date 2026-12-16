"""Assemble independent, client-only QQ image JARs for each loader."""

import argparse
import hashlib
import io
import json
from pathlib import Path
import zipfile


ROOT = Path(__file__).resolve().parents[1]
VERSION = "1.2.1"
MODERN_TARGETS = ("26.2", "26.3", "26.4")
NESTED_FORGE_PATH = "META-INF/jarjar/mcqq-images-forge-26x.jar"


def jar_entries(path):
    with zipfile.ZipFile(path) as jar:
        return {entry.filename: jar.read(entry) for entry in jar.infolist() if not entry.is_dir()}


def checked_modern_pair(paths, loader):
    packages = [jar_entries(path) for path in paths]
    if any(package != packages[0] for package in packages[1:]):
        raise ValueError(f"{loader} targets {MODERN_TARGETS} differ. Add version dispatch before merging.")
    return packages[0]


def check_class_versions(entries, expected):
    versions = {int.from_bytes(data[6:8], "big") for path, data in entries.items() if path.endswith(".class")}
    if versions != {expected}:
        raise ValueError(f"Expected class version {expected}, found {sorted(versions)}")


def encoded_jar(entries):
    result = io.BytesIO()
    with zipfile.ZipFile(result, "w") as jar:
        for path, data in sorted(entries.items(), key=lambda item: (item[0] != "META-INF/MANIFEST.MF", item[0])):
            entry = zipfile.ZipInfo(path, (2020, 1, 1, 0, 0, 0))
            jar.writestr(entry, data, compress_type=zipfile.ZIP_DEFLATED)
    return result.getvalue()


def forge_release(legacy, modern):
    # Forge 1.12.2 scans loose .class entries with its Java 8-era ASM reader.
    # New Forge recognises the outer JAR as a game library and loads the nested mod via Jar-in-Jar.
    check_class_versions(legacy, 52)
    check_class_versions(modern, 65)
    if "mcmod.info" not in legacy or "META-INF/mods.toml" not in modern:
        raise ValueError("Missing Forge mod metadata")
    if b"MixinConfigs: mcqq-images.mixins.json" not in modern["META-INF/MANIFEST.MF"]:
        raise ValueError("Missing modern Forge mixin configuration")
    result = legacy.copy()
    result["META-INF/MANIFEST.MF"] = (
        b"Manifest-Version: 1.0\r\n"
        b"FMLModType: GAMELIBRARY\r\n"
        b"Automatic-Module-Name: top.luotiany1.mcqq.images.legacy\r\n\r\n"
    )
    result["META-INF/jarjar/metadata.json"] = json.dumps({
        "jars": [{
            "identifier": {"group": "top.luotiany1", "artifact": "mcqq-images-forge-26x"},
            "version": {"range": f"[{VERSION}]", "artifactVersion": VERSION},
            "path": NESTED_FORGE_PATH,
        }],
    }).encode("utf-8")
    result[NESTED_FORGE_PATH] = encoded_jar(modern)
    result["LICENSE"] = (ROOT / "LICENSE").read_bytes()
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, default=ROOT / "dist/client" / VERSION)
    args = parser.parse_args()
    multiloader = ROOT / "multiloader"
    modern = {
        loader: checked_modern_pair(
            [multiloader / loader / "build/libs" / f"mcqq-images-{loader}-1.2.1+{version}.jar"
             for version in MODERN_TARGETS],
            loader,
        )
        for loader in ("forge", "neoforge")
    }
    legacy = jar_entries(multiloader / "forge112/build/libs/mcqq-images-forge112-1.2.1.jar")
    for game in ("1.8", "1.8.8", "1.8.9"):
        adapter = jar_entries(multiloader / f"forge18/build/embedded/{game}/libs" /
                              f"mcqq-images-forge-{game}-adapter-{VERSION}.jar")
        check_class_versions(adapter, 52)
        prefix = f"top/luotiany1/mcqq/images/forge{game.replace('.', '')}/"
        adapter = {name: data for name, data in adapter.items()
                   if name.startswith(prefix) and name.endswith(".class")}
        if prefix + "McqqImagesForge.class" not in adapter or legacy.keys() & adapter.keys():
            raise ValueError(f"Missing or conflicting Forge {game} image adapter")
        legacy.update(adapter)
    fabric = ROOT / f"fabric/universal/build/libs/mcqq-images-{VERSION}-universal.jar"
    check_class_versions(jar_entries(fabric), 61)
    check_class_versions(modern["neoforge"], 65)
    if "META-INF/neoforge.mods.toml" not in modern["neoforge"]:
        raise ValueError("Missing NeoForge mod metadata")
    modern["neoforge"]["LICENSE"] = (ROOT / "LICENSE").read_bytes()
    artifacts = {
        f"[聊天栏直显图片]MCQQImages-{VERSION}-fabric-universal.jar": fabric.read_bytes(),
        f"[聊天栏直显图片]MCQQImages-{VERSION}-forge-universal.jar": encoded_jar(forge_release(legacy, modern["forge"])),
        f"[聊天栏直显图片]MCQQImages-{VERSION}-neoforge-universal.jar": encoded_jar(modern["neoforge"]),
    }
    args.output.mkdir(parents=True, exist_ok=True)
    hashes = []
    for name, data in artifacts.items():
        artifact = args.output / name
        artifact.write_bytes(data)
        hashes.append(f"{hashlib.sha256(data).hexdigest()}  {name}")
        print(f"Built {artifact}")
    (args.output / "SHA256SUMS.txt").write_text("\n".join(hashes) + "\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    main()
