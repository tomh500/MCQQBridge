"""Assemble loader-isolated distributions from verified per-loader builds."""
import argparse
import hashlib
import io
import json
import os
from pathlib import Path
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parent
REPO = ROOT.parents[1]
CACHE = Path.home() / '.gradle/caches/modules-2/files-2.1'
PUBLIC_API = ('top/luotiany1/mcqq/crossplay/GalApi', 'top/luotiany1/mcqq/crossplay/GalEventApi')


def read(path):
    with zipfile.ZipFile(path) as jar:
        if jar.testzip():
            raise ValueError(f'Corrupt input {path}')
        names = [item.filename for item in jar.infolist() if not item.is_dir()]
        if len(set(names)) != len(names):
            raise ValueError(f'Duplicate ZIP entries in {path}')
        return {name: jar.read(name) for name in names}


def encode(entries):
    output = io.BytesIO()
    with zipfile.ZipFile(output, 'w', zipfile.ZIP_DEFLATED) as jar:
        for name, data in sorted(entries.items(), key=lambda pair: (pair[0] != 'META-INF/MANIFEST.MF', pair[0])):
            jar.writestr(zipfile.ZipInfo(name, (2020, 1, 1, 0, 0, 0)), data,
                         compress_type=zipfile.ZIP_DEFLATED)
    return output.getvalue()


def dependency(group, artifact, version):
    found = list((CACHE / group / artifact / version).rglob(f'{artifact}-{version}.jar'))
    if len(found) != 1:
        raise ValueError(f'Expected cached dependency {group}:{artifact}:{version}')
    return found[0]


def compile_tools(java_home, stage):
    asm = [dependency('org.ow2.asm', name, '9.10.1') for name in ('asm', 'asm-commons')]
    cp = os.pathsep.join(map(str, asm))
    subprocess.run([str(java_home / 'bin/javac'), '-cp', cp, '-d', str(stage),
                    str(ROOT / 'tools/RelocateJar.java')], check=True)
    return os.pathsep.join([str(stage), cp])


def relocate(source, mappings, java_home, tools, stage, name):
    output = stage / (name + '.jar')
    subprocess.run([str(java_home / 'bin/java'), '-cp', tools, 'RelocateJar', str(source), str(output),
                    *[f'{old}={new}' for old, new in mappings]], check=True)
    return read(output)


def library(entries, name):
    entries = dict(entries)
    for path in ('fabric.mod.json', 'mcmod.info', 'META-INF/mods.toml', 'META-INF/neoforge.mods.toml'):
        entries.pop(path, None)
    entries['META-INF/MANIFEST.MF'] = (f'Manifest-Version: 1.0\r\nFMLModType: GAMELIBRARY\r\n'
            f'Automatic-Module-Name: {name}\r\n\r\n').encode()
    return encode(entries)


def add_nested(outer, name, payload, version):
    path = f'META-INF/jarjar/{name}.jar'
    if path in outer:
        raise ValueError(f'Duplicate nested library {path}')
    metadata = json.loads(outer.get('META-INF/jarjar/metadata.json', b'{"jars":[]}'))
    metadata['jars'].append({'identifier': {'group': 'top.luotiany1', 'artifact': name},
                             'version': {'range': f'[{version}]', 'artifactVersion': version}, 'path': path})
    outer['META-INF/jarjar/metadata.json'] = json.dumps(metadata, indent=2).encode()
    outer[path] = payload


