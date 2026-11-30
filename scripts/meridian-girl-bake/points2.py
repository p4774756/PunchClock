# OKI-236：以講義 meridians.json 為準，合併舊 103 穴並補新穴位置（rest 座標算，左側 -X，再鏡像、pose、snap）。
import json,re,numpy as np
from pypinyin import pinyin, Style
exec(open('points_core.py').read())   # ray/pose/snap/TR/TRL/bones/LOC...
D=json.load(open('../meridians.json'))
oldpts={p['code']:p for p in json.load(open('girl-points.json'))}
AP={p['code']:p for p in json.load(open('../old/atlas-src/tcm-3d/app/anime-points.json'))['points']}
def O(c): v=np.array(AP[c]['position'],float); v[0]=-abs(v[0]); return v
B_=lambda k: np.array(bones[k],float)
def u(v): v=np.array(v,float); return v/np.linalg.norm(v)
X=np.array([1.,0,0]); Y=np.array([0,1.,0]); Z=np.array([0,0,1.])
L=-X; M=X; F=-Z; BK=Z; UP=Y; DN=-Y
# 前臂：手背 +Y、掌側 -Y、橈側(拇指) -Z、尺側 +Z（rest：T 字、掌心朝下）
ELB=B_('J_Bip_L_LowerArm'); WR=B_('J_Bip_L_Hand'); SH=B_('J_Bip_L_UpperArm')
cf=(ELB[0]-WR[0])/12*-1  # 正值
def fore(cun_from_wrist): t=cun_from_wrist/12; return WR+(ELB-WR)*t
cu=0.0219
def upper(cun_above_elbow): return ELB+u(SH-ELB)*cun_above_elbow*cu
# 腿
HIP=B_('J_Bip_L_UpperLeg'); KN=B_('J_Bip_L_LowerLeg'); AN=B_('J_Bip_L_Foot'); TOE=B_('J_Bip_L_ToeBase')
def leg(y):
  if y>=KN[1]: t=(y-KN[1])/(HIP[1]-KN[1]); return KN+(HIP-KN)*t
  t=(y-AN[1])/(KN[1]-AN[1]); return AN+(KN-AN)*t
