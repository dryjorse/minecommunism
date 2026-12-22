import { useState, type FormEvent, type MouseEvent } from 'react';
import { carveItem, deleteItem, editItem, expandResource, perform, setDone, splitItem, takeItem, withUndo } from '../api/actions';
import type { Item } from '../api/types';
import { useData, type Data } from '../api/useData';
import { byCreated, clampInt, gotOf, isTemp, plural, stacks, statusOf, type Tone } from '../lib/game';
import { nameKey, playerColor } from '../lib/resources';
import { PlayerOptions } from './Members';
import { RecipeForm } from './RecipeForm';
import { GatheredStepper } from './Stepper';
import { ItemIcon } from './ItemIcon';
import { Avatar, ConfirmButton, InlineEdit } from './ui';

/** All shares (items) of one resource type inside a build: «Булыжник» split between three players is one group. */
interface Group {
  key: string;
  name: string;
  items: Item[];
  need: number;
  got: number;
  free: number;
  done: boolean;
}

const SMALL = 10; // groups up to this many pieces fold under «ещё N мелких» in long lists
const FOLD_FROM = 8; // fold small groups only when there are more groups than this

function groupItems(items: Item[], d: Data): Group[] {
  const map = new Map<string, Group>();
  for (const i of [...items].sort(byCreated)) {
    const key = i.resource.trim().toLowerCase();
    let g = map.get(key);
    if (!g) map.set(key, (g = { key, name: i.resource, items: [], need: 0, got: 0, free: 0, done: true }));
    g.items.push(i);
    g.need += i.needed;
    g.got += gotOf(i);
    if (!d.ownerOf(i)) g.free += i.needed;
    if (!i.done) g.done = false;
  }
  return [...map.values()];
}

function groupStatus(g: Group, d: Data): { label: string; tone: Tone } {
  if (g.done) return { label: 'Сдано', tone: 'ok' };
  const owned = g.items.filter(i => d.ownerOf(i));
  if (!owned.length) return { label: 'Свободно', tone: 'no' };
  if (g.free) return { label: 'Часть свободна', tone: 'mid' };
  if (g.got >= g.need) return { label: 'Собрано', tone: 'mid' };
  if (owned.some(i => i.gathered > 0)) return { label: 'Собирают', tone: 'mid' };
  return { label: 'Не начато', tone: 'no' };
}

const Status = ({ s }: { s: { label: string; tone: Tone } }) => (
  <span className={`st ${s.tone}`}><i />{s.label}</span>
);

/** One bar, one segment per share: width = share size, fill = gathered, colour = player; free parts are dashed. */
function ShareBar({ items, d }: { items: Item[]; d: Data }) {
  return (
    <div className="segbar" aria-hidden="true">
      {items.map(i => {
        const owner = d.playerById.get(d.ownerOf(i));
        return (
          <span key={i.id} className={owner ? '' : 'free'} style={{ flexGrow: i.needed }}>
            {owner && <i style={{ width: `${Math.round((gotOf(i) / i.needed) * 100)}%`, background: playerColor(owner.name) }} />}
          </span>
        );
      })}
    </div>
  );
}

function Who({ g, d }: { g: Group; d: Data }) {
  const owners = [...new Set(g.items.map(i => d.ownerOf(i)).filter(Boolean))].map(id => d.playerById.get(id)!);
  return (
    <span className="who">
      {owners.length > 0 && <span className="avs">{owners.map(p => <Avatar key={p.id} name={p.name} />)}</span>}
      {owners.length === 1 && !g.free && <span className="who-name">{owners[0].name}</span>}
      {g.free > 0 && <span className="chip-free" title={`Свободно ${stacks(g.free)}`}>{owners.length ? '+' : 'свободно '}{stacks(g.free)}</span>}
      {owners.length > 1 && !g.free && <span className="muted">{owners.length} {plural(owners.length, ['игрок', 'игрока', 'игроков'])}</span>}
    </span>
  );
}

/** «Отделить»: cut an amount off this share and give it to someone (or leave it free). */
function CarveForm({ item, onClose }: { item: Item; onClose: () => void }) {
  const [qty, setQty] = useState(item.needed >= 128 ? '1' : String(Math.max(1, Math.floor(item.needed / 2))));
  const [unit, setUnit] = useState(item.needed >= 128 ? '64' : '1');
  const [to, setTo] = useState('');
  const amount = clampInt(qty) * Number(unit);
  const bad = !(amount >= 1 && amount < item.needed);
  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (bad) return;
    const r = await perform(carveItem(item.id, amount, to), `Отделено ${stacks(amount)}`);
    if (r) onClose();
  };
  return (
    <form className="rt-row carve" onSubmit={submit}>
      <span className="muted">Отделить из доли {stacks(item.needed)}:</span>
      <input type="number" min={1} aria-label="Сколько отделить" value={qty} onChange={e => setQty(e.target.value)} autoFocus />
      <select aria-label="Единица" value={unit} onChange={e => setUnit(e.target.value)}>
        <option value="64">стаков</option>
        <option value="1">шт.</option>
      </select>
      <span className="muted">→</span>
      <select aria-label="Кому" value={to} onChange={e => setTo(e.target.value)}>
        <option value="">— свободно —</option>
        <PlayerOptions buildId={item.buildId} />
      </select>
      <button className="btn go sm" disabled={bad}>Отделить</button>
      <button type="button" className="btn ghost sm" onClick={onClose}>Отмена</button>
      {bad && <span className="carve-err">можно от 1 до {item.needed - 1} шт.</span>}
    </form>
  );
}