def compile_facades(component, outer, java_home, stage):
    sources = ROOT / 'src'
    common = sources / 'top/luotiany1/mcqq/launcher/PlatformBridge.java'
    selected = [common]
    if component == 'master':
        selected += sorted((sources / 'top/luotiany1/mcqq/crossplay').glob('*.java'))
        selected += [sources / 'top/luotiany1/mcqq/launcher/CrossplayLauncher.java']
    elif component == 'voice':
        selected += [sources / 'top/luotiany1/galvoice/NeoForgeVoiceEntrypoint.java']
    else:
        selected += sorted((sources / 'top/luotiany1/mcqq/images/bootstrap').glob('*.java'))
    if component != 'master':
        package = 'top.luotiany1.galvoice.bootstrap' if component == 'voice' else 'top.luotiany1.mcqq.images.bootstrap'
        generated = stage / (component + '-sources'); generated.mkdir()
        rewritten = []
        for source in selected:
            text = source.read_text(encoding='utf-8')
            text = text.replace('package top.luotiany1.mcqq.launcher;', f'package {package};')
            text = text.replace('top.luotiany1.mcqq.launcher.PlatformBridge', package + '.PlatformBridge')
            path = generated / source.name
            path.write_text(text, encoding='utf-8', newline='\n'); rewritten.append(path)
        selected = rewritten
    base = stage / (component + '-base.jar'); base.write_bytes(encode(outer))
    jars = [base, dependency('net.neoforged.fancymodloader', 'loader', '13.0.5'),
            dependency('net.neoforged', 'bus', '8.0.5')]
    jars += list((CACHE / 'net.neoforged/mergetool/2.0.7').rglob('*-api.jar'))
    output = stage / (component + '-facades'); output.mkdir()
    subprocess.run([str(java_home / 'bin/javac'), '-source', '8', '-target', '8', '-Xlint:-options',
                    '-proc:none', '-encoding', 'UTF-8', '-cp', os.pathsep.join(map(str, jars)),
                    '-d', str(output), *map(str, selected)], check=True)
    for path in output.rglob('*.class'):
        name = path.relative_to(output).as_posix()
        if name in outer:
            if outer[name] != path.read_bytes():
                raise ValueError(f'Facade duplicates outer class {name}')
            continue
        outer[name] = path.read_bytes()


def verify(outer):
    # The old Forge ASM scanner reads all loose classes, including unused entrypoints.
    for name, data in outer.items():
        if name.endswith('.class') and int.from_bytes(data[6:8], 'big') != 52:
            raise ValueError(f'Legacy scanner cannot read {name}')
    jars = json.loads(outer.get('META-INF/jarjar/metadata.json', b'{"jars":[]}'))['jars']
    packages = {}
    for label, contents in [('outer', outer)] + [(row['path'], read(io.BytesIO(outer[row['path']]))) for row in jars]:
        for name in contents:
            if not name.endswith('.class'):
                continue
            package = name.rsplit('/', 1)[0]
            owner = packages.setdefault(package, label)
            if owner != label:
                raise ValueError(f'Module split package {package}: {owner}, {label}')
    metadata = json.loads(outer['fabric.mod.json'])
    for nested in metadata.get('jars', []):
        if nested['file'] not in outer:
            raise ValueError(f'Missing Fabric nested JAR {nested["file"]}')


