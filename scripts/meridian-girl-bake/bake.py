import json,struct,io,math,numpy as np
from PIL import Image
from glb import GLB
from rig import globals_
g=GLB('anime-assistant.glb'); j=g.j
names={n.get('name'):i for i,n in enumerate(j['nodes'])}
ARM_DEG=68
def rotz(deg):
  a=math.radians(deg); M=np.eye(4); M[:3,:3]=[[math.cos(a),-math.sin(a),0],[math.sin(a),math.cos(a),0],[0,0,1]]; return M
def rotx(deg):
  a=math.radians(deg); M=np.eye(4); M[:3,:3]=[[1,0,0],[0,math.cos(a),-math.sin(a)],[0,math.sin(a),math.cos(a)]]; return M
extra={names['J_Bip_L_UpperArm']:rotz(ARM_DEG), names['J_Bip_R_UpperArm']:rotz(-ARM_DEG),
       names['J_Bip_L_LowerArm']:rotz(6)@rotx(0), names['J_Bip_R_LowerArm']:rotz(-6)}
G0=globals_(j); G1=globals_(j,extra)
def jointmats(skin):
  s=j['skins'][skin]; ibm=g.acc(s['inverseBindMatrices']).reshape(-1,4,4).transpose(0,2,1)
  return np.array([G1[jn]@ibm[k] for k,jn in enumerate(s['joints'])])
def skin_xf(pos,J,W,JM):
  # per-vertex blended matrix
  M=np.einsum('vk,vkab->vab',W,JM[J])
  return M
# ---- collect meshes
DROP=('Tops_01','Accessory_01','Bottoms_01','Shoes_01')
out_prims=[]  # (name, matIndex, pos, nrm, uv, idx)
body_rest=None
for ni,n in enumerate(j['nodes']):
  if 'mesh' not in n: continue
  mesh=j['meshes'][n['mesh']]; JM=jointmats(n['skin'])
  p0=mesh['primitives'][0]['attributes']
  P=g.acc(p0['POSITION']).astype(np.float64); N=g.acc(p0['NORMAL']).astype(np.float64); UV=g.acc(p0['TEXCOORD_0'])
  J=g.acc(p0['JOINTS_0']).astype(int); W=g.acc(p0['WEIGHTS_0']).astype(np.float64); W/=W.sum(1,keepdims=True)
  M=skin_xf(P,J,W,JM)
  Pp=np.einsum('vab,vb->va',M[:,:3,:3],P)+M[:,:3,3]
  Np=np.einsum('vab,vb->va',M[:,:3,:3],N); Np/=np.linalg.norm(Np,axis=1,keepdims=True)+1e-9
  merged={}
  for pr in mesh['primitives']:
    mi=pr['material']; mn=j['materials'][mi]['name']
    if any(d in mn for d in DROP): continue
    idx=g.acc(pr['indices']).reshape(-1,3)
    if 'HairBack' in mn or 'Hair_00_HAIR_01' in mn:
      c=P[idx].mean(1); keep=~((c[:,2]>.01)&(c[:,1]<1.47)); idx=idx[keep]
    merged.setdefault(mi,[]).append(idx)
  for mi,lst in merged.items():
    idx=np.concatenate(lst); mn=j['materials'][mi]['name']
    if 'Body_00_SKIN' in mn: body_rest=dict(P=P,idx=idx,UV=UV,M=M,Pp=Pp)
    out_prims.append((mn,mi,Pp,Np,UV,idx,P))
print('prims',[(o[0],len(o[5])) for o in out_prims])
np.save('body_rest.npy',dict(P=body_rest['P'],idx=body_rest['idx'],M=body_rest['M'],Pp=body_rest['Pp']),allow_pickle=True)
json.dump({k:G0[i][:3,3].tolist() for k,i in names.items() if k and k.startswith('J_Bip')},open('bones_rest.json','w'))
# ---- body texture paint
# 經絡模特 r3：三角比基尼（細肩帶、無高領）＋丁字泳褲；青綠布料、白滾邊。
# 座標是 rest／T 字姿勢。乳中約 y=1.195、x=±0.055；天池 x=±0.069；關元 y=0.955；中極 y=0.933。
SKIN=None
SWIM=np.array([8,158,152],float); TRIM=np.array([245,250,252],float)
def cloth(x,y,z):
  ax=abs(x)
  arm=(ax>0.118)&(y>=1.22)
  # 兩片獨立三角罩杯：下緣較寬蓋住乳中／天池，上緣收尖接肩帶；只畫身前。
  y_cup0,y_cup1=1.138,1.258
  in_cup_y=(y>=y_cup0)&(y<=y_cup1)
  yt=np.clip((y-y_cup0)/(y_cup1-y_cup0),0,1)
  hw=0.064*(1-0.82*yt)+0.012*yt
  cx=0.054+0.020*yt
  cup_r=((x-cx)/np.maximum(hw,1e-6))**2<=1.0
  cup_l=((x+cx)/np.maximum(hw,1e-6))**2<=1.0
  cups=in_cup_y&(cup_r|cup_l)&(z<=0.005)&~arm
  # 中間只留一小段連接，上方自然空出 V 字領口。
  bridge=(z<=0.005)&(y>=1.170)&(y<=1.198)&(ax<=0.022)&~arm
  yc=np.clip(y,1.242,1.358)
  ax_c=0.074+(yc-1.242)*0.60
  straps=(y>=1.242)&(y<=1.358)&(np.abs(ax-ax_c)<=0.011)&~arm
  side_band=(y>=1.168)&(y<=1.190)&(ax>=0.088)&(ax<=0.128)&~arm
  back_band=(z>0.005)&(y>=1.168)&(y<=1.190)&(ax<=0.128)&~arm
  top=(cups|bridge|straps|side_band|back_band)&~arm
  y0,y1=0.900,1.015
  in_y=(y>=y0)&(y<=y1)
  tw=0.045+0.075*np.clip((y-y0)/(y1-y0),0,1)
  front=(z<=0.025)&in_y&(ax<=tw)
  back=(z>0.025)&in_y&(ax<=0.018)
  hip=(y>=0.998)&(y<=1.015)&(ax<=0.155)
  bottoms=front|back|hip
  c=top|bottoms
  skin=((y>=0.0)&(y<=1.50)&~c)
  # 白邊只沿輪廓，不要把罩杯上尖整塊塗白。
  cup_edge=in_cup_y&cups&((((x>=0)&(((x-cx)/np.maximum(hw,1e-6))**2>=0.72))|((x<0)&(((x+cx)/np.maximum(hw,1e-6))**2>=0.72)))|(yt<0.07))
  strap_edge=straps&(np.abs(ax-ax_c)>0.0065)
  bridge_edge=bridge&((y>1.192)|(y<1.174)|(ax>0.016))
  front_edge=front&((ax>tw-0.012)|(y<y0+0.012)|(y>y1-0.008))
  back_edge=back&(ax>0.010)
  hip_edge=hip&((y>1.012)|(y<1.001))
  band_edge=(back_band|side_band)&((y>1.186)|(y<1.172))
  hem=cup_edge|strap_edge|bridge_edge|front_edge|back_edge|hip_edge|band_edge
  return c,hem,skin
