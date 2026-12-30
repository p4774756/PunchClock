/** 養生功法用語註解：統一定義，套用到每一套功法的動作卡片。 */
export const QIGONG_GLOSSARY = Object.freeze({
  '頂髖': '上半身與雙腳不動，把髖部（骨盆）往側邊推出；拉弓方向的反側頂出，使側腰與脅肋拉長',
  '丹田': '練功時常用意念專注的部位；這裡指肚臍下方的小腹內側，也就是下丹田。',
  '勞宮': '手掌中央附近的穴位，位於第二、第三掌骨之間；屈指握拳時約在中指指尖所指處。',
  '百會虛領': '頭頸放鬆，以頭頂的百會穴輕輕向上領起，使頭正、身體中正，不刻意用力向上頂。',
  '虛領': '頭頸放鬆，感覺頭頂輕輕向上領起，使身體自然正直，不刻意用力。',
  '立項豎脊': '頸部立直，脊柱自然向上伸直，保持身體端正。',
  '沉肩垂肘': '放鬆雙肩，讓肩膀自然下沉，手肘自然下垂。',
  '提踵': '提起腳跟。',
  '落踵': '把提起的腳跟放回地面。',
  '舌抵上顎': '口齒輕閉，舌尖輕輕抵住上顎。',
  '八字掌': '拇指與食指豎直分開成八字形，其餘三指的指節彎曲，掌心微微內含。',
  '虛步': '兩腳前後開立，重心放在彎曲的後腿，前腳以腳尖輕點地面。',
  '虎爪': '五指張開、虎口撐圓，手指前段的關節彎曲內扣，模仿老虎的爪子。',
  '猿鉤': '五根手指的指腹捏攏在一起，並彎曲手腕。',
  '熊掌': '拇指壓在食指前端，其餘四指併攏彎曲，虎口撐圓。',
  '虎口': '拇指與食指之間的部位。',
  '握固': '拇指抵住無名指根部，其餘四指彎曲握攏。',
  '通天指': '五指自然伸直張開，中指微微向內彎曲，意念集中在中指指尖。',
  '鳴天鼓': '兩手掌掩住耳朵，手指輕扶後腦，食指疊在中指上再滑下彈擊後腦，聽起來如擊鼓聲。',
  '坐腕': '手腕向手背方向彎曲，使手掌向後立起。',
  '逆腹式呼吸': '吸氣時腹部向內收，呼氣時腹部向外鼓起，與順腹式呼吸相反。',
  '提肛': '輕輕收縮肛門周圍的肌肉，產生向上提收的感覺。',
  '內視': '不向外看，把注意力轉向身體內部的特定部位。',
  '意守': '把注意力輕鬆地集中在身體的某一部位。',
  '帶脈': '環繞腰部一周的經脈，像繫在腰上的腰帶。',
  '三環抱氣': '馬王堆導引術收勢的做法：兩臂在身前相抱成圓，依次對準膻中、中脘與神闕三處。',
  '引氣歸元': '將意念與氣息引導回丹田，使身心恢復平靜，常用於收勢。',
});

/** 找出一段文字中的用語；同一位置優先比對較長的詞。seen 可讓同一張卡片不重複標註。 */
export function findQigongTerms(text, seen = new Set()) {
  const keys = Object.keys(QIGONG_GLOSSARY).sort((a, b) => b.length - a.length)
    .map((k) => [k, k]);
  keys.push(['下丹田', '丹田']);
  keys.sort((a, b) => b[0].length - a[0].length);
  const re = new RegExp(keys.map(([k]) => k).join('|'), 'g');
  const aliases = new Map(keys);
  const out = [];
  for (const m of text.matchAll(re)) {
    const term = aliases.get(m[0]);
    if (seen.has(term)) continue;
    seen.add(term);
    out.push({ start: m.index, end: m.index + m[0].length, text: m[0], term });
  }
  return out;
}

