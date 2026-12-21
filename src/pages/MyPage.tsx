import { Link } from 'react-router';
import { AuthPanel, PasswordChange } from '../components/Account';
import { ItemRow } from '../components/ItemRow';
import { Avatar, Empty, ProgressBar } from '../components/ui';
import { useData } from '../api/useData';
import { byCreated, leftOf, pct, progressOf, stacks } from '../lib/game';

export function MyPage() {
  const { data } = useData();
  if (!data) return null;
  const me = data.me;
  if (!me) return <AuthPanel />;

  const mine = data.items.filter(i => data.ownerOf(i) === me.id);
  const order = (b: string) => data.builds.findIndex(x => x.id === b);
  const active = mine.filter(i => !i.done).sort((a, b) => order(a.buildId) - order(b.buildId) || byCreated(a, b));
  const done = mine.filter(i => i.done).sort(byCreated);
  const free = data.items.filter(i => !data.ownerOf(i) && !i.done).length;
  const p = progressOf(mine);

  return (
    <>
      <section className="card hero">
        <Avatar name={me.name} big />
        <div className="hero-text">
          <h2>{me.name}</h2>
          <p className="muted">
            {mine.length ? `Заданий: ${mine.length} · сдано ${done.length} · осталось добыть ${stacks(leftOf(mine))}` : 'Пока заданий нет.'}
          </p>
          {mine.length > 0 && <ProgressBar value={p} label="Ваш прогресс" />}
        </div>
        {mine.length > 0 && <b className="pct">{pct(p)}</b>}
      </section>

      {active.length > 0 && (
        <section className="card">
          <h2>Нужно добыть</h2>
          <ul className="list">{active.map(i => <ItemRow key={i.id} item={i} />)}</ul>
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
          <ul className="list">{done.map(i => <ItemRow key={i.id} item={i} />)}</ul>
        </details>
      )}

      {!me.admin && <PasswordChange />}
    </>
  );
}