bi=[o for o in out_prims if 'Body_00_SKIN' in o[0]][0]
tex_i=j['materials'][bi[1]]['pbrMetallicRoughness']['baseColorTexture']['index']
img_i=j['textures'][tex_i]['source']
data,_=g.image(img_i); im=np.array(Image.open(io.BytesIO(data)).convert('RGBA')).astype(float)
H,Wd=im.shape[:2]; print('body tex',Wd,H)
P_=bi[6]; UV_=bi[4]; c_=P_[bi[5]].mean(1); sel=(np.abs(np.abs(c_[:,0])-0.40)<0.03)&(np.abs(c_[:,1]-1.29)<0.03)
uvs=UV_[bi[5][sel]].mean(1); px=im[(uvs[:,1]*(H-1)).astype(int),(uvs[:,0]*(Wd-1)).astype(int),:3]
SKIN=np.median(px,0); print('skin',SKIN)
P=bi[6]; UV=bi[4]; idx=bi[5]
for t in idx:
  uv=UV[t]; pts=P[t]
  xs=uv[:,0]*(Wd-1); ys=uv[:,1]*(H-1)
  x0,x1=int(max(0,np.floor(xs.min()))),int(min(Wd-1,np.ceil(xs.max()))); y0,y1=int(max(0,np.floor(ys.min()))),int(min(H-1,np.ceil(ys.max())))
  den=(xs[1]-xs[0])*(ys[2]-ys[0])-(xs[2]-xs[0])*(ys[1]-ys[0])
  if abs(den)<1e-9: continue
  gx,gy=np.meshgrid(np.arange(x0,x1+1),np.arange(y0,y1+1))
  w1=((gx-xs[0])*(ys[2]-ys[0])-(xs[2]-xs[0])*(gy-ys[0]))/den
  w2=((xs[1]-xs[0])*(gy-ys[0])-(gx-xs[0])*(ys[1]-ys[0]))/den
  w0=1-w1-w2; m=(w0>=-.02)&(w1>=-.02)&(w2>=-.02)
  if not m.any(): continue
  X=w0*pts[0,0]+w1*pts[1,0]+w2*pts[2,0]; Y=w0*pts[0,1]+w1*pts[1,1]+w2*pts[2,1]; Z=w0*pts[0,2]+w1*pts[1,2]+w2*pts[2,2]
  c,hm,sk=cloth(X,Y,Z); c&=m; sk&=m
  if sk.any():
    yy,xx=gy[sk],gx[sk]; im[yy,xx,:3]=SKIN; im[yy,xx,3]=255
  if not c.any(): continue
  yy,xx=gy[c],gx[c]
  col=np.where(hm[c][:,None],TRIM,SWIM)
  # 光澤只用幾何深淺與淡波紋，不用原貼圖亮度，避免胸口原暗部把罩杯畫黑。
  front=np.clip(0.55-Z[c]*2.2,0,1)[:,None]
  wave=(0.5+0.5*np.sin((X[c]*36+Y[c]*20)*np.pi))[:,None]
  shade=(0.88+0.14*front)*(0.95+0.08*wave)
  shade=np.where(hm[c][:,None],0.98,shade)
  im[yy,xx,:3]=col*shade; im[yy,xx,3]=255
Image.fromarray(im.clip(0,255).astype(np.uint8)).save('body_swimsuit.webp',quality=90)
np.save('prims.npy',np.array([dict(name=o[0],mi=o[1],P=o[2].astype(np.float32),N=o[3].astype(np.float32),UV=o[4].astype(np.float32),idx=o[5].astype(np.uint32)) for o in out_prims],dtype=object),allow_pickle=True)
json.dump({'body_img':img_i},open('meta.json','w'))
