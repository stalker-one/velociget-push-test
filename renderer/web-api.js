'use strict';
(function () {
  const isChildDialog = window.parent && window.parent !== window && /\/dialogs\//.test(location.pathname);
  const dialogParams = new URLSearchParams(location.search);
  const dialogId = dialogParams.get('id') || '';
  const dialogKind = (() => {
    const m = /\/dialogs\/([a-z]+)\.html$/i.exec(location.pathname);
    return m ? m[1] : '';
  })();

  const listeners = {
    'dm:update': new Set(),
    'ui:cmd': new Set(),
    'ui:add-url': new Set(),
  };

  function emit(channel, value) {
    for (const cb of listeners[channel] || []) {
      try {
        cb(value);
      } catch (e) {
        console.error(e);
      }
    }
  }

  function on(channel) {
    return (cb) => {
      if (!listeners[channel]) listeners[channel] = new Set();
      listeners[channel].add(cb);
      return () => listeners[channel].delete(cb);
    };
  }

  async function invoke(channel, arg) {
    const res = await fetch(`/api/rpc/${encodeURIComponent(channel)}`, {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ arg }),
    });
    const data = await res.json().catch(() => ({}));
    if (!res.ok) throw new Error(data.error || `Request failed (${res.status})`);
    return data.result;
  }

  // ---- floating modal host for original dialog HTML pages (replaces Electron BrowserWindow) ----
  const openDialogs = new Map(); // `${kind}:${id}` -> { backdrop, frame }

  function ensureModalStyles() {
    if (document.getElementById('idm-web-modal-style')) return;
    const style = document.createElement('style');
    style.id = 'idm-web-modal-style';
    style.textContent =
      '.idm-modal-host{position:fixed;inset:0;z-index:200;display:flex;align-items:center;justify-content:center;background:rgba(8,14,32,.42);padding:16px;}' +
      '.idm-modal-win{background:var(--surface,#fff);border:1px solid var(--line,#e2e7ef);border-radius:12px;box-shadow:0 24px 60px rgba(10,20,48,.38);overflow:hidden;display:flex;flex-direction:column;max-width:96vw;max-height:92vh;}' +
      '.idm-modal-bar{display:flex;align-items:center;justify-content:space-between;padding:6px 10px 6px 14px;background:var(--bg,#f4f6fa);border-bottom:1px solid var(--line,#e2e7ef);font-size:12px;font-weight:600;color:var(--text,#1c2433);}' +
      '.idm-modal-bar button{min-height:22px;padding:0 8px;border:0;background:transparent;font-size:16px;line-height:1;cursor:pointer;color:var(--muted,#66728a);border-radius:6px;}' +
      '.idm-modal-bar button:hover{background:rgba(0,0,0,.08);color:var(--text,#1c2433);}' +
      '.idm-modal-frame{border:0;display:block;background:var(--surface,#fff);max-width:96vw;max-height:calc(92vh - 34px);}';
    document.head.appendChild(style);
  }

  const DIALOG_TITLES = {
    fileinfo: 'Download File Info',
    progress: 'Download Progress',
    complete: 'Download Complete',
  };

  function openModalDialog(kind, id, width = 540, height = 420) {
    if (isChildDialog) return;
    const key = `${kind}:${id}`;
    const existing = openDialogs.get(key);
    if (existing) {
      document.body.appendChild(existing.host);
      return;
    }
    ensureModalStyles();
    const host = document.createElement('div');
    host.className = 'idm-modal-host';
    host.dataset.key = key;

    const box = document.createElement('div');
    box.className = 'idm-modal-win';

    const bar = document.createElement('div');
    bar.className = 'idm-modal-bar';
    const title = document.createElement('span');
    title.textContent = DIALOG_TITLES[kind] || 'IDM By Encodal';
    const closeBtn = document.createElement('button');
    closeBtn.type = 'button';
    closeBtn.setAttribute('aria-label', 'Close');
    closeBtn.textContent = '×';
    closeBtn.onclick = () => {
      if (kind === 'fileinfo') invoke('dm:cancelAsk', id).catch(() => {});
      closeModalDialog(kind, id);
    };
    bar.appendChild(title);
    bar.appendChild(closeBtn);

    const frame = document.createElement('iframe');
    frame.className = 'idm-modal-frame';
    frame.style.width = `${Math.min(width, Math.max(320, window.innerWidth - 40))}px`;
    frame.style.height = `${Math.min(height, Math.max(180, window.innerHeight - 90))}px`;
    frame.src = `/dialogs/${encodeURIComponent(kind)}.html?id=${encodeURIComponent(id)}`;

    box.appendChild(bar);
    box.appendChild(frame);
    host.appendChild(box);
    document.body.appendChild(host);
    openDialogs.set(key, { host, frame });
  }

  function closeModalDialog(kind, id) {
    const key = `${kind}:${id}`;
    const entry = openDialogs.get(key);
    if (!entry) return;
    entry.host.remove();
    openDialogs.delete(key);
  }

  if (!isChildDialog) {
    window.addEventListener('message', (e) => {
      if (e.origin !== location.origin || !e.data || typeof e.data !== 'object') return;
      const { type, kind, id, height } = e.data;
      if (type === 'idm-dialog-close') closeModalDialog(kind, id);
      if (type === 'idm-dialog-resize') {
        const entry = openDialogs.get(`${kind}:${id}`);
        if (entry && height > 0) {
          const clamped = Math.max(160, Math.min(window.innerHeight - 90, Math.round(height)));
          entry.frame.style.height = `${clamped}px`;
        }
      }
    });
  }

  // ---- SSE live updates --------------------------------------------------------------------
  let es = null;
  function connectEvents() {
    if (es) return;
    es = new EventSource('/api/events');
    es.addEventListener('dm:update', (e) => {
      try {
        emit('dm:update', JSON.parse(e.data));
      } catch { /* ignore malformed frame */ }
    });
    es.addEventListener('ui:dialog', (e) => {
      if (isChildDialog) return;
      try {
        const msg = JSON.parse(e.data);
        if (msg.action === 'open') openModalDialog(msg.kind, msg.id, msg.width, msg.height);
        else if (msg.action === 'close') closeModalDialog(msg.kind, msg.id);
      } catch { /* ignore */ }
    });
  }
  connectEvents();

  // ---- browser helpers ---------------------------------------------------------------------
  function triggerBrowserDownload(url) {
    if (!url) return;
    const a = document.createElement('a');
    a.href = url;
    a.download = '';
    document.body.appendChild(a);
    a.click();
    a.remove();
  }

  // ---- window.api implementation matching electron/preload.js ------------------------------
  window.api = {
    list: () => invoke('dm:list'),
    get: (id) => invoke('dm:get', id),
    patch: (arg) => invoke('dm:patch', arg),
    confirm: (arg) => invoke('dm:confirm', arg),
    cancelAsk: (id) => invoke('dm:cancelAsk', id),
    probe: (id) => invoke('dm:probe', id),
    categoryDir: (cat) => invoke('dm:category-dir', cat),
    deleteCompleted: () => invoke('dm:deleteCompleted'),
    toolStatus: () => invoke('tools:status'),
    installTool: (which) => invoke('tools:install', which),
    openProgress: (id) => {
      if (!isChildDialog) openModalDialog('progress', id, 560, 600);
      return invoke('dialog:progress', id);
    },
    resizeWindow: (height) => {
      if (isChildDialog) {
        window.parent.postMessage({ type: 'idm-dialog-resize', kind: dialogKind, id: dialogId, height }, location.origin);
      }
    },
    closeWindow: () => {
      if (isChildDialog) {
        window.parent.postMessage({ type: 'idm-dialog-close', kind: dialogKind, id: dialogId }, location.origin);
      }
    },
    onCommand: on('ui:cmd'),
    add: (arg) => invoke('dm:add', arg),
    apiCall: (route, body) => invoke('dm:apiCall', { route, body }),
    action: (arg) => invoke('dm:action', arg),
    startAll: () => invoke('dm:startAll'),
    pauseAll: () => invoke('dm:pauseAll'),
    getSettings: () => invoke('settings:get'),
    setSettings: (patch) => invoke('settings:set', patch),
    saveQueue: (q) => invoke('queue:save', q),
    deleteQueue: (id) => invoke('queue:delete', id),
    startQueue: (id) => invoke('queue:start', id),
    stopQueue: (id) => invoke('queue:stop', id),
    batchPreview: (pattern) => invoke('batch:preview', pattern),
    grab: (opts) => invoke('grab:run', opts),
    grabCancel: () => invoke('grab:cancel'),
    chooseDir: async () => {
      const s = await invoke('settings:get');
      const next = window.prompt('Download folder path on the server:', (s && s.downloadDir) || '');
      return next && next.trim() ? next.trim() : null;
    },
    openPath: async (savePath) => {
      const r = await invoke('shell:open', savePath);
      if (r && r.downloadUrl) triggerBrowserDownload(r.downloadUrl);
    },
    showInFolder: async (savePath) => {
      const r = await invoke('shell:show', savePath);
      if (r && r.downloadUrl) triggerBrowserDownload(r.downloadUrl);
    },
    appInfo: () => invoke('app:info'),
    openExtensionFolder: async () => null,
    copy: (text) => {
      if (navigator.clipboard && navigator.clipboard.writeText) {
        return navigator.clipboard.writeText(String(text)).catch(() => {});
      }
      return Promise.resolve();
    },
    checkUpdate: () => invoke('app:checkUpdate'),
    openLink: async (url) => {
      const s = String(url || '');
      if (!/^https:\/\/github\.com\/stalker-one\//.test(s)) return null;
      const a = document.createElement('a');
      a.href = s;
      a.target = '_blank';
      a.rel = 'noopener noreferrer';
      document.body.appendChild(a);
      a.click();
      a.remove();
      return true;
    },
    onUpdate: on('dm:update'),
    onAddUrl: on('ui:add-url'),
  };
})();