cl=(0.528-0.088)/16; ct=(0.88-0.528)/19
def fp(name,t): a=B_(name); b=B_(name+'_end') if name.endswith('3') else None; return a if b is None else a+(b-a)*t
# 胸 cun（乳中 4 寸）、頸、背
cc=0.055/4; cb=0.022
S={}  # code -> (target, dir, reach)
# 雲門：鎖骨下窩、前正中線旁開 6 寸；中府：雲門下 1 寸、第 1 肋間（#1122 講義外）
S['LU2']=(np.array([-6*cc, 1.300, -0.04]),u(F+0.30*UP+0.20*L),0.14)
S['LU1']=(np.array([-6*cc, 1.279, -0.055]),u(F+0.15*UP+0.20*L),0.14)
S['LU6']=(fore(12-3),u(DN+0.7*F),0.08)
S['LU7']=(fore(1.5),u(F+0.35*DN),0.08)
S['LU10']=((B_('J_Bip_L_Thumb1')+B_('J_Bip_L_Thumb2'))/2,u(DN+0.6*F),0.04)
th3=B_('J_Bip_L_Thumb3'); the=B_('J_Bip_L_Thumb3_end')
S['LU11']=(th3+(the-th3)*0.55,u(DN+0.6*X*-0+0.3*F),0.03)
i3=B_('J_Bip_L_Index3'); ie=B_('J_Bip_L_Index3_end')
S['LI1']=(i3+(ie-i3)*0.5,u(F+0.6*UP),0.025)
S['LI4']=((B_('J_Bip_L_Thumb2')+B_('J_Bip_L_Index1'))/2*0.6+B_('J_Bip_L_Hand')*0.4,UP,0.04)
S['LI10']=(fore(12-2),u(UP+0.8*F),0.08)
S['LI14']=(upper(7),u(UP+0.5*F),0.08)
ST9=O('ST9'); CV22=O('CV22'); SI19=O('SI19')
S['LI18']=(np.array([ST9[0]*2.0,ST9[1],ST9[2]+0.012]),u(L+0.9*F),0.08)
S['LI17']=(np.array([ST9[0]*2.0,ST9[1]-0.014,ST9[2]+0.014]),u(L+0.9*F),0.08)
S['ST7']=(np.array([SI19[0]+0.004,SI19[1]+0.004,SI19[2]-0.016]),u(L+0.25*F),0.06)
ST11=np.array([ST9[0],CV22[1]+0.004,CV22[2]])
S['ST11']=(ST11,u(F+0.4*UP),0.08)
S['ST10']=((ST9+ST11)/2,u(F+0.2*L),0.08)
ST17=O('ST17')
S['ST18']=(np.array([ST17[0],ST17[1]-0.032,ST17[2]+0.03]),u(F+0.9*DN),0.12)
ST35y=0.497
S['ST36']=(leg(ST35y-3*cl)+np.array([-0.004,0,0]),u(F+0.45*L),0.1)
S['ST38']=(leg(ST35y-8*cl)+np.array([-0.004,0,0]),u(F+0.45*L),0.1)
S['ST40']=(leg(ST35y-8*cl)+np.array([-0.004,0,0]),u(F+1.1*L),0.1)
# 腳：rest 左腳 x∈[-0.093,-0.006]，內側(+X)是大趾
S['ST44']=(np.array([-0.046,0.035,-0.098]),u(UP+0.3*F),0.05)
S['ST45']=(np.array([-0.042,0.03,-0.118]),u(UP+0.6*F),0.05)
S['SP1']=(np.array([-0.024,0.03,-0.11]),u(M+0.3*UP),0.04)
S['SP4']=(np.array([TOE[0]+0.02,0.022,-0.055]),u(M+0.15*DN),0.05)
S['SP6']=(leg(0.088+3*cl),u(M+0.5*BK),0.1)
S['SP10']=(leg(0.565+2.5*ct),u(M+0.9*F),0.12)
lt1=B_('J_Bip_L_Little1'); r1=B_('J_Bip_L_Ring1'); m1=B_('J_Bip_L_Middle1')
S['HT8']=((lt1+r1)/2*0.75+WR*0.25,DN,0.04)
l3=B_('J_Bip_L_Little3'); le=B_('J_Bip_L_Little3_end')
S['HT9']=(l3+(le-l3)*0.5,u(UP+0.5*F),0.02)
S['SI1']=(l3+(le-l3)*0.5,u(BK+0.5*UP),0.025)
S['SI6']=(fore(1),u(UP+0.9*BK),0.08)
GV14=O('GV14')
S['SI15']=(np.array([-2*cb,GV14[1],GV14[2]]),u(BK+0.2*UP),0.12)
S['SI14']=(np.array([-3*cb,GV14[1]-0.012,GV14[2]]),u(BK+0.2*UP),0.12)
S['SI13']=(np.array([-0.068,1.283,0.04]),u(BK+0.25*UP),0.12)
GV20=O('GV20')
S['BL7']=(np.array([-0.022,GV20[1]-0.004,GV20[2]]),u(UP+0.3*L),0.1)
seg=(1.02-0.905)/7
S['BL28']=(np.array([-0.03,0.905+2*seg,0.06]),BK,0.15)
S['BL53']=(np.array([-0.055,0.905+2*seg,0.06]),BK,0.15)
S['BL36']=(leg(0.81),u(BK+0.15*DN),0.15)
S['BL37']=(leg(0.81-6*ct),BK,0.15)
S['BL55']=(leg(0.528-2*cl),BK,0.12)
S['BL56']=(leg(0.528-5*cl),BK,0.12)
S['BL57']=(leg(0.528-8*cl),BK,0.12)
S['BL58']=(leg(0.088+7*cl),u(BK+0.8*L),0.12)
S['BL67']=(np.array([-0.076,0.03,-0.094]),u(L+0.3*UP),0.04)
S['KI1']=(np.array([-0.043,0.03,-0.062]),DN,0.06)
S['KI7']=(leg(0.088+2*cl),u(M+1.0*BK),0.1)
S['KI9']=(leg(0.088+5*cl),u(M+0.7*BK),0.1)
S['PC6']=(fore(2),DN,0.08)
S['PC8']=((m1+r1)/2*0.6+WR*0.4,DN,0.04)
m3=B_('J_Bip_L_Middle3'); me=B_('J_Bip_L_Middle3_end')
S['PC9']=(m3+(me-m3)*0.9,u(L+0.3*DN),0.03)
S['GB31']=(leg(0.528+7*ct),L,0.15)
S['GB37']=(leg(0.088+5*cl),u(L+0.5*F),0.1)
S['GB39']=(leg(0.088+3*cl),u(L+0.3*F),0.1)
S['GB44']=(np.array([-0.062,0.03,-0.104]),u(UP+0.5*L),0.05)
S['LR1']=(np.array([-0.032,0.03,-0.12]),u(UP+0.3*L),0.05)
S['LR3']=(np.array([-0.034,0.05,-0.05]),UP,0.06)
CV14=O('CV14')
S['LR14']=(np.array([-3.5*cc,CV14[1],CV14[2]+0.02]),u(F+0.2*L),0.12)
r3=B_('J_Bip_L_Ring3'); re_=B_('J_Bip_L_Ring3_end')
S['TE1']=(r3+(re_-r3)*0.5,u(BK*0.6+UP),0.02)
S['TE5']=(fore(2),UP,0.08)
STD={'TE1':('關衝','無名指尺側指甲角旁約 0.1 寸。','熱病、頭痛、咽喉腫痛。'),
     'TE5':('外關','腕背橫紋上 2 寸，尺骨與橈骨之間。','頭痛、耳鳴、手臂疼痛。')}
