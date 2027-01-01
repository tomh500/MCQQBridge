import sys, zipfile, hashlib, json
from pathlib import Path
base, adapter, out, old, new, name, prefix = sys.argv[1:]
out=Path(out)
def read(path):
    with zipfile.ZipFile(path) as jar:
        assert jar.testzip() is None
        return {n:jar.read(n) for n in jar.namelist() if not n.endswith('/')}
entries=read(base)
new_classes={k:v for k,v in read(adapter).items() if k.endswith('.class')}
assert new_classes and not set(entries).intersection(new_classes)
for k,v in list(entries.items()):
    if k.endswith('.class'):
        entries[k]=v.replace(b'\x01\x00'+bytes([len(old)])+old.encode(),b'\x01\x00'+bytes([len(new)])+new.encode())
    elif k in ('mcmod.info','META-INF/mods.toml'):
        entries[k]=v.replace(old.encode(),new.encode())
entries.update(new_classes)
assert all(int.from_bytes(v[6:8],'big')==52 for k,v in entries.items() if k.endswith('.class'))
def write(path, data):
    with zipfile.ZipFile(path,'w',zipfile.ZIP_DEFLATED) as jar:
        for k,v in sorted(data.items()): jar.writestr(k,v)
    assert read(path)==data
    print(path.name,hashlib.sha256(path.read_bytes()).hexdigest())
write(out / (name+'-universal.jar'),entries)
shared = ('VoicePacket','VoiceSettings','VoiceAudio','SoundDevice','ImaAdpcm')
standalone={k:v for k,v in entries.items() if k.startswith(prefix) or k in new_classes or k in ('LICENSE','NOTICE','mcmod.info','META-INF/MANIFEST.MF','pack.mcmeta') or k.startswith('assets/') or (k.startswith('top/luotiany1/galvoice/') and k.split('/')[-1].split('$')[0].split('.')[0] in shared)}
if 'mcmod.info' in standalone:
    metadata=json.loads(standalone['mcmod.info'])
    metadata[0]['mcversion']='1.7.10'
    standalone['mcmod.info']=json.dumps(metadata,ensure_ascii=False,indent=2).encode()
write(out/(name+'-1.7.10.jar'),standalone)
