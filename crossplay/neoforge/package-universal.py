"""Verify the NeoForge builds can be shipped as one JAR."""
import hashlib
from pathlib import Path
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED

BUILD = Path(__file__).resolve().parent / "build"
VERSION = "0.1.17"
TARGETS = ("26.2", "26.3", "26.4", "26.4.1")


def entries(path):
    with ZipFile(path) as archive:
        return {item.filename: archive.read(item) for item in archive.infolist() if not item.is_dir()}


def main():
    filename = f"NeoForgeMaster-{VERSION}.jar"
    builds = [BUILD / target / "libs" / filename for target in TARGETS]
    merged = {}
    baseline = None
    for path in builds:
        data = entries(path)
        for component in ("GalRegistry", "GalRegistrySync", "GalNative", "GalNativeStatus",
                          "GalDisplayClass", "GalDisplayClass$Reader", "GalDisplayBatch", "GalProgram",
                          "GalTrust", "GalDisplay", "GalDisplay$Prompt", "GalScreen",
                          "GalCanvas", "GalCanvas$Painter", "GalCanvas$View", "NeoForgeMaster$MenuScreen",
                          "GalNative$Renderer", "GalNative$RendererFactory", "NeoForgeNative"):
            if f"top/luotiany1/mcqq/crossplay/{component}.class" not in data:
                raise SystemExit(f"Missing {component} in {path}")
        if b"mastergal:canvas_open" not in data["top/luotiany1/mcqq/crossplay/NeoForgeMaster.class"]:
            raise SystemExit(f"Missing canvas event in {path}")
        if not any(name.startswith("top/luotiany1/mcqq/crossplay/GalDisplay$Prompt$")
                   and b"net/minecraft/client/gui/screens/inventory/BookViewScreen" in content
                   for name, content in data.items()):
            raise SystemExit(f"Missing display book preview in {path}")
        hud = {name: data.pop(name) for name in list(data) if "/NeoForgeHud26" in name or "/NeoForgeRender26" in name}
        generation = "262" if path.parent.parent.name in ("26.2", "26.3") else "264"
        for adapter in ("NeoForgeHud", "NeoForgeRender"):
            if not any(name.endswith(f"/{adapter}{generation}.class") for name in hud):
                raise SystemExit(f"Missing {adapter}{generation} in {path}")
        if baseline is None:
            baseline = data
        elif data != baseline:
            changed = sorted(name for name in set(data) | set(baseline) if data.get(name) != baseline.get(name))
            raise SystemExit(f"NeoForge shared classes differ in {path}: {changed}")
        for name, content in hud.items():
            if name in merged and merged[name] != content:
                raise SystemExit(f"Conflicting HUD adapter: {name}")
            merged[name] = content
    merged.update(baseline)
    output = BUILD / "universal" / f"NeoForgeMaster-{VERSION}-universal.jar"
    output.parent.mkdir(parents=True, exist_ok=True)
    with ZipFile(output, "w") as jar:
        for name, content in sorted(merged.items()):
            jar.writestr(ZipInfo(name, date_time=(2000, 1, 1, 0, 0, 0)), content, compress_type=ZIP_DEFLATED)
    digest = hashlib.sha256(output.read_bytes()).hexdigest()
    (output.parent / "SHA256SUMS.txt").write_text(f"{digest}  {output.name}\n", encoding="ascii")
    print(output)


if __name__ == "__main__":
    main()