function ShareRow({ item, d }: { item: Item; d: Data }) {
  const temp = isTemp(item.id);
  const owner = d.playerById.get(d.ownerOf(item));
  const mine = !!d.me && owner?.id === d.me.id;
  const manage = d.canManage(item.buildId);
  const admin = manage && !temp;
  const canProg = !temp && d.canProgress(item);
  const [busy, setBusy] = useState(false);
  const [carving, setCarving] = useState(false);
  return (
    <>
    <div className={`rt-row share${mine ? ' me' : ''}${item.done ? ' done' : ''}${temp ? ' temp' : ''}`}>
      <div className="c-name">
        {admin ? (
          <select className="assign" aria-label={`Кто добывает: ${item.resource}`} value={owner?.id ?? ''} onChange={e => void perform(editItem(item.id, { assignee: e.target.value }))}>
            <option value="">— свободно —</option>
            <PlayerOptions buildId={item.buildId} />
          </select>
        ) : owner ? (
          <span className="who"><Avatar name={owner.name} /><span className="who-name">{owner.name}{mine && ' (вы)'}</span></span>
        ) : (
          <span className="muted">свободная часть</span>
        )}
      </div>
      <div className="c-need">
        <InlineEdit label="сколько нужно, шт." type="number" value={String(item.needed)} canEdit={admin} onSave={v => void perform(editItem(item.id, { needed: clampInt(v) }))} display={<span>{stacks(item.needed)}</span>} />
      </div>
      <div className="c-prog">
        {canProg && !item.done ? <GatheredStepper item={item} /> : <ShareBar items={[item]} d={d} />}
      </div>
      <div className="c-have">{gotOf(item)}/{item.needed}</div>
      <div className="c-act">
        {canProg ? (
          <label className="chk sm">
            <input type="checkbox" checked={item.done} onChange={e => void perform(setDone(item.id, e.target.checked))} />
            Сдано
          </label>
        ) : !owner && d.me && !temp && !manage ? (
          <button type="button" className="btn sm" onClick={() => void perform(takeItem(item.id, d.me!.id), 'Доля ваша')}>Взять себе</button>
        ) : null}
      </div>
      <div className="c-st"><Status s={statusOf(item, !!owner)} /></div>
      {manage && (
        <div className="c-tools">
          {admin && (
            <>
              <button
                type="button"
                className="ic sm"
                title="Разделить эту долю поровну между участниками"
                aria-label="Разделить между игроками"
                disabled={busy}
                onClick={async () => { setBusy(true); await perform(splitItem(item.id), `«${item.resource}» разделено`); setBusy(false); }}
              >÷</button>
              <button type="button" className={carving ? 'ic sm on' : 'ic sm'} title="Отделить часть доли другому игроку" aria-label="Отделить часть" aria-expanded={carving} disabled={item.done || item.needed < 2} onClick={() => setCarving(v => !v)}>✂</button>
              <ConfirmButton className="ic sm" title="Удалить долю" confirmText="Удалить?" onConfirm={() => void perform(deleteItem(item.id))}>✕</ConfirmButton>
            </>
          )}
        </div>
      )}
    </div>
    {carving && <CarveForm item={item} onClose={() => setCarving(false)} />}
    </>
  );
}

/** Under an opened resource: say what it is crafted from (admin), or break it down when the recipe is already known. */
function CraftRow({ g, d }: { g: Group; d: Data }) {
  const [open, setOpen] = useState(false);
  const { buildId } = g.items[0];
  const known = d.recipes.some(r => nameKey(r.name) === nameKey(g.name));
  if (known ? !g.items.some(i => !i.craft && !i.done && i.needed > i.gathered) : !d.isAdmin) return null;
  const expand = (recipe?: { out: number; from: { name: string; qty: number }[] }) =>
    withUndo(buildId, expandResource(buildId, g.name, recipe), () => `«${g.name}» разложено до сырья`);
  if (open && !known) {
    return (
      <div className="rt-craft">
        <RecipeForm fixedName={g.name} onSave={({ out, from }) => expand({ out, from })} onClose={() => setOpen(false)} />
        <p className="muted small">Рецепт сохранится на вкладке «Крафты» для всех построек.</p>
      </div>
    );
  }
  return (
    <div className="rt-craft">
      <button type="button" className="btn ghost sm" onClick={() => (known ? void expand() : setOpen(true))}>{known ? 'Разложить по рецепту' : '+ ингредиенты'}</button>
    </div>
  );
}