def package(args):
    java_home = args.java_home.resolve()
    output = args.output.resolve(); output.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=ROOT / 'build') as folder:
        stage = Path(folder); tools = compile_tools(java_home, stage)
        outer = read(args.forge)
        # Strip the GAMELIBRARY marker used by the old images-only Forge container.
        outer['META-INF/MANIFEST.MF'] = (f'Manifest-Version: 1.0\r\nAutomatic-Module-Name: '
                f'top.luotiany1.{args.component}.universal\r\n'
                + ('Main-Class: top.luotiany1.mcqq.launcher.CrossplayLauncher\r\n' if args.component == 'master' else '')
                + '\r\n').encode()
        if args.component == 'images':
            nested = json.loads(outer['META-INF/jarjar/metadata.json'])['jars']
            forge_path = next(row['path'] for row in nested if row['path'].endswith('mcqq-images-forge-26x.jar'))
            forge_impl = read(io.BytesIO(outer[forge_path]))
            if 'META-INF/mods.toml' in forge_impl:
                outer['META-INF/mods.toml'] = forge_impl['META-INF/mods.toml']
            outer['pack.mcmeta'] = forge_impl['pack.mcmeta']
            for name, data in forge_impl.items():
                if name.endswith('.mixins.json') or name.endswith('refmap.json'):
                    outer[name] = data
            outer['META-INF/MANIFEST.MF'] = outer['META-INF/MANIFEST.MF'].rstrip() + (
                    b'\r\nMixinConfigs: mcqq-images-routing.mixins.json\r\n\r\n')
            outer[forge_path] = library(forge_impl, 'top.luotiany1.mcqq.images.forge.implementation')
        prefix = 'top/luotiany1/galvoice/' if args.component == 'voice' else 'top/luotiany1/mcqq/'
        if args.component == 'master':
            neo_map = [('top/luotiany1/mcqq/crossplay/', 'top/luotiany1/mcqq/platform/neoforge/crossplay/'),
                       ('top/luotiany1/mcqq/clientsdk/', 'top/luotiany1/mcqq/platform/neoforge/clientsdk/')]
            fabric_map = [('top/luotiany1/mcqq/crossplay/', 'top/luotiany1/mcqq/platform/fabric/crossplay/'),
                          ('top/luotiany1/mcqq/clientsdk/', 'top/luotiany1/mcqq/platform/fabric/clientsdk/')]
        else:
            old = prefix if args.component == 'voice' else prefix + 'images/'
            neo_map = [(old, old + 'platform/neoforge/')]
            fabric_map = [(old, old + 'platform/fabric/')]
        neo = relocate(args.neoforge, neo_map, java_home, tools, stage, 'neo')
        neo_metadata = neo['META-INF/neoforge.mods.toml']
        if args.component == 'images':
            config = 'mcqq-images-neoforge.mixins.json'
            neo[config] = neo.pop('mcqq-images.mixins.json')
            outer[config] = neo[config]
            neo_metadata = neo_metadata.replace(b'mcqq-images.mixins.json', config.encode())
        outer['META-INF/neoforge.mods.toml'] = neo_metadata
        add_nested(outer, args.component + '-neoforge-implementation',
                   library(neo, f'top.luotiany1.{args.component}.neoforge.implementation'), args.version)
        if args.component == 'master':
            basic = read(args.neo_basic)
            if not basic or any(int.from_bytes(data[6:8], 'big') != 65 for name, data in basic.items() if name.endswith('.class')):
                raise ValueError('NeoForge 1.21.11 basic adapter must retain Java 21 bytecode')
            add_nested(outer, 'master-neoforge-basic-1.21.11', library(basic, 'top.luotiany1.master.neoforge.basic'), args.version)
            outer['META-INF/neoforge.mods.toml'] = neo_metadata.replace(b'versionRange="[26.2,)"', b'versionRange="[1.21.11,1.21.12),[26.2,)"')
        fabric = relocate(args.fabric, fabric_map, java_home, tools, stage, 'fabric')
        fabric_path = f'META-INF/jars/{args.component}-fabric.jar'
        outer[fabric_path] = encode(fabric)
        fabric_meta = json.loads(fabric['fabric.mod.json'])
        outer['fabric.mod.json'] = json.dumps({'schemaVersion': 1, 'id': args.component + '_crossplay_bundle',
                'version': args.version, 'name': args.name, 'environment': 'client',
                'license': fabric_meta.get('license', 'MIT'), 'jars': [{'file': fabric_path}],
                'depends': {'minecraft': fabric_meta['depends']['minecraft'], 'java': '>=17',
                            'fabricloader': fabric_meta['depends']['fabricloader'],
                            fabric_meta['id']: '=' + fabric_meta['version']}}, indent=2).encode()
        compile_facades(args.component, outer, java_home, stage)
        if args.component == 'images':
            name = 'top/luotiany1/mcqq/images/forge112/McqqImagesForge.class'
            entrypoint = stage / 'McqqImagesForge.class'; entrypoint.write_bytes(outer[name])
            subprocess.run([str(java_home / 'bin/java'), str(ROOT.parent / 'forge/tools/AddModernModId.java'),
                            str(entrypoint), 'mcqq_images'], check=True)
            outer[name] = entrypoint.read_bytes()
        if args.component == 'master':
            outer['crossplaymaster/vanilla-modern.jar'] = args.vanilla.read_bytes()
        verify(outer)
        artifact = output / f'[{args.category}]{args.name}-{args.version}-universal.jar'
        artifact.write_bytes(encode(outer))
        digest = hashlib.sha256(artifact.read_bytes()).hexdigest()
        artifact.with_suffix('.sha256').write_text(f'{digest}  {artifact.name}\n', encoding='utf-8')
        print(artifact); print('SHA256:', digest)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('component', choices=('master', 'voice', 'images'))
    for name in ('forge', 'fabric', 'neoforge'):
        parser.add_argument('--' + name, required=True, type=Path)
    parser.add_argument('--vanilla', type=Path)
    parser.add_argument('--neo-basic', type=Path, default=REPO / 'crossplay/neoforge/compat/build/libs/NeoForgeMaster-basic-1.21.11-1.0.0.jar')
    parser.add_argument('--version', required=True)
    parser.add_argument('--name', required=True)
    parser.add_argument('--category', required=True)
    parser.add_argument('--output', type=Path, default=REPO / 'dist/crossplay')
    parser.add_argument('--java-home', type=Path, default=Path(os.environ.get('JAVA_HOME', 'C:/Program Files/Java/jdk-25')))
    options = parser.parse_args()
    (ROOT / 'build').mkdir(exist_ok=True)
    package(options)
