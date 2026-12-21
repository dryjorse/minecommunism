import { addMember, perform, removeMember, withUndo } from '../api/actions';
import type { Build } from '../api/types';
import { useData } from '../api/useData';
import { Avatar, ConfirmButton } from './ui';

/** Who takes part in a build. Whoever manages the build adds and removes members here; distribution and splitting use only them. */
export function Members({ build }: { build: Build }) {
  const { data: d } = useData();
  if (!d) return null;
  const admin = d.canManage(build.id);
  const items = d.items.filter(i => i.buildId === build.id);
  const members = build.members.map(id => d.playerById.get(id)).filter(p => !!p);
  const others = d.players.filter(p => !build.members.includes(p.id) && d.eligible(build, p.id));
  if (!members.length && !admin) return null;
  return (
    <div className="members">
      <span className="members-label">Участники:</span>
      {members.map(p => {
        const its = items.filter(i => i.assignee === p.id);
        return (
          <span key={p.id} className="chip">
            <Avatar name={p.name} />
            {p.name}
            {its.length > 0 && <span className="muted"> · {its.filter(i => i.done).length}/{its.length}</span>}
            {admin && (
              <ConfirmButton
                className="chip-x"
                title={`Убрать ${p.name} из постройки`}
                confirmText="Убрать?"
                onConfirm={() =>
                  void withUndo(build.id, removeMember(build.id, p.id), r =>
                    `${p.name} убран из постройки${r.freed ? `, свободных долей: ${r.freed}` : ''}`,
                  )
                }
              >×</ConfirmButton>
            )}
          </span>
        );
      })}
      {!members.length && <span className="muted">пока никого</span>}
      {admin && others.length > 0 && (
        <select
          className="add-member"
          aria-label="Добавить участника"
          value=""
          onChange={e => {
            const p = d.playerById.get(e.target.value);
            if (p) void perform(addMember(build.id, p.id), `${p.name} теперь участник`);
          }}
        >
          <option value="">+ добавить игрока</option>
          {others.map(p => <option key={p.id} value={p.id}>{p.name}{p.admin ? ' (админ)' : ''}</option>)}
        </select>
      )}
    </div>
  );
}

/** <option>s for picking a player: build members first, everyone else in a separate group. */
export function PlayerOptions({ buildId }: { buildId: string }) {
  const { data: d } = useData();
  const b = d?.buildById.get(buildId);
  if (!d || !b) return null;
  const members = d.players.filter(p => b.members.includes(p.id));
  const others = d.players.filter(p => !b.members.includes(p.id) && d.eligible(b, p.id));
  return (
    <>
      {members.map(p => <option key={p.id} value={p.id}>{p.name}</option>)}
      {others.length > 0 && (
        <optgroup label="Не участники (станут участниками)">
          {others.map(p => <option key={p.id} value={p.id}>{p.name}</option>)}
        </optgroup>
      )}
    </>
  );
}
