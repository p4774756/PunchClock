import * as THREE from './vendor/three.module.min.js';

/**
 * 動漫試作：經絡模特（MakeHuman 骨架模型 meridian-mh-v2.glb）的動漫風「長相」，
 * 二樓經絡頁（private-team-2f-girl.js）與八段錦（baduanjin-rig.js）共用，避免兩邊各寫一份。
 * - 卡通渲染：MeshToonMaterial 分階明暗＋反轉外殼描邊（inverted hull），皮膚、衣服、頭髮、鞋各自的描邊色。
 * - 眼睛平塗不吃光（貼圖是程序畫的大虹膜＋高光），睫毛眉毛深色剪影。
 * - 頭髮綁成丸子頭，背部經絡不被遮住，所以背面不再淡化頭髮（hairBackMats 為空，相關函式保留給呼叫端相容）。
 */

/** 依材質名稱分角色。 */
export function meridianMaterialRole(name) {
  const n = String(name || '');
  if (/Body_00_SKIN|Human\.(body|ears|fingernails|toenails)$/.test(n)) return 'skin';
  if (/Human\.lips$/.test(n)) return 'lips';
  if (/^MH_CLOTH/.test(n)) return 'cloth';
  if (/^MH_HAIR_cap$/.test(n)) return 'hairCap';
  if (/^MH_HAIR_back$/.test(n)) return 'hairBack';
  if (/^MH_HAIR_tie$/.test(n)) return 'hairTie';
  if (/^MH_HAIR/.test(n)) return 'hair';
  if (/shoes/.test(n)) return 'shoe';
  if (/high-poly|eyes?$/i.test(n)) return 'eye';
  if (/eyebrow|eyelash/.test(n)) return 'lash';
  return 'other';
}

/** 背後髮束：鏡頭與模特正面夾角（dot，1＝正面、-1＝正背面）→ 不透明度；背面淡到 0.2，看得到背部經絡。 */
export function hairBackFadeForFacing(dot) {
  if (!(dot <= -0.15)) return 1;
  if (dot <= -0.6) return 0.2;
  return 1 - ((-0.15 - dot) / 0.45) * 0.8;
}

const _gradients = {};
/** 卡通分階明暗用的漸層圖（NearestFilter，3～4 階）。 */
function toonGradient(steps) {
  const key = steps.join(',');
  if (_gradients[key]) return _gradients[key];
  const data = new Uint8Array(steps.length * 4);
  steps.forEach((v, i) => { const c = Math.round(v * 255); data.set([c, c, c, 255], i * 4); });
  const tex = new THREE.DataTexture(data, steps.length, 1, THREE.RGBAFormat);
  tex.minFilter = THREE.NearestFilter;
  tex.magFilter = THREE.NearestFilter;
  tex.generateMipmaps = false;
  tex.needsUpdate = true;
  _gradients[key] = tex;
  return tex;
}

/**
 * 動漫試作：反轉外殼描邊（inverted hull）。沿法線外推、只畫背面，得到動漫的輪廓線；
 * 共用原網格的幾何與骨架，八段錦動作時描邊一起動。描邊不參與點選與經絡貼皮。
 */
export function addToonOutline(mesh, color, width, widthAt) {
  const geo = mesh.geometry;
  if (widthAt && geo && geo.attributes && geo.attributes.position && !geo.attributes.mlOw) {
    const p = geo.attributes.position;
    const w = new Float32Array(p.count);
    for (let i = 0; i < p.count; i++) w[i] = widthAt(p.getX(i), p.getY(i), p.getZ(i));
    geo.setAttribute('mlOw', new THREE.BufferAttribute(w, 1));
  }
  const perVertex = !!(geo && geo.attributes && geo.attributes.mlOw);
  const mat = new THREE.MeshBasicMaterial({ color, side: THREE.BackSide });
  mat.onBeforeCompile = (shader) => {
    shader.uniforms.uMlOutline = { value: width };
    shader.vertexShader = shader.vertexShader
      .replace('void main() {', (perVertex ? 'attribute float mlOw;\n' : '') + 'uniform float uMlOutline;\nvoid main() {')
      .replace('#include <begin_vertex>', '#include <begin_vertex>\n\ttransformed += normalize( normal ) * uMlOutline' + (perVertex ? ' * mlOw' : '') + ';');
  };
  mat.customProgramCacheKey = () => 'mloutline' + (perVertex ? 'v' : '');
  let o;
  if (mesh.isSkinnedMesh) {
    o = new THREE.SkinnedMesh(mesh.geometry, mat);
    o.bindMode = mesh.bindMode;
    o.bind(mesh.skeleton, mesh.bindMatrix);
  } else {
    o = new THREE.Mesh(mesh.geometry, mat);
  }
  o.name = (mesh.name || 'mesh') + ':outline';
  o.userData.meridianOutline = true;
  o.frustumCulled = false;
  o.raycast = () => {};
  if (mesh.layers) o.layers.mask = mesh.layers.mask;
  o.renderOrder = mesh.renderOrder;
  mesh.add(o);
  return o;
}

