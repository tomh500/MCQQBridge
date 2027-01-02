"""Gal SMP pack composer. No network listener or credentials."""
import hashlib, json, os, subprocess, sys, tempfile, zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[4]
MOD = Path(__file__).resolve().parents[2] / 'spigotmod'
PUBLIC = ROOT/'resource-packs'
STATE = ROOT/'resource-pack-sources/requests.json'
INDEX = ROOT/'proxy/plugins/BungeeMaster/pack-index.properties'
legacy_index = ROOT/'proxy/plugins/BungeeMasterGAL/pack-index.properties'
if not INDEX.exists() and legacy_index.exists():
    INDEX = legacy_index
MASTER = ROOT/'_work/topology-master/build/Release/luo-master.exe'
MODES = {'all':'全部 Java', 'modern':'现代 Java · 776+', 'classic':'经典 Java · <776'}
HUB = MOD/'GALHub/build/art/GALHub-java.zip'
LOCAL = ROOT/'resource-pack-sources/modern-input.json'
INPUT = json.loads(LOCAL.read_bytes()) if LOCAL.is_file() else {}
BUILTIN = [
    ('Gal SMP · 菜单', HUB, 'all'),
    ('Duili · 基础素材', PUBLIC/'crossplay-b2249c5a31559b1e6b90ace15ba365935c05795c.zip', 'modern'),
    ('星系 · 开发中', MOD/INPUT.get('dimensions', 'build/local-0215/shenggala-lunar-java.zip'), 'modern'),
    ('斗地主 · 牌面', MOD/'GALDoudizhu/build/ddz.zip', 'all'),
    ('饮水生存', MOD/'GALThirst/build/GALThirst-reference-local-resource-pack.zip', 'modern')]


