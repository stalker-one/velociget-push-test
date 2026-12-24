'use strict';
const http = require('http');
const fs = require('fs');
const fsp = fs.promises;
const path = require('path');

const { DownloadManager } = require('./src/core/manager');
const { createApiServer } = require('./src/core/server');
const { expandPattern } = require('./src/core/batch');
const { grab } = require('./src/core/grabber');
const { dispatcherFor } = require('./src/core/http');
const { probe } = require('./src/core/download-task');
const tools = require('./src/core/tools');
const names = require('./src/core/filename');
const pkg = require('./package.json');

const HOST = '0.0.0.0';
const PORT = Number(process.env.PORT) || 3000;
const RENDERER_DIR = path.resolve(__dirname, 'renderer');
const DATA_DIR = path.resolve(process.env.DATA_DIR || path.join(__dirname, '.data'));
const DEFAULT_DL_DIR = path.join(DATA_DIR, 'Downloads');
const EXT_DIR = path.resolve(__dirname, 'extension');
const MAX_BODY = 2 * 1024 * 1024;

const ALLOWED_API_ROUTES = new Set([
  'POST /api/probe-media',
  'POST /api/link-details',
  'POST /api/link-frame',
  'POST /api/add',
  'POST /api/add-many',
]);

const MIME = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'application/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.jpeg': 'image/jpeg',
  '.gif': 'image/gif',
  '.svg': 'image/svg+xml',
  '.ico': 'image/x-icon',
  '.webp': 'image/webp',
  '.woff2': 'font/woff2',
};

let manager = null;
let api = null;
let pushTimer = null;
let grabAbort = null;
const confirmedAsk = new Set();
const sseClients = new Set();

// ---- SSE broadcasting --------------------------------------------------------------------

function sendEvent(event, data) {
  const payload = `event: ${event}\ndata: ${JSON.stringify(data)}\n\n`;
  for (const res of sseClients) {
    try {
      res.write(payload);
    } catch {
      sseClients.delete(res);
    }
  }
}

function broadcast() {
  if (!manager || !sseClients.size) return;
  sendEvent('dm:update', manager.list());
}

function pushNow() {
  broadcast();
}

function schedulePush() {
  if (pushTimer) return;
  pushTimer = setTimeout(() => {
    pushTimer = null;
    pushNow();
  }, 350);
}

function openDialog(kind, id, size) {
  sendEvent('ui:dialog', { action: 'open', kind, id, width: size[0], height: size[1] });
}

function closeDialog(kind, id) {
  sendEvent('ui:dialog', { action: 'close', kind, id });
}

const openProgress = (id) => {
  if (manager && manager.getSettings().showProgressDialog) {
    openDialog('progress', id, [560, 600]);
  }
};

async function dropPristine(id) {
  const t = manager && manager.get(id);
  if (t && t.rec.state === 'paused' && !t.rec.savePath && !t.rec.downloaded && !t.running) {
    await manager.remove(id);
    pushNow();
  }
}

function onCompleted(id) {
  const t = manager && manager.get(id);
  if (!t) return;
  closeDialog('progress', id);
  if (manager.getSettings().showCompleteDialog) {
    openDialog('complete', id, [520, 260]);
  }
  pushNow();
}

// ---- site-video tools --------------------------------------------------------------------

const toolStatus = () => {
  const s = manager.getSettings();
  return {
    ytdlp: tools.findYtdlp(s, manager.binDir),
    ffmpeg: tools.findFfmpeg(s, manager.binDir),
    deno: tools.findDeno(s, manager.binDir) || (tools.findNode() ? 'node' : null),
    platform: process.platform,
  };
};