MID={'GV24','GV11','GV8','GV3'}
S['GV24']=(np.array([0,1.581,-0.083]),u([0,0.6,-0.8]),0.06)
S['GV11']=(np.array([0,1.235,0.03]),u(BK+0.15*DN),0.15)
S['GV8']=(np.array([0,1.139,0.0]),u(BK+0.2*DN),0.15)
S['GV3']=(np.array([0,1.02-2*seg,0.03]),u(BK+0.2*UP),0.15)
def place(code):
  T,d,reach=S[code]
  h=ray(TR if code in MID else TRL,T+d*reach,-d)
  if h is None: return None
  p,n=h[0],h[1]; out=[]
  if code in MID: p=p*[0,1,1]; n=n*[0,1,1]
  for s in ((1,) if code in MID else (1,-1)):
    q=p*[s,1,1]; nn=n*[s,1,1]; q2,n2=pose(q,nn); q3,n3=snap(q2,n2)
    out.append([*np.round(q3,4).tolist(),*np.round(n3,3).tolist()])
  return out,np.linalg.norm(p-T)
ZY={'舍':'ㄕㄜˋ','瘂':'ㄧㄚˇ','縮':'ㄙㄨㄛ','膀':'ㄆㄤˊ','椎':'ㄓㄨㄟ','築':'ㄓㄨˊ','俞':'ㄕㄨˋ','少':'ㄕㄠˋ','曲':'ㄑㄩ','突':'ㄊㄨˊ','期':'ㄑㄧˊ','子':'ㄗˇ','攢':'ㄘㄨㄢˊ','分':'ㄈㄣ','膻':'ㄉㄢˋ',
    '血':'ㄒㄩㄝˋ','谿':'ㄒㄧ','溪':'ㄒㄧ','髃':'ㄩˊ','臑':'ㄋㄠˋ','髎':'ㄌㄧㄠˊ','中':'ㄓㄨㄥ','解':'ㄐㄧㄝˇ','委':'ㄨㄟˇ',
    '翳':'ㄧˋ','啞':'ㄧㄚˇ','橫':'ㄏㄥˊ','杼':'ㄓㄨˋ','頰':'ㄐㄧㄚˊ','車':'ㄔㄜ','脘':'ㄨㄢˇ','溜':'ㄌㄧㄡ','缺':'ㄑㄩㄝ',
    '闕':'ㄑㄩㄝˋ','厥':'ㄐㄩㄝˊ','膈':'ㄍㄜˊ','肓':'ㄏㄨㄤ','胞':'ㄅㄠ','兌':'ㄉㄨㄟˋ','都':'ㄉㄨ','大':'ㄉㄚˋ','長':'ㄔㄤˊ',
    '強':'ㄑㄧㄤˊ','泣':'ㄑㄧˋ','腰':'ㄧㄠ','背':'ㄅㄟˋ','衝':'ㄔㄨㄥ','鐘':'ㄓㄨㄥ','重':'ㄓㄨㄥˋ','關':'ㄍㄨㄢ','溝':'ㄍㄡ'}
