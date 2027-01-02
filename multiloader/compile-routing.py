from pathlib import Path
import subprocess

ROOT = Path(__file__).resolve().parent
CACHE = Path.home() / '.gradle/caches/modules-2/files-2.1'


def compile_plugin():
    jars = []
    for group, artifact, version in [('org.spongepowered', 'mixin', '0.8.5'), ('org.ow2.asm', 'asm', '9.9.1'), ('org.ow2.asm', 'asm-tree', '9.9.1')]:
        files = list((CACHE / group / artifact / version).rglob(artifact + '-' + version + '.jar'))
        if len(files) != 1:
            raise ValueError('Missing exact cached dependency: ' + artifact)
        jars += files
    output = ROOT / 'routing/build/classes'
    output.mkdir(parents=True, exist_ok=True)
    subprocess.run(['C:/Program Files/Java/jdk1.8.0_202/bin/javac.exe', '-source', '8', '-target', '8', '-proc:none', '-encoding', 'UTF-8',
                    '-cp', ';'.join(map(str, jars)), '-d', str(output), str(ROOT / 'routing/VersionMixinPlugin.java')], check=True)
    return output / 'top/luotiany1/mcqq/images/routing/VersionMixinPlugin.class'


if __name__ == '__main__':
    print(compile_plugin())
