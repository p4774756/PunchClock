// Node 模擬瀏覽器，實際執行 editor.html 裡的位置欄（Acrobat 風格）函式。
import fs from "node:fs";
import vm from "node:vm";

const html = fs.readFileSync(process.argv[2], "utf8").replace(/\r\n/g, "\n");
function slice(startMarker, endMarker) {
  const a = html.indexOf(startMarker);
  const b = html.indexOf(endMarker, a);
  if (a < 0 || b < 0) throw new Error("找不到區段: " + startMarker);
  return html.slice(a, b);
}
const code = slice("// ---- 1.4.3 位置欄", "function select(id) {");

const results = [];
function check(name, cond) { results.push([name, !!cond]); if (!cond) process.exitCode = 1; }
const near = (a, b, eps = 1e-9) => Math.abs(a - b) < eps;

// --- CSS：黑底欄位名稱小標籤置中 ---
const spanCss = slice("  .box span {", "\n  }");
check("標籤絕對定位於 50%/50%", /left:\s*50%/.test(spanCss) && /top:\s*50%/.test(spanCss));
check("標籤以 translate(-50%, -50%) 置中", /transform:\s*translate\(-50%,\s*-50%\)/.test(spanCss));
check("標籤不再貼左上角", !/left:\s*0;/.test(spanCss));
check("標籤不攔截滑鼠 pointer-events: none", /pointer-events:\s*none/.test(spanCss));
check("標籤 max-width 100%、超出省略", /max-width:\s*100%/.test(spanCss) && /overflow:\s*hidden/.test(spanCss) && /text-overflow:\s*ellipsis/.test(spanCss) && /white-space:\s*nowrap/.test(spanCss));
const handleCss = slice("  .handle {", "\n  }");
check("縮放手把在標籤之上", /z-index:\s*1/.test(handleCss));

// --- HTML：六格與單位選單 ---
const order = ["posLeft", "posRight", "posTop", "posBottom", "posWidth", "posHeight"].map(id => html.indexOf('id="' + id + '"'));
check("六格依 左、右、上、下、寬、高 順序", order.every((v, i) => v > 0 && (i === 0 || v > order[i - 1])));
for (const [id, label] of [["posLeft", "左"], ["posRight", "右"], ["posTop", "上"], ["posBottom", "下"], ["posWidth", "寬"], ["posHeight", "高"]]) {
  check("標籤 " + label, html.includes('<label for="' + id + '">' + label + "</label>"));
}
check("不再有 X／Y 輸入格", !html.includes('<input id="x"') && !html.includes('<input id="y"'));
const unitSel = slice('<select id="posUnit"', "</select>");
check("單位選單 pt/mm/cm/in", ["pt", "mm", "cm", "in"].every(u => unitSel.includes('value="' + u + '"')));
check("單位選單在位置格上方", html.indexOf('id="posUnit"') < order[0]);
check("位置區兩欄格線", /\.pos-grid\s*\{[^}]*grid-template-columns:\s*1fr 1fr/.test(html));

function makeEnv(store) {
  const els = {};
  const el = (id) => (els[id] ||= {
    id, value: "", listeners: {},
    addEventListener(t, fn) { (this.listeners[t] ||= []).push(fn); },
    fire(t) { for (const fn of this.listeners[t] || []) fn(); },
    onchange: null,
  });
  const localStorage = {
    getItem: (k) => (k in store ? store[k] : null),
    setItem: (k, v) => { store[k] = String(v); },
    removeItem: (k) => { delete store[k]; },
  };
  const ctx = { localStorage, doc: { pages: [{ width: 595.28, height: 841.89 }] }, page: 0, $: el };
  vm.createContext(ctx);
  vm.runInContext(code + "\nglobalThis.P = { get rect() { return posRect; }, get unit() { return posUnit; } };", ctx);
  return { ctx, el, store };
}
const ids = { left: "posLeft", right: "posRight", top: "posTop", bottom: "posBottom", width: "posWidth", height: "posHeight" };
const shown = (e) => Object.fromEntries(Object.entries(ids).map(([k, id]) => [k, e.el(id).value]));
function edit(e, key, value) {
  e.el(ids[key]).value = String(value);
  e.el(ids[key]).fire("input");
  e.el(ids[key]).fire("change");
}

