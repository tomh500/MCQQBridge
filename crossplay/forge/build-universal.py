"""Merge the legacy Forge distribution and independently compiled Forge adapters."""
import argparse
import hashlib
import os
from pathlib import Path
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parent
VERSION = "0.3.19"
NATIVE_TARGETS = ("26.2", "26.3", "26.4", "26.4.1")
TARGETS = ("26.1", "26.1.1", "26.1.2") + NATIVE_TARGETS
PACKAGE = "top/luotiany1/mcqq/crossplay/"


def read(path):
    with zipfile.ZipFile(path) as jar:
        if jar.testzip() is not None:
            raise ValueError(f"Corrupt JAR: {path}")
        return {entry.filename: jar.read(entry) for entry in jar.infolist() if not entry.is_dir()}


def modern_entries(version, implementation="ForgeModernClient", classifier=""):
    jar = ROOT / "modern/build" / version / "libs" / f"ForgeMasterModernAdapter-{VERSION}{classifier}.jar"
    entries = read(jar)
    adapter = {name: data for name, data in entries.items()
               if name.startswith(PACKAGE + implementation) or name == "META-INF/mods.toml"}
    if PACKAGE + implementation + ".class" not in adapter or "META-INF/mods.toml" not in adapter:
        raise ValueError(f"Missing modern adapter or metadata: {jar}")
    return adapter


def main(java, output=None):
    build = ROOT / "build"
    entries = read(build / "libs" / f"ForgeMaster-{VERSION}.jar")
    for component in ("GalRegistry", "GalRegistrySync", "LegacyJei", "LegacyCatalogPages", "LegacyCatalogConsent",
                      "GalDisplayClass", "GalDisplayBatch", "GalCanvas", "GalCanvas$View", "ForgeCanvas"):
        if PACKAGE + component + ".class" not in entries:
            raise ValueError(f"Missing {component} in Forge base")
    for game, suffix in (("1.8", "18"), ("1.8.8", "188"), ("1.8.9", "189")):
        old_jar = ROOT / "legacy18/build" / game / "libs" / f"ForgeMaster-{game}-{VERSION}.jar"
        old = read(old_jar)
        class_names = (f"ForgeLegacy{suffix}", f"ForgeMenu{suffix}")
        adapter = {name: data for name, data in old.items()
                   if any(name == PACKAGE + prefix + ".class"
                          or name.startswith(PACKAGE + prefix + "$")
                          for prefix in class_names)}
        if any(PACKAGE + prefix + ".class" not in adapter for prefix in class_names):
            raise ValueError(f"Missing Minecraft {game} adapter: {old_jar}")
        if b"func_71410_x" not in adapter[PACKAGE + class_names[0] + ".class"]:
            raise ValueError(f"Minecraft {game} adapter has not passed reobfJar")
        if set(entries).intersection(adapter):
            raise ValueError(f"Conflicting Minecraft {game} adapter classes")
        entries.update(adapter)
    content = []
    for version in NATIVE_TARGETS:
        compiled = read(ROOT / "modern/build" / version / "libs" / f"ForgeMasterModernAdapter-{VERSION}.jar")
        renderer = PACKAGE + ("ForgeRender262" if version in ("26.2", "26.3") else "ForgeRender264") + ".class"
        if entries.setdefault(renderer, compiled[renderer]) != compiled[renderer]:
            raise ValueError(f"Renderer ABI mismatch for {version}")
        # Keep the Java 8 base's GalDisplayClass and GalDisplayBatch in the universal JAR.
        prefixes = ("ServerContent", "ForgeContent", "GalTrust", "GalCatalogPages", "GalDisplay.class", "GalDisplay$", "GalScreen",
                    "ForgeNative", "GalNative", "GalGeneration")
        content.append({k: v for k, v in compiled.items() if k.startswith(tuple(PACKAGE + p for p in prefixes))})
        if not any(name.startswith(PACKAGE + "GalDisplay$Prompt$") and b"/BookViewScreen" in data
                   for name, data in content[-1].items()):
            raise ValueError(f"Missing display book preview for {version}")
        for name in ("ForgeNative", "GalNative", "GalNativeStatus", "GalNative$Renderer",
                     "GalNative$RendererFactory", "GalGeneration"):
            if PACKAGE + name + ".class" not in content[-1]:
                raise ValueError(f"Missing {name} for {version}")
    if any(part != content[0] for part in content[1:]) or not all(PACKAGE + name + ".class" in content[0] for name in ("ServerContent", "ForgeContent", "GalTrust", "GalCatalogPages", "GalDisplay")):
        raise ValueError("Content adapter mismatch")
    entries.update(content[0])
    adapters = [modern_entries(version) for version in TARGETS]
    if any(adapter != adapters[0] for adapter in adapters[1:]):
        raise ValueError("Modern Forge adapters differ; package a separate implementation for each ABI")
    if set(entries).intersection(adapters[0]):
        raise ValueError("Modern Forge adapter conflicts with a legacy archive entry")
    entries.update(adapters[0])
    for adapter in (
        modern_entries("1.16.5", "Forge116Client", "-srg"),
        modern_entries("1.20.1", "ForgeMidClient", "-srg"),
        modern_entries("1.21.11", "ForgeMappedClient"),
    ):
        if adapter.pop("META-INF/mods.toml") != entries["META-INF/mods.toml"] or set(entries).intersection(adapter):
            raise ValueError("Forge adapter has conflicting classes or metadata")
        entries.update(adapter)
    for name in ("LICENSE", "NOTICE"):
        entries[name] = (ROOT.parents[1] / name).read_bytes()

    # 1.12 FML enumerates .class files regardless of reachability. Keep them all at 52.
    for name, data in entries.items():
        if name.endswith(".class") and int.from_bytes(data[6:8], "big") != 52:
            raise ValueError(f"Prevents Java 8 scanning: {name}")

    main_class = PACKAGE + "ForgeMaster.class"
    if output is None:
        output = build / "libs" / f"ForgeMaster-{VERSION}-universal.jar"
    output = output.resolve()
    output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=build) as folder:
        work = Path(folder)
        entrypoint = work / "ForgeMaster.class"
        entrypoint.write_bytes(entries[main_class])
        subprocess.run([java, str(ROOT / "tools/AddModernModId.java"), str(entrypoint)], check=True)
        entries[main_class] = entrypoint.read_bytes()
        path = work / output.name
        with zipfile.ZipFile(path, "w") as jar:
            for name, data in sorted(entries.items()):
                jar.writestr(zipfile.ZipInfo(name), data, compress_type=zipfile.ZIP_DEFLATED)
        if read(path) != entries:
            raise ValueError("ForgeMaster JAR did not round-trip")
        path.replace(output)
    print(output)
    print("SHA256:", hashlib.sha256(output.read_bytes()).hexdigest())


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    executable = "java.exe" if os.name == "nt" else "java"
    java_home = os.environ.get("JAVA_HOME")
    default_java = str(Path(java_home) / "bin" / executable) if java_home else executable
    parser.add_argument("--java", default=default_java, help="JDK 25 java executable")
    parser.add_argument("--output", type=Path, help="Write to a separate local output path")
    args = parser.parse_args()
    main(args.java, args.output)
