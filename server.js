'use strict';
// Minecraft build checklist: API + live updates (SSE) + the built React app (dist/).
// Data lives in Postgres when DATABASE_URL is set (the only runtime dependency, `pg`), otherwise in a local JSON file.
const http = require('node:http');
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const RES = require('./shared/resources.json');

const PORT = +process.env.PORT || 3000;
const HOST = process.env.HOST || '0.0.0.0';
const DATA_DIR = process.env.DATA_DIR || path.join(__dirname, 'data');
const FILE = path.join(DATA_DIR, 'data.json');
const DIST = path.join(__dirname, 'dist');
const SECURE = process.env.COOKIE_SECURE === '1';
const TRUST_PROXY = process.env.TRUST_PROXY === '1';
const INVITE = (process.env.INVITE_CODE || '').trim();
const ADMIN_NICK = (process.env.ADMIN_NICK || '').trim();
const ADMIN_PASSWORD = process.env.ADMIN_PASSWORD || '';
const DATABASE_URL = process.env.DATABASE_URL || '';
const SESSION_DAYS = 60;

// ---------- storage
// State is small and kept in memory; every change is persisted (one JSONB row, or an atomically written file).
let D = { v: 1, users: [], sessions: {}, builds: [], items: [] };
let pool = null, writing = null, dirty = false;

async function load() {
  if (DATABASE_URL) {
    const { Pool } = require('pg');
    const local = /@(localhost|127\.0\.0\.1)[:/]/.test(DATABASE_URL);
    pool = new Pool({ connectionString: DATABASE_URL, ssl: local ? false : { rejectUnauthorized: true }, max: 3 });
    await pool.query('CREATE TABLE IF NOT EXISTS app_state (id int PRIMARY KEY, data jsonb NOT NULL, updated_at timestamptz NOT NULL DEFAULT now())');
    const r = await pool.query('SELECT data FROM app_state WHERE id = 1');
    if (r.rows[0]) D = { ...D, ...r.rows[0].data };
    console.log('Хранилище: Postgres');
    return;
  }
  fs.mkdirSync(DATA_DIR, { recursive: true });
  if (fs.existsSync(FILE)) D = { ...D, ...JSON.parse(fs.readFileSync(FILE, 'utf8')) };
  console.log('Хранилище: файл ' + FILE);
}
// bump = the change is visible to viewers (sessions-only changes are not)
function save(bump = true) {
  if (bump) { D.v++; announce(); }
  if (!pool) {
    const tmp = FILE + '.tmp';
    fs.writeFileSync(tmp, JSON.stringify(D));
    fs.renameSync(tmp, FILE);
    return;
  }
  dirty = true;
  if (!writing) writing = flush().finally(() => { writing = null; });
}
// write the latest state; changes made while a write is in flight go out in the next round
async function flush() {
  let tries = 0;
  while (dirty) {
    dirty = false;
    try {
      await pool.query('INSERT INTO app_state (id, data, updated_at) VALUES (1, $1, now()) ON CONFLICT (id) DO UPDATE SET data = EXCLUDED.data, updated_at = now()', [JSON.stringify(D)]);
      tries = 0;
    } catch (e) {
      console.error('Не удалось сохранить в базу:', e.message);
      dirty = true;
      if (++tries >= 3) return; // the next change will try again
      await new Promise(r => setTimeout(r, 1500));
    }
  }
}
// replies wait until the change is stored, so a confirmed action is never lost
const stored = () => writing || Promise.resolve();

