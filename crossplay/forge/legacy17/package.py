"""Build the Java 8-only 1.7.10 adapter and overlay it on the existing universal release."""
import json
import hashlib
import sys
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED

base_path, adapter_path, cert_path, out, old = sys.argv[1:]
out = Path(out)
version = "0.3.21"
prefix = "top/luotiany1/mcqq/crossplay/"
common = Path(__file__).resolve().parents[2] / "common/src/main/java/top/luotiany1/mcqq/crossplay"
common_names = {p.stem for p in common.glob("*.java")}

def read(path):
    with ZipFile(path) as jar:
        if jar.testzip():
            raise ValueError(f"Corrupt JAR: {path}")
        return {n: jar.read(n) for n in jar.namelist() if not n.endswith("/")}

def write(name, entries):
    path = out / name
    with ZipFile(path, "w", ZIP_DEFLATED) as jar:
        for name, data in sorted(entries.items()):
            if name.endswith(".class") and int.from_bytes(data[6:8], "big") != 52:
                raise ValueError(f"Not Java 8 bytecode: {name}")
            jar.writestr(name, data)
    if read(path) != entries:
        raise ValueError(f"Archive verification failed: {path}")
    print(f"{path.name}: {hashlib.sha256(path.read_bytes()).hexdigest()}")

base = read(base_path)
adapter = {k: v for k, v in read(adapter_path).items() if k.endswith(".class")}
if not adapter or set(base).intersection(adapter):
    raise ValueError("Missing or conflicting legacy17 adapter")
if len(old) != len(version):
    raise ValueError("Overlay version must have equal UTF-8 length")
for k, v in list(base.items()):
    if k.endswith(".class"):
        # The existing loader reports the new release version using a constant string.
        base[k] = v.replace(b"\x01\x00" + bytes([len(old)]) + old.encode(),
                            b"\x01\x00" + bytes([len(version)]) + version.encode())
    elif k in ("mcmod.info", "META-INF/mods.toml"):
        base[k] = v.replace(old.encode(), version.encode())
adapter["forgemaster/cluster-17.cer"] = Path(cert_path).read_bytes()
standalone = {k: v for k, v in base.items() if k in ("LICENSE", "NOTICE", "META-INF/MANIFEST.MF", "mcmod.info", "pack.mcmeta")
              or (k.startswith(prefix) and k[len(prefix):].split("$")[0].split(".")[0] in common_names)}
standalone.update(adapter)
metadata = json.loads(standalone["mcmod.info"])
metadata[0]["mcversion"] = "1.7.10"
standalone["mcmod.info"] = json.dumps(metadata, indent=2).encode()
base.update(adapter)
write(f"[核心通信组件]ForgeMaster-1.7.10-{version}.jar", standalone)
write(f"[核心通信组件]ForgeMaster-{version}-universal.jar", base)