function GroupRows({ g, d, open, onToggle }: { g: Group; d: Data; open: boolean; onToggle: () => void }) {
  const manage = d.canManage(g.items[0].buildId);
  const admin = manage && g.items.every(i => !isTemp(i.id));
  const rename = (v: string) => void perform(Promise.all(g.items.map(i => editItem(i.id, { resource: v }))));
  // a click anywhere on the row toggles it, except on its own controls
  const rowClick = (e: MouseEvent) => {
    if (!(e.target as HTMLElement).closest('button, input, select, a, label, dialog')) onToggle();
  };
  return (
    <>
      <div className={`rt-row group${open ? ' open' : ''}${g.done ? ' done' : ''}`} onClick={rowClick}>
        <div className="c-name">
          <button type="button" className="caret" aria-expanded={open} aria-label={open ? `Свернуть: ${g.name}` : `Доли: ${g.name}`} onClick={onToggle}>▸</button>
          <ItemIcon name={g.name} size="sm" />
          <InlineEdit className="g-name" label="название ресурса" value={g.name} canEdit={admin} maxLength={60} onSave={rename} display={<b className="g-name" title={g.name}>{g.name}</b>} />
          {g.items.length > 1 && <span className="parts" title="На сколько долей разделено">×{g.items.length}</span>}
        </div>
        <div className="c-need">{stacks(g.need)}</div>
        <div className="c-prog"><ShareBar items={g.items} d={d} /></div>
        <div className="c-have">{g.got}/{g.need}</div>
        <div className="c-act"><Who g={g} d={d} /></div>
        <div className="c-st"><Status s={groupStatus(g, d)} /></div>
        {manage && <div className="c-tools" />}
      </div>
      {open && g.items.map(i => <ShareRow key={i.id} item={i} d={d} />)}
      {open && admin && !g.done && <CraftRow g={g} d={d} />}
    </>
  );
}

export function ResourceTable({ items }: { items: Item[] }) {
  const { data: d } = useData();
  const [toggled, setToggled] = useState<Record<string, boolean>>({});
  const [showSmall, setShowSmall] = useState(false);
  const [showDone, setShowDone] = useState(false);
  if (!d) return null;

  const manage = items.length > 0 && d.canManage(items[0].buildId);
  const groups = groupItems(items, d);
  // my unfinished shares are open by default, so my controls are right there
  const isOpen = (g: Group) => toggled[g.key] ?? (!!d.me && g.items.some(i => d.ownerOf(i) === d.me!.id && !i.done));
  const toggle = (g: Group) => setToggled(t => ({ ...t, [g.key]: !isOpen(g) }));

  const active = groups.filter(g => !g.done).sort((a, b) => b.need - a.need);
  const done = groups.filter(g => g.done);
  const fold = active.length > FOLD_FROM;
  const main = fold ? active.filter(g => g.need > SMALL || isOpen(g)) : active;
  const small = fold ? active.filter(g => !main.includes(g)) : [];
  const rows = (list: Group[]) => list.map(g => <GroupRows key={g.key} g={g} d={d} open={isOpen(g)} onToggle={() => toggle(g)} />);

  return (
    <div className={`rtable${manage ? ' admin' : ''}`}>
      <div className="rt-row rt-head" aria-hidden="true">
        <div className="c-name">Ресурс</div>
        <div className="c-need">Нужно</div>
        <div className="c-prog">Прогресс по долям</div>
        <div className="c-have">Есть</div>
        <div className="c-act">Кто</div>
        <div className="c-st">Статус</div>
        {manage && <div className="c-tools" />}
      </div>
      {rows(main)}
      {small.length > 0 && (
        <>
          <button type="button" className="rt-fold" aria-expanded={showSmall} onClick={() => setShowSmall(v => !v)}>
            {showSmall ? '▾' : '▸'} {showSmall ? 'Скрыть мелкие' : `Ещё ${small.length} мелких (до ${SMALL} шт.)`}
          </button>
          {showSmall && rows(small)}
        </>
      )}
      {done.length > 0 && (
        <>
          <button type="button" className="rt-fold" aria-expanded={showDone} onClick={() => setShowDone(v => !v)}>
            {showDone ? '▾' : '▸'} Сдано полностью ({done.length})
          </button>
          {showDone && rows(done)}
        </>
      )}
    </div>
  );
}

/** «23 ресурса · всего ≈ 13 стаков» */
export function resourceSummary(items: Item[]) {
  const kinds = new Set(items.map(i => i.resource.trim().toLowerCase())).size;
  const total = items.reduce((a, i) => a + i.needed, 0);
  const st = Math.round(total / 64);
  return `${kinds} ${plural(kinds, ['ресурс', 'ресурса', 'ресурсов'])} · всего ${total < 64 ? `${total} шт.` : `≈ ${st} ${plural(st, ['стак', 'стака', 'стаков'])}`}`;
}
