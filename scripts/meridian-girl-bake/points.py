import json,numpy as np
prims=np.load('prims.npy',allow_pickle=True)
br=np.load('body_rest.npy',allow_pickle=True).item()
bones=json.load(open('bones_rest.json'))
old=json.load(open('../old/atlas-src/tcm-3d/app/anime-points.json'))['points']
RP=br['P']; RM=br['M']; RI=br['idx']
used=np.unique(RI); RPu=RP[used]; RMu=RM[used]
def tris(sel):
  T=[]
  for p in prims:
    if any(k in p['name'] for k in sel): T.append(p['P'][p['idx'].reshape(-1,3)])
  return np.concatenate(T).astype(np.float64)
TP=tris(['Body_00_SKIN','Face_00_SKIN'])   # posed skin
# rest skin tris (body only + face which is unposed) for new points
TR=np.concatenate([RP[RI.reshape(-1,3)], tris(['Face_00_SKIN'])])
TRL=TR[TR.mean(1)[:,0]<-0.004]
def ray(T,o,d):
  d=d/np.linalg.norm(d); v0,v1,v2=T[:,0],T[:,1],T[:,2]; e1=v1-v0; e2=v2-v0
  h=np.cross(d,e2); a=(e1*h).sum(1); ok=np.abs(a)>1e-12; f=np.where(ok,1/np.where(ok,a,1),0)
  s=o-v0; u=f*(s*h).sum(1); q=np.cross(s,e1); v=f*(q*d).sum(1); t=f*(e2*q).sum(1)
  m=ok&(u>=0)&(v>=0)&(u+v<=1)&(t>1e-6)
  if not m.any(): return None
  k=np.argmin(np.where(m,t,1e9)); n=np.cross(e1[k],e2[k]); n/=np.linalg.norm(n)
  if np.dot(n,d)>0: n=-n
  return o+d*t[k],n,t[k]
def pose(p,n):
  k=np.argmin(((RPu-p)**2).sum(1)); M=RMu[k]
  return M[:3,:3]@p+M[:3,3], M[:3,:3]@n
def snap(p,n):
  n=n/np.linalg.norm(n)
  for back in (0.04,0.08):
    h=ray(TP,p+n*back,-n)
    if h is not None and abs(h[2]-back)<0.05: return h[0],h[1]
  return p,n
LOC={}
import re
src=open('../old/atlas-src/tcm-3d/app/teaching.ts').read()
for m in re.finditer(r"^ ?'?([A-Z]{1,2}[\w+\-]*)'?:\{text:'([^']*)'",src,re.M): LOC[m.group(1)]=m.group(2)
tp={p['code']:p for p in json.load(open('../old/atlas-src/tcm-3d/app/teaching-points.json'))}
mer={m['id']:m['name'] for m in json.load(open('../old/atlas-src/tcm-3d/app/meridians.json'))}
mer.update({'CV':'任脈','GV':'督脈','EX':'經外奇穴'})
SETS={'head-neck-21':'頭頸','trunk-30':'頭胸腹背腰','back-shu-14':'背俞','hip-sacral-6':'臀髖','arm-joints-15':'肩肘腕'}
out=[]
def meridian_of(code):
  if code.startswith('EX'): return '經外奇穴'
  return mer.get(re.match(r'[A-Z]+',code).group(0),'')
for p in old:
  pos=np.array(p['position'],float); nrm=np.array(p['normal'],float)
  sides=[1] if p['midline'] else [1,-1]
  ps=[]
  for s in sides:
    q=pos*[s,1,1]; nn=nrm*[s,1,1]
    q2,n2=pose(q,nn); q3,n3=snap(q2,n2); ps.append([*np.round(q3,4).tolist(),*np.round(n3,3).tolist()])
  t=tp.get(p['code'],{})
  out.append(dict(code=p['code'],name=p['name'],zhuyin=t.get('zhuyin',''),meridian=t.get('meridian') or meridian_of(p['code']),group=SETS[p['set']],loc=LOC.get(p['code'],''),fx='',pts=ps))
