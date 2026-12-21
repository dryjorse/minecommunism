import { editGoal, deleteGoal, perform, recalcBuild } from '../api/actions';
import type { Build } from '../api/types';
import { clampInt, stacks } from '../lib/game';
import { BlockIcon, ConfirmButton, InlineEdit } from './ui';

/** What the build needs crafted, and how it breaks down to raw resources. The raw ones are shares in the table below. */
export function BuildGoals({ build, manage }: { build: Build; manage: boolean }) {
  const { steps, roots, stale } = build.craft;
  if (!build.goals.length && !stale) return null;
  return (
    <section className="goals">
      <h3>Что скрафтить</h3>
      <ul className="goal-list">
        {build.goals.map(g => (
          <li key={g.id} className="chip">
            <BlockIcon name={g.name} small />
            {g.name}
            <InlineEdit label={`сколько: ${g.name}, шт.`} type="number" value={String(g.qty)} canEdit={manage} onSave={v => void perform(editGoal(build.id, g.id, clampInt(v)))} display={<b>{stacks(g.qty)}</b>} />
            {manage && <ConfirmButton className="chip-x" title={`Убрать ${g.name}`} confirmText="Убрать?" onConfirm={() => void perform(deleteGoal(build.id, g.id))}>×</ConfirmButton>}
          </li>
        ))}
      </ul>
      {stale && (
        <p className="stale">
          Рецепты изменились, и сырьё ниже посчитано по старым.{' '}
          {manage && <button type="button" className="btn sm" onClick={() => void perform(recalcBuild(build.id), 'Сырьё пересчитано')}>Пересчитать</button>}
        </p>
      )}
      {steps.length > 0 && (
        <details>
          <summary>Как крафтить: {roots.map(r => `${r.name} ${stacks(r.qty)}`).join(', ')}</summary>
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
