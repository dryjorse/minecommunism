import { Link } from 'react-router';
import { AuthPanel, PasswordChange } from '../components/Account';
import { ItemRow } from '../components/ItemRow';
import { Avatar, Empty, ProgressBar } from '../components/ui';
import { useData } from '../api/useData';
import type { Item } from '../api/types';
import { byCreated, leftOf, pct, progressOf, stacks } from '../lib/game';
import { nameKey } from '../lib/resources';

/** Shares of the same resource in the same build become one task. */
function tasks(items: Item[]): Item[][] {
  const map = new Map<string, Item[]>();
  for (const i of items) {
    const k = `${i.buildId}|${nameKey(i.resource)}`;
    map.set(k, [...(map.get(k) ?? []), i]);
  }
  return [...map.values()];
}

export function MyPage() {
  const { data } = useData();
  if (!data) return null;
  const me = data.me;
  if (!me) return <AuthPanel />;

  const mine = data.items.filter(i => data.ownerOf(i) === me.id);
  const order = (b: string) => data.builds.findIndex(x => x.id === b);
  const active = tasks(mine.filter(i => !i.done).sort((a, b) => order(a.buildId) - order(b.buildId) || byCreated(a, b)));
  const done = tasks(mine.filter(i => i.done).sort(byCreated));
  const free = data.items.filter(i => !data.ownerOf(i) && !i.done).length;
  const p = progressOf(mine);

  return (
    <>
      <section className="card hero">
        <Avatar name={me.name} big />
        <div className="hero-text">
          <h2>{me.name}</h2>
          <p className="muted">
            {mine.length ? `Заданий: ${active.length + done.length} · сдано ${done.length} · осталось добыть ${stacks(leftOf(mine))}` : 'Пока заданий нет.'}
          </p>
          {mine.length > 0 && <ProgressBar value={p} label="Ваш прогресс" />}
        </div>
        {mine.length > 0 && <b className="pct">{pct(p)}</b>}
      </section>

      {active.length > 0 && (
        <section className="card">
          <h2>Нужно добыть</h2>
          <ul className="list">{active.map(t => <ItemRow key={t[0].id} shares={t} />)}</ul>
        </section>
      )}

      {!mine.length && (
        <Empty title="Заданий пока нет">
          Ресурсы распределит админ или владелец вашей колонии.{' '}
          {free > 0 && <>Или возьмите свободные сами — свободно {free} в <Link to="/builds">постройках</Link>.</>}
        </Empty>
      )}
      {mine.length > 0 && !active.length && (
        <Empty title="Всё сдано! 🎉">
          {free > 0 ? <>Есть ещё {free} свободных ресурсов в <Link to="/builds">постройках</Link>.</> : 'Отличная работа.'}
        </Empty>
      )}

      {done.length > 0 && (
        <details className="card">
          <summary>Сдано ({done.length})</summary>
          <ul className="list">{done.map(t => <ItemRow key={t[0].id} shares={t} />)}</ul>
        </details>
      )}

      {!me.admin && <PasswordChange />}
    </>
  );
}