// ---------- live updates (Server-Sent Events): tell every open page the new version
const streams = new Set();
const MAX_STREAMS = 500;
let announceTimer = null;
function announce() {
  if (announceTimer) return;
  announceTimer = setTimeout(() => {
    announceTimer = null;
    const msg = `event: v\ndata: ${D.v}\n\n`;
    for (const res of streams) res.write(msg);
  }, 30); // coalesce bursts (e.g. auto-distribute) into one message
}
setInterval(() => { for (const res of streams) res.write(': ping\n\n'); }, 25e3).unref();
function openStream(req, res) {
  if (streams.size >= MAX_STREAMS) return err(res, 503, 'Слишком много подключений');
  res.writeHead(200, { 'Content-Type': 'text/event-stream; charset=utf-8', 'Cache-Control': 'no-store', Connection: 'keep-alive', 'X-Accel-Buffering': 'no' });
  res.write(`retry: 3000\nevent: v\ndata: ${D.v}\n\n`);
  streams.add(res);
  req.on('close', () => streams.delete(res));
}

// ---------- helpers
const id = () => crypto.randomBytes(6).toString('hex');
const lc = s => String(s || '').trim().toLowerCase();
const sha = s => crypto.createHash('sha256').update(s).digest('hex');
const int = (v, max = 1e7) => { const n = Math.round(Number(v)); return Number.isFinite(n) && n >= 0 && n <= max ? n : null; };
const str = (v, min, max) => { const s = typeof v === 'string' ? v.trim() : ''; return s.length >= min && s.length <= max ? s : null; };
const NICK_RE = /^[\p{L}\p{N}_.\- ]{2,32}$/u;
// a preset matches exactly or as the start of the name ("Земля (временные блоки)" → "Земля")
function preset(n) {
  const s = lc(n);
  return RES.find(r => lc(r[0]) === s) || RES.filter(r => s.startsWith(lc(r[0]))).sort((a, b) => b[0].length - a[0].length)[0];
}
const weight = n => (preset(n) || [0, 0, 1.5])[2];
const canonRes = n => { const p = RES.find(r => lc(r[0]) === lc(n)); return p ? p[0] : n; };

function hashPass(pw) {
  const salt = crypto.randomBytes(16).toString('hex');
  return salt + ':' + crypto.scryptSync(pw, salt, 64).toString('hex');
}
function checkPass(pw, stored) {
  const [salt, hash] = String(stored || '').split(':');
  if (!salt || !hash) return false;
  const a = crypto.scryptSync(String(pw), salt, 64), b = Buffer.from(hash, 'hex');
  return a.length === b.length && crypto.timingSafeEqual(a, b);
}
const userByName = n => D.users.find(u => lc(u.name) === lc(n));
const user = uid => D.users.find(u => u.id === uid);
const item = iid => D.items.find(i => i.id === iid);
const build = bid => D.builds.find(b => b.id === bid);

function ensureAdmin() {
  if (!ADMIN_NICK || !ADMIN_PASSWORD) { console.warn('ВНИМАНИЕ: ADMIN_NICK и ADMIN_PASSWORD не заданы — админа нет.'); return; }
  let u = userByName(ADMIN_NICK);
  if (!u) { u = { id: id(), name: ADMIN_NICK, created: Date.now() }; D.users.push(u); }
  u.pass = hashPass(ADMIN_PASSWORD);
  for (const x of D.users) x.admin = x === u;
  save();
}
function pruneSessions() {
  const old = Date.now() - SESSION_DAYS * 864e5;
  for (const [k, s] of Object.entries(D.sessions)) if (s.seen < old || !user(s.uid)) delete D.sessions[k];
}

// ---------- login throttling (per IP and per nick)
const fails = new Map();
const LIMIT = 8, WINDOW = 15 * 60e3;
function blocked(key) { const f = fails.get(key); if (!f) return false; if (Date.now() - f.t > WINDOW) { fails.delete(key); return false; } return f.n >= LIMIT; }
function fail(key) { const f = fails.get(key); if (!f || Date.now() - f.t > WINDOW) fails.set(key, { n: 1, t: Date.now() }); else f.n++; }

