"""raw.glb → 網站用 glb（#1299 起、#1366 改版）。
usage: python3 pack.py raw.glb out.glb texdir texrel [extra_tex_dir]
extra_tex_dir 內放 hair_tex.py / skin_paint.py 產生的 hair_blade.png hair_cap.png fabric_n.png skin.png eye.png shoes.png（缺哪張就沿用 glb 內的）。
"""
import sys, json, struct, io, os
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from glb import GLB
from PIL import Image

src, outglb, texdir, texrel = sys.argv[1:5]
extra = sys.argv[5] if len(sys.argv) > 5 else None
g = GLB(src); j = g.j
for t in j['textures']:
    if 'source' not in t:
        t['source'] = t['extensions']['EXT_texture_webp']['source']
os.makedirs(texdir, exist_ok=True)
DROP = ('nipple', 'genitals')
for m in j['meshes']:
    m['primitives'] = [p for p in m['primitives'] if not any(d in j['materials'][p['material']]['name'] for d in DROP)]
# 沒有任何圖元用到的材質先標記，之後丟掉
usedmat = {p['material'] for m in j['meshes'] for p in m['primitives']}

DUSTY_ROSE = [0.40, 0.19, 0.20, 1.0]  # glTF baseColorFactor 是線性值；≈ sRGB (170,120,123) 的灰玫瑰粉


def is_skin(n):
    return any(k in n for k in ('Human.body', 'Human.ears', 'Human.lips', 'Human.fingernails', 'Human.toenails'))


# 先把「外部指定」貼圖載成 PIL，之後與 glb 內的圖一起寫成外連 webp
injected = []  # (name, PIL image, size cap)


def inject(name, fn, cap):
    if extra and os.path.exists(os.path.join(extra, fn)):
        injected.append((name, Image.open(os.path.join(extra, fn)), cap))
        return len(injected) - 1
    return None


imgs = []  # 最終影像：dict(name, pil, cap)
_img_cache = {}
def add_img(name, pil, cap):
    # 同名同尺寸只存一份（髮片、布料微法線會被多個材質共用）
    key = (name, pil.size, pil.mode)
    if key in _img_cache:
        return _img_cache[key]
    imgs.append(dict(name=name, pil=pil, cap=cap))
    _img_cache[key] = len(imgs) - 1
    return len(imgs) - 1


# 已用到的 glb 內建貼圖
glb_img_used = {}
def glb_tex_img(texidx):
    si = j['textures'][texidx]['source']
    if si not in glb_img_used:
        data, _ = g.image(si)
        glb_img_used[si] = add_img(j['images'][si]['name'], Image.open(io.BytesIO(data)).convert('RGBA' if False else 'RGB'), 0)
    return glb_img_used[si]


new_tex = []  # (image index, sampler?)
def mk_tex(img_idx):
    for i, t in enumerate(new_tex):
        if t['source'] == img_idx:
            return i
    new_tex.append({'source': img_idx})
    return len(new_tex) - 1


cap_by_name = {'young': 2048, 'brown_eye': 256, 'eyebrow': 256, 'eyelashes': 256, 'shoes05': 512}
skin_img = None
for mi, m in enumerate(j['materials']):
    if mi not in usedmat:
        continue
    n = m['name']
    pbr = m.setdefault('pbrMetallicRoughness', {})
    pbr['metallicFactor'] = 0
    pbr.pop('metallicRoughnessTexture', None)
    m.pop('occlusionTexture', None)
    m.pop('normalTexture', None)
    m['alphaMode'] = 'OPAQUE'; m.pop('alphaCutoff', None)
    if is_skin(n):
        if skin_img is None:
            if extra and os.path.exists(os.path.join(extra, 'skin.png')):
                skin_img = add_img('skin', Image.open(os.path.join(extra, 'skin.png')).convert('RGB'), 2048)
            else:
                skin_img = glb_tex_img(pbr['baseColorTexture']['index'])
        pbr['baseColorTexture'] = {'index': mk_tex(skin_img)}
        pbr['baseColorFactor'] = [1, 1, 1, 1]
        pbr['roughnessFactor'] = 0.55
    elif n.startswith('MH_CLOTH'):
        pbr.pop('baseColorTexture', None)
        pbr['baseColorFactor'] = DUSTY_ROSE
        pbr['roughnessFactor'] = 0.72
        if extra and os.path.exists(os.path.join(extra, 'fabric_n.png')):
            ii = add_img('fabric_n', Image.open(os.path.join(extra, 'fabric_n.png')).convert('RGB'), 256)
            m['normalTexture'] = {'index': mk_tex(ii), 'scale': 0.6, 'extensions': {'KHR_texture_transform': {'scale': [14, 14]}}}
    elif n == 'MH_HAIR_tie':
        pbr.pop('baseColorTexture', None)
        pbr['baseColorFactor'] = [0.62, 0.24, 0.30, 1.0]
        pbr['roughnessFactor'] = 0.6
    elif n.startswith('MH_HAIR'):
        # 動漫髮：髮殼 hair_cap.png、瀏海／鬢角／丸子頭 hair_blade.png，全部不透明
        fn = 'hair_cap.png' if n.endswith('cap') else 'hair_blade.png'
        if extra and os.path.exists(os.path.join(extra, fn)):
            ii = add_img(fn[:-4], Image.open(os.path.join(extra, fn)).convert('RGB'), 512 if n.endswith('cap') else 256)
            pbr['baseColorTexture'] = {'index': mk_tex(ii)}
        pbr['baseColorFactor'] = [1, 1, 1, 1]
        pbr['roughnessFactor'] = 0.5
        m['doubleSided'] = False
    elif 'shoes05' in n:
        if extra and os.path.exists(os.path.join(extra, 'shoes.png')):
            ii = add_img('shoes', Image.open(os.path.join(extra, 'shoes.png')).convert('RGB'), 512)
        else:
            ii = glb_tex_img(pbr['baseColorTexture']['index'])
        pbr['baseColorTexture'] = {'index': mk_tex(ii)}
        pbr['roughnessFactor'] = 0.6
    elif 'high-poly' in n:
        if extra and os.path.exists(os.path.join(extra, 'eye.png')):
            ii = add_img('eye', Image.open(os.path.join(extra, 'eye.png')).convert('RGB'), 512)
        else:
            ii = glb_tex_img(pbr['baseColorTexture']['index'])
        pbr['baseColorTexture'] = {'index': mk_tex(ii)}
        pbr['roughnessFactor'] = 0.2
    elif any(k in n for k in ('eyebrow', 'eyelashes')):
        # 這兩張是 RGBA（alpha 在圖裡），讀成 RGBA
        si = j['textures'][pbr['baseColorTexture']['index']]['source']
        data, _ = g.image(si)
        ii = add_img(j['images'][si]['name'], Image.open(io.BytesIO(data)).convert('RGBA'), 256)
        pbr['baseColorTexture'] = {'index': mk_tex(ii)}
        m['alphaMode'] = 'MASK'; m['alphaCutoff'] = 0.3; m['doubleSided'] = True
    if m.get('doubleSided') is None:
        m['doubleSided'] = False