export function mountQigongGlossary(doc, win) {
  const cards = doc.querySelectorAll('[data-mer-baduanjin-view] .mer-bdj-card');
  if (!cards.length) return;
  const tip = doc.createElement('div');
  tip.id = 'mer-qg-glossary-tip';
  tip.className = 'mer-qg-tip';
  tip.setAttribute('role', 'tooltip');
  tip.hidden = true;
  doc.body.appendChild(tip);

  let active = null;
  let pinned = false;
  let timer = null;
  const cancel = () => { if (timer !== null) win.clearTimeout(timer); timer = null; };

  function position() {
    if (!active) return;
    const r = active.getClientRects()[0] || active.getBoundingClientRect();
    if (!active.isConnected || active.getClientRects().length === 0 || r.bottom < 0 || r.top > win.innerHeight) {
      close();
      return;
    }
    const gap = 8;
    const w = tip.offsetWidth;
    const h = tip.offsetHeight;
    const left = Math.max(gap, Math.min(r.left, win.innerWidth - w - gap));
    let top = r.bottom + gap;
    if (top + h > win.innerHeight - gap && r.top - h - gap >= gap) top = r.top - h - gap;
    top = Math.max(gap, Math.min(top, win.innerHeight - h - gap));
    tip.style.left = left + 'px';
    tip.style.top = top + 'px';
  }

  function close() {
    cancel();
    if (active) {
      active.setAttribute('aria-expanded', 'false');
      active.removeAttribute('aria-describedby');
    }
    active = null;
    pinned = false;
    tip.hidden = true;
  }

  function show(btn) {
    cancel();
    if (active !== btn) {
      close();
      active = btn;
      const term = btn.getAttribute('data-qg-term');
      const title = doc.createElement('strong');
      title.textContent = term + '：';
      tip.replaceChildren(title, doc.createTextNode(QIGONG_GLOSSARY[term]));
    }
    tip.hidden = false;
    btn.setAttribute('aria-expanded', 'true');
    btn.setAttribute('aria-describedby', tip.id);
    position();
  }

  function laterClose() {
    cancel();
    if (pinned) return;
    timer = win.setTimeout(() => {
      timer = null;
      if (!pinned && active && doc.activeElement !== active) close();
    }, 180);
  }

  for (const card of cards) {
    const seen = new Set();
    const walker = doc.createTreeWalker(card, 4 /* NodeFilter.SHOW_TEXT */);
    const nodes = [];
    while (walker.nextNode()) {
      const n = walker.currentNode;
      const parent = n.parentElement;
      if (!parent || !parent.closest('p, li')) continue;
      if (parent.closest('a, button, h1, h2, h3, .mer-bdj-label')) continue;
      nodes.push(n);
    }
    for (const n of nodes) {
      const text = n.nodeValue;
      const found = findQigongTerms(text, seen);
      if (!found.length) continue;
      const frag = doc.createDocumentFragment();
      let at = 0;
      for (const f of found) {
        if (f.start > at) frag.appendChild(doc.createTextNode(text.slice(at, f.start)));
        const btn = doc.createElement('button');
        btn.type = 'button';
        btn.className = 'mer-qg-term';
        btn.textContent = f.text;
        btn.setAttribute('data-qg-term', f.term);
        btn.setAttribute('aria-expanded', 'false');
        btn.setAttribute('aria-controls', tip.id);
        frag.appendChild(btn);
        at = f.end;
      }
      if (at < text.length) frag.appendChild(doc.createTextNode(text.slice(at)));
      n.parentNode.replaceChild(frag, n);
    }
  }

  const termOf = (target) => target && target.closest ? target.closest('.mer-qg-term') : null;
  doc.addEventListener('pointerover', (e) => {
    if (e.pointerType !== 'mouse') return;
    const btn = termOf(e.target);
    if (btn) {
      if (active === btn) cancel();
      else show(btn);
    } else if (tip.contains(e.target)) cancel();
  });
  doc.addEventListener('pointerout', (e) => {
    if (e.pointerType !== 'mouse') return;
    if (termOf(e.target) || tip.contains(e.target)) laterClose();
  });
  doc.addEventListener('focusin', (e) => {
    const btn = termOf(e.target);
    if (btn && btn.matches(':focus-visible')) show(btn);
  });
  doc.addEventListener('focusout', (e) => {
    const btn = termOf(e.target);
    if (btn && btn === active && !tip.contains(e.relatedTarget)) close();
  });
  doc.addEventListener('click', (e) => {
    const btn = termOf(e.target);
    if (btn) {
      if (active === btn && pinned) close();
      else {
        show(btn);
        pinned = true;
      }
    } else if (!tip.contains(e.target)) close();
  });
  doc.addEventListener('keydown', (e) => {
    if (active && (e.key === 'Escape' || e.key === 'Esc')) {
      e.preventDefault();
      e.stopPropagation();
      close();
    }
  }, true);
  doc.addEventListener('scroll', (e) => {
    if (active && e.target !== tip) position();
  }, true);
  win.addEventListener('resize', position);
  win.addEventListener('hashchange', close);
}
