"""Surgical navigation configuration migration; retains unrelated runtime settings."""
import argparse, pathlib, re, shutil

def disable_compass(text):
    lines=text.splitlines(keepends=True)
    for i,line in enumerate(lines):
        if line.strip()!='open-with-item:':continue
        indent=len(line)-len(line.lstrip());end=i+1
        while end<len(lines):
            part=lines[end]
            if part.strip() and not part.lstrip().startswith('#') and len(part)-len(part.lstrip())<=indent:break
            end+=1
        if not any(re.search(r'material:\s*[\"\x27]?compass\b',p,re.I) for p in lines[i+1:end]):continue
        for j in range(i+1,end):
            lines[j]=re.sub(r'((?:left|right)-click:\s*)true\b',r'\1false',lines[j],flags=re.I)
    return ''.join(lines)

def lobby_compass(text):
    lines=text.splitlines(keepends=True)
    for i,line in enumerate(lines):
        if line.rstrip()!='navigation:':continue
        end=i+1
        while end<len(lines) and (not lines[end].strip() or lines[end][0].isspace() or lines[end].lstrip().startswith('#')):end+=1
        for j in range(i+1,end):
            if re.match(r'\s+compass-menu:',lines[j]):
                lines[j]=re.sub(r'(compass-menu:\s*)(?:true|false)',r'\1true',lines[j]);return ''.join(lines)
        lines.insert(i+1,'  compass-menu: true\n');return ''.join(lines)
    return text.rstrip()+'\nnavigation:\n  compass-menu: true\n'

def bedwars(text):
    lines=text.splitlines(keepends=True);in_lobby=False;item=None;item_indent=0
    for i,line in enumerate(lines):
        stripped=line.strip();indent=len(line)-len(line.lstrip())
        if stripped=='lobby-items:':in_lobby=True;lobby_indent=indent;continue
        if not in_lobby or not stripped or stripped.startswith('#'):continue
        if indent<=lobby_indent:in_lobby=False;continue
        if stripped in ('game-selector:','arena-selector:'):item=stripped[:-1];item_indent=indent;continue
        if item and indent<=item_indent:item=None
        if item and stripped.startswith('command:'):
            target='galhub:cd' if item=='game-selector' else 'galhub:cd bedwars'
            lines[i]=' '*indent+'command: '+target+'\n'
    return ''.join(lines)

def deluxe_commands(text):
    allowed={'game','bwscp','bwscp1','bwsign','bwquests','bwplay-solo','bwplay-doubles','bwplay-3v3v3v3','bwplay-4v4v4v4','bwplay-4v4'}
    lines=text.splitlines(keepends=True)
    for i,line in enumerate(lines):
        if not re.match(r'^\s*open_command:',line):continue
        tail=line.split(':',1)[1].strip().strip('\"\x27')
        end=i+1;aliases=[]
        if tail:aliases=[tail]
        else:
            while end<len(lines) and (not lines[end].strip() or lines[end].lstrip().startswith('-')):
                if lines[end].strip():aliases.append(lines[end].strip()[1:].strip().strip('\"\x27'))
                end+=1
        if aliases and all(a.lower() in allowed for a in aliases):
            prefix=line[:len(line)-len(line.lstrip())]
            lines[i:end]=[prefix+'open_command: []\n']
        break
    return ''.join(lines)

def migrate(root,backup):
    root=pathlib.Path(root);backup=pathlib.Path(backup);changed=[]
    candidates=[]
    for server in ('lobby','survival','bw','minigames'):
        folder=root/'server'/server/'plugins'
        for path in (folder/'ChestCommands/menu').glob('*.yml'):candidates.append((path,disable_compass))
        if server=='lobby':candidates.append((folder/'GALHub/config.yml',lobby_compass))
        if server=='bw':candidates.append((folder/'BedWars1058/config.yml',bedwars))
        if server=='bw':
            for path in (folder/'DeluxeMenus/gui_menus').glob('*.yml'):candidates.append((path,deluxe_commands))
    for path,patch in candidates:
        if not path.is_file():continue
        old=path.read_text(encoding='utf-8-sig');new=patch(old)
        if new==old:continue
        saved=backup/path.relative_to(root);saved.parent.mkdir(parents=True,exist_ok=True)
        if saved.exists():raise RuntimeError('Backup exists: '+str(saved))
        shutil.copyfile(path,saved);path.write_text(new,encoding='utf-8');changed.append(str(path.relative_to(root)))
    return changed

if __name__=='__main__':
    parser=argparse.ArgumentParser();parser.add_argument('--root',required=True);parser.add_argument('--backup',required=True)
    args=parser.parse_args();print('\n'.join(migrate(args.root,args.backup)))