function smooth01(a, b, x) { const t = Math.min(1, Math.max(0, (x - a) / (b - a))); return t * t * (3 - 2 * t); }
/**
 * 臉部正面（眼窩、鼻孔、嘴角這些凹處）不畫描邊，否則反轉外殼會在凹處露出深色的「黑眼圈」；
 * 只留臉的外輪廓。座標是模型檔的綁定姿勢（y 向上、臉朝 -Z）。
 */
export function faceOutlineWidth(x, y, z) {
  const inFace = (1 - smooth01(0.035, 0.06, Math.abs(x))) * smooth01(-0.085, -0.105, z) *
    smooth01(1.44, 1.47, y) * (1 - smooth01(1.6, 1.63, y));
  return 1 - inFace;
}

/**
 * 卡通材質的環境光（半球光）改成不看法線：半球光地面色偏暗藍，照在眼袋、下巴底下這些朝下的面會變成
 * 一圈圈灰影（像黑眼圈）；動漫上色只要直射光分階，環境光平塗即可。
 */
const HEMI_NEEDLE = 'getHemisphereLightIrradiance( hemisphereLights[ i ], geometryNormal )';
function flatAmbient(mat) {
  const chunk = THREE.ShaderChunk && THREE.ShaderChunk.lights_fragment_begin;
  if (!chunk || chunk.indexOf(HEMI_NEEDLE) < 0) return mat;
  mat.onBeforeCompile = (shader) => {
    shader.fragmentShader = shader.fragmentShader.replace('#include <lights_fragment_begin>',
      chunk.split(HEMI_NEEDLE).join('getHemisphereLightIrradiance( hemisphereLights[ i ], hemisphereLights[ i ].direction )'));
  };
  mat.customProgramCacheKey = () => 'mltoonflat';
  return mat;
}

const OUTLINE = {
  skin: [0x8a5246, 0.0016], lips: [0x8a5246, 0.0016], cloth: [0x6a3540, 0.0021], hair: [0x2a1610, 0.0022],
  hairCap: [0x2a1610, 0.0022], hairTie: [0x5a2230, 0.0012], shoe: [0x5d6274, 0.0018]
};

/**
 * 把載入好的 glTF 模特換成動漫（卡通渲染）材質，經絡頁與八段錦共用。
 * 回傳 { skinMats, toonMats, hairBackMats, clothMats, skinMeshes, byRole, outlines }：
 *   skinMeshes：穴位經絡貼皮用的網格（皮膚＋衣服＋鞋＋髮殼）；hairBackMats 為空（頭髮綁起來了，背面不必淡化）。
 */
