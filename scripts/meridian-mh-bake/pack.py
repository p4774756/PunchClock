import sys,json,struct,io,os
sys.path.insert(0,__import__('os').path.dirname(__import__('os').path.abspath(__file__)))
from glb import GLB
from PIL import Image
src,outglb,texdir,texrel=sys.argv[1:5]
g=GLB(src); j=g.j
for t in j['textures']:
  if 'source' not in t:
    ext=(t.get('extensions') or {}).get('EXT_texture_webp') or {}
    if 'source' in ext: t['source']=ext['source']
os.makedirs(texdir,exist_ok=True)
DROP=('nipple','genitals')
for m in j['meshes']:
  m['primitives']=[p for p in m['primitives'] if not any(d in j['materials'][p['material']]['name'] for d in DROP)]
for m in j['materials']:
  n=m['name']
  m.pop('normalTexture',None); m.pop('occlusionTexture',None)
  pbr=m.setdefault('pbrMetallicRoughness',{}); pbr['metallicFactor']=0; pbr.pop('metallicRoughnessTexture',None)
  if any(k in n for k in ('long01','bun01','eyebrow','eyelashes')):
    m['alphaMode']='MASK'; m['alphaCutoff']=0.4 if any(k in n for k in ('long01','bun01')) else 0.3; m['doubleSided']=True
  else:
    m['alphaMode']='OPAQUE'; m.pop('alphaCutoff',None)
SIZE={'young':1024,'long01':1024,'bun01':1024,'sportsuit01_diffuse':1024,'brown_eye':256,'eyebrow':256,'eyelashes':256}
used=set()
for m in j['materials']:
  pbr=m.get('pbrMetallicRoughness',{})
  if 'baseColorTexture' in pbr: used.add(j['textures'][pbr['baseColorTexture']['index']]['source'])
newimg=[];remap={}
for i,im in enumerate(j['images']):
  if i not in used: continue
  data,_=g.image(i); I=Image.open(io.BytesIO(data)); name=im['name']
  s=next((v for k,v in SIZE.items() if k in name),512)
  if I.width>s: I=I.resize((s,s),Image.LANCZOS)
  fn='t%02d.webp'%len(newimg); I.save(os.path.join(texdir,fn),'WEBP',quality=82,method=6)
  remap[i]=len(newimg); newimg.append({'name':name,'uri':texrel+'/'+fn,'mimeType':'image/webp'})
j['images']=newimg
tex=[]
tmap={}
for ti,t in enumerate(j['textures']):
  if t.get('source') in remap:
    t2=dict(t); t2['source']=remap[t['source']]; t2.pop('extensions',None); tmap[ti]=len(tex); tex.append(t2)
j['textures']=tex
for m in j['materials']:
  pbr=m.get('pbrMetallicRoughness',{})
  if 'baseColorTexture' in pbr: pbr['baseColorTexture']['index']=tmap[pbr['baseColorTexture']['index']]
j.pop('extensionsUsed',None); j.pop('extensionsRequired',None)
# repack buffers: keep only bufferViews referenced by accessors used
usedacc=set()
def touch(a):
  if a is not None: usedacc.add(a)
for m in j['meshes']:
  for p in m['primitives']:
    for a in p['attributes'].values(): touch(a)
    touch(p.get('indices'))
for s in j.get('skins',[]): touch(s.get('inverseBindMatrices'))
accmap={};acc=[];bvmap={};bvs=[];binb=bytearray()
for ai,a in enumerate(j['accessors']):
  if ai not in usedacc: continue
  a=dict(a); bv=a['bufferView']
  if bv not in bvmap:
    v=dict(j['bufferViews'][bv]); data=g.view(bv)
    while len(binb)%4: binb.append(0)
    v['byteOffset']=len(binb); v['buffer']=0; binb+=data; bvmap[bv]=len(bvs); bvs.append(v)
  a['bufferView']=bvmap[bv]; accmap[ai]=len(acc); acc.append(a)
j['accessors']=acc; j['bufferViews']=bvs
for m in j['meshes']:
  for p in m['primitives']:
    p['attributes']={k:accmap[v] for k,v in p['attributes'].items()}
    if 'indices' in p: p['indices']=accmap[p['indices']]
for s in j.get('skins',[]):
  if 'inverseBindMatrices' in s: s['inverseBindMatrices']=accmap[s['inverseBindMatrices']]
while len(binb)%4: binb.append(0)
j['buffers']=[{'byteLength':len(binb)}]
for r in j['scenes'][0]['nodes']: j['nodes'][r]['rotation']=[0,1,0,0]  # face -Z like the old VRM0 bake
j['asset']={'version':'2.0','generator':'oki #1299 MakeHuman (MPFB 2.0.18, CC0 system assets) via Blender 4.2; bun+hairpin'}
js=json.dumps(j,separators=(',',':')).encode()
while len(js)%4: js+=b' '
out=struct.pack('<III',0x46546C67,2,12+8+len(js)+8+len(binb))+struct.pack('<II',len(js),0x4E4F534A)+js+struct.pack('<II',len(binb),0x004E4942)+bytes(binb)
open(outglb,'wb').write(out)
print('glb',len(out),'tex',[(x['name'],os.path.getsize(os.path.join(texdir,x['uri'].split('/')[-1]))) for x in newimg])
