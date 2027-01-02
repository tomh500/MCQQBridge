"""Prepare a production Forge launch from an existing local profile; never download or edit it."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import zipfile

ROOT = Path(__file__).resolve().parent


def allowed(rules):
    result = not rules
    for rule in rules:
        system = rule.get('os', {})
        if system.get('name', 'windows') != 'windows':
            continue
        if 'arch' in system and system['arch'] not in ('amd64', 'x86_64'):
            continue
        if 'version' in system and not re.search(system['version'], '10.0'):
            continue
        result = rule['action'] == 'allow'
    return result


def prepare(profile, java, game):
    metadata = json.loads(profile.read_text(encoding='utf-8'))
    home = profile.parents[2]
    run = ROOT / 'build/production-1.12.2'
    mods = run / 'mods'
    natives = run / 'natives'
    mods.mkdir(parents=True, exist_ok=True)
    natives.mkdir(exist_ok=True)
    if hashlib.sha1(game.read_bytes()).hexdigest() != '0f275bc1547d01fa5f56ba34bdc87d981ee12daf':
        raise ValueError('Not the official Minecraft 1.12.2 client')
    libraries = {}
    for library in metadata['libraries']:
        if not allowed(library.get('rules', [])):
            continue
        parts = library['name'].split(':')
        coordinate = f"{parts[0].replace('.', '/')}/{parts[1]}/{parts[2]}/{parts[1]}-{parts[2]}"
        artifact = library.get('downloads', {}).get('artifact', {})
        path = home / 'libraries' / artifact.get('path', coordinate + '.jar')
        if artifact or path.is_file():
            if not path.is_file():
                raise ValueError('Missing local library: ' + str(path))
            if artifact.get('sha1') and hashlib.sha1(path.read_bytes()).hexdigest() != artifact['sha1']:
                raise ValueError('Library hash mismatch: ' + str(path))
            libraries[tuple(parts[:2])] = path
        classifier = library.get('natives', {}).get('windows', '').replace('${arch}', '64')
        if classifier:
            native = library.get('downloads', {}).get('classifiers', {}).get(classifier, {})
            archive = home / 'libraries' / native.get('path', coordinate + '-' + classifier + '.jar')
            if not archive.is_file():
                raise ValueError('Missing local native library: ' + str(archive))
            if native.get('sha1') and hashlib.sha1(archive.read_bytes()).hexdigest() != native['sha1']:
                raise ValueError('Native hash mismatch: ' + str(archive))
            with zipfile.ZipFile(archive) as jar:
                for entry in jar.namelist():
                    if entry.lower().endswith('.dll'):
                        (natives / Path(entry).name).write_bytes(jar.read(entry))
    # Earlier QA staging used display names. Keep exactly one copy of each owned artifact.
    for alias in ('CrossplayMaster.jar', 'GalVoice.jar', 'MCQQImages.jar'):
        (mods / alias).unlink(missing_ok=True)
    for name in ('master.jar', 'voice.jar', 'images.jar'):
        shutil.copyfile(ROOT.parent / 'qa/build/artifacts' / name, mods / name)
    probe = ROOT / 'build/libs/crossplay-forge112-packaged-qa-1.0.0.jar'
    shutil.copyfile(probe, mods / 'qa.jar')
    (run / 'options.txt').write_text('music:0.0\nsoundCategory_master:0.0\nlang:zh_cn\n', encoding='utf-8')
    result = run / 'qa-result.txt'
    if result.exists():
        result.unlink()
    args = [str(java), '-Xmx1G', '-Djava.library.path=' + str(natives), '-Dorg.lwjgl.librarypath=' + str(natives),
            '-cp', os.pathsep.join(map(str, [*libraries.values(), game])), metadata['mainClass'],
            '--username', 'CrossplayQA', '--version', metadata['id'], '--gameDir', str(run),
            '--assetsDir', str(home / 'assets'), '--assetIndex', '1.12', '--accessToken', '0',
            '--userType', 'legacy', '--versionType', 'release',
            '--tweakClass', 'net.minecraftforge.fml.common.launcher.FMLTweaker']
    (ROOT / 'build/production-command.json').write_text(json.dumps(args), encoding='utf-8')
    print('Prepared production Forge profile in ' + str(run))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--profile', required=True, type=Path)
    parser.add_argument('--java', required=True, type=Path)
    parser.add_argument('--game-jar', required=True, type=Path)
    args = parser.parse_args()
    prepare(args.profile, args.java, args.game_jar)
