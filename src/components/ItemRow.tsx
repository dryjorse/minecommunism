import { perform, setDone } from '../api/actions';
import type { Item } from '../api/types';
import { useData } from '../api/useData';
import { isTemp, stacks, statusOf } from '../lib/game';
import { GatheredStepper } from './Stepper';
import { ItemIcon } from './ItemIcon';
import { Tag } from './ui';

/** One of my tasks on the «Мои задания» page. */
export function ItemRow({ item }: { item: Item }) {
  const { data } = useData();
  if (!data) return null;
  const canProg = !isTemp(item.id) && data.canProgress(item);
  const status = statusOf(item, !!data.ownerOf(item));
  return (
    <li className={`item${item.done ? ' done' : ''}`}>
      <ItemIcon name={item.resource} />
      <div className="nm">
        <b>{item.resource}</b>
        <small>{data.buildById.get(item.buildId)?.name} · нужно {stacks(item.needed)}</small>
      </div>
      {canProg ? <GatheredStepper item={item} full /> : <div className="count"><b>{item.gathered}</b> / {item.needed}</div>}
      <Tag tone={status.tone}>{status.label}</Tag>
      {canProg && (
        <label className="chk">
          <input type="checkbox" checked={item.done} onChange={e => void perform(setDone(item.id, e.target.checked))} />
          Сдано
        </label>
      )}
    </li>
  );
}