// ---------- http plumbing
function send(res, code, body, headers = {}) {
  const json = body === undefined ? '' : JSON.stringify(body);
  const go = () => {
    res.writeHead(code, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store', ...headers });
    res.end(json);
  };
  stored().then(go, go);
}
const err = (res, code, msg) => send(res, code, { error: msg });
function readJson(req) {
  return new Promise((ok, no) => {
    let n = 0; const chunks = [];
    req.on('data', c => { n += c.length; if (n > 32768) { no(new Error('too large')); req.destroy(); } else chunks.push(c); });
    req.on('end', () => { try { ok(chunks.length ? JSON.parse(Buffer.concat(chunks).toString('utf8')) : {}); } catch { no(new Error('bad json')); } });
    req.on('error', no);
  });
}
function cookies(req) {
  const out = {};
  for (const p of String(req.headers.cookie || '').split(';')) { const i = p.indexOf('='); if (i > 0) out[p.slice(0, i).trim()] = decodeURIComponent(p.slice(i + 1).trim()); }
  return out;
}
const sessionCookie = (token, maxAge) => `sid=${token}; Path=/; HttpOnly; SameSite=Lax; Max-Age=${maxAge}${SECURE ? '; Secure' : ''}`;
function login(u) {
  const token = crypto.randomBytes(32).toString('hex');
  D.sessions[sha(token)] = { uid: u.id, created: Date.now(), seen: Date.now() };
  pruneSessions(); save(false);
  return sessionCookie(token, SESSION_DAYS * 86400);
}
function me(req) {
  const t = cookies(req).sid; if (!t) return null;
  const s = D.sessions[sha(t)]; if (!s) return null;
  const u = user(s.uid); if (!u) return null;
  if (Date.now() - s.seen > 36e5) { s.seen = Date.now(); save(false); }
  return u;
}
const ip = req => (TRUST_PROXY && String(req.headers['x-forwarded-for'] || '').split(',')[0].trim()) || req.socket.remoteAddress || '?';

function publicState(u) {
  return {
    v: D.v,
    me: u ? { id: u.id, name: u.name, admin: !!u.admin } : null,
    invite: !!INVITE,
    builds: D.builds,
    items: D.items,
    players: D.users.map(x => ({ id: x.id, name: x.name, admin: !!x.admin, created: x.created }))
  };
}

// ---------- domain actions
function autoAssign(bid) {
  const load = Object.fromEntries(D.users.map(p => [p.id, 0]));
  for (const i of D.items) if (i.assignee in load && !i.done) load[i.assignee] += Math.max(0, i.needed - i.gathered) * weight(i.resource);
  const free = D.items.filter(i => i.buildId === bid && !i.assignee && !i.done)
    .sort((a, b) => b.needed * weight(b.resource) - a.needed * weight(a.resource));
  for (const i of free) {
    const pid = Object.keys(load).sort((a, b) => load[a] - load[b])[0];
    load[pid] += i.needed * weight(i.resource);
    i.assignee = pid;
  }
  return free.length;
}
function splitItem(i) {
  const ps = [...D.users].sort((a, b) => a.name.localeCompare(b.name, 'ru'));
  const k = ps.length, n = i.needed;
  if (k < 2) return 'Нужно хотя бы 2 игрока';
  const unit = n >= 64 * k ? 64 : 1, units = Math.floor(n / unit), base = Math.floor(units / k), extra = units % k;
  if (base < 1) return 'Слишком мало, чтобы делить на всех';
  const parts = ps.map((p, j) => (base + (j < extra ? 1 : 0)) * unit); parts[k - 1] += n - units * unit;
  let g = i.gathered;
  ps.forEach((p, j) => {
    const take = Math.min(g, parts[j]); g -= take;
    const d = { buildId: i.buildId, resource: i.resource, needed: parts[j], assignee: p.id, gathered: take, done: false, created: i.created + j / 10 };
    if (j === 0) Object.assign(i, d); else D.items.push({ id: id(), ...d });
  });
  return null;
}

// ---------- API
async function api(req, res, url) {
  const m = req.method, p = url.pathname.split('/').filter(Boolean).slice(1); // after "api"
  const u = me(req);
  const ok = (extra) => send(res, 200, { ...publicState(u), ...extra });

  if (m === 'GET' && p[0] === 'state') {
    if (url.searchParams.get('v') === String(D.v)) { res.writeHead(204, { 'Cache-Control': 'no-store' }); return res.end(); }
    return send(res, 200, publicState(u));
  }
  if (m === 'GET' && p[0] === 'events') return openStream(req, res);

  // writes: JSON only, same origin only (blocks cross-site form posts)
  if (m !== 'GET') {
    const ct = String(req.headers['content-type'] || '');
    if (!ct.startsWith('application/json')) return err(res, 415, 'Нужен JSON');
    const origin = req.headers.origin;
    if (origin) { try { if (new URL(origin).host !== req.headers.host) return err(res, 403, 'Чужой сайт'); } catch { return err(res, 403, 'Чужой сайт'); } }
  }
  let b = {};
  if (m === 'POST' || m === 'PATCH') { try { b = await readJson(req); } catch { return err(res, 400, 'Плохой запрос'); } }

  if (m === 'POST' && p[0] === 'register') {
    if (INVITE && String(b.invite || '').trim() !== INVITE) return err(res, 403, 'Неверный код приглашения');
    const name = str(b.name, 2, 32), pw = typeof b.password === 'string' ? b.password : '';
    if (!name || !NICK_RE.test(name)) return err(res, 400, 'Ник: 2–32 символа — буквы, цифры, _ . -');
    if (pw.length < 6 || pw.length > 200) return err(res, 400, 'Пароль: от 6 символов');
    if (userByName(name) || lc(name) === lc(ADMIN_NICK)) return err(res, 409, 'Такой ник уже занят');
    if (blocked('reg:' + ip(req))) return err(res, 429, 'Слишком много регистраций, попробуйте позже');
    fail('reg:' + ip(req)); // counts registrations per IP
    const nu = { id: id(), name, pass: hashPass(pw), admin: false, created: Date.now() };
    D.users.push(nu); save();
    return send(res, 200, publicState(nu), { 'Set-Cookie': login(nu) });
  }
  if (m === 'POST' && p[0] === 'login') {
    const name = String(b.name || ''), k1 = 'ip:' + ip(req), k2 = 'nick:' + lc(name);
    if (blocked(k1) || blocked(k2)) return err(res, 429, 'Слишком много попыток. Подождите 15 минут.');
    const x = userByName(name);
    if (!x || !checkPass(b.password, x.pass)) { fail(k1); fail(k2); return err(res, 401, 'Неверный ник или пароль'); }
    fails.delete(k2);
    return send(res, 200, publicState(x), { 'Set-Cookie': login(x) });
  }
  if (m === 'POST' && p[0] === 'logout') {
    const t = cookies(req).sid; if (t && D.sessions[sha(t)]) { delete D.sessions[sha(t)]; save(false); }
    return send(res, 200, publicState(null), { 'Set-Cookie': sessionCookie('', 0) });
  }

  if (!u) return err(res, 401, 'Войдите, чтобы отмечаться');

  if (m === 'POST' && p[0] === 'password') {
    if (u.admin) return err(res, 400, 'Пароль админа задаётся в настройках сервера');
    if (!checkPass(b.oldPassword, u.pass)) return err(res, 403, 'Старый пароль неверный');
    if (typeof b.newPassword !== 'string' || b.newPassword.length < 6) return err(res, 400, 'Пароль: от 6 символов');
    u.pass = hashPass(b.newPassword); save(false); return ok();
  }

  // --- player actions
  if (p[0] === 'items' && p[1]) {
    const i = item(p[1]); if (!i) return err(res, 404, 'Ресурс не найден');
    if (m === 'PATCH' && p[2] === 'progress') {
      if (!(u.admin || i.assignee === u.id)) return err(res, 403, 'Это не ваше задание');
      if ('gathered' in b) { const g = int(b.gathered); if (g === null) return err(res, 400, 'Плохое число'); i.gathered = g; }
      if ('done' in b) { i.done = !!b.done; if (i.done && i.gathered < i.needed) i.gathered = i.needed; }
      save(); return ok();
    }
    if (m === 'POST' && p[2] === 'take') {
      if (i.assignee) return err(res, 409, 'Этот ресурс уже кто-то взял');
      i.assignee = u.id; save(); return ok();
    }
  }

  // --- admin only below
  if (!u.admin) return err(res, 403, 'Это может только админ');

  if (m === 'POST' && p[0] === 'builds' && !p[1]) {
    const name = str(b.name, 1, 80); if (!name) return err(res, 400, 'Название: до 80 символов');
    const desc = typeof b.desc === 'string' ? b.desc.trim().slice(0, 160) : '';
    const nb = { id: id(), name, desc, created: Date.now() };
    D.builds.push(nb); save(); return ok({ created: nb.id });
  }
  if (p[0] === 'builds' && p[1]) {
    const bl = build(p[1]); if (!bl) return err(res, 404, 'Постройка не найдена');
    if (m === 'PATCH' && !p[2]) {
      if ('name' in b) { const name = str(b.name, 1, 80); if (!name) return err(res, 400, 'Название: до 80 символов'); bl.name = name; }
      if ('desc' in b) bl.desc = typeof b.desc === 'string' ? b.desc.trim().slice(0, 160) : '';
      save(); return ok();
    }
    if (m === 'DELETE') { D.items = D.items.filter(i => i.buildId !== bl.id); D.builds = D.builds.filter(x => x !== bl); save(); return ok(); }
    if (m === 'POST' && p[2] === 'auto') { if (!D.users.length) return err(res, 400, 'Нет игроков'); const n = autoAssign(bl.id); save(); return ok({ assigned: n }); }
  }
  if (m === 'POST' && p[0] === 'items' && !p[1]) {
    if (!build(b.buildId)) return err(res, 404, 'Постройка не найдена');
    const resource = str(b.resource, 1, 60), needed = int(b.needed);
    if (!resource || !needed) return err(res, 400, 'Укажите ресурс и количество');
    const assignee = b.assignee && user(b.assignee) ? b.assignee : '';
    D.items.push({ id: id(), buildId: b.buildId, resource: canonRes(resource), needed, assignee, gathered: 0, done: false, created: Date.now() });
    save(); return ok();
  }
  if (p[0] === 'items' && p[1]) {
    const i = item(p[1]);
    if (m === 'PATCH' && !p[2]) {
      if ('assignee' in b) { if (b.assignee && !user(b.assignee)) return err(res, 400, 'Нет такого игрока'); i.assignee = b.assignee || ''; }
      if ('needed' in b) { const n = int(b.needed); if (!n) return err(res, 400, 'Плохое число'); i.needed = n; }
      if ('resource' in b) { const r = str(b.resource, 1, 60); if (!r) return err(res, 400, 'Название: до 60 символов'); i.resource = canonRes(r); }
      save(); return ok();
    }
    if (m === 'DELETE') { D.items = D.items.filter(x => x !== i); save(); return ok(); }
    if (m === 'POST' && p[2] === 'split') { const e = splitItem(i); if (e) return err(res, 400, e); save(); return ok(); }
  }
  if (p[0] === 'players' && p[1]) {
    const x = user(p[1]); if (!x) return err(res, 404, 'Игрок не найден');
    if (m === 'DELETE') {
      if (x.admin) return err(res, 400, 'Админа удалить нельзя');
      for (const i of D.items) if (i.assignee === x.id) i.assignee = '';
      D.users = D.users.filter(y => y !== x);
      for (const [k, s] of Object.entries(D.sessions)) if (s.uid === x.id) delete D.sessions[k];
      save(); return ok();
    }
    if (m === 'POST' && p[2] === 'password') {
      if (x.admin) return err(res, 400, 'Пароль админа задаётся в настройках сервера');
      if (typeof b.password !== 'string' || b.password.length < 6) return err(res, 400, 'Пароль: от 6 символов');
      x.pass = hashPass(b.password);
      for (const [k, s] of Object.entries(D.sessions)) if (s.uid === x.id) delete D.sessions[k];
      save(false); return ok();
    }
  }
  return err(res, 404, 'Нет такого адреса');
}

// ---------- the built app (dist/), with client-side routes falling back to index.html
const TYPES = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8', '.png': 'image/png', '.svg': 'image/svg+xml', '.ico': 'image/x-icon', '.woff2': 'font/woff2', '.json': 'application/json' };
const SEC = {
  'X-Content-Type-Options': 'nosniff',
  'Referrer-Policy': 'same-origin',
  'X-Frame-Options': 'DENY',
  'Content-Security-Policy': "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline' https://fonts.googleapis.com; font-src 'self' https://fonts.gstatic.com; img-src 'self' data:; connect-src 'self'; frame-ancestors 'none'; form-action 'self'"
};
function sendFile(res, file, cache) {
  fs.readFile(file, (e, data) => {
    if (e) { res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' }); return res.end('Не найдено'); }
    res.writeHead(200, { 'Content-Type': TYPES[path.extname(file)] || 'application/octet-stream', 'Cache-Control': cache, ...SEC });
    res.end(data);
  });
}
function serveApp(req, res, url) {
  let rel;
  try { rel = decodeURIComponent(url.pathname); } catch { res.writeHead(400); return res.end(); }
  const file = path.join(DIST, path.normalize(rel));
  if (!file.startsWith(DIST + path.sep)) { res.writeHead(403); return res.end(); }
  fs.stat(file, (e, st) => {
    if (!e && st.isFile()) return sendFile(res, file, rel.startsWith('/assets/') ? 'public, max-age=31536000, immutable' : 'no-cache');
    if (path.extname(rel)) { res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' }); return res.end('Не найдено'); }
    if (!fs.existsSync(path.join(DIST, 'index.html'))) {
      res.writeHead(503, { 'Content-Type': 'text/plain; charset=utf-8' });
      return res.end('Сайт не собран. На Render: Settings → Build Command = npm ci && npm run build, затем Manual Deploy.');
    }
    sendFile(res, path.join(DIST, 'index.html'), 'no-cache'); // /my, /builds/... are app routes
  });
}

// ---------- start
const server = http.createServer(async (req, res) => {
  try {
    const url = new URL(req.url, 'http://x');
    if (url.pathname.startsWith('/api/')) return await api(req, res, url);
    if (req.method !== 'GET' && req.method !== 'HEAD') { res.writeHead(405); return res.end(); }
    serveApp(req, res, url);
  } catch (e) {
    console.error(e);
    if (!res.headersSent) err(res, 500, 'Ошибка сервера');
  }
});
(async () => {
  if (!fs.existsSync(path.join(DIST, 'index.html'))) console.error('ВНИМАНИЕ: нет dist/index.html — сайт не собран. Выполните `npm run build` (на Render: Build Command `npm ci && npm run build`).');
  await load();
  ensureAdmin();
  server.listen(PORT, HOST, () => console.log(`Чек-лист построек: http://${HOST === '0.0.0.0' ? 'localhost' : HOST}:${PORT}`));
})().catch(e => { console.error('Не удалось запуститься:', e.message); process.exit(1); });
// finish the last database write before exiting (Render sends SIGTERM on redeploy)
for (const sig of ['SIGINT', 'SIGTERM']) process.on(sig, () => { for (const s of streams) s.end(); server.close(); stored().finally(() => process.exit(0)); });
