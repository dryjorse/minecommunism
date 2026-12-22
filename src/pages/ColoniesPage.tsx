import { useState, type CSSProperties, type FormEvent } from 'react';
import { Link } from 'react-router';
import {
  addColony,
  deleteColony,
  editColony,
  fillColonies,
  moveToColony,
  perform,
  resetColonies,
  resetColonyPlayer,
  spinColony,
  undoColonies,
  unlinkColony,
} from '../api/actions';
import type { Colony } from '../api/types';
import { useData } from '../api/useData';
import { ColonyRequests } from '../components/ColonyRequests';
import { SpinStrip } from '../components/SpinStrip';
import { Avatar, ConfirmButton, InlineEdit } from '../components/ui';
import { byName, plural } from '../lib/game';
import { toast } from '../lib/toast';

const PALETTE = ['#3b6fd1', '#c0392b', '#e0a800', '#2e9e57', '#8e44ad', '#e67e22', '#16a3b8', '#d35486'];

function NewColonyForm({ used }: { used: string[] }) {
  const [name, setName] = useState('');
  const free = PALETTE.find(c => !used.includes(c)) ?? PALETTE[used.length % PALETTE.length];
  const [color, setColor] = useState('');
  const submit = async (e: FormEvent) => {
    e.preventDefault();
    const r = await perform(addColony(name.trim(), color || free), `Колония «${name.trim()}» создана`);
    if (r) { setName(''); setColor(''); }
  };
  return (
    <form className="row colony-new" onSubmit={submit}>
      <input placeholder="Название колонии, напр. Север" aria-label="Название колонии" maxLength={40} required value={name} onChange={e => setName(e.target.value)} />
      <input type="color" aria-label="Цвет колонии" value={color || free} onChange={e => setColor(e.target.value)} />
      <button className="btn go">Создать</button>
    </form>
  );
}

function ColonyCard({ colony, hide, admin, colonies, isMe }: {
  colony: Colony;
  hide: string;
  admin: boolean;
  colonies: Colony[];
  isMe: (id: string) => boolean;
}) {
  const { data: d } = useData();
  if (!d) return null;
  const members = colony.members
    .filter(id => id !== hide)
    .map(id => d.playerById.get(id))
    .filter(p => !!p)
    .sort(byName);
  return (
    <article className="card colony" style={{ '--c': colony.color } as CSSProperties}>
      <div className="colony-head">
        <span className="spin-flag" />
        {admin && !colony.linked ? (
          <InlineEdit className="h2" label="название колонии" value={colony.name} canEdit maxLength={40} onSave={v => void perform(editColony(colony.id, { name: v }))} display={<h2>{colony.name}</h2>} />
        ) : <h2>{colony.name}</h2>}
        {colony.linked && <span className="badge" title="Название, владелец и состав берутся из MineColonies">Из игры</span>}
        <b className="colony-count">{members.length}</b>
      </div>
      {admin && !colony.linked && members.length > 0 ? (
        <label className="colony-owner">Владелец
          <select value={colony.owner} onChange={e => void perform(editColony(colony.id, { owner: e.target.value }), 'Владелец изменён')}>
            <option value="">не назначен</option>
            {members.map(p => <option key={p.id} value={p.id}>{p.name}</option>)}
          </select>
        </label>
      ) : null}
      {members.length ? (
        <ul className="colony-list">
          {members.map(p => (
            <li key={p.id} className={isMe(p.id) ? 'me' : undefined}>
              <Avatar name={p.name} />
              <span className="colony-name">{p.name}{isMe(p.id) && <span className="muted"> (вы)</span>}{colony.owner === p.id && <span className="muted"> · владелец</span>}</span>
              {admin && !colony.linked && (
                <span className="colony-tools">
                  <select aria-label={`Перенести ${p.name}`} value={colony.id} onChange={e => void perform(moveToColony(p.id, e.target.value), `${p.name} перенесён`)}>
                    {colonies.filter(c => !c.linked).map(c => <option key={c.id} value={c.id}>{c.name}</option>)}
                  </select>
                  <button type="button" className="ic sm" title={`Сбросить ${p.name}: пусть крутит заново`} aria-label={`Сбросить ${p.name}`} onClick={() => void perform(resetColonyPlayer(p.id), `${p.name} может крутить заново`)}>↺</button>
                </span>
              )}
            </li>
          ))}
        </ul>
      ) : <p className="muted small">Пока никого</p>}
      {!!colony.missing?.length && <p className="muted small">Ещё не заходили: {colony.missing.join(', ')}</p>}
      {admin && !!colony.conflicts?.length && <p className="req-bad small">Уже в другой колонии на сайте: {colony.conflicts.join(', ')}. Сбросьте их там, и они войдут сюда при следующем обновлении.</p>}
      {admin && (
        <div className="colony-foot">
          <input type="color" aria-label="Цвет колонии" value={colony.color} onChange={e => void perform(editColony(colony.id, { color: e.target.value }))} />
          {colony.linked && <ConfirmButton className="btn ghost sm" confirmText="Точно отвязать?" onConfirm={() => void perform(unlinkColony(colony.id), `«${colony.name}» больше не обновляется из игры`)}>Отвязать от игры</ConfirmButton>}
          <ConfirmButton className="btn ghost sm" confirmText="Удалить колонию?" onConfirm={() => void perform(deleteColony(colony.id), `Колония «${colony.name}» удалена`)}>Удалить</ConfirmButton>
        </div>
      )}
    </article>
  );
}

