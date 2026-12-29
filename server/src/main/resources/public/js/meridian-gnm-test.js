import * as THREE from './vendor/three.module.min.js';
import { GLTFLoader } from './vendor/GLTFLoader.js';

const DATA_URL = '/meridian-gnm-test-data/gnm-compare-points.json';

const VIEW_PRESETS = {
  front: { yaw: 0,            pitch: 0.03, dist: 3.95, target: [0, 0.86, -0.04] },
  back:  { yaw: Math.PI,      pitch: 0.03, dist: 3.95, target: [0, 0.86, -0.04] },
  left:  { yaw: -Math.PI / 2, pitch: 0.03, dist: 3.95, target: [0, 0.86, -0.04] },
  right: { yaw: Math.PI / 2,  pitch: 0.03, dist: 3.95, target: [0, 0.86, -0.04] },
};

const BACK_CODES = new Set(['GB20', 'GV14', 'BL13', 'BL23', 'GV4']);

const orbit = {
  yaw: VIEW_PRESETS.front.yaw,
  pitch: VIEW_PRESETS.front.pitch,
  dist: VIEW_PRESETS.front.dist,
  target: new THREE.Vector3(...VIEW_PRESETS.front.target),
};

let markersVisible = true;
let selectedCode = null;
let pointsData = [];

const paneMh = document.getElementById('pane-mh');
const paneGnm = document.getElementById('pane-gnm');
const statusMh = document.getElementById('status-mh');
const statusGnm = document.getElementById('status-gnm');
const selectedMain = document.getElementById('selected-main');
const selectedSub = document.getElementById('selected-sub');
const toggleBtn = document.getElementById('toggle-markers');
const resetBtn = document.getElementById('reset-view');
const chipsBox = document.getElementById('point-chips');

function clamp(v, lo, hi) {
  return Math.max(lo, Math.min(hi, v));
}

function fmtMb(bytes) {
  return (bytes / (1024 * 1024)).toFixed(2) + ' MB';
}

function createStudioSoftboxEnv(renderer) {
  const pmrem = new THREE.PMREMGenerator(renderer);
  const envScene = new THREE.Scene();
  envScene.background = new THREE.Color(0x1f2024);

  const addPanel = (col, inten, pos, scale, rot) => {
    const mesh = new THREE.Mesh(
      new THREE.PlaneGeometry(1, 1),
      new THREE.MeshBasicMaterial({ color: new THREE.Color(col).multiplyScalar(inten), side: THREE.DoubleSide })
    );
    mesh.position.set(...pos);
    mesh.scale.set(...scale);
    mesh.rotation.set(...rot);
    envScene.add(mesh);
  };

  addPanel(0xfff4e6, 1.55, [0, 6.5, -1.5], [7, 5.5, 1], [Math.PI / 2, 0, 0]);
  addPanel(0xffefe0, 2.25, [4.5, 2.6, -5.0], [5.0, 6.0, 1], [0.22, -0.72, 0]);
  addPanel(0xdbe8ff, 0.90, [-5.2, 1.8, -3.5], [5.5, 5.5, 1], [0.1, 0.92, 0]);
  addPanel(0xffe9d4, 1.85, [-3.8, 2.5, 4.8], [2.2, 6.5, 1], [0, -2.5, 0]);
  addPanel(0xe6eeff, 1.45, [3.6, 2.2, 4.8], [2.4, 6.2, 1], [0, 2.5, 0]);
  addPanel(0xffe4d6, 0.65, [0, -2.4, -3.2], [6.5, 3.8, 1], [-0.9, 0, 0]);
  addPanel(0xfff0e4, 0.85, [0, 1.4, 6.5], [6.5, 5.5, 1], [0, Math.PI, 0]);

  const rt = pmrem.fromScene(envScene, 0.045);
  pmrem.dispose();
  envScene.traverse((o) => {
    if (o.geometry) o.geometry.dispose();
    if (o.material) o.material.dispose();
  });
  return rt.texture;
}

