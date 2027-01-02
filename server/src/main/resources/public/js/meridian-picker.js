/** 3D 經絡選擇器：保留原生 select 作為資料來源，讓快捷鍵與網址切換共用同一套流程。 */
export const MERIDIAN_LINE_COLORS = Object.freeze({
  LU: '#9dc7e8', LI: '#4e8fd1', ST: '#e8c04e', SP: '#e59a3c',
  HT: '#d14e4e', SI: '#e87fa0', BL: '#3d6ed1', KI: '#5b4ec9',
  PC: '#c94e8c', TE: '#4ec9b8', GB: '#6bbf4e', LR: '#8cbf6b',
  GV: '#e8e04e', CV: '#e87f4e', CHONG: '#e0466b', DAI: '#d49b1a',
  YINWEI: '#9b6be8', YANGWEI: '#2bb87a', YINQIAO: '#3a9fd9', YANGQIAO: '#e66a2e',
  EX: '#f5d061'
});

const NS = 'http://www.w3.org/2000/svg';

export function mountMeridianPicker(doc, win, select, view, getData) {
  if (!select || !win.HTMLSelectElement) return null;
  const el = (tag, cls, text) => {
    const n = doc.createElement(tag);
    if (cls) n.className = cls;
    if (text != null) n.textContent = text;
    return n;
  };
  const svg = (cls, paths) => {
    const n = doc.createElementNS(NS, 'svg');
    n.setAttribute('viewBox', '0 0 24 24');
    n.setAttribute('class', cls);
    n.setAttribute('aria-hidden', 'true');
    n.setAttribute('focusable', 'false');
    for (const d of paths) {
      const p = doc.createElementNS(NS, 'path');
      p.setAttribute('d', d);
      n.appendChild(p);
    }
    return n;
  };
  const mobile = win.matchMedia('(max-width: 759px)');
  const colors = new Map(Object.entries(MERIDIAN_LINE_COLORS));
  let colorRequest = null;

  const trigger = el('button', 'mer-3d-picker-trigger');
  trigger.type = 'button';
  trigger.id = 'mer-3d-picker-trigger';
  trigger.setAttribute('data-mer-3d-picker-trigger', '');
  trigger.setAttribute('role', 'combobox');
  trigger.setAttribute('aria-haspopup', 'listbox');
  trigger.setAttribute('aria-expanded', 'false');
  trigger.setAttribute('aria-controls', 'mer-3d-picker-list');
  const current = el('span', 'mer-3d-picker-current');
  const currentSwatch = el('span', 'mer-3d-picker-swatch');
  currentSwatch.setAttribute('aria-hidden', 'true');
  const currentText = el('span', 'mer-3d-picker-text', '篩選經絡或部位');
  current.append(currentSwatch, currentText);
  trigger.append(current, svg('mer-3d-picker-chevron', ['M5 9l7 7 7-7']));
  select.after(trigger);
  select.hidden = true;

  const root = el('div', 'mer-3d-picker');
  root.setAttribute('data-mer-3d-picker', '');
  root.hidden = true;
  const backdrop = el('div', 'mer-3d-picker-backdrop');
  backdrop.setAttribute('aria-hidden', 'true');
  const panel = el('div', 'mer-3d-picker-panel');
  const head = el('div', 'mer-3d-picker-head');
  const headTitle = el('strong', 'mer-3d-picker-title', '【篩選經絡或部位】');
  headTitle.id = 'mer-3d-picker-title';
  const headHint = el('span', 'mer-3d-picker-hint', '↑↓ 選擇　Enter 確定　Esc 關閉');
  const closeBtn = el('button', 'mer-3d-card-close mer-3d-picker-close', '×');
  closeBtn.type = 'button';
  closeBtn.setAttribute('aria-label', '關閉經絡選單');
  head.append(headTitle, headHint, closeBtn);
  const list = el('div', 'mer-3d-picker-list');
  list.id = 'mer-3d-picker-list';
  list.tabIndex = 0;
  list.setAttribute('role', 'listbox');
  list.setAttribute('aria-label', '篩選經絡或部位');
  panel.append(head, list);
  root.append(backdrop, panel);
  doc.body.appendChild(root);

  let open = false;
  let items = [];
  let active = -1;
  let buffer = '';
  let lastTyped = 0;
  let dirty = true;

  function paintSwatch(node, value) {
    node.replaceChildren();
    node.className = 'mer-3d-picker-swatch';
    node.style.removeProperty('--line');
    if (value === 'all') {
      node.classList.add('is-all');
    } else if (String(value).startsWith('region:')) {
      node.classList.add('is-region');
      node.appendChild(svg('', ['M12 22s7-7.2 7-12a7 7 0 1 0-14 0c0 4.8 7 12 7 12z', 'M12 7.5a2.5 2.5 0 1 0 0 5 2.5 2.5 0 0 0 0-5z']));
    } else {
      node.style.setProperty('--line', colors.get(value) || '#f5d061');
    }
  }

  function build() {
    list.replaceChildren();
    items = [];
    let group = null;
    let groupKey = null;
    const data = getData() || {};
    const names = new Map();
    for (const m of [...(data.meridians || []), ...(data.extraordinaryVessels || [])]) names.set(m.id, m.name || '');
    Array.from(select.options).forEach((opt, i) => {
      const parent = opt.parentElement;
      const label = parent && parent.tagName === 'OPTGROUP' ? parent.label : (opt.value === 'all' ? '全部經絡' : '');
      const key = parent && parent.tagName === 'OPTGROUP' ? parent : label;
      if (!group || key !== groupKey) {
        group = el('div', 'mer-3d-picker-group');
        group.setAttribute('role', 'group');
        if (label) {
          group.setAttribute('aria-label', label);
          const heading = el('div', 'mer-3d-picker-group-title', label);
          heading.setAttribute('aria-hidden', 'true');
          group.appendChild(heading);
        }
        list.appendChild(group);
        groupKey = key;
      }
      const row = el('div', 'mer-3d-picker-option');
      row.id = 'mer-3d-picker-option-' + i;
      row.setAttribute('role', 'option');
      row.setAttribute('aria-selected', 'false');
      row.setAttribute('data-value', opt.value);
      const sw = el('span');
      sw.setAttribute('aria-hidden', 'true');
      paintSwatch(sw, opt.value);
      const text = el('span', 'mer-3d-picker-option-text', opt.textContent);
      row.append(sw, text);
      if (opt.value !== 'all' && !opt.value.startsWith('region:')) {
        const code = el('span', 'mer-3d-picker-code', /^[A-Z]{2}$/.test(opt.value) ? opt.value : '');
        code.setAttribute('aria-hidden', 'true');
        row.appendChild(code);
      }
      const check = el('span', 'mer-3d-picker-check');
      check.setAttribute('aria-hidden', 'true');
      check.appendChild(svg('', ['M4 12.5l5 5L20 6.5']));
      row.appendChild(check);
      const disabled = opt.disabled || (parent && parent.tagName === 'OPTGROUP' && parent.disabled);
      if (disabled) row.setAttribute('aria-disabled', 'true');
      row.addEventListener('click', () => choose(i));
      group.appendChild(row);
      items.push({ row, opt, disabled: !!disabled, label: opt.textContent.toLowerCase(), code: opt.value.toLowerCase(), short: (names.get(opt.value) || '').toLowerCase() });
    });
    dirty = false;
  }

  function sync() {
    const opt = select.options[select.selectedIndex];
    trigger.disabled = !opt || select.disabled;
    if (opt) {
      currentText.textContent = opt.textContent;
      paintSwatch(currentSwatch, opt.value);
      trigger.setAttribute('aria-label', '篩選經絡或部位：' + opt.textContent);
    } else {
      currentText.textContent = '篩選經絡或部位';
      trigger.setAttribute('aria-label', '篩選經絡或部位');
    }
    items.forEach((it, i) => it.row.setAttribute('aria-selected', String(i === select.selectedIndex)));
    if (open && !trigger.disabled && view && view.hidden) close(false);
  }

  // 網址、上下方向鍵與穴位切換會直接設定 select.value，這裡同步顯示。
  for (const prop of ['value', 'selectedIndex']) {
    const desc = Object.getOwnPropertyDescriptor(win.HTMLSelectElement.prototype, prop);
    if (desc && desc.get && desc.set) {
      Object.defineProperty(select, prop, {
        configurable: true,
        get() { return desc.get.call(this); },
        set(v) { desc.set.call(this, v); sync(); }
      });
    }
  }
  select.addEventListener('change', sync);
  if (win.MutationObserver) {
    new win.MutationObserver(() => { dirty = true; sync(); if (open) { build(); sync(); setActive(Math.max(0, select.selectedIndex)); } })
      .observe(select, { childList: true, subtree: true, attributes: true, attributeFilter: ['disabled', 'label'] });
    if (view) new win.MutationObserver(() => { if (view.hidden) close(false); }).observe(view, { attributes: true, attributeFilter: ['hidden'] });
  }

  function ensureVisible(i, center) {
    const it = items[i];
    if (!it) return;
    const lr = list.getBoundingClientRect();
    const rr = it.row.getBoundingClientRect();
    const heading = it.row.parentElement.querySelector('.mer-3d-picker-group-title');
    const hh = heading ? heading.getBoundingClientRect().height : 0;
    if (center) {
      if (rr.top < lr.top + hh || rr.bottom > lr.bottom) {
        list.scrollTop += rr.top - lr.top - Math.max(hh, (list.clientHeight - rr.height) / 2);
      }
    } else if (rr.top < lr.top + hh) {
      const first = it.row.parentElement.querySelector('.mer-3d-picker-option') === it.row;
      list.scrollTop -= (lr.top + hh - rr.top) + (first ? hh : 0);
    } else if (rr.bottom > lr.bottom) {
      list.scrollTop += rr.bottom - lr.bottom;
    }
  }

  function setActive(i, scroll = true) {
    if (!items.length) return;
    active = i;
    items.forEach((it, idx) => it.row.classList.toggle('is-active', idx === i));
    if (items[i]) {
      list.setAttribute('aria-activedescendant', items[i].row.id);
      if (scroll) ensureVisible(i, false);
    }
  }

  function position() {
    if (!open) return;
    if (mobile.matches) {
      panel.style.removeProperty('left');
      panel.style.removeProperty('top');
      panel.style.removeProperty('width');
      panel.style.removeProperty('max-height');
      return;
    }
    const r = trigger.getBoundingClientRect();
    const width = Math.min(Math.max(r.width, 320), 560, win.innerWidth - 16);
    const left = Math.max(8, Math.min(r.left, win.innerWidth - width - 8));
    const top = r.bottom + 4;
    panel.style.left = left + 'px';
    panel.style.top = top + 'px';
    panel.style.width = width + 'px';
    panel.style.maxHeight = Math.max(160, Math.min(560, win.innerHeight - top - 12)) + 'px';
  }

  function loadColors() {
    if (colorRequest) return;
    colorRequest = win.fetch('/meridian-data/acupoints-3d.json')
      .then(r => r.ok ? r.json() : null)
      .then(d => {
        if (!d || !Array.isArray(d.meridians)) return;
        for (const m of d.meridians) if (m.id !== 'EX') colors.set(m.id, m.color || '#f5d061');
        for (const it of items) paintSwatch(it.row.firstElementChild, it.opt.value);
        sync();
      })
      .catch(() => { colorRequest = null; });
  }

  function show() {
    if (open || select.disabled || !select.options.length) return;
    if (dirty || items.length !== select.options.length) build();
    open = true;
    root.hidden = false;
    trigger.setAttribute('aria-expanded', 'true');
    list.classList.remove('is-keyboard');
    buffer = '';
    sync();
    position();
    const first = items.findIndex(it => !it.disabled);
    setActive(select.selectedIndex >= 0 ? select.selectedIndex : first, false);
    ensureVisible(active, true);
    list.focus({ preventScroll: true });
    loadColors();
  }

  function close(restoreFocus = true) {
    if (!open) return;
    open = false;
    root.hidden = true;
    trigger.setAttribute('aria-expanded', 'false');
    buffer = '';
    if (restoreFocus && (!view || !view.hidden)) trigger.focus({ preventScroll: true });
  }

  function choose(i) {
    const it = items[i];
    if (!it || it.disabled) return;
    const changed = select.selectedIndex !== i;
    close(true);
    if (changed) {
      select.selectedIndex = i;
      select.dispatchEvent(new win.Event('input', { bubbles: true }));
      select.dispatchEvent(new win.Event('change', { bubbles: true }));
    }
    sync();
  }

  function move(i, dir) {
    if (!items.length) return;
    let n = Math.max(0, Math.min(items.length - 1, i));
    while (n >= 0 && n < items.length && items[n].disabled) n += dir;
    if (n >= 0 && n < items.length) setActive(n);
  }

  function typeAhead(key) {
    const now = Date.now();
    const ch = key.toLowerCase();
    if (now - lastTyped > 800) buffer = '';
    lastTyped = now;
    buffer += ch;
    const repeated = buffer.length > 1 && Array.from(buffer).every(c => c === Array.from(buffer)[0]);
    const q = repeated ? ch : buffer;
    const start = buffer.length === 1 || repeated ? active + 1 : Math.max(active, 0);
    const order = items.map((_, k) => (start + k) % items.length);
    const tests = [
      it => it.code === q,
      it => it.label.startsWith(q) || it.short.startsWith(q) || (!it.code.startsWith('region:') && it.code.startsWith(q)),
      it => it.label.includes(q) || it.short.includes(q)
    ];
    // 單一拉丁字母循環；完整代碼（如 SP）優先精確符合。
    for (const test of tests) {
      const found = order.find(i => !items[i].disabled && test(items[i]));
      if (found !== undefined) {
        // 連續輸入完整代碼時，若前一個結果已符合就不跳動；精確代碼優先。
        setActive(found);
        return;
      }
    }
  }

  trigger.addEventListener('click', () => { if (open) close(true); else show(); });
  closeBtn.addEventListener('click', () => close(true));
  backdrop.addEventListener('click', () => close(true));

  trigger.addEventListener('keydown', e => {
    if (e.isComposing || e.ctrlKey || e.metaKey) return;
    if (e.altKey) {
      if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
        e.preventDefault(); e.stopPropagation(); show();
      }
      return;
    }
    if (e.key === 'Enter' || e.key === ' ' || e.key === 'F4') {
      e.preventDefault(); e.stopPropagation();
      if (open) close(true); else show();
      return;
    }
    // 收合時 ↑／↓ 維持全站快捷鍵：直接切換上一條／下一條經絡。
    if (Array.from(e.key || '').length === 1 && e.key !== ' ') {
      if (e.key === '[' || e.key === ']') return;
      e.preventDefault(); e.stopPropagation();
      show();
      typeAhead(e.key);
      list.classList.add('is-keyboard');
    }
  });

  root.addEventListener('keydown', e => {
    if (!open) return;
    if (e.key === 'Escape' || e.key === 'Esc') {
      e.preventDefault(); e.stopPropagation(); close(true); return;
    }
    if (e.key === 'Tab') {
      if (mobile.matches) {
        e.preventDefault();
        e.stopPropagation();
        if (doc.activeElement === closeBtn) list.focus({ preventScroll: true });
        else closeBtn.focus({ preventScroll: true });
        return;
      }
      // 回到觸發鍵，讓 Tab 預設動作繼續移到搜尋鍵或前一個控制項。
      close(true);
      return;
    }
    if (e.isComposing || e.ctrlKey || e.metaKey) return;
    if (doc.activeElement === closeBtn) return;
    let handled = true;
    switch (e.key) {
      case 'ArrowDown': move(active + 1, 1); break;
      case 'ArrowUp':
        if (e.altKey) choose(active); else move(active - 1, -1);
        break;
      case 'Home': move(0, 1); break;
      case 'End': move(items.length - 1, -1); break;
      case 'PageDown': move(active + 8, -1); break;
      case 'PageUp': move(active - 8, 1); break;
      case 'Enter': choose(active); break;
      case ' ':
        if (buffer && Date.now() - lastTyped < 800) typeAhead(' ');
        else choose(active);
        break;
      case 'ArrowLeft': case 'ArrowRight': break;
      default:
        if (!e.altKey && Array.from(e.key || '').length === 1) typeAhead(e.key);
        else handled = false;
    }
    if (handled) {
      e.preventDefault();
      e.stopPropagation();
      list.classList.add('is-keyboard');
    }
  });

  doc.addEventListener('pointerdown', e => {
    if (!open) return;
    if (panel.contains(e.target) || trigger.contains(e.target) || e.target === backdrop) return;
    close(false);
  }, true);
  // 沒有 PointerEvent 的舊瀏覽器仍可由 click 關閉。
  doc.addEventListener('click', e => {
    if (!open) return;
    if (panel.contains(e.target) || trigger.contains(e.target)) return;
    close(false);
  }, true);
  doc.addEventListener('focusin', e => {
    if (!open) return;
    if (!root.contains(e.target) && !trigger.contains(e.target)) close(false);
  });
  win.addEventListener('resize', () => { if (open) { position(); list.focus({ preventScroll: true }); ensureVisible(active, false); } });
  win.addEventListener('scroll', e => { if (open && !root.contains(e.target)) position(); }, true);
  win.addEventListener('hashchange', () => { close(false); sync(); });

  sync();
  return { sync, close, show, trigger };
}
