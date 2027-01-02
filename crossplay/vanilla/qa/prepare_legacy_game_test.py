"""Prepare the cached official 1.12.2 client in this project's build directory."""
import hashlib
import json
from pathlib import Path
import subprocess
import zipfile

ROOT = Path(__file__).resolve().parents[1]
HOME = Path.home()
CACHE = HOME / '.gradle/caches'
JDK = Path('C:/Program Files/Java/jdk1.8.0_202')
build = ROOT / 'build/runtime-qa-legacy'
classes = build / 'classes'
classes.mkdir(parents=True, exist_ok=True)
agent = ROOT / 'build/VanillaMaster-0.4.3/VanillaMaster-0.4.3-java8.jar'
runtime = (ROOT / 'build/java8/runtime-classpath.txt').read_text(encoding='utf-8-sig').splitlines()
if hashlib.sha1(Path(runtime[0]).read_bytes()).hexdigest() != '0f275bc1547d01fa5f56ba34bdc87d981ee12daf':
    raise ValueError('Wrong official client')
mapped = CACHE / 'forge_gradle/minecraft_user_repo/net/minecraftforge/forge/1.12.2-14.23.5.2860_mapped_snapshot_20171003-1.12/forge-1.12.2-14.23.5.2860_mapped_snapshot_20171003-1.12.jar'
subprocess.run([str(JDK / 'bin/javac'), '-source', '8', '-target', '8', '-encoding', 'UTF-8', '-cp', ';'.join([str(mapped), str(agent), *runtime[1:]]), '-d', str(classes), str(ROOT / 'qa/LegacyRuntimeGameTest.java')], check=True)
asm = (ROOT / 'build/java8/asm-classpath.txt').read_text(encoding='utf-8-sig').splitlines()
qa = build / 'RuntimeGameTest.jar'
subprocess.run([str(JDK / 'bin/java'), '-cp', ';'.join([str(ROOT / 'build/java8/tools'), *asm]), 'LegacyRemap', str(mapped),
               str(CACHE / 'forge_gradle/mcp_repo/de/oceanlabs/mcp/mcp_config/1.12.2/joined/rename/config/joined.tsrg'),
               str(ROOT / '../forge/build/createMcpToSrg/output.tsrg'), str(classes), str(qa), asm[0], str(ROOT / 'java8/ASM-LICENSE.txt')], check=True)
manifest = build / 'manifest.mf'
manifest.write_text('Premain-Class: top.luotiany1.mcqq.crossplay.LegacyRuntimeGameTest\n\n', encoding='ascii')
subprocess.run([str(JDK / 'bin/jar'), 'ufm', str(qa), str(manifest)], check=True)
natives = build / 'natives'
natives.mkdir(exist_ok=True)
metadata = json.loads((CACHE / 'forge_gradle/mcp_repo/versions/1.12.2/version.json').read_text(encoding='utf-8'))
for library in metadata['libraries']:
    if library.get('rules'):
        allowed = False
        for rule in library['rules']:
            if rule.get('os', {}).get('name', 'windows') == 'windows':
                allowed = rule['action'] == 'allow'
        if not allowed:
            continue
    classifier = library.get('natives', {}).get('windows', '').replace('${arch}', '64')
    if not classifier:
        continue
    artifact = library['downloads']['classifiers'][classifier]
    parts = library['name'].split(':')
    files = list((CACHE / 'modules-2/files-2.1' / parts[0] / parts[1] / parts[2]).rglob(Path(artifact['path']).name))
    files += [HOME / 'AppData/Roaming/.minecraft/libraries' / artifact['path']]
    archive = next((p for p in files if p.is_file() and hashlib.sha1(p.read_bytes()).hexdigest() == artifact['sha1']), None)
    if archive is None:
        raise ValueError('Missing cached native: ' + artifact['path'])
    with zipfile.ZipFile(archive) as jar:
        for entry in jar.namelist():
            if entry.lower().endswith('.dll'):
                (natives / Path(entry).name).write_bytes(jar.read(entry))
run = build / '1.12.2'
run.mkdir(exist_ok=True)
(run / 'options.txt').write_text('soundCategory_master:0.0\nlang:zh_cn\n', encoding='utf-8')
result = run / 'qa-result.txt'
if result.exists():
    result.unlink()
assets = next((p for p in (CACHE / 'fabric-loom/assets', HOME / 'AppData/Roaming/.minecraft/assets')
               if (p / 'indexes' / (metadata['assetIndex']['id'] + '.json')).is_file()), CACHE / 'fabric-loom/assets')
args = ['-Xmx1G', '-Djava.library.path=' + str(natives), '-Dvanillamaster.cache.root=' + str(build / 'native-cache'),
        '-javaagent:' + str(agent) + '=java', '-javaagent:' + str(qa), '-cp', ';'.join([str(agent), str(qa), *runtime]),
        'net.minecraft.client.main.Main', '--version', '1.12.2', '--gameDir', str(run), '--assetsDir', str(assets),
        '--assetIndex', metadata['assetIndex']['id'], '--username', 'CrossplayQA', '--accessToken', '0', '--userType', 'legacy', '--width', '960', '--height', '540']
# Java 8 has no launcher argument files; retain exact arguments in JSON for the local harness.
(build / 'arguments.json').write_text(json.dumps(args, ensure_ascii=False), encoding='utf-8')
print(build / 'arguments.json')
