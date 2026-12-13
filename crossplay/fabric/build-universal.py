"""Build every supported Minecraft target, then combine and deduplicate the adapters."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parent
BUILD = ROOT / "build"
COMMON = ROOT.parent / "common/src/main/java"
PACKAGE = "top/luotiany1/mcqq/crossplay/"
REPO = ROOT.parent.parent
VERSION = "0.4.8"
LOADER_VERSION = "0.19.5"
LOADER_SHA256 = "93044e4dd46de5d8136701292f05e868da096d2c9fddb4793e4fdbcc63efc695"


def adapter_classes(jar, name, expected_major):
    prefix = PACKAGE + name
    with zipfile.ZipFile(jar) as archive:
        classes = {
            path: archive.read(path)
            for path in archive.namelist()
            if path == prefix + ".class" or (path.startswith(prefix + "$") and path.endswith(".class"))
        }
    if prefix + ".class" not in classes or any(
        int.from_bytes(data[6:8], "big") != expected_major for data in classes.values()
    ):
        raise ValueError(f"Missing adapter or unexpected Java class version in {jar}")
    return classes


def java_sources(folder):
    return sorted(map(str, folder.rglob("*.java")))


def verified_dependency(url, checksum):
    path = BUILD / url.rsplit("/", 1)[1]
    if path.exists():
        data = path.read_bytes()
    else:
        with urllib.request.urlopen(url, timeout=60) as response:
            data = response.read()
        if hashlib.sha256(data).hexdigest() == checksum:
            path.write_bytes(data)
    if hashlib.sha256(data).hexdigest() != checksum:
        raise ValueError(f"Unexpected SHA-256 for {path.name}")
    return path


def bootstrap(directory):
    loader = verified_dependency(
        f"https://maven.fabricmc.net/net/fabricmc/fabric-loader/{LOADER_VERSION}/fabric-loader-{LOADER_VERSION}.jar",
        LOADER_SHA256,
    )
    mixin = verified_dependency(
        "https://maven.fabricmc.net/net/fabricmc/sponge-mixin/0.17.5+mixin.0.8.7/sponge-mixin-0.17.5+mixin.0.8.7.jar",
        "03f0065023bfc3045d71bfb99872451d9ad5a0800a5a0dac34ab8c7d5c134f5d",
    )
    asm = verified_dependency(
        "https://repo.maven.apache.org/maven2/org/ow2/asm/asm-tree/9.10.1/asm-tree-9.10.1.jar",
        "3dfb0d5b6a106cd40b5b250e39935fbf2f927f4477546a5369a3ac609cf0506b",
    )

    java_home = os.environ.get("JAVA_HOME")
    javac = str(Path(java_home) / "bin" / ("javac.exe" if os.name == "nt" else "javac")) if java_home else "javac"
    subprocess.run(
        [javac, "--release", "17", "-encoding", "UTF-8", "-proc:none", "-cp", os.pathsep.join(map(str, (loader, mixin, asm))), "-d", str(directory),
         *java_sources(ROOT / "src/universal/java"), *java_sources(ROOT / "src/shared/java"),
         *[path for path in java_sources(COMMON) if Path(path).name not in {"BedrockForm.java", "ControlMaster.java"}]],
        check=True,
    )
    return {path.relative_to(directory).as_posix(): path.read_bytes() for path in directory.rglob("*.class")}


def loader_versions(version):
    # Mojang's launcher and Fabric Loader spell release candidates differently.
    normalized = re.sub(r"-(rc|pre)-(\d+)$", r"-\1.\2", version)
    return list(dict.fromkeys((version, normalized)))


def sdk_entries(adapters):
    result = {}
    for game, path, suffix in (("26.2", adapters[0], "_262"), ("26.3", adapters[1], "")):
        with zipfile.ZipFile(path) as archive:
            sdk = json.loads(archive.read("fabric.mod.json"))
        if sdk["id"] != "mastergal_clientsdk_fabric" + suffix or sdk["depends"]["minecraft"] != "=" + game:
            raise ValueError(f"Invalid client adapter {path}")
        result[f"META-INF/jars/mastergal-client-sdk-fabric-{game}.jar"] = path.read_bytes()
    return result


def package(targets, gradle, offline, sdk_adapters, transport=None):
    sdks = sdk_entries(sdk_adapters)
    if transport:
        # Only the SDK changed. Pin the audited full transport by digest before reusing its classes.
        if hashlib.sha256(transport.read_bytes()).hexdigest() != "62c901c3a5513615fd397bd9c744d67d2937d0ad0b226a47ef66a1887045cd38":
            raise ValueError("Unrecognized transport baseline")
        output = BUILD / "libs" / f"FabricMasterGAL-{VERSION}-universal.jar"
        output.parent.mkdir(exist_ok=True, parents=True)
        with tempfile.TemporaryDirectory(dir=BUILD) as stage:
            subprocess.run(["javac", "--release", "17", "-proc:none", "-cp", str(transport), "-d", stage,
                            str(COMMON / PACKAGE / "GalEventApi.java"), str(COMMON / PACKAGE / "GalProgram.java")], check=True)
            programs = {PACKAGE + f.name: f.read_bytes() for f in (Path(stage) / PACKAGE).glob("GalProgram*.class")}
            rpc = (Path(stage) / PACKAGE / "GalEventApi.class").read_bytes()
        with zipfile.ZipFile(transport) as old, zipfile.ZipFile(output, "w") as jar:
            metadata = json.loads(old.read("fabric.mod.json"))
            metadata["version"] = VERSION
            metadata["jars"] = [{"file": name} for name in sdks]
            for info in old.infolist():
                if info.filename not in sdks and info.filename != "fabric.mod.json":
                    jar.writestr(info, rpc if info.filename == PACKAGE + "GalEventApi.class" else old.read(info))
            jar.writestr(zipfile.ZipInfo("fabric.mod.json"), json.dumps(metadata, indent=2) + "\n")
            for name, data in programs.items():
                jar.writestr(zipfile.ZipInfo(name), data)
            for name, data in sdks.items():
                jar.writestr(zipfile.ZipInfo(name), data, compress_type=zipfile.ZIP_STORED)
        print(output)
        return
    BUILD.mkdir(exist_ok=True)
    index = {}
    adapters = {}
    with tempfile.TemporaryDirectory(dir=BUILD) as folder:
        classes = bootstrap(Path(folder))
        for number, (version, _) in enumerate(targets.items()):
            name = f"FabricClientV{number:03d}"
            legacy = version.startswith("1.")
            task = "remapJar" if legacy else "jar"
            subprocess.run(
                [gradle, "-p", str(ROOT), f"-PminecraftTarget={version}", f"-PadapterClass={name}",
                 task, "--console=plain", *(["--offline"] if offline else [])],
                check=True,
            )
            archive = BUILD / version / "libs" / f"FabricMasterGAL-adapter-{VERSION}+{version}.jar"
            raw_channels = version in {"1.20", "1.20.1", "1.20.2", "1.20.3", "1.20.4"}
            variant = adapter_classes(archive, name, 61 if raw_channels else 65 if legacy else 69)
            if version in {"26.2", "26.3"}:
                mixin = f"{PACKAGE}mixin/GuardHand{version.replace('.', '')}Mixin.class"
                with zipfile.ZipFile(archive) as source:
                    for path in (mixin, f"{PACKAGE}SwordGuardClient.class"):
                        data = source.read(path)
                        if path in classes and classes[path] != data:
                            raise ValueError(f"The two sword guard adapters disagree on {path}")
                        classes[path] = data
            # Equal-width implementation names let us compare the remaining class bytes exactly.
            key = tuple(
                (path.replace(name, "FabricClientV000"), data.replace(name.encode(), b"FabricClientV000"))
                for path, data in sorted(variant.items())
            )
            existing = adapters.get(key)
            if existing is None:
                classes.update(variant)
                adapters[key] = name
            else:
                name = existing
            for spelling in loader_versions(version):
                index[spelling] = name
            print(f"{version}: {name}", flush=True)

        # Allow the upcoming release to try the RC adapter without widening the entire 26.x range.
        if "26.4-rc-1" in index:
            index["26.4"] = index["26.4-rc-1"]

        metadata = json.loads(
            (ROOT / "src/main/resources/fabric.mod.json").read_text(encoding="utf-8")
        )
        metadata["version"] = VERSION
        metadata["entrypoints"] = {"client": [PACKAGE.replace("/", ".") + "FabricMasterGAL"]}
        metadata["depends"]["java"] = ">=17"
        metadata["depends"]["fabricloader"] = f">={LOADER_VERSION}"
        metadata["depends"]["fabricloader"] = f">={LOADER_VERSION}"
        # Fabric checks the union; only the adapter for the running game is loaded.
        metadata["depends"]["minecraft"] = [f"={version}" for version in index]
        metadata.setdefault("jars", []).extend({"file": name} for name in sdks)
        output = BUILD / "libs" / f"FabricMasterGAL-{VERSION}-universal.jar"
        output.parent.mkdir(exist_ok=True)
        temporary = Path(folder) / output.name
        with zipfile.ZipFile(temporary, "w", zipfile.ZIP_DEFLATED) as jar:
            for name, data in sorted(classes.items()):
                jar.writestr(zipfile.ZipInfo(name), data, compress_type=zipfile.ZIP_DEFLATED)
            config = {
                "required": True,
                "package": PACKAGE.replace("/", ".") + "mixin",
                "plugin": PACKAGE.replace("/", ".") + "mixin.GuardMixinSelector",
                "injectors": {"defaultRequire": 1},
            }
            jar.writestr(zipfile.ZipInfo("fabricmastergal.mixins.json"), json.dumps(config, indent=2) + "\n",
                         compress_type=zipfile.ZIP_DEFLATED)
            for name in ("LICENSE", "NOTICE"):
                jar.writestr(zipfile.ZipInfo(name), (REPO / name).read_bytes(), compress_type=zipfile.ZIP_DEFLATED)
            jar.writestr(zipfile.ZipInfo("fabric.mod.json"), json.dumps(metadata, indent=2) + "\n",
                         compress_type=zipfile.ZIP_DEFLATED)
            for name, data in sdks.items():
                jar.writestr(zipfile.ZipInfo(name), data, compress_type=zipfile.ZIP_STORED)
            jar.writestr(zipfile.ZipInfo("mastergal-clients.properties"), "".join(
                f"{version}={name}\n" for version, name in index.items()
            ), compress_type=zipfile.ZIP_DEFLATED)
        temporary.replace(output)
    print(f"Universal JAR: {output}", flush=True)
    print(f"SHA256: {hashlib.sha256(output.read_bytes()).hexdigest()}", flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--gradle", default="gradle", help="Gradle executable or wrapper")
    parser.add_argument("--offline", action="store_true", help="Only use Gradle's existing dependency cache")
    parser.add_argument("--sdk-adapter", nargs=2, type=Path, required=True, help="26.2 and 26.3 adapters, in order")
    parser.add_argument("--transport", type=Path, help="Reuse verified 0.4.5 unchanged transports")
    args = parser.parse_args()
    package(json.loads((ROOT / "versions.json").read_text()), args.gradle, args.offline, args.sdk_adapter, args.transport)
