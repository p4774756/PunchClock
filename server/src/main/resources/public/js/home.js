/** #1464 首頁聯絡信箱：分段組字，原始碼不出現完整字串。 */

export function authorHandle() {
  return "p4774756";
}

export function authorEmail() {
  const local = ["p47", "747", "56"].join("");
  const host = ["gma", "il.", "com"].join("");
  return local + String.fromCharCode(64) + host;
}

export function authorMailto() {
  return "mailto:" + authorEmail();
}

export function mountHomeContact(opts) {
  const doc = (opts && opts.doc) || (typeof document !== "undefined" ? document : null);
  const win = (opts && opts.win) || (typeof window !== "undefined" ? window : null);
  if (!doc) return null;
  const btn = doc.querySelector("[data-home-mail]");
  const text = doc.querySelector("[data-home-mail-text]");
  if (!btn) return null;
  if (text) text.textContent = authorEmail();

  function onMail(ev) {
    if (ev && typeof ev.preventDefault === "function") ev.preventDefault();
    const href = authorMailto();
    if (opts && typeof opts.openMail === "function") {
      opts.openMail(href);
      return;
    }
    if (win && win.location) {
      try { win.location.href = href; } catch { /* 測試環境可能沒有可寫的 location */ }
    }
  }

  btn.addEventListener("click", onMail);
  return {
    getEmail: authorEmail,
    destroy() {
      btn.removeEventListener("click", onMail);
    }
  };
}

if (typeof document !== "undefined") {
  mountHomeContact();
}
