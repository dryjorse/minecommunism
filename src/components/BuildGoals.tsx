import { changeMade, deleteGoal, editGoal, recalcBuild, withUndo } from '../api/actions';
import type { Build, Goal } from '../api/types';
import { useData, type Data } from '../api/useData';
import { STACK, byGame, clampInt, stacks } from '../lib/game';
import { nameKey } from '../lib/resources';
import { ItemIcon } from './ItemIcon';
import { Counter } from './Stepper';
import { ConfirmButton, InlineEdit } from './ui';

const isMade = (g: Goal) => g.made >= g.qty;

function GoalCard({ goal: g, build, manage, d }: { goal: Goal; build: Build; manage: boolean; d: Data }) {
  const made = Math.min(g.made, g.qty), done = isMade(g);
  const recipe = d.recipes.find(r => nameKey(r.name) === nameKey(g.name));
  const have = Math.min(g.have ?? 0, g.qty), led = byGame(build);
  const crafts = recipe ? Math.ceil((g.qty - have) / recipe.out) : 0;
  const change = (f: (v: number, g: Goal) => number) => changeMade(build.id, g.id, f);
  return (
    <li className={`goal${done ? ' done' : ''}`}>
      <div className="goal-top">
        <ItemIcon name={g.name} size="lg" />
        <div className="goal-name">
          <InlineEdit label="название предмета" value={g.name} canEdit={manage} maxLength={60} onSave={name => void withUndo(build.id, editGoal(build.id, g.id, { name }), () => `Теперь это «${name}»`)} display={<b>{g.name}</b>} />
          <span className="goal-qty">
            <span>{made} / </span>
            <InlineEdit label={`сколько: ${g.name}, шт.`} type="number" value={String(g.qty)} canEdit={manage} onSave={v => void withUndo(build.id, editGoal(build.id, g.id, { qty: clampInt(v) }), () => `${g.name}: теперь нужно ${clampInt(v)} шт.`)} display={<span>{g.qty}</span>} />
            <span> шт.</span>
            {g.qty >= STACK && <span className="muted small"> ({stacks(g.qty)})</span>}
          </span>
        </div>
        {manage && <ConfirmButton className="chip-x" title={`Убрать из постройки: ${g.name}`} confirmText="Убрать?" onConfirm={() => void withUndo(build.id, deleteGoal(build.id, g.id), () => `${g.name}: убрано из постройки`)}>×</ConfirmButton>}
      </div>
      <div className="goal-bar" aria-hidden="true"><i style={{ width: `${(made / g.qty) * 100}%` }} /></div>
      {led && <p className={`small goal-hut${have >= g.qty ? ' goal-ok' : ''}`}>У строителя: {have} из {g.qty}</p>}
      {have >= g.qty && g.qty > 0 && led ? null : recipe ? <p className="muted small goal-from">Из: {recipe.from.map(f => `${f.name} ${f.qty * crafts}`).join(', ')}</p> : <p className="muted small goal-from">{done ? 'Собрано' : 'Добыть: отмечают ниже, в сырье'}</p>}
      {led ? null : recipe && d.canMark(build) ? (
        <div className="goal-act">
          <Counter compact value={made} max={g.qty} label={`Скрафчено: ${g.name}`} change={change} />
          {done
            ? <span className="goal-ok">✔ Готово</span>
            : <button type="button" className="btn go sm" onClick={() => change((_, x) => x.qty)}>Готово</button>}
        </div>
      ) : done && <span className="goal-ok">✔ Готово</span>}
    </li>
  );
}

/** The things the build is about: big cards. Crafted ones are marked here, raw ones (no recipe) follow the table of raw resources below. */
export function BuildGoals({ build, manage }: { build: Build; manage: boolean }) {
  const { data: d } = useData();
  const { steps, stale } = build.craft;
  if (!d || (!build.goals.length && !stale)) return null;
  const goals = [...build.goals].sort((a, b) => Number(isMade(a)) - Number(isMade(b)));
  const ready = goals.filter(isMade).length;
  return (
    <section className="goals">
      {goals.length > 0 && (
        <div className="goals-head">
          <h3>Нужно для постройки</h3>
          <span className={ready === goals.length ? 'goal-ok' : ''}>готово {ready} из {goals.length}</span>
        </div>
      )}
      <ul className="goal-list">
        {goals.map(g => <GoalCard key={g.id} goal={g} build={build} manage={manage} d={d} />)}
      </ul>
      {stale && (
        <p className="stale">
          Рецепты изменились, и сырьё ниже посчитано по старым.{' '}
          {manage && <button type="button" className="btn sm" onClick={() => void withUndo(build.id, recalcBuild(build.id), () => 'Сырьё пересчитано')}>Пересчитать</button>}
        </p>
      )}
      {steps.length > 0 && (
        <details>
          <summary>Весь крафт по шагам</summary>
          <ol className="steps">
            {[...steps].reverse().map(s => (
              <li key={s.name}>
                {s.from.map(f => `${f.name} ${f.qty}`).join(' + ')} → <b>{s.name} {s.made}</b>
                {s.made > s.qty && <span className="muted"> (нужно {s.qty}, останется {s.made - s.qty})</span>}
              </li>
            ))}
          </ol>
        </details>
      )}
    </section>
  );
}
