/**
 * #1926 主控台「帳號」分頁：admin 建立一般帳號、重設密碼／心跳 Token、停用與刪除。
 * 心跳 Token 伺服器只存雜湊，所以只在建立或重設時顯示一次，附複製按鈕。
 */
import { adminFetch } from './admin-session.js';

export const ACCOUNTS_API = '/api/admin/accounts';

export function escapeAccountHtml(s) {
  return String(s == null ? '' : s)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

function formatDate(ms) {
  const n = Number(ms);
  if (!Number.isFinite(n) || n <= 0) return '';
  const d = new Date(n);
  return d.getFullYear() + '/' + String(d.getMonth() + 1).padStart(2, '0') + '/' + String(d.getDate()).padStart(2, '0');
}

/** 一個帳號一列；按鈕用 data-account-action 與 data-username 交給事件委派。 */
export function accountRowHtml(a) {
  const name = escapeAccountHtml(a && a.username);
  const enabled = !!(a && a.enabled);
  const devices = Array.isArray(a && a.devices) ? a.devices : [];
  const deviceText = devices.length
    ? devices.map(escapeAccountHtml).join('、')
    : '還沒有裝置';
  const created = formatDate(a && a.createdAt);
  return '<article class="account-row' + (enabled ? '' : ' is-disabled') + '" data-username="' + name + '">'
    + '<div class="account-main">'
    + '<strong class="account-name">' + name + '</strong>'
    + '<span class="chip ' + (enabled ? 'chip-online' : 'chip-offline') + '">' + (enabled ? '啟用中' : '已停用') + '</span>'
    + (created ? '<small class="account-meta">建立於 ' + escapeAccountHtml(created) + '</small>' : '')
    + '</div>'
    + '<div class="account-devices"><span class="account-meta">裝置：</span>' + deviceText + '</div>'
    + '<div class="account-actions">'
    + '<button type="button" class="btn btn-ghost" data-account-action="password" data-username="' + name + '">重設密碼</button>'
    + '<button type="button" class="btn btn-ghost" data-account-action="token" data-username="' + name + '">重設心跳 Token</button>'
    + '<button type="button" class="btn btn-ghost" data-account-action="' + (enabled ? 'disable' : 'enable') + '" data-username="' + name + '">'
    + (enabled ? '停用' : '啟用') + '</button>'
    + '<button type="button" class="btn btn-ghost-danger" data-account-action="delete" data-username="' + name + '">刪除</button>'
    + '</div>'
    + '</article>';
}

export function accountsListHtml(accounts) {
  const list = Array.isArray(accounts) ? accounts : [];
  if (!list.length) return '<p class="gallery-lead">還沒有一般帳號。</p>';
  return list.map(accountRowHtml).join('');
}

async function readJson(res) {
  try {
    return await res.json();
  } catch (_e) {
    return null;
  }
}

export function createAccountsController(opts) {
  const o = opts || {};
  const w = o.win || window;
  const d = o.doc || document;
  const root = d.querySelector('[data-accounts]');
  if (!root) return { refresh: () => Promise.resolve(false) };
  const form = root.querySelector('[data-accounts-form]');
  const userInput = root.querySelector('[data-accounts-username]');
  const pwdInput = root.querySelector('[data-accounts-password]');
  const statusEl = root.querySelector('[data-accounts-status]');
  const listEl = root.querySelector('[data-accounts-list]');
  const secretBox = root.querySelector('[data-accounts-secret]');
  const secretTitle = root.querySelector('[data-accounts-secret-title]');
  const secretValue = root.querySelector('[data-accounts-secret-value]');
  const confirmFn = o.confirm || ((msg) => w.confirm(msg));
  const promptFn = o.prompt || ((msg) => w.prompt(msg));

  function setStatus(text, isError) {
    if (!statusEl) return;
    statusEl.textContent = text || '';
    if (statusEl.classList && typeof statusEl.classList.toggle === 'function') {
      statusEl.classList.toggle('is-error', !!isError);
    }
  }

  function showSecret(title, token) {
    if (!secretBox || !token) return;
    if (secretTitle) secretTitle.textContent = title;
    if (secretValue) secretValue.textContent = token;
    secretBox.hidden = false;
  }

  function hideSecret() {
    if (!secretBox) return;
    secretBox.hidden = true;
    if (secretValue) secretValue.textContent = '';
  }

  async function refresh() {
    try {
      const res = await adminFetch(w, ACCOUNTS_API, { headers: { Accept: 'application/json' } });
      const data = await readJson(res);
      if (!res.ok || !data || !data.success) {
        setStatus((data && data.message) || '讀取帳號失敗', true);
        return false;
      }
      if (listEl) listEl.innerHTML = accountsListHtml(data.accounts);
      return true;
    } catch (_e) {
      setStatus('讀取帳號失敗', true);
      return false;
    }
  }

  async function send(method, url, body) {
    const init = { method, headers: { Accept: 'application/json' } };
    if (body !== undefined) {
      init.headers['Content-Type'] = 'application/json';
      init.body = JSON.stringify(body);
    }
    const res = await adminFetch(w, url, init);
    const data = await readJson(res);
    return { ok: !!(res.ok && data && data.success), data: data || {} };
  }

  function userUrl(username, suffix) {
    return ACCOUNTS_API + '/' + encodeURIComponent(username) + (suffix || '');
  }

  if (form) {
    form.addEventListener('submit', async (ev) => {
      ev.preventDefault();
      const username = userInput ? userInput.value.trim() : '';
      const password = pwdInput ? pwdInput.value : '';
      setStatus('建立中…');
      const r = await send('POST', ACCOUNTS_API, { username, password });
      setStatus(r.data.message || (r.ok ? '已建立帳號' : '建立失敗'), !r.ok);
      if (r.ok) {
        if (userInput) userInput.value = '';
        if (pwdInput) pwdInput.value = '';
        showSecret(username + ' 的心跳 Token', r.data.heartbeatToken);
        await refresh();
      }
    });
  }

  root.addEventListener('click', async (ev) => {
    const t = ev.target;
    if (!t || typeof t.closest !== 'function') return;
    if (t.closest('[data-accounts-secret-close]')) {
      hideSecret();
      return;
    }
    if (t.closest('[data-accounts-secret-copy]')) {
      const token = secretValue ? secretValue.textContent : '';
      try {
        await w.navigator.clipboard.writeText(token);
        setStatus('已複製心跳 Token');
      } catch (_e) {
        setStatus('無法自動複製，請手動選取複製', true);
      }
      return;
    }
    const btn = t.closest('[data-account-action]');
    if (!btn) return;
    const action = btn.getAttribute('data-account-action');
    const username = btn.getAttribute('data-username') || '';
    let r = null;
    if (action === 'password') {
      const pwd = promptFn('輸入 ' + username + ' 的新密碼（至少 8 個字）');
      if (!pwd) return;
      r = await send('POST', userUrl(username, '/password'), { password: pwd });
    } else if (action === 'token') {
      if (!confirmFn('重設後舊的心跳 Token 立刻失效，' + username + ' 的電腦要改貼新的 Token。確定重設？')) return;
      r = await send('POST', userUrl(username, '/token'));
      if (r.ok) showSecret(username + ' 的新心跳 Token', r.data.heartbeatToken);
    } else if (action === 'disable') {
      if (!confirmFn('停用後 ' + username + ' 會立刻被登出，裝置也無法連線、聊天或傳檔。確定停用？')) return;
      r = await send('POST', userUrl(username, '/enabled'), { enabled: false });
    } else if (action === 'enable') {
      r = await send('POST', userUrl(username, '/enabled'), { enabled: true });
    } else if (action === 'delete') {
      if (!confirmFn('刪除 ' + username + ' 後無法復原，裝置歸屬也會一起清掉。確定刪除？')) return;
      r = await send('DELETE', userUrl(username));
    }
    if (!r) return;
    setStatus(r.data.message || (r.ok ? '已更新' : '操作失敗'), !r.ok);
    if (r.ok) await refresh();
  });

  return { refresh, showSecret, hideSecret };
}
