"""Verify the two NeoForge builds can be shipped as one JAR."""
import hashlib
from pathlib import Path
import shutil
from zipfile import ZipFile

BUILD = Path(__file__).resolve().parent / "build"
VERSION = "0.1.4"
TARGETS = ("26.2", "26.3")


def entries(path):
    with ZipFile(path) as archive:
        return {item.filename: archive.read(item) for item in archive.infolist() if not item.is_dir()}


def main():
    filename = f"NeoForgeMaster-{VERSION}.jar"
    first, second = (BUILD / target / "libs" / filename for target in TARGETS)
    if entries(first) != entries(second):
        raise SystemExit("The 26.2 and 26.3 JARs differ. Review the changed classes before packaging.")
    output = BUILD / "universal" / f"NeoForgeMaster-{VERSION}-universal.jar"
    output.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(first, output)
    digest = hashlib.sha256(output.read_bytes()).hexdigest()
    (output.parent / "SHA256SUMS.txt").write_text(f"{digest}  {output.name}\n", encoding="ascii")
    print(output)


if __name__ == "__main__":
    main()
