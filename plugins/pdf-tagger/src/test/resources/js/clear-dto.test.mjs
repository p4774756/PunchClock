// Node 模擬瀏覽器，實際執行 editor.html 裡的 DTO 相關函式。
import fs from "node:fs";
import vm from "node:vm";

const html = fs.readFileSync(process.argv[2], "utf8");
function slice(startMarker, endMarker) {
  const a = html.indexOf(startMarker);
  const b = html.indexOf(endMarker, a);
  if (a < 0 || b < 0) throw new Error("找不到區段: " + startMarker);
  return html.slice(a, b);
}
const code = [
  slice("let dtoFields = [];", "// #1541"),
  slice("const DTO_STORE = ", "\n"),
  slice("function loadProps()", '$("propApply").onclick'),
  slice("function loadAssistStores()", "const _renderList"),
].join("\n");

function makeEnv(store) {
  const els = {};
  const el = (id) => (els[id] ||= {
    id, value: "", textContent: "", innerHTML: "", hidden: false, disabled: false, onclick: null,
    children: [],
    appendChild(c) { this.children.push(c); },
  });
  // unusedDto：innerHTML = "" 要清空 children
  const unused = el("unusedDto");
  Object.defineProperty(unused, "innerHTML", { get() { return this._h || ""; }, set(v) { this._h = v; if (v === "") this.children = []; } });
  el("btnDtoClear").disabled = true;
  const localStorage = {
    getItem: (k) => (k in store ? store[k] : null),
    setItem: (k, v) => { store[k] = String(v); },
    removeItem: (k) => { delete store[k]; },
  };
  const ctx = {
    localStorage, doc: null, properties: [], selection: new Set(), selected: null, draft: null,
    drawBoxes() {}, renderList() {},
    $: el,
    document: { createElement: () => ({ textContent: "", title: "", onclick: null }) },
    setBusy(t) { ctx.status = t; },
    clearBusy(t) { if (t != null) ctx.status = t; },
    api: async () => ({ fields: [] }),
    status: "",
  };
  vm.createContext(ctx);
  vm.runInContext(code + "\nloadAssistStores();\nglobalThis.dtoFieldsRef = () => dtoFields; globalThis.setDto = (v) => { dtoFields = v; };", ctx);
  return { ctx, el, store };
}

const results = [];
function check(name, cond) { results.push([name, !!cond]); if (!cond) process.exitCode = 1; }

check("按鈕存在且在匯入 DTO 資料夾旁", html.indexOf('id="btnDtoClear"') > html.indexOf('id="btnDtoFolder"'));
check("按鈕初始 disabled", /<button id="btnDtoClear"[^>]*\sdisabled/.test(html));

// 1. 沒有匯入 DTO
let e = makeEnv({});
check("無 DTO 時按鈕停用", e.el("btnDtoClear").disabled === true);
e.el("propText").value = "manualA\nmanualB";
e.ctx.applyProps(e.el("propText").value);
e.el("btnDtoClear").onclick();
check("無 DTO 時按清除不動手動清單", e.el("propText").value === "manualA\nmanualB" && e.ctx.properties.join() === "manualA,manualB");

// 2. 已匯入 DTO（模擬重新整理後從 localStorage 載入）
const store = { "pdf-tagger-dto-fields": JSON.stringify([{ path: "#data.dtoX", comment: "" }, { path: "#data.manualA" }, { path: "#data.dtoY" }]), "pdf-tagger-props": "manualA\nmanualB" };
e = makeEnv(store);
e.ctx.loadProps();
check("載入已存 DTO 後按鈕啟用", e.el("btnDtoClear").disabled === false);
check("載入後屬性合併手動與 DTO", e.ctx.properties.join() === "manualA,manualB,dtoX,dtoY");
check("載入後列出未使用 DTO 欄位", e.el("unusedDto").children.length === 3);
e.el("btnDtoClear").onclick();
check("清除後 dtoFields 為空", e.ctx.dtoFieldsRef().length === 0);
check("清除後 localStorage 已移除", !("pdf-tagger-dto-fields" in store));
check("清除後手動屬性清單保留", e.el("propText").value === "manualA\nmanualB" && store["pdf-tagger-props"] === "manualA\nmanualB");
check("清除後屬性提示只剩手動", e.ctx.properties.join() === "manualA,manualB");
check("清除後未使用清單回到提示文字", e.el("unusedDto").children.length === 1 && e.el("unusedDto").children[0].textContent.startsWith("匯入 DTO 後"));
check("清除後按鈕停用", e.el("btnDtoClear").disabled === true);
check("清除後狀態訊息", e.ctx.status === "已清除已匯入的 DTO 欄位");

// 3. 重新整理仍保持清除
e = makeEnv(store);
e.ctx.loadProps();
check("重新整理後仍無 DTO", e.ctx.dtoFieldsRef().length === 0 && e.el("btnDtoClear").disabled === true);

// 4. 再匯入後重新啟用
e.ctx.setDto([{ path: "#data.again" }]);
e.ctx.saveDtoStore();
check("再匯入後按鈕啟用", e.el("btnDtoClear").disabled === false && store["pdf-tagger-dto-fields"]);
check("再匯入後屬性提示含 DTO", e.ctx.properties.includes("again"));

for (const [n, ok] of results) console.log((ok ? "PASS " : "FAIL ") + n);
console.log(results.filter(r => r[1]).length + "/" + results.length + " passed");
