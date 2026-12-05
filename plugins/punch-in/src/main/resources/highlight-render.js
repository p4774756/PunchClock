(el) => {
  const doc = el.ownerDocument;
  const win = doc.defaultView || window;
  // 極簡聚光鎖定：整頁半透明遮罩＋緊貼按鈕的圓角矩形亮窗＋淡藍白呼吸外光＋四角 L 型對焦框。
  if (!doc.getElementById('punchclock-highlight-style')) {
    const style = doc.createElement('style');
    style.id = 'punchclock-highlight-style';
    style.textContent = `
    #punchclock-highlight-root {
      position: fixed; inset: 0; pointer-events: none;
      z-index: 2147483647; overflow: visible;
    }
    #punchclock-spot {
      position: fixed; pointer-events: none; box-sizing: border-box;
      border-radius: 12px; background: transparent;
      box-shadow: 0 0 0 100vmax rgba(15, 23, 42, 0.52);
    }
    #punchclock-spot-glow {
      position: fixed; pointer-events: none; box-sizing: border-box;
      border-radius: 12px; border: 1px solid rgba(186, 222, 255, .75);
      animation: punchclock-glow 1.6s ease-in-out infinite;
    }
    @keyframes punchclock-glow {
      0%, 100% { box-shadow: 0 0 6px 1px rgba(147, 197, 253, .35), inset 0 0 4px rgba(191, 219, 254, .10); opacity: .85; }
      50% { box-shadow: 0 0 18px 4px rgba(191, 219, 254, .7), inset 0 0 8px rgba(224, 242, 254, .16); opacity: 1; }
    }
    .punchclock-corner {
      position: fixed; pointer-events: none; box-sizing: border-box;
      width: 18px; height: 18px; border: 0 solid #e0f2fe;
      filter: drop-shadow(0 0 3px rgba(147, 197, 253, .8));
      animation: punchclock-lock 0.45s cubic-bezier(.2,.8,.2,1) both;
    }
    .punchclock-corner[data-c="tl"] { border-top-width: 3px; border-left-width: 3px; border-top-left-radius: 6px; --dx: -10px; --dy: -10px; }
    .punchclock-corner[data-c="tr"] { border-top-width: 3px; border-right-width: 3px; border-top-right-radius: 6px; --dx: 10px; --dy: -10px; }
    .punchclock-corner[data-c="bl"] { border-bottom-width: 3px; border-left-width: 3px; border-bottom-left-radius: 6px; --dx: -10px; --dy: 10px; }
    .punchclock-corner[data-c="br"] { border-bottom-width: 3px; border-right-width: 3px; border-bottom-right-radius: 6px; --dx: 10px; --dy: 10px; }
    @keyframes punchclock-lock {
      0% { opacity: 0; transform: translate(var(--dx), var(--dy)); }
      100% { opacity: 1; transform: translate(0, 0); }
    }
    `;
    (doc.head || doc.documentElement).appendChild(style);
  }
  let root = doc.getElementById('punchclock-highlight-root');
  if (!root) {
    root = doc.createElement('div');
    root.id = 'punchclock-highlight-root';
    (doc.documentElement || doc.body).appendChild(root);
  }
  // 只在第一次建立元素，之後每次追蹤只更新位置，動畫才不會一直重來
  let spot = doc.getElementById('punchclock-spot');
  if (!spot) {
    root.innerHTML = '';
    spot = doc.createElement('div');
    spot.id = 'punchclock-spot';
    root.appendChild(spot);
    const glow = doc.createElement('div');
    glow.id = 'punchclock-spot-glow';
    root.appendChild(glow);
    ['tl', 'tr', 'bl', 'br'].forEach((c) => {
      const corner = doc.createElement('div');
      corner.className = 'punchclock-corner';
      corner.setAttribute('data-c', c);
      root.appendChild(corner);
    });
  }
  const rect = el.getBoundingClientRect();
  const pad = 12;
  const left = rect.left - pad;
  const top = rect.top - pad;
  const w = rect.width + pad * 2;
  const h = rect.height + pad * 2;
  const place = (node, l, t, ww, hh) => {
    node.style.left = l + 'px';
    node.style.top = t + 'px';
    if (ww != null) { node.style.width = ww + 'px'; node.style.height = hh + 'px'; }
  };
  place(spot, left, top, w, h);
  place(doc.getElementById('punchclock-spot-glow'), left, top, w, h);
  const out = 7; // 轉角框在亮窗外側的距離
  const cs = 18;
  const pos = {
    tl: [left - out, top - out],
    tr: [left + w + out - cs, top - out],
    bl: [left - out, top + h + out - cs],
    br: [left + w + out - cs, top + h + out - cs]
  };
  root.querySelectorAll('.punchclock-corner').forEach((corner) => {
    const p = pos[corner.getAttribute('data-c')];
    place(corner, p[0], p[1]);
  });
}