export function ColoniesPage() {
  const { data: d } = useData();
  // while the strip runs, the result is already in the state; keep it hidden until the strip stops
  // the colonies are frozen at the start so live updates do not reshuffle the strip mid-spin
  const [spin, setSpin] = useState<{ target: string; colonies: Colony[] } | null>(null);
  const [busy, setBusy] = useState(false);
  if (!d) return null;
  const me = d.me;
  const admin = d.isAdmin;
  const colonies = [...d.colonies].sort((a, b) => a.created - b.created);
  const hide = spin && me ? me.id : '';
  const spinnable = colonies.filter(c => !c.linked); // colonies from the game take no part in the roulette
  const placed = new Set(colonies.flatMap(c => c.members));
  const mine = me ? colonies.find(c => c.members.includes(me.id)) : undefined;
  const waiting = d.players.filter(p => !p.admin && !placed.has(p.id)).sort(byName);
  const total = spinnable.reduce((n, c) => n + c.members.filter(id => id !== hide).length, 0);

  const doSpin = async () => {
    setBusy(true);
    const r = await perform(spinColony());
    setBusy(false);
    const target = r?.colony;
    if (target) setSpin({ target, colonies: r.colonies.filter(c => !c.linked).sort((a, b) => a.created - b.created) });
  };
  const finish = () => {
    const c = spin?.colonies.find(x => x.id === spin.target);
    setSpin(null);
    if (c) toast.ok(`Вы в колонии «${c.name}»!`);
  };

  return (
    <>
      <section className="card spin-panel">
        <h2>Колонии</h2>
        {!spinnable.length ? (
          <p className="muted">{colonies.length ? 'Состав колоний берётся из игры, рулетка не нужна.' : admin ? 'Создайте хотя бы две колонии ниже, и игроки смогут крутить.' : 'Админ ещё не создал колонии.'}</p>
        ) : (
          <>
            <p className="muted">
              Крутите один раз: сервер случайно отправит вас в одну из колоний, где сейчас меньше всего людей, поэтому все колонии
              получаются почти равными.
            </p>
            {spin ? (
              <SpinStrip colonies={spin.colonies} target={spin.target} onDone={finish} />
            ) : mine ? (
              <div className="spin-result" style={{ '--c': mine.color } as CSSProperties}>
                <span className="spin-flag" />
                Вы в колонии <b>{mine.name}</b>
              </div>
            ) : me ? (
              <button type="button" className="btn go big spin-btn" disabled={busy} onClick={() => void doSpin()}>
                {busy ? 'Кручу…' : 'Крутить рулетку'}
              </button>
            ) : (
              <p><Link to="/my" className="btn sm light">Войти</Link> <span className="muted">чтобы крутить</span></p>
            )}
          </>
        )}
        {spinnable.length > 0 && (
          <p className="muted small">
            Распределено {total} {plural(total, ['игрок', 'игрока', 'игроков'])}
            {waiting.length > 0 && <> · ещё не крутили: {waiting.length}</>}
          </p>
        )}
      </section>

      {admin && <ColonyRequests d={d} color={PALETTE.find(c => !colonies.some(x => x.color === c)) ?? PALETTE[0]} />}

      {colonies.length > 0 && (
        <div className="colonies">
          {colonies.map(c => (
            <ColonyCard key={c.id} colony={c} hide={hide} admin={admin} colonies={colonies} isMe={id => id === me?.id} />
          ))}
        </div>
      )}

      {waiting.length > 0 && spinnable.length > 0 && (
        <section className="card">
          <h3>Ещё не крутили</h3>
          <div className="who-chips">
            {waiting.map(p => (
              <span key={p.id} className="chip">
                <Avatar name={p.name} />
                {p.name}
                {admin && (
                  <select className="chip-select" aria-label={`Отправить ${p.name} в колонию`} value="" onChange={e => void perform(moveToColony(p.id, e.target.value), `${p.name} добавлен`)}>
                    <option value="">→</option>
                    {spinnable.map(c => <option key={c.id} value={c.id}>{c.name}</option>)}
                  </select>
                )}
              </span>
            ))}
          </div>
        </section>
      )}

      {admin && (
        <section className="card">
          <h3>Управление</h3>
          <NewColonyForm used={colonies.map(c => c.color)} />
          {spinnable.length > 0 && (
            <div className="bact">
              <button
                type="button"
                className="btn"
                disabled={!waiting.length}
                title="Всех, кто ещё не крутил, раскидать случайно и равномерно (кроме админа)"
                onClick={() => void perform(fillColonies(), r => `Раскидано игроков: ${r.assigned ?? 0}`)}
              >
                Раскидать оставшихся
              </button>
              <ConfirmButton
                className="btn ghost"
                disabled={!total}
                confirmText="Сбросить всех?"
                onConfirm={async () => {
                  const r = await perform(resetColonies());
                  if (r?.undo) {
                    const token = r.undo;
                    toast.undo('Все колонии очищены, можно крутить заново', () => void perform(undoColonies(token), 'Расклад возвращён'));
                  }
                }}
              >
                Сбросить всех
              </ConfirmButton>
            </div>
          )}
        </section>
      )}
    </>
  );
}
