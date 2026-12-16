"""Index the same local build inputs used by each Master adapter."""
import hashlib
import json
import os
from pathlib import Path
import subprocess

root = Path(__file__).resolve().parents[1]
cache = Path(os.environ.get("GRADLE_USER_HOME", Path.home()/".gradle")) / "caches"
output = root/"build"/"sdk"
output.mkdir(parents=True, exist_ok=True)
rows = []
def add(loader, game, sdk, directory, glob):
    file = next(directory.glob(glob))
    rows.append("\t".join((loader, game, sdk, str(file), hashlib.sha256(file.read_bytes()).hexdigest())))

modules = cache/"modules-2/files-2.1"
for mc, sdk in json.loads((root/"fabric/versions.json").read_text()).items():
    add("fabric", mc, sdk, modules/"net.fabricmc.fabric-api/fabric-api"/sdk, f"*/fabric-api-{sdk}.jar")
for mc, sdk in [("26.2","26.2.0.93"), ("26.3","26.3.0.101"), ("26.4","26.4.0.34-beta")]:
    add("neoforge", mc, sdk, modules/"net.neoforged/neoforge"/sdk, "*/*-universal.jar")
for mc, sdk in [("1.8","11.14.4.1577"),("1.8.8","11.15.0.1655"),("1.8.9","11.15.1.2318"),
                ("1.12.2","14.23.5.2860"),("1.16.5","36.2.42"),("1.20.1","47.4.29"),
                ("1.21.11","61.2.5"),("26.1","62.0.9"),("26.1.1","63.0.2"),("26.1.2","64.1.6"),
                ("26.2","65.1.6"),("26.3","66.1.9"),("26.4","67.0.6")]:
    directory = "net/minecraftforge/forge/" + mc + "-" + sdk
    if mc.startswith("1.8"):
        add("forge", mc, sdk, modules/"net.minecraftforge/forge", mc+"-"+sdk+"*/*/*-userdev.jar")
    else:
        base = "forge_gradle/maven_downloader" if mc == "1.12.2" else "minecraftforge/forgegradle/mavenizer/caches/maven/forge"
        add("forge", mc, sdk, cache/base/directory, "*-universal*.jar")
spec = output/"inputs.tsv"
spec.write_text("\n".join(rows), encoding="utf8")
subprocess.run(["java","-Xmx256m",str(root/"sdk/Index.java"),str(spec),str(output/"api-index")],check=True)
