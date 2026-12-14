/* Author at 3x GUI scale, rasterize the whole sheet and extract exact control rectangles.
   node artwork/scene.cjs, after python artwork/build.py. Requires sharp. */
const fs = require('node:fs'), path=require('node:path'), sharp=require('sharp')
const dst=path.join(__dirname,'../build/art')
const read=f=>fs.readFileSync(path.join(dst,f),'utf8')
const write=(f,x)=>fs.writeFileSync(path.join(dst,f),x)
let seed=27
const rand=()=> (seed=(seed*16807)%2147483647)/2147483647
const points=Array.from({length:97},()=>[Math.round(rand()*1140),Math.round(rand()*160),rand()])
const stars=points.map(([x,y,r])=>'<circle cx="'+x+'" cy="'+y+'" r="'+(r*1.6+.5)+'" fill="#dcf9ff" opacity="'+(.28+.72*r)+'"/>').join('')
const tree=(x,y,s)=>'<path transform="translate('+x+' '+y+') scale('+s+')" d="M0 0 V-18 L-15 -15 -6 -30 -13 -28 -3 -46 -8 -44 1 -64 11 -44 6 -46 16 -28 9 -30 18 -15 3 -18 3 0Z" fill="#0b1e3c"/>'
const forest=Array.from({length:24},(_,i)=>tree(i<12?i*15:1140-(i-12)*12,167,rand()*.8+.6)).join('')
const defs=`<defs>
<linearGradient id="sky" x2="0" y2="1"><stop stop-color="#101e49"/><stop offset=".62" stop-color="#305392"/><stop offset="1" stop-color="#e3a7aa"/></linearGradient>
<linearGradient id="shade"><stop stop-color="#101932" stop-opacity="0"/><stop offset=".37" stop-color="#0c1c3c" stop-opacity=".83"/><stop offset=".63" stop-color="#0c1c3c" stop-opacity=".83"/><stop offset="1" stop-color="#101932" stop-opacity="0"/></linearGradient>
<linearGradient id="aurora" x2="0" y2="1"><stop stop-color="#5dffe2" stop-opacity="0"/><stop offset="1" stop-color="#5dffe2" stop-opacity=".65"/></linearGradient>
<radialGradient id="glow"><stop stop-color="#fff2ab" stop-opacity=".7"/><stop offset="1" stop-color="#ffffdd" stop-opacity="0"/></radialGradient>
<linearGradient id="frame" x2=".85" y2="1"><stop stop-color="#214460"/><stop offset=".5" stop-color="#10243f"/><stop offset="1" stop-color="#0b162e"/></linearGradient>
<linearGradient id="tile" x2=".38" y2="1"><stop stop-color="#254665"/><stop offset="1" stop-color="#182e4b"/></linearGradient>
<linearGradient id="active" x2="1" y2=".48"><stop stop-color="#1c645f"/><stop offset="1" stop-color="#183a50"/></linearGradient>
<pattern id="grid" width="44" height="44" patternUnits="userSpaceOnUse"><path d="M0 0h44v44" stroke="#abd4e9" stroke-opacity=".05" stroke-width="2" fill="none"/></pattern>
<clipPath id="clip"><rect width="1140" height="160" rx="20"/></clipPath>
</defs>`
const sky=`<g clip-path="url(#clip)"><rect width="1140" height="160" fill="url(#sky)"/>${stars}
<path d="M-6 90Q149 120 286 48T640 -10H-6Z" fill="url(#aurora)"/>
<path d="M-6 80 Q127 126 236 73T500 11" stroke="#99ffee" stroke-opacity=".37" fill="none" stroke-width="2"/>
<path d="M640 -8Q938 99 1156 28V-8Z" fill="url(#aurora)" opacity=".5"/>
<circle cx="992" cy="60" r="84" fill="url(#glow)"/><circle cx="992" cy="60" r="33" fill="#fff4ca"/>
<path d="M95 88 171 38 226 86 300 62 440 111 526 118 787 90 901 51 986 115 1068 65 1140 84V160H0Z" fill="#566b9b"/>
<path d="m136 62 35-24 35 30-29-12-7 6-6-10z M857 67 901 51 937 79 898 64 885 70 884 63Z" fill="#badbea"/>
<path d="M0 75 95 114 166 93 215 122 332 95 432 137 719 129 803 118 861 91 946 123 1069 86 1140 94 V160H0Z" fill="#23446e"/>
<path d="M0 150 172 118 276 147 501 130 661 145 817 121 950 138 1140 99 V160H0Z" fill="#152b50"/>
<path d="M928 104h43v27h-43z M923 104l27-21 28 21z M962 87v14h6V87z" fill="#10233f"/>
<path d="M934 109h8v9h-8z M955 109h8v9h-8z" fill="#ffd897"/>
<path d="M962 84Q950 74 961 70T953 56" stroke="#b4eaff" opacity=".4" fill="none" stroke-width="3"/>
<path d="M210 51l64-28-21 41-14-12-10 9-1-11Z" fill="#fff8dd"/><path d="m228 50 46-27-35 29-10 9Z" fill="#62e5e2"/>
<path d="M221 58Q123 114 76 52T165 43" fill="none" stroke="#e7fafe" stroke-width="2" stroke-dasharray="6 7"/>
${forest}<rect width="1140" height="160" fill="url(#shade)"/>
<path d="M399 135H547 M593 135H741" stroke="#87c6d2" opacity=".6" stroke-width="2"/>
<path d="m570 127 8 8-8 8-8-8Z" fill="#6ef5db"/></g>`
const panel=`<rect x="2" y="2" width="1148" height="674" rx="25" fill="url(#frame)" stroke="#6089a6" stroke-width="4"/>
<rect x="7" y="7" width="1138" height="663" rx="22" fill="url(#grid)"/><path d="M493 663H659" stroke="#52768b" stroke-width="4" stroke-linecap="round"/>`
const card=hot=>`<rect x="2" y="2" width="350" height="128" rx="18" fill="url(#${hot?'active':'tile'})" stroke="${hot?'#6df4d5':'#40607c'}" stroke-width="4"/>
<path d="M21 6H330" stroke="white" stroke-opacity=".12" stroke-width="3" stroke-linecap="round"/>
<path d="M284 128 353 59V90L315 128Z M324 128 353 99V116L341 128Z" fill="#8cd8ef" opacity=".05"/>
<path d="m321 57 8 9-8 9" fill="none" stroke="${hot?'#83f5d2':'#567c96'}" stroke-width="4" stroke-linecap="round"/>`
const parts={panel:[0,0,1152,678,panel],banner:[0,680,1140,160,sky],card:[0,844,354,132,card(false)],hover:[360,844,354,132,card(true)]}
const names=fs.readdirSync(dst).filter(f=>f.endsWith('.svg')&&!['sheet.svg','preview.svg'].includes(f)).sort()
names.forEach((f,i)=>{let data=read(f).replace('<svg ','<svg x="0" y="0" ');parts[f.slice(0,-4)]=[i%10*100,980+Math.floor(i/10)*100,96,96,data]})
const doc=(w,h,body)=>`<svg xmlns="http://www.w3.org/2000/svg" width="${w}" height="${h}" viewBox="0 0 ${w} ${h}">${defs}${body}</svg>`
const sheet=doc(1152,980+Math.ceil(names.length/10)*100,Object.values(parts).map(([x,y,w,h,shape])=>`<g transform="translate(${x} ${y})">${shape}</g>`).join(''))
write('sheet.svg',sheet)
const controls=[['server','切换服务器'],['home','返回出生点'],['mail','我的邮箱'],['travel','传送与家'],['pet','狐狸伙伴'],['water','饮水状态'],['combat','战斗模式 · 触屏'],['settings','显示设置'],['close','关闭']]
const text=(x,y,size,str,color)=>`<text x="${x}" y="${y}" font-family="Microsoft YaHei" font-size="${size}" fill="${color}" text-anchor="middle">${str}</text>`
const preview=doc(1152,678,panel+'<g transform="translate(6 6)">'+sky+'</g>'+text(576,67,36,'Friends SMP · 主菜单','#fff')+text(576,112,23,'选择服务或打开本服功能','#c5deef')+controls.map(([key,label],i)=>`<g transform="translate(${27+i%3*372} ${186+Math.floor(i/3)*151})">${card(i===2)}<g transform="translate(20 27) scale(.8)">${parts[key][4]}</g>${text(203,76,label.length>7?24:28,label,'#effaff')}</g>`).join(''))
write('preview.svg',preview)
write('layout.json',JSON.stringify(Object.fromEntries(Object.entries(parts).map(([k,v])=>[k,v.slice(0,4)])),null,2))
write('design.html','<!doctype html><meta charset="utf-8"><title>Friends SMP</title><style>body{margin:5vw;background:#071225}svg{width:100%;height:auto}svg svg{width:96px;height:96px}</style>'+preview+sheet)
;(async()=>{
 const png=await sharp(Buffer.from(sheet)).png().toBuffer()
 write('sheet.png',png)
 for(const [k,[left,top,width,height]] of Object.entries(parts))await sharp(png).extract({left,top,width,height}).png().toFile(path.join(dst,k+'.png'))
 await sharp(Buffer.from(preview)).png().toFile(path.join(dst,'preview.png'))
})().catch(e=>{console.error(e);process.exitCode=1})
