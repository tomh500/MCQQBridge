"""Assemble independent, client-only QQ image JARs for each loader."""

import argparse
import hashlib
import io
import json
import runpy
from pathlib import Path
import zipfile


ROOT = Path(__file__).resolve().parents[1]
VERSION = "1.2.5"
MODERN_TARGETS = ("26.2", "26.3", "26.4", "26.4.1")
FORGE_TARGETS = ("26.1", "26.1.1", "26.1.2", *MODERN_TARGETS)
NESTED_FORGE_PATH = "META-INF/jarjar/mcqq-images-forge-26x.jar"
FORGE1214_ADAPTER = ROOT / f"multiloader/forge1214/build/libs/mcqq-images-forge1214-{VERSION}+1.21.4-srg.jar"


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
    check_class_versions(legacy, 52)
    check_class_versions(modern, 65)
    modern = dict(modern)
    modern.pop("top/luotiany1/mcqq/images/VersionMixinPlugin.class", None)
    config = json.loads(modern["mcqq-images.mixins.json"])
    config.pop("plugin", None)
    modern["mcqq-images-forge-modern.mixins.json"] = json.dumps(config).encode()
    for adapter, game, major in (("forge1201", "1.20.1", 61), ("forge1214", "1.21.4", 65), ("forge12111", "1.21.11", 65)):
        folder = ROOT / "multiloader" / ("forge1214/build" if adapter == "forge1214" else f"forgecompat/build/{game}")
        entries = jar_entries(folder / "libs" / f"mcqq-images-{adapter}-{VERSION}+{game}-srg.jar")
        check_class_versions(entries, major)
        selected = {name: data for name, data in entries.items()
                    if name.endswith(".class") or name.endswith("refmap.json") or name.endswith(".properties")}
        config = json.loads(entries[f"mcqq-images-{adapter}.mixins.json"])
        config.pop("plugin", None)
        selected[f"mcqq-images-forge-{adapter}.mixins.json"] = json.dumps(config).encode()
        overlap = modern.keys() & selected.keys()
        if overlap:
            raise ValueError(f"Duplicate {adapter} entries: {sorted(overlap)}")
        modern.update(selected)
    adapter116 = jar_entries(ROOT / f"multiloader/forge116/build/libs/mcqq-images-forge116-{VERSION}+1.16.5-srg.jar")
    check_class_versions(adapter116, 52)
    # Forge 36 has no JarJar discovery. Its actual implementation must be loose Java 8 bytecode.
    legacy = dict(legacy)
    for name, data in adapter116.items():
        if name.endswith(".class"):
            if name in legacy:
                raise ValueError(f"Duplicate Forge116 entry: {name}")
            legacy[name] = data
    plugin = runpy.run_path(str(ROOT / "multiloader/compile-routing.py"))["compile_plugin"]()
    legacy["top/luotiany1/mcqq/images/routing/VersionMixinPlugin.class"] = plugin.read_bytes()
    routing = json.dumps({"required": True, "minVersion": "0.8", "package": "top.luotiany1.mcqq.images.routingmixins",
            "compatibilityLevel": "JAVA_8", "plugin": "top.luotiany1.mcqq.images.routing.VersionMixinPlugin",
            "injectors": {"defaultRequire": 1}}).encode()
    legacy["mcqq-images-routing.mixins.json"] = routing
    ranges = "[1.16.5,1.16.6),[1.20.1,1.20.2),[1.21.4,1.21.5),[1.21.11,1.21.12),[26.1,)"
    modern["META-INF/mods.toml"] = modern["META-INF/mods.toml"].replace(b'loaderVersion="[54,)"', b'loaderVersion="[36,)"')
    modern["META-INF/mods.toml"] = modern["META-INF/mods.toml"].replace(b'versionRange="[26.2,)"', f'versionRange="{ranges}"'.encode())
    if ranges.encode() not in modern["META-INF/mods.toml"]:
        raise ValueError("Unexpected Forge Minecraft range")
    result = legacy
    result["META-INF/MANIFEST.MF"] = b"Manifest-Version: 1.0\r\nFMLModType: GAMELIBRARY\r\nAutomatic-Module-Name: top.luotiany1.mcqq.images.legacy\r\n\r\n"
    result["META-INF/jarjar/metadata.json"] = json.dumps({"jars": [{
        "identifier": {"group": "top.luotiany1", "artifact": "mcqq-images-forge-26x"},
        "version": {"range": f"[{VERSION}]", "artifactVersion": VERSION}, "path": NESTED_FORGE_PATH}]}).encode()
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
            [multiloader / loader / "build/libs" / f"mcqq-images-{loader}-{VERSION}+{version}.jar"
             for version in (FORGE_TARGETS if loader == "forge" else MODERN_TARGETS)],
            loader,
        )
        for loader in ("forge", "neoforge")
    }
    legacy = jar_entries(multiloader / "forge112/build/libs" / f"mcqq-images-forge112-{VERSION}.jar")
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
