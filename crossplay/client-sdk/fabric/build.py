"""Build the reusable Fabric client SDK adapter and probe its catalog integration."""

import argparse
import json
import os
from pathlib import Path
import subprocess
import tempfile
from zipfile import ZipFile


ROOT = Path(__file__).resolve().parent


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--game-args", type=Path, required=True, help="Matching Minecraft JVM classpath arguments")
    parser.add_argument("--fabric-api", type=Path, required=True)
    parser.add_argument("--master", type=Path, required=True)
    parser.add_argument("--jei", type=Path, required=True)
    parser.add_argument("--probe-catalog", type=Path, help="Test JEI registration calls with a captured GAL catalog")
    parser.add_argument("--minecraft", choices=("26.2","26.3","26.4","26.4.1","latest"), default="latest")
    parser.add_argument("--second-catalog", type=Path)
    parser.add_argument("--rei", type=Path, required=True)
    options = parser.parse_args()
    if options.minecraft == "latest":
        options.minecraft = "26.4.1"
    game_args = [json.loads(line) if line.startswith('"') else line
                 for line in options.game_args.read_text(encoding="utf-8").splitlines() if line]
    game_classpath = game_args[game_args.index("-cp") + 1]
    metadata = json.loads((ROOT / "fabric.mod.json").read_text(encoding="utf-8"))
    output = ROOT.parent / "build" / f"MasterGALClientSDK-Fabric-{metadata['version']}+{options.minecraft}.jar"
    output.parent.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output.parent) as folder:
        temporary = Path(folder)
        classes = temporary / "classes"
        classes.mkdir()
        descriptor = temporary / "fabric.mod.json"
        if options.minecraft == "26.2":
            metadata["id"] += "_262"
            metadata["suggests"]["jei"] = ">=30.48.0"
        metadata["depends"]["minecraft"] = (">=" if options.minecraft == "26.4.1" else "=") + options.minecraft
        if options.minecraft in ("26.4", "26.4.1"):
            metadata["id"] += "_" + options.minecraft.replace(".", "")
            metadata["depends"]["fabricloader"] = ">=0.20.0"
            metadata["suggests"]["jei"] = ">=32.5.0"
        descriptor.write_text(json.dumps(metadata), encoding="utf-8")
        nested = []
        with ZipFile(options.fabric_api) as bundle:
            for entry in bundle.namelist():
                if entry.startswith("META-INF/jars/") and entry.endswith(".jar"):
                    dest = temporary / Path(entry).name
                    dest.write_bytes(bundle.read(entry))
                    nested.append(str(dest))
        classpath = os.pathsep.join([game_classpath, str(options.master.resolve()), str(options.jei.resolve()), str(options.rei.resolve()), *nested])
        args = temporary / "javac.args"
        package = "top/luotiany1/mcqq/crossplay"
        shared = ROOT.parent / "modern/src/main/java" / package
        program = ROOT.parents[1] / "common/src/main/java" / package / "GalProgram.java"
        sources = list(sorted(ROOT.glob("*.java")))
        if options.minecraft in ("26.4", "26.4.1"):
            generated = temporary / "sources"
            generated.mkdir()
            for index, source in enumerate(sources):
                target = generated / source.name
                target.write_text(source.read_text(encoding="utf-8")
                        .replace("net.minecraft.client.renderer.RenderPipelines", "net.minecraft.client.gui.GuiPipeline")
                        .replace("RenderPipelines.GUI_TEXTURED", "GuiPipeline.TEXTURED")
                        .replace("(graphics, delta) ->", "graphics ->"), encoding="utf-8")
                sources[index] = target
        compat = ROOT.parent / "compat/src/main/java" / package / "GalScreen.java"
        values = ["--release", "25", "-encoding", "UTF-8", "-proc:none", "-classpath", classpath,
                  "-d", str(classes), *map(str, sources), str(shared / "GalTrust.java"), str(shared / "GalCatalogPages.java"), str(shared / "GalDisplay.java"), str(compat), str(program),
                  str(program.with_name("GalDisplayClass.java")), str(program.with_name("GalDisplayBatch.java"))]
        args.write_text("\n".join(json.dumps(arg.replace("\\", "/"), ensure_ascii=False) for arg in values),
                        encoding="utf-8")
        subprocess.run(["javac", f"@{args}"], check=True)
        # The parent universal JAR supplies GalProgram.
        for prefix in ("GalProgram", "GalDisplayClass", "GalDisplayBatch"):
            for compiled in (classes / package).glob(prefix + "*.class"):
                compiled.unlink()
        subprocess.run(["jar", "--create", "--date=2000-01-01T00:00:00Z", "--file", str(output),
                        "-C", str(classes), ".", "-C", str(temporary), "fabric.mod.json"], check=True)
        if options.probe_catalog:
            probe = ROOT / "tests/ClientCatalogProbe.java"
            runtime = os.pathsep.join((str(classes), classpath))
            values = ["--release", "25", "-encoding", "UTF-8", "-proc:none", "-classpath", runtime,
                      "-d", str(classes), str(probe)]
            args.write_text("\n".join(json.dumps(arg.replace("\\", "/"), ensure_ascii=False) for arg in values),
                            encoding="utf-8")
            subprocess.run(["javac", f"@{args}"], check=True)
            subprocess.run(["java", "-classpath", runtime, "top.luotiany1.mcqq.clientsdk.ClientCatalogProbe",
                            str(options.probe_catalog.resolve()), *([str(options.second_catalog.resolve())] if options.second_catalog else [])], check=True)
    print(output)


if __name__ == "__main__":
    main()
