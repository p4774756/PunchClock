// /meridian 上的「八段錦」示範：全螢幕覆蓋層，內含獨立的 THREE 場景（關節人偶）與操作面板。
import { MOVEMENTS, SPEEDS, poseAt, tipIndexAt, breathScaleAt, MERIDIAN_NAMES } from './baduanjin-data.js';
import {
  MERIDIAN_THEME_EVENT,
  fillMeridianStudioCanvas,
  normalizeMeridianTheme,
  studioPaletteFor,
  themeHexNumber
} from './meridian-theme.js';

const VIEWS = [
  { id: 'front', label: '正面', yaw: 0 },
  { id: 'side', label: '側面', yaw: 90 },
  { id: 'back', label: '背面', yaw: 180 }
];
const MERIDIAN_MODES = [
  { id: 'move', label: '本式經絡' },
  { id: 'all', label: '全部' },
  { id: 'off', label: '隱藏' }
];

function el(doc, tag, cls, text) {
  const e = doc.createElement(tag);
  if (cls) e.className = cls;
  if (text != null) e.textContent = text;
  return e;
}

export function mountBaduanjin({ doc, win, host, loadThree, loadRig, onOpen, onClose }) {
  const state = {
    open: false, idx: 0, t: 0, playing: true, speed: 1, series: false,
    meridian: 'move', focus: '', yaw: 0, pitch: 8, dist: 4.2, ready: false, raf: 0, last: 0
  };

  const openBtn = el(doc, 'button', 'bdj-open', '八段錦');
  openBtn.type = 'button';
  openBtn.setAttribute('data-bdj-open', '');
  openBtn.setAttribute('aria-label', '開啟八段錦 3D 動作示範');
  openBtn.innerHTML = '<span class="bdj-open-icon" aria-hidden="true">☯</span><span class="bdj-open-text">八段錦</span>';
  host.appendChild(openBtn);

  const root = el(doc, 'section', 'bdj-root');
  root.hidden = true;
  root.setAttribute('data-bdj-root', '');
  root.setAttribute('aria-label', '八段錦 3D 動作示範');
  root.innerHTML =
    '<canvas class="bdj-canvas" data-bdj-canvas tabindex="0" aria-label="八段錦人偶，可拖曳旋轉、滾輪縮放"></canvas>' +
    '<button type="button" class="bdj-close" data-bdj-close aria-label="返回經絡">✕ 返回經絡</button>' +
    '<div class="bdj-views" data-bdj-views></div>' +
    '<div class="bdj-breath" data-bdj-breath aria-live="off"></div>' +
    '<aside class="bdj-panel" data-bdj-panel>' +
    '<div class="bdj-head">' +
    '<button type="button" class="bdj-arrow" data-bdj-prev aria-label="上一式">‹</button>' +
    '<div class="bdj-head-text"><span class="bdj-no" data-bdj-no></span><h3 class="bdj-title" data-bdj-title></h3></div>' +
    '<button type="button" class="bdj-arrow" data-bdj-next aria-label="下一式">›</button>' +
    '</div>' +
    '<p class="bdj-mantra" data-bdj-mantra></p>' +
    '<div class="bdj-dots" data-bdj-dots role="tablist" aria-label="八式"></div>' +
    '<div class="bdj-transport">' +
    '<button type="button" class="bdj-play" data-bdj-play aria-label="暫停">⏸</button>' +
    '<input type="range" class="bdj-scrub" data-bdj-scrub min="0" max="1000" value="0" aria-label="動作進度">' +
    '<select class="bdj-speed" data-bdj-speed aria-label="播放速度"></select>' +
    '<label class="bdj-switch" title="播完一式自動接下一式"><input type="checkbox" data-bdj-series><span class="bdj-switch-track" aria-hidden="true"></span><span>連播</span></label>' +
    '</div>' +
    '<ol class="bdj-steps" data-bdj-steps aria-label="動作要領"></ol>' +
    '<p class="bdj-benefit"><span class="bdj-label">功效</span><span data-bdj-benefit></span></p>' +
    '<div class="bdj-mer-row">' +
    '<div><span class="bdj-label">相關經絡（點一下在人偶上強調）</span><div class="bdj-tags" data-bdj-tags></div></div>' +
    '<span class="bdj-seg" data-bdj-mer aria-label="經絡顯示"></span>' +
    '</div>' +
    '<p class="bdj-note">示範僅供養生參考，不是醫療建議；身體不適或有腰頸問題請量力而為。</p>' +
    '</aside>';
  host.appendChild(root);

  const q = (s) => root.querySelector(s);
  const canvas = q('[data-bdj-canvas]');
  const dotsEl = q('[data-bdj-dots]');
  const stepsEl = q('[data-bdj-steps]');
  const tagsEl = q('[data-bdj-tags]');
  const panelEl = q('[data-bdj-panel]');
  const playBtn = q('[data-bdj-play]');
  const scrub = q('[data-bdj-scrub]');
  const speedSel = q('[data-bdj-speed]');
  const breathEl = q('[data-bdj-breath]');
  const viewsEl = q('[data-bdj-views]');
  const merEl = q('[data-bdj-mer]');
  const seriesBox = q('[data-bdj-series]');

  const dotBtns = MOVEMENTS.map((m, i) => {
    const b = el(doc, 'button', 'bdj-dot');
    b.type = 'button';
    b.setAttribute('role', 'tab');
    const name = '第' + '一二三四五六七八'[m.no - 1] + '式 ' + m.short;
    b.setAttribute('data-name', name);
    b.setAttribute('aria-label', name + '：' + m.name);
    b.addEventListener('click', () => selectMovement(i, true));
    dotsEl.appendChild(b);
    return b;
  });
  q('[data-bdj-prev]').addEventListener('click', () => selectMovement(state.idx - 1, true));
  q('[data-bdj-next]').addEventListener('click', () => selectMovement(state.idx + 1, true));
  for (const s of SPEEDS) {
    const o = el(doc, 'option', '', s + '×');
    o.value = String(s);
    if (s === 1) o.selected = true;
    speedSel.appendChild(o);
  }
  speedSel.addEventListener('change', () => { state.speed = Number(speedSel.value) || 1; });
  const viewBtns = VIEWS.map((v) => {
    const b = el(doc, 'button', 'bdj-view', v.label);
    b.type = 'button';
    b.addEventListener('click', () => { state.targetYaw = v.yaw; });
    viewsEl.appendChild(b);
    return b;
  });
  const merBtns = MERIDIAN_MODES.map((m) => {
    const b = el(doc, 'button', 'bdj-seg-btn', m.label);
    b.type = 'button';
    b.addEventListener('click', () => { state.meridian = m.id; paintMeridianMode(); });
    merEl.appendChild(b);
    return b;
  });
  function paintMeridianMode() {
    merBtns.forEach((b, i) => b.classList.toggle('is-on', MERIDIAN_MODES[i].id === state.meridian));
  }
  seriesBox.addEventListener('change', () => { state.series = seriesBox.checked; });
  playBtn.addEventListener('click', () => setPlaying(!state.playing));
  scrub.addEventListener('input', () => {
    const m = MOVEMENTS[state.idx];
    state.t = (Number(scrub.value) / 1000) * m.seconds;
    setPlaying(false);
    renderFrame();
  });

  function setPlaying(p) {
    state.playing = p;
    playBtn.textContent = p ? '⏸' : '▶';
    playBtn.setAttribute('aria-label', p ? '暫停' : '播放');
  }

  let stepEls = [];
  let tagBtns = [];
  function paintInfo() {
    const m = MOVEMENTS[state.idx];
    dotBtns.forEach((b, i) => {
      b.classList.toggle('is-on', i === state.idx);
      b.setAttribute('aria-selected', i === state.idx ? 'true' : 'false');
    });
    q('[data-bdj-no]').textContent = '第 ' + m.no + ' 式 / 共 ' + MOVEMENTS.length + ' 式';
    q('[data-bdj-title]').textContent = '第' + '一二三四五六七八'[m.no - 1] + '式　' + m.name;
    q('[data-bdj-mantra]').textContent = m.mantra;
    q('[data-bdj-benefit]').textContent = m.benefit;
    stepsEl.textContent = '';
    stepEls = m.tips.map((t, i) => {
      const li = el(doc, 'li', 'bdj-step');
      li.appendChild(el(doc, 'span', 'bdj-step-no', String(i + 1)));
      li.appendChild(el(doc, 'span', 'bdj-step-text', t));
      stepsEl.appendChild(li);
      return li;
    });
    if (state.focus && !m.meridians.includes(state.focus)) state.focus = '';
    tagsEl.textContent = '';
    tagBtns = m.meridians.map((k) => {
      const b = el(doc, 'button', 'bdj-tag', MERIDIAN_NAMES[k]);
      b.type = 'button';
      b.setAttribute('data-meridian', k);
      b.setAttribute('aria-pressed', 'false');
      b.addEventListener('click', () => {
        state.focus = state.focus === k ? '' : k;
        paintFocus();
        if (!state.playing) renderFrame();
      });
      tagsEl.appendChild(b);
      return b;
    });
    paintFocus();
    state.tipIdx = -1;
    paintStep(0);
  }
  function paintFocus() {
    tagBtns.forEach((b) => {
      const on = b.getAttribute('data-meridian') === state.focus;
      b.classList.toggle('is-focus', on);
      b.setAttribute('aria-pressed', on ? 'true' : 'false');
    });
  }
  function paintStep(i) {
    if (i === state.tipIdx) return;
    state.tipIdx = i;
    stepEls.forEach((li, k) => li.classList.toggle('is-on', k === i));
  }

  function selectMovement(i, userPick) {
    state.idx = ((i % MOVEMENTS.length) + MOVEMENTS.length) % MOVEMENTS.length;
    state.t = 0;
    paintInfo();
    if (userPick) setPlaying(true);
    renderFrame();
  }

  // ---- THREE ----
  let THREE = null; let renderer = null; let scene = null; let camera = null; let rig = null;
  let ro = null; let visibleKeys = new Set();

  function currentTheme() {
    const el = doc && doc.documentElement;
    const raw = el && el.getAttribute && el.getAttribute('data-mh-theme');
    return normalizeMeridianTheme(raw || 'classic');
  }

  function applyBdjTheme() {
    if (!THREE || !scene) return;
    const id = currentTheme();
    if (id === 'classic') {
      scene.background = new THREE.Color(0x182036);
      if (scene.fog) scene.fog.color.setHex(0x182036);
    } else {
      const pal = studioPaletteFor(id);
      const c = doc.createElement('canvas');
      c.width = pal.dither ? 128 : 8;
      c.height = 256;
      fillMeridianStudioCanvas(c.getContext('2d'), c.width, c.height, id, 'day');
      const tex = new THREE.CanvasTexture(c);
      tex.colorSpace = THREE.SRGBColorSpace;
      if (pal.dither) {
        tex.magFilter = THREE.NearestFilter;
        tex.minFilter = THREE.NearestFilter;
        tex.generateMipmaps = false;
      }
      if (scene.background && scene.background.dispose) scene.background.dispose();
      scene.background = tex;
      if (scene.fog) scene.fog.color.setHex(themeHexNumber(pal.stage));
    }
    if (rig && typeof rig.setStudioTheme === 'function') rig.setStudioTheme(id);
  }

  function onMeridianThemeChange() { applyBdjTheme(); }

  async function ensureScene() {
    if (state.ready) return true;
    try {
      THREE = await loadThree();
      const rigMod = await loadRig();
      renderer = new THREE.WebGLRenderer({ canvas, antialias: true, alpha: true });
      renderer.setPixelRatio(Math.min(win.devicePixelRatio || 1, 2));
      scene = new THREE.Scene();
      scene.background = new THREE.Color(0x182036);
      scene.fog = new THREE.Fog(0x182036, 4, 9);
      camera = new THREE.PerspectiveCamera(36, 1, 0.1, 30);
      scene.add(new THREE.HemisphereLight(0xdfe8ff, 0x2a3350, 0.95));
      const key = new THREE.DirectionalLight(0xfff3e0, 1.0);
      key.position.set(2, 3.5, 3);
      scene.add(key);
      const rim = new THREE.DirectionalLight(0x7aa0ff, 0.6);
      rim.position.set(-3, 2, -3);
      scene.add(rim);
      rig = await rigMod.createRig(THREE);
      scene.add(rig.root);
      applyBdjTheme();
      state.ready = true;
      resize();
      if (typeof win.ResizeObserver === 'function') {
        ro = new win.ResizeObserver(resize);
        ro.observe(root);
      }
      return true;
    } catch (err) {
      if (typeof console !== 'undefined') console.warn('[baduanjin] 3D 載入失敗', err);
      breathEl.textContent = '此裝置無法顯示 3D';
      return false;
    }
  }

  function resize() {
    if (!renderer) return;
    const w = Math.max(1, root.clientWidth);
    const h = Math.max(1, root.clientHeight);
    renderer.setSize(w, h, false);
    camera.aspect = w / h;
    // 手機直式：人偶要縮一點，才不會被下方面板蓋住
    state.narrow = w < 720;
    camera.updateProjectionMatrix();
    renderFrame();
  }

  function placeCamera() {
    const yaw = state.yaw * Math.PI / 180;
    const pitch = state.pitch * Math.PI / 180;
    const d = state.dist * (state.narrow ? 1.95 : 1);
    const target = { x: 0, y: 0.85, z: 0 };
    // 霧要跟著鏡頭距離走，手機拉遠後人偶才不會被霧吃掉
    if (scene && scene.fog) { scene.fog.near = d - 0.2; scene.fog.far = d + 5; }
    // 版面位移：桌機把人偶推到面板左邊的空白處，手機推到面板上方
    const w = root.clientWidth; const h = root.clientHeight;
    if (state.narrow) {
      const shiftY = Math.round((panelEl.offsetHeight || h * 0.5) / 2);
      camera.setViewOffset(w, h, 0, shiftY, w, h);
    } else {
      const panelW = panelEl.offsetWidth || Math.min(27 * 16, w * 0.4);
      camera.setViewOffset(w, h, Math.round(panelW / 2), 0, w, h);
    }
    camera.position.set(target.x + Math.sin(yaw) * Math.cos(pitch) * d, target.y + Math.sin(pitch) * d, target.z + Math.cos(yaw) * Math.cos(pitch) * d);
    camera.lookAt(target.x, target.y, target.z);
  }

  function renderFrame() {
    if (!state.ready || !renderer) return;
    const m = MOVEMENTS[state.idx];
    const u = (state.t / m.seconds) % 1;
    rig.setPose(poseAt(m, state.t % m.seconds));
    visibleKeys = state.meridian === 'off' ? new Set() : state.meridian === 'all' ? new Set(Object.keys(MERIDIAN_NAMES)) : new Set(m.meridians);
    if (state.focus) visibleKeys.add(state.focus);
    rig.updateMeridians(state.t + (win.performance ? win.performance.now() / 1000 : 0), visibleKeys, state.focus || '');
    placeCamera();
    if (rig.updateHairFade) rig.updateHairFade(camera);
    renderer.render(scene, camera);
    scrub.value = String(Math.round(u * 1000));
    const b = breathScaleAt(m, u);
    if (breathEl.textContent !== b.label) breathEl.textContent = b.label;
    breathEl.setAttribute('data-breath', b.label);
    breathEl.style.setProperty('--bdj-breath-scale', b.scale.toFixed(3));
    paintStep(tipIndexAt(m, u));
  }

  function tick(now) {
    if (!state.open) return;
    const dt = Math.min(0.1, Math.max(0, (now - (state.last || now)) / 1000));
    state.last = now;
    if (state.playing) {
      state.t += dt * state.speed;
      const m = MOVEMENTS[state.idx];
      if (state.t >= m.seconds) {
        if (state.series) {
          selectMovement(state.idx + 1, false);
        } else {
          state.t -= m.seconds;
        }
      }
    }
    if (typeof state.targetYaw === 'number') {
      let diff = ((state.targetYaw - state.yaw + 540) % 360) - 180;
      if (Math.abs(diff) < 0.5) { state.yaw = state.targetYaw; state.targetYaw = undefined; } else { state.yaw += diff * Math.min(1, dt * 7); }
    }
    renderFrame();
    state.raf = win.requestAnimationFrame(tick);
  }

  // ---- 轉動 / 縮放（拖曳、滾輪、雙指） ----
  const pointers = new Map();
  let pinch = 0;
  canvas.addEventListener('pointerdown', (ev) => {
    pointers.set(ev.pointerId, { x: ev.clientX, y: ev.clientY });
    if (canvas.setPointerCapture) { try { canvas.setPointerCapture(ev.pointerId); } catch (e) { /* noop */ } }
    pinch = 0;
    state.targetYaw = undefined;
  });
  canvas.addEventListener('pointermove', (ev) => {
    const p = pointers.get(ev.pointerId);
    if (!p) return;
    if (pointers.size === 1) {
      state.yaw -= (ev.clientX - p.x) * 0.45;
      state.pitch = Math.max(-10, Math.min(55, state.pitch + (ev.clientY - p.y) * 0.3));
    } else if (pointers.size === 2) {
      pointers.set(ev.pointerId, { x: ev.clientX, y: ev.clientY });
      const [a, b] = [...pointers.values()];
      const dd = Math.hypot(a.x - b.x, a.y - b.y);
      if (pinch) state.dist = Math.max(1.8, Math.min(8, state.dist * (pinch / dd)));
      pinch = dd;
    }
    pointers.set(ev.pointerId, { x: ev.clientX, y: ev.clientY });
    if (!state.playing) renderFrame();
  });
  const endPtr = (ev) => { pointers.delete(ev.pointerId); pinch = 0; };
  canvas.addEventListener('pointerup', endPtr);
  canvas.addEventListener('pointercancel', endPtr);
  canvas.addEventListener('wheel', (ev) => {
    ev.preventDefault();
    state.dist = Math.max(1.8, Math.min(8, state.dist * (1 + Math.sign(ev.deltaY) * 0.08)));
    if (!state.playing) renderFrame();
  }, { passive: false });

  async function open() {
    if (state.open) return;
    state.open = true;
    root.hidden = false;
    openBtn.hidden = true;
    doc.documentElement.classList.add('bdj-lock');
    if (onOpen) onOpen();
    paintInfo();
    paintMeridianMode();
    setPlaying(true);
    const ok = await ensureScene();
    if (!ok || !state.open) return;
    resize();
    state.last = 0;
    state.raf = win.requestAnimationFrame(tick);
  }
  function close() {
    if (!state.open) return;
    state.open = false;
    root.hidden = true;
    openBtn.hidden = false;
    doc.documentElement.classList.remove('bdj-lock');
    if (onClose) onClose();
    if (state.raf) win.cancelAnimationFrame(state.raf);
    state.raf = 0;
  }
  if (doc && typeof doc.addEventListener === 'function') {
    doc.addEventListener(MERIDIAN_THEME_EVENT, onMeridianThemeChange);
  }
  openBtn.addEventListener('click', (ev) => { ev.preventDefault(); ev.stopPropagation(); open(); });
  openBtn.addEventListener('pointerdown', (ev) => ev.stopPropagation());
  q('[data-bdj-close]').addEventListener('click', close);
  doc.addEventListener('keydown', (ev) => {
    if (!state.open) return;
    if (ev.key === 'Escape') close();
    else if (ev.key === ' ' ) { ev.preventDefault(); setPlaying(!state.playing); }
    else if (ev.key === 'ArrowRight') selectMovement(state.idx + 1, true);
    else if (ev.key === 'ArrowLeft') selectMovement(state.idx - 1, true);
  });
  // 網址 #baduanjin 或 ?baduanjin 直接開啟，方便分享
  if (win.location && /baduanjin/i.test((win.location.hash || '') + (win.location.search || ''))) open();

  return {
    open, close, state,
    getRig: () => rig,
    render: () => renderFrame(),
    destroy() {
      close();
      if (doc && typeof doc.removeEventListener === 'function') {
        doc.removeEventListener(MERIDIAN_THEME_EVENT, onMeridianThemeChange);
      }
      if (ro) ro.disconnect();
      if (rig) rig.dispose();
      if (renderer) renderer.dispose();
      openBtn.remove();
      root.remove();
    }
  };
}
