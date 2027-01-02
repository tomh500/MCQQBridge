"""Verify the three delivered bundles together, including embedded SDK and native payloads."""
import hashlib
import io
import json
import os
from pathlib import Path
import subprocess
import tempfile
import zipfile
from email.parser import BytesParser

ROOT = Path(__file__).resolve().parents[2]
OUTPUT = ROOT / 'dist/crossplay'
JDK = Path(os.environ.get('JAVA_HOME', 'C:/Program Files/Java/jdk-25'))


def contents(data):
    with zipfile.ZipFile(io.BytesIO(data)) as jar:
        if jar.testzip():
            raise ValueError('Corrupt embedded ZIP')
        names = jar.namelist()
        if len(names) != len(set(names)):
            raise ValueError('Duplicate ZIP entries')
        return {name: jar.read(name) for name in names if not name.endswith('/')}


def main():
    components = {'master': ('核心通信组件', 'CrossplayMaster', '1.0.0'),
                  'voice': ('游戏内语音', 'GalVoice', '0.3.4'),
                  'images': ('聊天栏直显图片', 'MCQQImages', '1.2.5')}
    report = {}
    packages = {}
    independent = ROOT / 'dist/client/1.2.5/[聊天栏直显图片]MCQQImages-1.2.5-forge-universal.jar'
    image_paths = [independent, OUTPUT / '[聊天栏直显图片]MCQQImages-1.2.5-universal.jar']
    for path in image_paths:
        outer = contents(path.read_bytes())
        manifest = BytesParser().parsebytes(outer['META-INF/MANIFEST.MF'])
        if manifest.get('MixinConfigs') != 'mcqq-images-routing.mixins.json':
            raise ValueError('Image manifest does not register the routing config: ' + str(path))
        config = json.loads(outer['mcqq-images-routing.mixins.json'])
        if config['package'] != 'top.luotiany1.mcqq.images.mixin':
            raise ValueError('Image Mixin namespace includes ordinary mod classes')
        if config['plugin'].replace('.', '/') + '.class' not in outer:
            raise ValueError('Image routing plugin is missing')
        nested = contents(outer['META-INF/jarjar/mcqq-images-forge-26x.jar'])
        if BytesParser().parsebytes(nested['META-INF/MANIFEST.MF']).get('MixinConfigs'):
            raise ValueError('Nested Forge implementation registers stale Mixin configs')
        if 'META-INF/mods.toml' not in outer or 'META-INF/mods.toml' in nested:
            raise ValueError('Forge image mod metadata must belong only to the outer container')
    report['image_manifests'] = 'Independent Forge and combined routing manifests verified'
    with tempfile.TemporaryDirectory(dir=ROOT / 'crossplay/distribution/build') as directory:
        stage = Path(directory)
        modules = []
        for component, (category, name, version) in components.items():
            path = OUTPUT / f'[{category}]{name}-{version}-universal.jar'
            raw = path.read_bytes()
            outer = contents(raw)
            fabric_metadata = json.loads(outer['fabric.mod.json'])
            embedded_fabric = contents(outer[f'META-INF/jars/{component}-fabric.jar'])
            embedded_metadata = json.loads(embedded_fabric['fabric.mod.json'])
            if fabric_metadata['depends'].get(embedded_metadata['id']) != '=' + embedded_metadata['version']:
                raise ValueError('Bundle does not require its nested Fabric implementation: ' + component)
            digest = hashlib.sha256(raw).hexdigest()
            report[component] = {'file': str(path), 'sha256': digest}
            libraries = json.loads(outer['META-INF/jarjar/metadata.json'])['jars']
            candidates = [('outer', raw)] + [(row['path'], outer[row['path']]) for row in libraries]
            for number, (label, payload) in enumerate(candidates):
                classes = contents(payload)
                module = stage / f'{component}-{number}.jar'
                module.write_bytes(payload)
                modules.append(module)
                for entry, data in classes.items():
                    if entry.endswith('.mixins.json') and component == 'images':
                        config = json.loads(data)
                        namespace = config.get('package', '')
                        if 'top.luotiany1.mcqq.images.forge112.McqqImagesForge'.startswith(namespace + '.'):
                            raise ValueError('Mixin package excludes the ordinary image entrypoint: ' + entry)
                    if not entry.endswith('.class'):
                        continue
                    if number == 0 and int.from_bytes(data[6:8], 'big') != 52:
                        raise ValueError('Legacy scanner cannot read ' + entry)
                    package = entry.rsplit('/', 1)[0]
                    owner = (component, label)
                    previous = packages.setdefault(package, owner)
                    if previous != owner:
                        raise ValueError(f'Split package {package}: {previous} / {owner}')
            if component == 'master':
                fabric = contents(outer['META-INF/jars/master-fabric.jar'])
                sdk_versions = {}
                for game in ('26.2', '26.3', '26.4', '26.4.1'):
                    sdk = contents(fabric[f'META-INF/jars/mastergal-client-sdk-fabric-{game}.jar'])
                    metadata = json.loads(sdk['fabric.mod.json'])
                    if metadata['version'] != '0.1.12':
                        raise ValueError('Stale SDK for ' + game)
                    sdk_versions[game] = metadata['version']
                report[component]['fabric_sdk_versions'] = sdk_versions
                vanilla = contents(outer['crossplaymaster/vanilla-modern.jar'])
                legacy = contents(vanilla['META-INF/vanillamaster/java8.jar'])
                native = [name for name in vanilla if name.endswith('.dll')]
                legacy_native = [name for name in legacy if name.endswith('.dll')]
                if not any('MCRawInput-0.3.2' in name for name in legacy_native):
                    raise ValueError('Missing RawInput 0.3.2')
                report[component]['vanilla_native'] = native
                report[component]['legacy_native'] = legacy_native
        subprocess.run([str(JDK / 'bin/java'), '--module-path', os.pathsep.join(map(str, modules)),
                        '--add-modules', 'ALL-MODULE-PATH', '--validate-modules'], check=True)
    report['checks'] = ['Three bundles together: no split packages; JPMS resolution passed',
                        'All loose classes Java 8', 'Fabric SDK 0.1.12 on all four modern targets',
                        'Vanilla Java 8 payload includes RawInput 0.3.2']
    (OUTPUT / 'verification.json').write_text(json.dumps(report, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
    print(json.dumps(report, indent=2, ensure_ascii=False))


if __name__ == '__main__':
    main()
