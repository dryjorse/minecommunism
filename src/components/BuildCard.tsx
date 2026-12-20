import { useRef, useState, type FormEvent } from 'react';
import { Link } from 'react-router';
import { addItem, autoAssign, deleteBuild, editBuild, perform } from '../api/actions';
import type { Build } from '../api/types';
import { useData } from '../api/useData';
import { byCreated, clampInt, isTemp, pct, plural, progressOf } from '../lib/game';
import { RESOURCE_NAMES } from '../lib/resources';
import { ItemRow } from './ItemRow';
import { Avatar, ConfirmButton, InlineEdit, ProgressBar } from './ui';

function AddResourceForm({ buildId }: { buildId: string }) {
  const { data } = useData();
  const nameRef = useRef<HTMLInputElement>(null);
  const [resource, setResource] = useState('');
  const [qty, setQty] = useState('1');
  const [unit, setUnit] = useState('64');
  const [assignee, setAssignee] = useState('');
  const submit = (e: FormEvent) => {
    e.preventDefault();
    const needed = clampInt(qty) * Number(unit);
    if (!resource.trim() || !needed) return;
    void perform(addItem({ buildId, resource: resource.trim(), needed, assignee }));
    setResource('');
    nameRef.current?.focus();
  };
  return (
    <form className="row addres" onSubmit={submit}>
      <input ref={nameRef} list="res-list" placeholder="Ресурс, напр. Булыжник" required maxLength={60} aria-label="Ресурс" value={resource} onChange={e => setResource(e.target.value)} />
      <input type="number" min={1} required aria-label="Количество" value={qty} onChange={e => setQty(e.target.value)} />
      <select aria-label="Единица" value={unit} onChange={e => setUnit(e.target.value)}>
        <option value="64">стаков</option>
        <option value="1">шт.</option>
      </select>
      <select aria-label="Кто добывает" value={assignee} onChange={e => setAssignee(e.target.value)}>
        <option value="">— никто —</option>
        {data?.players.map(p => <option key={p.id} value={p.id}>{p.name}</option>)}
      </select>
      <button className="btn go">Добавить</button>
      <datalist id="res-list">{RESOURCE_NAMES.map(n => <option key={n} value={n} />)}</datalist>
    </form>
  );
}

export function BuildCard({ build, linked = true }: { build: Build; linked?: boolean }) {
  const { data } = useData();
  const [assigning, setAssigning] = useState(false);
  if (!data) return null;
  const temp = isTemp(build.id);
  const admin = data.isAdmin && !temp;
  const items = data.items.filter(i => i.buildId === build.id).sort(byCreated);
  const p = progressOf(items);
  const done = items.filter(i => i.done).length;
  const free = items.filter(i => !data.ownerOf(i)).length;
  const perPlayer = data.players
    .map(pl => ({ pl, its: items.filter(i => data.ownerOf(i) === pl.id) }))
    .filter(x => x.its.length);

  const title = <h2>{build.name}</h2>;
  return (
    <article className={`card build${temp ? ' temp' : ''}`}>
      <div className="bh">
        <div className="bh-text">
          {admin ? (
            <InlineEdit className="h2" label="название постройки" value={build.name} canEdit maxLength={80} onSave={v => void perform(editBuild(build.id, { name: v }))} display={title} />
          ) : linked && !temp ? (
            <Link to={`/builds/${build.id}`} className="title-link">{title}</Link>
          ) : title}
          <InlineEdit
            className="desc"
            label="описание"
            value={build.desc}
            placeholder="+ описание"
            canEdit={admin}
            maxLength={160}
            onSave={v => void perform(editBuild(build.id, { desc: v }))}
          />
        </div>
        <b className="pct">{pct(p)}</b>
      </div>
      <ProgressBar value={p} label={`Готовность: ${build.name}`} />
      <p className="muted small meta">
        {items.length} {plural(items.length, ['ресурс', 'ресурса', 'ресурсов'])} · сдано {done} · свободно {free}
        {admin && linked && <> · <Link to={`/builds/${build.id}`}>открыть</Link></>}
      </p>
      {perPlayer.length > 0 && (
        <div className="who-chips">
          {perPlayer.map(({ pl, its }) => (
            <span key={pl.id} className="chip"><Avatar name={pl.name} />{pl.name} · {its.filter(i => i.done).length}/{its.length}</span>
          ))}
        </div>
      )}
      {items.length ? (
        <ul className="list">{items.map(i => <ItemRow key={i.id} item={i} ctx="build" />)}</ul>
      ) : (
        <p className="muted">{admin ? 'Добавьте нужные ресурсы ниже.' : 'Ресурсы ещё не добавлены.'}</p>
      )}
      {admin && (
        <>
          <AddResourceForm buildId={build.id} />
          <div className="bact">
            <button
              type="button"
              className="btn"
              disabled={assigning || !free}
              onClick={async () => {
                setAssigning(true);
                await perform(autoAssign(build.id), r => (r.assigned ? `Распределено ресурсов: ${r.assigned}` : 'Свободных ресурсов нет'));
                setAssigning(false);
              }}
            >
              {assigning ? 'Распределяю…' : 'Распределить свободные поровну'}
            </button>
            <ConfirmButton onConfirm={() => void perform(deleteBuild(build.id), 'Постройка удалена')}>Удалить постройку</ConfirmButton>
          </div>
        </>
      )}
    </article>
  );
}
