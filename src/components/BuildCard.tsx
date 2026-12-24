import { useRef, useState, type CSSProperties, type FormEvent } from 'react';
import { Link } from 'react-router';
import { addGoal, deleteBuild, distribute, editBuild, importList, perform, withUndo } from '../api/actions';
import type { Build } from '../api/types';
import { useData } from '../api/useData';
import { GAME_END, byGame, clampInt, clock, isTemp, pct, progressOf } from '../lib/game';
import { knownNames, nameKey } from '../lib/resources';
import { BuildGoals } from './BuildGoals';
import { ImportList } from './ImportList';
import { PictureButton } from './ItemIcon';
import { ResourceTable, resourceSummary } from './ResourceTable';
import { Members, PlayerOptions } from './Members';
import { ConfirmButton, InlineEdit, ProgressBar } from './ui';

function AddResourceForm({ buildId }: { buildId: string }) {
  const { data: d } = useData();
  const nameRef = useRef<HTMLInputElement>(null);
  const [resource, setResource] = useState('');
  const [qty, setQty] = useState('1');
  const [unit, setUnit] = useState('64');
  const [assignee, setAssignee] = useState('');
  const recipe = d?.recipes.find(r => nameKey(r.name) === nameKey(resource));
  const names = knownNames(d?.recipes ?? []);
  const submit = (e: FormEvent) => {
    e.preventDefault();
    const needed = clampInt(qty) * Number(unit);
    if (!resource.trim() || !needed) return;
    const name = recipe?.name ?? resource.trim();
    void perform(addGoal(buildId, name, needed, recipe ? '' : assignee), recipe ? `${name}: сырьё посчитано` : `${name}: добавлено`);
    setResource('');
    nameRef.current?.focus();
  };
  return (
    <form className="row addres" onSubmit={submit}>
      <input ref={nameRef} list="res-list" placeholder="Предмет, напр. Верстак" required maxLength={60} aria-label="Предмет" value={resource} onChange={e => setResource(e.target.value)} />
      <input type="number" min={1} required aria-label="Количество" value={qty} onChange={e => setQty(e.target.value)} />
      <select aria-label="Единица" value={unit} onChange={e => setUnit(e.target.value)}>
        <option value="64">стаков</option>
        <option value="1">шт.</option>
      </select>
      <select aria-label="Кто добывает" disabled={!!recipe} value={recipe ? '' : assignee} onChange={e => setAssignee(e.target.value)}>
        <option value="">— никто —</option>
        <PlayerOptions buildId={buildId} />
      </select>
      {d?.isAdmin && <PictureButton name={resource} />}
      <button className="btn go">Добавить</button>
      <datalist id="res-list">{names.map(n => <option key={n} value={n} />)}</datalist>
      {recipe && <span className="muted small addres-hint">Есть рецепт: сырьё для него посчитается само.</span>}
    </form>
  );
}

export function BuildCard({ build, linked = true }: { build: Build; linked?: boolean }) {
  const { data } = useData();
  const [assigning, setAssigning] = useState(false);
  const [importing, setImporting] = useState(false);
  if (!data) return null;
  const temp = isTemp(build.id);
  const admin = data.canManage(build.id) && !temp;
  const colony = data.colonyById.get(build.colonyId);
  const items = data.items.filter(i => i.buildId === build.id);
  const { game } = build, led = byGame(build);
  const p = game ? game.progress / 100 : progressOf(items);
  const free = items.filter(i => !data.ownerOf(i)).length;
  const run = async (mode: 'free' | 'all') => {
    setAssigning(true);
    await withUndo(build.id, distribute(build.id, mode), r =>
      r.assigned ? `${mode === 'all' ? 'Перераспределено' : 'Роздано'} долей: ${r.assigned}` : 'Раздавать нечего',
    );
    setAssigning(false);
  };

  // how much of each thing the build already asks for
  const have = new Map(build.goals.map(g => [nameKey(g.name), g.qty]));

  const title = <h2>{build.name}</h2>;
  return (
    <article className={`card build${temp ? ' temp' : ''}${build.off ? ' off' : ''}`}>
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
      {led && game && <p className="off-note small"><span className="badge">Из MineColonies</span> Построено {game.progress}%. Список ведёт строитель в игре. Данные на {clock(game.t)}.</p>}
      {build.off && <p className="off-note"><span className="badge">{game?.end ? GAME_END[game.end] : 'Неактивна'}</span> Её ресурсов нет в заданиях, отмечать собранное нельзя.</p>}
      <ProgressBar value={p} label={`${game ? 'Построено' : 'Готовность'}: ${build.name}`} />
      <p className="muted small meta">
        {data.isAdmin && !temp ? (
          <select className="colony-pick" aria-label="Чья постройка" value={build.colonyId} onChange={e => void perform(editBuild(build.id, { colonyId: e.target.value }), 'Постройка передана')}>
            <option value="">Общая, видят все</option>
            {data.colonies.map(c => <option key={c.id} value={c.id}>Только {c.name}</option>)}
          </select>
        ) : <span className="colony-tag" style={{ '--c': colony?.color } as CSSProperties}>{colony ? `Только ${colony.name}` : 'Общая'}</span>}
        {' · '}
        {resourceSummary(items)}{free > 0 && <> · свободных долей {free}</>}
        {admin && linked && <> · <Link to={`/builds/${build.id}`}>открыть</Link></>}
      </p>
      {!temp && <BuildGoals build={build} manage={admin && !led} />}
      {!temp && <Members build={build} />}
      {build.goals.length > 0 && items.length > 0 && <h3 className="raw-title">Сырьё для добычи</h3>}
      {items.length ? (
        <ResourceTable items={items} />
      ) : (
        <p className="muted">{led ? 'Добывать больше нечего: всё нужное уже у строителя.' : admin ? 'Добавьте нужные предметы ниже.' : 'Предметы ещё не добавлены.'}</p>
      )}
      {admin && (
        <>
          {!led && <AddResourceForm buildId={build.id} />}
          {importing && !led && (
            <ImportList
              have={have}
              submitLabel="Внести всё"
              onSubmit={(list, mode) => withUndo(build.id, importList(build.id, list, mode), () => `Внесено строк: ${list.length}`)}
              onClose={() => setImporting(false)}
            />
          )}
          <div className="bact">
            {!importing && !led && <button type="button" className="btn" onClick={() => setImporting(true)}>Вставить список</button>}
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
            <button
              type="button"
              className={build.off ? 'btn go' : 'btn'}
              title={build.off ? 'Вернуть её ресурсы в задания игроков' : 'Убрать её ресурсы из заданий. Доли и собранное сохранятся.'}
              onClick={() => void perform(editBuild(build.id, { off: !build.off }), build.off ? `«${build.name}» снова активна` : `«${build.name}» теперь неактивна`)}
            >
              {build.off ? 'Сделать активной' : 'Сделать неактивной'}
            </button>
            <ConfirmButton onConfirm={() => void perform(deleteBuild(build.id), 'Постройка удалена')}>Удалить постройку</ConfirmButton>
          </div>
        </>
      )}
    </article>
  );
}
