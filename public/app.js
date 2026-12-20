(() => {
'use strict';
const $ = s => document.querySelector(s);
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const RES = window.RES || [];

$('#resList').innerHTML = RES.map(r => `<option value="${esc(r[0])}">`).join('');
const preset = n => RES.find(r => r[0].toLowerCase() === String(n || '').trim().toLowerCase());
const hue = n => { let h = 0; for (const c of String(n || '')) h = (h * 31 + c.charCodeAt(0)) % 360; return h; };
const resColor = n => preset(n)?.[1] || `hsl(${hue(n)} 42% 52%)`;
const pcol = p => `hsl(${hue(p?.name)} 55% 42%)`;
const stacks = n => { n = Math.max(0, Math.round(+n || 0)); if (n < 64) return n + ' шт.'; const s = Math.floor(n / 64), r = n % 64; return s + ' ст.' + (r ? ' + ' + r : ''); };
const num = v => Math.max(0, Math.round(+v || 0));

let S = { v: 0, me: null, invite: false, builds: [], items: [], players: [] };
let ready = false, pending = false, mode = 'login';
const resetOpen = new Set();

// ---------- ui helpers
const toastEl = $('#toast'); let tt;
const toast = t => { toastEl.textContent = t; toastEl.classList.add('on'); clearTimeout(tt); tt = setTimeout(() => toastEl.classList.remove('on'), 5000); };
const showMsg = t => { const m = $('#msg'); m.hidden = !t; m.textContent = t || ''; };

// ---------- server
async function api(method, url, body) {
  const opt = { method, credentials: 'same-origin', headers: {} };
  if (method !== 'GET') { opt.headers['Content-Type'] = 'application/json'; opt.body = JSON.stringify(body || {}); }
  const r = await fetch(url, opt);
  let data = null;
  if (r.status !== 204) { try { data = await r.json(); } catch { data = null; } }
  if (!r.ok) throw new Error(data?.error || 'Ошибка ' + r.status);
  return data;
}
const apply = d => { if (d && Array.isArray(d.items)) { S = d; ready = true; showMsg(''); schedule(); } };
let loading = false;
async function refresh(force) {
  if (loading && !force) return;
  loading = true;
  try {
    const r = await fetch('/api/state' + (force || !ready ? '' : '?v=' + S.v), { credentials: 'same-origin' });
    if (r.status === 200) apply(await r.json());
    else if (r.status !== 204) throw new Error('Ошибка ' + r.status);
  } catch (e) {
    if (!ready) showMsg('Не удаётся связаться с сервером. Проверьте интернет и обновите страницу.');
  } finally { loading = false; }
}
// run an action, report the error, then reload state
const act = async (fn, okMsg) => {
  try { const r = await fn(); if (okMsg) toast(typeof okMsg === 'function' ? okMsg(r) : okMsg); }
  catch (e) { toast(e.message); }
  await refresh(true);
};

// ---------- routing
const VIEWS = ['my', 'builds', 'players'];
const route = () => { const h = location.hash.slice(1), v = VIEWS.includes(h) ? h : 'my'; for (const x of VIEWS) { $('#v-' + x).hidden = !ready || x !== v; document.querySelector(`.tabs a[href="#${x}"]`).classList.toggle('on', x === v); } };
addEventListener('hashchange', route);

// ---------- data helpers
const admin = () => !!S.me?.admin;
const uid = () => S.me?.id || null;
const player = id => S.players.find(p => p.id === id);
const build = id => S.builds.find(b => b.id === id);
const item = id => S.items.find(x => x.id === id);
const who = i => (i.assignee && player(i.assignee) ? i.assignee : '');
const pr = i => ({ g: num(i.gathered), d: !!i.done });
const gotOf = i => i.done ? num(i.needed) : Math.min(num(i.needed), num(i.gathered));
const prog = items => { let n = 0, g = 0; for (const i of items) { n += num(i.needed); g += gotOf(i); } return n ? g / n : 0; };
const st = i => { const p = pr(i); if (!who(i)) return ['Свободно', 'no']; if (p.d) return ['Сдано', 'ok']; if (p.g >= num(i.needed) && i.needed) return ['Собрано, сдать', 'mid']; return p.g > 0 ? ['Собираю', 'mid'] : ['Не начато', 'no']; };
const bar = p => `<div class="bar" role="progressbar" aria-valuemin="0" aria-valuemax="100" aria-valuenow="${Math.round(p * 100)}"><i style="width:${(p * 100).toFixed(1)}%"></i></div>`;
const head = (p, cls = '') => `<span class="head ${cls}" style="--c:${pcol(p)}" aria-hidden="true">${esc((p?.name || '?').trim().charAt(0).toUpperCase())}</span>`;
const playerOpts = sel => ['<option value="">— никто —</option>', ...S.players.map(p => `<option value="${esc(p.id)}"${p.id === sel ? ' selected' : ''}>${esc(p.name)}</option>`)].join('');
const canProg = i => admin() || (uid() && who(i) === uid());
const byCreated = (a, b) => (a.created || 0) - (b.created || 0);
const byName = (a, b) => String(a.name).localeCompare(String(b.name), 'ru');

const row = (i, ctx) => {
  const [t, c] = st(i), p = pr(i), w = who(i), wp = player(w), edit = canProg(i) && w;
  return `<li class="item${p.d ? ' done' : ''}${uid() && w === uid() && ctx !== 'my' ? ' mine' : ''}" data-id="${esc(i.id)}">
 <span class="blk" style="--c:${resColor(i.resource)}" aria-hidden="true"></span>
 <div class="nm"><b>${esc(i.resource)}</b><small>${ctx === 'my' ? esc(build(i.buildId)?.name || '') + ' · ' : ''}нужно ${stacks(i.needed)}</small></div>
 <div class="cnt">${edit ? `<input type="number" min="0" inputmode="numeric" class="g" value="${p.g}" aria-label="Собрано: ${esc(i.resource)}">` : `<b>${p.g}</b>`}<span>/ ${num(i.needed)}</span></div>
 ${ctx === 'my' && !p.d ? `<button class="btn ghost plus" type="button">+64</button><button class="btn ghost all" type="button">Всё собрал</button>` : ''}
 <span class="tag ${c}">${t}</span>
 ${ctx === 'build' ? (admin() ? `<select class="as" aria-label="Кто добывает: ${esc(i.resource)}">${playerOpts(w)}</select>` : (wp ? `<span class="who1">${head(wp)}${esc(wp.name)}</span>` : (S.me ? `<button class="btn take" type="button">Взять себе</button>` : ''))) : ''}
 ${edit ? `<label class="chk"><input type="checkbox" class="dn"${p.d ? ' checked' : ''}> Сдано</label>` : ''}
 ${ctx === 'build' && admin() ? `<button class="ic split" type="button" title="Разделить поровну между всеми игроками" aria-label="Разделить между игроками">÷</button><button class="ic rm" type="button" title="Удалить ресурс" aria-label="Удалить ресурс">✕</button>` : ''}
</li>`;
};

// ---------- render
function renderMe() {
  const p = S.me, box = $('#meBox');
  box.innerHTML = p
    ? `${head(p)}<span>Вы: <b>${esc(p.name)}</b></span>${p.admin ? '<span class="badge">Админ</span>' : ''}<button class="btn logout" type="button">Выйти</button>`
    : `<span>Гость — только просмотр</span><button class="btn login" type="button">Войти</button>`;
}
function renderAuth() {
  $('#authForm').hidden = !!S.me;
  $('#pwBox').hidden = !S.me || admin();
  const reg = mode === 'register';
  for (const b of document.querySelectorAll('.segb')) { const on = b.dataset.mode === mode; b.classList.toggle('on', on); b.setAttribute('aria-selected', on); }
  $('#authTitle').textContent = reg ? 'Регистрация игрока' : 'Войдите, чтобы отмечаться';
  $('#authHint').textContent = reg ? 'Ник из Minecraft — по нему админ раздаёт задания. Пароль придумайте сами, от 6 символов.' : 'Смотреть постройки можно и без входа.';
  $('#authBtn').textContent = reg ? 'Зарегистрироваться' : 'Войти';
  $('#aPass').autocomplete = reg ? 'new-password' : 'current-password';
  $('#inviteRow').hidden = !(reg && S.invite);
  $('#aInvite').required = reg && S.invite;
}
function renderMy() {
  const box = $('#myBox'), p = S.me;
  if (!p) { box.innerHTML = ''; return; }
  const mine = S.items.filter(i => who(i) === p.id);
  const done = mine.filter(i => i.done).length;
  const left = mine.reduce((a, i) => a + (i.done ? 0 : Math.max(0, num(i.needed) - num(i.gathered))), 0);
  const r = prog(mine);
  let h = `<div class="card hero"><div class="hero-top">${head(p, 'big')}<div><h2>${esc(p.name)}</h2><p class="muted">${mine.length ? `Сдано ${done} из ${mine.length} · осталось добыть ${stacks(left)}` : 'Заданий пока нет — возьмите свободный ресурс ниже или дождитесь распределения'}</p></div><b class="pct">${Math.round(r * 100)}%</b></div>${bar(r)}</div>`;
  for (const b of [...S.builds].sort(byCreated)) {
    const its = mine.filter(i => i.buildId === b.id).sort(byCreated); if (!its.length) continue;
    h += `<h3>${esc(b.name)}</h3><ul class="list">${its.map(i => row(i, 'my')).join('')}</ul>`;
  }
  const free = S.items.filter(i => !who(i) && !i.done && build(i.buildId)).sort(byCreated);
  h += `<h3>Свободные ресурсы</h3>`;
  h += free.length ? `<ul class="list">${free.map(i => `<li class="item" data-id="${esc(i.id)}"><span class="blk" style="--c:${resColor(i.resource)}" aria-hidden="true"></span><div class="nm"><b>${esc(i.resource)}</b><small>${esc(build(i.buildId)?.name || '')} · нужно ${stacks(i.needed)}</small></div><button class="btn take" type="button">Взять себе</button></li>`).join('')}</ul>` : `<p class="muted">Всё уже распределено.</p>`;
  box.innerHTML = h;
}
function renderBuilds() {
  $('#addBuild').hidden = !admin();
  const box = $('#buildList'), builds = [...S.builds].sort(byCreated);
  if (!builds.length) { box.innerHTML = `<div class="card empty"><h2>Пока нет построек</h2><p>${admin() ? 'Добавьте первую выше — например «Ферма железа».' : 'Админ ещё не добавил постройки.'}</p></div>`; return; }
  box.innerHTML = builds.map(b => {
    const its = S.items.filter(i => i.buildId === b.id).sort(byCreated);
    const r = prog(its), dn = its.filter(i => i.done).length, fr = its.filter(i => !who(i)).length;
    const per = S.players.map(p => { const m = its.filter(i => who(i) === p.id); return m.length ? `<span class="chip">${head(p)}${esc(p.name)} · ${m.filter(i => i.done).length}/${m.length}</span>` : ''; }).join('');
    return `<article class="card build" data-b="${esc(b.id)}">
   <div class="bh"><div><h2>${esc(b.name)}</h2>${b.desc ? `<p class="muted">${esc(b.desc)}</p>` : ''}</div><b class="pct">${Math.round(r * 100)}%</b></div>
   ${bar(r)}
   <p class="muted small">${its.length} ресурсов · сдано ${dn} · свободно ${fr}</p>
   ${per ? `<div class="who-chips">${per}</div>` : ''}
   ${its.length ? `<ul class="list">${its.map(i => row(i, 'build')).join('')}</ul>` : `<p class="muted">${admin() ? 'Добавьте нужные ресурсы ниже.' : 'Ресурсы ещё не добавлены.'}</p>`}
   ${admin() ? `<form class="row addres" data-b="${esc(b.id)}">
    <input name="r" list="resList" placeholder="Ресурс, напр. Булыжник" required maxlength="60" aria-label="Ресурс">
    <input name="n" type="number" min="1" value="1" required aria-label="Количество">
    <select name="u" aria-label="Единица"><option value="64">стаков</option><option value="1">шт.</option></select>
    <select name="a" aria-label="Кто добывает">${playerOpts('')}</select>
    <button class="btn go">Добавить</button>
   </form>
   <div class="bact">
    <button class="btn auto" type="button">Распределить свободные поровну</button>
    <button class="btn ghost rmb" type="button">Удалить постройку</button>
   </div>` : ''}
  </article>`;
  }).join('');
}
function renderPlayers() {
  const box = $('#playerList'), ps = [...S.players].sort(byName);
  if (!ps.length) { box.innerHTML = `<div class="card empty"><h2>Пока нет игроков</h2><p>Игроки появятся после регистрации.</p></div>`; return; }
  box.innerHTML = ps.map(p => {
    const its = S.items.filter(i => who(i) === p.id).sort(byCreated);
    const r = prog(its), dn = its.filter(i => i.done).length;
    return `<article class="card pl" data-p="${esc(p.id)}">
   <div class="hero-top">${head(p, 'big')}<div><h2>${esc(p.name)}${p.id === uid() ? ' <small class="muted small">(это вы)</small>' : ''}${p.admin ? ' <span class="badge">Админ</span>' : ''}</h2><p class="muted">${its.length ? `Сдано ${dn} из ${its.length}` : 'Нет заданий'}</p></div><b class="pct">${Math.round(r * 100)}%</b></div>
   ${bar(r)}
   ${its.length ? `<ul>${its.map(i => { const [t, c] = st(i); return `<li><span class="blk sm" style="--c:${resColor(i.resource)}" aria-hidden="true"></span><span class="sp"><b>${esc(i.resource)}</b> — ${stacks(i.needed)} <small class="muted">· ${esc(build(i.buildId)?.name || '')}</small></span><span class="tag ${c}">${t}</span></li>`; }).join('')}</ul>` : ''}
   ${admin() && !p.admin ? `<div class="bact"><button class="btn ghost reset" type="button">Новый пароль</button><button class="btn ghost rmp" type="button">Удалить игрока</button></div>
   ${resetOpen.has(p.id) ? `<form class="row pwreset" data-p="${esc(p.id)}" style="margin-top:10px"><input type="password" name="pw" minlength="6" required placeholder="Новый пароль для ${esc(p.name)}" aria-label="Новый пароль" autocomplete="new-password"><button class="btn go">Сохранить</button></form>` : ''}` : ''}
  </article>`;
  }).join('');
}
function render() {
  if (!ready) return;
  pending = false;
  renderMe(); renderAuth(); renderMy(); renderBuilds(); renderPlayers(); route();
}
// never rebuild under a field someone is typing in
const busy = () => { const a = document.activeElement; return a && a.closest?.('.dyn') && a.matches('input[type=number],input[type=password],input:not([type]),select'); };
const schedule = () => { if (busy()) { pending = true; return; } render(); };
document.addEventListener('focusout', () => setTimeout(() => { if (pending && !busy()) render(); }, 0));

// ---------- actions
const arm = (btn, fn) => { if (btn.dataset.armed) { fn(); return; } btn.dataset.armed = '1'; const old = btn.textContent; btn.textContent = 'Точно удалить?'; btn.classList.add('warn'); setTimeout(() => { if (btn.isConnected) { delete btn.dataset.armed; btn.textContent = old; btn.classList.remove('warn'); } }, 3500); };
const progress = (i, body) => act(() => api('PATCH', `/api/items/${encodeURIComponent(i.id)}/progress`, body));
const U = s => encodeURIComponent(s);

document.addEventListener('click', e => {
  const t = e.target.closest('button'); if (!t) return;
  if (t.classList.contains('segb')) { mode = t.dataset.mode; renderAuth(); $('#aName').focus(); return; }
  if (t.classList.contains('login')) { location.hash = 'my'; mode = 'login'; renderAuth(); $('#aName').focus(); return; }
  if (t.classList.contains('logout')) { act(() => api('POST', '/api/logout'), 'Вы вышли'); return; }
  const li = t.closest('[data-id]'), art = t.closest('[data-b]'), pl = t.closest('[data-p]');
  const i = li && item(li.dataset.id);
  if (t.classList.contains('plus') && i && canProg(i)) progress(i, { gathered: num(i.gathered) + 64 });
  else if (t.classList.contains('all') && i && canProg(i)) progress(i, { gathered: num(i.needed) });
  else if (t.classList.contains('take') && i) act(() => api('POST', `/api/items/${U(i.id)}/take`), 'Ресурс ваш');
  else if (!admin()) return;
  else if (t.classList.contains('rm') && i) arm(t, () => act(() => api('DELETE', `/api/items/${U(i.id)}`)));
  else if (t.classList.contains('split') && i) act(() => api('POST', `/api/items/${U(i.id)}/split`), `«${i.resource}» разделено между игроками`);
  else if (t.classList.contains('auto') && art) act(() => api('POST', `/api/builds/${U(art.dataset.b)}/auto`), r => r?.assigned ? 'Распределено ресурсов: ' + r.assigned : 'Свободных ресурсов нет');
  else if (t.classList.contains('rmb') && art) arm(t, () => act(() => api('DELETE', `/api/builds/${U(art.dataset.b)}`), 'Постройка удалена'));
  else if (t.classList.contains('rmp') && pl) arm(t, () => act(() => api('DELETE', `/api/players/${U(pl.dataset.p)}`), 'Игрок удалён'));
  else if (t.classList.contains('reset') && pl) { const id = pl.dataset.p; resetOpen.has(id) ? resetOpen.delete(id) : resetOpen.add(id); render(); document.querySelector(`.pwreset[data-p="${CSS.escape(id)}"] input`)?.focus(); }
});
document.addEventListener('change', e => {
  const t = e.target, li = t.closest('[data-id]'), i = li && item(li.dataset.id); if (!i) return;
  if (t.classList.contains('g') && canProg(i)) { const v = num(t.value); if (v !== num(i.gathered)) progress(i, { gathered: v }); }
  else if (t.classList.contains('dn') && canProg(i)) progress(i, { done: t.checked });
  else if (t.classList.contains('as') && admin()) { t.blur(); act(() => api('PATCH', `/api/items/${U(i.id)}`, { assignee: t.value })); }
});
document.addEventListener('keydown', e => { if (e.key === 'Enter' && e.target.classList?.contains('g')) { e.preventDefault(); e.target.blur(); } });
document.addEventListener('submit', async e => {
  e.preventDefault();
  const f = e.target, fd = new FormData(f), btn = f.querySelector('button:not([type=button])');
  if (f.id === 'authForm') {
    const body = { name: String(fd.get('name') || '').trim(), password: String(fd.get('password') || '') };
    if (mode === 'register') body.invite = String(fd.get('invite') || '').trim();
    btn.disabled = true;
    try { apply(await api('POST', mode === 'register' ? '/api/register' : '/api/login', body)); f.reset(); toast(mode === 'register' ? 'Готово! Вы зарегистрированы' : 'Вы вошли'); mode = 'login'; }
    catch (er) { toast(er.message); }
    finally { btn.disabled = false; }
    return;
  }
  if (f.id === 'pwForm') {
    btn.disabled = true;
    try { await api('POST', '/api/password', { oldPassword: fd.get('old'), newPassword: fd.get('new') }); f.reset(); $('#pwBox').open = false; toast('Пароль изменён'); }
    catch (er) { toast(er.message); }
    finally { btn.disabled = false; }
    return;
  }
  if (!admin()) return;
  if (f.id === 'addBuild') {
    const name = String(fd.get('name') || '').trim(); if (!name) return;
    await act(() => api('POST', '/api/builds', { name, desc: String(fd.get('desc') || '').trim() }), 'Постройка добавлена'); f.reset();
  } else if (f.classList.contains('addres')) {
    const r = String(fd.get('r') || '').trim(), n = num(fd.get('n')) * num(fd.get('u') || 1); if (!r || !n) return;
    const input = f.querySelector('[name=r]'); input.value = ''; input.focus();
    act(() => api('POST', '/api/items', { buildId: f.dataset.b, resource: preset(r)?.[0] || r, needed: n, assignee: String(fd.get('a') || '') }));
  } else if (f.classList.contains('pwreset')) {
    const id = f.dataset.p, name = player(id)?.name || '';
    document.activeElement?.blur?.();
    resetOpen.delete(id);
    act(() => api('POST', `/api/players/${U(id)}/password`, { password: String(fd.get('pw') || '') }), `Новый пароль для ${name} сохранён. Сообщите его игроку.`);
  }
});

// ---------- start
route();
refresh(true);
setInterval(() => { if (!document.hidden) refresh(); }, 4000);
document.addEventListener('visibilitychange', () => { if (!document.hidden) refresh(); });
})();
