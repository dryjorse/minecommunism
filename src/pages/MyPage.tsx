import { Link } from 'react-router';
import { AuthPanel, PasswordChange } from '../components/Account';
import { ItemRow } from '../components/ItemRow';
import { Avatar, Empty, ProgressBar } from '../components/ui';
import { useData } from '../api/useData';
import type { Build, Item } from '../api/types';
import { byCreated, leftOf, pct, plural, progressOf, stacks } from '../lib/game';
import { byPlace } from '../lib/places';
import { nameKey } from '../lib/resources';

function groupBy(items: Item[], key: (i: Item) => string): Item[][] {
  const map = new Map<string, Item[]>();
  for (const i of items) map.set(key(i), [...(map.get(key(i)) ?? []), i]);
  return [...map.values()];
}
/** Shares of the same resource in the same build become one task. */
const tasks = (items: Item[]) => groupBy(items, i => `${i.buildId}|${nameKey(i.resource)}`);

/** The tasks of one build under its name. `all`: everything I have in it, handed in or not, for the percentage. */
function BuildTasks({ build, list, all, chosen }: { build?: Build; list: Item[][]; all: Item[]; chosen: Record<string, string> }) {
  const p = progressOf(all);
  return (
    <details className="task-build" open>
      <summary>
        <b>{build?.name}</b>
        <span className="muted small">{list.length} {plural(list.length, ['ресурс', 'ресурса', 'ресурсов'])}</span>
        <b className="pct sm">{pct(p)}</b>
      </summary>
      {byPlace(list, t => t[0].resource, chosen).map(g => (
        <section key={g.place.id}>
          <h3 className="place">{g.place.name}{g.place.hint && <small>, {g.place.hint}</small>}</h3>
          <ul className="list">{g.list.map(t => <ItemRow key={t[0].id} shares={t} />)}</ul>
        </section>
      ))}
    </details>
  );
}

export function MyPage() {
  const { data } = useData();
  if (!data) return null;
  const me = data.me;
  if (!me) return <AuthPanel />;

  const mine = data.tasks.filter(i => data.ownerOf(i) === me.id);
  const order = (b: string) => data.builds.findIndex(x => x.id === b);
  const active = tasks(mine.filter(i => !i.done).sort((a, b) => order(a.buildId) - order(b.buildId) || byCreated(a, b)));
  const done = tasks(mine.filter(i => i.done).sort((a, b) => order(a.buildId) - order(b.buildId) || byCreated(a, b)));
  const byBuild = (list: Item[][]) => groupBy(list.flat(), i => i.buildId).map(its => (
    <BuildTasks key={its[0].buildId} build={data.buildById.get(its[0].buildId)} list={tasks(its)} chosen={data.places} all={mine.filter(i => i.buildId === its[0].buildId)} />
  ));
  const free = data.tasks.filter(i => !data.ownerOf(i) && !i.done).length;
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
          {byBuild(active)}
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
          {byBuild(done)}
        </details>
      )}

      {!me.admin && <PasswordChange />}
    </>
  );
}
