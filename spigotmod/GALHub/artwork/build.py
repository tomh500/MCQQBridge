"""Render the same authored vectors for both resource-pack layouts and the HTML gallery."""
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED
import json, subprocess
root=Path(__file__).parent
out=root.parent/'build/art'
out.mkdir(exist_ok=True,parents=True)
# Strokes use a 64-unit viewBox. Each mark has a distinct silhouette at 20 logical pixels.
icons={
'server':('群组服',0,'M12 21 32 11 52 21 32 32Z M12 31 32 42 52 31 M12 41 32 52 52 41','M32 11 52 21 32 32 12 21Z'),
'mail':('我的邮箱',1,'M12 20H52V48H12Z M12 20 32 35 52 20 M12 48 25 33 M52 48 39 33','M12 20H52L32 35Z'),
'travel':('传送与家',2,'M32 11A21 21 0 1 1 31.9 11 M42 21 36 36 21 43 28 27Z','M42 21 36 36 28 27Z'),
'game':('小游戏',3,'M20 19H44Q50 19 52 32L54 43Q54 51 46 46L39 39H25L18 46Q10 51 10 43L12 32Q14 19 20 19Z M18 29H28M23 24V34 M40 31H40.5 M46 26H46.5',''),
'pet':('狐狸伙伴',4,'M13 13 26 22H38L51 13 49 36 32 51 15 36Z M16 35 26 37 32 44 38 37 48 35 M24 31H25 M39 31H40','M13 13 26 22 17 26Z M51 13 38 22 47 26Z'),
'water':('饮水状态',2,'M32 10Q50 31 48 38A16 16 0 0 1 16 38Q14 31 32 10Z M24 36Q23 42 30 45','M17 35 Q24 29 32 34T47 35Q49 51 32 53Q15 51 17 35'),
'settings':('显示设置',0,'M13 19H24M34 19H51 M13 32H34M44 32H51 M13 45H21M31 45H51 M24 19A5 5 0 1 0 34 19A5 5 0 1 0 24 19 M34 32A5 5 0 1 0 44 32A5 5 0 1 0 34 32 M21 45A5 5 0 1 0 31 45A5 5 0 1 0 21 45',''),
'close':('关闭',5,'M20 20 44 44 M44 20 20 44',''),
'back':('返回',2,'M29 16 13 32 29 48 M14 32H51',''),
'next':('下一页',2,'M35 16 51 32 35 48 M50 32H13',''),
'player':('选择玩家',3,'M22 23A10 10 0 1 1 42 23A10 10 0 1 1 22 23 M14 49Q15 36 32 36Q49 36 50 49Z','M14 49Q15 36 32 36Q49 36 50 49Z'),
'home':('返回出生点',1,'M11 30 32 12 53 30 M17 26V49H27V36H37V49H47V26','M32 12 47 26H17Z'),
'write':('写信',1,'M15 38 40 13 50 23 25 48 12 51Z M34 19 44 29 M15 38 25 48 M34 50H51','M40 13 50 23 44 29 34 19Z'),
'delete':('删除',5,'M13 19H51 M25 18V12H39V18 M18 20 21 50H43L46 20 M28 27V42M36 27V42',''),
'check':('确认',0,'M13 33 26 46 51 19',''),
'search':('查找',2,'M13 27A15 15 0 1 1 43 27A15 15 0 1 1 13 27 M39 39 51 51 M21 26Q22 21 27 20',''),
'device':('我的设备',0,'M23 11H41Q45 11 45 15V49Q45 53 41 53H23Q19 53 19 49V15Q19 11 23 11Z M29 17H35 M30 46H34','M23 23H41V40H23Z'),
'combat':('战斗模式',5,'M32 11 49 17V30Q49 43 32 53Q15 43 15 30V17Z M32 12V51 M23 26 32 35 41 26','M32 11 49 17V30Q49 43 32 53Z'),
'chat':('击杀广播',3,'M13 16H51V43H31L20 51V43H13Z M22 27H42 M22 34H35',''),
'mods':('模组玩法',2,'M12 20 32 10 52 20V44L32 54 12 44Z M12 20 32 30 52 20 M32 30V54 M22 15 42 25V34','M12 20 32 30V54L12 44Z'),
'filter':('过滤与净化',0,'M11 15H53L37 34V46L27 52V34Z M19 24H45','M19 24H45L37 34H27Z'),
'canteen':('取水与容器',1,'M26 11H38V19Q47 22 48 32V46Q48 53 40 53H24Q16 53 16 46V32Q17 22 26 19Z M24 11H40 M17 33Q24 28 32 33T47 33','M17 33Q24 28 32 33T47 33V45Q47 52 40 52H24Q17 52 17 45Z'),
'pack':('资源包',3,'M12 34V48H52V34 M32 10V38 M20 26 32 38 44 26 M42 42H46','M20 26 32 38 44 26Z'),
'orbit':('星系探索',2,'M16 32A16 16 0 1 0 48 32A16 16 0 1 0 16 32 M17 28C-13 56 35 41 51 25Q63 13 44 19 M41 13V7 M38 10H44','M20 42Q35 40 48 27Q51 49 28 48Z'),
'rocket':('航行终端',1,'M21 36Q30 13 52 12Q51 34 28 43Z M24 29 17 29 10 37 21 36 M35 40 35 47 27 54 28 43 M34 25A5 5 0 1 0 44 25A5 5 0 1 0 34 25 M18 41 11 48 M23 46 17 52','M21 36 24 29 35 40 28 43Z'),
'helmet':('穿戴装备',0,'M13 34V29A19 19 0 0 1 51 29V34Q51 46 42 48H22Q13 46 13 34Z M18 31Q18 22 26 22H38Q46 22 46 31V34Q46 40 38 40H26Q18 40 18 34Z M24 30 28 27 M22 49V53H42V49 M12 28H9V38H13 M52 28H55V38H51','M18 31Q18 22 26 22H38Q46 22 46 31V34Q46 40 38 40H26Q18 40 18 34Z'),
'oxygen':('检查氧气',3,'M14 27Q14 19 23 19H27Q36 19 36 27V48Q36 53 31 53H19Q14 53 14 48Z M21 18V12H29V18 M19 11H31 M14 31H36 M14 42H36 M29 14Q48 10 48 28 M41 35A7 7 0 1 1 55 35A7 7 0 1 1 41 35 M48 35 50 32','M14 31H36V42H14Z'),
'star':('收藏',1,'M32 10 38 25 54 26 42 37 45 52 32 44 19 52 22 37 10 26 26 25Z','M32 10 38 25 54 26 42 37 45 52 32 44Z')}
palette=[('#5ef3ce','#166159'),('#ffdc80','#86502d'),('#79dfff','#21599c'),('#ccafff','#64429b'),('#ffb16d','#993e36'),('#ff899e','#873054')]
def svg(key):
 title,c,mark,shape=icons[key]
 ink,bg=palette[c]
 return f"""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64" width="96" height="96">
<title>{title}</title>
<defs><linearGradient id="tone-{key}" x2="0.35" y2="1"><stop stop-color="{bg}"/><stop offset="1" stop-color="#11223d"/></linearGradient></defs>
<rect x="2" y="2" width="60" height="60" rx="16" fill="url(#tone-{key})" stroke="{ink}" stroke-opacity=".55" stroke-width="2"/>
<path d="M11 11Q15 7 22 7H38" stroke="white" stroke-opacity=".25" fill="none" stroke-width="2"/>
<path fill="{ink}" fill-opacity=".65" d="{shape or 'M0 0'}"/>
<path d="{mark}" fill="none" stroke="{ink}" stroke-width="4.1" stroke-linejoin="round" stroke-linecap="round"/>
</svg>"""
def build():
 for key in icons:
  data=svg(key)
  (out/(key+'.svg')).write_text(data,encoding='utf8')

 html='''<!doctype html><html lang="zh"><meta charset="utf-8"><title>Gal SMP · 图标</title><style>body{background:#091628;color:#f2f7ff;font:16px system-ui;margin:8vw}main{display:grid;grid-template-columns:repeat(auto-fit,minmax(190px,1fr));gap:14px}button{display:flex;align-items:center;gap:16px;background:#1a3050;color:inherit;border:1px solid #355373;border-radius:10px;padding:15px;font:inherit}button:hover,button:focus{border-color:#56e0c4;background:#18434c}svg{width:42px;height:42px}h1{font-weight:600}</style><h1>Gal SMP · 菜单图标</h1><main>'''
 (out/'index.html').write_text(html+''.join(f'<button>{svg(k)}{v[0]}</button>' for k,v in icons.items())+'</main></html>',encoding='utf8')
 subprocess.run(['node',str(root/'scene.cjs')],check=True)
 for edition in ['java','bedrock']:
  with ZipFile(out/('GALHub-'+edition+('.zip' if edition=='java' else '.mcpack')),'w',ZIP_DEFLATED) as z:
   if edition=='java':
    z.writestr('pack.mcmeta',json.dumps({'pack':{'pack_format':3,'min_format':[3,0],'max_format':[97,1],'supported_formats':[3,97],'description':'Gal SMP · GALHub'}}))
   else:
    z.writestr('manifest.json',json.dumps({'format_version':2,'header':{'name':'Gal SMP · GALHub','description':'Menu artwork','uuid':'6197e1a7-fb35-466d-a5dd-d32ff9ea7700','version':[0,1,5],'min_engine_version':[1,21,0]},'modules':[{'type':'resources','uuid':'f3c9b258-46a3-4430-aa73-f0534afccaf7','version':[0,1,5]}]}))
   for key in [*icons,'panel','card','hover','banner']:
    z.write(out/(key+'.png'),('assets/minecraft/' if edition=='java' else '')+'textures/ui/galhub/'+key+'.png')
if __name__=='__main__':build()
