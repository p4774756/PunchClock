import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const sim = await loadPublicModule('pixel-aquarium-sim.js');
const art = await loadPublicModule('pixel-aquarium-art.js');
const raising = await loadPublicModule('pixel-aquarium-raising.js');
const drawer = await loadPublicModule('pixel-aquarium-drawer.js');

function run(state, seconds, dt = 1 / 60) {
  const n = Math.round(seconds / dt);
  for (let i = 0; i < n; i++) {
    sim.stepAquarium(state, dt);
    raising.stepRaisingFx(state, dt);
  }
  return state;
}

test('成長門檻與解鎖魚種對齊後端常數', () => {
  assert.equal(raising.XP_PER_FEED, 4);
  assert.equal(raising.growthStageForXp(0), 'fry');
  assert.equal(raising.growthStageName('fry'), '幼魚');
  assert.equal(raising.growthScaleForXp(0), 0.82);
  assert.equal(raising.levelForXp(0), 1);
  assert.deepEqual(raising.unlockedSpeciesForXp(23), []);
  assert.deepEqual(raising.unlockedSpeciesForXp(24), ['puffer']);
  assert.equal(raising.growthStageForXp(24), 'growing');
  assert.equal(raising.growthStageName('growing'), '成長');
  assert.deepEqual(raising.unlockedSpeciesForXp(60), ['puffer', 'angelfish']);
  assert.equal(raising.growthStageForXp(60), 'mature');
  assert.equal(raising.growthStageName('mature'), '成熟');
  assert.deepEqual(raising.unlockedSpeciesForXp(120), ['puffer', 'angelfish', 'turtle']);
  assert.equal(raising.levelForXp(120), 4);
});

test('套用養成進度會讓魚微幅長大並解鎖河豚、神仙魚、小海龜', () => {
  const s = sim.createAquarium({ width: 256, height: 160, seed: 11 });
  const before = s.fish.length;
  raising.applyRaisingToAquarium(s, { xp: 24, unlockedSpecies: ['puffer'] });
  assert.equal(s.fish.filter((f) => f.kind === 'puffer').length, 1);
  assert.ok(s.fish.every((f) => f.scale === 0.94 && f.stage === 'growing'));
  raising.applyRaisingToAquarium(s, { xp: 120, unlockedSpecies: ['puffer', 'angelfish', 'turtle'] });
  const kinds = s.fish.map((f) => f.kind);
  assert.equal(kinds.filter((k) => k === 'puffer').length, 1);
  assert.equal(kinds.filter((k) => k === 'angelfish').length, 1);
  assert.equal(kinds.filter((k) => k === 'turtle').length, 1);
  assert.equal(s.fish.length, before + 3);
  assert.ok(s.fish.every((f) => f.scale === 1.08 && f.stage === 'mature'));
  // 再套用一次不會重複加魚
  raising.applyRaisingToAquarium(s, { xp: 120, unlockedSpecies: ['puffer', 'angelfish', 'turtle'] });
  assert.equal(s.fish.length, before + 3);
  run(s, 2);
  for (const f of s.fish) {
    const b = sim.fishBounds(s, f, true);
    assert.ok(f.cx >= b.minX - 1e-6 && f.cx <= b.maxX + 1e-6, f.kind + ' 出界');
  }
});

test('新魚種精靈格尺寸對齊模擬且有擺尾／划水動畫', () => {
  for (const kind of ['puffer', 'angelfish', 'turtle']) {
    const g0 = art.spriteGrid(kind, 0);
    const g1 = art.spriteGrid(kind, 1);
    assert.equal(g0.length, sim.FISH_SPECS[kind].h, kind + ' 高');
    assert.equal(g0[0].length, sim.FISH_SPECS[kind].w, kind + ' 寬');
    assert.notDeepEqual(g0, g1, kind + ' 要有兩格動畫');
    const colors = g0.flat().filter(Boolean);
    assert.ok(colors.length > 10, kind + ' 要畫到身體');
  }
  assert.ok(art.spriteGrid('puffer', 0).flat().includes('#f4d27a'), '河豚是暖黃');
  assert.ok(art.spriteGrid('angelfish', 0).flat().includes('#d9e7ff'), '神仙魚有銀白');
  assert.ok(art.spriteGrid('turtle', 0).flat().includes('#6dbf5a'), '小海龜是綠色');
  for (const kind of ['pearl', 'heart', 'algae', 'treasure_chest', 'glowing_coral', 'shell_lamp', 'mini_shipwreck', 'plusOne']) {
    const g = art.spriteGrid(kind, 0);
    assert.ok(g.length >= 4 && g[0].length >= 4, kind);
    assert.ok(g.flat().some(Boolean), kind + ' 不是空的');
  }
});

test('點珍珠會收集並跳出 +1，且不再把飼料灑下去', () => {
  const s = sim.createAquarium({ width: 256, height: 160, seed: 3 });
  raising.applyRaisingToAquarium(s, {
    xp: 8,
    pearls: 0,
    pearlsOnSand: [{ id: 'p-1', x: 0.4, y: 0.88 }]
  });
  assert.equal(s.pearlsOnSand.length, 1);
  const p = s.pearlsOnSand[0];
  assert.equal(raising.hitPearl(s, p.x, p.y).id, 'p-1');
  assert.equal(raising.hitPearl(s, 2, 2), null);
  const droppedBefore = s.dropped;
  assert.equal(raising.collectPearlLocal(s, p), true);
  assert.equal(s.pearlsOnSand.length, 0);
  assert.equal(s.floats.length, 1);
  assert.equal(s.floats[0].text, '+1');
  assert.equal(s.raising.pearls, 1);
  assert.equal(s.dropped, droppedBefore);
  run(s, 1.2);
  assert.equal(s.floats.length, 0);
});