# 寫出外連 webp
newimg = []
for k, im in enumerate(imgs):
    pil = im['pil']
    cap = im['cap'] or next((v for kk, v in cap_by_name.items() if kk in im['name']), 512)
    if pil.width > cap:
        pil = pil.resize((cap, cap * pil.height // pil.width), Image.LANCZOS)
    fn = 't%02d.webp' % k
    if pil.mode == 'RGBA':
        pil.save(os.path.join(texdir, fn), 'WEBP', quality=84, method=6, alpha_quality=90)
    else:
        pil.save(os.path.join(texdir, fn), 'WEBP', quality=82, method=6)
    newimg.append({'name': im['name'], 'uri': texrel + '/' + fn, 'mimeType': 'image/webp'})
j['images'] = newimg
j['textures'] = new_tex
# 只留有用到的材質（重新編號）
mmap = {}; mats = []
for mi, m in enumerate(j['materials']):
    if mi in usedmat:
        mmap[mi] = len(mats); mats.append(m)
j['materials'] = mats
for me in j['meshes']:
    for p in me['primitives']:
        p['material'] = mmap[p['material']]
exts = set()
for m in j['materials']:
    for tk in ('normalTexture',):
        if tk in m and 'extensions' in m[tk]:
            exts.add('KHR_texture_transform')
j.pop('extensionsRequired', None)
j['extensionsUsed'] = sorted(exts) if exts else []
if not exts:
    j.pop('extensionsUsed')
# 重新打包 buffer：只留被用到的 accessor
usedacc = set()
def touch(a):
    if a is not None:
        usedacc.add(a)
for m in j['meshes']:
    for p in m['primitives']:
        for a in p['attributes'].values():
            touch(a)
        touch(p.get('indices'))
for s in j.get('skins', []):
    touch(s.get('inverseBindMatrices'))
accmap = {}; acc = []; bvmap = {}; bvs = []; binb = bytearray()
for ai, a in enumerate(j['accessors']):
    if ai not in usedacc:
        continue
    a = dict(a); bv = a['bufferView']
    if bv not in bvmap:
        v = dict(j['bufferViews'][bv]); data = g.view(bv)
        while len(binb) % 4:
            binb.append(0)
        v['byteOffset'] = len(binb); v['buffer'] = 0; binb += data; bvmap[bv] = len(bvs); bvs.append(v)
    a['bufferView'] = bvmap[bv]; accmap[ai] = len(acc); acc.append(a)
j['accessors'] = acc; j['bufferViews'] = bvs
for m in j['meshes']:
    for p in m['primitives']:
        p['attributes'] = {k: accmap[v] for k, v in p['attributes'].items()}
        if 'indices' in p:
            p['indices'] = accmap[p['indices']]
for s in j.get('skins', []):
    if 'inverseBindMatrices' in s:
        s['inverseBindMatrices'] = accmap[s['inverseBindMatrices']]
while len(binb) % 4:
    binb.append(0)
j['buffers'] = [{'byteLength': len(binb)}]
for r in j['scenes'][0]['nodes']:
    j['nodes'][r]['rotation'] = [0, 1, 0, 0]  # 面向 -Z，沿用舊 VRM0 烘焙與穴位資料的座標慣例
j['asset'] = {'version': '2.0', 'generator': 'oki #1299/#1366 MakeHuman (MPFB 2.0.18, CC0 system assets) via Blender 4.2 + procedural hair/garments'}
js = json.dumps(j, separators=(',', ':')).encode()
while len(js) % 4:
    js += b' '
out = struct.pack('<III', 0x46546C67, 2, 12 + 8 + len(js) + 8 + len(binb)) + struct.pack('<II', len(js), 0x4E4F534A) + js + struct.pack('<II', len(binb), 0x004E4942) + bytes(binb)
open(outglb, 'wb').write(out)
print('glb', len(out), 'tex', [(x['name'], os.path.getsize(os.path.join(texdir, x['uri'].split('/')[-1]))) for x in newimg])
print('meshes', [(m.get('name'), [j['materials'][p['material']]['name'] for p in m['primitives']]) for m in j['meshes']])
