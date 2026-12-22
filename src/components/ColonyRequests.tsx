import { useState } from 'react';
import { acceptRequest, ignoreRequest, perform } from '../api/actions';
import type { ColonyRequest } from '../api/types';
import type { Data } from '../api/useData';
import { nameKey } from '../lib/resources';

/** A colony reported by its owner's mod: say which colony on the site it is, or make a new one. */
function Request({ r, d, color }: { r: ColonyRequest; d: Data; color: string }) {
  const free = d.colonies.filter(c => !c.linked);
  const same = free.find(c => nameKey(c.name) === nameKey(r.name));
  const [target, setTarget] = useState(same?.id ?? '');
  const colony = free.find(c => c.id === target);
  const names = (ids: string[]) => ids.map(id => d.playerById.get(id)?.name).filter(Boolean).join(', ');
  // the same rule as on the server: a nick bound by the mod first, then a plain account of that name
  const found = r.members.map(n => ({ nick: n, p: d.players.find(p => p.mc && p.mc.toLowerCase() === n.toLowerCase()) ?? d.players.find(p => !p.mc && p.name.toLowerCase() === n.toLowerCase()) }));
  const ids = found.flatMap(f => (f.p ? [f.p.id] : []));
  const elsewhere = ids.filter(id => d.colonies.some(c => c.id !== target && c.members.includes(id)));
  const joins = ids.filter(id => !colony?.members.includes(id) && !elsewhere.includes(id));
  const leaves = colony?.members.filter(id => !ids.includes(id)) ?? [];
  const missing = found.filter(f => !f.p).map(f => f.nick);
  return (
    <li className="req">
      <p><b>{r.name}</b> <span className="muted">· владелец {r.owner} · сервер {r.host}</span></p>
      <div className="row">
        <select aria-label={`Какая это колония: ${r.name}`} value={target} onChange={e => setTarget(e.target.value)}>
          <option value="">Создать новую колонию</option>
          {free.map(c => <option key={c.id} value={c.id}>Это «{c.name}»</option>)}
        </select>
        <button type="button" className="btn go" onClick={() => void perform(acceptRequest(r.id, target, color), `Колония «${r.name}» связана с игрой`)}>Подтвердить</button>
        <button type="button" className="btn ghost" onClick={() => void perform(ignoreRequest(r.id, !r.ignored))}>{r.ignored ? 'Вернуть' : 'Скрыть'}</button>
      </div>
      <ul className="req-diff small">
        {joins.length > 0 && <li>Войдут: {names(joins)}</li>}
        {leaves.length > 0 && <li className="bad">Выйдут, и их несданные ресурсы станут свободными: {names(leaves)}</li>}
        {elsewhere.length > 0 && <li className="bad">Уже в другой колонии, не войдут: {names(elsewhere)}</li>}
        {missing.length > 0 && <li>Войдут, когда откроют мод или сайт: {missing.join(', ')}</li>}
      </ul>
    </li>
  );
}

export function ColonyRequests({ d, color }: { d: Data; color: string }) {
  const all = d.requests ?? [];
  if (!all.length) return null;
  const hidden = all.filter(r => r.ignored);
  const list = (rs: ColonyRequest[]) => <ul className="reqs">{rs.map(r => <Request key={r.id} r={r} d={d} color={color} />)}</ul>;
  return (
    <section className="card">
      <h3>Колонии из игры</h3>
      <p className="muted small">Их прислал мод владельца. После подтверждения название и состав обновляются сами.</p>
      {list(all.filter(r => !r.ignored))}
      {hidden.length > 0 && <details><summary>Скрытые ({hidden.length})</summary>{list(hidden)}</details>}
    </section>
  );
}
