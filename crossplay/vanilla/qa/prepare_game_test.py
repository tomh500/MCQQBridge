"""Prepare a genuine cached vanilla client, without changing player instances."""
import argparse
import hashlib
import json
from pathlib import Path
import subprocess
import zipfile

ROOT = Path(__file__).resolve().parents[1]
HOME = Path.home()
JDK = Path('C:/Program Files/Java/jdk-25')


def prepare(version):
    cache = HOME / '.gradle/caches/fabric-loom' / version
    metadata = json.loads((cache / 'mojang_minecraft_info.json').read_text(encoding='utf-8'))
    game = cache / 'minecraft-client.jar'
    if hashlib.sha1(game.read_bytes()).hexdigest() != metadata['downloads']['client']['sha1']:
        raise ValueError('Official client hash mismatch')
    libraries = []
    for row in metadata['libraries']:
        if row.get('rules'):
            allowed = False
            for rule in row['rules']:
                os_rule = rule.get('os', {})
                if os_rule.get('name', 'windows') == 'windows' and os_rule.get('arch', 'x86_64') in ('x86_64', 'amd64'):
                    allowed = rule['action'] == 'allow'
            if not allowed:
                continue
        artifact = row.get('downloads', {}).get('artifact')
        if not artifact:
            continue
        name = row['name'].split(':')
        files = list((HOME / '.gradle/caches/modules-2/files-2.1' / name[0] / name[1] / name[2]).rglob(Path(artifact['path']).name))
        files += [HOME / 'AppData/Roaming/.minecraft/libraries' / artifact['path']]
        found = next((p for p in files if p.is_file() and hashlib.sha1(p.read_bytes()).hexdigest() == artifact['sha1']), None)
        if found is None:
            raise ValueError('Missing verified cached dependency: ' + row['name'])
        libraries.append(found)
    build = ROOT / 'build/runtime-qa'
    classes = build / 'classes'
    classes.mkdir(parents=True, exist_ok=True)
    master = ROOT / 'build/VanillaMaster-0.4.3/VanillaMaster-0.4.3.jar'
    cp = ';'.join(map(str, [master, game, *libraries]))
    subprocess.run([str(JDK / 'bin/javac'), '--release', '25', '-encoding', 'UTF-8', '-cp', cp, '-d', str(classes), str(ROOT / 'qa/RuntimeGameTest.java')], check=True)
    manifest = build / 'manifest.mf'
    manifest.write_text('Manifest-Version: 1.0\nPremain-Class: top.luotiany1.mcqq.crossplay.RuntimeGameTest\nCan-Retransform-Classes: true\n\n', encoding='ascii')
    agent = build / 'RuntimeGameTest.jar'
    subprocess.run([str(JDK / 'bin/jar'), '--create', '--file', str(agent), '--manifest', str(manifest), '-C', str(classes), '.'], check=True)
    run = build / version
    run.mkdir(parents=True, exist_ok=True)
    (run / 'options.txt').write_text('music:0.0\nsoundCategory_master:0.0\nlang:zh_cn\nonboardAccessibility:false\n', encoding='utf-8')
    result = run / 'qa-result.txt'
    if result.exists():
        result.unlink()
    indexes = cache.parent / 'assets/indexes'
    index = metadata['assetIndex']['id']
    if not (indexes / (index + '.json')).exists() and (indexes / (version + '-' + index + '.json')).exists():
        index = version + '-' + index
    args = ['-Xmx1G', '--enable-native-access=ALL-UNNAMED', '-Dvanillamaster.cache.root=' + str(build / 'native-cache'),
            '-javaagent:' + str(master) + '=java', '-javaagent:' + str(agent), '-cp', cp + ';' + str(agent),
            'net.minecraft.client.main.Main', '--version', version, '--gameDir', str(run), '--assetsDir', str(cache.parent / 'assets'),
            '--assetIndex', index, '--username', 'CrossplayQA', '--accessToken', '0', '--userType', 'legacy',
            '--versionType', 'release', '--width', '960', '--height', '540']
    argfile = build / ('client-' + version + '.args')
    argfile.write_text('\n'.join(json.dumps(arg, ensure_ascii=False) for arg in args), encoding='utf-8')
    print(argfile)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('version')
    prepare(parser.parse_args().version)