export function dressMeridianModel(model, opts) {
  const o = opts || {};
  const layer = o.layer;
  const skinMats = [];
  const toonMats = [];
  const clothMats = [];
  const skinMeshes = [];
  const outlines = [];
  const swap = [];
  const gSkin = toonGradient([0.82, 0.94, 1.0]);
  const gCloth = toonGradient([0.6, 0.82, 1.0]);
  const gHair = toonGradient([0.55, 0.8, 1.0, 1.15]);
  model.traverse((obj) => { if (obj.isMesh && !(obj.userData && obj.userData.meridianOutline)) swap.push(obj); });
  for (const mesh of swap) {
    if (layer != null && mesh.layers) mesh.layers.enable(layer);
    const src = mesh.material;
    const role = meridianMaterialRole(src.name);
    let m;
    if (role === 'skin' || role === 'lips') {
      m = new THREE.MeshToonMaterial({ map: src.map, color: 0xffffff, gradientMap: gSkin, emissive: new THREE.Color(0xffffff), emissiveMap: src.map, emissiveIntensity: 0.05 });
      skinMats.push(m);
      skinMeshes.push(mesh);
    } else if (role === 'cloth') {
      const col = src.color ? src.color.clone() : new THREE.Color(0xb97d82);
      m = new THREE.MeshToonMaterial({
        color: col, gradientMap: gCloth,
        vertexColors: !!(mesh.geometry && mesh.geometry.attributes && mesh.geometry.attributes.color),
        emissive: col.clone(), emissiveIntensity: 0.1
      });
      clothMats.push(m);
      toonMats.push(m);
      skinMeshes.push(mesh);
    } else if (role === 'hair' || role === 'hairCap' || role === 'hairBack') {
      if (role === 'hairCap') skinMeshes.push(mesh);
      m = new THREE.MeshToonMaterial({ map: src.map, color: 0xffffff, gradientMap: gHair, emissive: new THREE.Color(0xffffff), emissiveMap: src.map, emissiveIntensity: 0.08 });
      m.userData.hair = true;
      toonMats.push(m);
    } else if (role === 'hairTie') {
      m = new THREE.MeshToonMaterial({ color: src.color ? src.color.clone() : 0xc06070, gradientMap: gCloth });
      toonMats.push(m);
    } else if (role === 'shoe') {
      m = new THREE.MeshToonMaterial({ map: src.map, color: 0xffffff, gradientMap: gCloth, emissive: new THREE.Color(0xffffff), emissiveMap: src.map, emissiveIntensity: 0.1 });
      toonMats.push(m);
      skinMeshes.push(mesh);
    } else if (role === 'eye') {
      // 眼睛不吃光（動漫眼睛是平塗的），永遠清楚
      m = new THREE.MeshBasicMaterial({ map: src.map, color: 0xffffff });
      m.emissiveIntensity = 0;
      toonMats.push(m);
    } else {
      // 睫毛、眉毛：深色平塗剪影
      const brow = /eyebrow/.test(src.name || '');
      m = new THREE.MeshBasicMaterial({
        map: src.map, color: brow ? 0x7a5040 : 0x24151a,
        alphaTest: src.alphaTest || 0.35, side: src.side
      });
      m.emissiveIntensity = 0;
      toonMats.push(m);
      // 睫毛網格在動漫風下會變成一排虛線；改由皮膚貼圖畫的粗眼線代替
      if (/eyelash|eyebrow/.test(src.name || '')) mesh.visible = false;
    }
    if (m.isMeshToonMaterial) flatAmbient(m);
    m.name = src.name;
    mesh.material = m;
    if (mesh.isSkinnedMesh) mesh.frustumCulled = false;
    src.dispose();
    const ol = OUTLINE[role];
    if (ol && o.outline !== false) outlines.push(addToonOutline(mesh, ol[0], ol[1], role === 'skin' || role === 'lips' ? faceOutlineWidth : null));
  }
  const byRole = { skin: [], lips: [], cloth: [], hair: [], shoe: [], eye: [], other: [] };
  for (const mesh of swap) {
    const m = mesh.material;
    const r = meridianMaterialRole(m.name);
    const k = r === 'hairBack' || r === 'hairCap' ? 'hair' : (byRole[r] ? r : 'other');
    if (!('emissiveIntensity' in m) || !m.emissive) continue;
    if (byRole[k].indexOf(m) < 0) byRole[k].push(m);
  }
  return { skinMats, toonMats, hairBackMats: [], clothMats, skinMeshes, byRole, outlines };
}

/** 各角色的自發光（夜間底色拉亮、白天壓低，避免白天糊成一片粉白）。 */
const EMISSIVE = {
  skin: [0.12, 0.26], lips: [0.12, 0.26], cloth: [0.1, 0.2], hair: [0.08, 0.16], shoe: [0.1, 0.2], eye: [0, 0], other: [0.05, 0.1]
};
export function applyLookPeriod(look, period) {
  const k = period === 'night' ? 1 : period === 'sunset' ? 0.5 : 0;
  for (const role of Object.keys(look.byRole)) {
    const [d, n] = EMISSIVE[role] || EMISSIVE.other;
    const v = d + (n - d) * k;
    for (const m of look.byRole[role]) m.emissiveIntensity = v;
  }
}

/** 讓背面的髮束依視角淡化；回傳是否改了不透明度。 */
export function setHairBackOpacity(mats, opacity) {
  let changed = false;
  for (const m of mats) {
    const fade = opacity < 0.99;
    if (m.transparent !== fade) { m.transparent = fade; m.depthWrite = !fade; m.needsUpdate = true; changed = true; }
    if (Math.abs(m.opacity - opacity) > 1e-3) { m.opacity = opacity; changed = true; }
  }
  return changed;
}
