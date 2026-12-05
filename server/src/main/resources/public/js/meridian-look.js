import * as THREE from './vendor/three.module.min.js';

/**
 * #1366：經絡模特（MakeHuman 骨架模型 meridian-mh-v2.glb）的材質與打光「長相」，
 * 二樓經絡頁（private-team-2f-girl.js）與八段錦（baduanjin-rig.js）共用，避免兩邊各寫一份。
 * - 皮膚：柔光材質＋假次表面散射（wrap lighting：明暗交界帶一點暖紅）＋邊緣光（深藍背景上輪廓不糊）。
 * - 衣服：玫瑰粉長袖短版上衣與內搭褲（頂點色做折邊、微法線做針織紋、sheen 絨感），白球鞋。
 * - 頭髮：髮片 alpha 貼圖（alpha test＋alphaToCoverage），背後那一束 MH_HAIR_back 獨立，鏡頭轉背面時只淡化它。
 */

/** 依材質名稱分角色。 */
export function meridianMaterialRole(name) {
  const n = String(name || '');
  if (/Body_00_SKIN|Human\.(body|ears|fingernails|toenails)$/.test(n)) return 'skin';
  if (/Human\.lips$/.test(n)) return 'lips';
  if (/^MH_CLOTH/.test(n)) return 'cloth';
  if (/^MH_HAIR_cap$/.test(n)) return 'hairCap';
  if (/^MH_HAIR_back$/.test(n)) return 'hairBack';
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

const SSS_NEEDLE = 'float dotNL = saturate( dot( geometryNormal, directLight.direction ) );\n\tvec3 irradiance = dotNL * directLight.color;';
const SSS_REPLACE = [
  'float dotNLraw = dot( geometryNormal, directLight.direction );',
  '\tfloat dotNL = saturate( dotNLraw );',
  '\tfloat wrapNL = saturate( ( dotNLraw + 0.45 ) / 1.45 );',
  '\tvec3 irradiance = directLight.color * ( vec3( dotNL ) + vec3( 1.0, 0.42, 0.32 ) * 0.75 * max( wrapNL - dotNL, 0.0 ) );'
].join('\n');

/**
 * 給 Standard／Physical 材質加「假 SSS」與邊緣光；three 的 shader chunk 文字不符時安靜略過（退回一般光照）。
 * opts.sss：wrap 光強度開關；opts.rim：邊緣光顏色（THREE.Color 或 null）與強度。
 */
export function patchMeridianShading(mat, opts) {
  const o = opts || {};
  const chunk = THREE.ShaderChunk && THREE.ShaderChunk.lights_physical_pars_fragment;
  const canSss = !!(o.sss && chunk && chunk.indexOf(SSS_NEEDLE) >= 0);
  const rim = o.rim || null;
  if (!canSss && !rim) return mat;
  const rimStr = o.rimStrength == null ? 0.4 : o.rimStrength;
  const prev = mat.onBeforeCompile;
  mat.onBeforeCompile = function onBeforeCompile(shader, renderer) {
    if (prev) prev.call(this, shader, renderer);
    if (canSss) {
      shader.fragmentShader = shader.fragmentShader.replace(
        '#include <lights_physical_pars_fragment>',
        chunk.replace(SSS_NEEDLE, SSS_REPLACE)
      );
    }
    if (rim) {
      shader.uniforms.uMlRim = { value: rim };
      shader.uniforms.uMlRimStr = { value: rimStr };
      shader.fragmentShader = shader.fragmentShader
        .replace('void main() {', 'uniform vec3 uMlRim;\nuniform float uMlRimStr;\nvoid main() {')
        .replace(
          '#include <opaque_fragment>',
          'float mlRim = pow( 1.0 - saturate( dot( normalize( normal ), normalize( vViewPosition ) ) ), 2.6 );\n' +
          '\toutgoingLight += uMlRim * mlRim * uMlRimStr;\n\t#include <opaque_fragment>'
        );
    }
  };
  mat.customProgramCacheKey = () => 'mlook:' + (canSss ? 's' : '-') + (rim ? 'r' : '-');
  return mat;
}

/**
 * 把載入好的 glTF 模特換成長相材質。
 * 回傳 { skinMats, toonMats, hairBackMats, clothMats, skinMeshes }：
 *   skinMats：皮膚（夜間自發光由呼叫端調）；toonMats：其餘有貼圖／自發光的材質；
 *   hairBackMats：鏡頭轉背面時要淡化的髮束；skinMeshes：穴位經絡貼皮用的網格（皮膚＋衣服＋鞋）。
 */
export function dressMeridianModel(model, opts) {
  const o = opts || {};
  const coarse = !!o.coarse;
  const layer = o.layer;
  const rimCool = new THREE.Color(0x6f95ff);
  const skinMats = [];
  const toonMats = [];
  const hairBackMats = [];
  const clothMats = [];
  const skinMeshes = [];
  const swap = [];
  model.traverse((obj) => { if (obj.isMesh) swap.push(obj); });
  for (const mesh of swap) {
    if (layer != null && mesh.layers) mesh.layers.enable(layer);
    const src = mesh.material;
    const role = meridianMaterialRole(src.name);
    let m;
    if (role === 'skin' || role === 'lips') {
      const base = {
        map: src.map,
        color: 0xffffff,
        roughness: role === 'lips' ? 0.34 : (coarse ? 0.56 : 0.5),
        metalness: 0,
        emissive: new THREE.Color(0xffffff),
        emissiveMap: src.map,
        emissiveIntensity: coarse ? 0.06 : 0.07
      };
      if (!coarse && THREE.MeshPhysicalMaterial) {
        m = new THREE.MeshPhysicalMaterial(Object.assign({}, base, { clearcoat: role === 'lips' ? 0.35 : 0.1, clearcoatRoughness: 0.45 }));
        if ('sheen' in m) {
          m.sheen = 0.4;
          if (m.sheenColor) m.sheenColor.set(0xffd6c4);
          if ('sheenRoughness' in m) m.sheenRoughness = 0.5;
        }
      } else {
        m = new THREE.MeshStandardMaterial(base);
      }
      patchMeridianShading(m, { sss: true, rim: rimCool, rimStrength: 0.34 });
      skinMats.push(m);
      skinMeshes.push(mesh);
    } else if (role === 'cloth') {
      const col = src.color ? src.color.clone() : new THREE.Color(0xb97d82);
      const base = {
        color: col,
        vertexColors: !!(mesh.geometry && mesh.geometry.attributes && mesh.geometry.attributes.color),
        roughness: 0.74,
        metalness: 0,
        normalMap: src.normalMap || null,
        emissive: col.clone(),
        emissiveIntensity: 0.08
      };
      if (src.normalMap) {
        base.normalScale = new THREE.Vector2(0.55, 0.55);
        if (src.normalMap.repeat && src.normalMap.repeat.x === 1 && src.normalMap.wrapS !== THREE.RepeatWrapping) {
          src.normalMap.wrapS = src.normalMap.wrapT = THREE.RepeatWrapping;
        }
      }
      if (!coarse && THREE.MeshPhysicalMaterial) {
        m = new THREE.MeshPhysicalMaterial(Object.assign({}, base, { sheen: 0.6, sheenRoughness: 0.5, sheenColor: new THREE.Color(0xffc9cf) }));
      } else {
        m = new THREE.MeshStandardMaterial(base);
      }
      patchMeridianShading(m, { sss: true, rim: rimCool, rimStrength: 0.22 });
      clothMats.push(m);
      toonMats.push(m);
      skinMeshes.push(mesh);
    } else if (role === 'hair' || role === 'hairBack' || role === 'hairCap') {
      if (role === 'hairCap') skinMeshes.push(mesh);
      m = new THREE.MeshStandardMaterial({
        map: src.map,
        color: 0xffffff,
        roughness: 0.46,
        metalness: 0,
        side: role === 'hairCap' ? THREE.FrontSide : THREE.DoubleSide,
        alphaTest: role === 'hairCap' ? 0 : 0.45,
        emissive: new THREE.Color(0xffffff),
        emissiveMap: src.map,
        emissiveIntensity: 0.05
      });
      if (role !== 'hairCap') m.alphaToCoverage = !!o.antialias;
      patchMeridianShading(m, { sss: false, rim: new THREE.Color(0x8fa8e8), rimStrength: 0.08 });
      m.userData.hair = true;
      if (role === 'hairBack') { m.userData.hairBack = true; hairBackMats.push(m); }
      toonMats.push(m);
    } else if (role === 'shoe') {
      m = new THREE.MeshStandardMaterial({
        map: src.map, color: 0xffffff, roughness: 0.55, metalness: 0,
        emissive: new THREE.Color(0xffffff), emissiveMap: src.map, emissiveIntensity: 0.06
      });
      patchMeridianShading(m, { sss: false, rim: rimCool, rimStrength: 0.2 });
      toonMats.push(m);
      skinMeshes.push(mesh);
    } else if (role === 'eye') {
      m = new THREE.MeshStandardMaterial({
        map: src.map, color: 0xffffff, roughness: 0.4, metalness: 0,
        emissive: new THREE.Color(0xffffff), emissiveMap: src.map, emissiveIntensity: 0.1
      });
      toonMats.push(m);
    } else {
      m = new THREE.MeshStandardMaterial({
        map: src.map, color: src.color, roughness: 0.8, metalness: 0,
        alphaTest: src.alphaTest || (src.map && role === 'lash' ? 0.35 : 0),
        side: src.side, emissive: 0xffffff, emissiveMap: src.map, emissiveIntensity: 0.06
      });
      toonMats.push(m);
    }
    m.name = src.name;
    mesh.material = m;
    if (mesh.isSkinnedMesh) mesh.frustumCulled = false;
    src.dispose();
  }
  const byRole = { skin: [], lips: [], cloth: [], hair: [], shoe: [], eye: [], other: [] };
  for (const mesh of swap) {
    const m = mesh.material;
    const r = meridianMaterialRole(m.name);
    const k = r === 'hairBack' || r === 'hairCap' ? 'hair' : (byRole[r] ? r : 'other');
    if (byRole[k].indexOf(m) < 0) byRole[k].push(m);
  }
  return { skinMats, toonMats, hairBackMats, clothMats, skinMeshes, byRole };
}

/** 各角色的自發光（夜間底色拉亮、白天壓低，避免白天糊成一片粉白）。 */
const EMISSIVE = {
  skin: [0.05, 0.2], lips: [0.05, 0.2], cloth: [0.045, 0.12], hair: [0.03, 0.09], shoe: [0.05, 0.14], eye: [0.08, 0.12], other: [0.05, 0.08]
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
