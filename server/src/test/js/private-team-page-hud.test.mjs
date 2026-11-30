import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');
const { taskProgressFromTiger } = await loadPublicModule('private-team-office.js');
const {
  deployVersionLabel,
  showGuestMonitorHintToast,
  dismissGuestMonitorHintToast,
  GUEST_MONITOR_HINT_TEXT,
  GUEST_MONITOR_HINT_MS,
  GUEST_MONITOR_HINT_TOAST_CLASS,
  GUEST_MONITOR_HINT_PULSE_CLASS,
  syncPrivateTeamPageViewport,
  bindPrivateTeamPageViewport,
  PRIVATE_TEAM_FLOORS,
  PRIVATE_TEAM_PIPELINE_FLOOR,
  isDownloadHudVisibleForFloor,
  syncDownloadHudVisibility,
  isFloorHudVisibleForFloor,
  syncFloorHudVisibility
} = await loadPublicModule('private-team-page.js');

test('私人女秘書 HUD 標記與身分文案', () => {
  const js = readFileSync(join(publicRoot, 'js/private-team-page.js'), 'utf8');
  assert.match(js, /class="pt-hud-task"[^>]*data-pt-task-btn/);
  assert.match(js, /data-pt-secretary-avatar/);
  assert.match(js, /secretary-avatar\.webp/);
  assert.match(js, /alt="" aria-hidden="true"/);
  assert.match(js, /data-pt-auth-label/);
  assert.match(js, /訪客・點此登入/);
  assert.match(js, /data-pt-task-bar/);
  assert.match(js, /今日完成/);
  assert.doesNotMatch(js, /pt-a-badge/);
  assert.doesNotMatch(js, /data-pt-identity-toggle/);
  assert.doesNotMatch(js, /pt-hud-tr/);
  assert.match(js, /taskProgressFromTiger/);
  assert.doesNotMatch(js, /先登入才能看任務/);
  assert.doesNotMatch(js, /data-pt-task-hint/);
  assert.match(js, /data-pt-auth-menu/);
  assert.match(js, /pt-hud-id-logout/);
  assert.match(js, /win\.PUNCHCLOCK_USERNAME/);
  assert.match(js, /target === 'monitor'/);
  assert.match(js, /showGuestMonitorHintToast/);
  assert.match(js, /請先從左上角登入/);
  assert.match(js, /if \(target === 'monitor'\)[\s\S]*showGuestMonitorHintToast/);
  assert.doesNotMatch(js, /if \(target === 'monitor'\)[\s\S]*pendingOpenTasksAfterLogin = true/);
  assert.doesNotMatch(js, /pt-hud-identity/);
  assert.doesNotMatch(js, /AUTH_ABBREV/);
  assert.match(js, /data-pt-open-download/);
  assert.match(js, /aria-label="下載 App"/);
  assert.match(js, /title="下載 App"/);
  assert.doesNotMatch(js, /pt-hud-dl-label/);
  const css = readFileSync(join(publicRoot, 'css/private-team.css'), 'utf8');
  assert.doesNotMatch(css, /pt-hud-dl-label/);
  assert.doesNotMatch(js, /href="\/download"/);
  assert.doesNotMatch(js, /data-pt-daynight/);
  assert.doesNotMatch(js, /punchclock-private-team-day/);
});

