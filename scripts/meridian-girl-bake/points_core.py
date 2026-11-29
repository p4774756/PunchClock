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
