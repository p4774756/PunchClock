import json,re
pts=json.load(open('girl-points-v2.json'))
D=json.load(open('../meridians.json'))
ORDER=['LU','LI','ST','SP','HT','SI','BL','KI','PC','TE','GB','LR','GV','CV','EX']
def num(c):
  m=re.search(r'(\d+)',c); return int(m.group(1)) if m else 0
pts.sort(key=lambda p:(ORDER.index(p['meridianId']),num(p['code'])))
NAME={'LU':'手太陰肺經','LI':'手陽明大腸經','ST':'足陽明胃經','SP':'足太陰脾經','HT':'手少陰心經','SI':'手太陽小腸經','BL':'足太陽膀胱經','KI':'足少陰腎經','PC':'手厥陰心包經','TE':'手少陽三焦經','GB':'足少陽膽經','LR':'足厥陰肝經','GV':'督脈','CV':'任脈'}
SHORT={m['key']:m['name'] for m in D['meridians']}; SHORT['GV']='督脈'
DIR={m['key']:m['direction'] for m in D['meridians']}; DIR['GV']='長強↔齦交（沿背正中線上行）'
COL={'LU':'#9dc7e8','LI':'#4e8fd1','ST':'#e8c04e','SP':'#e59a3c','HT':'#d14e4e','SI':'#e87fa0','BL':'#3d6ed1','KI':'#5b4ec9','PC':'#c94e8c','TE':'#4ec9b8','GB':'#6bbf4e','LR':'#8cbf6b','GV':'#e8e04e','CV':'#e87f4e'}
have={p['code'] for p in pts}
def seq(mid,nums): return [f'{mid}{n}' for n in nums if f'{mid}{n}' in have]
PATHS={
 'LU':[seq('LU',[1,2,5,6,7,9,10,11])],
 'LI':[seq('LI',[1,4,5,10,11,14,15,17,18,20])],
 'ST':[seq('ST',[1,2,3,4,6,7]),seq('ST',[4,9,10,11,12,17,18,25,35,36,38,40,41,44,45])],
 'SP':[seq('SP',[1,4,5,6,9,10,12,15,18])],
 'HT':[seq('HT',[3,7,8,9])],
 'SI':[seq('SI',[1,5,6,8,9,10,11,13,14,15,18,19])],
 'BL':[seq('BL',[1,2,7,10,11,12,13,14,15,16,17,18,19,20,21,22,23,28,30,34,36,37,40,55,56,57,58,60,67]),seq('BL',[43,52,53,54])],
 'KI':[seq('KI',[1,3,7,9,10,16,23])],
 'PC':[seq('PC',[1,3,6,7,8,9])],
 'TE':[seq('TE',[1,4,5,10,14,17,21,23])],
 'GB':[seq('GB',[1,2,14,20,21,26,30,31,34,37,39,40,44])],
 'LR':[seq('LR',[1,3,4,8,14])],
 'GV':[seq('GV',[2,3,4,8,11,14,15,16,20,23,24,26])],
 'CV':[seq('CV',[3,4,6,8,9,10,12,13,14,15,17,22,23,24])],
}
# 每條路徑都要把該經絡的穴全部包到
for mid,segs in PATHS.items():
  allc={p['code'] for p in pts if p['meridianId']==mid}; inp={c for s in segs for c in s}
  assert allc==inp,(mid,allc-inp,inp-allc)
mers=[dict(id=k,name=NAME[k],short=SHORT[k],direction=DIR[k],color=COL[k],paths=PATHS[k]) for k in ORDER if k!='EX']
rows=',\n'.join('  '+json.dumps({k:p[k] for k in ['code','meridianId','name','zhuyin','meridian','group','loc','fx','source','pts']},ensure_ascii=False,separators=(',',':')) for p in pts)
js=f'''/**
 * OKI-236／#968：二樓經絡模特的穴位資料（自動產生，勿手改；產生器 bake/points2.py＋genjs.py）。
 * 來源優先順序：講義（十二經絡＋任脈，source='handout'）＞ 舊研習室資料（督脈、背俞等，source='old'）＞
 * 標準取穴補點（三焦經講義缺頁，source='standard'）。
 * 座標是烘焙後模型（meridian-girl）的模型座標：[x, y, z, nx, ny, nz]；左右對稱穴兩側各一筆。
 * 只顯示繁中與注音（台灣讀音），不放拼音。
 */
export const ACUPOINT_DATA = [
{rows}
];

/** 預設顯示的穴位（全部；之後要縮減或加新穴，改這份清單即可）。 */
export const ACUPOINT_DEFAULT_CODES = {json.dumps([p['code'] for p in pts],ensure_ascii=False)};

/**
 * 十二經絡＋任督二脈。paths 是走向連線的穴位順序（一條經可分段，例如膀胱經背部第二側線）。
 * 經外奇穴的 meridianId 是 'EX'，不屬於任何一條經絡。
 */
export const ACUPOINT_MERIDIANS = {json.dumps(mers,ensure_ascii=False,indent=2)};
'''
tail=open('../src/private-team-2f-acupoints.js').read()
i=tail.index('/** 某條經絡的穴位')
funcs=tail[i:]
j=funcs.find('/** 同一條經絡、同一側')
if j>=0: raise SystemExit('old template')
open('../src/private-team-2f-acupoints.js','w').write(js+'\n'+funcs)
print(len(pts))
