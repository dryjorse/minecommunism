import { changeGatheredTogether, perform, setDone } from '../api/actions';
import type { Item } from '../api/types';
import { useData } from '../api/useData';
import { isTemp, mergeShares, stacks, statusOf } from '../lib/game';
import { GatheredStepper } from './Stepper';
import { ItemIcon } from './ItemIcon';
import { Tag } from './ui';

/** One of my tasks on the «Мои задания» page: all my shares of one resource in one build. */
export function ItemRow({ shares }: { shares: Item[] }) {
  const { data } = useData();
  if (!data) return null;
  const item = mergeShares(shares);
  const ids = shares.map(s => s.id);
  const canProg = shares.every(s => !isTemp(s.id) && data.canProgress(s));
  const toggle = (done: boolean) => void perform(Promise.all(shares.filter(s => s.done !== done).map(s => setDone(s.id, done))));
  const status = statusOf(item, !!data.ownerOf(item));
  return (
    <li className={`item${item.done ? ' done' : ''}`}>
      <ItemIcon name={item.resource} />
      <div className="nm">
        <b>{item.resource}</b>
        <small>{data.buildById.get(item.buildId)?.name} · нужно {stacks(item.needed)}</small>
      </div>
      {canProg ? <GatheredStepper item={item} full change={f => changeGatheredTogether(ids, f)} /> : <div className="count"><b>{item.gathered}</b> / {item.needed}</div>}
      <Tag tone={status.tone}>{status.label}</Tag>
      {canProg && (
        <label className="chk">
          <input type="checkbox" checked={item.done} onChange={e => toggle(e.target.checked)} />
          Сдано
        </label>
      )}
    </li>
  );
}
