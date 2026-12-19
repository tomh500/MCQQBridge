"""Assemble independent, client-only QQ image JARs for each loader."""

import argparse
import hashlib
import io
import json
from pathlib import Path
import zipfile


ROOT = Path(__file__).resolve().parents[1]
VERSION = "1.2.4"
MODERN_TARGETS = ("26.2", "26.3", "26.4")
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
    # Forge 1.12.2 scans loose .class entries with its Java 8-era ASM reader.
    # New Forge recognises the outer JAR as a game library and loads the nested mod via Jar-in-Jar.
    check_class_versions(legacy, 52)
    check_class_versions(modern, 65)
    if "mcmod.info" not in legacy or "META-INF/mods.toml" not in modern:
        raise ValueError("Missing Forge mod metadata")
    if b"MixinConfigs: mcqq-images.mixins.json,mcqq-images-forge1214.mixins.json" not in modern["META-INF/MANIFEST.MF"]:
        raise ValueError("Missing version-selected Forge mixin configurations")
    adapter = jar_entries(FORGE1214_ADAPTER)
    check_class_versions(adapter, 65)
    if "META-INF/mods.toml" in adapter or "META-INF/neoforge.mods.toml" in adapter:
        raise ValueError("Forge 1.21.4 adapter must be merged into the single modern mod")
    if "mcqq-images-forge1214.mixins.json" not in adapter:
        raise ValueError("Missing Forge 1.21.4 mixin configuration")
    adapter_entries = {
        name: data for name, data in adapter.items()
        if name.endswith(".class") or name == "mcqq-images-forge1214.mixins.json"
        or name.endswith("refmap.json") or name.endswith(".properties")
    }
    overlaps = modern.keys() & adapter_entries.keys()
    if overlaps:
        raise ValueError(f"Forge adapter contains duplicate modern entries: {sorted(overlaps)}")
    modern.update(adapter_entries)
    modern["META-INF/mods.toml"] = modern["META-INF/mods.toml"].replace(b'versionRange="[26.2,26.5)"', b'versionRange="[1.21.4,1.21.5),[26.2,26.5)"')
    metadata = modern["META-INF/mods.toml"]
    if b'loaderVersion="[54,)"' not in metadata or b'versionRange="[1.21.4,1.21.5),[26.2,26.5)"' not in metadata:
        raise ValueError("Forge universal metadata must declare loader 54+ and only supported MC ranges")
    configs = ("mcqq-images.mixins.json", "mcqq-images-forge1214.mixins.json")
    for config_name in configs:
        config = json.loads(modern[config_name])
        if config.get("plugin") != "top.luotiany1.mcqq.images.VersionMixinPlugin":
            raise ValueError(f"Missing version filter in {config_name}")
    refmap_name = json.loads(modern["mcqq-images-forge1214.mixins.json"]).get("refmap")
    if not refmap_name or refmap_name not in modern:
        raise ValueError("Forge 1.21.4 refmap is missing")
    refmap = json.loads(modern[refmap_name])
    if not refmap.get("mappings"):
        raise ValueError("Forge 1.21.4 refmap contains no mappings")
    bridge_maps = [name for name in modern if name.endswith("forge1214-reflection.properties")]
    if len(bridge_maps) != 1:
        raise ValueError("Forge 1.21.4 reflection mappings are missing")
    bridge_map = modern[bridge_maps[0]].decode("utf-8")
    if not any(line.startswith(("c|", "m|", "f|")) and line.partition("=")[2].strip()
               for line in bridge_map.splitlines() if line.strip() and not line.lstrip().startswith("#")):
        raise ValueError("Forge 1.21.4 reflection mappings are empty")
    mixin_plugins = [name for name in modern if name.endswith("VersionMixinPlugin.class")]
    if len(mixin_plugins) != 1:
        raise ValueError("Expected exactly one Forge version mixin plugin")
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
            [multiloader / loader / "build/libs" / f"mcqq-images-{loader}-{VERSION}+{version}.jar"
             for version in MODERN_TARGETS],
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
