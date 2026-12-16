"""Verify the NeoForge builds can be shipped as one JAR."""
import hashlib
from pathlib import Path
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED

BUILD = Path(__file__).resolve().parent / "build"
VERSION = "0.1.5"
TARGETS = ("26.2", "26.3", "26.4")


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
        hud = {name: data.pop(name) for name in list(data) if "/NeoForgeHud26" in name}
        if not hud:
            raise SystemExit(f"Missing native HUD adapter in {path}")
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