function miniDocForGuestHint() {
  const nodes = [];
  function el(tag) {
    const n = {
      tagName: String(tag).toUpperCase(),
      className: '',
      childNodes: [],
      children: [],
      attributes: {},
      textContent: '',
      parentNode: null,
      classList: {
        add(c) {
          const parts = n.className.split(/\s+/).filter(Boolean);
          if (!parts.includes(c)) parts.push(c);
          n.className = parts.join(' ');
        },
        remove(c) {
          n.className = n.className.split(/\s+/).filter((x) => x && x !== c).join(' ');
        },
        contains(c) {
          return n.className.split(/\s+/).includes(c);
        }
      },
      removeChild(c) {
        const i = this.childNodes.indexOf(c);
        if (i >= 0) this.childNodes.splice(i, 1);
        const j = this.children.indexOf(c);
        if (j >= 0) this.children.splice(j, 1);
        c.parentNode = null;
        c.parent = null;
        return c;
      },
      appendChild(c) {
        this.childNodes.push(c);
        this.children.push(c);
        c.parentNode = this;
        c.parent = this;
        return c;
      },
      addEventListener() {},
      setAttribute(k, v) {
        this.attributes[k] = v;
      },
      getAttribute(k) {
        return this.attributes[k];
      }
    };
    nodes.push(n);
    return n;
  }
  const body = el('body');
  const badge = el('button');
  badge.className = 'pt-hud-task';
  badge.setAttribute('data-pt-task-btn', '');
  return {
    createElement: el,
    body,
    badge,
    nodes,
    addEventListener() {},
    removeEventListener() {},
    querySelector(sel) {
      if (sel === '[data-pt-guest-monitor-hint]') {
        return nodes.find((n) => n.attributes['data-pt-guest-monitor-hint']) || null;
      }
      if (sel === '[data-pt-task-btn]') {
        return nodes.find((n) => Object.prototype.hasOwnProperty.call(n.attributes, 'data-pt-task-btn')) || null;
      }
      return null;
    }
  };
}