function createViewer(container, statusEl, key) {
  const renderer = new THREE.WebGLRenderer({ antialias: true, alpha: false, powerPreference: 'high-performance' });
  renderer.toneMapping = THREE.ACESFilmicToneMapping;
  renderer.toneMappingExposure = 0.88;
  renderer.outputColorSpace = THREE.SRGBColorSpace;
  renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
  container.insertBefore(renderer.domElement, container.firstChild);

  const scene = new THREE.Scene();
  scene.background = new THREE.Color(0x28292c);
  scene.environment = createStudioSoftboxEnv(renderer);
  scene.add(new THREE.HemisphereLight(0xfff1e4, 0x3b3532, 0.38));

  const lightTarget = new THREE.Object3D();
  lightTarget.position.set(0, 1.1, 0);
  scene.add(lightTarget);

  for (const [col, inten, pos] of [
    [0xffeedd, 1.42, [1.75, 2.25, -2.55]],
    [0xd9e6ff, 0.40, [-2.5, 1.4, -1.8]],
    [0xffeede, 1.18, [1.55, 2.35, 2.45]],
    [0xe4ecff, 0.64, [-2.1, 2.1, 2.15]],
    [0xffdfd0, 0.24, [0.0, 0.25, -2.6]],
  ]) {
    const l = new THREE.DirectionalLight(col, inten);
    l.position.set(...pos);
    l.target = lightTarget;
    scene.add(l);
  }

  const floor = new THREE.Mesh(
    new THREE.RingGeometry(0.18, 0.52, 48),
    new THREE.MeshBasicMaterial({ color: 0x3b4b63, transparent: true, opacity: 0.24, side: THREE.DoubleSide, depthWrite: false })
  );
  floor.rotation.x = -Math.PI / 2;
  floor.position.set(0, 0.001, -0.04);
  scene.add(floor);

  const camera = new THREE.PerspectiveCamera(28, 1, 0.04, 60);
  const raycaster = new THREE.Raycaster();
  const markerGroup = new THREE.Group();
  scene.add(markerGroup);

  const ringMat = new THREE.MeshBasicMaterial({ color: 0xffffff, side: THREE.DoubleSide, depthTest: false });
  const selectRings = [];

  const viewer = {
    key,
    container,
    statusEl,
    renderer,
    scene,
    camera,
    raycaster,
    markerGroup,
    markerMeshes: [],
    selectRings,
    ringMat,
    ready: false,
    resize() {
      const w = Math.max(1, container.clientWidth);
      const h = Math.max(1, container.clientHeight);
      renderer.setSize(w, h, false);
      camera.aspect = w / h;
      camera.updateProjectionMatrix();
    },
    syncCamera() {
      const cp = Math.cos(orbit.pitch);
      const sp = Math.sin(orbit.pitch);
      const sy = Math.sin(orbit.yaw);
      const cy = Math.cos(orbit.yaw);
      // Model faces -Z so yaw=0 puts camera on -Z side looking at target
      camera.position.set(
        orbit.target.x - orbit.dist * cp * sy,
        orbit.target.y + orbit.dist * sp,
        orbit.target.z - orbit.dist * cp * cy
      );
      camera.lookAt(orbit.target);
      camera.updateMatrixWorld();
      for (const r of selectRings) {
        if (r.visible) r.lookAt(camera.position);
      }
      renderer.render(scene, camera);
    },
  };

  return viewer;
}

const viewers = [
  createViewer(paneMh, statusMh, 'makehuman'),
  createViewer(paneGnm, statusGnm, 'gnm'),
];

function renderAll() {
  for (const v of viewers) v.syncCamera();
}

function resizeAll() {
  for (const v of viewers) v.resize();
  renderAll();
}

function setActiveViewButton(name) {
  document.querySelectorAll('button[data-view]').forEach((b) => {
    b.classList.toggle('active', b.dataset.view === name);
  });
}

function setView(name) {
  const preset = VIEW_PRESETS[name] || VIEW_PRESETS.front;
  orbit.yaw = preset.yaw;
  orbit.pitch = preset.pitch;
  orbit.dist = preset.dist;
  orbit.target.set(...preset.target);
  setActiveViewButton(name);
  renderAll();
}

function setMarkersVisible(vis) {
  markersVisible = Boolean(vis);
  for (const v of viewers) {
    v.markerGroup.visible = markersVisible;
  }
  toggleBtn.classList.toggle('active', markersVisible);
  toggleBtn.setAttribute('aria-pressed', String(markersVisible));
  toggleBtn.textContent = markersVisible ? '穴位標記：顯示' : '穴位標記：隱藏';
  renderAll();
}

function selectPoint(code, autoRotate = false) {
  selectedCode = code;
  const pt = pointsData.find((p) => p.code === code) || null;

  document.querySelectorAll('button.chip').forEach((c) => {
    c.classList.toggle('active', c.dataset.code === code);
  });

  for (const v of viewers) {
    for (const r of v.selectRings) v.markerGroup.remove(r);
    v.selectRings.length = 0;

    for (const m of v.markerMeshes) {
      const isSel = m.userData.code === code;
      m.scale.setScalar(isSel ? 1.45 : 1.0);
      if (isSel) {
        const ring = new THREE.Mesh(new THREE.RingGeometry(0.015, 0.022, 24), v.ringMat);
        ring.position.copy(m.position);
        ring.renderOrder = 20;
        v.markerGroup.add(ring);
        v.selectRings.push(ring);
      }
    }
  }

  if (pt) {
    selectedMain.innerHTML = '';
    const dot = document.createElement('span');
    dot.className = 'dot';
    dot.style.background = pt.color || '#f59e0b';
    const label = document.createElement('strong');
    label.textContent = pt.code + ' ' + pt.name;
    const extra = document.createElement('span');
    extra.className = 'selected-hint';
    extra.textContent = '（' + (pt.meridianName || pt.meridianId) + '・' + pt.region + '）';
    selectedMain.append(dot, label, extra);
    selectedSub.textContent = '兩側模型已同步高亮此穴位';

    if (autoRotate) {
      setView(BACK_CODES.has(pt.code) ? 'back' : 'front');
    } else {
      renderAll();
    }
  } else {
    renderAll();
  }
}