async function updateYtdlpNow() {
  const s = manager.getSettings();
  const found = tools.findYtdlp(s, manager.binDir);
  try {
    if (!found) {
      const r = await tools.installYtdlp(manager.binDir, { settings: s });
      manager.setSettings({ ytdlpCheckedAt: Date.now() });
      return `Site video engine installed (yt-dlp ${r.version}).`;
    }
    if (found.path === 'yt-dlp') {
      return 'yt-dlp was found on your PATH; update it with your package manager (pip install -U yt-dlp).';
    }
    const r = await tools.updateYtdlp(found.path);
    manager.setSettings({ ytdlpCheckedAt: Date.now() });
    return r.ok ? `yt-dlp: ${r.message || 'up to date'}` : `Update failed: ${r.message}`;
  } catch (e) {
    return `Could not install/update yt-dlp: ${e.message}`;
  }
}

// ---- RPC handlers (mirrors electron/main.js IPC) -----------------------------------------

const rpc = {
  'dm:list': () => manager.list(),
  'dm:get': (id) => manager.get(id)?.snapshot() || null,

  'dm:apiCall': async ({ route, body } = {}) => {
    if (!ALLOWED_API_ROUTES.has(route)) throw Object.assign(new Error('Not allowed'), { status: 403 });
    return await api.call(route, body);
  },

  'dm:add': (p = {}) => {
    const urls = (p.urls || []).map((u) => String(u).trim()).filter(Boolean);
    const single = urls.length === 1;
    return urls.map((url) => {
      try {
        return manager.add({
          url,
          dir: p.dir || '',
          fileName: single ? p.fileName || '' : '',
          queueId: p.queueId || 'main',
          startNow: p.startNow !== false,
          ask: single && p.ask === true,
          referer: p.referer || '',
          connections: p.connections || 0,
          cookie: p.cookie || '',
          headers: p.headers || {},
        });
      } catch (e) {
        return { error: e.message, url };
      }
    });
  },

  'dm:action': async ({ ids = [], action, value } = {}) => {
    for (const id of ids) {
      if (action === 'start') {
        manager.start(id);
        openProgress(id);
      } else if (action === 'pause') manager.pause(id);
      else if (action === 'remove') await manager.remove(id, { deleteFile: false });
      else if (action === 'removeFile') await manager.remove(id, { deleteFile: true });
      else if (action === 'refresh') manager.refreshUrl(id, value);
      else if (action === 'queue') manager.moveToQueue(id, value);
      else if (action === 'redownload') {
        const t = manager.get(id);
        if (t) {
          await t.removePartial();
          Object.assign(t.rec, { segments: [], downloaded: 0, savePath: '', partPath: '', state: 'paused', completedAt: null });
          manager.start(id);
        }
      }
    }
    pushNow();
    return true;
  },

  'dm:deleteCompleted': async () => {
    for (const d of manager.list()) if (d.state === 'completed') await manager.remove(d.id);
    pushNow();
    return true;
  },

  'dm:startAll': () => { manager.startAll(); pushNow(); return true; },
  'dm:pauseAll': () => { manager.pauseAll(); pushNow(); return true; },
  'dm:patch': ({ id, patch } = {}) => manager.patch(id, patch || {}),

  'dm:confirm': ({ id, start, patch } = {}) => {
    if (patch) manager.patch(id, patch);
    confirmedAsk.add(id);
    closeDialog('fileinfo', id);
    if (start) {
      manager.start(id);
      openProgress(id);
    }
    pushNow();
    return true;
  },

  'dm:cancelAsk': async (id) => {
    closeDialog('fileinfo', id);
    if (!confirmedAsk.delete(id)) await dropPristine(id);
    return true;
  },

  'dm:probe': async (id) => {
    const t = manager.get(id);
    if (!t) return null;
    const r = t.rec;
    if (r.kind === 'ytdlp') {
      return {
        size: -1,
        fileName: r.pageTitle ? names.sanitize(r.pageTitle) + (r.ytdlp && r.ytdlp.audio ? '.m4a' : '.mp4') : '',
        note: r.ytdlp && r.ytdlp.height ? `${r.ytdlp.height}p video` : r.ytdlp && r.ytdlp.audio ? 'Audio only' : 'Best quality',
      };
    }
    if (r.kind === 'hls') return { size: -1, fileName: names.sanitize(r.pageTitle || 'video') + '.mp4', note: 'HLS stream' };
    if (r.kind === 'ftp') {
      return {
        size: -1,
        fileName: names.sanitize(decodeURIComponent(new URL(r.url).pathname.split('/').pop() || 'download')),
        note: 'FTP file',
      };
    }
    try {
      const s = manager.getSettings();
      const info = await probe(r.url, t.baseHeaders(), AbortSignal.timeout(20_000), dispatcherFor(s.proxy));
      return { size: info.total, fileName: info.fileName, resumable: info.resumable };
    } catch (e) {
      return { error: e.message };
    }
  },

  'dm:category-dir': (cat) => {
    const s = manager.getSettings();
    return s.categorize && cat !== 'General' ? path.join(s.downloadDir, cat) : s.downloadDir;
  },

  'settings:get': () => manager.getSettings(),
  'settings:set': (patch) => manager.setSettings(patch || {}),

  'queue:save': (q) => { manager.saveQueue(q); return manager.getSettings(); },
  'queue:delete': (id) => { manager.deleteQueue(id); return manager.getSettings(); },
  'queue:start': (id) => { manager.startQueue(id); pushNow(); return true; },
  'queue:stop': (id) => { manager.stopQueue(id); pushNow(); return true; },

  'batch:preview': (pattern) => {
    try {
      return { urls: expandPattern(pattern) };
    } catch (e) {
      return { error: e.message };
    }
  },

  'grab:run': async (opts = {}) => {
    grabAbort?.abort();
    grabAbort = new AbortController();
    try {
      return await grab({
        ...opts,
        signal: grabAbort.signal,
        dispatcher: dispatcherFor(manager.getSettings().proxy),
      });
    } catch (e) {
      return { error: e.message, files: [] };
    }
  },

  'grab:cancel': () => {
    grabAbort?.abort();
    return true;
  },

  'tools:status': () => toolStatus(),
  'tools:install': async (which) => {
    const s = manager.getSettings();
    try {
      if (which === 'ytdlp') return { ok: true, message: await updateYtdlpNow() };
      if (which === 'deno') {
        await tools.installDeno(manager.binDir, { settings: s });
        return { ok: true, message: 'Deno installed.' };
      }
      if (which === 'ffmpeg') {
        await tools.installFfmpeg(manager.binDir, { settings: s });
        return { ok: true, message: 'ffmpeg installed.' };
      }
    } catch (e) {
      return { ok: false, message: e.message };
    }
    return { ok: false, message: 'Unknown tool' };
  },

  'dialog:progress': (id) => {
    openDialog('progress', id, [560, 600]);
    return true;
  },

  'shell:open': (savePath) => {
    if (!savePath) return null;
    const match = [...manager.tasks.values()].find((t) => t.rec.savePath === savePath);
    return match ? { downloadUrl: `/api/files/${encodeURIComponent(match.rec.id)}` } : null;
  },

  'shell:show': (savePath) => {
    if (!savePath) return null;
    const match = [...manager.tasks.values()].find((t) => t.rec.savePath === savePath);
    return match ? { downloadUrl: `/api/files/${encodeURIComponent(match.rec.id)}` } : null;
  },

  'app:info': () => {
    const s = manager.getSettings();
    return {
      pairingCode: `${s.apiPort}:${s.apiToken}`,
      extensionDir: EXT_DIR,
      version: pkg.version,
      platform: process.platform,
    };
  },

  'app:checkUpdate': async () => {
    const fallbackUrl = 'https://github.com/stalker-one/velociget/releases/latest/download/IDM-By-Encodal-Setup.exe';
    const parseVer = (v) => String(v || '').replace(/^v/i, '').split('.').map((x) => parseInt(x, 10) || 0);
    const isNewer = (latest, cur) => {
      const a = parseVer(latest), b = parseVer(cur);
      return (a[0] - b[0] || a[1] - b[1] || a[2] - b[2]) > 0;
    };
    try {
      const r = await fetch('https://api.github.com/repos/stalker-one/velociget/releases/latest', {
        signal: AbortSignal.timeout(8000),
        headers: { 'cache-control': 'no-cache', 'Accept': 'application/vnd.github+json', 'User-Agent': 'IDM-By-Encodal' },
      });
      if (r.ok) {
        const rel = await r.json();
        const latest = String(rel.tag_name || '').replace(/^v/i, '');
        const asset = (rel.assets || []).find((x) => x.name === 'IDM-By-Encodal-Setup.exe');
        return {
          ok: true,
          current: pkg.version,
          latest: latest || pkg.version,
          newer: latest ? isNewer(latest, pkg.version) : false,
          downloadUrl: (asset && asset.browser_download_url) || fallbackUrl,
          notes: String(rel.body || '').trim(),
        };
      }
    } catch { }
    try {
      const r = await fetch('https://raw.githubusercontent.com/stalker-one/velociget/main/package.json', {
        signal: AbortSignal.timeout(8000),
        headers: { 'cache-control': 'no-cache' },
      });
      if (!r.ok) return { ok: false };
      const latest = String((await r.json()).version || '');
      return { ok: true, current: pkg.version, latest, newer: isNewer(latest, pkg.version), downloadUrl: fallbackUrl, notes: '' };
    } catch {
      return { ok: false };
    }
  },
};