def atomic(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(dir=path.parent, delete=False) as f:
        tmp = Path(f.name)
        f.write(data)
    try:
        tmp.replace(path)
    finally:
        tmp.unlink(missing_ok=True)


def request_paths():
    for plugins in sorted(ROOT.glob('server/*/plugins')):
        master = plugins/'SpigotMaster'
        if not master.is_dir():
            master = plugins/'SpigotMasterGAL'
        yield from sorted(master.glob('pack-requests/*/*.zip'))


def requests():
    rows = json.loads(STATE.read_bytes()) if STATE.exists() else {}
    for p in request_paths():
        old = str(p).replace(os.sep+'SpigotMaster'+os.sep, os.sep+'SpigotMasterGAL'+os.sep)
        if old != str(p) and old in rows:
            rows.setdefault(str(p), rows.pop(old))
        if p.stem in MODES:
            rows.setdefault(str(p), [p.stem, True])
    return rows


def check_registry_assets(assets, manifest):
    """Follow static model references for modern native IDs, including block items."""
    checked = set()
    visiting = set()

    def resource(identifier, folder, suffix):
        if ':' not in identifier or identifier.startswith('minecraft:'):
            return None
        namespace, name = identifier.split(':', 1)
        path = f'assets/{namespace}/{folder}/{name}.{suffix}'
        if path not in assets:
            raise ValueError(f'{manifest.name} 缺少资源 {path}')
        return path

    def model(identifier):
        path = resource(identifier, 'models', 'json')
        if not path or path in checked:
            return
        if path in visiting:
            raise ValueError(f'模型继承循环 {path}')
        visiting.add(path)
        data = json.loads(assets[path])
        if 'parent' in data:
            model(data['parent'])
        for value in data.get('textures', {}).values():
            if isinstance(value, str) and not value.startswith('#'):
                resource(value, 'textures', 'png')
        visiting.remove(path)
        checked.add(path)

    def references(node):
        if isinstance(node, list):
            for child in node:
                references(child)
        elif isinstance(node, dict):
            for key, child in node.items():
                if key == 'model' and isinstance(child, str):
                    model(child)
                else:
                    references(child)

    for line in manifest.read_text(encoding='ascii').splitlines():
        kind, identifier, carrier = line.split('\t')
        if kind == 'ENTITY':
            continue
        if kind not in ('BLOCK', 'ITEM') or ':' not in identifier or identifier.startswith('minecraft:'):
            raise ValueError(f'注册表条目无效 {line}')
        item = json.loads(assets[resource(identifier, 'items', 'json')])
        if not isinstance(item.get('model'), dict):
            raise ValueError(f'物品缺少模型 {identifier}')
        references(item)
        if kind == 'BLOCK':
            state = json.loads(assets[resource(identifier, 'blockstates', 'json')])
            if not state.get('variants', {}).get('') and not state.get('multipart'):
                raise ValueError(f'方块缺少默认状态 {identifier}')
            references(state)


def compose(mode, rows):
    assets, owners = {}, {}
    sources = [(p, True) for _,p,m in BUILTIN if m in ('all',mode)]
    if mode == 'modern':
        sources.append(sources.pop(0))
    sources += [(Path(p), False) for p,(m,on) in rows.items() if on and m in ('all',mode)]
    total = 0
    for path, core in sources:
        with zipfile.ZipFile(path) as z:
            if len(z.infolist()) > 32000:
                raise ValueError(f'{path.name} 文件过多')
            count = 0
            for entry in z.infolist():
                k = entry.orig_filename
                if entry.is_dir():
                    continue
                if core and path == BUILTIN[1][1] and k != 'pack.mcmeta' and not k.startswith('assets/duilisauce/'):
                    continue
                if k == 'pack.mcmeta' and (not core or k in assets):
                    continue
                if not core and k == 'pack.png':
                    continue
                if (not core and not k.startswith(('assets/', 'licenses/'))) or any(
                        part in ('', '.', '..') for part in k.split('/')) or any(c in k for c in '\\:\0'):
                    raise ValueError(f'{path.name} 路径不允许 · {k}')
                total += entry.file_size
                if total > 256*1024**2 or entry.file_size > 32*1024**2:
                    raise ValueError(f'{path.name} 解压体积超限')
                if k.casefold() in owners:
                    raise ValueError(f'{MODES[mode]} 资源冲突\n{k}\n{owners[k.casefold()]}\n{path}')
                owners[k.casefold()] = path
                assets[k] = z.read(entry)
                count += k.startswith('assets/')
            if not count:
                raise ValueError(f'{path.name} 缺少 assets 资源')
    if mode == 'modern':
        for manifest in INPUT.get('registries', []):
            check_registry_assets(assets, ROOT/manifest)
    meta = json.loads(assets['pack.mcmeta'])
    meta['pack']['description'] = 'Gal SMP · 圣旮旯群组服'
    if mode == 'modern' and 'max_format' in meta['pack']:
        maximum = meta['pack']['max_format']
        maximum = (maximum, 0) if isinstance(maximum, int) else tuple(maximum)
        # Older input packs must not cap the composed pack below the supported clients.
        if maximum < (104, 0):
            meta['pack']['max_format'] = [104, 0]
    assets['pack.mcmeta'] = json.dumps(meta).encode()
    import io
    out = io.BytesIO()
    with zipfile.ZipFile(out,'w') as z:
        for k, data in sorted(assets.items()):
            z.writestr(zipfile.ZipInfo(k), data, compress_type=zipfile.ZIP_DEFLATED)
    return out.getvalue(), len(assets)


def build(rows, write=False):
    result, details = {}, []
    with tempfile.TemporaryDirectory(dir=ROOT) as tmp:
        for mode in ('classic','modern'):
            data, n = compose(mode, rows)
            sha = hashlib.sha1(data).hexdigest()
            p = Path(tmp)/f'crossplay-{sha}.zip'
            p.write_bytes(data)
            result[p] = data
            details.append(f'{MODES[mode]}    {n} 个文件    {len(data)/1048576:.2f} MiB    {sha[:12]}')
        proc = subprocess.run([MASTER,'--pack-index',*result], capture_output=True, text=True)
        if proc.returncode:
            raise ValueError(proc.stderr or 'LuoMaster 校验失败')
        if write:
            for p,data in result.items():
                atomic(PUBLIC/p.name, data)
            atomic(STATE,json.dumps(rows,ensure_ascii=False,indent=2).encode())
            atomic(INDEX,('origin=http://127.0.0.1:18767\n'+proc.stdout).encode())
    return '\n'.join(details)


def studio():
    import tkinter as tk
    from tkinter import filedialog, ttk, messagebox
    win = tk.Tk()
    win.title('Gal SMP   /   资源包工作台')
    win.geometry('940x610')
    win.minsize(820,560)
    win.configure(bg='#f2f6fa')
    style = ttk.Style()
    style.theme_use('clam')
    style.configure('Treeview',rowheight=32,background='white',fieldbackground='white',borderwidth=0)
    style.configure('Treeview.Heading',background='#e0eaf2',padding=7)
    style.configure('TButton',padding=8)
    style.configure('Go.TButton',background='#096a64',foreground='white')
    style.map('Go.TButton',background=[('active','#08504d')])
    tk.Label(win,text='  GAL SMP     /     资源包工作台',font=('Microsoft YaHei UI',18,'bold'),
             bg='#112c42',fg='white',anchor='w',pady=19).pack(fill='x')
    def label(text):
        w=tk.Label(win,text=text,bg='#f2f6fa',fg='#214763',anchor='w',justify='left')
        w.pack(fill='x',padx=22,pady=10)
        return w
    label('Java 自动按协议合并，每次连接请求一次。基岩版由 Geyser 独立分发。双击可启用或停用扩展。')
    rows = requests()
    frame=ttk.Frame(win)
    frame.pack(fill='both',expand=True,padx=22)
    tree=ttk.Treeview(frame,columns=('name','scope','state','source'),show='headings',selectmode='browse')
    for key,title,width in zip(tree['columns'],['资源','投放范围','状态','来源'],[240,160,85,320]):
        tree.heading(key,text=title,anchor='w')
        tree.column(key,width=width)
    scroll=ttk.Scrollbar(frame,orient='vertical',command=tree.yview)
    tree.config(yscrollcommand=scroll.set)
    scroll.pack(side='right',fill='y')
    tree.pack(fill='both',expand=True)
    def refresh():
        tree.delete(*tree.get_children())
        for name,p,m in BUILTIN:
            tree.insert('','end',values=(name,MODES[m],'内置',p.name))
        for path,(m,on) in rows.items():
            p=Path(path)
            tree.insert('','end',iid=path,values=(p.name,MODES[m],'已启用' if on else '已停用',str(p.parent)))
    refresh()
    bar=ttk.Frame(win)
    bar.pack(fill='x',padx=22,pady=10)
    scope=ttk.Combobox(bar,values=list(MODES.values()),state='readonly',width=19)
    scope.current(1)
    scope.pack(side='left',padx=5)
    def rescan():
        for path in request_paths():
            if path.stem in MODES:
                rows.setdefault(str(path),[path.stem,True])
        refresh()
    def add():
        for path in filedialog.askopenfilenames(filetypes=[('Java ZIP','*.zip')]):
            rows[str(Path(path))]=[list(MODES)[scope.current()],True]
        refresh()
    def edit(action):
        key=tree.focus()
        if key not in rows:
            return
        if action=='scope': rows[key][0]=list(MODES)[scope.current()]
        elif action=='remove' and 'pack-requests' not in Path(key).parts: del rows[key]
        else: rows[key][1]=not rows[key][1] if action=='toggle' else False
        refresh()
    tree.bind('<Double-1>',lambda e:edit('toggle'))
    for title,fn in [('添加 ZIP',add),('扫描插件',rescan),('应用范围',lambda:edit('scope')),('启用 / 停用',lambda:edit('toggle')),('移除',lambda:edit('remove'))]:
        ttk.Button(bar,text=title,command=fn).pack(side='left',padx=3)
    info=label('预览会检查资源路径、冲突、文件体积和完整性。\n生成后保存列表并更新开发服清单，代理下次启动时载入。')
    def run(write):
        try:
            info.config(text=build(rows,write)+('\n已保存开发服清单' if write else '\n预览通过，尚未写入'))
        except Exception as exc:
            info.config(text='检查失败，未发布')
            messagebox.showerror('资源包检查',str(exc))
    footer=ttk.Frame(win)
    footer.pack(fill='x',padx=22,pady=14)
    ttk.Button(footer,text='检查并预览',command=lambda:run(False)).pack(side='left')
    ttk.Button(footer,text='生成开发服清单',style='Go.TButton',command=lambda:run(True)).pack(side='right')
    release=ROOT/'一键发布到正式服.bat'
    def publish():
        if not messagebox.askyesno('发布确认','将运行完整发布脚本，包含所有待发布的受管插件和资源包。空服时会重启受影响的服务。继续吗？'):
            return
        try:
            build(rows,True)
            os.startfile(str(release))
        except Exception as exc:
            messagebox.showerror('未启动发布',str(exc))
    if release.is_file() and hasattr(os,'startfile'):
        ttk.Button(footer,text='发布到正式服…',command=publish).pack(side='right',padx=8)
    win.mainloop()


if __name__=='__main__':
    if len(sys.argv)==1:
        studio()
    else:
        print(build(requests(),sys.argv[1:] == ['--build']))
