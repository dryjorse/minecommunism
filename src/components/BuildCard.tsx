import { useRef, useState, type FormEvent } from 'react';
import { Link } from 'react-router';
import { addItem, deleteBuild, distribute, editBuild, perform, withUndo } from '../api/actions';
import type { Build } from '../api/types';
import { useData } from '../api/useData';
import { clampInt, isTemp, pct, progressOf } from '../lib/game';
import { RESOURCE_NAMES } from '../lib/resources';
import { ResourceTable, resourceSummary } from './ResourceTable';
import { Members, PlayerOptions } from './Members';
import { ConfirmButton, InlineEdit, ProgressBar } from './ui';

function AddResourceForm({ buildId }: { buildId: string }) {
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
        <PlayerOptions buildId={buildId} />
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
  const items = data.items.filter(i => i.buildId === build.id);
  const p = progressOf(items);
  const free = items.filter(i => !data.ownerOf(i)).length;
  const run = async (mode: 'free' | 'all') => {
    setAssigning(true);
    await withUndo(build.id, distribute(build.id, mode), r =>
      r.assigned ? `${mode === 'all' ? 'Перераспределено' : 'Роздано'} долей: ${r.assigned}` : 'Раздавать нечего',
    );
    setAssigning(false);
  };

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
        {resourceSummary(items)}{free > 0 && <> · свободных долей {free}</>}
        {admin && linked && <> · <Link to={`/builds/${build.id}`}>открыть</Link></>}
      </p>
      {!temp && <Members build={build} />}
      {items.length ? (
        <ResourceTable items={items} />
      ) : (
        <p className="muted">{admin ? 'Добавьте нужные ресурсы ниже.' : 'Ресурсы ещё не добавлены.'}</p>
      )}
      {admin && (
        <>
          <AddResourceForm buildId={build.id} />
          <div className="bact">
            <button type="button" className="btn" disabled={assigning || !free} title="Раздать участникам только свободные доли" onClick={() => void run('free')}>
              {assigning ? 'Распределяю…' : 'Раздать свободное'}
            </button>
            <ConfirmButton
              className="btn"
              disabled={assigning}
              title="Собрать обратно все доли, по которым ещё ничего не собрано, и раздать участникам заново"
              confirmText="Точно перераспределить?"
              onConfirm={() => void run('all')}
            >
              Распределить заново
            </ConfirmButton>
            <ConfirmButton onConfirm={() => void perform(deleteBuild(build.id), 'Постройка удалена')}>Удалить постройку</ConfirmButton>
          </div>
        </>
      )}
    </article>
  );
}