// 截圖範例：insuredName X 95.5, Y 544.95, 寬 247.33, 高 24.48
const F = { x: 95.5, y: 544.95, w: 247.33, h: 24.48, page: 0 };
const PH = 841.89;

let e = makeEnv({});
check("預設單位 pt", e.ctx.P.unit === "pt" && e.el("posUnit").value === "pt");
e.ctx.setPosRect(F);
let s = shown(e);
check("pt 顯示 左", s.left === "95.5");
check("pt 顯示 右 = x + w", s.right === "342.83");
check("pt 顯示 上 = pageH - (y + h)", s.top === "272.46");
check("pt 顯示 下 = pageH - y", s.bottom === "296.94");
check("pt 顯示 寬／高", s.width === "247.33" && s.height === "24.48");

// 來回換算
const a = e.ctx.acrobatFromPdf({ ...F, pageH: PH });
const back = e.ctx.pdfFromAcrobat(a, PH);
check("PDF ↔ Acrobat 來回換算", near(back.x, F.x) && near(back.y, F.y) && near(back.w, F.w) && near(back.h, F.h));
let rt = true;
for (let i = 0; i < 200; i++) {
  const r = { x: Math.random() * 500, y: Math.random() * 800, w: 6 + Math.random() * 80, h: 6 + Math.random() * 40, pageH: PH };
  const b = e.ctx.pdfFromAcrobat(e.ctx.acrobatFromPdf(r), PH);
  rt &&= near(b.x, r.x) && near(b.y, r.y) && near(b.w, r.w) && near(b.h, r.h);
}
check("隨機 200 組來回換算無誤差", rt);

// 連動規則
e.ctx.setPosRect(F); edit(e, "left", 100);
s = shown(e);
check("改左：寬不變、右＝左＋寬", s.left === "100" && s.width === "247.33" && s.right === "347.33" && near(e.ctx.P.rect.x, 100));
check("改左：垂直方向不變", s.top === "272.46" && s.bottom === "296.94");

e.ctx.setPosRect(F); edit(e, "right", 300);
s = shown(e);
check("改右：左不變、寬＝右－左", s.left === "95.5" && s.width === "204.5" && near(e.ctx.P.rect.w, 204.5) && near(e.ctx.P.rect.x, 95.5));

e.ctx.setPosRect(F); edit(e, "right", 50);
s = shown(e);
check("改右小於左：寬不小於最小值 6", s.width === "6" && s.right === "101.5");

e.ctx.setPosRect(F); edit(e, "top", 300);
s = shown(e);
check("改上：高不變、下＝上＋高", s.top === "300" && s.height === "24.48" && s.bottom === "324.48");
check("改上：原生 y = pageH - (上 + 高)", near(e.ctx.P.rect.y, PH - (300 + 24.48)) && near(e.ctx.P.rect.h, 24.48));

e.ctx.setPosRect(F); edit(e, "bottom", 280);
s = shown(e);
check("改下：上不變、高＝下－上", s.top === "272.46" && s.height === "7.54" && near(e.ctx.P.rect.h, 7.54));
check("改下：原生 y = pageH - 下", near(e.ctx.P.rect.y, PH - 280));

e.ctx.setPosRect(F); edit(e, "bottom", 100);
s = shown(e);
check("改下小於上：高不小於最小值 6", s.height === "6" && s.bottom === "278.46" && near(e.ctx.P.rect.y, PH - 278.46));

e.ctx.setPosRect(F); edit(e, "width", 100);
s = shown(e);
check("改寬：左不變、右＝左＋寬", s.left === "95.5" && s.right === "195.5" && near(e.ctx.P.rect.w, 100));