// ---- HTTP helpers ------------------------------------------------------------------------

function readJson(req) {
  return new Promise((resolve, reject) => {
    let size = 0;
    const chunks = [];
    req.on('data', (c) => {
      size += c.length;
      if (size > MAX_BODY) {
        reject(Object.assign(new Error('Request too large'), { status: 413 }));
        req.destroy();
      } else chunks.push(c);
    });
    req.on('end', () => {
      if (!chunks.length) return resolve({});
      try {
        resolve(JSON.parse(Buffer.concat(chunks).toString('utf8')));
      } catch {
        reject(Object.assign(new Error('Invalid JSON'), { status: 400 }));
      }
    });
    req.on('error', reject);
  });
}

function sendJson(res, status, obj) {
  const body = JSON.stringify(obj);
  res.writeHead(status, {
    'content-type': 'application/json; charset=utf-8',
    'cache-control': 'no-store',
  });
  res.end(body);
}

async function serveStatic(res, reqPath) {
  let cleanPath = reqPath === '/' ? '/index.html' : reqPath;
  try {
    cleanPath = decodeURIComponent(cleanPath);
  } catch {
    res.writeHead(400);
    return res.end('Bad Request');
  }
  const target = path.resolve(RENDERER_DIR, '.' + cleanPath);
  if (target !== RENDERER_DIR && !target.startsWith(RENDERER_DIR + path.sep)) {
    res.writeHead(403);
    return res.end('Forbidden');
  }
  try {
    const st = await fsp.stat(target);
    if (!st.isFile()) {
      res.writeHead(404);
      return res.end('Not found');
    }
    const ext = path.extname(target).toLowerCase();
    res.writeHead(200, {
      'content-type': MIME[ext] || 'application/octet-stream',
      'cache-control': ext === '.html' ? 'no-cache' : 'no-cache',
    });
    fs.createReadStream(target).pipe(res);
  } catch {
    res.writeHead(404);
    res.end('Not found');
  }
}