test('刷青苔會冒氣泡與愛心，附近的魚開心游，並給成長值與珍珠', () => {
  const s = sim.createAquarium({ width: 256, height: 160, seed: 5 });
  raising.applyRaisingToAquarium(s, {
    xp: 8,
    pearls: 0,
    algae: [{ id: 'a-1', x: 0.2, y: 0.4 }]
  });
  const patch = s.algae[0];
  // 把一條魚移到青苔旁邊，確認會變開心
  s.fish[0].cx = patch.x + 4;
  s.fish[0].cy = patch.y;
  const bubblesBefore = s.bubbles.length;
  assert.equal(raising.scrubAlgaeLocal(s, patch), true);
  assert.equal(s.algae.length, 0);
  assert.ok(s.bubbles.length > bubblesBefore, '要冒氣泡');
  assert.ok(s.hearts.length >= 5, '要冒愛心');
  assert.ok(s.fish[0].happy > 0, '附近的魚要開心');
  assert.equal(s.raising.xp, 8 + raising.XP_PER_SCRUB);
  assert.equal(s.raising.pearls, raising.PEARLS_PER_SCRUB);
  run(s, 1.6);
  assert.equal(s.hearts.length, 0, '愛心會慢慢消失');
});

test('圖鑑小抽屜會顯示等級、圖鑑與可解鎖擺飾，並用 textContent', () => {
  const view = raising.drawerViewModel({
    xp: 60,
    pearls: 9,
    unlockedSpecies: ['puffer', 'angelfish'],
    unlockedDecor: ['treasure_chest'],
    activeDecor: ['treasure_chest']
  });
  assert.equal(view.level, 3);
  assert.equal(view.growthStageName, '成熟');
  assert.equal(view.pearls, 9);
  assert.equal(view.species.find((s) => s.id === 'puffer').unlocked, true);
  assert.equal(view.species.find((s) => s.id === 'turtle').unlocked, false);
  const chest = view.decor.find((d) => d.id === 'treasure_chest');
  const coral = view.decor.find((d) => d.id === 'glowing_coral');
  assert.equal(chest.unlocked, true);
  assert.equal(chest.active, true);
  assert.equal(coral.unlocked, false);
  assert.equal(coral.canAfford, true);
  assert.equal(view.decor.find((d) => d.id === 'mini_shipwreck').canAfford, false);

  const created = [];
  function el(tag) {
    const node = {
      tagName: String(tag).toUpperCase(),
      className: '',
      children: [],
      textContent: '',
      attrs: {},
      disabled: false,
      ownerDocument: null,
      setAttribute(k, v) { this.attrs[k] = String(v); },
      getAttribute(k) { return this.attrs[k]; },
      appendChild(n) { this.children.push(n); return n; },
      replaceChildren(...nodes) { this.children = nodes; }
    };
    created.push(node);
    return node;
  }
  const doc = { createElement: el };
  const stats = el('div');
  const species = el('ul');
  const decorBox = el('ul');
  stats.ownerDocument = doc;
  species.ownerDocument = doc;
  decorBox.ownerDocument = doc;
  const root = {
    ownerDocument: doc,
    querySelector(sel) {
      if (sel === '[data-aquarium-drawer-stats]') return stats;
      if (sel === '[data-aquarium-drawer-species]') return species;
      if (sel === '[data-aquarium-drawer-decor]') return decorBox;
      return null;
    }
  };
  drawer.renderAquariumDrawer(root, {
    xp: 60, pearls: 9,
    unlockedSpecies: ['puffer', 'angelfish'],
    unlockedDecor: ['treasure_chest'],
    activeDecor: ['treasure_chest']
  }, { doc });
  const statsText = stats.children.map((c) => c.textContent).join(' ');
  assert.equal(statsText, '等級 3 · 成熟 · XP 60 · 珍珠 9');
  assert.equal(drawer.drawerStatsLine({
    level: 3, growthStageName: '成熟', xp: 60, pearls: 9
  }), '等級 3 · 成熟 · XP 60 · 珍珠 9');
  assert.doesNotMatch(statsText, /成長 成熟/);
  assert.equal(species.children.length, 3);
  assert.equal(species.children[0].children[0].textContent, '像素河豚');
  assert.equal(species.children[2].children[0].textContent, '？？？');
  assert.equal(decorBox.children.length, 4);
  const coralBtn = decorBox.children[1].children[1];
  assert.equal(coralBtn.textContent, '8 珍珠解鎖');
  assert.equal(coralBtn.disabled, false);
  assert.equal(created.some((n) => n.tagName === 'SCRIPT'), false);
});

test('點在圖鑑按鈕或抽屜上要被算進水族箱 chrome', async () => {
  const status = await loadPublicModule('pixel-aquarium-status.js');
  const hit = (attr) => ({ target: { closest(sel) { return sel === attr ? this : null; } } });
  assert.equal(status.eventHitsAquariumChrome(hit('[data-aquarium-book]')), true);
  assert.equal(status.shouldDropFoodFromEvent(hit('[data-aquarium-book]')), false);
  assert.equal(status.eventHitsAquariumChrome(hit('[data-aquarium-drawer]')), true);
  assert.equal(status.shouldDropFoodFromEvent(hit('[data-aquarium-drawer]')), false);
  assert.equal(drawer.eventHitsRaisingChrome(hit('[data-aquarium-book]')), true);
});