def zhuyin(name): return ' '.join(ZY.get(ch) or pinyin(ch,style=Style.BOPOMOFO)[0][0] for ch in name)
FULL={'LU':'手太陰肺經','LI':'手陽明大腸經','ST':'足陽明胃經','SP':'足太陰脾經','HT':'手少陰心經','SI':'手太陽小腸經','BL':'足太陽膀胱經',
      'KI':'足少陰腎經','PC':'手厥陰心包經','TE':'手少陽三焦經','GB':'足少陽膽經','LR':'足厥陰肝經','CV':'任脈','GV':'督脈','EX':'經外奇穴'}
out=[]; seen=set(); report=[]
for m in D['meridians']:
  for p in m['points']:
    c=p['code']; seen.add(c)
    if c in oldpts: pts=oldpts[c]['pts']; how='old'
    else:
      r=place(c)
      if r is None: print('MISS',c); continue
      pts,dist=r; how='new d=%.3f'%dist
    o=oldpts.get(c,{})
    out.append(dict(code=c,meridianId=m['key'],name=p['name'],zhuyin=zhuyin(p['name']),meridian=FULL[m['key']],
      group=p.get('group') or ('講義 %s'%p['handoutNo'] if p.get('handoutNo') else (o.get('group') or '')),
      loc=p.get('location') or o.get('loc',''),fx=p.get('functions') or o.get('fx',''),
      source=p.get('source','handout'),pts=pts))
    report.append((c,p['name'],how))
for c,(nm,loc,fx) in STD.items():
  if c in seen: continue
  pts,dist=place(c); seen.add(c)
  out.append(dict(code=c,meridianId='TE',name=nm,zhuyin=zhuyin(nm),meridian=FULL['TE'],group='標準取穴',loc=loc,fx=fx,source='standard',pts=pts))
  report.append((c,nm,'std d=%.3f'%dist))
for c,o in oldpts.items():
  if c in seen: continue
  mid='EX' if c=='GV24+' else re.match(r'[A-Z]+',c).group(0)
  out.append(dict(code=c,meridianId=mid,name=o['name'],zhuyin=zhuyin(o['name']),meridian=FULL[mid],group=o.get('group',''),
    loc=o.get('loc',''),fx=o.get('fx',''),source='old',pts=o['pts']))
  report.append((c,o['name'],'oldonly'))
for r in report:
  if not r[2]=='old': print(r)
print('total',len(out), 'by source', {s:sum(1 for o in out if o['source']==s) for s in set(o['source'] for o in out)})
for o in out:
  if len(o['pts'])==2 and o['pts'][0][0]<o['pts'][1][0]: o['pts']=[o['pts'][1],o['pts'][0]]
json.dump(out,open('girl-points-v2.json','w'),ensure_ascii=False,separators=(',',':'))
for o in out: print(o['code'],o['name'],o['zhuyin'])
