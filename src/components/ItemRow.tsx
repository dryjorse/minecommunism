import { useState } from 'react';
import { changeGathered, deleteItem, editItem, perform, setDone, splitItem, takeItem } from '../api/actions';
import type { Item } from '../api/types';
import { useData } from '../api/useData';
import { STACK, clampInt, isTemp, stacks, statusOf } from '../lib/game';
import { Avatar, BlockIcon, ConfirmButton, InlineEdit, Tag } from './ui';

/** − [count] + : every change shows at once, one request goes out after a short pause. */
function GatheredStepper({ item, quick }: { item: Item; quick: boolean }) {
  const [text, setText] = useState<string | null>(null); // while typing
  const add = (d: number) => changeGathered(item.id, g => g + d);
  const set = (v: number) => changeGathered(item.id, () => v);
  const commitText = () => {
    if (text !== null && clampInt(text) !== item.gathered) set(clampInt(text));
    setText(null);
  };
  return (
    <div className="stepper">
      <button type="button" className="step" aria-label="Минус один" onClick={() => add(-1)} disabled={item.gathered <= 0}>−</button>
      <input
        type="number"
        min={0}
        inputMode="numeric"
        aria-label={`Собрано: ${item.resource}`}
        value={text ?? item.gathered}
        onChange={e => setText(e.target.value)}
        onFocus={e => e.target.select()}
        onBlur={commitText}
        onKeyDown={e => e.key === 'Enter' && (e.target as HTMLInputElement).blur()}
      />
      <button type="button" className="step" aria-label="Плюс один" onClick={() => add(1)}>+</button>
      <span className="of">/ {item.needed}</span>
      {quick && !item.done && (
        <>
          <button type="button" className="btn ghost sm" onClick={() => add(STACK)}>+1 стак</button>
          {item.gathered < item.needed && (
            <button type="button" className="btn ghost sm" onClick={() => changeGathered(item.id, (_, i) => i.needed)}>Всё собрал</button>
          )}
        </>
      )}
    </div>
  );
}

export function ItemRow({ item, ctx }: { item: Item; ctx: 'build' | 'my' }) {
  const { data } = useData();
  const [busy, setBusy] = useState(false);
  if (!data) return null;
  const temp = isTemp(item.id);
  const owner = data.playerById.get(data.ownerOf(item));
  const status = statusOf(item, !!owner);
  const canProg = !temp && data.canProgress(item);
  const admin = data.isAdmin && !temp;
  const mine = !!data.me && owner?.id === data.me.id;

  return (
    <li className={`item${item.done ? ' done' : ''}${mine && ctx === 'build' ? ' mine' : ''}${temp ? ' temp' : ''}`}>
      <BlockIcon name={item.resource} />
      <div className="nm">
        <InlineEdit
          className="nm-title"
          label="название ресурса"
          value={item.resource}
          canEdit={admin && ctx === 'build'}
          maxLength={60}
          onSave={v => void perform(editItem(item.id, { resource: v }))}
          display={<b>{item.resource}</b>}
        />
        <small>
          {ctx === 'my' && <>{data.buildById.get(item.buildId)?.name} · </>}
          нужно{' '}
          <InlineEdit
            label="сколько нужно, шт."
            type="number"
            value={String(item.needed)}
            canEdit={admin && ctx === 'build'}
            onSave={v => void perform(editItem(item.id, { needed: clampInt(v) }))}
            display={<span>{stacks(item.needed)}</span>}
          />
        </small>
      </div>

      {canProg ? (
        <GatheredStepper item={item} quick={ctx === 'my'} />
      ) : (
        <div className="count"><b>{item.gathered}</b> / {item.needed}</div>
      )}

      <Tag tone={status.tone}>{status.label}</Tag>

      {ctx === 'build' &&
        (admin ? (
          <select
            className="assign"
            aria-label={`Кто добывает: ${item.resource}`}
            value={owner?.id ?? ''}
            onChange={e => void perform(editItem(item.id, { assignee: e.target.value }))}
          >
            <option value="">— никто —</option>
            {data.players.map(p => <option key={p.id} value={p.id}>{p.name}</option>)}
          </select>
        ) : owner ? (
          <span className="who1"><Avatar name={owner.name} />{owner.name}</span>
        ) : data.me && !temp ? (
          <button type="button" className="btn sm" onClick={() => void perform(takeItem(item.id, data.me!.id), 'Ресурс ваш')}>Взять себе</button>
        ) : null)}

      {canProg && (
        <label className="chk">
          <input type="checkbox" checked={item.done} onChange={e => void perform(setDone(item.id, e.target.checked))} />
          Сдано
        </label>
      )}

      {ctx === 'build' && admin && (
        <span className="row-tools">
          <button
            type="button"
            className="ic"
            title="Разделить поровну между всеми игроками"
            aria-label="Разделить между игроками"
            disabled={busy}
            onClick={async () => {
              setBusy(true);
              await perform(splitItem(item.id), `«${item.resource}» разделено между игроками`);
              setBusy(false);
            }}
          >÷</button>
          <ConfirmButton className="ic" title="Удалить ресурс" confirmText="Удалить?" onConfirm={() => void perform(deleteItem(item.id))}>✕</ConfirmButton>
        </span>
      )}
    </li>
  );
}