# ---- new 20 (rest frame: front=-Z, her left leg at -X)
NEW=[
 ('ST35','犢鼻','ㄉㄨˊ ㄅㄧˊ','膝','膝蓋骨下外側凹處',''),
 ('GB34','陽陵泉','ㄧㄤˊ ㄌㄧㄥˊ ㄑㄩㄢˊ','膝','腓骨頭前下凹陷處',''),
 ('BL40','委中','ㄨㄟˇ ㄓㄨㄥ','膝','膝膕窩中央，膝紋中',''),
 ('SP9','陰陵泉','ㄧㄣ ㄌㄧㄥˊ ㄑㄩㄢˊ','膝','屈膝橫紋頭內側凹陷，脛骨邊',''),
 ('LR8','曲泉','ㄑㄩ ㄑㄩㄢˊ','膝','屈膝橫紋內側，小筋之下、大筋之上',''),
 ('KI10','陰谷','ㄧㄣ ㄍㄨˇ','膝','屈膝橫紋內側，大筋之下、小筋之上',''),
 ('ST41','解谿','ㄐㄧㄝˇ ㄒㄧ','踝','踝關節前面之中央',''),
 ('GB40','丘墟','ㄑㄧㄡ ㄒㄩ','踝','外踝前下方凹陷處',''),
 ('BL60','崑崙','ㄎㄨㄣ ㄌㄨㄣˊ','踝','足外踝後 5 分陷中',''),
 ('LR4','中封','ㄓㄨㄥ ㄈㄥ','踝','足內踝前，解谿旁兩筋間',''),
 ('SP5','商丘','ㄕㄤ ㄑㄧㄡ','踝','足內踝下微前陷中',''),
 ('KI3','太谿','ㄊㄞˋ ㄒㄧ','踝','足內踝後 5 分陷中',''),
 ('CV15','鳩尾','ㄐㄧㄡ ㄨㄟˇ','任脈','胸骨劍突下 5 分','心悸、胸滿胃痛'),
 ('CV13','上脘','ㄕㄤˋ ㄨㄢˇ','任脈','臍上 5 寸','胃寒腹脹、胃酸過多'),
 ('CV12','中脘','ㄓㄨㄥ ㄨㄢˇ','任脈','臍上 4 寸','胃痛、消化不良、食慾不振、水份型肥胖'),
 ('CV10','下脘','ㄒㄧㄚˋ ㄨㄢˇ','任脈','臍上 2 寸','腹痛、腹瀉'),
 ('CV9','水分','ㄕㄨㄟˇ ㄈㄣ','任脈','肚臍上 1 寸','腳部浮腫、頻尿、脂肪型及水份型肥胖、瘦臉及下腹部'),
 ('CV6','氣海','ㄑㄧˋ ㄏㄞˇ','任脈','肚臍下 1.5 寸','四肢無力、生理痛、月事不順、不孕症、脂肪型肥胖'),
 ('CV4','關元','ㄍㄨㄢ ㄩㄢˊ','任脈','肚臍下 3 寸','女調經、掉髮、白髮、體質虛冷、瘦小腹'),
 ('CV3','中極','ㄓㄨㄥ ㄐㄧˊ','任脈','肚臍下 4 寸','女調經、疝氣、小腹痛、腰痛'),
]
K=np.array(bones['J_Bip_L_LowerLeg']); A=np.array(bones['J_Bip_L_Foot'])
L=np.array([-1,0,0.]);Mv=-L;F=np.array([0,0,-1.]);B=-F
def u(v): return v/np.linalg.norm(v)
CUN=(1.15-1.02)/6; NAV=1.02
spec={
 'ST35':(np.array([K[0]-0.012,0.497,K[2]]),u(F+0.45*L)),
 'GB34':(np.array([K[0]-0.004,0.452,K[2]]),u(L+0.55*F)),
 'BL40':(np.array([K[0],0.528,K[2]]),B),
 'SP9':(np.array([K[0]+0.004,0.455,K[2]]),u(Mv+0.3*F)),
 'LR8':(np.array([K[0],0.528,K[2]]),u(Mv+0.25*B)),
 'KI10':(np.array([K[0],0.528,K[2]]),u(0.7*Mv+B)),
 'ST41':(np.array([A[0],0.092,A[2]-0.01]),F),
 'GB40':(np.array([A[0],0.072,A[2]-0.01]),u(L+0.7*F)),
 'BL60':(np.array([A[0],0.088,A[2]]),u(L+0.85*B)),
 'LR4':(np.array([A[0],0.088,A[2]-0.01]),u(0.55*Mv+F)),
 'SP5':(np.array([A[0],0.068,A[2]-0.005]),u(Mv+0.55*F)),
 'KI3':(np.array([A[0],0.088,A[2]]),u(Mv+0.85*B)),
}
for c,cun in [('CV15',7),('CV13',5),('CV12',4),('CV10',2),('CV9',1),('CV6',-1.5),('CV4',-3),('CV3',-4)]:
  spec[c]=(np.array([0,NAV+cun*CUN,-0.05]),F)
for code,name,zy,grp,loc,fx in NEW:
  T,d=spec[code]; o=T+d*0.4; h=ray(TR if code.startswith('CV') else TRL,o,-d)
  if h is None: print('MISS',code); continue
  p,n=h[0],h[1]; mid=code.startswith('CV')
  ps=[]
  for s in ([1] if mid else [1,-1]):
    q=p*[s,1,1]; nn=n*[s,1,1]; q2,n2=pose(q,nn); q3,n3=snap(q2,n2)
    ps.append([*np.round(q3,4).tolist(),*np.round(n3,3).tolist()])
  print(code,name,ps[0][:3])
  out.append(dict(code=code,name=name,zhuyin=zy,meridian=meridian_of(code),group=grp,loc=loc,fx=fx,pts=ps))
miss=[o['code'] for o in out if not o['zhuyin']]; print('no zhuyin',miss)
print('total',len(out))
json.dump(out,open('girl-points.json','w'),ensure_ascii=False,separators=(',',':'))
