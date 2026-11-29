import json,struct,io,numpy as np
from PIL import Image
from glb import GLB

def mature_face(im):
  """只改 Face_00 貼圖：淡腮紅與略深的唇色，不動網格。"""
  a=np.array(im.convert('RGBA')).astype(np.float64)
  h,w=a.shape[:2]
  yy,xx=np.ogrid[0:h,0:w]
  # 兩頰（眼窩下方外側），很淡的成年腮紅
  for cx,cy,rx,ry in ((0.33,0.62,0.15,0.11),(0.67,0.62,0.15,0.11)):
    d=((xx-cx*w)/(rx*w))**2+((yy-cy*h)/(ry*h))**2
    m=np.clip(1-d,0,1)**1.6
    a[:,:,0]+=m*10; a[:,:,1]+=m*-4; a[:,:,2]+=m*-6
  # 唇（貼圖下方中央那一小塊）
  d=((xx-0.50*w)/(0.035*w))**2+((yy-0.695*h)/(0.018*h))**2
  m=np.clip(1-d,0,1)**1.2
  a[:,:,0]+=m*18; a[:,:,1]+=m*-8; a[:,:,2]+=m*-6
  return Image.fromarray(a.clip(0,255).astype(np.uint8))
g=GLB('anime-assistant.glb'); j=g.j
prims=np.load('prims.npy',allow_pickle=True); meta=json.load(open('meta.json'))
binb=bytearray(); views=[]; accs=[]
def add_view(b,target=None):
  while len(binb)%4: binb.append(0)
  o=len(binb); binb.extend(b); v={'buffer':0,'byteOffset':o,'byteLength':len(b)}
  if target: v['target']=target
  views.append(v); return len(views)-1
def add_acc(arr,ctype,typ,target,minmax=False):
  vi=add_view(arr.tobytes(),target); a={'bufferView':vi,'componentType':ctype,'count':len(arr),'type':typ}
  if minmax: a['min']=arr.min(0).tolist(); a['max']=arr.max(0).tolist()
  accs.append(a); return len(accs)-1
images=[];textures=[];materials=[];imgmap={}
def add_image(src_i,override=None):
  key=(src_i,override is not None)
  if key in imgmap: return imgmap[key]
  if override: data=open(override,'rb').read(); im=Image.open(io.BytesIO(data))
  else:
    data,_=g.image(src_i); im=Image.open(io.BytesIO(data))
  im=im.convert('RGBA')
  name=j['images'][src_i].get('name') or ''
  if name.endswith('Face_00') and 'Mouth' not in name and 'Eyeline' not in name and 'Eyelash' not in name and 'Brow' not in name:
    im=mature_face(im)
  if max(im.size)>1024: im=im.resize((im.size[0]*1024//max(im.size),im.size[1]*1024//max(im.size)),Image.LANCZOS)
  import os
  os.makedirs('tex',exist_ok=True); fn='t%02d.webp'%len(images)
  im.save('tex/'+fn,'WEBP',quality=88)
  images.append({'uri':'meridian-girl-v4/'+fn,'name':j['images'][src_i].get('name')}); textures.append({'source':len(images)-1,'sampler':0})
  imgmap[key]=len(textures)-1; return imgmap[key]
prim_out=[]
for p in prims:
  m=j['materials'][p['mi']]; pbr=m['pbrMetallicRoughness']; src_tex=j['textures'][pbr['baseColorTexture']['index']]['source']
  body='Body_00_SKIN' in p['name']
  ti=add_image(src_tex,'body_swimsuit.webp' if body else None)
  mat={'name':p['name'],'pbrMetallicRoughness':{'baseColorTexture':{'index':ti},'baseColorFactor':pbr.get('baseColorFactor',[1,1,1,1]),'metallicFactor':0,'roughnessFactor':1},'alphaMode':m.get('alphaMode','OPAQUE'),'doubleSided':m.get('doubleSided',False),'extensions':{'KHR_materials_unlit':{}}}
  if mat['alphaMode']=='MASK': mat['alphaCutoff']=m.get('alphaCutoff',0.5)
  materials.append(mat)
  idx=p['idx'].reshape(-1); u,inv=np.unique(idx,return_inverse=True)
  P=p['P'][u].astype(np.float32); N=p['N'][u].astype(np.float32); UV=p['UV'][u].astype(np.float32)
  ii=inv.astype(np.uint16 if len(u)<65535 else np.uint32)
  a_p=add_acc(P,5126,'VEC3',34962,True); a_n=add_acc(N,5126,'VEC3',34962); a_t=add_acc(UV,5126,'VEC2',34962)
  a_i=add_acc(ii,5123 if ii.dtype==np.uint16 else 5125,'SCALAR',34963)
  prim_out.append({'attributes':{'POSITION':a_p,'NORMAL':a_n,'TEXCOORD_0':a_t},'indices':a_i,'material':len(materials)-1})
while len(binb)%4: binb.append(0)
gj={'asset':{'version':'2.0','generator':'oki-244-r3 bake (經絡模特 triangle bikini + thong, from VRoid sample CC0)'},'extensionsUsed':['KHR_materials_unlit'],
 'scene':0,'scenes':[{'nodes':[0]}],'nodes':[{'name':'MeridianModel','mesh':0}],'meshes':[{'name':'MeridianModel','primitives':prim_out}],
 'materials':materials,'textures':textures,'images':images,'samplers':[{'magFilter':9729,'minFilter':9987,'wrapS':10497,'wrapT':10497}],
 'accessors':accs,'bufferViews':views,'buffers':[{'byteLength':len(binb)}]}
js=json.dumps(gj,separators=(',',':')).encode();
while len(js)%4: js+=b' '
out=b'glTF'+struct.pack('<II',2,12+8+len(js)+8+len(binb))+struct.pack('<I',len(js))+b'JSON'+js+struct.pack('<I',len(binb))+b'BIN\x00'+bytes(binb)
open('meridian-girl.glb','wb').write(out); print(len(out))