test('訪客螢幕提示 toast', () => {
  const css = readFileSync(join(publicRoot, 'css/private-team.css'), 'utf8');
  assert.match(css, /\.pt-guest-hint-toast/);
  assert.match(css, /background:\s*linear-gradient\([^)]*#163a70[^)]*#102548\)/);
  assert.match(css, /\.pt-guest-hint-toast[^{]*\{[^}]*border:\s*2px solid #c9a64a/);
  assert.match(css, /\.pt-guest-hint-toast[^{]*\{[^}]*color:\s*#f8fbff/);
  assert.match(css, /\.pt-guest-hint-toast[^{]*\{[^}]*top:\s*max\(/);
  assert.match(css, /\.pt-guest-hint-toast[^{]*\{[^}]*bottom:\s*auto/);
  assert.doesNotMatch(
    css.slice(css.indexOf('.pt-guest-hint-toast')),
    /var\(--maple-(?:white|ink|navy)\)(?!,)/
  );

  const timers = [];
  let nextId = 1;
  const win = {
    setTimeout(fn, ms) {
      const id = nextId++;
      timers.push({ id, fn, ms, cleared: false });
      return id;
    },
    clearTimeout(id) {
      const t = timers.find((x) => x.id === id);
      if (t) t.cleared = true;
    }
  };

  const doc = miniDocForGuestHint();
  const wrap = showGuestMonitorHintToast(doc, win);
  assert.ok(wrap);
  assert.equal(wrap.attributes['data-pt-guest-monitor-hint'], '1');
  assert.equal(wrap.attributes.role, 'status');
  assert.equal(wrap.attributes['aria-live'], 'polite');
  assert.ok((wrap.className || '').includes(GUEST_MONITOR_HINT_TOAST_CLASS));
  const msg = wrap.childNodes.find((c) => (c.className || '').includes('dev-login-toast-msg'));
  assert.equal(msg.textContent, GUEST_MONITOR_HINT_TEXT);
  assert.equal(timers.length, 1);
  assert.equal(timers[0].ms, GUEST_MONITOR_HINT_MS);
  assert.equal(GUEST_MONITOR_HINT_MS, 4000);
  assert.ok(doc.badge.classList.contains(GUEST_MONITOR_HINT_PULSE_CLASS));

  const firstFn = timers[0].fn;
  showGuestMonitorHintToast(doc, win);
  assert.equal(timers[0].cleared, true);
  assert.equal(doc.body.childNodes.length, 1);
  firstFn();
  assert.equal(doc.body.childNodes.length, 1);
  assert.ok(doc.badge.classList.contains(GUEST_MONITOR_HINT_PULSE_CLASS));

  dismissGuestMonitorHintToast(doc);
  assert.equal(doc.body.childNodes.length, 0);
  assert.equal(timers[1].cleared, true);
  assert.equal(doc.badge.classList.contains(GUEST_MONITOR_HINT_PULSE_CLASS), false);
});

test('任務細條僅在有公開計數時顯示', () => {
  assert.equal(taskProgressFromTiger({ active: [], completedToday: [] }), null);
  const onlyActive = taskProgressFromTiger({ active: [{ issue: 1 }], completedToday: [] });
  assert.deepEqual(onlyActive, { completed: 0, total: 1, fraction: 0 });
});

test('左下部署版本列僅標明網站與時間', () => {
  const js = readFileSync(join(publicRoot, 'js/private-team-page.js'), 'utf8');
  const css = readFileSync(join(publicRoot, 'css/private-team.css'), 'utf8');
  const html = readFileSync(join(publicRoot, 'index.html'), 'utf8');
  assert.match(js, /網站 v/);
  assert.doesNotMatch(js, /App v/);
  assert.match(html, /PUNCHCLOCK_CLIENT_VERSION/);
  assert.match(html, /viewport-fit=cover/);
  assert.match(js, /syncPrivateTeamPageViewport/);
  assert.match(js, /bindPrivateTeamPageViewport/);
  assert.match(css, /\.private-team-page\.lab-office-root\.is-page[\s\S]*justify-content:\s*flex-start/);
  assert.match(css, /--pt-vv-height/);
  assert.match(css, /\.pt-hud-deploy-ver[\s\S]*font-size:\s*0\.72rem/);
  assert.match(css, /\.pt-hud-deploy-ver[\s\S]*rgba\(248,\s*251,\s*255,\s*0\.78\)/);
  assert.match(css, /\.pt-hud-deploy-ver[\s\S]*white-space:\s*nowrap/);
  assert.match(
    css,
    /@media \(max-width:\s*520px\)[\s\S]*\.pt-hud-deploy-ver[\s\S]*white-space:\s*normal/
  );
  const win = {
    PUNCHCLOCK_SERVER_VERSION: '4.0.0',
    PUNCHCLOCK_SERVER_BUILD_TIME: '2026-11-23 20:16',
    PUNCHCLOCK_CLIENT_VERSION: '4.0.2'
  };
  assert.equal(deployVersionLabel(win), '網站 v4.0.0 · 2026-11-23 20:16');
  assert.equal(deployVersionLabel(win, { compact: true }), '網站 v4.0.0 · 11-23 20:16');
  assert.equal(
    deployVersionLabel({ ...win, PUNCHCLOCK_CLIENT_VERSION: '' }),
    '網站 v4.0.0 · 2026-11-23 20:16'
  );
  assert.equal(
    deployVersionLabel({ ...win, PUNCHCLOCK_CLIENT_VERSION: '' }, { compact: true }),
    '網站 v4.0.0 · 11-23 20:16'
  );
});

test('visualViewport 同步設定首頁高度與頂部偏移', () => {
  const root = { style: { setProperty() {}, removeProperty() {} } };
  const calls = [];
  root.style.setProperty = (k, v) => calls.push([k, v]);
  const win = {
    innerHeight: 800,
    visualViewport: { height: 700, offsetTop: 44, addEventListener() {}, removeEventListener() {} },
    addEventListener() {},
    removeEventListener() {}
  };
  syncPrivateTeamPageViewport({ getElementById() {} }, win, root);
  assert.ok(calls.some(([k, v]) => k === '--pt-vv-height' && v === '700px'));
  assert.ok(calls.some(([k, v]) => k === '--pt-vv-offset-top' && v === '44px'));
  calls.length = 0;
  const unbind = bindPrivateTeamPageViewport({ getElementById() {} }, win, root);
  assert.ok(calls.length >= 2);
  unbind();
});
test('今日完成進度列沒資料時顯示「—」佔位、不再 hidden；讀取失敗會重試', async () => {
  const pageSrc = readFileSync(new URL('../../main/resources/public/js/private-team-page.js', import.meta.url), 'utf8');
  assert.match(pageSrc, /taskBarCount\.textContent = '—'/);
  assert.doesNotMatch(pageSrc, /taskBarRow\.hidden = true/);
  assert.match(pageSrc, /fetchOfficePublicWithRetry/);
  assert.match(pageSrc, /scheduleOfficeRecheck/);
  const office = await loadPublicModule('private-team-office.js');
  const okBody = { success: true, characters: { tiger: { status: '工作中', active: [{}], completedToday: [{}] } } };
  let calls = 0;
  const waits = [];
  const fetchFn = async () => {
    calls++;
    if (calls === 1) throw new Error('cold start');
    if (calls === 2) return { ok: false, json: async () => ({}) };
    if (calls === 3) return { ok: true, json: async () => { throw new Error('html'); } };
    return { ok: true, json: async () => okBody };
  };
  const body = await office.fetchOfficePublicWithRetry(fetchFn, { sleep: async (ms) => waits.push(ms) });
  assert.equal(body, okBody);
  assert.equal(calls, 4);
  assert.deepEqual(waits, [1500, 4000, 9000]);
  const never = await office.fetchOfficePublicWithRetry(async () => ({ ok: false }), { sleep: async () => {}, delays: [1, 1] });
  assert.equal(never, null);
});

const { privateTeamOverlaysPauseScene } = await loadPublicModule('private-team-page.js');

test('打開工作狀態或 Oki 面板時要暫停 3D', () => {
  assert.deepEqual(privateTeamOverlaysPauseScene({}), { animationPaused: false, renderOnChange: false });
  assert.deepEqual(privateTeamOverlaysPauseScene({ cardOpen: true }), { animationPaused: true, renderOnChange: false });
  assert.deepEqual(privateTeamOverlaysPauseScene({ okiCardOpen: true }), { animationPaused: true, renderOnChange: false });
  assert.deepEqual(privateTeamOverlaysPauseScene({ modalPaused: true }), { animationPaused: true, renderOnChange: false });
});

test('進管線室時一樓場景完全暫停（不在背後偷畫）', () => {
  assert.deepEqual(privateTeamOverlaysPauseScene({ pipelineOpen: true }), { animationPaused: true, renderOnChange: false });
  assert.deepEqual(privateTeamOverlaysPauseScene({ pipelineOpen: true, tvInWallOpen: true }), { animationPaused: true, renderOnChange: false });
});

test('樓層選單只剩二樓與一樓，超時空改由傳送門進出', () => {
  assert.deepEqual(PRIVATE_TEAM_FLOORS.map((f) => f.floor), [2, 1]);
  assert.equal(PRIVATE_TEAM_FLOORS[0].label, '二樓');
  assert.equal(PRIVATE_TEAM_FLOORS[0].name, '經絡研習室');
  assert.equal(PRIVATE_TEAM_FLOORS[1].label, '一樓');
  assert.equal(PRIVATE_TEAM_FLOORS[1].name, '辦公室');
  assert.ok(!PRIVATE_TEAM_FLOORS.some((f) => f.floor === 3 || f.label === '超時空' || f.label === '三樓'));
  assert.equal(PRIVATE_TEAM_PIPELINE_FLOOR.floor, 3);
  assert.equal(PRIVATE_TEAM_PIPELINE_FLOOR.label, '超時空');
  assert.equal(PRIVATE_TEAM_PIPELINE_FLOOR.name, '管線室');
  const js = readFileSync(join(publicRoot, 'js/private-team-page.js'), 'utf8');
  assert.match(js, /data-pt-floor-menu/);
  assert.match(js, /PRIVATE_TEAM_FLOORS\.map\(\s*\(f\) =>/);
  assert.doesNotMatch(js, /data-pt-floor-go="3"/);
  assert.match(js, /if \(n === 3\) \{\s*openPipelineRoom\(\);/);
  assert.match(js, /target === 'pipeline-portal'/);
  assert.match(js, /goFloor\(3\)/);
  assert.match(js, /const name = cur === 3 \? '超時空'/);
});

test('超時空隱藏樓層鈕與選單，一樓二樓仍顯示', () => {
  assert.equal(isFloorHudVisibleForFloor(1), true);
  assert.equal(isFloorHudVisibleForFloor(2), true);
  assert.equal(isFloorHudVisibleForFloor(3), false);
  assert.equal(isFloorHudVisibleForFloor('3'), false);
  assert.equal(isFloorHudVisibleForFloor('1'), true);

  const wrap = {
    hidden: false,
    attrs: {},
    setAttribute(k, v) {
      this.attrs[k] = v;
    },
    removeAttribute(k) {
      delete this.attrs[k];
    }
  };
  assert.equal(syncFloorHudVisibility(null, 1), false);
  assert.equal(syncFloorHudVisibility(wrap, 1), true);
  assert.equal(wrap.hidden, false);
  assert.equal(wrap.attrs['aria-hidden'], undefined);
  assert.equal(syncFloorHudVisibility(wrap, 2), true);
  assert.equal(wrap.hidden, false);
  assert.equal(syncFloorHudVisibility(wrap, 3), false);
  assert.equal(wrap.hidden, true);
  assert.equal(wrap.attrs['aria-hidden'], 'true');
  assert.equal(syncFloorHudVisibility(wrap, 1), true);
  assert.equal(wrap.hidden, false);

  const js = readFileSync(join(publicRoot, 'js/private-team-page.js'), 'utf8');
  const css = readFileSync(join(publicRoot, 'css/private-team.css'), 'utf8');
  assert.match(js, /syncFloorHudVisibility\(floorWrap, cur\)/);
  assert.match(js, /const canShow = isFloorHudVisibleForFloor\(currentFloor\(\)\)/);
  assert.match(js, /if \(pipelineOpen && !cardOpen && !okiCardOpen\) \{[\s\S]*?closePipelineRoom\(\{ transition: true \}\)/);
  assert.match(css, /\[data-private-team-stage\]\.pt-pipe-open \.pt-floor-wrap \{[\s\S]*display: none/);
  assert.match(css, /\.pt-floor-wrap\[hidden\] \{[\s\S]*display: none/);
  assert.doesNotMatch(css, /pt-pipe-open button\.pt-hud-floor/);
});

test('右上下載鈕只在一樓顯示，二樓與超時空隱藏', () => {
  assert.equal(isDownloadHudVisibleForFloor(1), true);
  assert.equal(isDownloadHudVisibleForFloor(2), false);
  assert.equal(isDownloadHudVisibleForFloor(3), false);
  assert.equal(isDownloadHudVisibleForFloor('1'), true);
  assert.equal(isDownloadHudVisibleForFloor('2'), false);
  assert.equal(isDownloadHudVisibleForFloor(undefined), false);

  const btn = {
    hidden: false,
    attrs: {},
    setAttribute(k, v) {
      this.attrs[k] = v;
    },
    removeAttribute(k) {
      delete this.attrs[k];
    }
  };
  assert.equal(syncDownloadHudVisibility(null, 1), false);
  assert.equal(syncDownloadHudVisibility(btn, 1), true);
  assert.equal(btn.hidden, false);
  assert.equal(btn.attrs['aria-hidden'], undefined);
  assert.equal(syncDownloadHudVisibility(btn, 2), false);
  assert.equal(btn.hidden, true);
  assert.equal(btn.attrs['aria-hidden'], 'true');
  assert.equal(syncDownloadHudVisibility(btn, 3), false);
  assert.equal(btn.hidden, true);
  assert.equal(syncDownloadHudVisibility(btn, 1), true);
  assert.equal(btn.hidden, false);
  assert.equal(btn.attrs['aria-hidden'], undefined);

  const js = readFileSync(join(publicRoot, 'js/private-team-page.js'), 'utf8');
  const css = readFileSync(join(publicRoot, 'css/private-team.css'), 'utf8');
  assert.match(js, /syncDownloadHudVisibility\(downloadBtn, cur\)/);
  assert.match(js, /if \(!showDl && closeDownload\) closeDownload\(\)/);
  assert.match(js, /paintFloorBtn\(typeof scene\.getFloor === 'function' \? scene\.getFloor\(\) : currentFloor\(\)\)/);
  assert.match(css, /button\.pt-hud-sq\[hidden\] \{\s*display: none;/);
  assert.match(css, /\.pt-hud-actions \{[\s\S]*justify-content: flex-end;/);
});

test('傳送門與 goFloor(3) 仍進管線室，選單不再列出超時空', () => {
  const room = readFileSync(join(publicRoot, 'js/private-team-pipeline-room.js'), 'utf8');
  assert.match(room, /'超時空・管線室'/);
  assert.doesNotMatch(room, /三樓・管線室/);
  const js = readFileSync(join(publicRoot, 'js/private-team-page.js'), 'utf8');
  assert.doesNotMatch(js, /data-pt-pipe-btn/);
  assert.match(js, /data-pt-floor-menu/);
  assert.match(js, /data-pt-floor-go=/);
  assert.doesNotMatch(js, /data-pt-floor-go="3"/);
  assert.match(js, /if \(n === 3\) \{\s*openPipelineRoom\(\);/);
  assert.match(js, /target === 'pipeline-portal'/);
  assert.match(js, /goFloor\(3\)/);
  assert.match(js, /if \(pipelineOpen\) \{\s*Promise\.resolve\(closePipelineRoom\(\{ transition: true \}\)\)\.then\(finishOfficeFloor\);/);
  assert.match(js, /transition\.cover\('pipeline'/);
  assert.match(js, /pipelineRoom\.destroy\(\)/);
});

test('換樓層要關掉竹簡、原文卡、一樓電視，並只讓該樓物件可點', () => {
  const js = readFileSync(join(publicRoot, 'js/private-team-page.js'), 'utf8');
  const input = readFileSync(join(publicRoot, 'js/private-team-scene-build-input.js'), 'utf8');
  const css = readFileSync(join(publicRoot, 'css/private-team.css'), 'utf8');
  const neijing = readFileSync(join(publicRoot, 'js/private-team-2f-neijing.js'), 'utf8');
  assert.match(js, /function closeFirstFloorOverlays\(\)/);
  assert.match(js, /function dismissSecondFloorOverlays\(\)/);
  assert.match(js, /tvPlayer\.close\(\)/);
  assert.match(js, /closeFirstFloorOverlays\(\);\s*if \(n !== 2\) dismissSecondFloorOverlays\(\);/);
  assert.match(js, /openPipelineRoom[\s\S]*closeFirstFloorOverlays\(\);\s*dismissSecondFloorOverlays\(\);/);
  assert.match(js, /restoreSecondFloorOverlaysIfNeeded\(\)/);
  assert.match(input, /pickRoleForFloor\(floor, role2, roles\)/);
  assert.match(input, /if \(floor === 3\) return null;/);
  assert.match(neijing, /pt-2f-neijing-shelf-body/);
  assert.match(neijing, /pt-2f-neijing-card-body/);
  assert.match(css, /\.pt-2f-neijing-shelf \{[\s\S]*display: flex;[\s\S]*overflow: hidden;/);
  assert.match(css, /\.pt-2f-neijing-shelf-body,[\s\S]*overflow: auto;/);
  assert.match(css, /\.pt-pipe-open \.pt-2f-neijing-shelf/);
});

test('牆上電視播放時改為有變化才畫，但面板開著仍完整暫停', () => {
  assert.deepEqual(privateTeamOverlaysPauseScene({ tvInWallOpen: true }), {
    animationPaused: false,
    renderOnChange: true
  });
  assert.deepEqual(privateTeamOverlaysPauseScene({ tvInWallOpen: true, cardOpen: true }), {
    animationPaused: true,
    renderOnChange: false
  });
});

test('打開／關閉工作狀態會同步場景暫停', () => {
  const js = readFileSync(join(publicRoot, 'js/private-team-page.js'), 'utf8');
  assert.match(js, /function applyScenePower\(/);
  assert.match(js, /function openStatusCard\(\) \{[\s\S]{0,400}applyScenePower\(\)/);
  assert.match(js, /function closeStatusCard\(\) \{[\s\S]{0,500}applyScenePower\(\)/);
  assert.match(js, /setSceneAnimationPaused\(paused\) \{\s*modalPaused = !!paused;\s*applyScenePower\(\);/);
});

test('潛水方向盤：左搖桿上下是上浮下潛，右鈕是游遠游近，桌面改顯示鍵盤提示', () => {
  const js = readFileSync(join(publicRoot, 'js/private-team-page.js'), 'utf8');
  const css = readFileSync(join(publicRoot, 'css/private-team.css'), 'utf8');
  assert.match(js, /class="pt-hud-swim" data-pt-swim-pad/);
  assert.match(js, /class="pt-hud-swim-pad"/);
  assert.match(js, /class="pt-hud-swim-dot"/);
  assert.match(js, /pt-hud-swim-up"[^>]*data-pt-swim-axis="y" data-pt-swim-dir="1"/);
  assert.match(js, /pt-hud-swim-down"[^>]*data-pt-swim-axis="y" data-pt-swim-dir="-1"/);
  assert.match(js, /aria-label="上浮"/);
  assert.match(js, /title="上浮（W／↑）"/);
  assert.match(js, /aria-label="下潛"/);
  assert.match(js, /pt-hud-swim-far"[^>]*data-pt-swim-axis="z" data-pt-swim-dir="1"/);
  assert.match(js, /pt-hud-swim-near"[^>]*data-pt-swim-axis="z" data-pt-swim-dir="-1"/);
  assert.match(js, /aria-label="游遠，往缸深處游"/);
  assert.match(js, /aria-label="游近，往鏡頭游"/);
  assert.match(js, /pt-hud-swim-depth-label">遠/);
  assert.match(js, /pt-hud-swim-depth-label">近/);
  assert.match(js, /SWIM_FAR_SVG/);
  assert.match(js, /SWIM_NEAR_SVG/);
  assert.match(js, /pt-hud-swim-keys/);
  assert.match(js, /W／↑ 上浮・S／↓ 下潛・A D 左右・E 游遠・Q 游近/);
  assert.doesNotMatch(js, /W A S D 移動/);
  assert.doesNotMatch(js, /aria-label="向前"/);
  assert.doesNotMatch(js, /鏡頭縮放|拉近|拉遠鏡頭/);
  assert.match(js, /classList\.add\('is-pressed'\)/);
  assert.doesNotMatch(js, />前<\/button>/);
  assert.doesNotMatch(js, />左<\/button>/);
  assert.doesNotMatch(js, /class="pt-hud-sq pt-hud-swim-btn"/);
  assert.match(css, /border: 2px solid #c9a64a/);
  assert.match(css, /\.pt-hud-swim-pad \{[\s\S]*width: 124px/);
  assert.match(css, /\.pt-hud-swim-pad \{[\s\S]*border-radius: 50%/);
  assert.match(css, /rgba\(30, 77, 140, 0\.46\)/);
  assert.match(css, /button\.pt-hud-swim-btn\.is-pressed/);
  assert.match(css, /min-height: 44px/);
  assert.match(css, /\.pt-hud-swim-vert \.pt-hud-swim-btn \{[\s\S]*flex-direction: column/);
  assert.match(css, /safe-area-inset-left/);
  assert.match(css, /@media \(min-width: 521px\) and \(pointer: fine\)/);
  assert.match(css, /\.pt-hud-swim-keys \{[\s\S]*display: block/);
});
