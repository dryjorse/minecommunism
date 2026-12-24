'use strict';
// Minecraft build checklist: API + live updates (SSE) + the built React app (dist/).
// Data lives in Postgres when DATABASE_URL is set (the only runtime dependency, `pg`), otherwise in a local JSON file.
const http = require('node:http');
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const RES = require('./shared/resources.json');
const PLACE_IDS = require('./shared/places.json').map(p => p.id);
const START_RECIPES = require('./shared/recipes.json');
const { key: resKey, findCycle, breakdown } = require('./shared/crafting.js');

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
let D = { v: 1, users: [], sessions: {}, builds: [], items: [], colonies: [], icons: {} };
let pool = null, writing = null, dirty = false;

async function load() {
  if (DATABASE_URL) {
    const { Pool } = require('pg');
    const local = /@(localhost|127\.0\.0\.1)[:/]/.test(DATABASE_URL);
    pool = new Pool({ connectionString: DATABASE_URL, ssl: local ? false : { rejectUnauthorized: true }, max: 3 });
    await pool.query('CREATE TABLE IF NOT EXISTS app_state (id int PRIMARY KEY, data jsonb NOT NULL, updated_at timestamptz NOT NULL DEFAULT now())');
    await pool.query('CREATE TABLE IF NOT EXISTS app_icons (hash text PRIMARY KEY, png bytea NOT NULL)');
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

// ---------- icons: small PNGs kept apart from the state, named by their hash; D.icons maps resKey(name) → hash
const ICON_DIR = path.join(DATA_DIR, 'icons');
const ICON_MAX = 40000, ICONS_MAX = 2000, HASH_RE = /^[0-9a-f]{32}$/;
const iconCache = new Map();
async function readIcon(hash) {
  if (iconCache.has(hash)) return iconCache.get(hash);
  let png = null;
  if (pool) png = (await pool.query('SELECT png FROM app_icons WHERE hash = $1', [hash])).rows[0]?.png || null;
  else try { png = await fs.promises.readFile(path.join(ICON_DIR, hash + '.png')); } catch { /* no such icon */ }
  if (png) iconCache.set(hash, png);
  return png;
}
async function writeIcon(png) {
  const hash = crypto.createHash('sha256').update(png).digest('hex').slice(0, 32);
  if (pool) await pool.query('INSERT INTO app_icons (hash, png) VALUES ($1, $2) ON CONFLICT (hash) DO NOTHING', [hash, png]);
  else { await fs.promises.mkdir(ICON_DIR, { recursive: true }); await fs.promises.writeFile(path.join(ICON_DIR, hash + '.png'), png); }
  iconCache.set(hash, png);
  return hash;
}
/** Removes a picture nothing uses any more, once the new state is stored. */
async function dropIcon(hash) {
  await stored();
  if (Object.values(D.icons).includes(hash)) return;
  iconCache.delete(hash);
  try {
    if (pool) await pool.query('DELETE FROM app_icons WHERE hash = $1', [hash]);
    else await fs.promises.unlink(path.join(ICON_DIR, hash + '.png'));
  } catch (e) { console.error('Не удалось удалить картинку:', e.message); }
}
/** PNG up to 256×256, by its header */
function isSmallPng(b) {
  return b.length > 33 && b.length <= ICON_MAX && b.subarray(0, 8).toString('hex') === '89504e470d0a1a0a' && b.toString('latin1', 12, 16) === 'IHDR'
    && [16, 20].every(o => { const n = b.readUInt32BE(o); return n >= 1 && n <= 256; });
}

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
// one spelling per thing: the preset's, else the one used in recipes
function canonRes(n) {
  const k = resKey(n), p = RES.find(r => resKey(r[0]) === k);
  if (p) return p[0];
  for (const r of D.recipes) for (const x of [r, ...r.from]) if (resKey(x.name) === k) return x.name;
  return n;
}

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
// 8 failed logins per IP or nick; registrations get more room, since a whole group may sign up from one network
const LIMIT = 8, REG_LIMIT = 30, WINDOW = 15 * 60e3;
function blocked(key) { const f = fails.get(key); if (!f) return false; if (Date.now() - f.t > WINDOW) { fails.delete(key); return false; } return f.n >= (key.startsWith('reg:') ? REG_LIMIT : LIMIT); }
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
function readJson(req, max = 65536) {
  return new Promise((ok, no) => {
    let n = 0; const chunks = [];
    req.on('data', c => { n += c.length; if (n > max) { no(new Error('too large')); req.destroy(); } else chunks.push(c); });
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
  // the Minecraft mod has no cookie: it sends the secret of its computer, bound to one player
  const key = /^Bearer ([0-9a-f]{64})$/.exec(req.headers.authorization || '')?.[1];
  if (key) { const d = sha(key); return D.users.find(x => x.device === d) || null; }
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
    ...visibleTo(u),
    colonies: D.colonies.map(({ link, skip, ...c }) => (link ? { ...c, linked: true, ...rosterNotes(c, link) } : c)),
    ...(u?.admin && { requests: D.requests }),
    players: D.users.map(x => ({ id: x.id, name: x.name, admin: !!x.admin, created: x.created, ...(u?.admin && { mc: x.mc || '', device: !!x.device }) }))
  };
}

// ---------- who sees and manages what
// A build with a colonyId is secret: only that colony, the admin and the build's helpers get it. Without one it is shared by everyone signed in.
// bl.helpers: players from outside the colony, invited to this one build by whoever manages it.
// Every endpoint that touches a build or a share must go through canSee / canManage.
const inColony = (bl, pid) => !bl.colonyId || !!colony(bl.colonyId)?.members.includes(pid);
const partOf = (bl, pid) => inColony(bl, pid) || !!bl.helpers?.includes(pid);
const canSee = (u, bl) => !!u && !!bl && (!!u.admin || partOf(bl, u.id));
/** who marks crafted things: whoever manages the build, and its members */
const canMark = (u, bl) => canManage(u, bl) || (canSee(u, bl) && (bl.members || []).includes(u.id));
/** `off`: an inactive build. Its shares and marks stay as they are, nobody marks or takes anything, and tasks leave it out. */
const OFF = 'Постройка неактивна, отмечать нельзя';
const canManage = (u, bl) => !!u && !!bl && (!!u.admin || (!!bl.colonyId && colony(bl.colonyId)?.owner === u.id));
/** may this player hold shares of the build */
const eligible = (bl, pid) => !!user(pid) && partOf(bl, pid);
function visibleTo(u) {
  const seen = D.builds.filter(bl => canSee(u, bl)), ids = new Set(seen.map(bl => bl.id));
  const builds = seen.map(({ craftRoots, game, ...bl }) => {
    const craft = breakdown(D.recipes, demand(bl.goals));
    const goals = bl.goals.map(g => {
      if (!hasRecipe(resKey(g.name))) return { ...g, made: Math.min(g.qty, (g.have || 0) + gotOf(sharesOf(bl, resKey(g.name)))) };
      return game ? { ...g, made: Math.min(g.qty, (g.have || 0) + (g.ready || 0)) } : g;
    });
    return { ...bl, goals, ...(game && { game: { progress: game.progress, t: game.t, end: game.end } }), craft: { ...craft, stale: rootsSig(craft.roots) !== craftRoots } };
  });
  const items = D.items.filter(i => ids.has(i.buildId));
  let icons = D.icons, places = D.places, recipes = D.recipes;
  if (!u?.admin) {
    // recipes the mod brought for another colony's secret build would give its things away
    const used = reachable(D.recipes, builds.flatMap(bl => bl.goals.map(g => g.name)));
    recipes = D.recipes.filter(r => !r.game || used.has(resKey(r.name)));
    // an icon of a thing used only in another colony's build would give its name away
    const names = [...RES.map(r => r[0]), ...recipes.flatMap(r => [r.name, ...r.from.map(f => f.name)]), ...builds.flatMap(bl => bl.goals.map(g => g.name)), ...items.map(i => i.resource)];
    const known = new Set(names.map(resKey));
    icons = Object.fromEntries(Object.entries(D.icons).filter(([k]) => known.has(k)));
    places = Object.fromEntries(Object.entries(D.places).filter(([k]) => known.has(k)));
  }
  return { builds, items, icons, places, recipes };
}

// ---------- bl.goals are all the things the build needs; its shares (D.items) are the raw resources for them and always
// add up to what the goals break down to. A goal without a recipe is its own raw resource: what is gathered of it counts
// for the goal. `ready`: pieces of a goal gathered before it got a recipe, so nothing is broken down for them.
// `have` (builds that follow a builder in the game): pieces already in the builder's hut, nothing is needed for them either.
const rootsSig = roots => JSON.stringify(roots.map(r => [resKey(r.name), r.qty]).sort());
const MAX_NEED = 1e7;
const hasRecipe = k => D.recipes.some(r => resKey(r.name) === k);
const demand = goals => goals.map(g => ({ name: g.name, qty: Math.max(0, g.qty - (g.have || 0) - (g.ready || 0)) })).filter(g => g.qty > 0);
function goalsError(goals) {
  return goals.some(g => g.qty > MAX_NEED) || breakdown(D.recipes, demand(goals)).roots.some(r => r.qty > MAX_NEED) ? 'Слишком большое количество' : null;
}
const sharesOf = (bl, k) => D.items.filter(i => i.buildId === bl.id && resKey(i.resource) === k);
const sumNeeded = its => its.reduce((a, i) => a + i.needed, 0);
const gotOf = its => its.reduce((a, i) => a + (i.done ? i.needed : Math.min(i.gathered, i.needed)), 0);
const newShare = (bl, name, needed, assignee = '') => ({ id: id(), buildId: bl.id, resource: canonRes(name), needed, assignee, gathered: 0, done: false, craft: true, created: Date.now() });
/** Make shares `its` of one thing add up to `total`. Grows as a free share; gathered and handed-in parts are cut last. */
function fitShares(bl, its, name, total) {
  let diff = total - sumNeeded(its);
  if (diff > 0) {
    const free = its.find(i => !i.assignee && !i.done);
    if (free) free.needed += diff; else D.items.push(newShare(bl, name, diff));
    return;
  }
  const rank = i => (i.done ? 4 : 0) + (i.gathered ? 2 : 0) + (i.assignee ? 1 : 0);
  const order = [...its].sort((a, b) => rank(a) - rank(b) || b.created - a.created);
  for (const kept of [i => (i.done ? i.needed : i.gathered), () => 0]) {
    for (const i of order) {
      if (diff >= 0) break;
      const cut = Math.min(-diff, Math.max(0, i.needed - kept(i)));
      if (!cut) continue;
      i.needed -= cut; diff += cut;
      i.gathered = Math.min(i.gathered, i.needed);
    }
  }
  const empty = new Set(its.filter(i => i.needed <= 0));
  if (empty.size) D.items = D.items.filter(i => !empty.has(i));
}
/** Bring the shares in line with the goals. `heir`: the player who gets whatever is needed on top. */
function syncCraft(bl, heir) {
  const before = D.items.filter(i => i.buildId === bl.id).map(i => ({ ...i }));
  for (const g of bl.goals) {
    const k = resKey(g.name), its = hasRecipe(k) ? sharesOf(bl, k) : [];
    if (!its.length) continue;
    // it was raw before and has a recipe now: what is gathered counts as made
    const got = Math.min(gotOf(its), Math.max(0, g.qty - (g.have || 0) - (g.ready || 0)));
    if (got) { g.ready = (g.ready || 0) + got; g.made = Math.min(g.qty, g.made + got); }
    D.items = D.items.filter(i => !its.includes(i));
  }
  const lost = bl.goals.filter(g => (g.made || g.ready) && !hasRecipe(resKey(g.name)));
  for (const g of lost) g.ready = 0;
  const { roots } = breakdown(D.recipes, demand(bl.goals));
  const want = new Map(roots.map(r => [resKey(r.name), r]));
  const mine = D.items.filter(i => i.buildId === bl.id);
  for (const k of new Set([...want.keys(), ...mine.map(i => resKey(i.resource))]))
    fitShares(bl, mine.filter(i => resKey(i.resource) === k), want.get(k)?.name, want.get(k)?.qty || 0);
  if (heir) giveGrown(bl, before, want, heir); else passOn(bl, before, want);
  // the other way round: its recipe is gone, so what was made counts as gathered
  for (const g of lost) {
    for (const i of sharesOf(bl, resKey(g.name))) {
      const add = i.done ? 0 : Math.min(g.made, Math.max(0, i.needed - i.gathered));
      i.gathered += add; g.made -= add;
    }
    g.made = 0;
  }
  bl.craftRoots = rootsSig(roots);
  if (bl.game) delete bl.game.low; // counted by other recipes; followList sets it again
  dropUndo(bl.id);
}
/** One raw resource gave way to another (a recipe changed): if all that was left to gather of it was one player's, the new one is theirs too. */
function passOn(bl, before, want) {
  const who = new Set(before.filter(i => !want.has(resKey(i.resource)) && !i.done && i.gathered < i.needed).map(i => i.assignee));
  const [pid] = who;
  if (who.size === 1 && pid) giveGrown(bl, before, want, pid);
}
function giveGrown(bl, before, want, pid) {
  for (const [k, r] of want) {
    const grown = r.qty - sumNeeded(before.filter(i => resKey(i.resource) === k));
    const free = grown > 0 && sharesOf(bl, k).find(i => !i.assignee && !i.done);
    if (!free) continue;
    addMember(bl, pid);
    if (free.needed <= grown) free.assignee = pid;
    else { free.needed -= grown; free.gathered = Math.min(free.gathered, free.needed); D.items.push(newShare(bl, r.name, grown, pid)); }
  }
}
/** The shares were counted by other recipes than the ones there are now. */
const outdated = bl => rootsSig(breakdown(D.recipes, demand(bl.goals)).roots) !== bl.craftRoots
  || bl.goals.some(g => (g.made || g.ready) && !hasRecipe(resKey(g.name)));
/** Put new recipes in force in every build. Returns { error } with nothing changed, or { undo, recounted }. */
function setRecipes(next) {
  const recipes = D.recipes;
  D.recipes = next;
  const hit = D.builds.filter(outdated), bad = hit.find(bl => goalsError(bl.goals));
  if (bad) { D.recipes = recipes; return { error: `Слишком большое количество в постройке «${bad.name}»` }; }
  for (const [k, u] of undos) if (u.recipes) undos.delete(k); // an older list would wipe this change
  const parts = hit.map(bl => {
    const token = snapshot(bl), snap = undos.get(token);
    syncCraft(bl);
    keepUndo(bl, token, snap); undos.delete(token);
    return snap;
  });
  const undo = crypto.randomBytes(8).toString('hex');
  undos.set(undo, { t: Date.now(), recipes, parts });
  return { undo, recounted: hit.length };
}
/** Everything that goes into these things, themselves included. */
function reachable(recipes, names) {
  const by = new Map(recipes.map(r => [resKey(r.name), r])), seen = new Set(), todo = names.map(resKey);
  while (todo.length) {
    const k = todo.pop();
    if (seen.has(k)) continue;
    seen.add(k);
    for (const f of by.get(k)?.from || []) todo.push(resKey(f.name));
  }
  return seen;
}

// ---------- builds that follow a builder of MineColonies. The mod of any player near the colony reports what each builder
// still needs and has; nobody edits such a list by hand. bl.game: { key: the colony's, hut, order, at, level, type, progress, t, end, low }
// `low`: the least that was ever still to bring, by raw resource and by goal. Only going below it means something new has reached
// the builder: the numbers may also jump up and back when the game sends old data, and that must not eat what players have gathered.
const GAME = 'Список этой постройки ведёт игра';
const byGameList = bl => !!bl.game && !bl.game.end;
const POS_RE = /^-?\d{1,8},-?\d{1,5},-?\d{1,8}$/;
const GAME_RECIPES_MAX = 3000;
function readBuilders(b) {
  const bad = { error: 'Плохие данные строителей' };
  const host = lc(b.server).replace(/:\d+$/, ''), dim = str(b.dim, 1, 80), num = int(b.id);
  if (!host || !dim || num === null || !Array.isArray(b.orders) || !Array.isArray(b.huts) || b.orders.length > 500 || b.huts.length > 50) return bad;
  const orders = new Set(b.orders.map(String)), huts = [], levels = b.levels && typeof b.levels === 'object' ? b.levels : {};
  for (const h of b.huts) {
    const order = int(h?.order), level = int(h?.level), progress = int(h?.progress, 100), name = str(h?.name, 1, 80);
    if (order === null || level === null || progress === null || !name || !POS_RE.test(h.hut) || !POS_RE.test(h.at) || !Array.isArray(h.items) || h.items.length > 400) return bad;
    const items = new Map();
    for (const x of h.items) {
      const item = str(x?.item, 1, 160), n = str(x?.name, 1, 60), need = int(x?.need, MAX_NEED), have = int(x?.have, MAX_NEED);
      if (!item || !n || !need || have === null) return bad;
      items.set(item, { item, name: n, qty: need, have: Math.min(need, have) });
    }
    huts.push({ hut: h.hut, at: h.at, order, level, progress, name, type: String(h.type || '').slice(0, 20), items: [...items.values()] });
  }
  return { key: `${host}|${dim}|${num}`, orders, huts, levels, recipes: Array.isArray(b.recipes) ? b.recipes.slice(0, 600) : [] };
}
/** Recipes from the game for things that have none here. */
function learnRecipes(list, names) {
  const offered = [], next = [...D.recipes], known = new Set([...next.map(r => resKey(r.name)), ...D.noGame]);
  for (const x of list) { const r = readRecipe(x || {}); if (!r.error) offered.push(r); }
  const used = reachable([...D.recipes, ...offered], names);
  for (const r of offered) {
    const k = resKey(r.name);
    if (known.has(k) || !used.has(k) || next.length >= GAME_RECIPES_MAX || findCycle([...next, r], r.name)) continue;
    known.add(k);
    next.push({ id: id(), ...r, game: true });
  }
  if (next.length === D.recipes.length) return;
  for (const [k, u] of undos) if (u.recipes) undos.delete(k);
  D.recipes = next;
  syncOutdated();
}
/** The builder's list as it is now. What went to the builder is taken off what the players have gathered. */
function followList(bl, items, heir) {
  const goals = [], taken = new Set(), low = { ...bl.game.low };
  for (const x of items) {
    const old = bl.goals.find(g => g.item === x.item) || bl.goals.find(g => !items.some(y => y.item === g.item) && resKey(g.name) === resKey(x.name));
    const name = old ? old.name : canonRes(x.name), k = resKey(name), same = taken.has(k) && goals.find(g => resKey(g.name) === k);
    if (same) { same.qty += x.qty; same.have += x.have; continue; } // two things with one name
    taken.add(k);
    goals.push({ id: old?.id || id(), made: 0, item: x.item, name, qty: x.qty, have: x.have });
  }
  for (const g of goals) {
    const old = bl.goals.find(o => o.id === g.id), left = g.qty - g.have;
    if (!old?.ready) continue;
    const was = old.qty - (old.have || 0);
    g.ready = Math.max(0, Math.min(left, old.ready - Math.max(0, Math.min(was, low[`g:${g.id}`] ?? was) - left)));
    g.made = g.ready;
  }
  const e = goalsError(goals); if (e) return e;
  bl.goals = goals;
  const want = new Map(breakdown(D.recipes, demand(goals)).roots.map(r => [resKey(r.name), r.qty]));
  const mine = D.items.filter(i => i.buildId === bl.id);
  for (const k of new Set(mine.map(i => resKey(i.resource)))) {
    if (hasRecipe(k)) continue; // syncCraft turns these into ready things
    const its = mine.filter(i => resKey(i.resource) === k);
    const was = sumNeeded(its);
    let gone = Math.min(was, low[k] ?? was) - (want.get(k) || 0);
    for (const i of its.sort((a, b) => gotOf([b]) - gotOf([a]))) {
      const cut = Math.min(Math.max(0, gone), gotOf([i]));
      gone -= cut; i.needed -= cut;
      i.gathered = i.done ? i.needed : i.gathered - cut;
    }
    D.items = D.items.filter(i => i.buildId !== bl.id || i.needed > 0);
  }
  syncCraft(bl, heir);
  const next = {};
  const least = (k, v) => { next[k] = Math.min(v, low[k] ?? v); };
  for (const [k, v] of want) least(k, v);
  for (const g of goals) least(`g:${g.id}`, g.qty - g.have);
  bl.game.low = next;
  return null;
}
const seenAt = new Map(); // build id → when its order was last reported; bl.game.t moves less often, not to disturb everyone
const TOUCH_MS = 5 * 60e3;
const GAME_SAVE_MS = +process.env.GAME_SAVE_MS || 60e3;
let gameSaved = 0, gamePending = false;
/** A working builder changes the numbers every few seconds. What matters to the players goes out at once, the rest once a minute. */
function saveFollowed(change) {
  if (change === 'later') gamePending = true;
  if (change !== 'now' && !(gamePending && Date.now() - gameSaved >= GAME_SAVE_MS)) return;
  gameSaved = Date.now(); gamePending = false;
  save();
}
/** The colony is no longer linked: what is left to bring becomes an ordinary list. */
function letGo(c) {
  for (const bl of D.builds) {
    if (!byGameList(bl) || bl.game.key !== c.link?.key) continue;
    bl.goals = bl.goals.map(({ item, have, ...g }) => ({ ...g, qty: g.qty - (have || 0) })).filter(g => g.qty > 0);
    delete bl.game;
    dropUndo(bl.id);
  }
}
const followed = (key, h) => D.builds.find(bl => bl.game?.key === key && bl.game.order === h.order && bl.game.at === h.at);
/** Brings a followed build up to what its builder needs now. Returns an error or null. */
function followHut(c, bl, h) {
  // empty: the server has restarted and the builder counts anew
  const e = h.items.length ? followList(bl, h.items, bl.colonyId === c.id ? c.owner : '') : null;
  if (bl.game.end) { delete bl.game.end; delete bl.off; }
  seenAt.set(bl.id, Date.now());
  Object.assign(bl.game, { hut: h.hut, level: h.level, type: h.type, progress: h.progress });
  return e;
}
/** A player opened the resource scroll of a builder: the only way a followed build appears. Says nothing about other builds. */
function followScroll(c, r) {
  const h = r.huts[0];
  if (!h.items.length) return { error: 'Строитель ещё не посчитал ресурсы' };
  learnRecipes(r.recipes, h.items.map(x => x.name));
  let bl = followed(r.key, h);
  const fresh = !bl;
  if (fresh) bl = { id: id(), name: h.name, desc: '', created: Date.now(), colonyId: c.id, members: [...c.members], goals: [], craftRoots: '[]', game: { key: r.key, order: h.order, at: h.at } };
  const error = followHut(c, bl, h);
  if (error) { if (fresh) D.items = D.items.filter(i => i.buildId !== bl.id); return { error }; }
  if (fresh) D.builds.push(bl);
  bl.game.t = Date.now();
  const left = new Set(D.items.filter(i => i.buildId === bl.id && gotOf([i]) < i.needed).map(i => resKey(i.resource)));
  return { name: bl.name, left: left.size, off: !!bl.off, fresh };
}
/** The regular report: keeps followed builds up to date and closes the finished ones, but never adds any.
 *  'now': the players must see it; 'later': only the builder's own numbers moved; '': nothing new. */
function followBuilders(c, r) {
  const now = Date.now(), ours = D.builds.filter(bl => bl.game?.key === r.key);
  const sig = () => {
    const mine = D.builds.filter(bl => bl.game?.key === r.key), ids = new Set(mine.map(bl => bl.id));
    return JSON.stringify([D.recipes.length, mine, D.items.filter(i => ids.has(i.buildId))]);
  };
  // what is left to bring, without how much of it is already placed
  const plain = () => {
    const mine = D.builds.filter(bl => bl.game?.key === r.key), ids = new Set(mine.map(bl => bl.id));
    return JSON.stringify([D.recipes.length, mine.map(bl => [bl.id, bl.off, bl.game.end, bl.goals.filter(g => g.qty > (g.have || 0)).map(g => [g.name, g.qty - (g.have || 0), g.ready])]), D.items.filter(i => ids.has(i.buildId))]);
  };
  const before = sig(), wasPlain = plain();
  const live = (order, at) => r.orders.has(`${order}@${at}`);
  const huts = r.huts.filter(h => live(h.order, h.at) && followed(r.key, h));
  learnRecipes(r.recipes, huts.flatMap(h => h.items.map(x => x.name)));
  for (const h of huts) {
    const bl = followed(r.key, h);
    followHut(c, bl, h);
    if (!bl.game.t || now - bl.game.t > TOUCH_MS || sig() !== before) bl.game.t = now;
  }
  for (const bl of ours) {
    const g = bl.game;
    if (g.end === 'done' || live(g.order, g.at)) continue;
    const level = int(r.levels[g.at]), known = /^(BUILD|UPGRADE)$/.test(g.type) && level !== null;
    if (g.end) { // the new level of a building may arrive after its order is gone
      if (known && level >= g.level && now - g.t < TOUCH_MS) { g.end = 'done'; g.progress = 100; }
      continue;
    }
    const built = known ? level >= g.level : g.progress >= 95 || bl.goals.every(x => x.qty <= (x.have || 0));
    g.end = built ? 'done' : now - (seenAt.get(bl.id) || g.t) < 12e4 ? 'cancel' : 'gone'; // gone: it happened while nobody with the mod was near
    if (built) g.progress = 100;
    g.t = now;
    bl.off = true;
  }
  return plain() !== wasPlain ? 'now' : sig() !== before ? 'later' : '';
}
function undoRecipes(token) {
  const u = undos.get(token);
  if (!u?.recipes || Date.now() - u.t > UNDO_MS) return 'Отменить уже нельзя';
  undos.delete(token);
  D.recipes = u.recipes;
  for (const part of u.parts) { const bl = D.builds.find(x => x.id === part.bid); if (bl) putBack(bl, part); }
  for (const bl of D.builds) if (outdated(bl) && !goalsError(bl.goals)) syncCraft(bl); // changed since, so there was no snapshot to put back
  return null;
}
/** Add `qty` of a thing; a raw one can go straight to a player. Returns an error or null. */
function addGoal(bl, name, qty, assignee) {
  const k = resKey(name), same = bl.goals.find(x => resKey(x.name) === k);
  const goals = same ? bl.goals.map(x => (x === same ? { ...x, qty: x.qty + qty } : x)) : [...bl.goals, { id: id(), name: canonRes(name), qty, made: 0 }];
  const e = goalsError(goals); if (e) return e;
  bl.goals = goals;
  syncCraft(bl);
  const free = assignee && !hasRecipe(k) && sharesOf(bl, k).find(i => !i.assignee && !i.done && i.needed >= qty);
  if (free) {
    if (free.needed === qty) free.assignee = assignee;
    else { free.needed -= qty; free.gathered = Math.min(free.gathered, free.needed); D.items.push(newShare(bl, name, qty, assignee)); }
    addMember(bl, assignee);
  }
  return null;
}

// ---------- a whole list at once: [{ name, qty }] pasted from a neural network's answer
const MAX_LIST = 200;
/** Checks the list; returns { error } or { list } with repeated names summed. */
function readList(items) {
  if (!Array.isArray(items) || !items.length) return { error: 'Список пуст' };
  if (items.length > MAX_LIST) return { error: `В списке больше ${MAX_LIST} строк, разделите его` };
  const list = new Map();
  for (const x of items) {
    const name = str(x?.name, 1, 60), qty = int(x?.qty, MAX_NEED);
    if (!name) return { error: 'У каждой строки нужно название до 60 символов' };
    if (!qty) return { error: `«${name}»: количество должно быть от 1` };
    const k = resKey(name), same = list.get(k);
    if (same) same.qty += qty; else list.set(k, { name, qty });
  }
  return { list };
}
/** Changes nothing when it returns an error. */
function applyList(bl, list, mode) {
  const goals = bl.goals.map(g => ({ ...g }));
  for (const [k, x] of list) {
    const g = goals.find(y => resKey(y.name) === k);
    if (!g) goals.push({ id: id(), name: canonRes(x.name), qty: x.qty, made: 0 });
    else g.qty = mode === 'replace' ? x.qty : g.qty + x.qty;
  }
  const e = goalsError(goals); if (e) return e;
  bl.goals = goals;
  syncCraft(bl);
  return null;
}
/** Checks a recipe from the request; returns { error } or { name, out, from }. */
function readRecipe(b, self) {
  const name = str(b.name, 1, 60), out = int(b.out, 6400);
  if (!name) return { error: 'Название: до 60 символов' };
  if (!out) return { error: 'Сколько штук выходит: от 1' };
  if (!Array.isArray(b.from) || !b.from.length || b.from.length > 9) return { error: 'Нужно от 1 до 9 ингредиентов' };
  const from = [];
  for (const f of b.from) {
    const n = str(f?.name, 1, 60), qty = int(f?.qty, 6400);
    if (!n || !qty) return { error: 'У каждого ингредиента нужны название и количество' };
    const same = from.find(x => resKey(x.name) === resKey(n));
    if (same) same.qty += qty; else from.push({ name: canonRes(n), qty });
  }
  const others = D.recipes.filter(r => r !== self);
  if (others.some(r => resKey(r.name) === resKey(name))) return { error: 'Рецепт этой вещи уже есть' };
  const rec = { name: canonRes(name), out, from };
  const loop = findCycle([...others, rec], rec.name);
  if (loop) return { error: 'Рецепты идут по кругу: ' + loop.join(' → ') };
  return rec;
}

// ---------- domain actions
const STACK = 64;
const players = () => D.users.filter(u => !u.admin).map(u => u.id);
const membersOf = bl => (bl.members || []).filter(pid => eligible(bl, pid));
/** Someone from outside the colony becomes a helper: callers check that whoever adds them manages the build. */
function addMember(bl, pid) {
  if (!pid || !user(pid)) return;
  if (!partOf(bl, pid)) bl.helpers = [...(bl.helpers || []), pid];
  if (!(bl.members || []).includes(pid)) bl.members = [...(bl.members || []), pid];
}
function dropHelper(bl, pid) {
  if (!bl.helpers) return;
  bl.helpers = bl.helpers.filter(x => x !== pid);
  if (!bl.helpers.length) delete bl.helpers;
}
// fields added after the first release
function migrateData() {
  if (!Array.isArray(D.colonies)) D.colonies = [];
  if (!Array.isArray(D.requests)) D.requests = [];
  if (!Array.isArray(D.noGame)) D.noGame = []; // resKey of recipes from the game the admin deleted: they do not come back
  D.places ??= {}; // resKey(name) → place chosen by the admin; the rest is decided by name on the screens
  if (!Array.isArray(D.recipes)) D.recipes = START_RECIPES.map(r => ({ id: id(), ...structuredClone(r) }));
  for (const c of D.colonies) c.owner ??= '';
  for (const bl of D.builds) { bl.colonyId ??= ''; bl.goals ??= []; bl.craftRoots ??= '[]'; for (const g of bl.goals) g.made ??= 0; }
}
// things without a recipe used to be shares only: list them among the goals, shares and progress stay as they are
function migrateGoals() {
  let changed = false;
  for (const bl of D.builds) {
    const plain = D.items.filter(i => i.buildId === bl.id && !i.craft);
    if (!plain.length) continue;
    let fresh = rootsSig(breakdown(D.recipes, demand(bl.goals)).roots) === bl.craftRoots;
    for (const i of plain) {
      const k = resKey(i.resource), g = bl.goals.find(x => resKey(x.name) === k);
      if (g) g.qty += i.needed; else bl.goals.push({ id: id(), name: canonRes(i.resource), qty: i.needed, made: 0 });
      i.craft = true;
      if (hasRecipe(k)) fresh = false; // left for syncOutdated
    }
    if (fresh) bl.craftRoots = rootsSig(breakdown(D.recipes, demand(bl.goals)).roots);
    changed = true;
  }
  if (changed) save();
}
/** Recount builds without an undo to offer; a build where gathered things would vanish keeps «Пересчитать». */
function syncOutdated() {
  let changed = false;
  for (const bl of D.builds) {
    if (!outdated(bl) || goalsError(bl.goals)) continue;
    const want = new Map(breakdown(D.recipes, demand(bl.goals)).roots.map(r => [resKey(r.name), r.qty]));
    const keys = new Set(D.items.filter(i => i.buildId === bl.id).map(i => resKey(i.resource)));
    const counted = k => hasRecipe(k) && bl.goals.some(g => resKey(g.name) === k);
    if ([...keys].some(k => !counted(k) && gotOf(sharesOf(bl, k)) > (want.get(k) || 0))) continue;
    syncCraft(bl);
    changed = true;
  }
  return changed;
}
// builds made before member lists existed: every player except the admin, plus anyone who already has a share there
function migrateMembers() {
  let changed = false;
  for (const bl of D.builds) {
    if (Array.isArray(bl.members)) continue;
    const owners = D.items.filter(i => i.buildId === bl.id && i.assignee && user(i.assignee)).map(i => i.assignee);
    bl.members = [...new Set([...players(), ...owners])];
    changed = true;
  }
  if (changed) save();
}

/*
 * Distribute a build among its members, balanced by remaining work × resource weight.
 * mode 'free': only free shares. mode 'all': also every untouched share (nothing gathered, not done).
 * Untouched shares of one resource are pooled and handed out in whole stacks (anything under a stack goes whole),
 * so each member ends up with one share per resource. Free shares that already have progress move as they are.
 * Shares with progress and handed-in shares stay and count as their owner's load.
 */
function distribute(bl, mode) {
  const mem = membersOf(bl);
  if (!mem.length) return { error: 'В постройке нет участников' };
  const its = D.items.filter(i => i.buildId === bl.id && !i.done);
  const isFree = i => !i.assignee || !user(i.assignee);
  const untouched = i => i.gathered === 0;
  const pooled = its.filter(i => untouched(i) && (isFree(i) || mode === 'all'));
  const movers = its.filter(i => isFree(i) && !untouched(i));
  const load = Object.fromEntries(mem.map(pid => [pid, 0]));
  for (const i of its) if (!pooled.includes(i) && !movers.includes(i) && i.assignee in load) load[i.assignee] += Math.max(0, i.needed - i.gathered) * weight(i.resource);
  const least = () => mem.reduce((a, b) => (load[b] < load[a] ? b : a));
  for (const i of movers.sort((a, b) => (b.needed - b.gathered) * weight(b.resource) - (a.needed - a.gathered) * weight(a.resource))) {
    const pid = least(); load[pid] += Math.max(0, i.needed - i.gathered) * weight(i.resource); i.assignee = pid;
  }
  const pools = new Map();
  for (const i of pooled) {
    const k = resKey(i.resource);
    const p = pools.get(k) || { resource: i.resource, amount: 0, created: i.created };
    p.amount += i.needed; p.created = Math.min(p.created, i.created); pools.set(k, p);
  }
  D.items = D.items.filter(i => !pooled.includes(i));
  let shares = movers.length;
  for (const p of [...pools.values()].sort((a, b) => b.amount * weight(b.resource) - a.amount * weight(a.resource))) {
    const w = weight(p.resource), got = new Map();
    for (let n = p.amount; n > 0;) {
      const chunk = n > STACK ? STACK : n, pid = least();
      got.set(pid, (got.get(pid) || 0) + chunk); load[pid] += chunk * w; n -= chunk;
    }
    let k = 0;
    for (const [pid, amount] of got) {
      D.items.push({ id: id(), buildId: bl.id, resource: p.resource, needed: amount, assignee: pid, gathered: 0, done: false, craft: true, created: p.created + k++ / 100 });
      shares++;
    }
  }
  return { assigned: shares };
}
function splitItem(i) {
  const bl = build(i.buildId);
  const ps = membersOf(bl).map(user).sort((a, b) => a.name.localeCompare(b.name, 'ru'));
  const k = ps.length, n = i.needed;
  if (k < 2) return 'Нужно хотя бы 2 участника постройки';
  const unit = n >= STACK * k ? STACK : 1, units = Math.floor(n / unit), base = Math.floor(units / k), extra = units % k;
  if (base < 1) return 'Слишком мало, чтобы делить на всех';
  const parts = ps.map((p, j) => (base + (j < extra ? 1 : 0)) * unit); parts[k - 1] += n - units * unit;
  let g = i.gathered;
  ps.forEach((p, j) => {
    const take = Math.min(g, parts[j]); g -= take;
    const d = { buildId: i.buildId, resource: i.resource, needed: parts[j], assignee: p.id, gathered: take, done: false, craft: true, created: i.created + j / 10 };
    if (j === 0) Object.assign(i, d); else D.items.push({ id: id(), ...d });
  });
  return null;
}
// cut `amount` off a share into a new one; gathered stays with the original, any excess moves to the new share
function carveItem(i, amount, assignee) {
  if (i.done) return 'Доля уже сдана';
  if (!(amount >= 1 && amount < i.needed)) return `Можно отделить от 1 до ${i.needed - 1} шт.`;
  const keep = i.needed - amount, kept = Math.min(i.gathered, keep);
  D.items.push({ id: id(), buildId: i.buildId, resource: i.resource, needed: amount, assignee, gathered: i.gathered - kept, done: false, craft: true, created: i.created + 0.01 });
  i.needed = keep; i.gathered = kept;
  return null;
}

// ---------- colonies: players spin once and land in a random colony among the smallest ones,
// so sizes never differ by more than one, however many players come and in whatever order
const COLOR_RE = /^#[0-9a-f]{6}$/i;
const colony = cid => D.colonies.find(c => c.id === cid);
const colonyOfPlayer = pid => D.colonies.find(c => c.members.includes(pid));
/** Out of the colony: no longer its owner or in its builds; shares not handed in become free. */
function leaveColonies(pid) {
  for (const c of D.colonies) {
    if (!c.members.includes(pid)) continue;
    c.members = c.members.filter(x => x !== pid);
    if (c.owner === pid) c.owner = '';
    for (const bl of D.builds) if (bl.colonyId === c.id) dropOutsiders(bl);
  }
}
function dropOutsiders(bl) {
  bl.members = (bl.members || []).filter(pid => eligible(bl, pid));
  for (const i of D.items) if (i.buildId === bl.id && i.assignee && !i.done && !eligible(bl, i.assignee)) i.assignee = '';
  dropUndo(bl.id); // an old snapshot would hand shares back to someone who left
}
const spinnable = () => D.colonies.filter(c => !c.link); // colonies from the game keep the members they have there
function placeInSmallest(pid) {
  const min = Math.min(...spinnable().map(c => c.members.length));
  const pick = spinnable().filter(c => c.members.length === min);
  const c = pick[crypto.randomInt(pick.length)];
  c.members.push(pid);
  return c;
}
// ---------- colonies from MineColonies, reported by players' mods
// The first report only becomes a request; the admin links it to a colony here. After that the colony's owner keeps it up to date.
// c.link = { key, owner, roster }: nicks in the game. Nicks nobody has signed in with yet are attached when they do.
const LINKED = 'Состав этой колонии берётся из игры. Меняйте его в ратуше или отвяжите колонию.';
const REQUESTS_MAX = 50, ROSTER_MAX = 100;
/** the account of a nick in the game: the one bound to it, else one simply called that */
const byGame = nick => D.users.find(x => x.mc && lc(x.mc) === lc(nick)) || D.users.find(x => !x.mc && lc(x.name) === lc(nick));
function rosterNotes(c, link) {
  const missing = [], conflicts = [];
  for (const nick of link.roster) {
    const x = byGame(nick);
    if (!x) missing.push(nick); else if (!c.members.includes(x.id)) conflicts.push(nick);
  }
  return { missing, conflicts };
}
/** Bring members in line with the game. Never takes a player out of another colony. Returns whether anything changed. */
function applyRoster(c) {
  const before = JSON.stringify([c.owner, c.members]);
  const want = c.link.roster.map(byGame).filter(Boolean).map(x => x.id);
  for (const pid of [...c.members]) if (!want.includes(pid)) leaveColonies(pid);
  for (const pid of want) if (!colonyOfPlayer(pid)) c.members.push(pid);
  const o = byGame(c.link.owner);
  c.owner = o && c.members.includes(o.id) ? o.id : '';
  return before !== JSON.stringify([c.owner, c.members]);
}
const attachNew = () => { for (const c of D.colonies) if (c.link) applyRoster(c); };
function updateLinked(c, r) {
  const before = JSON.stringify([c.name, c.link]);
  c.link = { key: r.key, owner: r.owner, roster: r.members };
  if (!D.colonies.some(x => x !== c && lc(x.name) === lc(r.name))) c.name = r.name;
  return applyRoster(c) || before !== JSON.stringify([c.name, c.link]);
}
/** Checks a report; returns { error } or { key, host, name, owner, members }. */
function readReport(b) {
  const host = lc(b.server).replace(/:\d+$/, ''), dim = str(b.dim, 1, 80), num = int(b.id), name = str(b.name, 1, 60);
  if (!/^[a-z0-9.\-]{3,100}$/.test(host) || !dim || num === null || !name) return { error: 'Плохие данные колонии' };
  // a half-loaded colony must not wipe the real one
  if (!Array.isArray(b.members) || !b.members.length || b.members.length > ROSTER_MAX) return { error: 'Состав колонии не загружен' };
  const members = [...new Map(b.members.map(n => [lc(n), str(n, 2, 32)])).values()], owner = str(b.owner, 2, 32);
  if (members.some(n => !n || !NICK_RE.test(n)) || !owner || !members.some(n => lc(n) === lc(owner))) return { error: 'Состав колонии не загружен' };
  return { key: `${host}|${dim}|${num}`, host, name: name.slice(0, 40), owner, members };
}

let colonyUndo = null; // { token, t, colonies: [{ id, owner, members }], builds: [{ id, members }], shares: { itemId: playerId } }

// undo for big admin actions: a snapshot of the build's shares and members, kept in memory for a short while
const UNDO_MS = 20e3; // the toast shows 15 s; a little slack for slow networks
const undos = new Map();
function dropUndo(bid) {
  for (const [k, u] of undos) {
    if (u.bid === bid) undos.delete(k);
    if (u.parts) u.parts = u.parts.filter(x => x.bid !== bid);
  }
}
function snapshot(bl) {
  const token = crypto.randomBytes(8).toString('hex');
  undos.set(token, { bid: bl.id, t: Date.now(), members: [...(bl.members || [])], helpers: bl.helpers, goals: structuredClone(bl.goals), craftRoots: bl.craftRoots, items: D.items.filter(i => i.buildId === bl.id).map(i => ({ ...i })) });
  for (const [k, u] of undos) if (Date.now() - u.t > UNDO_MS) undos.delete(k);
  return token;
}
/** After syncCraft, which drops undos: keep this one, and remember the counts the action itself left. */
function keepUndo(bl, token, snap) {
  snap.after = new Map([...D.items.filter(i => i.buildId === bl.id).map(i => [i.id, i.gathered]), ...bl.goals.map(g => [g.id, g.made])]);
  undos.set(token, snap);
}
function restore(bl, token) {
  const u = undos.get(token);
  if (u?.recipes) return undoRecipes(token); // a recipe added from this build: every build goes back
  if (!u || u.bid !== bl.id || Date.now() - u.t > UNDO_MS) return 'Отменить уже нельзя';
  undos.delete(token);
  putBack(bl, u);
  return null;
}
function putBack(bl, u) {
  const now = new Map(D.items.filter(i => i.buildId === bl.id).map(i => [i.id, i]));
  // shares that still exist keep what players marked in the meantime
  const back = u.items.map(i => { const c = now.get(i.id); return c && c.gathered !== u.after?.get(i.id) ? { ...i, gathered: c.gathered, done: c.done } : i; });
  D.items = D.items.filter(i => i.buildId !== bl.id).concat(back);
  const made = new Map(bl.goals.filter(g => g.made !== u.after?.get(g.id)).map(g => [g.id, g.made]));
  if ('helpers' in u) { if (u.helpers) bl.helpers = u.helpers; else delete bl.helpers; }
  bl.members = u.members; bl.goals = u.goals.map(g => ({ ...g, made: made.get(g.id) ?? g.made })); bl.craftRoots = u.craftRoots;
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
  if (m === 'GET' && p[0] === 'icons' && p[1]) {
    const png = HASH_RE.test(p[1]) ? await readIcon(p[1]) : null;
    if (!png) return err(res, 404, 'Картинка не найдена');
    res.writeHead(200, { 'Content-Type': 'image/png', 'Cache-Control': 'public, max-age=31536000, immutable', ...SEC });
    return res.end(png);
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
  if (m === 'POST' || m === 'PATCH') { try { b = await readJson(req, p[0] === 'mod' && (p[1] === 'builders' || p[1] === 'scroll') ? 2 ** 20 : undefined); } catch { return err(res, 400, 'Плохой запрос'); } }

  if (m === 'POST' && p[0] === 'register') {
    if (INVITE && String(b.invite || '').trim() !== INVITE) return err(res, 403, 'Неверный код приглашения');
    const name = str(b.name, 2, 32), pw = typeof b.password === 'string' ? b.password : '';
    if (!name || !NICK_RE.test(name)) return err(res, 400, 'Ник: 2–32 символа — буквы, цифры, _ . -');
    if (pw.length < 6 || pw.length > 200) return err(res, 400, 'Пароль: от 6 символов');
    if (userByName(name) || lc(name) === lc(ADMIN_NICK)) return err(res, 409, 'Такой ник уже занят');
    if (blocked('reg:' + ip(req))) return err(res, 429, 'Слишком много регистраций, попробуйте позже');
    fail('reg:' + ip(req)); // counts registrations per IP
    const nu = { id: id(), name, pass: hashPass(pw), admin: false, created: Date.now() };
    D.users.push(nu); attachNew(); save();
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

  // the mod: the nick in the game is bound to a secret kept on that computer
  if (m === 'POST' && p[0] === 'mod' && p[1] === 'login') {
    const nick = str(b.name, 2, 32), key = String(b.secret || '');
    if (!nick || !NICK_RE.test(nick) || !/^[0-9a-f]{64}$/.test(key)) return err(res, 400, 'Плохой запрос');
    const need = (code, what, msg) => send(res, code, { error: msg, need: what });
    const dev = sha(key), had = byGame(nick), k1 = 'ip:' + ip(req);
    let x = b.account ? userByName(b.account) : had;
    if (b.account || x?.pass) {
      // an account from the site: its password, once
      if (x?.device && x.device !== dev) return need(409, 'reset', 'Этот ник закреплён за другим компьютером. Попросите админа сбросить привязку.');
      if (!b.password) return need(401, 'password', 'Этот ник уже есть на сайте. Введите пароль от сайта.');
      const k2 = 'nick:' + lc(b.account || x.name);
      if (blocked(k1) || blocked(k2)) return err(res, 429, 'Слишком много попыток. Подождите 15 минут.');
      if (!x || !checkPass(b.password, x.pass)) { fail(k1); fail(k2); return need(401, 'password', 'Неверный ник или пароль'); }
      fails.delete(k2);
    } else if (x) {
      if (x.device && x.device !== dev) return need(409, 'reset', 'Этот ник закреплён за другим компьютером. Попросите админа сбросить привязку.');
    } else {
      if (userByName(nick) || lc(nick) === lc(ADMIN_NICK)) return err(res, 409, 'Такой ник уже занят');
      if (!b.create) return need(404, 'new', 'Вы здесь впервые');
      if (INVITE && String(b.invite || '').trim() !== INVITE) return need(403, 'invite', b.invite ? 'Неверный код приглашения' : 'Нужен код приглашения');
      if (blocked('reg:' + ip(req))) return err(res, 429, 'Слишком много регистраций, попробуйте позже');
      fail('reg:' + ip(req));
    }
    if (had && had !== x) return err(res, 409, 'Ваш ник в игре уже занят другим аккаунтом');
    if (D.users.some(y => y !== x && y.device === dev)) return err(res, 409, 'Этот ключ уже занят');
    if (!x) { x = { id: id(), name: nick, admin: false, created: Date.now() }; D.users.push(x); }
    if (x.device !== dev || x.mc !== nick) { x.device = dev; x.mc = nick; attachNew(); save(); }
    return send(res, 200, publicState(x));
  }

  if (!u) return err(res, 401, 'Войдите, чтобы отмечаться');

  if (m === 'POST' && p[0] === 'mod' && p[1] === 'colony') {
    const r = readReport(b); if (r.error) return err(res, 400, r.error);
    const c = D.colonies.find(x => x.link?.key === r.key), nick = u.mc || u.name;
    if (c && c.owner === u.id) { if (updateLinked(c, r)) save(); return ok({ status: 'linked' }); }
    if (lc(r.owner) !== lc(nick)) return err(res, 403, 'Колонию присылает её владелец');
    // new here, or the game says it has another owner: the admin decides
    const old = D.requests.find(x => x.key === r.key && lc(x.owner) === lc(r.owner));
    if (!old && D.requests.length >= REQUESTS_MAX) return err(res, 400, 'Слишком много заявок');
    if (!old && D.requests.filter(x => x.by === u.id).length >= 5) return err(res, 400, 'Слишком много заявок');
    const next = { id: old?.id || id(), ...r, by: u.id, ignored: !!old?.ignored, created: old?.created || Date.now() };
    if (JSON.stringify(old) !== JSON.stringify(next)) { if (old) Object.assign(old, next); else D.requests.push(next); save(); }
    return ok({ status: old?.ignored ? 'ignored' : 'waiting' });
  }

  if (m === 'POST' && p[0] === 'mod' && (p[1] === 'builders' || p[1] === 'scroll')) {
    const r = readBuilders(b); if (r.error) return err(res, 400, r.error);
    const c = D.colonies.find(x => x.link?.key === r.key);
    if (!c || !(u.admin || c.owner === u.id || c.members.includes(u.id))) return ok({ status: 'unlinked' });
    if (p[1] === 'scroll') {
      if (r.huts.length !== 1) return err(res, 400, 'Плохие данные строителей');
      const scroll = followScroll(c, r);
      saveFollowed('now');
      return ok({ status: 'linked', scroll });
    }
    saveFollowed(followBuilders(c, r));
    return ok({ status: 'linked' });
  }

  if (m === 'POST' && p[0] === 'password') {
    if (u.admin) return err(res, 400, 'Пароль админа задаётся в настройках сервера');
    if (!checkPass(b.oldPassword, u.pass)) return err(res, 403, 'Старый пароль неверный');
    if (typeof b.newPassword !== 'string' || b.newPassword.length < 6) return err(res, 400, 'Пароль: от 6 символов');
    u.pass = hashPass(b.newPassword); save(false); return ok();
  }

  // --- player actions
  if (p[0] === 'items' && p[1]) {
    const i = item(p[1]), bl = i && build(i.buildId);
    if (!canSee(u, bl)) return err(res, 404, 'Ресурс не найден');
    if (m === 'PATCH' && p[2] === 'progress') {
      if (!(canManage(u, bl) || i.assignee === u.id)) return err(res, 403, 'Это не ваше задание');
      if (bl.off) return err(res, 409, OFF);
      if ('gathered' in b) { const g = int(b.gathered); if (g === null) return err(res, 400, 'Плохое число'); i.gathered = g; }
      if ('done' in b) { i.done = !!b.done; if (i.done && i.gathered < i.needed) i.gathered = i.needed; }
      save(); return ok();
    }
    if (m === 'POST' && p[2] === 'take') {
      if (i.assignee) return err(res, 409, 'Этот ресурс уже кто-то взял');
      if (!eligible(bl, u.id)) return err(res, 403, 'Вы не в этой колонии');
      if (bl.off) return err(res, 409, OFF);
      i.assignee = u.id; addMember(bl, u.id); save(); return ok();
    }
  }

  if (m === 'POST' && p[0] === 'colonies' && p[1] === 'spin') {
    if (!spinnable().length) return err(res, 400, 'Колоний для рулетки пока нет');
    const had = colonyOfPlayer(u.id); if (had) return err(res, 409, `Вы уже в колонии «${had.name}»`);
    const c = placeInSmallest(u.id);
    save(); return ok({ colony: c.id });
  }

  // --- builds and shares: the admin, or the colony's owner for its own builds
  if (m === 'POST' && p[0] === 'builds' && !p[1]) {
    const c = u.admin ? (b.colonyId ? colony(b.colonyId) : null) : D.colonies.find(x => x.owner === u.id);
    if (u.admin && b.colonyId && !c) return err(res, 404, 'Колония не найдена');
    if (!u.admin && !c) return err(res, 403, 'Постройки создаёт админ или владелец колонии');
    const name = str(b.name, 1, 80); if (!name) return err(res, 400, 'Название: до 80 символов');
    const desc = typeof b.desc === 'string' ? b.desc.trim().slice(0, 160) : '';
    const l = b.items === undefined ? null : readList(b.items); if (l?.error) return err(res, 400, l.error);
    const nb = { id: id(), name, desc, created: Date.now(), colonyId: c ? c.id : '', members: c ? [...c.members] : players(), goals: [], craftRoots: '[]' };
    const e = l && applyList(nb, l.list, 'add'); if (e) return err(res, 400, e);
    D.builds.push(nb); save(); return ok({ created: nb.id });
  }
  if (p[0] === 'builds' && p[1]) {
    const bl = build(p[1]);
    if (!canSee(u, bl)) return err(res, 404, 'Постройка не найдена');
    if (m === 'PATCH' && p[2] === 'goals' && p[3] && p[4] === 'made') {
      if (!canMark(u, bl)) return err(res, 403, 'Отмечать могут участники постройки');
      if (bl.off) return err(res, 409, OFF);
      if (byGameList(bl)) return err(res, 409, GAME);
      const g = bl.goals.find(x => x.id === p[3]); if (!g) return err(res, 404, 'Вещь не найдена');
      if (!hasRecipe(resKey(g.name))) return err(res, 400, 'Эту вещь отмечают ниже, в таблице сырья');
      const made = int(b.made); if (made === null) return err(res, 400, 'Плохое число');
      g.made = Math.min(made, g.qty); save(); return ok();
    }
    if (!canManage(u, bl)) return err(res, 403, 'Это может только админ или владелец колонии');
    if (m === 'PATCH' && !p[2]) {
      if ('colonyId' in b && (b.colonyId || '') !== bl.colonyId) {
        if (!u.admin) return err(res, 403, 'Передать постройку может только админ');
        const c = b.colonyId ? colony(b.colonyId) : null; if (b.colonyId && !c) return err(res, 404, 'Колония не найдена');
        bl.colonyId = c ? c.id : '';
        delete bl.helpers; // they were invited by the colony that had it
        dropOutsiders(bl);
        if (c && !bl.members.length) bl.members = [...c.members];
      }
      if ('name' in b) { const name = str(b.name, 1, 80); if (!name) return err(res, 400, 'Название: до 80 символов'); bl.name = name; }
      if ('off' in b) { if (b.off) bl.off = true; else delete bl.off; }
      if ('desc' in b) bl.desc = typeof b.desc === 'string' ? b.desc.trim().slice(0, 160) : '';
      save(); return ok();
    }
    if (byGameList(bl) && (p[2] === 'goals' || p[2] === 'import')) return err(res, 409, GAME);
    if (m === 'DELETE' && !p[2]) {
      D.items = D.items.filter(i => i.buildId !== bl.id); D.builds = D.builds.filter(x => x !== bl); save(); return ok();
    }
    if (m === 'POST' && p[2] === 'auto') {
      const mode = b.mode === 'all' ? 'all' : 'free';
      const token = snapshot(bl);
      const r = distribute(bl, mode);
      if (r.error) { undos.delete(token); return err(res, 400, r.error); }
      save(); return ok({ assigned: r.assigned, undo: token });
    }
    if (m === 'POST' && p[2] === 'members' && !p[3]) {
      const pid = String(b.playerId || ''); if (!user(pid)) return err(res, 400, 'Игрок не найден');
      addMember(bl, pid); save(); return ok();
    }
    if (p[2] === 'goals') {
      const g = p[3] ? bl.goals.find(x => x.id === p[3]) : null;
      if (p[3] && !g) return err(res, 404, 'Вещь не найдена');
      if (m === 'POST' && !g) {
        const qty = int(b.qty), name = str(b.name, 1, 60);
        if (!qty || !name) return err(res, 400, 'Укажите вещь и количество');
        const e = addGoal(bl, name, qty, user(b.assignee) ? b.assignee : ''); if (e) return err(res, 400, e);
        save(); return ok();
      }
      if (g && (m === 'DELETE' || m === 'PATCH')) {
        const qty = 'qty' in b ? int(b.qty) : g.qty, name = 'name' in b ? str(b.name, 1, 60) : g.name;
        if (m === 'PATCH' && (!qty || !name)) return err(res, 400, 'Укажите вещь и количество');
        const from = resKey(g.name), to = resKey(name);
        if (m === 'PATCH' && bl.goals.some(x => x !== g && resKey(x.name) === to)) return err(res, 400, 'Такая вещь уже есть в списке');
        const goals = m === 'DELETE' ? bl.goals.filter(x => x !== g) : bl.goals.map(x => (x === g ? { ...x, qty, name: canonRes(name) } : x));
        const e = goalsError(goals); if (e) return err(res, 400, e);
        const token = snapshot(bl), snap = undos.get(token);
        // a raw thing renamed keeps its shares, unless other things use them too
        if (from !== to && !hasRecipe(from) && !hasRecipe(to) && !sharesOf(bl, to).length && sumNeeded(sharesOf(bl, from)) === g.qty)
          for (const i of sharesOf(bl, from)) i.resource = canonRes(name);
        bl.goals = goals;
        syncCraft(bl);
        keepUndo(bl, token, snap);
        save(); return ok({ undo: token });
      }
    }
    if (m === 'POST' && p[2] === 'import') {
      const l = readList(b.items); if (l.error) return err(res, 400, l.error);
      const token = snapshot(bl), snap = undos.get(token);
      const e = applyList(bl, l.list, b.mode === 'replace' ? 'replace' : 'add');
      if (e) { undos.delete(token); return err(res, 400, e); }
      keepUndo(bl, token, snap);
      save(); return ok({ undo: token });
    }
    if (m === 'POST' && p[2] === 'expand') {
      const k = resKey(b.resource), its = sharesOf(bl, k);
      if (!its.length) return err(res, 404, 'Ресурс не найден');
      let r = null;
      if (b.from) {
        if (!u.admin) return err(res, 403, 'Рецепты задаёт только админ');
        r = readRecipe({ name: its[0].resource, out: b.out, from: b.from }); if (r.error) return err(res, 400, r.error);
        r = { id: id(), ...r };
      } else if (!hasRecipe(k)) return err(res, 400, 'У этой вещи нет рецепта');
      if (r) {
        const x = setRecipes([...D.recipes, r]); if (x.error) return err(res, 400, x.error);
        save(); return ok(x);
      }
      const e = goalsError(bl.goals); if (e) return err(res, 400, e);
      const token = snapshot(bl), snap = undos.get(token);
      syncCraft(bl);
      keepUndo(bl, token, snap);
      save(); return ok({ undo: token });
    }
    if (m === 'POST' && p[2] === 'recalc') {
      const e = goalsError(bl.goals); if (e) return err(res, 400, e);
      const token = snapshot(bl), snap = undos.get(token);
      syncCraft(bl);
      keepUndo(bl, token, snap);
      save(); return ok({ undo: token });
    }
    if (m === 'DELETE' && p[2] === 'members' && p[3]) {
      const pid = p[3];
      const token = snapshot(bl);
      bl.members = (bl.members || []).filter(x => x !== pid);
      dropHelper(bl, pid);
      let freed = 0;
      for (const i of D.items) if (i.buildId === bl.id && i.assignee === pid && !i.done) { i.assignee = ''; freed++; }
      save(); return ok({ freed, undo: token });
    }
    if (m === 'POST' && p[2] === 'undo') {
      const e = restore(bl, String(b.token || '')); if (e) return err(res, 409, e);
      save(); return ok();
    }
  }
  if (m === 'POST' && p[0] === 'items' && !p[1]) {
    const bl = build(b.buildId);
    if (!canSee(u, bl)) return err(res, 404, 'Постройка не найдена');
    if (!canManage(u, bl)) return err(res, 403, 'Это может только админ или владелец колонии');
    const resource = str(b.resource, 1, 60), needed = int(b.needed);
    if (!resource || !needed) return err(res, 400, 'Укажите ресурс и количество');
    if (byGameList(bl)) return err(res, 409, GAME);
    const assignee = user(b.assignee) ? b.assignee : '';
    const e = addGoal(bl, resource, needed, assignee); if (e) return err(res, 400, e);
    save(); return ok();
  }
  if (p[0] === 'items' && p[1]) {
    const i = item(p[1]), bl = build(i.buildId); // seen by u: checked above
    if (!canManage(u, bl)) return err(res, 403, 'Это может только админ или владелец колонии');
    // the shares follow the goals: amounts and names change there
    if ((m === 'DELETE' && !p[2]) || 'needed' in b || 'resource' in b) return err(res, 400, 'Это меняется вверху, в списке «Нужно для постройки»');
    if (m === 'PATCH' && !p[2]) {
      if ('assignee' in b) { if (b.assignee && !user(b.assignee)) return err(res, 400, 'Игрок не найден'); i.assignee = b.assignee || ''; addMember(bl, i.assignee); }
      save(); return ok();
    }
    if (m === 'POST' && p[2] === 'split') { const e = splitItem(i); if (e) return err(res, 400, e); save(); return ok(); }
    if (m === 'POST' && p[2] === 'carve') {
      const amount = int(b.amount); if (amount === null) return err(res, 400, 'Плохое число');
      const assignee = user(b.assignee) ? b.assignee : '';
      const e = carveItem(i, amount, assignee); if (e) return err(res, 400, e);
      addMember(bl, assignee); save(); return ok();
    }
  }

  // --- admin only below
  if (!u.admin) return err(res, 403, 'Это может только админ');

  if (m === 'POST' && p[0] === 'icons' && !p[1]) {
    const name = str(b.name, 1, 60); if (!name) return err(res, 400, 'Сначала впишите название предмета');
    const k = resKey(name), old = Object.hasOwn(D.icons, k) ? D.icons[k] : '';
    if (b.png) {
      const png = Buffer.from(String(b.png), 'base64');
      if (!isSmallPng(png)) return err(res, 400, 'Картинка не подходит');
      if (!old && Object.keys(D.icons).length >= ICONS_MAX) return err(res, 400, 'Слишком много картинок');
      const hash = await writeIcon(png);
      D.icons = { ...D.icons, [k]: hash };
    } else { const { [k]: _, ...rest } = D.icons; D.icons = rest; }
    save();
    if (old && old !== D.icons[k]) void dropIcon(old);
    return ok();
  }
  if (m === 'POST' && p[0] === 'places' && !p[1]) {
    const name = str(b.name, 1, 60); if (!name) return err(res, 400, 'Укажите предмет');
    if (b.place && !PLACE_IDS.includes(b.place)) return err(res, 400, 'Нет такого раздела');
    const { [resKey(name)]: _, ...rest } = D.places;
    D.places = b.place ? { ...rest, [resKey(name)]: b.place } : rest;
    save(); return ok();
  }
  if (m === 'POST' && p[0] === 'recipes' && p[1] === 'undo') {
    const e = undoRecipes(b.token); if (e) return err(res, 409, e);
    save(); return ok();
  }
  if (p[0] === 'recipes') {
    const r = p[1] ? D.recipes.find(x => x.id === p[1]) : null;
    if (p[1] && !r) return err(res, 404, 'Рецепт не найден');
    if (m === 'DELETE' && r) {
      if (r.game) D.noGame = [...D.noGame.filter(k => k !== resKey(r.name)), resKey(r.name)];
      const x = setRecipes(D.recipes.filter(y => y !== r)); if (x.error) return err(res, 400, x.error);
      save(); return ok(x);
    }
    if ((m === 'POST' && !r) || (m === 'PATCH' && r)) {
      const x = readRecipe(b, r); if (x.error) return err(res, 400, x.error);
      const done = setRecipes(r ? D.recipes.map(y => (y === r ? { ...r, ...x, game: undefined } : y)) : [...D.recipes, { id: id(), ...x }]);
      if (done.error) return err(res, 400, done.error);
      save(); return ok(done);
    }
  }
  if (p[0] === 'requests' && p[1]) {
    const r = D.requests.find(x => x.id === p[1]); if (!r) return err(res, 404, 'Заявка не найдена');
    if (m === 'PATCH') { r.ignored = !!b.ignored; save(); return ok(); }
    if (m === 'POST' && p[2] === 'accept') {
      const now = D.colonies.find(x => x.link?.key === r.key);
      let c = b.colonyId ? colony(b.colonyId) : now;
      if (b.colonyId && !c) return err(res, 404, 'Колония не найдена');
      if (c && c !== now && (now || c.link)) return err(res, 409, 'Эта колония уже связана с игрой');
      if (!c) {
        if (D.colonies.some(x => lc(x.name) === lc(r.name))) return err(res, 409, 'Колония с таким названием уже есть. Выберите её в списке.');
        c = { id: id(), name: r.name, color: COLOR_RE.test(b.color || '') ? b.color : '#5b8c32', created: Date.now(), owner: '', members: [] };
        D.colonies.push(c);
      }
      updateLinked(c, r);
      D.requests = D.requests.filter(x => x.key !== r.key); save(); return ok();
    }
  }
  if (p[0] === 'colonies') {
    if (m === 'POST' && !p[1]) {
      const name = str(b.name, 1, 40); if (!name) return err(res, 400, 'Название: 1–40 символов');
      if (D.colonies.some(c => lc(c.name) === lc(name))) return err(res, 409, 'Такая колония уже есть');
      const color = COLOR_RE.test(b.color || '') ? b.color : '#5b8c32';
      const c = { id: id(), name, color, created: Date.now(), owner: '', members: [] };
      D.colonies.push(c); save(); return ok({ created: c.id });
    }
    if (m === 'POST' && p[1] === 'move') {
      const pid = String(b.playerId || ''); if (!user(pid)) return err(res, 400, 'Нет такого игрока');
      const c = b.colonyId ? colony(b.colonyId) : null; if (b.colonyId && !c) return err(res, 404, 'Колония не найдена');
      if (c && c.members.includes(pid)) return ok();
      if (c?.link || colonyOfPlayer(pid)?.link) return err(res, 409, LINKED);
      leaveColonies(pid); if (c) c.members.push(pid); save(); return ok();
    }
    if (m === 'POST' && p[1] === 'reset') {
      if (b.playerId) { if (colonyOfPlayer(String(b.playerId))?.link) return err(res, 409, LINKED); leaveColonies(String(b.playerId)); save(); return ok(); }
      const token = crypto.randomBytes(8).toString('hex');
      const free = spinnable(), secret = D.builds.filter(bl => free.some(c => c.id === bl.colonyId)), ids = new Set(secret.map(bl => bl.id));
      colonyUndo = {
        token, t: Date.now(),
        colonies: free.map(c => ({ id: c.id, owner: c.owner, members: [...c.members] })),
        builds: secret.map(bl => ({ id: bl.id, colonyId: bl.colonyId, members: [...bl.members] })),
        shares: Object.fromEntries(D.items.filter(i => ids.has(i.buildId) && i.assignee && !i.done).map(i => [i.id, i.assignee]))
      };
      for (const pid of free.flatMap(c => c.members)) leaveColonies(pid);
      save(); return ok({ undo: token });
    }
    if (m === 'POST' && p[1] === 'undo') {
      const un = colonyUndo;
      if (!un || un.token !== b.token || Date.now() - un.t > UNDO_MS) return err(res, 409, 'Отменить уже нельзя');
      colonyUndo = null;
      // put back everyone who was placed, unless they have spun into a colony again in the meantime
      for (const old of un.colonies) {
        const c = colony(old.id); if (!c || c.link) continue;
        for (const pid of old.members) if (user(pid) && !colonyOfPlayer(pid)) c.members.push(pid);
        if (!c.owner && c.members.includes(old.owner)) c.owner = old.owner;
      }
      for (const old of un.builds) {
        const bl = build(old.id);
        if (bl && bl.colonyId === old.colonyId) for (const pid of old.members) if (eligible(bl, pid)) addMember(bl, pid);
      }
      for (const i of D.items) { const pid = un.shares[i.id]; if (pid && !i.assignee && eligible(build(i.buildId), pid)) i.assignee = pid; }
      save(); return ok();
    }
    if (m === 'POST' && p[1] === 'fill') {
      if (!spinnable().length) return err(res, 400, 'Колоний для рулетки пока нет');
      const left = D.users.filter(x => !x.admin && !colonyOfPlayer(x.id)).map(x => x.id);
      for (let k = left.length - 1; k > 0; k--) { const j = crypto.randomInt(k + 1); [left[k], left[j]] = [left[j], left[k]]; }
      for (const pid of left) placeInSmallest(pid);
      save(); return ok({ assigned: left.length });
    }
    const c = colony(p[1]); if (!c) return err(res, 404, 'Колония не найдена');
    if (m === 'POST' && p[2] === 'unlink') { letGo(c); delete c.link; save(); return ok(); }
    if (m === 'PATCH' && !p[2]) {
      if (c.link && ('name' in b || 'owner' in b)) return err(res, 409, LINKED);
      if ('name' in b) {
        const name = str(b.name, 1, 40); if (!name) return err(res, 400, 'Название: 1–40 символов');
        if (D.colonies.some(x => x !== c && lc(x.name) === lc(name))) return err(res, 409, 'Такая колония уже есть');
        c.name = name;
      }
      if ('color' in b) { if (!COLOR_RE.test(b.color || '')) return err(res, 400, 'Плохой цвет'); c.color = b.color; }
      if ('owner' in b) { if (b.owner && !c.members.includes(b.owner)) return err(res, 400, 'Владелец должен быть из этой колонии'); c.owner = b.owner || ''; }
      save(); return ok();
    }
    if (m === 'DELETE' && !p[2]) {
      // its builds would have nobody to belong to; making them shared would give away the secret
      if (D.builds.some(bl => bl.colonyId === c.id)) return err(res, 409, 'У колонии есть постройки. Сначала удалите их или передайте другой колонии.');
      letGo(c);
      D.colonies = D.colonies.filter(x => x !== c); save(); return ok();
    }
  }
  if (p[0] === 'players' && p[1]) {
    const x = user(p[1]); if (!x) return err(res, 404, 'Игрок не найден');
    if (m === 'DELETE' && !p[2]) {
      if (x.admin) return err(res, 400, 'Админа удалить нельзя');
      for (const i of D.items) if (i.assignee === x.id) i.assignee = '';
      for (const bl of D.builds) { if (bl.members) bl.members = bl.members.filter(pid => pid !== x.id); dropHelper(bl, x.id); }
      leaveColonies(x.id);
      D.users = D.users.filter(y => y !== x);
      D.requests = D.requests.filter(r => r.by !== x.id);
      for (const [k, s] of Object.entries(D.sessions)) if (s.uid === x.id) delete D.sessions[k];
      save(); return ok();
    }
    if (m === 'DELETE' && p[2] === 'device') { delete x.device; save(); return ok(); }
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
  migrateData();
  ensureAdmin();
  migrateMembers();
  migrateGoals();
  if (syncOutdated()) save(); // recipes saved before builds followed them by themselves
  server.listen(PORT, HOST, () => console.log(`Чек-лист построек: http://${HOST === '0.0.0.0' ? 'localhost' : HOST}:${PORT}`));
})().catch(e => { console.error('Не удалось запуститься:', e.message); process.exit(1); });
// finish the last database write before exiting (Render sends SIGTERM on redeploy)
for (const sig of ['SIGINT', 'SIGTERM']) process.on(sig, () => { for (const s of streams) s.end(); server.close(); stored().finally(() => process.exit(0)); });
