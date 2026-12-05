/** #1445 作者小卡：點魚缸寶箱打開。信箱分段組字，原始碼不出現完整字串。 */

export function authorHandle() {
  return 'p4774756';
}

/** 分段組出聯絡信箱，避免 public 原始碼出現完整字串。 */
export function authorEmail() {
  const local = ['p47', '747', '56'].join('');
  const host = ['gma', 'il.', 'com'].join('');
  return local + String.fromCharCode(64) + host;
}

export function authorMailto() {
  return 'mailto:' + authorEmail();
}

export const AUTHOR_COPY = Object.freeze({
  title: '關於這缸魚的主人',
  paragraphs: Object.freeze([
    '東海資工畢業，寫程式快十年。',
    '前半段在嵌入式世界：路由器網頁、Nordic BLE 韌體、用藍牙把影像傳到手機。',
    '2022 年轉做 Java 後端，做過遊戲伺服器、交易所後台、金流串接，現在寫全端。',
    'PunchClock 是我生活的快照：魚缸、施工進度，還有一個在背景幫我寫程式的 Oki。'
  ])
});

function setHidden(el, hidden) {
  if (!el) return;
  el.hidden = !!hidden;
  if (hidden) el.setAttribute('hidden', '');
  else el.removeAttribute('hidden');
}

function el(doc, tag, attrs) {
  const node = doc.createElement(tag);
  if (!attrs) return node;
  Object.keys(attrs).forEach((key) => {
    const val = attrs[key];
    if (val == null || val === false) return;
    if (key === 'className') node.className = val;
    else if (key === 'text') node.textContent = val;
    else if (key === 'hidden' && val) {
      node.hidden = true;
      node.setAttribute('hidden', '');
    } else if (key === 'html') node.innerHTML = val;
    else node.setAttribute(key, val === true ? '' : String(val));
  });
  return node;
}

/**
 * 在文件裡放一張可關閉的像素風作者小卡，預設關閉、不自動彈出。
 * @returns {{ open: function, close: function, isOpen: function, destroy: function, getRoot: function }}
 */
export function mountAuthorCard(opts) {
  const doc = (opts && opts.doc) || (typeof document !== 'undefined' ? document : null);
  const win = (opts && opts.win) || (typeof window !== 'undefined' ? window : null);
  if (!doc || !doc.body) return null;

  const root = el(doc, 'div', {
    className: 'aq-author',
    hidden: true,
    'data-aquarium-author': true,
    role: 'dialog',
    'aria-modal': 'true',
    'aria-labelledby': 'aq-author-title',
    'aria-hidden': 'true'
  });
  const backdrop = el(doc, 'div', { className: 'aq-author-backdrop', 'data-aquarium-author-backdrop': true });
  const card = el(doc, 'div', { className: 'aq-author-card', 'data-aquarium-author-card': true });
  const closeBtn = el(doc, 'button', {
    type: 'button',
    className: 'aq-author-close',
    'data-aquarium-author-close': true,
    'aria-label': '關閉作者小卡',
    text: '×'
  });
  const title = el(doc, 'h2', { id: 'aq-author-title', className: 'aq-author-title', text: AUTHOR_COPY.title });
  const handle = el(doc, 'p', { className: 'aq-author-handle', text: '— ' + authorHandle() });
  card.appendChild(closeBtn);
  card.appendChild(title);
  card.appendChild(handle);
  AUTHOR_COPY.paragraphs.forEach((line) => {
    card.appendChild(el(doc, 'p', { className: 'aq-author-body', text: line }));
  });
  const mailBtn = el(doc, 'button', {
    type: 'button',
    className: 'aq-author-mail',
    'data-aquarium-author-mail': true,
    'aria-label': '寫信給作者'
  });
  const mailIcon = el(doc, 'span', { className: 'aq-author-mail-ico', 'aria-hidden': 'true', text: '📮' });
  const mailText = el(doc, 'span', { 'data-aquarium-author-mail-text': true, text: authorEmail() });
  mailBtn.appendChild(mailIcon);
  mailBtn.appendChild(mailText);
  card.appendChild(mailBtn);
  root.appendChild(backdrop);
  root.appendChild(card);
  doc.body.appendChild(root);

  let open = false;
  let lastFocus = null;

  function isOpen() {
    return open;
  }

  function setOpen(next) {
    const want = !!next;
    if (want === open) return;
    open = want;
    setHidden(root, !open);
    root.setAttribute('aria-hidden', open ? 'false' : 'true');
    if (open) {
      lastFocus = (doc.activeElement && typeof doc.activeElement.focus === 'function') ? doc.activeElement : null;
      if (typeof closeBtn.focus === 'function') closeBtn.focus();
    } else if (lastFocus && typeof lastFocus.focus === 'function') {
      try { lastFocus.focus(); } catch { /* 原焦點可能已卸載 */ }
      lastFocus = null;
    }
  }

  function onMail() {
    const href = authorMailto();
    if (opts && typeof opts.openMail === 'function') {
      opts.openMail(href);
      return;
    }
    if (win && win.location) {
      try { win.location.href = href; } catch { /* 測試環境可能沒有可寫的 location */ }
    }
  }

  function onKey(ev) {
    if (!open) return;
    const key = ev && (ev.key || ev.code);
    if (key !== 'Escape' && key !== 'Esc') return;
    if (ev && typeof ev.preventDefault === 'function') ev.preventDefault();
    if (ev && typeof ev.stopPropagation === 'function') ev.stopPropagation();
    setOpen(false);
  }

  function onBackdrop(ev) {
    if (!open) return;
    const t = ev && ev.target;
    if (t === backdrop || (t && t.getAttribute && t.getAttribute('data-aquarium-author-backdrop') != null)) {
      setOpen(false);
    }
  }

  closeBtn.addEventListener('click', () => setOpen(false));
  mailBtn.addEventListener('click', onMail);
  backdrop.addEventListener('click', onBackdrop);
  if (win && typeof win.addEventListener === 'function') {
    win.addEventListener('keydown', onKey, true);
  }

  return {
    open: () => setOpen(true),
    close: () => setOpen(false),
    isOpen,
    getRoot: () => root,
    destroy() {
      setOpen(false);
      if (win && typeof win.removeEventListener === 'function') {
        win.removeEventListener('keydown', onKey, true);
      }
      if (root.parent && typeof root.parent.removeChild === 'function') root.parent.removeChild(root);
      else if (root.parentNode && typeof root.parentNode.removeChild === 'function') root.parentNode.removeChild(root);
      else if (typeof root.remove === 'function') root.remove();
    }
  };
}