async function serveDownloadedFile(res, id) {
  const task = manager && manager.get(id);
  if (!task || !task.rec.savePath) {
    res.writeHead(404);
    return res.end('File not found');
  }
  const filePath = task.rec.savePath;
  try {
    const st = await fsp.stat(filePath);
    if (!st.isFile()) {
      res.writeHead(404);
      return res.end('File not found');
    }
    const safeName = names.sanitize(task.rec.fileName || path.basename(filePath) || 'download');
    res.writeHead(200, {
      'content-type': 'application/octet-stream',
      'content-length': st.size,
      'content-disposition': `attachment; filename="${safeName.replace(/"/g, '_')}"`,
      'x-content-type-options': 'nosniff',
    });
    fs.createReadStream(filePath).pipe(res);
  } catch {
    res.writeHead(404);
    res.end('File not found');
  }
}

// ---- boot --------------------------------------------------------------------------------

async function main() {
  await fsp.mkdir(DEFAULT_DL_DIR, { recursive: true });
  manager = new DownloadManager({ dataDir: DATA_DIR });
  await manager.init();

  // Keep downloads contained inside the app's data folder if still pointing to a missing home path.
  if (!manager.getSettings().downloadDir || !fs.existsSync(manager.getSettings().downloadDir)) {
    manager.setSettings({ downloadDir: DEFAULT_DL_DIR });
  }

  manager.on('update', schedulePush);
  manager.on('progress', schedulePush);
  manager.on('removed', pushNow);
  manager.on('added', (id, o = {}) => {
    pushNow();
    if (!o.ask && o.startNow !== false) openProgress(id);
  });
  manager.on('ask', (id) => {
    if (manager.getSettings().showFileInfoDialog) openDialog('fileinfo', id, [520, 330]);
    else {
      manager.start(id);
      openProgress(id);
    }
  });
  manager.on('completed', onCompleted);

  api = createApiServer(manager, { onFocus: () => sendEvent('ui:focus', {}) });

  const server = http.createServer(async (req, res) => {
    const parsed = new URL(req.url || '/', `http://${req.headers.host || 'localhost'}`);
    const pathname = parsed.pathname;

    if (req.method === 'GET' && pathname === '/api/health') {
      return sendJson(res, 200, { ok: true, app: pkg.name, version: pkg.version });
    }

    if (req.method === 'GET' && pathname === '/api/events') {
      res.writeHead(200, {
        'content-type': 'text/event-stream; charset=utf-8',
        'cache-control': 'no-cache, no-transform',
        connection: 'keep-alive',
        'x-accel-buffering': 'no',
      });
      res.write(': connected\n\n');
      res.write(`event: dm:update\ndata: ${JSON.stringify(manager.list())}\n\n`);
      sseClients.add(res);
      req.on('close', () => sseClients.delete(res));
      return;
    }

    if (req.method === 'GET' && pathname.startsWith('/api/files/')) {
      const id = decodeURIComponent(pathname.slice('/api/files/'.length));
      return await serveDownloadedFile(res, id);
    }

    if (req.method === 'POST' && pathname.startsWith('/api/rpc/')) {
      const channel = decodeURIComponent(pathname.slice('/api/rpc/'.length));
      const handler = rpc[channel];
      if (!handler) return sendJson(res, 404, { error: `Unknown channel: ${channel}` });
      try {
        const body = await readJson(req);
        const result = await handler(body.arg);
        return sendJson(res, 200, { result });
      } catch (e) {
        return sendJson(res, e.status || 500, { error: e.message || 'Server error' });
      }
    }

    if (req.method === 'GET' || req.method === 'HEAD') {
      return await serveStatic(res, pathname);
    }

    res.writeHead(405);
    res.end('Method Not Allowed');
  });

  const keepalive = setInterval(() => {
    for (const res of sseClients) {
      try {
        res.write(': keepalive\n\n');
      } catch {
        sseClients.delete(res);
      }
    }
  }, 20_000);
  keepalive.unref();

  server.listen(PORT, HOST, () => {
    console.log(`IDM By Encodal web server listening on http://${HOST}:${PORT}`);
  });

  const shutdown = async () => {
    clearInterval(keepalive);
    try {
      await manager.shutdown();
    } finally {
      server.close(() => process.exit(0));
    }
  };
  process.on('SIGINT', shutdown);
  process.on('SIGTERM', shutdown);
}

main().catch((err) => {
  console.error('Failed to start server:', err);
  process.exit(1);
});