e.ctx.setPosRect(F); edit(e, "height", 30);
s = shown(e);
check("改高：上不變、下＝上＋高", s.top === "272.46" && s.bottom === "302.46" && near(e.ctx.P.rect.h, 30));
check("改高：原生 y 跟著調整使上邊不動", near(e.ctx.P.rect.y, PH - (272.46 + 30)));

e.ctx.setPosRect(F); edit(e, "width", 1);
check("改寬小於最小值：夾到 6", shown(e).width === "6");

// 單位換算
check("1 in = 72 pt", near(e.ctx.unitToPt(1, "in"), 72));
check("1 cm = 72/2.54 pt", near(e.ctx.unitToPt(1, "cm"), 72 / 2.54));
check("1 mm = 72/25.4 pt", near(e.ctx.unitToPt(1, "mm"), 72 / 25.4));
check("pt 不變", near(e.ctx.ptToUnit(95.5, "pt"), 95.5));

const store = {};
e = makeEnv(store);
e.ctx.setPosRect(F);
e.el("posUnit").value = "mm"; e.el("posUnit").onchange();
s = shown(e);
check("切 mm 顯示換算", s.left === String(Math.round(95.5 * 25.4 / 72 * 100) / 100) && s.width === String(Math.round(247.33 * 25.4 / 72 * 100) / 100));
check("切 mm 記住選擇", store["pdf-tagger-pos-unit"] === "mm");
e.el("posUnit").value = "cm"; e.el("posUnit").onchange();
s = shown(e);
check("切 cm 顯示換算", s.left === "3.37" && s.top === "9.61");
e.el("posUnit").value = "in"; e.el("posUnit").onchange();
s = shown(e);
check("切 in 顯示換算", s.left === "1.33" && s.right === "4.76");
check("切換單位不改內部 pt", near(e.ctx.P.rect.x, 95.5) && near(e.ctx.P.rect.w, 247.33));
let ap = e.ctx.posApplyRect(F);
check("切換單位後套用仍為原 pt", ap.x === 95.5 && ap.y === 544.95 && ap.w === 247.33 && ap.h === 24.48);
e.el("posUnit").value = "pt"; e.el("posUnit").onchange();
s = shown(e);
check("切回 pt 顯示與原本相同（無漂移）", s.left === "95.5" && s.right === "342.83" && s.top === "272.46" && s.bottom === "296.94");

// 重新載入記住單位
store["pdf-tagger-pos-unit"] = "in";
e = makeEnv(store);
check("重新載入沿用上次單位 in", e.ctx.P.unit === "in" && e.el("posUnit").value === "in");
e = makeEnv({ "pdf-tagger-pos-unit": "bogus" });
check("無效單位回到 pt", e.ctx.P.unit === "pt");

// 在 mm 下編輯
e = makeEnv({});
e.ctx.setPosRect(F);
e.ctx.setPosUnit("mm");
edit(e, "left", 50); // 50 mm
check("mm 下改左：內部 x = 50mm 換算 pt", near(e.ctx.P.rect.x, 50 * 72 / 25.4));
s = shown(e);
check("mm 下改左：寬不變（mm）", s.width === String(Math.round(247.33 * 25.4 / 72 * 100) / 100));
ap = e.ctx.posApplyRect(F);
check("mm 下套用換回 pt", near(ap.x, 50 * 72 / 25.4) && near(ap.y, 544.95));
edit(e, "top", 100); // 100 mm from top
check("mm 下改上：原生 y 正確", near(e.ctx.P.rect.y, PH - (100 * 72 / 25.4 + 24.48)));

// 輸入中的空白不動作
e = makeEnv({});
e.ctx.setPosRect(F);
e.el("posLeft").value = ""; e.el("posLeft").fire("input");
check("清空輸入時不改內部值", near(e.ctx.P.rect.x, 95.5));

// 沒選欄位
e.ctx.setPosRect(null);
check("未選欄位時 posRect 為空", e.ctx.P.rect === null);

for (const [n, ok] of results) console.log((ok ? "PASS " : "FAIL ") + n);
console.log(results.filter(r => r[1]).length + "/" + results.length + " passed");