function buildMarkersForViewer(viewer, points, field) {
  const sphereGeo = new THREE.SphereGeometry(0.0105, 16, 12);
  for (const pt of points) {
    const col = new THREE.Color(pt.color || '#f59e0b');
    const mat = new THREE.MeshStandardMaterial({
      color: col,
      emissive: col.clone().multiplyScalar(0.45),
      roughness: 0.35,
      metalness: 0.05,
    });
    const sites = pt[field] || [];
    for (const s of sites) {
      const [x, y, z, nx, ny, nz] = s;
      const mesh = new THREE.Mesh(sphereGeo, mat);
      const nLen = Math.hypot(nx || 0, ny || 0, nz || 0) || 1;
      const off = 0.0055;
      mesh.position.set(x + (nx / nLen) * off, y + (ny / nLen) * off, z + (nz / nLen) * off);
      mesh.userData = { code: pt.code };
      mesh.renderOrder = 10;
      viewer.markerGroup.add(mesh);
      viewer.markerMeshes.push(mesh);
    }
  }
}

function bindControls(viewer) {
  const el = viewer.container;
  const pointers = new Map();
  let lastX = 0;
  let lastY = 0;
  let downX = 0;
  let downY = 0;
  let moved = 0;
  let lastPinchDist = 0;

  el.addEventListener('pointerdown', (e) => {
    el.setPointerCapture(e.pointerId);
    pointers.set(e.pointerId, { x: e.clientX, y: e.clientY });
    if (pointers.size === 1) {
      lastX = downX = e.clientX;
      lastY = downY = e.clientY;
      moved = 0;
    } else if (pointers.size === 2) {
      const pts = Array.from(pointers.values());
      lastPinchDist = Math.hypot(pts[0].x - pts[1].x, pts[0].y - pts[1].y);
    }
  });

  el.addEventListener('pointermove', (e) => {
    if (!pointers.has(e.pointerId)) return;
    pointers.set(e.pointerId, { x: e.clientX, y: e.clientY });

    if (pointers.size === 1) {
      const dx = e.clientX - lastX;
      const dy = e.clientY - lastY;
      lastX = e.clientX;
      lastY = e.clientY;
      moved += Math.hypot(dx, dy);
      orbit.yaw -= dx * 0.01;
      orbit.pitch = clamp(orbit.pitch + dy * 0.008, -0.85, 1.05);
      setActiveViewButton('');
      renderAll();
    } else if (pointers.size === 2) {
      const pts = Array.from(pointers.values());
      const dist = Math.hypot(pts[0].x - pts[1].x, pts[0].y - pts[1].y);
      if (lastPinchDist > 0 && dist > 0) {
        orbit.dist = clamp(orbit.dist * (lastPinchDist / dist), 1.0, 5.5);
        renderAll();
      }
      lastPinchDist = dist;
      moved += 10;
    }
  });

  const endPointer = (e) => {
    const wasSingle = pointers.size === 1;
    pointers.delete(e.pointerId);
    if (pointers.size < 2) lastPinchDist = 0;

    if (wasSingle && moved < 7 && markersVisible && viewer.markerMeshes.length) {
      const rect = viewer.renderer.domElement.getBoundingClientRect();
      const ndc = new THREE.Vector2(
        ((e.clientX - rect.left) / rect.width) * 2 - 1,
        -((e.clientY - rect.top) / rect.height) * 2 + 1
      );
      viewer.raycaster.setFromCamera(ndc, viewer.camera);
      const hits = viewer.raycaster.intersectObjects(viewer.markerMeshes, false);
      if (hits.length > 0 && hits[0].object.userData.code) {
        selectPoint(hits[0].object.userData.code, false);
      }
    }
  };

  el.addEventListener('pointerup', endPointer);
  el.addEventListener('pointercancel', endPointer);

  el.addEventListener('wheel', (e) => {
    e.preventDefault();
    const factor = e.deltaY > 0 ? 1.08 : 0.92;
    orbit.dist = clamp(orbit.dist * factor, 1.0, 5.5);
    renderAll();
  }, { passive: false });
}

for (const v of viewers) bindControls(v);

document.querySelectorAll('button[data-view]').forEach((btn) => {
  btn.addEventListener('click', () => setView(btn.dataset.view));
});
toggleBtn.addEventListener('click', () => setMarkersVisible(!markersVisible));
resetBtn.addEventListener('click', () => setView('front'));

window.addEventListener('resize', resizeAll);

function prepareMakeHuman(root) {
  root.traverse((o) => {
    if (!o.isMesh) return;
    const name = (o.name || '').toLowerCase();
    // Hide all coverup clothes and alternate underwear sets so torso/back acupoints are unobstructed
    if (
      name.includes('coverup_') ||
      name.includes('_triangle') ||
      name.includes('_sport') ||
      name.includes('_bandeau')
    ) {
      o.visible = false;
    }
  });
}

function loadGlb(loader, url, statusEl, label) {
  return new Promise((resolve, reject) => {
    loader.load(
      url,
      resolve,
      (xhr) => {
        if (xhr && xhr.total > 0) {
          const pct = Math.min(99, Math.round((xhr.loaded / xhr.total) * 100));
          statusEl.textContent = '載入 ' + label + '… ' + pct + '%';
        }
      },
      reject
    );
  });
}

async function init() {
  resizeAll();
  const resp = await fetch(DATA_URL);
  if (!resp.ok) throw new Error('無法載入對照資料（HTTP ' + resp.status + '）');
  const data = await resp.json();
  pointsData = data.points || [];

  // Populate stats table
  const mh = data.models.makehuman;
  const gnm = data.models.gnm;
  document.getElementById('st-mh-verts').textContent =
    mh.vertices.toLocaleString('en-US') + '（皮膚）／' + mh.totalVertices.toLocaleString('en-US') + '（含髮衣）';
  document.getElementById('st-gnm-verts').textContent =
    gnm.vertices.toLocaleString('en-US') + '（單一整合網格）';
  document.getElementById('st-mh-joints').textContent = mh.joints + ' 根骨骼';
  document.getElementById('st-gnm-joints').textContent =
    gnm.joints + ' 控制關節（+ ' + gnm.twistHelperJoints + ' 防扭轉輔助）';
  document.getElementById('st-mh-size').textContent =
    fmtMb(mh.glbBytes) + ' GLB（含外部貼圖 ' + fmtMb(mh.totalAssetBytes) + '）';
  document.getElementById('st-gnm-size').textContent =
    fmtMb(gnm.glbBytes) + ' GLB（未壓縮，免 WASM）';
  document.getElementById('st-mh-height').textContent = mh.heightMeters.toFixed(3) + ' m';
  document.getElementById('st-gnm-height').textContent = gnm.heightMeters.toFixed(3) + ' m（預設自然站姿）';

  // Populate acupoint chips
  for (const pt of pointsData) {
    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'chip';
    btn.dataset.code = pt.code;
    const dot = document.createElement('span');
    dot.className = 'dot';
    dot.style.background = pt.color || '#f59e0b';
    btn.append(dot, document.createTextNode(pt.code + ' ' + pt.name));
    btn.addEventListener('click', () => selectPoint(pt.code, true));
    chipsBox.appendChild(btn);
  }

  const loader = new GLTFLoader();
  await Promise.all([
    loadGlb(loader, mh.url, statusMh, '目前模型')
      .then((gltf) => {
        prepareMakeHuman(gltf.scene);
        viewers[0].scene.add(gltf.scene);
        buildMarkersForViewer(viewers[0], pointsData, 'mhPts');
        viewers[0].ready = true;
        statusMh.hidden = true;
        renderAll();
      })
      .catch((err) => {
        statusMh.textContent = '目前模型載入失敗：' + (err && err.message ? err.message : String(err));
      }),
    loadGlb(loader, gnm.url, statusGnm, 'GNM Body')
      .then((gltf) => {
        viewers[1].scene.add(gltf.scene);
        buildMarkersForViewer(viewers[1], pointsData, 'gnmPts');
        viewers[1].ready = true;
        statusGnm.hidden = true;
        renderAll();
      })
      .catch((err) => {
        statusGnm.textContent = 'GNM Body 載入失敗：' + (err && err.message ? err.message : String(err));
      }),
  ]);

  window.__gnmCompare = {
    setView,
    setMarkersVisible,
    selectPoint,
    isReady: () => viewers.every((v) => v.ready),
  };
}

init().catch((err) => {
  statusMh.textContent = '初始化失敗：' + (err && err.message ? err.message : String(err));
  statusGnm.textContent = statusMh.textContent;
});
